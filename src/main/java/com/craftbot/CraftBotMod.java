package com.craftbot;

import com.craftbot.config.ConfigManager;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CraftBotMod implements ModInitializer {
	public static final String MOD_ID = "craftbot";
	public static final String VERSION = "0.1.0";
	public static final String CONFIG_FILE_NAME = "craftbot.json";

	/** 日志前缀名：模组显示名（大小写敏感），不要与全小写的模组 id 混用。 */
	public static final String LOG_NAME = "CraftBot";

	public static final Logger LOGGER = LoggerFactory.getLogger(LOG_NAME);

	private static ConfigManager configManager;

	@Override
	public void onInitialize() {
		configManager = new ConfigManager(FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE_NAME));
		configManager.load();
		LOGGER.info("CraftBot {} shared entrypoint initialized (config: {}, targets: {})",
				VERSION, configManager.path(), configManager.config().targets);
	}

	/** 全局配置管理器；{@link #onInitialize()} 之后可用。 */
	public static ConfigManager configManager() {
		if (configManager == null) {
			throw new IllegalStateException("CraftBotMod.onInitialize has not run yet");
		}
		return configManager;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
