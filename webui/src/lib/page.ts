import { useCallback, useSyncExternalStore } from "react"

/** 侧边栏里的页面（hash 路由：#/<page>），每个功能单独一页。 */
export const PAGES = [
  "overview",
  "mining",
  "targets",
  "settings-mining",
  "settings-explore",
  "settings-combat",
  "settings-auto-eat",
  "settings-auto-clean",
  "settings-system",
] as const

export type PageKey = (typeof PAGES)[number]

const PAGE_SET: ReadonlySet<string> = new Set(PAGES)

function readPage(): PageKey {
  const hash = window.location.hash.replace(/^#\/?/, "")
  return PAGE_SET.has(hash) ? (hash as PageKey) : "overview"
}

function subscribe(onChange: () => void) {
  window.addEventListener("hashchange", onChange)
  return () => window.removeEventListener("hashchange", onChange)
}

/** 当前页面 + 跳转；所有组件都从 location.hash 读取，彼此始终同步，刷新/返回键也能用。 */
export function usePage() {
  const page = useSyncExternalStore(subscribe, readPage)
  const navigate = useCallback((next: PageKey) => {
    if (readPage() === next && window.location.hash) return
    window.location.hash = `/${next}`
  }, [])
  return { page, navigate }
}
