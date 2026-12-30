package com.craftbot.host;

/**
 * 机器人发布给 Web UI 的一次性提醒（例如缺少能挖目标矿石的工具）。{@code id} 单调递增，前端按 id 去重后弹 Toast；
 * 属于引导层，不随热重载替换。
 */
public record BotNotice(long id, String kind, String message) {
	/** 缺少能挖目标矿石的工具。 */
	public static final String KIND_MISSING_TOOL = "missing_tool";
}
