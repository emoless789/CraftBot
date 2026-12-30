export type BotState =
  | "IDLE"
  | "SCANNING"
  | "PLANNING"
  | "EXECUTING"
  | "MINING"
  | "PICKING"
  | "RETREATING"
  | "FIGHTING"
  | "EATING"
  | "RESPAWNING"
  | "PORTAL"
  | "RECONNECTING"

export interface OreInfo {
  id: string
  displayName: string
}

export interface TargetInfo {
  x: number
  y: number
  z: number
  groupId: string
  displayName: string
  distance: number
}

export type DropMode = "blacklist" | "whitelist"

/** 受到伤害时的处理：continue 继续任务，stop 立即停止。 */
export type DamageAction = "continue" | "stop"

/** 背包里的一格物品（0–8 快捷栏、9–35 主背包）。 */
export interface InventoryItem {
  slot: number
  id: string
  name: string
  count: number
  /** 有耐久的物品（工具/武器/护甲）永远不丢。 */
  damageable: boolean
  /** 按当前已保存的清理规则是否会被扔掉。 */
  droppable: boolean
}

export interface PlayerInfo {
  x: number
  y: number
  z: number
  health: number
  maxHealth: number
  /** 饱食度（0–20，10 个鸡腿）。 */
  food: number
  saturation: number
  /** 快捷栏 0..8 与副手（左手）里可食用物品的总数。 */
  hotbarFood: number
  eating: boolean
  /** 非空物品格（按槽位顺序）。 */
  inventory: InventoryItem[]
  /** 36 格背包里的空格数。 */
  freeSlots: number
}

export interface CleanupInfo {
  active: boolean
  /** 本次（或最近一次）清理扔掉的组数。 */
  stacks: number
  /** 本次（或最近一次）清理扔掉的物品总数。 */
  items: number
}

export interface BotConfig {
  targets: string[]
  minDurabilityPercent: number
  /** 允许工具用到真正损坏为止（不再因耐久低于阈值停下）。 */
  allowToolBreak: boolean
  /** 工具不够用时（耐久不足或已坏）是否自动从背包换一把备用工具进快捷栏。 */
  toolSwitch: boolean
  collectDrops: boolean
  autoExplore: boolean
  exploreStrategy: "surface" | "tunnel"
  maxExploreDistance: number
  /** 到达最大探索距离后是否以当前位置重新起算继续探索（7×24 连续运行）。 */
  continueAtExploreLimit: boolean
  allowBridge: boolean
  allowPillar: boolean
  scanTimeBudgetMs: number
  autoFight: boolean
  damageAction: DamageAction
  fightRange: number
  minHealthPercent: number
  /** 死亡后是否自动复活并继续任务。 */
  autoRespawn: boolean
  /** 复活点和任务所在维度不同（例如在地狱挖矿时死了、重生在主世界）时，是否自动找传送门传送回去继续任务。 */
  autoPortal: boolean
  /** 非预期断线（服务器重启/网络抖动/被踢出）后是否自动重新连接原服务器并继续任务。 */
  autoReconnect: boolean
  autoEat: boolean
  eatThreshold: number
  autoDrop: boolean
  dropMode: DropMode
  dropItems: string[]
}

export interface Limits {
  minScanBudgetMs: number
  maxScanBudgetMs: number
  maxDurabilityPercent: number
  minExploreDistance: number
  maxExploreDistance: number
  minFightRange: number
  maxFightRange: number
  maxMinHealthPercent: number
  minEatThreshold: number
  maxEatThreshold: number
  maxDropItems: number
  /** 自动复活的死亡循环保护：窗口秒数内连续死亡达到该次数就停止。 */
  respawnLoopMaxDeaths: number
  respawnLoopWindowSeconds: number
}

/** 扫描阶段的实时进度（仅 state === "SCANNING" 时非空）。progress 为 0–1。 */
export interface ScanProgress {
  progress: number
  scanned: number
  total: number
  unloaded: number
  found: number
}

/** 路线执行阶段的实时进度（仅 state === "EXECUTING" 且已有路线时非空）。progress 为 0–1。 */
export interface TravelProgress {
  /** 这一趟路线的目标类型：target（前往目标矿石）/ approach（分段接近）/ explore（向外探索）/ pickup（走向掉落物）/ portal（走向传送门或找门探索）。 */
  kind: "target" | "approach" | "explore" | "pickup" | "portal" | (string & {})
  progress: number
}

/** 机器人发布的一次性提醒（如缺少工具）；id 递增，前端按 id 去重后弹 Toast。 */
export interface BotNotice {
  id: number
  /** 提醒类型：目前只有 "missing_tool"（快捷栏里没有能挖目标矿石的工具）。 */
  kind: string
  /** 英文原因文本（与聊天栏提示相同）。 */
  message: string
}

export interface BotSnapshot {
  version: string
  inWorld: boolean
  paused: boolean
  state: BotState
  busy: boolean
  exploring: boolean
  progress: string
  scan: ScanProgress | null
  travel: TravelProgress | null
  lastSummary: string
  notice: BotNotice | null
  minedCount: number
  activeOres: string[]
  currentTarget: TargetInfo | null
  player: PlayerInfo | null
  targets: TargetInfo[]
  targetCount: number
  cleanup: CleanupInfo
  config: BotConfig
  defaults: BotConfig
  ores: OreInfo[]
  limits: Limits
  configPath: string
  port: number
}

export interface ActionResponse {
  ok: true
  message: string
}

export interface ConfigResponse {
  ok: true
  config: BotConfig
  configPath: string
  defaults: BotConfig
}
