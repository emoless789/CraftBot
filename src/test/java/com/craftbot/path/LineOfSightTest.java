package com.craftbot.path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 视线判断：站在某格时能不能不被别的方块挡住、直接看到目标方块（决定能不能挖它）。
 * 玩家脚在 (5,1,5)、眼睛在 (5.5, 2.62, 5.5)，地板 y=0。
 */
class LineOfSightTest {
	private static final int SX = 5;
	private static final int SY = 1;
	private static final int SZ = 5;

	private static TestGrid flat() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 10, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		return t;
	}

	/** 采样点：19 个（中心 + 6 个面中心 + 12 条棱中点），全部严格落在方块内部。 */
	@Test
	void samplesCoverCenterFacesAndEdgesInsideTheBlock() {
		double[][] samples = LineOfSight.samples(3, 4, 5);
		assertEquals(19, samples.length);
		for (double[] p : samples) {
			assertTrue(p[0] > 3 && p[0] < 4 && p[1] > 4 && p[1] < 5 && p[2] > 5 && p[2] < 6,
					"采样点应在方块内部: " + java.util.Arrays.toString(p));
		}
	}

	/** 上下左右、头顶、脚下：紧挨着身体的方块总是直接看得见，就算矿石被石头完全包住（站位格是挖出来的）。 */
	@Test
	void seesBodyAdjacentBlocksEvenWhenEnclosedInStone() {
		TestGrid t = flat();
		// 把 (5,1,5) 周围 3×3×3 填满石头，只留中间的矿石 (5,1,5)
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					if (dx != 0 || dy != 0 || dz != 0) {
						t.set(5 + dx, 1 + dy, 5 + dz, TestGrid.STONE_FLAGS, TestGrid.STONE);
					}
				}
			}
		}
		assertTrue(LineOfSight.canSee(t.grid, 4, 1, 5, 5, 1, 5), "侧面相邻（站位格是包住矿的石头，到达时已被挖开）");
		assertTrue(LineOfSight.canSee(t.grid, 6, 1, 5, 5, 1, 5), "另一侧面");
		assertTrue(LineOfSight.canSee(t.grid, 5, 1, 4, 5, 1, 5), "前侧");
		assertTrue(LineOfSight.canSee(t.grid, 5, 2, 5, 5, 1, 5), "站在矿石正上方往下挖");
	}

	/** 头侧相邻（矿石在头旁边一格）不会被矿石上方的石头挡住。 */
	@Test
	void blockAboveOreDoesNotHideItsSideFace() {
		TestGrid t = flat();
		t.set(6, 1, 5, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(6, 2, 5, TestGrid.STONE_FLAGS, TestGrid.STONE);
		assertTrue(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 5), "矿石侧面紧挨玩家的脚格，上方的石头挡不住");
	}

	/** 斜对角的矿石（脚所在层）：四周全空时看得见；角柱和矿石正上方都被堵死时看不见。 */
	@Test
	void diagonalCellNeedsAnOpenCornerPath() {
		TestGrid t = flat();
		assertTrue(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "四周全空时斜对角可见");

		t.set(6, 1, 5, TestGrid.STONE_FLAGS, TestGrid.STONE); // 堵住两条脚格角柱
		t.set(5, 1, 6, TestGrid.STONE_FLAGS, TestGrid.STONE);
		assertTrue(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "角柱堵了还能从头顶两侧斜着看进矿石顶面");

		t.set(6, 2, 6, TestGrid.STONE_FLAGS, TestGrid.STONE); // 矿石正上方也堵住
		assertFalse(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "矿石三面都被石头挡住，不能穿过角柱/上方石头挖");
	}

	/** 斜上方（脚上方 2 格、旁边 1 格）的矿石：前面的头格和头顶上方都被堵住时看不见；头顶开一格就能看见。 */
	@Test
	void diagonalUpOreHiddenWhenFrontHeadAndAboveHeadAreSolid() {
		TestGrid t = flat();
		t.set(6, 2, 5, TestGrid.STONE_FLAGS, TestGrid.STONE); // 正前方头格
		t.set(5, 3, 5, TestGrid.STONE_FLAGS, TestGrid.STONE); // 自己头顶上方
		assertFalse(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 3, 5), "两条视线通道都被堵住");
		t.set(5, 3, 5, TestGrid.AIR_FLAGS, 0f);
		assertTrue(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 3, 5), "头顶上方是空的，能往上斜着看到");
	}

	/** 低矮方块（雪层/地毯/下半砖）不是 OPEN：挡住视线的格子按不透明处理，宁可绕开也不隔着它挖。 */
	@Test
	void lowBlocksAreNotSeeThrough() {
		TestGrid t = flat();
		t.set(6, 2, 5, TestGrid.LOW_FLAGS);
		t.set(5, 2, 6, TestGrid.LOW_FLAGS);
		t.set(6, 1, 5, TestGrid.LOW_FLAGS);
		t.set(5, 1, 6, TestGrid.LOW_FLAGS);
		assertFalse(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "角柱是低矮方块时快照按不透明处理");
	}

	/** 隔着水能看见（客户端射线不把流体当方块），隔着岩浆看不见（不隔着岩浆挖）。 */
	@Test
	void seesThroughWaterButNotLava() {
		TestGrid t = flat();
		// 斜对角矿石 (6,1,6) 的角柱和正上方全是水
		t.set(6, 1, 5, TestGrid.WATER_FLAGS);
		t.set(5, 1, 6, TestGrid.WATER_FLAGS);
		t.set(6, 2, 5, TestGrid.WATER_FLAGS);
		t.set(5, 2, 6, TestGrid.WATER_FLAGS);
		t.set(6, 2, 6, TestGrid.WATER_FLAGS);
		assertTrue(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "水透光");
		// 把矿石周围的格子换成岩浆：不能隔着岩浆挖
		t.set(6, 1, 5, TestGrid.LAVA_FLAGS);
		t.set(5, 1, 6, TestGrid.LAVA_FLAGS);
		t.set(6, 2, 5, TestGrid.LAVA_FLAGS);
		t.set(5, 2, 6, TestGrid.LAVA_FLAGS);
		t.set(6, 2, 6, TestGrid.LAVA_FLAGS);
		assertFalse(LineOfSight.canSee(t.grid, SX, SY, SZ, 6, 1, 6), "岩浆不透光");
	}

	/** 隔着整堵墙当然看不见。 */
	@Test
	void wallBlocksSightThroughIt() {
		TestGrid t = flat();
		for (int y = 1; y <= 5; y++) {
			for (int z = 0; z < 12; z++) {
				t.set(7, y, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		assertFalse(LineOfSight.canSee(t.grid, SX, SY, SZ, 8, 1, 5), "墙后面的方块看不见");
	}
}
