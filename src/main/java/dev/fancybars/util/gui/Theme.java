package dev.fancybars.util.gui;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import dev.fancybars.FancyBarsMod;

/**
 * Fancy Bars UI theme. Everything is drawn from high-resolution anti-aliased textures (rounded rectangles,
 * outlines, circles, shadows) and the Geist TrueType font, so nothing is aligned to the chunky GUI pixel grid.
 */
public final class Theme {
	// Surfaces (dark navy-grey, like modern mod menus)
	public static final int BACKDROP = 0x66000000;
	public static final int PANEL = 0xEE271A1F;
	public static final int PANEL_TOP = 0xEE2D1E24;
	public static final int PANEL_BOTTOM = 0xEE24181D;
	public static final int PANEL_BORDER = 0xFF49313B;
	public static final int CARD = 0xCC332229;
	public static final int CARD_BORDER = 0xFF4F3641;
	public static final int CARD_HOVER = 0xE03F2A33;
	public static final int SURFACE = 0xFF39282F;
	public static final int SURFACE_HOVER = 0xFF47323A;
	public static final int SURFACE_DISABLED = 0xFF2B1F24;
	public static final int SELECTED = 0xFF5A3A48;
	public static final int SELECTED_BORDER = 0xFFC47CA6;
	public static final int DIVIDER = 0xFF422D36;

	// Accent (light blue)
	public static final int ACCENT = 0xFFFF8FC8;
	public static final int ACCENT_LIGHT = 0xFFFFC4E1;
	public static final int ACCENT_DEEP = 0xFFD6448F;
	public static final int ACCENT_HOVER = 0xFFFFAED6;
	public static final int ACCENT_DIM = 0xFFAF3D78;

	// Text
	public static final int TEXT = 0xFFF7EEF2;
	public static final int TEXT_SOFT = 0xFFEED8E2;
	public static final int TEXT_MUTED = 0xFFC2A2B0;
	public static final int TEXT_DISABLED = 0xFF79606A;
	public static final int TEXT_ON_ACCENT = 0xFF2A0B1B;

	public static final int RADIUS = 4;
	public static final int PANEL_RADIUS = 6;

	/** Geist cap height as a fraction of the TrueType "size" (stb scales so ascent - descent = size). */
	private static final float CAP_RATIO = 0.5462f;
	/** Minecraft puts the text baseline 7 GUI px below the y you draw at. */
	private static final float BASELINE = 7f;

	public static final float UI_SIZE = 11f;
	public static final float TITLE_SIZE = 17.5f;
	public static final float BAR_SIZE = 10.5f;
	public static final float UI_CAP = UI_SIZE * CAP_RATIO;
	public static final float TITLE_CAP = TITLE_SIZE * CAP_RATIO;
	public static final float BAR_CAP = BAR_SIZE * CAP_RATIO;

	private static final FontDescription[] UI_FONTS = fonts("ui");
	private static final FontDescription[] BOLD_FONTS = fonts("bold");
	private static final FontDescription[] TITLE_FONTS = fonts("title");
	private static final FontDescription[] BAR_FONTS = fonts("bar");
	private static final FontDescription[] SMALL_FONTS = fonts("small");
	private static final FontDescription[] MONO_FONTS = fonts("mono");
	public static final float MONO_CAP = 10f * CAP_RATIO;
	public static final float SMALL_SIZE = 8.25f;
	public static final float SMALL_CAP = SMALL_SIZE * CAP_RATIO;

	/** Kept for code that wants "the" UI font; resolves to the variant for the current GUI scale. */
	public static final FontDescription FONT = UI_FONTS[3];

	private static FontDescription[] fonts(String kind) {
		FontDescription[] out = new FontDescription[7];
		for (int i = 1; i <= 6; i++) out[i] = new FontDescription.Resource(FancyBarsMod.id(kind + "_s" + i));
		out[0] = out[1];
		return out;
	}

	/**
	 * Each font is rasterised once per GUI scale (oversample = scale) so glyph pixels map 1:1 to screen pixels.
	 */
	public static int guiScale() {
		int scale = Minecraft.getInstance().getWindow().getGuiScale();
		return Math.clamp(scale, 1, 6);
	}

	/** "Minecraft Font" setting: every menu and HUD uses Minecraft's own font instead of Geist. */
	public static boolean minecraftFont() {
		return dev.fancybars.config.FancyBarsConfig.get().minecraftFont;
	}

