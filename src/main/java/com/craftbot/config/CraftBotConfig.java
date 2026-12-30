package com.craftbot.config;

import java.util.LinkedHashSet;
import java.util.Set;

import com.craftbot.ore.OreCatalog;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * CraftBot 配置。字段都是公开的简单数据，方便设置界面（M6）直接读写。
 * 读入后总会调用 {@link #normalize()} 把数值夹到合法范围并规整矿石列表。
 */
public final class CraftBotConfig {
	public static final int MIN_SCAN_BUDGET_MS = 1;
	public static final int MAX_SCAN_BUDGET_MS = 20;
	public static final double DEFAULT_DURABILITY_THRESHOLD = 0.10;
	public static final double MAX_DURABILITY_THRESHOLD = 0.9;
	public static final int MIN_EXPLORE_DISTANCE = 64;
	public static final int MAX_EXPLORE_DISTANCE = 10000;
	public static final int MIN_FIGHT_RANGE = 4;
	public static final int MAX_FIGHT_RANGE = 24;
	public static final int DEFAULT_FIGHT_RANGE = 10;
	public static final double DEFAULT_MIN_HEALTH_PERCENT = 0.30;
	public static final double MAX_MIN_HEALTH_PERCENT = 0.9;
	/** 自动复活的死亡循环保护：这个时间窗口（秒）内连续死亡达到 {@link #RESPAWN_LOOP_MAX_DEATHS} 次就以 "Died repeatedly" 停止，避免复活点被岩浆/怪围住时无限复活送死。 */
	public static final int RESPAWN_LOOP_WINDOW_SECONDS = 60;
	public static final int RESPAWN_LOOP_MAX_DEATHS = 5;
	public static final int MIN_EAT_THRESHOLD = 1;
	public static final int MAX_EAT_THRESHOLD = 19;
	public static final int DEFAULT_EAT_THRESHOLD = 14;
	public static final String STRATEGY_SURFACE = "surface";
	public static final String STRATEGY_TUNNEL = "tunnel";
	public static final String DROP_MODE_BLACKLIST = "blacklist";
	public static final String DROP_MODE_WHITELIST = "whitelist";
	/** 受到伤害时：{@link #DAMAGE_ACTION_CONTINUE} 继续任务，{@link #DAMAGE_ACTION_STOP} 立即停止。 */
	public static final String DAMAGE_ACTION_CONTINUE = "continue";
	public static final String DAMAGE_ACTION_STOP = "stop";

	/** 目标矿石分组 id，见 {@link OreCatalog}。 */
	public Set<String> targets = OreCatalog.defaultEnabled();
	/** 工具剩余耐久低于该比例时停下（0~0.9）。{@link #allowToolBreak} 开启时不生效。 */
	public double minDurabilityPercent = DEFAULT_DURABILITY_THRESHOLD;
	/**
	 * 允许工具用到真正损坏为止：开启后不再因耐久低于 {@link #minDurabilityPercent} 停下（有效阈值视为 0）。
	 * 工具坏掉后配合 {@link #toolSwitch} 换备用工具；没有备用工具时仍以 Tool durability / No tool 停下。
	 */
	public boolean allowToolBreak = false;
	/**
	 * 当前能用的工具不够（快捷栏里没有耐久足够、能正确采集的工具，包括工具刚坏掉）时，是否自动从背包里
	 * 挑一把能用的备用工具换进快捷栏继续挖；关闭时和以前一样直接停下。
	 */
	public boolean toolSwitch = true;
	/** 挖完后是否走近拾取掉落物。 */
	public boolean collectDrops = true;
	/** 范围内没有可挖目标时是否自动探索新区域。 */
	public boolean autoExplore = true;
	/** 探索策略：{@link #STRATEGY_SURFACE} 地表行进，{@link #STRATEGY_TUNNEL} 矿道推进。 */
	public String exploreStrategy = STRATEGY_SURFACE;
	/** 自动探索离起点的最大水平距离（格），超过后停下。 */
	public int maxExploreDistance = 512;
	/**
	 * 到达 {@link #maxExploreDistance} 后是否以当前位置重新作为探索起点继续探索（7×24 连续运行用）。
	 * 关闭时和以前一样：到达上限就以 "Reached max exploration distance" 停止。
	 */
	public boolean continueAtExploreLimit = true;
	/** 是否允许搭桥（M4 起生效）。 */
	public boolean allowBridge = true;
	/** 是否允许垫脚上升（M4 起生效）。 */
	public boolean allowPillar = true;
	/** 扫描器每 tick 的时间预算（毫秒）。 */
	public int scanTimeBudgetMs = 3;
	/** 附近有敌对生物或被攻击时是否自动暂停挖矿去反击。 */
	public boolean autoFight = true;
	/** 受到伤害时的处理：{@link #DAMAGE_ACTION_CONTINUE}（默认）继续任务，{@link #DAMAGE_ACTION_STOP} 立即以 Took damage 停止。 */
	public String damageAction = DAMAGE_ACTION_CONTINUE;
	/** 自动战斗的警戒半径（格）：敌对生物进入这个范围且看得见时主动迎战。 */
	public int fightRange = DEFAULT_FIGHT_RANGE;
	/** 生命值低于最大生命的这个比例时停止（0~0.9；有自动战斗时是战斗兜底，没有时是受伤停止线）。 */
	public double minHealthPercent = DEFAULT_MIN_HEALTH_PERCENT;
	/** 死亡（任何死因）后是否自动复活并继续当前任务；{@link #RESPAWN_LOOP_WINDOW_SECONDS} 秒内连续死 {@link #RESPAWN_LOOP_MAX_DEATHS} 次会以 Died repeatedly 停止。 */
	public boolean autoRespawn = true;
	/**
	 * 复活后如果重生点和任务所在维度不同（例如在地狱挖矿时死了、重生在主世界），是否自动寻找下界传送门、
	 * 走进去传送回任务所在维度继续任务（需要 autoRespawn 开着才会复活）。
	 */
	public boolean autoPortal = true;
	/**
	 * 非预期断线（服务器重启、网络抖动、被踢出显示断开界面）后是否自动重新连接原服务器并继续当前任务。
	 * 玩家自己点“断开连接”不会触发；只对普通多人服务器生效（单人存档、局域网、Realm 不会重连）。
	 */
	public boolean autoReconnect = true;
	/** 饥饿（饱食度）掉到 {@link #eatThreshold} 以下时是否自动吃快捷栏里的普通食物。 */
	public boolean autoEat = true;
	/** 自动进食阈值：饱食度（0~20）≤ 该值时自动吃东西（1~19）。 */
	public int eatThreshold = DEFAULT_EAT_THRESHOLD;
	/** 背包满了时是否按清理规则自动扔掉匹配的物品（而不是以 Inventory full 停下）。 */
	public boolean autoDrop = false;
	/** 清理规则：{@link #DROP_MODE_BLACKLIST} 扔掉列表里的物品，{@link #DROP_MODE_WHITELIST} 只保留列表里的物品。 */
	public String dropMode = DROP_MODE_BLACKLIST;
	/** 清理规则列出的物品 id（规整成 {@code minecraft:dirt} 形式，见 {@link DropRules}）；默认是常见杂物列表。 */
	public Set<String> dropItems = DropRules.commonJunk();

	/** 实际生效的工具耐久停止线：允许工具用坏时为 0（用到损坏为止），否则为 {@link #minDurabilityPercent}。 */
	public double effectiveMinDurabilityPercent() {
		return allowToolBreak ? 0.0 : minDurabilityPercent;
	}

	/** 把数值夹到合法范围、规整矿石列表和枚举字符串。原地修改并返回自身。 */
	public CraftBotConfig normalize() {
		Set<String> sanitized = OreCatalog.sanitize(targets);
		targets = sanitized.isEmpty() ? OreCatalog.defaultEnabled() : sanitized;

		if (!Double.isFinite(minDurabilityPercent)) {
			minDurabilityPercent = DEFAULT_DURABILITY_THRESHOLD;
		}
		minDurabilityPercent = clamp(minDurabilityPercent, 0.0, MAX_DURABILITY_THRESHOLD);

		if (!STRATEGY_TUNNEL.equals(exploreStrategy)) {
			exploreStrategy = STRATEGY_SURFACE;
		}
		maxExploreDistance = clamp(maxExploreDistance, MIN_EXPLORE_DISTANCE, MAX_EXPLORE_DISTANCE);
		scanTimeBudgetMs = clamp(scanTimeBudgetMs, MIN_SCAN_BUDGET_MS, MAX_SCAN_BUDGET_MS);
		fightRange = clamp(fightRange, MIN_FIGHT_RANGE, MAX_FIGHT_RANGE);
		if (!Double.isFinite(minHealthPercent)) {
			minHealthPercent = DEFAULT_MIN_HEALTH_PERCENT;
		}
		minHealthPercent = clamp(minHealthPercent, 0.0, MAX_MIN_HEALTH_PERCENT);
		eatThreshold = clamp(eatThreshold, MIN_EAT_THRESHOLD, MAX_EAT_THRESHOLD);
		if (!DROP_MODE_WHITELIST.equals(dropMode)) {
			dropMode = DROP_MODE_BLACKLIST;
		}
		if (!DAMAGE_ACTION_STOP.equals(damageAction)) {
			damageAction = DAMAGE_ACTION_CONTINUE;
		}
		dropItems = DropRules.sanitize(dropItems);
		return this;
	}

	public CraftBotConfig copy() {
		CraftBotConfig copy = new CraftBotConfig();
		copy.targets = new LinkedHashSet<>(targets);
		copy.minDurabilityPercent = minDurabilityPercent;
		copy.allowToolBreak = allowToolBreak;
		copy.toolSwitch = toolSwitch;
		copy.collectDrops = collectDrops;
		copy.autoExplore = autoExplore;
		copy.exploreStrategy = exploreStrategy;
		copy.maxExploreDistance = maxExploreDistance;
		copy.allowBridge = allowBridge;
		copy.allowPillar = allowPillar;
		copy.scanTimeBudgetMs = scanTimeBudgetMs;
		copy.autoFight = autoFight;
		copy.damageAction = damageAction;
		copy.fightRange = fightRange;
		copy.minHealthPercent = minHealthPercent;
		copy.autoRespawn = autoRespawn;
		copy.autoPortal = autoPortal;
		copy.autoReconnect = autoReconnect;
		copy.continueAtExploreLimit = continueAtExploreLimit;
		copy.autoEat = autoEat;
		copy.eatThreshold = eatThreshold;
		copy.autoDrop = autoDrop;
		copy.dropMode = dropMode;
		copy.dropItems = new LinkedHashSet<>(dropItems);
		return copy;
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		JsonArray targetArray = new JsonArray();
		for (String id : targets) {
			targetArray.add(id);
		}
		obj.add("targets", targetArray);
		obj.addProperty("minDurabilityPercent", minDurabilityPercent);
		obj.addProperty("allowToolBreak", allowToolBreak);
		obj.addProperty("toolSwitch", toolSwitch);
		obj.addProperty("collectDrops", collectDrops);
		obj.addProperty("autoExplore", autoExplore);
		obj.addProperty("exploreStrategy", exploreStrategy);
		obj.addProperty("maxExploreDistance", maxExploreDistance);
		obj.addProperty("allowBridge", allowBridge);
		obj.addProperty("allowPillar", allowPillar);
		obj.addProperty("scanTimeBudgetMs", scanTimeBudgetMs);
		obj.addProperty("autoFight", autoFight);
		obj.addProperty("damageAction", damageAction);
		obj.addProperty("fightRange", fightRange);
		obj.addProperty("minHealthPercent", minHealthPercent);
		obj.addProperty("autoRespawn", autoRespawn);
		obj.addProperty("autoPortal", autoPortal);
		obj.addProperty("autoReconnect", autoReconnect);
		obj.addProperty("continueAtExploreLimit", continueAtExploreLimit);
		obj.addProperty("autoEat", autoEat);
		obj.addProperty("eatThreshold", eatThreshold);
		obj.addProperty("autoDrop", autoDrop);
		obj.addProperty("dropMode", dropMode);
		JsonArray dropArray = new JsonArray();
		for (String id : dropItems) {
			dropArray.add(id);
		}
		obj.add("dropItems", dropArray);
		return obj;
	}

	/** 从 JSON 读取配置；缺失或类型不对的字段用默认值，最后统一 normalize。 */
	public static CraftBotConfig fromJson(JsonObject obj) {
		CraftBotConfig cfg = new CraftBotConfig();

		JsonElement targetsElement = obj.get("targets");
		if (targetsElement != null && targetsElement.isJsonArray()) {
			Set<String> parsed = new LinkedHashSet<>();
			for (JsonElement element : targetsElement.getAsJsonArray()) {
				if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
					parsed.add(element.getAsString());
				}
			}
			cfg.targets = parsed;
		}

		cfg.minDurabilityPercent = readDouble(obj, "minDurabilityPercent", cfg.minDurabilityPercent);
		cfg.allowToolBreak = readBoolean(obj, "allowToolBreak", cfg.allowToolBreak);
		cfg.toolSwitch = readBoolean(obj, "toolSwitch", cfg.toolSwitch);
		cfg.collectDrops = readBoolean(obj, "collectDrops", cfg.collectDrops);
		cfg.autoExplore = readBoolean(obj, "autoExplore", cfg.autoExplore);
		cfg.exploreStrategy = readString(obj, "exploreStrategy", cfg.exploreStrategy);
		cfg.maxExploreDistance = readInt(obj, "maxExploreDistance", cfg.maxExploreDistance);
		cfg.allowBridge = readBoolean(obj, "allowBridge", cfg.allowBridge);
		cfg.allowPillar = readBoolean(obj, "allowPillar", cfg.allowPillar);
		cfg.scanTimeBudgetMs = readInt(obj, "scanTimeBudgetMs", cfg.scanTimeBudgetMs);
		cfg.autoFight = readBoolean(obj, "autoFight", cfg.autoFight);
		cfg.damageAction = readString(obj, "damageAction", cfg.damageAction);
		cfg.fightRange = readInt(obj, "fightRange", cfg.fightRange);
		cfg.minHealthPercent = readDouble(obj, "minHealthPercent", cfg.minHealthPercent);
		cfg.autoRespawn = readBoolean(obj, "autoRespawn", cfg.autoRespawn);
		cfg.autoPortal = readBoolean(obj, "autoPortal", cfg.autoPortal);
		cfg.autoReconnect = readBoolean(obj, "autoReconnect", cfg.autoReconnect);
		cfg.continueAtExploreLimit = readBoolean(obj, "continueAtExploreLimit", cfg.continueAtExploreLimit);
		cfg.autoEat = readBoolean(obj, "autoEat", cfg.autoEat);
		cfg.eatThreshold = readInt(obj, "eatThreshold", cfg.eatThreshold);
		cfg.autoDrop = readBoolean(obj, "autoDrop", cfg.autoDrop);
		cfg.dropMode = readString(obj, "dropMode", cfg.dropMode);
		cfg.dropItems = readStringSet(obj, "dropItems", cfg.dropItems);
		return cfg.normalize();
	}

	private static Set<String> readStringSet(JsonObject obj, String key, Set<String> fallback) {
		JsonElement element = obj.get(key);
		if (element == null || !element.isJsonArray()) {
			return fallback;
		}
		Set<String> parsed = new LinkedHashSet<>();
		for (JsonElement item : element.getAsJsonArray()) {
			if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
				parsed.add(item.getAsString());
			}
		}
		return parsed;
	}

	private static int readInt(JsonObject obj, String key, int fallback) {
		JsonElement element = obj.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return fallback;
		}
		try {
			return element.getAsInt();
		} catch (RuntimeException e) {
			return fallback;
		}
	}

	private static double readDouble(JsonObject obj, String key, double fallback) {
		JsonElement element = obj.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return fallback;
		}
		try {
			return element.getAsDouble();
		} catch (RuntimeException e) {
			return fallback;
		}
	}

	private static boolean readBoolean(JsonObject obj, String key, boolean fallback) {
		JsonElement element = obj.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
			return fallback;
		}
		return element.getAsBoolean();
	}

	private static String readString(JsonObject obj, String key, String fallback) {
		JsonElement element = obj.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
			return fallback;
		}
		return element.getAsString();
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
