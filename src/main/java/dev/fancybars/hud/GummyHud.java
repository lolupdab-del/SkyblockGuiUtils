package dev.fancybars.hud;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.joml.Matrix3x2fStack;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;
import dev.fancybars.util.gui.Theme;

/**
 * Gummy timer: how long is left on Smoldering Polarization (from a Re-heated Gummy Polar Bear), with the gummy bear's
 * head on the left. Starts at an hour when you eat one, is corrected whenever /effects is open, and like Hypixel's
 * effects it only counts down while you're on SkyBlock. The time left is saved, so it survives restarts.
 */
public final class GummyHud {
	/** "You ate a Re-heated Gummy Polar Bear!" (and the Perma-Jelled Garlic-Flavored one). */
	private static final Pattern ATE = Pattern.compile("^You ate an? (?:.* )?Re-[Hh]eated Gummy Polar Bear!$");
	private static final Pattern REMAINING = Pattern.compile("^Remaining: (.+)$");
	private static final long DURATION_MS = 60 * 60_000L;
	/** How long "Expired" stays up after it runs out. */
	private static final long EXPIRED_SHOW_MS = 60_000L;
	private static final String BEAR_HASH = "4306587ec38c2446d389a581e0691556fa58fce0a02d0846d23fd68e3656a249";
	private static final int ICON = 16;
	private static final int PAD = 4;

	private static long remainingMs;
	private static long expiredAt;
	private static long lastTick;
	private static long lastSave;
	private static boolean loaded;
	private static boolean dirty;
	private static ItemStack bear;

	private GummyHud() {}

