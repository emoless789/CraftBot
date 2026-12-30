package com.craftbot.path;

/**
 * 自动探索目标：走到距锚点（anchorX, anchorZ）水平欧氏距离 ≥ targetRadius 的任意可站立格。
 * 旧实现是“朝某个正方向走 N 格”的盒子目标，遇到湖、山、悬崖就只能原地失败；
 * 换成环形目标后，寻路器可以自己绕路、挖洞、游泳、搭桥，只要能向外推进就算成功。
 * 可选限制脚所在高度范围 [minY, maxY]（矿道探索时保持在锚点高度附近）。
 */
public record RadialGoal(int anchorX, int anchorZ, int targetRadius, int minY, int maxY) implements Goal {
	public RadialGoal(int anchorX, int anchorZ, int targetRadius) {
		this(anchorX, anchorZ, targetRadius, Integer.MIN_VALUE, Integer.MAX_VALUE);
	}

	@Override
	public boolean isGoal(int px, int py, int pz) {
		if (py < minY || py > maxY) {
			return false;
		}
		double dx = px - anchorX;
		double dz = pz - anchorZ;
		return dx * dx + dz * dz >= (double) targetRadius * targetRadius;
	}

	@Override
	public float heuristic(int px, int py, int pz) {
		double distance = Math.hypot(px - anchorX, pz - anchorZ);
		return (float) Math.max(0.0, targetRadius - distance);
	}

	@Override
	public float heuristicDown(int px, int py, int pz) {
		return 0f;
	}
}
