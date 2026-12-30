import { useEffect, useState } from "react"

export type Theme = "system" | "light" | "dark"

/** localStorage 键名，index.html 里的首帧脚本也用同一个键。 */
const STORAGE_KEY = "craftbot-theme"
const DARK_QUERY = "(prefers-color-scheme: dark)"

function readStoredTheme(): Theme {
  try {
    const value = localStorage.getItem(STORAGE_KEY)
    if (value === "light" || value === "dark" || value === "system") return value
  } catch {
    // localStorage 不可用时回退到跟随系统
  }
  return "system"
}

function prefersDark(): boolean {
  return window.matchMedia(DARK_QUERY).matches
}

/** 把主题落到 <html> 的 .dark 类上（shadcn 的 dark 变量与 Tailwind dark: 变体都靠它），返回当前是否深色。 */
function applyTheme(theme: Theme): boolean {
  const dark = theme === "dark" || (theme === "system" && prefersDark())
  document.documentElement.classList.toggle("dark", dark)
  // 让浏览器/移动端地址栏颜色跟随浅色 / 深色页面底（#fafafa / #0a0a0a）
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", dark ? "#0a0a0a" : "#fafafa")
  return dark
}

/**
 * 主题：system（跟随系统配色）/ light / dark，选择存进 localStorage。
 * 首帧的 .dark 类由 index.html 的内联脚本先设好，这里负责后续切换和监听系统配色变化。
 */
export function useTheme() {
  const [theme, setTheme] = useState<Theme>(readStoredTheme)
  const [resolvedTheme, setResolvedTheme] = useState<"light" | "dark">(() =>
    theme === "dark" || (theme === "system" && prefersDark()) ? "dark" : "light",
  )

  useEffect(() => {
    const dark = applyTheme(theme)
    setResolvedTheme(dark ? "dark" : "light")
    try {
      localStorage.setItem(STORAGE_KEY, theme)
    } catch {
      // 忽略存储失败
    }
  }, [theme])

  // 跟随系统时，系统在浅色/深色之间切换要实时响应
  useEffect(() => {
    if (theme !== "system") return
    const query = window.matchMedia(DARK_QUERY)
    const onChange = () => setResolvedTheme(applyTheme("system") ? "dark" : "light")
    query.addEventListener("change", onChange)
    return () => query.removeEventListener("change", onChange)
  }, [theme])

  return { theme, setTheme, resolvedTheme }
}
