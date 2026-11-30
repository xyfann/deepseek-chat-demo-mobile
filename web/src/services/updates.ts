/**
 * 版本检查：直接读 GitHub Releases 的最新 tag。
 * 仓库与应用解耦，换仓库只需要改这里。
 */
export const REPO = 'xyfann/deepseek-chat-demo-mobile'
export const RELEASE_PAGE = `https://github.com/${REPO}/releases`

export type LatestRelease = {
  /** 去掉 v 前缀的版本号，例如 1.0.2 */
  version: string
  /** 该 release 的页面地址 */
  url: string
}

/** 把 1.0.2 / v1.0.2 / 1.0 之类归一成数字数组，便于比较 */
const parse = (value: string): number[] =>
  value
    .trim()
    .replace(/^v/i, '')
    .split(/[.+-]/)
    .map((part) => Number.parseInt(part, 10) || 0)

/** 返回 1 表示 a 更新，-1 表示 b 更新，0 相同 */
export const compareVersions = (a: string, b: string): number => {
  const left = parse(a)
  const right = parse(b)
  const length = Math.max(left.length, right.length)
  for (let index = 0; index < length; index += 1) {
    const l = left[index] ?? 0
    const r = right[index] ?? 0
    if (l !== r) {
      return l > r ? 1 : -1
    }
  }
  return 0
}

/** 读取最新 release；网络/限流/无 release 都会抛错，由调用方显示原因 */
export const fetchLatestRelease = async (): Promise<LatestRelease> => {
  const response = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers: { Accept: 'application/vnd.github+json' },
  })
  if (!response.ok) {
    throw new Error(`HTTP ${response.status}`)
  }
  const data = (await response.json()) as { tag_name?: unknown; html_url?: unknown }
  const tag = typeof data.tag_name === 'string' ? data.tag_name : ''
  if (!tag) {
    throw new Error('no tag_name')
  }
  return {
    version: tag.replace(/^v/i, ''),
    url: typeof data.html_url === 'string' ? data.html_url : RELEASE_PAGE,
  }
}