	private static FontDescription pick(FontDescription[] fonts) {
		return minecraftFont() ? net.minecraft.network.chat.Style.EMPTY.getFont() : fonts[guiScale()];
	}

	public static FontDescription uiFont() {
		return pick(UI_FONTS);
	}

	public static FontDescription boldFont() {
		return pick(BOLD_FONTS);
	}

	public static FontDescription titleFont() {
		return pick(TITLE_FONTS);
	}

	public static FontDescription barFont() {
		return BAR_FONTS[guiScale()];
	}

	private static final int[] RADII = {2, 3, 4, 5, 6, 8, 10};
	private static final Identifier[] RECTS = new Identifier[RADII.length];
	private static final Identifier[] OUTLINES = new Identifier[RADII.length];
	private static final Identifier CIRCLE = FancyBarsMod.id("ui/circle");
	private static final Identifier SHADOW = FancyBarsMod.id("ui/shadow");
	private static final Identifier SHEEN = FancyBarsMod.id("ui/sheen");

	static {
		for (int i = 0; i < RADII.length; i++) {
			RECTS[i] = FancyBarsMod.id("ui/rect_r" + RADII[i]);
			OUTLINES[i] = FancyBarsMod.id("ui/outline_r" + RADII[i]);
		}
	}

	private Theme() {}

	// ------------------------------------------------------------ Text

	public static MutableComponent styled(Component text) {
		FontDescription font = uiFont();
		return text.copy().withStyle(style -> style.withFont(font));
	}

	/** Small text (7.5) rasterised at its real size, so it's as crisp as normal text. */
	public static MutableComponent small(Component text) {
		FontDescription font = pick(SMALL_FONTS);
		return text.copy().withStyle(style -> style.withFont(font));
	}

	/** Geist Mono, for numbers and values. */
	public static MutableComponent mono(Component text) {
		FontDescription font = pick(MONO_FONTS);
		return text.copy().withStyle(style -> style.withFont(font));
	}

	/** Mono text drawn right-aligned so its right edge is at {@code right}, vertically centred in a box. */
	public static void monoInBox(GuiGraphicsExtractor graphics, Font font, Component text, float right, float boxY, float boxHeight, int color) {
		Component c = mono(text);
		drawAtCapTop(graphics, font, c, right - font.width(c), boxY + (boxHeight - MONO_CAP) / 2f, MONO_CAP, color);
	}

	public static MutableComponent bold(Component text) {
		FontDescription font = boldFont();
		return text.copy().withStyle(style -> style.withFont(font));
	}

	public static MutableComponent title(Component text) {
		FontDescription font = titleFont();
		return text.copy().withStyle(style -> style.withFont(font));
	}

	public static int width(Font font, Component text) {
		return font.width(styled(text));
	}

	public static int boldWidth(Font font, Component text) {
		return font.width(bold(text));
	}

	public static int titleWidth(Font font, Component text) {
		return font.width(title(text));
	}

	/**
	 * Draws already-styled text so its capital letters start exactly at {@code capTop},
	 * snapped to the physical pixel grid so it stays crisp.
	 */
	public static void drawAtCapTop(GuiGraphicsExtractor graphics, Font font, Component styledText, float x, float capTop, float capHeight, int color) {
		drawAtCapTop(graphics, font, styledText, x, capTop, capHeight, color, false);
	}

	public static void drawAtCapTop(GuiGraphicsExtractor graphics, Font font, Component styledText, float x, float capTop, float capHeight, int color, boolean shadow) {
		float scale = guiScale();
		// Minecraft's font: capitals are 7px tall from the y they're drawn at, so centre them on the same line
		boolean mc = minecraftFont();
		float originY = mc ? capTop + capHeight / 2f - 3.5f : capTop + capHeight - BASELINE;
		float sx = Math.round(x * scale) / scale;
		float sy = Math.round(originY * scale) / scale;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(sx, sy);
		// the Minecraft-font shadow is skipped on dark text (it just smudges it, e.g. on light buttons)
		graphics.text(font, styledText, 0, 0, night(color), shadow || mc && dev.fancybars.config.FancyBarsConfig.get().minecraftFontShadow && !dark(color));
		pose.popMatrix();
	}

