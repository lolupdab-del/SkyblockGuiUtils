package dev.fancybars.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;

import dev.fancybars.items.EtherwarpSound;

/** Swaps Hypixel's etherwarp sound for the one picked in Etherwarp Sound. */
@Mixin(ClientPacketListener.class)
public abstract class EtherwarpSoundMixin {
	@Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true, require = 0)
	private void fancybars$etherwarpSound(ClientboundSoundPacket packet, CallbackInfo ci) {
		if (EtherwarpSound.onSoundPacket(packet)) ci.cancel();
	}
}
