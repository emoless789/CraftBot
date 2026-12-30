package com.craftbot.client.bot;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.craftbot.CraftBotMod;
import com.craftbot.client.world.WorldSnapshot;
import com.craftbot.config.CraftBotConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * 自动战斗：挖矿途中附近出现敌对生物（或被打）时，暂停当前挖矿动作，切到快捷栏里理论输出最高的武器，
 * 走过去并等攻击冷却满了再按原版方式出手；威胁清掉、或目标打不到/追太远被放弃后返回 {@link Status#DONE}，
 * 由 {@link BotController} 恢复之前被打断的挖矿流程。
 * <p>
 * 约定：只打主动型敌对生物（{@link Enemy}）；末影人、僵尸猪灵、猪灵这类“不惹它就不打你”的中立怪只有它正在打玩家时才还手；
 * 末影龙、凋灵、监守者、恶魂、幻翼、旋风人、远古守卫者永远不主动打（打不过/打不到）。
 * 追击时绕开岩浆、危险方块和 3 格以上的深坑，也不会为了追怪跑到离战斗开始位置太远的地方。
 */
final class Combat {
	enum Status {
		FIGHTING, DONE
	}

	/** 单个目标连续这么久（tick）没有掉血也没有拉近距离就放弃它（打不到、隔着墙、在高处等）。 */
	private static final int TARGET_TIMEOUT_TICKS = 100;
	/** 目标离战斗开始位置的最大水平距离（格），超过就不再追。 */
	private static final double LEASH_RADIUS = 16.0;
	/** 战斗开始时就离得很远的目标（被打后扩大搜索找到的远程怪）按“初始距离 + 这么多”放宽追击范围，最多 {@link #MAX_LEASH_RADIUS}。 */
	private static final double LEASH_MARGIN = 8.0;
	private static final double MAX_LEASH_RADIUS = 32.0;
	/** 目标离战斗开始位置的最大垂直距离（格）。 */
	private static final double LEASH_VERTICAL = 8.0;
	/** 放弃某个目标后这段时间（tick）内不再理它。 */
	private static final int GIVE_UP_TICKS = 200;
	/** 攻击冷却比例达到这个值再出手（满蓄力伤害最大）。 */
	private static final float ATTACK_READY_SCALE = 0.99f;
	/**
	 * 苦力怕专用：砍完一刀后要退到这么远（格，双方中心距；原版引信在 7 格内不会熄灭）且引信完全熄灭、攻击冷却回满，
	 * 才回去砍下一刀。引信点燃（{@code getSwellDir() > 0} 或 {@code getSwelling() > 0}）时绝不靠近。
	 */
	private static final double CREEPER_SAFE_DISTANCE = 8.5;
	/** 追击时相对目标方向的候选偏转角（度）：正前方是岩浆/深坑/墙时依次偏一点，找一个既安全又还在靠近目标的方向。 */
	private static final double[] CHASE_YAW_OFFSETS = {0, 25, -25, 50, -50, 75, -75};
	/** 判断前方格子是否安全时的前探距离（格）：要大于玩家碰撞箱半宽 0.3 + 疾跑一步的滑行距离。 */
	private static final double LOOKAHEAD = 0.8;
	/**
	 * 永远不主动交战的敌对生物：boss、飞在天上的、水里的远古守卫者，以及单下爆发/远程伤害太高、近战硬接必亏的
	 * 卫道士、猪灵蛮兵、劫掠兽、烈焰人、唤魔者（它们打过来时按“找不到攻击者的伤害”处理，见 BotController）。
	 */
	private static final Set<EntityType<?>> NEVER_FIGHT = Set.of(EntityTypes.ENDER_DRAGON, EntityTypes.WITHER,
			EntityTypes.WARDEN, EntityTypes.GHAST, EntityTypes.PHANTOM, EntityTypes.BREEZE, EntityTypes.ELDER_GUARDIAN,
			EntityTypes.VINDICATOR, EntityTypes.PIGLIN_BRUTE, EntityTypes.RAVAGER, EntityTypes.BLAZE, EntityTypes.EVOKER);

	private final InputDriver input;
	private boolean active;
	private int targetId = -1;
	private long lastProgressTick;
	private double bestDistance;
	private double lastTargetHealth;
	private double anchorX;
	private double anchorY;
	private double anchorZ;
	private double leashRadius = LEASH_RADIUS;
	/** 苦力怕目标处于“砍完一刀正在后退”阶段。 */
	private boolean creeperBackingOff;
	private String targetName = "";
	private float targetHealth;
	private float targetMaxHealth;
	/** 被放弃的目标（实体 id）→ 到这里为止（世界游戏时间 tick）都不再理它。跨战斗保留：同一只够不到的怪不会每 tick 重新开战。 */
	private final Map<Integer, Long> ignoredUntil = new HashMap<>();

	Combat(InputDriver input) {
		this.input = input;
	}

	boolean isActive() {
		return active;
	}

	/** 开始战斗并锁定第一个目标。 */
	void begin(ClientLevel level, LocalPlayer player, LivingEntity target) {
		active = true;
		anchorX = player.getX();
		anchorY = player.getY();
		anchorZ = player.getZ();
		// 远程怪可能在警戒半径外（被打后扩大搜索找到的）：追击范围按初始距离放宽一些，上限 32 格
		leashRadius = Math.max(LEASH_RADIUS, Math.min(MAX_LEASH_RADIUS, target.distanceTo(player) + LEASH_MARGIN));
		selectTarget(target, level.getGameTime());
	}

	/** 结束当前这场战斗（放弃列表保留到冷却结束）。 */
	void end() {
		active = false;
		targetId = -1;
		targetName = "";
		creeperBackingOff = false;
	}

	/** 彻底清空（任务停止/重新开始）。 */
	void reset() {
		end();
		ignoredUntil.clear();
		leashRadius = LEASH_RADIUS;
	}

	String describe() {
		return String.format(Locale.ROOT, "Fighting %s (%.1f/%.1f HP)", targetName, targetHealth, targetMaxHealth);
	}

	// ---------------------------------------------------------------- 找目标

	/**
	 * 找一个值得打的威胁：先看刚打了玩家的攻击者（可以是中立的末影人/僵尸猪灵，允许超出警戒半径一些），
	 * 否则在警戒半径内找最近的、看得见的主动型敌对生物。没有返回 null。
	 */
	LivingEntity findThreat(LocalPlayer player, ClientLevel level, int range, double attackerRange) {
		long now = level.getGameTime();
		if (ignoredUntil.size() > 16) {
			ignoredUntil.entrySet().removeIf(entry -> now >= entry.getValue());
		}
		LivingEntity attacker = player.getLastHurtByMob();
		if (attacker != null && canFight(attacker, player) && !isIgnored(attacker, now)
				&& attacker.distanceTo(player) <= attackerRange) {
			return attacker;
		}
		double r = range;
		List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(r, Math.min(r, 8.0), r),
				e -> canFight(e, player) && !isIgnored(e, now) && e.distanceToSqr(player) <= r * r && player.hasLineOfSight(e));
		LivingEntity nearest = null;
		double best = Double.MAX_VALUE;
		for (LivingEntity candidate : nearby) {
			double distance = candidate.distanceToSqr(player);
			if (distance < best) {
				best = distance;
				nearest = candidate;
			}
		}
		return nearest;
	}

	/** 能不能和这个生物打：活着的主动型敌对生物，不是永不交战的类型；中立怪只有它是当前攻击者时才打。 */
	private static boolean canFight(LivingEntity entity, LocalPlayer player) {
		if (entity == null || entity == player || !entity.isAlive() || entity.isRemoved() || entity.isSpectator()) {
			return false;
		}
		if (!(entity instanceof Enemy) || !entity.isPickable()) {
			return false;
		}
		if (NEVER_FIGHT.contains(entity.getType())) {
			return false;
		}
		if (entity instanceof NeutralMob && entity != player.getLastHurtByMob()) {
			return false;
		}
		return true;
	}

	private boolean isIgnored(LivingEntity entity, long now) {
		Long until = ignoredUntil.get(entity.getId());
		return until != null && now < until;
	}

	private void ignore(LivingEntity entity, long now) {
		ignoredUntil.put(entity.getId(), now + GIVE_UP_TICKS);
		if (targetId == entity.getId()) {
			targetId = -1;
		}
		CraftBotMod.LOGGER.info("Combat: giving up {} for {} ticks (could not reach or too far)",
				entity.getType().getDescription().getString(), GIVE_UP_TICKS);
	}

	private void selectTarget(LivingEntity target, long now) {
		targetId = target.getId();
		lastProgressTick = now;
		bestDistance = Double.MAX_VALUE;
		lastTargetHealth = target.getHealth();
		targetName = target.getType().getDescription().getString();
		targetHealth = target.getHealth();
		targetMaxHealth = target.getMaxHealth();
		creeperBackingOff = false;
	}

	private boolean withinLeash(LivingEntity entity) {
		double horizontal = Math.hypot(entity.getX() - anchorX, entity.getZ() - anchorZ);
		return horizontal <= leashRadius && Math.abs(entity.getY() - anchorY) <= LEASH_VERTICAL;
	}

	private LivingEntity resolveTarget(LocalPlayer player, ClientLevel level, long now, int range, double attackerRange) {
		LivingEntity current = targetId == -1 ? null : level.getEntity(targetId) instanceof LivingEntity living ? living : null;
		if (current != null && canFight(current, player) && withinLeash(current) && !isIgnored(current, now)) {
			return current;
		}
		LivingEntity next = findThreat(player, level, range, attackerRange);
		if (next == null || !withinLeash(next)) {
			targetId = -1;
			return null;
		}
		selectTarget(next, now);
		return next;
	}

	// ---------------------------------------------------------------- 每 tick 动作

	Status tick(Minecraft mc, LocalPlayer player, ClientLevel level, CraftBotConfig cfg) {
		long now = level.getGameTime();
		int range = cfg.fightRange + 4;
		double attackerRange = cfg.fightRange * 2.0;
		LivingEntity target = resolveTarget(player, level, now, range, attackerRange);
		if (target == null) {
			stopMoving(player);
			return Status.DONE;
		}
		if (now - lastProgressTick > TARGET_TIMEOUT_TICKS) {
			ignore(target, now);
			target = resolveTarget(player, level, now, range, attackerRange);
			if (target == null) {
				stopMoving(player);
				return Status.DONE;
			}
		}
		// 掉血或拉近距离都算有进展，进度计时清零；否则超过 TARGET_TIMEOUT_TICKS 就放弃这个目标
		float health = target.getHealth();
		double distance = target.distanceTo(player);
		if (health < lastTargetHealth - 0.01) {
			lastProgressTick = now;
			bestDistance = distance;
		} else if (distance < bestDistance - 0.5) {
			lastProgressTick = now;
			bestDistance = distance;
		}
		lastTargetHealth = health;
		targetHealth = health;
		targetMaxHealth = target.getMaxHealth();
		targetName = target.getType().getDescription().getString();

		ensureWeapon(player);
		ItemStack weapon = player.getMainHandItem();
		Aim.lookAt(player, target.getBoundingBox().getCenter());
		boolean inReach = player.isWithinAttackRange(weapon, target.getBoundingBox(), 0.0);
		boolean ready = player.getAttackStrengthScale(0.5f) >= ATTACK_READY_SCALE;
		if (target instanceof Creeper creeper) {
			// 苦力怕“打了就退”：冷却好了、够得着才砍；砍完立刻背离它跑，等引信完全熄灭（先要拉开到 7 格外）
			// 且冷却回满再回去砍下一刀；引信点燃时绝不靠近。没蓄满力、或者它已经在闪白膨胀，就先退。
			boolean priming = creeper.getSwellDir() > 0 || creeper.getSwelling(1.0f) > 0.01f;
			double creeperDistance = target.distanceTo(player);
			if (inReach && ready && !creeperBackingOff) {
				// 不先停疾跑：疾跑命中会给苦力怕额外击退，把它推得更远
				attack(mc, player, target);
				stopMoving(player);
				creeperBackingOff = true;
				return Status.FIGHTING;
			}
			if (inReach || creeperBackingOff || priming) {
				if (creeperBackingOff && !inReach && creeperDistance >= CREEPER_SAFE_DISTANCE && !priming && ready) {
					creeperBackingOff = false; // 退够了、引信灭了、冷却也好了：回去砍下一刀
				} else {
					creeperBackingOff = true;
					moveAway(input, player, level, player.getX() - target.getX(), player.getZ() - target.getZ());
					return Status.FIGHTING;
				}
			}
		}
		if (inReach) {
			stopMoving(player);
			if (!player.isUsingItem() && ready) {
				attack(mc, player, target);
			}
			return Status.FIGHTING;
		}

		// 不在攻击距离内：朝目标走（贴墙/目标在上一格就跳），正前方不安全时偏一点绕开
		double dx = target.getX() - player.getX();
		double dz = target.getZ() - player.getZ();
		double distXZ = Math.hypot(dx, dz);
		if (distXZ < 1e-4) {
			stopMoving(player);
			return Status.FIGHTING;
		}
		double yaw = chooseSafeYaw(level, player, Aim.yawDeg(dx, dz), dx, dz);
		if (Double.isNaN(yaw)) {
			stopMoving(player); // 四面都不安全：原地等它过来，等不到就按超时放弃
			return Status.FIGHTING;
		}
		player.setYRot((float) yaw);
		player.setXRot(0f);
		boolean inWater = player.isInWater();
		double dy = target.getY() - player.getY();
		boolean jump = inWater || (player.onGround() && !PathExecutor.hazardBeside(player, level)
				&& (player.horizontalCollision || (dy > 0.6 && distXZ < 2.5)));
		boolean sprint = !inWater && distXZ > 3.0 && player.getFoodData().getFoodLevel() > 6;
		input.press(true, false, false, false, jump, false, sprint);
		return Status.FIGHTING;
	}

	/** 复刻原版 Minecraft.startAttack 打实体：gameMode.attack 发 ServerboundAttackPacket 并做本地预测，再挥手 + 发 PunchPacket。 */
	private static void attack(Minecraft mc, LocalPlayer player, LivingEntity target) {
		mc.gameMode.attack(player, target);
		HandSwing.attack(player);
	}

	private void stopMoving(LocalPlayer player) {
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
	}

	/**
	 * 背离 (awayX, awayZ) 方向逃跑（苦力怕后退、低血量撤退共用）：冲刺前进，正前方是岩浆/危险方块/深坑/墙时
	 * 朝侧边偏一点找安全方向；四面都不安全就停下。速度比僵尸/苦力怕快，能拉开距离。
	 */
	static void moveAway(InputDriver input, LocalPlayer player, ClientLevel level, double awayX, double awayZ) {
		double yaw = chooseSafeYaw(level, player, Aim.yawDeg(awayX, awayZ), awayX, awayZ);
		if (Double.isNaN(yaw)) {
			input.stop();
			if (player.isSprinting()) {
				player.setSprinting(false);
			}
			return;
		}
		player.setYRot((float) yaw);
		player.setXRot(0f);
		boolean inWater = player.isInWater();
		boolean jump = inWater
				|| (player.onGround() && !PathExecutor.hazardBeside(player, level) && player.horizontalCollision);
		input.press(true, false, false, false, jump, false, !inWater);
	}

	// ---------------------------------------------------------------- 武器选择

	/** 切到快捷栏里理论每秒伤害（攻击伤害 × 攻击速度）最高的物品；空手也算一种“武器”。 */
	private static void ensureWeapon(LocalPlayer player) {
		Inventory inventory = player.getInventory();
		int current = inventory.getSelectedSlot();
		double best = weaponScore(inventory.getItem(current));
		int bestSlot = current;
		for (int slot = 0; slot < ToolSupport.HOTBAR_SIZE; slot++) {
			if (slot == current) {
				continue;
			}
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			double score = weaponScore(stack);
			if (score > best + 1e-6) {
				best = score;
				bestSlot = slot;
			}
		}
		if (bestSlot != current) {
			ToolSupport.selectSlot(player, bestSlot);
		}
	}

	/**
	 * 物品作为主手武器时的每秒理论伤害：基础 1 伤害 / 4 攻速，加上 ATTRIBUTE_MODIFIERS 里的主手攻击伤害、攻击速度修正。
	 * 剑最高（钻石剑 8×1.6=12.8），斧头单击高但慢（钻石斧 10×1=10），镐子/空手也有基础输出。
	 */
	static double weaponScore(ItemStack stack) {
		double damage = 1.0;
		double speed = 4.0;
		if (!stack.isEmpty()) {
			ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
			if (modifiers != null) {
				damage = modifiers.compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND);
				speed = modifiers.compute(Attributes.ATTACK_SPEED, 4.0, EquipmentSlot.MAINHAND);
			}
		}
		return Math.max(0.1, speed) * Math.max(0.0, damage);
	}

	// ---------------------------------------------------------------- 追击方向与安全判断

	/**
	 * 选一个既安全（前方不是岩浆/危险方块/深坑、不是两格高的墙）又还在朝目标靠近的朝向（Minecraft yaw）。
	 * 正前方（偏移 0）安全就用正前方；否则在 ±25°、±50°、±75° 里找第一个安全的；都不安全返回 NaN。
	 */
	static double chooseSafeYaw(ClientLevel level, LocalPlayer player, double targetYaw, double dx, double dz) {
		double length = Math.hypot(dx, dz);
		if (length < 1e-6) {
			return targetYaw;
		}
		for (double offset : CHASE_YAW_OFFSETS) {
			double yaw = targetYaw + offset;
			double rad = Math.toRadians(yaw);
			// Minecraft 朝向：dirX = -sin(yaw)，dirZ = cos(yaw)
			double dirX = -Math.sin(rad);
			double dirZ = Math.cos(rad);
			if (offset != 0 && (dirX * dx + dirZ * dz) / length < 0.2) {
				continue; // 偏得太多，其实在远离目标
			}
			if (chaseStepSafe(level, player, dirX, dirZ)) {
				return yaw;
			}
		}
		return Double.NaN;
	}

	/** 朝 (dirX, dirZ) 迈一步是否安全：前方格不是岩浆/危险方块，不是两格高的墙，3 格内有能站的地板或者可以游过去。 */
	private static boolean chaseStepSafe(ClientLevel level, LocalPlayer player, double dirX, double dirZ) {
		int footY = (int) Math.floor(player.getY() + 0.1);
		double nx = player.getX() + dirX * LOOKAHEAD;
		double nz = player.getZ() + dirZ * LOOKAHEAD;
		BlockPos current = new BlockPos((int) Math.floor(player.getX()), footY, (int) Math.floor(player.getZ()));
		BlockPos ahead = new BlockPos((int) Math.floor(nx), footY, (int) Math.floor(nz));
		if (ahead.equals(current)) {
			return true;
		}
		BlockPos aheadHead = ahead.above();
		BlockState feet = level.getBlockState(ahead);
		BlockState head = level.getBlockState(aheadHead);
		if (isDanger(feet) || isDanger(head)) {
			return false;
		}
		// 水：会游泳，可以过去（水面格上方要有容身空间，且再往上一格不是岩浆）
		if (isWater(feet)) {
			return head.getCollisionShape(level, aheadHead).isEmpty() && !isDanger(level.getBlockState(aheadHead.above()));
		}
		if (isWater(head)) {
			return false; // 脚在空气里、头在水里：不往这种地方钻
		}
		// 陆地：脚格被挡住只是 1 格台阶（跳上去），头格也被挡住就是墙，不硬撞
		if (!head.getCollisionShape(level, aheadHead).isEmpty()) {
			return false;
		}
		// 往下看最多 3 格：正下方是岩浆/危险方块不行；找到能站的地板（实心、非流体、非危险）就行；下面是水也行
		for (int drop = 1; drop <= 3; drop++) {
			BlockPos below = ahead.below(drop);
			BlockState belowState = level.getBlockState(below);
			if (isDanger(belowState)) {
				return false;
			}
			if (isWater(belowState)) {
				return true;
			}
			if (PathExecutor.isSupport(level, below)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isDanger(BlockState state) {
		FluidState fluid = state.getFluidState();
		if (!fluid.isEmpty() && (fluid.getType() == Fluids.LAVA || fluid.getType() == Fluids.FLOWING_LAVA)) {
			return true;
		}
		return WorldSnapshot.isHazard(state);
	}

	private static boolean isWater(BlockState state) {
		if (WorldSnapshot.isHazard(state)) {
			return false;
		}
		FluidState fluid = state.getFluidState();
		if (fluid.isEmpty()) {
			return false;
		}
		return fluid.getType() != Fluids.LAVA && fluid.getType() != Fluids.FLOWING_LAVA;
	}
}
