package dev.fancybars.items;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.Stream;

import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;

/**
 * Enchant glint customizer: recolours the glint (a colour, a rainbow or its own colours), changes how strong, fast and
 * big it is, and swaps its texture for a built-in pattern or your own PNG from config/fancybars/glints.
 * <p>
 * It works by putting our own texture where Minecraft keeps the glint textures, so every glint (held items, the GUI,
 * armour, enchanted books) uses it. Speed and size are applied in {@link dev.fancybars.mixin.GlintTransformMixin}.
 */
public final class GlintCustomizer {
	/** Built-in textures, in the order the menu shows them; files from the glints folder come after. */
	public static final List<String> BUILT_IN = List.of("vanilla", "smooth", "stripes", "sparkle", "waves", "shimmer", "grid");
	public static final int COLOR_ORIGINAL = 0, COLOR_CUSTOM = 1, COLOR_RAINBOW = 2;
	private static final int SIZE = 128;

	private static GlintTexture item;
	private static GlintTexture armor;
	private static boolean dirty;
	private static long lastRebuild;

	private GlintCustomizer() {}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.player == null) return;
			if (item == null) {
				// only take over the textures once it's been turned on, so nothing changes for people who don't use it
				if (!FancyBarsConfig.get().glintCustom) return;
				try {
					item = new GlintTexture(ItemFeatureRenderer.ENCHANTED_GLINT_ITEM, false);
					armor = new GlintTexture(ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR, true);
					mc.getTextureManager().registerAndLoad(item.resourceId(), item);
					mc.getTextureManager().registerAndLoad(armor.resourceId(), armor);
				} catch (Exception e) {
					FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't set up the glint texture", e);
				}
				dirty = false;
				return;
			}
			long now = System.currentTimeMillis();
			if (dirty && now - lastRebuild > 150) {
				dirty = false;
				lastRebuild = now;
				rebuild(item, mc.getResourceManager());
				rebuild(armor, mc.getResourceManager());
			}
		});
	}

	/** Settings changed: rebuild the textures soon (sliders call this a lot, so it's throttled). */
	public static void changed() {
		dirty = true;
	}

	private static void rebuild(GlintTexture texture, ResourceManager resources) {
		// the game swaps the texture out if it's been replaced (by a resource pack reload, say); only rebuild ours
		if (Minecraft.getInstance().getTextureManager().getTexture(texture.resourceId()) != texture) return;
		try {
			texture.apply(texture.loadContents(resources));
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't rebuild the glint texture", e);
		}
	}

	// ---------------------------------------------------------------- the speed / size mixin reads these

	public static boolean active() {
		return FancyBarsConfig.get().glintCustom;
	}

	public static double speed() {
		return active() ? Math.max(0, FancyBarsConfig.get().glintSpeed) : 1;
	}

	public static float size() {
		return active() ? Math.clamp(FancyBarsConfig.get().glintSize, 0.1f, 10f) : 1;
	}

	// ---------------------------------------------------------------- custom textures folder

	public static Path folder() {
		return FancyBarsMod.CONFIG_DIR.resolve("glints");
	}

	public static void openFolder() {
		try {
			Files.createDirectories(folder());
		} catch (Exception ignored) {
		}
		Util.getPlatform().openPath(folder());
	}

	/** Every texture the menu offers: the built-in ones, then "file:name.png" for each PNG in the glints folder. */
	public static List<String> textures() {
		List<String> list = new ArrayList<>(BUILT_IN);
		try {
			Files.createDirectories(folder());
			try (Stream<Path> files = Files.list(folder())) {
				files.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")).sorted()
						.forEach(p -> list.add("file:" + p.getFileName()));
			}
		} catch (Exception ignored) {
		}
		String current = FancyBarsConfig.get().glintTexture;
		if (current != null && !list.contains(current)) list.add(current);
		return list;
	}

	public static String label(String texture) {
		if (texture.startsWith("file:")) {
			String name = texture.substring(5);
			return name.toLowerCase(Locale.ROOT).endsWith(".png") ? name.substring(0, name.length() - 4) : name;
		}
		return Character.toUpperCase(texture.charAt(0)) + texture.substring(1);
	}

	// ---------------------------------------------------------------- building the texture

	private static final class GlintTexture extends ReloadableTexture {
		private final boolean isArmor;

		GlintTexture(Identifier id, boolean isArmor) {
			super(id);
			this.isArmor = isArmor;
		}

		@Override
		public TextureContents loadContents(ResourceManager resources) throws java.io.IOException {
			NativeImage original;
			try (InputStream in = resources.open(resourceId())) {
				original = NativeImage.read(in);
			}
			FancyBarsConfig c = FancyBarsConfig.get();
			NativeImage out = original;
			if (c.glintCustom && (!isArmor || c.glintArmor)) {
				try {
					out = build(original, c);
				} catch (Exception e) {
					FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't build the glint texture", e);
				}
				if (out != original) original.close();
			}
			// same settings as the vanilla texture's .mcmeta: smooth, and repeating (it scrolls)
			return new TextureContents(out, new TextureMetadataSection(true, false, MipmapStrategy.AUTO, TextureMetadataSection.DEFAULT_ALPHA_CUTOFF_BIAS));
		}
	}

	private static NativeImage build(NativeImage original, FancyBarsConfig c) throws java.io.IOException {
		String texture = c.glintTexture == null ? "vanilla" : c.glintTexture;
		NativeImage source;
		if (texture.equals("vanilla")) {
			source = copy(original);
		} else if (texture.startsWith("file:")) {
			Path path = folder().resolve(texture.substring(5)).normalize();
			if (!path.startsWith(folder().normalize()) || !Files.exists(path)) {
				source = copy(original);
			} else {
				try (InputStream in = Files.newInputStream(path)) {
					source = NativeImage.read(in);
				}
			}
		} else {
			source = pattern(texture);
		}

		float strength = Math.clamp(c.glintStrength, 0, 3);
		int w = source.getWidth(), h = source.getHeight();
		NativeImage out = new NativeImage(w, h, false);
		int tint = c.glintColor & 0xFFFFFF;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int p = source.getPixel(x, y);
				int a = p >>> 24;
				float r = (p >> 16 & 0xFF) / 255f, g = (p >> 8 & 0xFF) / 255f, b = (p & 0xFF) / 255f;
				// the glint is added on top of the item, so black is "no glint"; transparent pixels count as black
				float alpha = a / 255f;
				float lum = Math.max(r, Math.max(g, b)) * alpha;
				switch (c.glintColorMode) {
					case COLOR_CUSTOM -> {
						r = (tint >> 16 & 0xFF) / 255f * lum;
						g = (tint >> 8 & 0xFF) / 255f * lum;
						b = (tint & 0xFF) / 255f * lum;
					}
					case COLOR_RAINBOW -> {
						// hues run diagonally across the texture, so it cycles as the glint scrolls
						float hue = ((x / (float) w) + (y / (float) h)) * 0.5f;
						int rgb = java.awt.Color.HSBtoRGB(hue, 0.85f, 1f);
						r = (rgb >> 16 & 0xFF) / 255f * lum;
						g = (rgb >> 8 & 0xFF) / 255f * lum;
						b = (rgb & 0xFF) / 255f * lum;
					}
					default -> {
						r *= alpha;
						g *= alpha;
						b *= alpha;
					}
				}
				int ri = Math.round(Math.min(1, r * strength) * 255);
				int gi = Math.round(Math.min(1, g * strength) * 255);
				int bi = Math.round(Math.min(1, b * strength) * 255);
				out.setPixel(x, y, 0xFF000000 | ri << 16 | gi << 8 | bi);
			}
		}
		source.close();
		return out;
	}

	private static NativeImage copy(NativeImage image) {
		NativeImage copy = new NativeImage(image.getWidth(), image.getHeight(), false);
		copy.copyFrom(image);
		return copy;
	}

	/** Built-in patterns, greyscale and seamless (they tile as the glint scrolls). */
	private static NativeImage pattern(String name) {
		NativeImage img = new NativeImage(SIZE, SIZE, false);
		float[] stars = null;
		if (name.equals("sparkle")) {
			Random random = new Random(1337);
			stars = new float[60 * 3];
			for (int i = 0; i < stars.length; i += 3) {
				stars[i] = random.nextFloat() * SIZE;
				stars[i + 1] = random.nextFloat() * SIZE;
				stars[i + 2] = 0.4f + random.nextFloat() * 0.6f;
			}
		}
		final double TAU = Math.PI * 2;
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; x++) {
				double u = x / (double) SIZE, v = y / (double) SIZE;
				double l = switch (name) {
					case "smooth" -> Math.pow(0.5 + 0.5 * Math.sin(TAU * (u + v)), 2);
					case "stripes" -> smooth(0.35, 0.6, Math.sin(TAU * 3 * (u + v)));
					case "waves" -> Math.pow(0.5 + 0.5 * Math.sin(TAU * (2 * u + 0.35 * Math.sin(TAU * v))), 3);
					case "shimmer" -> {
						double s = Math.sin(TAU * (u * 3 + v)) + Math.sin(TAU * (u - v * 2)) * 0.8 + Math.sin(TAU * (u * 5 + v * 4)) * 0.5;
						yield Math.pow(Math.clamp((s + 2.3) / 4.6, 0, 1), 2.5);
					}
					case "grid" -> {
						double gx = Math.abs(Math.sin(TAU * 4 * u)), gy = Math.abs(Math.sin(TAU * 4 * v));
						yield Math.max(Math.pow(1 - gx, 8), Math.pow(1 - gy, 8));
					}
					case "sparkle" -> {
						double best = 0.06;
						for (int i = 0; i < stars.length; i += 3) {
							double dx = wrap(x - stars[i]), dy = wrap(y - stars[i + 1]);
							double d = Math.sqrt(dx * dx + dy * dy);
							// a soft dot with a little four-point cross
							double glow = Math.exp(-d * d / 5.0) + 0.5 * Math.exp(-(Math.abs(dx) * 6 + dy * dy) / 6.0) + 0.5 * Math.exp(-(Math.abs(dy) * 6 + dx * dx) / 6.0);
							best = Math.max(best, glow * stars[i + 2]);
						}
						yield Math.min(1, best);
					}
					default -> 0.5;
				};
				int g = (int) Math.round(Math.clamp(l, 0, 1) * 255);
				img.setPixel(x, y, 0xFF000000 | g << 16 | g << 8 | g);
			}
		}
		return img;
	}

	private static double wrap(double d) {
		if (d > SIZE / 2.0) return d - SIZE;
		if (d < -SIZE / 2.0) return d + SIZE;
		return d;
	}

	private static double smooth(double edge0, double edge1, double v) {
		double t = Math.clamp((v - edge0) / (edge1 - edge0), 0, 1);
		return t * t * (3 - 2 * t);
	}
}
