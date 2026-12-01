package dev.fancybars.hud;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.joml.Matrix3x2fStack;

import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.gui.Theme;

/** Your computer's real time (12 or 24 hour), optionally with the date. */
public final class ClockHud {
	private static final int PAD = 6;
	private static final int HEIGHT = 14;
	private static final DateTimeFormatter TIME_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
	private static final DateTimeFormatter TIME_12_SECONDS = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH);
	private static final DateTimeFormatter TIME_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
	private static final DateTimeFormatter TIME_24_SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH);
	private static final DateTimeFormatter DATE_12 = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.ENGLISH);
	private static final DateTimeFormatter DATE_24 = DateTimeFormatter.ofPattern("d/M/yyyy", Locale.ENGLISH);

	private ClockHud() {}

	public static void init() {
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.HOTBAR, FancyBarsMod.id("clock"), (graphics, tickCounter) -> {
			Minecraft mc = Minecraft.getInstance();
			if (FancyBarsConfig.get().clockEnabled && mc.player != null && dev.fancybars.util.HudVisibility.allowed()) render(graphics);
		});
	}

	public static Component text() {
		FancyBarsConfig c = FancyBarsConfig.get();
		LocalDateTime now = LocalDateTime.now();
		int value = c.clockTextColor & 0xFFFFFF;
		int label = Theme.lerpColor(0xFF000000 | value, 0xFF000000 | (c.clockBackground ? c.clockBackgroundColor : 0x000000), 0.45f) & 0xFFFFFF;
		DateTimeFormatter time = c.clock24h ? (c.clockSeconds ? TIME_24_SECONDS : TIME_24) : (c.clockSeconds ? TIME_12_SECONDS : TIME_12);
		MutableComponent out = Component.literal(now.format(time)).withColor(value);
		if (c.clockShowDate) {
			out.append(Component.literal("   "));
			out.append(Component.literal(now.format(c.clock24h ? DATE_24 : DATE_12)).withColor(label));
		}
		return Theme.bold(out);
	}

	public static int[] size() {
		return new int[]{Minecraft.getInstance().font.width(text()) + PAD * 2, HEIGHT};
	}

	public static float[] position(int screenW, int screenH) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (c.clockX < 0 || c.clockY < 0) return new float[]{screenW - size()[0] * c.clockScale - 6, 6};
		return new float[]{c.clockX * screenW, c.clockY * screenH};
	}

	public static void render(GuiGraphicsExtractor graphics) {
		float[] pos = position(graphics.guiWidth(), graphics.guiHeight());
		renderAt(graphics, pos[0], pos[1], FancyBarsConfig.get().clockScale, 1);
	}

	public static void renderAt(GuiGraphicsExtractor graphics, float x, float y, float scale, float alpha) {
		FancyBarsConfig c = FancyBarsConfig.get();
		Font font = Minecraft.getInstance().font;
		int a = Math.round(alpha * 255);
		int[] size = size();
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		if (c.clockBackground) {
			int bgAlpha = Math.round(a * Math.clamp(c.clockBackgroundOpacity, 0, 1));
			Theme.roundedRect(graphics, 0, 0, size[0], size[1], 4, bgAlpha << 24 | c.clockBackgroundColor & 0xFFFFFF);
			if (c.hudBorders) Theme.border(graphics, 0, 0, size[0], size[1], 4, Theme.hudLine(), a);
		}
		Theme.boldInBox(graphics, font, text(), PAD, 0, size[1], a << 24 | 0xFFFFFF);
		pose.popMatrix();
	}
}
