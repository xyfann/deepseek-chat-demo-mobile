package com.dswhale.chat;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 单 Activity 的极简壳：一个 WebView + 一条按 origin 锁定的桥 + Keystore 存 Key。
 *
 * <p>安全基线（与 README 的威胁模型一一对应）：
 * <ul>
 *   <li>资产只通过 {@link WebViewAssetLoader} 从 https://appassets.androidplatform.net 提供，
 *       得到安全上下文与稳定 origin（localStorage/IndexedDB 可用）；</li>
 *   <li>只允许该 origin 在 WebView 内导航，其余 http/https/mailto 一律交给系统浏览器，
 *       阻断 javascript:/intent:/file:/content: 等一切 scheme；</li>
 *   <li>桥用 {@code addWebMessageListener} 并显式限定 origin，老 WebView 才回退到同步 JS 接口；</li>
 *   <li>API Key 只在原生 Keystore 加密保存，网页侧仅内存持有，配合 CSP 把外发通道限制到 api.deepseek.com；</li>
 *   <li>关闭文件/内容访问、表单保存、Cookie、地理位置；release 关闭 WebView 远程调试；</li>
 *   <li>allowBackup=false + 数据提取规则排除一切，避免 Key 随备份离开设备。</li>
 * </ul>
 */
public final class MainActivity extends Activity {

    private static final String TAG = "ChatDemoShell";
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String ORIGIN = "https://" + ASSET_HOST;
    private static final String START_URL = ORIGIN + "/assets/www/index.html";
    private static final String BRIDGE_NAME = "DeepSeekShell";
    private static final String LEGACY_BRIDGE_NAME = "__DeepSeekShellNative";

    private static final int REQUEST_FILE_CHOOSER = 1001;
    private static final int REQUEST_MICROPHONE = 1002;
    private static final long SPLASH_TIMEOUT_MS = 8000L;

    private WebView webView;
    private FrameLayout content;
    private View splash;
    private WebViewAssetLoader assetLoader;
    private WebView popupSink;

    private SecureKeyStore keyStore;

    private ValueCallback<Uri[]> fileChooserCallback;
    private PermissionRequest pendingAudioRequest;
    private boolean splashHidden;

    /** Keystore 加解密与缓存统计都放这里，避免占用主线程（首次生成密钥需要几十毫秒） */
    private final ExecutorService keyExecutor = Executors.newSingleThreadExecutor();

