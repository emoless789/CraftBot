# CraftBot

Minecraft **26.3** 的 Fabric 客户端自动挖矿模组：扫描**所有已加载区块**里的矿石（**高度不限**，覆盖整个世界高度）→ A* 寻路 → 自动走过去（挖穿挡路方块、跳台阶、下坑、垫脚、搭桥，目标太远就分段接近）→ 挖掉目标矿石并拾取掉落 →
已加载区域里没矿时自动探索新区域。

纯客户端模组：**单人和你自己的服务器都能用，服务端不用装任何东西**。游戏内所有界面、命令反馈和提示都是**英文**。

## 安装

**正常玩（把 jar 放进游戏）**

1. 安装 Minecraft 26.3 对应的 Fabric Loader（≥ 0.20.1，Java 25）和 Fabric API（0.170.0+26.3）。
2. `.\gradlew build` 打包，把 `build\libs\craftbot-0.1.0.jar` 放进 `.minecraft\mods`（只装客户端即可）。
3. 启动游戏。

**开发客户端**：`.\gradlew runClient`（配置在 `run\config\craftbot.json`，世界在 `run\saves`）。

## 使用步骤

1. 把**镐子（以及你可能想用的其他工具）放在快捷栏 0–8 格**——机器人只会使用快捷栏里的物品，背包或副手里的工具不算。
2. 想让它搭桥、垫脚的话，把**圆石、泥土、深板岩这类完整方块放几组在快捷栏**。
3. 进游戏后输入命令：

| 命令 | 作用 |
|---|---|
| `/craftbot mine [矿石...]` | 开始自动挖矿。不带参数用配置里的默认目标；可写多个，空格或逗号分隔，如 `/craftbot mine diamond iron redstone` |
| `/craftbot stop` | 停止（会报告本次挖到几个） |
| 快捷键 `K` | 停止机器人（与 `/craftbot stop` 相同；可在原版“控制 → 按键绑定 → CraftBot → Stop CraftBot”里改成别的键） |
| `/craftbot status` | 当前状态/进度、当前目标、候选目标（最近 3 个）和配置摘要 |
| `/craftbot config` | 在默认浏览器里打开 Web UI 控制面板（`http://127.0.0.1:17321/`），聊天栏也会打印地址 |
| `/craftbot reload` | 热重载（开发用）：重新加载最新编译的机器人类，不用重启游戏，见下文“热更新” |

矿石可用值：`coal, iron, copper, gold, redstone, lapis, diamond, emerald, quartz, ancient_debris`
（前 8 种按原版 `#minecraft:<x>_ores` 标签匹配，挂着同样标签的模组矿石也会被认；下界石英和远古残骸按方块 id 匹配。）

4. 开始后物品栏上方会持续显示 action-bar 进度：扫描阶段是一条 44 根竖线的进度条（`[|||||||||||||||||||||||||||...] 45% · 474/1057 chunks · 29841 found`，未扫部分是黄色、扫过的部分变成绿色；有未加载区块被跳过时附带 `N unloaded`）；探索、前往目标方块/分段接近/走向掉落物时同样显示这条进度条（`Exploring [|||...] 30%`、`Moving to target [|||...] 60%` 等，按整条路径的实际行走距离推进）；挖掘、拾取、安全等待等阶段仍显示文字提示。

### 路线与目标高亮

挖矿时会在世界里直接画出叠加提示（纯客户端渲染，不需要服务端支持）：

- **绿色路线**：从玩家脚下沿地面一直连到当前路线终点的绿色线条，随机器人前进逐段缩短；重新规划后自动换成新路线。
- **透视目标高亮**：所有候选目标方块都会套上半透明绿色填充 + 绿色线框的高亮立方体（当前正在前往/挖掘的那个更亮更粗），走 always-on-top 置顶通道、不参与深度测试，
  所以就算目标被石头/地形四面埋住也能隔着墙看到它；挖掉或停止后消失。
- **渲染预算**：矿石全选 + 扫描全部已加载区块时候选可能上万，每帧只画视锥内、离相机最近的 512 个目标（当前目标始终绘制），
  筛选过程不分配对象；候选再多也不会拖低帧率。

空闲、扫描阶段不显示路线；挖完目标方块后高亮会立刻消失。自动探索时同样会显示当前这一段探索路线的绿色线条。

### 界面不会打断机器人

运行中打开聊天框（T）、背包（E）、箱子、浏览器里的 Web UI 控制面板等都不会让机器人停下，界面开着时它照常走位/挖矿；
单人游戏里打开 ESC 暂停菜单时世界被冻结，机器人也停在原地（不计卡死、不超时），关掉菜单后从原状态继续。
只有生命值低于阈值、死亡、工具耐久过低、背包满、或受伤处理设为“停止任务”时掉血才停（默认受到伤害继续任务，见下面的“自动战斗”）。

### 机器人会做什么

```
扫描所有已加载区块里的目标矿石（以玩家为中心、按客户端视距逐区块确认已加载；从世界最低到最高全高度；按距离由近到远）
   └─ 有目标 → 后台 A* 规划路径（太远/高差太大时自动分成多段接近）→ 沿路径执行（走路 / 跳台阶 / 下落 / 挖穿挡路方块 / 向下挖 / 垫脚 / 搭桥 / 游泳上岸）
                 → 走到矿石旁 → 自动切最快工具挖掉 → 等掉落物出现/停稳 → 原地吸得到就直接等收走，吸不到（斜对角挖矿、掉落物掉到坑里/更低一层等）就用 A* 走到能吸到它的格子 → 下一个目标（必要时重新扫描）
   └─ 没目标 → 快捷栏里有能挖目标矿石的工具吗？
              ├─ 没有（缺工具）→ 停下，不自动探索：聊天栏 + 游戏内 Toast + Web UI Toast 提醒 `Missing tool: ...`
              └─ 有 → 自动探索（以探索起点为圆心向外推进，不限定方向：遇到湖、山、悬崖会自己绕路、挖洞、游泳；遇到岩浆湖/岩浆沟有方块就搭桥盖过去，遇到岩浆块就垫方块踩过去，没方块或过不去就绕路）
                       → 到点后重新扫描 → 还没矿就继续，直到达到最大探索距离
```

### 适应各种地形

- **水**：可以走进水里游过去（一直按住跳跃浮在水面，横穿河流/湖泊/海面，再自己爬上岸）；水深不限，但只在水面游，不会潜泳、也不会钻冰封的水面。
- **山、悬崖、坑**：跳上 1 格台阶、下落 ≤3 格；更高/更深就挖穿或垫脚、搭桥（消耗快捷栏里的方块）。
- **两格高的台阶/矿道、头顶有天花板**：不会对着台阶原地一直跳——有方块时先挖掉头顶挡路的天花板再垫脚跳上，
  没方块时挖掉台阶正面/头顶挡路的方块踩着上去；跳不上去时最多起跳几次（约 2.5 秒）就判定卡住并重新规划，
  不会干等到 20 秒动作超时。规划时人还在半空（比如刚跳起来结束拾取）也会先落地站定再校验路线。
- **雪层、高草、藤蔓、地毯**：直接走过去/穿过去；**树叶、木头**直接挖开；**泥巴、土径、耕地**这类不到 1 格高的方块也能正常踩过去。
- **岩浆沟、岩浆湖**：快捷栏里有可放置方块时，会站在岸边/岩浆上方的实心地面上把方块放进岩浆里搭桥盖过去（每格消耗 1 个方块）；没方块或太宽过不去就绕路。
- **岩浆块**：不会直接踩岩浆块（踩上去会受伤），会在岩浆块正上方放一个方块再跳上去踩着过去（消耗快捷栏方块）；没方块就绕开。也不会斜着切过脚下是岩浆块/岩浆的拐角。
- **仙人掌、甜浆果、细雪、火等其他危险方块**：绕开（见下）。
- **不会“穿过方块挖矿”**：只会挖眼睛直接看得见的方块——规划站位时就按视线挑落脚点（矿石被石头包住时会先挖开一条路，站到矿石侧面/正上方再挖）；
  到达后如果矿石仍被别的方块挡住（站位偏了、世界变了），会先把挡在中间的那块看得见的方块挖掉再挖矿，挖不了就重新规划，绝不隔着墙/角柱硬挖。
- **规划快照过时**：执行中每个动作开始前都会拿实时世界再校验一次（落脚的地板还在不在、目标格有没有被堵、人还在不在原格），
  途中自己挖掉了后面的落脚点、沙子落下、水流进来等情况会立刻按最新环境重新规划，不会按旧路线跳进坑里卡住。

### 拾取掉落物

挖掉矿石后先等服务器把掉落物生成出来并停稳（新掉落物有 10 tick 拾取延迟）；够得到就站在原处等服务器收走，
够不到（斜对角站位、掉落物比脚低一层/落进坑里、被墙挡住等）就自动规划路径走到能吸到它的位置，并贴近到格子中间；
只追本次挖矿新出现的掉落物，不会被附近别的旧掉落物引走；旁边有岩浆等危险时放弃这个掉落物继续挖下一个。

### 遇到怪物：自动战斗

开着 **Auto fight**（默认开）时，挖矿途中遇到敌对生物会先反击；另外 **When damaged / 受到伤害时** 可以单独调整掉血后是 **Continue task（继续任务，默认）** 还是 **Stop task（停止任务）**（见下面“受伤处理开关”）：

- **主动迎战**：警戒半径（默认 10 格）内出现看得见的主动型敌对生物（僵尸、骷髅、苦力怕、蜘蛛、溺尸、凋灵骷髅等）时，机器人暂停当前动作（走位、挖矿、拾取或探索），切到快捷栏里理论输出最高的武器，
  跑过去（贴墙/台阶会跳，绕开岩浆、危险方块和 3 格以上的深坑）等攻击冷却蓄满再按原版方式出手（满蓄力伤害最高）；打死后自动切回镐子，从当前位置重新规划并继续之前的挖矿流程。
- **苦力怕“打了就退”**：对苦力怕不会站桩硬砍——冷却蓄满、够得着才上前砍一刀，砍完立刻背离它冲刺跑开；引信点燃（它在闪白膨胀）时绝不靠近。
  必须先拉开到 8.5 格以外（原版引信在 7 格内不会熄灭）让引信完全熄灭、且攻击冷却回满，才回去砍下一刀。铁剑 4 刀、钻石剑 3 刀，全程不挨爆炸。
- **只打该打的**：不主动打末影人、僵尸猪灵、猪灵这类中立怪（不惹就不咬，机器人也不去惹；被它们打了按环境伤害规则处理——客户端拿不到可靠的攻击者信息，受伤处理为 Continue task 时继续任务）；
  末影龙、凋灵、监守者、恶魂、幻翼、旋风人、远古守卫者，以及单下伤害太高、近战硬接必亏的**卫道士、猪灵蛮兵、劫掠兽、烈焰人、唤魔者**也永远不主动打（它们打过来按环境伤害处理）。
