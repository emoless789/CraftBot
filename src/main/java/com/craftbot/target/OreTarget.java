package com.craftbot.target;

/** 扫描器找到的一个目标矿石方块。 */
public record OreTarget(int x, int y, int z, String groupId) {
	/** 玩家位置到该方块中心的欧氏距离平方。 */
	public double distanceSqTo(double px, double py, double pz) {
		double dx = (x + 0.5) - px;
		double dy = (y + 0.5) - py;
		double dz = (z + 0.5) - pz;
		return dx * dx + dy * dy + dz * dz;
	}

	public double distanceTo(double px, double py, double pz) {
		return Math.sqrt(distanceSqTo(px, py, pz));
	}

	public boolean isWithinY(int minY, int maxY) {
		return y >= minY && y <= maxY;
	}
}
