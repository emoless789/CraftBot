package com.craftbot.client.world;

import java.util.HashMap;
import java.util.Map;

import com.craftbot.client.bot.ToolPolicy;
import com.craftbot.client.bot.ToolSupport;
import com.craftbot.path.CellFlags;
import com.craftbot.path.Grid;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * 在客户端主线程把玩家周围的世界拍成寻路用的 {@link Grid} 快照，并给每个格子分类：
 * 通行性、支撑、流体、危险、重力方块、可挖性与挖掘 tick。
 * 未加载的区块保持 {@link CellFlags#OPAQUE}（不可进入）。
 */
public final class WorldSnapshot {
	/** 默认寻路网格的水平最大半径。 */
	public static final int MAX_RADIUS_XZ = 64;
	/** 网格高度上限（单边不得超过 256）。 */
	public static final int MAX_SPAN_Y = 240;

	private WorldSnapshot() {
	}

	/**
	 * @param centerX            网格水平中心
	 * @param centerZ            网格水平中心
	 * @param radiusXZ           水平半径（格）
	 * @param playerFeetY        玩家脚所在 Y
	 * @param targetY            关心的目标高度（网格会覆盖玩家与目标之间的高度）
	 * @param policy             工具策略：耐久停止线与是否计入背包备用工具（低于耐久线的工具不计入挖掘速度）
	 */
	public static Grid capture(ClientLevel level, LocalPlayer player, int centerX, int centerZ, int radiusXZ,
			int playerFeetY, int targetY, ToolPolicy policy) {
		int radius = Math.max(4, Math.min(MAX_RADIUS_XZ, radiusXZ));
		int minX = centerX - radius;
		int minZ = centerZ - radius;
		int sizeXZ = radius * 2 + 1;

		int minY = Math.max(level.getMinY(), Math.min(playerFeetY, targetY) - 20);
		int maxY = Math.min(level.getMaxY(), Math.max(playerFeetY, targetY) + 24);
		if (maxY - minY + 1 > MAX_SPAN_Y) {
			int mid = (Math.min(playerFeetY, targetY) + Math.max(playerFeetY, targetY)) / 2;
			minY = mid - MAX_SPAN_Y / 2;
			maxY = minY + MAX_SPAN_Y - 1;
			if (minY < level.getMinY()) {
				minY = level.getMinY();
				maxY = minY + MAX_SPAN_Y - 1;
			}
			if (maxY > level.getMaxY()) {
				maxY = level.getMaxY();
				minY = maxY - MAX_SPAN_Y + 1;
			}
		}

		Grid grid = new Grid(minX, minY, minZ, sizeXZ, maxY - minY + 1, sizeXZ);
		Map<BlockState, BaseInfo> cache = new HashMap<>();

		int minCx = minX >> 4;
		int maxCx = (minX + sizeXZ - 1) >> 4;
		int minCz = minZ >> 4;
		int maxCz = (minZ + sizeXZ - 1) >> 4;
		int minSectionY = level.getMinSectionY();
		for (int cx = minCx; cx <= maxCx; cx++) {
			for (int cz = minCz; cz <= maxCz; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
				if (chunk == null) {
					continue; // 未加载：保持 OPAQUE
				}
				LevelChunkSection[] sections = chunk.getSections();
				int x0 = Math.max(minX, cx << 4);
				int x1 = Math.min(minX + sizeXZ - 1, (cx << 4) + 15);
				int z0 = Math.max(minZ, cz << 4);
				int z1 = Math.min(minZ + sizeXZ - 1, (cz << 4) + 15);
				for (int i = 0; i < sections.length; i++) {
					int baseY = (minSectionY + i) << 4;
					if (baseY + 15 < minY || baseY > maxY) {
						continue;
					}
					LevelChunkSection section = sections[i];
					int y0 = Math.max(minY, baseY);
					int y1 = Math.min(maxY, baseY + 15);
					boolean allAir = section == null || section.hasOnlyAir();
					for (int y = y0; y <= y1; y++) {
						int ly = y & 15;
						for (int x = x0; x <= x1; x++) {
							int lx = x & 15;
							for (int z = z0; z <= z1; z++) {
								if (allAir) {
									grid.set(x, y, z, CellFlags.PASSABLE | CellFlags.OPEN, 0f);
									continue;
								}
								BlockState state = section.getBlockState(lx, ly, z & 15);
								if (state.isAir()) {
									grid.set(x, y, z, CellFlags.PASSABLE | CellFlags.OPEN, 0f);
									continue;
								}
								BaseInfo info = cache.computeIfAbsent(state,
										s -> baseInfo(s, level, new BlockPos(centerX, playerFeetY, centerZ), player,
												policy));
								grid.set(x, y, z, info.flags, info.breakTicks);
							}
						}
					}
				}
			}
		}
		return grid;
	}

	private record BaseInfo(int flags, float breakTicks) {
	}

	/** 与位置无关的基础分类；只有碰撞体积是否为空需要逐格判断（见 {@link #baseInfo} 中的 solidRender）。 */
	private static BaseInfo baseInfo(BlockState state, ClientLevel level, BlockPos samplePos, LocalPlayer player,
			ToolPolicy policy) {
		FluidState fluid = state.getFluidState();
		if (!fluid.isEmpty()) {
			boolean lava = fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA;
			return new BaseInfo(CellFlags.FLUID | (lava ? CellFlags.LAVA | CellFlags.HAZARD : 0), 0f);
		}
		if (isHazard(state)) {
			// 完整的危险方块（岩浆块等）带 ATTACH：寻路器可以在它上面放方块盖住（垫方块过去），
			// 但它仍然不是地板（isSafeFloor 排除 HAZARD），不能直接踩上去
			return new BaseInfo(state.isSolidRender() ? CellFlags.HAZARD | CellFlags.ATTACH : CellFlags.HAZARD, 0f);
		}
		if (!state.isSolidRender()) {
			// 非完整方块：碰撞可能依赖邻居（栅栏、门、墙等），这里按样例位置近似判断；
			// 碰撞为空（草、火把、花、藤蔓）→ 可通行且完全无碰撞（OPEN）；
			// 碰撞最高点不超过自动跨步高度 0.6（雪层 1–4 层、地毯、睡莲、下半砖等）→ 直接走过去，也算可通行，
			// 但不算 OPEN：它们贴在水面上时是盖子，游泳时身体进不去。
			var shape = state.getCollisionShape(level, samplePos);
			if (shape.isEmpty()) {
				return new BaseInfo(CellFlags.PASSABLE | CellFlags.OPEN, 0f);
			}
			if (shape.max(net.minecraft.core.Direction.Axis.Y) <= 0.6) {
				return new BaseInfo(CellFlags.PASSABLE, 0f);
			}
		}
		int flags = CellFlags.SUPPORT;
		if (state.isSolidRender()) {
			flags |= CellFlags.ATTACH;
		}
		if (state.getBlock() instanceof FallingBlock) {
			flags |= CellFlags.GRAVITY;
		}
		float ticks = state.hasBlockEntity() ? Float.POSITIVE_INFINITY
				: ToolSupport.estimateDigTicks(player, level, samplePos, state, policy);
		if (Float.isFinite(ticks) && ticks <= 250f) {
			flags |= CellFlags.BREAKABLE;
		} else {
			ticks = Float.POSITIVE_INFINITY;
		}
		return new BaseInfo(flags, ticks);
	}

	/** 危险方块：火、营火、岩浆块、仙人掌、甜浆果丛、凋零玫瑰、细雪、岩浆炼药锅。 */
	public static boolean isHazard(BlockState state) {
		if (state.is(BlockTags.FIRE) || state.is(BlockTags.CAMPFIRES)) {
			return true;
		}
		Block block = state.getBlock();
		return block == Blocks.MAGMA_BLOCK || block == Blocks.CACTUS || block == Blocks.SWEET_BERRY_BUSH
				|| block == Blocks.WITHER_ROSE || block == Blocks.POWDER_SNOW || block == Blocks.LAVA_CAULDRON;
	}
}