- **挨打后扩大搜索**：掉血后的 4 秒内把威胁搜索半径临时翻倍（默认 10 → 20 格，仍要求看得见），专门对付站在 10 格外放冷箭的骷髅、烈焰人；找到就冲过去打（战斗开始时的追击范围按初始距离放宽到最多 32 格）。
- **不追太远**：目标离开战斗开始位置超过 16 格（远距离找到的按初始距离放宽）、或连续 5 秒既不掉血也没拉近距离（打不到、隔着墙、在高处），就放弃这个目标 10 秒（期间继续挖矿）；威胁都没了或都放弃了就恢复挖矿。
- **血量兜底（先撤再停 / 自动吃）**：生命值掉到 `Min health`（默认 30%，即 6 点）以下进入低血量应急：
  1. 24 格内有敌对生物就先背离它冲刺跑开，直到拉开到 16 格以外（同样绕开岩浆和深坑）；
  2. 安全后自动吃快捷栏或副手（左手）里能吃的食物（金苹果这类随时能吃的优先，其次营养高的，最多吃 3 样、每样间隔 2 秒等效果起效）；没东西吃就等自然回血（饱食度 ≥ 6 才会回，≥ 18 回得快）；
  3. 血量回到阈值以上就切回镐子，从当前位置重新规划继续挖矿；整个流程超过 15 秒、没东西吃又饿得回不了血、或等了 6 秒血量一点都不涨，才以 `Low health (x/y), stopping` 停止。
- **受伤处理开关（When damaged）**：Web UI → Combat → **When damaged**（配置 `damageAction`，`/craftbot status` 配置摘要显示 `on damage continue|stop`）：
  - **Continue task（`continue`，默认）**：受到任何伤害都不停止任务——怪物打过来由自动战斗处理，找不到攻击者的环境伤害（摔伤、岩浆、溺水、其他玩家等）照常继续挖矿；血量低于 `Min health` 时再走上面的低血量应急（关掉自动战斗时则直接 `Low health` 停止）。
  - **Stop task（`stop`）**：只要掉血就立刻以 `Took damage, stopping` 停止（优先于自动战斗和低血量应急；不管是怪物还是环境伤害）。
- **关掉自动战斗**（Auto fight → Off）：不再迎战附近的敌对生物，是否因掉血停止只看受伤处理开关；低血量阈值仍然生效（关掉自动战斗时直接 `Low health` 停止，不撤离不进食）。

武器选择只看快捷栏 0–8：按“攻击伤害 × 攻击速度”评分自动切（钻石剑 12.8 > 铁剑 11.2 > 钻石斧 10 > 石剑 9.6 > 镐子 6.0 > 空手 4.0），只打近战，不会射箭、不会举盾；除了低血量应急，平时饿了也会自动吃东西（见下）。

### 饿了会自动吃东西（自动进食）

开着 **Auto eat**（默认开）时，挖矿（含探索、战斗/撤离恢复后）途中饥饿值（饱食度 0–20）掉到 **Eat at hunger**（默认 14，即 7 个鸡腿）以下：

- 暂停当前动作（取消寻路/挖掘、松开疾跑），吃快捷栏或副手（左手）里**普通食物**中营养值最高的那份（比如熟牛肉 > 面包 > 苹果；快捷栏和副手一起挑，营养相同优先快捷栏），吃完自动切回原来的工作并从当前位置继续（STATUS 显示 `EATING`，Web UI 显示 **Eating**）。
- 只吃普通食物，**金苹果这类随时能吃的食物不会在平时被吃掉**（留给低血量应急）；不吃药水；创造模式下不触发。
- 吃东西途中有敌对生物（自动战斗）或血量掉到 Min health 以下（低血量应急）：先结束进食（没吃完的那口不会消耗）再交给战斗/应急；相反血量和战斗检查优先于进食。
- 关掉 **Auto eat**：饥饿时不再自动吃。Web UI 的 **Eat now** 按钮（`POST /api/eat`）是手动进食：空闲或挖矿中都立即吃，吃到饱为止（普通食物优先，只有确实饿了又没有普通食物时才会吃金苹果这类食物）。
- 只能吃快捷栏 0–8 或副手（左手）里的食物，机器人不会把背包里的食物挪到快捷栏；吃副手食物不用切换快捷栏选中格。

### 背包满了自动清理（黑名单 / 白名单）

开着 **Auto clean** 时，挖矿（含探索、战斗/撤离/进食恢复后）途中背包 36 格全部占满（没有空格）时不再以 `Inventory full, stopping` 停下，
而是在**后台**按清理规则把匹配的物品**整组**扔到地上（和原版背包界面按 Ctrl+Q 扔整组一样，每 2 tick 扔一组；不取消寻路/挖掘，不打断当前流程），腾出空格后继续挖矿。

- **规则模式**（Web UI → Auto clean → Rule mode）：
  - **Blacklist（黑名单，默认）**：扔掉列表里的物品种类，其余全部保留；
  - **Whitelist（白名单）**：只保留列表里的物品种类，其余无耐久的物品全部扔掉（列表为空时等于把所有无耐久物品都扔掉，请先把要留的东西加进去）。
- **默认列表**是一份常见杂物黑名单（新配置或旧配置里没有 `dropItems` 时自动带上，`autoDrop` 仍然默认关闭）：圆石、深板岩圆石、深板岩、石头、泥土、砂土、沙砾、沙子、红沙、安山岩、闪长岩、花岗岩、凝灰岩、方解石、下界岩、玄武岩、黑石。想要空列表可以在 Web UI 里逐项移除，或在 `craftbot.json` 里写成 `"dropItems": []`。
- **有耐久的物品（工具、武器、护甲，如镐、剑、弓、剪刀）无论哪种模式都永不丢弃**；其余物品（矿石、食物、方块……）都按规则判定，因为不会看它放在快捷栏还是背包，所以别把要留着搭桥/垫脚的方块、要吃的食物列进丢弃列表（或白名单里把它们加上）。
- 列表用物品 id（`minecraft:dirt` 这种形式，省略 `minecraft:` 也行）；Web UI 的 Auto clean 页面会列出**当前背包**里的每种物品并标出按草稿规则是 **Will drop / Keep / Protected**，点一下物品就能把它加入/移出列表；也可以手输物品 id，黑名单模式下还有 **Add common junk** 一键加入圆石/深板岩/泥土/沙砾/安山岩等常见杂物。
- 扔出去的物品会略微散落到身边；机器人**不会**再去追刚刚扔掉的这类掉落物（拾取时跳过符合清理规则的物品）。
- 手动 **Clean now**（Web UI 的 Launch a run 页面或 Auto clean 页面，`POST /api/clean`）：按**已保存**的规则立即把匹配的物品整组扔出去，空闲或挖矿中都能用、同样不打断机器人；背包里没有匹配物品时提示 `Nothing to drop`。
- 关掉 **Auto clean**：背包满时恢复以前的行为，以 `Inventory full, stopping` 停止，不扔任何东西。

### 死了会自动复活并继续（自动复活）

开着 **Auto respawn**（默认开，Web UI → Combat 页面开关）时，挖矿途中不管怎么死的（怪物、岩浆、摔落、虚空、溺水、`/kill`……所有死因走的是同一个死亡检测）都不会停下：

- 机器人立刻进入 `RESPAWNING` 状态，替你把死亡界面的 **Respawn** 按钮按了（直接发原版 `PERFORM_RESPAWN` 包，单人/服务器都一样；20 tick 没等到响应会重发，10 秒还没复活成功才以 `Respawn timed out, stopping` 停止）。
- 复活后客户端会换掉整个 `ClientLevel` 和 `LocalPlayer`：机器人先取消旧任务的寻路/挖掘/战斗/进食/清理，等出生点位置、血量同步并加载出区块后，用**同一组目标矿石**从复活点重新扫描继续挖（已挖计数保留；复活点离矿区远就按正常流程扫描 + 自动探索）。复活后立刻又被杀（复活点被岩浆/怪围住）也算一次新的死亡、重新请求复活。
- **死亡循环保护**：60 秒内连续死亡 5 次就不再复活，以 `Died 5 times within 60 seconds, stopping` 停止，避免在复活点无限送死。
- **极限模式（hardcore）例外**：服务端复活后会把玩家切成旁观者（挖不了方块），这种情况下以 `Died in hardcore mode (spectator), stopping` 停止。
- **没开 `keepInventory` 时**：物品掉在死亡点，复活后空手继续任务（没有镐子/垫脚方块，只能用手头剩下的东西挖，也不会回去捡尸）。想要死后保留装备请在存档/服务器上开 `keepInventory`。
- 关掉 **Auto respawn**：恢复旧行为，死亡直接以 `Player died, stopping` 停止。
- Web UI 总览的状态卡在复活期间显示 **Respawning**（`RESPAWNING`）。

### 7×24 连续运行（长时间无人值守）

目标是让机器人一直干活、不因为偶发问题停下。相关的保护按“能自己恢复就恢复，恢复不了才停”的原则设计：

- **异常不崩游戏**：机器人模块 tick 里出现未预料的异常（`NullPointerException` 之类）时，客户端会兜住它（否则整个游戏会崩溃）。一分钟内偶发的异常会取消当前动作、重新扫描同一组矿石继续；一分钟内超过 5 次才停止，聊天栏提示 `Internal error repeated N times in a minute, stopping`。
- **规划线程的异常不停止任务**：寻路时出现意外异常，只把这个目标当作走不通（拉黑、换下一个），不会因此停止。
- **无进展看门狗**：挖矿/寻路/移动/拾取/传送门这些忙碌状态下，5 分钟内既没挖到东西、也没离开原地 4 格以上，就认为卡住了：把当前目标记为失败，重新扫描同一组矿石。进食、战斗、撤离、复活、重连都有各自的超时，不计入。
- **到达探索距离上限后继续探索**（`continueAtExploreLimit`，默认开，Web UI → Explore → Keep exploring past the limit）：以前到达“最大探索距离”就以 `Reached max exploration distance ..., stopping` 停止；开着时改为以当前位置重新起算继续向外探索（找传送门的搜索同理）。关掉则恢复旧行为。
- **断线自动重连**（`autoReconnect`，默认开，Web UI → System → Auto reconnect）：服务器重启、网络抖动、被踢出（显示断开界面）时，任务保留，状态变成 `RECONNECTING`（Web UI 显示 *Reconnecting*），按 5 秒起、每次翻倍、最长 2 分钟的退避时间重新连接原服务器；进入世界并加载完成后用同一组矿石重新扫描继续挖。最多尝试 60 次，之后以 `Connection lost, gave up reconnecting after 60 attempts, stopping` 停止。玩家自己点“断开连接”/退回菜单不会触发重连（任务随之结束）；单人存档、局域网、Realm 不重连。想彻底停止随时按停止快捷键（默认 K）、`/craftbot stop` 或 Web UI 的 Stop。
- **Web UI 更省主线程**：状态快照由客户端 tick 统一构造（有页面连着时每 500ms 一份），所有浏览器标签页共用，不再每个连接都排队到游戏主线程构造一遍。
- **有界内存**：卡住/失败记录、传送门尝试次数、战斗忽略表等都按任务或按时间清理，长时间运行不会越攒越多。

