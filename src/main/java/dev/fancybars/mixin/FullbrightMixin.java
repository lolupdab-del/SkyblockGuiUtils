package dev.fancybars.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;

import dev.fancybars.config.FancyBarsConfig;

/**
 * Fullbright: the lightmap's ambient light is turned all the way up, so every block is lit as if in full light, and
 * darkness (Darkness effect, boss fog darkening) is taken out. Only changes how the world is drawn.
 */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class FullbrightMixin {
	@Unique
	private static final Vector3f FANCYBARS$WHITE = new Vector3f(1, 1, 1);
	@Unique
	private boolean fancybars$wasOn;

	@Inject(method = "extract", at = @At("RETURN"), require = 0)
	private void fancybars$fullbright(LightmapRenderState state, float partialTick, CallbackInfo ci) {
		boolean on = FancyBarsConfig.get().fullbright;
		// redraw the lightmap straight away when it's switched either way
		if (on != fancybars$wasOn) state.needsUpdate = true;
		fancybars$wasOn = on;
		if (!on) return;
		state.ambientColor = FANCYBARS$WHITE;
		state.darknessEffectScale = 0;
		state.bossOverlayWorldDarkening = 0;
	}
}
