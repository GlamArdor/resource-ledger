package com.glamardor.resourceledger.render;

import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.storage.Storage;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexRendering;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Frames in the world: yellow around each area, red around a chest in it that has never been
 * opened, green around one that has. The red ones are the point – they are what still has to be
 * walked to before the list can be trusted.
 */
public final class AreaRenderer {

	/** Chests further than this are not framed: the frame would be a speck, and there may be hundreds. */
	private static final double CHEST_RANGE = 64;

	private AreaRenderer() {
	}

	public static void render(WorldRenderContext context) {
		LedgerConfig config = LedgerConfig.get();
		VertexConsumerProvider consumers = context.consumers();
		MatrixStack matrices = context.matrixStack();
		if (consumers == null || matrices == null) {
			return;
		}
		boolean anything = (config.outlineAreas && !Storage.areas().isEmpty())
				|| (config.outlines && !Storage.found().isEmpty()) || Storage.pendingCorner() != null;
		if (!anything) {
			return;
		}
		Vec3d camera = context.camera().getPos();
		VertexConsumer lines = consumers.getBuffer(RenderLayer.getLines());
		matrices.push();
		matrices.translate(-camera.x, -camera.y, -camera.z);

		if (config.outlineAreas) {
			for (Storage.Area area : Storage.areas()) {
				VertexRendering.drawBox(matrices, lines, area.box().expand(0.01), 1.0f, 0.82f, 0.25f, 0.9f);
			}
		}
		BlockPos corner = Storage.pendingCorner();
		if (corner != null) {
			VertexRendering.drawBox(matrices, lines, new Box(corner).expand(0.02), 0.3f, 0.85f, 1.0f, 1.0f);
		}
		if (config.outlines) {
			double range = CHEST_RANGE * CHEST_RANGE;
			for (Storage.Found container : Storage.found()) {
				if (container.scanned() && !config.outlineScanned) {
					continue;
				}
				BlockPos pos = container.pos();
				if (camera.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > range) {
					continue;
				}
				Box box = new Box(pos).contract(0.04);
				if (container.scanned()) {
					VertexRendering.drawBox(matrices, lines, box, 0.35f, 0.95f, 0.4f, 0.8f);
				} else {
					VertexRendering.drawBox(matrices, lines, box, 1.0f, 0.25f, 0.2f, 1.0f);
				}
			}
		}
		matrices.pop();
	}
}
