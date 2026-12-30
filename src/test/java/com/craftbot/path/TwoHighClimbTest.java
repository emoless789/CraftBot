package com.craftbot.path;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 两格高的障碍（高台、低天花板下的台阶/矿道）：寻路必须给出“垫脚上去”或“挖掉挡路方块再上”的动作，
 * 不能只生成一个跳不上去的普通 WALK/STEP_UP（执行时会变成对着墙原地一直跳）。
 */
class TwoHighClimbTest {
	private static final Pathfinder.Options OPTS = Pathfinder.Options.defaults();

	/** 露天两格高的台地（顶面 y=3），目标在台地上：有材料时应垫脚再跳上；没材料时应挖开台阶正面做落脚点。 */
	@Test
	void twoHighLedgePillarsOrDigsItsWayUp() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 12, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int x = 6; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				t.set(x, 1, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, 2, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		BoxGoal goal = new BoxGoal(9, 3, 8, 9, 3, 8);

		Pathfinder.Result withBlocks = Pathfinder.findPath(t.grid, 3, 1, 8, 4, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, withBlocks.status());
		assertTrue(withBlocks.actions().stream().anyMatch(a -> a.type() == MoveType.PILLAR_UP),
				"有方块时应垫脚上升: " + withBlocks.actions());
		assertEquals(new BlockCoord(9, 3, 8), withBlocks.actions().get(withBlocks.actions().size() - 1).to());

		Pathfinder.Result bare = Pathfinder.findPath(t.grid, 3, 1, 8, 0, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, bare.status());
		assertTrue(bare.actions().stream().noneMatch(a -> a.type() == MoveType.PILLAR_UP), "没材料时不能垫脚");
		List<BlockCoord> digs = bare.actions().stream().flatMap(a -> a.digs().stream()).toList();
		assertTrue(digs.contains(new BlockCoord(6, 2, 8)), "应挖掉台阶正面上方的挡路方块: " + bare.actions());
		assertEquals(new BlockCoord(9, 3, 8), bare.actions().get(bare.actions().size() - 1).to());
	}

