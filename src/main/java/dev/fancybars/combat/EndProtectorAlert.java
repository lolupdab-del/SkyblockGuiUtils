package dev.fancybars.combat;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;

/**
 * End Stone Protector alert (The End): a heads-up when the tab list says the protector is Awakening (about to reach
 * stage 5), then a big alert and a 20 second countdown when it starts rising (it spawns 20 seconds after Hypixel's
 * "ground begins to shake" message, as in Devonian).
 */
public final class EndProtectorAlert {
	private static final String RISING = "The ground begins to shake as an End Stone Protector rises from below!";
	private static final Pattern STAGE = Pattern.compile("^Protector: (\\w+)$");
	private static final long SPAWN_MS = 20_000;

	private static long spawnAt;
	private static String lastStage = "";

	private EndProtectorAlert() {}

	public static void init() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay || !FancyBarsConfig.get().endProtectorAlert || !inTheEnd()) return;
			String text = ChatFormatting.stripFormatting(message.getString());
			if (text != null && text.strip().equals(RISING)) rising();
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.level == null || mc.level.getGameTime() % 20 != 0) return;
			if (!FancyBarsConfig.get().endProtectorAlert || !inTheEnd()) {
				lastStage = "";
				return;
			}
			String stage = stage(mc);
			if (stage == null || stage.equals(lastStage)) return;
			boolean wasKnown = !lastStage.isEmpty();
			lastStage = stage;
			if (wasKnown && stage.equals("Awakening")) {
				title(Component.literal("Protector Awakening").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD),
						Component.literal("one more stage until it spawns").withStyle(ChatFormatting.GRAY));
				mc.player.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1, 1.5f);
			}
		});
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.CHAT, FancyBarsMod.id("end_protector"), (graphics, delta) -> render(graphics));
	}

	private static void rising() {
		Minecraft mc = Minecraft.getInstance();
		spawnAt = System.currentTimeMillis() + SPAWN_MS;
		title(Component.literal("END STONE PROTECTOR").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
				Component.literal("spawning in 20 seconds").withStyle(ChatFormatting.GOLD));
		if (mc.player != null) mc.player.playSound(SoundEvents.ANVIL_LAND, 1, 1);
	}

	private static void title(Component title, Component subtitle) {
		var hud = Minecraft.getInstance().gui.hud;
		hud.setTimes(5, 50, 15);
		hud.setTitle(title);
		hud.setSubtitle(subtitle);
	}

	/** "Protector in 12.3s" under the crosshair until it spawns. */
	private static void render(GuiGraphicsExtractor graphics) {
		long left = spawnAt - System.currentTimeMillis();
		if (left <= 0) return;
		if (!FancyBarsConfig.get().endProtectorAlert || !inTheEnd()) {
			spawnAt = 0;
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Component text = Component.literal("Protector in ").withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal(String.format(Locale.ROOT, "%.1fs", left / 1000.0)).withStyle(left <= 5000 ? ChatFormatting.RED : ChatFormatting.WHITE, ChatFormatting.BOLD));
		int x = graphics.guiWidth() / 2, y = graphics.guiHeight() / 2 + 18;
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(1.5f, 1.5f);
		graphics.centeredText(mc.font, text, 0, 0, 0xFFFFFFFF);
		pose.popMatrix();
	}

	/** The protector's stage from the tab list ("Resting", "Dormant" … "Awakening", "Summoned"), or null. */
	private static String stage(Minecraft mc) {
		if (mc.getConnection() == null) return null;
		for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
			if (info.getTabListDisplayName() == null) continue;
			String line = ChatFormatting.stripFormatting(info.getTabListDisplayName().getString());
			if (line == null) continue;
			Matcher m = STAGE.matcher(line.strip());
			if (m.matches()) return m.group(1);
		}
		return null;
	}

	private static boolean inTheEnd() {
		return SkyblockLocation.isOnSkyblock() && "combat_3".equals(SkyblockLocation.mode());
	}
}
