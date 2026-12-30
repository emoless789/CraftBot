package com.craftbot.client.bot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.craftbot.CraftBotMod;
import com.craftbot.client.scan.OreScanner;
import com.craftbot.client.scan.PortalScanner;
import com.craftbot.client.world.WorldSnapshot;
import com.craftbot.host.BotNotice;
import com.craftbot.host.BotService;
import com.craftbot.host.OverlayView;
import com.craftbot.host.ScanProgress;
import com.craftbot.host.StartInfo;
import com.craftbot.host.TargetView;
import com.craftbot.host.TravelProgress;
import com.craftbot.config.ConfigManager;
import com.craftbot.config.CraftBotConfig;
import com.craftbot.ore.OreCatalog;
import com.craftbot.ore.OreDimension;
import com.craftbot.ore.OreGroup;
import com.craftbot.path.AdjacentGoal;
import com.craftbot.path.BlockCoord;
import com.craftbot.path.BoxGoal;
import com.craftbot.path.Goal;
import com.craftbot.path.Grid;
import com.craftbot.path.PathAction;
import com.craftbot.path.Pathfinder;
import com.craftbot.path.PickupGoal;
import com.craftbot.path.PortalGoal;
import com.craftbot.path.RadialGoal;
import com.craftbot.resilience.ErrorBudget;
import com.craftbot.resilience.ProgressWatchdog;
import com.craftbot.scan.ChunkScanPlan;
import com.craftbot.target.OreTarget;
import com.craftbot.target.TargetSelector;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 机器人控制器：客户端每 tick 驱动。完整流程：
 * 扫描（SCANNING）→ 后台 A* 规划（PLANNING）→ 沿路径执行（EXECUTING）→ 挖目标矿石（MINING）→ 拾取掉落（PICKING）→ 下一个目标/重扫；
 * 范围内没有可挖目标时自动探索新区域。安全监控（受伤、手动操作、岩浆、背包满、工具耐久）随时中止；
 * 打开聊天框/背包/暂停等界面不会停止（单人暂停时原地等待，关掉界面后继续）。
 * 实现 {@link BotService}：由 {@link com.craftbot.host.BotHost} 通过独立的类加载器实例化，支持 /craftbot reload 热重载。
 */
public final class BotController implements BotService {
	private static final int OVERLAY_INTERVAL_TICKS = 10;
	/** 进度条宽度（字符数）：扫描和移动（探索/前往目标/拾取）的 action-bar 竖线进度条和 /craftbot status 文本进度条都由它决定。 */
	private static final int SCAN_BAR_WIDTH = 44;
	/** action-bar 进度条的字符：44 根竖线，未完成部分是黄色，已完成的部分换成绿色。 */
	private static final String SCAN_BAR_PIPE = "|";
	/** /craftbot status 纯文本进度条（没有颜色）用：已完成部分 █，未完成部分 ░。 */
	private static final String SCAN_BAR_FILLED = "█";
	private static final String SCAN_BAR_EMPTY = "░";
	private static final int MAX_TARGET_FAILURES = 3;
	/**
	 * 同一处站位连续规划失败累积到多少分就停下。撞节点上限（算满了才失败，很贵）记 {@link #PLAN_FAIL_LIMIT_WEIGHT} 分，
	 * 很快就判定不可达（例如矿贴着岩浆挖不得）记 1 分：也就是连续 12 次“算满”或 96 个“不可达”。
	 * 站在基岩顶层这类到不了矿的地方，候选目标可能成千上万，没有这道保护会一个一个算过去。
	 */
	private static final int MAX_PLAN_FAIL_SCORE = 96;
	private static final int PLAN_FAIL_LIMIT_WEIGHT = 8;
	private static final int MAX_EXPLORE_FAILURES = 6;
	/**
	 * 无进展看门狗：忙碌状态下超过这么久既没挖到东西、也没离开原地（半径 {@link #WATCHDOG_MOVE_RADIUS} 格），
	 * 视为卡住，取消当前动作并重新扫描（当前目标记为失败，避免同一个目标反复卡死）。5 分钟远长于任何正常的挖掘/寻路/探索步骤。
	 */
	private static final int WATCHDOG_STALL_TICKS = 5 * 60 * 20;
	private static final double WATCHDOG_MOVE_RADIUS = 4.0;
	/** 意外错误预算：一分钟内超过这么多次异常就认为状态已经坏了，停止任务，否则原地恢复后继续。 */
	private static final int INTERNAL_ERROR_BUDGET = 5;
	private static final long INTERNAL_ERROR_WINDOW_TICKS = 60 * 20;
	/** 自动重连：进入世界后等待区块/服务器加载完成的最长时间（tick）。 */
	private static final int RECONNECT_WORLD_TIMEOUT_TICKS = 600;
	/** 路径执行到一半发现世界和规划快照不一致（被挖掉/沙子落下等）时，连续重规划的最多次数，超过就按普通失败计数。 */
	private static final int MAX_STALE_REPLANS = 8;
	/** 自动复活：发出复活请求后没等到服务器响应时的重发间隔（tick）。 */
	private static final int RESPAWN_RETRY_TICKS = 20;
	/** 自动复活：从死亡到复活成功（含等出生点区块加载完成）的最长时间（tick），超过就以 Respawn timed out 停止。 */
	private static final int RESPAWN_TIMEOUT_TICKS = 600;
	/** 自动复活：新的玩家对象出现后先等这么多 tick，让位置/血量同步完成再开始重新扫描。 */
	private static final int RESPAWN_SETTLE_TICKS = 5;
	/** 自动复活的死亡循环保护窗口（tick）：窗口内连续死亡达到 {@link CraftBotConfig#RESPAWN_LOOP_MAX_DEATHS} 次就停止。 */
	private static final int RESPAWN_LOOP_WINDOW_TICKS = CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS * 20;
	/** 传送门返回：站在传送门里大约多少 tick 会被服务器传送（生存 80 tick = 4 秒，进度条用）。 */
	private static final int PORTAL_EXPECTED_WAIT_TICKS = 80;
	/** 传送门返回：站在传送门里等传送的最长时间（tick），超过就认为这个传送门没生效，放弃它换下一个。 */
	private static final int PORTAL_WAIT_TIMEOUT_TICKS = 200;
	/** 传送门返回：被挤出传送门格后最多容忍多少 tick，超过就走回传送门格里继续等。 */
	private static final int PORTAL_LEAVE_TOLERANCE_TICKS = 10;
	/** 传送门返回：到达目标维度后先等这么多 tick（并等新区块加载完成）再重新扫描。 */
	private static final int PORTAL_ARRIVE_SETTLE_TICKS = 5;
	/** 传送门返回：一整趟（从开始找门到到达目标维度）的最长时间（tick，20 分钟），超时停止。 */
	private static final int MAX_PORTAL_TRIP_TICKS = 24000;
	/** 传送门返回：同一次返回里最多放弃多少个传送门/寻路失败，超过以 No reachable nether portal found 停止。 */
	private static final int MAX_PORTAL_FAILURES = 8;
	/** 传送门返回：同一个传送门连续失败多少次就放弃整座门。 */
	private static final int MAX_PORTAL_ATTEMPTS = 3;
	/** 传送门返回：紧挨着传送门（水平距离不超过这么多格）时不再寻路，直接朝门里走。 */
	private static final double PORTAL_WALK_IN_RANGE = 2.6;
	/** 传送门返回：直接朝门里走的最长 tick 数，走不进去就回到正常寻路。 */
	private static final int PORTAL_WALK_IN_MAX_TICKS = 80;
	/** 传送门返回：扫描途中发现这么近（水平距离）的可用传送门就立刻停止扫描先去走，不必等全部区块扫完。 */
	private static final double PORTAL_EARLY_PICK_DIST = 24.0;
	/** 传送门返回：分段接近的路点够不到时，缩短路点距离并放宽高度范围重试的最多次数。 */
	private static final int MAX_APPROACH_RETRIES = 3;
	/** 自动探索每段最多向外推进的水平距离（格）：寻路网格半径 56，必须留出余量。 */
	private static final int EXPLORE_STEP = 40;
	/** 探索失败后逐步缩小推进距离时的最小值。 */
	private static final int EXPLORE_MIN_STEP = 8;
	/** 直接寻路允许的最大高差（格）：寻路网格高度上限 240 行，留出上下余量。 */
	private static final int MAX_DIRECT_VERTICAL = 150;
	/** 分段接近时单段最多上升/下降的高度。 */
	private static final int MAX_APPROACH_VERTICAL = 110;
	/** 地表探索时寻路网格向上多留的高度（格），让一段路就能翻过较高的山坡。 */
	private static final int EXPLORE_UP_MARGIN = 40;
	/** 检测到掉血后把威胁搜索半径翻倍的时间窗口（tick）：骷髅每 2 秒左右一箭，窗口要覆盖到下一箭。 */
	private static final int DAMAGE_SEARCH_WINDOW_TICKS = 80;
	/** 检测到危险后重新规划，给新路径留出的执行宽限 tick 数（期间不再重复触发危险重规划）。 */
	private static final int DANGER_GRACE_TICKS = 80;
	/** 拾取：挖掉方块后等服务器生成掉落物并同步到客户端的宽限 tick 数（期间还没见到掉落物不算失败）。 */
	private static final int PICKUP_SPAWN_WAIT_TICKS = 20;
	/** 拾取：掉落物还在下落/被水冲时最多等多久，之后按它的当前位置规划。 */
	private static final int PICKUP_SETTLE_WAIT_TICKS = 80;
	/** 拾取：已经够得到掉落物后，等服务器确认收走的最多 tick 数（新掉落物有 10 tick 拾取延迟）。 */
	private static final int PICKUP_CONFIRM_TICKS = 30;
	/** 拾取：走完拾取路径后直接朝掉落物贴近的最多 tick 数。 */
	private static final int PICKUP_NUDGE_TICKS = 40;
	/** 拾取：整个拾取阶段（含等待、寻路、移动）的最长时间，超过就放弃这个掉落物继续挖下一个。 */
	private static final int PICKUP_MAX_TICKS = 600;
	/** 拾取：为同一个掉落物寻路的次数上限（路径失效/没走到会重新规划）。 */
	private static final int PICKUP_MAX_ATTEMPTS = 4;
	/** 拾取：新掉落物出现在刚挖掉的方块格这个半径内才算本次挖矿的掉落物。 */
	private static final double PICKUP_TRACK_RADIUS = 3.0;
	/** 拾取：寻找已跟踪掉落物的范围（以刚挖掉的方块格为中心，格）。 */
	private static final double PICKUP_SEARCH_XZ = 20.0;
	private static final double PICKUP_SEARCH_Y = 96.0;
	/** 拾取：开始挖目标前记下附近已有掉落物的范围，之后只追新出现的掉落物，避免被旧掉落物引走。 */
	private static final double PICKUP_SNAPSHOT_RADIUS = 24.0;
	/** 拾取：掉落物离玩家超过这个垂直距离就放弃（寻路网格高度 240，留出余量）。 */
	private static final double PICKUP_MAX_VERTICAL = 180.0;

