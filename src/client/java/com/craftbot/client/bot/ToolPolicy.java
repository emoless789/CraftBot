package com.craftbot.client.bot;

import com.craftbot.config.CraftBotConfig;

/**
 * 挖掘时的工具策略：耐久停止线（已经考虑了“允许工具用坏”）以及是否允许自动换备用工具。
 *
 * @param minDurability 工具剩余耐久比例低于该值就不用它（0 表示用到损坏为止）
 * @param toolSwitch    当前工具不够用时是否从背包里换一把备用工具进快捷栏
 */
public record ToolPolicy(double minDurability, boolean toolSwitch) {

	/** 从当前配置生成策略。 */
	public static ToolPolicy from(CraftBotConfig cfg) {
		return new ToolPolicy(cfg.effectiveMinDurabilityPercent(), cfg.toolSwitch);
	}
}
