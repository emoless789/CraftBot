package com.craftbot.host;

import java.util.List;

/**
 * 给客户端渲染层用的只读叠加信息（不暴露可热重载模块内部的类型）。
 * <p>
 * 每 tick 由机器人控制器生成一个新的不可变快照并整体替换，渲染线程只读取快照，不直接触碰控制器内部状态，避免跨线程竞争。
 *
 * @param route   当前正在执行的路线，按前进顺序给出每一步落脚格的“地面点”（y 为脚所在格底面的世界坐标，即脚下地板顶面）
 * @param target  当前正在前往/挖掘的目标方块，没有则为 null
 * @param targets 所有被高亮的目标方块（扫描到的全部候选目标，含当前目标），没有则为空列表
 */
public record OverlayView(List<Waypoint> route, TargetView target, List<TargetView> targets) {
	public static final OverlayView EMPTY = new OverlayView(List.of(), null, List.of());

	public OverlayView {
		route = List.copyOf(route);
		targets = List.copyOf(targets);
	}

	/** 路线上的一个地面点（世界坐标，方块格中心）。 */
	public record Waypoint(double x, double y, double z) {
	}
}
