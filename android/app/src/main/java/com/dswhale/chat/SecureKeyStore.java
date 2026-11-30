package com.dswhale.chat;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * API Key 的唯一持久化位置：Android Keystore 加密后写入私有 SharedPreferences。
 *
 * <p>设计要点：
 * <ul>
 *   <li>密钥由 Keystore 生成，{@code setUserAuthenticationRequired(false)} 但密钥不可导出，
 *       root 后拿到 APK 数据目录也只会看到 AES-GCM 密文；</li>
 *   <li>每次加密使用随机 IV（{@code setRandomizedEncryptionRequired(true)}），密文格式为 IV(12B) || 密文 || TAG；</li>
 *   <li>设备迁移、系统清空密钥或密文损坏时，解密失败一律丢弃密文并返回 null，让用户重新输入，
 *       绝不回退到明文存储。</li>
 * </ul>
 *
 * 明文只在内存中短暂存在：解密结果直接经桥接交给网页，不落盘、不打印日志。
 */
final class SecureKeyStore {

    private static final String TAG = "ChatDemoKeyStore";
    private static final String PREF_NAME = "shell_secure";
    private static final String FIELD_DEFAULT = "api_key";
    private static final String FIELD_CUSTOM = "custom_api_key";
    private static final String KEY_ALIAS = "chatdemo_api_key_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    private final SharedPreferences preferences;

    SecureKeyStore(Context context) {
        this.preferences = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    /** 读出明文；没有、损坏或被系统清除时返回 null。 */
    synchronized String get() {
        return get(FIELD_DEFAULT);
    }

    /** 按字段读取（api_key / custom_api_key）。 */
    synchronized String get(String field) {
        String stored = preferences.getString(field, null);
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        try {
            byte[] blob = Base64.decode(stored, Base64.NO_WRAP);
            if (blob.length <= IV_BYTES) {
                clear();
                return null;
            }
            byte[] iv = Arrays.copyOfRange(blob, 0, IV_BYTES);
            byte[] cipherText = Arrays.copyOfRange(blob, IV_BYTES, blob.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception error) {
            // 密钥被清除/设备迁移后无法解密：丢弃密文，要求重新输入
            Log.w(TAG, "stored API key cannot be decrypted, discarding it");
            clear();
            return null;
        }
    }

    /** 加密保存；传空值等同于清除。 */
    synchronized void save(String apiKey) {
        save(FIELD_DEFAULT, apiKey);
    }

    synchronized void save(String field, String apiKey) {
        if (apiKey == null || apiKey.isEmpty()) {
            clear();
            return;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] cipherText = cipher.doFinal(apiKey.getBytes(StandardCharsets.UTF_8));
            byte[] blob = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, blob, 0, iv.length);
            System.arraycopy(cipherText, 0, blob, iv.length, cipherText.length);
            preferences.edit()
                    .putString(field, Base64.encodeToString(blob, Base64.NO_WRAP))
                    .apply();
        } catch (Exception error) {
            Log.e(TAG, "failed to encrypt API key", error);
        }
    }

    /** 只删密文，保留 Keystore 里的密钥（下次保存直接复用）。 */
    synchronized void clear() {
        clear(FIELD_DEFAULT);
    }

    /** 按字段清除。 */
    synchronized void clear(String field) {
        preferences.edit().remove(field).apply();
    }

    /** 自定义模型的 Key（与主 Key 分开存）。 */
    synchronized String getCustom() {
        return get(FIELD_CUSTOM);
    }

    synchronized void saveCustom(String apiKey) {
        save(FIELD_CUSTOM, apiKey);
    }

    synchronized void clearCustom() {
        clear(FIELD_CUSTOM);
    }

    private SecretKey secretKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build());
        return generator.generateKey();
    }
}