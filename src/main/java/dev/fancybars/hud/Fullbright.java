package dev.fancybars.hud;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;

import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.protection.ItemProtection;

/** Fullbright's keybind (unbound by default): toggles it and says so above the hotbar. The lighting is in FullbrightMixin. */
public final class Fullbright {
	private static KeyMapping key;

	private Fullbright() {}

	public static void init() {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.fancybars.fullbright", InputConstants.UNKNOWN.getValue(), ItemProtection.KEY_CATEGORY));
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (key.consumeClick()) {
				FancyBarsConfig config = FancyBarsConfig.get();
				config.fullbright = !config.fullbright;
				FancyBarsConfig.save();
				if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("Fullbright ")
						.append(config.fullbright ? Component.literal("on").withStyle(ChatFormatting.GREEN) : Component.literal("off").withStyle(ChatFormatting.RED)));
			}
		});
	}
}
