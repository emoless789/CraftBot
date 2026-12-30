import { useEffect, useState } from "react"
import type { BotSnapshot } from "@/lib/types"

export type ConnectionState = "connecting" | "live" | "offline"

/**
 * 订阅 Java 端 /api/events（SSE）的状态快照，每 500ms 一帧。
 * EventSource 断开后自动重连；万一服务端重启导致连接被彻底关闭，手动重建；SSE 不在线时用 /api/state 兜底轮询。
 */
export function useBotSnapshot() {
  const [snapshot, setSnapshot] = useState<BotSnapshot | null>(null)
  const [connection, setConnection] = useState<ConnectionState>("connecting")

  useEffect(() => {
    let disposed = false
    let source: EventSource | null = null
    let retryTimer: number | undefined

    const connect = () => {
      if (disposed) return
      source = new EventSource("/api/events")
      source.onopen = () => {
        if (!disposed) setConnection("live")
      }
      source.onmessage = (event) => {
        if (disposed) return
        try {
          setSnapshot(JSON.parse(event.data) as BotSnapshot)
          setConnection("live")
        } catch {
          // 忽略不完整的一帧
        }
      }
      source.onerror = () => {
        if (disposed) return
        setConnection("offline")
        if (source && source.readyState === EventSource.CLOSED) {
          source.close()
          source = null
          retryTimer = window.setTimeout(connect, 1500)
        }
      }
    }

    const poll = async () => {
      if (source && source.readyState === EventSource.OPEN) return
      try {
        const response = await fetch("/api/state", { cache: "no-store" })
        if (!response.ok) return
        const next = (await response.json()) as BotSnapshot
        if (disposed) return
        setSnapshot(next)
        setConnection("live")
      } catch {
        // 仍然离线
      }
    }

    connect()
    const pollTimer = window.setInterval(poll, 3000)
    return () => {
      disposed = true
      source?.close()
      window.clearTimeout(retryTimer)
      window.clearInterval(pollTimer)
    }
  }, [])

  return { snapshot, connection }
}
