package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import dev.fancybars.items.RareDropEffect;

/** Rare drop animation: the drop's name and price are drawn under the item, moving and spinning with it. */
@Mixin(ScreenEffectRenderer.class)
public abstract class RareDropLabelMixin {
	@Shadow
	private ItemStack itemActivationItem;

	/** Our drops fly in a little farther away than a totem (the item's distance is the z of its first move). */
	@ModifyArg(method = "renderItemActivationAnimation", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", ordinal = 0), index = 2, require = 0)
	private float fancybars$farther(float z) {
		return RareDropEffect.labelFor(itemActivationItem) != null ? z - 0.6f : z;
	}

	@Inject(method = "renderItemActivationAnimation", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"), require = 0)
	private void fancybars$label(PoseStack pose, float partialTick, SubmitNodeCollector collector, CallbackInfo ci) {
		Component[] lines = RareDropEffect.labelFor(itemActivationItem);
		if (lines == null) return;
		Font font = Minecraft.getInstance().font;
		pose.pushPose();
		// flat items fill about half a unit (FIXED view); the text goes right under them
		pose.translate(0, -0.3f, 0);
		// the item spins: draw the text on both faces so it reads right whichever way it's turned
		for (int side = 0; side < 2; side++) {
			pose.pushPose();
			if (side == 1) pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
			float s = 1 / 50f;
			pose.scale(s, -s, s);
			float y = 0;
			for (Component line : lines) {
				FormattedCharSequence text = line.getVisualOrderText();
				collector.submitText(pose, -font.width(text) / 2f, y, text, true, Font.DisplayMode.NORMAL, 0xF000F0, 0xFFFFFFFF, 0, 0);
				y += 11;
			}
			pose.popPose();
		}
		pose.popPose();
	}
}
