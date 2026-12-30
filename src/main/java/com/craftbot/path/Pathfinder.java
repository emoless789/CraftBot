package com.craftbot.path;

import java.util.ArrayList;
import java.util.List;

/**
 * 三维网格 A* 寻路。动作：平走（可斜走）、跳台阶、下落 ≤3 格、向下挖 1 格、垫脚上升、搭桥。
 * 成本单位是 tick（时间）：走路按 4.3 tick/格，挖方块按“最佳工具挖开所需 tick + 固定开销”。
 * 纯逻辑，不依赖游戏类；客户端通过 {@link Grid} 快照喂数据。
 *
 * <p><b>性能</b>：一次规划常常要展开几万到几十万个节点，所以内部全部是基本类型数组——
 * 节点表（打包的 key、g 值、父节点、动作编码）是几个并行数组，开放集是 (f, 节点号) 的二叉堆，
 * 去重用自己写的开放寻址 long→int 哈希表；一条边只有在真正改进某个节点时才写进节点表，
 * {@link PathAction}/{@link BlockCoord} 等对象只在找到路径后重建时创建。
 * 旧实现每条边都要建 BlockCoord + PathAction + 把 Long 装箱塞进三张 HashMap，实测 40 万节点要 2 秒；
 * 现在同样的搜索结果约 0.2 秒。
 */
public final class Pathfinder {
	/**
	 * 参与状态编码的放置材料上限：A* 节点键里带“剩余材料数”，每多一种材料就多一层状态。
	 * 32 会让下界这种几乎全是可挖岩层、放置动作随处可用的地形状态空间爆炸（同一位置 ×33 个状态，
	 * 一次规划展开 8 万～15 万节点、卡住数秒）。实际路线里垫脚/搭桥用不到几块，取 6 足够。
	 */
	public static final int MAX_TRACKED_MATERIALS = 6;
	/** 游泳每格成本（tick）：比走路慢，比挖石头便宜。 */
	public static final float SWIM_COST = 9.0f;
	public static final float SWIM_DIAGONAL_COST = 13.0f;
	public static final float SWIM_UP_COST = 2.0f;

	private static final int[][] DIRECTIONS = {
			{1, 0}, {-1, 0}, {0, 1}, {0, -1},
			{1, 1}, {1, -1}, {-1, 1}, {-1, -1}
	};
	private static final int[][] NEIGHBORS_6 = {
			{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}
	};

	public record Options(float walkCost, float diagonalCost, float stepUpExtra, float dropPenaltyPerBlock,
			float digOverhead, float placeCost, int maxFall, boolean allowPillar, boolean allowBridge,
			float maxDigTicks, int maxNodes, float heuristicWeight, float downCost) {
		/**
		 * 默认：最优优先（权重 1），向下代价下界取下落惩罚 0.5 tick/格（下落 1 格至少要多付这么多）。
		 * 节点上限 80k：正常地形几百到几千节点就够；撞上限说明地形让搜索摊开了（下界大片可挖岩层、
		 * 地表到地下深处的矿），这时交给 {@link #weighted()} 重试——它只要几十到几千节点。
		 */
		public static Options defaults() {
			return new Options(4.3f, 6.1f, 1.5f, 0.5f, 2.0f, 6.0f, 3, true, true, 250.0f, 80_000, 1.0f, 0.5f);
		}

		/**
		 * 加权回退：启发式权重 2、向下按接近挖石的代价估算。
		 * 最优搜索撞到节点上限（例如从地表找地下深处的矿、下界大片可挖岩层）时改用它重试，偏“贪心”但展开节点少得多。
		 * 节点上限 40 万；仍然撞上限时再交给 {@link #greedy()}。
		 */
		public Options weighted() {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allowPillar, allowBridge, maxDigTicks, 400_000, 2.0f, 8.0f);
		}

