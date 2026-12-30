package com.craftbot.client.render;

import java.util.List;

import com.craftbot.host.BotHost;
import com.craftbot.host.OverlayView;
import com.craftbot.host.TargetView;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

/**
 * 挖矿叠加层渲染：在世界渲染阶段读取 {@link BotHost#service()} 每 tick 生成的 {@link OverlayView} 快照，
 * 画两样东西（都走 always-on-top 置顶通道，不参与深度测试，隔着墙/地形也能看到）：
 * <ul>
 *   <li>剩余路线：从玩家脚下沿地面连到路线终点的一串绿色线条；</li>
 *   <li>目标方块：候选目标的“透视”高亮立方体（半透明绿色填充 + 绿色线框）；当前目标用更亮更粗的样式，
 *       其余目标略暗略细，仍然清晰可见。</li>
 * </ul>
 * 性能：扫描覆盖全部已加载区块时目标数量可能上万（矿石全选时尤其多），每个立方体是 6 个填充面 + 12 条棱，
 * 无上限地全部提交会让每帧的顶点/对象分配和半透明填充过绘制把帧率拖到个位数。所以每帧只在视锥内按距离
 * 挑选最近的 {@link #MAX_HIGHLIGHT_CUBES} 个目标绘制（当前目标始终绘制），筛选过程不分配对象：
 * 先用视锥点测试剔除视锥外的，再用固定大小的最大堆保留最近的若干个。
 * 这个类属于引导层（不随 /craftbot reload 重载），只在初始化时向 {@link LevelRenderEvents#COLLECT_SUBMITS} 注册一次监听，
 * 每帧通过稳定接口读取当前机器人模块的数据。
 */
public final class OverlayRenderer {
	/** 亮绿色（ARGB）：alpha 故意小于 255，让线条走半透明混合通道，不遮挡下方的地面纹理。 */
	private static final int ROUTE_COLOR = 0xE828FF6E;
	/** 当前目标高亮线框颜色（alpha < 255 → gizmo 半透明组，不写深度）。 */
	private static final int TARGET_OUTLINE_COLOR = 0xF028FF6E;
	/** 当前目标高亮填充色：低透明度绿色，隔着墙/贴着矿都能看出一个发光的立方体。 */
	private static final int TARGET_FILL_COLOR = 0x3328FF6E;
	/** 其余候选目标：同色系但略暗、略细，和当前目标区分开，又能一眼看到所有矿的位置。 */
	private static final int OTHER_OUTLINE_COLOR = 0xC028FF6E;
	private static final int OTHER_FILL_COLOR = 0x2028FF6E;
	private static final float ROUTE_LINE_WIDTH = 4.0f;
	private static final float TARGET_LINE_WIDTH = 4.0f;
	private static final float OTHER_LINE_WIDTH = 2.5f;
	/** 路线相对地面抬高的距离，避免与地面共面产生深度冲突（z-fighting）。 */
	private static final double ROUTE_LIFT = 0.06;
	/** 高亮立方体比目标方块本体略大一点，避免线框/填充和方块表面共面闪烁。 */
	private static final double TARGET_INFLATE = 0.004;
	/**
	 * 每帧最多完整绘制的“其余目标”立方体数量（不包含当前目标）。
	 * 512 个立方体约 3k 填充面 + 6k 线条，GPU 开销可以忽略；附近矿石再多也只会画最近的这些，远处的被预算裁掉。
	 */
	private static final int MAX_HIGHLIGHT_CUBES = 512;
	/** 相机到目标中心距离平方小于该值（2 格内）时直接当作可见，不做视锥测试。 */
	private static final double NEAR_ALWAYS_VISIBLE_SQ = 4.0;
	/** 距离平方小于该值（16 格内）的中心点落在视锥外时，再测 8 个角点，避免近处方块在屏幕边缘被提前剔掉。 */
	private static final double CORNER_TEST_DISTANCE_SQ = 256.0;

	private static final OverlayRenderer INSTANCE = new OverlayRenderer();

	// 每帧筛选用的固定大小最大堆（按距离平方，根节点是最远的一个）：只存下标和距离，不分配对象。仅渲染线程访问。
	private final double[] heapDist = new double[MAX_HIGHLIGHT_CUBES];
	private final int[] heapIndex = new int[MAX_HIGHLIGHT_CUBES];
	private int heapSize;

	private OverlayRenderer() {
	}

