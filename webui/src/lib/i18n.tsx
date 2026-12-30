import { createContext, useContext, useEffect, useMemo, useState, type ReactNode } from "react"

export const LOCALES = ["en", "zh"] as const
export type Locale = (typeof LOCALES)[number]

/** 英文是基准词典，其余语言必须提供完全相同的键（zh 用 Record<MessageKey, string> 约束）。 */
const en = {
  // 启动 / 连接
  "boot.title": "Connecting to CraftBot…",
  "boot.desc":
    "Waiting for the local game service at 127.0.0.1. Make sure Minecraft is running with CraftBot installed.",

  // 无世界横幅
  "world.title": "No world detected",
  "world.desc":
    "Join a singleplayer world or a server — live status and mining controls appear here as soon as you spawn.",

  // 侧边栏导航
  "nav.title": "Navigation",
  "nav.toggle": "Toggle sidebar",
  "nav.group.control": "Control",
  "nav.group.settings": "Settings",
  "nav.overview": "Overview",
  "nav.mining": "Mining run",
  "nav.targets": "Targets",
  "nav.settings.mining": "Mining",
  "nav.settings.explore": "Exploration",
  "nav.settings.combat": "Combat",
  "nav.settings.autoEat": "Auto eat",
  "nav.settings.autoClean": "Auto clean",
  "nav.settings.system": "System",
  "nav.footer.address": "127.0.0.1:{port}",

  // 页面标题（顶栏）
  "page.overview": "Overview",
  "page.mining": "Mining run",
  "page.targets": "Targets",
  "page.settings-mining": "Mining settings",
  "page.settings-explore": "Exploration settings",
  "page.settings-combat": "Combat settings",
  "page.settings-auto-eat": "Auto eat settings",
  "page.settings-auto-clean": "Auto clean settings",
  "page.settings-system": "System",

  // 顶栏
  "header.connection.live": "Live",
  "header.connection.connecting": "Connecting",
  "header.connection.offline": "Reconnecting",
  "header.hunger": "Hunger",
  "header.theme": "Theme",
  "header.theme.system": "System",
  "header.theme.light": "Light",
  "header.theme.dark": "Dark",
  "header.language": "Language",
  "header.language.en": "English",
  "header.language.zh": "简体中文",

  // 玩家状态（总览页）
  "player.title": "Player",
  "player.desc": "Live health, hunger and position of your character.",
  "player.health": "Health",
  "player.healthHint": "{percent}% of max health",
  "player.lowHealth": "Low health — the bot backs off to recover",
  "player.hunger": "Hunger",
  "player.saturation": "Saturation {value}",
  "player.position": "Position",
  "player.exact": "Exact {x}, {y}, {z}",
  "player.hotbarFood": "Hotbar / offhand food",
  "player.hotbarHint": "Edible items ready to eat",
  "player.hotbarHintEmpty": "No edible food in the hotbar or offhand",
  "player.eating": "Eating",
  "player.empty.title": "No player detected",
  "player.empty.desc":
    "Join a world and your health, hunger and position appear here as soon as you spawn.",

  // 机器人状态
  "state.IDLE.label": "Idle",
  "state.IDLE.hint": "Waiting for orders",
  "state.SCANNING.label": "Scanning",
  "state.SCANNING.hint": "Sweeping every loaded chunk, any height",
  "state.PLANNING.label": "Planning",
  "state.PLANNING.hint": "Searching for a safe route",
  "state.EXECUTING.label": "On the move",
  "state.EXECUTING.hint": "Following the route",
  "state.MINING.label": "Mining",
  "state.MINING.hint": "Breaking the target ore",
  "state.PICKING.label": "Collecting",
  "state.PICKING.hint": "Chasing the dropped items",
  "state.FIGHTING.label": "Fighting",
  "state.FIGHTING.hint": "Hostile nearby — combat override",
  "state.RETREATING.label": "Retreating",
  "state.RETREATING.hint": "Low health — backing off to recover",
  "state.EATING.label": "Eating",
  "state.EATING.hint": "Hungry — eating food from the hotbar or offhand",
  "state.RESPAWNING.label": "Respawning",
  "state.RESPAWNING.hint": "Died — respawning and resuming the task",
  "state.RECONNECTING.label": "Reconnecting",
  "state.RECONNECTING.hint": "Connection to the server was lost — reconnecting and resuming the task",
  "state.PORTAL.label": "Using portal",
  "state.PORTAL.hint": "Finding a portal and travelling back to where the task was running",
  "state.exploring.label": "Exploring",
  "state.exploring.hint": "Pushing outward to find fresh ore",
  "state.starting": "Starting",

  // 总览 / 任务流程
  "overview.mined": "ores mined",
  "overview.statusIdle": "Idle. Pick ores and press Start mining.",
  "overview.statusNoWorld": "Waiting for a world…",
  "overview.badge.explore": "Auto-explore",
  "overview.badge.paused": "Game paused",
  "scan.title": "Scanning chunks",
  "scan.chunks": "{scanned} / {total} chunks",
  "scan.unloaded": "{count} unloaded",
  "scan.found": "{count} targets found",
  "travel.target": "Moving to target",
  "travel.approach": "Approaching target",
  "travel.explore": "Exploring",
  "travel.pickup": "Moving to drops",
  "travel.portal": "Moving to portal",
  "pipeline.title": "Run pipeline",
  "pipeline.runningForOne": "Running for {count} ore",
  "pipeline.runningForOther": "Running for {count} ores",
  "pipeline.step.SCANNING": "Scan",
  "pipeline.step.PLANNING": "Plan",
  "pipeline.step.EXECUTING": "Travel",
  "pipeline.step.MINING": "Mine",
  "pipeline.step.PICKING": "Collect",

  // 挖矿任务
  "launch.title": "Launch a run",
  "launch.desc":
    "Pick ores for this run only, or leave the selection empty to use the target ores from settings.",
  "launch.usesDefaults": "Nothing picked — Start uses the settings targets ({ores}).",
  "launch.selectedOne": "{count} ore selected for this run.",
  "launch.selectedOther": "{count} ores selected for this run.",
  "launch.selectAll": "Select all",
  "launch.clear": "Clear",
  "launch.start": "Start mining",
  "launch.restart": "Restart run",
  "launch.stop": "Stop",
  "launch.eatNow": "Eat now",
  "launch.eatTooltipOk": "Eat from the hotbar or offhand now (works while idle or mid-run)",
  "launch.eatTooltipNone": "No edible food in the hotbar or offhand",
  "launch.cleanNow": "Clean now",
  "launch.cleanTooltipOk": "Drop items that match the saved cleanup rule right now (works while idle or mid-run)",
  "launch.cleanTooltipNone": "Nothing in your inventory matches the saved cleanup rule",
  "launch.noWorld": "Join a world to start a run — settings can be edited right now.",
  "launch.hotbarFood": "Hotbar / offhand food: {count}",
  "launch.hotbarFoodHint":
    " — put edible food in hotbar slots 1–9 or the offhand (the bot does not move items from the inventory).",
  "launch.currentTargets": "Current run targets: {ores}",

  // 提示消息
  "toast.restarted": "Run restarted",
  "toast.started": "Mining started",
  "toast.startFailed": "Couldn't start mining",
  "toast.eating": "Eating",
  "toast.eatFailed": "Couldn't eat",
  "toast.cleaning": "Cleaning inventory",
  "toast.cleanFailed": "Couldn't clean inventory",
  "toast.invalidItemId": "Invalid item id (expected something like minecraft:dirt)",
  "toast.stopped": "Bot stopped",
  "toast.stopFailed": "Couldn't stop the bot",
  "toast.runComplete": "Run complete",
  "toast.runEnded": "Run ended",
  "toast.missingTool": "Missing tool",
  "toast.dismiss": "Dismiss",

  // 矿石名称
  "ore.coal": "Coal",
  "ore.iron": "Iron",
  "ore.copper": "Copper",
  "ore.gold": "Gold",
  "ore.redstone": "Redstone",
  "ore.lapis": "Lapis Lazuli",
  "ore.diamond": "Diamond",
  "ore.emerald": "Emerald",
  "ore.quartz": "Nether Quartz",
  "ore.ancient_debris": "Ancient Debris",
  "oreShort.lapis": "Lapis",
  "oreShort.quartz": "Quartz",
  "oreShort.ancient_debris": "Debris",

  // 目标列表
  "targets.title": "Targets",
  "targets.desc": "Closest matching ores across every loaded chunk, nearest first.",
  "targets.found": "{count} found",
  "targets.current": "Current target",
  "targets.empty.noWorld.title": "No world yet",
  "targets.empty.noWorld.desc": "Join a world and the scanner will fill this list with nearby ore.",
  "targets.empty.busy.title": "No targets in the loaded chunks yet",
  "targets.empty.busy.desc":
    "The scanner is still sweeping, or the bot is exploring outward for fresh ore.",
  "targets.empty.idle.title": "No scanned targets",
  "targets.empty.idle.desc": "Start a run to scan every loaded chunk for your target ores.",
  "targets.moreOne": "…and {count} more candidate",
  "targets.moreOther": "…and {count} more candidates",

  // 设置：通用
  "settings.savedTo": "Saved to {file} · active runs pick up changes right after saving.",
  "settings.unsaved": "Unsaved",
  "settings.unsavedHint": "You have unsaved changes",
  "settings.allSaved": "All changes saved",
  "settings.defaults": "Defaults",
  "settings.discard": "Discard",
  "settings.save": "Save changes",
  "settings.saving": "Saving",
  "toast.saved": "Settings saved",
  "toast.savedDesc": "Written to {file}",
  "toast.saveFailed": "Couldn't save settings",
  "toast.keepOneTarget": "Keep at least one target ore",
  "toast.reloaded": "Bot classes reloaded",
  "toast.reloadedDesc": "The next run uses the new code.",
  "toast.reloadFailed": "Reload failed",

  // 设置：挖矿
  "settings.mining.title": "Mining",
  "settings.mining.desc": "Target ores and tool handling.",
  "settings.mining.targetOres": "Target ores",
  "settings.mining.enabled": "{enabled} of {total} enabled",
  "settings.mining.targetsHint":
    "Default targets for runs started without picking ores in Launch a run.",
  "settings.mining.durability": "Durability stop",
  "settings.mining.durabilityHint":
    "Stop before the tool breaks, when its remaining durability drops below this.",
  "settings.mining.allowBreak": "Allow tools to break",
  "settings.mining.allowBreakHint":
    "Keep using a tool until it actually breaks instead of stopping at the durability limit. Pair with tool switch to carry on with a spare.",
  "settings.mining.toolSwitch": "Auto switch tools",
  "settings.mining.toolSwitchHint":
    "When the tool in use is worn out or broken, swap in a usable spare from the inventory. Stops only when no spare is left.",
  "settings.mining.collectDrops": "Collect drops",
  "settings.mining.collectDropsHint": "Walk over to pick up the items dropped by mined ores.",

  // 设置：探索
  "settings.explore.title": "Exploration",
  "settings.explore.desc": "What the bot does when no target ore is left in the loaded chunks.",
  "settings.explore.auto": "Auto explore",
  "settings.explore.autoHint":
    "When no target ore is left in the loaded chunks, travel outward to find fresh ore.",
  "settings.explore.strategy": "Explore strategy",
  "settings.explore.surface": "Surface",
  "settings.explore.surfaceHint": "Roam over land and around obstacles",
  "settings.explore.tunnel": "Tunnel",
  "settings.explore.tunnelHint": "Push forward carving mine shafts",
  "settings.explore.maxDistance": "Max explore distance",
  "settings.explore.continue": "Keep exploring past the limit",
  "settings.explore.continueHint":
    "When the max distance is reached, start counting again from here instead of stopping, so long runs keep going.",
  "settings.explore.maxDistanceHint":
    "Stop exploring once the bot is this far (horizontally) from where exploration started.",
  "settings.explore.blocks": "{value} blocks",
  "settings.explore.bridge": "Allow bridging",
  "settings.explore.bridgeHint": "Place blocks to bridge gaps and lava.",
  "settings.explore.pillar": "Allow pillaring",
  "settings.explore.pillarHint": "Jump and pillar upward to reach higher spots.",

  // 设置：战斗
  "settings.combat.title": "Combat",
  "settings.combat.desc": "How the bot reacts to hostile mobs.",
  "settings.combat.autoFight": "Auto fight",
  "settings.combat.autoFightHint": "Pause mining to fight hostile mobs in sight.",
  "settings.combat.onDamage": "When damaged",
  "settings.combat.onDamageContinue": "Continue task",
  "settings.combat.onDamageContinueHint":
    "Keep going after taking damage. With Auto fight on, hostile mobs are fought back first; low health still triggers the retreat.",
  "settings.combat.onDamageStop": "Stop task",
  "settings.combat.onDamageStopHint":
    "Stop the bot as soon as it takes any damage (\"Took damage, stopping\").",
  "settings.combat.range": "Fight range",
  "settings.combat.rangeHint": "Hostile mobs that come this close and are visible get engaged first.",
  "settings.combat.minHealth": "Min health",
  "settings.combat.minHealthHintAuto":
    "Below this health the bot retreats, eats or waits to regenerate, then resumes.",
  "settings.combat.minHealthHintOff": "Below this health the bot stops immediately.",
  "settings.combat.autoRespawn": "Auto respawn",
  "settings.combat.autoRespawnHint":
    "When the bot dies (any cause), respawn automatically and continue the task. Stops after {max} deaths within {seconds} seconds.",
  "settings.combat.autoPortal": "Auto portal return",
  "settings.combat.autoPortalHint":
    "After respawning in a different dimension (e.g. died in the Nether, respawned in the Overworld), find a Nether portal, step into it and resume the task where it was running.",

  // 设置：自动进食
  "settings.eat.title": "Auto eat",
  "settings.eat.desc": "Keep hunger up so the bot can heal and sprint.",
  "settings.eat.auto": "Auto eat",
  "settings.eat.autoHint":
    "When hunger drops to the threshold, pause and eat normal food from the hotbar or offhand. Golden apples are kept for low-health emergencies.",
  "settings.eat.threshold": "Eat at hunger",
  "settings.eat.thresholdHint":
    "Eat automatically when the hunger bar (0–20) is at or below this value.",

  // 设置：自动清理
  "settings.clean.title": "Auto clean",
  "settings.clean.desc": "Drop junk from your inventory with a blacklist or whitelist rule.",
  "settings.clean.cleanNow": "Clean now",
  "settings.clean.cleanNowHint":
    "Drop matching items right away using the saved rule. Works while idle or mid-run without interrupting the bot.",
  "settings.clean.cleanNowButton": "Clean now",
  "settings.clean.cleaningButton": "Cleaning",
  "settings.clean.lastPass": "Last pass: dropped {stacks} stack(s), {items} item(s)",
  "settings.clean.auto": "Auto clean",
  "settings.clean.autoHint":
    "When the inventory is full during a run, drop matching items in the background instead of stopping with \"Inventory full\".",
  "settings.clean.mode": "Rule mode",
  "settings.clean.blacklist": "Blacklist",
  "settings.clean.blacklistHint": "Drop the listed item types; keep everything else.",
  "settings.clean.whitelist": "Whitelist",
  "settings.clean.whitelistHint":
    "Keep only the listed item types; drop everything else. Tools and armor (items with durability) are never dropped.",
  "settings.clean.list": "Drop list",
  "settings.clean.keepList": "Keep list",
  "settings.clean.listCount": "{count} item type(s) listed",
  "settings.clean.emptyBlacklist": "No items listed — nothing will be dropped.",
  "settings.clean.emptyWhitelist":
    "Whitelist is empty — every item without durability will be dropped, including ores and food.",
  "settings.clean.addPlaceholder": "Item id, e.g. minecraft:dirt",
  "settings.clean.add": "Add",
  "settings.clean.addJunk": "Add common junk",
  "settings.clean.remove": "Remove {name}",
  "settings.clean.inventory": "Your inventory",
  "settings.clean.inventorySummary": "{used} / 36 slots used · {droppable} item type(s) will be dropped",
  "settings.clean.inventoryHint":
    "Click an item to add or remove it from the list. Badges show what the draft rule does right now.",
  "settings.clean.noWorld": "Join a world to see your inventory.",
  "settings.clean.emptyInventory": "Your inventory is empty.",
  "settings.clean.badge.protected": "Protected",
  "settings.clean.badge.drop": "Will drop",
  "settings.clean.badge.keep": "Keep",
  "settings.clean.protectedHint": "Tools, weapons and armor (items with durability) are never dropped.",
  "settings.clean.bridgingHint":
    "Bridging and pillaring consume placeable blocks from your hotbar — make sure you keep at least one stack if you rely on them.",

  // 设置：系统
  "settings.system.title": "System",
  "settings.system.desc": "Scanning performance, hot reload and connection details.",
  "settings.system.scanBudget": "Scan budget",
  "settings.system.reconnect": "Auto reconnect",
  "settings.system.reconnectHint":
    "If the server drops the connection (restart, network blip, kick), reconnect to it after a short back-off and resume the task. Quitting to the menu yourself never reconnects.",
  "settings.system.scanBudgetHint": "Time slice per game tick spent sweeping chunks for ores.",
  "settings.system.ms": "{value} ms",
  "settings.system.reload": "Hot reload bot classes",
  "settings.system.reloadHint":
    "Recompile, then reload the bot without restarting Minecraft. Same as {cmd}.",
  "settings.system.reloadButton": "Reload",
  "settings.system.reloading": "Reloading",
  "settings.system.info.webui": "Web UI",
  "settings.system.info.version": "CraftBot",
  "settings.system.info.scanRange": "Scan range",
  "settings.system.info.scanRangeValue": "All loaded chunks · any height",
  "settings.system.info.configFile": "Config file",

  // 页脚
  "footer.line": "CraftBot v{version} · local only at 127.0.0.1:{port}",
} as const