		/**
		 * 最后一档：权重 4、向下 12 tick/格，几乎直奔目标。实测 30 个深板岩洞穴样例，
		 * {@link #weighted()} 找到 24 个，这一档 30 个全能找到；但同样样例上它给出的路平均要多花约三成时间，
		 * 所以只在加权搜索撞到节点上限后才用。
		 */
		public Options greedy() {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allowPillar, allowBridge, maxDigTicks, 400_000, 4.0f, 12.0f);
		}

		/** 同时开关垫脚和搭桥。 */
		public Options withAllowPlace(boolean allow) {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allow, allow, maxDigTicks, maxNodes, heuristicWeight, downCost);
		}

		public Options withAllowPillar(boolean allow) {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allow, allowBridge, maxDigTicks, maxNodes, heuristicWeight, downCost);
		}

		public Options withAllowBridge(boolean allow) {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allowPillar, allow, maxDigTicks, maxNodes, heuristicWeight, downCost);
		}

		public Options withMaxNodes(int nodes) {
			return new Options(walkCost, diagonalCost, stepUpExtra, dropPenaltyPerBlock, digOverhead, placeCost,
					maxFall, allowPillar, allowBridge, maxDigTicks, nodes, heuristicWeight, downCost);
		}

	}

	public enum Status {
		/** 找到路径。 */
		FOUND,
		/** 搜索空间耗尽，目标不可达。 */
		UNREACHABLE,
		/** 超过节点上限，放弃搜索。 */
		LIMIT_REACHED
	}

	public record Result(Status status, int expandedNodes, float cost, List<PathAction> actions) {
		public boolean found() {
			return status == Status.FOUND;
		}
	}

	private Pathfinder() {
	}

	public static Result findPath(Grid grid, int startX, int startY, int startZ, int availableMaterials, Goal goal,
			Options options) {
		if (!grid.contains(startX, startY, startZ)) {
			return new Result(Status.UNREACHABLE, 0, Float.NaN, List.of());
		}
		int mats = options.allowPillar() || options.allowBridge()
				? Math.max(0, Math.min(availableMaterials, MAX_TRACKED_MATERIALS)) : 0;
		return new Search(grid, goal, options).run(startX, startY, startZ, mats);
	}

	public static Result findPath(Grid grid, int startX, int startY, int startZ, int availableMaterials, Goal goal) {
		return findPath(grid, startX, startY, startZ, availableMaterials, goal, Options.defaults());
	}

	/** 打包后的方块坐标编码：0 表示“没有这个方块”，其余是相对网格原点的 24 位坐标 +1。 */
	private static final int NO_BLOCK = 0;

	private static final class Search {
		private final Grid grid;
		private final Goal goal;
		private final Options options;
		/** 节点 key 的哈希表（开放寻址）：存节点号 +1，0 表示空槽。装到一半就翻倍重建。 */
		private int[] table;
		private int tableMask;

		// 节点表：并行的基本类型数组，下标即节点号
		private long[] keys = new long[1 << 10];
		private float[] gScore = new float[1 << 10];
		private int[] parent = new int[1 << 10];
		private MoveType[] move = new MoveType[1 << 10];
		private int[] dig1 = new int[1 << 10];
		private int[] dig2 = new int[1 << 10];
		private int[] dig3 = new int[1 << 10];
		private int[] place = new int[1 << 10];
		private int[] attach = new int[1 << 10];
		private boolean[] closed = new boolean[1 << 10];
		private int nodeCount;

		// 开放集：(f, 节点号) 的二叉最小堆
		private float[] heapF = new float[1 << 10];
		private int[] heapNode = new int[1 << 10];
		private int heapSize;

		private int expanded;

		Search(Grid grid, Goal goal, Options options) {
			this.grid = grid;
			this.goal = goal;
			this.options = options;
			int capacity = 1 << 12;
			while (capacity < Math.min(options.maxNodes(), 1 << 22)) {
				capacity <<= 1;
			}
			this.table = new int[capacity];
			this.tableMask = capacity - 1;
		}

		Result run(int startX, int startY, int startZ, int mats) {
			int start = newNode(pack(startX, startY, startZ, mats));
			gScore[start] = 0f;
			push(estimate(startX, startY, startZ), start);

			while (heapSize > 0) {
				int idx = pop();
				if (closed[idx]) {
					continue;
				}
				closed[idx] = true;
				long key = keys[idx];
				int x = unpackX(key);
				int y = unpackY(key);
				int z = unpackZ(key);
				float g = gScore[idx];
				if (goal.isGoal(grid, x, y, z) && !isSubmergedWater(x, y, z)) {
					return new Result(Status.FOUND, expanded, g, reconstruct(idx));
				}
				if (expanded >= options.maxNodes()) {
					return new Result(Status.LIMIT_REACHED, expanded, Float.NaN, List.of());
				}
				if ((expanded & 0x3FF) == 0 && Thread.currentThread().isInterrupted()) {
					return new Result(Status.LIMIT_REACHED, expanded, Float.NaN, List.of());
				}
				expanded++;
				expand(x, y, z, unpackMats(key), idx, g);
			}
			return new Result(Status.UNREACHABLE, expanded, Float.NaN, List.of());
		}

		// ------------------------------------------------------------ 结果重建

		private List<PathAction> reconstruct(int goalIndex) {
			ArrayList<PathAction> actions = new ArrayList<>();
			int idx = goalIndex;
			while (parent[idx] >= 0) {
				actions.add(actionOf(idx));
				idx = parent[idx];
			}
			java.util.Collections.reverse(actions);
			return List.copyOf(actions);
		}

		private PathAction actionOf(int idx) {
			long fromKey = keys[parent[idx]];
			long toKey = keys[idx];
			BlockCoord from = new BlockCoord(unpackX(fromKey), unpackY(fromKey), unpackZ(fromKey));
			BlockCoord to = new BlockCoord(unpackX(toKey), unpackY(toKey), unpackZ(toKey));
			List<BlockCoord> digs;
			int d1 = dig1[idx];
			int d2 = dig2[idx];
			int d3 = dig3[idx];
			if (d1 == NO_BLOCK && d2 == NO_BLOCK && d3 == NO_BLOCK) {
				digs = List.of();
			} else {
				ArrayList<BlockCoord> list = new ArrayList<>(3);
				if (d1 != NO_BLOCK) {
					list.add(unpackBlock(d1));
				}
				if (d2 != NO_BLOCK) {
					list.add(unpackBlock(d2));
				}
				if (d3 != NO_BLOCK) {
					list.add(unpackBlock(d3));
				}
				digs = list;
			}
			return new PathAction(move[idx], from, to, digs,
					place[idx] == NO_BLOCK ? null : unpackBlock(place[idx]),
					attach[idx] == NO_BLOCK ? null : unpackBlock(attach[idx]));
		}

		// ------------------------------------------------------------ 扩展

		private void expand(int x, int y, int z, int mats, int fromIdx, float g) {
			final Options o = options;
			final Grid gr = grid;

			if (CellFlags.isWater(gr.flags(x, y, z))) {
				expandFromWater(x, y, z, mats, fromIdx, g);
				return;
			}

			for (int di = 0; di < 8; di++) {
				int dx = DIRECTIONS[di][0];
				int dz = DIRECTIONS[di][1];
				boolean diagonal = di >= 4;
				int x2 = x + dx;
				int z2 = z + dz;
				float base = diagonal ? o.diagonalCost() : o.walkCost();

				// A. 平走（同一层，可能需要挖开落脚/头部方块）
				float feet = openCost(x2, y, z2);
				if (feet >= 0f) {
					float head = openCost(x2, y + 1, z2);
					boolean cornersOk = !diagonal || (cornerOk(x + dx, y, z) && cornerOk(x, y, z + dz));
					if (head >= 0f && cornersOk) {
						int feetDig = feet > 0f ? packBlock(x2, y, z2) : NO_BLOCK;
						int headDig = head > 0f ? packBlock(x2, y + 1, z2) : NO_BLOCK;
						int floorFlags = gr.flags(x2, y - 1, z2);
						if (CellFlags.isSafeFloor(floorFlags)) {
							if (safeStanding(x2, y, z2, false)) {
								offer(x2, y, z2, mats, g + base + feet + head, MoveType.WALK,
										feetDig, headDig, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
							}
						} else if ((floorFlags & CellFlags.PASSABLE) != 0) {
							// 前方脚下是空气：往下掉到第一个支撑面（最多 maxFall 格，穿过空气不挖）；中途遇到水面就跳进水里
							for (int d = 1; d <= o.maxFall(); d++) {
								int yL = y - d;
								if (!isPassable(x2, yL, z2)) {
									if (CellFlags.isWater(gr.flags(x2, yL, z2)) && isOpenWater(x2, yL, z2)
											&& openColumn(x2, z2, yL + 1, y + 1) && safeStanding(x2, yL, z2, true)) {
										float cost = base + d * o.dropPenaltyPerBlock() + feet + head;
										offer(x2, yL, z2, mats, g + cost, MoveType.SWIM,
												feetDig, headDig, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
									}
									break;
								}
								if (grid.contains(x2, yL - 1, z2) && CellFlags.isSafeFloor(gr.flags(x2, yL - 1, z2))) {
									if (isPassable(x2, yL + 1, z2) && safeStanding(x2, yL, z2, false)) {
										float cost = base + d * o.dropPenaltyPerBlock() + feet + head;
										offer(x2, yL, z2, mats, g + cost, MoveType.DROP,
												feetDig, headDig, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
									}
									break;
								}
							}
						} else if (CellFlags.isWater(floorFlags)) {
							// 从岸边走进下方的水面（脚前一格是空气，脚下那格是水面）
							if (isOpenWater(x2, y - 1, z2) && safeStanding(x2, y - 1, z2, true)) {
								float cost = base + o.dropPenaltyPerBlock() + feet + head;
								offer(x2, y - 1, z2, mats, g + cost, MoveType.SWIM,
										feetDig, headDig, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
							}
						}
					}
				}

				// B. 跳上一格台阶（仅四方向）
				if (!diagonal && CellFlags.isSafeFloor(gr.flags(x2, y, z2))) {
					float f2 = openCost(x2, y + 1, z2);
					if (f2 >= 0f) {
						float h2 = openCost(x2, y + 2, z2);
						if (h2 >= 0f) {
							float clearance = openCost(x, y + 2, z);
							if (clearance >= 0f && safeStanding(x2, y + 1, z2, false)) {
								// 挖掘顺序 = 从眼睛看得见的先挖：头顶的 clearance（就在自己头顶正上方，直接看得见）→
								// h2（clearance 挖开后才能透过它看到）→ f2（一直在头侧，直接看得见）
								offer(x2, y + 1, z2, mats, g + o.walkCost() + o.stepUpExtra() + f2 + h2 + clearance,
										MoveType.STEP_UP,
										clearance > 0f ? packBlock(x, y + 2, z) : NO_BLOCK,
										h2 > 0f ? packBlock(x2, y + 2, z2) : NO_BLOCK,
										f2 > 0f ? packBlock(x2, y + 1, z2) : NO_BLOCK,
										NO_BLOCK, NO_BLOCK, fromIdx);
							}
						}
					}
				}

				// E. 搭桥（仅四方向，需要放置材料）：前方脚下是空气或岩浆时在下方放方块（搭过坑 / 盖过岩浆）
				if (!diagonal && o.allowBridge() && mats > 0) {
					float bFeet = openCost(x2, y, z2);
					if (bFeet >= 0f) {
						float bHead = openCost(x2, y + 1, z2);
						int floorFlags = gr.flags(x2, y - 1, z2);
						boolean bridgeable = (floorFlags & CellFlags.PASSABLE) != 0 || CellFlags.isLava(floorFlags);
						if (bHead >= 0f && bridgeable) {
							int attachCode = findAttach(x2, y - 1, z2, x, y - 1, z);
							if (attachCode != NO_BLOCK && safeStanding(x2, y, z2, true)) {
								float cost = o.walkCost() + o.placeCost() + bFeet + bHead;
								offer(x2, y, z2, mats - 1, g + cost, MoveType.BRIDGE,
										bFeet > 0f ? packBlock(x2, y, z2) : NO_BLOCK,
										bHead > 0f ? packBlock(x2, y + 1, z2) : NO_BLOCK,
										NO_BLOCK, packBlock(x2, y - 1, z2), attachCode, fromIdx);
							}
						}
					}
					// F. 盖住岩浆块（仅四方向，需要放置材料）：在岩浆块上方放一个方块再跳上去踩着，不直接踩岩浆块
					int hazardFlags = gr.flags(x2, y - 1, z2);
					if (CellFlags.isCoverableHazard(hazardFlags) && (gr.flags(x2, y, z2) & CellFlags.OPEN) != 0) {
						float upFeet = openCost(x2, y + 1, z2);
						float upHead = openCost(x2, y + 2, z2);
						if (upFeet >= 0f && upHead >= 0f) {
							float clearance = openCost(x, y + 2, z);
							if (clearance >= 0f && safeStanding(x2, y + 1, z2, true)) {
								// 挖掘顺序同上：先挖头顶的 clearance，再挖上面的 upHead，最后是侧面的 upFeet
								offer(x2, y + 1, z2, mats - 1,
										g + o.walkCost() + o.stepUpExtra() + o.placeCost() + upFeet + upHead + clearance,
										MoveType.BRIDGE,
										clearance > 0f ? packBlock(x, y + 2, z) : NO_BLOCK,
										upHead > 0f ? packBlock(x2, y + 2, z2) : NO_BLOCK,
										upFeet > 0f ? packBlock(x2, y + 1, z2) : NO_BLOCK,
										packBlock(x2, y, z2), packBlock(x2, y - 1, z2), fromIdx);
							}
						}
					}
				}
			}

			// C. 挖开脚下一格并落下 1 格
			if (grid.contains(x, y - 2, z) && digAllowed(x, y - 1, z) && CellFlags.isSafeFloor(gr.flags(x, y - 2, z))
					&& safeStanding(x, y - 1, z, false)) {
				float cost = digCost(x, y - 1, z) + 1.0f;
				offer(x, y - 1, z, mats, g + cost, MoveType.DIG_DOWN,
						packBlock(x, y - 1, z), NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
			}

			// D. 垫脚上升：跳起在脚下放一个方块
			// 注意：静态快照里，之前放下的方块仍显示为“空气”。按本图的不变量，只有经由放置动作
			// 到达的节点，其脚下才可能是 PASSABLE —— 那正是一块已经放下的方块，可当作附着面。
			if (o.allowPillar() && mats > 0 && isPassable(x, y, z)) {
				int below = gr.flags(x, y - 1, z);
				boolean belowRealAttach = (below & CellFlags.ATTACH) != 0 && CellFlags.isSafeFloor(below);
				// 脚下是空气/低矮方块（之前垫脚/搭桥放下的方块）或岩浆（搭桥时放进岩浆的方块）都算已放下的方块
				boolean belowPlaced = (below & CellFlags.PASSABLE) != 0 || CellFlags.isLava(below);
				if (belowRealAttach || belowPlaced) {
					float above1 = openCost(x, y + 1, z);
					if (above1 >= 0f) {
						float above2 = openCost(x, y + 2, z);
						if (above2 >= 0f && safeStanding(x, y + 1, z, true)) {
							float cost = o.placeCost() + above1 + above2;
							offer(x, y + 1, z, mats - 1, g + cost, MoveType.PILLAR_UP,
									above1 > 0f ? packBlock(x, y + 1, z) : NO_BLOCK,
									above2 > 0f ? packBlock(x, y + 2, z) : NO_BLOCK,
									NO_BLOCK, packBlock(x, y, z), packBlock(x, y - 1, z), fromIdx);
						}
					}
				}
			}
		}

		/**
		 * 水中节点的扩展：只在水面（上方是空气的水格）横向游动/顺流下落/上岸；水下节点（起点可能在水下）只能上浮。
		 * “水面格”指水柱最上面那格水，玩家持续按跳会浮在这一格的水面上。
		 */
		private void expandFromWater(int x, int y, int z, int mats, int fromIdx, float g) {
			final Options o = options;
			final Grid gr = grid;

			// 上浮一格：目标是水即可（水面上的那格水上方是空气，同样满足）
			if (CellFlags.isWater(gr.flags(x, y + 1, z)) && safeStanding(x, y + 1, z, true)) {
				offer(x, y + 1, z, mats, g + SWIM_UP_COST, MoveType.SWIM,
						NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
			}
			if (!isOpenWater(x, y, z)) {
				return; // 水下节点只能上浮，不能横向游（防止规划出潜泳路线）
			}

			for (int di = 0; di < 8; di++) {
				int dx = DIRECTIONS[di][0];
				int dz = DIRECTIONS[di][1];
				boolean diagonal = di >= 4;
				int x2 = x + dx;
				int z2 = z + dz;
				float base = diagonal ? SWIM_DIAGONAL_COST : SWIM_COST;
				// 斜向游泳时身体擦过两个角柱：从当前水面格起往上三格都必须能容身（水或完全无碰撞）
				boolean cornersOk = !diagonal || (swimCornerOk(x + dx, z, y) && swimCornerOk(x, z + dz, y));
				if (!cornersOk) {
					continue;
				}

				// F1. 水平游到相邻的水面格
				if (isOpenWater(x2, y, z2) && safeStanding(x2, y, z2, true)) {
					offer(x2, y, z2, mats, g + base, MoveType.SWIM,
							NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
				}

				// F2. 顺流/瀑布：游到更低的相邻水面（穿过空气/水，最多下落 maxFall 格）。
				// 玩家是在当前水面高度（脚在 y..y+1，身体到 y+2）横向进入目标列的，所以目标列从 yL+1 一直到 y+2 都必须无碰撞
				for (int d = 1; d <= o.maxFall(); d++) {
					int yL = y - d;
					int fL = gr.flags(x2, yL, z2);
					if (CellFlags.isWater(fL)) {
						if (isOpenWater(x2, yL, z2) && openColumn(x2, z2, yL + 1, y + 2)
								&& safeStanding(x2, yL, z2, true)) {
							float cost = base + d * o.dropPenaltyPerBlock();
							offer(x2, yL, z2, mats, g + cost, MoveType.SWIM,
									NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
						}
						break;
					}
					if ((fL & CellFlags.OPEN) == 0) {
						break; // 撞到固体（或贴在水面上的低矮方块）
					}
				}

				if (diagonal) {
					continue;
				}

				// F3. 游上岸（与水面同层的低一格的岸）：玩家从水面高度横着进入岸格，脚下 y..y+1、身体到 y+2 都要无碰撞
				if (isClear(x2, y, z2) && isClear(x2, y + 1, z2) && isClear(x2, y + 2, z2)
						&& CellFlags.isSafeFloor(gr.flags(x2, y - 1, z2)) && safeStanding(x2, y, z2, false)) {
					offer(x2, y, z2, mats, g + base, MoveType.SWIM,
							NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
				}

				// F4. 从水里爬上岸：岸边地板与水面齐平，脚要向上 1 格
				if (isClear(x2, y + 1, z2) && isClear(x2, y + 2, z2)
						&& CellFlags.isSafeFloor(gr.flags(x2, y, z2)) && safeStanding(x2, y + 1, z2, false)) {
					offer(x2, y + 1, z2, mats, g + base + o.stepUpExtra(), MoveType.SWIM_CLIMB,
							NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, NO_BLOCK, fromIdx);
				}
			}
		}

		/**
		 * 开阔水面格：本身是水，且上方两格（水面上的空气格和头顶格）都完全无碰撞。
		 * 漂浮在水面的玩家保持站立姿态（高 1.8），脚在水面格靠上的位置，身体占水面格和上方两格；
		 * 上方贴着雪层/睡莲/地毯/下半砖这类低矮方块，或者第二格是实心方块（例如水上只有一格高的矮洞），
		 * 玩家都进不去，不能当成可游的水面。
		 */
		private boolean isOpenWater(int x, int y, int z) {
			return CellFlags.isWater(grid.flags(x, y, z)) && isClear(x, y + 1, z) && isClear(x, y + 2, z);
		}

		/** 水下的水格（不是开阔水面）：不能作为落脚/终点，只能经过它上浮。 */
		private boolean isSubmergedWater(int x, int y, int z) {
			return CellFlags.isWater(grid.flags(x, y, z)) && !isOpenWater(x, y, z);
		}

		/** 完全无碰撞的格子（空气、草等）：只有 PASSABLE 没有 OPEN 的低矮方块不算。 */
		private boolean isClear(int x, int y, int z) {
			return (grid.flags(x, y, z) & CellFlags.OPEN) != 0;
		}

		/** 同一列里 yLow..yHigh（含两端）都必须完全无碰撞。 */
		private boolean openColumn(int x, int z, int yLow, int yHigh) {
			for (int yy = yLow; yy <= yHigh; yy++) {
				if (!isClear(x, yy, z)) {
					return false;
				}
			}
			return true;
		}

		/** 斜向游泳擦过的角柱：水面格 y 往上三格都必须是水或完全无碰撞。 */
		private boolean swimCornerOk(int x, int z, int y) {
			for (int yy = y; yy <= y + 2; yy++) {
				int flags = grid.flags(x, yy, z);
				if ((flags & CellFlags.OPEN) == 0 && !CellFlags.isWater(flags)) {
					return false;
				}
			}
			return true;
		}

		/**
		 * 记录一次转移：比已知的 g 更好（或第一次到达）才写进节点表并压入开放集。
		 * 只是“试试看”的边（大多数边都会被更好的路径覆盖）不产生任何对象。
		 */
		private void offer(int x, int y, int z, int mats, float g, MoveType type,
				int d1, int d2, int d3, int placeBlock, int attachBlock, int fromIdx) {
			if (!grid.contains(x, y, z)) {
				return;
			}
			long key = pack(x, y, z, mats);
			int idx = find(key);
			if (idx >= 0) {
				if (closed[idx] || gScore[idx] <= g) {
					return;
				}
			} else {
				idx = newNode(key);
			}
			gScore[idx] = g;
			parent[idx] = fromIdx;
			move[idx] = type;
			dig1[idx] = d1;
			dig2[idx] = d2;
			dig3[idx] = d3;
			place[idx] = placeBlock;
			attach[idx] = attachBlock;
			push(g + estimate(x, y, z), idx);
		}

		private float estimate(int x, int y, int z) {
			return options.heuristicWeight() * (options.walkCost() * goal.heuristic(x, y, z)
					+ options.downCost() * goal.heuristicDown(x, y, z));
		}

		private float openCost(int x, int y, int z) {
			int flags = grid.flags(x, y, z);
			if ((flags & CellFlags.PASSABLE) != 0) {
				return 0f;
			}
			if (digAllowed(x, y, z)) {
				return digCost(x, y, z);
			}
			return -1f;
		}

		private float digCost(int x, int y, int z) {
			return grid.breakTicks(x, y, z) + options.digOverhead();
		}

		private boolean isPassable(int x, int y, int z) {
			return (grid.flags(x, y, z) & CellFlags.PASSABLE) != 0;
		}

		private boolean digAllowed(int x, int y, int z) {
			int flags = grid.flags(x, y, z);
			if ((flags & CellFlags.BREAKABLE) == 0 || (flags & CellFlags.HAZARD) != 0) {
				return false;
			}
			float ticks = grid.breakTicks(x, y, z);
			if (!(ticks >= 0f) || ticks > options.maxDigTicks()) {
				return false;
			}
			// 不挖紧挨流体的方块（防止水/岩浆灌进来）
			for (int[] n : NEIGHBORS_6) {
				if ((grid.flags(x + n[0], y + n[1], z + n[2]) & CellFlags.FLUID) != 0) {
					return false;
				}
			}
			// 头顶上方有重力方块（且中间没有别的实心方块挡着）不挖
			for (int yy = y + 1; yy <= grid.maxY(); yy++) {
				int above = grid.flags(x, yy, z);
				if ((above & CellFlags.GRAVITY) != 0) {
					return false;
				}
				if ((above & (CellFlags.SUPPORT | CellFlags.BREAKABLE)) != 0) {
					break;
				}
			}
			return true;
		}

		private boolean lavaAdjacent(int x, int y, int z) {
			for (int[] n : NEIGHBORS_6) {
				if ((grid.flags(x + n[0], y + n[1], z + n[2]) & CellFlags.LAVA) != 0) {
					return true;
				}
			}
			return false;
		}

		/** 与格子六邻域相邻的岩浆，忽略正下方那一格（垫脚/搭桥后脚下那格会被放下的方块盖住）。 */
		private boolean lavaAdjacentIgnoringBelow(int x, int y, int z) {
			for (int[] n : NEIGHBORS_6) {
				if (n[1] == -1) {
					continue;
				}
				if ((grid.flags(x + n[0], y + n[1], z + n[2]) & CellFlags.LAVA) != 0) {
					return true;
				}
			}
			return false;
		}

		/**
		 * 能否安全站在 (x,y,z)。
		 * <ul>
		 *   <li>实心安全地板：脚、头所在格旁边（六邻域）不能有岩浆；被地板方块隔开的岩浆（地板同一层旁边的岩浆湖、地板正下方的岩浆）是安全的。</li>
		 *   <li>水面格：岩浆不能贴在水柱的任何一侧或正下方（保持原规则）。</li>
		 *   <li>放置类动作（搭桥/垫脚/盖岩浆块，floorWillBePlaced=true 且脚下格不是水）：放置后脚下就是实心方块，
		 *       只要求身体两侧不贴岩浆（脚下那格本身是岩浆也没关系——会被放下的方块盖住）。</li>
		 * </ul>
		 */
		private boolean safeStanding(int x, int y, int z, boolean floorWillBePlaced) {
			int floorFlags = grid.flags(x, y - 1, z);
			if (floorWillBePlaced) {
				if (CellFlags.isWater(floorFlags)) {
					return !lavaAdjacent(x, y, z) && !lavaAdjacent(x, y + 1, z) && !lavaAdjacent(x, y - 1, z);
				}
				return !lavaAdjacentIgnoringBelow(x, y, z) && !lavaAdjacent(x, y + 1, z);
			}
			if (!CellFlags.isSafeFloor(floorFlags)) {
				return false;
			}
			return !lavaAdjacent(x, y, z) && !lavaAdjacent(x, y + 1, z);
		}

		/**
		 * 斜走时身体会擦过的角柱：脚/头能容身，且角柱脚下不是岩浆/危险方块。
		 * 斜穿的路线会把玩家中心带进角柱，角柱脚下是岩浆块就会踩上去受伤，是岩浆就会掉进去，所以一律不走。
		 */
		private boolean cornerOk(int x, int y, int z) {
			if (!isPassable(x, y, z) || !isPassable(x, y + 1, z)) {
				return false;
			}
			return (grid.flags(x, y - 1, z) & (CellFlags.LAVA | CellFlags.HAZARD)) == 0;
		}

		/** 放方块时的附着面：优先附着在身后的地板方块上；找不到返回 {@link #NO_BLOCK}。 */
		private int findAttach(int placeX, int placeY, int placeZ, int preferredX, int preferredY, int preferredZ) {
			int preferredFlags = grid.flags(preferredX, preferredY, preferredZ);
			// 身后那格是 PASSABLE（之前搭桥放下的方块）或 LAVA（搭桥时放进岩浆里的方块），
			// 都说明它是自己刚放下的方块，可以继续往上贴
			if ((preferredFlags & CellFlags.ATTACH) != 0 || (preferredFlags & CellFlags.PASSABLE) != 0
					|| CellFlags.isLava(preferredFlags)) {
				return packBlock(preferredX, preferredY, preferredZ);
			}
			for (int[] n : NEIGHBORS_6) {
				int nx = placeX + n[0];
				int ny = placeY + n[1];
				int nz = placeZ + n[2];
				if ((grid.flags(nx, ny, nz) & CellFlags.ATTACH) != 0) {
					return packBlock(nx, ny, nz);
				}
			}
			return NO_BLOCK;
		}

		// ------------------------------------------------------------ 节点表 / 哈希 / 堆

		private int newNode(long key) {
			if (nodeCount == keys.length) {
				growNodes();
			}
			int idx = nodeCount++;
			keys[idx] = key;
			gScore[idx] = Float.POSITIVE_INFINITY;
			parent[idx] = -1;
			move[idx] = null;
			dig1[idx] = NO_BLOCK;
			dig2[idx] = NO_BLOCK;
			dig3[idx] = NO_BLOCK;
			place[idx] = NO_BLOCK;
			attach[idx] = NO_BLOCK;
			closed[idx] = false;
			tablePut(key, idx);
			return idx;
		}

		private void growNodes() {
			int size = keys.length << 1;
			keys = java.util.Arrays.copyOf(keys, size);
			gScore = java.util.Arrays.copyOf(gScore, size);
			parent = java.util.Arrays.copyOf(parent, size);
			move = java.util.Arrays.copyOf(move, size);
			dig1 = java.util.Arrays.copyOf(dig1, size);
			dig2 = java.util.Arrays.copyOf(dig2, size);
			dig3 = java.util.Arrays.copyOf(dig3, size);
			place = java.util.Arrays.copyOf(place, size);
			attach = java.util.Arrays.copyOf(attach, size);
			closed = java.util.Arrays.copyOf(closed, size);
		}

		private int hash(long key) {
			key ^= key >>> 33;
			key *= 0xff51afd7ed558ccdL;
			key ^= key >>> 33;
			return (int) key & tableMask;
		}

		private int find(long key) {
			int i = hash(key);
			while (true) {
				int e = table[i];
				if (e == 0) {
					return -1;
				}
				if (keys[e - 1] == key) {
					return e - 1;
				}
				i = (i + 1) & tableMask;
			}
		}

		private void tablePut(long key, int node) {
			if ((nodeCount << 1) >= table.length) {
				rehash();
			}
			int i = hash(key);
			while (table[i] != 0) {
				i = (i + 1) & tableMask;
			}
			table[i] = node + 1;
		}

		/**
		 * 节点数翻倍后重建哈希表。撞上限被砍掉的搜索里，“建了但没展开”的节点可以远多于节点上限
		 * （每个展开的节点都能建出十几个新节点），所以表必须能自己长大，不能按 maxNodes 一次定死。
		 */
		private void rehash() {
			int capacity = table.length << 1;
			int[] old = table;
			table = new int[capacity];
			tableMask = capacity - 1;
			for (int e : old) {
				if (e != 0) {
					int i = hash(keys[e - 1]);
					while (table[i] != 0) {
						i = (i + 1) & tableMask;
					}
					table[i] = e;
				}
			}
		}

		private void push(float f, int node) {
			if (heapSize == heapF.length) {
				int size = heapF.length << 1;
				heapF = java.util.Arrays.copyOf(heapF, size);
				heapNode = java.util.Arrays.copyOf(heapNode, size);
			}
			int i = heapSize++;
			while (i > 0) {
				int p = (i - 1) >>> 1;
				if (heapF[p] <= f) {
					break;
				}
				heapF[i] = heapF[p];
				heapNode[i] = heapNode[p];
				i = p;
			}
			heapF[i] = f;
			heapNode[i] = node;
		}

		private int pop() {
			int top = heapNode[0];
			int last = --heapSize;
			if (last > 0) {
				float f = heapF[last];
				int node = heapNode[last];
				int i = 0;
				while (true) {
					int c = (i << 1) + 1;
					if (c >= last) {
						break;
					}
					int right = c + 1;
					if (right < last && heapF[right] < heapF[c]) {
						c = right;
					}
					if (heapF[c] >= f) {
						break;
					}
					heapF[i] = heapF[c];
					heapNode[i] = heapNode[c];
					i = c;
				}
				heapF[i] = f;
				heapNode[i] = node;
			}
			return top;
		}

		// ------------------------------------------------------------ key 打包

		private long pack(int x, int y, int z, int mats) {
			long lx = x - grid.minX();
			long ly = y - grid.minY();
			long lz = z - grid.minZ();
			return lx | (lz << 8) | (ly << 16) | ((long) mats << 24);
		}

		private int unpackX(long key) {
			return (int) (key & 0xFF) + grid.minX();
		}

		private int unpackZ(long key) {
			return (int) ((key >> 8) & 0xFF) + grid.minZ();
		}

		private int unpackY(long key) {
			return (int) ((key >> 16) & 0xFF) + grid.minY();
		}

		private int unpackMats(long key) {
			return (int) ((key >> 24) & 0x3F);
		}

		/** 方块坐标 → 编码（0 保留给“没有”）。 */
		private int packBlock(int x, int y, int z) {
			int code = (x - grid.minX()) | ((z - grid.minZ()) << 8) | ((y - grid.minY()) << 16);
			return code + 1;
		}

		private BlockCoord unpackBlock(int code) {
			int c = code - 1;
			return new BlockCoord((c & 0xFF) + grid.minX(), ((c >>> 16) & 0xFF) + grid.minY(),
					((c >>> 8) & 0xFF) + grid.minZ());
		}
	}
}
