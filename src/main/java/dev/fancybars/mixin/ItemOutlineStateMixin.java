package dev.fancybars.mixin;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.state.gui.GuiItemRenderState;

import dev.fancybars.items.ItemOutline;

/** Item rarity outline: remembers which outline belongs to which GUI item. */
@Mixin(GuiItemRenderState.class)
public abstract class ItemOutlineStateMixin implements ItemOutline.Holder {
	@Unique
	private @Nullable ItemOutline fancybars$outline;

	@Inject(method = "<init>", at = @At("RETURN"), require = 0)
	private void fancybars$claimOutline(CallbackInfo ci) {
		GuiItemRenderState self = (GuiItemRenderState) (Object) this;
		fancybars$outline = ItemOutline.claim(self.x(), self.y());
	}

	@Override
	public @Nullable ItemOutline fancybars$outline() {
		return fancybars$outline;
	}
}
