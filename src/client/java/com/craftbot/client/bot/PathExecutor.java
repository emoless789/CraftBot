package com.craftbot.client.bot;

import java.util.List;

import com.craftbot.client.world.WorldSnapshot;
import com.craftbot.path.BlockCoord;
import com.craftbot.path.MoveType;
import com.craftbot.path.PathAction;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 逐步执行 {@link PathAction} 列表：先挖开 digs 里的方块（{@link BlockDigger}），
 * 再做移动：平走/跳台阶/下落/向下挖落（走位 + 跳跃）、垫脚（跳起在脚下放方块）、搭桥（潜行对着附着面放方块后走过去）、
 * 游泳（在水面游动 / 从水里爬上岸）。
 * 每个动作开始前都会对实时世界做一次校验（落脚地板还在、目标格没被堵住、人还在 from 格）；
 * 规划用的快照可能已经过时（世界被改动、沙子落下等），校验失败时以 {@link #REASON_STALE} 结束，由控制器按最新环境重规划。
 */
public final class PathExecutor {
	public static final String REASON_DURABILITY = "tool durability too low";
	public static final String REASON_NO_TOOL = "no suitable tool";
	/** 动作依赖的方块和规划时的快照不一致（世界变了）：应当按实时环境重新规划，而不是当作卡死。 */
	public static final String REASON_STALE = "path invalidated";

	public enum Status {
		RUNNING, DONE, FAILED
	}

	private static final int MAX_ACTION_TICKS = 400;
	/** 动作开始前等玩家落地的最大 tick 数：从规划到开始执行之间玩家可能还在空中（例如刚跳起来结束拾取）。 */
	private static final int MAX_LANDING_WAIT_TICKS = 100;
	/** 跳台阶时允许原地不动的最大 tick 数（含助跑 + 几次起跳）：超过就按卡住处理，不能一直对着台阶干跳。 */
	private static final int STEP_UP_STALL_TICKS = 50;
	/** 疾跑看前方几步：只有当前及后面这么多步都是同方向的平走才疾跑，快到拐弯/台阶/下落/挖放前提前松开并减速。 */
	private static final int SPRINT_LOOKAHEAD = 3;
	/** 下落动作走到落点那一列上方后改用的模拟输入强度（0..1）：慢慢蹭出边缘，离地时几乎不带水平速度，不会冲过落点。 */
	private static final float DROP_CREEP_INPUT = 0.15f;

	private final InputDriver input;
	private final List<PathAction> actions;
	private final ToolPolicy toolPolicy;
	private final BlockDigger digger = new BlockDigger();

	private int index;
	private boolean digsDone;
	private boolean actionStarted;
	private int digIndex;
	private int actionTicks;
	private int stalledTicks;
	private BlockPos lastCell;
	private int placementAttempts;
	private boolean placeSentThisJump;
	private int placeCooldown;
	private int landingWaitTicks;
	private double progress;
	private Status status = Status.RUNNING;
	private String failReason = "";

	public PathExecutor(InputDriver input, List<PathAction> actions, ToolPolicy toolPolicy) {
		this.input = input;
		this.actions = List.copyOf(actions);
		this.toolPolicy = toolPolicy;
	}

	/** 只按耐久停止线、不换工具（和以前的行为一致）。 */
	public PathExecutor(InputDriver input, List<PathAction> actions, double minDurability) {
		this(input, actions, new ToolPolicy(minDurability, false));
	}

	/** 从当前动作开始还没执行的剩余动作（只读快照），用于绘制剩余路线。 */
	public List<PathAction> remainingActions() {
		if (index < 0 || index >= actions.size()) {
			return List.of();
		}
		return List.copyOf(actions.subList(index, actions.size()));
	}

	public Status status() {
		return status;
	}

	public String failReason() {
		return failReason;
	}

	public int actionIndex() {
		return index;
	}

	public int actionCount() {
		return actions.size();
	}

	public PathAction currentAction() {
		return index >= 0 && index < actions.size() ? actions.get(index) : null;
	}

	/** 整条路径走了多少（0..1）：按每个动作起止点的距离加权，当前动作内按玩家离起点的距离算，给进度条用。 */
	public double progress() {
		return progress;
	}

	/** 单个动作的起止距离（格）；所有动作都是相邻格，正常不小于 1。 */
	private static double actionDistance(PathAction action) {
		BlockCoord from = action.from();
		BlockCoord to = action.to();
		double dx = to.x() - from.x();
		double dy = to.y() - from.y();
		double dz = to.z() - from.z();
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private double computeProgress(LocalPlayer player) {
		double total = 0.0;
		for (PathAction action : actions) {
			total += actionDistance(action);
		}
		if (total <= 0.0) {
			return 0.0;
		}
		double done = 0.0;
		int current = Math.min(index, actions.size());
		for (int i = 0; i < current; i++) {
			done += actionDistance(actions.get(i));
		}
		if (index >= 0 && index < actions.size()) {
			PathAction action = actions.get(index);
			double dx = player.getX() - (action.from().x() + 0.5);
			double dy = player.getY() - action.from().y();
			double dz = player.getZ() - (action.from().z() + 0.5);
			done += Math.min(actionDistance(action), Math.max(0.0, Math.sqrt(dx * dx + dy * dy + dz * dz)));
		}
		return Math.max(0.0, Math.min(1.0, done / total));
	}

	/** 停止执行并清理状态。 */
	public void cancel(Minecraft mc) {
		digger.reset(mc);
		input.stop();
	}

	public void tick(Minecraft mc, LocalPlayer player, ClientLevel level) {
		if (status != Status.RUNNING) {
			return;
		}
		progress = computeProgress(player);
		// 一个动作完成后在同一 tick 里接着处理下一步：连续移动时前进输入一直按着，不会每走一格就顿一下
		for (int guard = 0; guard < 16 && status == Status.RUNNING; guard++) {
			if (index >= actions.size()) {
				input.stop();
				progress = 1.0;
				status = Status.DONE;
				return;
			}
			PathAction action = actions.get(index);
			if (!actionStarted && !hasFooting(player, action)) {
				// 规划时玩家可能正跳在半空（典型：拾取结束时刚好跳起来，blockPosition 比真正站立的位置高 1 格）。
				// 照这个“站位”校验/执行会对着台阶或墙一直跳：先收脚等落地（或入水）真正站定，再按实时站位校验，
				// 对不上就按路径失效重规划。
				input.stop();
				if (++landingWaitTicks > MAX_LANDING_WAIT_TICKS) {
					fail(mc, REASON_STALE + ": player still airborne before " + action.type() + " at " + action.from());
				}
				return;
			}
			if (!digsDone) {
				tickDigs(mc, player, level, action);
				if (status != Status.RUNNING || !digsDone) {
					return;
				}
			}
			if (!actionStarted) {
				actionStarted = true;
				if (!validateAction(mc, player, level, action)) {
					return;
				}
			}
			int indexBefore = index;
			actionTicks++;
			if (actionTicks > MAX_ACTION_TICKS) {
				fail(mc, "action timeout: " + action.type());
				return;
			}
			switch (action.type()) {
				case WALK -> tickSteer(mc, player, level, action, false);
				case STEP_UP -> tickSteer(mc, player, level, action, true);
				case DROP -> tickSteer(mc, player, level, action, false);
				case DIG_DOWN -> tickWaitLanding(mc, player, level, action);
				case PILLAR_UP -> tickPillarUp(mc, player, level, action);
				case BRIDGE -> tickBridge(mc, player, level, action);
				case SWIM, SWIM_CLIMB -> tickSwim(mc, player, level, action);
			}
			if (status != Status.RUNNING || index == indexBefore) {
				return;
			}
			// 动作已完成：继续循环，立刻开始下一步并保持移动输入
		}
	}

	private void tickDigs(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		if (action.type() == MoveType.DIG_DOWN && digIndex == 0 && !action.digs().isEmpty()
				&& player.blockPosition().getX() == action.from().x() && player.blockPosition().getZ() == action.from().z()
				&& !alignForDigDown(player, action.from())) {
			return;
		}
		while (digIndex < action.digs().size()) {
			BlockCoord c = action.digs().get(digIndex);
			BlockPos pos = new BlockPos(c.x(), c.y(), c.z());
			BlockState state = level.getBlockState(pos);
			if (BlockDigger.isOpen(level, pos, state)) {
				digIndex++;
				digger.reset(mc);
				continue;
			}
			if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 30.0) {
				fail(mc, "block to dig is out of reach");
				return;
			}
			// 挖方块时不带着移动输入
			input.stop();
			BlockDigger.Result result = digger.tick(mc, player, level, pos, toolPolicy);
			if (result == BlockDigger.Result.WORKING) {
				return;
			}
			if (result == BlockDigger.Result.FAILED) {
				if (BlockDigger.REASON_NOT_VISIBLE.equals(digger.failReason())) {
					// 这块方块被别的东西挡住了：当前路径不能隔着方块挖，交给控制器按最新环境重规划
					fail(mc, REASON_STALE + ": block to dig " + pos + " is not visible from " + player.blockPosition());
				} else {
					fail(mc, digger.failReason());
				}
				return;
			}
			digIndex++;
		}
		digsDone = true;
	}

	/**
	 * 向下挖之前先站到这一格正中并停稳：贴着格边挖会把脚下挖空后身体还挂在相邻地板边缘上、落不下去。
	 * 靠近中心时用很小的输入慢慢蹭，停稳在中心 0.2 格内才返回 true。
	 */
	private boolean alignForDigDown(LocalPlayer player, BlockCoord cell) {
		if (!player.onGround()) {
			input.stop();
			return false;
		}
		double dx = (cell.x() + 0.5) - player.getX();
		double dz = (cell.z() + 0.5) - player.getZ();
		double distSq = dx * dx + dz * dz;
		if (distSq <= 0.2 * 0.2 && player.getDeltaMovement().horizontalDistanceSqr() < 0.005 * 0.005) {
			input.stop();
			return true;
		}
		if (distSq > 0.08 * 0.08) {
			player.setYRot(Aim.yawDeg(dx, dz));
			player.setXRot(0f);
			input.press(true, false, false, false, false, false, false, 0.25f);
		} else {
			input.stop(); // 离中心很近了，松开让惯性把速度耗掉
		}
		return false;
	}

	// ---------------------------------------------------------------- 实时校验

	/**
	 * 动作开始前按实时世界校验它依赖的前提。规划快照里“有地板/能站人”的格子可能在执行途中已经变了
	 * （自己之前挖掉了、沙子落下、水流进来等），此时如果照旧跳过去就会掉进坑里卡住。
	 */
	private boolean validateAction(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		BlockPos to = toPos(action.to());
		boolean atFrom = atCell(player, level, action.from());
		// 向下挖时脚下刚挖开、或者刚走完上一步带着惯性已经滑进 to 格：from 和 to 都算数
		boolean atTo = player.blockPosition().equals(to);
		if (!atFrom && !atTo) {
			return stale(mc, "not at " + action.from() + " (player at " + player.blockPosition() + ")");
		}
		switch (action.type()) {
			case WALK, STEP_UP, DROP -> {
				if (!isSupport(level, to.below())) {
					return stale(mc, "floor missing at " + to.below());
				}
				if (!isFree(level, to) || !isFree(level, to.above())) {
					return stale(mc, "landing cell blocked at " + to);
				}
				if (lavaBesideBody(level, to)) {
					return stale(mc, "lava beside landing cell at " + to);
				}
			}
			case DIG_DOWN -> {
				if (!isSupport(level, to.below())) {
					return stale(mc, "floor missing below " + to.below());
				}
				if (!isFree(level, to) || !isFree(level, to.above())) {
					return stale(mc, "not enough room at " + to);
				}
				if (lavaBesideBody(level, to)) {
					return stale(mc, "lava beside landing cell at " + to);
				}
			}
			case PILLAR_UP -> {
				if (!isFree(level, to) || !isFree(level, to.above())) {
					return stale(mc, "pillar headroom blocked at " + to);
				}
				BlockPos place = toPos(action.toPlace());
				BlockState atPlace = level.getBlockState(place);
				if (isSupport(level, place)) {
					return true; // 之前的垫脚已经放下了
				}
				if (!isReplaceableAir(level, place, atPlace)) {
					return stale(mc, "cannot place pillar block at " + place);
				}
			}
			case BRIDGE -> {
				if (!isFree(level, to) || !isFree(level, to.above())) {
					return stale(mc, "bridge landing blocked at " + to);
				}
				BlockPos place = toPos(action.toPlace());
				BlockPos against = toPos(action.placeAgainst());
				BlockState atPlace = level.getBlockState(place);
				if (isSupport(level, place)) {
					return true; // 桥面/盖板已经放好
				}
				if (!canPlaceInto(level, place, atPlace)) {
					return stale(mc, "bridge place cell blocked at " + place);
				}
				if (!isAttachBlock(level, against)) {
					return stale(mc, "bridge attach block missing at " + against);
				}
				if (lavaBesideBody(level, to)) {
					return stale(mc, "lava beside bridge landing at " + to);
				}
			}
			case SWIM -> {
				if (isWaterBlock(level, to)) {
					// 水下上浮（目标上方还是水）只要求仍是水；水面格要求上方两格都能容身
					if (!isWaterBlock(level, to.above()) && !isOpenWater(level, to)) {
						return stale(mc, "water no longer open at " + to);
					}
					return true; // 目标仍是开阔水面格（中途上浮到的水下节点也算）
				}
				if (!isSupport(level, to.below())) {
					return stale(mc, "shore floor missing at " + to.below());
				}
				if (!isFree(level, to) || !isFree(level, to.above()) || !isFree(level, to.above(2))) {
					return stale(mc, "shore landing blocked at " + to);
				}
				if (lavaBesideBody(level, to)) {
					return stale(mc, "lava beside shore landing at " + to);
				}
			}
			case SWIM_CLIMB -> {
				if (!isSupport(level, to.below())) {
					return stale(mc, "shore floor missing at " + to.below());
				}
				if (!isFree(level, to) || !isFree(level, to.above())) {
					return stale(mc, "shore landing blocked at " + to);
				}
				if (lavaBesideBody(level, to)) {
					return stale(mc, "lava beside shore landing at " + to);
				}
			}
		}
		return true;
	}

	private boolean stale(Minecraft mc, String detail) {
		fail(mc, REASON_STALE + ": " + detail);
		return false;
	}

	/** 有碰撞、不是流体/危险方块的方块：可以站在上面。 */
	public static boolean isSupport(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.getFluidState().isEmpty() || WorldSnapshot.isHazard(state)) {
			return false;
		}
		return !state.getCollisionShape(level, pos).isEmpty();
	}

	/** 可通行：没有碰撞，不是流体/危险方块。 */
	public static boolean isFree(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.getFluidState().isEmpty() || WorldSnapshot.isHazard(state)) {
			return false;
		}
		return state.getCollisionShape(level, pos).isEmpty();
	}

	private static boolean isReplaceableAir(ClientLevel level, BlockPos pos, BlockState state) {
		if (!state.getFluidState().isEmpty() || WorldSnapshot.isHazard(state)) {
			return false;
		}
		return state.canBeReplaced() && state.getCollisionShape(level, pos).isEmpty();
	}

	/** 可以往这一格里放方块：空气/可替换方块，或者岩浆（搭桥时把方块放进岩浆里盖住它）。 */
	private static boolean canPlaceInto(ClientLevel level, BlockPos pos, BlockState state) {
		if (isLavaFluid(state.getFluidState())) {
			return true;
		}
		return isReplaceableAir(level, pos, state);
	}

	/** 可以贴着它放方块：普通实心方块，或者岩浆块这类实心危险方块（在岩浆块上面盖方块）。 */
	private static boolean isAttachBlock(ClientLevel level, BlockPos pos) {
		if (isSupport(level, pos)) {
			return true;
		}
		BlockState state = level.getBlockState(pos);
		return WorldSnapshot.isHazard(state) && state.isSolidRender() && !state.getCollisionShape(level, pos).isEmpty();
	}

	public static boolean isLavaFluid(FluidState fluid) {
		return !fluid.isEmpty() && (fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA);
	}

	/**
	 * 格子的身体两侧（脚所在格除正下方外的五邻域、头所在格的其余五邻域）是否紧挨岩浆。
	 * 脚下那格不算：搭桥时它可能正是要被方块盖住的岩浆。
	 */
	public static boolean lavaBesideBody(ClientLevel level, BlockPos feet) {
		for (Direction direction : Direction.values()) {
			if (direction != Direction.DOWN && isLavaFluid(level.getBlockState(feet.relative(direction)).getFluidState())) {
				return true;
			}
		}
		BlockPos head = feet.above();
		for (Direction direction : Direction.values()) {
			if (direction != Direction.DOWN && isLavaFluid(level.getBlockState(head.relative(direction)).getFluidState())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 脚边同一层（四邻和斜邻）是否紧挨危险方块或岩浆：撞到东西时不能往上跳，免得跳到旁边的岩浆块上受伤。
	 */
	public static boolean hazardBeside(LocalPlayer player, ClientLevel level) {
		BlockPos feet = player.blockPosition();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				if (dx == 0 && dz == 0) {
					continue;
				}
				BlockState state = level.getBlockState(feet.offset(dx, 0, dz));
				if (WorldSnapshot.isHazard(state) || isLavaFluid(state.getFluidState())) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean isWaterFluid(FluidState fluid) {
		return !fluid.isEmpty() && fluid.getType() != Fluids.LAVA && fluid.getType() != Fluids.FLOWING_LAVA;
	}

	/** 水格（不含岩浆）。 */
	public static boolean isWaterBlock(ClientLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return isWaterFluid(state.getFluidState()) && !WorldSnapshot.isHazard(state);
	}

	/**
	 * 开阔水面格（与寻路器的规则一致）：本身是水，且上方两格都完全无碰撞。
	 * 漂浮的玩家保持站立姿态，身体占水面格和上方两格；水面贴着低矮方块（睡莲/雪层/地毯/下半砖）或头顶第二格是实心方块时进不去。
	 */
	public static boolean isOpenWater(ClientLevel level, BlockPos pos) {
		return isWaterBlock(level, pos) && isFree(level, pos.above()) && isFree(level, pos.above(2));
	}

	/** 玩家是否站在 coord 这一格（水中漂浮/下沉时允许脚在水柱里上下几格；踩在泥巴/土径这类 0.6~1 格高的方块上也算）。 */
	public static boolean atCell(LocalPlayer player, ClientLevel level, BlockCoord coord) {
		BlockPos cell = player.blockPosition();
		if (cell.getX() == coord.x() && cell.getY() == coord.y() && cell.getZ() == coord.z()) {
			return true;
		}
		if (standsOnTallPartialBlock(player, level, coord.x(), coord.y(), coord.z())) {
			return true;
		}
		if (player.isInWater()) {
			BlockPos pos = toPos(coord);
			if (isWaterBlock(level, pos)) {
				double dx = (coord.x() + 0.5) - player.getX();
				double dz = (coord.z() + 0.5) - player.getZ();
				return dx * dx + dz * dz < 0.5 * 0.5 && player.getY() >= coord.y() - 6.0
						&& player.getY() <= coord.y() + 1.2;
			}
		}
		return false;
	}

	/**
	 * 泥土径、耕地、泥巴、灵魂沙这类碰撞高度在 (0.6, 1.0) 的方块：站在上面时脚所在格仍然是方块自己那一格
	 * （blockPosition 比寻路模型里的“脚格”低 1），这里按实际站立情况放宽判断。
	 */
	private static boolean standsOnTallPartialBlock(LocalPlayer player, ClientLevel level, int x, int y, int z) {
		if (!player.onGround()) {
			return false;
		}
		BlockPos below = new BlockPos(x, y - 1, z);
		if (!player.blockPosition().equals(below)) {
			return false;
		}
		BlockState state = level.getBlockState(below);
		if (!state.getFluidState().isEmpty() || WorldSnapshot.isHazard(state)) {
			return false;
		}
		net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, below);
		if (shape.isEmpty()) {
			return false;
		}
		double top = shape.max(Direction.Axis.Y);
		if (top <= 0.6 || top >= 1.0) {
			return false;
		}
		double dx = (x + 0.5) - player.getX();
		double dz = (z + 0.5) - player.getZ();
		return dx * dx + dz * dz < 0.45 * 0.45 && player.getY() >= y - 0.45;
	}

	// ---------------------------------------------------------------- 移动

	/** 平走 / 跳台阶 / 下落 / 搭桥后走过去：朝目标格中心移动。 */
	private void tickSteer(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action, boolean stepUp) {
		BlockCoord to = action.to();
		if (steppedInto(player, level, to)) {
			complete(mc);
			return;
		}
		BlockPos toPos = toPos(to);
		if (!isSupport(level, toPos.below())) {
			fail(mc, REASON_STALE + ": floor missing at " + toPos.below());
			return;
		}
		if (stepUp && (!isFree(level, toPos) || !isFree(level, toPos.above()))) {
			fail(mc, REASON_STALE + ": step blocked at " + toPos);
			return;
		}
		if (player.getY() < to.y() - 2.0) {
			fail(mc, REASON_STALE + ": fell past " + to);
			return;
		}
		double dx = (to.x() + 0.5) - player.getX();
		double dz = (to.z() + 0.5) - player.getZ();
		double dist = Math.sqrt(dx * dx + dz * dz);
		player.setYRot(Aim.yawDeg(dx, dz));
		player.setXRot(0f);
		boolean forward = dist > 0.25;
		boolean onGround = player.onGround();
		boolean sprint = false;
		float inputScale = 1f;
		if (action.type() == MoveType.DROP) {
			if (!onGround) {
				forward = false; // 下落途中不再加速，避免冲过落点
			} else if (player.blockPosition().getX() == to.x() && player.blockPosition().getZ() == to.z()) {
				// 已经走到落点那一列上方：用小碎步慢慢蹭到方块边缘，离地时速度很小，几乎垂直落进落点格
				inputScale = DROP_CREEP_INPUT;
			}
		} else {
			// 跳台阶（stepUp）在整个跳跃过程中都保持前进输入：贴着台阶侧壁/从静止起跳时，只有靠空中的输入加速才能落上台阶；
			// 其他移动动作只在地面加速，空中松开前进、靠惯性前进，避免冲过落点
			if (!stepUp && !onGround) {
				forward = false;
			}
			sprint = forward && onGround && canSprint(index, action);
		}
		if (!sprint && player.isSprinting()) {
			// 26.3 的疾跑在松开疾跑键时不会自动停（只要还按着前进就一直保持），快到拐弯/台阶/下落/挖掘前要显式取消
			player.setSprinting(false);
		}
		boolean jump = forward && onGround
				&& (stepUp || (action.type() != MoveType.DROP && player.horizontalCollision && !hazardBeside(player, level)));
		input.press(forward, false, false, false, jump, false, sprint, inputScale);
		checkStall(mc, player, stepUp ? STEP_UP_STALL_TICKS : action.type() == MoveType.DROP ? 90 : 60);
	}

	/**
	 * 只在“连续同方向的平走直线”上疾跑：从当前步起往后 {@link #SPRINT_LOOKAHEAD} 步都必须是同方向的平走（不挖不放）。
	 * 快到拐弯、台阶、下落或要停下来挖掘时提前松开并减速，避免带着疾跑惯性冲偏到路线外。
	 */
	private boolean canSprint(int actionIndex, PathAction action) {
		if (action.type() != MoveType.WALK) {
			return false;
		}
		int dx = action.to().x() - action.from().x();
		int dz = action.to().z() - action.from().z();
		for (int k = 1; k <= SPRINT_LOOKAHEAD; k++) {
			int next = actionIndex + k;
			if (next >= actions.size()) {
				return false;
			}
			PathAction a = actions.get(next);
			if (a.type() != MoveType.WALK || !a.digs().isEmpty()) {
				return false;
			}
			if (a.to().x() - a.from().x() != dx || a.to().z() - a.from().z() != dz) {
				return false;
			}
		}
		return true;
	}

	private void tickWaitLanding(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		input.stop();
		BlockCoord to = action.to();
		if (arrivedOnGround(player, level, to)) {
			complete(mc);
			return;
		}
		if (actionTicks > 80) {
			fail(mc, "not standing firmly after digging down");
		}
	}

	private void tickPillarUp(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		BlockPos placePos = toPos(action.toPlace());
		BlockPos belowPos = placePos.below();
		BlockState atPlace = level.getBlockState(placePos);
		if (!atPlace.isAir() && !atPlace.canBeReplaced()) {
			// 方块已放下（本地预测或服务端已确认）：等待落到方块顶上
			input.stop();
			BlockCoord to = action.to();
			if (arrivedOnGround(player, level, to)) {
				complete(mc);
				return;
			}
			if (actionTicks > 160) {
				fail(mc, "did not land on the placed block after pillaring");
			}
			return;
		}
		double cx = placePos.getX() + 0.5;
		double cz = placePos.getZ() + 0.5;
		double dx = cx - player.getX();
		double dz = cz - player.getZ();
		if (player.onGround() && Math.sqrt(dx * dx + dz * dz) > 0.2) {
			// 先走到脚下方块的中心
			player.setYRot(Aim.yawDeg(dx, dz));
			player.setXRot(0f);
			input.press(true, false, false, false, false, false, false);
			return;
		}
		int slot = ToolSupport.findPlaceSlot(player);
		if (slot < 0) {
			fail(mc, "no placeable block in hotbar");
			return;
		}
		ToolSupport.selectSlot(player, slot);
		player.setXRot(90f);
		if (player.onGround()) {
			if (placeSentThisJump) {
				placementAttempts++;
				if (placementAttempts > 8) {
					fail(mc, "pillar block placement failed");
					return;
				}
			}
			placeSentThisJump = false;
			input.press(false, false, false, false, true, false, false); // 起跳
			return;
		}
		input.stop();
		double rise = player.getY() - placePos.getY();
		if (rise >= 1.0 && !placeSentThisJump) {
			BlockHitResult hit = new BlockHitResult(new Vec3(cx, placePos.getY(), cz), Direction.UP, belowPos, false);
			HandSwing.useItemOn(mc, player, InteractionHand.MAIN_HAND, hit);
			placeSentThisJump = true;
		}
	}

	private void tickBridge(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		BlockPos placePos = toPos(action.toPlace());
		BlockPos againstPos = toPos(action.placeAgainst());
		if (isSupport(level, placePos)) {
			// 方块已放好（本地预测或服务端已确认）：走过去。
			// 盖住岩浆块时落脚格比原来高一格（站在刚放下的方块上），要像跳台阶一样跳上去
			tickSteer(mc, player, level, action, action.to().y() > action.from().y());
			return;
		}
		if (!alignBesidePlacement(player, placePos)) {
			return;
		}
		int slot = ToolSupport.findPlaceSlot(player);
		if (slot < 0) {
			fail(mc, "no placeable block in hotbar");
			return;
		}
		Direction face = Aim.directionBetween(againstPos, placePos);
		if (face == null) {
			fail(mc, "bridge attach face is invalid");
			return;
		}
		ToolSupport.selectSlot(player, slot);
		Vec3 hitVec = Aim.faceCenter(againstPos, face);
		Aim.lookAt(player, hitVec);
		input.press(false, false, false, false, false, true, false); // 潜行防止从边缘滑落
		if (placeCooldown > 0) {
			placeCooldown--;
			return;
		}
		if (placementAttempts >= 10) {
			fail(mc, "bridge block placement failed");
			return;
		}
		BlockHitResult hit = new BlockHitResult(hitVec, face, againstPos, false);
		HandSwing.useItemOn(mc, player, InteractionHand.MAIN_HAND, hit);
		placementAttempts++;
		placeCooldown = 8;
	}

	/**
	 * 放置格和玩家身体同层时（盖住岩浆块：在脚边的格子里放方块），先潜行挪到当前格正中，
	 * 免得玩家身体挡住放置格（原版不允许把方块放进实体占着的位置）。返回 true 表示可以放了。
	 */
	private boolean alignBesidePlacement(LocalPlayer player, BlockPos placePos) {
		double feetY = player.getY();
		if (!(feetY < placePos.getY() + 1.0 && feetY + player.getBbHeight() > placePos.getY())) {
			return true; // 放置格在脚下/头顶那一层，和身体不重叠
		}
		BlockPos cell = player.blockPosition();
		double dx = (cell.getX() + 0.5) - player.getX();
		double dz = (cell.getZ() + 0.5) - player.getZ();
		double distSq = dx * dx + dz * dz;
		if (player.onGround() && distSq <= 0.2 * 0.2
				&& player.getDeltaMovement().horizontalDistanceSqr() < 0.01 * 0.01) {
			return true; // 已经在格子正中附近，身体完全在本格内
		}
		if (player.onGround() && distSq > 0.05 * 0.05) {
			player.setYRot(Aim.yawDeg(dx, dz));
			player.setXRot(0f);
			input.press(true, false, false, false, false, true, false); // 潜行挪到格心
		} else {
			input.stop();
		}
		return false;
	}

	/** 游泳 / 从水里爬上岸：朝目标格中心游，在水里一直按住跳跃键（浮在水面 / 往上爬）。 */
	private void tickSwim(Minecraft mc, LocalPlayer player, ClientLevel level, PathAction action) {
		BlockCoord to = action.to();
		BlockPos toPos = toPos(to);
		boolean toWater = isWaterBlock(level, toPos);
		if (toWater ? swimArrived(player, to) : arrivedOnGround(player, level, to)) {
			complete(mc);
			return;
		}
		if (toWater) {
			if (!isWaterBlock(level, toPos)) {
				fail(mc, REASON_STALE + ": water gone at " + toPos);
				return;
			}
			// 水下节点（上方还是水）是上浮途中的节点；水面格必须上方两格都能容身（开阔水面）
			if (!isWaterBlock(level, toPos.above()) && !isOpenWater(level, toPos)) {
				fail(mc, REASON_STALE + ": water not open at " + toPos);
				return;
			}
		} else if (!isSupport(level, toPos.below()) || !isFree(level, toPos) || !isFree(level, toPos.above())) {
			fail(mc, REASON_STALE + ": shore landing blocked at " + toPos);
			return;
		}
		double dx = (to.x() + 0.5) - player.getX();
		double dz = (to.z() + 0.5) - player.getZ();
		double dist = Math.sqrt(dx * dx + dz * dz);
		player.setYRot(Aim.yawDeg(dx, dz));
		player.setXRot(0f);
		// 悬空下落时不再向前加速，避免掉进水里时冲过目标格
		boolean forward = dist > 0.2 && (player.onGround() || player.isInWater());
		boolean jump = player.isInWater();
		input.press(forward, false, false, false, jump, false, false);
		checkHorizontalStall(mc, player, 100, to);
	}

	/** 已经游到 to 这一列的水里（浮在水面附近或站在浅水底）。 */
	private static boolean swimArrived(LocalPlayer player, BlockCoord to) {
		if (!player.isInWater()) {
			return false;
		}
		double dx = (to.x() + 0.5) - player.getX();
		double dz = (to.z() + 0.5) - player.getZ();
		if (dx * dx + dz * dz > 0.45 * 0.45) {
			return false;
		}
		return player.getY() >= to.y() - 2.4 && player.getY() <= to.y() + 1.1;
	}

	/** 当前动作完成，切到下一步（不松开输入：下一步若也是移动动作，会在同一 tick 里立刻按下）。 */
	private void complete(Minecraft mc) {
		digger.reset(mc);
		index++;
		digsDone = false;
		actionStarted = false;
		digIndex = 0;
		actionTicks = 0;
		stalledTicks = 0;
		lastCell = null;
		placementAttempts = 0;
		placeSentThisJump = false;
		placeCooldown = 0;
		landingWaitTicks = 0;
	}

	/**
	 * 非游泳动作都要求玩家站在格子上开始（寻路模型里的“站位”）：游泳动作本来就在水里/水里浮着，不做限制。
	 */
	private static boolean hasFooting(LocalPlayer player, PathAction action) {
		if (action.type() == MoveType.SWIM || action.type() == MoveType.SWIM_CLIMB) {
			return true;
		}
		return player.onGround();
	}

	/**
	 * 卡死检测：只看水平所在的列，一段时间内没有换列就算卡住。
	 * 不能比整个 blockPosition：原地起跳时脚所在格会在脚格和头格（y、y+1）之间来回变，每次起跳都会把计数清零，
	 * 机器人就会对着爬不上去的台阶/墙壁一直跳（直到 400 tick 动作超时）。
	 */
	private void checkStall(Minecraft mc, LocalPlayer player, int limit) {
		BlockPos cell = player.blockPosition();
		if (lastCell == null || lastCell.getX() != cell.getX() || lastCell.getZ() != cell.getZ()) {
			lastCell = cell;
			stalledTicks = 0;
		} else {
			stalledTicks++;
		}
		if (stalledTicks > limit) {
			fail(mc, "movement stuck");
		}
	}

	/**
	 * 游泳时上下浮动会改变脚所在格，只按水平格判断是否卡住。
	 * 游不过去（被水流冲回、水面上有快照里没有的遮挡等）按路径失效处理：由控制器按最新环境重规划，
	 * 而不是原地耗到普通失败次数用完。
	 */
	private void checkHorizontalStall(Minecraft mc, LocalPlayer player, int limit, BlockCoord to) {
		BlockPos cell = player.blockPosition();
		if (lastCell == null || lastCell.getX() != cell.getX() || lastCell.getZ() != cell.getZ()) {
			lastCell = cell;
			stalledTicks = 0;
		} else if (++stalledTicks > limit) {
			fail(mc, REASON_STALE + ": swim blocked at " + cell + " heading to " + to);
		}
	}

	private void fail(Minecraft mc, String reason) {
		input.stop();
		digger.reset(mc);
		failReason = reason;
		status = Status.FAILED;
	}

	/** 是否已经站在 to 格中心附近（落地、所在格一致、水平距离足够近）。 */
	public static boolean arrived(LocalPlayer player, int x, int y, int z) {
		if (!player.onGround()) {
			return false;
		}
		BlockPos cell = player.blockPosition();
		if (cell.getX() != x || cell.getY() != y || cell.getZ() != z) {
			return false;
		}
		double dx = (x + 0.5) - player.getX();
		double dz = (z + 0.5) - player.getZ();
		return dx * dx + dz * dz < 0.45 * 0.45;
	}

	/** 平走/跳台阶/下落/搭桥到达判断：除了正常站在 to 格外，也包括踩在 0.6~1 格高的方块顶上。 */
	private static boolean arrivedOnGround(LocalPlayer player, ClientLevel level, BlockCoord to) {
		return arrived(player, to.x(), to.y(), to.z())
				|| standsOnTallPartialBlock(player, level, to.x(), to.y(), to.z());
	}

	/**
	 * 移动类动作（平走/跳台阶/下落/搭桥）的到达判断：已经落地并进入 to 格就算子。
	 * 不要求走到格子正中——跨进下一格立刻接着走下一步，连续行走时不会每格都停一下。
	 */
	private static boolean steppedInto(LocalPlayer player, ClientLevel level, BlockCoord to) {
		if (!player.onGround()) {
			return false;
		}
		BlockPos cell = player.blockPosition();
		if (cell.getX() == to.x() && cell.getY() == to.y() && cell.getZ() == to.z()) {
			return true;
		}
		return standsOnTallPartialBlock(player, level, to.x(), to.y(), to.z());
	}

	public static BlockPos toPos(BlockCoord coord) {
		return new BlockPos(coord.x(), coord.y(), coord.z());
	}
}
