import type { BotConfig, BotState } from "./types"
import type { Locale, MessageKey, Translate } from "./i18n"

export interface StateMeta {
  /** 管线步骤下标；-1 表示不在管线里（空闲 / 战斗 / 撤离） */
  step: number
  /** 是否属于战斗/撤离这类打断挖矿的状态 */
  alert: boolean
}

/** 状态的纯结构信息；显示用的名称和提示在 i18n 词典的 state.<STATE>.label / .hint。 */
export const STATE_META: Record<BotState, StateMeta> = {
  IDLE: { step: -1, alert: false },
  SCANNING: { step: 0, alert: false },
  PLANNING: { step: 1, alert: false },
  EXECUTING: { step: 2, alert: false },
  MINING: { step: 3, alert: false },
  PICKING: { step: 4, alert: false },
  FIGHTING: { step: -1, alert: true },
  RETREATING: { step: -1, alert: true },
  EATING: { step: -1, alert: false },
  RESPAWNING: { step: -1, alert: true },
  PORTAL: { step: -1, alert: false },
  RECONNECTING: { step: -1, alert: true },
}

export const PIPELINE_STEPS = [
  { key: "SCANNING", labelKey: "pipeline.step.SCANNING" },
  { key: "PLANNING", labelKey: "pipeline.step.PLANNING" },
  { key: "EXECUTING", labelKey: "pipeline.step.EXECUTING" },
  { key: "MINING", labelKey: "pipeline.step.MINING" },
  { key: "PICKING", labelKey: "pipeline.step.PICKING" },
] as const satisfies readonly { key: BotState; labelKey: MessageKey }[]

const ORE_COLORS: Record<string, string> = {
  coal: "#a1a1aa",
  iron: "#e8c9ad",
  copper: "#f08a5d",
  gold: "#facc15",
  redstone: "#fb4b5f",
  lapis: "#4f7df7",
  diamond: "#22d3ee",
  emerald: "#34d399",
  quartz: "#f1ece1",
  ancient_debris: "#b08d7a",
}

export function oreColor(id: string): string {
  return ORE_COLORS[id] ?? "#94a3b8"
}

/** 矿石选择按钮里的短名字：英文窄列里用缩写，中文直接用完整名称。 */
const ORE_SHORT_EN: Record<string, MessageKey> = {
  lapis: "oreShort.lapis",
  quartz: "oreShort.quartz",
  ancient_debris: "oreShort.ancient_debris",
}

export function shortOreName(t: Translate, locale: Locale, ore: { id: string; displayName: string }): string {
  if (locale !== "en") return oreName(t, ore)
  const key = ORE_SHORT_EN[ore.id]
  return key ? t(key) : oreName(t, ore)
}

/** 矿石的本地化显示名（id 未收录时回退到服务端的 displayName）。 */
export function oreName(t: Translate, ore: { id: string; displayName: string }): string {
  const key = `ore.${ore.id}` as MessageKey
  const translated = t(key)
  // t() 对不存在的键原样返回键名
  return translated === key ? ore.displayName : translated
}

/** 移动进度卡片上这一趟路线的名称（kind 未收录时回退到“前往目标”）。 */
const TRAVEL_KEYS: Record<string, MessageKey> = {
  target: "travel.target",
  approach: "travel.approach",
  explore: "travel.explore",
  pickup: "travel.pickup",
  portal: "travel.portal",
}

export function travelLabel(t: Translate, kind: string): string {
  const key = TRAVEL_KEYS[kind]
  return key ? t(key) : t("travel.target")
}

export function formatDistance(distance: number): string {
  return distance >= 100 ? `${Math.round(distance)} m` : `${distance.toFixed(1)} m`
}

export function formatCoords(x: number, y: number, z: number): string {
  return `${x}, ${y}, ${z}`
}

export function errorMessage(error: unknown): string {
  if (error instanceof Error) return error.message
  return String(error)
}

/** 配置的规范键：用于判断草稿是否有未保存修改（与服务端返回的键顺序无关）。 */
export function configKey(config: BotConfig): string {
  return JSON.stringify([
    [...config.targets].sort(),
    config.minDurabilityPercent,
    config.allowToolBreak,
    config.toolSwitch,
    config.collectDrops,
    config.autoExplore,
    config.exploreStrategy,
    config.maxExploreDistance,
    config.continueAtExploreLimit,
    config.allowBridge,
    config.allowPillar,
    config.scanTimeBudgetMs,
    config.autoFight,
    config.damageAction,
    config.fightRange,
    config.minHealthPercent,
    config.autoRespawn,
    config.autoPortal,
    config.autoReconnect,
    config.autoEat,
    config.eatThreshold,
    config.autoDrop,
    config.dropMode,
    [...config.dropItems].sort(),
  ])
}

/** 把用户输入的物品 id 规整成小写、带命名空间的 `namespace:path` 形式；格式不对返回 null（与后端 DropRules 一致）。 */
export function normalizeItemId(raw: string): string | null {
  let id = raw.trim().toLowerCase()
  if (!id) return null
  if (!id.includes(":")) id = `minecraft:${id}`
  return /^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id) ? id : null
}

/** 物品 id 的短名字：去掉 `minecraft:` 命名空间。 */
export function shortItemId(id: string): string {
  const index = id.indexOf(":")
  return index >= 0 ? id.slice(index + 1) : id
}

/** “Add common junk”按钮 + 新配置的默认丢弃列表：常见杂物（与后端 DropRules.COMMON_JUNK 一致）。 */
export const COMMON_JUNK_ITEMS: string[] = [
  "minecraft:cobblestone",
  "minecraft:cobbled_deepslate",
  "minecraft:deepslate",
  "minecraft:stone",
  "minecraft:dirt",
  "minecraft:coarse_dirt",
  "minecraft:gravel",
  "minecraft:sand",
  "minecraft:red_sand",
  "minecraft:andesite",
  "minecraft:diorite",
  "minecraft:granite",
  "minecraft:tuff",
  "minecraft:calcite",
  "minecraft:netherrack",
  "minecraft:basalt",
  "minecraft:blackstone",
]

/** 只取路径最后一段（craftbot.json）。 */
export function fileName(path: string): string {
  const parts = path.split(/[\\/]/)
  return parts[parts.length - 1] || path
}
