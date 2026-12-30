package com.craftbot.client.bot;

import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * 机器人输入驱动：机器人激活时，由它决定每 tick 的移动/跳跃/潜行/疾跑状态，
 * 通过 {@link BotInput} 注入到玩家的 {@code ClientInput} 里；未激活时玩家输入照常生效。
 */
public final class InputDriver {
	private static final Vec2 ZERO = new Vec2(0f, 0f);

	private boolean active;
	private Input keys = Input.EMPTY;
	private Vec2 move = ZERO;

	public void press(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean shift,
			boolean sprint) {
		press(forward, backward, left, right, jump, shift, sprint, 1f);
	}

	/**
	 * 同 {@link #press(boolean, boolean, boolean, boolean, boolean, boolean, boolean)}，但把移动向量整体乘上
	 * forwardScale（0..1）：相当于手柄半推摇杆。原版的输入向量长度 ≤ 1 时不归一化，所以移动加速度/速度按比例变小，
	 * 用来以小碎步缓慢挪动（例如从方块边缘慢慢蹭下去，离地时几乎不带水平速度）。
	 */
	public void press(boolean forward, boolean backward, boolean left, boolean right, boolean jump, boolean shift,
			boolean sprint, float forwardScale) {
		active = true;
		keys = new Input(forward, backward, left, right, jump, shift, sprint);
		// 与 KeyboardInput.tick() 的构造方式一致：Vec2(x = 左/右平移, y = 前/后)，斜向归一化
		float f = (forward ? 1f : 0f) - (backward ? 1f : 0f);
		float s = (left ? 1f : 0f) - (right ? 1f : 0f);
		if (f != 0f && s != 0f) {
			f *= 0.70710678f;
			s *= 0.70710678f;
		}
		float scale = Math.max(0f, Math.min(1f, forwardScale));
		f *= scale;
		s *= scale;
		move = (f == 0f && s == 0f) ? ZERO : new Vec2(s, f);
	}

	/** 松开所有按键，恢复玩家自己的输入。 */
	public void stop() {
		active = false;
		keys = Input.EMPTY;
		move = ZERO;
	}

	public boolean isActive() {
		return active;
	}

	boolean drive(BotInput input) {
		if (!active) {
			return false;
		}
		input.applyState(keys, move);
		return true;
	}
}
