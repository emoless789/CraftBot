package com.craftbot.gametest;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URLConnection;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

import com.craftbot.CraftBotMod;
import com.craftbot.client.CraftBotClient;
import com.craftbot.client.bot.BotState;
import com.craftbot.client.bot.InputDriver;
import com.craftbot.client.bot.PathExecutor;
import com.craftbot.config.CraftBotConfig;
import com.craftbot.host.BotNotice;
import com.craftbot.host.BotService;
import com.craftbot.host.OverlayView;
import com.craftbot.host.WebUiServer;
import com.craftbot.ore.OreCatalog;
import com.craftbot.path.BlockCoord;
import com.craftbot.path.MoveType;
import com.craftbot.path.PathAction;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

/**
 * 客户端游戏内测试：每个场景开一个单人存档、搭测试平台、用真实的 /craftbot 命令驱动机器人并断言结果。
 * 用 {@code gradlew runClientGameTest} 运行。
 */
@SuppressWarnings("UnstableApiUsage")
public class CraftBotClientGameTest implements FabricClientGameTest {
	private static final int WORLD_LOAD_TIMEOUT_TICKS = 6000;

	@Override
	public void runTest(ClientGameTestContext context) {
		runAllScenarios(context);
	}

	private void runAllScenarios(ClientGameTestContext context) {
		// 本地快速验证单个场景：CRAFTBOT_GAMETEST_ONLY=webUi 只跑对应场景
		String only = System.getenv("CRAFTBOT_GAMETEST_ONLY");
		if (only != null && !only.isBlank()) {
			log("CRAFTBOT_GAMETEST_ONLY=" + only + "，只运行该场景");
			switch (only.trim()) {
				case "webUi" -> scenarioWebUi(context);
				case "autoEat" -> scenarioAutoEat(context);
				case "autoEatOffhand" -> scenarioAutoEatOffhand(context);
				case "autoRespawn" -> scenarioAutoRespawn(context);
				case "portal" -> scenarioPortalReturn(context);
				case "portalRecessed" -> scenarioPortalRecessed(context);
				case "autoDrop" -> scenarioAutoDrop(context);
				case "overlay" -> scenarioOverlayHighlights(context);
				case "neverMineThrough" -> scenarioNeverMinesThroughBlocks(context);
				case "routeXray" -> scenarioOverlayRouteXray(context);
				case "manualInput" -> scenarioManualInputStop(context);
				case "stopOnDamage" -> scenarioStopOnDamage(context);
				case "explore" -> scenarioAutoExplore(context);
				case "exploreContinues" -> scenarioExploreContinuesPastLimit(context);
				default -> throw new IllegalArgumentException("未知场景: " + only);
			}
			return;
		}
		scenarioOverlayHighlights(context);
		scenarioOverlayRouteXray(context);
		scenarioMiningSwingsHand(context);
		scenarioDiagonalOrePickup(context);
		scenarioWalkMineAndPickup(context);
		scenarioStepUpAndDrop(context);
		scenarioStepUpFromWall(context);
		scenarioHopStallDetected(context);
		scenarioAirbornePlanWaitsForLanding(context);
		scenarioTwoHighTunnel(context, true);
		scenarioTwoHighTunnel(context, false);
		scenarioTwoHighLedge(context, true);
		scenarioTwoHighLedge(context, false);
		scenarioDigThroughWall(context);
		scenarioNeverMinesThroughBlocks(context);
		scenarioDigDown(context);
		scenarioPillarUp(context);
		scenarioBridge(context);
		scenarioSwimAcrossWater(context);
		scenarioSwimAvoidsCoveredWater(context);
		scenarioReplansWhenFloorRemoved(context);
		scenarioVariedTerrain(context);
		scenarioSprintOnStraightRun(context);
		scenarioLedgeDropNoOvershoot(context);
		scenarioFarOre(context);
		scenarioDangerReroute(context);
		scenarioMagmaBlockCover(context);
		scenarioLavaBridge(context);
		scenarioAutoFightAndResume(context);
		scenarioFightsBackWhenAttacked(context);
		scenarioDamageThreshold(context);
		scenarioStopOnDamage(context);
		scenarioCreeperHitAndRun(context);
		scenarioAutoEat(context);
		scenarioAutoEatOffhand(context);
		scenarioAutoRespawn(context);
		scenarioPortalReturn(context);
		scenarioAutoDrop(context);
		scenarioLowHealthEatsAndResumes(context);
		scenarioLowHealthRetreatsThenStops(context);
		scenarioWidenedSearchAfterDamage(context);
		scenarioAutoExplore(context);
		scenarioExploreContinuesPastLimit(context);
		scenarioManualInputStop(context);
		scenarioWebUi(context);
		scenarioContinuesWithScreensOpen(context);
		scenarioHotReload(context);
		scenarioNormalWorldExplore(context, "26012701", 112);
		scenarioNormalWorldExplore(context, "26012702", 64);
	}

	// ------------------------------------------------------------------ 场景

