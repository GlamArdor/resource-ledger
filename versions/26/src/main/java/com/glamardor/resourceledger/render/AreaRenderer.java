package com.glamardor.resourceledger.render;

import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.storage.Storage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.feature.ShapeOutlineFeatureRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Frames in the world: yellow around each area, red around a chest in it that has never been
 * opened, green around one that has. The red ones are the point – they are what still has to be
 * walked to before the list can be trusted.
 */
public final class AreaRenderer {

	/** Chests further than this are not framed: the frame would be a speck, and there may be hundreds. */
	private static final double CHEST_RANGE = 64;

	private static final float LINE_WIDTH = 2.0f;

	private AreaRenderer() {
	}

	/**
	 * From 26.1 the world is drawn from submits: the frames are handed over as custom geometry when
	 * the frame collects them, and written when the game draws its features.
	 */
	public static void render(LevelRenderContext context) {
		LedgerConfig config = LedgerConfig.get();
		boolean anything = (config.outlineAreas && !Storage.areas().isEmpty())
				|| (config.outlines && !Storage.found().isEmpty()) || Storage.pendingCorner() != null;
		if (!anything) {
			return;
		}
		context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.lines(), AreaRenderer::draw);
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer lines) {
		LedgerConfig config = LedgerConfig.get();
		Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
		PoseStack matrices = new PoseStack();
		matrices.last().set(pose);
		matrices.translate(-camera.x, -camera.y, -camera.z);

		if (config.outlineAreas) {
			for (Storage.Area area : Storage.areas()) {
				lineBox(matrices, lines, area.box().inflate(0.01), 1.0f, 0.82f, 0.25f, 0.9f);
			}
		}
		BlockPos corner = Storage.pendingCorner();
		if (corner != null) {
			lineBox(matrices, lines, new AABB(corner).inflate(0.02), 0.3f, 0.85f, 1.0f, 1.0f);
		}
		if (config.outlines) {
			double range = CHEST_RANGE * CHEST_RANGE;
			for (Storage.Found container : Storage.found()) {
				if (container.scanned() && !config.outlineScanned) {
					continue;
				}
				BlockPos pos = container.pos();
				if (camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > range) {
					continue;
				}
				AABB box = new AABB(pos).deflate(0.04);
				if (container.scanned()) {
					lineBox(matrices, lines, box, 0.35f, 0.95f, 0.4f, 0.8f);
				} else {
					lineBox(matrices, lines, box, 1.0f, 0.25f, 0.2f, 1.0f);
				}
			}
		}
	}

	/** The twelve edges of a box, the way the old {@code renderLineBox} drew them. */
	private static void lineBox(PoseStack matrices, VertexConsumer lines, AABB box, float r, float g, float b, float a) {
		PoseStack.Pose pose = matrices.last();
		float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ;
		float x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;
		edge(pose, lines, x0, y0, z0, x1, y0, z0, r, g, b, a);
		edge(pose, lines, x0, y0, z0, x0, y1, z0, r, g, b, a);
		edge(pose, lines, x0, y0, z0, x0, y0, z1, r, g, b, a);
		edge(pose, lines, x1, y0, z0, x1, y1, z0, r, g, b, a);
		edge(pose, lines, x1, y1, z0, x0, y1, z0, r, g, b, a);
		edge(pose, lines, x0, y1, z0, x0, y1, z1, r, g, b, a);
		edge(pose, lines, x0, y1, z1, x0, y0, z1, r, g, b, a);
		edge(pose, lines, x0, y0, z1, x1, y0, z1, r, g, b, a);
		edge(pose, lines, x1, y0, z1, x1, y0, z0, r, g, b, a);
		edge(pose, lines, x0, y1, z1, x1, y1, z1, r, g, b, a);
		edge(pose, lines, x1, y0, z1, x1, y1, z1, r, g, b, a);
		edge(pose, lines, x1, y1, z0, x1, y1, z1, r, g, b, a);
	}

	private static void edge(PoseStack.Pose pose, VertexConsumer lines, float x0, float y0, float z0,
			float x1, float y1, float z1, float r, float g, float b, float a) {
		float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
		float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		dx /= length;
		dy /= length;
		dz /= length;
		lines.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setNormal(pose, dx, dy, dz).setLineWidth(LINE_WIDTH);
		lines.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, dx, dy, dz).setLineWidth(LINE_WIDTH);
	}
}
