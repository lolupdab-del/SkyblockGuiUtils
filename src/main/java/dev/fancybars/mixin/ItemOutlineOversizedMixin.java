package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.render.pip.OversizedItemRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.OversizedItemRenderState;

import dev.fancybars.items.ItemOutline;

/** Item rarity outline: the same for models bigger than their slot (resource packs), which get a picture of their own. */
@Mixin(OversizedItemRenderer.class)
public abstract class ItemOutlineOversizedMixin {
	@Inject(method = "blitTexture(Lnet/minecraft/client/renderer/state/gui/pip/OversizedItemRenderState;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;)V", at = @At("HEAD"), require = 0)
	private void fancybars$outlineItem(OversizedItemRenderState state, GuiRenderState gui, CallbackInfo ci) {
		ItemOutline outline = ((ItemOutline.Holder) (Object) state.guiItemRenderState()).fancybars$outline();
		if (outline == null) return;
		// same corners as the vanilla blit (this kind of picture is upside down)
		outline.resolve(state.guiItemRenderState(), ((PictureInPictureRenderer<?>) (Object) this).textureView, state.x0(), state.y0(), state.x1(), state.y1(), 0, 1, 1, 0);
	}
}
