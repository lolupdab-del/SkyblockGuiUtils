package dev.fancybars.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix3x2fStack;

import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;
import dev.fancybars.util.gui.Theme;

/**
 * Boss stats display: your slayer boss's nametags (name and health, time left, hits) copied off its head into a panel
 * on screen, with Hypixel's own colours. The boss is found from its "YourName's SLAYER BOSS" tag (older: "Spawned by: you"); the other tags in the same
 * stack above it are the ones shown.
 */
public final class BossTagHud {
	private static final int PAD = 5;
	private static final int LINE_H = 11;

	private static List<Component> lines = List.of();
	private static long lastSeen;

	private BossTagHud() {}

	public static void init() {
		dev.fancybars.util.Perf.onTick("Tick BossTagHud", mc -> {
			if (!FancyBarsConfig.get().bossTagEnabled || mc.player == null || mc.level == null || !SkyblockLocation.isOnSkyblock()) {
				lines = List.of();
				return;
			}
			List<Component> found = read(mc);
			if (found != null) {
				lines = found;
				lastSeen = System.currentTimeMillis();
			} else if (System.currentTimeMillis() - lastSeen > 1500) {
				// a short grace period, so the panel doesn't flicker when the tags respawn between phases
				lines = List.of();
			}
		});
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.CHAT, FancyBarsMod.id("boss_tag"), (graphics, delta) -> {
			Minecraft mc = Minecraft.getInstance();
			if (lines.isEmpty() || !FancyBarsConfig.get().bossTagEnabled || mc.player == null || !dev.fancybars.util.HudVisibility.allowed()) return;
			float[] pos = position(graphics.guiWidth(), graphics.guiHeight());
			renderAt(graphics, pos[0], pos[1], FancyBarsConfig.get().bossTagScale, 1, false);
		});
	}

	/** The tags over your boss, top to bottom, or null when there's no boss of yours nearby. */
	private static List<Component> read(Minecraft mc) {
		String me = mc.player.getGameProfile().name().toLowerCase(Locale.ROOT);
		AABB around = mc.player.getBoundingBox().inflate(48);
		Entity owner = null;
		// any entity type: the tags are usually armour stands, but the laser timer's check (which works) doesn't rely on it
		for (Entity e : mc.level.getEntities((Entity) null, around, e -> e.getCustomName() != null && !(e instanceof net.minecraft.world.entity.player.Player))) {
			String text = plain(e.getCustomName());
			if (ownedBy(text, me)) {
				owner = e;
				break;
			}
		}
		if (owner == null) {
			debugMiss(mc, around);
			return null;
		}
		// the boss's tags sit right on top of each other (within about 0.3 blocks of the owner tag)
		AABB stack = new AABB(owner.getX() - 0.6, owner.getY() - 1, owner.getZ() - 0.6, owner.getX() + 0.6, owner.getY() + 1, owner.getZ() + 0.6);
		List<Entity> tags = new ArrayList<>(mc.level.getEntities((Entity) null, stack,
				e -> e.getCustomName() != null && !(e instanceof net.minecraft.world.entity.player.Player) && (e instanceof ArmorStand || e.isCustomNameVisible())));
		if (!loggedHit) {
			loggedHit = true;
			StringBuilder names = new StringBuilder();
			for (Entity t : tags) names.append(" | ").append(t.getType().toShortString()).append(String.format(Locale.ROOT, " y%+.1f ", t.getY() - owner.getY())).append(plain(t.getCustomName()));
			FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Boss stats: found your boss's tags:" + names);
		}
		if (!tags.contains(owner)) tags.add(owner);
		tags.sort(Comparator.comparingDouble((Entity e) -> e.getY()).reversed());
		boolean showOwner = FancyBarsConfig.get().bossTagShowOwner;
		List<Component> out = new ArrayList<>();
		for (Entity tag : tags) {
			String text = plain(tag.getCustomName());
			if (text.isBlank()) continue;
			if (!showOwner && isOwnerTag(text)) continue;
			if (OTHER_TAGS.matcher(text).matches()) continue;
			// damage numbers ("632,638", "✧12,345✧") fly through it: skip lines with no letters, apart from the timer
			if (!text.matches(".*[A-Za-z].*") && !TIMER.matcher(text).matches()) continue;
			out.add(tag.getCustomName());
		}
		return out.isEmpty() ? null : out;
	}

	/** Tags that can float near the boss but aren't its own: power orbs ("Overflux 31s") and the like. */
	private static final java.util.regex.Pattern TIMER = java.util.regex.Pattern.compile("^\\d{1,2}:\\d{2}$");
	private static final java.util.regex.Pattern OTHER_TAGS = java.util.regex.Pattern.compile("^(?:Radiant|Mana Flux|Overflux|Plasmaflux|SOS Flare|Warning Flare|Alert Flare)(?: \\d+s)?$");
	/** "lol_beih's SLAYER BOSS" (now), possibly with a rank or symbols in front of the name. */
	private static final java.util.regex.Pattern OWNER_NOW = java.util.regex.Pattern.compile("^(?:.*[\\s\\]])?(?<name>[A-Za-z0-9_]{1,16})'s SLAYER BOSS$");

	/** Whether this tag is a slayer boss's owner tag ("Name's SLAYER BOSS", or the older "Spawned by: Name"). */
	public static boolean isOwnerTag(String plain) {
		return plain.contains("Spawned by") || plain.endsWith("'s SLAYER BOSS");
	}

	/** Whether this owner tag names you ({@code meLower} is your name in lower case). */
	public static boolean ownedBy(String plain, String meLower) {
		java.util.regex.Matcher m = OWNER_NOW.matcher(plain);
		if (m.matches()) return m.group("name").equalsIgnoreCase(meLower);
		return plain.contains("Spawned by") && plain.toLowerCase(Locale.ROOT).matches(".*\\b" + java.util.regex.Pattern.quote(meLower) + "\\b.*");
	}

	private static boolean loggedHit;
	private static long lastMissLog;

	/** When there's a boss tag around that we didn't take as yours, log what's there (every 20s at most). */
	private static void debugMiss(Minecraft mc, AABB around) {
		long now = System.currentTimeMillis();
		if (now - lastMissLog < 20_000) return;
		StringBuilder names = new StringBuilder();
		boolean bossy = false;
		for (Entity e : mc.level.getEntities((Entity) null, around, e -> e.getCustomName() != null && !(e instanceof net.minecraft.world.entity.player.Player))) {
			String text = plain(e.getCustomName());
			if (isOwnerTag(text) || text.contains("❤") && text.contains("/")) bossy = true;
			if (names.length() < 1500) names.append(" | ").append(e.getType().toShortString()).append(' ').append(text);
		}
		if (!bossy) return;
		lastMissLog = now;
		FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Boss stats: no \"" + mc.player.getGameProfile().name() + "'s SLAYER BOSS\" tag found. Named entities nearby:" + names);
	}

	private static String plain(Component c) {
		String s = ChatFormatting.stripFormatting(c.getString());
		return s == null ? "" : s.strip();
	}

	// ---------------------------------------------------------------- drawing

	private static List<Component> shown(boolean sample) {
		if (!sample || !lines.isEmpty()) return lines;
		List<Component> l = new ArrayList<>();
		l.add(Component.literal("☠ ").withStyle(ChatFormatting.DARK_RED).append(Component.literal("Voidgloom Seraph IV ").withStyle(ChatFormatting.AQUA))
				.append(Component.literal("21.3M").withStyle(ChatFormatting.GREEN)).append(Component.literal("❤").withStyle(ChatFormatting.RED)));
		l.add(Component.literal("03:12").withStyle(ChatFormatting.RED));
		if (FancyBarsConfig.get().bossTagShowOwner) l.add(Component.literal(Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getGameProfile().name() : "You").withStyle(ChatFormatting.AQUA).append(Component.literal("'s SLAYER BOSS").withStyle(ChatFormatting.RED, ChatFormatting.BOLD)));
		return l;
	}

	public static int[] size(boolean sample) {
		Font font = Minecraft.getInstance().font;
		List<Component> l = shown(sample);
		int w = 40;
		for (Component c : l) w = Math.max(w, font.width(c));
		return new int[]{w + PAD * 2, Math.max(1, l.size()) * LINE_H + PAD * 2 - 2};
	}

	public static float[] position(int screenW, int screenH) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (c.bossTagX < 0 || c.bossTagY < 0) {
			int[] size = size(true);
			return new float[]{(screenW - size[0] * c.bossTagScale) / 2f, 34};
		}
		return new float[]{c.bossTagX * screenW, c.bossTagY * screenH};
	}

	public static void renderAt(GuiGraphicsExtractor graphics, float x, float y, float scale, float alpha, boolean sample) {
		Font font = Minecraft.getInstance().font;
		int a = Math.round(alpha * 255);
		int[] size = size(sample);
		List<Component> l = shown(sample);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.scale(scale, scale);
		if (FancyBarsConfig.get().bossTagBackground) Theme.hudPanel(graphics, 0, 0, size[0], size[1], 4, 0.85f, a);
		float ty = PAD;
		for (Component line : l) {
			// centred, like the tags are over the boss
			graphics.text(font, line, (size[0] - font.width(line)) / 2, Math.round(ty), a << 24 | 0xFFFFFF, true);
			ty += LINE_H;
		}
		pose.popMatrix();
	}
}
