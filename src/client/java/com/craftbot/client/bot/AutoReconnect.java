package com.craftbot.client.bot;

import com.craftbot.CraftBotMod;
import com.craftbot.resilience.RetryBackoff;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * 自动重连（热重载包）：多人服务器非预期断开（服务器重启、网络抖动、被踢出显示断开界面）后，
 * 按指数退避重新连接原服务器。这里只管“什么时候连、连不连得上”，进入世界后恢复任务由 {@link BotController} 完成。
 * <p>
 * 调用方约定：断开时调用 {@link #begin}；之后每个客户端 tick 调用 {@link #tick}，根据返回值决定是否继续等待；
 * 进入世界并就绪后调用 {@link #onJoined}；任务停止时调用 {@link #cancel}。
 */
final class AutoReconnect {
	/** 第一次重连前等待 5 秒，之后每次失败等待翻倍，最长 2 分钟。 */
	static final int BASE_DELAY_TICKS = 5 * 20;
	static final int MAX_DELAY_TICKS = 120 * 20;
	/** 最多尝试这么多次，之后放弃并停止任务（约 2 小时的退避）。 */
	static final int MAX_ATTEMPTS = 60;
	/** 发起连接后超过这么久还没登录进去（mc.player 仍为空），视为失败并回到标题界面取消这次连接。 */
	private static final int CONNECT_TIMEOUT_TICKS = 60 * 20;
	/** 刚发起连接时界面切换需要一点时间，这段时间内不因为断开界面而判定失败。 */
	private static final int SCREEN_GRACE_TICKS = 10;

	enum Status {
		/** 还在等待下一次尝试。 */
		WAITING,
		/** 连接界面正在连接中。 */
		CONNECTING,
		/** 重连次数用完，放弃。 */
		GAVE_UP
	}

	private final RetryBackoff backoff = new RetryBackoff(BASE_DELAY_TICKS, MAX_DELAY_TICKS, MAX_ATTEMPTS);
	private ServerData server;
	private boolean active;
	private boolean connecting;
	private int waitTicks;
	private int connectingTicks;
	/** 本次断线之后已经发起的连接次数（给状态展示用）。 */
	private int tries;

	boolean isActive() {
		return active;
	}

	/** 本次断线之后已经发起的连接次数。 */
	int tries() {
		return tries;
	}

	/** 服务器地址（给状态展示用），没有时返回 "server"。 */
	String serverName() {
		return server == null || server.ip == null ? "server" : server.ip;
	}

	/** 服务器断开：返回 true 表示会自动重连（调用方保留任务），false 表示不重连（由调用方按原来的方式结束任务）。 */
	boolean begin(ServerData server, boolean unexpected) {
		if (!unexpected || server == null || server.ip == null || server.ip.isBlank() || server.isLan() || server.isRealm()) {
			return false;
		}
		this.server = server;
		active = true;
		connecting = false;
		tries = 0;
		waitTicks = backoff.nextDelayTicks();
		return true;
	}

	/** 每个客户端 tick 调用（只在 {@link #isActive()} 时调用）。 */
	Status tick(Minecraft mc) {
		if (!active) {
			return Status.GAVE_UP;
		}
		if (connecting) {
			connectingTicks++;
			// 连接失败时原版会弹出断开界面（带原因，例如 Connection refused / Timed out）；这里据此判定本次失败。
			// 注意：连接成功后界面会切到加载画面而不是断开界面，所以不能用“连接界面不在了”来判断失败。
			if (connectingTicks > SCREEN_GRACE_TICKS && mc.gui.screen() instanceof DisconnectedScreen) {
				return attemptFailed();
			}
			// 兜底：已经很久还没登录进去（mc.player 仍为空）就回到标题界面取消这次连接，避免两个连接同时存在
			if (connectingTicks > CONNECT_TIMEOUT_TICKS && mc.player == null) {
				mc.gui.setScreen(new TitleScreen());
				return attemptFailed();
			}
			return Status.CONNECTING;
		}
		if (--waitTicks > 0) {
			return Status.WAITING;
		}
		ServerAddress address = ServerAddress.parseString(server.ip);
		tries++;
		connecting = true;
		connectingTicks = 0;
		CraftBotMod.LOGGER.info("Auto reconnect: connecting to {} (try {} of {})", server.ip, tries, MAX_ATTEMPTS);
		ConnectScreen.startConnecting(new TitleScreen(), mc, address, server, false, null);
		return Status.CONNECTING;
	}

	/** 已经重新进入世界并就绪：重连成功，退避计数清零。 */
	void onJoined() {
		active = false;
		connecting = false;
		tries = 0;
		backoff.reset();
		server = null;
	}

	/** 任务停止/换世界：取消等待中的重连。 */
	void cancel() {
		active = false;
		connecting = false;
		tries = 0;
		backoff.reset();
		server = null;
	}

	/** 给 Web UI / 日志用的一行描述。 */
	String describe() {
		if (!active) {
			return "";
		}
		if (connecting) {
			return "Reconnecting to " + serverName() + " (try " + tries + " of " + MAX_ATTEMPTS + ")";
		}
		return "Reconnecting to " + serverName() + " in " + Math.max(1, waitTicks / 20) + "s (try " + (tries + 1)
				+ " of " + MAX_ATTEMPTS + ")";
	}

	private Status attemptFailed() {
		connecting = false;
		CraftBotMod.LOGGER.info("Auto reconnect: try {} of {} to {} failed", tries, MAX_ATTEMPTS, serverName());
		if (backoff.exhausted()) {
			active = false;
			return Status.GAVE_UP;
		}
		waitTicks = backoff.nextDelayTicks();
		return Status.WAITING;
	}
}
