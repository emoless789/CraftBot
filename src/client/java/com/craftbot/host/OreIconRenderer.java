package com.craftbot.host;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import org.joml.Vector4f;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 矿石图标：在游戏内用原版 GUI 物品渲染管线（{@code ItemDisplayContext.GUI} 物品模型 + 原版光照/投影）
 * 把矿石方块物品渲染成 PNG，供 Web UI 直接显示，效果与物品栏里的原版 3D 方块图标一致。
 * <p>
 * 渲染流程照搬原版 {@code GuiItemAtlas.drawToSlot}：提交物品到 {@link SubmitNodeStorage} →
 * {@link FeatureRenderDispatcher#prepareFrame} → 在自己的 {@link TextureTarget} 上开一个 RenderPass 画完 →
 * {@link #readColorWithAlpha} 回读像素（保留 alpha 的透明背景）。GPU 操作只能在客户端主线程（渲染线程）执行，
 * 而像素回读回调是作为 fence 任务在后续帧里执行的，所以 HTTP 线程通过 {@link Minecraft#submit} 调度渲染，
 * 再等待 {@link CompletableFuture} 拿到 PNG 字节。首次请求时渲染，之后按矿石 id 内存缓存。
 */
public final class OreIconRenderer {
	/** 图标边长（像素）：相当于 GUI 缩放 8 倍的 16×16 物品格，Web UI 里缩小到 20px 显示。 */
	private static final int SIZE = 128;
	/** 原版 GUI 物品的满亮度 packed light（光 15/15，天光 15/15）。 */
	private static final int FULL_BRIGHT = 0xF000F0;
	private static final long TIMEOUT_SECONDS = 5;
	/** 透明背景（ARGB 全 0），和原版物品图集槽位一致。 */
	private static final Vector4f CLEAR_COLOR = new Vector4f(0.0f, 0.0f, 0.0f, 0.0f);

	/** 矿石分组 id → 渲染图标用的原版方块（即物品栏里的“××矿”方块物品）。 */
	private static final Map<String, Block> ICON_BLOCKS = Map.of(
			"coal", Blocks.COAL_ORE,
			"iron", Blocks.IRON_ORE,
			"copper", Blocks.COPPER_ORE,
			"gold", Blocks.GOLD_ORE,
			"redstone", Blocks.REDSTONE_ORE,
			"lapis", Blocks.LAPIS_ORE,
			"diamond", Blocks.DIAMOND_ORE,
			"emerald", Blocks.EMERALD_ORE,
			"quartz", Blocks.NETHER_QUARTZ_ORE,
			"ancient_debris", Blocks.ANCIENT_DEBRIS);

	private static final Map<String, byte[]> CACHE = new ConcurrentHashMap<>();
	/** 共用的离屏目标和投影缓冲只在渲染线程懒创建；串行渲染（同一时间只有一个 RenderPass 在用它们）。 */
	private static final Object RENDER_LOCK = new Object();
	private static TextureTarget target;
	private static ProjectionMatrixBuffer projectionBuffer;

	private OreIconRenderer() {
	}

	public static boolean isKnown(String oreId) {
		return ICON_BLOCKS.containsKey(oreId);
	}

	/**
	 * 取矿石图标的 PNG 字节（可在任意线程调用；首次渲染会阻塞等待客户端渲染线程完成）。
	 */
	public static byte[] iconPng(String oreId) throws Exception {
		byte[] cached = CACHE.get(oreId);
		if (cached != null) {
			return cached;
		}
		Block block = ICON_BLOCKS.get(oreId);
		if (block == null) {
			throw new IllegalArgumentException("Unknown ore: " + oreId);
		}
		synchronized (RENDER_LOCK) {
			cached = CACHE.get(oreId);
			if (cached != null) {
				return cached;
			}
			byte[] png = render(block);
			CACHE.put(oreId, png);
			return png;
		}
	}

	private static byte[] render(Block block) throws Exception {
		CompletableFuture<byte[]> future = new CompletableFuture<>();
		Minecraft mc = Minecraft.getInstance();
		Future<?> submitted = mc.submit(() -> {
			try {
				submitRender(mc, block, future);
			} catch (Throwable throwable) {
				future.completeExceptionally(throwable);
			}
			return null;
		});
		try {
			return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof Exception exception) {
				throw exception;
			}
			throw e;
		} catch (TimeoutException e) {
			throw new IOException("Timed out rendering ore icon for " + block, e);
		} finally {
			// 渲染任务已经结束（成功/失败）时该 Future 早就完成了，这里只是避免未使用变量告警
			submitted.cancel(false);
		}
	}

	/** 在客户端主线程上：把方块物品画进离屏目标，并排一次像素回读。 */
	private static void submitRender(Minecraft mc, Block block, CompletableFuture<byte[]> future) {
		ItemStackRenderState state = new ItemStackRenderState();
		ItemStack stack = new ItemStack(block);
		mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, mc.level, mc.player, 0);
		if (state.isEmpty()) {
			throw new IllegalStateException("No item model for " + block);
		}
		if (target == null) {
			target = new TextureTarget("craftbot-ore-icon", SIZE, SIZE, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
			projectionBuffer = new ProjectionMatrixBuffer("craftbot-ore-icon");
		}

		GpuDevice device = RenderSystem.getDevice();
		device.createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), CLEAR_COLOR, target.getDepthTexture(), 0.0);

		PoseStack pose = new PoseStack();
		RenderSystem.backupProjectionMatrix();
		RenderSystem.enableScissorForRenderTypeDraws(0, 0, SIZE, SIZE);
		FeatureRenderDispatcher.PreparedFrame frame = null;
		try {
			// 与原版物品图集槽位相同的变换：物品模型单位立方体铺满整张目标，y 轴翻转
			pose.pushPose();
			pose.translate(SIZE / 2.0f, SIZE / 2.0f, 0.0f);
			pose.scale((float) SIZE, -(float) SIZE, (float) SIZE);
			Projection projection = new Projection();
			projection.setupOrtho(-1000.0f, 1000.0f, (float) SIZE, (float) SIZE, true);
			RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.ORTHOGRAPHIC);

			Lighting.Entry lighting = state.usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT;
			mc.gameRenderer.lighting().setupFor(lighting);

			SubmitNodeStorage storage = new SubmitNodeStorage();
			state.submit(pose, storage, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
			frame = mc.gameRenderer.featureRenderDispatcher().prepareFrame(storage);

			CommandEncoder encoder = device.createCommandEncoder();
			RenderPass pass = encoder.createRenderPass(() -> "craftbot-ore-icon",
					target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
			try {
				RenderSystem.bindDefaultUniforms(pass);
				FeatureRenderDispatcher.renderAllFeatures(pass, frame);
			} finally {
				pass.close();
			}
		} finally {
			if (frame != null) {
				frame.close();
			}
			RenderSystem.disableScissorForRenderTypeDraws();
			RenderSystem.restoreProjectionMatrix();
			pose.popPose();
		}

		readColorWithAlpha(target, image -> completePng(image, future));
	}

	/**
	 * 把离屏目标颜色纹理回读到 {@link NativeImage}（保留 alpha 通道），回调在 GPU 拷贝完成后的渲染线程执行。
	 * <p>
	 * 不能直接用原版 {@code Screenshot.takeScreenshot}：它在拼像素时会强行把 alpha 置为 255（{@code | 0xFF000000}），
	 * 透明背景（clear 成 0,0,0,0）会被写成不透明纯黑。这里照搬同样的 copyTextureToBuffer + map 回读流程，
	 * 但原样保留纹理里的 alpha，并同样做上下翻转。
	 */
	private static void readColorWithAlpha(RenderTarget renderTarget, Consumer<NativeImage> callback) {
		int width = renderTarget.width;
		int height = renderTarget.height;
		GpuTexture texture = renderTarget.getColorTexture();
		if (texture == null) {
			throw new IllegalStateException("Tried to read back an incomplete render target");
		}
		int blockSize = texture.getFormat().blockSize();
		GpuDevice device = RenderSystem.getDevice();
		GpuBuffer buffer = device.createBuffer(() -> "craftbot-ore-icon-readback",
				GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * blockSize);
		device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, () -> {
			try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
				NativeImage image = new NativeImage(width, height, false);
				ByteBuffer data = view.data();
				for (int y = 0; y < height; y++) {
					for (int x = 0; x < width; x++) {
						// RGBA8_UNORM 在内存里按小端读成 int 正好是 ABGR，alpha 位保持纹理原值
						int abgr = data.getInt((x + y * width) * blockSize);
						image.setPixelABGR(x, height - 1 - y, abgr);
					}
				}
				callback.accept(image);
			} finally {
				buffer.close();
			}
		}, 0);
	}

	/** 回读回调：把 NativeImage 编码成 PNG 字节交给等待中的请求线程。 */
	private static void completePng(NativeImage image, CompletableFuture<byte[]> future) {
		try {
			Path temp = Files.createTempFile("craftbot-ore-icon", ".png");
			try {
				image.writeToFile(temp);
				future.complete(Files.readAllBytes(temp));
			} finally {
				Files.deleteIfExists(temp);
				image.close();
			}
		} catch (Throwable throwable) {
			future.completeExceptionally(throwable);
		}
	}
}
