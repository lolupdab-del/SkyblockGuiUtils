package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.minecraft.client.renderer.rendertype.TextureTransform;

import dev.fancybars.items.GlintCustomizer;

/** Glint customizer: how fast the enchant glint scrolls and how big its pattern is. */
@Mixin(TextureTransform.class)
public class GlintTransformMixin {
	@ModifyVariable(method = "setupGlintTexturing", at = @At("STORE"), ordinal = 0, require = 0)
	private static long fancybars$glintSpeed(long time) {
		double speed = GlintCustomizer.speed();
		return speed == 1 ? time : (long) (time * speed);
	}

	@ModifyArg(method = "setupGlintTexturing", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;scale(F)Lorg/joml/Matrix4f;"), require = 0)
	private static float fancybars$glintSize(float scale) {
		return scale / GlintCustomizer.size();
	}
}