	private final ConfigManager configManager;
	private final InputDriver input = new InputDriver();
	private final ExecutorService planner = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "craftbot-planner");
		thread.setDaemon(true);
		return thread;
	});
	private final BlockDigger digger = new BlockDigger();
	private final Combat combat = new Combat(input);
	private final Retreat retreat = new Retreat(input);
	private final AutoEat autoEat = new AutoEat(input);
	private final AutoDrop autoDrop = new AutoDrop();
	private final AutoReconnect reconnect = new AutoReconnect();
	private final ProgressWatchdog watchdog = new ProgressWatchdog(WATCHDOG_STALL_TICKS, WATCHDOG_MOVE_RADIUS);
	private final ErrorBudget internalErrors = new ErrorBudget(INTERNAL_ERROR_BUDGET, INTERNAL_ERROR_WINDOW_TICKS);

	private BotState state = BotState.IDLE;
	private Session session;
	private OreScanner scanner;
	private Set<String> activeOres = Set.of();
	private List<OreTarget> targets = List.of();
	private OreTarget currentTarget;
	private String lastSummary = "";
	/** 最近一次发布给 Web UI 的提醒（如缺少工具），随 noticeSeq 递增；读取方是 Web UI 的 HTTP 线程，所以是 volatile。 */
	private volatile BotNotice lastNotice;
	private long noticeSeq;
	private int tickCounter;
	private double lastHealth;
	private int safetyCounter;
	private int minedCount;
	private int dangerGraceTicks;
	/** 运行累计的 tick 数（暂停时不计），用来算掉血后的威胁搜索窗口。 */
	private int totalTicks;
	/** 最近一次掉血的 totalTicks：之后的一段时间里把威胁搜索半径翻倍（找远处放冷箭的骷髅等）。 */
	private int lastDamagedTick = -1000;
	// 自动复活（RESPAWNING）：死亡后客户端会换掉整个 ClientLevel 和 LocalPlayer，所以记下正在等死的那个玩家对象
	/** 死亡时的 LocalPlayer；复活成功后 mc.player 会变成另一个对象。 */
	private LocalPlayer deadPlayer;
	/** 进入自动复活（RESPAWNING）之后经过的 tick 数（含等待复活响应和出生点区块加载）。 */
	private int respawnTicks;
	/** RECONNECTING 状态：已经回到世界后等待玩家/区块加载完成经过的 tick 数。 */
	private int reconnectWorldTicks;
	/** 新的玩家对象出现之后经过的 tick 数。 */
	private int respawnedTicks;
	/** 最近一次发出复活请求时的 respawnTicks（RESPAWNING 期间 totalTicks 不前进，用它算重发间隔）。 */
	private int lastRespawnRequestAt;
	/** 死亡循环保护：当前窗口内连续死亡的次数。 */
	private int deathStreak;
	/** 死亡循环保护：这一轮连续死亡的第一次死亡时的 totalTicks。 */
	private int deathStreakStartTick;
	// 维度跟踪与传送门返回（PORTAL 状态 / GoalKind.PORTAL*）
	/** 上一 tick 客户端所在的维度（ClientLevel.dimension()）：维度变化时据此发现传送/穿越，旧世界的执行器/扫描器都作废。 */
	private ResourceKey<Level> currentDimension;
	/** 传送门前往进行中时要到达的目标维度（任务原来所在的维度，或目标矿石生成的下界/主世界）；没有进行时为 null。 */
	private ResourceKey<Level> portalTargetDimension;
	/** PORTAL 状态：正在分帧扫描已加载区块找传送门时用的扫描器；没在扫描时为 null。 */
	private PortalScanner portalScanner;
	/** 正在前往（或正在等待被传送）的传送门：离玩家最近的那个入口格（底排能站进去的传送门方块格）。 */
	private BlockPos portalPlanTarget;
	/** 当前传送门整座门的全部入口格（底排 2～3 格都能站进去）：寻路目标是其中任意一格，不再只盯最近的那一格。 */
	private List<BlockPos> portalSiteCells = List.of();
	/** 当前传送门整座门的标识（整座门只记一次放弃，不按格子重复计数）。 */
	private long portalSiteKey;
	/** 当前 PORTAL 规划的目标是“传送门门口旁边能站的格子”（走到了直接朝门里走），而不是传送门格本身。 */
	private boolean portalAdjacentPlan;
	/** PORTAL 状态：正在直接朝身边的传送门里走（不经过寻路，适用于门就在一两格之外的场景）。 */
	private boolean portalWalkInActive;
	private int portalWalkInTicks;
	/** 分段接近路点的失败次数（缩短路点、放宽高度范围重试）。 */
	private int portalApproachFailures;
	/** 已经放弃的传送门（整座门一个标识：不可达、走不过去或站进去没被传送）。 */
	private final Set<Long> failedPortals = new HashSet<>();
	/** 每个传送门已经尝试寻路/走过去失败的次数（按整座门计）。 */
	private final Map<Long, Integer> portalAttempts = new HashMap<>();
	/** 本次返回累计放弃的传送门次数，达到 {@link #MAX_PORTAL_FAILURES} 就停止。 */
	private int portalFailures;
	/** PORTAL 状态：true = 正站在传送门里等服务器传送；false = 正在扫描区块找传送门。 */
	private boolean portalWaitingInside;
	/** PORTAL 状态：已经到达目标维度，正在等新区块加载完成再重新扫描。 */
	private boolean portalArrived;
	/** PORTAL 状态：站在传送门里等的 tick 数 / 连续不在传送门里的 tick 数。 */
	private int portalWaitTicks;
	private int portalNotInsideTicks;
	/** 到达目标维度后已经等待的 tick 数。 */
	private int portalArrivedTicks;
	/** 本次传送门返回累计经过的 tick 数（超时兜底）。 */
	private int portalTripTicks;
	/** 传送门搜索的探索锚点和失败计数（已加载区块里没有传送门时朝外探索，让新区块加载后再找）。 */
	private BlockPos portalExploreAnchor;
	private int portalExploreFailures;
	/** 进入战斗前的挖矿状态和目标类型：战斗结束后从这里恢复。 */
	private BotState stateBeforeCombat;
	private GoalKind goalKindBeforeCombat;
	/** 进入自动进食前的挖矿状态和目标类型：吃完后从这里恢复。 */
	private BotState stateBeforeEat;
	private GoalKind goalKindBeforeEat;
	/** Web UI 的 Eat now 请求：下一个 tick 生效（空闲时直接吃，挖矿中途用进食打断并吃完恢复）。 */
	private volatile boolean manualEatRequested;
	/** Web UI 的 Clean now 请求：下一个 tick 生效（空闲或挖矿中都在后台扔，不打断当前流程）。 */
	private volatile boolean manualCleanRequested;

	// 规划
	private Future<PlanOutcome> planFuture;
	private long planRequestId;
	private int planningTicks;
	private GoalKind goalKind = GoalKind.NONE;
	/**
	 * 预规划（挖掘/拾取期间在后台线程为“下一个目标”提前跑好的路径）：
	 * 当前目标一结束（挖掉/失败换目标）就直接拿来执行，不用再等一次 Planning path。
	 */
	private Future<Preplan> preplanFuture;
	/** 已经算好、等待被采用的预规划结果（目标/站位对不上时丢弃）。 */
	private Preplan preplan;
	/** 预规划请求序号：每次发起/取消预规划都递增，用来判断回来的结果是否还是“当前这一个”。 */
	private long preplanRequestId;
	/** 连续规划失败计数与开始计数时的站位（见 {@link #MAX_PLAN_FAIL_SCORE}）。 */
	private int planFailStreak;
	private int planFailScore;
	private BlockPos planFailAnchor;

	/** 一份预规划结果：为哪个目标规划的、从哪个站位出发、以及求解结果。 */
	private record Preplan(long id, OreTarget target, int startX, int startY, int startZ, Pathfinder.Result result) {
	}

	/**
	 * 后台扫描的剩余部分：先用 findScan 找到最近的矿立刻开挖，剩下的区块列继续在主线程分帧扫完，
	 * 扫到更多目标就并入 targets（不动正在走的那一个），没有目标时还能作为“真的没矿”的判断依据。
	 */
	private boolean scannerContinuesAfterFound;
	private boolean scanFoundDispatched;
	/** 触发“先开挖再续扫”时的任务身份：扫描器续扫期间的每 tick 都对照它，任务换了/停止了就丢掉扫描器。 */
	private Session scanSession;
	/** 续扫时已并入 targets 的目标数（避免每 tick 重复合并同一批扫描结果）。 */
	private int scanMergedFoundCount;
	/** firstUsableFound 的扫描游标：已经检查过的 found 条目不再重查。 */
	private int scanCursor;
	/** 续扫到的目标太多时一次性并入的次数上限（防止大批量重复排序把主线程拖慢）。 */
	private static final int SCAN_MERGE_BATCH = 512;

	// 执行
	private PathExecutor executor;

	/** 给渲染线程每帧读取的不可变快照：每 tick 在主线程重建后整体替换。 */
	private volatile OverlayView overlayView = OverlayView.EMPTY;
	/** targets → 不可变 TargetView 列表的缓存：targets 列表引用不变时每 tick 直接复用，避免每 tick 重建上万对象。 */
	private List<OreTarget> highlightSource;
	private List<TargetView> highlightCache = List.of();
	/** containsTarget(currentTarget) 的缓存键与结果，避免每 tick 在候选上万时扫一遍整个列表。 */
	private List<OreTarget> listedSource;
	private OreTarget listedTarget;
	private boolean listedResult;

	// 拾取
	/** 当前要拾取的掉落物来自哪个方块（刚挖掉的目标矿石）。 */
	private BlockPos pickupOrePos;
	/** 开始走向/挖目标之前就已经存在的掉落物 id：之后新出现的才算这次挖矿的掉落物。 */
	private Set<Integer> pickupKnownItemIds = Set.of();
	/** 已经从目标矿石格附近认出来的本次掉落物 id，之后一直跟踪（即使它掉远了/移走了）。 */
	private final Set<Integer> pickupTrackedIds = new HashSet<>();
	/** PICKING 状态的 tick 数（等掉落物出现、等服务器确认收走）。 */
	private int pickTicks;
	/** 整个拾取阶段（含拾取寻路和执行）累计的 tick 数。 */
	private int pickupElapsedTicks;
	/** 连续够得着掉落物的 tick 数。 */
	private int pickReachTicks;
	/** >=0 表示正在直接朝掉落物贴近（走完拾取路径后让玩家站到格子中间）；-1 表示没有在贴近。 */
	private int pickNudgeTicks = -1;
	/** 已经为这个掉落物发起的拾取寻路次数。 */
	private int pickAttempts;

	private enum GoalKind {
		NONE, TARGET, APPROACH, EXPLORE, PICKUP,
		/** 走向某个传送门格（最后一段，目标就是站在传送门里）。 */
		PORTAL,
		/** 传送门太远/高差太大，先朝它走一段路点。 */
		PORTAL_APPROACH,
		/** 已加载区块里没有传送门，朝外探索一段加载新区块后再找。 */
		PORTAL_EXPLORE
	}

	private record PlanOutcome(long id, OreTarget target, GoalKind kind, Goal goal, int targetY, int radius,
			Pathfinder.Result result, boolean weighted) {
	}

	private static final class Session {
		final Set<String> ores;
		final OreCatalog.GroupMatcher matcher;
		final Set<Long> failedTargets = new HashSet<>();
		final Map<Long, Integer> targetFailures = new HashMap<>();
		boolean exploring;
		BlockPos exploreAnchor;
		int exploreFailures;
		int staleReplans;
		/** 任务（最近一次扫描/挖矿）所在维度：死亡重生后不在这个维度就要靠传送门回去（Auto portal）。 */
		ResourceKey<Level> dimension;
		/** 开始任务时连接的多人服务器（单人/局域网/Realm 为 null）：非预期断线后用来自动重连。 */
		ServerData server;
		/** 本次任务已经开始的自动探索“段”数：到达探索距离上限后以当前位置重新起算时递增（只用于日志）。 */
		int exploreLegs;
		/** 本次任务里已经找过并确认没有可挖目标的维度：只在另一个维度生成的矿石不会再把机器人从“另一个维度”拉回来来回跑。 */
		final Set<ResourceKey<Level>> depletedDimensions = new HashSet<>();

		Session(Set<String> ores, OreCatalog.GroupMatcher matcher) {
			this.ores = ores;
			this.matcher = matcher;
		}
	}

	public BotController(ConfigManager configManager) {
		this.configManager = configManager;
	}

	// ---------------------------------------------------------------- 对外接口

	public InputDriver inputDriver() {
		return input;
	}

	public BotState state() {
		return state;
	}

	/** 是否有任务在运行（从 /craftbot mine 开始到停止/完成）。 */
	public boolean isBusy() {
		return session != null;
	}

	/** 当前或最近一次扫描器；从未扫描或已停止时为 null。 */
	public OreScanner scanner() {
		return scanner;
	}

	public Set<String> activeOres() {
		return activeOres;
	}

	/** 当前已知的可挖目标（按距离由近到远）。 */
	public List<OreTarget> lastTargets() {
		return targets;
	}

	public String lastSummary() {
		return lastSummary;
	}

	@Override
	public BotNotice lastNotice() {
		return lastNotice;
	}

	public OreTarget currentTarget() {
		return currentTarget;
	}

	public int minedCount() {
		return minedCount;
	}

	public boolean isExploring() {
		return session != null && session.exploring;
	}

	/** 给 /craftbot status 用的一行进度描述。 */
	public String progressLabel() {
		if (state == BotState.EATING && autoEat.isActive()) {
			return autoEat.describe();
		}
		if (session == null) {
			return lastSummary.isEmpty() ? "Idle" : lastSummary;
		}
		return switch (state) {
			case SCANNING -> String.format(Locale.ROOT, "Scanning %s %d%% (%d/%d chunks)", scanBar(scanner.progress()),
					Math.round(scanner.progress() * 100.0), scanner.scannedColumns(), scanner.totalColumns());
			case PLANNING -> goalKind == GoalKind.PICKUP ? "Planning path to drops..." : "Planning path...";
			case EXECUTING -> {
				if (executor == null) {
					yield "Executing";
				}
				double progress = clamp01(executor.progress());
				yield String.format(Locale.ROOT, "%s %s %d%%", executeLabel(), scanBar(progress),
						Math.round(progress * 100.0));
			}
			case MINING -> currentTarget == null ? "Mining" : "Mining " + OreCatalog.displayName(currentTarget.groupId())
					+ " (" + currentTarget.x() + ", " + currentTarget.y() + ", " + currentTarget.z() + ")";
			case PICKING -> "Picking up drops";
			case RETREATING -> retreat.isActive() ? retreat.describe() : "Retreating";
			case FIGHTING -> combat.describe();
			case EATING -> autoEat.isActive() ? autoEat.describe() : "Eating";
			case RESPAWNING -> "Respawning...";
			case RECONNECTING -> reconnect.describe();
			case PORTAL -> portalLabel();
			default -> "Idle";
		};
	}

	@Override
	public ScanProgress scanProgress() {
		if (state != BotState.SCANNING || scanner == null) {
			return null;
		}
		return new ScanProgress(scanner.progress(), scanner.scannedColumns(), scanner.totalColumns(),
				scanner.unloadedColumns(), scanner.found().size());
	}

	@Override
	public TravelProgress travelProgress() {
		if (state != BotState.EXECUTING || executor == null) {
			return null;
		}
		return new TravelProgress(travelKind(), clamp01(executor.progress()));
	}

	/** Web UI 的 Eat now：立即从快捷栏或副手吃东西（空闲时也能用）。必须在客户端主线程调用。 */
	@Override
	public boolean requestEat() {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null || player.isDeadOrDying()) {
			return false;
		}
		if (!AutoEat.canManualEat(player, configManager.config())) {
			return false;
		}
		manualEatRequested = true;
		return true;
	}

	/** Web UI 的 Clean now：立即按清理规则把背包里匹配的物品整组扔出去（空闲或挖矿中都能用）。必须在客户端主线程调用。 */
	@Override
	public boolean requestClean() {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null || player.isDeadOrDying()) {
			return false;
		}
		CraftBotConfig cfg = configManager.config();
		if (!AutoDrop.containerReady(player) || !AutoDrop.hasDroppable(player, cfg)) {
			return false;
		}
		manualCleanRequested = true;
		return true;
	}

	@Override
	public boolean isCleaning() {
		return autoDrop.isActive();
	}

	@Override
	public int cleanedStacks() {
		return autoDrop.droppedStacks();
	}

	@Override
	public int cleanedItems() {
		return autoDrop.droppedItems();
	}

	// ---------------------------------------------------------------- 生命周期

	/** 开始执行“扫描 → 寻路 → 挖掘 → 拾取 → 探索”循环。ores 应已通过 {@link OreCatalog#sanitize} 且非空。 */
	@Override
	public StartInfo startMining(ClientLevel level, LocalPlayer player, Set<String> ores) {
		cancelWork();
		Set<String> sanitized = OreCatalog.sanitize(ores);
		List<String> noTool = ToolSupport.oreGroupsWithoutHarvestTool(player, sanitized, configManager.config().toolSwitch);
		if (!sanitized.isEmpty() && noTool.size() == sanitized.size()) {
			// 快捷栏里没有任何能挖目标矿石的工具：不扫描也不自动探索，直接停下并在聊天栏/Toast 里提醒玩家
			activeOres = Collections.unmodifiableSet(sanitized);
			minedCount = 0;
			finishMissingTool(Minecraft.getInstance(), missingToolMessage(noTool));
			return null;
		}
		session = new Session(sanitized, OreCatalog.matcher(sanitized));
		session.server = Minecraft.getInstance().getCurrentServer();
		watchdog.reset();
		internalErrors.clear();
		activeOres = Collections.unmodifiableSet(sanitized);
		targets = List.of();
		currentTarget = null;
		lastSummary = "";
		lastHealth = player.getHealth();
		safetyCounter = 0;
		minedCount = 0;
		totalTicks = 0;
		lastDamagedTick = -1000;
		combat.reset();
		retreat.end(Minecraft.getInstance());
		stateBeforeCombat = null;
		deathStreak = 0;
		deathStreakStartTick = 0;
		currentDimension = level.dimension();
		// 目标矿石只在另一个维度生成（例如在主世界挖远古残骸/下界石英）：不用在当前维度空扫，开着 Auto portal 就直接找传送门过去
		ResourceKey<Level> travelTarget = configManager.config().autoPortal
				? missingOreDimension(session, level.dimension())
				: null;
		if (travelTarget != null) {
			session.depletedDimensions.add(level.dimension());
			CraftBotMod.LOGGER.info("Target ore(s) {} do not generate in {}, travelling through a portal to {}",
					sanitized, level.dimension().identifier(), travelTarget.identifier());
			Minecraft mc = Minecraft.getInstance();
			beginPortalTrip(mc, player, level, travelTarget);
			int chunkRadius = Math.max(2, Math.min(40, mc.options.renderDistance().get() + 2));
			BlockPos origin = player.blockPosition();
			int planned = OreScanner.loadedColumns(level, origin.getX(), origin.getZ(), chunkRadius).size();
			return new StartInfo(planned, level.getMinY(), level.getMaxY());
		}
		beginScan(level, player);
		return new StartInfo(scanner.totalColumns(), scanner.minY(), scanner.maxY());
	}

	/** 停止（/craftbot stop）。 */
	public void stop() {
		cancelWork();
		dropScanner();
		session = null;
		state = BotState.IDLE;
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		lastSummary = "Stopped";
	}

	/** 停掉并丢弃当前扫描器（含“先开挖、剩余区块续扫”的状态）。 */
	private void dropScanner() {
		if (scanner != null) {
			scanner.stop();
		}
		scanner = null;
		scanSession = null;
		scanFoundDispatched = false;
		scanMergedFoundCount = 0;
		scanCursor = 0;
	}

	/** 被热重载替换前调用：停掉机器人、取消规划并关闭后台规划线程。 */
	@Override
	public void dispose() {
		cancelWork();
		dropScanner();
		session = null;
		state = BotState.IDLE;
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		planner.shutdownNow();
	}

	@Override
	public TargetView describeCurrentTarget(double px, double py, double pz) {
		OreTarget target = currentTarget;
		if (target == null) {
			return null;
		}
		return new TargetView(target.x(), target.y(), target.z(), target.groupId(), target.distanceTo(px, py, pz));
	}

	@Override
	public List<TargetView> describeTargets(double px, double py, double pz) {
		return describeTargets(px, py, pz, targets.size());
	}

	/** 只要最近的 limit 个候选（已按距离排序）：Web UI 每次快照只展示前几个，没必要为上万候选全建一遍对象。 */
	@Override
	public List<TargetView> describeTargets(double px, double py, double pz, int limit) {
		int count = Math.max(0, Math.min(limit, targets.size()));
		List<TargetView> views = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			OreTarget target = targets.get(i);
			views.add(new TargetView(target.x(), target.y(), target.z(), target.groupId(), target.distanceTo(px, py, pz)));
		}
		return views;
	}

	@Override
	public int targetCount() {
		return targets.size();
	}

	@Override
	public OverlayView overlayView() {
		return overlayView;
	}

	/**
	 * 每个客户端 tick 最开头（原版 handleKeybinds 之前）调用：进食（自动/手动/低血量应急）这一口结束时立刻松开机器人按着的使用键并取消使用，
	 * 不让原版以为还按着使用键而在同一 tick 自动开始下一口（吃副手食物时 startUseItem 会先试主手，可能放出方块或用掉主手物品）。
	 */
	@Override
	public void preTick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null) {
			return;
		}
		autoEat.releaseUseKeyIfFinished(mc, player);
		retreat.releaseUseKeyIfFinished(mc, player);
	}

	/** 客户端每 tick 调用。 */
	@Override
	public void tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		if (player == null || level == null) {
			// 离开世界（回到标题界面/换存档）：上一个世界发布的提醒（如缺少工具）不能留到下一个世界
			lastNotice = null;
			if (state == BotState.RECONNECTING) {
				tickReconnecting(mc);
				return;
			}
			if (session != null && beginReconnect(mc)) {
				// 服务器非预期断开：任务保留，等退避时间后重新连接原服务器（见 AutoReconnect）
				return;
			}
			if (session != null || state != BotState.IDLE || autoEat.isActive() || autoDrop.isActive()
					|| manualCleanRequested) {
				hardReset(mc);
			}
			return;
		}
		if (session == null) {
			if (mc.isPaused()) {
				// 单人暂停时世界冻结：手动进食/清理请求留着，恢复后继续
				return;
			}
			currentDimension = level.dimension();
			tickIdleCleanup(mc, player);
			if (manualEatRequested || autoEat.isActive() || state == BotState.EATING) {
				tickIdleEating(mc, player);
				return;
			}
			if (input.isActive()) {
				input.stop();
			}
			return;
		}
		if (mc.isPaused()) {
			// 单人游戏暂停（ESC 暂停菜单 / F3+Esc）：世界冻结、玩家不 tick，机器人原地等着：
			// 不计卡死、不走规划超时；界面关掉后从原状态继续。
			return;
		}
		if (state == BotState.RECONNECTING) {
			// 重新连接成功（玩家已经回到世界）：等加载完成后重新扫描继续任务
			tickReconnected(mc, player, level);
			return;
		}
		// 维度跟踪：走进传送门被传送/被服务器换维度时，旧的执行器、规划快照、扫描器都绑定旧世界，必须在这里发现并处理
		ResourceKey<Level> dimension = level.dimension();
		if (currentDimension == null) {
			currentDimension = dimension;
		} else if (!currentDimension.equals(dimension)) {
			ResourceKey<Level> from = currentDimension;
			currentDimension = dimension;
			if (state != BotState.RESPAWNING) {
				// 死亡自动复活时的换维度（地狱死→主世界重生）由 RESPAWNING 自己处理，这里只更新记录
				onDimensionChanged(mc, player, level, from);
			}
		}
		if (state == BotState.RESPAWNING) {
			// 死亡界面不是暂停界面，单人游戏里死亡后世界照常 tick：这里请求复活并等新的玩家/世界就绪后重新扫描继续任务
			tickRespawning(mc, player, level);
			return;
		}
		if (player.isDeadOrDying() || player.getHealth() <= 0f) {
			// 任何死因（怪物、岩浆、摔落、虚空、溺水、/kill……）最终都是 isDeadOrDying：开着自动复活就复活后继续
			onPlayerDied(mc, player, level);
			return;
		}
		// 背包清理在后台进行（逐组扔出），不打断当前流程；开启自动清理且背包满了时在这里开始
		startCleanupIfNeeded(player, configManager.config());
		if (autoDrop.tick(mc, player, configManager.config()) == AutoDrop.Status.DONE) {
			overlay(player, autoDrop.lastSummary());
		}
		String unsafe = checkSafety(mc, player, level);
		if (unsafe != null) {
			finish(mc, unsafe);
			return;
		}
		totalTicks++;
		try {
			CraftBotConfig cfg = configManager.config();
			// 无进展看门狗：挖矿/寻路/探索等忙碌状态下长时间既没挖到东西也没离开原地，视为卡住，重新扫描
			if (watchdog.observe(totalTicks, isWatchedState(), player.getX(), player.getY(), player.getZ(), minedCount)) {
				recoverFromStall(mc, player, level);
				return;
			}
			// 低血量应急：生命值低于阈值又开着自动战斗时，先撤离/吃食物或等回血，回不来才以 Low health 停止
			if (cfg.autoFight && !retreat.isActive() && isLowHealth(player, cfg)) {
				beginRetreat(mc, player, level);
			}
			if (retreat.isActive()) {
				Retreat.Status status = retreat.tick(mc, player, level, cfg);
				if (status == Retreat.Status.RETREATING) {
					if (totalTicks % OVERLAY_INTERVAL_TICKS == 0) {
						overlay(player, retreat.describe());
					}
					return;
				}
				finishRetreat(mc, player, level, status);
				return;
			}
			// 自动战斗：附近有敌对生物/被打了就暂停挖矿先反击，威胁清掉后恢复之前的状态
			if (tickCombat(mc, player, level)) {
				return;
			}
			// 自动进食（饥饿值 ≤ 阈值）/ 手动 Eat now：暂停当前动作吃东西，吃完恢复之前的状态
			if (tickAutoEat(mc, player, level, cfg)) {
				return;
			}
			// 附近有岩浆/流体/危险方块时不再直接停止：取消当前动作并按最新环境重新规划绕开
			if (dangerGraceTicks > 0) {
				dangerGraceTicks--;
			// PORTAL 状态自己处理寻路/危险（走向传送门时由 EXECUTING + GoalKind.PORTAL* 负责重规划；在传送门里等传送的几秒也不算危险）
			} else if (state != BotState.SCANNING && state != BotState.PLANNING && state != BotState.PORTAL
					&& dangerNearby(level, player)) {
				onDangerDetected(mc, player, level);
				return;
			}
			// 拾取阶段（等待掉落物、为拾取寻路、走向掉落物）总时长兜底：太久够不到就放弃这个掉落物
			if ((state == BotState.PICKING || goalKind == GoalKind.PICKUP) && ++pickupElapsedTicks > PICKUP_MAX_TICKS) {
				CraftBotMod.LOGGER.info("Pickup timed out after {} ticks near {}", pickupElapsedTicks, pickupOrePos);
				abandonPickup(mc, player, level);
				return;
			}
			switch (state) {
				case SCANNING -> tickScan(mc, player, level);
				case PLANNING -> tickPlanning(mc, player, level);
				case EXECUTING -> tickExecuting(mc, player, level);
				case MINING -> tickMining(mc, player, level);
				case PICKING -> tickPicking(mc, player, level);
				case PORTAL -> tickPortal(mc, player, level);
				default -> {
				}
			}
			// 已经开挖后，扫描器剩下的区块列在后台继续分帧扫完（新目标并入候选列表）
			tickScanContinuation(level, player);
		} finally {
			// 状态可能在本 tick 内切换（规划完成、开始执行、挖完进入拾取、战斗开始/结束等），统一在 tick 末尾生成渲染快照
			refreshOverlay(player);
		}
	}

	/** 按当前状态重建给渲染层用的路线/目标快照（只在客户端主线程调用）。 */
	private void refreshOverlay(LocalPlayer player) {
		if (session == null || state == BotState.RESPAWNING || state == BotState.RECONNECTING) {
			overlayView = OverlayView.EMPTY;
			return;
		}
		double px = player.getX();
		double py = player.getY();
		double pz = player.getZ();
		TargetView target = null;
		if (currentTarget != null && goalKind != GoalKind.PICKUP
				&& (state == BotState.PLANNING || state == BotState.EXECUTING || state == BotState.MINING)) {
			target = new TargetView(currentTarget.x(), currentTarget.y(), currentTarget.z(), currentTarget.groupId(),
					currentTarget.distanceTo(px, py, pz));
		}
		// 所有候选目标都高亮（含当前目标；当前目标由 target 单独标出，渲染层据此用更醒目的样式区分）
		// 候选可能上万（矿石全选 + 扫描全区块）：列表没变就复用缓存，绝不每 tick 重建一遍 TargetView
		List<TargetView> highlights = highlightViews();
		if (target != null && !currentTargetListed()) {
			List<TargetView> withCurrent = new ArrayList<>(highlights.size() + 1);
			withCurrent.addAll(highlights);
			withCurrent.add(target);
			highlights = withCurrent;
		}
		List<OverlayView.Waypoint> route = List.of();
		if (state == BotState.EXECUTING && executor != null) {
			List<PathAction> remaining = executor.remainingActions();
			if (!remaining.isEmpty()) {
				List<OverlayView.Waypoint> points = new ArrayList<>(remaining.size());
				for (PathAction action : remaining) {
					BlockCoord to = action.to();
					// to 是落脚格（脚所在格）；脚下地板顶面就是 to.y()，路线沿地面画
					points.add(new OverlayView.Waypoint(to.x() + 0.5, to.y(), to.z() + 0.5));
				}
				route = points;
			}
		}
		overlayView = new OverlayView(route, target, highlights);
	}

	/** 当前 targets 对应的不可变高亮视图（targets 引用变了才重建；distance 只在描述性接口里用，这里填 0）。 */
	private List<TargetView> highlightViews() {
		List<OreTarget> source = targets;
		if (highlightSource != source) {
			List<TargetView> views = new ArrayList<>(source.size());
			for (OreTarget t : source) {
				views.add(new TargetView(t.x(), t.y(), t.z(), t.groupId(), 0.0));
			}
			highlightCache = List.copyOf(views);
			highlightSource = source;
		}
		return highlightCache;
	}

	private boolean containsTarget(OreTarget wanted) {
		for (OreTarget t : targets) {
			if (samePos(t, wanted)) {
				return true;
			}
		}
		return false;
	}

	/** currentTarget 是否还在 targets 里（按 targets / currentTarget 引用记忆化，正常每 tick 一次引用比较就返回）。 */
	private boolean currentTargetListed() {
		if (currentTarget == null) {
			return false;
		}
		if (listedSource != targets || listedTarget != currentTarget) {
			listedResult = containsTarget(currentTarget);
			listedSource = targets;
			listedTarget = currentTarget;
		}
		return listedResult;
	}

	// ---------------------------------------------------------------- 自动复活

	/**
	 * 玩家死亡（怪物、岩浆、摔落、虚空、溺水、/kill 等任何死因最终都是 {@code isDeadOrDying()}）：
	 * 开着 autoRespawn 就进入 RESPAWNING 并立刻请求复活（和点死亡界面的 Respawn 按钮发同一个包），
	 * 否则按旧行为以 Player died 停止。短时间内连续死亡达到上限会以 Died N times 停止（防止复活点被围时无限送死）。
	 */
	private void onPlayerDied(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		if (!cfg.autoRespawn) {
			finish(mc, "Player died, stopping");
			return;
		}
		if (deathStreak == 0 || totalTicks - deathStreakStartTick > RESPAWN_LOOP_WINDOW_TICKS) {
			deathStreak = 0;
			deathStreakStartTick = totalTicks;
		}
		deathStreak++;
		if (deathStreak >= CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS) {
			finish(mc, String.format(Locale.ROOT, "Died %d times within %d seconds, stopping", deathStreak,
					CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS));
			return;
		}
		CraftBotMod.LOGGER.info("Player died at {} ({}/{} deaths within {}s), respawning to continue the task",
				player.blockPosition(), deathStreak, CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS,
				CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS);
		cancelWork();
		dropScanner();
		// cancelWork 清空了 deadPlayer，这里记下正在等死的这个玩家对象：复活后 mc.player 会换成另一个对象
		deadPlayer = player;
		respawnTicks = 0;
		respawnedTicks = 0;
		lastRespawnRequestAt = 0;
		state = BotState.RESPAWNING;
		goalKind = GoalKind.NONE;
		currentTarget = null;
		targets = List.of();
		overlayView = OverlayView.EMPTY;
		lastSummary = "Player died, respawning...";
		sendRespawnRequest(mc, player);
	}

	/** 发 PERFORM_RESPAWN 请求（等价于点死亡界面的 Respawn 按钮；服务器只在玩家已死亡时受理），顺便关掉已经弹出来的死亡界面。 */
	private void sendRespawnRequest(Minecraft mc, LocalPlayer player) {
		lastRespawnRequestAt = respawnTicks;
		if (mc.gui.screen() instanceof DeathScreen) {
			mc.gui.setScreen(null);
		}
		player.respawn();
	}

	/** RESPAWNING 状态每 tick：等服务器把死了的玩家换成新的 LocalPlayer/ClientLevel，就绪后用同一组矿石重新扫描继续任务。 */
	private void tickRespawning(Minecraft mc, LocalPlayer player, ClientLevel level) {
		respawnTicks++;
		if (respawnTicks > RESPAWN_TIMEOUT_TICKS) {
			finish(mc, "Respawn timed out, stopping");
			return;
		}
		if (deadPlayer == null || player == deadPlayer) {
			// 还在等服务器把死了的玩家对象换掉
			if (respawnTicks - lastRespawnRequestAt >= RESPAWN_RETRY_TICKS) {
				// 没等到响应（包丢了/服务器卡顿）：重发复活请求
				sendRespawnRequest(mc, player);
			}
			if (respawnTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, "Respawning...");
			}
			return;
		}
		if (player.isDeadOrDying()) {
			// 刚换上的新玩家还没恢复就死了（复活点被岩浆/怪围住，复位后立刻又死）：按一次新的死亡计数并重新请求复活
			onPlayerDied(mc, player, level);
			return;
		}
		// 服务器已同意复活：客户端建了新的 ClientLevel 和 LocalPlayer（旧的执行器/挖掘/扫描器已经取消）
		if (player.isSpectator()) {
			// 极限模式（hardcore）复活后会被服务器切成旁观者，挖不了方块，只能停
			finish(mc, "Died in hardcore mode (spectator), stopping");
			return;
		}
		if (respawnedTicks++ < RESPAWN_SETTLE_TICKS || !levelReady(mc, player, level)) {
			// 新的玩家对象刚建好：先等几 tick 让位置/血量同步完成，并等客户端把“加载完成”告诉服务器再开始干活。
			// 复活后客户端会显示区块加载画面（LevelLoadingScreen），加载完成时会发 ServerboundPlayerLoadedPacket；
			// 在那之前服务端认为玩家还在加载（hasClientLoaded=false，此时玩家对伤害无敌），所以这里以 hasClientLoaded 为准。
			return;
		}
		resumeAfterRespawn(mc, player, level);
	}

	/** 复活后的新玩家是否已经可用：客户端已通知服务器加载完成（不再是加载中/无敌状态），且所在区块已加载。 */
	private static boolean levelReady(Minecraft mc, LocalPlayer player, ClientLevel level) {
		return mc.getConnection() != null && mc.getConnection().hasClientLoaded()
				&& level.hasChunkAt(player.blockPosition());
	}

	/** 复活成功：复位安全监控/探索/拾取等一次性状态，在新位置重新扫描同一组目标矿石继续任务（本次运行已挖计数保留）。 */
	private void resumeAfterRespawn(Minecraft mc, LocalPlayer player, ClientLevel level) {
		deadPlayer = null;
		respawnTicks = 0;
		respawnedTicks = 0;
		resumeInNewWorld(mc, player, level, "Respawned");
	}

	/**
	 * 换了一个新的玩家/世界之后（复活或断线重连）：复位安全监控/探索/拾取等一次性状态，
	 * 在新位置重新扫描同一组目标矿石继续任务（本次运行已挖计数保留）。
	 */
	private void resumeInNewWorld(Minecraft mc, LocalPlayer player, ClientLevel level, String label) {
		lastHealth = player.getHealth();
		safetyCounter = 0;
		lastDamagedTick = -1000;
		dangerGraceTicks = 0;
		stateBeforeCombat = null;
		goalKindBeforeCombat = null;
		stateBeforeEat = null;
		goalKindBeforeEat = null;
		// 换了玩家/世界，之前的失败记录和探索锚点都不再适用：清掉重新来
		resetSessionProgress();
		ResourceKey<Level> here = level.dimension();
		if (configManager.config().autoPortal && session != null && session.dimension != null
				&& !session.dimension.equals(here)) {
			// 落点和任务所在维度不同（例如在地狱挖矿时死了、重生在主世界）：开着 Auto portal 就找传送门回去再继续
			CraftBotMod.LOGGER.info("{} in {} but the task was running in {}, travelling back through a portal", label,
					here.identifier(), session.dimension.identifier());
			beginPortalTrip(mc, player, level, session.dimension);
			return;
		}
		BlockPos pos = player.blockPosition();
		String where = "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
		CraftBotMod.LOGGER.info("{} at {}, rescanning and continuing the task", label, where);
		lastSummary = label + " at " + where + ", rescanning...";
		overlay(player, label + " at " + where + ", continuing");
		beginScan(level, player);
	}

	/** 清掉会话里跟旧位置/旧维度相关的进度（探索锚点、失败目标、过时重规划计数等）；不影响本次已挖计数。 */
	private void resetSessionProgress() {
		if (session == null) {
			return;
		}
		session.exploring = false;
		session.exploreAnchor = null;
		session.exploreFailures = 0;
		session.staleReplans = 0;
		session.failedTargets.clear();
		session.targetFailures.clear();
	}

	// ---------------------------------------------------------------- 传送门返回（跨维度）

	/**
	 * 客户端所在维度发生变化（自动复活时的换玩家/换世界由 RESPAWNING 自己处理，这里只处理其余情况）：
	 * <ul>
	 *   <li>传送门返回进行中：到了目标维度 → 进入“已到达”等待新区块加载完成再重新扫描；落到了别的维度 → 留在新区继续找传送门；</li>
	 *   <li>普通挖矿途中维度变了（玩家自己走进传送门、被服务器传送等）：旧世界的执行器/规划快照/扫描器全部作废，
	 *       取消当前动作后在新维度重新扫描同一组目标矿石。</li>
	 * </ul>
	 */
	private void onDimensionChanged(Minecraft mc, LocalPlayer player, ClientLevel level, ResourceKey<Level> from) {
		ResourceKey<Level> dim = level.dimension();
		if (portalTargetDimension != null) {
			// 传送门旅行中发生了维度切换：旧执行器/规划/扫描器都绑定旧世界，先全部取消
			cancelPlan();
			if (executor != null) {
				executor.cancel(mc);
				executor = null;
			}
			digger.reset(mc);
			input.stop();
			if (player.isSprinting()) {
				player.setSprinting(false);
			}
			if (portalScanner != null) {
				portalScanner.stop();
				portalScanner = null;
			}
			portalWaitingInside = false;
			goalKind = GoalKind.NONE;
			state = BotState.PORTAL;
			if (portalTargetDimension.equals(dim)) {
				portalArrived = true;
				portalArrivedTicks = 0;
				lastSummary = "Arrived in " + dimensionName(dim) + " through the portal, loading...";
				CraftBotMod.LOGGER.info("Portal travel arrived in {} (from {}) at {}", dim.identifier(), from.identifier(),
						player.blockPosition());
			} else {
				// 没回到目标维度：在新维度里从头找传送门
				portalArrived = false;
				portalPlanTarget = null;
				portalSiteCells = List.of();
				portalSiteKey = 0L;
				portalAdjacentPlan = false;
				portalWalkInActive = false;
				portalWalkInTicks = 0;
				portalApproachFailures = 0;
				portalExploreAnchor = player.blockPosition();
				portalExploreFailures = 0;
				lastSummary = "Portal led to " + dimensionName(dim) + ", looking for another portal...";
				CraftBotMod.LOGGER.info("Portal travel landed in {} instead of {} at {}", dim.identifier(),
						portalTargetDimension.identifier(), player.blockPosition());
			}
			return;
		}
		if (session == null) {
			return;
		}
		CraftBotMod.LOGGER.info("Dimension changed from {} to {} at {}, restarting the scan", from.identifier(),
				dim.identifier(), player.blockPosition());
		cancelWork();
		dropScanner();
		resetSessionProgress();
		lastHealth = player.getHealth();
		safetyCounter = 0;
		lastDamagedTick = -1000;
		dangerGraceTicks = 0;
		lastSummary = "Dimension changed to " + dimensionName(dim) + ", rescanning...";
		overlay(player, lastSummary);
		beginScan(level, player);
	}

	/** 维度显示名（提示文本用）。 */
	private static String dimensionName(ResourceKey<Level> dimension) {
		if (dimension == null) {
			return "unknown dimension";
		}
		if (dimension.equals(Level.NETHER)) {
			return "the Nether";
		}
		if (dimension.equals(Level.OVERWORLD)) {
			return "the Overworld";
		}
		if (dimension.equals(Level.END)) {
			return "the End";
		}
		return dimension.identifier().toString();
	}

	/** 某组矿石会在哪些维度生成（OreCatalog 里配置；未知分组按只在主世界生成）。 */
	private static Set<OreDimension> homeDimensions(String groupId) {
		return OreCatalog.byId(groupId).map(OreGroup::dimensions).orElse(Set.of(OreDimension.OVERWORLD));
	}

	/** 客户端维度 → 矿石维度；末地等其它维度返回 null（那些维度里没有可用的下界传送门，不尝试跨维度）。 */
	private static OreDimension oreDimensionOf(ResourceKey<Level> dimension) {
		if (Level.OVERWORLD.equals(dimension)) {
			return OreDimension.OVERWORLD;
		}
		if (Level.NETHER.equals(dimension)) {
			return OreDimension.NETHER;
		}
		return null;
	}

	private static ResourceKey<Level> levelOf(OreDimension dimension) {
		return dimension == OreDimension.NETHER ? Level.NETHER : Level.OVERWORLD;
	}

	/**
	 * 已选目标矿石里，只在“另一个维度”生成的那些矿应该去的维度（例如在主世界选了下界石英/远古残骸 → 下界；在下界选了钻石 → 主世界）。
	 * 返回 null 表示：没有这种矿（都包含当前维度，例如金矿两界都有）、当前维度不是主世界/下界、或者那个维度这趟已经找过没矿了
	 * （{@code depletedDimensions}，避免两个维度之间来回跑）。
	 */
	private ResourceKey<Level> missingOreDimension(Session session, ResourceKey<Level> current) {
		OreDimension here = oreDimensionOf(current);
		if (here == null || session == null) {
			return null;
		}
		for (String ore : session.ores) {
			Set<OreDimension> homes = homeDimensions(ore);
			if (homes.contains(here)) {
				continue;
			}
			OreDimension home = homes.contains(OreDimension.NETHER) ? OreDimension.NETHER : OreDimension.OVERWORLD;
			ResourceKey<Level> homeLevel = levelOf(home);
			if (session.depletedDimensions.contains(homeLevel)) {
				continue;
			}
			return homeLevel;
		}
		return null;
	}

	/**
	 * 当前维度里没有可挖的目标矿时调用：如果已选矿石只在另一个维度生成（例如在主世界挖远古残骸/下界石英）且开着 Auto portal，
	 * 把当前维度记为这趟找过了，然后开始找传送门前往那个维度（到达后重新扫描继续同一组矿石）。
	 * 返回 true 表示已经转入 PORTAL 流程，调用方这一轮不用再做别的。
	 */
	private boolean travelForMissingOres(Minecraft mc, LocalPlayer player, ClientLevel level) {
		if (session == null || portalTargetDimension != null || !configManager.config().autoPortal) {
			return false;
		}
		ResourceKey<Level> current = level.dimension();
		ResourceKey<Level> target = missingOreDimension(session, current);
		if (target == null) {
			return false;
		}
		session.depletedDimensions.add(current);
		CraftBotMod.LOGGER.info("Target ore(s) {} do not generate in {}, travelling through a portal to {}",
				session.ores, current.identifier(), target.identifier());
		beginPortalTrip(mc, player, level, target);
		return true;
	}

	/**
	 * 开始一趟传送门旅行前往目标维度（复活点不在任务所在维度，或目标矿石只在另一个维度生成）：
	 * 取消当前动作、清空上一趟的状态，进入 PORTAL 状态先从已加载区块里找点亮的传送门。
	 */
	private void beginPortalTrip(Minecraft mc, LocalPlayer player, ClientLevel level, ResourceKey<Level> target) {
		cancelPlan();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		clearPortalTrip();
		portalTargetDimension = target;
		portalExploreAnchor = player.blockPosition();
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		state = BotState.PORTAL;
		lastSummary = "Travelling to " + dimensionName(target) + " through a portal...";
		CraftBotMod.LOGGER.info("Portal travel started at {} ({} -> {})", player.blockPosition(),
				level.dimension().identifier(), target.identifier());
		overlay(player, lastSummary);
	}

	/** 清空传送门返回的全部临时状态；取消任务（死亡/停止/离开世界）时也会调用。 */
	private void clearPortalTrip() {
		if (portalScanner != null) {
			portalScanner.stop();
			portalScanner = null;
		}
		portalTargetDimension = null;
		portalPlanTarget = null;
		portalSiteCells = List.of();
		portalSiteKey = 0L;
		portalAdjacentPlan = false;
		portalWalkInActive = false;
		portalWalkInTicks = 0;
		portalApproachFailures = 0;
		failedPortals.clear();
		portalAttempts.clear();
		portalFailures = 0;
		portalWaitingInside = false;
		portalArrived = false;
		portalWaitTicks = 0;
		portalNotInsideTicks = 0;
		portalArrivedTicks = 0;
		portalTripTicks = 0;
		portalExploreFailures = 0;
		portalExploreAnchor = null;
	}

	/** PORTAL 状态的进度文本（/craftbot status 与 action-bar 用）。 */
	private String portalLabel() {
		if (portalArrived) {
			return "Arrived in " + dimensionName(portalTargetDimension) + " through the portal, loading...";
		}
		if (portalWaitingInside) {
			double progress = Math.min(1.0, (double) portalWaitTicks / PORTAL_EXPECTED_WAIT_TICKS);
			return String.format(Locale.ROOT, "Standing in portal, waiting to teleport %s %d%%", scanBar(progress),
					Math.round(progress * 100.0));
		}
		if (portalScanner != null) {
			return String.format(Locale.ROOT, "Searching for a portal %s %d%% (%d/%d chunks)",
					scanBar(portalScanner.progress()), Math.round(portalScanner.progress() * 100.0),
					portalScanner.scannedColumns(), portalScanner.totalColumns());
		}
		return "Searching for a portal...";
	}

	/** PORTAL 状态每 tick：已到达目标维度等加载完成 → 重新扫描；在传送门里等传送；就在门边就直接走进去；否则扫描区块找传送门。 */
	private void tickPortal(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		portalTripTicks++;
		if (portalTripTicks > MAX_PORTAL_TRIP_TICKS) {
			finish(mc, "Portal travel timed out, stopping");
			return;
		}
		if (portalArrived) {
			portalArrivedTicks++;
			if (portalArrivedTicks < PORTAL_ARRIVE_SETTLE_TICKS || !levelReady(mc, player, level)) {
				if (portalArrivedTicks % OVERLAY_INTERVAL_TICKS == 0) {
					overlay(player, portalLabel());
				}
				return;
			}
			completePortalTrip(mc, player, level);
			return;
		}
		if (portalWaitingInside) {
			portalWaitTicks++;
			input.stop();
			if (player.isSprinting()) {
				player.setSprinting(false);
			}
			if (!isInsidePortal(player, level)) {
				portalNotInsideTicks++;
				if (portalNotInsideTicks > PORTAL_LEAVE_TOLERANCE_TICKS) {
					// 被挤出传送门格/被怪推开了：先看门是不是就在身边（直接走回去），否则重新寻路
					CraftBotMod.LOGGER.info("Left the portal at {}, stepping back in to {}", player.blockPosition(),
							portalPlanTarget);
					portalWaitingInside = false;
					portalWaitTicks = 0;
					portalNotInsideTicks = 0;
					BlockPos near = findNearbyPortalCell(level, player, PORTAL_WALK_IN_RANGE);
					if (near != null) {
						beginPortalWalkIn(near);
					} else if (portalPlanTarget != null) {
						planToPortal(player, level);
					}
				}
			} else {
				portalNotInsideTicks = 0;
			}
			if (portalWaitingInside && portalWaitTicks > PORTAL_WAIT_TIMEOUT_TICKS) {
				// 站了 10 秒还没被传送：这个传送门没生效（被阻挡/没点亮/目的地不可用），放弃它换下一个
				CraftBotMod.LOGGER.info("Stood in portal at {} for {} ticks without teleporting", portalPlanTarget,
						portalWaitTicks);
				failCurrentPortal(mc, player, level);
				return;
			}
			if (portalWaitTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, portalLabel());
			}
			return;
		}
		// 已经在传送门方块里（例如探索/接近途中走了进去）：不用再找，直接开始等传送
		if (isInsidePortal(player, level)) {
			startPortalWait(player);
			return;
		}
		// 门就在身边一两格：不走寻路，直接朝门里走（门口有坑、半砖、台阶时寻路网格可能判成不可达，但人走过去就能进）
		if (portalWalkInActive) {
			tickPortalWalkIn(mc, player, level);
			return;
		}
		BlockPos near = findNearbyPortalCell(level, player, PORTAL_WALK_IN_RANGE);
		if (near != null) {
			beginPortalWalkIn(near);
			tickPortalWalkIn(mc, player, level);
			return;
		}
		// 分帧扫描已加载区块找点亮的传送门
		if (portalScanner == null) {
			int chunkRadius = Math.max(2, Math.min(40, Minecraft.getInstance().options.renderDistance().get() + 2));
			BlockPos origin = player.blockPosition();
			portalScanner = new PortalScanner(OreScanner.loadedColumns(level, origin.getX(), origin.getZ(), chunkRadius));
		}
		portalScanner.tick(level, cfg.scanTimeBudgetMs * 1_000_000L);
		// 扫描途中已经找到身边的可用传送门：不必等全部区块扫完，立刻停下扫描去走
		if (portalTripTicks % 4 == 0) {
			PortalSite early = pickPortalSite(level, player, portalScanner.found(), PORTAL_EARLY_PICK_DIST);
			if (early != null) {
				portalScanner.stop();
				portalScanner = null;
				adoptPortalSite(player, early);
				planToPortal(player, level);
				return;
			}
		}
		if (!portalScanner.isDone()) {
			if (portalTripTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, portalLabel());
			}
			return;
		}
		PortalSite site = pickPortalSite(level, player, portalScanner.found(), Double.MAX_VALUE);
		portalScanner.stop();
		portalScanner = null;
		if (site != null) {
			adoptPortalSite(player, site);
			planToPortal(player, level);
			return;
		}
		// 已加载区块里没有可用传送门：朝外探索一段加载新区块，下个 tick 重新扫描
		planPortalExplore(mc, player, level);
	}

	/** 一座点亮的传送门：全部传送门方块 + 底排能站进去等传送的入口格。 */
	private static final class PortalSite {
		final List<BlockPos> cells;
		final List<BlockPos> entryCells;
		final long key;
		BlockPos nearestEntry;

		PortalSite(List<BlockPos> cells, List<BlockPos> entryCells) {
			this.cells = cells;
			this.entryCells = entryCells;
			// 整座门的稳定标识：入口格里坐标字典序最小的一格（底排最靠前的一格），门没被破坏时一直不变
			BlockPos keyPos = entryCells.get(0);
			for (BlockPos p : entryCells) {
				if (p.getY() < keyPos.getY() || (p.getY() == keyPos.getY() && (p.getX() < keyPos.getX()
						|| (p.getX() == keyPos.getX() && p.getZ() < keyPos.getZ())))) {
					keyPos = p;
				}
			}
			this.key = keyPos.asLong();
		}
	}

	/**
	 * 把扫描到的传送门方块按连通性（六邻接）聚成一座座传送门，并挑出最近的、还没放弃的、有可用入口格的那座。
	 * 入口格 = 传送门最下面一排、脚下踩着黑曜石框底（实心支撑）、上方能容身的传送门方块格；
	 * 上面几排下方还是传送门方块，站不住。maxDistSq 限制只考虑离玩家这个水平距离以内的门（扫描途中的提前挑选用）。
	 */
	private PortalSite pickPortalSite(ClientLevel level, LocalPlayer player, List<BlockPos> found, double maxDistSq) {
		if (found.isEmpty()) {
			return null;
		}
		BlockPos origin = player.blockPosition();
		Set<Long> remaining = new HashSet<>();
		for (BlockPos pos : found) {
			remaining.add(pos.asLong());
		}
		PortalSite best = null;
		double bestDistSq = Double.MAX_VALUE;
		List<BlockPos> queue = new ArrayList<>();
		while (!remaining.isEmpty()) {
			long seed = remaining.iterator().next();
			remaining.remove(seed);
			queue.clear();
			queue.add(BlockPos.of(seed));
			List<BlockPos> cells = new ArrayList<>();
			List<BlockPos> entries = new ArrayList<>();
			for (int qi = 0; qi < queue.size(); qi++) {
				BlockPos pos = queue.get(qi);
				cells.add(pos);
				// 只保留仍然点亮的传送门方块（扫描之后可能被拆掉/熄灭）
				if (level.getBlockState(pos).is(Blocks.NETHER_PORTAL) && PathExecutor.isSupport(level, pos.below())
						&& PathExecutor.isFree(level, pos.above())) {
					entries.add(pos);
				}
				for (Direction dir : Direction.values()) {
					long nk = pos.relative(dir).asLong();
					if (remaining.remove(nk)) {
						queue.add(pos.relative(dir));
					}
				}
			}
			if (entries.isEmpty()) {
				continue;
			}
			PortalSite site = new PortalSite(cells, entries);
			if (failedPortals.contains(site.key)) {
				continue;
			}
			BlockPos nearest = null;
			double nearestDistSq = Double.MAX_VALUE;
			for (BlockPos e : entries) {
				double d = e.distSqr(origin);
				if (d < nearestDistSq) {
					nearestDistSq = d;
					nearest = e;
				}
			}
			if (nearestDistSq > maxDistSq || nearest == null) {
				continue;
			}
			if (nearestDistSq < bestDistSq) {
				bestDistSq = nearestDistSq;
				site.nearestEntry = nearest.immutable();
				best = site;
			}
		}
		return best;
	}

	/** 采用选中的传送门：记下最近入口格（显示/日志用）和整座门的全部入口格（寻路目标是其中任意一格）。 */
	private void adoptPortalSite(LocalPlayer player, PortalSite site) {
		portalPlanTarget = site.nearestEntry;
		List<BlockPos> entries = new ArrayList<>(site.entryCells.size());
		for (BlockPos e : site.entryCells) {
			entries.add(e.immutable());
		}
		portalSiteCells = List.copyOf(entries);
		portalSiteKey = site.key;
		portalAdjacentPlan = false;
		portalApproachFailures = 0;
		portalAttempts.remove(portalSiteKey);
		CraftBotMod.LOGGER.info("Picked portal at {} with {} entry cell(s) ({} blocks away)", portalPlanTarget,
				portalSiteCells.size(), Math.round(Math.sqrt(portalPlanTarget.distSqr(player.blockPosition()))));
	}

	/**
	 * 在玩家身边（水平范围 range 格、垂直 ±2 格）找一格能站进去等传送的传送门方块：下方有实心支撑、上方能容身。
	 * 用来发现“人已经走到门口了”或“探索路过传送门”的情况，直接走进去而不是靠寻路网格。
	 */
	private static BlockPos findNearbyPortalCell(ClientLevel level, LocalPlayer player, double range) {
		BlockPos origin = player.blockPosition();
		int r = (int) Math.ceil(range);
		BlockPos best = null;
		double bestDistSq = Double.MAX_VALUE;
		for (int dy = -2; dy <= 2; dy++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					double h = Math.sqrt(dx * dx + dz * dz);
					if (h > range + 0.5) {
						continue;
					}
					BlockPos pos = origin.offset(dx, dy, dz);
					if (!level.getBlockState(pos).is(Blocks.NETHER_PORTAL)) {
						continue;
					}
					if (!PathExecutor.isSupport(level, pos.below()) || !PathExecutor.isFree(level, pos.above())) {
						continue;
					}
					double d = h + Math.abs(dy) * 0.5;
					if (d < bestDistSq) {
						bestDistSq = d;
						best = pos;
					}
				}
			}
		}
		return best;
	}

	/** 开始直接朝身边的传送门格里走（不经过寻路）。 */
	private void beginPortalWalkIn(BlockPos target) {
		if (!portalWalkInActive) {
			CraftBotMod.LOGGER.info("Portal at {} is right next to the player, walking straight in", target);
		}
		portalWalkInActive = true;
		portalWalkInTicks = 0;
	}

	/** 直接朝身边的传送门格里走：面向门格中心按前进，门格比脚高一格或被框底挡住就跳一下；走进门格后开始等传送。 */
	private void tickPortalWalkIn(Minecraft mc, LocalPlayer player, ClientLevel level) {
		if (isInsidePortal(player, level)) {
			portalWalkInActive = false;
			startPortalWait(player);
			return;
		}
		BlockPos target = findNearbyPortalCell(level, player, PORTAL_WALK_IN_RANGE + 1.0);
		portalWalkInTicks++;
		if (target == null || portalWalkInTicks > PORTAL_WALK_IN_MAX_TICKS) {
			portalWalkInActive = false;
			CraftBotMod.LOGGER.info("Could not walk straight into the portal (target {}, {} ticks)", target,
					portalWalkInTicks);
			if (portalAdjacentPlan) {
				failCurrentPortal(mc, player, level);
			} else if (portalPlanTarget != null) {
				planToPortal(player, level);
			}
			return;
		}
		double dx = target.getX() + 0.5 - player.getX();
		double dz = target.getZ() + 0.5 - player.getZ();
		double dist = Math.sqrt(dx * dx + dz * dz);
		player.setYRot(Aim.yawDeg(dx, dz));
		player.setXRot(0f);
		boolean forward = dist > 0.2;
		// 门格比脚高（底排黑曜石在地面上一层）：要跳上去；被框底/台阶挡住也跳
		boolean needUp = target.getY() > player.getY() + 0.5;
		boolean jump = player.onGround() && forward
				&& (needUp || (player.horizontalCollision && !PathExecutor.hazardBeside(player, level)));
		input.press(forward, false, false, false, jump, false, false);
		if (portalWalkInTicks % OVERLAY_INTERVAL_TICKS == 0) {
			overlay(player, "Stepping into the portal...");
		}
	}

	/** 开始站在传送门里等服务器传送（走进门格、或发现自己已经在门里时调用）。 */
	private void startPortalWait(LocalPlayer player) {
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		state = BotState.PORTAL;
		goalKind = GoalKind.NONE;
		portalWaitingInside = true;
		portalWalkInActive = false;
		portalWalkInTicks = 0;
		portalWaitTicks = 0;
		portalNotInsideTicks = 0;
		lastSummary = "Standing in the portal, waiting to teleport...";
		CraftBotMod.LOGGER.info("Stepped into the portal at {}, waiting to teleport", player.blockPosition());
		overlay(player, portalLabel());
	}

	/** 玩家是否正站在传送门里：客户端 portalProcess 每 tick 由传送门方块 entityInside 置位；再按脚/头所在方块兜底（传送后有冷却时 portalProcess 可能为空）。 */
	private static boolean isInsidePortal(LocalPlayer player, ClientLevel level) {
		if (player.portalProcess != null && player.portalProcess.isInsidePortalThisTick()) {
			return true;
		}
		BlockPos feet = player.blockPosition();
		return level.getBlockState(feet).is(Blocks.NETHER_PORTAL) || level.getBlockState(feet.above()).is(Blocks.NETHER_PORTAL);
	}

	/** 前往当前传送门：目标是整座门的所有入口格（任意一格都能站进去等传送）；距离/高差在寻路网格范围内就直接规划，否则先朝它走一段。 */
	private void planToPortal(LocalPlayer player, ClientLevel level) {
		BlockPos target = portalPlanTarget;
		if (target == null) {
			return;
		}
		BlockPos pp = player.blockPosition();
		// 用离玩家最近的入口格判断距离，用最远的入口格决定网格半径（保证所有入口格都在网格里）
		double nearestDist = Double.MAX_VALUE;
		double farthestDist = 0;
		for (BlockPos c : portalSiteCells.isEmpty() ? List.of(target) : portalSiteCells) {
			double d = Math.hypot(c.getX() + 0.5 - (pp.getX() + 0.5), c.getZ() + 0.5 - (pp.getZ() + 0.5));
			nearestDist = Math.min(nearestDist, d);
			farthestDist = Math.max(farthestDist, d);
		}
		int vertical = target.getY() - pp.getY();
		if (nearestDist > WorldSnapshot.MAX_RADIUS_XZ - 12 || Math.abs(vertical) > MAX_DIRECT_VERTICAL) {
			planPortalApproach(player, level, target, nearestDist, vertical);
			return;
		}
		portalAdjacentPlan = false;
		int radius = (int) Math.min(WorldSnapshot.MAX_RADIUS_XZ, Math.max(20, Math.ceil(farthestDist) + 10));
		List<BlockCoord> cells = new ArrayList<>();
		for (BlockPos c : portalSiteCells.isEmpty() ? List.of(target) : portalSiteCells) {
			cells.add(new BlockCoord(c.getX(), c.getY(), c.getZ()));
		}
		startPlan(player, level, null, radius, new PortalGoal(cells), target.getY(), GoalKind.PORTAL, false);
	}

	/**
	 * 传送门格本身不可达时的退路：先走到“传送门门口旁边能站的格子”（入口格的水平邻格：无碰撞、上方能容身、脚下有支撑），
	 * 到了之后再由 {@link #tickPortalWalkIn} 直接朝门里走。门口有坑/半砖/台阶时网格里走进门格可能被判成不可达，但人站到门口就能跨进去。
	 * 返回 true 表示已经提交规划（goalKind = PORTAL，portalAdjacentPlan = true）。
	 */
	private boolean planPortalAdjacent(LocalPlayer player, ClientLevel level) {
		if (portalAdjacentPlan || portalSiteCells.isEmpty()) {
			return false;
		}
		List<BlockCoord> standCells = new ArrayList<>();
		for (BlockPos e : portalSiteCells) {
			for (int[] d : new int[][] { {1, 0}, {-1, 0}, {0, 1}, {0, -1} }) {
				BlockPos c = e.offset(d[0], 0, d[1]);
				if (!PathExecutor.isFree(level, c) || !PathExecutor.isFree(level, c.above())
						|| !PathExecutor.isSupport(level, c.below())) {
					continue;
				}
				BlockCoord bc = new BlockCoord(c.getX(), c.getY(), c.getZ());
				if (!standCells.contains(bc)) {
					standCells.add(bc);
				}
			}
		}
		if (standCells.isEmpty()) {
			return false;
		}
		BlockPos pp = player.blockPosition();
		int radius = 20;
		for (BlockCoord c : standCells) {
			double d = Math.hypot(c.x() + 0.5 - (pp.getX() + 0.5), c.z() + 0.5 - (pp.getZ() + 0.5));
			radius = Math.max(radius, (int) Math.ceil(d) + 10);
		}
		radius = Math.min(radius, WorldSnapshot.MAX_RADIUS_XZ);
		portalAdjacentPlan = true;
		CraftBotMod.LOGGER.info("Portal cells not reachable directly, planning to the doorway of {} instead ({} cell(s))",
				portalPlanTarget, standCells.size());
		startPlan(player, level, null, radius, new PortalGoal(standCells), portalPlanTarget.getY(), GoalKind.PORTAL, false);
		return true;
	}

	/** 传送门太远或高差太大（超出寻路网格范围）：先朝它规划一段路点（水平 ≤44 格、垂直 ≤110 格），到了再继续接近。 */
	private void planPortalApproach(LocalPlayer player, ClientLevel level, BlockPos target, double distance,
			int vertical) {
		BlockPos pp = player.blockPosition();
		int legY = Math.max(-MAX_APPROACH_VERTICAL, Math.min(MAX_APPROACH_VERTICAL, vertical));
		int legXZ = 0;
		if (distance > WorldSnapshot.MAX_RADIUS_XZ - 12) {
			legXZ = (int) Math.max(16, Math.min(44, distance - 28));
			// 路点够不到（落在半空/山体里）时缩短这一段的距离再试，离目标近一些再重新选路点
			legXZ = Math.max(12, legXZ >> Math.min(portalApproachFailures, 3));
		}
		int wx = pp.getX();
		int wz = pp.getZ();
		if (legXZ > 0) {
			double dx = target.getX() + 0.5 - (pp.getX() + 0.5);
			double dz = target.getZ() + 0.5 - (pp.getZ() + 0.5);
			wx = (int) Math.floor(pp.getX() + 0.5 + dx / distance * legXZ);
			wz = (int) Math.floor(pp.getZ() + 0.5 + dz / distance * legXZ);
		}
		int wy = Math.max(level.getMinY() + 2, Math.min(level.getMaxY() - 2, pp.getY() + legY));
		int slack = 3 + Math.min(portalApproachFailures, 3);
		BoxGoal box = BoxGoal.around(wx, wy, wz, 2, slack, slack);
		startPlan(player, level, null, 56, box, wy, GoalKind.PORTAL_APPROACH, false);
	}

	/** 已加载区块里没有可用传送门：像自动探索一样朝外走一段（环形目标，最多 maxExploreDistance 格），走过去加载新区块后再扫描找传送门。 */
	private void planPortalExplore(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		BlockPos pp = player.blockPosition();
		BlockPos anchor = portalExploreAnchor != null ? portalExploreAnchor : pp;
		double distance = Math.hypot(pp.getX() - anchor.getX(), pp.getZ() - anchor.getZ());
		double remaining = cfg.maxExploreDistance - distance;
		if (remaining < 4.0) {
			if (!cfg.continueAtExploreLimit) {
				finish(mc, "No nether portal found within " + cfg.maxExploreDistance + " blocks, stopping");
				return;
			}
			// 7×24 连续运行：没找到门也不停，以当前位置重新起算继续向外找
			CraftBotMod.LOGGER.info("No nether portal within {} blocks of ({}, {}); continuing the search from here",
					cfg.maxExploreDistance, anchor.getX(), anchor.getZ());
			anchor = pp;
			portalExploreAnchor = anchor;
			portalExploreFailures = 0;
			distance = 0;
			remaining = cfg.maxExploreDistance;
		}
		int step = Math.max(EXPLORE_MIN_STEP, EXPLORE_STEP >> Math.min(portalExploreFailures, 4));
		int advance = (int) Math.min(step, Math.floor(remaining));
		int targetRadius = (int) Math.ceil(distance) + advance;
		boolean tunnel = CraftBotConfig.STRATEGY_TUNNEL.equals(cfg.exploreStrategy);
		Goal goal = tunnel
				? new RadialGoal(anchor.getX(), anchor.getZ(), targetRadius, pp.getY() - 2, pp.getY() + 2)
				: new RadialGoal(anchor.getX(), anchor.getZ(), targetRadius);
		int targetY = tunnel ? pp.getY() : Math.min(level.getMaxY(), pp.getY() + EXPLORE_UP_MARGIN);
		lastSummary = "No portal in range, moving outward to " + targetRadius + " blocks from ("
				+ anchor.getX() + ", " + anchor.getZ() + ") to look for one";
		CraftBotMod.LOGGER.info(lastSummary);
		startPlan(player, level, null, 56, goal, targetY, GoalKind.PORTAL_EXPLORE, false);
	}

	/** 找传送门的探索一段失败：换更短的推进距离再试，失败太多次停止。 */
	private void onPortalExploreFailed(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		portalExploreFailures++;
		if (portalExploreFailures > MAX_EXPLORE_FAILURES) {
			finish(mc, "Portal search blocked (" + reason + "), stopping");
			return;
		}
		portalScanner = null;
		state = BotState.PORTAL;
		goalKind = GoalKind.NONE;
		planPortalExplore(mc, player, level);
	}

	/** 当前传送门整座门都不可用（不可达/走不过去/站进去没被传送）：整座门记入放弃列表，回到扫描阶段换下一个（失败太多次就停止）。 */
	private void failCurrentPortal(Minecraft mc, LocalPlayer player, ClientLevel level) {
		long key = portalSiteKey != 0L ? portalSiteKey
				: (portalPlanTarget != null ? portalPlanTarget.asLong() : 0L);
		if (key != 0L) {
			failedPortals.add(key);
			CraftBotMod.LOGGER.info("Giving up portal at {} ({} portal(s) given up, max {})", portalPlanTarget,
					failedPortals.size(), MAX_PORTAL_FAILURES);
		}
		portalPlanTarget = null;
		portalSiteCells = List.of();
		portalSiteKey = 0L;
		portalAdjacentPlan = false;
		portalWalkInActive = false;
		portalWalkInTicks = 0;
		portalApproachFailures = 0;
		portalWaitingInside = false;
		portalWaitTicks = 0;
		portalNotInsideTicks = 0;
		input.stop();
		portalFailures++;
		goalKind = GoalKind.NONE;
		state = BotState.PORTAL;
		portalScanner = null;
		if (portalFailures >= MAX_PORTAL_FAILURES) {
			finish(mc, "No reachable nether portal found, stopping");
			return;
		}
		lastSummary = "Portal not usable, looking for another portal...";
		CraftBotMod.LOGGER.info(lastSummary);
	}

	/** 走向传送门时移动失败：同一座传送门连续失败 {@link #MAX_PORTAL_ATTEMPTS} 次就先试门口站位直接跨进去，不行再放弃整座门。 */
	private void onPortalMoveFailed(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		if (portalPlanTarget == null) {
			failCurrentPortal(mc, player, level);
			return;
		}
		long key = portalSiteKey != 0L ? portalSiteKey : portalPlanTarget.asLong();
		int attempts = portalAttempts.merge(key, 1, Integer::sum);
		CraftBotMod.LOGGER.info("Portal move failed ({}), attempt {}/{} toward {}", reason, attempts,
				MAX_PORTAL_ATTEMPTS, portalPlanTarget);
		if (attempts >= MAX_PORTAL_ATTEMPTS) {
			if (planPortalAdjacent(player, level)) {
				portalAttempts.remove(key);
				return;
			}
			failCurrentPortal(mc, player, level);
			return;
		}
		planToPortal(player, level);
	}

	/**
	 * 走向传送门的寻路失败：
	 * <ul>
	 *   <li>PORTAL 不可达：先试“走到门口站位再直接跨进去”（{@link #planPortalAdjacent}），不行才放弃整座门；</li>
	 *   <li>PORTAL_APPROACH（分段接近路点）不可达：缩短路点距离/放宽高度范围重试几次，仍不行才按移动失败计数；</li>
	 *   <li>节点上限等可重试原因按普通移动失败计数重规划。</li>
	 * </ul>
	 */
	private void onPortalPlanFailed(Minecraft mc, LocalPlayer player, ClientLevel level, PlanOutcome outcome) {
		if (outcome.kind() == GoalKind.PORTAL_EXPLORE) {
			onPortalExploreFailed(mc, player, level, "no route");
			return;
		}
		if (outcome.result().status() == Pathfinder.Status.UNREACHABLE) {
			if (outcome.kind() == GoalKind.PORTAL_APPROACH && portalApproachFailures < MAX_APPROACH_RETRIES
					&& portalPlanTarget != null) {
				portalApproachFailures++;
				CraftBotMod.LOGGER.info("Portal approach waypoint unreachable, retrying {}/{} from {} toward {}",
						portalApproachFailures, MAX_APPROACH_RETRIES, player.blockPosition(), portalPlanTarget);
				BlockPos pp = player.blockPosition();
				BlockPos target = portalPlanTarget;
				double distance = Math.hypot(target.getX() + 0.5 - (pp.getX() + 0.5), target.getZ() + 0.5 - (pp.getZ() + 0.5));
				planPortalApproach(player, level, target, distance, target.getY() - pp.getY());
				return;
			}
			if (outcome.kind() == GoalKind.PORTAL && planPortalAdjacent(player, level)) {
				return;
			}
			failCurrentPortal(mc, player, level);
			return;
		}
		onPortalMoveFailed(mc, player, level, "no route");
	}

	/** 已经回到任务所在维度：清除传送门返回状态，复位会话进度，在新维度重新扫描同一组目标矿石继续任务。 */
	private void completePortalTrip(Minecraft mc, LocalPlayer player, ClientLevel level) {
		ResourceKey<Level> arrived = portalTargetDimension;
		clearPortalTrip();
		resetSessionProgress();
		lastHealth = player.getHealth();
		safetyCounter = 0;
		lastDamagedTick = -1000;
		dangerGraceTicks = 0;
		BlockPos pos = player.blockPosition();
		String where = "(" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
		lastSummary = "Arrived in " + dimensionName(arrived) + " through the portal at " + where + ", rescanning...";
		CraftBotMod.LOGGER.info(lastSummary);
		overlay(player, "Arrived in " + dimensionName(arrived) + ", continuing");
		beginScan(level, player);
	}

	// ---------------------------------------------------------------- 安全监控

	private String checkSafety(Minecraft mc, LocalPlayer player, ClientLevel level) {
		if (player.isDeadOrDying() || player.getHealth() <= 0f) {
			return "Player died, stopping";
		}
		CraftBotConfig cfg = configManager.config();
		float health = player.getHealth();
		float maxHealth = Math.max(1f, player.getMaxHealth());
		boolean damaged = health < lastHealth - 0.01;
		lastHealth = health;
		if (damaged) {
			lastDamagedTick = totalTicks;
			if (CraftBotConfig.DAMAGE_ACTION_STOP.equals(cfg.damageAction)) {
				// 受伤处理设为“停止任务”：任何掉血（无论是怪物还是环境伤害）都立刻停止，优先于自动战斗/低血量应急
				return "Took damage, stopping";
			}
			// 受伤处理设为“继续任务”：掉血本身不停止。开着自动战斗时 tickCombat 会迎战视野内的敌对生物；
			// 找不到攻击者的环境伤害也继续执行，血量低到阈值时再走撤离/回血或 Low health 停止。
			CraftBotMod.LOGGER.info("Took damage at {} (health {}), continuing ({})", player.blockPosition(), health,
					cfg.autoFight ? "auto fight on" : "auto fight off");
		}
		if (!cfg.autoFight && health < maxHealth * cfg.minHealthPercent) {
			// 关掉自动战斗：不再反击；低于血量阈值仍直接停（不撤离不进食）
			return String.format(Locale.ROOT, "Low health (%.1f/%.1f), stopping", health, maxHealth);
		}
		// 玩家手动移动/跳跃/攻击/使用键不再停止机器人：机器人驾驶时 BotInput 会覆盖玩家的移动输入，
		// 只有停止快捷键（默认 K）、/craftbot stop 命令或 Web UI 的 Stop 才会停止。
		if (++safetyCounter % 20 == 0 && player.getInventory().getFreeSlot() == -1
				&& !(cfg.autoDrop && AutoDrop.hasDroppable(player, cfg))) {
			// 开着自动清理且背包里确实有能扔的东西时不停止：下一条路径上的清理会接手并把格子腾出来
			return "Inventory full, stopping";
		}
		return null;
	}

	/**
	 * 与寻路器的安全规则一致：
	 * 脚、头、脚下地板不能是危险方块或岩浆；脚/头所在格的六邻域内不能有岩浆（岩浆就在身边或头顶）；
	 * 在水里时水柱下方的地板邻域也不能紧挨岩浆。
	 * 被地板方块隔开的岩浆（与地板同一层的岩浆湖旁边、地板正下方的岩浆）不算危险：
	 * 机器人可以站在岸边沿着岩浆湖走，或者放方块盖过岩浆。
	 * 水不再算危险：机器人会游泳渡河/过湖。
	 */
	private static boolean dangerNearby(ClientLevel level, LocalPlayer player) {
		BlockPos feet = player.blockPosition();
		for (BlockPos pos : new BlockPos[]{feet.below(), feet, feet.above()}) {
			BlockState state = level.getBlockState(pos);
			if (WorldSnapshot.isHazard(state) || isLava(state)) {
				return true;
			}
		}
		if (lavaAdjacent(level, feet) || lavaAdjacent(level, feet.above())) {
			return true;
		}
		return player.isInWater() && lavaAdjacent(level, feet.below());
	}

	private static boolean lavaAdjacent(ClientLevel level, BlockPos pos) {
		for (Direction direction : Direction.values()) {
			if (isLava(level.getBlockState(pos.relative(direction)))) {
				return true;
			}
		}
		return false;
	}

	private static boolean isLava(BlockState state) {
		FluidState fluid = state.getFluidState();
		return !fluid.isEmpty() && (fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA);
	}

	/**
	 * 检测到玩家旁边/脚下有岩浆、流体或危险方块：不再直接停止，而是取消当前动作并按最新环境重新规划绕开。
	 * 探索时视为一次前进失败（换方向），挖矿目标则从当前位置重新规划路线；反复触发时按普通失败计数，超过上限才停。
	 */
	private void onDangerDetected(Minecraft mc, LocalPlayer player, ClientLevel level) {
		dangerGraceTicks = DANGER_GRACE_TICKS;
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		CraftBotMod.LOGGER.info("Danger nearby at {} ({}), rerouting", player.blockPosition(), goalKind);
		if (goalKind == GoalKind.EXPLORE) {
			onExploreFailed(mc, player, level, "danger nearby");
		} else if (goalKind == GoalKind.PORTAL_EXPLORE) {
			onPortalExploreFailed(mc, player, level, "danger nearby");
		} else if (goalKind == GoalKind.PORTAL || goalKind == GoalKind.PORTAL_APPROACH) {
			onPortalMoveFailed(mc, player, level, "danger nearby");
		} else if (goalKind == GoalKind.PICKUP || state == BotState.PICKING) {
			// 拾取途中旁边有岩浆/危险方块：不再为了掉落物往危险里凑，直接放弃它继续挖下一个
			CraftBotMod.LOGGER.info("Danger nearby during pickup at {}, leaving the drop", player.blockPosition());
			afterMine(mc, player, level);
		} else {
			onMoveFailed(mc, player, level, "danger nearby");
		}
	}

	// ---------------------------------------------------------------- 自动战斗

	/**
	 * 每 tick 在被挖矿状态机之前调用。返回 true 表示这一 tick 已由战斗接管（正在打，或者刚打完并恢复了挖矿流程）。
	 * 进入战斗时：记下当前状态/目标类型，取消寻路和挖掘；结束后按记下的状态重新规划（玩家在战斗里跑动了，旧路径和旧站位都不再可靠）。
	 */
	private boolean tickCombat(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		if (combat.isActive()) {
			if (!cfg.autoFight) {
				finishCombat(mc, player, level);
				return true;
			}
		} else {
			if (state == BotState.FIGHTING) {
				// 兜底：状态是战斗中但战斗模块并不活跃（不应发生），直接按中断前状态恢复
				state = stateBeforeCombat != null ? stateBeforeCombat : BotState.IDLE;
			}
			if (!cfg.autoFight) {
				return false;
			}
			LivingEntity threat = combat.findThreat(player, level, searchRange(cfg), cfg.fightRange * 2.0);
			if (threat == null) {
				return false;
			}
			beginCombat(mc, player, level, threat);
		}
		Combat.Status status = combat.tick(mc, player, level, cfg);
		if (status == Combat.Status.FIGHTING) {
			if (totalTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, combat.describe());
			}
			return true;
		}
		finishCombat(mc, player, level);
		return true;
	}

	private void beginCombat(Minecraft mc, LocalPlayer player, ClientLevel level, LivingEntity threat) {
		// 正在吃东西时被战斗打断：先松开使用键、把状态恢复成进食前记录的挖矿状态，下面再统一记录
		abortAutoEat(mc);
		stateBeforeCombat = state;
		goalKindBeforeCombat = goalKind;
		cancelPlan();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		combat.begin(level, player, threat);
		state = BotState.FIGHTING;
		lastSummary = combat.describe();
		CraftBotMod.LOGGER.info("Combat started: {} at {} (pausing {}/{})", threat.getType().getDescription().getString(),
				player.blockPosition(), stateBeforeCombat, goalKindBeforeCombat);
		if (totalTicks % OVERLAY_INTERVAL_TICKS == 0) {
			overlay(player, combat.describe());
		}
	}

	/** 战斗结束：按进入战斗前记录的状态/目标类型恢复挖矿（从当前位置重新规划）。 */
	private void finishCombat(Minecraft mc, LocalPlayer player, ClientLevel level) {
		BotState resume = stateBeforeCombat;
		GoalKind kind = goalKindBeforeCombat;
		stateBeforeCombat = null;
		combat.end();
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		CraftBotMod.LOGGER.info("Combat finished at {} (health {}/{}), resuming {} ({})", player.blockPosition(),
				player.getHealth(), player.getMaxHealth(), resume, kind);
		overlay(player, "Threat cleared, resuming");
		resumeAfterInterruption(mc, player, level, resume, kind);
	}

	/** 战斗或低血量应急结束、要回到之前的挖矿流程时调用：按中断前记录的状态/目标类型从当前位置重新规划。 */
	private void resumeAfterInterruption(Minecraft mc, LocalPlayer player, ClientLevel level, BotState resume, GoalKind kind) {
		if (resume == BotState.SCANNING && scanner != null) {
			state = BotState.SCANNING;
			return;
		}
		if (resume == BotState.PORTAL) {
			// 传送门返回途中被战斗/进食打断：回到 PORTAL 状态继续（还在等传送就接着等、被推开了会自己走回去；在找门就接着找）
			state = BotState.PORTAL;
			return;
		}
		if (resume == BotState.PICKING) {
			// 掉落物还在就接着捡（tickPicking 会重新找它、必要时重新规划），已经被吸走就继续下一个目标
			state = BotState.PICKING;
			pickNudgeTicks = -1;
			pickReachTicks = 0;
			return;
		}
		if (kind == null) {
			continueToNextTarget(mc, player, level);
			return;
		}
		switch (kind) {
			case EXPLORE -> planExplore(mc, player, level);
			case TARGET, APPROACH -> {
				if (currentTarget != null) {
					planToTarget(player, level, currentTarget);
				} else {
					continueToNextTarget(mc, player, level);
				}
			}
			case PICKUP -> {
				ItemEntity item = findPickupTarget(level, player);
				if (item != null) {
					requestPickupPlan(mc, player, level, item);
				} else {
					afterMine(mc, player, level);
				}
			}
			case PORTAL, PORTAL_APPROACH -> {
				// 走向传送门时被战斗/进食打断：玩家可能已经被打离原位，重新规划到同一个传送门格
				if (portalTargetDimension != null && portalPlanTarget != null) {
					planToPortal(player, level);
				}
			}
			case PORTAL_EXPLORE -> {
				if (portalTargetDimension != null) {
					planPortalExplore(mc, player, level);
				}
			}
			default -> {
				if (resume == BotState.MINING && currentTarget != null) {
					planToTarget(player, level, currentTarget);
				} else {
					continueToNextTarget(mc, player, level);
				}
			}
		}
	}

	// ---------------------------------------------------------------- 自动进食（饥饿时吃快捷栏/副手食物 / Eat now）

	/**
	 * 每 tick 在战斗之后、普通挖矿状态机之前调用。返回 true 表示这一 tick 由进食接管。
	 * 自动模式：开着 autoEat 且饥饿值 ≤ eatThreshold、快捷栏或副手有普通食物时触发；
	 * 手动模式：Web UI 的 Eat now 请求（manualEatRequested）触发，吃到饱为止。
	 * 进入时记下当前状态/目标类型、取消寻路和挖掘；吃完按记下的状态从当前位置重新规划。
	 */
	private boolean tickAutoEat(Minecraft mc, LocalPlayer player, ClientLevel level, CraftBotConfig cfg) {
		if (autoEat.isActive()) {
			if (!autoEat.isManual() && !cfg.autoEat) {
				finishAutoEat(mc, player, level);
				return true;
			}
		} else {
			boolean manual = manualEatRequested;
			manualEatRequested = false;
			if (manual && !AutoEat.canManualEat(player, cfg)) {
				manual = false;
			}
			boolean hungry = cfg.autoEat && AutoEat.shouldAutoEat(player, cfg);
			if (!manual && !hungry) {
				return false;
			}
			beginAutoEat(mc, player, level, manual);
		}
		if (manualEatRequested) {
			manualEatRequested = false;
			autoEat.promoteToManual();
		}
		AutoEat.Status status = autoEat.tick(mc, player, cfg);
		if (status == AutoEat.Status.EATING) {
			if (totalTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, autoEat.describe());
			}
			return true;
		}
		finishAutoEat(mc, player, level);
		return true;
	}

	private void beginAutoEat(Minecraft mc, LocalPlayer player, ClientLevel level, boolean manual) {
		stateBeforeEat = state;
		goalKindBeforeEat = goalKind;
		cancelPlan();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		autoEat.begin(player, manual);
		state = BotState.EATING;
		CraftBotMod.LOGGER.info("Auto eat started at {} (hunger {}/20{}, pausing {}/{})", player.blockPosition(),
				player.getFoodData().getFoodLevel(), manual ? ", manual" : "", stateBeforeEat, goalKindBeforeEat);
		overlay(player, autoEat.describe());
	}

	/** 进食结束（吃饱/没得吃/被关掉）：按进食前记录的状态/目标类型恢复挖矿。 */
	private void finishAutoEat(Minecraft mc, LocalPlayer player, ClientLevel level) {
		BotState resume = stateBeforeEat;
		GoalKind kind = goalKindBeforeEat;
		stateBeforeEat = null;
		goalKindBeforeEat = null;
		autoEat.end(mc);
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		CraftBotMod.LOGGER.info("Auto eat finished at {} (hunger {}/20), resuming {} ({})", player.blockPosition(),
				player.getFoodData().getFoodLevel(), resume, kind);
		overlay(player, "Finished eating, resuming");
		resumeAfterInterruption(mc, player, level, resume, kind);
	}

	/** 自动进食被战斗或低血量应急打断：松开使用键、结束进食，并把状态恢复成进食前记录的样子（随后由打断方重新记录）。 */
	private void abortAutoEat(Minecraft mc) {
		if (!autoEat.isActive()) {
			return;
		}
		autoEat.end(mc);
		if (stateBeforeEat != null) {
			state = stateBeforeEat;
			if (goalKindBeforeEat != null) {
				goalKind = goalKindBeforeEat;
			}
		}
		stateBeforeEat = null;
		goalKindBeforeEat = null;
	}

	/** 没有挖矿任务时的手动进食（Web UI 的 Eat now 按钮）：吃完回到 IDLE。 */
	private void tickIdleEating(Minecraft mc, LocalPlayer player) {
		CraftBotConfig cfg = configManager.config();
		if (!autoEat.isActive()) {
			manualEatRequested = false;
			if (state == BotState.EATING || !AutoEat.canManualEat(player, cfg)) {
				state = BotState.IDLE;
				return;
			}
			autoEat.begin(player, true);
			state = BotState.EATING;
			CraftBotMod.LOGGER.info("Manual eating at {} (idle, hunger {}/20)", player.blockPosition(),
					player.getFoodData().getFoodLevel());
		} else if (manualEatRequested) {
			manualEatRequested = false;
			autoEat.promoteToManual();
		}
		AutoEat.Status status = autoEat.tick(mc, player, cfg);
		if (status == AutoEat.Status.EATING) {
			return;
		}
		autoEat.end(mc);
		state = BotState.IDLE;
		lastSummary = "Finished eating";
	}

	// ---------------------------------------------------------------- 低血量应急（撤离 / 自动吃 / 停止）

	private static boolean isLowHealth(LocalPlayer player, CraftBotConfig cfg) {
		float maxHealth = Math.max(1f, player.getMaxHealth());
		return player.getHealth() < maxHealth * cfg.minHealthPercent;
	}

	/** 掉血后的 DAMAGE_SEARCH_WINDOW_TICKS 内威胁搜索半径翻倍（默认 10 → 20），之后恢复正常。 */
	private int searchRange(CraftBotConfig cfg) {
		return totalTicks - lastDamagedTick <= DAMAGE_SEARCH_WINDOW_TICKS ? cfg.fightRange * 2 : cfg.fightRange;
	}

	/** 生命值低于阈值：暂停当前工作（包括正在打的仗），进入低血量应急。 */
	private void beginRetreat(Minecraft mc, LocalPlayer player, ClientLevel level) {
		// 正在吃东西时血量掉到阈值以下：先松开使用键、把状态恢复成进食前记录的挖矿状态，下面再统一记录
		abortAutoEat(mc);
		if (combat.isActive()) {
			// 战斗中被压到阈值以下：恢复目标沿用进入战斗前记下的挖矿状态
			combat.end();
		} else {
			stateBeforeCombat = state;
			goalKindBeforeCombat = goalKind;
		}
		cancelPlan();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		retreat.begin(player);
		state = BotState.RETREATING;
		CraftBotMod.LOGGER.info("Low health ({}/{}), retreating at {} (pausing {}/{})", player.getHealth(), player.getMaxHealth(),
				player.blockPosition(), stateBeforeCombat, goalKindBeforeCombat);
		overlay(player, retreat.describe());
	}

	/** 低血量应急结束：回血到阈值以上就恢复之前的挖矿流程；回不了血就以 Low health 停止。 */
	private void finishRetreat(Minecraft mc, LocalPlayer player, ClientLevel level, Retreat.Status status) {
		BotState resume = stateBeforeCombat;
		GoalKind kind = goalKindBeforeCombat;
		stateBeforeCombat = null;
		retreat.end(mc);
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		if (status == Retreat.Status.GAVE_UP) {
			finish(mc, String.format(Locale.ROOT, "Low health (%.1f/%.1f), stopping", player.getHealth(), player.getMaxHealth()));
			return;
		}
		CraftBotMod.LOGGER.info("Health recovered to {}/{}, resuming {} ({})", player.getHealth(), player.getMaxHealth(), resume, kind);
		overlay(player, "Health recovered, resuming");
		resumeAfterInterruption(mc, player, level, resume, kind);
	}

	// ---------------------------------------------------------------- 背包清理（黑名单/白名单，后台逐组扔出）

	/** 空闲时的手动清理（Clean now）：每 tick 调用，处理手动请求并推进正在进行的清理。 */
	private void tickIdleCleanup(Minecraft mc, LocalPlayer player) {
		CraftBotConfig cfg = configManager.config();
		if (manualCleanRequested) {
			manualCleanRequested = false;
			if (AutoDrop.containerReady(player) && AutoDrop.hasDroppable(player, cfg)) {
				autoDrop.begin(player, true);
			}
		}
		if (autoDrop.tick(mc, player, cfg) == AutoDrop.Status.DONE) {
			lastSummary = autoDrop.lastSummary();
			overlay(player, lastSummary);
		}
	}

	/** 运行中：处理 Clean now 请求；开着自动清理且背包 36 格全满时自动开始一轮清理（后台进行，不打断挖矿流程）。 */
	private void startCleanupIfNeeded(LocalPlayer player, CraftBotConfig cfg) {
		if (manualCleanRequested) {
			manualCleanRequested = false;
			if (AutoDrop.containerReady(player) && AutoDrop.hasDroppable(player, cfg)) {
				autoDrop.begin(player, true);
				overlay(player, autoDrop.describe());
			}
		}
		if (autoDrop.canAutoStart(player, cfg)) {
			autoDrop.begin(player, false);
			CraftBotMod.LOGGER.info("Inventory full at {}, auto cleaning", player.blockPosition());
			overlay(player, "Inventory full: cleaning inventory");
		}
	}

	// ---------------------------------------------------------------- 扫描

	private void beginScan(ClientLevel level, LocalPlayer player) {
		resetPlanFailStreak();
		if (session != null) {
			// 记住任务当前所在维度：之后如果死亡重生到别的维度，Auto portal 会靠传送门回到这里继续任务
			session.dimension = level.dimension();
		}
		BlockPos origin = player.blockPosition();
		// 扫描所有已加载区块（以客户端视距为上限逐区块检查是否加载），高度覆盖整个世界
		int chunkRadius = Math.max(2, Math.min(40, Minecraft.getInstance().options.renderDistance().get() + 2));
		List<ChunkScanPlan.Column> columns = OreScanner.loadedColumns(level, origin.getX(), origin.getZ(), chunkRadius);
		scanner = new OreScanner(columns, level.getMinY(), level.getMaxY(), session.ores);
		scanSession = session;
		scannerContinuesAfterFound = true;
		scanFoundDispatched = false;
		scanMergedFoundCount = 0;
		scanCursor = 0;
		state = BotState.SCANNING;
		goalKind = GoalKind.NONE;
		tickCounter = 0;
	}

	private void tickScan(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		// 第一块可挖的目标一出现就立刻开始挖（最近的区块列先扫，所以第一块就是最近的），剩余的区块列留到挖掘/移动期间继续扫
		if (scannerContinuesAfterFound && !scanFoundDispatched) {
			OreTarget first = firstUsableFound(level, player);
			if (first != null) {
				scanFoundDispatched = true;
				scanCursor++;
				session.exploring = false;
				session.exploreFailures = 0;
				lastSummary = String.format(Locale.ROOT, "Scan found %s (%d, %d, %d) at %d%% scanned, starting now (%d chunks left)",
						OreCatalog.displayName(first.groupId()), first.x(), first.y(), first.z(),
						Math.round(scanner.progress() * 100.0), scanner.remainingColumns());
				CraftBotMod.LOGGER.info(lastSummary);
				planToTarget(player, level, first);
				return;
			}
		}
		scanner.tick(level, cfg.scanTimeBudgetMs * 1_000_000L);
		if (scanner.isDone()) {
			finishScan(mc, player, level);
			return;
		}
		if (++tickCounter % OVERLAY_INTERVAL_TICKS == 0) {
			sendScanOverlay(player);
		}
	}

	/**
	 * 扫描器的剩余区块列在“已经开挖”之后继续分帧扫完（每 tick 由主状态机调用）：扫到的新目标并入 targets，
	 * 但不打扰正在执行的当前目标。扫完就丢掉扫描器。任务换了/停止了（session 或 scanner 被清空）也直接丢掉。
	 */
	private void tickScanContinuation(ClientLevel level, LocalPlayer player) {
		if (state == BotState.SCANNING || scanner == null || !scanFoundDispatched) {
			return;
		}
		if (session == null || scanSession != session) {
			dropScanner();
			return;
		}
		if (!scanner.isDone()) {
			scanner.tick(level, configManager.config().scanTimeBudgetMs * 1_000_000L);
		}
		List<OreTarget> found = scanner.found();
		int total = found.size();
		if (total > scanMergedFoundCount) {
			int from = scanMergedFoundCount;
			int to = Math.min(total, from + SCAN_MERGE_BATCH);
			List<OreTarget> fresh = new ArrayList<>(to - from);
			for (int i = from; i < to; i++) {
				OreTarget target = found.get(i);
				if (isUsable(level, player, target) && !samePos(target, currentTarget)) {
					fresh.add(target);
				}
			}
			scanMergedFoundCount = to;
			if (!fresh.isEmpty()) {
				List<OreTarget> merged = new ArrayList<>(targets.size() + fresh.size());
				merged.addAll(targets);
				merged.addAll(fresh);
				targets = TargetSelector.sortedByDistance(merged, player.getX(), player.getY(), player.getZ());
			}
			return; // 每 tick 最多并入一批，剩下的下一 tick 继续
		}
		if (scanner.isDone()) {
			// 续扫完成：目标已经全部并入，丢掉扫描器
			dropScanner();
		}
	}

	/** 还没派发过目标时检查扫描器目前找到的目标：返回第一个仍可挖、没被拉黑、且快捷栏有工具能挖的。 */
	private OreTarget firstUsableFound(ClientLevel level, LocalPlayer player) {
		if (scanner == null || session == null) {
			return null;
		}
		List<OreTarget> found = scanner.found();
		while (scanCursor < found.size()) {
			OreTarget target = found.get(scanCursor);
			if (isUsable(level, player, target)) {
				return target;
			}
			scanCursor++;
		}
		return null;
	}

	/** 单个候选是否可用：没被本次任务拉黑、方块仍在且仍是同一分组、快捷栏有能挖它的工具。 */
	private boolean isUsable(ClientLevel level, LocalPlayer player, OreTarget target) {
		if (session.failedTargets.contains(posKey(target))) {
			return false;
		}
		BlockState state = level.getBlockState(new BlockPos(target.x(), target.y(), target.z()));
		String group = session.matcher.matchGroup(state);
		if (group == null || !group.equals(target.groupId())) {
			return false;
		}
		return ToolSupport.hasAnyHarvestTool(player, state, configManager.config().toolSwitch);
	}

	/** action-bar 扫描进度条：44 根竖线（未扫黄色、已扫绿色）+ 百分比 + 区块计数 + 已找到的目标数（有未加载区块被跳过时一并显示）。 */
	private void sendScanOverlay(LocalPlayer player) {
		MutableComponent line = progressLine("Scanning", scanner.progress());
		line.append(Component.literal(String.format(Locale.ROOT, " · %d/%d chunks", scanner.scannedColumns(),
				scanner.totalColumns())).withStyle(ChatFormatting.GRAY));
		int unloaded = scanner.unloadedColumns();
		if (unloaded > 0) {
			line.append(Component.literal(" · " + unloaded + " unloaded").withStyle(ChatFormatting.DARK_GRAY));
		}
		line.append(Component.literal(" · " + scanner.found().size() + " found").withStyle(ChatFormatting.GRAY));
		player.sendOverlayMessage(line);
	}

	/** action-bar 进度条行：[CraftBot] 标签 [44 根竖线，未完成黄色、已完成绿色] NN%。扫描、探索、前往目标/掉落物共用。 */
	private static MutableComponent progressLine(String label, double progress) {
		double clamped = clamp01(progress);
		int percent = (int) Math.round(clamped * 100.0);
		int filled = scanBarFilled(clamped);

		MutableComponent bar = Component.empty();
		if (filled > 0) {
			bar.append(Component.literal(SCAN_BAR_PIPE.repeat(filled)).withStyle(ChatFormatting.GREEN));
		}
		if (filled < SCAN_BAR_WIDTH) {
			bar.append(Component.literal(SCAN_BAR_PIPE.repeat(SCAN_BAR_WIDTH - filled)).withStyle(ChatFormatting.YELLOW));
		}

		return Component.empty()
				.append(Component.literal("[CraftBot] ").withStyle(ChatFormatting.AQUA))
				.append(Component.literal(label + " ").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
				.append(bar)
				.append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal(percent + "%").withStyle(ChatFormatting.YELLOW));
	}

	/** 路径执行阶段在 action-bar 上显示的标签。 */
	private String executeLabel() {
		return switch (travelKind()) {
			case "explore" -> "Exploring";
			case "approach" -> "Approaching target";
			case "pickup" -> "Moving to drops";
			case "portal" -> goalKind == GoalKind.PORTAL_EXPLORE ? "Exploring for a portal" : "Moving to portal";
			default -> "Moving to target";
		};
	}

	/** 当前路线的目标类型（Web UI 快照的 travel.kind，也是 executeLabel 的依据）。 */
	private String travelKind() {
		return switch (goalKind) {
			case EXPLORE -> "explore";
			case APPROACH -> "approach";
			case PICKUP -> "pickup";
			case PORTAL, PORTAL_APPROACH, PORTAL_EXPLORE -> "portal";
			default -> "target";
		};
	}

	/** 纯文本进度条（/craftbot status 用）：已完成部分 █，未完成部分 ░。 */
	private static String scanBar(double progress) {
		int filled = scanBarFilled(progress);
		return SCAN_BAR_FILLED.repeat(filled) + SCAN_BAR_EMPTY.repeat(SCAN_BAR_WIDTH - filled);
	}

	private static int scanBarFilled(double progress) {
		return (int) Math.round(clamp01(progress) * SCAN_BAR_WIDTH);
	}

	private static double clamp01(double value) {
		return Math.max(0.0, Math.min(1.0, value));
	}

	private void finishScan(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		List<OreTarget> usable = filterUsable(level, player, scanner.found());
		targets = TargetSelector.sortedByDistance(usable, player.getX(), player.getY(), player.getZ());

		if (targets.isEmpty()) {
			Set<String> noToolFound = groupsMissingHarvestTool(level, player, scanner.found());
			if (!noToolFound.isEmpty()) {
				// 扫描到了目标矿石，但快捷栏里没有能挖它的工具：停下提醒，不再自动探索
				finishMissingTool(mc, missingToolMessage(noToolFound));
				return;
			}
			// 这个维度里没有可挖的目标矿：如果剩下的目标矿石只在另一个维度生成（例如主世界没找到、下界才有的远古残骸/下界石英），
			// 开着 Auto portal 就找传送门过去再扫描，而不是在当前维度空探索
			if (travelForMissingOres(mc, player, level)) {
				return;
			}
			String scanNote = String.format(Locale.ROOT, "Scan finished: no mineable target ore found (%d chunks scanned, %d unloaded)",
					scanner.scannedColumns(), scanner.unloadedColumns());
			if (!session.exploring && !cfg.autoExplore) {
				finish(mc, scanNote + ", stopping");
				return;
			}
			List<String> noTool = ToolSupport.oreGroupsWithoutHarvestTool(player, session.ores, configManager.config().toolSwitch);
			if (noTool.size() == session.ores.size()) {
				// 所有目标矿石都缺工具：不自动探索，停下提醒玩家
				finishMissingTool(mc, missingToolMessage(noTool));
				return;
			}
			lastSummary = scanNote + ", starting auto exploration";
			CraftBotMod.LOGGER.info(lastSummary);
			beginExploration(mc, player, level);
			return;
		}

		session.exploring = false;
		session.exploreFailures = 0;
		OreTarget nearest = targets.get(0);
		lastSummary = String.format(Locale.ROOT, "Scan finished: %d mineable target(s) (nearest: %s (%d, %d, %d))",
				targets.size(), OreCatalog.displayName(nearest.groupId()), nearest.x(), nearest.y(), nearest.z());
		CraftBotMod.LOGGER.info(lastSummary);
		planToTarget(player, level, nearest);
	}

	private List<OreTarget> filterUsable(ClientLevel level, LocalPlayer player, List<OreTarget> candidates) {
		List<OreTarget> result = new ArrayList<>();
		for (OreTarget target : candidates) {
			BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
			if (session.failedTargets.contains(pos.asLong())) {
				continue;
			}
			BlockState state = level.getBlockState(pos);
			String group = session.matcher.matchGroup(state);
			if (group == null || !group.equals(target.groupId())) {
				continue;
			}
			if (!ToolSupport.hasAnyHarvestTool(player, state, configManager.config().toolSwitch)) {
				continue;
			}
			result.add(target);
		}
		return result;
	}

	/**
	 * 候选矿石里当前快捷栏没有任何物品能正确采集的分组 id。只算仍在原处、仍是同一分组、且没有被本次任务拉黑的方块；
	 * 用来判断“没目标可挖”是因为缺工具（停下提醒），而不是因为附近真的没矿（可以自动探索）。
	 */
	private Set<String> groupsMissingHarvestTool(ClientLevel level, LocalPlayer player, List<OreTarget> candidates) {
		Set<String> missing = new HashSet<>();
		for (OreTarget target : candidates) {
			if (session.failedTargets.contains(posKey(target))) {
				continue;
			}
			BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
			BlockState state = level.getBlockState(pos);
			String group = session.matcher.matchGroup(state);
			if (group == null || !group.equals(target.groupId())) {
				continue;
			}
			if (!ToolSupport.hasAnyHarvestTool(player, state, configManager.config().toolSwitch)) {
				missing.add(target.groupId());
			}
		}
		return missing;
	}

	// ---------------------------------------------------------------- 规划

	private void planToTarget(LocalPlayer player, ClientLevel level, OreTarget target) {
		currentTarget = target;
		BlockPos pp = player.blockPosition();
		double distance = Math.hypot(target.x() + 0.5 - (pp.getX() + 0.5), target.z() + 0.5 - (pp.getZ() + 0.5));
		int vertical = target.y() - pp.getY();
		if (distance > WorldSnapshot.MAX_RADIUS_XZ - 12 || Math.abs(vertical) > MAX_DIRECT_VERTICAL) {
			planApproach(player, level, target, distance, vertical);
			return;
		}
		int radius = (int) Math.min(WorldSnapshot.MAX_RADIUS_XZ, Math.max(20, Math.ceil(distance) + 10));
		startPlan(player, level, target, radius, new AdjacentGoal(target.x(), target.y(), target.z()), target.y(),
				GoalKind.TARGET, false);
	}

	/**
	 * 目标太远或高差太大（超出寻路网格范围）：先朝它规划一段路点（水平 ≤44 格、垂直 ≤110 格），
	 * 到了再继续规划，逐段接近目标。
	 */
	private void planApproach(LocalPlayer player, ClientLevel level, OreTarget target, double distance, int vertical) {
		BlockPos pp = player.blockPosition();
		int legY = Math.max(-MAX_APPROACH_VERTICAL, Math.min(MAX_APPROACH_VERTICAL, vertical));
		int legXZ = 0;
		if (distance > WorldSnapshot.MAX_RADIUS_XZ - 12) {
			legXZ = (int) Math.max(16, Math.min(44, distance - 28));
		}
		int wx = pp.getX();
		int wz = pp.getZ();
		if (legXZ > 0) {
			double dx = target.x() + 0.5 - (pp.getX() + 0.5);
			double dz = target.z() + 0.5 - (pp.getZ() + 0.5);
			wx = (int) Math.floor(pp.getX() + 0.5 + dx / distance * legXZ);
			wz = (int) Math.floor(pp.getZ() + 0.5 + dz / distance * legXZ);
		}
		int wy = Math.max(level.getMinY() + 2, Math.min(level.getMaxY() - 2, pp.getY() + legY));
		BoxGoal box = BoxGoal.around(wx, wy, wz, 2, 3, 3);
		startPlan(player, level, target, 56, box, wy, GoalKind.APPROACH, false);
	}

	private void startPlan(LocalPlayer player, ClientLevel level, OreTarget target, int radius, Goal goal,
			int targetY, GoalKind kind, boolean weighted) {
		cancelPlan();
		CraftBotConfig cfg = configManager.config();
		BlockPos pp = player.blockPosition();
		long id = ++planRequestId;
		Grid grid = WorldSnapshot.capture(level, player, pp.getX(), pp.getZ(), radius, pp.getY(), targetY,
				ToolPolicy.from(cfg));
		int materials = (cfg.allowBridge || cfg.allowPillar) ? ToolSupport.countPlaceMaterials(player) : 0;
		Pathfinder.Options baseOptions = Pathfinder.Options.defaults()
				.withAllowPillar(cfg.allowPillar)
				.withAllowBridge(cfg.allowBridge);
		final Pathfinder.Options options = weighted ? baseOptions.weighted() : baseOptions;
		int sx = pp.getX();
		int sy = pp.getY();
		int sz = pp.getZ();
		goalKind = kind;
		planFuture = planner.submit(() -> {
			Pathfinder.Result result = Pathfinder.findPath(grid, sx, sy, sz, materials, goal, options);
			if (weighted && result.status() == Pathfinder.Status.LIMIT_REACHED && !Thread.currentThread().isInterrupted()) {
				result = Pathfinder.findPath(grid, sx, sy, sz, materials, goal, baseOptions.greedy());
			}
			return new PlanOutcome(id, target, kind, goal, targetY, radius, result, weighted);
		});
		state = BotState.PLANNING;
		planningTicks = 0;
	}

	private void cancelPlan() {
		planRequestId++;
		if (planFuture != null) {
			planFuture.cancel(true);
			planFuture = null;
		}
	}

	/** 取消并丢弃预规划（换了目标/任务中断/开始新规划时都调用）。 */
	private void cancelPreplan() {
		preplanRequestId++;
		preplan = null;
		if (preplanFuture != null) {
			preplanFuture.cancel(true);
			preplanFuture = null;
		}
	}

	/**
	 * 当前目标还没挖完时，在后台线程为“下一个最可能的目标”提前跑一次 A*：
	 * 用的是此刻的世界快照和玩家站立点，真正要切换目标时还会校验（站位没变、结果还在、目标没被挖掉），
	 * 对不上就丢掉按正常流程重新规划——不会执行过期的路径。
	 */
	private void startPreplan(ClientLevel level, LocalPlayer player) {
		cancelPreplan();
		if (session == null || state == BotState.PLANNING || goalKind == GoalKind.PICKUP) {
			return;
		}
		OreTarget next = pickPreplanTarget(player);
		if (next == null) {
			return;
		}
		BlockPos pp = player.blockPosition();
		double distance = Math.hypot(next.x() + 0.5 - (pp.getX() + 0.5), next.z() + 0.5 - (pp.getZ() + 0.5));
		int vertical = next.y() - pp.getY();
		if (distance > WorldSnapshot.MAX_RADIUS_XZ - 12 || Math.abs(vertical) > MAX_DIRECT_VERTICAL) {
			return; // 太远要走分段接近，预规划收益不大，留给正常流程
		}
		int radius = (int) Math.min(WorldSnapshot.MAX_RADIUS_XZ, Math.max(20, Math.ceil(distance) + 10));
		CraftBotConfig cfg = configManager.config();
		Grid grid = WorldSnapshot.capture(level, player, pp.getX(), pp.getZ(), radius, pp.getY(), next.y(),
				ToolPolicy.from(cfg));
		int materials = (cfg.allowBridge || cfg.allowPillar) ? ToolSupport.countPlaceMaterials(player) : 0;
		Pathfinder.Options options = Pathfinder.Options.defaults()
				.withAllowPillar(cfg.allowPillar)
				.withAllowBridge(cfg.allowBridge);
		long id = ++preplanRequestId;
		int sx = pp.getX();
		int sy = pp.getY();
		int sz = pp.getZ();
		OreTarget target = next;
		Goal goal = new AdjacentGoal(next.x(), next.y(), next.z());
		preplanFuture = planner.submit(() -> new Preplan(id, target, sx, sy, sz,
				Pathfinder.findPath(grid, sx, sy, sz, materials, goal, options)));
	}

	/** 从候选列表里挑预规划目标：最近的、还可用、且不是当前目标的那一个。 */
	private OreTarget pickPreplanTarget(LocalPlayer player) {
		for (OreTarget candidate : targets) {
			if (currentTarget != null && samePos(candidate, currentTarget)) {
				continue;
			}
			return candidate;
		}
		return null;
	}

	/**
	 * 试着用预规划结果直接开始执行：结果已算完、还是当前这一次预规划、目标仍是候选里最近的一个、
	 * 玩家还站在当初规划时的那个格子上，才采用；否则返回 false 走正常规划。
	 */
	private boolean tryPreplan(LocalPlayer player, ClientLevel level) {
		if (preplanFuture == null || !preplanFuture.isDone()) {
			return false;
		}
		Preplan result;
		try {
			result = preplanFuture.get();
		} catch (Exception e) {
			cancelPreplan();
			return false;
		}
		preplanFuture = null;
		if (result == null || result.id() != preplanRequestId) {
			return false;
		}
		if (currentTarget == null || !samePos(result.target(), currentTarget)) {
			return false;
		}
		BlockPos pp = player.blockPosition();
		if (pp.getX() != result.startX() || pp.getY() != result.startY() || pp.getZ() != result.startZ()) {
			return false;
		}
		if (!result.result().found() || result.result().actions().isEmpty()) {
			return false;
		}
		if (!isUsable(level, player, result.target())) {
			return false;
		}
		preplan = result;
		preplanFuture = null;
		Pathfinder.Result found = result.result();
		CraftBotMod.LOGGER.debug("Using preplanned path: {} step(s), {} node(s) expanded", found.actions().size(),
				found.expandedNodes());
		goalKind = GoalKind.TARGET;
		executor = new PathExecutor(input, found.actions(), ToolPolicy.from(configManager.config()));
		pickupKnownItemIds = snapshotItemIds(level, player);
		pickupTrackedIds.clear();
		state = BotState.EXECUTING;
		tickCounter = 0;
		return true;
	}

	private void tickPlanning(Minecraft mc, LocalPlayer player, ClientLevel level) {
		planningTicks++;
		if (planFuture == null) {
			// 规划状态却没有规划任务（不应该发生）：不停止任务，拉回扫描重来
			CraftBotMod.LOGGER.warn("Planning state without a planning task at {}, rescanning", player.blockPosition());
			restartScan(mc, player, level, "Planning state was inconsistent, rescanning...");
			return;
		}
		if (!planFuture.isDone()) {
			if (planningTicks % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, "Planning path...");
			}
			if (planningTicks > 1500) {
				Pathfinder.Result timeout = new Pathfinder.Result(Pathfinder.Status.LIMIT_REACHED, 0, Float.NaN,
						List.of());
				PlanOutcome stale = new PlanOutcome(planRequestId, currentTarget, goalKind, null, 0, 0, timeout, true);
				cancelPlan();
				onPlanFailed(mc, player, level, stale);
			}
			return;
		}
		PlanOutcome outcome;
		try {
			outcome = planFuture.get();
		} catch (CancellationException e) {
			planFuture = null;
			return;
		} catch (Exception e) {
			// 规划线程里出了意外（通常是某个地形/状态分支的 bug）：不能因此停掉整个任务，当作“这个目标走不通”处理，
			// 目标会被拉黑、换下一个继续；同一个目标以后不会再因为这次异常卡住。
			planFuture = null;
			CraftBotMod.LOGGER.warn("Path planning failed unexpectedly for {} at {}, treating the goal as unreachable",
					currentTarget, player.blockPosition(), e);
			Pathfinder.Result failed = new Pathfinder.Result(Pathfinder.Status.UNREACHABLE, 0, Float.NaN, List.of());
			onPlanFailed(mc, player, level, new PlanOutcome(planRequestId, currentTarget, goalKind, null, 0, 0, failed, true));
			return;
		}
		planFuture = null;
		if (outcome.id() != planRequestId) {
			return;
		}
		switch (outcome.result().status()) {
			case FOUND -> {
				CraftBotMod.LOGGER.debug("Path found: {} step(s), cost {}, {} node(s) expanded", outcome.result().actions().size(),
						outcome.result().cost(), outcome.result().expandedNodes());
				beginExecuting(player, level, outcome);
			}
			case UNREACHABLE, LIMIT_REACHED -> onPlanFailed(mc, player, level, outcome);
		}
	}

	private void onPlanFailed(Minecraft mc, LocalPlayer player, ClientLevel level, PlanOutcome outcome) {
		if (outcome.result().status() == Pathfinder.Status.LIMIT_REACHED && !outcome.weighted()) {
			// 最优搜索撞到节点上限：用加权启发式重试一次
			if (retryWeighted(player, level, outcome)) {
				return;
			}
		}
		if (outcome.kind() == GoalKind.EXPLORE) {
			onExploreFailed(mc, player, level, "no route forward");
			return;
		}
		if (outcome.kind() == GoalKind.PICKUP) {
			CraftBotMod.LOGGER.info("Pickup path not found ({}) near {}", outcome.result().status(), pickupOrePos);
			retryPickupOrGiveUp(mc, player, level);
			return;
		}
		if (outcome.kind() == GoalKind.PORTAL || outcome.kind() == GoalKind.PORTAL_APPROACH
				|| outcome.kind() == GoalKind.PORTAL_EXPLORE) {
			onPortalPlanFailed(mc, player, level, outcome);
			return;
		}
		OreTarget target = outcome.target();
		if (target == null) {
			continueToNextTarget(mc, player, level);
			return;
		}
		long key = posKey(target);
		if (outcome.result().status() == Pathfinder.Status.UNREACHABLE) {
			session.failedTargets.add(key);
			notePlanFailure(player, outcome.result().status());
			continueToNextTarget(mc, player, level);
			return;
		}
		int fails = session.targetFailures.merge(key, 1, Integer::sum);
		if (outcome.result().status() == Pathfinder.Status.LIMIT_REACHED || fails >= MAX_TARGET_FAILURES) {
			// 加权和贪心两档搜索都撞了节点上限：同一个站位、同一份世界快照再算一遍只会再跑几十万节点、结果还是一样，
			// 直接拉黑换下一个目标（世界真的变了会走 stale 重规划，不计失败）。
			session.failedTargets.add(key);
			notePlanFailure(player, outcome.result().status());
			continueToNextTarget(mc, player, level);
		} else {
			planToTarget(player, level, target);
		}
	}

	/** 记一笔规划失败；人换了地方（走开 4 格以上）就从这里重新计数。 */
	private void notePlanFailure(LocalPlayer player, Pathfinder.Status status) {
		BlockPos pp = player.blockPosition();
		if (planFailAnchor == null || Math.abs(pp.getX() - planFailAnchor.getX()) > 4
				|| Math.abs(pp.getY() - planFailAnchor.getY()) > 8
				|| Math.abs(pp.getZ() - planFailAnchor.getZ()) > 4) {
			planFailAnchor = pp.immutable();
			planFailStreak = 0;
			planFailScore = 0;
		}
		planFailStreak++;
		planFailScore += status == Pathfinder.Status.LIMIT_REACHED ? PLAN_FAIL_LIMIT_WEIGHT : 1;
	}

	/** 规划成功/开挖/重新扫描/开始探索时清零“连续规划失败”。 */
	private void resetPlanFailStreak() {
		planFailStreak = 0;
		planFailScore = 0;
		planFailAnchor = null;
	}

	/** 用加权启发式重试同一个目标；目标信息不全时返回 false。 */
	private boolean retryWeighted(LocalPlayer player, ClientLevel level, PlanOutcome outcome) {
		Goal goal = outcome.goal();
		if (goal == null) {
			return false;
		}
		switch (outcome.kind()) {
			case EXPLORE -> {
				startPlan(player, level, null, 56, goal, outcome.targetY(), GoalKind.EXPLORE, true);
				return true;
			}
			case APPROACH -> {
				startPlan(player, level, outcome.target(), 56, goal, outcome.targetY(), GoalKind.APPROACH, true);
				return true;
			}
			case TARGET -> {
				if (outcome.target() == null) {
					return false;
				}
				startPlan(player, level, outcome.target(), outcome.radius(), goal, outcome.targetY(), GoalKind.TARGET,
						true);
				return true;
			}
			case PICKUP -> {
				startPlan(player, level, currentTarget, outcome.radius(), goal, outcome.targetY(), GoalKind.PICKUP,
						true);
				return true;
			}
			case PORTAL, PORTAL_APPROACH -> {
				startPlan(player, level, null, outcome.radius(), goal, outcome.targetY(), outcome.kind(), true);
				return true;
			}
			case PORTAL_EXPLORE -> {
				startPlan(player, level, null, outcome.radius(), goal, outcome.targetY(), GoalKind.PORTAL_EXPLORE,
						true);
				return true;
			}
			default -> {
				return false;
			}
		}
	}

	// ---------------------------------------------------------------- 执行

	private void beginExecuting(LocalPlayer player, ClientLevel level, PlanOutcome outcome) {
		resetPlanFailStreak();
		executor = new PathExecutor(input, outcome.result().actions(), ToolPolicy.from(configManager.config()));
		goalKind = outcome.kind();
		if (outcome.kind() == GoalKind.TARGET) {
			// 记下开始走向/挖这个目标之前就存在的掉落物：之后新出现在矿石格附近的才算这次挖矿的掉落物
			pickupKnownItemIds = snapshotItemIds(level, player);
			pickupTrackedIds.clear();
		}
		state = BotState.EXECUTING;
		tickCounter = 0;
	}

	private void tickExecuting(Minecraft mc, LocalPlayer player, ClientLevel level) {
		if (goalKind == GoalKind.TARGET) {
			trackDropsNearTarget(level);
		}
		if (goalKind == GoalKind.PORTAL || goalKind == GoalKind.PORTAL_APPROACH || goalKind == GoalKind.PORTAL_EXPLORE) {
			// 传送门途中人已经站在传送门方块里（走进去/被推进去/探索路线正好穿过门）：不用再执行路径，直接等传送
			if (isInsidePortal(player, level)) {
				executor.cancel(mc);
				executor = null;
				startPortalWait(player);
				return;
			}
			// 找门探索/接近途中路过传送门旁边：停下探索，直接朝门里走（不再等这一段探索走完）
			if (goalKind == GoalKind.PORTAL_EXPLORE) {
				BlockPos near = findNearbyPortalCell(level, player, PORTAL_WALK_IN_RANGE);
				if (near != null) {
					executor.cancel(mc);
					executor = null;
					CraftBotMod.LOGGER.info("Exploration passed a portal at {}, stepping into it", near);
					beginPortalWalkIn(near);
					state = BotState.PORTAL;
					goalKind = GoalKind.NONE;
					tickPortalWalkIn(mc, player, level);
					return;
				}
			}
		}
		executor.tick(mc, player, level);
		PathExecutor.Status status = executor.status();
		if (status == PathExecutor.Status.RUNNING) {
			if (++tickCounter % OVERLAY_INTERVAL_TICKS == 0) {
				player.sendOverlayMessage(progressLine(executeLabel(), executor.progress()));
			}
			return;
		}
		if (status == PathExecutor.Status.FAILED) {
			String reason = executor.failReason();
			CraftBotMod.LOGGER.info("Execution failed ({}): action {}/{} {} at {}", reason, executor.actionIndex() + 1,
					executor.actionCount(), executor.currentAction(), player.blockPosition());
			executor.cancel(mc);
			executor = null;
			if (PathExecutor.REASON_DURABILITY.equals(reason)) {
				finish(mc, "Tool durability below threshold, stopping");
				return;
			}
			if (PathExecutor.REASON_NO_TOOL.equals(reason)) {
				finishMissingTool(mc, missingToolMessage(List.of()));
				return;
			}
			if (reason != null && reason.startsWith(PathExecutor.REASON_STALE)) {
				if (handleStalePlan(mc, player, level, reason)) {
					return;
				}
			}
			if (goalKind == GoalKind.PICKUP) {
				onPickupMoveFailed(mc, player, level, reason);
				return;
			}
			onMoveFailed(mc, player, level, reason);
			return;
		}
		// DONE
		executor.cancel(mc);
		executor = null;
		session.staleReplans = 0;
		CraftBotMod.LOGGER.debug("Path execution finished ({}) at {}", goalKind, player.blockPosition());
		switch (goalKind) {
			case TARGET -> {
				digger.reset(mc);
				state = BotState.MINING;
			}
			case APPROACH -> {
				if (currentTarget != null) {
					planToTarget(player, level, currentTarget);
				} else {
					continueToNextTarget(mc, player, level);
				}
			}
			case EXPLORE -> {
				session.exploreFailures = 0; // 成功走完一段探索，重置探索失败计数
				beginScan(level, player);
			}
			case PICKUP -> {
				// 走到拾取站位了：朝掉落物再贴近一点（停在格边时可能还差一点），然后等服务器确认收走
				state = BotState.PICKING;
				pickNudgeTicks = 0;
				pickReachTicks = 0;
			}
			case PORTAL -> {
				if (portalAdjacentPlan) {
					// 走到传送门门口站位了（门格本身在网格里不可达）：从这里直接朝门里走
					portalAdjacentPlan = false;
					BlockPos near = findNearbyPortalCell(level, player, PORTAL_WALK_IN_RANGE + 1.0);
					if (near != null) {
						beginPortalWalkIn(near);
					}
					state = BotState.PORTAL;
					goalKind = GoalKind.NONE;
					tickPortalWalkIn(mc, player, level);
					break;
				}
				// 已经站进传送门格里：停下原地等服务器传送（约 4 秒）；维度切换时 onDimensionChanged 接手
				startPortalWait(player);
			}
			case PORTAL_APPROACH -> planToPortal(player, level);
			case PORTAL_EXPLORE -> {
				// 走完一段找门探索：新区块已经加载，回去重新扫描已加载区块找传送门
				portalExploreFailures = 0;
				portalScanner = null;
				state = BotState.PORTAL;
				goalKind = GoalKind.NONE;
			}
			default -> {
			}
		}
	}

	private void onMoveFailed(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		if (goalKind == GoalKind.EXPLORE) {
			onExploreFailed(mc, player, level, reason);
			return;
		}
		if (goalKind == GoalKind.PORTAL_EXPLORE) {
			onPortalExploreFailed(mc, player, level, reason);
			return;
		}
		if (goalKind == GoalKind.PORTAL || goalKind == GoalKind.PORTAL_APPROACH) {
			onPortalMoveFailed(mc, player, level, reason);
			return;
		}
		OreTarget target = currentTarget;
		if (target == null) {
			continueToNextTarget(mc, player, level);
			return;
		}
		long key = posKey(target);
		int fails = session.targetFailures.merge(key, 1, Integer::sum);
		if (fails >= MAX_TARGET_FAILURES) {
			session.failedTargets.add(key);
			continueToNextTarget(mc, player, level);
		} else {
			planToTarget(player, level, target);
		}
	}

	/**
	 * 规划快照过时（世界在规划后变了，例如路线上依赖的方块被挖掉/落下）：按实时环境从当前位置重新规划。
	 * 这类失败不计入卡死次数；但连续发生超过 {@link #MAX_STALE_REPLANS} 次就不再兜底，交回普通失败流程。
	 */
	private boolean handleStalePlan(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		if (session.staleReplans >= MAX_STALE_REPLANS) {
			session.staleReplans = 0;
			return false;
		}
		session.staleReplans++;
		CraftBotMod.LOGGER.info("Path outdated ({}), replanning {}/{} at {}", reason, session.staleReplans,
				MAX_STALE_REPLANS, player.blockPosition());
		switch (goalKind) {
			case EXPLORE -> planExplore(mc, player, level);
			case TARGET, APPROACH -> {
				if (currentTarget != null) {
					planToTarget(player, level, currentTarget);
				} else {
					continueToNextTarget(mc, player, level);
				}
			}
			case PICKUP -> {
				ItemEntity item = findPickupTarget(level, player);
				if (item != null) {
					requestPickupPlan(mc, player, level, item);
				} else {
					afterMine(mc, player, level);
				}
			}
			case PORTAL, PORTAL_APPROACH -> {
				if (portalTargetDimension != null && portalPlanTarget != null) {
					boolean adjacent = portalAdjacentPlan;
					portalAdjacentPlan = false;
					if (adjacent) {
						if (planPortalAdjacent(player, level)) {
							break;
						}
					}
					planToPortal(player, level);
				} else {
					return false;
				}
			}
			case PORTAL_EXPLORE -> {
				if (portalTargetDimension != null) {
					planPortalExplore(mc, player, level);
				} else {
					return false;
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private void continueToNextTarget(Minecraft mc, LocalPlayer player, ClientLevel level) {
		Set<String> noToolFound = groupsMissingHarvestTool(level, player, targets);
		List<OreTarget> usable = filterUsable(level, player, targets);
		targets = TargetSelector.sortedByDistance(usable, player.getX(), player.getY(), player.getZ());
		if (!targets.isEmpty()) {
			if (planFailScore >= MAX_PLAN_FAIL_SCORE) {
				// 同一个站位连试了这么多个目标都规划不出来：这里的矿根本到不了（例如站在破基岩上去的顶层，
				// 矿全在脚下而唯一的下去的路不在寻路网格里）。再试下去只会把每个目标都算一遍完整搜索。
				finish(mc, "No reachable target ore from here (" + planFailStreak + " targets failed), stopping");
				return;
			}
			planToTarget(player, level, targets.get(0));
			return;
		}
		currentTarget = null;
		if (!noToolFound.isEmpty()) {
			// 剩下的候选矿石缺工具可挖：停下提醒，不自动探索
			finishMissingTool(mc, missingToolMessage(noToolFound));
			return;
		}
		// 当前维度没有可挖的目标了：只在另一个维度生成的矿石（如远古残骸/下界石英）开着 Auto portal 就找传送门过去继续
		if (travelForMissingOres(mc, player, level)) {
			return;
		}
		if (configManager.config().autoExplore || session.exploring) {
			List<String> noTool = ToolSupport.oreGroupsWithoutHarvestTool(player, session.ores, configManager.config().toolSwitch);
			if (noTool.size() == session.ores.size()) {
				// 快捷栏里没有任何能挖目标矿石的工具：不自动探索，停下提醒玩家
				finishMissingTool(mc, missingToolMessage(noTool));
				return;
			}
			beginExploration(mc, player, level);
		} else {
			finish(mc, "No reachable target ore left, stopping");
		}
	}

	// ---------------------------------------------------------------- 挖目标矿石

	private void tickMining(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		OreTarget target = currentTarget;
		if (target == null) {
			continueToNextTarget(mc, player, level);
			return;
		}
		BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
		BlockState blockState = level.getBlockState(pos);
		String group = session.matcher.matchGroup(blockState);
		boolean isOre = group != null && group.equals(target.groupId());
		if (!isOre) {
			if (BlockDigger.isOpen(level, pos, blockState)) {
				// 矿石已经不在了（被我们挖掉：刚才的挖掘，或寻路执行器途中顺手挖开）：当作已挖到，进入拾取
				digger.reset(mc);
				onTargetMined(mc, player, level, target);
			} else {
				CraftBotMod.LOGGER.info("Target changed: {} is now {} (match {})", pos, blockState, group);
				digger.reset(mc);
				input.stop();
				continueToNextTarget(mc, player, level);
			}
			return;
		}
		trackDropsNearTarget(level);
		if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 30.0) {
			CraftBotMod.LOGGER.info("Target out of reach: {} distanceSq {}", pos,
					player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)));
			digger.reset(mc);
			input.stop();
			onMoveFailed(mc, player, level, "target out of reach");
			return;
		}
		BlockDigger.Result result = digger.tick(mc, player, level, pos, ToolPolicy.from(cfg));
		if (result == BlockDigger.Result.FAILED && BlockDigger.REASON_NOT_VISIBLE.equals(digger.failReason())) {
			// 矿石被别的方块挡住了（站位偏了、世界变了等）：先把挡在眼睛和矿石之间的那块方块挖掉，
			// 绝不允许隔着方块直接把矿石挖掉。挡路的方块本身必须看得见、能挖、并且挖了不会漏进流体。
			result = tickMiningBlocker(mc, player, level, pos, cfg);
			if (result == null) {
				return; // 这一 tick 已经处理完（正在挖挡路方块 / 刚挖掉 / 已经停下或转入重规划）
			}
		}
		if (result == BlockDigger.Result.FAILED) {
			CraftBotMod.LOGGER.info("Mining target failed: {}", digger.failReason());
			String reason = digger.failReason();
			if (PathExecutor.REASON_DURABILITY.equals(reason)) {
				finish(mc, "Tool durability below threshold, stopping");
				return;
			}
			if (PathExecutor.REASON_NO_TOOL.equals(reason)) {
				finishMissingTool(mc, missingToolMessage(List.of(target.groupId())));
				return;
			}
			onMoveFailed(mc, player, level, reason);
			return;
		}
		if (result == BlockDigger.Result.WORKING) {
			if (++tickCounter % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, "Mining target: " + OreCatalog.displayName(target.groupId()) + " (" + target.x() + ", "
						+ target.y() + ", " + target.z() + ")");
			}
			return;
		}
		onTargetMined(mc, player, level, target);
	}

	/**
	 * 目标矿石从眼睛看不到（被别的方块挡住）时调用：改挖挡在眼睛和矿石之间的那块方块，每 tick 重新判断，
	 * 挖掉后下一 tick 再回头挖矿石。挡路方块本身也必须从眼睛看得见（由 {@link BlockDigger} 把关）。
	 * 返回 null 表示这一 tick 已经处理完（正在挖挡路方块 / 刚挖掉 / 没法挖已转入重规划或停止）；
	 * 返回非 null 表示挖挡路方块失败，把该结果原样交回调用方走普通失败流程（耐久、没工具、超时等）。
	 */
	private BlockDigger.Result tickMiningBlocker(Minecraft mc, LocalPlayer player, ClientLevel level, BlockPos orePos,
			CraftBotConfig cfg) {
		BlockPos blocker = Aim.blockerOf(level, player, orePos);
		if (blocker == null || !canClearBlocker(level, blocker)) {
			CraftBotMod.LOGGER.info("Target {} is not visible and blocking block {} cannot be cleared", orePos, blocker);
			input.stop();
			onMoveFailed(mc, player, level, BlockDigger.REASON_NOT_VISIBLE);
			return null;
		}
		BlockDigger.Result result = digger.tick(mc, player, level, blocker, ToolPolicy.from(cfg));
		if (result == BlockDigger.Result.WORKING) {
			if (++tickCounter % OVERLAY_INTERVAL_TICKS == 0) {
				overlay(player, "Clearing block in the way: (" + blocker.getX() + ", " + blocker.getY() + ", "
						+ blocker.getZ() + ")");
			}
			return null;
		}
		if (result == BlockDigger.Result.DONE) {
			return null; // 挡路方块刚挖掉：下一 tick 重新检查矿石的视线
		}
		if (BlockDigger.REASON_NOT_VISIBLE.equals(digger.failReason())) {
			// 连挡路的方块都看不到：不隔着方块乱挖，交给控制器按最新环境重规划
			CraftBotMod.LOGGER.info("Blocking block {} in front of target {} is not visible either", blocker, orePos);
			input.stop();
			onMoveFailed(mc, player, level, BlockDigger.REASON_NOT_VISIBLE);
			return null;
		}
		return result;
	}

	/** 挡路的方块能不能挖：不是流体/危险方块/容器/不可破坏方块，且六邻域没有流体（挖了不会漏水漏岩浆）。 */
	private static boolean canClearBlocker(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (BlockDigger.isOpen(level, pos, state) || WorldSnapshot.isHazard(state) || state.hasBlockEntity()) {
			return false;
		}
		if (!state.getFluidState().isEmpty() || state.getDestroySpeed(level, pos) < 0f) {
			return false;
		}
		for (Direction direction : Direction.values()) {
			if (!level.getBlockState(pos.relative(direction)).getFluidState().isEmpty()) {
				return false;
			}
		}
		return true;
	}

	private void onTargetMined(Minecraft mc, LocalPlayer player, ClientLevel level, OreTarget target) {
		input.stop();
		minedCount++;
		targets = targets.stream().filter(t -> !samePos(t, target)).toList();
		lastSummary = "Mined " + OreCatalog.displayName(target.groupId()) + " (" + target.x() + ", " + target.y() + ", "
				+ target.z() + "), total " + minedCount;
		CraftBotMod.LOGGER.info(lastSummary);
		overlay(player, lastSummary);
		if (configManager.config().collectDrops) {
			beginPickup(target);
		} else {
			afterMine(mc, player, level);
		}
	}

	// ---------------------------------------------------------------- 拾取

	/**
	 * 挖到矿后开始拾取。掉落物是服务器在方块破坏确认后才生成的（客户端是先本地预测方块消失），
	 * 新掉出来的物品还有 10 tick 拾取延迟，并且可能往下落到更低一层。
	 * 因此拾取阶段：先等掉落物出现并停稳 → 在原地够得到就直接等服务器收走 →
	 * 够不到（斜对角站位、掉落物掉进坑里/更低处、被墙挡住等）就用 A* 走到能吸到它的格子（{@link PickupGoal}）→
	 * 走完后朝掉落物贴近到格子中间，直到服务器确认拾取。
	 */
	private void beginPickup(OreTarget target) {
		state = BotState.PICKING;
		pickupOrePos = new BlockPos(target.x(), target.y(), target.z());
		pickTicks = 0;
		pickupElapsedTicks = 0;
		pickReachTicks = 0;
		pickNudgeTicks = -1;
		pickAttempts = 0;
	}

	/**
	 * 把刚出现在目标矿石格附近、开挖前快照里没有的掉落物记入本次拾取列表。
	 * 每 tick（执行后期、挖掘中、拾取中）都调用，保证物品一生成就被认出来，之后即使掉远了也一直跟踪。
	 */
	private void trackDropsNearTarget(ClientLevel level) {
		OreTarget target = currentTarget;
		if (target == null) {
			return;
		}
		BlockPos pos = new BlockPos(target.x(), target.y(), target.z());
		AABB box = new AABB(pos).inflate(PICKUP_TRACK_RADIUS);
		CraftBotConfig dropCfg = configManager.config();
		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) {
			// 按清理规则会被扔掉的物品不算本次挖矿的掉落物：不追自己刚扔出去的东西
			if (item.isAlive() && !item.getItem().isEmpty() && !pickupKnownItemIds.contains(item.getId())
					&& !AutoDrop.isDroppable(item.getItem(), dropCfg)) {
				pickupTrackedIds.add(item.getId());
			}
		}
	}

	/** 记下一片区域里当前已经存在的掉落物 id。 */
	private static Set<Integer> snapshotItemIds(ClientLevel level, LocalPlayer player) {
		Set<Integer> ids = new HashSet<>();
		AABB box = player.getBoundingBox().inflate(PICKUP_SNAPSHOT_RADIUS);
		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) {
			ids.add(item.getId());
		}
		return ids;
	}

	/** 本次挖矿产生、还在世界里的最近一个掉落物（只认 {@link #pickupTrackedIds} 里跟踪的，不会被别的旧掉落物引走）。 */
	private ItemEntity findPickupTarget(ClientLevel level, LocalPlayer player) {
		if (pickupOrePos == null || pickupTrackedIds.isEmpty()) {
			return null;
		}
		AABB box = new AABB(pickupOrePos).inflate(PICKUP_SEARCH_XZ, PICKUP_SEARCH_Y, PICKUP_SEARCH_XZ);
		CraftBotConfig dropCfg = configManager.config();
		ItemEntity nearest = null;
		double best = Double.MAX_VALUE;
		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box,
				item -> item.isAlive() && !item.getItem().isEmpty() && pickupTrackedIds.contains(item.getId())
						&& !AutoDrop.isDroppable(item.getItem(), dropCfg))) {
			double distanceSq = item.distanceToSqr(player);
			if (distanceSq < best) {
				best = distanceSq;
				nearest = item;
			}
		}
		return nearest;
	}

	/** 与服务器一致的拾取判定：玩家碰撞箱外扩 (1.0, 0.5, 1.0) 与掉落物碰撞箱相交。 */
	private static boolean pickupReach(LocalPlayer player, ItemEntity item) {
		return player.getBoundingBox().inflate(PickupGoal.PICKUP_INFLATE_XZ, PickupGoal.PICKUP_INFLATE_Y,
				PickupGoal.PICKUP_INFLATE_XZ).intersects(item.getBoundingBox());
	}

	private void tickPicking(Minecraft mc, LocalPlayer player, ClientLevel level) {
		trackDropsNearTarget(level);
		pickTicks++;
		ItemEntity item = findPickupTarget(level, player);
		if (item == null) {
			input.stop();
			pickNudgeTicks = -1;
			// 方块破坏到服务器生成掉落物、再同步到客户端要一点时间：还没见到掉落物时先等一等，不急着走
			if (pickTicks <= PICKUP_SPAWN_WAIT_TICKS) {
				if (pickTicks % OVERLAY_INTERVAL_TICKS == 0) {
					overlay(player, "Waiting for drops...");
				}
				return;
			}
			afterMine(mc, player, level); // 确实没有掉落物了（已经被收走，或者方块本身没掉东西）
			return;
		}
		if (pickupReach(player, item)) {
			input.stop();
			pickNudgeTicks = -1;
			if (++pickReachTicks <= PICKUP_CONFIRM_TICKS) {
				if (pickReachTicks % OVERLAY_INTERVAL_TICKS == 0) {
					overlay(player, "Picking up drops");
				}
				return; // 已经在拾取范围内：等服务器确认收走（新掉落物有 10 tick 拾取延迟；服务器看到的位置可能略有延迟）
			}
			// 判定够得到却迟迟没被收走：再贴近一点（或重新规划）
			pickReachTicks = 0;
			pickNudgeTicks = 0;
		} else {
			pickReachTicks = 0;
		}
		boolean settled = item.onGround() || item.isInWater() || item.getDeltaMovement().lengthSqr() < 0.01;
		if (!settled && pickTicks <= PICKUP_SETTLE_WAIT_TICKS) {
			input.stop();
			pickNudgeTicks = -1;
			return; // 掉落物还在下落/被水冲：等它停稳再按它的实际落点规划
		}
		if (pickNudgeTicks >= 0) {
			tickNudge(mc, player, level, item);
			return;
		}
		requestPickupPlan(mc, player, level, item);
	}

	/** 走完拾取路径后，直接朝掉落物贴近（玩家停在格子边缘时可能还差一点才进入拾取范围）。 */
	private void tickNudge(Minecraft mc, LocalPlayer player, ClientLevel level, ItemEntity item) {
		if (pickNudgeTicks++ > PICKUP_NUDGE_TICKS) {
			input.stop();
			pickNudgeTicks = -1;
			retryPickupOrGiveUp(mc, player, level);
			return;
		}
		double dx = item.getX() - player.getX();
		double dz = item.getZ() - player.getZ();
		double distance = Math.sqrt(dx * dx + dz * dz);
		player.setYRot(Aim.yawDeg(dx, dz));
		player.setXRot(0f);
		boolean forward = distance > 0.2 && !nudgeStepUnsafe(level, player, dx, dz, distance);
		boolean jump = forward && player.onGround() && !PathExecutor.hazardBeside(player, level)
				&& (player.horizontalCollision || item.getY() > player.getY() + 0.6);
		input.press(forward, false, false, false, jump, false, false, 0.6f);
		if (pickNudgeTicks % OVERLAY_INTERVAL_TICKS == 0) {
			overlay(player, "Picking up drops");
		}
	}

	/** 朝掉落物贴近时，前方即将迈进去的那一格是不是岩浆/危险方块、台阶方块或者没有实地：是就不迈，别为捡掉落物踩上岩浆块。 */
	private static boolean nudgeStepUnsafe(ClientLevel level, LocalPlayer player, double dx, double dz, double distance) {
		if (distance < 1e-6) {
			return false;
		}
		BlockPos current = player.blockPosition();
		BlockPos ahead = BlockPos.containing(player.getX() + dx / distance * 0.35, player.getY() + 0.01,
				player.getZ() + dz / distance * 0.35);
		if (ahead.getX() == current.getX() && ahead.getZ() == current.getZ()) {
			return false; // 还在当前格里
		}
		BlockState atAhead = level.getBlockState(ahead);
		if (!atAhead.getFluidState().isEmpty() || WorldSnapshot.isHazard(atAhead)) {
			return true;
		}
		if (!atAhead.getCollisionShape(level, ahead).isEmpty()) {
			return true; // 前方是方块/台阶，不硬挤
		}
		return !PathExecutor.isSupport(level, ahead.below());
	}

	/** 为拾取规划路径：走到能吸到该掉落物的格子（{@link PickupGoal}）。尝试次数用完或太远就放弃这个掉落物。 */
	private void requestPickupPlan(Minecraft mc, LocalPlayer player, ClientLevel level, ItemEntity item) {
		if (pickAttempts >= PICKUP_MAX_ATTEMPTS) {
			CraftBotMod.LOGGER.info("Giving up pickup near {} after {} attempt(s), drop at {}", pickupOrePos, pickAttempts,
					item.blockPosition());
			abandonPickup(mc, player, level);
			return;
		}
		BlockPos pp = player.blockPosition();
		double hdist = Math.hypot(item.getX() - (pp.getX() + 0.5), item.getZ() - (pp.getZ() + 0.5));
		double vdist = Math.abs(item.getY() - pp.getY());
		if (hdist > WorldSnapshot.MAX_RADIUS_XZ - 8 || vdist > PICKUP_MAX_VERTICAL) {
			CraftBotMod.LOGGER.info("Drop at {} is too far to fetch (dxz={}, dy={})", item.blockPosition(),
					Math.round(hdist), Math.round(vdist));
			abandonPickup(mc, player, level);
			return;
		}
		pickAttempts++;
		pickNudgeTicks = -1;
		input.stop();
		int radius = (int) Math.max(12, Math.min(WorldSnapshot.MAX_RADIUS_XZ, Math.ceil(hdist) + 10));
		int targetY = (int) Math.floor(item.getY());
		startPlan(player, level, currentTarget, radius, new PickupGoal(item.getX(), item.getY(), item.getZ()), targetY,
				GoalKind.PICKUP, false);
	}

	private void onPickupMoveFailed(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		CraftBotMod.LOGGER.info("Pickup movement failed ({}), replanning at {}", reason, player.blockPosition());
		input.stop();
		retryPickupOrGiveUp(mc, player, level);
	}

	private void retryPickupOrGiveUp(Minecraft mc, LocalPlayer player, ClientLevel level) {
		ItemEntity item = findPickupTarget(level, player);
		if (item == null) {
			afterMine(mc, player, level);
			return;
		}
		requestPickupPlan(mc, player, level, item);
	}

	/** 放弃当前掉落物（太远/够不到/旁边有危险/超时），继续下一个目标。 */
	private void abandonPickup(Minecraft mc, LocalPlayer player, ClientLevel level) {
		cancelPlan();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		input.stop();
		afterMine(mc, player, level);
	}

	private void clearPickupState() {
		pickupOrePos = null;
		pickupKnownItemIds = Set.of();
		pickupTrackedIds.clear();
		pickTicks = 0;
		pickupElapsedTicks = 0;
		pickReachTicks = 0;
		pickNudgeTicks = -1;
		pickAttempts = 0;
	}

	private void afterMine(Minecraft mc, LocalPlayer player, ClientLevel level) {
		input.stop();
		digger.reset(mc);
		clearPickupState();
		currentTarget = null;
		List<OreTarget> usable = filterUsable(level, player, targets);
		targets = TargetSelector.sortedByDistance(usable, player.getX(), player.getY(), player.getZ());
		if (!targets.isEmpty()) {
			planToTarget(player, level, targets.get(0));
		} else if (!resumeScanIfRunning(level, player)) {
			beginScan(level, player);
		}
	}

	/**
	 * 第一次扫描发现的矿挖完后还有剩余区块没扫完：回到 SCANNING 接着扫，而不是直接按“没矿了”去探索/停止。
	 * 返回 true 表示已经切回 SCANNING。
	 */
	private boolean resumeScanIfRunning(ClientLevel level, LocalPlayer player) {
		if (scanner == null || scanner.isDone() || !scannerContinuesAfterFound) {
			return false;
		}
		scanFoundDispatched = false; // 允许从续扫里再派发下一块矿
		scanCursor = Math.max(scanCursor, scanMergedFoundCount); // 已经并入过候选列表的条目不再重查
		state = BotState.SCANNING;
		goalKind = GoalKind.NONE;
		tickCounter = 0;
		return true;
	}

	// ---------------------------------------------------------------- 自动探索

	private void onExploreFailed(Minecraft mc, LocalPlayer player, ClientLevel level, String reason) {
		session.staleReplans = 0;
		session.exploreFailures++;
		if (session.exploreFailures > MAX_EXPLORE_FAILURES) {
			finish(mc, "Exploration blocked (" + reason + "), stopping");
			return;
		}
		beginExploration(mc, player, level);
	}

	private void beginExploration(Minecraft mc, LocalPlayer player, ClientLevel level) {
		resetPlanFailStreak();
		session.exploring = true;
		if (session.exploreAnchor == null) {
			session.exploreAnchor = player.blockPosition();
		}
		planExplore(mc, player, level);
	}

	/**
	 * 规划下一段自动探索：目标是走到以探索起点为圆心、半径 = 当前位置距离 + 本段推进量 的圆外任意可站立格。
	 * 环形目标不限定方向，遇到湖、山、悬崖、岩浆池时寻路器会自己绕路、挖洞、游泳或搭桥；
	 * 连续失败时逐步缩小推进量，直到只剩最小步长仍不可达才放弃。
	 */
	private void planExplore(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotConfig cfg = configManager.config();
		BlockPos pp = player.blockPosition();
		BlockPos anchor = session.exploreAnchor;
		double distance = Math.hypot(pp.getX() - anchor.getX(), pp.getZ() - anchor.getZ());
		double remaining = cfg.maxExploreDistance - distance;
		if (remaining < 4.0) {
			if (!cfg.continueAtExploreLimit) {
				finish(mc, "Reached max exploration distance " + cfg.maxExploreDistance
						+ ", no target ore found, stopping");
				return;
			}
			// 7×24 连续运行：到达探索距离上限后以当前位置重新作为探索起点，开始新的一段，而不是停下
			session.exploreLegs++;
			CraftBotMod.LOGGER.info("Reached max exploration distance {} from ({}, {}); continuing from here (leg {})",
					cfg.maxExploreDistance, anchor.getX(), anchor.getZ(), session.exploreLegs + 1);
			anchor = pp;
			session.exploreAnchor = anchor;
			session.exploreFailures = 0;
			distance = 0;
			remaining = cfg.maxExploreDistance;
		}
		int step = Math.max(EXPLORE_MIN_STEP, EXPLORE_STEP >> Math.min(session.exploreFailures, 4));
		int advance = (int) Math.min(step, Math.floor(remaining));
		int targetRadius = (int) Math.ceil(distance) + advance;
		boolean tunnel = CraftBotConfig.STRATEGY_TUNNEL.equals(cfg.exploreStrategy);
		Goal goal = tunnel
				? new RadialGoal(anchor.getX(), anchor.getZ(), targetRadius, pp.getY() - 2, pp.getY() + 2)
				: new RadialGoal(anchor.getX(), anchor.getZ(), targetRadius);
		int targetY = tunnel ? pp.getY() : Math.min(level.getMaxY(), pp.getY() + EXPLORE_UP_MARGIN);
		lastSummary = "Auto-explore: moving outward to " + targetRadius + " blocks from ("
				+ anchor.getX() + ", " + anchor.getZ() + "), now at distance " + Math.round(distance);
		CraftBotMod.LOGGER.info(lastSummary);
		startPlan(player, level, null, 56, goal, targetY, GoalKind.EXPLORE, false);
	}

	// ---------------------------------------------------------------- 7×24 自愈：看门狗 / 异常恢复 / 断线重连

	/** 会“真的在干活”的状态：只有这些状态下没有进展才算卡住（进食/战斗/撤离/复活/重连都有各自的超时）。 */
	private boolean isWatchedState() {
		return session != null && switch (state) {
			case PLANNING, EXECUTING, MINING, PICKING, PORTAL -> true;
			default -> false;
		};
	}

	/** 看门狗判定卡住：把当前目标记为失败（避免反复卡在它上面），然后重新扫描同一组矿石。 */
	private void recoverFromStall(Minecraft mc, LocalPlayer player, ClientLevel level) {
		CraftBotMod.LOGGER.warn("Watchdog: no progress for {} minutes in state {} at {} (mined {}), rescanning",
				WATCHDOG_STALL_TICKS / 1200, state, player.blockPosition(), minedCount);
		if (currentTarget != null && session != null) {
			session.failedTargets.add(posKey(currentTarget));
		}
		restartScan(mc, player, level, "No progress for a while, rescanning...");
	}

	/**
	 * 取消当前动作并从头重新扫描同一组矿石（任务本身、已挖计数、探索锚点保留）。
	 * 用于看门狗卡住、规划状态不一致、异常恢复等“不应该停止、但需要把状态拉回来”的情况。
	 */
	private void restartScan(Minecraft mc, LocalPlayer player, ClientLevel level, String summary) {
		releaseActions();
		dropScanner();
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		resetPlanFailStreak();
		if (session != null) {
			session.staleReplans = 0;
		}
		watchdog.reset();
		lastSummary = summary;
		CraftBotMod.LOGGER.info(summary);
		if (session != null) {
			beginScan(level, player);
		}
	}

	/**
	 * 机器人模块在 tick 里抛出了未捕获的异常（由 {@link com.craftbot.client.CraftBotClient} 兜住，不会让游戏崩溃）：
	 * 一分钟内偶发的异常原地恢复（取消动作、重新扫描，任务继续）；反复出错说明状态已经坏了，就停止任务。
	 */
	@Override
	public void onInternalError(Minecraft mc, Throwable error) {
		CraftBotMod.LOGGER.error("CraftBot internal error (the game keeps running; recovering)", error);
		if (session == null) {
			return;
		}
		if (internalErrors.recordAndCheckExceeded(totalTicks)) {
			abandonAfterRepeatedErrors(mc);
			return;
		}
		if (state == BotState.RESPAWNING || state == BotState.RECONNECTING) {
			// 这两个状态有自己的超时与重试，下一 tick 继续；重复出错由错误预算兜底
			return;
		}
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		if (player == null || level == null) {
			return; // 世界已经不在了：下一 tick 按断线/离开世界处理
		}
		restartScan(mc, player, level, "Recovered from an internal error, rescanning...");
	}

	/** 反复出错：先清掉任务状态再释放资源（释放过程中再抛异常也不会让下一 tick 又进来），然后提示玩家。 */
	private void abandonAfterRepeatedErrors(Minecraft mc) {
		String message = "Internal error repeated " + internalErrors.recentCount(totalTicks) + " times in a minute, stopping";
		session = null;
		state = BotState.IDLE;
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		lastSummary = message;
		try {
			reconnect.cancel();
			releaseActions();
			dropScanner();
		} catch (RuntimeException e) {
			CraftBotMod.LOGGER.warn("Releasing bot actions after repeated internal errors failed", e);
		}
		CraftBotMod.LOGGER.error(message);
		LocalPlayer player = mc.player;
		if (player != null) {
			player.sendOverlayMessage(Component.literal("[CraftBot] " + message));
			player.sendSystemMessage(Component.literal("[CraftBot] " + message));
		}
	}

	/**
	 * 服务器非预期断开（断开界面、不是玩家自己点的断开）时：保留任务进入 {@link BotState#RECONNECTING}，
	 * 由 {@link AutoReconnect} 按退避时间重新连接原服务器。返回 false 表示不重连，由调用方按原来的方式结束任务。
	 */
	private boolean beginReconnect(Minecraft mc) {
		boolean unexpected = mc.gui.screen() instanceof DisconnectedScreen;
		if (!configManager.config().autoReconnect || !reconnect.begin(session.server, unexpected)) {
			return false;
		}
		releaseActions();
		dropScanner();
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		overlayView = OverlayView.EMPTY;
		resetPlanFailStreak();
		watchdog.reset();
		reconnectWorldTicks = 0;
		state = BotState.RECONNECTING;
		lastSummary = reconnect.describe();
		CraftBotMod.LOGGER.info("Lost the connection to {} while running ({} mined so far); {}", reconnect.serverName(),
				minedCount, lastSummary);
		return true;
	}

	/** RECONNECTING 且还没进入世界：按退避时间发起连接，连续失败用完次数就停止任务。 */
	private void tickReconnecting(Minecraft mc) {
		switch (reconnect.tick(mc)) {
			case GAVE_UP -> finish(mc, "Connection lost, gave up reconnecting after " + AutoReconnect.MAX_ATTEMPTS
					+ " attempts, stopping");
			case WAITING, CONNECTING -> {
				if (++tickCounter % OVERLAY_INTERVAL_TICKS == 0) {
					lastSummary = reconnect.describe();
				}
			}
		}
	}

	/** RECONNECTING 且已经回到世界：等玩家和区块加载完成，然后用同一组矿石重新扫描继续任务。 */
	private void tickReconnected(Minecraft mc, LocalPlayer player, ClientLevel level) {
		reconnectWorldTicks++;
		if (reconnectWorldTicks > RECONNECT_WORLD_TIMEOUT_TICKS) {
			finish(mc, "Reconnected but the world did not finish loading, stopping");
			return;
		}
		if (player.isDeadOrDying()) {
			onPlayerDied(mc, player, level);
			return;
		}
		if (!levelReady(mc, player, level)) {
			return;
		}
		reconnect.onJoined();
		reconnectWorldTicks = 0;
		currentDimension = level.dimension();
		CraftBotMod.LOGGER.info("Reconnected to {}, resuming the task", reconnect.serverName());
		resumeInNewWorld(mc, player, level, "Reconnected");
	}

	// ---------------------------------------------------------------- 收尾与工具方法

	private void cancelWork() {
		reconnect.cancel();
		releaseActions();
	}

	/** 取消规划、执行、挖掘、战斗、进食、清理、拾取、传送门等所有动作，但保留任务本身（卡住重扫、断线等待重连时用）。 */
	private void releaseActions() {
		cancelPlan();
		overlayView = OverlayView.EMPTY;
		Minecraft mc = Minecraft.getInstance();
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		combat.reset();
		retreat.end(mc);
		autoEat.end(mc);
		autoDrop.end();
		stateBeforeCombat = null;
		goalKindBeforeCombat = null;
		stateBeforeEat = null;
		goalKindBeforeEat = null;
		manualEatRequested = false;
		manualCleanRequested = false;
		clearPickupState();
		clearPortalTrip();
		deadPlayer = null;
		respawnTicks = 0;
		respawnedTicks = 0;
	}

	private void hardReset(Minecraft mc) {
		reconnect.cancel();
		watchdog.reset();
		internalErrors.clear();
		cancelPlan();
		overlayView = OverlayView.EMPTY;
		if (executor != null) {
			executor.cancel(mc);
			executor = null;
		}
		digger.reset(mc);
		input.stop();
		combat.reset();
		retreat.end(mc);
		autoEat.end(mc);
		autoDrop.end();
		stateBeforeCombat = null;
		goalKindBeforeCombat = null;
		stateBeforeEat = null;
		goalKindBeforeEat = null;
		manualEatRequested = false;
		manualCleanRequested = false;
		clearPickupState();
		dropScanner();
		session = null;
		state = BotState.IDLE;
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		lastSummary = "";
		deathStreak = 0;
		deathStreakStartTick = 0;
		currentDimension = null;
	}

	/** 结束整个任务并向玩家提示原因。 */
	private void finish(Minecraft mc, String message) {
		cancelWork();
		dropScanner();
		session = null;
		state = BotState.IDLE;
		currentTarget = null;
		targets = List.of();
		goalKind = GoalKind.NONE;
		lastSummary = message;
		CraftBotMod.LOGGER.info(message);
		LocalPlayer player = mc.player;
		if (player != null) {
			player.sendOverlayMessage(Component.literal("[CraftBot] " + message));
			player.sendSystemMessage(Component.literal("[CraftBot] " + message));
		}
	}

	/**
	 * 缺少能挖目标矿石的工具：停止任务（聊天栏和 action-bar 说明原因，前缀固定为 "Missing tool"），
	 * 同时弹一条游戏内 Toast 并发布 missing_tool 提醒（Web UI 据此弹 Toast）。不再自动探索。
	 */
	private void finishMissingTool(Minecraft mc, String message) {
		finish(mc, message);
		lastNotice = new BotNotice(++noticeSeq, BotNotice.KIND_MISSING_TOOL, message);
		SystemToast.add(mc.gui.toastManager(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
				Component.literal("CraftBot"), Component.literal(message));
	}

	/** 缺少工具停止时的英文原因；前缀固定为 "Missing tool"，Web UI 据此跳过通用的“任务结束”Toast。 */
	private static String missingToolMessage(Collection<String> groupIds) {
		List<String> names = new ArrayList<>();
		for (String id : OreCatalog.sanitize(groupIds)) {
			names.add(OreCatalog.displayName(id));
		}
		if (names.isEmpty()) {
			return "Missing tool: no suitable tool in the hotbar. Put a suitable tool in hotbar slots 0-8, stopping";
		}
		return "Missing tool: no tool in the hotbar can mine " + String.join(", ", names)
				+ ". Put a suitable tool in hotbar slots 0-8, stopping";
	}

	private void overlay(LocalPlayer player, String message) {
		player.sendOverlayMessage(Component.literal("[CraftBot] " + message));
	}

	private static boolean samePos(OreTarget a, OreTarget b) {
		return a.x() == b.x() && a.y() == b.y() && a.z() == b.z();
	}

	private static long posKey(OreTarget target) {
		return BlockPos.asLong(target.x(), target.y(), target.z());
	}
}
