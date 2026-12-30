package com.craftbot.host;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;

import com.craftbot.CraftBotMod;
import com.craftbot.config.ConfigManager;

/**
 * 机器人模块宿主：持有当前的 {@link BotService}，并支持用新的类加载器把机器人整套类重新加载一遍（热更新）。
 * <p>
 * 分工：引导层（{@code com.craftbot.CraftBotMod}、{@code com.craftbot.client.CraftBotClient}、{@code com.craftbot.host.*}、
 * 配置/矿石目录、{@code BotInput}/{@code InputDriver}/{@code BotState}、{@code client.render} 渲染层）始终由游戏原来的类加载器加载，不会重载；
 * 其它 {@code com.craftbot.*} 类（机器人控制器、A* 寻路、世界快照、设置界面等）由 {@link ReloadableClassLoader} 子优先加载。
 * 重新编译后执行 {@code /craftbot reload} 就会新建一个子类加载器、从最新的 class 文件重新实例化机器人，不需要重启游戏。
 */
public final class BotHost {
	private static final String CONTROLLER_CLASS = "com.craftbot.client.bot.BotController";

	/** 始终走父（原游戏）类加载器的名字/包：引导层与跨加载器共享的类型。 */
	private static final String[] PARENT_ONLY_EXACT = {
			"com.craftbot.CraftBotMod",
			"com.craftbot.client.CraftBotClient",
			"com.craftbot.client.bot.BotInput",
			"com.craftbot.client.bot.InputDriver",
			"com.craftbot.client.bot.BotState",
	};
	private static final String[] PARENT_ONLY_PACKAGES = {
			"com.craftbot.config.",
			"com.craftbot.ore.",
			"com.craftbot.host.",
			"com.craftbot.client.render.",
	};

	/** volatile：渲染线程每帧读取，热重载在主线程整体替换。 */
	private static volatile BotService service;
	private static ReloadableClassLoader loader;

	private BotHost() {
	}

	/** 客户端初始化时调用一次：用子类加载器创建机器人模块。 */
	public static synchronized void init() {
		if (service != null) {
			return;
		}
		List<URL> urls = classpathUrls();
		try {
			install(new ReloadableClassLoader(urls, BotHost.class.getClassLoader()), urls);
		} catch (Exception e) {
			throw new IllegalStateException("Failed to initialize craftbot bot module", e);
		}
	}

	/** 当前机器人模块。 */
	public static BotService service() {
		BotService current = service;
		if (current == null) {
			throw new IllegalStateException("BotHost.init has not run yet (CraftBotClient not initialized)");
		}
		return current;
	}

	/**
	 * 热重载：从最新的 class 文件新建子类加载器并实例化机器人模块，旧的模块会先停止并卸载。
	 *
	 * @return 本次加载的 class 位置说明（给命令反馈用）
	 */
	public static synchronized String reload() throws Exception {
		List<URL> urls = classpathUrls();
		install(new ReloadableClassLoader(urls, BotHost.class.getClassLoader()), urls);
		StringBuilder sb = new StringBuilder();
		for (URL url : urls) {
			if (sb.length() > 0) {
				sb.append(", ");
			}
			sb.append(url.getPath());
		}
		return sb.toString();
	}

	private static void install(ReloadableClassLoader newLoader, List<URL> urls) throws Exception {
		BotService fresh;
		try {
			Class<?> controller = Class.forName(CONTROLLER_CLASS, true, newLoader);
			fresh = (BotService) controller.getConstructor(ConfigManager.class).newInstance(CraftBotMod.configManager());
		} catch (Exception e) {
			try {
				newLoader.close();
			} catch (IOException ignored) {
			}
			throw e;
		}
		BotService old = service;
		ReloadableClassLoader oldLoader = loader;
		service = fresh;
		loader = newLoader;
		if (old != null) {
			try {
				old.dispose();
			} catch (Throwable t) {
				CraftBotMod.LOGGER.warn("Disposing previous craftbot module failed", t);
			}
		}
		if (oldLoader != null) {
			try {
				oldLoader.close();
			} catch (IOException ignored) {
			}
		}
		CraftBotMod.LOGGER.info("CraftBot bot module loaded ({} class location(s)): {}", urls.size(), urls);
	}

	/**
	 * 机器人类文件位置：开发环境是 build/classes/java/main（及同级的 client）和 build/resources/*；
	 * 打包运行时是模组 jar 自身。
	 */
	private static List<URL> classpathUrls() {
		List<URL> urls = new ArrayList<>();
		try {
			CodeSource source = CraftBotMod.class.getProtectionDomain().getCodeSource();
			URL location = source == null ? null : source.getLocation();
			if (location == null) {
				throw new IllegalStateException("CraftBotMod has no code source location");
			}
			Path path = Path.of(location.toURI());
			if (Files.isDirectory(path)) {
				// 开发环境：<build>/classes/java/main
				addIfDirectory(urls, path);
				Path javaDir = path.getParent(); // <build>/classes/java
				if (javaDir != null) {
					addIfDirectory(urls, javaDir.resolve("client"));
					Path classesDir = javaDir.getParent(); // <build>/classes
					Path buildDir = classesDir == null ? null : classesDir.getParent(); // <build>
					if (buildDir != null) {
						addIfDirectory(urls, buildDir.resolve("resources").resolve("main"));
						addIfDirectory(urls, buildDir.resolve("resources").resolve("client"));
					}
				}
			} else {
				// 打包环境：模组 jar
				urls.add(location);
			}
		} catch (RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new IllegalStateException("Cannot locate craftbot class files", e);
		}
		if (urls.isEmpty()) {
			throw new IllegalStateException("No craftbot class location found");
		}
		return urls;
	}

	private static void addIfDirectory(List<URL> urls, Path directory) throws IOException {
		if (Files.isDirectory(directory)) {
			urls.add(directory.toUri().toURL());
		}
	}

	/** 对可重载的 {@code com.craftbot.*} 类子优先（每次重载都是全新的类），其余全部交给父加载器（游戏类）。 */
	private static final class ReloadableClassLoader extends URLClassLoader {
		ReloadableClassLoader(URL[] urls, ClassLoader parent) {
			super(urls, parent);
		}

		ReloadableClassLoader(List<URL> urls, ClassLoader parent) {
			this(urls.toArray(new URL[0]), parent);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded == null) {
					if (isReloadable(name)) {
						try {
							loaded = findClass(name);
						} catch (ClassNotFoundException e) {
							// 子加载器没有这个类文件：退回父加载器
						}
					}
					if (loaded == null) {
						loaded = super.loadClass(name, false);
					}
				}
				if (resolve) {
					resolveClass(loaded);
				}
				return loaded;
			}
		}

		private static boolean isReloadable(String name) {
			if (!name.startsWith("com.craftbot.")) {
				return false;
			}
			for (String exact : PARENT_ONLY_EXACT) {
				if (name.equals(exact) || name.startsWith(exact + "$")) {
					return false;
				}
			}
			for (String pkg : PARENT_ONLY_PACKAGES) {
				if (name.startsWith(pkg)) {
					return false;
				}
			}
			return true;
		}
	}
}