    /** 渲染进程连续崩溃的保护：避免"崩溃→重建→再崩溃"的无限循环 */
    private static final int CRASH_LOOP_LIMIT = 3;
    private static final long CRASH_LOOP_WINDOW_MS = 60_000L;
    /** 同一次崩溃会被多个 WebView 实例回调，3 秒内的重复通知只算一次 */
    private static final long CRASH_DEDUPE_MS = 3_000L;
    private static final long[] recentCrashes = new long[CRASH_LOOP_LIMIT];
    private static int crashCursor = 0;
    private long lastCrashHandledAt = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 必须在创建 WebView 之前设置；release 包彻底关闭远程调试
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        keyStore = new SecureKeyStore(this);
        buildUi();
        applyEdgeToEdge();
        configureWebView();
        applyChrome(isNightMode());
        webView.loadUrl(START_URL);
        Log.i(TAG, "startup: loadUrl");
        content.postDelayed(this::hideSplash, SPLASH_TIMEOUT_MS);
    }

    // ---------------------------------------------------------------- UI

    private void buildUi() {
        content = new FrameLayout(this);
        content.setBackgroundColor(getColor(R.color.canvas_light));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(webView);

        FrameLayout splashRoot = new FrameLayout(this);
        splashRoot.setBackgroundColor(getColor(R.color.splash_background));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher_foreground);
        FrameLayout.LayoutParams logoParams = new FrameLayout.LayoutParams(dp(112), dp(112));
        logoParams.gravity = Gravity.CENTER;
        splashRoot.addView(logo, logoParams);
        splashRoot.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(splashRoot);
        splash = splashRoot;

        setContentView(content);
    }

    /** API 30+ 强制/显式边到边：把系统栏与 IME 的内边距让给 WebView，避免内容被遮挡。 */
    private void applyEdgeToEdge() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return;
        }
        getWindow().setDecorFitsSystemWindows(false);
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            // 必须给容器加 padding：给 WebView 自己加 padding 不会缩小网页视口，
            // 键盘会盖住输入框；容器 padding 会让 WebView 实际变矮，visualViewport 随之缩小。
            view.setPadding(0, bars.top, 0, bottom);
            return insets;
        });
        content.requestApplyInsets();
    }

    /** 让原生外壳颜色跟随网页主题，状态栏图标明暗同步。 */
    private void applyChrome(boolean dark) {
        int canvas = getColor(dark ? R.color.canvas_dark : R.color.canvas_light);
        // 窗口背景也跟随主题：边到边时状态栏区域可能露出窗口背景（如 Activity 重建瞬间）
        getWindow().setBackgroundDrawable(new ColorDrawable(canvas));
        if (content != null) {
            content.setBackgroundColor(canvas);
        }
        if (webView != null) {
            webView.setBackgroundColor(canvas);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        } else {
            getWindow().setStatusBarColor(canvas);
            getWindow().setNavigationBarColor(canvas);
            int flags = getWindow().getDecorView().getSystemUiVisibility();
            if (dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    private void hideSplash() {
        if (splashHidden) {
            return;
        }
        splashHidden = true;
        Log.i(TAG, "startup: splash hidden");
        View view = splash;
        if (view == null) {
            return;
        }
        view.animate()
                .alpha(0f)
                .setDuration(180)
                .withEndAction(() -> {
                    if (view.getParent() instanceof ViewGroup) {
                        ((ViewGroup) view.getParent()).removeView(view);
                    }
                })
                .start();
    }

    // ----------------------------------------------------------- WebView

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        // 需要 target=_blank 走 onCreateWindow，才能把外链交给系统浏览器
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        // 朗读走 WebAudio 播放服务端 PCM，不能要求用户手势
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);
        settings.setSaveFormData(false);
        settings.setGeolocationEnabled(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        // 跟随系统字体大小，兼顾可读性与布局
        settings.setTextZoom(Math.round(getResources().getConfiguration().fontScale * 100));

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(false);
        cookieManager.setAcceptThirdPartyCookies(webView, false);

        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);

        assetLoader = new WebViewAssetLoader.Builder()
                .setDomain(ASSET_HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        webView.setWebViewClient(new ShellClient());
        webView.setWebChromeClient(new ShellChromeClient());
        installBridge();
    }

    /** 新版 WebView 用按 origin 锁定的消息通道；<82 的旧内核才退回同步 JS 接口。 */
    private void installBridge() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                    webView,
                    BRIDGE_NAME,
                    Collections.singleton(ORIGIN),
                    (view, message, sourceOrigin, isMainFrame, replyProxy) ->
                            handleBridgeMessage(message, replyProxy));
        } else {
            webView.addJavascriptInterface(new LegacyBridge(), LEGACY_BRIDGE_NAME);
        }
    }

    private void handleBridgeMessage(@Nullable WebMessageCompat message, @Nullable JavaScriptReplyProxy reply) {
        String raw = message == null ? null : message.getData();
        long id = 0;
        String method;
        String params;
        try {
            JSONObject request = new JSONObject(raw == null ? "{}" : raw);
            id = request.optLong("id");
            method = request.optString("method", "");
            params = request.has("params") ? request.optString("params", null) : null;
        } catch (Exception error) {
            Log.w(TAG, "bridge message rejected");
            sendReply(reply, 0, false, null);
            return;
        }

        // 后台线程/回包都要捕获，先转成 final 局部变量
        final long replyId = id;
        final String paramValue = params;

        // Keystore 读写、缓存统计走后台单线程，主线程只负责回包
        switch (method) {
            case "getApiKey":
                runOnKeyThread(() -> sendReply(reply, replyId, true, keyStore.get()));
                return;
            case "setApiKey":
                runOnKeyThread(() -> {
                    keyStore.save(paramValue);
                    sendReply(reply, replyId, true, null);
                });
                return;
            case "clearApiKey":
                runOnKeyThread(() -> {
                    keyStore.clear();
                    sendReply(reply, replyId, true, null);
                });
                return;
            case "getCustomApiKey":
                runOnKeyThread(() -> sendReply(reply, replyId, true, keyStore.getCustom()));
                return;
            case "setCustomApiKey":
                runOnKeyThread(() -> {
                    keyStore.saveCustom(paramValue);
                    sendReply(reply, replyId, true, null);
                });
                return;
            case "clearCustomApiKey":
                runOnKeyThread(() -> {
                    keyStore.clearCustom();
                    sendReply(reply, replyId, true, null);
                });
                return;
            case "cacheSize":
                runOnKeyThread(() -> sendReply(reply, replyId, true, String.valueOf(cacheSizeBytes())));
                return;
            case "version":
                sendReply(reply, replyId, true, BuildConfig.VERSION_NAME);
                return;
            case "clearCache":
                runOnKeyThread(() -> {
                    final long before = cacheSizeBytes();
                    // clearCache 必须在创建 WebView 的线程执行；清理完再统计释放量，
                    // 否则统计会跑在清理之前，永远报告 0 字节。
                    runOnUiThread(() -> {
                        if (webView != null) {
                            webView.clearCache(true);
                        }
                        runOnKeyThread(() -> {
                            clearTransientFiles();
                            long after = cacheSizeBytes();
                            sendReply(reply, replyId, true,
                                    String.valueOf(Math.max(0, before - after)));
                        });
                    });
                });
                return;
            case "theme":
                runOnUiThread(() -> applyChrome("dark".equals(paramValue)));
                sendReply(reply, replyId, true, null);
                return;
            case "ready":
                runOnUiThread(this::hideSplash);
                sendReply(reply, replyId, true, null);
                return;
            default:
                sendReply(reply, replyId, false, null);
        }
    }

    private void runOnKeyThread(Runnable task) {
        keyExecutor.execute(task);
    }

    /** 60 秒内第 3 次崩溃视为循环 */
    private static boolean crashLoopDetected() {
        long now = System.currentTimeMillis();
        recentCrashes[crashCursor % CRASH_LOOP_LIMIT] = now;
        crashCursor += 1;
        if (crashCursor < CRASH_LOOP_LIMIT) {
            return false;
        }
        long oldest = Long.MAX_VALUE;
        for (long stamp : recentCrashes) {
            if (stamp > 0) {
                oldest = Math.min(oldest, stamp);
            }
        }
        return oldest != Long.MAX_VALUE && now - oldest <= CRASH_LOOP_WINDOW_MS;
    }

    /** 回包统一回到主线程：JavaScriptReplyProxy 由 WebView 的回调线程持有 */
    private void sendReply(@Nullable JavaScriptReplyProxy reply, long id, boolean ok, @Nullable String result) {
        if (reply == null) {
            return;
        }
        runOnUiThread(() -> {
            try {
                JSONObject response = new JSONObject();
                response.put("id", id);
                response.put("ok", ok);
                if (result != null) {
                    response.put("result", result);
                }
                reply.postMessage(response.toString());
            } catch (Exception error) {
                Log.w(TAG, "bridge reply failed");
            }
        });
    }

    /** 网页缓存占用：下载/图片缓存目录 + WebView 的 HTTP/代码缓存 + 可重建的指标缓冲文件 */
    private long cacheSizeBytes() {
        long total = directorySize(getCacheDir());
        File webViewRoot = new File(getDataDir(), "app_webview");
        total += directorySize(new File(webViewRoot, "Default/HTTP Cache"));
        total += directorySize(new File(webViewRoot, "Default/Code Cache"));
        total += directorySize(new File(webViewRoot, "Default/GPUCache"));
        // Chromium 预分配的 UMA 指标缓冲（约 4 MB），删掉后会自动重建，属于纯临时文件
        total += directorySize(new File(webViewRoot, "BrowserMetrics"));
        File metricsSpare = new File(webViewRoot, "BrowserMetrics-spare.pma");
        if (metricsSpare.isFile()) {
            total += metricsSpare.length();
        }
        return total;
    }

    /**
     * 清掉可重建的临时文件：cache 目录、Chromium 指标缓冲。
     * 不碰 IndexedDB / Local Storage / SharedPreferences——那是用户数据，由「删除所有对话」和系统清理负责。
     */
    private void clearTransientFiles() {
        deleteChildren(getCacheDir());
        File webViewRoot = new File(getDataDir(), "app_webview");
        deleteChildren(new File(webViewRoot, "BrowserMetrics"));
        deleteTree(new File(webViewRoot, "BrowserMetrics-spare.pma"));
    }

    private static long directorySize(@Nullable File directory) {
        if (directory == null || !directory.exists()) {
            return 0;
        }
        File[] children = directory.listFiles();
        if (children == null) {
            return 0;
        }
        long total = 0;
        for (File child : children) {
            total += child.isDirectory() ? directorySize(child) : child.length();
        }
        return total;
    }

    private static void deleteChildren(@Nullable File directory) {
        File[] children = directory == null ? null : directory.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            deleteTree(child);
        }
    }

    private static void deleteTree(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteTree(child);
                }
            }
        }
        if (!file.delete()) {
            Log.w(TAG, "could not delete cache entry");
        }
    }

    private final class ShellClient extends WebViewClient {

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (!ASSET_HOST.equals(url.getHost()) || assetLoader == null) {
                // 非本地资产（只有 api.deepseek.com 的 fetch）交给网络栈
                return null;
            }
            WebResourceResponse response = assetLoader.shouldInterceptRequest(url);
            if (response != null) {
                String mime = fontMimeType(url.getPath());
                if (mime != null) {
                    response.setMimeType(mime);
                }
            }
            return response;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (isAppUrl(url)) {
                return false;
            }
            openExternally(url);
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            Log.i(TAG, "startup: page finished");
            // 兜底：JS 迟迟没发 ready 时也要撤掉启动图
            if (content != null && !splashHidden) {
                content.postDelayed(MainActivity.this::hideSplash, 4000L);
            }
        }

        /**
         * 渲染进程被系统回收（低内存）或崩溃时必须自行处理：
         * 不处理的话整个 App 会被一起结束，用户看到的就是白屏/假死。
         * 这里丢掉这个 WebView 并重建界面；会话数据都在 IndexedDB 里，不会丢。
         */
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            boolean crashed = detail != null && detail.didCrash();
            Log.w(TAG, "WebView renderer gone (crashed=" + crashed + "), recreating UI");
            long now = SystemClock.elapsedRealtime();
            if (now - lastCrashHandledAt < CRASH_DEDUPE_MS) {
                // 同一次崩溃的重复通知，忽略
                return true;
            }
            lastCrashHandledAt = now;
            if (view == webView) {
                webView = null;
                if (content != null) {
                    content.removeAllViews();
                }
                if (crashLoopDetected()) {
                    // 连续崩溃说明页面本身有问题：退出而不是无限重建
                    Log.e(TAG, "renderer crashed repeatedly, closing");
                    runOnUiThread(MainActivity.this::finish);
                } else {
                    runOnUiThread(MainActivity.this::recreate);
                }
            }
            return true;
        }
    }

    private final class ShellChromeClient extends WebChromeClient {

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                      android.os.Message resultMsg) {
            Object transportObject = resultMsg.obj;
            if (!(transportObject instanceof WebView.WebViewTransport)) {
                return false;
            }
            WebView.WebViewTransport transport = (WebView.WebViewTransport) transportObject;
            transport.setWebView(popupSink());
            resultMsg.sendToTarget();
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            runOnUiThread(() -> handlePermissionRequest(request));
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (pendingAudioRequest == request) {
                pendingAudioRequest = null;
            }
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (fileChooserCallback != null) {
                fileChooserCallback.onReceiveValue(null);
            }
            fileChooserCallback = callback;
            try {
                Intent intent = params.createIntent();
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(intent, REQUEST_FILE_CHOOSER);
                return true;
            } catch (ActivityNotFoundException error) {
                fileChooserCallback = null;
                return false;
            }
        }

        @Override
        public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, message.message() + " @" + message.lineNumber());
            }
            return true;
        }
    }

    /** 只给 target=_blank 用的接收器：不加载页面，只把 URL 交给系统浏览器。 */
    private WebView popupSink() {
        if (popupSink == null) {
            popupSink = new WebView(this);
            popupSink.getSettings().setJavaScriptEnabled(false);
            popupSink.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    openExternally(request.getUrl());
                    return true;
                }
            });
        }
        return popupSink;
    }

    // --------------------------------------------------------- permissions

    private void handlePermissionRequest(PermissionRequest request) {
        if (!hasMicrophonePermission()) {
            pendingAudioRequest = request;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }
        grantAudioOnly(request);
    }

    /** 只放行麦克风；摄像头等一律拒绝。 */
    private void grantAudioOnly(PermissionRequest request) {
        try {
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    return;
                }
            }
            request.deny();
        } catch (IllegalStateException error) {
            Log.w(TAG, "permission request already handled");
        }
    }

    private boolean hasMicrophonePermission() {
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_MICROPHONE) {
            return;
        }
        PermissionRequest request = pendingAudioRequest;
        pendingAudioRequest = null;
        if (request == null) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        runOnUiThread(() -> {
            if (granted) {
                grantAudioOnly(request);
            } else {
                try {
                    request.deny();
                } catch (IllegalStateException error) {
                    Log.w(TAG, "permission request already handled");
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_FILE_CHOOSER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        ValueCallback<Uri[]> callback = fileChooserCallback;
        fileChooserCallback = null;
        if (callback == null) {
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            callback.onReceiveValue(null);
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int index = 0; index < data.getClipData().getItemCount(); index++) {
                Uri uri = data.getClipData().getItemAt(index).getUri();
                if (uri != null) {
                    uris.add(uri);
                }
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        callback.onReceiveValue(uris.isEmpty() ? null : uris.toArray(new Uri[0]));
    }

    // -------------------------------------------------------------- system

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        // 先让网页关掉最上层浮层；它返回 true 表示已消费
        webView.evaluateJavascript(
                "(function(){try{return window.__shellBack?window.__shellBack():false}catch(e){return false}})()",
                value -> {
                    if (!"true".equals(value)) {
                        finish();
                    }
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        applyChrome(isNightMode());
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (webView != null) {
            webView.getSettings().setTextZoom(Math.round(newConfig.fontScale * 100));
        }
        applyChrome(isNightMode());
    }

    @Override
    protected void onDestroy() {
        // 未完成的文件选择 / 权限请求必须收尾，否则 WebView 侧一直等回调
        if (fileChooserCallback != null) {
            fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = null;
        }
        if (pendingAudioRequest != null) {
            try {
                pendingAudioRequest.deny();
            } catch (IllegalStateException ignored) {
                // 请求已随页面失效
            }
            pendingAudioRequest = null;
        }
        keyExecutor.shutdown();
        if (popupSink != null) {
            popupSink.destroy();
            popupSink = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.setWebChromeClient(null);
            webView.setWebViewClient(new WebViewClient());
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------- helpers

    private boolean isNightMode() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private boolean isAppUrl(Uri url) {
        return "https".equals(url.getScheme()) && ASSET_HOST.equals(url.getHost());
    }

    /** 只放行 http/https/mailto，其余 scheme（intent:/file:/content:/javascript:）全部丢弃。 */
    private void openExternally(Uri uri) {
        String scheme = uri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme) && !"mailto".equals(scheme)) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException error) {
            Log.w(TAG, "no activity for external link");
        }
    }

    @Nullable
    private static String fontMimeType(@Nullable String path) {
        if (path == null) {
            return null;
        }
        if (path.endsWith(".woff2")) {
            return "font/woff2";
        }
        if (path.endsWith(".woff")) {
            return "font/woff";
        }
        if (path.endsWith(".ttf")) {
            return "font/ttf";
        }
        if (path.endsWith(".otf")) {
            return "font/otf";
        }
        return null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** 老 WebView（< 82）的同步回退通道；接口与消息通道同名同语义。 */
    private final class LegacyBridge {
        @JavascriptInterface
        public String getApiKey() {
            return keyStore.get();
        }

        @JavascriptInterface
        public void saveApiKey(String apiKey) {
            keyStore.save(apiKey);
        }

        @JavascriptInterface
        public void clearApiKey() {
            keyStore.clear();
        }

        @JavascriptInterface
        public String getCustomApiKey() {
            return keyStore.getCustom();
        }

        @JavascriptInterface
        public void saveCustomApiKey(String apiKey) {
            keyStore.saveCustom(apiKey);
        }

        @JavascriptInterface
        public void clearCustomApiKey() {
            keyStore.clearCustom();
        }

        @JavascriptInterface
        public String cacheSize() {
            return String.valueOf(cacheSizeBytes());
        }

        @JavascriptInterface
        public String clearCache() {
            long before = cacheSizeBytes();
            clearTransientFiles();
            runOnUiThread(() -> {
                if (webView != null) {
                    webView.clearCache(true);
                }
            });
            return String.valueOf(Math.max(0, before - cacheSizeBytes()));
        }

        @JavascriptInterface
        public void ready() {
            runOnUiThread(MainActivity.this::hideSplash);
        }

        @JavascriptInterface
        public String version() {
            return BuildConfig.VERSION_NAME;
        }
    }
}