注意：这些保护都是运行时逻辑，只有“没停下来/能恢复”是可验证的；断线重连需要真实服务器（服务器重启、踢出）才能完整验证，请在你的服务器上观察一次。

### 自动找传送门跨维度（自动传送门返回）

开着 **Auto portal return**（默认开，Web UI → Combat 页面开关，紧跟在 Auto respawn 下面）时，只要机器人需要去另一个维度干活，就会自己找最近的点亮的**下界传送门**走进去：

- **直接下命令也一样**：比如在主世界执行 `/craftbot mine ancient_debris`（或 `quartz`）——这些矿只在下界生成——机器人启动时先检查当前维度，**不会在主世界白扫一遍**，而是立刻进入 `PORTAL` 状态去找最近的点亮的传送门，走进去传送进地狱后再重新扫描开始挖矿。反过来在下界命令挖 `diamond` 等只在主世界生成的矿也会走传送门回主世界。
- 每种矿石的生成维度：**下界石英、远古残骸**只在下界；**金矿**两界都有（`#minecraft:gold_ores` 含下界金矿）；**煤、铁、铜、红石、青金石、钻石、绿宝石**只在主世界。末地等其它维度不尝试跨维度。
- **混合选择**（比如默认全选在主世界）：先在当前维度挖当前维度有的矿；扫描完发现当前维度没有可挖的目标、而剩下的目标矿石只在另一个维度生成时，才找传送门过去继续。已经找过并且没矿的维度这一趟不会再回去（不会在主世界↔地狱之间来回跑）。
- **死亡重生后**同样适用：复活后的重生点和任务所在维度不同（典型是**在地狱挖矿时死了、重生在主世界**）时，机器人不会留在主世界干等，而是自己找传送门走回地狱继续任务（需要同时开着 Auto respawn 才会复活）。

具体流程：

- 进入 `PORTAL` 状态（Web UI 总览显示 **Using portal** / 传送门返回）：先和扫描矿石一样分帧扫描**所有已加载区块、高度不限**，找点亮的**下界传送门方块**（`minecraft:nether_portal`），把扫到的传送门方块按六邻接聚成**一座座门**，挑最近的一座。只要能站进去的入口格（最下面一排、脚下有黑曜石等实心框底、上方能容身）至少有一格，整座门就算可用——3 格宽的门只要有一格能站就行。扫描途中每 4 tick 检查一次，24 格内已经扫到可用门就立刻停下扫描去走，不必等全部区块扫完。
- 用 A* 走到传送门里：寻路目标是**整座门的所有入口格**（任意一格到达都算成功），某几格被框底/台阶/坑挡住时自动换另一格，而不是一格一格试到失败。太远/高差太大时和找矿一样分段接近，路上该挖/搭桥/绕岩浆都照常。
- **门口就在身边时不走寻路**：人已经在传送门方块里、或 2.6 格内有一格能站进去的入口格（门口有坑、半砖、台阶时寻路网格可能把门格判成不可达），就直接面向门格中心走过去，门格比脚高一格就跳一下——"人走过去就能进"的情形不再依赖寻路网格。找门目的地（`PORTAL_APPROACH`）的探索路过门时同样会直接迈进去。
- 走进传送门格后原地站定 4 秒左右（约 80 tick）等服务器传送。被怪挤出来会自己走回去；站满 10 秒（200 tick）还没被传送就认定这个门用不了，放弃**整座门**换下一座（同一座门连续 3 次走不过去时，先退一步改用"走到门口旁边能站的格子再跨进去"，还不行才放弃；最多放弃 8 座门，再不行就停止）。
- 已加载区块里没有可用传送门时，会像自动探索一样朝外走（每段最多 40 格、失败时缩短，遵守 Explore strategy 和 `Max explore distance`），走过去让新区块加载出来后再扫描找门。
- 到达目标维度（新的 `ClientLevel` 区块加载完成）后复位会话进度，用**同一组目标矿石**在新维度重新扫描继续挖（已挖计数保留）；如果传送门落到了第三个维度，就在那个维度继续找下一个门。
- 正常挖矿途中维度变了（例如你自己走进传送门、被服务器传送）：旧的路线/扫描全部作废，在新维度重新扫描继续任务。
- 机器人**不会造门、不会用打火石点亮传送门**：只会使用已经点亮的下界传送门（废弃传送门里的黑曜石框不算）。找不到可用传送门时以 `No nether portal found within N blocks, stopping` / `Portal search blocked (...), stopping` / `No reachable nether portal found, stopping` / `Portal travel timed out, stopping` 停止。
- 关掉 **Auto portal return**：复活后留在重生点所在维度重新扫描（主世界扫不到下界矿石时按自动探索设置决定探索还是以 `no mineable target ore found` 停止）。

### 附近有岩浆/危险方块时怎么办

**不会直接停止**。机器人移动时如果检测到脚、头、脚下地板是危险方块或岩浆（比如火、岩浆块、仙人掌、细雪），
或者脚/头所在格旁边、头顶有岩浆：
取消当前动作，按最新环境重新规划——挖矿目标会从当前位置重新找一条绕行的路（有方块就搭桥/垫盖板过去），自动探索会继续朝外找别的路线；
重新规划后有一段宽限时间让它先离开危险区，反复受阻（挖矿目标连续 3 次 / 探索连续 6 次）才会放弃。
被地板方块隔开的岩浆（岩浆湖岸边、地板正下方的岩浆）不算危险：机器人可以贴着岩浆湖边走，或者把方块放进岩浆里搭桥。
水不算危险：机器人会直接游过去。

### 会自动停止的情况（聊天栏会提示原因，英文提示）

- 没有可达的目标矿石且没开自动探索，或已到最大探索距离 / 探索反复受阻（例如被岩浆、封闭空间困住；每次失败后会缩小推进距离再试）
- **缺少工具**：快捷栏 0–8 格里没有能挖目标矿石的工具（启动时一个目标都挖不了就直接停下不启动；运行中扫到的矿 / 剩下的候选矿全都缺工具时也会停下）——**不会**为了找矿自动探索。聊天栏 + action-bar 提示 `Missing tool: no tool in the hotbar can mine ...`，同时弹一条游戏内 Toast，Web UI 也弹“缺少工具 / Missing tool”错误 Toast（快照 `notice`，`kind = "missing_tool"`）
- 工具剩余耐久低于阈值（默认 10%）
- 你手动按了移动/跳跃/攻击/使用键**不会**停止机器人（机器人驾驶时输入由机器人接管，照常继续执行）；要停止请按**停止快捷键（默认 `K`，可在按键绑定里改）**、输入 `/craftbot stop`，或在 Web UI 里点 **Stop**（打开聊天框、背包、Web UI 等**不会**停止，悬浮窗/聊天界面开着时机器人照常执行；单人游戏打开暂停菜单（ESC）时世界冻结，机器人原地等着，关掉后从原状态继续）
- 生命值低于 `Min health` 阈值（默认 30%）且回不了血（开着自动战斗时会先撤离、自动吃东西/等自然回血，成功后继续挖矿）；受伤处理设为 Stop task 时任何掉血（`Took damage, stopping`）
- 死亡（开着 Auto respawn 时会自动复活并继续任务，不算停止；关掉 Auto respawn 时以 `Player died, stopping` 停止；60 秒内连续死 5 次以 `Died 5 times within 60 seconds, stopping` 停止；极限模式复活成旁观者以 `Died in hardcore mode (spectator), stopping` 停止；10 秒没复活成功以 `Respawn timed out, stopping` 停止）
- 需要去另一个维度（复活后维度不对，或命令的矿只在下界/只主世界生成）、开着 Auto portal return 但过不去：`No nether portal found within N blocks, stopping`（`Max explore distance` 内找不到传送门）、`Portal search blocked (...), stopping`（找门探索反复受阻）、`No reachable nether portal found, stopping`（找到的门都不可达/没被传送）、`Portal travel timed out, stopping`（20 分钟还没回到目标维度）
- 背包满了（没有空格；开着 Auto clean 且背包里有符合清理规则的物品时会先把它们扔出去继续挖，不会停）

### 安全规则（寻路时遵守）

- 不进入岩浆/火/岩浆块/仙人掌/甜浆果/细雪等危险方块，不站在与脚/头同一层的岩浆旁边，不挖紧挨水或岩浆的方块（防止灌进来）
- 不会斜着切过脚下是岩浆块或岩浆的拐角（角柱脚下是岩浆块/岩浆时只走直路或绕开）
- 岩浆沟/岩浆湖：允许站在岩浆湖岸边，把方块放进岩浆里搭桥盖过去（每次消耗 1 个快捷栏方块）
- 岩浆块：允许在岩浆块正上方放方块盖住再踩上去，绝不直接踩岩浆块
- 可以在水面游泳，但不会游到紧挨岩浆的水里
- 不挖正上方有沙/沙砾（重力方块）的格子，不挖基岩/箱子/刷怪笼等不可破坏或带方块实体的方块
- 不“穿过方块挖矿”：要挖的方块必须从玩家眼睛直接看得见（中间隔着别的实心方块就不挖，改挖看得见的挡路方块或换站位）
- 不会游进水下；单次下落不超过 3 格
- 挖不动或太贵的方块（如黑曜石）会绕路
- 凡是能走、能挖、能游过去的地形（雪层、高草、泥巴、土径、树叶、水面等）都会尝试通过

## Web UI 控制面板（`/craftbot config`）

界面是浏览器里的本地 Web 应用（React + Vite + Motion + Tailwind CSS v4 + shadcn/ui；黑 / 白 / `oklch(85.5% 0.138 181.071)` 三色主题），由模组内置的 HTTP 服务提供，**只监听 `127.0.0.1`**（默认端口 17321，被占用时自动顺延；可用 JVM 参数 `-Dcraftbot.webui.port=端口` 改起始端口，实际地址以游戏日志 / `/craftbot config` 提示为准）。

