package com.craftbot.host;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import com.craftbot.CraftBotMod;
import com.craftbot.client.bot.BotState;
import com.craftbot.config.ConfigManager;
import com.craftbot.config.CraftBotConfig;
import com.craftbot.config.DropRules;
import com.craftbot.ore.OreCatalog;
import com.craftbot.ore.OreGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * CraftBot 的本地 Web UI 服务端（只监听 127.0.0.1，属于引导层，不随热重载替换）。
 * <p>
 * 静态页面来自 classpath 下的 {@code /webui/}（前端工程在仓库的 {@code webui/}，{@code npm run build} 输出到
 * {@code src/main/resources/webui/}）。JSON API：
 * <ul>
 *   <li>{@code GET  /api/state} 完整状态快照（运行状态、进度、目标、玩家、配置、矿石目录、默认值、上限）</li>
 *   <li>{@code GET  /api/events} SSE 推流，每 {@value #EVENT_INTERVAL_MS}ms 推一次状态快照</li>
 *   <li>{@code POST /api/mine} 开始挖矿，body 可选 {@code {"ores":["diamond",...]}}，省略则用配置里的默认目标</li>
 *   <li>{@code POST /api/stop} 停止</li>
 *   <li>{@code POST /api/eat} 立即从快捷栏或副手吃东西（Eat now 按钮；空闲时也能用）</li>
 *   <li>{@code POST /api/clean} 立即按清理规则把背包里匹配的物品扔出去（Clean now 按钮；空闲或挖矿中都能用）</li>
 *   <li>{@code GET  /api/config} 当前配置；{@code PUT /api/config} 校验、替换并写回 config/craftbot.json</li>
 *   <li>{@code POST /api/reload} 热重载机器人类（等同 /craftbot reload）</li>
 *   <li>{@code GET  /api/ore-icons/<矿石id>.png} 游戏内渲染的原版方块物品图标（{@link OreIconRenderer}）</li>
 * </ul>
 * 游戏状态只能在客户端主线程读取/修改：HTTP 线程通过 {@link Minecraft#submit(Supplier)} 切到主线程并等待结果。
 * 只接受 Host 指向本机回环地址的请求（防 DNS rebinding），非 GET 请求还必须带 {@code X-CraftBot: 1} 头（防跨站表单提交）。
 */
public final class WebUiServer {
	public static final int DEFAULT_PORT = 17321;
	private static final int PORT_ATTEMPTS = 20;
	private static final String RESOURCE_ROOT = "/webui";
	private static final String ORE_ICON_PREFIX = "/api/ore-icons/";
	private static final long EVENT_INTERVAL_MS = 500;
	/** 客户端主线程每隔这么多 tick 构造一份快照（10 tick = 500ms，与推流间隔一致）。 */
	private static final int SNAPSHOT_INTERVAL_TICKS = 10;
	/** SSE 推流线程检查新快照的间隔。 */
	private static final long SSE_POLL_MS = 100;
	private static final int TARGET_LIST_LIMIT = 10;
	private static final int MAX_BODY_BYTES = 64 * 1024;
	private static final long CLIENT_THREAD_TIMEOUT_SECONDS = 5;
	/** 写操作必须带的请求头：浏览器跨站请求带不了自定义头（会先发预检，而这里不回应 CORS）。 */
	private static final String GUARD_HEADER = "X-CraftBot";

	private static volatile WebUiServer instance;

	private final HttpServer server;
	private final ExecutorService executor;
	private final int port;
	private volatile boolean running = true;
	/** 当前连着的 SSE 推流数。没有页面连着时客户端 tick 里不构造快照（省主线程时间）。 */
	private final AtomicInteger subscribers = new AtomicInteger();
	/** 客户端主线程每 {@value #SNAPSHOT_INTERVAL_TICKS} tick 构造一次的状态快照（JSON 文本），所有 SSE 连接共用。 */
	private volatile String latestSnapshot;
	/** 每生成一份新快照就递增，SSE 推流线程据此判断要不要再发一次。 */
	private volatile long snapshotVersion;
	/** 只在客户端主线程读写：距离上一次构造快照过了几个 tick。 */
	private int snapshotTicks;

	private WebUiServer(HttpServer server, ExecutorService executor, int port) {
		this.server = server;
		this.executor = executor;
		this.port = port;
	}

	// ---------------------------------------------------------------- 生命周期 / 对外入口

	/** 启动 Web UI（客户端初始化时调用一次）。端口从 {@value #DEFAULT_PORT} 起依次尝试，可用 -Dcraftbot.webui.port=N 改起始端口。 */
	public static synchronized void start() {
		if (instance != null) {
			return;
		}
		int basePort = basePort();
		for (int i = 0; i < PORT_ATTEMPTS; i++) {
			int candidate = basePort + i;
			if (candidate > 65535) {
				break;
			}
			try {
				HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", candidate), 0);
				ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
				WebUiServer web = new WebUiServer(server, executor, candidate);
				server.createContext("/api/", web::handleApi);
				server.createContext("/", web::handleStatic);
				server.setExecutor(executor);
				server.start();
				instance = web;
				CraftBotMod.LOGGER.info("CraftBot Web UI listening on {}", web.baseUrl());
				return;
			} catch (IOException e) {
				CraftBotMod.LOGGER.warn("CraftBot Web UI could not bind 127.0.0.1:{} ({})", candidate, e.toString());
			}
		}
		CraftBotMod.LOGGER.error("CraftBot Web UI failed to start: no free port in {}-{}", basePort,
				Math.min(65535, basePort + PORT_ATTEMPTS - 1));
	}

	/** 客户端退出时调用：停止监听并释放端口。 */
	public static synchronized void stop() {
		WebUiServer web = instance;
		if (web == null) {
			return;
		}
		instance = null;
		web.running = false;
		web.server.stop(0);
		web.executor.shutdownNow();
		CraftBotMod.LOGGER.info("CraftBot Web UI stopped");
	}

	/** 当前 Web UI 地址（例如 {@code http://127.0.0.1:17321/}），未启动时返回 null。 */
	public static String url() {
		WebUiServer web = instance;
		return web == null ? null : web.baseUrl();
	}

	/** 实际监听的端口，未启动时返回 -1。 */
	public static int port() {
		WebUiServer web = instance;
		return web == null ? -1 : web.port;
	}

	/** 用系统默认浏览器打开 Web UI。设置系统属性 {@code -Dcraftbot.webui.noBrowser=true} 时只打印不打开（游戏内测试用）。 */
	public static void openInBrowser() {
		String url = url();
		if (url == null) {
			return;
		}
		if (Boolean.getBoolean("craftbot.webui.noBrowser")) {
			return;
		}
		Thread.ofVirtual().name("craftbot-webui-browser").start(() -> {
			try {
				if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
					Desktop.getDesktop().browse(URI.create(url));
				}
			} catch (Exception e) {
				CraftBotMod.LOGGER.warn("Could not open the browser for {}: {}", url, e.toString());
			}
		});
	}

	private String baseUrl() {
		return "http://127.0.0.1:" + port + "/";
	}

	private static int basePort() {
		String property = System.getProperty("craftbot.webui.port");
		if (property != null) {
			try {
				int parsed = Integer.parseInt(property.trim());
				if (parsed >= 1024 && parsed <= 65535) {
					return parsed;
				}
			} catch (NumberFormatException ignored) {
			}
		}
		return DEFAULT_PORT;
	}

	/** 切到客户端主线程执行并等待结果（HTTP 线程不能直接碰游戏状态）。 */
	private static <T> T callOnClient(Supplier<T> supplier) throws Exception {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isSameThread()) {
			return supplier.get();
		}
		Future<T> future = mc.submit(supplier);
		try {
			return future.get(CLIENT_THREAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof Exception exception) {
				throw exception;
			}
			throw e;
		}
	}

	// ---------------------------------------------------------------- 静态资源

	private void handleStatic(HttpExchange exchange) throws IOException {
		try (exchange) {
			String method = exchange.getRequestMethod();
			if (!"GET".equals(method) && !"HEAD".equals(method)) {
				sendError(exchange, 405, "Method not allowed");
				return;
			}
			if (!hostAllowed(exchange)) {
				sendError(exchange, 403, "Forbidden host");
				return;
			}
			String path = exchange.getRequestURI().getPath();
			if (path == null || path.isEmpty()) {
				path = "/";
			}
			if (!path.startsWith("/") || path.contains("..") || path.contains("\\") || path.indexOf('\0') >= 0) {
				sendError(exchange, 400, "Bad path");
				return;
			}
			if (path.endsWith("/")) {
				path = path + "index.html";
			}
			byte[] body = readResource(path);
			if (body == null && !path.substring(path.lastIndexOf('/') + 1).contains(".")) {
				// 没有扩展名的路径当作前端路由，回退到 index.html
				path = "/index.html";
				body = readResource(path);
			}
			if (body == null) {
				if (path.equals("/index.html")) {
					sendText(exchange, 503, "text/plain; charset=utf-8",
							"CraftBot Web UI assets are missing. Run `npm run build` in the webui/ folder.");
				} else {
					sendError(exchange, 404, "Not found");
				}
				return;
			}
			exchange.getResponseHeaders().set("Content-Type", contentType(path));
			exchange.getResponseHeaders().set("Cache-Control",
					path.startsWith("/assets/") ? "public, max-age=31536000, immutable" : "no-cache");
			exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
			if ("HEAD".equals(method)) {
				exchange.sendResponseHeaders(200, -1);
				return;
			}
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		}
	}

	private static byte[] readResource(String path) throws IOException {
		try (InputStream in = WebUiServer.class.getResourceAsStream(RESOURCE_ROOT + path)) {
			return in == null ? null : in.readAllBytes();
		}
	}

	private static String contentType(String path) {
		String lower = path.toLowerCase(Locale.ROOT);
		if (lower.endsWith(".html")) {
			return "text/html; charset=utf-8";
		}
		if (lower.endsWith(".js") || lower.endsWith(".mjs")) {
			return "text/javascript; charset=utf-8";
		}
		if (lower.endsWith(".css")) {
			return "text/css; charset=utf-8";
		}
		if (lower.endsWith(".svg")) {
			return "image/svg+xml";
		}
		if (lower.endsWith(".png")) {
			return "image/png";
		}
		if (lower.endsWith(".ico")) {
			return "image/x-icon";
		}
		if (lower.endsWith(".json") || lower.endsWith(".map")) {
			return "application/json; charset=utf-8";
		}
		if (lower.endsWith(".woff2")) {
			return "font/woff2";
		}
		if (lower.endsWith(".txt")) {
			return "text/plain; charset=utf-8";
		}
		return "application/octet-stream";
	}

	// ---------------------------------------------------------------- JSON API

	private void handleApi(HttpExchange exchange) throws IOException {
		try (exchange) {
			if (!hostAllowed(exchange)) {
				sendError(exchange, 403, "Forbidden host");
				return;
			}
			String path = exchange.getRequestURI().getPath();
			String method = exchange.getRequestMethod();
			if (!"GET".equals(method) && !"HEAD".equals(method)
					&& exchange.getRequestHeaders().getFirst(GUARD_HEADER) == null) {
				sendError(exchange, 403, "Missing " + GUARD_HEADER + " header");
				return;
			}
			try {
				switch (path) {
					case "/api/state" -> {
						requireMethod(method, "GET");
						sendJson(exchange, 200, callOnClient(this::buildSnapshot));
					}
					case "/api/events" -> {
						requireMethod(method, "GET");
						streamEvents(exchange);
					}
					case "/api/mine" -> {
						requireMethod(method, "POST");
						handleMine(exchange);
					}
					case "/api/stop" -> {
						requireMethod(method, "POST");
						handleStop(exchange);
					}
					case "/api/eat" -> {
						requireMethod(method, "POST");
						handleEat(exchange);
					}
					case "/api/clean" -> {
						requireMethod(method, "POST");
						handleClean(exchange);
					}
					case "/api/config" -> {
						if ("GET".equals(method) || "HEAD".equals(method)) {
							sendJson(exchange, 200, configResponse());
						} else if ("PUT".equals(method)) {
							handleSaveConfig(exchange);
						} else {
							throw new HttpError(405, "Method not allowed");
						}
					}
					case "/api/reload" -> {
						requireMethod(method, "POST");
						handleReload(exchange);
					}
					default -> {
						if (path.startsWith(ORE_ICON_PREFIX)) {
							requireMethod(method, "GET");
							handleOreIcon(exchange, path);
						} else {
							throw new HttpError(404, "Unknown API endpoint: " + path);
						}
					}
				}
			} catch (HttpError e) {
				sendError(exchange, e.status, e.getMessage());
			} catch (Exception e) {
				CraftBotMod.LOGGER.warn("Web UI request {} {} failed", method, path, e);
				sendError(exchange, 500, "Internal error: " + rootMessage(e));
			}
		}
	}

	private void handleMine(HttpExchange exchange) throws IOException, HttpError, Exception {
		JsonObject body = readJsonObject(exchange, true);
		List<String> tokens = null;
		if (body != null && body.has("ores") && !body.get("ores").isJsonNull()) {
			JsonElement element = body.get("ores");
			if (!element.isJsonArray()) {
				throw new HttpError(400, "\"ores\" must be an array of ore ids");
			}
			tokens = new ArrayList<>();
			for (JsonElement item : element.getAsJsonArray()) {
				if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
					throw new HttpError(400, "\"ores\" must contain only strings");
				}
				for (String token : item.getAsString().trim().split("[,\\s]+")) {
					if (!token.isEmpty()) {
						tokens.add(token);
					}
				}
			}
		}
		final List<String> requested = tokens;
		BotActions.ActionResult result = callOnClient(
				() -> BotActions.startMining(Minecraft.getInstance(), requested));
		if (!result.ok()) {
			int status = result.message().startsWith("Join a world") ? 409 : 400;
			throw new HttpError(status, result.message());
		}
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.addProperty("message", result.message());
		StartInfo info = result.info();
		if (info != null) {
			JsonObject infoJson = new JsonObject();
			infoJson.addProperty("totalColumns", info.totalColumns());
			infoJson.addProperty("minY", info.minY());
			infoJson.addProperty("maxY", info.maxY());
			response.add("info", infoJson);
		}
		sendJson(exchange, 200, response);
	}

	private void handleStop(HttpExchange exchange) throws IOException, Exception {
		BotActions.ActionResult result = callOnClient(BotActions::stop);
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.addProperty("message", result.message());
		sendJson(exchange, 200, response);
	}

	private void handleEat(HttpExchange exchange) throws IOException, HttpError, Exception {
		BotActions.ActionResult result = callOnClient(BotActions::eatNow);
		if (!result.ok()) {
			int status = result.message().startsWith("Join a world") ? 409 : 400;
			throw new HttpError(status, result.message());
		}
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.addProperty("message", result.message());
		sendJson(exchange, 200, response);
	}

	private void handleClean(HttpExchange exchange) throws IOException, HttpError, Exception {
		BotActions.ActionResult result = callOnClient(BotActions::cleanNow);
		if (!result.ok()) {
			int status = result.message().startsWith("Join a world") ? 409 : 400;
			throw new HttpError(status, result.message());
		}
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.addProperty("message", result.message());
		sendJson(exchange, 200, response);
	}

	private JsonObject configResponse() {
		ConfigManager manager = CraftBotMod.configManager();
		CraftBotConfig config = manager.config();
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.add("config", config.toJson());
		response.addProperty("configPath", manager.path().toString());
		response.add("defaults", new CraftBotConfig().normalize().toJson());
		return response;
	}

	private void handleSaveConfig(HttpExchange exchange) throws IOException, HttpError {
		JsonObject body = readJsonObject(exchange, false);
		CraftBotConfig updated;
		try {
			updated = CraftBotConfig.fromJson(body);
		} catch (RuntimeException e) {
			throw new HttpError(400, "Invalid config: " + rootMessage(e));
		}
		ConfigManager manager = CraftBotMod.configManager();
		manager.replaceConfig(updated);
		manager.save();
		sendJson(exchange, 200, configResponse());
	}

	private void handleReload(HttpExchange exchange) throws IOException, Exception {
		String locations = callOnClient(() -> {
			try {
				return BotHost.reload();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		JsonObject response = new JsonObject();
		response.addProperty("ok", true);
		response.addProperty("message", "Reloaded bot classes from: " + locations);
		sendJson(exchange, 200, response);
	}

	/** GET /api/ore-icons/&lt;矿石id&gt;.png：游戏内渲染的原版方块物品图标（首次请求时渲染并缓存）。 */
	private void handleOreIcon(HttpExchange exchange, String path) throws IOException, HttpError, Exception {
		String rest = path.substring(ORE_ICON_PREFIX.length());
		if (!rest.endsWith(".png")) {
			throw new HttpError(404, "Unknown ore icon: " + path);
		}
		String oreId = rest.substring(0, rest.length() - ".png".length());
		if (!OreIconRenderer.isKnown(oreId)) {
			throw new HttpError(404, "Unknown ore: " + oreId);
		}
		byte[] png = OreIconRenderer.iconPng(oreId);
		sendBytes(exchange, 200, "image/png", png, "no-store");
	}

	/** SSE：连接保持打开，定时推送完整状态快照（浏览器 EventSource 自动重连）。快照由客户端 tick 统一构造，这里只转发。 */
	private void streamEvents(HttpExchange exchange) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
		exchange.getResponseHeaders().set("Cache-Control", "no-store");
		exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
		exchange.sendResponseHeaders(200, 0);
		OutputStream out = exchange.getResponseBody();
		subscribers.incrementAndGet();
		try {
			out.write("retry: 1000\n\n".getBytes(StandardCharsets.UTF_8));
			out.flush();
			long sent = -1L;
			while (running) {
				long version = snapshotVersion;
				String data = latestSnapshot;
				if (version != sent && data != null) {
					out.write(("data: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
					out.flush();
					sent = version;
				}
				Thread.sleep(SSE_POLL_MS);
			}
		} catch (IOException e) {
			// 浏览器断开连接：正常结束这个推流
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			subscribers.decrementAndGet();
			try {
				out.close();
			} catch (IOException ignored) {
			}
		}
	}

	/**
	 * 客户端主线程每个 tick 调用（见 {@link com.craftbot.client.CraftBotClient}）：有页面连着时每 {@value #SNAPSHOT_INTERVAL_TICKS} tick
	 * 构造一份状态快照供所有 SSE 连接共用。以前每个连接各自经 {@code Minecraft.submit} 切到主线程构造，连接多或主线程忙时会排队超时。
	 */
	public static void onClientTick(Minecraft mc) {
		WebUiServer web = instance;
		if (web == null || web.subscribers.get() <= 0) {
			return;
		}
		if (++web.snapshotTicks < SNAPSHOT_INTERVAL_TICKS) {
			return;
		}
		web.snapshotTicks = 0;
		try {
			web.latestSnapshot = web.buildSnapshot().toString();
			web.snapshotVersion++;
		} catch (RuntimeException e) {
			CraftBotMod.LOGGER.warn("Web UI state snapshot failed", e);
		}
	}

	// ---------------------------------------------------------------- 状态快照

	/** 在客户端主线程构造完整状态快照。 */
	private JsonObject buildSnapshot() {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		BotService bot = BotHost.service();
		ConfigManager manager = CraftBotMod.configManager();
		CraftBotConfig config = manager.config();

		JsonObject root = new JsonObject();
		root.addProperty("version", CraftBotMod.VERSION);
		boolean inWorld = player != null && level != null;
		root.addProperty("inWorld", inWorld);
		root.addProperty("paused", inWorld && mc.isPaused());
		BotState state = bot.state();
		root.addProperty("state", state.name());
		root.addProperty("busy", bot.isBusy());
		root.addProperty("exploring", bot.isExploring());
		root.addProperty("progress", bot.progressLabel());
		ScanProgress scan = bot.scanProgress();
		if (scan != null) {
			JsonObject scanJson = new JsonObject();
			scanJson.addProperty("progress", round(Math.max(0.0, Math.min(1.0, scan.progress()))));
			scanJson.addProperty("scanned", scan.scannedColumns());
			scanJson.addProperty("total", scan.totalColumns());
			scanJson.addProperty("unloaded", scan.unloadedColumns());
			scanJson.addProperty("found", scan.foundTargets());
			root.add("scan", scanJson);
		} else {
			root.add("scan", JsonNull.INSTANCE);
		}
		TravelProgress travel = bot.travelProgress();
		if (travel != null) {
			JsonObject travelJson = new JsonObject();
			travelJson.addProperty("kind", travel.kind());
			travelJson.addProperty("progress", round(Math.max(0.0, Math.min(1.0, travel.progress()))));
			root.add("travel", travelJson);
		} else {
			root.add("travel", JsonNull.INSTANCE);
		}
		root.addProperty("lastSummary", bot.lastSummary());
		BotNotice notice = bot.lastNotice();
		if (notice != null) {
			JsonObject noticeJson = new JsonObject();
			noticeJson.addProperty("id", notice.id());
			noticeJson.addProperty("kind", notice.kind());
			noticeJson.addProperty("message", notice.message());
			root.add("notice", noticeJson);
		} else {
			root.add("notice", JsonNull.INSTANCE);
		}
		root.addProperty("minedCount", bot.minedCount());

		JsonArray activeOres = new JsonArray();
		Set<String> ores = bot.activeOres();
		for (String id : ores) {
			activeOres.add(id);
		}
		root.add("activeOres", activeOres);

		JsonObject playerJson = new JsonObject();
		JsonArray targets = new JsonArray();
		int targetCount = 0;
		if (inWorld) {
			double px = player.getX();
			double py = player.getY();
			double pz = player.getZ();
			playerJson.addProperty("x", round(px));
			playerJson.addProperty("y", round(py));
			playerJson.addProperty("z", round(pz));
			playerJson.addProperty("health", round(player.getHealth()));
			playerJson.addProperty("maxHealth", round(Math.max(1f, player.getMaxHealth())));
			playerJson.addProperty("food", player.getFoodData().getFoodLevel());
			playerJson.addProperty("saturation", round(player.getFoodData().getSaturationLevel()));
			playerJson.addProperty("hotbarFood", countAvailableFood(player));
			playerJson.addProperty("eating", state == BotState.EATING);
			// 背包 36 格（0..8 快捷栏、9..35 主背包）：给 Web UI 的清理设置页显示“哪些会被扔掉”，并支持点选物品加入/移出列表
			JsonArray inventoryJson = new JsonArray();
			int freeSlots = 0;
			for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
				ItemStack stack = player.getInventory().getItem(slot);
				if (stack.isEmpty()) {
					freeSlots++;
					continue;
				}
				String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
				boolean damageable = stack.isDamageableItem();
				JsonObject entry = new JsonObject();
				entry.addProperty("slot", slot);
				entry.addProperty("id", itemId);
				entry.addProperty("name", stack.getHoverName().getString());
				entry.addProperty("count", stack.getCount());
				entry.addProperty("damageable", damageable);
				entry.addProperty("droppable", DropRules.shouldDrop(itemId, damageable, config));
				inventoryJson.add(entry);
			}
			playerJson.add("inventory", inventoryJson);
			playerJson.addProperty("freeSlots", freeSlots);

			TargetView current = bot.describeCurrentTarget(px, py, pz);
			root.add("currentTarget", current != null && state != BotState.IDLE ? targetJson(current) : JsonNull.INSTANCE);
			List<TargetView> all = bot.describeTargets(px, py, pz, TARGET_LIST_LIMIT);
			targetCount = bot.targetCount();
			for (int i = 0; i < all.size() && i < TARGET_LIST_LIMIT; i++) {
				targets.add(targetJson(all.get(i)));
			}
		} else {
			root.add("currentTarget", JsonNull.INSTANCE);
		}
		root.add("player", inWorld ? playerJson : JsonNull.INSTANCE);
		root.add("targets", targets);
		root.addProperty("targetCount", targetCount);

		JsonObject cleanupJson = new JsonObject();
		cleanupJson.addProperty("active", bot.isCleaning());
		cleanupJson.addProperty("stacks", bot.cleanedStacks());
		cleanupJson.addProperty("items", bot.cleanedItems());
		root.add("cleanup", cleanupJson);

		root.add("config", config.toJson());
		root.add("defaults", new CraftBotConfig().normalize().toJson());
		JsonArray oreCatalog = new JsonArray();
		for (OreGroup group : OreCatalog.GROUPS) {
			JsonObject ore = new JsonObject();
			ore.addProperty("id", group.id());
			ore.addProperty("displayName", group.displayName());
			oreCatalog.add(ore);
		}
		root.add("ores", oreCatalog);

		JsonObject limits = new JsonObject();
		limits.addProperty("minScanBudgetMs", CraftBotConfig.MIN_SCAN_BUDGET_MS);
		limits.addProperty("maxScanBudgetMs", CraftBotConfig.MAX_SCAN_BUDGET_MS);
		limits.addProperty("maxDurabilityPercent", CraftBotConfig.MAX_DURABILITY_THRESHOLD * 100.0);
		limits.addProperty("minExploreDistance", CraftBotConfig.MIN_EXPLORE_DISTANCE);
		limits.addProperty("maxExploreDistance", CraftBotConfig.MAX_EXPLORE_DISTANCE);
		limits.addProperty("minFightRange", CraftBotConfig.MIN_FIGHT_RANGE);
		limits.addProperty("maxFightRange", CraftBotConfig.MAX_FIGHT_RANGE);
		limits.addProperty("maxMinHealthPercent", CraftBotConfig.MAX_MIN_HEALTH_PERCENT * 100.0);
		limits.addProperty("minEatThreshold", CraftBotConfig.MIN_EAT_THRESHOLD);
		limits.addProperty("maxEatThreshold", CraftBotConfig.MAX_EAT_THRESHOLD);
		limits.addProperty("maxDropItems", DropRules.MAX_ITEMS);
		limits.addProperty("respawnLoopMaxDeaths", CraftBotConfig.RESPAWN_LOOP_MAX_DEATHS);
		limits.addProperty("respawnLoopWindowSeconds", CraftBotConfig.RESPAWN_LOOP_WINDOW_SECONDS);
		root.add("limits", limits);

		root.addProperty("configPath", manager.path().toString());
		root.addProperty("port", port);
		return root;
	}

	/**
	 * 可立即食用的食物总数：快捷栏 0..8 加上副手（左手，{@code Inventory.SLOT_OFFHAND}），含金苹果这类随时能吃的食物。
	 * JSON 字段名仍叫 {@code hotbarFood}（Web UI 用它判断 Eat now 能不能按）。
	 */
	private static int countAvailableFood(LocalPlayer player) {
		int total = 0;
		for (int i = 0; i <= Inventory.SELECTION_SIZE; i++) {
			int slot = i < Inventory.SELECTION_SIZE ? i : Inventory.SLOT_OFFHAND;
			ItemStack stack = player.getInventory().getItem(slot);
			if (!stack.isEmpty() && stack.get(DataComponents.FOOD) != null) {
				total += stack.getCount();
			}
		}
		return total;
	}

	private static JsonObject targetJson(TargetView target) {
		JsonObject json = new JsonObject();
		json.addProperty("x", target.x());
		json.addProperty("y", target.y());
		json.addProperty("z", target.z());
		json.addProperty("groupId", target.groupId());
		json.addProperty("displayName", OreCatalog.displayName(target.groupId()));
		json.addProperty("distance", round(target.distance()));
		return json;
	}

	private static double round(double value) {
		return Math.round(value * 100.0) / 100.0;
	}

	// ---------------------------------------------------------------- HTTP 工具

	private boolean hostAllowed(HttpExchange exchange) {
		String host = exchange.getRequestHeaders().getFirst("Host");
		if (host == null) {
			return false;
		}
		String normalized = host.trim().toLowerCase(Locale.ROOT);
		return normalized.equals("127.0.0.1:" + port) || normalized.equals("localhost:" + port)
				|| normalized.equals("[::1]:" + port);
	}

	private static void requireMethod(String actual, String expected) throws HttpError {
		if (!expected.equals(actual)) {
			throw new HttpError(405, "Method not allowed, expected " + expected);
		}
	}

	private static JsonObject readJsonObject(HttpExchange exchange, boolean allowEmpty) throws IOException, HttpError {
		byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
		if (body.length > MAX_BODY_BYTES) {
			throw new HttpError(413, "Request body too large");
		}
		String text = new String(body, StandardCharsets.UTF_8).trim();
		if (text.isEmpty()) {
			if (allowEmpty) {
				return null;
			}
			throw new HttpError(400, "Request body must be a JSON object");
		}
		try {
			JsonElement element = JsonParser.parseString(text);
			if (element == null || !element.isJsonObject()) {
				throw new HttpError(400, "Request body must be a JSON object");
			}
			return element.getAsJsonObject();
		} catch (JsonParseException e) {
			throw new HttpError(400, "Invalid JSON: " + e.getMessage());
		}
	}

	private static void sendJson(HttpExchange exchange, int status, JsonObject json) throws IOException {
		sendText(exchange, status, "application/json; charset=utf-8", json.toString(), "no-store");
	}

	private static void sendError(HttpExchange exchange, int status, String message) throws IOException {
		JsonObject json = new JsonObject();
		json.addProperty("ok", false);
		json.addProperty("error", message);
		sendJson(exchange, status, json);
	}

	private static void sendText(HttpExchange exchange, int status, String contentType, String text) throws IOException {
		sendText(exchange, status, contentType, text, null);
	}

	private static void sendText(HttpExchange exchange, int status, String contentType, String text, String cacheControl)
			throws IOException {
		sendBytes(exchange, status, contentType, text.getBytes(StandardCharsets.UTF_8), cacheControl);
	}

	private static void sendBytes(HttpExchange exchange, int status, String contentType, byte[] bytes, String cacheControl)
			throws IOException {
		exchange.getResponseHeaders().set("Content-Type", contentType);
		if (cacheControl != null) {
			exchange.getResponseHeaders().set("Cache-Control", cacheControl);
		}
		exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
		try {
			exchange.sendResponseHeaders(status, bytes.length);
		} catch (IOException e) {
			// 头部已发送（例如 SSE 出错）：不能再写错误响应，直接放弃
			return;
		}
		try (OutputStream out = exchange.getResponseBody()) {
			out.write(bytes);
		}
	}

	private static String rootMessage(Throwable throwable) {
		Throwable current = throwable;
		while (current.getCause() != null && current.getCause() != current) {
			current = current.getCause();
		}
		return current.getMessage() != null ? current.getMessage() : current.toString();
	}

	/** 带 HTTP 状态码的 API 错误。 */
	private static final class HttpError extends Exception {
		final int status;

		HttpError(int status, String message) {
			super(message);
			this.status = status;
		}
	}
}