	/** 在客户端初始化时调用一次。 */
	public static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(INSTANCE::collectSubmits);
	}

	private void collectSubmits(LevelRenderContext context) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null || mc.level == null) {
			return;
		}
		OverlayView overlay = BotHost.service().overlayView();
		if (overlay == null) {
			return;
		}
		CameraRenderState camera = context.levelState().cameraRenderState;
		if (camera == null || camera.pos == null) {
			return;
		}

		List<OverlayView.Waypoint> route = overlay.route();
		if (!route.isEmpty()) {
			submitRoute(context, camera, player, route);
		}
		TargetView current = overlay.target();
		List<TargetView> targets = overlay.targets();
		if (current != null || !targets.isEmpty()) {
			submitTargetHighlights(context, camera, current, targets);
		}
	}

	/**
	 * 从玩家当前脚下位置出发，依次连接路线上的每个落脚格地面点。
	 * 走置顶通道（alwaysOnTop = true）：挖洞/穿墙的路线段就算埋在实心方块里也照样能看到。
	 */
	private static void submitRoute(LevelRenderContext context, CameraRenderState camera, LocalPlayer player,
			List<OverlayView.Waypoint> route) {
		DrawableGizmoPrimitives lines = new DrawableGizmoPrimitives();
		Vec3 from = new Vec3(player.getX(), player.getY() + ROUTE_LIFT, player.getZ());
		for (OverlayView.Waypoint point : route) {
			Vec3 to = new Vec3(point.x(), point.y() + ROUTE_LIFT, point.z());
			if (to.distanceToSqr(from) > 1.0e-6) {
				lines.addLine(from, to, ROUTE_COLOR, ROUTE_LINE_WIDTH);
			}
			from = to;
		}
		if (!lines.isEmpty()) {
			lines.submit(context.submitNodeCollector(), camera, true);
		}
	}

	/**
	 * 给候选目标画可穿透方块的透视高亮：半透明填充的立方体 + 绿色线框；当前目标更亮更粗。
	 * <p>
	 * 和 {@code submitShapeOutline(..., throughWalls=true)} 不同（那个只是推迟到地形之后画，仍然做深度测试），
	 * 这里用 {@link DrawableGizmoPrimitives#submit(net.minecraft.client.renderer.SubmitNodeCollector, CameraRenderState, boolean)}
	 * 的 {@code alwaysOnTop = true}：这一组会进入单独的置顶渲染阶段（深度缓冲清空后画），所以即使目标被石头/地形四面埋住也照样显示。
	 * 线框和填充的 alpha 都小于 255，走半透明组（不写深度），多个面/棱彼此不会互相遮挡。
	 * <p>
	 * 目标可能上万（矿石全选 + 扫描全区块），这里只挑视锥内最近的 {@link #MAX_HIGHLIGHT_CUBES} 个来画：
	 * 遍历时先做无分配的视锥点测试，再放进固定大小的最大堆保留最近的一批；堆满以后比堆顶更远的目标只做一次距离比较就跳过。
	 */
	private void submitTargetHighlights(LevelRenderContext context, CameraRenderState camera, TargetView current,
			List<TargetView> targets) {
		Frustum frustum = camera.cullFrustum;
		double camX = camera.pos.x;
		double camY = camera.pos.y;
		double camZ = camera.pos.z;
		heapSize = 0;
		int count = targets.size();
		for (int i = 0; i < count; i++) {
			TargetView target = targets.get(i);
			if (current != null && sameBlock(target, current)) {
				continue; // 当前目标在下面单独用醒目样式画一次
			}
			double dx = target.x() + 0.5 - camX;
			double dy = target.y() + 0.5 - camY;
			double dz = target.z() + 0.5 - camZ;
			double distSq = dx * dx + dy * dy + dz * dz;
			if (heapSize >= MAX_HIGHLIGHT_CUBES && distSq >= heapDist[0]) {
				continue; // 已经挑够更近的了
			}
			if (!isVisible(frustum, target, distSq)) {
				continue;
			}
			heapOffer(distSq, i);
		}

		DrawableGizmoPrimitives gizmos = new DrawableGizmoPrimitives();
		for (int i = 0; i < heapSize; i++) {
			addHighlightCube(gizmos, targets.get(heapIndex[i]), OTHER_FILL_COLOR, OTHER_OUTLINE_COLOR, OTHER_LINE_WIDTH);
		}
		if (current != null && isVisible(frustum, current, distanceSq(current, camX, camY, camZ))) {
			addHighlightCube(gizmos, current, TARGET_FILL_COLOR, TARGET_OUTLINE_COLOR, TARGET_LINE_WIDTH);
		}
		if (!gizmos.isEmpty()) {
			// true = always-on-top 置顶阶段：清空深度后绘制，任何方块都挡不住
			gizmos.submit(context.submitNodeCollector(), camera, true);
		}
	}

	private static double distanceSq(TargetView target, double camX, double camY, double camZ) {
		double dx = target.x() + 0.5 - camX;
		double dy = target.y() + 0.5 - camY;
		double dz = target.z() + 0.5 - camZ;
		return dx * dx + dy * dy + dz * dz;
	}

	private static boolean sameBlock(TargetView a, TargetView b) {
		return a.x() == b.x() && a.y() == b.y() && a.z() == b.z();
	}

	/**
	 * 目标立方体是否落在相机视锥内（不分配 AABB）：2 格内直接可见；否则测方块中心点，
	 * 中心点在外且离相机 16 格以内时再测 8 个角点。拿不到 Frustum 时保守地当作可见。
	 */
	private static boolean isVisible(Frustum frustum, TargetView target, double distSq) {
		if (frustum == null || distSq < NEAR_ALWAYS_VISIBLE_SQ) {
			return true;
		}
		double cx = target.x() + 0.5;
		double cy = target.y() + 0.5;
		double cz = target.z() + 0.5;
		if (frustum.pointInFrustum(cx, cy, cz)) {
			return true;
		}
		if (distSq > CORNER_TEST_DISTANCE_SQ) {
			return false; // 16 格外立方体在屏幕上很小，按中心点判定即可
		}
		double r = 0.5 + TARGET_INFLATE;
		for (int corner = 0; corner < 8; corner++) {
			double x = cx + ((corner & 1) == 0 ? -r : r);
			double y = cy + ((corner & 2) == 0 ? -r : r);
			double z = cz + ((corner & 4) == 0 ? -r : r);
			if (frustum.pointInFrustum(x, y, z)) {
				return true;
			}
		}
		return false;
	}

	/** 把候选放进最大堆：没满就直接插入；满了且比堆顶（当前最远的）更近就替换堆顶。 */
	private void heapOffer(double distSq, int index) {
		if (heapSize < MAX_HIGHLIGHT_CUBES) {
			int pos = heapSize++;
			while (pos > 0) {
				int parent = (pos - 1) >>> 1;
				if (heapDist[parent] >= distSq) {
					break;
				}
				heapDist[pos] = heapDist[parent];
				heapIndex[pos] = heapIndex[parent];
				pos = parent;
			}
			heapDist[pos] = distSq;
			heapIndex[pos] = index;
			return;
		}
		// 替换堆顶并向下筛
		int pos = 0;
		int half = heapSize >>> 1;
		while (pos < half) {
			int child = (pos << 1) + 1;
			int right = child + 1;
			if (right < heapSize && heapDist[right] > heapDist[child]) {
				child = right;
			}
			if (heapDist[child] <= distSq) {
				break;
			}
			heapDist[pos] = heapDist[child];
			heapIndex[pos] = heapIndex[child];
			pos = child;
		}
		heapDist[pos] = distSq;
		heapIndex[pos] = index;
	}

	/** 在目标方块周围加一个略外扩的高亮立方体：6 个半透明面 + 12 条棱。 */
	private static void addHighlightCube(DrawableGizmoPrimitives gizmos, TargetView target, int fillColor,
			int outlineColor, float lineWidth) {
		double x0 = target.x() - TARGET_INFLATE;
		double y0 = target.y() - TARGET_INFLATE;
		double z0 = target.z() - TARGET_INFLATE;
		double x1 = target.x() + 1.0 + TARGET_INFLATE;
		double y1 = target.y() + 1.0 + TARGET_INFLATE;
		double z1 = target.z() + 1.0 + TARGET_INFLATE;

		Vec3 p000 = new Vec3(x0, y0, z0);
		Vec3 p100 = new Vec3(x1, y0, z0);
		Vec3 p010 = new Vec3(x0, y1, z0);
		Vec3 p110 = new Vec3(x1, y1, z0);
		Vec3 p001 = new Vec3(x0, y0, z1);
		Vec3 p101 = new Vec3(x1, y0, z1);
		Vec3 p011 = new Vec3(x0, y1, z1);
		Vec3 p111 = new Vec3(x1, y1, z1);

		// 六个面（debugFilledBox：不剔除背面、不写深度；半透明叠加出“发光方块”的效果）
		gizmos.addQuad(p000, p100, p110, p010, fillColor); // -Z
		gizmos.addQuad(p001, p101, p111, p011, fillColor); // +Z
		gizmos.addQuad(p000, p010, p011, p001, fillColor); // -X
		gizmos.addQuad(p100, p110, p111, p101, fillColor); // +X
		gizmos.addQuad(p000, p100, p101, p001, fillColor); // -Y
		gizmos.addQuad(p010, p110, p111, p011, fillColor); // +Y
		// 十二条棱（立方体线框）
		addEdge(gizmos, outlineColor, lineWidth, p000, p100);
		addEdge(gizmos, outlineColor, lineWidth, p100, p101);
		addEdge(gizmos, outlineColor, lineWidth, p101, p001);
		addEdge(gizmos, outlineColor, lineWidth, p001, p000);
		addEdge(gizmos, outlineColor, lineWidth, p010, p110);
		addEdge(gizmos, outlineColor, lineWidth, p110, p111);
		addEdge(gizmos, outlineColor, lineWidth, p111, p011);
		addEdge(gizmos, outlineColor, lineWidth, p011, p010);
		addEdge(gizmos, outlineColor, lineWidth, p000, p010);
		addEdge(gizmos, outlineColor, lineWidth, p100, p110);
		addEdge(gizmos, outlineColor, lineWidth, p101, p111);
		addEdge(gizmos, outlineColor, lineWidth, p001, p011);
	}

	private static void addEdge(DrawableGizmoPrimitives gizmos, int color, float width, Vec3 from, Vec3 to) {
		gizmos.addLine(from, to, color, width);
	}
}
