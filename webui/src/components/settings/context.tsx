import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from "react"

import { api } from "@/lib/api"
import { configKey, errorMessage, fileName, normalizeItemId } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import { toast } from "@/lib/toast"
import type { BotConfig, BotSnapshot } from "@/lib/types"

interface SettingsContextValue {
  snapshot: BotSnapshot
  draft: BotConfig
  dirty: boolean
  saving: boolean
  reloading: boolean
  update: <K extends keyof BotConfig>(key: K, value: BotConfig[K]) => void
  toggleTarget: (id: string) => void
  toggleDropItem: (id: string) => void
  addDropItems: (ids: string[]) => void
  resetToDefaults: () => void
  discard: () => void
  save: () => Promise<void>
  reload: () => Promise<void>
}

const SettingsContext = createContext<SettingsContextValue | null>(null)

export function useSettings(): SettingsContextValue {
  const context = useContext(SettingsContext)
  if (!context) throw new Error("useSettings must be used within a SettingsProvider")
  return context
}

/**
 * 设置草稿在 App 顶层持有：侧边栏把设置拆成多页后，切换页面不会丢掉还没保存的修改。
 */
export function SettingsProvider({ snapshot, children }: { snapshot: BotSnapshot; children: ReactNode }) {
  const { t } = useI18n()
  const { config, configPath } = snapshot
  const serverKey = configKey(config)
  const prevServerKey = useRef(serverKey)
  const [draft, setDraft] = useState<BotConfig>(config)
  const [saving, setSaving] = useState(false)
  const [reloading, setReloading] = useState(false)

  // 服务端配置变了：本地没有未保存修改（草稿 == 旧的服务端配置）时跟随更新；有未保存修改则保留草稿。
  useEffect(() => {
    if (prevServerKey.current === serverKey) return
    const previous = prevServerKey.current
    prevServerKey.current = serverKey
    setDraft((current) => (configKey(current) === previous ? config : current))
  }, [serverKey, config])

  const dirty = configKey(draft) !== serverKey

  const update = <K extends keyof BotConfig>(key: K, value: BotConfig[K]) => {
    setDraft((current) => ({ ...current, [key]: value }))
  }

  const toggleTarget = (id: string) => {
    setDraft((current) => {
      if (current.targets.includes(id)) {
        if (current.targets.length <= 1) {
          toast.info(t("toast.keepOneTarget"))
          return current
        }
        return { ...current, targets: current.targets.filter((entry) => entry !== id) }
      }
      return { ...current, targets: [...current.targets, id] }
    })
  }

  const toggleDropItem = (id: string) => {
    const normalized = normalizeItemId(id)
    if (!normalized) return
    setDraft((current) => {
      if (current.dropItems.includes(normalized)) {
        return { ...current, dropItems: current.dropItems.filter((entry) => entry !== normalized) }
      }
      return { ...current, dropItems: [...current.dropItems, normalized] }
    })
  }

  const addDropItems = (ids: string[]) => {
    const normalized = ids.map(normalizeItemId).filter((id): id is string => id !== null)
    if (normalized.length === 0) return
    setDraft((current) => {
      const next = [...current.dropItems]
      for (const id of normalized) {
        if (!next.includes(id)) next.push(id)
      }
      return next.length === current.dropItems.length ? current : { ...current, dropItems: next }
    })
  }

  const resetToDefaults = () => setDraft(snapshot.defaults)
  const discard = () => setDraft(config)

  const save = async () => {
    if (saving) return
    setSaving(true)
    try {
      const result = await api.saveConfig(draft)
      prevServerKey.current = configKey(result.config)
      setDraft(result.config)
      toast.success(t("toast.saved"), { description: t("toast.savedDesc", { file: fileName(configPath) }) })
    } catch (error) {
      toast.error(t("toast.saveFailed"), { description: errorMessage(error) })
    } finally {
      setSaving(false)
    }
  }

  const reload = async () => {
    if (reloading) return
    setReloading(true)
    try {
      await api.reload()
      toast.success(t("toast.reloaded"), { description: t("toast.reloadedDesc") })
    } catch (error) {
      toast.error(t("toast.reloadFailed"), { description: errorMessage(error) })
    } finally {
      setReloading(false)
    }
  }

  return (
    <SettingsContext.Provider
      value={{
        snapshot,
        draft,
        dirty,
        saving,
        reloading,
        update,
        toggleTarget,
        toggleDropItem,
        addDropItems,
        resetToDefaults,
        discard,
        save,
        reload,
      }}
    >
      {children}
    </SettingsContext.Provider>
  )
}

/** 供“恢复默认”按钮判断是否已是默认值。 */
export function isDefaultConfig(snapshot: BotSnapshot, draft: BotConfig): boolean {
  return configKey(snapshot.defaults) === configKey(draft)
}