export type MessageKey = keyof typeof en

const zh: Record<MessageKey, string> = {
  "boot.title": "正在连接 CraftBot…",
  "boot.desc": "正在等待本机 127.0.0.1 上的游戏服务。请确认 Minecraft 已启动并安装了 CraftBot。",

  "world.title": "未检测到世界",
  "world.desc": "进入单人世界或服务器后，实时状态与挖矿控制会立即出现在这里。",

  "nav.title": "导航",
  "nav.toggle": "切换侧边栏",
  "nav.group.control": "控制",
  "nav.group.settings": "设置",
  "nav.overview": "总览",
  "nav.mining": "挖矿任务",
  "nav.targets": "目标列表",
  "nav.settings.mining": "挖矿",
  "nav.settings.explore": "探索",
  "nav.settings.combat": "战斗",
  "nav.settings.autoEat": "自动进食",
  "nav.settings.autoClean": "自动清理",
  "nav.settings.system": "系统",
  "nav.footer.address": "127.0.0.1:{port}",

  "page.overview": "总览",
  "page.mining": "挖矿任务",
  "page.targets": "目标列表",
  "page.settings-mining": "挖矿设置",
  "page.settings-explore": "探索设置",
  "page.settings-combat": "战斗设置",
  "page.settings-auto-eat": "自动进食设置",
  "page.settings-auto-clean": "自动清理设置",
  "page.settings-system": "系统",

  "header.connection.live": "实时",
  "header.connection.connecting": "连接中",
  "header.connection.offline": "重连中",
  "header.hunger": "饱食度",
  "header.theme": "主题",
  "header.theme.system": "跟随系统",
  "header.theme.light": "浅色",
  "header.theme.dark": "深色",
  "header.language": "语言",
  "header.language.en": "English",
  "header.language.zh": "简体中文",

  // 玩家状态（总览页）
  "player.title": "玩家状态",
  "player.desc": "角色的实时生命值、饥饿值与坐标。",
  "player.health": "生命值",
  "player.healthHint": "占最大生命值的 {percent}%",
  "player.lowHealth": "生命值偏低 — 机器人会先撤离恢复",
  "player.hunger": "饥饿值",
  "player.saturation": "饱和度 {value}",
  "player.position": "坐标",
  "player.exact": "精确 {x}, {y}, {z}",
  "player.hotbarFood": "快捷栏 / 副手食物",
  "player.hotbarHint": "可立即食用的食物数量",
  "player.hotbarHintEmpty": "快捷栏和副手里没有可食用的食物",
  "player.eating": "进食中",
  "player.empty.title": "未检测到玩家",
  "player.empty.desc": "进入世界后，角色的生命值、饥饿值与坐标会立即显示在这里。",

  "state.IDLE.label": "空闲",
  "state.IDLE.hint": "等待指令",
  "state.SCANNING.label": "扫描中",
  "state.SCANNING.hint": "正在扫描所有已加载区块，不限高度",
  "state.PLANNING.label": "规划路径",
  "state.PLANNING.hint": "正在寻找安全路线",
  "state.EXECUTING.label": "移动中",
  "state.EXECUTING.hint": "正在沿路线前进",
  "state.MINING.label": "挖掘中",
  "state.MINING.hint": "正在破坏目标矿石",
  "state.PICKING.label": "拾取中",
  "state.PICKING.hint": "正在追向掉落物",
  "state.FIGHTING.label": "战斗中",
  "state.FIGHTING.hint": "附近有敌对生物 — 切换为战斗",
  "state.RETREATING.label": "撤退中",
  "state.RETREATING.hint": "生命值过低 — 后撤恢复",
  "state.EATING.label": "进食中",
  "state.EATING.hint": "饥饿 — 正在吃快捷栏或副手里的食物",
  "state.RESPAWNING.label": "复活中",
  "state.RESPAWNING.hint": "已死亡 — 正在复活并继续任务",
  "state.RECONNECTING.label": "重新连接中",
  "state.RECONNECTING.hint": "与服务器的连接断开了 — 正在重新连接并继续任务",
  "state.PORTAL.label": "传送门返回",
  "state.PORTAL.hint": "正在寻找传送门并传送回任务所在维度",
  "state.exploring.label": "探索中",
  "state.exploring.hint": "正在向外推进寻找新的矿石",
  "state.starting": "启动中",

  "overview.mined": "已挖矿石",
  "overview.statusIdle": "空闲中。挑选矿石并点击「开始挖矿」。",
  "overview.statusNoWorld": "等待进入世界…",
  "overview.badge.explore": "自动探索",
  "overview.badge.paused": "游戏已暂停",
  "scan.title": "正在扫描区块",
  "scan.chunks": "{scanned} / {total} 个区块",
  "scan.unloaded": "{count} 个未加载",
  "scan.found": "已找到 {count} 个目标",
  "travel.target": "正在前往目标",
  "travel.approach": "正在接近目标",
  "travel.explore": "正在探索",
  "travel.pickup": "正在前往掉落物",
  "travel.portal": "正在前往传送门",
  "pipeline.title": "任务流程",
  "pipeline.runningForOne": "正在挖 {count} 种矿石",
  "pipeline.runningForOther": "正在挖 {count} 种矿石",
  "pipeline.step.SCANNING": "扫描",
  "pipeline.step.PLANNING": "规划",
  "pipeline.step.EXECUTING": "移动",
  "pipeline.step.MINING": "挖掘",
  "pipeline.step.PICKING": "拾取",

  "launch.title": "开始一次挖矿",
  "launch.desc": "只为本次任务挑选矿石；不选则使用设置里的目标矿石。",
  "launch.usesDefaults": "未挑选矿石 — 开始后将使用设置中的目标矿石（{ores}）。",
  "launch.selectedOne": "本次任务已选 {count} 种矿石。",
  "launch.selectedOther": "本次任务已选 {count} 种矿石。",
  "launch.selectAll": "全选",
  "launch.clear": "清空",
  "launch.start": "开始挖矿",
  "launch.restart": "重新开始",
  "launch.stop": "停止",
  "launch.eatNow": "立即进食",
  "launch.eatTooltipOk": "立即吃快捷栏或副手里的食物（空闲或任务中均可使用）",
  "launch.eatTooltipNone": "快捷栏和副手里没有可吃的食物",
  "launch.cleanNow": "立即清理",
  "launch.cleanTooltipOk": "立即按已保存的清理规则扔掉背包里匹配的物品（空闲或任务中均可使用）",
  "launch.cleanTooltipNone": "背包里没有符合已保存清理规则的物品",
  "launch.noWorld": "进入世界后才能开始任务 — 现在可以先修改设置。",
  "launch.hotbarFood": "快捷栏 / 副手食物：{count}",
  "launch.hotbarFoodHint": " — 请把可吃的食物放进快捷栏第 1–9 格或副手（左手）（机器人不会从背包里搬运物品）。",
  "launch.currentTargets": "本次任务目标：{ores}",

  "toast.restarted": "任务已重新开始",
  "toast.started": "已开始挖矿",
  "toast.startFailed": "无法开始挖矿",
  "toast.eating": "正在进食",
  "toast.eatFailed": "无法进食",
  "toast.cleaning": "正在清理背包",
  "toast.cleanFailed": "无法清理背包",
  "toast.invalidItemId": "无效的物品 id（应类似 minecraft:dirt）",
  "toast.stopped": "机器人已停止",
  "toast.stopFailed": "无法停止机器人",
  "toast.runComplete": "任务完成",
  "toast.runEnded": "任务结束",
  "toast.missingTool": "缺少工具",
  "toast.dismiss": "关闭提示",

  "ore.coal": "煤炭",
  "ore.iron": "铁",
  "ore.copper": "铜",
  "ore.gold": "金",
  "ore.redstone": "红石",
  "ore.lapis": "青金石",
  "ore.diamond": "钻石",
  "ore.emerald": "绿宝石",
  "ore.quartz": "下界石英",
  "ore.ancient_debris": "远古残骸",
  "oreShort.lapis": "青金石",
  "oreShort.quartz": "下界石英",
  "oreShort.ancient_debris": "远古残骸",

  "targets.title": "目标列表",
  "targets.desc": "所有已加载区块中匹配的矿石，按距离由近到远排列。",
  "targets.found": "找到 {count} 个",
  "targets.current": "当前目标",
  "targets.empty.noWorld.title": "尚未进入世界",
  "targets.empty.noWorld.desc": "进入世界后，扫描器会把附近的矿石填入这个列表。",
  "targets.empty.busy.title": "已加载区块里还没有目标",
  "targets.empty.busy.desc": "扫描器还在扫描，或者机器人正在向外探索寻找新的矿石。",
  "targets.empty.idle.title": "还没有扫描到目标",
  "targets.empty.idle.desc": "开始任务后，将扫描所有已加载区块中的目标矿石。",
  "targets.moreOne": "…还有 {count} 个候选",
  "targets.moreOther": "…还有 {count} 个候选",

  "settings.savedTo": "保存到 {file} · 保存后正在运行的任务会立刻采用新设置。",
  "settings.unsaved": "未保存",
  "settings.unsavedHint": "有未保存的更改",
  "settings.allSaved": "所有更改已保存",
  "settings.defaults": "恢复默认",
  "settings.discard": "放弃更改",
  "settings.save": "保存更改",
  "settings.saving": "保存中",
  "toast.saved": "设置已保存",
  "toast.savedDesc": "已写入 {file}",
  "toast.saveFailed": "无法保存设置",
  "toast.keepOneTarget": "至少保留一种目标矿石",
  "toast.reloaded": "机器人已热重载",
  "toast.reloadedDesc": "下一次任务将使用新代码。",
  "toast.reloadFailed": "热重载失败",

  "settings.mining.title": "挖矿",
  "settings.mining.desc": "目标矿石与工具处理。",
  "settings.mining.targetOres": "目标矿石",
  "settings.mining.enabled": "已启用 {enabled} / {total}",
  "settings.mining.targetsHint": "在「挖矿任务」里没有挑选矿石时，默认使用这些目标。",
  "settings.mining.durability": "耐久停止阈值",
  "settings.mining.durabilityHint": "当工具剩余耐久低于该值时停止，避免工具损坏。",
  "settings.mining.allowBreak": "允许工具用坏",
  "settings.mining.allowBreakHint": "不再因耐久低于阈值停下，用到工具真正损坏为止。配合自动换工具可以接着用备用工具继续挖。",
  "settings.mining.toolSwitch": "自动切换工具",
  "settings.mining.toolSwitchHint": "当前工具耐久不够或已经坏了，就从背包里换一把能用的备用工具进快捷栏；没有备用工具才停下。",
  "settings.mining.collectDrops": "拾取掉落物",
  "settings.mining.collectDropsHint": "走过去拾取挖矿掉落的物品。",

  "settings.explore.title": "探索",
  "settings.explore.desc": "当已加载区块中没有目标矿石时的探索方式。",
  "settings.explore.auto": "自动探索",
  "settings.explore.autoHint": "当已加载区块里没有目标矿石时，向外探索寻找新的矿石。",
  "settings.explore.strategy": "探索策略",
  "settings.explore.surface": "地表",
  "settings.explore.surfaceHint": "在地表游走，绕开障碍",
  "settings.explore.tunnel": "坑道",
  "settings.explore.tunnelHint": "向前推进并开凿矿道",
  "settings.explore.maxDistance": "最大探索距离",
  "settings.explore.continue": "超过上限后继续探索",
  "settings.explore.continueHint": "到达最大探索距离时不停止，而是以当前位置重新起算继续探索，方便长时间连续运行。",
  "settings.explore.maxDistanceHint": "当机器人离探索起点的水平距离超过该值时停止探索。",
  "settings.explore.blocks": "{value} 格",
  "settings.explore.bridge": "允许搭桥",
  "settings.explore.bridgeHint": "放置方块搭桥跨过空隙和岩浆。",
  "settings.explore.pillar": "允许垫脚",
  "settings.explore.pillarHint": "边跳边往上垫方块，到达更高处。",

  "settings.combat.title": "战斗",
  "settings.combat.desc": "机器人面对敌对生物时的行为。",
  "settings.combat.autoFight": "自动战斗",
  "settings.combat.autoFightHint": "暂停挖矿，迎战视野内的敌对生物。",
  "settings.combat.onDamage": "受到伤害时",
  "settings.combat.onDamageContinue": "继续任务",
  "settings.combat.onDamageContinueHint":
    "掉血后继续执行当前任务；开启自动战斗时会先迎战附近的敌对生物，血量低于最低生命值时仍会撤离、回血。",
  "settings.combat.onDamageStop": "停止任务",
  "settings.combat.onDamageStopHint": "只要受到任何伤害就立即停止机器人（Took damage, stopping）。",
  "settings.combat.range": "战斗范围",
  "settings.combat.rangeHint": "进入该距离且在视野内的敌对生物会被优先迎战。",
  "settings.combat.minHealth": "最低生命值",
  "settings.combat.minHealthHintAuto": "生命值低于该值时，机器人会后撤、进食或等待回血，然后继续任务。",
  "settings.combat.minHealthHintOff": "生命值低于该值时立即停止机器人。",
  "settings.combat.autoRespawn": "自动复活",
  "settings.combat.autoRespawnHint":
    "机器人死亡（任何原因）后自动复活并继续当前任务；{seconds} 秒内连续死亡 {max} 次会停止。",
  "settings.combat.autoPortal": "自动传送门返回",
  "settings.combat.autoPortalHint":
    "复活后与任务所在维度不同（例如在地狱挖矿时死了、重生在主世界）时，自动寻找下界传送门走进去，传回任务所在维度继续任务。",

  "settings.eat.title": "自动进食",
  "settings.eat.desc": "保持饱食度，让机器人能够回血和疾跑。",
  "settings.eat.auto": "自动进食",
  "settings.eat.autoHint": "饱食度降到阈值时，暂停并吃快捷栏或副手里的普通食物。金苹果留给低血量应急。",
  "settings.eat.threshold": "进食饱食度阈值",
  "settings.eat.thresholdHint": "当饱食度（0–20）小于或等于该值时自动进食。",

  // 设置：自动清理
  "settings.clean.title": "自动清理",
  "settings.clean.desc": "用黑名单或白名单规则自动扔掉背包里的杂物。",
  "settings.clean.cleanNow": "立即清理",
  "settings.clean.cleanNowHint": "按已保存的规则立刻扔掉匹配的物品；空闲或挖矿中都能用，不会打断机器人。",
  "settings.clean.cleanNowButton": "立即清理",
  "settings.clean.cleaningButton": "清理中",
  "settings.clean.lastPass": "最近一次清理：扔掉 {stacks} 组，共 {items} 个",
  "settings.clean.auto": "自动清理",
  "settings.clean.autoHint": "运行中背包满了时，在后台逐组扔掉匹配的物品，而不是以 Inventory full 停下。",
  "settings.clean.mode": "规则模式",
  "settings.clean.blacklist": "黑名单",
  "settings.clean.blacklistHint": "扔掉列表里的物品种类，其余保留。",
  "settings.clean.whitelist": "白名单",
  "settings.clean.whitelistHint": "只保留列表里的物品种类，其余都扔掉；有耐久的工具、武器和护甲永不丢弃。",
  "settings.clean.list": "丢弃列表",
  "settings.clean.keepList": "保留列表",
  "settings.clean.listCount": "已列出 {count} 种物品",
  "settings.clean.emptyBlacklist": "列表为空 — 不会丢弃任何物品。",
  "settings.clean.emptyWhitelist": "白名单为空 — 所有无耐久的物品都会被扔掉（包括矿石和食物）。",
  "settings.clean.addPlaceholder": "物品 id，例如 minecraft:dirt",
  "settings.clean.add": "添加",
  "settings.clean.addJunk": "添加常见杂物",
  "settings.clean.remove": "移除 {name}",
  "settings.clean.inventory": "当前背包",
  "settings.clean.inventorySummary": "已占用 {used} / 36 格 · 将扔掉 {droppable} 种物品",
  "settings.clean.inventoryHint": "点击物品可把它加入或移出列表；徽章表示当前草稿规则下的处理结果。",
  "settings.clean.noWorld": "进入世界后显示当前背包。",
  "settings.clean.emptyInventory": "背包是空的。",
  "settings.clean.badge.protected": "受保护",
  "settings.clean.badge.drop": "将丢弃",
  "settings.clean.badge.keep": "保留",
  "settings.clean.protectedHint": "有耐久的工具、武器和护甲永远不会被丢弃。",
  "settings.clean.bridgingHint": "搭桥和垫脚会消耗快捷栏里的可放置方块 — 如果需要，请至少保留一组不要列入清理列表。",

  "settings.system.title": "系统",
  "settings.system.desc": "扫描性能、热重载与连接信息。",
  "settings.system.scanBudget": "扫描耗时预算",
  "settings.system.reconnect": "断线自动重连",
  "settings.system.reconnectHint": "服务器断开连接（重启、网络抖动、被踢出）后，按短暂退避时间重新连接原服务器并继续任务。自己退出到菜单不会重连。",
  "settings.system.scanBudgetHint": "每个游戏刻用于扫描区块矿石的时间片。",
  "settings.system.ms": "{value} 毫秒",
  "settings.system.reload": "热重载机器人类",
  "settings.system.reloadHint": "重新编译后无需重启 Minecraft 即可重载机器人，等同于 {cmd}。",
  "settings.system.reloadButton": "重载",
  "settings.system.reloading": "重载中",
  "settings.system.info.webui": "Web UI",
  "settings.system.info.version": "CraftBot",
  "settings.system.info.scanRange": "扫描范围",
  "settings.system.info.scanRangeValue": "所有已加载区块 · 不限高度",
  "settings.system.info.configFile": "配置文件",

  "footer.line": "CraftBot v{version} · 仅本机 127.0.0.1:{port}",
}

