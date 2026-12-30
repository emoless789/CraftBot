package com.craftbot.host;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.craftbot.CraftBotMod;
import com.craftbot.client.bot.BotState;
import com.craftbot.ore.OreCatalog;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/**
 * 开始/停止挖矿的共享逻辑：游戏内命令和 Web UI 都走这里，保证参数校验和提示文案一致。
 * 引导层，不参与热重载；所有方法都必须在客户端主线程调用。
 */
public final class BotActions {
	private BotActions() {
	}

	/**
	 * 一次操作的结果。
	 *
	 * @param ok              true 表示操作成功（注意“Nothing is running.”也算成功，只是没有可停的任务）
	 * @param message         给聊天栏 / Web UI 看的英文提示
	 * @param info            启动挖矿时的扫描范围信息，其它操作为 null
	 * @param announcedInChat 失败时机器人是否已经把原因发到游戏聊天栏（是的话命令反馈不用再打印一遍）
	 */
	public record ActionResult(boolean ok, String message, StartInfo info, boolean announcedInChat) {
		static ActionResult ok(String message) {
			return new ActionResult(true, message, null, false);
		}

		static ActionResult error(String message) {
			return new ActionResult(false, message, null, false);
		}

		/** 失败且机器人已经把原因写进了游戏聊天栏（例如缺少工具：finish 会 sendSystemMessage）。 */
		static ActionResult announcedError(String message) {
			return new ActionResult(false, message, null, true);
		}

		static ActionResult started(String message, StartInfo info) {
			return new ActionResult(true, message, info, false);
		}
	}

	/**
	 * 开始挖矿。
	 *
	 * @param oreTokens 用户指定的矿石 id（已按空白/逗号拆分好的 token）；null 表示使用配置里的默认目标
	 */
	public static ActionResult startMining(Minecraft mc, List<String> oreTokens) {
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		if (player == null || level == null) {
			return ActionResult.error("Join a world first.");
		}

		Set<String> requested = new LinkedHashSet<>();
		if (oreTokens == null) {
			requested.addAll(CraftBotMod.configManager().config().targets);
		} else {
			List<String> unknown = new ArrayList<>();
			for (String token : oreTokens) {
				if (token == null) {
					continue;
				}
				String trimmed = token.trim();
				if (trimmed.isEmpty()) {
					continue;
				}
				String id = trimmed.toLowerCase(Locale.ROOT);
				if (OreCatalog.byId(id).isPresent()) {
					requested.add(id);
				} else {
					unknown.add(trimmed);
				}
			}
			if (!unknown.isEmpty()) {
				return ActionResult.error("Unknown ore(s): " + String.join(", ", unknown) + "; valid ids: "
						+ String.join(", ", OreCatalog.ids()));
			}
			if (requested.isEmpty()) {
				return ActionResult.error("Specify at least one ore.");
			}
		}

		Set<String> ores = OreCatalog.sanitize(requested);
		if (ores.isEmpty()) {
			return ActionResult.error("No valid target ores in config, check " + CraftBotMod.configManager().path());
		}

		StartInfo info = BotHost.service().startMining(level, player, ores);
		if (info == null) {
			// 机器人拒绝启动（例如快捷栏里没有能挖目标矿石的工具）：原因在 lastSummary 里，且机器人已经发到聊天栏
			return ActionResult.announcedError(BotHost.service().lastSummary());
		}
		String message;
		if (BotHost.service().state() == BotState.PORTAL) {
			// 目标矿石只在另一个维度生成（例如在主世界挖远古残骸/下界石英）：先找传送门过去，到了再扫描
			message = String.format(Locale.ROOT,
					"Started: target %s — it only generates in another dimension, so the bot will find a Nether portal and travel there first (scan range all loaded chunks / any height %d..%d). The bot will pathfind, mine and collect.",
					String.join("/", ores), info.minY(), info.maxY());
		} else {
			message = String.format(Locale.ROOT,
					"Started: target %s, scanning all loaded chunks (%d chunks, any height %d..%d). The bot will pathfind, mine and collect.",
					String.join("/", ores), info.totalColumns(), info.minY(), info.maxY());
		}
		return ActionResult.started(message, info);
	}

	/** 停止当前任务；没有任务在跑时返回成功和提示 "Nothing is running."。手动进食（空闲时）也算在跑，可以停。 */
	public static ActionResult stop() {
		BotService bot = BotHost.service();
		if (!bot.isBusy() && bot.state() == BotState.IDLE) {
			return ActionResult.ok("Nothing is running.");
		}
		String mined = bot.minedCount() > 0 ? " (mined " + bot.minedCount() + " target(s) this run)" : "";
		bot.stop();
		return ActionResult.ok("Stopped" + mined);
	}

	/** 让机器人立即从快捷栏或副手吃东西（Web UI 的 Eat now 按钮）。必须在客户端主线程调用。 */
	public static ActionResult eatNow() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			return ActionResult.error("Join a world first.");
		}
		if (!BotHost.service().requestEat()) {
			return ActionResult.error("Nothing to eat: the hunger bar is full or there is no edible food in the hotbar or offhand.");
		}
		return ActionResult.ok("Eating from the hotbar or offhand.");
	}

	/**
	 * 立即按清理规则把背包里匹配的物品整组扔出去（Web UI 的 Clean now 按钮）：空闲或挖矿中都能用，后台进行不打断挖矿。
	 * 必须在客户端主线程调用。
	 */
	public static ActionResult cleanNow() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) {
			return ActionResult.error("Join a world first.");
		}
		if (!BotHost.service().requestClean()) {
			return ActionResult.error("Nothing to drop: no items in your inventory match the cleanup rule.");
		}
		return ActionResult.ok("Cleaning inventory.");
	}
}