	/**
	 * 挖矿叠加层：执行中提供剩余路线（终点在目标旁）并高亮目标方块，挖完/停止后清空；
	 * 目标被石头四面埋住时高亮仍须以“透视”方式渲染出来（截图像素检查 + 留档）；同时截图供人工核对渲染效果。
	 */
	private void scenarioOverlayHighlights(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			// 另外两块更远的钻石矿：验证叠加层会把所有候选目标都标出来（而不只是当前目标），且当前目标仍是最近的那块
			BlockPos orePosFarA = pp.offset(16, 0, 6);
			BlockPos orePosFarB = pp.offset(20, 0, -5);
			setBlock(sp, orePosFarA, "minecraft:diamond_ore");
			setBlock(sp, orePosFarB, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(orePosFarA).is(Blocks.DIAMOND_ORE)
					&& mc.level.getBlockState(orePosFarB).is(Blocks.DIAMOND_ORE), 200);
			// 用石头把矿的 3×3×3 邻域填满（只留矿本身）：玩家站在出生点完全看不到矿，只能靠透视高亮看到它
			for (int dx = -1; dx <= 1; dx++) {
				for (int dy = -1; dy <= 1; dy++) {
					for (int dz = -1; dz <= 1; dz++) {
						if (dx != 0 || dy != 0 || dz != 0) {
							setBlock(sp, orePos.offset(dx, dy, dz), "minecraft:stone");
						}
					}
				}
			}
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			OverlayView idle = context.computeOnClient(mc -> bot.overlayView());
			assertTrue(idle.route().isEmpty() && idle.target() == null && idle.targets().isEmpty(),
					"空闲时叠加层应为空: " + idle);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(3);
			OverlayView executing = context.computeOnClient(mc -> bot.overlayView());
			log("overlay executing: route=" + executing.route().size() + " target=" + executing.target()
					+ " targets=" + executing.targets().size());
			assertTrue(!executing.route().isEmpty(), "执行中应提供剩余路线");
			assertTrue(sameBlock(executing.target(), orePos), "执行中应高亮当前目标方块: " + executing.target());
			assertTrue(executing.targets().size() == 3, "所有候选目标都应进入高亮列表: " + executing.targets());
			assertTrue(executing.targets().stream().anyMatch(t -> sameBlock(t, orePos))
					&& executing.targets().stream().anyMatch(t -> sameBlock(t, orePosFarA))
					&& executing.targets().stream().anyMatch(t -> sameBlock(t, orePosFarB)),
					"三块钻石矿都应被高亮: " + executing.targets());
			OverlayView.Waypoint last = executing.route().get(executing.route().size() - 1);
			// 矿被 3×3×3 石壳包住时，路线可能停在矿旁边同一层、也可能爬到矿斜上方（站到石壳顶/侧面再往下挖），
			// 总之终点落脚格必须紧挨着目标（切比雪夫距离 ≤ 1）
			int endDx = Math.abs((int) Math.floor(last.x()) - orePos.getX());
			int endDy = Math.abs((int) Math.floor(last.y()) - orePos.getY());
			int endDz = Math.abs((int) Math.floor(last.z()) - orePos.getZ());
			assertTrue(Math.max(endDx, Math.max(endDy, endDz)) <= 1 && endDx + endDy + endDz >= 1,
					"路线终点应紧挨目标方块: " + last + " ore=" + orePos);
			// 此时包围矿的石头还都在（还没走到矿旁边挖进去），矿本体被完全遮住
			boolean enclosed = context.computeOnClient(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE)
					&& mc.level.getBlockState(orePos.above()).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos.west()).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos.east()).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos.north()).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos.south()).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos.below()).is(Blocks.STONE));
			assertTrue(enclosed, "截图时目标矿应仍被石头完全包围");
			Path routeShot = context.takeScreenshot("craftbot-overlay-route");
			int highlightPixels = countTargetHighlightPixels(routeShot);
			log("overlay through-wall highlight pixels: " + highlightPixels + " (" + routeShot + ")");
			assertTrue(highlightPixels >= 150,
					"被石头完全包住的目标矿也应渲染出透视高亮（屏幕中央应有亮绿像素），实际 " + highlightPixels);

			context.waitFor(mc -> bot.state() == BotState.MINING, 1200);
			// 等两 tick 让 BlockDigger 把视角对准矿石（刚进 MINING 的那一帧视角还是水平朝前，矿石在视野外）
			context.waitTicks(2);
			OverlayView mining = context.computeOnClient(mc -> bot.overlayView());
			log("overlay mining: route=" + mining.route().size() + " target=" + mining.target());
			assertTrue(mining.route().isEmpty(), "到达目标开始挖掘后剩余路线应为空");
			assertTrue(sameBlock(mining.target(), orePos), "挖掘中应继续高亮目标方块: " + mining.target());
			context.takeScreenshot("craftbot-overlay-mining");

			waitUntilIdle(context, bot, 3000);
			OverlayView finished = context.computeOnClient(mc -> bot.overlayView());
			assertTrue(finished.route().isEmpty() && finished.target() == null && finished.targets().isEmpty(),
					"任务结束后叠加层应清空: " + finished);
			assertTrue(isAir(context, orePos), "目标方块应已被挖掉");
		}
	}

	/**
	 * 路线透视：矿在 5 格厚的石头墙后面，路线只能挖穿墙；执行刚开始时墙还完好，
	 * 路线穿过墙体的那一段被实心石头挡住，也必须以置顶透视方式画在墙面上（截图像素检查 + 留档）。
	 * 实测截图里机器人朝向略偏左，墙面占屏幕中右部，被墙挡住的路线段横穿中心右侧的墙面（中心向右约 3%~28% 屏宽、向下约 6%~15% 屏高）。
	 */
	private void scenarioOverlayRouteXray(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 20, 8);
			// 5 格厚的石头墙（高 7 格、横跨整条平台的 z 范围），矿在墙后 5 格
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 6, pp.getY(), pp.getZ() - 8, pp.getX() + 10, pp.getY() + 6, pp.getZ() + 8));
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(2);
			OverlayView executing = context.computeOnClient(mc -> bot.overlayView());
			log("routeXray executing: route=" + executing.route().size() + " target=" + executing.target());
			long wallPoints = executing.route().stream()
					.filter(p -> (int) Math.floor(p.x()) >= pp.getX() + 6 && (int) Math.floor(p.x()) <= pp.getX() + 10)
					.count();
			assertTrue(wallPoints >= 5, "路线应挖穿 5 格厚的墙（墙内有落脚点）: " + executing.route());
			// 截图时墙应仍完好（机器人还没走到/挖到墙）
			boolean wallIntact = context.computeOnClient(mc -> mc.level
					.getBlockState(new BlockPos(pp.getX() + 6, pp.getY(), pp.getZ())).is(Blocks.STONE)
					&& mc.level.getBlockState(new BlockPos(pp.getX() + 8, pp.getY(), pp.getZ())).is(Blocks.STONE)
					&& mc.level.getBlockState(new BlockPos(pp.getX() + 10, pp.getY(), pp.getZ())).is(Blocks.STONE));
			assertTrue(wallIntact, "截图时墙应仍完好（路线完全被石头挡住）");
			Path shot = context.takeScreenshot("craftbot-overlay-route-xray");
			// 取样区：屏幕中心右侧的墙面（x ∈ 屏宽 3%~28% of 中心向右，y ∈ 屏高 6%~15% of 中心向下）。
			// 这一段墙面是实心石头（墙前脸≈5.3 格远），路线挖穿墙的线段从墙面后方穿过；
			// 目标方块高亮在更靠右的位置（约 37% 屏宽处），不在取样区内。
			int routePixels = countGreenPixels(shot, 0.03, 0.28, 0.06, 0.15);
			log("route xray pixels on wall: " + routePixels + " (" + shot + ")");
			assertTrue(routePixels >= 40,
					"被墙挡住的路线段也应以透视方式画在墙面上（墙面取样区内应有亮绿像素），实际 " + routePixels);
		}
	}

	/**
	 * 统计截图里以屏幕中心为原点的矩形范围内的亮绿像素数。
	 * x0/x1 是相对屏幕宽度的中心偏移（1.0 = 一个屏宽），y0/y1 是相对屏幕高度的中心偏移（1.0 = 一个屏高）。
	 */
	private static int countGreenPixels(Path screenshot, double x0Frac, double x1Frac, double y0Frac, double y1Frac) {
		NativeImage image;
		try {
			image = NativeImage.read(Files.readAllBytes(screenshot));
		} catch (java.io.IOException e) {
			throw new AssertionError("无法读取截图: " + screenshot, e);
		}
		try {
			int w = image.getWidth();
			int h = image.getHeight();
			int cx = w / 2;
			int cy = h / 2;
			int x0 = Math.max(0, cx + (int) (w * x0Frac));
			int x1 = Math.min(w - 1, cx + (int) (w * x1Frac));
			int y0 = Math.max(0, cy + (int) (h * y0Frac));
			int y1 = Math.min(h - 1, cy + (int) (h * y1Frac));
			int count = 0;
			for (int y = y0; y <= y1; y++) {
				for (int x = x0; x <= x1; x++) {
					int argb = image.getPixel(x, y);
					int r = (argb >> 16) & 0xFF;
					int g = (argb >> 8) & 0xFF;
					int b = argb & 0xFF;
					if (g - r >= 30 && g - b >= 18 && g >= 90) {
						count++;
					}
				}
			}
			return count;
		} finally {
			image.close();
		}
	}

	/**
	 * 统计“路线截图”里目标高亮立方体所在区域的亮绿像素数。
	 * <p>
	 * 截图时机器人正朝正东走（yaw=-90、pitch=0、面向远处 16 格外的目标），目标高亮（半透明绿色填充 + 线框）
	 * 投影在屏幕水平正中、视线中心略偏下（约 3%~7% 屏高）；贴地的路线线条在更靠下的位置（≥8% 屏高），不在取样区内。
	 * 背景是被石头包住的矿（灰色石头，G≈R≈B），叠加 20% 透明度的绿色填充后 G 比 R 高约 40~80，线框更高，所以用色差判定。
	 */
	private static int countTargetHighlightPixels(Path screenshot) {
		NativeImage image;
		try {
			image = NativeImage.read(Files.readAllBytes(screenshot));
		} catch (java.io.IOException e) {
			throw new AssertionError("无法读取截图: " + screenshot, e);
		}
		try {
			int w = image.getWidth();
			int h = image.getHeight();
			int cx = w / 2;
			int y0 = h / 2 + (int) (h * 0.02);
			int y1 = h / 2 + (int) (h * 0.07);
			int x0 = cx - w / 16;
			int x1 = cx + w / 16;
			int count = 0;
			for (int y = y0; y <= y1; y++) {
				for (int x = x0; x <= x1; x++) {
					int argb = image.getPixel(x, y);
					int r = (argb >> 16) & 0xFF;
					int g = (argb >> 8) & 0xFF;
					int b = argb & 0xFF;
					if (g - r >= 30 && g - b >= 18 && g >= 90) {
						count++;
					}
				}
			}
			return count;
		} finally {
			image.close();
		}
	}

	/** 挖矿时的手部动画：机器人挖目标矿期间主手必须像原版按住左键一样持续挥动（第一人称手/工具不再僵住）。 */
	private void scenarioMiningSwingsHand(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.MINING, 600);
			boolean sawMainHandSwing = false;
			float maxProgress = 0f;
			for (int i = 0; i < 10; i++) {
				Boolean mainHand = context.computeOnClient(mc -> {
					var swing = mc.player.getCurrentSwing();
					return swing != null && swing.hand() == net.minecraft.world.InteractionHand.MAIN_HAND;
				});
				float progress = context.computeOnClient(mc -> mc.player.getSwingAnimation(1f));
				sawMainHandSwing |= Boolean.TRUE.equals(mainHand);
				maxProgress = Math.max(maxProgress, progress);
				context.waitTick();
			}
			log("mining swing: sawMainHandSwing=" + sawMainHandSwing + " maxProgress=" + maxProgress);
			assertTrue(sawMainHandSwing, "挖矿时主手应处于挥动状态");
			assertTrue(maxProgress > 0f, "挖矿时挥手动画进度应在推进，实际 " + maxProgress);

			waitUntilIdle(context, bot, 3000);
			assertTrue(isAir(context, orePos), "目标方块应已被挖掉");
		}
	}

	/**
	 * 斜下方挖矿后的拾取：机器人站在墙根 1 格高的石墩上（脚在 y），矿石嵌在正前方墙体脚下一层（y-1，带顶的矿洞），
	 * 头顶、左右的墙块都在——属于“斜对角/斜下方挖矿，掉落物落在比脚低一层的坑里”的情况。
	 * 原地吸不到，直接朝掉落物走会被墙挡住原地乱跳；必须从石墩上侧向跳下去、站到矿洞口旁边把钻石吸起来。
	 */
	private void scenarioDiagonalOrePickup(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = true;

			BlockPos pp = playerPos(context);
			int x = pp.getX();
			int y = pp.getY();
			int z = pp.getZ();
			// 地面顶面 y-1（石块占 y-2 层）；清理上方空间
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(x - 6, y - 1, z - 6, x + 6, y + 5, z + 6));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(x - 6, y - 2, z - 6, x + 6, y - 2, z + 6));
			// 石墩：机器人站上去（脚在 y）
			serverCommand(sp, "setblock %d %d %d minecraft:stone".formatted(x, y - 1, z));
			// 正前方 z+1 砌一堵墙，墙脚 y-1 层嵌一块钻石矿（矿格正上方和左右都是墙，像一个带顶的矿洞）
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(x - 6, y - 1, z + 1, x + 6, y + 4, z + 1));
			BlockPos orePos = new BlockPos(x, y - 1, z + 1);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			serverCommand(sp, "tp @a %.1f %d %.1f".formatted(x + 0.5, y, z + 0.5));
			context.waitFor(mc -> mc.player.blockPosition().equals(pp), 200);
			context.waitTicks(10);
			context.waitFor(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("diagonalPickup summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应挖到 1 个目标: " + summary);
			assertTrue(isAir(context, orePos), "钻石矿应已被挖掉");
			assertTrue(context.computeOnClient(mc -> countItem(mc, Items.DIAMOND)) >= 1,
					"斜下方挖掉的矿应走到矿洞旁边把掉落物捡起来");
		}
	}

	private static boolean sameBlock(com.craftbot.host.TargetView target, BlockPos pos) {
		return target != null && target.x() == pos.getX() && target.y() == pos.getY() && target.z() == pos.getZ();
	}

	/** M3：平地走 6 格 → 挖钻石矿 → 拾取掉落；随后验证命令、过滤与 status。 */
	private void scenarioWalkMineAndPickup(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = true;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 12, 20, 8);
			BlockPos diamondPos = pp.offset(6, 0, 0);
			setBlock(sp, diamondPos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("walkMine summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应挖到 1 个目标: " + summary);
			assertTrue(isAir(context, diamondPos), "钻石矿应已被挖掉");
			assertTrue(context.computeOnClient(mc -> countItem(mc, Items.DIAMOND)) >= 1, "应已拾取到钻石掉落物");

			// 只挖煤炭：范围内没有煤矿 → 直接停止
			runCommand(context, "craftbot mine coal");
			waitUntilIdle(context, bot, 2000);
			String coalSummary = context.computeOnClient(mc -> bot.lastSummary());
			assertTrue(coalSummary.contains("no mineable target ore"), "只挖煤矿时应报告没有可挖目标: " + coalSummary);

			runCommand(context, "craftbot status");
			context.waitTicks(3);
			assertTrue(chatContains(context, "Last result"), "status 应显示上次结果");
			assertTrue(chatContains(context, "Config: targets"), "status 应显示配置摘要");
			runCommand(context, "craftbot mine bogus");
			context.waitTicks(3);
			assertTrue(chatContains(context, "Unknown ore"), "未知矿石应给出错误提示");
			assertTrue(context.computeOnClient(mc -> !bot.isBusy()), "错误参数不应启动任务");
			runCommand(context, "craftbot stop");
			context.waitTicks(3);
			assertTrue(chatContains(context, "Nothing is running"), "空闲时 stop 应提示没有在运行");
		}
	}

	/** M3：需要跳上一格台阶、再跳下一格才能挖到的矿。 */
	private void scenarioStepUpAndDrop(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 12, 20, 8);
			// 在 x∈[pp.x+2, pp.x+4] 横跨整条 z 方向垫高一层，必须翻过去
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 2, pp.getY(), pp.getZ() - 8, pp.getX() + 4, pp.getY(), pp.getZ() + 8));
			BlockPos orePos = pp.offset(8, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("stepUpDrop summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应翻过台阶挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/**
	 * 贴着 1 格高台阶的侧壁、从静止起跳上台阶：必须整个跳跃过程都保持前进输入（靠空中加速跨上台阶），
	 * 不能在原地干跳落回原格。台阶上方悬着矿，站上台阶才能挖到。
	 */
	private void scenarioStepUpFromWall(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 10, 6);
			setBlock(sp, pp.offset(1, 0, 0), "minecraft:stone"); // 1 格高的台阶
			BlockPos orePos = pp.offset(1, 2, 0); // 矿石悬在台阶正上方 2 格
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(pp.offset(1, 0, 0)).is(Blocks.STONE)
					&& mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);
			// 贴到台阶侧壁（间距 0.01 格）站定，不带任何助跑速度
			serverCommand(sp, "tp @a %.2f %d %.2f".formatted(pp.getX() + 0.69, pp.getY(), pp.getZ() + 0.5));
			context.waitTicks(10);
			assertTrue(playerPos(context).equals(pp), "玩家应贴着台阶站在 pp 格: " + playerPos(context));

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("stepUpFromWall summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应贴墙起跳上台阶并挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/**
	 * 两格高的墙配一个“跳上去”的台阶动作（比寻路实际会生成的更难）：一次跳不上去，机器人会对着墙反复起跳。
	 * 原地起跳让 blockPosition 在脚格和头格之间上下变化——卡死检测不能因此被清零；
	 * 原来会一直跳到 400 tick 动作超时（20 秒），现在应在几十 tick 内报 movement stuck。
	 */
	private void scenarioHopStallDetected(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			resetConfig();
			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 6, 6);
			// 两格高的墙：pp 右侧脚位、头位都是石头，墙顶（+2）是空气
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 1, pp.getY(), pp.getZ(), pp.getX() + 1, pp.getY() + 1, pp.getZ()));
			context.waitFor(mc -> mc.level.getBlockState(pp.offset(1, 0, 0)).is(Blocks.STONE)
					&& mc.level.getBlockState(pp.offset(1, 1, 0)).is(Blocks.STONE), 200);
			context.waitTicks(10);
			assertTrue(playerPos(context).equals(pp), "玩家应站在 pp: " + playerPos(context));

			InputDriver input = bot.inputDriver();
			PathAction step = new PathAction(MoveType.STEP_UP, new BlockCoord(pp.getX(), pp.getY(), pp.getZ()),
					new BlockCoord(pp.getX() + 1, pp.getY() + 2, pp.getZ()), List.of(), null, null);
			PathExecutor executor = new PathExecutor(input, List.of(step), 0.10);
			int ticks = 0;
			int airTicks = 0;
			while (executor.status() == PathExecutor.Status.RUNNING && ticks < 500) {
				context.runOnClient(mc -> executor.tick(mc, mc.player, mc.level));
				context.waitTicks(1);
				ticks++;
				if (context.computeOnClient(mc -> !mc.player.onGround())) {
					airTicks++;
				}
			}
			log("hopStall ticks=" + ticks + " status=" + executor.status() + " reason=" + executor.failReason()
					+ " airTicks=" + airTicks + " end=" + playerPos(context));
			input.stop();
			context.waitTicks(15);
			assertTrue(executor.status() == PathExecutor.Status.FAILED, "爬不上去的台阶应判定失败");
			assertTrue("movement stuck".equals(executor.failReason()), "应报 movement stuck 而不是动作超时: " + executor.failReason());
			assertTrue(ticks <= 80, "应在几十 tick 内判定卡住，实际 " + ticks);
			assertTrue(airTicks > 0, "期间应确实起跳过（验证卡死检测在起跳造成的上下抖动下仍然生效）");
			assertTrue(context.computeOnClient(mc -> mc.player.onGround()), "停下后应落地");
			assertTrue(playerPos(context).equals(pp), "应留在原地，没有爬上墙: " + playerPos(context));
		}
	}

	/**
	 * 规划时玩家正跳在半空（blockPosition 比真正站立的格子高 1 格）：执行器要先等落地再按实时站位校验，
	 * 不能把半空当站位直接执行（那样会对着台阶/墙壁一直跳）。落地后站位对不上 → 按路径失效报错。
	 */
	private void scenarioAirbornePlanWaitsForLanding(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			resetConfig();
			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 6, 6);
			context.waitTicks(10);
			InputDriver input = bot.inputDriver();

			context.runOnClient(mc -> mc.player.setDeltaMovement(0.0, 0.42, 0.0));
			context.waitTicks(3);
			BlockPos air = playerPos(context);
			assertTrue(!context.computeOnClient(mc -> mc.player.onGround()), "玩家应在空中");
			assertTrue(air.getX() == pp.getX() && air.getY() == pp.getY() + 1 && air.getZ() == pp.getZ(),
					"半空 blockPosition 应比站立格高 1: " + air);

			PathAction walk = new PathAction(MoveType.WALK, new BlockCoord(air.getX(), air.getY(), air.getZ()),
					new BlockCoord(air.getX() + 1, air.getY(), air.getZ()), List.of(), null, null);
			PathExecutor executor = new PathExecutor(input, List.of(walk), 0.10);
			int airTicks = 0;
			boolean failedWhileAirborne = false;
			for (int i = 0; i < 60 && executor.status() == PathExecutor.Status.RUNNING; i++) {
				context.runOnClient(mc -> executor.tick(mc, mc.player, mc.level));
				boolean inAir = context.computeOnClient(mc -> !mc.player.onGround());
				if (inAir) {
					airTicks++;
				}
				if (inAir && executor.status() != PathExecutor.Status.RUNNING) {
					failedWhileAirborne = true;
				}
				context.waitTicks(1);
			}
			log("airbornePlan status=" + executor.status() + " reason=" + executor.failReason() + " airTicks=" + airTicks
					+ " end=" + playerPos(context));
			input.stop();
			assertTrue(!failedWhileAirborne, "还在空中时不应校验/执行动作");
			assertTrue(executor.status() == PathExecutor.Status.FAILED, "落地后站位对不上，应按路径失效结束");
			assertTrue(executor.failReason().startsWith(PathExecutor.REASON_STALE), "应报路径失效: " + executor.failReason());
			assertTrue(playerPos(context).equals(pp), "玩家应落回原地、没有被驱赶着走: " + playerPos(context));
		}
	}

	/**
	 * 两格高的矿道：低处矿道只有 2 格高（脚 pp.y、头 pp.y+1、天花板 pp.y+2 且上面是实心岩石），
	 * 往上抬 2 格接到另一段 2 格高的矿道，矿在上层矿道深处。机器人必须自己上去（垫脚/挖出台阶），不能原地跳。
	 */
	private void scenarioTwoHighTunnel(ClientGameTestContext context, boolean withBlocks) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 4, 20, 6);
			// 整块实心石头
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() - 2, pp.getY(), pp.getZ() - 3, pp.getX() + 14, pp.getY() + 8, pp.getZ() + 3));
			// 低处矿道（2 格高）：x ∈ [pp.x-2, pp.x+2]
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(
					pp.getX() - 2, pp.getY(), pp.getZ() - 1, pp.getX() + 2, pp.getY() + 1, pp.getZ() + 1));
			// 高处矿道（2 格高，地面比低处高 2 格）：x ∈ [pp.x+3, pp.x+12]
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(
					pp.getX() + 3, pp.getY() + 2, pp.getZ() - 1, pp.getX() + 12, pp.getY() + 3, pp.getZ() + 1));
			BlockPos orePos = pp.offset(9, 3, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			if (withBlocks) {
				giveHotbar(sp, 1, "minecraft:cobblestone", 16);
				waitForHotbar(context, 1, Items.COBBLESTONE);
			}
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitTicks(10);

			runCommand(context, "craftbot mine diamond");
			int executingTicks = 0;
			int planRestarts = 0;
			int jumpTicks = 0;
			double maxY = Double.NEGATIVE_INFINITY;
			BotState lastState = BotState.IDLE;
			for (int i = 0; i < 1200; i++) {
				context.waitTicks(1);
				double[] s = context.computeOnClient(mc -> new double[] {
						bot.state().ordinal(),
						mc.player.getY(),
						mc.player.getDeltaMovement().y > 0.1 ? 1 : 0,
						bot.isBusy() ? 1 : 0
				});
				BotState state = BotState.values()[(int) s[0]];
				if (state == BotState.EXECUTING) {
					executingTicks++;
				}
				if (lastState == BotState.EXECUTING && state == BotState.PLANNING) {
					planRestarts++;
				}
				if (s[2] > 0.5) {
					jumpTicks++;
				}
				maxY = Math.max(maxY, s[1]);
				lastState = state;
				if (s[3] < 0.5) {
					break;
				}
			}
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			BlockPos endPos = playerPos(context);
			log("twoHighTunnel(blocks=" + withBlocks + ") summary: " + summary + " mined="
					+ context.computeOnClient(mc -> bot.minedCount()) + " executingTicks=" + executingTicks
					+ " planRestarts=" + planRestarts + " jumpTicks=" + jumpTicks + " maxY=" + maxY + " end=" + endPos);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1,
					"应爬上两格高的矿道并挖到矿(blocks=" + withBlocks + "): " + summary);
		}
	}

	/**
	 * 两格高的台地：矿悬在台地顶上，机器人必须爬上去（垫脚后跳上，或者挖开台上方块做台阶）。
	 * withBlocks=true 时快捷栏里有圆石（可以垫脚），false 时只有镐子（只能挖出台阶）。
	 */
	private void scenarioTwoHighLedge(ClientGameTestContext context, boolean withBlocks) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 14);
			// 两格高的台地：顶面在 pp.y+2
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 4, pp.getY(), pp.getZ() - 14, pp.getX() + 30, pp.getY() + 1, pp.getZ() + 14));
			BlockPos orePos = pp.offset(14, 3, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			if (withBlocks) {
				giveHotbar(sp, 1, "minecraft:cobblestone", 16);
				waitForHotbar(context, 1, Items.COBBLESTONE);
			}
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			int executingTicks = 0;
			int planRestarts = 0;
			int jumpTicks = 0;
			double maxY = Double.NEGATIVE_INFINITY;
			BotState lastState = BotState.IDLE;
			for (int i = 0; i < 1200; i++) {
				context.waitTicks(1);
				double[] s = context.computeOnClient(mc -> new double[] {
						bot.state().ordinal(),
						mc.player.getY(),
						mc.player.onGround() ? 1 : 0,
						mc.player.getDeltaMovement().y > 0.1 ? 1 : 0,
						bot.isBusy() ? 1 : 0
				});
				BotState state = BotState.values()[(int) s[0]];
				if (state == BotState.EXECUTING) {
					executingTicks++;
				}
				if (lastState == BotState.EXECUTING && state == BotState.PLANNING) {
					planRestarts++;
				}
				if (s[3] > 0.5) {
					jumpTicks++;
				}
				maxY = Math.max(maxY, s[1]);
				lastState = state;
				if (s[4] < 0.5) {
					break;
				}
			}
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			BlockPos endPos = playerPos(context);
			int placed = context.computeOnClient(mc -> {
				int count = 0;
				for (int dx = -2; dx <= 20; dx++) {
					for (int dz = -14; dz <= 14; dz++) {
						for (int dy = 0; dy <= 3; dy++) {
							if (mc.level.getBlockState(new BlockPos(pp.getX() + dx, pp.getY() + dy, pp.getZ() + dz))
									.is(Blocks.COBBLESTONE)) {
								count++;
							}
						}
					}
				}
				return count;
			});
			log("twoHighLedge(blocks=" + withBlocks + ") summary: " + summary + " mined="
					+ context.computeOnClient(mc -> bot.minedCount()) + " executingTicks=" + executingTicks
					+ " planRestarts=" + planRestarts + " jumpTicks=" + jumpTicks + " maxY=" + maxY + " end=" + endPos
					+ " placed=" + placed);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1,
					"应爬上两格高的台地并挖到矿(blocks=" + withBlocks + "): " + summary);
		}
	}

	/** M3：矿在石头墙后面，机器人必须挖穿墙（脚位 + 头位两格）。 */
	private void scenarioDigThroughWall(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 12, 20, 8);
			// 横跨整条 z、高 7 格的石头墙
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 4, pp.getY(), pp.getZ() - 8, pp.getX() + 4, pp.getY() + 6, pp.getZ() + 8));
			BlockPos orePos = pp.offset(8, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("digThroughWall summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应挖穿墙挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			int wallDigs = context.computeOnClient(mc -> {
				int air = 0;
				for (int dy = 0; dy <= 1; dy++) {
					for (int dz = -8; dz <= 8; dz++) {
						if (mc.level.getBlockState(new BlockPos(pp.getX() + 4, pp.getY() + dy, pp.getZ() + dz)).isAir()) {
							air++;
						}
					}
				}
				return air;
			});
			assertTrue(wallDigs >= 2, "墙上应至少被挖开脚位和头位两格，实际 " + wallDigs);
		}
	}

	/**
	 * 不能“穿过方块挖方块”：矿石被石头挡住时（斜对角被角柱挡住、埋在两格石柱下面），机器人必须先挖开看得见的挡路方块，
	 * 再站到能直接看到矿石的位置挖它。全程监视：只要机器人正在挖某块方块，玩家准星方向的原版射线检测就必须先打到那块方块本身。
	 */
	private void scenarioNeverMinesThroughBlocks(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 8, 6);
			// 平台加厚：下面挖出坑也不会掉下去
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() - 6, pp.getY() - 3, pp.getZ() - 6, pp.getX() + 8, pp.getY() - 2, pp.getZ() + 6));
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			// 阶段 A：矿石在斜对角的脚位格（pp 东 1 南 1），两条角柱、正上方、东面、南面全是石头。
			// 旧逻辑站在 pp 就直接隔空开挖（穿过角柱）；现在必须先挖开看得见的角柱石头、站到矿石旁边再挖。
			BlockPos oreA = pp.offset(1, 0, 1);
			setBlock(sp, oreA, "minecraft:diamond_ore");
			setBlock(sp, pp.offset(1, 0, 0), "minecraft:stone");
			setBlock(sp, pp.offset(0, 0, 1), "minecraft:stone");
			setBlock(sp, pp.offset(1, 1, 1), "minecraft:stone");
			setBlock(sp, pp.offset(2, 0, 1), "minecraft:stone");
			setBlock(sp, pp.offset(1, 0, 2), "minecraft:stone");
			context.waitFor(mc -> mc.level.getBlockState(oreA).is(Blocks.DIAMOND_ORE), 200);

			DigVisibilityMonitor monitor = new DigVisibilityMonitor();
			runCommand(context, "craftbot mine diamond");
			for (int i = 0; i < 1200; i++) {
				context.waitTicks(1);
				context.runOnClient(monitor::sample);
				if (context.computeOnClient(mc -> !bot.isBusy() && bot.state() == BotState.IDLE)) {
					break;
				}
			}
			waitUntilIdle(context, bot, 2000);
			log("neverMineThrough A: summary=" + context.computeOnClient(mc -> bot.lastSummary()) + " checked="
					+ monitor.checkedTicks + " violations=" + monitor.violations + " " + monitor.firstViolation);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "阶段 A 应挖到矿石");
			assertTrue(isAir(context, oreA), "阶段 A 矿石应已被挖掉");
			assertTrue(isAir(context, pp.offset(1, 0, 0)) || isAir(context, pp.offset(0, 0, 1)),
					"必须先挖开看得见的角柱石头走过去，而不是隔着它挖矿");
			assertTrue(monitor.checkedTicks > 0, "监视器应至少观察到几 tick 的挖掘");
			assertTrue(monitor.violations == 0, "挖矿时准星必须真的打在正在挖的方块上: " + monitor.firstViolation);

			// 阶段 B：矿石埋在 1 格深的平台里，正上方是两格高的石柱。必须从侧面挖开石柱走进去、站在矿石上往下挖。
			BlockPos oreB = pp.offset(5, -1, 0);
			setBlock(sp, oreB, "minecraft:diamond_ore");
			setBlock(sp, pp.offset(5, 0, 0), "minecraft:stone");
			setBlock(sp, pp.offset(5, 1, 0), "minecraft:stone");
			context.waitFor(mc -> mc.level.getBlockState(oreB).is(Blocks.DIAMOND_ORE), 200);

			runCommand(context, "craftbot mine diamond");
			for (int i = 0; i < 1200; i++) {
				context.waitTicks(1);
				context.runOnClient(monitor::sample);
				if (context.computeOnClient(mc -> !bot.isBusy() && bot.state() == BotState.IDLE)) {
					break;
				}
			}
			waitUntilIdle(context, bot, 2000);
			log("neverMineThrough B: summary=" + context.computeOnClient(mc -> bot.lastSummary()) + " checked="
					+ monitor.checkedTicks + " violations=" + monitor.violations + " " + monitor.firstViolation);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "阶段 B 应挖到石柱下面的矿");
			assertTrue(isAir(context, oreB), "阶段 B 矿石应已被挖掉");
			// 合法走法：要么从侧面挖开两格石柱站到矿石上方，要么从旁边往脚下挖一格、站到矿石侧面；
			// 旧逻辑则是一格都不挖、站在石柱旁边直接隔着石柱把矿挖了
			assertTrue((isAir(context, pp.offset(5, 0, 0)) && isAir(context, pp.offset(5, 1, 0)))
					|| isAir(context, pp.offset(4, -1, 0)), "必须先挖开挡路的方块（石柱或旁边的地面）再挖到矿石");
			assertTrue(monitor.checkedTicks > 2, "监视器应继续观察到阶段 B 的挖掘");
			assertTrue(monitor.violations == 0, "挖矿时准星必须真的打在正在挖的方块上: " + monitor.firstViolation);
		}
	}

	/**
	 * “不穿过方块挖矿”监视器：只要机器人正在破坏方块，玩家准星方向的原版射线检测（{@code player.pick}）就必须先打到
	 * 那块正在挖的方块本身；准星打到的是别的方块（隔着方块挖）就记一次违规。
	 */
	private static final class DigVisibilityMonitor {
		private final Field destroyPosField;
		int checkedTicks;
		int violations;
		String firstViolation = "";

		DigVisibilityMonitor() {
			try {
				destroyPosField = net.minecraft.client.multiplayer.MultiPlayerGameMode.class
						.getDeclaredField("destroyBlockPos");
				destroyPosField.setAccessible(true);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError("无法反射读取 destroyBlockPos", e);
			}
		}

		void sample(Minecraft mc) {
			if (mc.player == null || mc.level == null || mc.gameMode == null || !mc.gameMode.isDestroying()) {
				return;
			}
			BlockPos pos;
			try {
				pos = (BlockPos) destroyPosField.get(mc.gameMode);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError("无法读取 destroyBlockPos", e);
			}
			if (pos == null) {
				return;
			}
			checkedTicks++;
			net.minecraft.world.phys.HitResult pick = mc.player.pick(4.5, 1f, false);
			boolean hits = pick instanceof net.minecraft.world.phys.BlockHitResult blockHit
					&& blockHit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
					&& blockHit.getBlockPos().equals(pos);
			if (!hits) {
				violations++;
				if (firstViolation.isEmpty()) {
					firstViolation = "destroying " + pos + " but crosshair hits " + pick + " at "
							+ mc.player.blockPosition();
				}
			}
		}
	}

	/** M3：矿在脚下 3 格，机器人要向下挖台阶（DIG_DOWN）到达。 */
	private void scenarioDigDown(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 6, 6);
			// 石台加厚 5 层，把矿石埋在第 3 层
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() - 6, pp.getY() - 5, pp.getZ() - 6, pp.getX() + 6, pp.getY() - 1, pp.getZ() + 6));
			BlockPos orePos = pp.offset(2, -3, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("digDown summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应向下挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/** M4：矿悬在头顶 3 格，机器人必须垫脚上升（PILLAR_UP）才能碰到。 */
	private void scenarioPillarUp(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.allowPillar = true;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 6, 6);
			BlockPos orePos = pp.offset(2, 3, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:cobblestone", 8);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.COBBLESTONE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("pillarUp summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应垫脚挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			int placed = context.computeOnClient(mc -> {
				int count = 0;
				for (int dx = -2; dx <= 2; dx++) {
					for (int dz = -2; dz <= 2; dz++) {
						for (int dy = -1; dy <= 2; dy++) {
							if (mc.level.getBlockState(new BlockPos(pp.getX() + 2 + dx, pp.getY() + dy,
									pp.getZ() + dz)).is(Blocks.COBBLESTONE)) {
								count++;
							}
						}
					}
				}
				return count;
			});
			assertTrue(placed >= 1, "应至少垫了一块圆石，实际 " + placed);
		}
	}

	/** M4：3 格宽的坑在矿前面，机器人必须搭桥过去（BRIDGE）。 */
	private void scenarioBridge(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.allowBridge = true;

			BlockPos ground = playerPos(context);
			// 抬到半空 15 格高再搭台，这样坑可以挖得足够深，机器人没法从底下绕过去
			BlockPos pp = ground.above(15);
			buildPlatform(sp, pp, 8, 18, 8);
			teleportTo(context, sp, pp);
			// 横跨整条 z 的 3 格宽深坑：x ∈ [pp.x+5, pp.x+7]，往下挖空 10 格
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(
					pp.getX() + 5, pp.getY() - 10, pp.getZ() - 8, pp.getX() + 7, pp.getY() - 1, pp.getZ() + 8));
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:cobblestone", 8);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.COBBLESTONE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 5000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("bridge summary: " + summary);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应搭桥过去挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			int bridgeBlocks = context.computeOnClient(mc -> {
				int count = 0;
				for (int dx = 5; dx <= 7; dx++) {
					for (int dz = -8; dz <= 8; dz++) {
						if (mc.level.getBlockState(new BlockPos(pp.getX() + dx, pp.getY() - 1, pp.getZ() + dz))
								.is(Blocks.COBBLESTONE)) {
							count++;
						}
					}
				}
				return count;
			});
			assertTrue(bridgeBlocks >= 3, "坑上应至少铺了 3 块圆石桥，实际 " + bridgeBlocks);
		}
	}

	/** 5 格宽、2 格深的水渠挡在矿前面，快捷栏没有方块可搭桥：机器人必须走进水里游过去、再爬上岸挖到矿。 */
	private void scenarioSwimAcrossWater(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			// 抬到半空 15 格再搭台，四周是悬空的，没法从水渠旁边绕过去
			BlockPos pp = playerPos(context).above(15);
			buildPlatform(sp, pp, 6, 16, 10);
			teleportTo(context, sp, pp);
			// 水渠 x∈[pp.x+4, pp.x+8]：水底铺石头，再灌 2 层水（水面与岸面齐平）
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 4, pp.getY() - 3, pp.getZ() - 10, pp.getX() + 8, pp.getY() - 3, pp.getZ() + 10));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:water".formatted(
					pp.getX() + 4, pp.getY() - 2, pp.getZ() - 10, pp.getX() + 8, pp.getY() - 1, pp.getZ() + 10));
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(new BlockPos(pp.getX() + 6, pp.getY() - 1, pp.getZ()))
					.is(Blocks.WATER), 100);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 5000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			double x = context.computeOnClient(mc -> mc.player.getX());
			log("swimAcrossWater summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount())
					+ " x=" + x);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应游过水渠挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(x > pp.getX() + 9, "机器人应已游到对岸，实际 x=" + x);
		}
	}

	/**
	 * 水面上有“盖子”时的游泳（用户实测卡死场景）：水渠正对玩家的几行里，一列水面贴着下半砖（睡莲/雪层同理），
	 * 后一列水面上方只有一格高的矮洞（头顶第二格是基岩）。寻路不能把这两处当成可游的开阔水面，
	 * 机器人必须从旁边的开阔水面绕过去，游到对岸挖到矿，而不是一头扎进去卡在水里。
	 */
	private void scenarioSwimAvoidsCoveredWater(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context).above(15);
			buildPlatform(sp, pp, 6, 16, 10);
			teleportTo(context, sp, pp);
			// 水渠 x∈[pp.x+4, pp.x+8]：水底铺石头，灌 2 层水（水面格是 pp.y-1，上方 pp.y / pp.y+1 是空气）
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() + 4, pp.getY() - 3, pp.getZ() - 10, pp.getX() + 8, pp.getY() - 3, pp.getZ() + 10));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:water".formatted(
					pp.getX() + 4, pp.getY() - 2, pp.getZ() - 10, pp.getX() + 8, pp.getY() - 1, pp.getZ() + 10));
			// 正对玩家的三行：一列水面贴下半砖当盖子，后一列水面上方只有一格矮洞
			for (int dz = -1; dz <= 1; dz++) {
				setBlock(sp, pp.offset(6, 0, dz), "minecraft:smooth_stone_slab[type=bottom]");
				setBlock(sp, pp.offset(7, 1, dz), "minecraft:bedrock");
			}
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(new BlockPos(pp.getX() + 6, pp.getY() - 1, pp.getZ()))
					.is(Blocks.WATER)
					&& mc.level.getBlockState(new BlockPos(pp.getX() + 6, pp.getY(), pp.getZ()))
							.is(Blocks.SMOOTH_STONE_SLAB)
					&& mc.level.getBlockState(new BlockPos(pp.getX() + 7, pp.getY() + 1, pp.getZ()))
							.is(Blocks.BEDROCK), 200);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 7000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			double x = context.computeOnClient(mc -> mc.player.getX());
			log("swimAvoidsCoveredWater summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount())
					+ " x=" + x);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应绕开被盖住的水面游过去挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(x > pp.getX() + 9, "机器人应已游到对岸，实际 x=" + x);
		}
	}

	/**
	 * 规划快照过时：机器人出发后把路径前方的地板挖掉（形成 1 格深的坑）。
	 * 机器人不能按旧计划跳进坑里卡住，而要发现世界变了、按实时环境重规划（掉进坑再爬出来）继续挖到矿。
	 */
	private void scenarioReplansWhenFloorRemoved(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 20, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(4);
			BlockPos hole = pp.offset(5, -1, 0);
			setBlock(sp, hole, "minecraft:air");
			context.waitFor(mc -> mc.level.getBlockState(hole).isAir(), 200);

			waitUntilIdle(context, bot, 5000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("staleFloor summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "地板消失后应重规划并继续挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/**
	 * 各种非标准地形方块：雪层（1 层，可直接走过去）、高草（可穿过）、叶片（可挖）、泥巴（0.875 格高，踩上去脚格不抬升）、
	 * 以及一个 1 格深的坑（跳下再跳上）——机器人必须一路走到对面挖到矿。
	 */
	private void scenarioVariedTerrain(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			// 抬到半空 15 格再搭台，四周是悬空的，没法从旁边绕过去
			BlockPos pp = playerPos(context).above(15);
			buildPlatform(sp, pp, 6, 16, 4);
			teleportTo(context, sp, pp);
			setBlock(sp, pp.offset(3, 0, 0), "minecraft:snow[layers=1]");
			setBlock(sp, pp.offset(5, -1, 0), "minecraft:mud");
			// 横跨整条 z 的 2 格高树叶墙：绕不过去，只能挖开
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:oak_leaves[persistent=true]".formatted(
					pp.getX() + 7, pp.getY(), pp.getZ() - 4, pp.getX() + 7, pp.getY() + 1, pp.getZ() + 4));
			setBlock(sp, pp.offset(9, 0, 0), "minecraft:tall_grass[half=lower]");
			setBlock(sp, pp.offset(9, 1, 0), "minecraft:tall_grass[half=upper]");
			setBlock(sp, pp.offset(11, -1, 0), "minecraft:air"); // 1 格深的坑
			BlockPos orePos = pp.offset(14, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(pp.offset(5, -1, 0)).is(Blocks.MUD)
					&& mc.level.getBlockState(pp.offset(3, 0, 0)).is(Blocks.SNOW), 200);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("variedTerrain summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应穿过雪层/泥巴/树叶/草丛/小坑挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			int leavesDug = context.computeOnClient(mc -> {
				int count = 0;
				for (int dz = -4; dz <= 4; dz++) {
					for (int dy = 0; dy <= 1; dy++) {
						if (mc.level.getBlockState(pp.offset(7, dy, dz)).isAir()) {
							count++;
						}
					}
				}
				return count;
			});
			assertTrue(leavesDug >= 1, "应挖开挡路的树叶（挖开上层后可从下层树叶顶翻过去），实际 " + leavesDug);
		}
	}

	/**
	 * 连续行走与疾跑：长直平路上应持续前进（不每走一格顿一下），并在直线上进入疾跑、单 tick 位移超过步行速度上限。
	 */
	private void scenarioSprintOnStraightRun(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 44, 8);
			BlockPos orePos = pp.offset(38, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			int sprintTicks = 0;
			int executingTicks = 0;
			double maxStep = 0;
			int stalledTicks = 0;
			int maxStalledTicks = 0;
			double lastX = Double.NaN;
			for (int i = 0; i < 600; i++) {
				context.waitTicks(1);
				double[] s = context.computeOnClient(mc -> new double[] {
						bot.state() == BotState.EXECUTING ? 1 : 0,
						mc.player.isSprinting() ? 1 : 0,
						mc.player.getX()
				});
				if (s[0] < 0.5) {
					break;
				}
				executingTicks++;
				if (s[1] > 0.5) {
					sprintTicks++;
				}
				if (!Double.isNaN(lastX)) {
					double step = s[2] - lastX;
					maxStep = Math.max(maxStep, step);
					if (step < 0.03) {
						stalledTicks++;
						maxStalledTicks = Math.max(maxStalledTicks, stalledTicks);
					} else {
						stalledTicks = 0;
					}
				}
				lastX = s[2];
			}
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("sprintRun summary: " + summary + " executingTicks=" + executingTicks + " sprintTicks=" + sprintTicks
					+ " maxStep=" + String.format(java.util.Locale.ROOT, "%.3f", maxStep) + " maxStalledTicks=" + maxStalledTicks);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应沿直路走到并挖掉矿石: " + summary);
			assertTrue(sprintTicks >= 20, "长直平路上应持续疾跑，实际疾跑 tick 数 " + sprintTicks);
			assertTrue(maxStep > 0.24, "疾跑时单 tick 位移应超过步行速度，实际最大 " + maxStep);
			assertTrue(maxStalledTicks <= 2, "连续直走途中不应每格停下来，实际最长停顿 " + maxStalledTicks + " tick");
		}
	}

	/**
	 * 从 3 格高的台子边缘走下去：下落要正好落进计划的那一格（在边缘小碎步蹭下去，离地时不带水平速度），
	 * 不能因为步行惯性冲过头落到更远的一格再回头走。
	 */
	private void scenarioLedgeDropNoOvershoot(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos base = playerPos(context);
			buildPlatform(sp, base, 8, 24, 6);
			// 左侧 x∈[base.x-8, base.x+3] 垫高 3 格，台子右边缘在 base.x+3 与 base.x+4 之间
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					base.getX() - 8, base.getY(), base.getZ() - 6, base.getX() + 3, base.getY() + 2, base.getZ() + 6));
			BlockPos top = base.above(3);
			teleportTo(context, sp, top);
			BlockPos orePos = base.offset(14, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			assertTrue(playerPos(context).equals(top), "玩家应站在 3 格高的台子上: " + playerPos(context));

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			double landingX = Double.NaN;
			double landingZ = Double.NaN;
			boolean airborne = false;
			double maxX = Double.NEGATIVE_INFINITY;
			double maxBacktrack = 0;
			for (int i = 0; i < 600; i++) {
				context.waitTicks(1);
				double[] s = context.computeOnClient(mc -> new double[] {
						bot.state() == BotState.EXECUTING ? 1 : 0,
						mc.player.getX(), mc.player.getY(), mc.player.getZ(),
						mc.player.onGround() ? 1 : 0
				});
				if (s[0] < 0.5) {
					break;
				}
				if (s[4] < 0.5) {
					airborne = true;
				} else if (airborne && Double.isNaN(landingX) && s[2] < base.getY() + 0.1) {
					landingX = s[1];
					landingZ = s[3];
				}
				if (s[1] > maxX) {
					maxX = s[1];
				} else {
					maxBacktrack = Math.max(maxBacktrack, maxX - s[1]);
				}
			}
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("ledgeDrop summary: " + summary + " landing=(" + landingX + ", " + landingZ + ") maxBacktrack=" + maxBacktrack);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应下台后走到并挖掉矿石: " + summary);
			assertTrue(!Double.isNaN(landingX), "应观察到一次从台子下落的落地");
			assertTrue(Math.floor(landingX) == base.getX() + 4 && Math.floor(landingZ) == base.getZ(),
					"应正好落在台子旁下方的计划落点格 (" + (base.getX() + 4) + ", " + base.getZ() + ")，实际落在 ("
							+ landingX + ", " + landingZ + ")");
			assertTrue(maxBacktrack < 0.15, "下落不该冲过头再回头走，实际最大回退 " + maxBacktrack);
		}
	}

	/** 打开聊天框（T）/暂停菜单（ESC）时机器人不停止：聊天框开着时照常执行，单人暂停时原地等待、关掉后继续。 */
	private void scenarioContinuesWithScreensOpen(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 24, 8);
			BlockPos ore1 = pp.offset(6, 0, 0);
			BlockPos ore2 = pp.offset(18, 0, 0);
			setBlock(sp, ore1, "minecraft:diamond_ore");
			setBlock(sp, ore2, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(ore1).is(Blocks.DIAMOND_ORE)
					&& mc.level.getBlockState(ore2).is(Blocks.DIAMOND_ORE), 200);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			// 1) 打开聊天框（相当于按 T）：机器人应继续执行并挖到第一块矿
			context.runOnClient(mc -> mc.setScreenAndShow(new ChatScreen("", true)));
			context.waitFor(mc -> mc.gui.screen() instanceof ChatScreen, 40);
			context.waitFor(mc -> bot.minedCount() >= 1, 6000);
			String summary1 = context.computeOnClient(mc -> bot.lastSummary());
			log("screenChat summary: " + summary1 + " mined=" + context.computeOnClient(mc -> bot.minedCount())
					+ " busy=" + context.computeOnClient(mc -> bot.isBusy()));
			assertTrue(context.computeOnClient(mc -> bot.isBusy()), "聊天框开着时机器人不应停止: " + summary1);
			assertTrue(!summary1.contains("Screen opened"), "打开界面不应导致停止: " + summary1);
			assertTrue(isAir(context, ore1), "第一块矿应已被挖掉");
			context.runOnClient(mc -> {
				if (mc.gui.screen() instanceof ChatScreen s) {
					s.onClose();
				}
			});
			context.waitFor(mc -> mc.gui.screen() == null, 40);

			// 2) 机器人会自动走向第二块矿；途中打开暂停菜单（ESC）：单人暂停时原地等待（不停止、不判卡死），关掉后继续挖到矿
			context.waitFor(mc -> bot.minedCount() == 1 && bot.state() == BotState.EXECUTING, 2000);
			context.waitTicks(3);
			context.runOnClient(mc -> mc.setScreenAndShow(new PauseScreen(true)));
			context.waitFor(mc -> mc.isPaused(), 40);
			BlockPos frozen = playerPos(context);
			BotState frozenState = context.computeOnClient(mc -> bot.state());
			context.waitTicks(40);
			assertTrue(context.computeOnClient(mc -> bot.isBusy()), "暂停菜单开着时机器人应保持运行状态而不是停止");
			assertTrue(playerPos(context).equals(frozen), "单人暂停期间世界冻结，玩家不应移动");
			assertTrue(context.computeOnClient(mc -> bot.state()) == frozenState, "暂停期间不应卡死/重规划");
			context.runOnClient(mc -> {
				if (mc.gui.screen() instanceof PauseScreen s) {
					s.onClose();
				}
			});
			context.waitFor(mc -> mc.gui.screen() == null && !mc.isPaused(), 60);
			context.waitFor(mc -> bot.minedCount() >= 2, 6000);
			waitUntilIdle(context, bot, 2000);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			log("screenPause summary: " + summary2 + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 2, "关掉暂停菜单后应继续执行并挖到第二块矿: " + summary2);
			assertTrue(isAir(context, ore2), "第二块矿应已被挖掉");
		}
	}

	/** 热重载：/craftbot reload 换成新类加载器里的新模块，命令与输入注入照常工作；运行中 reload 会先停掉旧任务。 */
	private void scenarioHotReload(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 24, 8);
			BlockPos ore1 = pp.offset(6, 0, 0);
			BlockPos ore2 = pp.offset(14, 0, 0);
			setBlock(sp, ore1, "minecraft:diamond_ore");
			setBlock(sp, ore2, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(ore1).is(Blocks.DIAMOND_ORE)
					&& mc.level.getBlockState(ore2).is(Blocks.DIAMOND_ORE), 200);

			int loaderBefore = context.computeOnClient(mc -> System.identityHashCode(
					CraftBotClient.botController().getClass().getClassLoader()));
			runCommand(context, "craftbot reload");
			context.waitTicks(3);
			assertTrue(chatContains(context, "Reloaded bot classes"), "reload 应给出成功反馈");
			int loaderAfter = context.computeOnClient(mc -> System.identityHashCode(
					CraftBotClient.botController().getClass().getClassLoader()));
			assertTrue(loaderAfter != loaderBefore, "reload 后应换成新的类加载器");
			BotService bot2 = context.computeOnClient(mc -> CraftBotClient.botController());
			assertTrue(!bot2.isBusy() && bot2.state() == BotState.IDLE, "reload 后新模块应是空闲的");

			// 热重载后的新模块能正常工作（输入注入也切到了新模块的驱动）：挖掉第一块矿
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot2.minedCount() >= 1, 4000);
			String summary1 = context.computeOnClient(mc -> bot2.lastSummary());
			log("hotReload first summary: " + summary1 + " mined=" + context.computeOnClient(mc -> bot2.minedCount()));
			assertTrue(isAir(context, ore1), "第一块矿应已被新模块挖掉");
			assertTrue(context.computeOnClient(mc -> bot2.isBusy()), "挖完第一块矿后应继续去挖第二块矿");

			// 运行途中再次 reload：旧模块的任务被停止，新模块空闲；随后还能继续挖第二块矿
			context.waitFor(mc -> bot2.state() == BotState.EXECUTING || bot2.state() == BotState.PLANNING, 600);
			runCommand(context, "craftbot reload");
			context.waitTicks(3);
			assertTrue(!context.computeOnClient(mc -> bot2.isBusy()), "reload 时旧模块的任务应被停止");
			assertTrue(chatContains(context, "Reloaded bot classes"), "第二次 reload 应给出成功反馈");
			BotService bot3 = context.computeOnClient(mc -> CraftBotClient.botController());
			assertTrue(bot3 != bot2, "reload 后应是新的模块实例");
			assertTrue(!bot3.isBusy() && bot3.state() == BotState.IDLE, "新模块应为空闲");
			context.waitTicks(10);
			assertTrue(!context.computeOnClient(mc -> CraftBotClient.botController().isBusy()), "新模块不应被旧任务影响");

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot3, 4000);
			String summary2 = context.computeOnClient(mc -> bot3.lastSummary());
			log("hotReload second summary: " + summary2 + " mined=" + context.computeOnClient(mc -> bot3.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot3.minedCount()) == 1, "再次 reload 后应还能继续挖矿: " + summary2);
			assertTrue(isAir(context, ore2), "第二块矿应已被挖掉");
		}
	}

	/**
	 * 普通世界（默认世界预设 + 生存模式 + 真实地形，不是测试平台）：目标选主世界里不存在的下界石英，
	 * 机器人只能自动探索；要求它靠游泳/挖路/垫脚/搭桥穿过真实地形（山、水、树林等）一路向外推进，
	 * 直到达到设定的最大探索距离才停，不能因为地形卡住而提前停下。
	 */
	private void scenarioNormalWorldExplore(ClientGameTestContext context, String seed, int maxDistance) {
		try (TestSingleplayerContext sp = context.worldBuilder()
				.setUseConsistentSettings(false)
				.adjustSettings(ui -> {
					ui.setSeed(seed);
					ui.setName("CraftBot Normal " + seed);
					ui.setDifficulty(Difficulty.PEACEFUL);
					ui.setAllowCommands(true);
					ui.getGameRules().set(GameRules.ADVANCE_TIME, false, null);
					ui.getGameRules().set(GameRules.ADVANCE_WEATHER, false, null);
					ui.getGameRules().set(GameRules.SPAWN_MOBS, false, null);
				})
				.create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = true;
			cfg.autoPortal = false; // 用下界石英逼出在主世界真实地形里的自动探索（开着 Auto portal 会改成去找传送门）
			cfg.collectDrops = false;
			cfg.exploreStrategy = CraftBotConfig.STRATEGY_SURFACE;
			cfg.maxExploreDistance = maxDistance;
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:cobblestone", 64);
			giveHotbar(sp, 2, "minecraft:cobblestone", 64);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.COBBLESTONE);
			serverCommand(sp, "time set noon");
			serverCommand(sp, "kill @e[type=!player]");
			BlockPos start = playerPos(context);
			String biome = context.computeOnClient(mc -> String.valueOf(
					mc.level.getBiome(start).unwrapKey().map(key -> key.identifier().toString()).orElse("?")));
			log("normalWorld[" + seed + "] start: " + start + " biome=" + biome);

			runCommand(context, "craftbot mine quartz");
			// 最多等 4 分钟；中途一旦停下就跳出（下面会按停止原因断言）
			long deadline = System.currentTimeMillis() + 240_000L;
			while (System.currentTimeMillis() < deadline) {
				context.waitTicks(40);
				if (!context.computeOnClient(mc -> bot.isBusy())) {
					break;
				}
			}
			waitUntilIdle(context, bot, 100);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			BlockPos end = playerPos(context);
			double moved = Math.hypot(end.getX() - start.getX(), end.getZ() - start.getZ());
			log("normalWorld[" + seed + "] summary: " + summary + " start=" + start + " end=" + end
					+ " moved=" + Math.round(moved));
			assertTrue(summary.contains("max exploration distance"),
					"普通世界里应能穿过真实地形探索到最大距离，而不是被地形挡住/卡住: " + summary);
			assertTrue(moved >= maxDistance - 16, "应至少向外推进 " + (maxDistance - 16) + " 格，实际 " + Math.round(moved));
		}
	}

	/** 扫描范围扩大到所有已加载区块：矿在 60 格外（旧版默认半径 48 之外），应能分两段寻路找到并挖掉。 */
	private void scenarioFarOre(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 64, 8);
			BlockPos orePos = pp.offset(60, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("farOre summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应找到并挖到 60 格外的矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/** 运行途中路线旁边出现岩浆：不应直接停止，而是重新规划绕过岩浆并继续挖到矿。 */
	private void scenarioDangerReroute(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 16, 8);
			BlockPos orePos = pp.offset(8, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			// 机器人开始沿直线走之后，在路径旁边的地板层埋一格岩浆（四周都是石头，不会横向流动）
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(6);
			BlockPos lavaPos = pp.offset(3, -1, 1);
			setBlock(sp, lavaPos, "minecraft:lava");
			context.waitFor(mc -> mc.level.getBlockState(lavaPos).is(Blocks.LAVA), 200);

			waitUntilIdle(context, bot, 5000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("dangerReroute summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "遇到旁边的岩浆应绕行并继续挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
		}
	}

	/**
	 * 下界挖矿遇到岩浆块：2 格宽、横跨整个平台的岩浆块带挡在矿前面，快捷栏有圆石。
	 * 机器人必须在岩浆块上面垫方块、踩在方块上过去（不能直接踩岩浆块受伤），全程不掉血并挖到矿。
	 */
	private void scenarioMagmaBlockCover(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context).above(15);
			buildPlatform(sp, pp, 8, 18, 8);
			teleportTo(context, sp, pp);
			int x5 = pp.getX() + 5;
			int x6 = pp.getX() + 6;
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:magma_block".formatted(
					x5, pp.getY() - 1, pp.getZ() - 8, x6, pp.getY() - 1, pp.getZ() + 8));
			context.waitFor(mc -> mc.level.getBlockState(new BlockPos(x5, pp.getY() - 1, pp.getZ())).is(Blocks.MAGMA_BLOCK), 200);
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:cobblestone", 8);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.COBBLESTONE);

			float startHealth = context.computeOnClient(mc -> mc.player.getHealth());
			runCommand(context, "craftbot mine diamond");
			float minHealth = waitWhileTrackingHealth(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int placed = context.computeOnClient(mc -> {
				int count = 0;
				for (int dx = 4; dx <= 7; dx++) {
					for (int dz = -8; dz <= 8; dz++) {
						if (mc.level.getBlockState(new BlockPos(pp.getX() + dx, pp.getY(), pp.getZ() + dz))
								.is(Blocks.COBBLESTONE)) {
							count++;
						}
					}
				}
				return count;
			});
			log("magmaBlockCover summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount())
					+ " minHealth=" + minHealth + " placed=" + placed);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应盖住岩浆块过去挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(minHealth >= startHealth, "不应踩到岩浆块受伤: minHealth=" + minHealth + " start=" + startHealth);
			assertTrue(!summary.contains("Took damage"), "不应因受伤停止: " + summary);
			assertTrue(placed >= 2, "岩浆块上方应至少放了 2 块圆石当盖板/桥面，实际 " + placed);
		}
	}

	/**
	 * 下界挖矿遇到岩浆沟：2 格宽、横跨整个平台的岩浆沟挡在矿前面，快捷栏有圆石。
	 * 机器人必须把方块放进岩浆里搭桥过去（不能掉进岩浆），全程不掉血并挖到矿。
	 */
	private void scenarioLavaBridge(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context).above(15);
			buildPlatform(sp, pp, 8, 18, 8);
			// 平台下面垫一层石头，免得岩浆沟往下流成一个大坑
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
					pp.getX() - 8, pp.getY() - 2, pp.getZ() - 8, pp.getX() + 18, pp.getY() - 2, pp.getZ() + 8));
			teleportTo(context, sp, pp);
			int x5 = pp.getX() + 5;
			int x6 = pp.getX() + 6;
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:lava".formatted(
					x5, pp.getY() - 1, pp.getZ() - 8, x6, pp.getY() - 1, pp.getZ() + 8));
			BlockPos lavaPos = new BlockPos(x5, pp.getY() - 1, pp.getZ());
			context.waitFor(mc -> mc.level.getBlockState(lavaPos).is(Blocks.LAVA), 200);
			BlockPos orePos = pp.offset(12, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:cobblestone", 8);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.COBBLESTONE);

			float startHealth = context.computeOnClient(mc -> mc.player.getHealth());
			runCommand(context, "craftbot mine diamond");
			float minHealth = waitWhileTrackingHealth(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int bridged = context.computeOnClient(mc -> {
				int count = 0;
				for (int dx = 5; dx <= 6; dx++) {
					for (int dz = -8; dz <= 8; dz++) {
						if (mc.level.getBlockState(new BlockPos(pp.getX() + dx, pp.getY() - 1, pp.getZ() + dz))
								.is(Blocks.COBBLESTONE)) {
							count++;
						}
					}
				}
				return count;
			});
			log("lavaBridge summary: " + summary + " mined=" + context.computeOnClient(mc -> bot.minedCount())
					+ " minHealth=" + minHealth + " bridged=" + bridged);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应搭桥盖过岩浆沟挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(minHealth >= startHealth, "不应被岩浆烫伤: minHealth=" + minHealth + " start=" + startHealth);
			assertTrue(!summary.contains("Took damage"), "不应因受伤停止: " + summary);
			assertTrue(bridged >= 2, "岩浆沟上应至少放了 2 块圆石当桥，实际 " + bridged);
		}
	}

	/**
	 * 自动战斗（主动迎战 + 打完恢复挖矿）：去挖矿的路上，前方 8 格站着一只不动（NoAI）的僵尸。
	 * 快捷栏 0 是铁剑、1 是镐子：机器人应暂停挖矿、切到铁剑、走过去把僵尸打死，然后再恢复挖矿并挖到矿。
	 */
	private void scenarioAutoFightAndResume(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			BlockPos zombiePos = pp.offset(8, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:iron_sword", 1);
			giveHotbar(sp, 1, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.IRON_SWORD);
			waitForHotbar(context, 1, Items.DIAMOND_PICKAXE);
			serverCommand(sp, "summon minecraft:zombie %d %d %d {NoAI:1b,PersistenceRequired:1b}".formatted(
					zombiePos.getX(), zombiePos.getY(), zombiePos.getZ()));
			context.waitFor(mc -> !mc.level.getEntitiesOfClass(Zombie.class, new AABB(zombiePos).inflate(2)).isEmpty(), 200);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.FIGHTING, 600);
			int slotDuringFight = context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
			String label = context.computeOnClient(mc -> bot.progressLabel());
			log("autoFight label=" + label + " slotDuringFight=" + slotDuringFight);
			assertTrue(slotDuringFight == 0, "战斗中应切到铁剑（槽位 0），实际 " + slotDuringFight);

			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			boolean zombieAlive = context.computeOnClient(mc -> mc.level
					.getEntitiesOfClass(Zombie.class, new AABB(zombiePos).inflate(12)).stream().anyMatch(LivingEntity::isAlive));
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("autoFight summary: " + summary + " mined=" + mined + " zombieAlive=" + zombieAlive);
			assertTrue(!zombieAlive, "僵尸应已被打死");
			assertTrue(mined == 1, "打完怪后应恢复挖矿并挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(!summary.contains("Took damage"), "不应因受伤停止: " + summary);
		}
	}

	/**
	 * 挖矿途中被有 AI 的僵尸追着打：不应 “Took damage, stopping”，而是暂停挖矿反击，打死僵尸后继续挖到矿。
	 * 血量停止线调到 5% 以免战斗中恰好触发低血量停止。
	 */
	private void scenarioFightsBackWhenAttacked(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.minHealthPercent = 0.05;
			serverCommand(sp, "difficulty normal");
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:iron_sword", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.IRON_SWORD);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			BlockPos zombiePos = pp.offset(2, 0, 6);
			serverCommand(sp, "summon minecraft:zombie %d %d %d {PersistenceRequired:1b}".formatted(
					zombiePos.getX(), zombiePos.getY(), zombiePos.getZ()));
			context.waitFor(mc -> !mc.level.getEntitiesOfClass(Zombie.class, new AABB(zombiePos).inflate(10)).isEmpty(), 200);
			context.waitFor(mc -> bot.state() == BotState.FIGHTING, 400);

			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			boolean zombieAlive = context.computeOnClient(mc -> mc.level
					.getEntitiesOfClass(Zombie.class, new AABB(zombiePos).inflate(16)).stream().anyMatch(LivingEntity::isAlive));
			int mined = context.computeOnClient(mc -> bot.minedCount());
			float health = context.computeOnClient(mc -> mc.player.getHealth());
			log("fightBack summary: " + summary + " mined=" + mined + " zombieAlive=" + zombieAlive + " health=" + health);
			assertTrue(!zombieAlive, "攻击机器人的僵尸应被反击打死");
			assertTrue(mined == 1, "打完怪后应继续挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(!summary.contains("Took damage") && !summary.contains("Low health"), "不应因受伤停止: " + summary);
			assertTrue(health > 0f, "玩家应还活着");
		}
	}

	/**
	 * 受伤阈值（自动战斗开着、附近没有敌对生物）：高于血量阈值时挨一下打照常继续挖矿；
	 * 血量掉到阈值（30%）以下进入低血量应急（RETREATING），没有食物又关掉了自然回血、回不了血时以 “Low health” 停止。
	 */
	private void scenarioDamageThreshold(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.minHealthPercent = 0.30;
			serverCommand(sp, "gamerule natural_health_regeneration false");

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 8);
			BlockPos orePos = pp.offset(24, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(5);
			serverCommand(sp, "damage @p 3 minecraft:generic");
			context.waitTicks(25);
			float healthAfterFirst = context.computeOnClient(mc -> mc.player.getHealth());
			boolean stillRunning = context.computeOnClient(mc -> bot.isBusy());
			log("damageThreshold after 3 dmg: health=" + healthAfterFirst + " running=" + stillRunning
					+ " state=" + context.computeOnClient(mc -> bot.state()));
			assertTrue(healthAfterFirst < 19.9f, "第一下伤害应生效，实际血量 " + healthAfterFirst);
			assertTrue(stillRunning, "高于血量阈值的一次受伤不应让机器人停止: "
					+ context.computeOnClient(mc -> bot.lastSummary()));

			serverCommand(sp, "damage @p 14 minecraft:generic");
			context.waitFor(mc -> bot.state() == BotState.RETREATING, 100);
			waitUntilIdle(context, bot, 400);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("damageThreshold summary: " + summary);
			assertTrue(summary.contains("Low health"), "回不了血时血量低于阈值应以 Low health 停止: " + summary);
			assertTrue(!summary.contains("Took damage"), "不应再是旧的 Took damage 停止: " + summary);
			assertTrue(!isAir(context, orePos), "停止后矿石不应被挖掉");
		}
	}

	/**
	 * 受伤处理开关（damageAction）：
	 * ① 设为 stop 时，即使开着自动战斗，任何掉血都立刻以 “Took damage, stopping” 停止，矿石不被挖掉；
	 * ② 设为 continue 且关掉自动战斗时，掉血后不停止，继续挖到矿。
	 */
	private void scenarioStopOnDamage(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.autoFight = true;
			cfg.damageAction = CraftBotConfig.DAMAGE_ACTION_STOP;
			serverCommand(sp, "gamerule natural_health_regeneration false");

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 8);
			BlockPos orePos = pp.offset(24, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(5);
			serverCommand(sp, "damage @p 2 minecraft:generic");
			waitUntilIdle(context, bot, 200);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("stopOnDamage stop-mode summary=" + summary);
			assertTrue(summary.contains("Took damage, stopping"), "受伤处理=停止时一掉血就应停止: " + summary);
			assertTrue(!isAir(context, orePos), "停止后矿石不应被挖掉");

			// ② 继续任务 + 关闭自动战斗：同样的掉血不应停止
			// 先等过原版受伤后的无敌帧（20 tick），否则第二次 /damage 会被无敌帧挡掉
			context.waitTicks(25);
			cfg.autoFight = false;
			cfg.damageAction = CraftBotConfig.DAMAGE_ACTION_CONTINUE;
			float healthBefore = context.computeOnClient(mc -> mc.player.getHealth());
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(5);
			serverCommand(sp, "damage @p 2 minecraft:generic");
			context.waitTicks(25);
			float healthAfter = context.computeOnClient(mc -> mc.player.getHealth());
			boolean stillRunning = context.computeOnClient(mc -> bot.isBusy());
			log("stopOnDamage continue-mode health=" + healthBefore + "->" + healthAfter + " running=" + stillRunning);
			assertTrue(healthAfter < healthBefore - 0.5f, "第二次伤害应生效: " + healthBefore + "->" + healthAfter);
			assertTrue(stillRunning, "受伤处理=继续时不应停止: " + context.computeOnClient(mc -> bot.lastSummary()));
			waitUntilIdle(context, bot, 3000);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			log("stopOnDamage continue-mode summary=" + summary2 + " mined=" + context.computeOnClient(mc -> bot.minedCount()));
			assertTrue(isAir(context, orePos), "受伤后应继续挖到矿: " + summary2);
			assertTrue(context.computeOnClient(mc -> bot.minedCount()) == 1, "应挖到 1 个矿: " + summary2);
		}
	}

	/**
	 * 自动战斗 · 苦力怕“打了就退”：平台上有 AI 的苦力怕从 8 格外走来，玩家只有铁剑（4 刀才死，硬站桩必吃爆炸）。
	 * 机器人应砍一刀就退到引信熄灭再回去砍下一刀，全程不挨爆炸伤害（血量始终满），砍死后切回镐子挖到矿。
	 */
	private void scenarioCreeperHitAndRun(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			serverCommand(sp, "difficulty normal");
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 12, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			BlockPos creeperPos = pp.offset(8, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:iron_sword", 1);
			giveHotbar(sp, 1, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.IRON_SWORD);
			waitForHotbar(context, 1, Items.DIAMOND_PICKAXE);
			serverCommand(sp, "summon minecraft:creeper %d %d %d {PersistenceRequired:1b}".formatted(
					creeperPos.getX(), creeperPos.getY(), creeperPos.getZ()));
			context.waitFor(mc -> !mc.level.getEntitiesOfClass(Creeper.class, new AABB(creeperPos).inflate(2)).isEmpty(), 200);

			float startHealth = context.computeOnClient(mc -> mc.player.getHealth());
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.FIGHTING, 600);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			log("creeper label=" + label);
			float minHealth = waitWhileTrackingHealth(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			boolean creeperAlive = context.computeOnClient(mc -> mc.level
					.getEntitiesOfClass(Creeper.class, new AABB(creeperPos).inflate(24)).stream().anyMatch(LivingEntity::isAlive));
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("creeper summary: " + summary + " mined=" + mined + " creeperAlive=" + creeperAlive
					+ " minHealth=" + minHealth + " start=" + startHealth);
			assertTrue(!creeperAlive, "苦力怕应被砍死");
			assertTrue(minHealth >= startHealth - 0.01f, "打苦力怕不应挨爆炸伤害: minHealth=" + minHealth + " start=" + startHealth);
			assertTrue(mined == 1, "打完苦力怕应恢复挖矿并挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(!summary.contains("Took damage") && !summary.contains("Low health"), "不应因受伤停止: " + summary);
		}
	}

	/**
	 * 自动进食：饥饿值掉到 Eat at hunger 阈值以下时进入 EATING，暂停挖矿吃快捷栏里的普通食物（面包），
	 * 吃完恢复挖矿并挖到矿；金苹果不会被自动进食吃掉（留给低血量应急）；关掉 Auto eat 时不触发。
	 */
	private void scenarioAutoEat(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.autoEat = true;
			cfg.eatThreshold = 14;
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:bread", 2);
			giveHotbar(sp, 2, "minecraft:golden_apple", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.BREAD);
			waitForHotbar(context, 2, Items.GOLDEN_APPLE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			setServerFood(sp, 10, 0f); // 饥饿值 10 ≤ 14
			context.waitFor(mc -> bot.state() == BotState.EATING, 100);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			log("autoEat label=" + label);
			assertTrue(label.startsWith("Eating"), "进度应显示正在进食: " + label);
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int mined = context.computeOnClient(mc -> bot.minedCount());
			int breadLeft = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			int applesLeft = context.computeOnClient(mc -> countItem(mc, Items.GOLDEN_APPLE));
			int food = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
			log("autoEat summary: " + summary + " mined=" + mined + " breadLeft=" + breadLeft + " applesLeft=" + applesLeft
					+ " food=" + food);
			assertTrue(breadLeft == 1, "应吃掉一个面包，剩下 " + breadLeft);
			assertTrue(applesLeft == 1, "自动进食不应吃金苹果，剩下 " + applesLeft);
			assertTrue(food >= 15, "吃完面包饥饿值应回升到阈值以上，实际 " + food);
			assertTrue(mined == 1 && isAir(context, orePos), "吃完应恢复挖矿并挖到矿: " + summary);
			assertTrue(!summary.contains("Low health") && !summary.contains("Took damage") && !summary.contains("Stopped"),
					"不应因进食出现异常停止: " + summary);

			// 关掉 Auto eat：同样饿到 10 也不进食，面包原封不动，照常挖矿
			cfg.autoEat = false;
			BlockPos ore2 = pp.offset(16, 0, 2);
			setBlock(sp, ore2, "minecraft:diamond_ore");
			giveHotbar(sp, 1, "minecraft:bread", 2);
			waitForHotbar(context, 1, Items.BREAD);
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			setServerFood(sp, 10, 0f);
			boolean everEating = false;
			for (int i = 0; i < 80; i++) {
				context.waitTicks(1);
				everEating |= context.computeOnClient(mc -> bot.state() == BotState.EATING);
			}
			int breadWhileOff = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			assertTrue(!everEating && breadWhileOff == 2, "关掉 Auto eat 后不应进食: eating=" + everEating + " bread=" + breadWhileOff);
			waitUntilIdle(context, bot, 3000);
			int mined2 = context.computeOnClient(mc -> bot.minedCount());
			assertTrue(mined2 == 1 && isAir(context, ore2), "关掉自动进食后应照常挖到矿: " + context.computeOnClient(mc -> bot.lastSummary()));
		}
	}

	/**
	 * 副手（左手）进食：食物只放在副手、快捷栏 0..8 里没有食物时，自动进食和手动 Eat now 都要检测到并吃掉副手的食物；
	 * 吃副手不需要切换快捷栏选中格（镐子一直选中），吃完照常恢复挖矿 / 回到 IDLE。
	 */
	private void scenarioAutoEatOffhand(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.autoEat = true;
			cfg.eatThreshold = 14;
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveOffhand(sp, "minecraft:bread", 2);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForOffhand(context, Items.BREAD);

			// ① 自动进食：饥饿值 10 ≤ 14，食物只有副手里的面包
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			setServerFood(sp, 10, 0f);
			context.waitFor(mc -> bot.state() == BotState.EATING, 100);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			int selectedDuringEat = context.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
			log("autoEatOffhand label=" + label + " selected=" + selectedDuringEat);
			assertTrue(label.startsWith("Eating"), "进度应显示正在进食: " + label);
			assertTrue(selectedDuringEat == 0, "吃副手食物不应切换快捷栏选中格，实际选中 " + selectedDuringEat);
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int mined = context.computeOnClient(mc -> bot.minedCount());
			int breadLeft = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			boolean offhandIsBread = context.computeOnClient(mc -> mc.player.getOffhandItem().is(Items.BREAD));
			int food = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
			log("autoEatOffhand summary: " + summary + " mined=" + mined + " breadLeft=" + breadLeft + " food=" + food
					+ " offhandIsBread=" + offhandIsBread);
			assertTrue(offhandIsBread && breadLeft == 1, "应吃掉副手的一个面包，剩下 " + breadLeft);
			assertTrue(food >= 15, "吃完面包饥饿值应回升到阈值以上，实际 " + food);
			assertTrue(mined == 1 && isAir(context, orePos), "吃完应恢复挖矿并挖到矿: " + summary);
			assertTrue(!summary.contains("Low health") && !summary.contains("Took damage") && !summary.contains("Stopped"),
					"不应因进食出现异常停止: " + summary);

			// ② 空闲时 Eat now（requestEat）：食物仍只在副手，也要能立即吃，吃到饱为止
			setServerFood(sp, 12, 0f);
			context.waitFor(mc -> mc.player.getFoodData().getFoodLevel() == 12, 100);
			boolean requested = context.computeOnClient(mc -> bot.requestEat());
			assertTrue(requested, "副手里有食物时 Eat now 应被接受");
			context.waitFor(mc -> bot.state() == BotState.EATING, 50);
			waitUntilIdle(context, bot, 600);
			int breadAfterManual = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			int foodAfterManual = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
			String manualSummary = context.computeOnClient(mc -> bot.lastSummary());
			boolean idleAfterManual = context.computeOnClient(mc -> !bot.isBusy() && bot.state() == BotState.IDLE);
			log("autoEatOffhand manual: summary=" + manualSummary + " breadLeft=" + breadAfterManual + " food=" + foodAfterManual
					+ " idle=" + idleAfterManual);
			assertTrue(breadAfterManual == 0 && foodAfterManual == 17, "Eat now 应吃掉副手剩下的面包恢复饥饿值: bread="
					+ breadAfterManual + " food=" + foodAfterManual);
			assertTrue("Finished eating".equals(manualSummary) && idleAfterManual, "空闲手动吃完应回到 IDLE: " + manualSummary);

			// ③ 吃副手食物时原版不能顺手用主手：主手换成圆石并朝 +X 平视 2 格外的 2 格高石墙（视线与眼睛等高、命中上面那格），
			//   吃完副手面包后不能把圆石放到墙前那一格（吃完那一 tick 机器人要赶在原版 handleKeybinds 之前松开使用键）
			BlockPos here = playerPos(context);
			BlockPos wallPos = here.offset(2, 0, 0);
			BlockPos placePos = here.offset(1, 1, 0);
			setBlock(sp, wallPos, "minecraft:stone");
			setBlock(sp, wallPos.above(), "minecraft:stone");
			setBlock(sp, here.offset(1, 0, 0), "minecraft:air");
			setBlock(sp, placePos, "minecraft:air");
			setBlock(sp, placePos.above(), "minecraft:air");
			serverCommand(sp, "item replace entity @a container.0 with minecraft:cobblestone 8");
			giveOffhand(sp, "minecraft:bread", 1);
			context.waitFor(mc -> mc.player.getInventory().getItem(0).is(Items.COBBLESTONE) && mc.player.getOffhandItem().is(Items.BREAD), 200);
			context.runOnClient(mc -> {
				mc.player.getInventory().setSelectedSlot(0);
				mc.player.setYRot(-90f); // 朝 +X 看向墙块
				mc.player.setXRot(0f);
			});
			context.waitTicks(3);
			setServerFood(sp, 10, 0f);
			context.waitFor(mc -> mc.player.getFoodData().getFoodLevel() == 10, 100);
			assertTrue(context.computeOnClient(mc -> bot.requestEat()), "副手里有面包时 Eat now 应被接受");
			context.waitFor(mc -> bot.state() == BotState.EATING, 50);
			waitUntilIdle(context, bot, 600);
			boolean placeCellStillAir = isAir(context, placePos);
			int cobbleLeft = context.computeOnClient(mc -> countItem(mc, Items.COBBLESTONE));
			int breadAfterGuard = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			int foodAfterGuard = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
			log("autoEatOffhand main-hand guard: placeCellAir=" + placeCellStillAir + " cobble=" + cobbleLeft
					+ " breadLeft=" + breadAfterGuard + " food=" + foodAfterGuard);
			assertTrue(breadAfterGuard == 0 && foodAfterGuard == 15, "应吃掉副手的最后一个面包: bread="
					+ breadAfterGuard + " food=" + foodAfterGuard);
			assertTrue(placeCellStillAir && cobbleLeft == 8, "吃副手食物时不应把主手的圆石放出去: air=" + placeCellStillAir
					+ " cobble=" + cobbleLeft);
		}
	}

	/**
	 * 低血量自动吃：快捷栏里有金苹果、没有威胁时，血量被打到阈值以下进入 RETREATING，
	 * 吃金苹果/等回血到 30% 以上后切回镐子继续挖到矿，而不是直接停止。
	 */
	/**
	 * 背包自动清理（黑名单/白名单，2026-12-28）：
	 * ① 黑名单：背包 36 格全满、开着 Auto clean 时不以 Inventory full 停下，而是后台把名单里的物品（dirt/cobblestone，
	 *    快捷栏和主背包里的都算）整组扔到地上，有耐久的镐子永不丢弃，其余 stone 保留，然后照常扫描并挖到矿；
	 * ② 白名单：只保留列表里的物品（diamond/gold_ingot），没列出的 dirt 被扔，没列出的铁镐（有耐久）受保护保留；
	 * ③ 关掉 Auto clean 且背包全满：照旧以 Inventory full, stopping 停止；
	 * ④ 手动 Clean now（requestClean）：空闲时也能用，扔完清单里没东西可扔时返回 false。
	 */
	private void scenarioAutoDrop(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 8);

			// ① 黑名单
			fillInventory(sp, "minecraft:stone");
			serverCommand(sp, "item replace entity @a container.0 with minecraft:diamond_pickaxe 1");
			serverCommand(sp, "item replace entity @a container.1 with minecraft:dirt 32");
			serverCommand(sp, "item replace entity @a container.9 with minecraft:cobblestone 16");
			serverCommand(sp, "item replace entity @a container.10 with minecraft:diamond_pickaxe 1");
			context.waitFor(mc -> mc.player.getInventory().getFreeSlot() == -1
					&& countItem(mc, Items.DIRT) == 32 && countItem(mc, Items.COBBLESTONE) == 16
					&& countItem(mc, Items.DIAMOND_PICKAXE) == 2, 200);
			cfg.autoDrop = true;
			cfg.dropMode = CraftBotConfig.DROP_MODE_BLACKLIST;
			cfg.dropItems = new LinkedHashSet<>(List.of("minecraft:dirt", "minecraft:cobblestone"));
			BlockPos orePos = pp.offset(22, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);

			runCommand(context, "craftbot mine diamond");
			// 背包一满就在后台把 dirt / cobblestone 整组扔出去（client 先预测清空槽位）
			context.waitFor(mc -> countItem(mc, Items.DIRT) == 0 && countItem(mc, Items.COBBLESTONE) == 0, 100);
			int stoneLeft = context.computeOnClient(mc -> countItem(mc, Items.STONE));
			int pickLeft = context.computeOnClient(mc -> countItem(mc, Items.DIAMOND_PICKAXE));
			// 36 格：填满 stone 后把 0（镐）、1（dirt）、9（cobblestone）、10（镐）改掉 → 剩 32 格 stone
			assertTrue(stoneLeft == 32, "不在名单里的 stone 应全部保留，实际 " + stoneLeft);
			assertTrue(pickLeft == 2, "有耐久的镐子即使在名单模式外也永不丢弃，实际 " + pickLeft);
			// 服务端生成掉落物并同步到客户端
			context.waitFor(mc -> countNearbyDrops(mc, Items.DIRT, 10.0) >= 1
					&& countNearbyDrops(mc, Items.COBBLESTONE, 10.0) >= 1, 60);
			waitUntilIdle(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("autoDrop blacklist: summary=" + summary + " mined=" + mined + " stoneLeft=" + stoneLeft + " pickLeft=" + pickLeft);
			assertTrue(mined == 1 && isAir(context, orePos), "自动清理后应继续挖到矿: " + summary);
			assertTrue(!summary.contains("Inventory full"), "背包满时开着自动清理不应停下: " + summary);

			// ② 白名单：只保留 diamond / gold_ingot，dirt 扔掉；没列出的铁镐（有耐久）受保护
			BlockPos here = playerPos(context);
			BlockPos ore2 = here.offset(6, 0, 0);
			setBlock(sp, ore2, "minecraft:diamond_ore");
			fillInventory(sp, "minecraft:gold_ingot");
			serverCommand(sp, "item replace entity @a container.0 with minecraft:diamond_pickaxe 1");
			serverCommand(sp, "item replace entity @a container.1 with minecraft:diamond 5");
			serverCommand(sp, "item replace entity @a container.2 with minecraft:dirt 10");
			serverCommand(sp, "item replace entity @a container.10 with minecraft:iron_pickaxe 1");
			// 36 格先全填 gold_ingot，再改掉 0（镐）、1（diamond）、2（dirt）、10（铁镐）→ 剩 32 个金锭
			context.waitFor(mc -> mc.player.getInventory().getFreeSlot() == -1 && countItem(mc, Items.DIRT) == 10
					&& countItem(mc, Items.DIAMOND) == 5 && countItem(mc, Items.GOLD_INGOT) == 32
					&& countItem(mc, Items.IRON_PICKAXE) == 1, 200);
			cfg.dropMode = CraftBotConfig.DROP_MODE_WHITELIST;
			cfg.dropItems = new LinkedHashSet<>(List.of("minecraft:diamond", "minecraft:gold_ingot"));
			context.waitFor(mc -> mc.level.getBlockState(ore2).is(Blocks.DIAMOND_ORE), 200);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> countItem(mc, Items.DIRT) == 0 && bot.isBusy(), 100);
			int diamondLeft = context.computeOnClient(mc -> countItem(mc, Items.DIAMOND));
			int goldLeft = context.computeOnClient(mc -> countItem(mc, Items.GOLD_INGOT));
			int ironPickLeft = context.computeOnClient(mc -> countItem(mc, Items.IRON_PICKAXE));
			assertTrue(diamondLeft == 5 && goldLeft == 32, "白名单里的 diamond / gold_ingot 应全部保留: diamond=" + diamondLeft + " gold=" + goldLeft);
			assertTrue(ironPickLeft == 1, "白名单里没列出的铁镐（有耐久）也应受保护保留，实际 " + ironPickLeft);
			context.waitFor(mc -> countNearbyDrops(mc, Items.DIRT, 10.0) >= 1, 60);
			waitUntilIdle(context, bot, 6000);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			int mined2 = context.computeOnClient(mc -> bot.minedCount());
			log("autoDrop whitelist: summary=" + summary2 + " mined=" + mined2);
			assertTrue(mined2 == 1 && isAir(context, ore2), "白名单清理后应继续挖到矿: " + summary2);
			assertTrue(!summary2.contains("Inventory full"), "白名单模式下背包满也不应停下: " + summary2);

			// ③ 关掉 Auto clean 且背包全满：照旧以 Inventory full, stopping 停止（开着自动探索让任务持续超过 20 tick 的背包检查间隔）
			cfg.autoDrop = false;
			cfg.autoExplore = true;
			cfg.dropMode = CraftBotConfig.DROP_MODE_BLACKLIST;
			cfg.dropItems = new LinkedHashSet<>(List.of("minecraft:dirt"));
			fillInventory(sp, "minecraft:stone");
			// 快捷栏里要有镐子：否则启动时会因“缺少工具”直接停下，而不是走到背满检查
			serverCommand(sp, "item replace entity @a container.0 with minecraft:diamond_pickaxe 1");
			serverCommand(sp, "item replace entity @a container.1 with minecraft:dirt 8");
			context.waitFor(mc -> mc.player.getInventory().getFreeSlot() == -1 && countItem(mc, Items.DIRT) == 8, 200);
			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 600);
			String fullSummary = context.computeOnClient(mc -> bot.lastSummary());
			int dirtWhileOff = context.computeOnClient(mc -> countItem(mc, Items.DIRT));
			log("autoDrop off: summary=" + fullSummary + " dirt=" + dirtWhileOff);
			assertTrue("Inventory full, stopping".equals(fullSummary), "关掉自动清理后背包满应照旧停止: " + fullSummary);
			assertTrue(dirtWhileOff >= 8, "关掉自动清理后不应扔掉任何东西（至少还有放进去的 8 个 dirt），实际 dirt=" + dirtWhileOff);
			cfg.autoExplore = false;

			// ④ 手动 Clean now（空闲）：按已保存规则扔掉 dirt
			serverCommand(sp, "clear @a minecraft:stone 1"); // 清掉一格石头，腾出空格（背包不再全满）
			context.waitFor(mc -> mc.player.getInventory().getFreeSlot() != -1, 200);
			boolean requested = context.computeOnClient(mc -> bot.requestClean());
			assertTrue(requested, "背包里有 dirt 时 Clean now 应被接受");
			context.waitFor(mc -> countItem(mc, Items.DIRT) == 0, 100);
			context.waitFor(mc -> countNearbyDrops(mc, Items.DIRT, 10.0) >= 1, 60);
			context.waitFor(mc -> bot.lastSummary().startsWith("Dropped 1 stack(s)"), 60);
			String manualSummary = context.computeOnClient(mc -> bot.lastSummary());
			log("autoDrop manual: summary=" + manualSummary);
			boolean again = context.computeOnClient(mc -> bot.requestClean());
			assertTrue(!again, "没有匹配物品时 Clean now 应返回 false");
		}
	}

	private void scenarioLowHealthEatsAndResumes(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.minHealthPercent = 0.30;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 8);
			BlockPos orePos = pp.offset(24, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			giveHotbar(sp, 1, "minecraft:golden_apple", 2);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			waitForHotbar(context, 1, Items.GOLDEN_APPLE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(5);
			serverCommand(sp, "damage @p 16 minecraft:generic"); // 20 -> 4 HP 左右，低于 30%
			context.waitFor(mc -> bot.state() == BotState.RETREATING, 100);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			log("lowHealthEat label=" + label);
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int applesLeft = context.computeOnClient(mc -> countItem(mc, Items.GOLDEN_APPLE));
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("lowHealthEat summary: " + summary + " mined=" + mined + " applesLeft=" + applesLeft);
			assertTrue(applesLeft < 2, "应吃掉至少一个金苹果来回血，剩余 " + applesLeft);
			assertTrue(mined == 1, "回血后应继续挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(!summary.contains("Low health"), "回血成功后不应以 Low health 停止: " + summary);
		}
	}

	/**
	 * 传送门返回（自动找地狱门）：机器人在地狱挖矿时死了、重生在主世界（世界出生点）。
	 * ① 开着 Auto portal（默认）：复活后进入 PORTAL 状态，在已加载区块里找到点亮的下界传送门，走进去站 4 秒被传回地狱，
	 *    到达后重新扫描并把地狱石室里的下界石英矿挖掉（minedCount 保留），之后以 /craftbot stop 正常停止；
	 * ② 关掉 Auto portal：同样在地狱挖矿时被杀、复活在主世界后，不会去找传送门也不进入 PORTAL 状态，
	 *    主世界扫不到石英矿直接以 no mineable target ore found 停止，地狱里的矿还在原地。
	 */
	private void scenarioPortalReturn(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.autoPortal = true;
			quietMobWorld(sp);
			serverCommand(sp, "gamerule keep_inventory true");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			// 主世界：平顶世界地面在 y=-60，这里在 y=64 另搭一层高台，上面建一个点亮的下界传送门并把世界出生点设在高台上
			int baseY = 64;
			BlockPos pp = playerPos(context);
			int ox = pp.getX();
			int oz = pp.getZ();
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(ox - 6, baseY - 1, oz - 6, ox + 12,
					baseY - 1, oz + 6));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(ox - 6, baseY, oz - 6, ox + 12,
					baseY + 6, oz + 6));
			int portalX = ox + 6;
			int portalZ = oz;
			// 黑曜石框（4×5，内空 2×3，x 轴朝向）+ 点亮的传送门方块
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(portalX - 1, baseY - 1, portalZ,
					portalX + 2, baseY - 1, portalZ));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(portalX - 1, baseY, portalZ,
					portalX - 1, baseY + 3, portalZ));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(portalX + 2, baseY, portalZ,
					portalX + 2, baseY + 3, portalZ));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(portalX - 1, baseY + 3, portalZ,
					portalX + 2, baseY + 3, portalZ));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:nether_portal[axis=x]".formatted(portalX, baseY, portalZ,
					portalX + 1, baseY + 2, portalZ));
			serverCommand(sp, "setworldspawn %d %d %d".formatted(ox, baseY, oz));
			teleportTo(context, sp, new BlockPos(ox, baseY, oz));

			// 地狱侧：主世界传送门坐标 /8 对应的目的地附近埋一个封闭石室（内部清空到 y=127，
			// 否则高度图会把洞顶当遮挡，服务器就不在石室里生成回程传送门了），石室里放一块下界石英矿
			int nx = Math.floorDiv(portalX, 8);
			int nz = Math.floorDiv(portalZ, 8);
			int half = 12;
			// 地狱里还没有玩家，区块没加载，/fill 和 /setblock 会报 "That position is not loaded"：先在地狱侧强制加载这片区块
			serverCommand(sp, "execute in minecraft:the_nether run forceload add %d %d %d %d".formatted(nx - 32, nz - 32,
					nx + 32, nz + 32));
			serverCommand(sp, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:stone".formatted(
					nx - half - 1, baseY - 14, nz - half - 1, nx + half + 1, baseY + 14, nz + half + 1));
			serverCommand(sp, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:air".formatted(
					nx - half, baseY, nz - half, nx + half, baseY + 31, nz + half));
			serverCommand(sp, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:air".formatted(
					nx - half, baseY + 32, nz - half, nx + half, 127, nz + half));
			BlockPos quartz1 = new BlockPos(nx + 4, baseY, nz);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz1.getX(), quartz1.getY(), quartz1.getZ()));

			// 把玩家送进地狱石室：机器人在地狱干活
			sp.getServer().runOnServer(server -> {
				ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
				player.teleportTo(server.getLevel(Level.NETHER), nx - 3 + 0.5, baseY, nz + 0.5, Set.of(),
						player.getYRot(), 0f, false);
			});
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.NETHER) && mc.player != null
					&& mc.getConnection() != null && mc.getConnection().hasClientLoaded()
					&& mc.level.hasChunkAt(mc.player.blockPosition()), 1200);
			context.waitFor(mc -> mc.level.getBlockState(quartz1).is(Blocks.NETHER_QUARTZ_ORE), 600);
			context.waitTicks(10);
			log("portalReturn: in nether at " + playerPos(context));

			// ① Auto portal 开：地狱挖矿途中被杀 → 重生在主世界 → 自动找传送门回到地狱继续把石英矿挖掉
			runCommand(context, "craftbot mine quartz");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING || bot.state() == BotState.MINING, 600);
			serverCommand(sp, "execute in minecraft:the_nether run kill @p");
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD)
					&& mc.player != null && !mc.player.isDeadOrDying() && mc.player.getHealth() > 0f, 600);
			context.waitFor(mc -> bot.state() == BotState.PORTAL, 300);
			log("portalReturn: portal state label=" + context.computeOnClient(mc -> bot.progressLabel()));
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.NETHER)
					&& mc.getConnection() != null && mc.getConnection().hasClientLoaded(), 1600);
			context.waitFor(mc -> bot.state() != BotState.PORTAL, 400);
			log("portalReturn: back in nether, state=" + context.computeOnClient(mc -> bot.state()) + " label="
					+ context.computeOnClient(mc -> bot.progressLabel()) + " at " + playerPos(context));
			context.waitFor(mc -> bot.minedCount() >= 1, 2400);
			context.waitFor(mc -> mc.level.getBlockState(quartz1).isAir(), 200);
			String summary1 = context.computeOnClient(mc -> bot.lastSummary());
			log("portalReturn: mined quartz in nether, summary=" + summary1 + " at " + playerPos(context));
			assertTrue(isAir(context, quartz1), "传回地狱后应把石英矿挖掉");
			assertTrue(!summary1.contains("stopping"), "自动找传送门返回途中不应停止: " + summary1);
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);

			// ② Auto portal 关：再在地狱挖矿时被杀 → 复活在主世界后不去找传送门，主世界扫不到石英矿直接停止
			cfg.autoPortal = false;
			BlockPos quartz2 = new BlockPos(nx - 8, baseY, nz + 4);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz2.getX(), quartz2.getY(), quartz2.getZ()));
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.NETHER)
					&& mc.level.getBlockState(quartz2).is(Blocks.NETHER_QUARTZ_ORE)
					&& mc.getConnection() != null && mc.getConnection().hasClientLoaded(), 400);
			context.waitTicks(10);
			runCommand(context, "craftbot mine quartz");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING || bot.state() == BotState.MINING, 600);
			serverCommand(sp, "execute in minecraft:the_nether run kill @p");
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD)
					&& mc.player != null && !mc.player.isDeadOrDying() && mc.player.getHealth() > 0f, 600);
			boolean sawPortalOff = false;
			for (int i = 0; i < 200 && bot.isBusy(); i++) {
				context.waitTicks(1);
				sawPortalOff |= context.computeOnClient(mc -> bot.state()) == BotState.PORTAL;
			}
			waitUntilIdle(context, bot, 600);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			boolean stillNetherQuartz = sp.getServer().computeOnServer(server -> server.getLevel(Level.NETHER)
					.getBlockState(quartz2).is(Blocks.NETHER_QUARTZ_ORE));
			log("portalReturn off: sawPortal=" + sawPortalOff + " summary=" + summary2 + " oreStillThere="
					+ stillNetherQuartz);
			assertTrue(!sawPortalOff, "关掉 Auto portal 后不应进入 PORTAL 状态去找传送门");
			assertTrue(summary2.contains("no mineable target ore found"),
					"关掉 Auto portal 后在主世界扫不到石英矿应直接停止: " + summary2);
			assertTrue(stillNetherQuartz, "关掉 Auto portal 后不应回到地狱挖矿");

			// ③ 不是死了也行：现在玩家在主世界（刚复活在出生点高台），直接下命令挖只在地狱生成的下界石英
			//    → 不在主世界空扫，立刻进入 PORTAL 状态找最近点亮的传送门、走进去传到地狱，到达后再扫描并把石英矿挖掉
			cfg.autoPortal = true;
			cfg.autoExplore = true; // 就算开着自动探索，也只该去下界找矿而不是在主世界探索
			BlockPos quartz3 = new BlockPos(nx + 4, baseY, nz);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz3.getX(), quartz3.getY(), quartz3.getZ()));
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD), 100);
			context.waitTicks(5);
			runCommand(context, "craftbot mine quartz");
			BotState stateAfterCommand = context.computeOnClient(mc -> bot.state());
			String labelAfterCommand = context.computeOnClient(mc -> bot.progressLabel());
			log("portalFirst: state right after command=" + stateAfterCommand + " label=" + labelAfterCommand);
			// 传送门就在 6 格外的出生点高台上：命令发下去两 tick 内已经找到门并在走过去了（PORTAL 找门 → PLANNING → EXECUTING）
			assertTrue(stateAfterCommand == BotState.PORTAL || stateAfterCommand == BotState.PLANNING
					|| stateAfterCommand == BotState.EXECUTING, "主世界挖下界石英应直接进入找传送门的流程，实际 " + stateAfterCommand
							+ " / " + labelAfterCommand);
			assertTrue(!labelAfterCommand.startsWith("Scanning"), "不应先在主世界扫描加载区块: " + labelAfterCommand);
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.NETHER)
					&& mc.getConnection() != null && mc.getConnection().hasClientLoaded(), 1600);
			context.waitFor(mc -> bot.state() != BotState.PORTAL, 400);
			log("portalFirst: arrived in nether, state=" + context.computeOnClient(mc -> bot.state()) + " at "
					+ playerPos(context));
			context.waitFor(mc -> bot.minedCount() >= 1, 2400);
			context.waitFor(mc -> mc.level.getBlockState(quartz3).isAir(), 200);
			String summary3 = context.computeOnClient(mc -> bot.lastSummary());
			log("portalFirst: mined quartz in nether, summary=" + summary3 + " at " + playerPos(context));
			assertTrue(isAir(context, quartz3), "主世界下命令挖下界石英 → 找门传到地狱后应把石英矿挖掉");
			assertTrue(context.computeOnClient(mc -> mc.level.dimension().equals(Level.NETHER)),
					"挖完后机器人应在地狱");
			assertTrue(!summary3.contains("stopping"), "找传送门去下界挖矿途中不应停止: " + summary3);
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);
		}
	}

	/**
	 * 嵌在山坡里的传送门（用户实测“找不到/走不进去”的那类）：
	 * ① 3 宽 × 3 高的传送门嵌进石坡，底排黑曜石与地面齐平，门前一排苔石 + 一排平滑石台阶，两侧和上方都是实心山坡，只留正面一个 3 格宽的入口；
	 * ② 2 宽 × 3 高的传送门抬高 1 格（底排黑曜石在地面上一层），门前只有一块垫脚方块，要跳两级台阶才能走进去。
	 * 机器人站在门口几格外的平地上，命令挖只在下界生成的下界石英：必须找到门、走进去、被传到下界。
	 */
	private void scenarioPortalRecessed(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.autoPortal = true;
			quietMobWorld(sp);
			serverCommand(sp, "gamerule keep_inventory true");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			int baseY = 64;
			BlockPos pp = playerPos(context);
			int ox = pp.getX();
			int oz = pp.getZ();
			// 主世界平顶高台：地面 y=63（顶面 baseY），下面几层实心石头（下半砖嵌进地面时脚下有支撑），上方清空
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(ox - 8, baseY - 4, oz - 8, ox + 14,
					baseY - 1, oz + 10));
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(ox - 8, baseY, oz - 8, ox + 14,
					baseY + 9, oz + 10));

			// ① 3×3 内空（5×5 框）的传送门嵌进山坡：底排黑曜石在 y=baseY-1（与地面齐平），内空 baseY..baseY+2
			int px = ox + 6;
			int pz = oz;
			buildRecessedPortal(sp, px, pz, baseY - 1, 3);

			// 地狱侧石室 + 石英矿（与 scenarioPortalReturn 相同）
			int nx = Math.floorDiv(px, 8);
			int nz = Math.floorDiv(pz, 8);
			int half = 12;
			serverCommand(sp, "execute in minecraft:the_nether run forceload add %d %d %d %d".formatted(nx - 32, nz - 32,
					nx + 32, nz + 32));
			serverCommand(sp, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:stone".formatted(
					nx - half - 1, baseY - 14, nz - half - 1, nx + half + 1, baseY + 14, nz + half + 1));
			serverCommand(sp, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:air".formatted(
					nx - half, baseY, nz - half, nx + half, 127, nz + half));
			BlockPos quartz1 = new BlockPos(nx + 4, baseY, nz);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz1.getX(), quartz1.getY(), quartz1.getZ()));

			// 玩家站在门口几格外的平地上（与截图一致：正对传送门，门前有台阶）
			teleportTo(context, sp, new BlockPos(px, baseY, pz + 5));
			context.waitTicks(5);
			context.waitFor(mc -> mc.level.getBlockState(new BlockPos(px, baseY, pz)).is(Blocks.NETHER_PORTAL), 200);

			runCommand(context, "craftbot mine quartz");
			boolean arrived = waitForDimension(context, Level.NETHER, 1400);
			String summary1 = context.computeOnClient(mc -> bot.lastSummary());
			log("portalRecessed ①: arrived=" + arrived + " summary=" + summary1 + " at " + playerPos(context));
			assertTrue(arrived, "3 宽嵌坡传送门：机器人应找到门并走进去传到下界，实际 " + summary1 + " / "
					+ context.computeOnClient(mc -> bot.progressLabel()));
			context.waitFor(mc -> bot.minedCount() >= 1, 2400);
			assertTrue(isAir(context, quartz1), "传到下界后应把石英矿挖掉");
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);

			// 回到主世界，测 ② 抬高一格的传送门
			sp.getServer().runOnServer(server -> {
				ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
				player.teleportTo(server.getLevel(Level.OVERWORLD), px + 0.5, baseY + 1.0, pz + 5.5, Set.of(), 0f, 0f, false);
			});
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD)
					&& mc.player != null && mc.getConnection() != null && mc.getConnection().hasClientLoaded(), 600);
			context.waitTicks(10);
			// 把 ① 的门拆掉，原地建 ② 抬高一格的 2 宽传送门（底排黑曜石在 baseY，内空 baseY+1..baseY+3，门前一块垫脚方块）
			serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(px - 3, baseY, pz - 3, px + 3, baseY + 6, pz + 2));
			buildRecessedPortal(sp, px, pz, baseY, 2);
			serverCommand(sp, "setblock %d %d %d minecraft:mossy_cobblestone".formatted(px, baseY - 1, pz + 1));
			context.waitFor(mc -> mc.level.getBlockState(new BlockPos(px, baseY + 1, pz)).is(Blocks.NETHER_PORTAL), 200);
			BlockPos quartz2 = new BlockPos(nx + 4, baseY, nz);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz2.getX(), quartz2.getY(), quartz2.getZ()));
			teleportTo(context, sp, new BlockPos(px, baseY, pz + 5));
			context.waitTicks(5);
			runCommand(context, "craftbot mine quartz");
			boolean arrived2 = waitForDimension(context, Level.NETHER, 1400);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			log("portalRecessed ②: arrived=" + arrived2 + " summary=" + summary2 + " at " + playerPos(context));
			assertTrue(arrived2, "抬高一格、门前有垫脚方块的传送门：机器人应跳上去走进去传到下界，实际 " + summary2 + " / "
					+ context.computeOnClient(mc -> bot.progressLabel()));
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);

			// ③ 出生点就贴在门口（截图里机器人在门前“找门”却走不进去的情形）：应直接迈进门，不走寻路
			sp.getServer().runOnServer(server -> {
				ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
				player.teleportTo(server.getLevel(Level.OVERWORLD), px + 0.5, baseY, pz + 3.5, Set.of(), 0f, 0f, false);
			});
			context.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD)
					&& mc.player != null && mc.getConnection() != null && mc.getConnection().hasClientLoaded(), 600);
			context.waitTicks(10);
			serverCommand(sp, "execute in minecraft:the_nether run setblock %d %d %d minecraft:nether_quartz_ore"
					.formatted(quartz2.getX(), quartz2.getY(), quartz2.getZ()));
			context.waitTicks(5);
			runCommand(context, "craftbot mine quartz");
			boolean arrived3 = waitForDimension(context, Level.NETHER, 1400);
			String summary3 = context.computeOnClient(mc -> bot.lastSummary());
			log("portalRecessed ③: arrived=" + arrived3 + " summary=" + summary3 + " at " + playerPos(context));
			assertTrue(arrived3, "站在门口两格内的传送门：机器人应直接走进去，实际 " + summary3 + " / "
					+ context.computeOnClient(mc -> bot.progressLabel()));
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);
		}
	}

	/**
	 * 在 (px, pz) 建一个正面朝 +z、嵌进石坡的传送门：底排黑曜石在 bottomY，内空宽 interiorW、高 3。
	 * 两侧和上方是石坡，身后是石头；门前一排苔石 + 一排平滑石台阶（与地面齐平），两侧是抬高的草方块土坡，只留正面入口。
	 */
	private static void buildRecessedPortal(TestSingleplayerContext sp, int px, int pz, int bottomY, int interiorW) {
		int half = (interiorW - 1) / 2;
		int x0 = px - half;
		int x1 = px + half;
		int frameX0 = x0 - 1;
		int frameX1 = x1 + 1;
		int groundY = bottomY;
		// 框：底排、两侧立柱、顶排
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(frameX0, bottomY, pz, frameX1, bottomY, pz));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(frameX0, bottomY + 1, pz, frameX0, bottomY + 4, pz));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(frameX1, bottomY + 1, pz, frameX1, bottomY + 4, pz));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:obsidian".formatted(frameX0, bottomY + 4, pz, frameX1, bottomY + 4, pz));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:nether_portal[axis=x]".formatted(x0, bottomY + 1, pz, x1,
				bottomY + 3, pz));
		// 身后的山坡
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(frameX0 - 1, groundY, pz - 3, frameX1 + 1,
				groundY + 6, pz - 1));
		// 两侧山坡（在传送门平面和门前一格）
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(frameX0 - 2, groundY, pz, frameX0 - 1,
				groundY + 6, pz + 1));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(frameX1 + 1, groundY, pz, frameX1 + 2,
				groundY + 6, pz + 1));
		// 门楣上方的山体
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(frameX0 - 1, bottomY + 5, pz, frameX1 + 1,
				groundY + 6, pz + 1));
		// 门前：一排苔石 + 一排平滑石台阶（都在地面高度），两侧草方块土坡把门口围成 3 格宽的凹槽
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:mossy_cobblestone".formatted(x0, groundY - 1, pz + 1, x1,
				groundY - 1, pz + 1));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:smooth_stone_slab[type=bottom]".formatted(x0, groundY - 1,
				pz + 2, x1, groundY - 1, pz + 2));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:grass_block".formatted(frameX0 - 2, groundY, pz + 1,
				frameX0 - 1, groundY, pz + 2));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:grass_block".formatted(frameX1 + 1, groundY, pz + 1,
				frameX1 + 2, groundY, pz + 2));
	}

	/** 等客户端进入指定维度并加载完成；超时返回 false。 */
	private static boolean waitForDimension(ClientGameTestContext context, net.minecraft.resources.ResourceKey<Level> dim,
			int timeoutTicks) {
		for (int i = 0; i < timeoutTicks; i++) {
			boolean ok = context.computeOnClient(mc -> mc.level != null && mc.level.dimension().equals(dim)
					&& mc.player != null && mc.getConnection() != null && mc.getConnection().hasClientLoaded()
					&& !mc.player.isDeadOrDying());
			if (ok) {
				return true;
			}
			context.waitTicks(1);
		}
		return false;
	}

	/**
	 * 自动复活（2026-12-28）：挖矿途中被 /kill @p 杀死（任何死因都走同一个 isDeadOrDying 检测）后：
	 * ① 开着 Auto respawn（默认）：进入 RESPAWNING，机器人自己发复活请求（等价于点死亡界面的 Respawn 按钮），客户端换成新的
	 *    玩家对象后在新位置重新扫描，把同一块矿继续挖完（minedCount 保留），不以死亡原因停止；
	 * ② 关掉 Auto respawn：恢复旧行为，以 Player died, stopping 停止、不再继续挖；
	 * ③ 死亡循环保护：60 秒内连续死亡 5 次 → 第 5 次不再复活，以 Died 5 times within 60 seconds, stopping 停止。
	 */
	private void scenarioAutoRespawn(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			quietMobWorld(sp);
			// 死亡不掉落：复活后镐子还在，能继续挖矿（没开 keepInventory 时物品掉在死亡点，复活后空手继续任务）
			serverCommand(sp, "gamerule keep_inventory true");
			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 30, 8);
			// 复活点固定在平台上，复活后就在原地重新扫描
			serverCommand(sp, "setworldspawn %d %d %d".formatted(pp.getX(), pp.getY(), pp.getZ()));
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);

			// ① 开着 Auto respawn：被 /kill 后自动复活并继续挖到矿
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			Object oldPlayer = context.computeOnClient(mc -> mc.player);
			serverCommand(sp, "kill @p");
			boolean sawRespawning = false;
			boolean sawNewPlayer = false;
			for (int i = 0; i < 200 && !sawNewPlayer; i++) {
				context.waitTicks(1);
				RespawnSample sample = context.computeOnClient(
						mc -> new RespawnSample(mc.player, bot.state(), mc.player.isDeadOrDying(), mc.player.getHealth()));
				sawRespawning |= sample.state() == BotState.RESPAWNING;
				sawNewPlayer = sample.player() != oldPlayer && !sample.dead() && sample.health() > 0f;
			}
			log("autoRespawn: sawRespawning=" + sawRespawning + " sawNewPlayer=" + sawNewPlayer);
			assertTrue(sawRespawning, "死亡后应进入 RESPAWNING 状态");
			assertTrue(sawNewPlayer, "机器人应自己复活（客户端换成新的存活的 LocalPlayer）");
			assertTrue(context.computeOnClient(mc -> bot.isBusy()), "复活后应继续任务而不是停止");
			waitUntilIdle(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("autoRespawn: summary=" + summary + " mined=" + mined + " oreAir=" + isAir(context, orePos));
			assertTrue(mined == 1 && isAir(context, orePos), "复活后应继续把矿挖掉: " + summary);
			assertTrue(!summary.contains("Player died") && !summary.contains("Respawn timed out") && !summary.contains("Died "),
					"开着自动复活不应以死亡相关原因停止: " + summary);

			// ② 关掉 Auto respawn：死亡恢复旧行为 Player died, stopping，矿留着不挖
			cfg.autoRespawn = false;
			BlockPos here2 = playerPos(context);
			BlockPos ore2 = here2.offset(12, 0, 0);
			setBlock(sp, ore2, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(ore2).is(Blocks.DIAMOND_ORE), 200);
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			serverCommand(sp, "kill @p");
			waitUntilIdle(context, bot, 600);
			String summary2 = context.computeOnClient(mc -> bot.lastSummary());
			log("autoRespawn off: summary=" + summary2 + " oreAir=" + isAir(context, ore2));
			assertTrue("Player died, stopping".equals(summary2), "关掉自动复活后应以 Player died, stopping 停止: " + summary2);
			assertTrue(!isAir(context, ore2), "关掉自动复活后不应再继续挖矿");
			// 手动复活（等同点死亡界面的 Respawn）回到场上，继续后面的场景
			context.runOnClient(mc -> mc.player.respawn());
			context.waitFor(mc -> mc.player != null && !mc.player.isDeadOrDying() && mc.player.getHealth() > 0f, 100);
			context.waitTicks(10);

			// ③ 死亡循环保护：60 秒内连续死亡 5 次 → 第 5 次不再复活，以 Died 5 times 停止
			cfg.autoRespawn = true;
			BlockPos here3 = playerPos(context);
			BlockPos ore3 = here3.offset(12, 0, 0);
			setBlock(sp, ore3, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(ore3).is(Blocks.DIAMOND_ORE), 200);
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			for (int death = 1; death <= CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS; death++) {
				Object before = context.computeOnClient(mc -> mc.player);
				serverCommand(sp, "kill @p");
				if (death < CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS) {
					context.waitFor(mc -> mc.player != null && mc.player != before && !mc.player.isDeadOrDying()
							&& mc.player.getHealth() > 0f, 200);
					// 复活后的新玩家在客户端加载完地形（发 ServerboundPlayerLoadedPacket）之前对伤害无敌，
					// 要等服务端 hasClientLoaded 变成 true 再杀下一次
					sp.getServer().waitFor(server -> !server.getPlayerList().getPlayers().isEmpty()
							&& server.getPlayerList().getPlayers().getFirst().connection.hasClientLoaded(), 200);
					log("death loop: respawned after death " + death);
				}
			}
			context.waitFor(mc -> !bot.isBusy() && bot.state() == BotState.IDLE && bot.lastSummary().contains("Died"), 200);
			String summary3 = context.computeOnClient(mc -> bot.lastSummary());
			log("death loop: summary=" + summary3);
			assertTrue(summary3.contains("Died 5 times within 60 seconds, stopping"), "连续死亡达到上限应停止: " + summary3);
			assertTrue(!isAir(context, ore3), "死亡循环保护停止后不应再继续挖矿");
		}
	}

	/** 自动复活场景逐 tick 采样：当前玩家对象、机器人状态、是否死亡、血量。 */
	private record RespawnSample(Object player, BotState state, boolean dead, float health) {
	}

	/**
	 * 低血量先撤再停：没有食物、自然回血关掉、有僵尸逼近时血量掉到阈值以下 → 进入 RETREATING 背离僵尸跑开
	 * （和僵尸的距离被拉开）；回不了血，最终以 Low health 停止，期间不能站着挨打致死。
	 */
	private void scenarioLowHealthRetreatsThenStops(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			cfg.minHealthPercent = 0.30;
			serverCommand(sp, "difficulty normal");
			quietMobWorld(sp);
			serverCommand(sp, "gamerule natural_health_regeneration false");

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 24, 24, 24);
			BlockPos orePos = pp.offset(20, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			BlockPos zombiePos = pp.offset(-4, 0, 0);
			serverCommand(sp, "summon minecraft:zombie %d %d %d {PersistenceRequired:1b}".formatted(
					zombiePos.getX(), zombiePos.getY(), zombiePos.getZ()));
			context.waitFor(mc -> !mc.level.getEntitiesOfClass(Zombie.class, new AABB(zombiePos).inflate(10)).isEmpty(), 200);
			serverCommand(sp, "damage @p 16 minecraft:generic"); // 20 -> 4 HP 左右
			context.waitFor(mc -> bot.state() == BotState.RETREATING, 100);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			double startDistance = context.computeOnClient(mc -> nearestZombieDistance(mc));
			double maxDistance = startDistance;
			int ticks = 0;
			while (context.computeOnClient(mc -> bot.state() == BotState.RETREATING) && ticks < 600) {
				context.waitTicks(1);
				ticks++;
				maxDistance = Math.max(maxDistance, context.computeOnClient(CraftBotClientGameTest::nearestZombieDistance));
			}
			waitUntilIdle(context, bot, 200);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			float health = context.computeOnClient(mc -> mc.player.getHealth());
			log("lowHealthRetreat label=" + label + " startDistance=" + String.format("%.1f", startDistance)
					+ " maxDistance=" + String.format("%.1f", maxDistance) + " ticks=" + ticks + " health=" + health
					+ " summary=" + summary);
			assertTrue(health > 0f, "撤退后玩家应还活着");
			assertTrue(maxDistance >= 12.0, "应背离僵尸逃到 12 格以外，实际最远 " + maxDistance);
			assertTrue(summary.contains("Low health"), "回不了血应以 Low health 停止: " + summary);
		}
	}

	private static double nearestZombieDistance(Minecraft mc) {
		double best = Double.MAX_VALUE;
		for (Zombie zombie : mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(48))) {
			if (zombie.isAlive()) {
				best = Math.min(best, zombie.distanceTo(mc.player));
			}
		}
		return best;
	}

	/**
	 * 挨打后扩大搜索：一只不动的骷髅站在 15 格外的平台另一头（超出默认 10 格警戒半径，平时不会被发现）。
	 * 机器人被一下远程伤害打到后把搜索半径临时翻倍（10 → 20）找到它 → 冲过去砍死 → 回来继续挖矿；
	 * 不再把这下伤害当成“找不到攻击者的环境伤害”。
	 */
	private void scenarioWidenedSearchAfterDamage(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			quietMobWorld(sp);

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 20, 30, 8);
			BlockPos orePos = pp.offset(24, 0, 0);
			BlockPos skeletonPos = pp.offset(-15, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:iron_sword", 1);
			giveHotbar(sp, 1, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.IRON_SWORD);
			waitForHotbar(context, 1, Items.DIAMOND_PICKAXE);
			serverCommand(sp, "summon minecraft:skeleton %d %d %d {NoAI:1b,PersistenceRequired:1b}".formatted(
					skeletonPos.getX(), skeletonPos.getY(), skeletonPos.getZ()));
			context.waitFor(mc -> !mc.level.getEntitiesOfClass(AbstractSkeleton.class, new AABB(skeletonPos).inflate(2)).isEmpty(), 200);

			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.waitTicks(5);
			serverCommand(sp, "damage @p 2 minecraft:arrow");
			context.waitFor(mc -> bot.state() == BotState.FIGHTING, 200);
			String label = context.computeOnClient(mc -> bot.progressLabel());
			log("widenedSearch label=" + label);
			waitUntilIdle(context, bot, 4000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			boolean skeletonAlive = context.computeOnClient(mc -> mc.level
					.getEntitiesOfClass(AbstractSkeleton.class, new AABB(skeletonPos).inflate(24)).stream().anyMatch(LivingEntity::isAlive));
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("widenedSearch summary: " + summary + " mined=" + mined + " skeletonAlive=" + skeletonAlive);
			assertTrue(!skeletonAlive, "15 格外的骷髅应被找出来打死");
			assertTrue(mined == 1, "打完骷髅后应继续挖到矿: " + summary);
			assertTrue(isAir(context, orePos), "矿石应已被挖掉");
			assertTrue(!summary.contains("Took") && !summary.contains("Low health"), "不应因受伤停止: " + summary);
		}
	}

	/** 测试用：午夜（僵尸不会晒太阳）+ 关闭自然刷怪，避免测试平台周围刷出额外的怪干扰断言。 */
	private static void quietMobWorld(TestSingleplayerContext sp) {
		serverCommand(sp, "time set midnight");
		serverCommand(sp, "gamerule spawn_mobs false");
		serverCommand(sp, "gamerule spawn_monsters false");
	}

	/** 运行到机器人结束（空闲且有结果），逐 tick 采样玩家血量，返回期间的最低血量。 */
	private static float waitWhileTrackingHealth(ClientGameTestContext context, BotService bot, int timeoutTicks) {
		float minHealth = Float.MAX_VALUE;
		for (int i = 0; i < timeoutTicks; i++) {
			context.waitTicks(1);
			float[] sample = context.computeOnClient(mc -> new float[] {
					mc.player.getHealth(), bot.isBusy() || bot.lastSummary().isEmpty() ? 1f : 0f });
			minHealth = Math.min(minHealth, sample[0]);
			if (sample[1] < 0.5f) {
				return minHealth;
			}
		}
		throw new AssertionError("机器人未在 " + timeoutTicks + " tick 内结束: " + context.computeOnClient(mc -> bot.lastSummary()));
	}

	/**
	 * M5：① 快捷栏里没有能挖目标矿石的工具时不扫描也不自动探索，直接停下并在聊天栏、游戏内 Toast 和 Web UI 提醒里说明缺少工具；
	 * ② 有工具但范围内没有目标矿石（主世界里没有下界石英）时，自动探索到最大距离后停下。
	 */
	private void scenarioAutoExplore(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = true;
			cfg.collectDrops = false;
			cfg.exploreStrategy = CraftBotConfig.STRATEGY_TUNNEL;
			cfg.maxExploreDistance = 48;
			BlockPos start = playerPos(context);

			// ① 没有镐子：不自动探索，直接以 Missing tool 停止并提醒
			runCommand(context, "craftbot mine diamond");
			context.waitTicks(5);
			String missingSummary = context.computeOnClient(mc -> bot.lastSummary());
			BotNotice notice = context.computeOnClient(mc -> bot.lastNotice());
			boolean refused = context.computeOnClient(mc -> !bot.isBusy() && bot.state() == BotState.IDLE);
			log("missingTool summary: " + missingSummary + " refused=" + refused + " notice=" + notice
					+ " pos=" + playerPos(context));
			assertTrue(refused, "缺少工具时不应启动任务，lastSummary=" + missingSummary);
			assertTrue(missingSummary.startsWith("Missing tool") && missingSummary.contains("Diamond"),
					"应提示缺少能挖钻石的工具: " + missingSummary);
			assertTrue(notice != null && BotNotice.KIND_MISSING_TOOL.equals(notice.kind())
					&& notice.message().equals(missingSummary), "应发布 missing_tool 提醒（Web UI 据此弹 Toast）: " + notice);
			assertTrue(chatContains(context, "Missing tool"), "游戏聊天栏应提示缺少工具");
			assertTrue(playerPos(context).equals(start), "缺少工具时不应移动/探索，实际位置 " + playerPos(context));

			// ② 有镐子且范围内没有目标矿（主世界里没有下界石英）：自动探索到最大距离后停下
			// 这里验证的是“当前维度没矿就自动探索”，所以关掉 Auto portal（否则石英只在下界生成，机器人会改成去找传送门）
			cfg.autoPortal = false;
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			runCommand(context, "craftbot mine quartz");
			waitUntilIdle(context, bot, 6000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int moved = context.computeOnClient(mc -> (int) Math.round(mc.player.position().distanceTo(
					new net.minecraft.world.phys.Vec3(start.getX() + 0.5, start.getY(), start.getZ() + 0.5))));
			log("explore summary: " + summary + " moved=" + moved);
			assertTrue(moved >= 16, "机器人应至少前进一段距离，实际移动 " + moved + " 格; " + summary);
			assertTrue(summary.contains("max exploration distance") || summary.contains("Auto-explore")
					|| summary.contains("Exploration blocked"), "应报告探索结束: " + summary);
		}
	}

	/**
	 * 7×24 连续运行：开着 continueAtExploreLimit 时，到达最大探索距离不停止，而是以当前位置重新起算继续探索。
	 * 最大探索距离设得很小（48 格），等 90 秒后机器人应该仍在忙、并且离起点已经超过上限。
	 */
	private void scenarioExploreContinuesPastLimit(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = true;
			cfg.autoPortal = false;
			cfg.collectDrops = false;
			cfg.exploreStrategy = CraftBotConfig.STRATEGY_SURFACE;
			cfg.maxExploreDistance = 48;
			cfg.continueAtExploreLimit = true;
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			BlockPos start = playerPos(context);

			runCommand(context, "craftbot mine quartz");
			int maxMoved = 0;
			long deadline = System.currentTimeMillis() + 90_000L;
			while (System.currentTimeMillis() < deadline && context.computeOnClient(mc -> bot.isBusy())) {
				context.waitTicks(20);
				BlockPos now = playerPos(context);
				maxMoved = Math.max(maxMoved, (int) Math.round(Math.hypot(now.getX() - start.getX(), now.getZ() - start.getZ())));
			}
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("exploreContinues summary: " + summary + " maxMoved=" + maxMoved);
			assertTrue(context.computeOnClient(mc -> bot.isBusy()), "开着 continueAtExploreLimit 时到达上限不应停止: " + summary);
			assertTrue(maxMoved > 48 + 8, "应越过最大探索距离 48 继续向外推进，实际最远 " + maxMoved + " 格: " + summary);
			assertTrue(!chatContains(context, "max exploration distance"), "不应以 Reached max exploration distance 停止");
			runCommand(context, "craftbot stop");
			waitUntilIdle(context, bot, 200);
		}
	}

	/** M6：镐子耐久低于阈值时停止并提示。 */
	private void scenarioDurabilityStop(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.minDurabilityPercent = 0.10;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 8, 6);
			BlockPos orePos = pp.offset(4, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			// 1561 耐久只剩 1 点 → 低于 10% 阈值
			serverCommand(sp, "item replace entity @a container.0 with minecraft:diamond_pickaxe[minecraft:damage=1560]");
			context.waitFor(mc -> mc.player.getInventory().getItem(0).is(Items.DIAMOND_PICKAXE), 200);

			runCommand(context, "craftbot mine diamond");
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			log("durability summary: " + summary);
			assertTrue(summary.contains("durability"), "应因耐久不足停止: " + summary);
			assertTrue(!isAir(context, orePos), "矿石不应被挖掉");
		}
	}

	/** 按住移动键不再停止机器人（机器人照常挖到矿）；只有停止快捷键（默认 K）才会停止。 */
	private void scenarioManualInputStop(ClientGameTestContext context) {
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;

			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 8, 24, 8);
			BlockPos orePos = pp.offset(16, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);

			runCommand(context, "craftbot mine diamond");
			// 等到机器人真的开始动起来
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			// 按住前进键一段时间：机器人不应停止，继续执行
			context.getInput().holdKey(options -> options.keyUp);
			context.waitTicks(20);
			assertTrue(bot.isBusy() && bot.state() != BotState.IDLE, "按住移动键不应停止机器人，实际状态 " + bot.state());
			context.getInput().releaseKey(options -> options.keyUp);
			waitUntilIdle(context, bot, 3000);
			String summary = context.computeOnClient(mc -> bot.lastSummary());
			int mined = context.computeOnClient(mc -> bot.minedCount());
			log("inputHeld summary: " + summary + " mined=" + mined);
			assertTrue(mined == 1 && isAir(context, orePos), "按住移动键时机器人应照常挖到矿: " + summary);

			// 第二块矿：执行中按停止快捷键（默认 K）立即停止，矿石还在
			BlockPos ore2 = pp.offset(16, 0, 2);
			setBlock(sp, ore2, "minecraft:diamond_ore");
			context.waitFor(mc -> mc.level.getBlockState(ore2).is(Blocks.DIAMOND_ORE), 200);
			runCommand(context, "craftbot mine diamond");
			context.waitFor(mc -> bot.state() == BotState.EXECUTING, 600);
			context.computeOnClient(mc -> {
				KeyMapping.click(CraftBotClient.stopKeyMapping().getDefaultKey());
				return true;
			});
			context.waitFor(mc -> !bot.isBusy() && bot.state() == BotState.IDLE, 100);
			String stopSummary = context.computeOnClient(mc -> bot.lastSummary());
			log("hotkeyStop summary: " + stopSummary);
			assertTrue(stopSummary.contains("Stopped"), "按停止快捷键应停止机器人: " + stopSummary);
			assertTrue(!isAir(context, ore2), "按停止快捷键后不应继续挖掉矿石");
		}
	}

	/** Web UI：本地 HTTP 服务提供静态页面 + JSON API（状态快照、SSE 推流、启停、配置读写）；/craftbot config 改为给出 Web UI 地址。 */
	private void scenarioWebUi(ClientGameTestContext context) {
		System.setProperty("craftbot.webui.noBrowser", "true");
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			BotService bot = enterWorld(context, sp);
			CraftBotConfig cfg = resetConfig();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			String base = WebUiServer.url();
			assertTrue(base != null, "Web UI 服务应已启动");
			log("webui base=" + base);
			HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

			// 1) 静态页面与状态快照
			HttpResponse<String> index = send(context, http, HttpRequest.newBuilder(URI.create(base)).GET().build());
			assertTrue(index.statusCode() == 200 && index.body().contains("<div id=\"root\">"),
					"应返回前端 index.html，实际 " + index.statusCode() + ": " + index.body());
			JsonObject state = getJson(context, http, base + "api/state");
			assertTrue(state.get("inWorld").getAsBoolean(), "进入世界后 inWorld 应为 true");
			assertTrue("IDLE".equals(state.get("state").getAsString()), "初始状态应为 IDLE: " + state);
			assertTrue(state.has("scan") && state.get("scan").isJsonNull(), "空闲时快照的 scan 应为 null: " + state);
			assertTrue(state.has("travel") && state.get("travel").isJsonNull(), "空闲时快照的 travel 应为 null: " + state);
			assertTrue(state.has("notice") && state.get("notice").isJsonNull(), "还没有提醒时快照的 notice 应为 null: " + state);
			assertTrue(state.getAsJsonObject("config").has("minDurabilityPercent"), "状态快照应包含配置");
			assertTrue(state.getAsJsonObject("config").has("autoEat") && state.getAsJsonObject("config").has("eatThreshold"),
					"状态快照应包含自动进食配置");
			assertTrue(state.getAsJsonArray("ores").size() == OreCatalog.GROUPS.size(), "状态快照应包含矿石目录");
			JsonObject playerState = state.getAsJsonObject("player");
			assertTrue(playerState.has("food") && playerState.has("saturation") && playerState.has("hotbarFood")
					&& playerState.has("eating"), "状态快照应包含玩家饥饿/快捷栏食物/进食状态: " + playerState);
			assertTrue(state.getAsJsonObject("limits").get("minEatThreshold").getAsInt() == CraftBotConfig.MIN_EAT_THRESHOLD
					&& state.getAsJsonObject("limits").get("maxEatThreshold").getAsInt() == CraftBotConfig.MAX_EAT_THRESHOLD,
					"状态快照应包含进食阈值上下限: " + state.getAsJsonObject("limits"));
			assertTrue(state.getAsJsonObject("config").has("autoDrop") && state.getAsJsonObject("config").has("dropMode")
					&& state.getAsJsonObject("config").has("dropItems"), "状态快照应包含自动清理配置");
			assertTrue(state.getAsJsonObject("limits").get("maxDropItems").getAsInt() == com.craftbot.config.DropRules.MAX_ITEMS,
					"状态快照应包含清理列表上限: " + state.getAsJsonObject("limits"));
			assertTrue(state.getAsJsonObject("config").has("autoRespawn")
					&& state.getAsJsonObject("config").get("autoRespawn").getAsBoolean(),
					"状态快照应包含自动复活配置且默认开启: " + state.getAsJsonObject("config"));
			assertTrue(state.getAsJsonObject("config").has("autoPortal")
					&& state.getAsJsonObject("config").get("autoPortal").getAsBoolean(),
					"状态快照应包含自动传送门返回配置且默认开启: " + state.getAsJsonObject("config"));
			assertTrue(state.getAsJsonObject("config").has("damageAction")
					&& CraftBotConfig.DAMAGE_ACTION_CONTINUE.equals(state.getAsJsonObject("config").get("damageAction").getAsString()),
					"状态快照应包含受伤处理且默认为 continue: " + state.getAsJsonObject("config"));
			assertTrue(state.getAsJsonObject("limits").get("respawnLoopMaxDeaths").getAsInt() == CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS
					&& state.getAsJsonObject("limits").get("respawnLoopWindowSeconds").getAsInt() == CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS,
					"状态快照应包含自动复活的死亡循环上限: " + state.getAsJsonObject("limits"));
			assertTrue(state.has("cleanup") && state.getAsJsonObject("cleanup").has("active")
					&& state.getAsJsonObject("cleanup").has("stacks") && state.getAsJsonObject("cleanup").has("items"),
					"状态快照应包含清理状态: " + state);
			assertTrue(playerState.has("inventory") && playerState.get("inventory").isJsonArray() && playerState.has("freeSlots"),
					"状态快照应包含背包物品与空格数: " + playerState);

			// 2) SSE 推流至少能收到一条带状态的 data 事件
			String firstEvent = firstSseData(context, base + "api/events");
			assertTrue(firstEvent != null && firstEvent.contains("\"state\""), "SSE 应推送状态快照: " + firstEvent);

			// 3) PUT /api/config 保存并规整配置
			JsonObject newConfig = state.getAsJsonObject("config").deepCopy();
			newConfig.addProperty("minDurabilityPercent", 0.25);
			newConfig.addProperty("autoExplore", true);
			newConfig.addProperty("autoEat", false);
			newConfig.addProperty("eatThreshold", 8);
			newConfig.addProperty("autoDrop", true);
			newConfig.addProperty("autoRespawn", false);
			newConfig.addProperty("autoPortal", false);
			newConfig.addProperty("damageAction", "stop");
			newConfig.addProperty("dropMode", "whitelist");
			JsonArray dropItems = new JsonArray();
			dropItems.add("Dirt");
			dropItems.add("minecraft:gold_ingot");
			dropItems.add("bad id!!");
			newConfig.add("dropItems", dropItems);
			JsonObject saved = putJson(context, http, base + "api/config", newConfig);
			assertTrue(saved.has("config") && saved.getAsJsonObject("config").get("autoExplore").getAsBoolean(),
					"保存配置应返回规整后的配置: " + saved);
			assertTrue(Math.abs(CraftBotMod.configManager().config().minDurabilityPercent - 0.25) < 1e-6
					&& CraftBotMod.configManager().config().autoExplore && !CraftBotMod.configManager().config().autoEat
					&& CraftBotMod.configManager().config().eatThreshold == 8, "保存配置应生效（含自动进食）");
			assertTrue(!CraftBotMod.configManager().config().autoRespawn, "保存配置应生效（含自动复活开关）");
			assertTrue(!CraftBotMod.configManager().config().autoPortal, "保存配置应生效（含自动传送门返回开关）");
			assertTrue(CraftBotConfig.DAMAGE_ACTION_STOP.equals(CraftBotMod.configManager().config().damageAction),
					"保存配置应生效（含受伤处理开关）");
			CraftBotConfig savedDrop = CraftBotMod.configManager().config();
			assertTrue(savedDrop.autoDrop && CraftBotConfig.DROP_MODE_WHITELIST.equals(savedDrop.dropMode)
					&& savedDrop.dropItems.equals(new LinkedHashSet<>(List.of("minecraft:dirt", "minecraft:gold_ingot"))),
					"保存配置应生效（含自动清理规则规整）: " + savedDrop.dropItems);
			JsonObject wild = newConfig.deepCopy();
			wild.addProperty("minDurabilityPercent", 5.0);
			wild.addProperty("fightRange", 999);
			wild.addProperty("eatThreshold", 99);
			wild.addProperty("damageAction", "explode");
			JsonObject normalized = putJson(context, http, base + "api/config", wild).getAsJsonObject("config");
			assertTrue(Math.abs(normalized.get("minDurabilityPercent").getAsDouble() - CraftBotConfig.MAX_DURABILITY_THRESHOLD) < 1e-6
					&& normalized.get("fightRange").getAsInt() == CraftBotConfig.MAX_FIGHT_RANGE
					&& normalized.get("eatThreshold").getAsInt() == CraftBotConfig.MAX_EAT_THRESHOLD
					&& CraftBotConfig.DAMAGE_ACTION_CONTINUE.equals(normalized.get("damageAction").getAsString()),
					"越界配置应被夹到上限、未知受伤处理应回退默认: " + normalized);
			// 4) 缺 X-CraftBot 头的写请求被拒绝（防跨站提交）
			HttpResponse<String> forbidden = send(context, http, HttpRequest.newBuilder(URI.create(base + "api/stop"))
					.POST(HttpRequest.BodyPublishers.noBody()).build());
			assertTrue(forbidden.statusCode() == 403, "缺 X-CraftBot 头的 POST 应返回 403，实际 " + forbidden.statusCode());

			// 5) POST /api/mine 启动、POST /api/stop 停止
			resetConfig();
			cfg = CraftBotMod.configManager().config();
			cfg.autoExplore = false;
			cfg.collectDrops = false;
			BlockPos pp = playerPos(context);
			buildPlatform(sp, pp, 6, 18, 6);
			BlockPos orePos = pp.offset(10, 0, 0);
			setBlock(sp, orePos, "minecraft:diamond_ore");
			giveHotbar(sp, 0, "minecraft:diamond_pickaxe", 1);
			waitForHotbar(context, 0, Items.DIAMOND_PICKAXE);
			context.waitFor(mc -> mc.level.getBlockState(orePos).is(Blocks.DIAMOND_ORE), 200);

			HttpResponse<String> unknown = postJsonRaw(context, http, base + "api/mine", "{\"ores\":[\"unobtainium\"]}");
			assertTrue(unknown.statusCode() == 400 && unknown.body().contains("Unknown ore"), "未知矿石应返回 400: " + unknown.body());
			JsonObject started = postJson(context, http, base + "api/mine", "{\"ores\":[\"diamond\"]}");
			assertTrue(started.get("ok").getAsBoolean() && started.get("message").getAsString().contains("Started")
					&& started.get("message").getAsString().contains("target diamond"), "启动应成功: " + started);
			JsonObject running = getJson(context, http, base + "api/state");
			assertTrue(running.get("busy").getAsBoolean() && running.get("activeOres").toString().contains("diamond"),
					"运行中状态应包含本次目标矿石: " + running);
			// 只有一块矿：挖完拾取后找不到别的目标会自动停下（autoExplore 关）
			context.waitFor(mc -> bot.minedCount() >= 1, 6000);
			assertTrue(isAir(context, orePos), "Web UI 启动的机器人应挖掉钻石矿");
			waitUntilIdle(context, bot, 600);
			assertTrue(getJson(context, http, base + "api/state").get("minedCount").getAsInt() >= 1,
					"结束后的状态快照应保留本次挖到的数量");

			// 开着自动探索、目标下界石英（主世界没有）：机器人会持续探索保持运行，用来验证 POST /api/stop 能停掉它
			cfg.autoExplore = true;
			JsonObject explore = postJson(context, http, base + "api/mine", "{\"ores\":[\"quartz\"]}");
			assertTrue(explore.get("message").getAsString().contains("target quartz"), "第二次启动应指定 quartz: " + explore);
			JsonObject busyState = getJson(context, http, base + "api/state");
			assertTrue(busyState.get("busy").getAsBoolean() && busyState.get("activeOres").toString().contains("quartz"),
					"运行中的状态快照应为 busy 且包含 quartz: " + busyState);
			JsonObject stopped = postJson(context, http, base + "api/stop", "");
			assertTrue(stopped.get("message").getAsString().startsWith("Stopped"), "停止应成功: " + stopped);
			assertTrue(!bot.isBusy() && bot.state() == BotState.IDLE, "停止后机器人应回到空闲");

			// 5b) POST /api/eat（Eat now 按钮）：没东西可吃 → 400；有面包且饥饿 → 空闲时也能立即吃，吃完回到 IDLE
			HttpResponse<String> nothing = postJsonRaw(context, http, base + "api/eat", "{}");
			assertTrue(nothing.statusCode() == 400 && nothing.body().contains("Nothing to eat"),
					"没东西可吃时 /api/eat 应返回 400: " + nothing.statusCode() + " " + nothing.body());
			giveHotbar(sp, 1, "minecraft:bread", 1);
			waitForHotbar(context, 1, Items.BREAD);
			setServerFood(sp, 12, 0f);
			context.waitFor(mc -> mc.player.getFoodData().getFoodLevel() == 12, 100);
			JsonObject beforeEat = getJson(context, http, base + "api/state");
			assertTrue(beforeEat.getAsJsonObject("player").get("hotbarFood").getAsInt() >= 1
					&& beforeEat.getAsJsonObject("player").get("food").getAsInt() == 12,
					"快照应反映玩家饥饿值与快捷栏食物: " + beforeEat.getAsJsonObject("player"));
			JsonObject eating = postJson(context, http, base + "api/eat", "{}");
			assertTrue(eating.get("ok").getAsBoolean() && eating.get("message").getAsString().contains("Eating"),
					"Eat now 应被接受: " + eating);
			context.waitFor(mc -> bot.state() == BotState.EATING, 50);
			waitUntilIdle(context, bot, 600);
			int breadLeft = context.computeOnClient(mc -> countItem(mc, Items.BREAD));
			int foodAfter = context.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
			assertTrue(breadLeft == 0 && foodAfter > 12, "Eat now 应吃掉面包并恢复饥饿值: bread=" + breadLeft + " food=" + foodAfter);
			assertTrue(context.computeOnClient(mc -> !bot.isBusy() && bot.state() == BotState.IDLE
					&& "Finished eating".equals(bot.lastSummary())), "空闲时吃完应回到 IDLE");

			// 5c) POST /api/clean（Clean now）：没有匹配物品 → 400；有匹配的 dirt → 200，后台整组扔掉并更新快照
			CraftBotConfig dropCfg = CraftBotMod.configManager().config();
			dropCfg.dropMode = CraftBotConfig.DROP_MODE_BLACKLIST;
			dropCfg.dropItems = new LinkedHashSet<>(List.of("minecraft:dirt"));
			HttpResponse<String> nothingToDrop = postJsonRaw(context, http, base + "api/clean", "{}");
			assertTrue(nothingToDrop.statusCode() == 400 && nothingToDrop.body().contains("Nothing to drop"),
					"没有匹配物品时 /api/clean 应返回 400: " + nothingToDrop.statusCode() + " " + nothingToDrop.body());
			serverCommand(sp, "item replace entity @a container.12 with minecraft:dirt 9");
			context.waitFor(mc -> countItem(mc, Items.DIRT) == 9, 200);
			JsonObject beforeClean = getJson(context, http, base + "api/state");
			JsonObject playerBefore = beforeClean.getAsJsonObject("player");
			JsonObject dirtEntry = null;
			for (JsonElement entry : playerBefore.getAsJsonArray("inventory")) {
				if ("minecraft:dirt".equals(entry.getAsJsonObject().get("id").getAsString())) {
					dirtEntry = entry.getAsJsonObject();
				}
			}
			assertTrue(dirtEntry != null && dirtEntry.get("slot").getAsInt() == 12 && dirtEntry.get("count").getAsInt() == 9
					&& dirtEntry.get("droppable").getAsBoolean() && !dirtEntry.get("damageable").getAsBoolean(),
					"状态快照的背包应包含 dirt 且标记为可丢弃: " + playerBefore.getAsJsonArray("inventory"));
			assertTrue(playerBefore.get("freeSlots").getAsInt() == 36 - countOccupiedSlots(context), "快照里的空格数应正确: " + playerBefore.get("freeSlots"));
			JsonObject cleaned = postJson(context, http, base + "api/clean", "{}");
			assertTrue(cleaned.get("ok").getAsBoolean() && cleaned.get("message").getAsString().contains("Cleaning"),
					"Clean now 应被接受: " + cleaned);
			context.waitFor(mc -> countItem(mc, Items.DIRT) == 0, 100);
			context.waitTicks(5);
			JsonObject afterClean = getJson(context, http, base + "api/state");
			assertTrue(!afterClean.getAsJsonObject("cleanup").get("active").getAsBoolean()
					&& afterClean.getAsJsonObject("cleanup").get("stacks").getAsInt() == 1
					&& afterClean.getAsJsonObject("cleanup").get("items").getAsInt() == 9,
					"清理完成后快照应记录扔掉了 1 组 9 个: " + afterClean.getAsJsonObject("cleanup"));

			// 6) /craftbot config 不再打开游戏内界面，而是给出 Web UI 地址
			runCommand(context, "craftbot config");
			context.waitTicks(5);
			assertTrue(chatContains(context, "Web UI: " + base), "命令应反馈 Web UI 地址");
			assertTrue(context.computeOnClient(mc -> mc.gui.screen() == null), "/craftbot config 不应再打开游戏内界面");

			// 7) 矿石图标：游戏内原版物品渲染管线生成的方块图标 PNG（每个矿石一张、可解码、带缓存），未知矿石 404
			// gametest 客户端的工作目录就是 build/run/clientGameTest
			Path iconDir = Path.of("ore-icons");
			try {
				Files.createDirectories(iconDir);
			} catch (java.io.IOException e) {
				throw new AssertionError("无法创建图标留档目录: " + iconDir, e);
			}
			JsonArray oreList = state.getAsJsonArray("ores");
			Map<String, byte[]> icons = new HashMap<>();
			for (JsonElement oreElement : oreList) {
				String oreId = oreElement.getAsJsonObject().get("id").getAsString();
				HttpResponse<byte[]> icon = getBytes(context, http, base + "api/ore-icons/" + oreId + ".png");
				assertTrue(icon.statusCode() == 200 && "image/png".equals(icon.headers().firstValue("Content-Type").orElse("")),
						oreId + " 图标应返回 image/png，实际 " + icon.statusCode() + " " + icon.headers().firstValue("Content-Type"));
				byte[] png = icon.body();
				NativeImage image;
				try {
					image = NativeImage.read(png);
				} catch (java.io.IOException e) {
					throw new AssertionError(oreId + " 图标应能解码为 PNG: " + e, e);
				}
				try {
					assertTrue(image.getWidth() == 128 && image.getHeight() == 128,
							oreId + " 图标应为 128×128: " + image.getWidth() + "x" + image.getHeight());
					int opaque = 0;
					Set<Integer> colors = new HashSet<>();
					for (int y = 0; y < image.getHeight(); y++) {
						for (int x = 0; x < image.getWidth(); x++) {
							int argb = image.getPixel(x, y);
							if ((argb >>> 24) > 200) {
								opaque++;
								colors.add(argb);
							}
						}
					}
					assertTrue(opaque > image.getWidth() * image.getHeight() / 4,
							oreId + " 图标应画出不透明的方块主体，实际 " + opaque + " 像素");
					assertTrue(colors.size() > 16, oreId + " 图标应有多色矿石纹理，实际 " + colors.size() + " 种颜色");
				} finally {
					image.close();
				}
				// 留档供人工核对渲染效果（同 overlay 场景的截图）
				try {
					Files.write(iconDir.resolve(oreId + ".png"), png);
				} catch (java.io.IOException e) {
					throw new AssertionError("无法写入图标留档: " + oreId, e);
				}
				icons.put(oreId, png);
			}
			assertTrue(icons.size() == OreCatalog.GROUPS.size(), "每个矿石都应有图标: " + icons.keySet());
			assertTrue(new HashSet<>(icons.values().stream().map(Arrays::hashCode).toList()).size() == icons.size(),
					"不同矿石图标应各不相同");
			HttpResponse<byte[]> iconAgain = getBytes(context, http, base + "api/ore-icons/diamond.png");
			assertTrue(Arrays.equals(icons.get("diamond"), iconAgain.body()), "重复请求应命中缓存并返回相同字节");
			HttpResponse<byte[]> unknownIcon = getBytes(context, http, base + "api/ore-icons/unobtainium.png");
			assertTrue(unknownIcon.statusCode() == 404, "未知矿石图标应返回 404，实际 " + unknownIcon.statusCode());
		} finally {
			System.clearProperty("craftbot.webui.noBrowser");
		}
	}

	/**
	 * 在后台线程发 HTTP 请求，同时在测试线程里持续 waitTicks 推进客户端循环。
	 * 客户端 gametest 的客户端主线程只在测试线程请求 tick 时前进；Web 服务的处理线程要把读写游戏状态的任务
	 * submit 回主线程，如果测试线程直接阻塞在 http.send 上就会互相等待到超时。
	 */
	private static <T> T awaitHttp(ClientGameTestContext context, Supplier<T> request, int timeoutTicks) {
		CompletableFuture<T> future = CompletableFuture.supplyAsync(request);
		for (int i = 0; i < timeoutTicks && !future.isDone(); i++) {
			context.waitTicks(1);
		}
		if (!future.isDone()) {
			throw new AssertionError("HTTP 请求在 " + timeoutTicks + " tick 内没有完成");
		}
		try {
			return future.get();
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof AssertionError error) {
				throw error;
			}
			if (cause instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new AssertionError(cause);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError(e);
		}
	}

	private static HttpResponse<String> send(ClientGameTestContext context, HttpClient http, HttpRequest request) {
		return awaitHttp(context, () -> {
			try {
				return http.send(request, HttpResponse.BodyHandlers.ofString());
			} catch (Exception e) {
				throw new AssertionError("HTTP 请求失败: " + request.uri() + " " + e, e);
			}
		}, 200);
	}

	private static JsonObject getJson(ClientGameTestContext context, HttpClient http, String url) {
		HttpResponse<String> response = send(context, http, HttpRequest.newBuilder(URI.create(url)).GET().build());
		assertTrue(response.statusCode() == 200, "GET " + url + " 应返回 200，实际 " + response.statusCode() + ": " + response.body());
		return JsonParser.parseString(response.body()).getAsJsonObject();
	}

	/** 取二进制响应体（任意状态码都原样返回，由调用方断言）。 */
	private static HttpResponse<byte[]> getBytes(ClientGameTestContext context, HttpClient http, String url) {
		return awaitHttp(context, () -> {
			try {
				return http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
			} catch (Exception e) {
				throw new AssertionError("HTTP 请求失败: " + url + " " + e, e);
			}
		}, 400);
	}

	private static HttpResponse<String> postJsonRaw(ClientGameTestContext context, HttpClient http, String url, String body) {
		return send(context, http, HttpRequest.newBuilder(URI.create(url)).header("X-CraftBot", "1")
				.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build());
	}

	private static JsonObject postJson(ClientGameTestContext context, HttpClient http, String url, String body) {
		HttpResponse<String> response = postJsonRaw(context, http, url, body);
		assertTrue(response.statusCode() == 200, "POST " + url + " 应返回 200，实际 " + response.statusCode() + ": " + response.body());
		return JsonParser.parseString(response.body()).getAsJsonObject();
	}

	private static JsonObject putJson(ClientGameTestContext context, HttpClient http, String url, JsonObject body) {
		HttpResponse<String> response = send(context, http, HttpRequest.newBuilder(URI.create(url)).header("X-CraftBot", "1")
				.header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body.toString())).build());
		assertTrue(response.statusCode() == 200, "PUT " + url + " 应返回 200，实际 " + response.statusCode() + ": " + response.body());
		return JsonParser.parseString(response.body()).getAsJsonObject();
	}

	/** 打开 SSE 流读取第一条 data 事件后立即断开。 */
	private static String firstSseData(ClientGameTestContext context, String url) {
		return awaitHttp(context, () -> {
			try {
				URLConnection connection = URI.create(url).toURL().openConnection();
				connection.setConnectTimeout(5000);
				connection.setReadTimeout(8000);
				try (InputStream in = connection.getInputStream();
						BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
					String line;
					while ((line = reader.readLine()) != null) {
						if (line.startsWith("data: ")) {
							return line.substring("data: ".length());
						}
					}
					return null;
				}
			} catch (Exception e) {
				throw new AssertionError("读取 SSE 失败: " + e, e);
			}
		}, 200);
	}

	// ------------------------------------------------------------------ 场景基础设施

	/** 等世界加载就绪并返回机器人控制器。 */
	private static BotService enterWorld(ClientGameTestContext context, TestSingleplayerContext sp) {
		context.waitFor(mc -> mc.player != null && mc.level != null, WORLD_LOAD_TIMEOUT_TICKS);
		context.waitTicks(20);
		return CraftBotClient.botController();
	}

	/** 把配置恢复为测试用的默认值。 */
	private static CraftBotConfig resetConfig() {
		CraftBotConfig cfg = CraftBotMod.configManager().config();
		cfg.targets = OreCatalog.defaultEnabled();
		cfg.minDurabilityPercent = 0.10;
		cfg.allowToolBreak = false;
		cfg.toolSwitch = true;
		cfg.collectDrops = true;
		cfg.autoExplore = false;
		cfg.exploreStrategy = CraftBotConfig.STRATEGY_SURFACE;
		cfg.maxExploreDistance = 512;
		// 旧行为：到达最大探索距离就停止（需要连续运行的场景自己打开）
		cfg.continueAtExploreLimit = false;
		cfg.autoReconnect = true;
		cfg.allowBridge = true;
		cfg.allowPillar = true;
		cfg.scanTimeBudgetMs = 3;
		cfg.autoFight = true;
		cfg.damageAction = CraftBotConfig.DAMAGE_ACTION_CONTINUE;
		cfg.fightRange = CraftBotConfig.DEFAULT_FIGHT_RANGE;
		cfg.minHealthPercent = CraftBotConfig.DEFAULT_MIN_HEALTH_PERCENT;
		cfg.autoRespawn = true;
		cfg.autoPortal = true;
		cfg.autoEat = true;
		cfg.eatThreshold = CraftBotConfig.DEFAULT_EAT_THRESHOLD;
		cfg.autoDrop = false;
		cfg.dropMode = CraftBotConfig.DROP_MODE_BLACKLIST;
		cfg.dropItems = com.craftbot.config.DropRules.commonJunk();
		return cfg;
	}

	/** 把玩家 36 格背包（0..8 快捷栏、9..35 主背包）全部塞满指定物品，每格 1 个。 */
	private static void fillInventory(TestSingleplayerContext sp, String itemId) {
		for (int slot = 0; slot < 36; slot++) {
			serverCommand(sp, "item replace entity @a container.%d with %s 1".formatted(slot, itemId));
		}
	}

	/** 玩家周围 radius 格内地上某种物品的掉落物实体数量。 */
	private static int countNearbyDrops(Minecraft mc, Item item, double radius) {
		if (mc.level == null || mc.player == null) {
			return 0;
		}
		int count = 0;
		for (ItemEntity entity : mc.level.getEntitiesOfClass(ItemEntity.class,
				mc.player.getBoundingBox().inflate(radius), ItemEntity::isAlive)) {
			if (!entity.getItem().isEmpty() && entity.getItem().is(item)) {
				count++;
			}
		}
		return count;
	}

	/** 直接改服务端玩家的饱食度（ServerPlayer.doTick 会把它同步给客户端），用来模拟饥饿。 */
	private static void setServerFood(TestSingleplayerContext sp, int foodLevel, float saturation) {
		sp.getServer().runOnServer(server -> {
			var foodData = server.getPlayerList().getPlayers().getFirst().getFoodData();
			foodData.setSaturation(saturation);
			foodData.setFoodLevel(foodLevel);
		});
	}

	private static BlockPos playerPos(ClientGameTestContext context) {
		return context.computeOnClient(mc -> mc.player.blockPosition());
	}

	/** 以 pp 为基准铺一块石台并清空上方空间：平台 x∈[pp.x-left, pp.x+right]，z∈[pp.z-range, pp.z+range]。 */
	private static void buildPlatform(TestSingleplayerContext sp, BlockPos pp, int left, int right, int range) {
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:stone".formatted(
				pp.getX() - left, pp.getY() - 1, pp.getZ() - range, pp.getX() + right, pp.getY() - 1, pp.getZ() + range));
		serverCommand(sp, "fill %d %d %d %d %d %d minecraft:air".formatted(
				pp.getX() - left, pp.getY(), pp.getZ() - range, pp.getX() + right, pp.getY() + 6, pp.getZ() + range));
	}

	private static void serverCommand(TestSingleplayerContext sp, String command) {
		sp.getServer().runCommand(command);
	}

	private static void teleportTo(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos target) {
		serverCommand(sp, "tp @a %.1f %d %.1f".formatted(target.getX() + 0.5, target.getY(), target.getZ() + 0.5));
		context.waitFor(mc -> mc.player.blockPosition().equals(target), 200);
		context.waitTicks(5);
	}

	private static void setBlock(TestSingleplayerContext sp, BlockPos pos, String blockId) {
		serverCommand(sp, "setblock %d %d %d %s".formatted(pos.getX(), pos.getY(), pos.getZ(), blockId));
	}

	private static void giveHotbar(TestSingleplayerContext sp, int slot, String itemId, int count) {
		serverCommand(sp, "item replace entity @a container.%d with %s %d".formatted(slot, itemId, count));
	}

	private static void waitForHotbar(ClientGameTestContext context, int slot, Item expected) {
		context.waitFor(mc -> mc.player.getInventory().getItem(slot).is(expected), 300);
		context.waitTicks(3);
	}

	/** 把物品放进副手（左手，槽位名 weapon.offhand）。 */
	private static void giveOffhand(TestSingleplayerContext sp, String itemId, int count) {
		serverCommand(sp, "item replace entity @a weapon.offhand with %s %d".formatted(itemId, count));
	}

	private static void waitForOffhand(ClientGameTestContext context, Item expected) {
		context.waitFor(mc -> mc.player.getOffhandItem().is(expected), 300);
		context.waitTicks(3);
	}

	private static boolean isAir(ClientGameTestContext context, BlockPos pos) {
		return context.computeOnClient(mc -> mc.level.getBlockState(pos).isAir());
	}

	private static void runCommand(ClientGameTestContext context, String command) {
		context.runOnClient(mc -> mc.player.connection.sendCommand(command));
		context.waitTicks(2);
	}

	private static void waitUntilIdle(ClientGameTestContext context, BotService bot, int timeoutTicks) {
		context.waitFor(mc -> !bot.isBusy() && bot.state() == BotState.IDLE && !bot.lastSummary().isEmpty(),
				timeoutTicks);
	}

	private static int countItem(Minecraft mc, Item item) {
		int total = 0;
		for (int slot = 0; slot < mc.player.getInventory().getContainerSize(); slot++) {
			var stack = mc.player.getInventory().getItem(slot);
			if (!stack.isEmpty() && stack.is(item)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/** 36 格背包里非空的格子数。 */
	private static int countOccupiedSlots(ClientGameTestContext context) {
		return context.computeOnClient(mc -> {
			int used = 0;
			for (int slot = 0; slot < 36; slot++) {
				if (!mc.player.getInventory().getItem(slot).isEmpty()) {
					used++;
				}
			}
			return used;
		});
	}

	private static boolean chatContains(ClientGameTestContext context, String text) {
		List<String> lines = context.computeOnClient(CraftBotClientGameTest::displayedChatLines);
		for (String line : lines) {
			if (line != null && line.contains(text)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 读取聊天栏里当前显示的消息。26.3 的 ChatComponent 没有公开的消息列表访问器
	 * （getRecentChat() 是输入历史），所以这里反射读取私有的 allMessages 字段。
	 */
	@SuppressWarnings("unchecked")
	private static List<String> displayedChatLines(Minecraft mc) {
		try {
			Field field = ChatComponent.class.getDeclaredField("allMessages");
			field.setAccessible(true);
			List<GuiMessage> messages = (List<GuiMessage>) field.get(mc.gui.hud.getChat());
			List<String> lines = new ArrayList<>();
			for (GuiMessage message : messages) {
				lines.add(message.content().getString());
			}
			return lines;
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("无法读取聊天栏消息: " + e, e);
		}
	}

	private static void log(String message) {
		System.out.println("[CraftBotGameTest] " + message);
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
