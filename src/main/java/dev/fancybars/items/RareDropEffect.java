package dev.fancybars.items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.items.list.ItemRepo;
import dev.fancybars.util.SkyblockLocation;

/**
 * Rare drop animation (idea from Skyblocker's special effects): on a rare drop the dropped item pops up in the middle of
 * the screen like a Totem of Undying, with sparkles around you and the challenge-complete sound.
 */
public final class RareDropEffect {
	/** "CRAZY RARE DROP! Warden Heart (+250% ✯ Magic Find)" and the like; player chat (with ":") never matches. */
	private static final Pattern DROP = Pattern.compile("^(?!.*:)(?<tier>RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS) DROP!\\s+\\(?(?<item>.+?)\\)?(?:\\s+\\(\\+[\\d,.]+%? ?. Magic Find\\))?$");
	/** "RARE CROP! Overbloom (+250 ☘ Farming Fortune)". */
	private static final Pattern CROP = Pattern.compile("^RARE CROP!\\s+(?<item>[\\w' -]+?)\\s+\\(\\+.*");
	/** The drop tiers, rarest last; the setting is the least rare one that still plays. */
	private static final List<String> TIERS = List.of("RARE", "VERY RARE", "CRAZY RARE", "INSANE", "PRAY TO RNGESUS");

	private RareDropEffect() {}

	public static void init() {
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			String text = ChatFormatting.stripFormatting(message.getString());
			if (text != null) onChat(text.strip());
		});
	}

	private static void onChat(String text) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (!c.rareDropEffect || !SkyblockLocation.isOnSkyblock()) return;
		Matcher m = DROP.matcher(text);
		if (m.matches()) {
			if (TIERS.indexOf(m.group("tier")) >= c.rareDropEffectMin) play(m.group("item").strip());
			return;
		}
		m = CROP.matcher(text);
		if (m.matches()) play(m.group("item").strip());
	}

	/** Dungeon chest rare rewards (from the rare drop tracker). */
	public static void dungeonDrop(String item) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (c.rareDropEffect && c.rareDropEffectDungeon) play(item);
	}

	public static void play(String item) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player == null) return;
			mc.gameRenderer.displayItemActivation(stackFor(item));
			mc.particleEngine.createTrackingEmitter(mc.player, ParticleTypes.SCRAPE, 30);
			mc.player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1);
		});
	}

	// ---------------------------------------------------------------- item icons

	private static Map<String, ItemStack> byName = Map.of();
	private static int byNameFrom = -1;

	/** The item list's icon for a drop name, else the dungeon tracker's, else a chest. */
	private static ItemStack stackFor(String name) {
		if (name.startsWith("Enchanted Book")) return new ItemStack(Items.ENCHANTED_BOOK);
		List<ItemRepo.Entry> entries = ItemRepo.entries();
		if (entries.size() != byNameFrom) {
			Map<String, ItemStack> map = new HashMap<>();
			for (ItemRepo.Entry e : entries) {
				String plain = ChatFormatting.stripFormatting(e.name());
				if (plain != null) map.putIfAbsent(plain.strip().toLowerCase(java.util.Locale.ROOT), e.stack());
			}
			byName = map;
			byNameFrom = entries.size();
		}
		ItemStack stack = byName.get(name.toLowerCase(java.util.Locale.ROOT));
		if (stack != null && !stack.isEmpty()) return stack.copy();
		try {
			return dev.fancybars.dungeons.RareDropTracker.icon(name).copy();
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] No icon for rare drop " + name, e);
			return new ItemStack(Items.CHEST);
		}
	}
}