const MESSAGES: Record<Locale, Record<MessageKey, string>> = { en, zh }

/** localStorage 键名，index.html 首帧脚本也读同一个键。 */
const STORAGE_KEY = "craftbot-locale"

function detectLocale(): Locale {
  try {
    const stored = localStorage.getItem(STORAGE_KEY)
    if (stored === "en" || stored === "zh") return stored
  } catch {
    // localStorage 不可用时按浏览器语言判断
  }
  const language = typeof navigator === "undefined" ? "en" : navigator.language
  return language.toLowerCase().startsWith("zh") ? "zh" : "en"
}

export type TranslateVars = Record<string, string | number>
export type Translate = (key: MessageKey, vars?: TranslateVars) => string

export function translate(locale: Locale, key: MessageKey, vars?: TranslateVars): string {
  let text: string = MESSAGES[locale][key] ?? en[key] ?? key
  if (vars) {
    for (const [name, value] of Object.entries(vars)) {
      text = text.replaceAll(`{${name}}`, String(value))
    }
  }
  return text
}

interface I18nContextValue {
  locale: Locale
  setLocale: (locale: Locale) => void
  t: Translate
}

const I18nContext = createContext<I18nContextValue | null>(null)

export function I18nProvider({ children }: { children: ReactNode }) {
  const [locale, setLocale] = useState<Locale>(detectLocale)

  useEffect(() => {
    document.documentElement.lang = locale === "zh" ? "zh-CN" : "en"
    try {
      localStorage.setItem(STORAGE_KEY, locale)
    } catch {
      // 忽略存储失败
    }
  }, [locale])

  const value = useMemo<I18nContextValue>(
    () => ({ locale, setLocale, t: (key, vars) => translate(locale, key, vars) }),
    [locale],
  )

  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>
}

export function useI18n(): I18nContextValue {
  const context = useContext(I18nContext)
  if (!context) throw new Error("useI18n must be used inside I18nProvider")
  return context
}

/** 矿石分组 id → 词典键；未收录的矿石回退到服务端给的 displayName。 */
const ORE_KEYS: Record<string, MessageKey> = {
  coal: "ore.coal",
  iron: "ore.iron",
  copper: "ore.copper",
  gold: "ore.gold",
  redstone: "ore.redstone",
  lapis: "ore.lapis",
  diamond: "ore.diamond",
  emerald: "ore.emerald",
  quartz: "ore.quartz",
  ancient_debris: "ore.ancient_debris",
}

/** 当前语言下某个矿石分组 id 的完整名称。 */
export function oreGroupName(t: Translate, groupId: string, fallback: string): string {
  const key = ORE_KEYS[groupId]
  return key ? t(key) : fallback
}
