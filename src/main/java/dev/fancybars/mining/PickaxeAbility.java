package dev.fancybars.mining;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;
import dev.fancybars.util.gui.Ring;
import dev.fancybars.util.gui.Theme;

/**
 * Pickaxe Ability timer: a small bar under the crosshair that fills up as your pickaxe ability comes off cooldown,
 * going from red through orange and yellow to green when it's ready. The cooldown starts when you use the ability and
 * is corrected by Hypixel's own messages ("on cooldown for 45s", "is now available!") and the tab list's Pickaxe
 * Ability widget when it's turned on.
 */
public final class PickaxeAbility {
	private PickaxeAbility() {}

	/** Base cooldowns, for when the tool's lore doesn't say. */
	private static final Map<String, Integer> COOLDOWNS = Map.of(
			"Mining Speed Boost", 120, "Pickobulus", 60, "Maniac Miner", 59, "Gemstone Infusion", 120,
			"Anomalous Desire", 120, "Sheer Force", 120, "Hazardous Miner", 140, "Vein Seeker", 60);

	private static final Pattern USED = Pattern.compile("^You used your (.+?) Pickaxe Ability!");
	private static final Pattern AVAILABLE = Pattern.compile("^(.+?) is now available!$");
	private static final Pattern ON_COOLDOWN = Pattern.compile("(?i)on cooldown for (\\d+)s");
	/** Tab widget line: "Mining Speed Boost: Available" or "Mining Speed Boost: 1m 20s" / "45s". */
	private static final Pattern TAB_LINE = Pattern.compile("^(.+?): (Available|(?:(\\d+)m ?)?(?:(\\d+)s)?)$");

	private static String ability = "";
	/** Cooldown length in ms, and when it ends; readyAt 0 is ready. */
	private static long cooldownMs = 120_000;
	private static long readyAt = 0;
	/** When the bar last turned green, to keep it up for a moment after. */
	private static long becameReady = 0;
	/** When you last used it (0 once it's ready). */
	private static long usedAt = 0;
	private static String lastTab = "";

