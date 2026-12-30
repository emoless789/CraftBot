package com.craftbot.client.bot;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.craftbot.CraftBotMod;
import com.craftbot.config.CraftBotConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * 低血量应急（开着自动战斗时生命值低于 Min health 阈值触发）：
 * <ol>
 * <li><b>撤离</b>：附近（24 格内）有敌对生物时，背离它冲刺跑开，直到离它 16 格以上（或它不在了）；</li>
 * <li><b>回血</b>：安全后优先吃快捷栏 0..8 或副手（左手）里能吃的食物（金苹果这类随时能吃的排前面，其次营养高的），
 * 没有能吃的就等自然回血（饱食度 ≥ 6 才会回，≥ 18 回得快）；</li>
 * <li><b>恢复或放弃</b>：血量回到阈值以上返回 {@link Status#RECOVERED}（控制器恢复之前的挖矿流程）；
 * 整个流程超过 15 秒、或者既没东西吃又饿得回不了血、或者等了很久血量一点都不涨，返回 {@link Status#GAVE_UP}（以 Low health 停止）。</li>
 * </ol>
 * 撤离时用 {@link Combat#moveAway} 绕开岩浆/危险方块/深坑，速度比僵尸、苦力怕快，能拉开距离。
 */
final class Retreat {
	enum Status {
		RETREATING, RECOVERED, GAVE_UP
	}

	/** 找威胁（撤离对象）的半径（格）：不要求视线，也不挑怪的种类（boss、卫道士这些也躲）。 */
	private static final double THREAT_RADIUS = 24.0;
	/** 威胁进入这个距离才继续/开始跑（迟滞：跑开要跑到 {@link #SAFE_DISTANCE}）。 */
	private static final double FLEE_RADIUS = 12.0;
	/** 跑出这个距离才算安全，可以停下来吃东西/等回血。 */
	private static final double SAFE_DISTANCE = 16.0;
	/** 整个应急流程（撤 + 吃 + 等）最长的 tick 数，超过就放弃并以 Low health 停止。 */
	private static final int MAX_TOTAL_TICKS = 300;
	/** 安全状态下等回血：这么多 tick 血量一点没涨就放弃（慢速自然回血是 80 tick 回 1 点）。 */
	private static final int NO_GAIN_TICKS = 120;
	/** 一次进食最多等多久（原版吃东西 32 tick）。 */
	private static final int EAT_TIMEOUT_TICKS = 80;
	/** 一次应急最多吃几样东西。 */
	private static final int MAX_EATS = 3;
	/** 吃完一样东西后等这么久再吃下一样，给食物/金苹果的回复效果留出起效时间（避免一口气把苹果全吃了）。 */
	private static final int EAT_COOLDOWN_TICKS = 40;
	/** 饱食度低于这个值自然回血不会发生。 */
	private static final int MIN_FOOD_FOR_REGEN = 6;

	private final InputDriver input;
	private boolean active;
	private boolean fleeing;
	private int ticks;
	private int lastGainTick;
	private float prevHealth;
	private float health;
	private float maxHealth;
	private int eatSlot = -1;
	private int eatTicks;
	private int eatCountBefore;
	private int foodsEaten;
	private int nextEatTick;
	/**
	 * 是否由机器人自己按住了“使用键”（options.keyUse）。原版 Minecraft.handleKeybinds 每 tick 检查：
	 * 正在使用物品但使用键没按住 → 立刻 releaseUsingItem 取消进食。所以机器人吃东西时必须把使用键按住，
	 * 吃完/中止后马上松开（控制器的手动按键检测也会跳过这个由机器人自己按下的键）。
	 */
	private boolean keyUseHeld;
	/** 这次应急里试过但没能吃下去（没开始使用/超时/没被消耗）的食物槽位（快捷栏 0..8 或副手 {@link ToolSupport#OFFHAND_SLOT}）。 */
	private final Set<Integer> failedSlots = new HashSet<>();

	Retreat(InputDriver input) {
		this.input = input;
	}

	boolean isActive() {
		return active;
	}

	/** 机器人是否正按着使用键（吃东西中）。 */
	boolean isHoldingUseKey() {
		return keyUseHeld;
	}

	void begin(LocalPlayer player) {
		active = true;
		fleeing = false;
		ticks = 0;
		lastGainTick = 0;
		health = player.getHealth();
		prevHealth = health;
		maxHealth = Math.max(1f, player.getMaxHealth());
		eatSlot = -1;
		eatTicks = 0;
		foodsEaten = 0;
		nextEatTick = 0;
		failedSlots.clear();
	}

	void end(Minecraft mc) {
		active = false;
		eatSlot = -1;
		eatTicks = 0;
		if (keyUseHeld) {
			keyUseHeld = false;
			mc.options.keyUse.setDown(false);
		}
		input.stop();
	}

	String describe() {
		String what = fleeing ? "retreating" : eatSlot >= 0 ? "eating to recover" : "recovering";
		return String.format(Locale.ROOT, "Low health: %s (%.1f/%.1f HP)", what, health, maxHealth);
	}

	/**
	 * 每个客户端 tick 最开头（原版 {@code Minecraft.handleKeybinds} 之前）调用：这一口已经结束（物品被吃掉，或客户端已停止使用）
	 * 就立刻松开使用键并取消使用，免得原版以为使用键还按着自动开始下一口、或吃副手食物时 {@code startUseItem()} 先动了主手。
	 * 只松开按键/取消使用，不清 {@code eatSlot}：{@link #tick} 还要靠它记账。
	 */
	void releaseUseKeyIfFinished(Minecraft mc, LocalPlayer player) {
		if (!keyUseHeld) {
			return;
		}
		boolean finished = eatSlot < 0;
		if (!finished) {
			ItemStack stack = player.getInventory().getItem(eatSlot);
			boolean consumed = stack.isEmpty() || stack.getCount() < eatCountBefore;
			finished = consumed || !player.isUsingItem();
		}
		if (!finished) {
			return;
		}
		keyUseHeld = false;
		mc.options.keyUse.setDown(false);
		if (eatSlot >= 0 && player.isUsingItem()) {
			mc.gameMode.releaseUsingItem(player);
		}
	}

	Status tick(Minecraft mc, LocalPlayer player, ClientLevel level, CraftBotConfig cfg) {
		ticks++;
		health = player.getHealth();
		maxHealth = Math.max(1f, player.getMaxHealth());
		if (health > prevHealth + 0.01f) {
			lastGainTick = ticks; // 血量在涨（自然回血 / 食物回复 / 金苹果的再生效果）
		}
		prevHealth = health;
		float threshold = maxHealth * (float) cfg.minHealthPercent;
		if (ticks > MAX_TOTAL_TICKS) {
			releaseEating(mc, player);
			return Status.GAVE_UP;
		}

		LivingEntity threat = findThreat(player, level);
		if (fleeing) {
			if (threat == null || threat.distanceTo(player) >= SAFE_DISTANCE) {
				fleeing = false;
				lastGainTick = ticks; // 进入回血阶段：无进展计时从这里重新算
			}
		} else if (threat != null && threat.distanceTo(player) <= FLEE_RADIUS) {
			fleeing = true;
			releaseEating(mc, player); // 有怪逼近先别吃了（没吃完的不会消耗）
		}
		if (fleeing) {
			Combat.moveAway(input, player, level, player.getX() - threat.getX(), player.getZ() - threat.getZ());
			return Status.RETREATING;
		}

		// ---- 已经安全：吃 / 等回血 ----
		if (eatSlot >= 0) {
			ItemStack stack = player.getInventory().getItem(eatSlot);
			boolean consumed = stack.isEmpty() || stack.getCount() < eatCountBefore;
			if (consumed) {
				// 服务器已经吃掉了一个（这一口进到肚子里了）。如果原版因为使用键还按着又自动开始了下一口，这里立刻松开取消。
				foodsEaten++;
				nextEatTick = ticks + EAT_COOLDOWN_TICKS;
				int eatenSlot = eatSlot;
				eatSlot = -1;
				eatTicks = 0;
				if (player.isUsingItem()) {
					releaseEating(mc, player);
				} else if (keyUseHeld) {
					keyUseHeld = false;
					mc.options.keyUse.setDown(false);
				}
				CraftBotMod.LOGGER.info("Low health retreat: ate item in slot {} (health {}/{})", eatenSlot, health, maxHealth);
			} else if (player.isUsingItem()) {
				input.stop();
				eatTicks++;
				if (eatTicks <= EAT_TIMEOUT_TICKS) {
					return Status.RETREATING;
				}
				int timedOut = eatSlot;
				releaseEating(mc, player);
				failedSlots.add(timedOut);
			} else {
				// 使用被提前中止、物品没被消耗（例如服务器拒绝）
				failedSlots.add(eatSlot);
				eatSlot = -1;
				eatTicks = 0;
				if (keyUseHeld) {
					keyUseHeld = false;
					mc.options.keyUse.setDown(false);
				}
			}
		}
		if (health >= threshold) {
			return Status.RECOVERED;
		}
		if (foodsEaten < MAX_EATS && ticks >= nextEatTick) {
			int slot = findFoodSlot(player, failedSlots);
			if (slot >= 0) {
				startEating(mc, player, slot);
				return Status.RETREATING;
			}
		}
		// 没有能吃的了：只能靠自然回血（饱食度 ≥ 6 才会回）。太饿就放弃；等了一阵血量一点没涨也放弃。
		if (player.getFoodData().getFoodLevel() < MIN_FOOD_FOR_REGEN) {
			return Status.GAVE_UP;
		}
		if (ticks - lastGainTick > NO_GAIN_TICKS) {
			return Status.GAVE_UP;
		}
		return Status.RETREATING;
	}

	private void startEating(Minecraft mc, LocalPlayer player, int slot) {
		boolean offhand = slot == ToolSupport.OFFHAND_SLOT;
		if (!offhand) {
			ToolSupport.selectSlot(player, slot);
		}
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		eatSlot = slot;
		eatTicks = 0;
		ItemStack stack = player.getInventory().getItem(slot);
		eatCountBefore = stack.getCount();
		CraftBotMod.LOGGER.info("Low health retreat: eating {} ({}) at {}", stack.getHoverName().getString(),
				offhand ? "offhand" : "hotbar slot " + slot, player.blockPosition());
		// 必须同时把使用键按住：否则下一 tick 原版 handleKeybinds 会以为玩家松开了右键而取消进食
		keyUseHeld = true;
		mc.options.keyUse.setDown(true);
		mc.gameMode.useItem(player, ToolSupport.handForSlot(slot));
	}

	private void releaseEating(Minecraft mc, LocalPlayer player) {
		if (keyUseHeld) {
			keyUseHeld = false;
			mc.options.keyUse.setDown(false);
		}
		if (player.isUsingItem()) {
			mc.gameMode.releaseUsingItem(player);
		}
		if (eatSlot >= 0) {
			eatSlot = -1;
			eatTicks = 0;
		}
	}

	/** 快捷栏 0..8 与副手（左手）里现在能吃的回复物品：金苹果这类随时能吃的优先，其次营养值高的；failedSlots 里的跳过。 */
	private static int findFoodSlot(LocalPlayer player, Set<Integer> failedSlots) {
		Inventory inventory = player.getInventory();
		int bestSlot = -1;
		int bestScore = -1;
		for (int index = 0; index < ToolSupport.FOOD_SLOT_COUNT; index++) {
			int slot = ToolSupport.foodSlot(index);
			if (failedSlots.contains(slot)) {
				continue;
			}
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			FoodProperties food = stack.get(DataComponents.FOOD);
			if (food == null || !player.canEat(food.canAlwaysEat())) {
				continue;
			}
			int score = (food.canAlwaysEat() ? 100 : 0) + food.nutrition();
			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}

	/** 附近最近的敌对生物（不要求视线、不挑种类；中立怪只有它是当前攻击者时才算）。 */
	private static LivingEntity findThreat(LocalPlayer player, ClientLevel level) {
		AABB box = player.getBoundingBox().inflate(THREAT_RADIUS, 12.0, THREAT_RADIUS);
		List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class, box,
				e -> e != player && e.isAlive() && !e.isRemoved() && !e.isSpectator() && e instanceof Enemy
						&& (!(e instanceof NeutralMob) || e == player.getLastHurtByMob()));
		LivingEntity nearest = null;
		double best = Double.MAX_VALUE;
		for (LivingEntity e : nearby) {
			double d = e.distanceToSqr(player);
			if (d < best) {
				best = d;
				nearest = e;
			}
		}
		return nearest;
	}
}