	public static void init() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			String text = ChatFormatting.stripFormatting(message.getString());
			if (text != null && ATE.matcher(text.strip()).matches()) set(DURATION_MS);
		});
		dev.fancybars.util.Perf.onTick("Tick GummyHud", mc -> {
			if (!loaded) load();
			long now = System.currentTimeMillis();
			long step = lastTick == 0 ? 0 : Math.min(now - lastTick, 5_000);
			lastTick = now;
			if (remainingMs > 0 && mc.player != null && SkyblockLocation.isOnSkyblock()) {
				remainingMs -= step;
				if (remainingMs <= 0) {
					remainingMs = 0;
					expiredAt = now;
				}
				dirty = true;
			}
			if (mc.gui.screen() instanceof AbstractContainerScreen<?> screen && screen.getTitle().getString().contains("Active Effects")) readEffects(screen);
			if (dirty && now - lastSave > 15_000) save();
		});
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.HOTBAR, FancyBarsMod.id("gummy_timer"), (graphics, delta) -> {
			Minecraft mc = Minecraft.getInstance();
			if (!FancyBarsConfig.get().gummyEnabled || mc.player == null || !SkyblockLocation.isOnSkyblock() || !dev.fancybars.util.HudVisibility.allowed()) return;
			boolean expired = remainingMs <= 0 && expiredAt != 0 && System.currentTimeMillis() - expiredAt < EXPIRED_SHOW_MS;
			if (remainingMs <= 0 && !expired) return;
			float[] pos = position(graphics.guiWidth(), graphics.guiHeight());
			renderAt(graphics, pos[0], pos[1], FancyBarsConfig.get().gummyScale, 1, false);
		});
	}

	private static void set(long ms) {
		remainingMs = Math.max(0, ms);
		if (remainingMs > 0) expiredAt = 0;
		dirty = true;
		save();
	}

	/** /effects: "Smoldering Polarization I" with "Remaining: 52:13" in its lore. */
	private static void readEffects(AbstractContainerScreen<?> screen) {
		for (Slot slot : screen.getMenu().slots) {
			if (slot.container == Minecraft.getInstance().player.getInventory()) continue;
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) continue;
			String name = ChatFormatting.stripFormatting(stack.getHoverName().getString());
			if (name == null || !name.strip().startsWith("Smoldering Polarization")) continue;
			ItemLore lore = stack.get(DataComponents.LORE);
			if (lore == null) return;
			for (Component line : lore.lines()) {
				String plain = ChatFormatting.stripFormatting(line.getString());
				Matcher m = plain == null ? null : REMAINING.matcher(plain.strip());
				if (m == null || !m.matches()) continue;
				long ms = parseDuration(m.group(1));
				// only correct it when it's off by more than a few seconds, so the timer doesn't jitter
				if (ms > 0 && Math.abs(ms - remainingMs) > 3_000) set(ms);
				return;
			}
			return;
		}
	}

	/** "1:00:00", "52:13", "52m 13s", "1h 2m" → milliseconds, or -1. */
	static long parseDuration(String text) {
		String t = text.strip();
		if (t.matches("\\d+(:\\d{1,2}){1,2}")) {
			long total = 0;
			for (String part : t.split(":")) total = total * 60 + Long.parseLong(part);
			return total * 1000;
		}
		Matcher m = Pattern.compile("(\\d+)\\s*([hms])").matcher(t);
		long total = 0;
		boolean any = false;
		while (m.find()) {
			any = true;
			long n = Long.parseLong(m.group(1));
			total += switch (m.group(2)) {
				case "h" -> n * 3600;
				case "m" -> n * 60;
				default -> n;
			};
		}
		return any ? total * 1000 : -1;
	}

	// ---------------------------------------------------------------- drawing

	private static String timeText(long ms) {
		long s = (ms + 999) / 1000;
		long h = s / 3600, m = s / 60 % 60, sec = s % 60;
		return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
	}

	private static Component line(boolean sample) {
		long ms = sample && remainingMs <= 0 ? 42 * 60_000L + 17_000 : remainingMs;
		Component label = Component.literal("Gummy ").withStyle(ChatFormatting.GOLD);
		if (ms <= 0) return label.copy().append(Component.literal("Expired").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
		ChatFormatting color = ms <= 60_000 ? ChatFormatting.RED : ms <= 5 * 60_000 ? ChatFormatting.YELLOW : ChatFormatting.WHITE;
		return label.copy().append(Component.literal(timeText(ms)).withStyle(color));
	}

	public static int[] size(boolean sample) {
		Font font = Minecraft.getInstance().font;
		// sized for the widest time so the box doesn't twitch as digits change
		int text = Math.max(font.width(line(sample)), font.width("Gummy 0:00:00"));
		return new int[]{PAD + ICON + 3 + text + PAD, ICON + PAD * 2 - 2};
	}

	public static float[] position(int screenW, int screenH) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (c.gummyX < 0 || c.gummyY < 0) return new float[]{6, screenH * 0.25f + 44};
		return new float[]{c.gummyX * screenW, c.gummyY * screenH};
	}

	public static void renderAt(GuiGraphicsExtractor graphics, float x, float y, float scale, float alpha, boolean sample) {
		Minecraft mc = Minecraft.getInstance();
		int a = Math.round(alpha * 255);
		int[] size = size(sample);
		if (bear == null) bear = dev.fancybars.items.RareDropEffect.head(BEAR_HASH);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		if (FancyBarsConfig.get().gummyBackground) Theme.hudPanel(graphics, 0, 0, size[0], size[1], 4, 0.85f, a);
		float iy = (size[1] - ICON) / 2f;
		dev.fancybars.util.gui.SharpItem.draw(graphics, bear, PAD, iy, ICON);
		pose.pushMatrix();
		pose.translate(PAD + ICON + 3, (size[1] - 8) / 2f);
		graphics.text(mc.font, line(sample), 0, 0, a << 24 | 0xFFFFFF, true);
		pose.popMatrix();
		pose.popMatrix();
	}

	// ---------------------------------------------------------------- saving

	private static Path file() {
		return FancyBarsMod.CONFIG_DIR.resolve("gummy.txt");
	}

	private static void load() {
		loaded = true;
		try {
			if (Files.exists(file())) remainingMs = Math.max(0, Long.parseLong(Files.readString(file()).strip()));
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Couldn't read gummy timer", e);
		}
	}

	private static void save() {
		lastSave = System.currentTimeMillis();
		dirty = false;
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), Long.toString(remainingMs));
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Couldn't save gummy timer", e);
		}
	}
}