- 游戏启动时服务自动启动，进世界前也能打开（页面会提示等待世界）。`/craftbot config` 用系统默认浏览器打开它；也可以自己收藏 `http://127.0.0.1:17321/`。
- 页面每 0.5 秒通过 SSE 刷新一帧完整状态：当前状态/进度、挖到的矿石数、流程管线（Scan → Plan → Travel → Mine → Collect，扫描阶段管线进度条按真实扫描百分比前进）、扫描阶段的扫描进度条（品牌青指示条 + 浅色底，显示百分比、已扫描/总区块数、未加载区块数、已找到目标数，来自快照里的 `scan` 字段）、移动阶段的移动进度条（EXECUTING 时和扫描卡片同款的图形进度条：路线名称（前往目标 / 接近目标 / 探索 / 前往掉落物）+ 百分比 + 百分比条，来自快照里的 `travel` 字段，不再显示 `/craftbot status` 的 `█`/`░` 字符进度条）、当前目标与最近 10 个候选目标（带距离）、玩家坐标、血量与饥饿值（含快捷栏与副手里可食用物品数量）、实时连接状态。
- **侧边栏导航**（桌面端左侧常驻，可用顶栏按钮或 Ctrl/Cmd+B 折叠成图标栏，移动端为抽屉；每个功能单独一页，地址栏是 hash 路由 `#/<page>`，刷新/前进后退都能保持）：
  - **控制**：**Overview**（总览：状态卡 + 目标列表预览）、**Mining run**（挖矿任务：勾选这次要挖的矿石（不勾就用设置里的默认目标），Start mining 开始 / 重启用当前选择开始，Stop 停止，**Eat now** 让机器人立即从快捷栏或副手吃东西（空闲或挖矿中都行，没食物/饱了时提示 Nothing to eat；空闲进食中 Stop 也能停下），**Clean now** 按已保存的清理规则立即扔背包里匹配的物品（空闲或挖矿中都行，没匹配物品时按钮禁用））、**Targets**（当前目标高亮 + 候选矿石列表，距离由近到远）。
  - **设置**：**Mining** / **Exploration** / **Combat** / **Auto eat** / **Auto clean** / **System** 六个独立页面。
- 顶栏右侧是玩家血量/饥饿/坐标、连接徽章、语言下拉（English / 简体中文）和主题下拉（System / Light / Dark）。
- 主题与动画：Tailwind v4 `@theme` 定义三色色板——浅色白底黑字、深色黑底白字，品牌青 `oklch(85.5% 0.138 181.071)` 只做强调（主按钮、选中态、进度条、焦点环、激活导航、当前目标），灰阶全部由黑/白 `color-mix` 混出；`motion/react` 负责全部动效（页面切换、卡片错落、侧边栏 `layoutId` 滑块、移动端抽屉、目标列表进出/重排、管线高亮滑动、数字弹簧滚动、进度条、设置项折叠、条件设置项展开等），并尊重系统“减少动态效果”。
- 矿石图标（Mining run、Mining 设置的目标矿石、Targets 列表里的方块图标）是**游戏内实时渲染的原版 3D 方块图标**：模组用原版物品渲染管线（`ItemDisplayContext.GUI`）把对应的“××矿”方块物品渲染成 PNG（`GET /api/ore-icons/<矿石id>.png`，首次请求时渲染并内存缓存），效果和物品栏里的方块图标一致；渲染失败时页面退回颜色圆点。
- **Settings**（侧边栏六个设置页共用一份草稿，切换页面不会丢未保存修改；带未保存提示；**点 Save changes 才会写入 `config/craftbot.json`**，保存后正在运行的任务下一 tick 就生效；Defaults 恢复默认值、Discard 放弃修改）：

  | 页面 | 设置 | 默认 | 说明 |
  |---|---|---|---|
  | Mining | 目标矿石（10 个） | 全开 | 默认目标包含哪些矿（不带参数启动时用） |
  | Mining | Durability stop | 10% | 工具剩余耐久低于此比例就停（0–90%） |
  | Mining | Allow tools to break | 关 | 开：不再因耐久低于阈值停下，用到工具真正损坏为止（开着时下面的耐久阈值不生效） |
  | Mining | Auto switch tools | 开 | 当前工具耐久不够或已坏时，从背包主区换一把能用的备用工具进快捷栏；没有备用工具才停下 |
  | Mining | Collect drops | 开 | 挖完是否走过去捡掉落 |
  | Exploration | Auto explore | 开 | 范围内没矿时是否自动向新区域探索（不限定方向，每段最多向外推进 40 格） |
  | Exploration | Explore strategy | Surface | `Surface`：朝地表任意方向向外走（寻路网格向上多留 40 格，方便翻山）；`Tunnel`：在当前高度附近打矿道向外 |
  | Exploration | Max explore distance | 512 | 自动探索离探索起点的最大水平距离，超过就停（64–10000，带常用档位快捷按钮） |
  | Exploration | Allow bridging | 开 | 允许在坑/沟/岩浆上放方块走过去（消耗快捷栏可放置方块） |
  | Exploration | Allow pillaring | 开 | 允许跳起在脚下放方块上升（消耗快捷栏可放置方块） |
  | Combat | Auto fight | 开 | 附近有敌对生物/被攻击时暂停挖矿先反击，打完恢复挖矿；关掉则只挨打不还手（是否因掉血停止由 When damaged 决定） |
  | Combat | When damaged | Continue task | 受到伤害时：`Continue task` 继续任务（默认；有怪由自动战斗处理，环境伤害也继续）；`Stop task` 一掉血就以 `Took damage, stopping` 停止 |
  | Combat | Fight range | 10 | 敌对生物进入这个范围且看得见时主动迎战（4–24 格）；被远程怪打时按 2 倍距离找攻击者 |
  | Combat | Min health | 30% | 生命值低于最大生命的这个比例触发低血量应急（先撤离、自动吃食物/等自然回血，回不了血才停，0–90%）；关掉自动战斗时是直接停止线 |
  | Combat | Auto respawn | 开 | 死亡（任何原因）后自动复活并继续当前任务（从复活点重新扫描同一组矿石）；60 秒内连续死亡 5 次以 `Died 5 times within 60 seconds, stopping` 停止；极限模式复活成旁观者只能停；关掉则恢复 `Player died, stopping` |
  | Combat | Auto portal return | 开 | 任务需要去另一个维度时（复活点和任务所在维度不同，如在地狱挖矿时死了、重生在主世界；或直接在主世界命令挖只在下界生成的远古残骸/下界石英、在下界命令挖只在主世界生成的矿），自动寻找最近已点亮的下界传送门、走进去传送过去继续任务（加载区块里没有门会朝外探索找门，最多到 Max explore distance）；混合选矿时先挖当前维度有的，剩下的只在另一维度生成的矿再走传送门；不会造门/点火 |
  | Auto eat | Auto eat | 开 | 饥饿值掉到阈值以下时暂停挖矿吃快捷栏或副手里的普通食物，吃完继续（金苹果留给低血量应急）；关掉后不再自动吃 |
  | Auto eat | Eat at hunger | 14 / 20 | 饥饿值（0–20，20 为满）≤ 该值时自动进食（1–19） |
  | Auto clean | Clean now | — | 按**已保存**的规则立即把背包里匹配的物品整组扔出去（空闲或挖矿中都能用，不打断机器人）；下面显示最近一次清理扔掉的组数/个数 |
  | Auto clean | Auto clean | 关 | 运行中背包 36 格全满时，后台按规则把匹配的物品整组扔出去继续挖矿；关掉则恢复 `Inventory full, stopping` |
  | Auto clean | Rule mode | Blacklist | `Blacklist`：扔掉列表里的物品，其余保留；`Whitelist`：只保留列表里的物品，其余都扔；有耐久的工具/武器/护甲永不丢弃 |
  | Auto clean | 丢弃/保留列表 + 当前背包 | 常见杂物 | 物品 id 列表（默认是圆石/深板岩/泥土/沙砾/安山岩等 17 种常见杂物，可逐项移除、手输 id、点当前背包里的物品切换、黑名单模式一键 Add common junk）；当前背包按草稿规则标出 Will drop / Keep / Protected |
  | System | Scan budget | 3 ms | 扫描器每 tick 最多占用的时间（区块多时扫描会慢一些，1–20） |
  | System | Auto reconnect | 开 | 服务器非预期断开（重启/网络抖动/被踢）后按退避时间自动重连并继续任务；自己退出到菜单不重连 |
  | System | Hot reload | — | 热重载机器人类（等同 `/craftbot reload`），下面列出 Web UI 地址、版本、配置路径 |

- 界面支持 **English / 简体中文** 两种语言：右上角语言下拉即时切换并存入 `localStorage` 的 `craftbot-locale`（首次打开按浏览器语言决定，`<html lang>` 同步更新）；侧边栏折叠状态存在 `craftbot-sidebar`。游戏内聊天/action-bar 提示与后端返回的动态状态文本（如 `Inventory full, stopping`）仍是英文。
- 服务端接口（本机回环访问，写操作要求带 `X-CraftBot: 1` 请求头）：`GET /api/state`、`GET /api/events`（SSE）、`POST /api/mine`（`{"ores":["diamond"]}`，省略 `ores` 用配置默认目标）、`POST /api/stop`、`POST /api/eat`（立即从快捷栏或副手吃东西，等同 Eat now）、`POST /api/clean`（按已保存的清理规则立即扔掉背包里匹配的物品，等同 Clean now；没有匹配物品时 400）、`GET/PUT /api/config`、`POST /api/reload`、`GET /api/ore-icons/<矿石id>.png`（游戏内渲染的矿石方块图标）。状态快照另含 `player.inventory`（非空物品格：`slot/id/name/count/damageable/droppable`）、`player.freeSlots`、`notice`（最近一次提醒：`id/kind/message`，没有时 `null`；`kind = "missing_tool"` 时前端弹“缺少工具”错误 Toast，接口 `POST /api/mine` 在缺少工具时返回 400 且机器人不启动）、`cleanup`（`active/stacks/items`）和 `travel`（路线执行进度：`kind = target/approach/explore/pickup/portal`、`progress` 0–1，仅在 `state = "EXECUTING"` 且已有路线时非空，否则 `null`；`portal` 表示走向传送门或找门时的向外探索）。
- 扫描范围固定为**所有已加载区块、高度不限**，不再有半径和 Y 范围设置；旧配置文件里的 `searchRadius` / `minY` / `maxY` 会被忽略。
- 前端源码在 `webui/`（已构建的静态文件在 `src/main/resources/webui/`，随模组打包，**正常玩不需要装 Node**）。改前端时：`cd webui` → `npm install` → `npm run build`（输出回 `src/main/resources/webui/`）；开发调试可用 `npm run dev`（5173 端口，`/api` 代理到正在运行的游戏 `127.0.0.1:17321`）。

