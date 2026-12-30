package com.craftbot.client.bot;

import com.craftbot.path.LineOfSight;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 视角、方块面与视线相关的几何小工具。 */
public final class Aim {
	private Aim() {
	}

	/** 一次视线检测的命中：打到目标方块上的位置和所在的面。 */
	public record Hit(Vec3 location, Direction face) {
	}

	/** 朝向某点看（设置玩家的 yaw/pitch）。 */
	public static void lookAt(LocalPlayer player, Vec3 target) {
		Vec3 eye = player.getEyePosition();
		double dx = target.x - eye.x;
		double dy = target.y - eye.y;
		double dz = target.z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		player.setYRot(yawDeg(dx, dz));
		player.setXRot((float) (-Math.toDegrees(Math.atan2(dy, horizontal))));
	}

	/** 水平方向 (dx, dz) 对应的 Minecraft yaw（度）。 */
	public static float yawDeg(double dx, double dz) {
		return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
	}

	/**
	 * 从玩家眼睛朝目标方块的一组采样点（见 {@link LineOfSight#samples}）做射线检测：
	 * 只要有一条射线在碰到别的方块之前先打到目标方块本身，就返回这条射线的命中（位置 + 面）。
	 * 所有射线都被别的方块挡住（或打空）时返回 null——这时不能挖，否则就是“穿过方块挖方块”。
	 * 射线用碰撞体积（COLLIDER）判定，与寻路快照里“完全无碰撞 = 透光”的口径一致：草、火把、花不挡视线。
	 */
	public static Hit findVisible(ClientLevel level, LocalPlayer player, BlockPos pos) {
		Vec3 eye = player.getEyePosition();
		for (double[] sample : LineOfSight.samples(pos.getX(), pos.getY(), pos.getZ())) {
			BlockHitResult hit = raycast(level, player, eye, sample);
			if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
				return new Hit(hit.getLocation(), hit.getDirection());
			}
		}
		return null;
	}

	/**
	 * 挡在玩家眼睛和目标方块之间的方块（按采样点顺序：先看瞄准方块中心的那条射线）。
	 * 目标本身看得见时返回 null。
	 */
	public static BlockPos blockerOf(ClientLevel level, LocalPlayer player, BlockPos pos) {
		Vec3 eye = player.getEyePosition();
		for (double[] sample : LineOfSight.samples(pos.getX(), pos.getY(), pos.getZ())) {
			BlockHitResult hit = raycast(level, player, eye, sample);
			if (hit.getType() != HitResult.Type.BLOCK) {
				continue;
			}
			if (hit.getBlockPos().equals(pos)) {
				return null;
			}
			return hit.getBlockPos();
		}
		return null;
	}

	private static BlockHitResult raycast(ClientLevel level, LocalPlayer player, Vec3 eye, double[] sample) {
		Vec3 end = new Vec3(sample[0], sample[1], sample[2]);
		return level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
	}

	/** 方块某个面的中心点。 */
	public static Vec3 faceCenter(BlockPos pos, Direction face) {
		return Vec3.atCenterOf(pos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
	}

	/** from 指向 to（两者相邻）对应的方向；不相邻返回 null。 */
	public static Direction directionBetween(BlockPos from, BlockPos to) {
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		int dz = to.getZ() - from.getZ();
		if (dx == 1 && dy == 0 && dz == 0) {
			return Direction.EAST;
		}
		if (dx == -1 && dy == 0 && dz == 0) {
			return Direction.WEST;
		}
		if (dx == 0 && dy == 1 && dz == 0) {
			return Direction.UP;
		}
		if (dx == 0 && dy == -1 && dz == 0) {
			return Direction.DOWN;
		}
		if (dx == 0 && dy == 0 && dz == 1) {
			return Direction.SOUTH;
		}
		if (dx == 0 && dy == 0 && dz == -1) {
			return Direction.NORTH;
		}
		return null;
	}

	/** 水平距离。 */
	public static double horizontalDistance(LocalPlayer player, double x, double z) {
		double dx = x - player.getX();
		double dz = z - player.getZ();
		return Math.sqrt(dx * dx + dz * dz);
	}
}
