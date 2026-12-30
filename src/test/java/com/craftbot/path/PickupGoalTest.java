package com.craftbot.path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickupGoalTest {
	// 掉落物停在方块格 (10, 64, 10) 底部：水平中心 10.5，底部 y=64（落在 y=63 的方块顶面上）

	@Test
	void sameLevelCellsWithinReachOfRestingItem() {
		PickupGoal goal = new PickupGoal(10.5, 64.0, 10.5);
		// 同层正交相邻（距离 1.0）与同层斜对角（距离 √2 ≈ 1.414 ≤ 1.425）：都在拾取范围内
		assertTrue(goal.isGoal(9, 64, 10));
		assertTrue(goal.isGoal(11, 64, 10));
		assertTrue(goal.isGoal(9, 64, 9));
		assertTrue(goal.isGoal(10, 64, 10));
		// 水平差 2 格够不到
		assertFalse(goal.isGoal(8, 64, 10));
		assertFalse(goal.isGoal(12, 64, 10));
		assertFalse(goal.isGoal(8, 64, 8));
	}

	@Test
	void verticalReachMatchesVanillaPickupBox() {
		PickupGoal goal = new PickupGoal(10.5, 64.0, 10.5);
		// 掉落物底部比脚高 2 格（脚 62）：64 ≤ 62 + 2.3，够得到
		assertTrue(goal.isGoal(10, 62, 10));
		// 比脚高 3 格（脚 61）：64 > 61 + 2.3，够不到
		assertFalse(goal.isGoal(10, 61, 10));
		// 比脚低 1 格（脚 65）：64 < 65 - 0.75，够不到——斜对角挖脚下一层的矿时掉落物正好落在这里
		assertFalse(goal.isGoal(10, 65, 10));
	}

	@Test
	void reachFollowsItemWhileFallingAndForOffCenterItems() {
		// 下落中的掉落物底部在 64.3：脚 62 时 64.3 ≤ 62 + 2.3 刚好够得到，脚 61 够不到
		PickupGoal falling = new PickupGoal(10.5, 64.3, 10.5);
		assertTrue(falling.isGoal(10, 62, 10));
		assertFalse(falling.isGoal(10, 61, 10));
		// 掉落物底部在 63.2：脚 64 时 63.2 < 64 - 0.75，够不到；在 63.3 就够得到
		assertFalse(new PickupGoal(10.5, 63.2, 10.5).isGoal(10, 64, 10));
		assertTrue(new PickupGoal(10.5, 63.3, 10.5).isGoal(10, 64, 10));
		// 物品偏在格子西侧 0.3：x=8 的脚格中心 8.5 距离 1.7 够不到，x=9 中心 9.5 距离 0.7 够得到
		PickupGoal offset = new PickupGoal(10.2, 64.0, 10.5);
		assertFalse(offset.isGoal(8, 64, 10));
		assertTrue(offset.isGoal(9, 64, 10));
	}

	@Test
	void heuristicPointsTowardNearestReachableCell() {
		PickupGoal goal = new PickupGoal(10.5, 64.0, 10.5);
		assertEquals(0f, goal.heuristic(10, 64, 10), 1e-6f);
		assertTrue(goal.heuristic(5, 64, 10) > 3f, "离得越远启发值越大");
		// 站在掉落物下方 2 格内的上方格子不需要算“向上”，站在更下方则要向上 1 格
		assertEquals(0f, goal.heuristic(10, 64, 10), 1e-6f);
		assertEquals(0f, goal.heuristicDown(10, 64, 10), 1e-6f);
		assertTrue(goal.heuristicDown(10, 66, 10) > 1f, "站得比可拾取范围高时需要向下");
	}

	@Test
	void pathfinderDropsIntoPitToFetchItemAtBottom() {
		// 地面（y=0 层是地板，顶面 y=1），(5,0,5) 是挖掉矿石后留下的 1 格深坑，掉落物停在坑底 y=0
		TestGrid t = new TestGrid(0, -1, 0, 16, 10, 16);
		t.fillLayer(-1, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(5, 0, 5, TestGrid.AIR_FLAGS, 0f);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new PickupGoal(5.5, 0.0, 5.5),
				Pathfinder.Options.defaults());

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertFalse(result.actions().isEmpty());
		PathAction last = result.actions().get(result.actions().size() - 1);
		assertEquals(MoveType.DROP, last.type(), "应从坑边落进坑里");
		assertEquals(new BlockCoord(5, 0, 5), last.to(), "落点就是掉落物所在的坑底格");
		assertTrue(last.digs().isEmpty(), "坑已经是空的，不应再挖方块");
	}

	@Test
	void pathfinderReachesCellNextToItemOnFlatGround() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 10, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new PickupGoal(5.5, 1.0, 5.5),
				Pathfinder.Options.defaults());

		assertEquals(Pathfinder.Status.FOUND, result.status());
		BlockCoord end = result.actions().get(result.actions().size() - 1).to();
		assertEquals(1, end.y());
		assertTrue(Math.abs(end.x() - 5) <= 1 && Math.abs(end.z() - 5) <= 1, "终点应在掉落物相邻的一圈内: " + end);
		assertTrue(new PickupGoal(5.5, 1.0, 5.5).isGoal(end.x(), end.y(), end.z()));
	}
}