| 设置 | 默认 | 说明 |
|---|---|---|
| 矿石开关（10 个） | 全开 | 默认目标包含哪些矿（✓ / ✗） |
| 耐久阈值 Durability | 10% | 工具剩余耐久低于此比例就停（0–90%） |
| 允许工具用坏 Allow tool break | 关 | 开：不再因耐久低于阈值停下，用到工具真正损坏为止（开着时耐久阈值不生效） |
| 自动切换工具 Auto switch tools | 开 | 当前工具耐久不够或已坏时，从背包主区换一把能用的备用工具进快捷栏；没有备用工具才停下 |
| 拾取掉落物 | 开 | 挖完是否走过去捡掉落 |
| 自动探索 Auto explore | 开 | 范围内没矿时是否自动向新区域探索（不限定方向，每段最多向外推进 40 格） |
| 探索策略 Explore strategy | Surface | `Surface`：朝地表任意方向向外走（寻路网格向上多留 40 格，方便翻山）；`Tunnel`：在当前高度附近打矿道向外 |
| 最大探索距离 Max explore | 512 | 自动探索离探索起点的最大水平距离，超过就停（64–10000）；开着下面的“超过上限后继续探索”则改为以当前位置重新起算 |
| 超过上限后继续探索 Keep exploring past the limit | 开 | 到达最大探索距离时不停止，以当前位置重新起算继续探索（7×24 连续运行用）；关掉则以 `Reached max exploration distance` 停止 |
| 允许搭桥 Allow bridge | 开 | 允许在坑/沟上放方块走过去（消耗快捷栏可放置方块） |
| 允许垫脚 Allow pillar | 开 | 允许跳起在脚下放方块上升（消耗快捷栏可放置方块） |
| 扫描预算 Scan budget | 3 ms | 扫描器每 tick 最多占用的时间（区块多时扫描会慢一些） |
| 自动战斗 Auto fight | 开 | 附近有敌对生物/被攻击时暂停挖矿先反击，打完恢复挖矿；关掉则只挨打不还手 |
| 受伤处理 When damaged | Continue task | 受到伤害时：`Continue task` 继续任务，`Stop task` 一掉血就停 |
| 战斗警戒半径 Fight range | 10 | 敌对生物进入这个范围且看得见时主动迎战（4–24 格）；被远程怪打时按 2 倍距离找攻击者 |
| 最低血量 Min health | 30% | 生命值低于最大生命的这个比例触发低血量应急（先撤离、自动吃食物/等自然回血，回不了血才停，0–90%）；关掉自动战斗时是直接停止线 |
| 自动复活 Auto respawn | 开 | 死亡（任何原因）后自动复活并继续当前任务；60 秒内连续死亡 5 次以 `Died 5 times within 60 seconds, stopping` 停止；极限模式复活成旁观者只能停 |
| 自动传送门返回 Auto portal return | 开 | 任务需要去另一个维度时（复活后维度不对，或直接下命令挖只在下界/只主世界生成的矿），自动找最近已点亮的下界传送门走进去传送过去继续任务；混合选矿先挖当前维度有的，剩下的只在另一维度生成的矿再走传送门；不会造门/点火；加载区块里没有门会朝外探索找门（最多到 Max explore distance） |
| 自动进食 Auto eat | 开 | 饥饿值掉到阈值以下时暂停挖矿吃快捷栏或副手里的普通食物，吃完继续（金苹果留给低血量应急）；关掉后不再自动吃 |
| 进食阈值 Eat at hunger | 14 / 20 | 饥饿值（0–20）≤ 该值时自动进食（1–19） |
| 自动清理 Auto clean | 关 | 运行中背包 36 格全满时，后台按规则把匹配的物品整组扔出去继续挖矿；关掉则恢复 `Inventory full, stopping` |
| 清理规则模式 Rule mode | Blacklist | `Blacklist` 扔列表里的物品；`Whitelist` 只保留列表里的物品；有耐久的工具/武器/护甲永不丢弃 |
| 清理列表 Drop list | 常见杂物 | 默认是 17 种常见杂物的黑名单（圆石、深板岩圆石、深板岩、石头、泥土、砂土、沙砾、沙子、红沙、安山岩、闪长岩、花岗岩、凝灰岩、方解石、下界岩、玄武岩、黑石），可增删或清空；物品 id 用 `minecraft:dirt` 形式 |

扫描范围固定为**所有已加载区块、高度不限**，不再有半径和 Y 范围设置；旧配置文件里的 `searchRadius` / `minY` / `maxY` 会被忽略。
界面按钮为英文（On/Off、Surface/Tunnel、Save/Cancel/Reset defaults）。

## 热更新（开发时改代码不用重启游戏）

机器人模块（`BotController`、寻路 `com.craftbot.path.*`、`WorldSnapshot`、自动战斗等）由独立的子类加载器加载，
可以通过 `/craftbot reload` 整套换新：

1. 用 IDEA 里的 **Build Project（Ctrl+F9）** 编译，或者命令行执行 `gradlew compileJava compileClientJava`（输出到 `build/classes/java/*`）；
2. 回到游戏，在聊天栏输入 `/craftbot reload`；聊天栏会提示 `Reloaded bot classes from: ...`；
3. 再执行 `/craftbot mine ...` 就用的新代码。正在运行的任务会在 reload 时被停掉，新模块从空闲状态开始。

说明：引导层（`CraftBotClient`、`CraftBotMod`、`com.craftbot.host.*`（含 Web UI 服务端 `WebUiServer`/`BotActions`）、`com.craftbot.client.render.*` 渲染层、`config`/`ore`、`BotInput`/`InputDriver`/`BotState`）不参与热重载，
改了这些类（比如命令注册、聊天提示格式、Web UI 服务端）仍需重启游戏；`fabric.mod.json`、Java 代码以外的资源改动也需重启（Web UI 的静态页面由 `WebUiServer` 从 classpath 读取，`src/main/resources/webui/` 重新构建后需重启游戏或重新打包才能被读到）。

## 已知限制

- 工具、方块只用快捷栏 0–8 格里的；食物可以放在快捷栏 0–8 格或副手（左手）里，放在背包里请先拖出来（机器人不会挪物品栏）
- 自动战斗只打近战、只使用快捷栏里评分最高的武器；不会射箭、不会举盾、不会主动喝药水；平时饿了只吃快捷栏或副手里的普通食物（金苹果留给低血量应急）
- 检查/编辑 `BotState`、`CraftBotConfig`、`BotService`、`BotActions`、`WebUiServer`、`CraftBotClient` 这类引导层类（含配置项增减、接口变更）后需要重启客户端，`/craftbot reload` 只重载机器人逻辑类（如 `BotController`、`ToolSupport`；`com.craftbot.host.*` 不重载）
- 只会挖**已加载**的区块（范围跟随客户端视距/服务器视距），不会主动加载远处区块（靠探索走过去让它们加载）
- 视距很大时已加载区块很多，每次扫描要几秒钟（action-bar 有进度）；找回已加载区域里最远的矿会分多段接近，路上耗时较长
- 游泳只在水面进行：冰封的水面、头顶有方块的低矮水道游不过去（会绕路）；不会潜泳
- 自动传送门返回只会走**已经点亮**的下界传送门（已加载区块里或朝外探索时找到的）；不会造门、不会用打火石点亮废弃传送门；找不到门/门不可用/20 分钟还没到达就停止；矿石的生成维度按原版写死在 `OreCatalog`（下界石英/远古残骸=下界，金矿=两界，其余=主世界），末地等其它维度不跨维度；开着它时“主世界挖下界石英”会自动去地狱而不是在主世界自动探索
- 自动化脚本在别人的公共服务器上通常不被允许，请留意服务器规则
- 长时间挂机前确保镐子耐久足够（耐久阈值会兜底）

## 开发与测试

```powershell
.\gradlew build               # 编译 + 单元测试 + 打包到 build\libs\craftbot-<version>.jar
.\gradlew test                # 只跑单元测试（配置/清理规则、矿石目录、A* 寻路/游泳/拾取目标/探索目标/岩浆搭桥/岩浆块盖板/两格高攀爬等 113 个）
.\gradlew runClient           # 启动开发客户端手动玩
.\gradlew runClientGameTest   # 客户端游戏内测试：45 个测试存档场景 + 2 个普通世界探索（约 8 分钟）
```

游戏内测试（48 次运行）覆盖：路线与目标高亮叠加层（执行中给出剩余路线与目标、目标被石头 3×3×3 完全包住时透视高亮仍能透过石头渲染出来（截图像素断言）、挖完/停止后清空并截图）、平地走位挖矿拾取、斜下方挖矿后走到矿洞口旁把掉落物捡起来、翻台阶/下落、两格高的矿道/台地（带方块时垫脚、没方块时挖出台阶）、
爬不上去的两格高墙不再原地一直跳（几十 tick 内判卡住而不是 400 tick 动作超时）、半空里规划的路线先等落地再校验、挖穿石墙、向下挖、垫脚上升、搭桥过坑、游过水渠并爬上岸、
路径地板中途消失后按实时环境重规划、雪层/泥巴/高草/树叶/小坑混合地形、60 格外的矿（分段接近）、
路线旁出现岩浆时重新规划绕行并继续挖到矿、岩浆块带前在岩浆块上垫方块踩过去（全程不掉血）、岩浆沟上把方块放进岩浆里搭桥过去（全程不掉血）、
自动战斗（_Fighting_ 状态下切到铁剑把挡路的僵尸打死再切回镐子继续挖到矿）、被有 AI 的僵尸追着打时反击打死它并继续挖矿而不是“受伤就停”、受伤阈值（高于阈值的一次掉血不停、低于阈值进入低血量应急、回不了血以 Low health 停止）、
苦力怕“打了就退”（有 AI 的苦力怕走来，铁剑砍 4 刀全程满血、没挨爆炸，打死后再挖到矿）、自动进食（饥饿值降到阈值以下进入 `EATING` 吃面包、不吃金苹果、吃完继续挖到矿；关掉 Auto eat 时不触发）、副手进食（食物只在副手（左手）时自动进食与空闲 Eat now 都能吃掉副手面包、不切换快捷栏选中格；主手拿圆石对着石墙吃副手面包时不会把圆石放出去）、自动复活（挖矿途中 `/kill @p` 后进入 `RESPAWNING`、自己复活并重新扫描继续把矿挖掉且不停止；关掉 Auto respawn 时以 `Player died, stopping` 停止；60 秒内连续死 5 次以 `Died 5 times within 60 seconds, stopping` 停止且不再挖矿）、自动传送门返回（地狱石室里挖下界石英时被 `/kill`：复活在主世界后进入 `PORTAL` 状态、在已加载区块里找到主世界高台上点亮的传送门、走进去站 4 秒被传回地狱，到达后重新扫描把石英矿挖掉且不停止；关掉 Auto portal 后不进入 `PORTAL` 状态、留在主世界以 no mineable target ore found 停止、地狱里的矿还在；以及不死也行：在主世界直接 `/craftbot mine quartz` 立刻进入找传送门的流程（不扫描主世界）、传进地狱后把石英矿挖掉）、背包自动清理（背包 36 格全满时黑名单模式把 dirt/cobblestone 整组扔到地上继续挖到矿、有耐久的镐子保留；白名单模式只保留 diamond/gold_ingot 并扔掉 dirt、没列出的铁镐受保护；关掉 Auto clean 时背包满照旧 `Inventory full, stopping`；空闲时手动 Clean now 扔 dirt）、低血量自动吃（金苹果从 2 个变 1 个、回血后继续挖到矿）、低血量先撤再停（有僵尸时距离从 4 格拉到 37 格、回不了血以 Low health 停止且没死）、挨打后扩大搜索（15 格外的骷髅被打一下后找出来打死再挖到矿）、缺少工具时不启动也不自动探索（聊天栏提示 `Missing tool`、发布 `missing_tool` 提醒且机器人不动）、有工具但范围内没矿时自动探索到上限停止、耐久不足停止、按住移动键不停止 + 停止快捷键（默认 K）停止、Web UI 本地服务（返回前端页面、状态快照含饥饿值/快捷栏食物/自动进食配置/背包物品/清理状态、SSE 推流、配置读写与越界规整（含进食阈值与清理规则规整）、缺防跨站头的写请求被拒、通过 API 启动并挖到矿再停止、`POST /api/eat` 空闲时立即吃面包（没东西可吃时 400）、`POST /api/clean` 空闲时按规则把 dirt 整组扔掉并更新快照（没有匹配物品时 400）、`/craftbot config` 给出 Web UI 地址且不再打开游戏内界面）、
聊天框开着继续挖矿 / 暂停菜单期间原地等待关掉后继续、`/craftbot reload` 热重载（换新类加载器后照常挖矿、运行中 reload 会停掉旧任务），
以及 `/craftbot` 各命令的反馈；最后在**两个普通世界**（默认世界预设、生存模式、真实地形）里让机器人以主世界不存在的
下界石英为目标自动探索，验证它能穿过真实地形（山、水、树林）一路向外推进到最大探索距离而不是被地形挡住停下。

