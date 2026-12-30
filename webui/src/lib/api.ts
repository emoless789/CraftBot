import type { ActionResponse, BotConfig, ConfigResponse } from "./types"

/** 写请求必须带的头：Java 端用它挡掉跨站表单提交。 */
const GUARD_HEADER = { "X-CraftBot": "1" }

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const method = init?.method ?? "GET"
  const hasBody = init?.body != null
  const response = await fetch(path, {
    ...init,
    cache: "no-store",
    headers: {
      ...(hasBody ? { "Content-Type": "application/json" } : {}),
      ...(method !== "GET" ? GUARD_HEADER : {}),
      ...init?.headers,
    },
  })
  let payload: { ok?: boolean; error?: string } | null = null
  try {
    payload = (await response.json()) as { ok?: boolean; error?: string }
  } catch {
    payload = null
  }
  if (!response.ok || payload == null || payload.ok === false) {
    throw new Error(payload?.error ?? `Request failed (${response.status})`)
  }
  return payload as T
}

export const api = {
  /** ores 为 null 表示用配置里的默认目标矿石。 */
  mine: (ores: string[] | null) =>
    request<ActionResponse>("/api/mine", {
      method: "POST",
      body: JSON.stringify(ores && ores.length > 0 ? { ores } : {}),
    }),
  stop: () => request<ActionResponse>("/api/stop", { method: "POST", body: "{}" }),
  /** 立即从快捷栏吃东西（空闲时也能用）。 */
  eat: () => request<ActionResponse>("/api/eat", { method: "POST", body: "{}" }),
  /** 立即按清理规则把背包里匹配的物品扔出去（空闲或挖矿中都能用）。 */
  clean: () => request<ActionResponse>("/api/clean", { method: "POST", body: "{}" }),
  saveConfig: (config: BotConfig) =>
    request<ConfigResponse>("/api/config", { method: "PUT", body: JSON.stringify(config) }),
  reload: () => request<ActionResponse>("/api/reload", { method: "POST", body: "{}" }),
}
