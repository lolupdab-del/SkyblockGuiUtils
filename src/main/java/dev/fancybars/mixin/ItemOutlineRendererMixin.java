package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;

import dev.fancybars.items.ItemOutline;

/** Item rarity outline: hands the outline the finished picture of a normal-sized item. */
@Mixin(GuiRenderer.class)
public abstract class ItemOutlineRendererMixin {
	@Inject(method = "submitBlitFromItemAtlas", at = @At("HEAD"), require = 0)
	private void fancybars$outlineItem(GuiItemRenderState item, GuiItemAtlas.SlotView slot, CallbackInfo ci) {
		ItemOutline outline = ((ItemOutline.Holder) (Object) item).fancybars$outline();
		if (outline == null) return;
		outline.resolve(item, slot.textureView(), item.x(), item.y(), item.x() + 16, item.y() + 16, slot.u0(), slot.u1(), slot.v0(), slot.v1());
	}
}