开发笔记（已核实的 26.3 API）见 [docs/26.3-api-notes.md](docs/26.3-api-notes.md)。

## 进度

- [x] M0 工程骨架
- [x] M1 配置模型与 JSON 读写、分帧扫描器、矿石目标选择、`/craftbot` 命令（后续调整：扫描范围为所有已加载区块、高度不限）
- [x] M2 A* 寻路（走/跳/落/挖/垫脚/搭桥 + 危险规则 + 加权回退）
- [x] M3 执行器（走位、破坏、自动切工具、拾取）
- [x] M4 放置能力（垫脚、搭桥）
- [x] M5 自动探索模式（地表 / 矿道）
- [x] M6 安全与中断、设置界面、打磨与游戏内测试（设置界面后续改为 Web UI）
- [x] 地形适应（后续追加）：执行前实时校验 + 失效重规划、环形向外探索（不限定方向）、水面游泳/上岸、雪层/泥巴/草丛等非标准方块处理
- [x] 界面不打断（聊天/背包/设置界面；单人暂停原地等待）+ `/craftbot reload` 热重载
- [x] 挖矿可视化叠加层：地面绿色路线 + 当前目标方块透视高亮（半透明绿色填充 + 线框，穿墙可见）
- [x] 岩浆/岩浆块处理（下界实测反馈）：岩浆块上方垫方块踩过去、把方块放进岩浆里搭桥过岩浆沟/岩浆湖、没方块就绕路；不再斜穿脚下是岩浆块/岩浆的拐角，也不在撞墙时往旁边的岩浆块上跳
- [x] 两格高障碍不再原地一直跳（实测反馈）：非游泳动作先等玩家落地站定再校验/执行（半空里规划的路线按落地后的真实站位重规划）；卡死检测只看水平列、起跳不再清零计数（跳台阶 50 tick 判定卡住），重规划后挖掉挡路方块或垫脚上去
- [x] 自动战斗（实测反馈“一受伤就停，碰到怪很麻烦”）：不再一掉血就停；附近有敌对生物或被攻击时暂停挖矿，切武器近战反击（满蓄力、避开岩浆/深坑、不追远、不打 boss/中立怪），打完从当前位置重新规划继续挖矿；血量低于 Min health 才停；环境伤害 5 秒内连续 3 次才停；设置界面新增 Auto fight / Fight range / Min health
- [x] 自动战斗补强（用户追问“骷髅 苦力怕 蜘蛛能防得住吗”后全补上）：苦力怕“打了就退”（砍一刀退到 8.5 格外、引信熄灭、冷却回满再砍，引信点燃绝不靠近）；掉血后 4 秒内搜索半径翻倍（10→20）对付远处放冷箭的骷髅，追击范围按初始距离放宽到最多 32 格；低血量应急 `RETREATING`：先背离威胁逃到 16 格外 → 自动吃快捷栏食物（金苹果优先）/等自然回血 → 回到阈值以上恢复挖矿，15 秒/无进展/饿得回不了血才以 Low health 停止；卫道士、猪灵蛮兵、劫掠兽、烈焰人、唤魔者列入永不主动交战
- [x] Web UI 控制面板（替代游戏内设置界面）：模组内置本地 HTTP 服务（`com.craftbot.host.WebUiServer`，仅 127.0.0.1，SSE 每 500ms 推状态，API 支持状态/启动/停止/配置读写/热重载，Host + `X-CraftBot` 头防跨站），前端 `webui/` 用 React + Vite + Tailwind + shadcn/ui 构建到 `src/main/resources/webui/`；`/craftbot config` 改为在浏览器打开它，旧的 `CraftBotConfigScreen` 已移除；`BotActions` 统一了命令与 Web UI 的启动/停止逻辑
- [x] 自动进食（2026-12-28）：新状态 `EATING` + `AutoEat`（热重载包），饥饿值 ≤ `eatThreshold`（默认 14/20）时暂停挖矿吃快捷栏里营养最高的普通食物（不吃金苹果，留给低血量应急），吃完恢复原流程；战斗/低血量应急优先并会中断进食（未吃完不消耗）；Web UI 新增 Auto eat / Eat at hunger 设置、标题栏饥饿条、Launch a run 的 Eat now 按钮（`POST /api/eat`，空闲或挖矿中都能立即吃）、快照里的 `player.food/saturation/hotbarFood/eating`
- [x] 扫描进度条（2026-12-28）：action-bar 的扫描提示从一行文字改成进度条（44 根竖线 `|`，未扫黄色、已扫绿色，后面跟 `45% · 474/1057 chunks · 29841 found`，未加载区块 > 0 时显示 `N unloaded`）；`/craftbot status` 的进度也带文本进度条（`█`/`░`）；Web UI 总览卡片扫描阶段显示图形进度条（黄色底、绿色已扫，百分比、已扫描/总区块数、未加载数、已找到目标数），流程管线进度条在扫描阶段按真实扫描百分比前进；快照新增 `scan` 字段（`progress/scanned/total/unloaded/found`，非扫描阶段为 null），`BotService` 新增 `scanProgress()`
- [x] 移动进度条（2026-12-28）：探索、前往目标方块（含分段接近）、走向掉落物时的 action-bar 提示不再显示 `1/9` 这样的动作计数，改为和扫描一致的 44 根竖线进度条（未走部分是黄色、已走部分绿色，后面跟百分比）；进度按整条路径的行走距离计算（`PathExecutor.progress()`），当前动作内按玩家离动作起点的距离平滑推进；`/craftbot status` 的对应阶段也改为文本进度条（`Exploring ████░░… 45%`）
- [x] 背包自动清理（2026-12-28）：配置新增 `autoDrop`（默认关）/`dropMode`（`blacklist` 默认 / `whitelist`）/`dropItems`（物品 id 列表，规整成 `namespace:path`，见 `DropRules`；**默认是 17 种常见杂物的黑名单**，旧配置缺少 `dropItems` 时自动补上，显式空列表保持为空）；热重载包 `AutoDrop` 在运行中背包 36 格全满且 `autoDrop` 开着时，后台按规则用原版背包 Ctrl+Q 同款容器点击（`handleContainerInput` + `ContainerInput.THROW` button 1）把匹配物品整组扔出（每 2 tick 一组，不打断寻路/挖矿，100 tick 冷却），有耐久的工具/武器/护甲永不丢弃，拾取时跳过符合清理规则的掉落物；`BotService` 新增 `requestClean/isCleaning/cleanedStacks/cleanedItems`，Web UI 新增 `POST /api/clean`、Auto clean 设置页（Clean now、Auto clean 开关、黑/白名单、从当前背包点选物品、手输 id、Add common junk、当前背包的 Will drop/Keep/Protected 预览）、Mining run 页 Clean now 按钮，快照新增 `player.inventory/freeSlots` 与 `cleanup`；`/craftbot status` 配置摘要追加 auto clean。注意 `CraftBotConfig`/`BotService`/`WebUiServer`/`BotState` 是引导层类，需重启客户端才生效
- [x] 停止方式调整（2026-12-28）：玩家手动按移动/跳跃/攻击/使用键不再停止机器人（机器人驾驶时输入由 `BotInput`/`InputDriver` 接管，照常继续挖矿）；新增停止快捷键（默认 `K`，分类 CraftBot → Stop CraftBot，`CraftBotClient` 用 `KeyMappingHelper`/`KeyMapping.Category` 注册，中英文 lang），按键后走 `BotActions.stop()` 并聊天栏提示；与 `/craftbot stop`、Web UI Stop 一起是仅有的三种主动停止方式。`scenarioManualInputStop` 改为：按住前进键照常挖到矿，第二块矿执行中模拟按 K → `Stopped` 且矿石未被挖；`CRAFTBOT_GAMETEST_ONLY=manualInput` 单跑通过
- [x] 死亡自动复活（2026-12-28，用户要求“如果死了 不管怎么死的 都自己复活 然后继续执行任务”）：配置新增 `autoRespawn`（默认开，Web UI → Combat → Auto respawn 开关，`/craftbot status` 配置摘要追加 auto respawn）；新状态 `RESPAWNING`（Web UI 总览显示 Respawning）；`BotController.tick` 在安全检查之前用 `isDeadOrDying()` 捕获任何死因 → 取消旧任务、`LocalPlayer.respawn()` 发 `PERFORM_RESPAWN`（20 tick 未响应重发，200 tick 超时 `Respawn timed out, stopping`）→ 客户端换新 `ClientLevel`/`LocalPlayer` 后等 5 tick 且出生点区块加载出来 → 复位安全监控/战斗/进食/拾取/会话失败记录，用同一组矿石在新位置 `beginScan` 继续（`minedCount` 保留）；60 秒内连续死 5 次以 `Died 5 times within 60 seconds, stopping` 停止（`CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS/WINDOW_SECONDS`，快照 `limits.respawnLoopMaxDeaths/respawnLoopWindowSeconds`）；极限模式复活成旁观者以 `Died in hardcore mode (spectator), stopping` 停止；关掉 `autoRespawn` 恢复 `Player died, stopping`。注意 `BotState`/`CraftBotConfig`/`WebUiServer`/`CraftBotClient` 是引导层类，需重启客户端才生效
- [x] 副手（左手）进食（2026-12-28，用户实测“吃的东西拿在左手是检测不到的”）：`AutoEat`/`Retreat` 的食物搜索从快捷栏 0..8 扩到快捷栏 + 副手（`ToolSupport.OFFHAND_SLOT` = `Inventory.SLOT_OFFHAND` = 40，`inventory.getItem(40)` 取副手物品），快捷栏和副手一起按原评分挑（营养最高者优先，同分快捷栏优先）；副手食物直接 `gameMode.useItem(player, OFF_HAND)`，不切快捷栏选中格；Web UI 快照的 `hotbarFood` 改为快捷栏 + 副手的可食用总数（字段名不变，Eat now 按钮/提示文案同步改成“快捷栏 / 副手”）。坑：进食时必须按住 `options.keyUse`，吃完那一 tick 原版 `handleKeybinds` 会以为还按着右键立刻 `startUseItem()`——吃副手食物时它先试主手，会把主手拿着的方块放出去/用掉主手物品（gametest 里主手圆石对着石墙吃副手面包会少一块圆石并放下方块）；修复：`BotService.preTick(Minecraft)` 在每个 tick 最开头（`ClientTickEvents.START_CLIENT_TICK`，早于原版 `handleKeybinds`）调用，`AutoEat`/`Retreat` 发现这一口已结束（物品被吃掉或 `isUsingItem()` 已变 false）就立刻 `keyUse.setDown(false)` + `releaseUsingItem`，只松键不清 `eatSlot`（`tick` 还要靠它记账）。新增 gametest `scenarioAutoEatOffhand`（`CRAFTBOT_GAMETEST_ONLY=autoEatOffhand`）：① 只在副手放面包时自动进食吃到面包并继续挖到矿、选中格不变；② 空闲 Eat now 吃掉副手剩余面包；③ 主手圆石对着 2 格外 2 格高石墙吃副手面包，墙前那格仍是空气、圆石不掉（去掉 `preTick` 时该断言失败，验证过）