	/**
	 * 两格高的矿道（低处矿道 2 格高，天花板上面是实心岩石）：上去的每一步要么垫脚、要么先把挡路的方块挖开。
	 * 低处矿道里起跳的台阶动作必须先挖掉头顶的天花板（不挖就跳不起来，执行时只会原地干跳）。
	 */
	@Test
	void twoHighTunnelPillarsOrDigsThroughLowCeiling() {
		TestGrid t = new TestGrid(0, 0, 0, 20, 12, 9);
		t.fill(TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 低处矿道（2 格高）：x ∈ [0, 4]
		for (int x = 0; x < 5; x++) {
			for (int z = 2; z <= 6; z++) {
				t.set(x, 1, z, TestGrid.AIR_FLAGS);
				t.set(x, 2, z, TestGrid.AIR_FLAGS);
			}
		}
		// 高处矿道（2 格高，地面比低处高 2 格）：x >= 5
		for (int x = 5; x < 20; x++) {
			for (int z = 2; z <= 6; z++) {
				t.set(x, 3, z, TestGrid.AIR_FLAGS);
				t.set(x, 4, z, TestGrid.AIR_FLAGS);
			}
		}
		BoxGoal goal = new BoxGoal(12, 3, 4, 12, 3, 4);

		for (int mats : new int[]{0, 4}) {
			Pathfinder.Result r = Pathfinder.findPath(t.grid, 2, 1, 4, mats, goal, OPTS);
			assertEquals(Pathfinder.Status.FOUND, r.status(), "mats=" + mats);
			assertEquals(new BlockCoord(12, 3, 4), r.actions().get(r.actions().size() - 1).to());
			boolean pillar = r.actions().stream().anyMatch(a -> a.type() == MoveType.PILLAR_UP);
			boolean digsBlocker = r.actions().stream().flatMap(a -> a.digs().stream())
					.anyMatch(c -> (c.y() == 2 || c.y() == 3) && c.x() <= 4);
			assertTrue(pillar || digsBlocker, "mats=" + mats + " 必须垫脚或挖掉挡路方块: " + r.actions());
			for (PathAction a : r.actions()) {
				if (a.type() == MoveType.STEP_UP && a.from().y() == 1) {
					assertTrue(a.digs().contains(new BlockCoord(a.from().x(), 3, a.from().z())),
							"低处矿道里跳台阶前必须先挖掉头顶的天花板: " + a);
				}
				if (a.type() == MoveType.PILLAR_UP) {
					assertTrue(a.digs().contains(new BlockCoord(a.from().x(), 3, a.from().z())),
							"低处矿道里垫脚前也要先挖掉头顶的天花板: " + a);
				}
			}
		}
		Pathfinder.Result noPlace = Pathfinder.findPath(t.grid, 2, 1, 4, 0, goal, OPTS.withAllowPlace(false));
		assertEquals(Pathfinder.Status.FOUND, noPlace.status(), "禁用放置时靠挖出台阶上去: " + noPlace.actions());
		assertTrue(noPlace.actions().stream().noneMatch(a -> a.type() == MoveType.PILLAR_UP));
		assertTrue(noPlace.actions().stream().flatMap(a -> a.digs().stream()).anyMatch(c -> c.y() == 2 && c.x() == 5),
				"应挖掉台阶正面的挡路方块: " + noPlace.actions());
	}

	/**
	 * 低天花板下的 1 格台阶（机器人站在 1 格深的坑里，头顶再隔 1 格就是岩石天花板）：
	 * 台阶本身只高 1 格，但起跳会被头顶的天花板挡住——必须先把头顶那块挖掉（或垫脚）才能跳上去。
	 */
	@Test
	void lowCeilingStepDigsCeilingAboveHeadBeforeJumping() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 12, 9);
		t.fill(TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 洞穴：脚 y=1、头 y=2，天花板 y=3
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 9; z++) {
				t.set(x, 1, z, TestGrid.AIR_FLAGS);
				t.set(x, 2, z, TestGrid.AIR_FLAGS);
			}
		}
		// x >= 5 是 1 格高的台阶（地面顶面 y=2），台阶上方两格已挖空（y=2、y=3）
		for (int x = 5; x < 16; x++) {
			for (int z = 0; z < 9; z++) {
				t.set(x, 1, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, 2, z, TestGrid.AIR_FLAGS);
				t.set(x, 3, z, TestGrid.AIR_FLAGS);
			}
		}
		// y >= 4 是岩石（天花板就是这些）——上面已经用石头整体填过了
		BoxGoal goal = new BoxGoal(10, 2, 4, 10, 2, 4);
		for (int mats : new int[]{0, 4}) {
			Pathfinder.Result r = Pathfinder.findPath(t.grid, 3, 1, 4, mats, goal, OPTS);
			assertEquals(Pathfinder.Status.FOUND, r.status(), "mats=" + mats);
			PathAction step = r.actions().stream().filter(a -> a.type() == MoveType.STEP_UP || a.type() == MoveType.PILLAR_UP)
					.findFirst().orElseThrow(() -> new AssertionError("应包含台阶/垫脚动作: " + r.actions()));
			boolean digsOverhead = step.digs().stream().anyMatch(c -> c.x() <= 4 && c.y() == 3);
			assertTrue(digsOverhead || step.type() == MoveType.PILLAR_UP,
					"跳台阶前必须先挖掉头顶挡路的天花板（或垫脚）: " + r.actions());
			assertEquals(new BlockCoord(10, 2, 4), r.actions().get(r.actions().size() - 1).to());
		}
	}

	/** 两格高的基岩墙（挖不动）：一次跳跃最多上 1 格，2 格必须拆成两步（垫脚 + 跳台阶）；没材料就不可达。 */
	@Test
	void neverJumpsTwoBlocksInOneStep() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 12, 9);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		// x >= 5：两格高的基岩墙，墙顶（y=3）是空气
		for (int x = 5; x < 12; x++) {
			for (int z = 0; z < 9; z++) {
				t.set(x, 1, z, TestGrid.BEDROCK_FLAGS);
				t.set(x, 2, z, TestGrid.BEDROCK_FLAGS);
			}
		}
		BoxGoal goal = new BoxGoal(8, 3, 4, 8, 3, 4);

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 2, 1, 4, 0, goal, OPTS).status(), "没材料、墙又挖不动时应不可达");

		Pathfinder.Result r = Pathfinder.findPath(t.grid, 2, 1, 4, 1, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, r.status(), "垫一层再跳上墙顶: " + r.actions());
		assertTrue(r.actions().stream().anyMatch(a -> a.type() == MoveType.PILLAR_UP), "应先垫脚: " + r.actions());
		for (PathAction a : r.actions()) {
			if (a.type() == MoveType.STEP_UP) {
				assertEquals(1, a.to().y() - a.from().y(), "跳台阶一次只能上 1 格: " + a);
			}
			assertFalse(a.type() == MoveType.WALK && a.to().y() != a.from().y(), "平走不能改变高度: " + a);
		}
		assertEquals(new BlockCoord(8, 3, 4), r.actions().get(r.actions().size() - 1).to());
	}
}