	public static void init() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			chat(message.getString().replaceAll("§.", "").trim());
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (mc.player == null) return;
			if (readyAt != 0 && System.currentTimeMillis() >= readyAt) ready();
			if (mc.player.tickCount % 20 == 0) readTab(mc);
		});
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.CROSSHAIR, FancyBarsMod.id("pickaxe_ability"), (graphics, _) -> {
			Minecraft mc = Minecraft.getInstance();
			FancyBarsConfig config = FancyBarsConfig.get();
			if (!config.pickaxeAbilityTimer || mc.player == null || !SkyblockLocation.isOnSkyblock()) return;
			if (!mc.options.getCameraType().isFirstPerson()) return;
			long now = System.currentTimeMillis();
			boolean cooling = readyAt != 0 && now < readyAt;
			boolean holding = isMiningTool(mc.player.getMainHandItem());
			if (!holding && !cooling && now - becameReady > 2000) return;
			float progress = cooling ? 1f - (readyAt - now) / (float) cooldownMs : 1f;
			progress = Mth.clamp(progress, 0f, 1f);
			// fade out a couple of seconds after it's ready if you're not holding a mining tool
			float alpha = holding || cooling ? 1f : Mth.clamp(1f - (now - becameReady - 1500) / 500f, 0f, 1f);
			float[] pos = position(graphics.guiWidth(), graphics.guiHeight());
			renderAt(graphics, pos[0], pos[1], config.pickaxeBarScale, progress, alpha);
		});
	}

	// ---------------------------------------------------------------- where it sits (movable in the Edit GUI)

	/** The bar's length and thickness, and the space kept around it so it's easy to grab in the Edit GUI. */
	private static final float LENGTH = 36, THICKNESS = 2, PAD = 3;

	private static boolean vertical() {
		return FancyBarsConfig.get().pickaxeBarVertical;
	}

	/** {w, h} including the padding, at the current scale. */
	public static float[] size() {
		float s = FancyBarsConfig.get().pickaxeBarScale;
		float along = (LENGTH + PAD * 2) * s, across = (THICKNESS + PAD * 2) * s;
		return vertical() ? new float[]{across, along} : new float[]{along, across};
	}

	/** Top-left corner: by default just under the crosshair (or just right of it when vertical). */
	public static float[] position(int screenW, int screenH) {
		FancyBarsConfig config = FancyBarsConfig.get();
		float[] size = size();
		float s = config.pickaxeBarScale;
		if (config.pickaxeBarX < 0 || config.pickaxeBarY < 0) {
			if (vertical()) return new float[]{screenW / 2f + 9 - PAD * s, (screenH - size[1]) / 2f};
			return new float[]{(screenW - size[0]) / 2f, screenH / 2f + 9 - PAD * s};
		}
		return new float[]{
				Math.clamp(config.pickaxeBarX * screenW, 0, Math.max(0, screenW - size[0])),
				Math.clamp(config.pickaxeBarY * screenH, 0, Math.max(0, screenH - size[1]))};
	}

	public static void moveTo(float x, float y, int screenW, int screenH) {
		FancyBarsConfig config = FancyBarsConfig.get();
		float[] size = size();
		config.pickaxeBarX = Math.clamp(x, 0, Math.max(0, screenW - size[0])) / screenW;
		config.pickaxeBarY = Math.clamp(y, 0, Math.max(0, screenH - size[1])) / screenH;
	}

	public static void reset() {
		FancyBarsConfig config = FancyBarsConfig.get();
		config.pickaxeBarX = -1;
		config.pickaxeBarY = -1;
		config.pickaxeBarScale = 1;
	}

	/**
	 * A thin pill-shaped bar drawn on exact screen pixels with smooth rounded ends (the same rounded shapes as the rest
	 * of the mod): a faint track and a fill that grows left to right, or bottom to top when vertical.
	 */
	public static void renderAt(net.minecraft.client.gui.GuiGraphicsExtractor g, float x, float y, float scale, float progress, float alpha) {
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		float r = THICKNESS / 2, fill = LENGTH * Mth.clamp(progress, 0f, 1f);
		int track = Theme.night(fade(0xFF000000, 0.45f * alpha)), color = Theme.night(fade(color(progress), alpha));
		if (vertical()) {
			Ring.fillRounded(g, PAD, PAD, THICKNESS, LENGTH, r, track);
			if (fill > 0.05f) Ring.fillRounded(g, PAD, PAD + LENGTH - fill, THICKNESS, fill, r, color);
		} else {
			Ring.fillRounded(g, PAD, PAD, LENGTH, THICKNESS, r, track);
			if (fill > 0.05f) Ring.fillRoundedSmooth(g, PAD, PAD, fill, THICKNESS, r, color);
		}
		pose.popMatrix();
	}

	/** A sample for the Edit GUI: part way through the cooldown, or the real bar when it's running. */
	public static float previewProgress() {
		long now = System.currentTimeMillis();
		return readyAt != 0 && now < readyAt ? Mth.clamp(1f - (readyAt - now) / (float) cooldownMs, 0f, 1f) : 0.6f;
	}

	private static int fade(int argb, float a) {
		return Math.round((argb >>> 24) * Mth.clamp(a, 0f, 1f)) << 24 | argb & 0xFFFFFF;
	}

	private static void chat(String s) {
		long now = System.currentTimeMillis();
		Matcher m = USED.matcher(s);
		if (m.find()) {
			ability = m.group(1);
			usedAt = now;
			cooldownMs = cooldownFor(ability) * 1000L;
			readyAt = now + cooldownMs;
			return;
		}
		if (s.contains(":")) return; // a player's chat
		m = ON_COOLDOWN.matcher(s);
		if (m.find() && (s.contains("ability") || s.contains("Ability"))) {
			setLeft(Long.parseLong(m.group(1)) * 1000L, now);
			return;
		}
		m = AVAILABLE.matcher(s);
		if (m.find() && (COOLDOWNS.containsKey(m.group(1)) || m.group(1).equals(ability))) {
			ability = m.group(1);
			if (usedAt > 0) learn(now - usedAt);
			ready();
		}
	}

	/** Hypixel says this much cooldown is left: line the bar up with it, and work out the full cooldown from it. */
	private static void setLeft(long left, long now) {
		if (left <= 0) {
			if (readyAt != 0) ready();
			return;
		}
		if (readyAt != 0 && Math.abs(readyAt - now - left) <= 1500) return;
		readyAt = now + left;
		long full = usedAt > 0 ? now - usedAt + left : 0;
		if (full >= 10_000 && full <= 600_000) {
			cooldownMs = full;
			learn(full);
		} else if (left > cooldownMs) {
			cooldownMs = left;
		}
	}

	/** Remember the real cooldown for this ability (it depends on your Heart of the Mountain), rounded to seconds. */
	private static void learn(long ms) {
		if (ability.isEmpty() || ms < 10_000 || ms > 600_000) return;
		int secs = Math.round(ms / 1000f);
		Integer old = FancyBarsConfig.get().pickaxeCooldowns.get(ability);
		if (old == null || Math.abs(old - secs) > 1) {
			FancyBarsConfig.get().pickaxeCooldowns.put(ability, secs);
			FancyBarsConfig.save();
		}
	}

	private static void ready() {
		readyAt = 0;
		usedAt = 0;
		becameReady = System.currentTimeMillis();
	}

	/** The tab list's "Pickaxe Ability:" widget, if it's on: the most exact source there is. */
	private static void readTab(Minecraft mc) {
		if (mc.getConnection() == null) return;
		boolean inSection = false;
		StringBuilder seen = new StringBuilder();
		String name = null, value = null;
		List<net.minecraft.client.multiplayer.PlayerInfo> infos = new java.util.ArrayList<>(mc.getConnection().getOnlinePlayers());
		infos.sort(java.util.Comparator.comparing(info -> info.getProfile().name()));
		for (var info : infos) {
			if (info.getTabListDisplayName() == null) continue;
			String line = info.getTabListDisplayName().getString().replaceAll("§.", "").trim();
			if (line.startsWith("Pickaxe Ability")) {
				inSection = true;
				seen.append(line);
				continue;
			}
			if (!inSection) continue;
			if (line.isEmpty() || seen.length() > 300) break;
			seen.append(" | ").append(line);
			Matcher m = TAB_LINE.matcher(line);
			if (m.matches()) {
				name = m.group(1).trim();
				value = m.group(2);
			}
			break;
		}
		String text = seen.toString();
		if (!text.equals(lastTab)) {
			lastTab = text;
			if (!text.isEmpty()) FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Pickaxe Ability tab: {}", text);
		}
		if (name == null || !COOLDOWNS.containsKey(name) && !name.equals(ability)) return;
		ability = name;
		if (value.equals("Available")) {
			// the tab only refreshes every few seconds: right after you use it, it can still say Available
			if (readyAt != 0 && System.currentTimeMillis() - usedAt > 5000) ready();
			return;
		}
		Matcher m = TAB_LINE.matcher(name + ": " + value);
		if (!m.matches() || m.group(3) == null && m.group(4) == null) return;
		long left = ((m.group(3) == null ? 0 : Long.parseLong(m.group(3))) * 60 + (m.group(4) == null ? 0 : Long.parseLong(m.group(4)))) * 1000L;
		setLeft(left, System.currentTimeMillis());
	}

	private static int cooldownFor(String name) {
		Integer learned = FancyBarsConfig.get().pickaxeCooldowns.get(name);
		if (learned != null) return learned;
		return COOLDOWNS.getOrDefault(name, 120);
	}

	private static boolean isMiningTool(ItemStack stack) {
		if (stack.isEmpty()) return false;
		String name = stack.getHoverName().getString();
		if (name.contains("Pickaxe") || name.contains("Drill") || name.contains("Gauntlet") || name.contains("Pickonimbus")) return true;
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null) return false;
		for (var line : lore.lines()) if (line.getString().contains("Breaking Power")) return true;
		return false;
	}

	/** Red at the start of the cooldown, through orange and yellow, to green when ready. */
	private static int color(float p) {
		if (p >= 1f) return 0xFF55FF55;
		int[] stops = {0xFFFF3B3B, 0xFFFF8C1A, 0xFFFFE135, 0xFF9CFF4A};
		float f = p * (stops.length - 1);
		int i = Math.min((int) f, stops.length - 2);
		return lerp(stops[i], stops[i + 1], f - i);
	}

	private static int lerp(int a, int b, float t) {
		int r = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int ca = a >>> shift & 0xFF, cb = b >>> shift & 0xFF;
			r |= Math.round(ca + (cb - ca) * t) << shift;
		}
		return r;
	}
}
