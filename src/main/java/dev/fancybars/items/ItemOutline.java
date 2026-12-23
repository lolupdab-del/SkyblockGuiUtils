package dev.fancybars.items;

import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;

import dev.fancybars.FancyBarsMod;

/**
 * An outline that follows the shape of an item in the GUI. Minecraft draws every GUI item into a picture first and
 * then puts that picture on screen; the outline is made from that finished picture, so it fits anything that can be
 * drawn as an item: flat items, blocks, player heads and models from resource packs.
 * <p>
 * The outline is added just before its item (which puts it in the layer below) and learns which picture to use once
 * the item has been drawn.
 */
public final class ItemOutline implements GuiElementRenderState {
	/** Implemented on {@link GuiItemRenderState} by a mixin: the outline that belongs to that item. */
	public interface Holder {
		@Nullable ItemOutline fancybars$outline();
	}

	private static final VertexFormat FORMAT = VertexFormat.builder(0)
			.addAttribute("Position", GpuFormat.RGB32_FLOAT)
			.addAttribute("UV0", GpuFormat.RG32_FLOAT)
			.addAttribute("Color", GpuFormat.RGBA8_UNORM)
			.addAttribute("UV1", GpuFormat.RG16_SINT)
			.addAttribute("UV2", GpuFormat.RG16_SINT)
			.addAttribute("LineWidth", GpuFormat.R32_FLOAT)
			.build();

	private static final RenderPipeline PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
			.withLocation(FancyBarsMod.id("pipeline/item_outline"))
			.withVertexShader(FancyBarsMod.id("core/item_outline"))
			.withFragmentShader(FancyBarsMod.id("core/item_outline"))
			.withVertexBinding(0, FORMAT)
			.build());

	/** The outline waiting for its item to be added. */
	private static @Nullable ItemOutline pending;

	private final int itemX;
	private final int itemY;
	private final int color;
	private final float thickness;
	private final @Nullable ScreenRectangle scissor;
	private final ScreenRectangle bounds;

	// filled in once the item has been drawn into its picture
	private TextureSetup texture = TextureSetup.noTexture();
	private @Nullable Matrix3x2f pose;
	private int x0, y0, x1, y1;
	private float u0, u1, v0, v1;
	private int width, height;

	private ItemOutline(int itemX, int itemY, int color, float thickness, @Nullable ScreenRectangle scissor, ScreenRectangle bounds) {
		this.itemX = itemX;
		this.itemY = itemY;
		this.color = color;
		this.thickness = thickness;
		this.scissor = scissor;
		this.bounds = bounds;
	}

	public static void init() {
		// touching the class registers the pipeline early
	}

	/** Outlines the next item drawn at x, y. {@code thickness} is in GUI pixels (an item is 16 wide). */
	public static void add(GuiGraphicsExtractor graphics, int x, int y, int color, float thickness) {
		ScreenRectangle scissor = graphics.scissorStack.peek();
		ScreenRectangle bounds = new ScreenRectangle(x - 1, y - 1, 18, 18).transformMaxBounds(graphics.pose());
		if (scissor != null) bounds = scissor.intersection(bounds);
		if (bounds == null) return;
		pending = new ItemOutline(x, y, color, thickness, scissor, bounds);
		graphics.guiRenderState.addGuiElement(pending);
	}

	/** Called for every item added to the GUI: the outline made for it, if any. */
	public static @Nullable ItemOutline claim(int x, int y) {
		ItemOutline outline = pending;
		if (outline == null || outline.itemX != x || outline.itemY != y) return null;
		pending = null;
		return outline;
	}

	/** The item is drawn: its picture is the u0..v1 part of {@code view} and goes on screen at x0..y1. */
	public void resolve(GuiItemRenderState item, GpuTextureView view, int x0, int y0, int x1, int y1, float u0, float u1, float v0, float v1) {
		this.texture = TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
		this.width = view.getWidth(0);
		this.height = view.getHeight(0);
		this.x0 = x0;
		this.y0 = y0;
		this.x1 = x1;
		this.y1 = y1;
		this.u0 = u0;
		this.u1 = u1;
		this.v0 = v0;
		this.v1 = v1;
		// the item's own pose, so the outline moves along with the hotbar's pick-up animation
		this.pose = item.pose();
	}

	@Override
	public void buildVertices(VertexConsumer consumer) {
		if (pose == null) return; // the item was never drawn
		float texelsPerPixel = Math.abs(u1 - u0) * width / (x1 - x0);
		if (texelsPerPixel <= 0) return;
		// room for the outline to go past the edge of the item's box
		float pad = thickness + 1 / texelsPerPixel;
		vertex(consumer, x0 - pad, y0 - pad, texelsPerPixel);
		vertex(consumer, x0 - pad, y1 + pad, texelsPerPixel);
		vertex(consumer, x1 + pad, y1 + pad, texelsPerPixel);
		vertex(consumer, x1 + pad, y0 - pad, texelsPerPixel);
	}

	private void vertex(VertexConsumer consumer, float x, float y, float texelsPerPixel) {
		consumer.addVertexWith2DPose(pose, x, y)
				.setUv((u0 + (x - x0) / (x1 - x0) * (u1 - u0)) * width, (v0 + (y - y0) / (y1 - y0) * (v1 - v0)) * height)
				.setColor(color)
				.setUv1(Math.round(Math.min(u0, u1) * width), Math.round(Math.min(v0, v1) * height))
				.setUv2(Math.round(Math.max(u0, u1) * width), Math.round(Math.max(v0, v1) * height))
				.setLineWidth(thickness * texelsPerPixel);
	}

	@Override
	public RenderPipeline pipeline() {
		return PIPELINE;
	}

	@Override
	public TextureSetup textureSetup() {
		return texture;
	}

	@Override
	public @Nullable ScreenRectangle scissorArea() {
		return scissor;
	}

	@Override
	public ScreenRectangle bounds() {
		return bounds;
	}
}
