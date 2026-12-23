package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.EffectsInInventory;

import dev.fancybars.config.FancyBarsConfig;

/**
 * Hide Inventory Effects: no potion effect list beside the inventory. Only the drawing is skipped: canSeeEffects still
 * answers as normal, otherwise the HUD would show its own effect icons in the corner while the inventory is open.
 */
@Mixin(EffectsInInventory.class)
public abstract class InventoryEffectsMixin {
	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void fancybars$hideEffects(GuiGraphicsExtractor graphics, int mouseX, int mouseY, CallbackInfo ci) {
		if (FancyBarsConfig.get().hideInventoryEffects) ci.cancel();
	}
}