- [x] 缺少工具不再自动探索（2026-12-28，用户要求“删掉如果没有工具就开始自动探索的功能 不需要 如果缺少工具就toast提醒用户 chat里面也提醒一下”）：`BotController.startMining` 启动前用 `ToolSupport.oreGroupsWithoutHarvestTool` 按注册表里的矿石方块状态检查快捷栏有没有能正确采集的工具，所有目标矿石都缺工具时直接返回 null、不扫描不探索；`finishScan` / `continueToNextTarget` 在“扫到/剩下的候选矿都没有工具可挖”或“所有目标矿石都缺工具”时也停下（不再 `beginExploration`）；`PathExecutor` / `BlockDigger` 的 `REASON_NO_TOOL` 同样归为缺工具。统一走 `finishMissingTool`：停止任务，聊天栏 + action-bar 英文提示 `Missing tool: no tool in the hotbar can mine <矿石>. Put a suitable tool in hotbar slots 0-8, stopping`，游戏内 `SystemToast` 弹一条 CraftBot Toast，并发布 `BotNotice(id, kind="missing_tool", message)`（新文件 `host/BotNotice.java`，快照 `notice` 字段，无提醒时 null）。`BotService` 新增默认方法 `lastNotice()`，`startMining` 改为可返回 null；`BotActions.ActionResult` 加 `announcedInChat`（机器人已写聊天栏时 `/craftbot mine` 不再重复打印）；Web UI `POST /api/mine` 拒绝启动时返回 400。前端 `useBotNoticeToast` 按 `notice.id` 去重弹“缺少工具 / Missing tool”错误 Toast（8 秒，旧提醒初次加载不重放），`useRunFinishedToast` 跳过 `Missing tool` 前缀，`MiningControls.start()` 的 catch 遇到 `Missing tool` 不再弹通用“无法开始挖矿”Toast（避免双 Toast）；新增 i18n 键 `toast.missingTool`（en/zh）并已 `npm run build` 重建 `src/main/resources/webui/`（index-BE8b10tw.js）。gametest `scenarioAutoExplore` 改为两步：无镐子挖钻石 → 不启动/不移动/聊天栏含 `Missing tool`/`lastNotice()` 为 `missing_tool`；给镐子后挖主世界不存在的 quartz → 照常探索到上限；`scenarioAutoDrop` 第③步补一把镐子（否则会被缺工具直接拦下，而不是走到 `Inventory full` 检查）；`scenarioWebUi` 断言空闲快照 `notice` 为 null；`CRAFTBOT_GAMETEST_ONLY=explore` 可单跑。注意 `BotService` / `BotActions` / `WebUiServer` / `CraftBotClient` 是引导层类，需重启客户端才生效。
- [x] 受伤处理开关（2026-12-28，用户要求“添加开关：受到伤害是继续任务还是停止任务 这个要可以调整”）：配置新增 `damageAction`（`continue` 默认 / `stop`，旧配置缺键默认 `continue`，未知值回退 `continue`）；`BotController.checkSafety` 去掉旧的“自动战斗开着时 5 秒内连续掉血 3 次以 `Took repeated damage, stopping` 停止”，改为只看 `damageAction`：`stop` 时任何掉血（无论怪物还是环境伤害）立刻 `Took damage, stopping`（优先于自动战斗/低血量应急）；`continue` 时掉血本身永不停止（开着自动战斗时由 `tickCombat` 迎战视野内的敌对生物，关掉则不还手；关掉自动战斗且血量低于 `Min health` 仍直接 `Low health` 停止，开着则走撤离/进食/回血应急）。Web UI → Combat 新增 **When damaged / 受到伤害时** 分段控件（Continue task 继续任务 / Stop task 停止任务，`DamageActionControl`，i18n 中英键，更新 Auto fight 提示文案），`/craftbot status` 配置摘要加 `on damage continue|stop`；gametest 新增 `scenarioStopOnDamage`（`CRAFTBOT_GAMETEST_ONLY=stopOnDamage`：stop 模式下开着自动战斗挨 2 点伤害立刻停止且矿没挖；continue + 关自动战斗再挨 2 点照常继续挖到矿），`scenarioWebUi` 断言快照/PUT 规整 `damageAction`；单元测试 `CraftBotConfigTest` 补默认/往返/回退用例。`CraftBotConfig` / `CraftBotClient` 是引导层类，需重启客户端；Web UI 已 `npm run build` 重建。
- [x] Web UI 移动进度条（2026-12-28，用户反馈“前端这里直接用组件里面正常的进度条 不要用这个 MC 版的”）：总览卡片在 EXECUTING 阶段不再把 `progress` 字符串里的 `█`/`░` 文本进度条贴到页面上，改为和扫描卡片同款的移动进度卡片（Footprints 图标 + 路线名称 + 百分比 + `components/ui/progress.tsx` 的 Progress 图形进度条）；快照新增 `travel` 字段（`kind = target/approach/explore/pickup`、`progress` 0–1，非 EXECUTING 或无路线时为 `null`；`BotService` 新增默认方法 `travelProgress()`，`BotController` 用 `PathExecutor.progress()` 与 `goalKind` 实现，`host/TravelProgress.java`），前端新增 i18n 键 `travel.target/approach/explore/pickup`（en/zh，`lib/bot.ts` 的 `travelLabel`）；`/craftbot status` 文本与游戏内 action-bar 的进度条保持不变；`scenarioWebUi` 断言空闲快照 `travel` 为 `null`。`BotService`/`WebUiServer` 是引导层类，需重启客户端；Web UI 已 `npm run build` 重建。

- [x] 自动传送门返回（2026-12-28，用户先问“在地狱工作死了重生在主世界会不会自动找地狱门传送进去”，随后要求“请实现自动找地狱门并传送进去 并且也要开关 可控”）：配置新增 `autoPortal`（默认开，Web UI → Combat → Auto portal return，在 Auto respawn 下方且随 Auto respawn 折叠；`/craftbot status` 配置摘要加 `auto portal`）；`BotState` 新增 `PORTAL`（Web UI 显示 Using portal / 传送门返回，图标 DoorOpen，i18n `state.PORTAL.*`、`travel.portal`、`settings.combat.autoPortal(.Hint)`）；`BotController` 记录 `currentDimension`（每 tick 对比 `ClientLevel.dimension()`）与 `Session.dimension`（`beginScan` 时记下任务当前维度）：`resumeAfterRespawn` 发现重生维度和 `session.dimension` 不同且开着 `autoPortal` 就不再原地 `beginScan`，而是 `beginPortalTrip` 进入 `PORTAL` 状态——新 `PortalScanner`（`com.craftbot.client.scan`，和 `OreScanner` 一样分帧扫全部已加载区块、高度不限，只找 `Blocks.NETHER_PORTAL`）找最近的可站立传送门格（下方 `PathExecutor.isSupport`、上方 `isFree`，跳过已放弃的），`PortalGoal`（`com.craftbot.path`，只接受传送门格本身，与 `PlanOutcome` 新 `GoalKind.PORTAL / PORTAL_APPROACH / PORTAL_EXPLORE` 配合：太远/高差大走 BoxGoal 分段接近，已加载区块没有门用 RadialGoal 向外探索加载新区块；`travel.kind = "portal"`、action-bar `Moving to portal` / `Exploring for a portal`、`progressLabel` 加 `PORTAL` 的 Searching/Standing/Waiting 文本）；走进传送门格后 `state = PORTAL`、`portalWaitingInside`，每 tick `input.stop()` 原地等（`isInsidePortal` = `player.portalProcess.isInsidePortalThisTick()` 或脚/头方块是传送门），被挤出 10 tick 就走回去，站 200 tick 没传送就放弃该门（`failCurrentPortal`，最多 8 个门/失败、同一门 3 次移动失败，`onPortalMoveFailed/onPortalPlanFailed/onPortalExploreFailed`，战斗/进食/撤退/危险/过时重规划/加权重试都能按 GoalKind 正确回到传送门流程）；`onDimensionChanged` 在维度真的变化时先取消旧世界的规划/执行器/挖掘/扫描器：传送门返回中到达目标维度 → `portalArrived` 等 `levelReady`（hasClientLoaded + 区块已加载）+5 tick → `completePortalTrip` 复位会话进度并 `beginScan` 用同一组矿继续（已挖计数保留），落到别的维度就继续找门；非预期维度变化（玩家自己走进传送门等）则 `cancelWork` + 在新维度重新扫描。停止原因：`No nether portal found within N blocks, stopping`、`Portal search blocked (...), stopping`、`No reachable nether portal found, stopping`、`Portal travel timed out, stopping`。坑：26.3 的 `ResourceKey` 没有 `location()`，改用 `identifier()`；`Entity.portalProcess` 是 public 字段；gametest 里地狱没玩家时 `/execute in minecraft:the_nether run fill/setblock` 会报 `That position is not loaded`，要先 `execute in minecraft:the_nether run forceload add`；`/execute in minecraft:the_nether run kill @p` 可以杀到地狱里的玩家；测试里地狱石室要清空到 y=127 否则高度图把石室顶当遮挡、服务器回程传送门不会生成在石室里。测试：单元测试 112 个（+`PortalGoalTest` 3 个、`CraftBotConfigTest` autoPortal 默认/往返/回退）；gametest 新增 `scenarioPortalReturn`（`CRAFTBOT_GAMETEST_ONLY=portal`，33s 通过：主世界 y=64 高台点亮传送门 + setworldspawn，地狱 /8 处埋 27×27×29 石壳、内部清到 y=127 的石室并放石英矿 → 玩家传送进地狱挖矿中被杀 → 复活在主世界 → `PORTAL` 状态找到门走进去 → 站 4 秒传回地狱 → 重新扫描挖掉石英矿；关掉 autoPortal 后再杀 → 不进 PORTAL、主世界 `no mineable target ore found` 停止、矿还在）；`scenarioWebUi` 加 autoPortal 快照/PUT 断言；portal / webUi / autoRespawn 单跑均通过。`CraftBotConfig`/`BotState`/`CraftBotClient` 是引导层类，需重启客户端；Web UI 已 `npm run build` 重建（index-BtTLluC7.js）。 顺带修了全套测试暴露的一个旧问题：`BotController.tick` 在 `player/level == null`（离开世界）时清空 `lastNotice`，上一个世界发布的缺少工具提醒不再残留到下一个世界（`scenarioWebUi` 一开始断言空闲快照 `notice` 为 `null`，之前全套跑到这里会因 `scenarioAutoExplore` 留下的提醒失败）。

