package com.craftbot.client;

import java.util.List;
import java.util.Locale;

import com.craftbot.CraftBotMod;
import com.craftbot.client.bot.BotInput;
import com.craftbot.client.bot.BotState;
import com.craftbot.client.render.OverlayRenderer;
import com.craftbot.config.CraftBotConfig;
import com.craftbot.host.BotActions;
import com.craftbot.host.BotHost;
import com.craftbot.host.BotService;
import com.craftbot.host.TargetView;
import com.craftbot.host.WebUiServer;
import com.craftbot.ore.OreCatalog;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 客户端入口（引导层，不参与热重载）：注册 tick 回调和客户端命令，全部转发给 {@link BotHost} 当前的机器人模块。
 * 机器人本身的代码可以通过 {@code /craftbot reload} 从最新编译结果重新加载，不需要重启游戏。
 */
public class CraftBotClient implements ClientModInitializer {
	private static final int STATUS_TARGET_PREVIEW = 3;

	/** 停止机器人的快捷键（默认 K，可在原版“控制 → 按键绑定 → CraftBot”里改）。 */
	private static KeyMapping stopKeyMapping;

	@Override
	public void onInitializeClient() {
		CraftBotMod.LOGGER.info("CraftBot {} client entrypoint initialized", CraftBotMod.VERSION);
		BotHost.init();
		OverlayRenderer.register();
		stopKeyMapping = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.craftbot.stop",
				InputConstants.Type.KEYBOARD, InputConstants.KEY_K,
				KeyMapping.Category.register(Identifier.fromNamespaceAndPath("craftbot", "main"))));
		// 本地 Web UI（http://127.0.0.1:17321/）：控制面板在浏览器里，/craftbot config 会打开它
		WebUiServer.start();
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> WebUiServer.stop());

		// 每 tick 在玩家 tick 之前把输入替换成 BotInput 包装器（机器人未驾驶时原样委托给原版输入）
		ClientTickEvents.START_CLIENT_TICK.register(mc -> {
			LocalPlayer player = mc.player;
			if (player != null && !(player.input instanceof BotInput)) {
				player.input = new BotInput(player.input, () -> BotHost.service().inputDriver());
			}
			// 进食这一口结束时赶在原版 handleKeybinds 之前松开机器人按着的使用键（见 BotService#preTick）
			BotService bot = BotHost.service();
			try {
				bot.preTick(mc);
			} catch (RuntimeException | LinkageError | StackOverflowError error) {
				reportInternalError(mc, bot, error);
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			try {
				handleStopKey(mc);
			} catch (RuntimeException error) {
				CraftBotMod.LOGGER.warn("Stop key handling failed", error);
			}
			// 机器人模块的 tick 出错不能让整个游戏崩溃（7×24 运行时一个未预料的异常就会断掉）：兜住后交给模块自己恢复
			BotService bot = BotHost.service();
			try {
				bot.tick(mc);
			} catch (RuntimeException | LinkageError | StackOverflowError error) {
				reportInternalError(mc, bot, error);
			}
			WebUiServer.onClientTick(mc);
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> registerCommands(dispatcher));
	}

	/** 把机器人模块的内部异常交给它自己恢复；恢复本身再出错也只记日志，不向外抛。 */
	private static void reportInternalError(Minecraft mc, BotService bot, Throwable error) {
		try {
			bot.onInternalError(mc, error);
		} catch (RuntimeException | LinkageError | StackOverflowError secondary) {
			CraftBotMod.LOGGER.error("CraftBot could not recover from an internal error; the game keeps running",
					secondary);
		}
	}

	/** 当前机器人模块（全局单例，热重载后指向新实例），供调试和客户端 gametest 使用。 */
	public static BotService botController() {
		return BotHost.service();
	}

	/** 停止快捷键的 KeyMapping（默认 K），供 gametest 模拟按键。 */
	public static KeyMapping stopKeyMapping() {
		return stopKeyMapping;
	}

	/** 按下停止快捷键时停止机器人（与 /craftbot stop、Web UI 的 Stop 走同一套 BotActions.stop）。 */
	private static void handleStopKey(Minecraft mc) {
		if (stopKeyMapping == null) {
			return;
		}
		boolean clicked = false;
		while (stopKeyMapping.consumeClick()) {
			clicked = true;
		}
		if (!clicked) {
			return;
		}
		BotActions.ActionResult result = BotActions.stop();
		LocalPlayer player = mc.player;
		if (player != null) {
			player.sendSystemMessage(Component.literal("[CraftBot] " + result.message()));
		}
	}

	private void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommands.literal("craftbot")
				.executes(ctx -> {
					usage(ctx.getSource());
					return 1;
				})
				.then(ClientCommands.literal("status").executes(ctx -> {
					status(ctx.getSource());
					return 1;
				}))
				.then(ClientCommands.literal("stop").executes(ctx -> {
					stop(ctx.getSource());
					return 1;
				}))
				.then(ClientCommands.literal("config").executes(ctx -> {
					config(ctx.getSource());
					return 1;
				}))
				.then(ClientCommands.literal("reload").executes(ctx -> {
					reload(ctx.getSource());
					return 1;
				}))
				.then(ClientCommands.literal("mine")
						.executes(ctx -> mine(ctx.getSource(), null))
						.then(ClientCommands.argument("ores", StringArgumentType.greedyString())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(OreCatalog.ids(), builder))
								.executes(ctx -> mine(ctx.getSource(), StringArgumentType.getString(ctx, "ores"))))));
	}

	private static void feedback(FabricClientCommandSource source, String message) {
		source.sendFeedback(Component.literal("[CraftBot] " + message));
	}

	private static void error(FabricClientCommandSource source, String message) {
		source.sendError(Component.literal("[CraftBot] " + message));
	}

	private static String onOff(boolean value) {
		return value ? "on" : "off";
	}

	private void usage(FabricClientCommandSource source) {
		feedback(source, "Usage: /craftbot mine [ores...] | stop | status | config | reload");
		feedback(source, "Ore ids: " + String.join(", ", OreCatalog.ids()));
	}

	private int mine(FabricClientCommandSource source, String oreArgs) {
		List<String> tokens = oreArgs == null ? null : List.of(oreArgs.trim().split("[,\\s]+"));
		BotActions.ActionResult result = BotActions.startMining(Minecraft.getInstance(), tokens);
		if (result.ok()) {
			feedback(source, result.message());
			return 1;
		}
		if (!result.announcedInChat()) {
			error(source, result.message());
		}
		return 0;
	}

	private int stop(FabricClientCommandSource source) {
		BotActions.ActionResult result = BotActions.stop();
		feedback(source, result.message());
		return result.ok() ? 1 : 0;
	}

	private void status(FabricClientCommandSource source) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		ClientLevel level = minecraft.level;
		CraftBotConfig config = CraftBotMod.configManager().config();
		BotService bot = BotHost.service();

		feedback(source, "CraftBot v" + CraftBotMod.VERSION + "  state: " + bot.state());
		if (player == null || level == null) {
			feedback(source, "(not in a world)");
			return;
		}

		if (bot.isBusy()) {
			feedback(source, String.format(Locale.ROOT, "Progress: %s%s; mined %d so far", bot.progressLabel(),
					bot.isExploring() ? " (exploring)" : "", bot.minedCount()));
		} else {
			feedback(source, bot.lastSummary().isEmpty() ? "Idle. Use /craftbot mine [ores...] to start." : "Last result: " + bot.lastSummary());
		}

		TargetView current = bot.describeCurrentTarget(player.getX(), player.getY(), player.getZ());
		if (current != null && bot.state() != BotState.IDLE) {
			feedback(source, String.format(Locale.ROOT, "Current target: %s (%d, %d, %d) %.1f blocks away",
					OreCatalog.displayName(current.groupId()), current.x(), current.y(), current.z(), current.distance()));
		}

		List<TargetView> targets = bot.describeTargets(player.getX(), player.getY(), player.getZ());
		int preview = Math.min(STATUS_TARGET_PREVIEW, targets.size());
		for (int i = 0; i < preview; i++) {
			TargetView target = targets.get(i);
			feedback(source, String.format(Locale.ROOT, "  #%d %s (%d, %d, %d) %.1f blocks away", i + 1,
					OreCatalog.displayName(target.groupId()), target.x(), target.y(), target.z(), target.distance()));
		}
		if (targets.size() > preview) {
			feedback(source, "  ..." + targets.size() + " candidate(s) in total");
		}

		feedback(source, String.format(Locale.ROOT,
				"Config: targets %s; scan range all loaded chunks / any height; durability limit %.0f%%; collect drops %s; auto explore %s (%s, max %d); bridge %s; pillar %s; scan budget %dms; auto fight %s (range %d, on damage %s, min health %.0f%%); auto respawn %s (stop after %d deaths / %ds); auto portal %s; auto eat %s (hunger <= %d); auto clean %s (%s, %d item(s))",
				String.join("/", config.targets), config.minDurabilityPercent * 100.0, onOff(config.collectDrops),
				onOff(config.autoExplore), CraftBotConfig.STRATEGY_TUNNEL.equals(config.exploreStrategy) ? "tunnel" : "surface",
				config.maxExploreDistance, onOff(config.allowBridge), onOff(config.allowPillar), config.scanTimeBudgetMs,
				onOff(config.autoFight), config.fightRange,
				CraftBotConfig.DAMAGE_ACTION_STOP.equals(config.damageAction) ? "stop" : "continue",
				config.minHealthPercent * 100.0, onOff(config.autoRespawn),
				CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS, CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS, onOff(config.autoPortal),
				onOff(config.autoEat),
				config.eatThreshold, onOff(config.autoDrop),
				CraftBotConfig.DROP_MODE_WHITELIST.equals(config.dropMode) ? "whitelist" : "blacklist",
				config.dropItems.size()));
	}

	private void config(FabricClientCommandSource source) {
		String url = WebUiServer.url();
		if (url == null) {
			error(source, "Web UI server is not running (see the game log for details).");
			return;
		}
		feedback(source, "Web UI: " + url + " (opening in your browser)");
		WebUiServer.openInBrowser();
	}

	private int reload(FabricClientCommandSource source) {
		try {
			String locations = BotHost.reload();
			feedback(source, "Reloaded bot classes from: " + locations);
			feedback(source, "Next /craftbot mine uses the new code.");
			return 1;
		} catch (Throwable t) {
			CraftBotMod.LOGGER.error("CraftBot hot reload failed", t);
			error(source, "Reload failed: " + t);
			return 0;
		}
	}
}
