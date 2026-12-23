package dev.fancybars.combat;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector4f;

import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.phys.Vec3;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;

/**
 * Enderman slayer: when a Voidgloom Seraph starts its laser phase it's mounted on an invisible armor stand and can't be
 * damaged. The seconds left are shown over the middle of the boss, drawn with the HUD so nothing in the world covers it.
 * Timed like Skyblocker: 8 seconds from the boss's first mount, ignoring the quick remount early in the phase.
 */
public final class VoidgloomLasers {
	/** The boss sits for 8 seconds from its first mount (invulnerable for the last 6, per the wiki; Skyblocker uses the same 8). */
	private static final long PHASE_MS = 8000;

	/** A new phase can't start this soon after the last (the boss briefly dismounts once early in each phase). */
	private static final long DEBOUNCE_MS = 10_000;
	/** How long the boss may be off its mount mid-phase and still be in the same phase. */
	private static final long GAP_MS = 2500;

	private static final class Phase {
		long start;
		long lastRiding;
		boolean mine;
	}

	/** Your boss → its current laser phase. */
	private static final Map<UUID, Phase> PHASES = new HashMap<>();
	/** Riding endermen already logged as someone else's boss. */
	private static final java.util.Set<UUID> NOT_MINE = new java.util.HashSet<>();

	/** Where to draw this frame: screen x, y (0..1) and the seconds left; filled while rendering the world. */
	private static final java.util.List<float[]> LABELS = new java.util.ArrayList<>();

	private VoidgloomLasers() {}

	public static void init() {
		LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
			LABELS.clear();
			FancyBarsConfig c = FancyBarsConfig.get();
			Minecraft mc = Minecraft.getInstance();
			if (!c.voidgloomLasers || mc.level == null || mc.player == null || !SkyblockLocation.isOnSkyblock()) {
				PHASES.clear();
				return;
			}
			CameraRenderState camera = context.levelState().cameraRenderState;
			Vec3 cam = camera.pos;
			float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
			long now = System.currentTimeMillis();
			for (Entity e : mc.level.entitiesForRendering()) {
				// riding something = laser phase (ordinary endermen never ride anything)
				if (!(e instanceof EnderMan boss) || !boss.isAlive() || boss.distanceToSqr(mc.player) > 48 * 48) continue;
				UUID id = boss.getUUID();
				Phase phase = PHASES.get(id);
				if (boss.getVehicle() != null) {
					// the first mount starts the phase; the quick dismount and remount early in it don't restart it (as Skyblocker)
					if (phase == null || now - phase.start > DEBOUNCE_MS) {
						phase = new Phase();
						phase.start = now;
						PHASES.put(id, phase);
					}
					phase.lastRiding = now;
				}
				if (phase == null || now - phase.lastRiding > GAP_MS) continue;
				// whose boss it is only decides whether it's shown, never when the timer started
				if (!phase.mine) {
					phase.mine = !c.voidgloomLasersOwnOnly || spawnedByMe(boss, mc);
					if (!phase.mine) {
						if (NOT_MINE.add(id)) FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Voidgloom laser phase skipped: no \"(you)'s SLAYER BOSS\" tag near the boss. Names nearby: " + namesNear(boss, mc));
						continue;
					}
					FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Voidgloom laser phase shown, " + (now - phase.start) + " ms after the boss mounted");
				}
				double left = (PHASE_MS - (now - phase.start)) / 1000.0;
				if (left <= 0) continue;

				// the boss's middle, projected to the screen
				float x = (float) (Mth.lerp(pt, boss.xOld, boss.getX()) - cam.x);
				float y = (float) (Mth.lerp(pt, boss.yOld, boss.getY()) + boss.getBbHeight() / 2 - cam.y);
				float z = (float) (Mth.lerp(pt, boss.zOld, boss.getZ()) - cam.z);
				Vector4f p = new Vector4f(x, y, z, 1);
				camera.viewRotationMatrix.transform(p);
				camera.projectionMatrix.transform(p);
				if (p.w <= 0.05f) continue; // behind you
				LABELS.add(new float[]{(p.x / p.w + 1) / 2, (1 - p.y / p.w) / 2, (float) left});
			}
			finishPhases(now);
			if (NOT_MINE.size() > 50) NOT_MINE.clear();
		});
		dev.fancybars.util.Perf.attachElementAfter(VanillaHudElements.CHAT, FancyBarsMod.id("voidgloom_lasers"), (graphics, delta) -> render(graphics));
	}

	/** Phases that are over (logged, to check the timing). */
	private static void finishPhases(long now) {
		for (Iterator<Phase> it = PHASES.values().iterator(); it.hasNext(); ) {
			Phase phase = it.next();
			if (now - phase.lastRiding <= GAP_MS) continue;
			it.remove();
			long length = phase.lastRiding - phase.start;
			FancyBarsMod.LOGGER.info("[SkyblockGuiUtils] Voidgloom laser phase lasted " + length + " ms");
		}
	}

	private static void render(GuiGraphicsExtractor graphics) {
		if (LABELS.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		float scale = FancyBarsConfig.get().voidgloomLasersScale;
		for (float[] l : LABELS) {
			float left = l[2];
			ChatFormatting color = left <= 1.5 ? ChatFormatting.GREEN : left <= 4 ? ChatFormatting.YELLOW : ChatFormatting.RED;
			Component label = Component.literal(String.format(Locale.ROOT, "%.1fs", left)).withStyle(color, ChatFormatting.BOLD);
			float sx = l[0] * graphics.guiWidth(), sy = l[1] * graphics.guiHeight();
			int w = mc.font.width(label);
			var pose = graphics.pose();
			pose.pushMatrix();
			pose.translate(sx, sy);
			pose.scale(scale, scale);
			graphics.fill(-w / 2 - 2, -6, w / 2 + 2, 6, 0x60000000);
			graphics.centeredText(mc.font, label, 0, -4, 0xFFFFFFFF);
			pose.popMatrix();
		}
	}

	/** Whether a "YourName's SLAYER BOSS" tag is with this boss (the boss's nametags float a few blocks above it). */
	private static boolean spawnedByMe(EnderMan boss, Minecraft mc) {
		String me = mc.player.getGameProfile().name().toLowerCase(java.util.Locale.ROOT);
		boolean anyOwner = false;
		for (Entity other : mc.level.getEntities(boss, boss.getBoundingBox().inflate(6, 8, 6))) {
			if (other.getCustomName() == null) continue;
			String text = ChatFormatting.stripFormatting(other.getCustomName().getString());
			if (text != null && BossTagHud.isOwnerTag(text.strip())) anyOwner = true;
			// "Name's SLAYER BOSS" (or the older "Spawned by: Name"), possibly with a rank in front of the name
			if (text != null && BossTagHud.ownedBy(text.strip(), me)) return true;
		}
		// no owner tag visible at all (it can be hidden or out of range): count it when you're the closest player
		if (!anyOwner) return mc.level.getNearestPlayer(boss, 20) == mc.player;
		return false;
	}

	/** The names around a boss, for the log when the owner check fails. */
	private static String namesNear(EnderMan boss, Minecraft mc) {
		StringBuilder out = new StringBuilder();
		for (Entity other : mc.level.getEntities(boss, boss.getBoundingBox().inflate(6, 8, 6))) {
			if (other.getCustomName() == null) continue;
			if (!out.isEmpty()) out.append(" | ");
			out.append(ChatFormatting.stripFormatting(other.getCustomName().getString()));
		}
		return out.isEmpty() ? "(no named entities)" : out.toString();
	}
}
