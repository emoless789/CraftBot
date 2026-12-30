package com.craftbot.path;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PathfinderTest {
	private static final Pathfinder.Options OPTS = Pathfinder.Options.defaults();

	@Test
	void walksStraightAcrossFlatGround() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 8, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(10, 1, 2, 10, 1, 2), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertEquals(8, result.actions().size());
		for (PathAction action : result.actions()) {
			assertEquals(MoveType.WALK, action.type());
			assertTrue(action.digs().isEmpty());
			assertNull(action.toPlace());
		}
		assertEquals(new BlockCoord(2, 1, 2), result.actions().get(0).from());
		assertEquals(new BlockCoord(10, 1, 2), result.actions().get(7).to());
		assertEquals(8 * 4.3f, result.cost(), 1e-3f);
	}

	@Test
	void startAlreadyAtGoalYieldsEmptyPath() {
		TestGrid t = new TestGrid(0, 0, 0, 8, 8, 8);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(2, 1, 2, 2, 1, 2), OPTS);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().isEmpty());
	}

	@Test
	void stepsUpOntoBlockAndDropsDown() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 8, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(4, 1, 2, TestGrid.STONE_FLAGS, TestGrid.STONE);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(6, 1, 2, 6, 1, 2), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.STEP_UP), "应跳上台阶");
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.DROP), "应跳下台阶");
		assertTrue(result.actions().stream().allMatch(a -> a.digs().isEmpty()), "不应挖任何方块");
		assertEquals(new BlockCoord(6, 1, 2), result.actions().get(result.actions().size() - 1).to());
	}

	@Test
	void digsThroughWallWhenCheaper() {
		TestGrid t = new TestGrid(0, 0, 0, 20, 8, 20);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 6; y++) {
			for (int z = 0; z < 20; z++) {
				t.set(10, y, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		List<BlockCoord> digs = result.actions().stream().flatMap(a -> a.digs().stream()).toList();
		assertTrue(digs.contains(new BlockCoord(10, 1, 10)), "应挖开脚位");
		assertTrue(digs.contains(new BlockCoord(10, 2, 10)), "应挖开头位");
		assertTrue(digs.stream().allMatch(c -> c.x() == 10), "只应挖墙上的方块");
	}

	@Test
	void prefersDetourOverDiggingVeryHardBlocks() {
		TestGrid t = new TestGrid(0, 0, 0, 20, 8, 20);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 6; y++) {
			for (int z = 4; z <= 15; z++) {
				t.set(10, y, z, TestGrid.STONE_FLAGS, TestGrid.OBSIDIAN);
			}
		}

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().stream().flatMap(a -> a.digs().stream())
				.noneMatch(c -> c.x() == 10), "不应挖 200 tick 的黑曜石级方块");
		assertTrue(result.cost() < 400f, "绕路应比硬挖便宜: " + result.cost());
	}

	@Test
	void unbreakableWallMakesGoalUnreachable() {
		TestGrid t = new TestGrid(0, 0, 0, 20, 8, 20);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 7; y++) {
			for (int z = 0; z < 20; z++) {
				t.set(10, y, z, TestGrid.BEDROCK_FLAGS);
			}
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status());
	}

	@Test
	void lavaIsNeverEntered() {
		TestGrid t = new TestGrid(0, 0, 0, 16, 8, 16);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(5, 1, 2, TestGrid.LAVA_FLAGS);
		t.set(5, 2, 2, TestGrid.LAVA_FLAGS);
		for (int x = 0; x < 16; x++) {
			t.set(x, 1, 1, TestGrid.BEDROCK_FLAGS);
			t.set(x, 2, 1, TestGrid.BEDROCK_FLAGS);
			t.set(x, 1, 3, TestGrid.BEDROCK_FLAGS);
			t.set(x, 2, 3, TestGrid.BEDROCK_FLAGS);
			t.set(x, 3, 1, TestGrid.BEDROCK_FLAGS);
			t.set(x, 3, 3, TestGrid.BEDROCK_FLAGS);
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(10, 1, 2, 10, 1, 2), OPTS);
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status());
	}

	@Test
	void neverStandsNextToLavaAndNeverDigsNextToLava() {
		TestGrid t = new TestGrid(0, 0, 0, 20, 8, 20);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		// 整面可挖的墙，其中 (10,1,10) 是岩浆
		for (int y = 1; y <= 6; y++) {
			for (int z = 0; z < 20; z++) {
				t.set(10, y, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		t.set(10, 1, 10, TestGrid.LAVA_FLAGS);
		BlockCoord lava = new BlockCoord(10, 1, 10);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		for (PathAction action : result.actions()) {
			assertTrue(!isAdjacent(action.from(), lava) && !isAdjacent(action.to(), lava),
					"不应站在岩浆旁边: " + action);
			for (BlockCoord dig : action.digs()) {
				assertTrue(!isAdjacent(dig, lava), "不应挖紧挨岩浆的方块: " + dig);
			}
		}
	}

	private static boolean isAdjacent(BlockCoord a, BlockCoord b) {
		int d = Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z());
		return d <= 1;
	}

	/** 斜走不能切过脚下是岩浆块的角柱：玩家中心会被带进角柱、踩到岩浆块受伤。 */
	@Test
	void diagonalWalkNeverCutsCornerOverMagmaBlock() {
		TestGrid t = new TestGrid(0, 0, 0, 8, 8, 8);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(3, 0, 3, TestGrid.MAGMA_FLAGS);
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		BoxGoal goal = new BoxGoal(3, 1, 4, 3, 1, 4);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().stream().noneMatch(a -> a.type() == MoveType.WALK
				&& a.from().equals(new BlockCoord(2, 1, 3)) && a.to().equals(new BlockCoord(3, 1, 4))),
				"不应斜穿岩浆块所在的角柱 (3,1,3): " + result.actions());
		for (PathAction a : result.actions()) {
			assertTrue(!(a.to().x() == 3 && a.to().z() == 3), "不应站到岩浆块上方: " + a);
		}

		// 对照：把那格岩浆块换成石头，直接斜走一步就是最短路
		TestGrid open = new TestGrid(0, 0, 0, 8, 8, 8);
		open.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		Pathfinder.Result direct = Pathfinder.findPath(open.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, direct.status());
		assertEquals(1, direct.actions().size());
		assertEquals(MoveType.WALK, direct.actions().get(0).type());
		assertEquals(new BlockCoord(3, 1, 4), direct.actions().get(0).to());
	}

	/** 斜走也不能切过脚下是岩浆的角柱（角柱上方是空气，但踩进去会掉进岩浆）。 */
	@Test
	void diagonalWalkNeverCutsCornerOverLava() {
		TestGrid t = new TestGrid(0, 0, 0, 8, 8, 8);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(3, 0, 3, TestGrid.LAVA_FLAGS);
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		BoxGoal goal = new BoxGoal(3, 1, 4, 3, 1, 4);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().stream().noneMatch(a -> a.from().equals(new BlockCoord(2, 1, 3))
				&& a.to().equals(new BlockCoord(3, 1, 4))), "不应斜穿岩浆角柱 (3,1,3): " + result.actions());
	}

	/** 遇到岩浆沟：有方块就放方块搭桥过去（搭桥可以先站在岸边岩浆旁边）；没有方块就只能绕路/不可达。 */
	@Test
	void bridgesOverLavaWithMaterials() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 8, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int z = 0; z < 12; z++) {
			for (int x = 5; x <= 7; x++) {
				t.set(x, 0, z, TestGrid.LAVA_FLAGS);
			}
		}
		Pathfinder.Options opts = OPTS.withAllowPillar(false);
		BoxGoal goal = new BoxGoal(9, 1, 5, 9, 1, 5);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 3, 1, 5, 3, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		List<PathAction> bridges = result.actions().stream().filter(a -> a.type() == MoveType.BRIDGE).toList();
		assertEquals(3, bridges.size(), "3 格宽的岩浆沟应搭 3 块桥: " + result.actions());
		assertEquals(new BlockCoord(5, 0, 5), bridges.get(0).toPlace());
		assertEquals(new BlockCoord(4, 0, 5), bridges.get(0).placeAgainst());
		assertEquals(new BlockCoord(5, 1, 5), bridges.get(0).to());
		assertEquals(new BlockCoord(6, 0, 5), bridges.get(1).toPlace());
		assertEquals(new BlockCoord(5, 0, 5), bridges.get(1).placeAgainst(), "第二段桥应附着在第一段放进岩浆的方块上");
		assertEquals(new BlockCoord(7, 0, 5), bridges.get(2).toPlace());
		assertEquals(new BlockCoord(6, 0, 5), bridges.get(2).placeAgainst());
		assertEquals(new BlockCoord(9, 1, 5), result.actions().get(result.actions().size() - 1).to());
		for (PathAction a : result.actions()) {
			assertTrue(a.to().equals(new BlockCoord(9, 1, 5)) || t.grid.flags(a.to().x(), a.to().y() - 1, a.to().z()) != TestGrid.LAVA_FLAGS
					|| a.type() == MoveType.BRIDGE, "不应直接站到岩浆上面: " + a);
		}

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 3, 1, 5, 2, goal, opts).status(), "只有 2 块材料搭不过 3 格宽的岩浆沟");
		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 3, 1, 5, 3, goal, opts.withAllowBridge(false)).status(),
				"禁止搭桥后应过不去岩浆沟");
	}

	/** 遇到岩浆块：在岩浆块上面放一个方块再跳上去踩着过去，不直接踩岩浆块；材料不够或禁止放置就过不去。 */
	@Test
	void coversMagmaBlockWithPlacedBlockAndStepsOver() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 8, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int z = 0; z < 12; z++) {
			t.set(6, 0, z, TestGrid.MAGMA_FLAGS);
		}
		Pathfinder.Options opts = OPTS.withAllowPillar(false);
		BoxGoal goal = new BoxGoal(9, 1, 5, 9, 1, 5);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 4, 1, 5, 1, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		List<PathAction> bridges = result.actions().stream().filter(a -> a.type() == MoveType.BRIDGE).toList();
		assertEquals(1, bridges.size(), "1 格宽的岩浆块带应盖 1 块方块: " + result.actions());
		PathAction cover = bridges.get(0);
		assertEquals(new BlockCoord(6, 1, 5), cover.toPlace(), "方块放在岩浆块正上方那一格");
		assertEquals(new BlockCoord(6, 0, 5), cover.placeAgainst(), "附着在岩浆块顶面");
		assertEquals(new BlockCoord(6, 2, 5), cover.to(), "踩在盖板方块上（比原地高一格）");
		assertEquals(new BlockCoord(5, 1, 5), cover.from());
		for (PathAction a : result.actions()) {
			assertTrue(t.grid.flags(a.to().x(), a.to().y() - 1, a.to().z()) != TestGrid.MAGMA_FLAGS,
					"不应有动作直接站到岩浆块上: " + a);
		}
		assertEquals(new BlockCoord(9, 1, 5), result.actions().get(result.actions().size() - 1).to());

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 4, 1, 5, 0, goal, opts).status(), "没有方块盖住岩浆块时应过不去");
		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 4, 1, 5, 1, goal, opts.withAllowBridge(false)).status(),
				"禁止放方块后不应踩着岩浆块过去");
	}

	/** 2 格宽的岩浆块带：先盖第一格踩上去，再贴着放下的方块往第二格岩浆块上方放方块，一路踩在方块上过去。 */
	@Test
	void coversTwoWideMagmaStrip() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 8, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int z = 0; z < 12; z++) {
			t.set(6, 0, z, TestGrid.MAGMA_FLAGS);
			t.set(7, 0, z, TestGrid.MAGMA_FLAGS);
		}
		Pathfinder.Options opts = OPTS.withAllowPillar(false);
		BoxGoal goal = new BoxGoal(10, 1, 5, 10, 1, 5);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 4, 1, 5, 2, goal, opts);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		List<PathAction> bridges = result.actions().stream().filter(a -> a.type() == MoveType.BRIDGE).toList();
		assertEquals(2, bridges.size(), "2 格宽的岩浆块带应盖 2 块方块: " + result.actions());
		assertEquals(new BlockCoord(6, 1, 5), bridges.get(0).toPlace());
		assertEquals(new BlockCoord(6, 0, 5), bridges.get(0).placeAgainst());
		assertEquals(new BlockCoord(6, 2, 5), bridges.get(0).to());
		assertEquals(new BlockCoord(7, 1, 5), bridges.get(1).toPlace());
		assertEquals(new BlockCoord(6, 1, 5), bridges.get(1).placeAgainst(), "第二块应贴着刚放下的盖板方块");
		assertEquals(new BlockCoord(7, 2, 5), bridges.get(1).to());
		for (PathAction a : result.actions()) {
			assertTrue(t.grid.flags(a.to().x(), a.to().y() - 1, a.to().z()) != TestGrid.MAGMA_FLAGS,
					"不应有动作直接站到岩浆块上: " + a);
		}

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 4, 1, 5, 1, goal, opts).status(), "只有 1 块方块盖不过 2 格宽的岩浆块带");
	}

	/** 实心地板上、岩浆被地板方块隔开（正下方或地板同一层旁边）是安全的：可以走岩浆湖岸边、走岩浆上面的实心地壳。 */
	@Test
	void walksOnSolidFloorDirectlyAboveLava() {
		TestGrid t = new TestGrid(0, -2, 0, 12, 10, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int z = 0; z < 12; z++) {
			for (int x = 5; x <= 7; x++) {
				t.set(x, -1, z, TestGrid.LAVA_FLAGS); // 地板正下方是岩浆
			}
		}
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 3, 1, 5, 0, new BoxGoal(9, 1, 5, 9, 1, 5), opts);
		assertEquals(Pathfinder.Status.FOUND, result.status(), "踩在实心地板上、岩浆在下方应能走过去");
		assertEquals(new BlockCoord(9, 1, 5), result.actions().get(result.actions().size() - 1).to());
		assertTrue(result.actions().stream().allMatch(a -> a.digs().isEmpty()), "不应需要挖方块");
	}

	@Test
	void dropsUpToThreeBlocks() {
		TestGrid t = new TestGrid(0, -6, 0, 16, 12, 8);
		for (int x = 0; x <= 4; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		for (int x = 5; x <= 12; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, -3, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 4, 1, 2, 0, new BoxGoal(6, -2, 2, 6, -2, 2),
				OPTS.withAllowPlace(false));

		assertEquals(Pathfinder.Status.FOUND, result.status());
		PathAction drop = result.actions().stream().filter(a -> a.type() == MoveType.DROP).findFirst().orElseThrow();
		assertEquals(new BlockCoord(5, -2, 2), drop.to());
		assertEquals(new BlockCoord(4, 1, 2), drop.from(), "DROP 动作从当前格直接指向落点");
		assertTrue(drop.digs().isEmpty());
		assertEquals(new BlockCoord(6, -2, 2), result.actions().get(result.actions().size() - 1).to());
	}

	@Test
	void doesNotDropFourBlocks() {
		TestGrid t = new TestGrid(0, -6, 0, 16, 12, 8);
		for (int x = 0; x <= 4; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		for (int x = 5; x <= 12; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, -4, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 4, 1, 2, 0, new BoxGoal(6, -3, 2, 6, -3, 2),
				OPTS.withAllowPlace(false));
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status());
	}

	@Test
	void digsDownThroughSolidRock() {
		TestGrid t = new TestGrid(0, -4, 0, 8, 16, 8);
		t.fill(TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(2, 1, 2, TestGrid.AIR_FLAGS);
		t.set(2, 2, 2, TestGrid.AIR_FLAGS);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(2, -1, 2, 2, -1, 2), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertEquals(2, result.actions().size());
		assertEquals(MoveType.DIG_DOWN, result.actions().get(0).type());
		assertEquals(List.of(new BlockCoord(2, 0, 2)), result.actions().get(0).digs());
		assertEquals(new BlockCoord(2, 0, 2), result.actions().get(0).to());
		assertEquals(List.of(new BlockCoord(2, -1, 2)), result.actions().get(1).digs());
		assertEquals(new BlockCoord(2, -1, 2), result.actions().get(1).to());
	}

	@Test
	void pillarUpNeedsMaterialsAndChainsPlacedBlocks() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 12, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		BoxGoal goal = new BoxGoal(5, 4, 5, 5, 4, 5);

		Pathfinder.Result withThree = Pathfinder.findPath(t.grid, 5, 1, 5, 3, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, withThree.status());
		assertEquals(3, withThree.actions().size());
		for (PathAction action : withThree.actions()) {
			assertEquals(MoveType.PILLAR_UP, action.type());
			assertTrue(action.digs().isEmpty());
		}
		assertEquals(new BlockCoord(5, 1, 5), withThree.actions().get(0).toPlace());
		assertEquals(new BlockCoord(5, 0, 5), withThree.actions().get(0).placeAgainst());
		assertEquals(new BlockCoord(5, 2, 5), withThree.actions().get(1).toPlace());
		assertEquals(new BlockCoord(5, 1, 5), withThree.actions().get(1).placeAgainst(), "第二步应附着在刚放下的方块上");
		assertEquals(new BlockCoord(5, 3, 5), withThree.actions().get(2).toPlace());
		assertEquals(new BlockCoord(5, 4, 5), withThree.actions().get(2).to());

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 5, 1, 5, 2, goal, OPTS).status(), "材料不够应不可达");
		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 5, 1, 5, 3, goal, OPTS.withAllowPlace(false)).status(),
				"禁用放置后应不可达");
	}

	/**
	 * 挖掘/放置方块用“相对网格原点的 24 位坐标”编码（0 留给“没有”）：负原点、负坐标的网格上必须原样还原，
	 * 否则路径会挖错方块、把方块放到别处。
	 */
	@Test
	void placeAndDigCoordinatesRoundTripOnOffsetGrid() {
		TestGrid t = new TestGrid(-16, -8, -16, 12, 12, 12);
		t.fillLayer(-8, TestGrid.STONE_FLAGS, TestGrid.STONE);
		t.set(-11, -7, -11, TestGrid.AIR_FLAGS);
		t.set(-11, -6, -11, TestGrid.AIR_FLAGS);
		BoxGoal goal = new BoxGoal(-11, -5, -11, -11, -5, -11);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, -11, -7, -11, 2, goal, OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertEquals(2, result.actions().size());
		PathAction first = result.actions().get(0);
		assertEquals(MoveType.PILLAR_UP, first.type());
		assertEquals(new BlockCoord(-11, -7, -11), first.toPlace());
		assertEquals(new BlockCoord(-11, -8, -11), first.placeAgainst());
		PathAction second = result.actions().get(1);
		assertEquals(new BlockCoord(-11, -6, -11), second.toPlace());
		assertEquals(new BlockCoord(-11, -7, -11), second.placeAgainst(), "第二步应附着在刚放下的方块上");
		assertEquals(new BlockCoord(-11, -5, -11), second.to());
	}

	@Test
	void bridgesAcrossGapWithMaterials() {
		TestGrid t = new TestGrid(0, -6, 0, 14, 12, 8);
		for (int x = 0; x <= 3; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		for (int x = 7; x <= 11; x++) {
			for (int z = 0; z < 8; z++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		BoxGoal goal = new BoxGoal(8, 1, 4, 8, 1, 4);

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 3, 1, 4, 3, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		List<PathAction> bridges = result.actions().stream().filter(a -> a.type() == MoveType.BRIDGE).toList();
		assertEquals(3, bridges.size());
		assertEquals(new BlockCoord(4, 0, 4), bridges.get(0).toPlace());
		assertEquals(new BlockCoord(3, 0, 4), bridges.get(0).placeAgainst());
		assertEquals(new BlockCoord(5, 0, 4), bridges.get(1).toPlace());
		assertEquals(new BlockCoord(4, 0, 4), bridges.get(1).placeAgainst(), "第二段桥应附着在第一段桥的方块上");
		assertEquals(new BlockCoord(6, 0, 4), bridges.get(2).toPlace());
		assertEquals(new BlockCoord(8, 1, 4), result.actions().get(result.actions().size() - 1).to());

		assertEquals(Pathfinder.Status.UNREACHABLE,
				Pathfinder.findPath(t.grid, 3, 1, 4, 2, goal, OPTS).status(), "只有 2 块材料搭不过 3 格宽的坑");
	}

	@Test
	void neverDigsDirectlyBeneathGravityBlocks() {
		// 墙 x=10 高 1..6，其中头位一层 (10,2,z) 全是沙子：脚位 (10,1,z) 正上方是沙子，绝不能挖；
		// 机器人可以改在更高的楼层（踩在 y=1 的石头上面，挖 y=2 的沙子和 y=3 的石头）穿过去，但任何被挖的格子正上方都不能是重力方块。
		TestGrid t = new TestGrid(0, 0, 0, 20, 10, 20);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 6; y++) {
			for (int z = 0; z < 20; z++) {
				t.set(10, y, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		for (int z = 0; z < 20; z++) {
			t.set(10, 2, z, TestGrid.SAND_FLAGS, 0f);
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		for (PathAction action : result.actions()) {
			for (BlockCoord dig : action.digs()) {
				assertTrue((t.grid.flags(dig.x(), dig.y() + 1, dig.z()) & CellFlags.GRAVITY) == 0,
						"不能挖正上方有重力方块的格子: " + dig);
				assertTrue(dig.y() != 1, "脚位 y=1 的那层在沙子正下方，不应被挖");
			}
		}
		// 对照：沙子换成隔了一层石头的位置 (10,4,z) 时，挖脚位/头位都安全
		TestGrid safe = new TestGrid(0, 0, 0, 20, 10, 20);
		safe.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 6; y++) {
			for (int z = 0; z < 20; z++) {
				safe.set(10, y, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		for (int z = 0; z < 20; z++) {
			safe.set(10, 4, z, TestGrid.SAND_FLAGS, 0f);
		}
		Pathfinder.Result ok = Pathfinder.findPath(safe.grid, 5, 1, 10, 0, new AdjacentGoal(14, 1, 10), OPTS);
		assertEquals(Pathfinder.Status.FOUND, ok.status());
		assertTrue(ok.actions().stream().flatMap(ac -> ac.digs().stream()).anyMatch(c -> c.x() == 10));
	}

	@Test
	void nodeLimitReportsLimitReached() {
		TestGrid t = new TestGrid(0, 0, 0, 60, 8, 60);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 2, 0, new BoxGoal(50, 1, 50, 50, 1, 50),
				OPTS.withMaxNodes(5));
		assertEquals(Pathfinder.Status.LIMIT_REACHED, result.status());
		assertTrue(result.actions().isEmpty());
	}

	@Test
	void adjacentGoalAcceptsNeighboursAndRejectsFarCells() {
		AdjacentGoal goal = new AdjacentGoal(10, 5, 10);
		assertTrue(goal.isGoal(11, 5, 10));   // 侧面
		assertTrue(goal.isGoal(9, 4, 10));    // 斜下方（脚位比矿石低 1）
		assertTrue(goal.isGoal(10, 3, 10));   // 矿石在头顶 2 格
		assertTrue(goal.isGoal(10, 6, 10));   // 站在矿石上方
		assertTrue(!goal.isGoal(12, 5, 10));  // 水平差 2
		assertTrue(!goal.isGoal(10, 2, 10));  // 矿石在头顶 3 格
		assertTrue(!goal.isGoal(10, 7, 10));  // 矿石在脚下 2 格，太远
		assertEquals(0f, goal.heuristic(11, 5, 10), 1e-6f);
		assertTrue(goal.heuristic(0, 5, 0) > 8f);
	}

	@Test
	void weightedFallbackReachesDeepTargetWithFarFewerNodes() {
		// 地表 (30,1,30)，目标在正下方 41 格：最优搜索会在地表铺开大量节点，加权回退应直奔目标
		TestGrid t = new TestGrid(0, -45, 0, 61, 56, 61);
		t.fill(TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int y = 1; y <= 9; y++) {
			t.fillLayer(y, TestGrid.AIR_FLAGS, 0f);
		}
		BoxGoal goal = new BoxGoal(30, -40, 30, 30, -40, 30);

		Pathfinder.Result optimal = Pathfinder.findPath(t.grid, 30, 1, 30, 0, goal, OPTS);
		assertEquals(Pathfinder.Status.FOUND, optimal.status());
		assertTrue(optimal.expandedNodes() > 3000, "最优搜索应展开大量节点: " + optimal.expandedNodes());

		Pathfinder.Result limited = Pathfinder.findPath(t.grid, 30, 1, 30, 0, goal, OPTS.withMaxNodes(3000));
		assertEquals(Pathfinder.Status.LIMIT_REACHED, limited.status());

		Pathfinder.Result weighted = Pathfinder.findPath(t.grid, 30, 1, 30, 0, goal,
				OPTS.weighted().withMaxNodes(3000));
		assertEquals(Pathfinder.Status.FOUND, weighted.status());
		assertTrue(weighted.expandedNodes() * 5 < optimal.expandedNodes(),
				"加权搜索节点数应远少于最优搜索: " + weighted.expandedNodes() + " vs " + optimal.expandedNodes());
		assertEquals(new BlockCoord(30, -40, 30), weighted.actions().get(weighted.actions().size() - 1).to());
	}

	@Test
	void swimsAcrossWaterAndClimbsOut() {
		TestGrid t = new TestGrid(0, -4, 0, 20, 10, 8);
		for (int z = 0; z < 8; z++) {
			for (int x = 0; x <= 4; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 11; x <= 15; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 5; x <= 10; x++) {
				t.set(x, -2, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, -1, z, TestGrid.WATER_FLAGS);
				t.set(x, 0, z, TestGrid.WATER_FLAGS);
			}
		}

		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, new BoxGoal(13, 1, 3, 13, 1, 3), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertTrue(result.actions().stream().allMatch(a -> a.digs().isEmpty()), "过河不应挖方块");
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.SWIM && a.to().equals(new BlockCoord(5, 0, 3))),
				"应从岸边走进水面");
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.SWIM && a.to().equals(new BlockCoord(8, 0, 3))),
				"应横向游过水面");
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.SWIM_CLIMB && a.to().equals(new BlockCoord(11, 1, 3))),
				"应从水里爬上岸");
		assertEquals(new BlockCoord(13, 1, 3), result.actions().get(result.actions().size() - 1).to());
	}

	/** 建一条 5 格宽、2 格深的水渠，两岸顶部在 y=1；返回的网格可从 (2,1,3) 走到 (13,1,3)。 */
	private static TestGrid poolGrid() {
		TestGrid t = new TestGrid(0, -4, 0, 20, 10, 8);
		for (int z = 0; z < 8; z++) {
			for (int x = 0; x <= 4; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 11; x <= 15; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 5; x <= 10; x++) {
				t.set(x, -2, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, -1, z, TestGrid.WATER_FLAGS);
				t.set(x, 0, z, TestGrid.WATER_FLAGS);
			}
		}
		return t;
	}

	/** 水面上贴着低矮方块（睡莲/雪层/地毯/下半砖：只有 PASSABLE 没有 OPEN）：不能当成开阔水面游过去。 */
	@Test
	void swimRejectsWaterCoveredByLowBlock() {
		TestGrid t = poolGrid();
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		BoxGoal goal = new BoxGoal(13, 1, 3, 13, 1, 3);
		assertEquals(Pathfinder.Status.FOUND, Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts).status(),
				"没有盖子时应能游过去");

		// 水面格 y=0，其上方那格 (8,1,z) 换成低矮方块：整条横截线被盖住，游不过去
		for (int z = 0; z < 8; z++) {
			t.set(8, 1, z, TestGrid.LOW_FLAGS);
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status(), "水面上有低矮方块盖住时不应规划成可游水面");
	}

	/** 水面上方只有一格高的空间（第二格头顶是实心方块）：漂浮的玩家（高 1.8）钻不进去。 */
	@Test
	void swimRejectsWaterWithLowCeiling() {
		TestGrid t = poolGrid();
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		BoxGoal goal = new BoxGoal(13, 1, 3, 13, 1, 3);

		// 水面格 y=0：y+1 是空气，y+2 是基岩（只有一格矮洞）
		for (int z = 0; z < 8; z++) {
			t.set(8, 2, z, TestGrid.BEDROCK_FLAGS);
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status(), "头顶第二格被挡住的水面不能游");
	}

	/** 从高处水面顺着落入低 1 格的水面（F2）：玩家是在原水面高度横着进入目标列的，目标列脚到头都要无碰撞。 */
	@Test
	void swimDropIntoLowerWaterNeedsClearEntryColumn() {
		TestGrid t = new TestGrid(0, -4, 0, 20, 10, 8);
		for (int z = 0; z < 8; z++) {
			for (int x = 0; x <= 4; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			// 上层水池：水面格 y=0，池底 y=-1
			for (int x = 5; x <= 7; x++) {
				t.set(x, -1, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, 0, z, TestGrid.WATER_FLAGS);
			}
			// 低一层的水池：水面格 y=-1，水底 y=-3
			for (int x = 8; x <= 12; x++) {
				t.set(x, -3, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, -2, z, TestGrid.WATER_FLAGS);
				t.set(x, -1, z, TestGrid.WATER_FLAGS);
			}
			// 对岸：与低水池齐平（顶面 y=0），从低水面爬上去要向上 1 格
			for (int x = 13; x <= 15; x++) {
				t.set(x, -1, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
		}
		Pathfinder.Options opts = OPTS.withAllowPlace(false);
		BoxGoal goal = new BoxGoal(14, 0, 3, 14, 0, 3);
		assertEquals(Pathfinder.Status.FOUND, Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts).status(),
				"无遮挡时应能从上层水面落进低水池");

		// 低水池最靠近上层的一列 (8,·,z)：在水面高度 (8,2,z) 处有实心方块挡住进入（例如水面上方是岩檐）
		for (int z = 0; z < 8; z++) {
			t.set(8, 2, z, TestGrid.BEDROCK_FLAGS);
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, goal, opts);
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status(), "低水池入口在玩家身高处被挡住时不应规划落水");
	}

	@Test
	void submergedStartFloatsToSurfaceFirst() {
		TestGrid t = new TestGrid(0, -4, 0, 16, 10, 8);
		for (int z = 0; z < 8; z++) {
			for (int x = 0; x <= 4; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 5; x <= 10; x++) {
				t.set(x, -3, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				for (int y = -2; y <= 0; y++) {
					t.set(x, y, z, TestGrid.WATER_FLAGS);
				}
			}
		}

		// 起点在水下 2 格 (6,-2,3)：应先上浮到水面 (6,0,3)
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 6, -2, 3, 0, new BoxGoal(1, 1, 3, 1, 1, 3), OPTS);

		assertEquals(Pathfinder.Status.FOUND, result.status());
		assertEquals(MoveType.SWIM, result.actions().get(0).type());
		assertEquals(new BlockCoord(6, -1, 3), result.actions().get(0).to());
		assertEquals(new BlockCoord(6, 0, 3), result.actions().get(1).to(), "第二段应上浮到水面格");
		assertTrue(result.actions().stream().anyMatch(a -> a.type() == MoveType.SWIM_CLIMB && a.to().equals(new BlockCoord(4, 1, 3))),
				"应从水面爬上对岸: " + result.actions());
	}

	@Test
	void waterNextToLavaIsNotEntered() {
		TestGrid t = new TestGrid(0, -4, 0, 16, 10, 8);
		for (int z = 0; z < 8; z++) {
			for (int x = 0; x <= 4; x++) {
				t.set(x, 0, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
			}
			for (int x = 5; x <= 10; x++) {
				t.set(x, -2, z, TestGrid.STONE_FLAGS, TestGrid.STONE);
				t.set(x, -1, z, TestGrid.WATER_FLAGS);
				t.set(x, 0, z, TestGrid.WATER_FLAGS);
			}
		}
		for (int z = 0; z < 8; z++) {
			t.set(7, -2, z, TestGrid.LAVA_FLAGS); // 水底紧挨岩浆
		}
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 2, 1, 3, 0, new BoxGoal(13, 1, 3, 13, 1, 3),
				OPTS.withAllowPlace(false).withMaxNodes(40000));
		assertEquals(Pathfinder.Status.UNREACHABLE, result.status(), "紧挨岩浆的水面不能游过去");
	}

	@Test
	void radialGoalUsesAdmissibleHeuristic() {
		RadialGoal goal = new RadialGoal(10, 10, 20);
		assertTrue(!goal.isGoal(20, 64, 10), "距离 10 < 20 不是目标");
		assertTrue(!goal.isGoal(24, 5, 17), "距离约 15.9 < 20 不是目标");
		assertTrue(goal.isGoal(30, -10, 10), "距离 20 刚好是目标（高度不限）");
		assertTrue(goal.isGoal(25, 70, 25), "斜向距离约 21.2 ≥ 20 是目标");
		assertEquals(0f, goal.heuristic(30, 5, 10), 1e-4f);
		assertEquals(10f, goal.heuristic(20, 5, 10), 1e-4f);
		assertEquals(20f, goal.heuristic(10, 5, 10), 1e-4f);
		// 每走一格（含斜走）成本至少 4.3，启发值下降不超过 4.3√2 ≈ 6.08 ≤ 对角成本 6.1，保持可采纳
		RadialGoal tunnel = new RadialGoal(10, 10, 20, 60, 70);
		assertTrue(!tunnel.isGoal(30, 50, 10), "高度范围外不算目标");
		assertTrue(tunnel.isGoal(30, 65, 10), "高度范围内且够远算目标");
	}

	@Test
	void pathActionsCarryPlacementInfoOnlyForPlacementMoves() {
		TestGrid t = new TestGrid(0, 0, 0, 12, 12, 12);
		t.fillLayer(0, TestGrid.STONE_FLAGS, TestGrid.STONE);
		Pathfinder.Result result = Pathfinder.findPath(t.grid, 5, 1, 5, 2, new BoxGoal(5, 3, 5, 5, 3, 5), OPTS);
		assertEquals(Pathfinder.Status.FOUND, result.status());
		for (PathAction action : result.actions()) {
			if (action.type() == MoveType.PILLAR_UP) {
				assertNotNull(action.toPlace());
				assertNotNull(action.placeAgainst());
				assertTrue(action.needsPlacement());
			}
		}
	}

	/**
	 * 材料数只按 {@link Pathfinder#MAX_TRACKED_MATERIALS} 编码：带 64 块材料和带上限那么多块应得到完全一样的搜索
	 * （展开节点数相同、路线相同）。否则下界这种几乎全是可挖岩层的地形会因每个位置多出几十个“剩余材料”状态而卡死。
	 */
	@Test
	void materialsBeyondTrackedLimitDoNotEnlargeTheSearch() {
		TestGrid t = new TestGrid(0, 0, 0, 30, 10, 30);
		t.fill(TestGrid.STONE_FLAGS, TestGrid.STONE);
		for (int x = 0; x < 30; x++) {
			for (int z = 0; z < 30; z++) {
				t.set(x, 1, z, TestGrid.AIR_FLAGS);
				t.set(x, 2, z, TestGrid.AIR_FLAGS);
			}
		}
		// 一排 8 格宽的坑：搭桥要用 8 块，上限内最多只能搭 MAX_TRACKED_MATERIALS 块，两边应给出同样的结果
		for (int z = 0; z < 30; z++) {
			for (int x = 10; x <= 17; x++) {
				t.set(x, 0, z, TestGrid.AIR_FLAGS);
				t.set(x, 1, z, TestGrid.AIR_FLAGS);
				t.set(x, 2, z, TestGrid.AIR_FLAGS);
			}
		}
		BoxGoal goal = new BoxGoal(24, 1, 15, 24, 1, 15);
		Pathfinder.Result enough = Pathfinder.findPath(t.grid, 4, 1, 15, Pathfinder.MAX_TRACKED_MATERIALS, goal, OPTS);
		Pathfinder.Result plenty = Pathfinder.findPath(t.grid, 4, 1, 15, 64, goal, OPTS);
		assertEquals(enough.status(), plenty.status());
		assertEquals(enough.expandedNodes(), plenty.expandedNodes(), "超过上限的材料数不应再增加搜索状态");
		assertEquals(enough.actions(), plenty.actions());
		assertTrue(Pathfinder.MAX_TRACKED_MATERIALS <= 8, "材料状态上限应保持很小，避免状态空间膨胀");
	}

	/** 最优搜索的节点预算收紧（撞上限就交给加权回退），加权回退保留更大的预算以兜住难地形。 */
	@Test
	void defaultSearchBudgetIsTightAndWeightedRetryKeepsMoreRoom() {
		Pathfinder.Options defaults = Pathfinder.Options.defaults();
		assertTrue(defaults.maxNodes() <= 100_000, "默认节点上限应收紧: " + defaults.maxNodes());
		assertEquals(1.0f, defaults.heuristicWeight(), 1e-6f);
		assertTrue(defaults.weighted().maxNodes() > defaults.maxNodes());
		assertTrue(defaults.weighted().heuristicWeight() > 1.0f);
	}
}
