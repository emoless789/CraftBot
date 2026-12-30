package com.craftbot.path;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 传送门返回：{@link PortalGoal} 只接受传送门方块格本身，寻路器必须能精确走到其中一格（站在里面等服务器传送）。 */
class PortalGoalTest {
	private static final Pathfinder.Options OPTS = Pathfinder.Options.defaults();

	@Test
	void goalAcceptsOnlyThePortalCell() {
		PortalGoal goal = new PortalGoal(8, 1, 10);
		assertTrue(goal.isGoal(8, 1, 10));
		assertFalse(goal.isGoal(7, 1, 10), "相邻格不算到达：必须站进传送门方块里才会被传送");
		assertFalse(goal.isGoal(8, 2, 10));
		assertFalse(goal.isGoal(8, 1, 11));
	}

	@Test
	void heuristicIsAdmissibleOnFlatGround() {
		PortalGoal goal = new PortalGoal(10, 1, 10);
		// 目标与起点同高：每格步行成本 walkCost，启发值（单位：格）不能超过实际步数
		assertEquals(0.0f, goal.heuristic(10, 1, 10), 1e-4f);
		assertTrue(goal.heuristic(5, 1, 10) <= 5.0f);
		assertTrue(goal.heuristic(5, 1, 7) <= 5f + 0.41421356f * 3 + 1e-3f,
				"斜着 5x3 格的最短步数下界是 max + (√2-1)·min ≈ 6.24 格（3 步斜走 + 2 步直走）");
		// 目标在上方：向上要算进启发值；目标在下方：heuristic 为 0，由 heuristicDown 单独算
		assertEquals(2.0f, goal.heuristic(10, -1, 10), 1e-4f);
		assertEquals(0.0f, goal.heuristicDown(10, -1, 10), 1e-4f);
		assertEquals(0.0f, goal.heuristic(10, 4, 10), 1e-4f);
		assertEquals(3.0f, goal.heuristicDown(10, 4, 10), 1e-4f);
	}

	@Test
	void plannerWalksIntoThePortalCell() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 8, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 传送门方块：无碰撞、可通行（WorldSnapshot 对 nether_portal 的分类就是 PASSABLE | OPEN），脚下是黑曜石框底
		t.set(10, 1, 10, TestGrid.AIR_FLAGS);
		t.set(10, 0, 10, CellFlags.SUPPORT | CellFlags.ATTACH, TestGrid.OBSIDIAN);

		PortalGoal goal = new PortalGoal(10, 1, 10);
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 4, 1, 10, 0, goal, OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		PathAction last = result.actions().get(result.actions().size() - 1);
		assertEquals(new BlockCoord(10, 1, 10), last.to(), "路径终点必须正好是传送门格");
		assertTrue(goal.isGoal(last.to().x(), last.to().y(), last.to().z()));
		assertTrue(last.digs().isEmpty(), "平地走进传送门不需要挖任何方块");
	}

	@Test
	void multiCellGoalAcceptsAnyEntryCell() {
		PortalGoal goal = new PortalGoal(List.of(new BlockCoord(10, 1, 10), new BlockCoord(11, 1, 10),
				new BlockCoord(12, 1, 10)));
		assertTrue(goal.isGoal(10, 1, 10));
		assertTrue(goal.isGoal(11, 1, 10));
		assertTrue(goal.isGoal(12, 1, 10));
		assertFalse(goal.isGoal(9, 1, 10));
		assertFalse(goal.isGoal(11, 2, 10));
		assertEquals(3, goal.cells().size());
		assertThrows(IllegalArgumentException.class, () -> new PortalGoal(List.of()));
	}

	@Test
	void multiCellHeuristicIsMinOverCells() {
		PortalGoal goal = new PortalGoal(List.of(new BlockCoord(10, 1, 10), new BlockCoord(14, 1, 10)));
		// 离 (4,1,10) 最近的是 (10,1,10)：6 格
		assertEquals(6.0f, goal.heuristic(4, 1, 10), 1e-4f);
		// 站在两格中间：到两格都是 2 格
		assertEquals(2.0f, goal.heuristic(12, 1, 10), 1e-4f);
		// 目标在下方：向上部分不计，水平距离照算；下降量由 heuristicDown 单独计（最高目标格 y=1）
		assertEquals(2.0f, goal.heuristic(12, 3, 10), 1e-4f);
		assertEquals(2.0f, goal.heuristicDown(12, 3, 10), 1e-4f);
		assertEquals(0.0f, goal.heuristicDown(12, -2, 10), 1e-4f);
	}

	@Test
	void plannerPicksTheReachableEntryCell() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 8, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 3 宽传送门底排：中间和右边两格可站，左边一格被黑曜石堵住（模拟门口被挡住/不可达，挖不动）
		for (int x = 8; x <= 10; x++) {
			t.set(x, 1, 10, TestGrid.AIR_FLAGS);
			t.set(x, 0, 10, CellFlags.SUPPORT | CellFlags.ATTACH, TestGrid.OBSIDIAN);
		}
		t.set(8, 1, 10, CellFlags.SUPPORT | CellFlags.ATTACH, TestGrid.OBSIDIAN);
		// 起点在右边：只有 (10,1,10) 可达，(9,1,10) 被 (8) 无关
		PortalGoal goal = new PortalGoal(List.of(new BlockCoord(8, 1, 10), new BlockCoord(9, 1, 10),
				new BlockCoord(10, 1, 10)));
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 13, 1, 10, 0, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		PathAction last = result.actions().get(result.actions().size() - 1);
		assertEquals(new BlockCoord(10, 1, 10), last.to(), "多格目标应走到最近的可达入口格");

		// 只给被堵住的 (8,1,10) 当目标则不可达
		Pathfinder.Result blocked = Pathfinder.findPath(t.grid, 13, 1, 10, 0, new PortalGoal(8, 1, 10), OPTS);
		assertEquals(Pathfinder.Status.UNREACHABLE, blocked.status());
	}
}