	/** Dark text (on light buttons): Minecraft's shadow would only smudge it. */
	static boolean dark(int color) {
		int r = color >> 16 & 0xFF, g = color >> 8 & 0xFF, b = color & 0xFF;
		return r * 299 + g * 587 + b * 114 < 90_000;
	}

	/** A pre-split line of (already styled) text vertically centred in a box. */
	public static void drawSeqInBox(GuiGraphicsExtractor graphics, Font font, net.minecraft.util.FormattedCharSequence line, float x, float boxY, float boxHeight, int color) {
		float scale = guiScale();
		float originY = minecraftFont() ? boxY + boxHeight / 2f - 3.5f : boxY + (boxHeight - UI_CAP) / 2f + UI_CAP - BASELINE;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(Math.round(x * scale) / scale, Math.round(originY * scale) / scale);
		graphics.text(font, line, 0, 0, color, minecraftFont() && cfg().minecraftFontShadow && !dark(color));
		pose.popMatrix();
	}

	/** Regular text vertically centred in a box. */
	public static void textInBox(GuiGraphicsExtractor graphics, Font font, Component text, float x, float boxY, float boxHeight, int color) {
		drawAtCapTop(graphics, font, styled(text), x, boxY + (boxHeight - UI_CAP) / 2f, UI_CAP, color);
	}

	public static void boldInBox(GuiGraphicsExtractor graphics, Font font, Component text, float x, float boxY, float boxHeight, int color) {
		drawAtCapTop(graphics, font, bold(text), x, boxY + (boxHeight - UI_CAP) / 2f, UI_CAP, color);
	}

	public static void titleInBox(GuiGraphicsExtractor graphics, Font font, Component text, float x, float boxY, float boxHeight, int color) {
		drawAtCapTop(graphics, font, title(text), x, boxY + (boxHeight - TITLE_CAP) / 2f, TITLE_CAP, color);
	}

	/** Regular text centred horizontally on {@code centerX} and vertically in a box. */
	public static void centeredInBox(GuiGraphicsExtractor graphics, Font font, Component text, float centerX, float boxY, float boxHeight, int color) {
		MutableComponent s = styled(text);
		drawAtCapTop(graphics, font, s, centerX - font.width(s) / 2f, boxY + (boxHeight - UI_CAP) / 2f, UI_CAP, color);
	}

	/**
	 * Regular text on an 8px line starting at {@code y} (the same slot Minecraft's own text would use), centred in that line.
	 */
	public static void text(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int color) {
		textInBox(graphics, font, text, x, y, 8, color);
	}

	public static void boldText(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int color) {
		boldInBox(graphics, font, text, x, y, 8, color);
	}

	public static void centeredText(GuiGraphicsExtractor graphics, Font font, Component text, int centerX, int y, int color) {
		centeredInBox(graphics, font, text, centerX, y, 8, color);
	}

	public static void centeredBoldText(GuiGraphicsExtractor graphics, Font font, Component text, int centerX, int y, int color) {
		MutableComponent s = bold(text);
		drawAtCapTop(graphics, font, s, centerX - font.width(s) / 2f, y + (8 - UI_CAP) / 2f, UI_CAP, color);
	}

	/**
	 * Title text whose capitals start at {@code y}.
	 */
	public static void bigText(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, float unused, int color) {
		drawAtCapTop(graphics, font, title(text), x, y, TITLE_CAP, color);
	}

	// ------------------------------------------------------------ Shapes

	private static int radiusIndex(int radius, int width, int height) {
		radius = radius(radius);
		int max = Math.min(width, height) / 2;
		int r = Math.min(radius, max);
		int best = 0;
		for (int i = 0; i < RADII.length; i++) {
			if (RADII[i] <= r) best = i;
		}
		return best;
	}

	/**
	 * Smooth anti-aliased rounded rectangle.
	 */
	public static void roundedRect(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int color) {
		roundedRect(graphics, (float) x, (float) y, (float) width, (float) height, radius, color);
	}

	/** Smooth rounded rectangle at fractional GUI coordinates, drawn on exact screen pixels. */
	public static void roundedRect(GuiGraphicsExtractor graphics, float x, float y, float width, float height, float radius, int color) {
		if (width <= 0 || height <= 0 || (color >>> 24) == 0) return;
		Ring.fillRounded(graphics, x, y, width, height, Math.min(radius * cfg().cornerRoundness, Math.min(width, height) / 2f), night(color));
	}

