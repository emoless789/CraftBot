package com.craftbot.path;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * “不穿过方块挖矿”：挖目标矿石的站位（{@link AdjacentGoal}）必须满足站在这里能直接看到矿石；
 * 寻路动作的挖掘顺序也必须是从眼睛看得见的先挖（先挖头顶天花板，再挖上面的方块，最后挖头侧的方块）。
 */
class MiningVisibilityGoalTest {
	private static final Pathfinder.Options OPTS = Pathfinder.Options.defaults();

	/** 平地 (10,1,10) 的矿石被 3×3×3 石壳完全包住（石壳顶面 y=2 以上是空气）。 */
	private static TestGrid enclosedOreGrid() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 10, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx != 0 || dy != 0 || dz != 0) {
						t.set(10 + dx, 1 + dy, 10 + dz, TestGrid.STONE_FLAGS, TestGrid.STONE);
					}
				}
			}
		}
		return t;
	}

	@Test
	void enclosedOreGoalOnlyAcceptsVisibleStandingSpots() {
		TestGrid t = enclosedOreGrid();
		AdjacentGoal goal = new AdjacentGoal(10, 1, 10);

		assertTrue(goal.isGoal(t.grid, 9, 1, 10), "侧面相邻：站位格（石壳）到达时已被挖开，矿石直接看得见");
		assertTrue(goal.isGoal(t.grid, 10, 2, 10), "站在矿石正上方（石壳顶上）：脚下就是矿石");
		assertFalse(goal.isGoal(t.grid, 11, 2, 10), "站在矿石斜上方：矿石正上方的石壳还挡着，看不见");
		assertFalse(goal.isGoal(t.grid, 9, 2, 9), "斜上方：被石壳挡住，旧逻辑会隔着石头硬挖矿石");
		assertFalse(goal.isGoal(t.grid, 9, 2, 10), "侧上方：矿石正上方的石壳还挡着，看不见");
		// 纯距离判定不变（不依赖网格）
		assertTrue(goal.isGoal(9, 2, 9));
	}

	@Test
	void plannerStopsOnlyWhereTheOreIsActuallyVisible() {
		TestGrid t = enclosedOreGrid();
		AdjacentGoal goal = new AdjacentGoal(10, 1, 10);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, goal, OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status(), "被石头包住的矿必须能挖到（先把路挖进去）");
		BlockCoord end = result.actions().get(result.actions().size() - 1).to();
		assertTrue(goal.isGoal(end.x(), end.y(), end.z()), "终点应紧挨矿石: " + end);
		assertTrue(LineOfSight.canSee(t.grid, end.x(), end.y(), end.z(), 10, 1, 10),
				"终点站位必须能直接看到矿石，不能隔着石壳挖: " + end);
		List<BlockCoord> digs = result.actions().stream().flatMap(a -> a.digs().stream()).toList();
		assertFalse(digs.isEmpty(), "必须先挖开石壳才能到达能看见矿石的站位");
		assertFalse(end.equals(new BlockCoord(9, 2, 9)), "不能停在被石壳挡住的斜上方");
	}

	/** 低天花板下上台阶：先挖头顶的天花板（就在眼睛上方，直接看得见），再挖上面的方块，最后才挖头侧的方块。 */
	@Test
	void stepUpDigsOverheadClearanceBeforeUpperAndSideBlocks() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 8, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 机器人站在 (2,1,2) 的 1 格宽小室里，四周是挖不动的基岩，只能从前面上台阶
		for (int y = 1; y <= 3; y++) {
			t.set(1, y, 2, TestGrid.BEDROCK_FLAGS);
			t.set(2, y, 1, TestGrid.BEDROCK_FLAGS);
			t.set(2, y, 3, TestGrid.BEDROCK_FLAGS);
		}
		t.set(3, 1, 2, TestGrid.STONE_FLAGS, TestGrid.STONE); // 台阶（落脚地板）
		t.set(3, 2, 2, TestGrid.STONE_FLAGS, TestGrid.STONE); // f2：头侧挡路方块
		t.set(3, 3, 2, TestGrid.STONE_FLAGS, TestGrid.STONE); // h2：台阶上方方块
		t.set(2, 3, 2, TestGrid.STONE_FLAGS, TestGrid.STONE); // clearance：头顶天花板

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(3, 2, 2, 3, 2, 2), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertEquals(1, result.actions().size(), "只有一步跳台阶: " + result.actions());
		PathAction step = result.actions().get(0);
		assertEquals(MoveType.STEP_UP, step.type());
		assertEquals(List.of(new BlockCoord(2, 3, 2), new BlockCoord(3, 3, 2), new BlockCoord(3, 2, 2)), step.digs(),
				"挖掘顺序应从看得见的头顶天花板开始");
	}
}
