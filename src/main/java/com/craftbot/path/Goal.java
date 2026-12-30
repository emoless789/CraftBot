package com.craftbot.path;

/** 寻路目标：判定节点是否到达 + 给出可采纳的启发值（单位：格）。 */
public interface Goal {
	/** (x,y,z) 是玩家脚所在格。 */
	boolean isGoal(int x, int y, int z);

	/**
	 * 带世界快照的判定（寻路器实际调用的是这个）：默认等同于 {@link #isGoal(int, int, int)}；
	 * 需要几何条件的子类（例如 {@link AdjacentGoal} 要求站在这里能直接看到目标方块）重写它。
	 */
	default boolean isGoal(Grid grid, int x, int y, int z) {
		return isGoal(x, y, z);
	}

	/** 到目标的最小剩余代价下界，单位为“格”（寻路器会乘以步行单格代价）。 */
	float heuristic(int x, int y, int z);

	/** 还需要下降多少格（用于向下代价下界；0 表示不需要下降）。 */
	float heuristicDown(int x, int y, int z);
}