- [x] 主世界下命令也自动找传送门去对上维度（2026-12-28，用户补充“如果不是死亡了 也就是说直接在主世界下命令 也直接寻找最近的点亮的地狱门然后传送进去啊 挖远古残骸之前检测一下维度 如果是主世界不是地狱就去找传送门”）：`OreGroup` 加 `Set<OreDimension> dimensions`（新枚举 `com.craftbot.ore.OreDimension {OVERWORLD, NETHER}`；`OreCatalog`：`quartz`/`ancient_debris` 只有 NETHER、`gold` 两界都有（`#minecraft:gold_ores` 含下界金矿）、其余 7 种只有 OVERWORLD；`OreCatalogTest` 加 `generationDimensionsFollowVanillaWorldGen`）；`BotController` 新增 `missingOreDimension(session, current)`（当前维度里根本不生成的已选目标矿 → 它生成的另一个维度；末地等返回 null；`Session.depletedDimensions` 记录这趟已经找过没矿的维度避免来回跑）与 `travelForMissingOres(mc, player, level)`：`startMining` 在 `beginScan` 之前检查，目标矿都不在当前维度生成且开着 `autoPortal` → 不清扫当前维度、直接 `beginPortalTrip` 去对应维度（返回列数照常算好的 `StartInfo`，`BotActions` 的启动提示改成 “it only generates in another dimension, so the bot will find a Nether portal and travel there first”）；`finishScan`（扫完没有目标、在缺工具检查和自动探索判断之间）与 `continueToNextTarget`（当前维度目标耗尽时）也调用 `travelForMissingOres`，所以混合选矿（如默认全选在主世界）会先挖完主世界的矿、再走传送门去下界挖剩下的石英/远古残骸，下界找过没矿后不会回主世界再跑；`beginPortalTrip` 文案改为中性的 `Travelling to the Nether through a portal...` / 日志 `Portal travel started`。测试：`scenarioPortalReturn` 加第③阶段（玩家在主世界出生点直接 `/craftbot mine quartz`，开着 `autoExplore` 也不在主世界探索而是两 tick 内就进入找传送门/走向传送门、传进地狱后挖掉新放的石英矿且不停止），`scenarioAutoExplore` 第②步和 `scenarioNormalWorldExplore` 设 `cfg.autoPortal = false`（这两个场景要验证的是“当前维度没矿时的自动探索”，否则 quartz 会触发找传送门）；portal（44s）/ explore（33s）/ webUi（28s）单跑通过，全套 `runClientGameTest` 重跑通过（9m20s，BUILD SUCCESSFUL），`gradlew build` 过。`OreGroup`/`OreCatalog`/`OreDimension` 和 `BotActions` 是引导层类，需重启客户端才生效。

- [x] 传送门查找/进门重写（2026-12-30，用户发了截图：3 格宽、嵌进山坡、门底与地面齐平、门前一道凹槽和半砖的地狱门，“这样的地狱门在我的测试中 他找不到 走不进去 重新优化下算法”；截图里机器人正站在门前 `Exploring for a portal 45%`）：老算法有四个洞——(1) `PortalGoal` 只接一格坐标，进不去就整座门判死；(2) `failedPortals` 按单格记，3 格宽的门试 3 次就把 3 个底排格全拉黑，这一趟再也不回来，只能转为 `Exploring for a portal`；(3) 分段接近（`PORTAL_APPROACH`）的路点落在半空/山体里时直接放弃整座门，不重试；(4) 人已经站在门里/门口时不认，还硬要 A* 走进门格——门口有坑、半砖、台阶时网格把它判成不可达。重写：`PortalGoal` 改成多格目标（`List<BlockCoord> cells`，`heuristic` 取所有格里的最小值、`heuristicDown` 用最高的一格，保留单格构造器），portal 既是“任意一格到达”就算成功；`BotController` 把扫到的传送门方块按六邻接聚成 `PortalSite`（用入口格里字典序最小的那格的 `asLong()` 当整座门的稳定 key），`pickPortalSite` 只按**整座门**计距离/放弃，扫描途中每 4 tick 提前挑 24 格内的门；新增 `findNearbyPortalCell`（水平 2.6 格、垂直 ±2，只看有支撑+上方能容身的门格）和 `tickPortalWalkIn`：人已经在门里或门在脚边时不走寻路，直接面向门格中心按前进、需要时跳一下（`PORTAL_WALK_IN_MAX_TICKS = 80` 兜底，超时再退回寻路）；`planToPortal` 用全部入口格组 `PortalGoal`，整座门不可达时 `planPortalAdjacent` 改走到门口能站的邻格再跨进去（同一座门 3 次移动失败后触发）；`PORTAL_APPROACH` 不可达会缩短路点/放宽高度重试 3 次（`MAX_APPROACH_RETRIES`）；`tickExecuting` 顶层对 PORTAL/PORTAL_APPROACH/PORTAL_EXPLORE 都先看人是否已在门里（是就 `startPortalWait`）——找门路上路过一座门会直接迈进去。测试：`PortalGoalTest` 3 → 6 个（多格目标任意格都算终点、多格 `heuristic` 取最小、3 格宽门里一格被黑曜石堵死时选中另一格而单格目标判 UNREACHABLE）；gametest `portalRecessed` 场景加第 ③ 步（出生点就在门口 2 格内，断言日志出现 `walking straight in` 且直接传进地狱），portalRecessed（①②③ 全部 arrived=true）/ portal 单跑通过。

- [x] A* 寻路提速（2026-12-30，用户反馈“存档破基岩到顶层了，优化一下寻路算法吧，这个算法还是很有问题，经常要算很久 Planning path”）：三个根因——(1) `Pathfinder.Search` 热路径到处是对象：每条边上都 new `BlockCoord`/`PathAction`，`digs(Object...)` 变长参数把 int/float 装箱成 `Object[]`，g/父节点/动作三张 `HashMap<Long,…>` 加一个 `HashSet<Long>` 和 `PriorityQueue<OpenEntry>` 全在给 long/float 装箱，实测约 5.5 µs/节点（40 万节点 2 秒）；(2) 加权回退的启发式太钝（权重 2、向下按 8 tick/格），目标在脚下几十格、周围全是可挖岩层时会把一大片岩层摊开，40 万节点上限到了还找不到路；(3) 加权也撞上限后 `onPlanFailed` 还会把同一个目标从零再规划最多 3 次，每次都是 8 万 + 40 万节点。改动：`Search` 全部换成基本类型——节点表是并行的 `long[] keys / float[] g / int[] parent / MoveType[] move / int[] dig1..3 / place / attach / boolean[] closed`，开放集是手写二叉堆 `(float[] f, int[] node)`，去重是自己写的开放寻址 `long→int` 哈希表（容量按 `maxNodes` 预分配），一条边只有在真正改进节点时才写进节点表，`PathAction`/`BlockCoord` 只在找到路径后重建时创建；挖掘/放置方块用网格内相对坐标的 24 位编码（0 表示“没有”，每个动作最多 3 个挖掘格，顺序仍然保留）；新增第三档 `Options.greedy()`（权重 4、向下 12 tick/格），只在 `weighted()`（仍是 2 / 8）也撞上限时兜底；`BotController.onPlanFailed` 在两档都 `LIMIT_REACHED` 时直接把该目标拉黑换下一个（世界真的变了会走 stale 重规划，不计失败）。实测（同一网格、同一选项，旧实现 vs 新实现）：真实下界存档（半径 31/61，69 888 节点、23 步的路径）478 ms → 95 ms，路径完全一样；30 个深板岩洞穴样例旧实现 24/30 成功、56.6 s，新实现前两档同样 24/30（约快 4～7 倍），加上贪心兜底 **30/30**（兜底出的路平均更费时约三成，所以不提前用）；下界顶上（y=128 站在基岩上、远古残骸在 y=14、40 万节点上限打满）1.9 s → 约 0.9 s（含贪心兜底，按各档实测相加）。另外加了“连续规划失败就停”：同一个站位连续 12 个目标算满节点上限、或 96 个目标很快判定不可达（`MAX_PLAN_FAIL_SCORE`，两种按 8:1 计分，期间人没走开 4 格以上、也没有一次成功规划/开挖/探索）时，说明这里的矿根本到不了（典型：破基岩爬到顶层、矿全在脚下、下去的路不在寻路网格里），直接停下并提示 `No reachable target ore from here (N targets failed), stopping`，不再把每个候选目标都算一遍完整搜索。单元测试 113 个全过（含断言 path 里 `digs()` 顺序的用例）。
