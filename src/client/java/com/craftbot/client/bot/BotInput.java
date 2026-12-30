package com.craftbot.client.bot;

import java.util.function.Supplier;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * 替换到 {@code LocalPlayer.input} 上的输入包装器（26.3 中 {@code LocalPlayer.tick()} 会调用 {@code input.tick()}）。
 * 机器人驾驶时用 {@link InputDriver} 的状态；否则原样委托给原版 {@code KeyboardInput}。
 * 驱动源通过 {@link Supplier} 获取而不是固定引用：热重载后机器人模块会换新的 {@link InputDriver}，
 * 这个包装器不用重新安装也能切到新模块的驱动。
 */
public final class BotInput extends ClientInput {
	private final ClientInput vanilla;
	private final Supplier<InputDriver> driver;

	public BotInput(ClientInput vanilla, Supplier<InputDriver> driver) {
		this.vanilla = vanilla;
		this.driver = driver;
	}

	@Override
	public void tick() {
		InputDriver current = driver.get();
		if (current == null || !current.drive(this)) {
			vanilla.tick();
			this.keyPresses = vanilla.keyPresses;
			this.moveVector = vanilla.getMoveVector();
		}
	}

	void applyState(Input keys, Vec2 move) {
		this.keyPresses = keys;
		this.moveVector = move;
	}

	public ClientInput vanilla() {
		return vanilla;
	}
}
