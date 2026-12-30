package com.craftbot.host;

import java.util.List;
import java.util.Set;

import com.craftbot.client.bot.BotState;
import com.craftbot.client.bot.InputDriver;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/**
 * 可热重载的机器人模块（{@code com.craftbot.client.bot.BotController} 等）对外的稳定接口。
 * 这个接口和 {@link BotHost} 属于不会重载的引导层：命令、tick 回调只通过它调用机器人，
 * 因此执行 {@code /craftbot reload} 换掉整套机器人类之后，命令和事件回调照常工作。
 */
public interface BotService {
	/**
	 * 开始“扫描 → 寻路 → 挖掘 → 拾取 → 探索”循环，返回本次扫描范围信息。
	 * 快捷栏里没有任何能挖目标矿石的工具等无法启动的情况会返回 null，原因写在 {@link #lastSummary()} 里
	 * （并已作为 missing_tool 提醒发布给 Web UI）。
	 */
	StartInfo startMining(ClientLevel level, LocalPlayer player, Set<String> ores);

	/** 手动停止（/craftbot stop）。 */
	void stop();

	/**
	 * 请求机器人立即从快捷栏或副手吃东西（Web UI 的 Eat now 按钮）：空闲时直接吃，挖矿途中暂停当前动作吃完再恢复。
	 * 返回 false 表示现在没东西可吃（饱食度已满或快捷栏和副手里都没有能吃的食物）。必须在客户端主线程调用。
	 */
	boolean requestEat();

	/**
	 * 请求立即按清理规则把背包里匹配的物品整组扔出去（Web UI 的 Clean now 按钮）：空闲或挖矿中都能用，
	 * 后台进行、不打断当前流程。返回 false 表示现在不能清理（不在世界里、开着其他容器界面，或背包里没有匹配的物品）。
	 * 必须在客户端主线程调用。
	 */
	boolean requestClean();

	/** 是否正在清理背包（手动或自动）。 */
	boolean isCleaning();

	/** 本次（或最近一次）清理已经扔掉的组数。 */
	int cleanedStacks();

	/** 本次（或最近一次）清理已经扔掉的物品总数。 */
	int cleanedItems();

	/** 客户端每 tick 调用。 */
	void tick(Minecraft mc);

	/**
	 * 机器人模块在 tick 里抛出了异常：客户端已经兜住（游戏不会因此崩溃），这里让模块自己恢复状态
	 * （取消当前动作、重新扫描继续任务；反复出错才停止任务）。默认实现什么都不做。
	 */
	default void onInternalError(Minecraft mc, Throwable error) {
	}

	/**
	 * 每个客户端 tick 最开头（原版的按键处理 handleKeybinds 之前）调用：机器人自己按着的使用键（吃东西时）如果这一口已经结束，
	 * 要赶在原版启动下一次使用之前松开并取消，否则原版会接着开始下一口，吃副手食物时还会先动主手拿着的物品。
	 */
	default void preTick(Minecraft mc) {
	}

	/** 模块被热重载替换前调用：停止机器人、取消规划并关闭规划线程。 */
	void dispose();

	InputDriver inputDriver();

	boolean isBusy();

	boolean isExploring();

	BotState state();

	/** 给 /craftbot status 用的一行进度描述。 */
	String progressLabel();

	/** 扫描阶段的实时进度（给 Web UI 的进度条用）；不在扫描阶段时返回 null。 */
	ScanProgress scanProgress();

	/** 路线执行阶段的实时进度（给 Web UI 的移动进度条用）；不在 EXECUTING 或还没有路线时返回 null。 */
	default TravelProgress travelProgress() {
		return null;
	}

	String lastSummary();

	/** 最近一次发布给 Web UI 的提醒（例如缺少工具）；还没有发布过时返回 null。 */
	default BotNotice lastNotice() {
		return null;
	}

	int minedCount();

	/** 当前目标（给 /craftbot status 用），没有则返回 null。 */
	TargetView describeCurrentTarget(double px, double py, double pz);

	/** 候选目标（按距离由近到远），给 /craftbot status 用。 */
	List<TargetView> describeTargets(double px, double py, double pz);

	/**
	 * 最近的 limit 个候选目标（按距离排序）。候选可能上万（矿石全选 + 扫描全部已加载区块），
	 * Web UI 每次快照只展示前几个，用这个重载避免每次把所有候选都建一遍对象。默认实现退化为取全量列表前 limit 个。
	 */
	default List<TargetView> describeTargets(double px, double py, double pz, int limit) {
		List<TargetView> all = describeTargets(px, py, pz);
		int count = Math.max(0, Math.min(limit, all.size()));
		return all.subList(0, count);
	}

	/** 候选目标总数。默认实现退化为全量列表的大小（机器人模块可覆盖成 O(1)）。 */
	default int targetCount() {
		return describeTargets(0, 0, 0).size();
	}

	/** 当前路线与目标高亮的渲染快照（可为空快照，不为 null），供客户端渲染层每帧读取。 */
	OverlayView overlayView();

	/** 本次运行的目标矿石 id（空闲时为上一次运行的目标或空集合）。 */
	Set<String> activeOres();
}
