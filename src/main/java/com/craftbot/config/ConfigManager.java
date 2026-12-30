package com.craftbot.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.craftbot.CraftBotMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/** 负责 config/craftbot.json 的读取与写回。读写失败不会抛异常，而是记录日志并退回默认值。 */
public final class ConfigManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private final Path path;
	private CraftBotConfig config = new CraftBotConfig().normalize();

	public ConfigManager(Path path) {
		this.path = path;
	}

	public Path path() {
		return path;
	}

	public synchronized CraftBotConfig config() {
		return config;
	}

	/** 替换当前配置（设置界面保存时调用）；会先 normalize，但不会自动写盘。 */
	public synchronized void replaceConfig(CraftBotConfig newConfig) {
		this.config = newConfig.normalize();
	}

	/**
	 * 读取配置。文件不存在或损坏时使用默认配置并写回文件；成功读取时只在内存里补齐默认值，
	 * 不改写用户文件（下次 {@link #save()} 才会写回全部字段）。
	 */
	public synchronized void load() {
		CraftBotConfig loaded = null;
		boolean writeBack = false;
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				JsonElement root = JsonParser.parseReader(reader);
				if (root != null && root.isJsonObject()) {
					loaded = CraftBotConfig.fromJson(root.getAsJsonObject());
				} else {
					CraftBotMod.LOGGER.warn("Config {} is not a JSON object; using defaults", path);
					writeBack = true;
				}
			} catch (Exception e) {
				CraftBotMod.LOGGER.warn("Failed to read config {}: {}; using defaults", path, e.toString());
				writeBack = true;
			}
		} else {
			CraftBotMod.LOGGER.info("Config {} not found; creating default config", path);
			writeBack = true;
		}

		config = loaded != null ? loaded : new CraftBotConfig().normalize();
		if (writeBack) {
			save();
		}
	}

	public synchronized void save() {
		try {
			Path parent = path.toAbsolutePath().getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(config.toJson(), writer);
				writer.write(System.lineSeparator());
			}
		} catch (IOException e) {
			CraftBotMod.LOGGER.error("Failed to write config {}: {}", path, e.toString());
		}
	}
}