	/**
	 * Rounded rectangle with a soft top-to-bottom gradient.
	 */
	public static void roundedGradient(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int top, int bottom) {
		roundedRect(graphics, x, y, width, height, radius, bottom);
	}

	/**
	 * Smooth thin rounded outline.
	 */
	public static void roundedOutline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int color) {
		if (width <= 0 || height <= 0 || (color >>> 24) == 0) return;
		Ring.outlinePx(graphics, x, y, width, height, Math.min(radius * cfg().cornerRoundness, Math.min(width, height) / 2f), Ring.hairline(), night(color));
	}

	/**
	 * Card: filled rounded rectangle with a thin border.
	 */
	/** Outline drawn exactly in the given colour (no theme mapping). */
	public static void rawOutline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int color) {
		if (width <= 0 || height <= 0 || (color >>> 24) == 0) return;
		Ring.outlinePx(graphics, x, y, width, height, Math.max(0, radius), Ring.hairline(), color);
	}

	/**
	 * Border from the Appearance settings (thickness + colour). {@code fallback} is the element's normal border
	 * colour, used when Custom Border Color is off. {@code alpha} fades the whole border (HUD fade-outs).
	 */
	public static void border(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int fallback, int alpha) {
		dev.fancybars.config.FancyBarsConfig c = cfg();
		float thickness = Math.max(0, c.borderThickness);
		if (thickness <= 0.01f) return;
		int color;
		if (c.chromaBorder) {
			float baseAlpha = c.customBorder ? Math.clamp(c.borderOpacity, 0, 1) : 0.8f;
			color = Chroma.mark(Math.round(baseAlpha * alpha) << 24 | rgb(chromaHue(0.5f), 0.85f, 0.62f));
		} else if (c.customBorder) color = Math.round(Math.clamp(c.borderOpacity, 0, 1) * alpha) << 24 | c.borderColor & 0xFFFFFF;
		else {
			int f = night(fallback);
			color = Math.round((f >>> 24) * alpha / 255f) << 24 | f & 0xFFFFFF;
		}
		// exactly the radius roundedRect fills with: rounding it to whole GUI pixels first made the border's corners a
		// pixel off from the fill's, so a coloured fill (a pressed keystroke) poked out at the corners
		Ring.draw(graphics, x, y, width, height, Math.min(radius * c.cornerRoundness, Math.min(width, height) / 2f), thickness, color);
	}

	/** A HUD box: themed background (HUD opacity) and the Appearance border. */
	public static void hudPanel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, float bgAlpha, int alpha) {
		roundedRect(graphics, x, y, width, height, radius, hudBg(bgAlpha, alpha));
		if (cfg().hudBorders) border(graphics, x, y, width, height, radius, hudLine(), alpha);
	}

	/** Hairline border colour for HUD boxes (neutral grey, or your accent dimmed with Custom Colors). */
	public static int hudLine() {
		return customColors() ? hudAccent(0.4f, 255) : 0xFF222A56;
	}

	/** Secondary HUD text (artists, labels). */
	public static int hudTextSoft(int alpha) {
		return lerpColor(hudText(alpha), alpha << 24, 0.3f);
	}

	/** Hairline divider (about 0.6 GUI px, crisp on the screen pixel grid). */
	public static void hline(GuiGraphicsExtractor graphics, float x1, float x2, float y, int color) {
		Ring.hline(graphics, x1, x2, y, night(color));
	}

	public static void vline(GuiGraphicsExtractor graphics, float x, float y1, float y2, int color) {
		Ring.vline(graphics, x, y1, y2, night(color));
	}

	/** Rectangle snapped to screen pixels, fractional GUI coordinates allowed. */
	public static void fillF(GuiGraphicsExtractor graphics, float x, float y, float w, float h, int color) {
		Ring.fill(graphics, x, y, w, h, night(color));
	}

		public static void card(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int fill, int border) {
		roundedRect(graphics, x, y, width, height, radius, fill);
		roundedOutline(graphics, x, y, width, height, radius, border);
	}

	public static void circle(GuiGraphicsExtractor graphics, int x, int y, int size, int color) {
		SmoothShapes.draw(graphics, SmoothShapes.Shape.CIRCLE, x, y, size, night(color));
	}

	/** Perfectly smooth circle centred on {@code cx, cy} with a fractional diameter. */
	public static void circle(GuiGraphicsExtractor graphics, float cx, float cy, float diameter, int color) {
		SmoothShapes.draw(graphics, SmoothShapes.Shape.CIRCLE, cx - diameter / 2, cy - diameter / 2, diameter, night(color));
	}

	/**
	 * Soft blurred drop shadow.
	 */
	public static void shadow(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int size, int offsetY) {
		float strength = Math.clamp(cfg().shadowStrength, 0, 1);
		if (strength <= 0.01f) return;
		int pad = 16;
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SHADOW, x - pad, y - pad + offsetY, width + pad * 2, height + pad * 2, Math.round(0x99 * strength) << 24);
	}

	/**
	 * Soft light-blue glow around a rectangle, strength 0..1.
	 */
	public static void glow(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, float strength) {
		strength *= cfg().glowStrength;
		if (strength <= 0.01f) return;
		int pad = 14;
		int alpha = Math.round(0xAA * Math.clamp(strength, 0, 1));
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SHADOW, x - pad, y - pad, width + pad * 2, height + pad * 2, (alpha << 24) | (colorAt(graphics, ACCENT, x + width / 2f) & 0xFFFFFF));
	}

	/**
	 * Main panel: shadow, translucent navy body and thin border.
	 */
	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		shadow(graphics, x, y, width, height, PANEL_RADIUS, 0, 2);
		roundedRect(graphics, x, y, width, height, PANEL_RADIUS, PANEL);
		border(graphics, x, y, width, height, PANEL_RADIUS, PANEL_BORDER, 255);
	}

	public static void backdrop(GuiGraphicsExtractor graphics, int width, int height) {
		graphics.fill(0, 0, width, height, Math.round(Math.clamp(cfg().backdropDarkness, 0, 1) * 255) << 24);
	}

	// ------------------------------------------------------------ Night blue

	/** Base theme colour (RGB) → its night-blue counterpart. */
	private static final java.util.Map<Integer, Integer> NIGHT = new java.util.HashMap<>();
	public static final int BRAND_PINK = 0xFFFF8FC8;
	public static final int BRAND_BLUE = 0xFF7CC8FF;

	static {
		NIGHT.put(0x271A1F, 0x0A0D20);
		NIGHT.put(0x2D1E24, 0x0E122C);
		NIGHT.put(0x24181D, 0x080A1A);
		NIGHT.put(0x49313B, 0x222A56);
		NIGHT.put(0x332229, 0x0E122C);
		NIGHT.put(0x4F3641, 0x1A2148);
		NIGHT.put(0x3F2A33, 0x141A3A);
		NIGHT.put(0x39282F, 0x121733);
		NIGHT.put(0x47323A, 0x181E42);
		NIGHT.put(0x2B1F24, 0x0C1028);
		NIGHT.put(0x5A3A48, 0x1F2A66);
		NIGHT.put(0x422D36, 0x1A2148);
		NIGHT.put(0x312128, 0x10142F);
		NIGHT.put(0x3A272F, 0x131836);
		NIGHT.put(0x573D48, 0x222A56);
		NIGHT.put(0x684A57, 0x2E3870);
		NIGHT.put(0x36232B, 0x121733);
		NIGHT.put(0x22161B, 0x080A1A);
		NIGHT.put(0x201318, 0x070915);
		NIGHT.put(0x6B4E5A, 0x37417C);
		NIGHT.put(0x1C1216, 0x04060F);
		NIGHT.put(0xFF8FC8, 0x4D63F0);
		NIGHT.put(0xFFC4E1, 0xB8C2FF);
		NIGHT.put(0xD6448F, 0x3448D8);
		NIGHT.put(0xFFAED6, 0x8A9CFF);
		NIGHT.put(0xAF3D78, 0x2E3DA8);
		NIGHT.put(0xC47CA6, 0x2C3462);
		NIGHT.put(0x52233A, 0x141B44);
		NIGHT.put(0x6C2B4C, 0x1E2660);
		NIGHT.put(0xF7EEF2, 0xEEF0FF);
		NIGHT.put(0xEED8E2, 0xC4C9E6);
		NIGHT.put(0xC2A2B0, 0x8389AD);
		NIGHT.put(0x79606A, 0x454A6A);
		NIGHT.put(0x2A0B1B, 0x0A0D20);
		NIGHT.put(0xC9CCE0, 0xC4C9E6);
	}


	// ------------------------------------------------------------ Custom colours (Appearance settings)

	private static final java.util.Set<Integer> ACCENT_KEYS = java.util.Set.of(0xFF8FC8, 0xFFC4E1, 0xD6448F, 0xFFAED6, 0xAF3D78, 0xC47CA6, 0x52233A, 0x6C2B4C);
	private static final java.util.Set<Integer> TEXT_KEYS = java.util.Set.of(0xF7EEF2, 0xEED8E2, 0xC2A2B0, 0x79606A, 0xC9CCE0);
	private static final java.util.Map<Integer, Integer> CUSTOM = new java.util.HashMap<>();
	private static long customKey = Long.MIN_VALUE;

	private static dev.fancybars.config.FancyBarsConfig cfg() {
		return dev.fancybars.config.FancyBarsConfig.get();
	}

	public static boolean customColors() {
		return cfg().customColors || cfg().chromaAccent;
	}

	/** Hue (0..1) of the rainbow effect right now. */
	public static float chromaHue(float offset) {
		float h = (float) ((Util.getMillis() / 1000.0 * cfg().chromaSpeed * 0.1 + offset) % 1.0);
		return Math.round(h * 500) / 500f;
	}

	/** Accent the theme is built from (your accent, or the rainbow). */
	public static int effectiveAccent() {
		dev.fancybars.config.FancyBarsConfig c = cfg();
		if (!c.chromaAccent) return c.themeAccent;
		float[] base = hsl(c.themeAccent);
		return rgb(chromaHue(0), Math.max(0.6f, base[1]), Math.clamp(base[2], 0.45f, 0.7f));
	}

	public static boolean animationsEnabled() {
		return cfg().menuAnimations;
	}

	/** RGB → {h, s, l} (0..1). */
	public static float[] hsl(int rgb) {
		float r = (rgb >> 16 & 0xFF) / 255f, g = (rgb >> 8 & 0xFF) / 255f, b = (rgb & 0xFF) / 255f;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
		float l = (max + min) / 2, h = 0, sat = 0;
		if (max != min) {
			float d = max - min;
			sat = l > 0.5f ? d / (2 - max - min) : d / (max + min);
			if (max == r) h = (g - b) / d + (g < b ? 6 : 0);
			else if (max == g) h = (b - r) / d + 2;
			else h = (r - g) / d + 4;
			h /= 6;
		}
		return new float[]{h, sat, l};
	}

	public static int rgb(float h, float sat, float l) {
		sat = Math.clamp(sat, 0, 1);
		l = Math.clamp(l, 0, 1);
		if (sat == 0) {
			int v = Math.round(l * 255);
			return v << 16 | v << 8 | v;
		}
		float q = l < 0.5f ? l * (1 + sat) : l + sat - l * sat;
		float p = 2 * l - q;
		return Math.round(hue(p, q, h + 1 / 3f) * 255) << 16 | Math.round(hue(p, q, h) * 255) << 8 | Math.round(hue(p, q, h - 1 / 3f) * 255);
	}

	private static float hue(float p, float q, float t) {
		if (t < 0) t += 1;
		if (t > 1) t -= 1;
		if (t < 1 / 6f) return p + (q - p) * 6 * t;
		if (t < 1 / 2f) return q;
		if (t < 2 / 3f) return p + (q - p) * (2 / 3f - t) * 6;
		return p;
	}

	/** Re-tints a night-theme colour onto a user colour, keeping its relative brightness. */
	private static int retint(int nightRgb, int referenceRgb, int userRgb) {
		float[] n = hsl(nightRgb), ref = hsl(referenceRgb), user = hsl(userRgb);
		float light = ref[2] < 0.001f ? n[2] : n[2] * (user[2] / ref[2]);
		float sat = ref[1] < 0.001f ? user[1] : user[1] * Math.min(1.5f, n[1] / ref[1]);
		return rgb(user[0], sat, light);
	}

	private static void rebuildCustom() {
		dev.fancybars.config.FancyBarsConfig c = cfg();
		int accentNow = effectiveAccent();
		long key = ((long) accentNow << 40) ^ ((long) c.themeBackground << 20) ^ c.themeText;
		if (key == customKey) return;
		customKey = key;
		CUSTOM.clear();
		int accentRef = NIGHT.get(0xFF8FC8);
		int surfaceRef = NIGHT.get(PANEL & 0xFFFFFF);
		int textRef = NIGHT.get(TEXT & 0xFFFFFF);
		for (java.util.Map.Entry<Integer, Integer> e : NIGHT.entrySet()) {
			int k = e.getKey();
			int v = e.getValue();
			int out;
			if (ACCENT_KEYS.contains(k)) out = retint(v, accentRef, accentNow);
			else if (TEXT_KEYS.contains(k)) out = retint(v, textRef, c.themeText);
			else if (k == 0x2A0B1B) out = rgb(hsl(accentNow)[0], 0.6f, 0.08f); // text on accent buttons
			else out = retint(v, surfaceRef, c.themeBackground);
			// a shade worked out from your colours can land on the chroma mark by chance and be drawn rainbow (hovered
			// buttons, switch outlines); only the rainbow options may mark theme colours
			CUSTOM.put(k, Chroma.unmark(out));
		}
	}

	/** Theme corner radius scaled by the Corner Roundness setting. */
	public static int radius(int r) {
		return Math.round(r * cfg().cornerRoundness);
	}

	/** The theme accent as it's drawn right now (night / pink / custom). */
	public static int accent() {
		return night(ACCENT);
	}

	/** HUD panel background: the element's base opacity times the HUD Opacity setting. */
	public static int hudBg(float baseAlpha, int alpha) {
		dev.fancybars.config.FancyBarsConfig c = cfg();
		int bg = Chroma.unmark(customColors() ? c.themeBackground : 0x0A0D20);
		int a = Math.round(Math.clamp(alpha * baseAlpha * c.hudOpacity, 0, 255));
		return a << 24 | bg & 0xFFFFFF;
	}

	/** HUD accent (outlines, highlights) with an alpha. */
	public static int hudAccent(float baseAlpha, int alpha) {
		return Math.round(Math.clamp(alpha * baseAlpha, 0, 255)) << 24 | accent() & 0xFFFFFF;
	}

	/** HUD main text colour. */
	public static int hudText(int alpha) {
		dev.fancybars.config.FancyBarsConfig c = cfg();
		return alpha << 24 | Chroma.unmark(c.customColors ? c.themeText : 0xFFFFFF) & 0xFFFFFF;
	}

	/** The colour to actually draw: theme colours turn night blue (or your custom colours). Alpha is kept. */
	public static int night(int color) {
		if (customColors()) {
			rebuildCustom();
			Integer mapped = CUSTOM.get(color & 0xFFFFFF);
			if (mapped == null) return color;
			int alpha = color >>> 24;
			// panel opacity applies to the see-through surfaces only
			if (alpha < 255 && !ACCENT_KEYS.contains(color & 0xFFFFFF) && !TEXT_KEYS.contains(color & 0xFFFFFF)) {
				alpha = Math.round(Math.clamp(alpha * cfg().panelOpacity, 0, 255));
			}
			int out = alpha << 24 | mapped;
			// rainbow accent: let the SkyHanni-style shader colour it
			if (cfg().chromaAccent && ACCENT_KEYS.contains(color & 0xFFFFFF)) out = Chroma.mark(out);
			return out;
		}
		Integer mapped = NIGHT.get(color & 0xFFFFFF);
		return mapped == null ? color : (color & 0xFF000000) | mapped;
	}

	/** Kept for callers that pass a position; the theme has no gradient any more. */
	public static int colorAt(GuiGraphicsExtractor graphics, int color, float localX) {
		return night(color);
	}

	/** Pink → blue at {@code fraction}, opaque (used for the SkyblockGuiUtils title letters). */
	public static int brandGradient(float fraction) {
		return lerpColor(BRAND_PINK, BRAND_BLUE, fraction);
	}

	/** The SkyblockGuiUtils name in its gradient (vanilla font). */
	public static MutableComponent brand() {
		// the name always uses the icon's colours (custom theme colours don't change it):
		// "Skyblock" in pale moonlight blue, "GuiUtils" in the eye's glowing blue, and a soft band of light that sweeps
		// across it every few seconds, like the glow around the eye
		String name = "SkyblockGuiUtils";
		int split = 8;
		float sweep = -6;
		if (animationsEnabled()) {
			float cycle = (Util.getMillis() % 4500) / 4500f;
			sweep = cycle * (name.length() + 12) - 6; // spends a while off the ends, so it isn't constantly moving
		}
		MutableComponent out = Component.empty();
		for (int i = 0; i < name.length(); i++) {
			int c = i < split
					? lerpRgbRaw(0xE9ECFF, 0xB4BFFF, i / (float) (split - 1))
					: lerpRgbRaw(0x93A3FF, 0x5D74F7, (i - split) / (float) (name.length() - split - 1));
			float glow = Math.max(0, 1 - Math.abs(i - sweep) / 2.5f);
			if (glow > 0) c = lerpRgbRaw(c, 0xFFFFFF, glow * 0.75f);
			if ((c & 0xFFFFFF) == Chroma.TEXT_MARK) c ^= 1; // never the chroma text colour
			out.append(Component.literal(String.valueOf(name.charAt(i))).withColor(c & 0xFFFFFF));
		}
		return out;
	}

	/** Plain RGB blend (no theme mapping). */
	private static int lerpRgbRaw(int a, int b, float t) {
		int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return 0xFF000000 | r << 16 | g << 8 | bl;
	}

	public static String brandName() {
		return "SkyblockGuiUtils";
	}

	/** "[SkyblockGuiUtils] " chat prefix. */
	public static MutableComponent chatPrefix() {
		return Component.literal("[").withStyle(net.minecraft.ChatFormatting.DARK_GRAY)
				.append(brand())
				.append(Component.literal("] ").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
	}

	public static Identifier brandIcon() {
		return FancyBarsMod.id("textures/gui/sb_icon.png");
	}

	// ------------------------------------------------------------ Colour / animation helpers

	public static int lerpColor(int from, int to, float t) {
		t = Math.clamp(t, 0, 1);
		// Theme colours are stored in their base palette and mapped when drawn; a blend of two of them isn't a
		// palette entry any more, so map both ends first (otherwise hover animations flash the old pink palette)
		if (t <= 0) return from;
		if (t >= 1) return to;
		from = night(from);
		to = night(to);
		int a = (int) (((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
		int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
		int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
		int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
		int blended = (a << 24) | (r << 16) | (g << 8) | b;
		// a fade between chroma colours stays chroma; any other fade must never hit the chroma mark by accident
		// (that flashed buttons rainbow for a frame while their hover animation ran)
		return Chroma.marked(from) || Chroma.marked(to) ? Chroma.mark(blended) : Chroma.unmark(blended);
	}

	public static int withAlpha(int color, float alpha) {
		int a = (int) (((color >>> 24) & 0xFF) * Math.clamp(alpha, 0, 1));
		return (a << 24) | (color & 0xFFFFFF);
	}

	public static float easeOutCubic(float t) {
		t = Math.clamp(t, 0, 1);
		float f = 1 - t;
		return 1 - f * f * f;
	}

	/**
	 * Moves {@code current} towards {@code target} at a frame-rate independent speed.
	 */
	public static float approach(float current, float target, float speedPerSecond, long lastFrameMillis) {
		if (!cfg().menuAnimations) return target;
		float dt = Math.min(0.1f, (Util.getMillis() - lastFrameMillis) / 1000f);
		float step = speedPerSecond * dt * Math.max(0.1f, cfg().animationSpeed);
		if (current < target) return Math.min(target, current + step);
		return Math.max(target, current - step);
	}

	/**
	 * Slide-in offset for screens opening, in GUI pixels (fractional so the motion is smooth).
	 */
	public static float openOffset(long openedAt) {
		if (!cfg().menuAnimations) return 0;
		float t = (Util.getMillis() - openedAt) / (260f / Math.max(0.1f, cfg().animationSpeed));
		return (1 - easeOutCubic(t)) * 12;
	}

	public static float openAlpha(long openedAt) {
		if (!cfg().menuAnimations) return 1;
		return easeOutCubic((Util.getMillis() - openedAt) / (200f / Math.max(0.1f, cfg().animationSpeed)));
	}

	public static void pushOffset(GuiGraphicsExtractor graphics, float dy) {
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(0, dy);
	}

	public static void popOffset(GuiGraphicsExtractor graphics) {
		graphics.pose().popMatrix();
	}

	public static Font font() {
		return Minecraft.getInstance().font;
	}
}
