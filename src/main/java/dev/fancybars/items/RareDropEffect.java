package dev.fancybars.items;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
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
	private static final Pattern DROP = Pattern.compile("^(?!.*:)(?<tier>RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS) DROP!\\s+\\(?(?<item>.+?)\\)?(?:\\s+\\((?:\\+[\\d,.]+%? ?. Magic Find|[\\d.]+% Chance)\\))*$");
	/** "RARE CROP! Overbloom (+250 ☘ Farming Fortune)". */
	private static final Pattern CROP = Pattern.compile("^RARE CROP!\\s+(?<item>[\\w' -]+?)\\s+\\(\\+.*");
	/** The drop tiers, rarest last; the setting is the least rare one that still plays. */
	private static final List<String> TIERS = List.of("RARE", "VERY RARE", "CRAZY RARE", "INSANE", "PRAY TO RNGESUS");

	private RareDropEffect() {}

	public static void init() {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(RareDropEffect::tick);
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

	/** A drop waiting (a few ticks at most) for its item to land in the inventory, so the real icon can be shown. */
	private static String pending;
	private static int pendingTicks;
	/** The name and price shown under the animation, and when it started. */
	private static Component shownName;
	private static String shownPrice;
	/** The exact stack handed to the animation, so only our drop gets the text. */
	private static ItemStack shownStack;

	public static void play(String item) {
		Minecraft.getInstance().execute(() -> {
			ItemValue.ensureLoaded();
			Found found = resolve(item);
			if (found.good()) {
				show(item, found);
			} else {
				// not known by name (runes and the like): give the item a moment to arrive in the inventory
				pending = item;
				pendingTicks = 15;
			}
		});
	}

	private static void tick(Minecraft mc) {
		if (pending == null) return;
		ItemStack inInventory = findInInventory(pending);
		if (inInventory != null || --pendingTicks <= 0) {
			String item = pending;
			pending = null;
			show(item, inInventory != null ? fromStack(inInventory) : resolve(item));
		}
	}

	private static void show(String item, Found found) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		shownStack = found.stack();
		mc.gameRenderer.displayItemActivation(shownStack);
		mc.particleEngine.createTrackingEmitter(mc.player, ParticleTypes.SCRAPE, 30);
		mc.player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1);
		Component name = found.stack().getHoverName();
		// books are all called "Enchanted Book": show the enchant instead
		shownName = found.byText() || ChatFormatting.stripFormatting(name.getString()).isBlank()
				? Component.literal(item).withStyle(ChatFormatting.LIGHT_PURPLE) : name;
		shownPrice = found.price() > 0 ? coins(found.price()) + " coins" : null;
	}

	/** The name and price lines to draw under {@code stack} in the totem animation, or null if it isn't our drop. */
	public static Component[] labelFor(ItemStack stack) {
		if (shownName == null || stack != shownStack) return null;
		return shownPrice == null ? new Component[]{shownName}
				: new Component[]{shownName, Component.literal(shownPrice).withStyle(ChatFormatting.GOLD)};
	}

	private static String coins(double v) {
		if (v >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
		if (v >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
		if (v >= 1e4) return String.format(Locale.ROOT, "%.1fk", v / 1e3);
		return String.format(Locale.ROOT, "%,.0f", v);
	}

	// ---------------------------------------------------------------- finding the item

	/** The icon to show and what one is worth (-1 when unknown); good = a real icon, not the chest stand-in. */
	/** {@code byText}: label it with the drop text (books, runes, stand-ins), not the stack's own name. */
	private record Found(ItemStack stack, double price, boolean good, boolean byText) {
		Found(ItemStack stack, double price, boolean good) {
			this(stack, price, good, !good);
		}
	}

	private static final Pattern BOOK = Pattern.compile("^(?:Enchanted Book \\((?<enchant>.+?) (?<level>[IVXLC]+)\\)?|(?<enchant2>.+?) (?<level2>[IVXLC]+) Book)$");
	private static final Pattern RUNE = Pattern.compile("^(?:[^A-Za-z]+ )?(?<rune>[A-Za-z' -]+?) Rune (?<level>[IVX]+)$");

	/** Slayer and other book drops are announced by the enchant alone: "Big Brain III". */
	private static final Pattern BARE_ENCHANT = Pattern.compile("^(?<enchant>[A-Za-z' -]+?) (?<level>[IVX]+)$");

	private static Found resolve(String name) {
		Matcher book = BOOK.matcher(name);
		if (book.matches()) {
			String enchant = book.group("enchant") != null ? book.group("enchant") : book.group("enchant2");
			String level = book.group("level") != null ? book.group("level") : book.group("level2");
			return enchantedBook(enchant, level);
		}
		Matcher rune = RUNE.matcher(name);
		if (rune.matches()) {
			// runes go to the Rune Sack, never the inventory: use the real rune head from the bundled table
			String[] known = runeInfo(rune.group("rune"));
			int level = roman(rune.group("level"));
			if (known != null) return new Found(head(known[1]), ItemValue.valueOf(known[0] + "_RUNE_" + level), true, true);
			String id = rune.group("rune").strip().toUpperCase(Locale.ROOT).replace(' ', '_').replace("'", "") + "_RUNE_" + level;
			// a rune newer than the table: any rune head beats a chest
			String[] stand = runeInfo("enchant");
			return new Found(stand != null ? head(stand[1]) : new ItemStack(Items.PRISMARINE_CRYSTALS), ItemValue.valueOf(id), true, true);
		}
		Matcher bare = BARE_ENCHANT.matcher(name);
		if (bare.matches() && enchantKey(bare.group("enchant")) != null) return enchantedBook(bare.group("enchant"), bare.group("level"));
		// shards ("Paragon Shard") aren't in the item list
		AttributeShards.Shard shard = AttributeShards.byName(name);
		if (shard != null) return new Found(AttributeShards.icon(shard), ItemValue.valueOf(shard.bazaarId()), true);
		ItemStack inInventory = findInInventory(name);
		if (inInventory != null) return fromStack(inInventory);
		ItemRepo.Entry entry = byName(name);
		if (entry != null) return new Found(entry.stack().copy(), ItemValue.valueOf(entry.id()), true);
		// "Something IV" that's no item we know: an enchant newer than the enchant list
		if (bare.matches()) return enchantedBook(bare.group("enchant"), bare.group("level"));
		try {
			ItemStack tracked = dev.fancybars.dungeons.RareDropTracker.icon(name);
			if (!tracked.is(Items.CHEST)) return new Found(tracked.copy(), -1, true);
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] No icon for rare drop " + name, e);
		}
		return new Found(new ItemStack(Items.CHEST), -1, false);
	}

	private static Found fromStack(ItemStack stack) {
		ItemStack one = stack.copyWithCount(1);
		return new Found(one, ItemValue.stackValue(one), true);
	}

	/** Letters, digits and spaces only, lower case ("◆ Ice Rune I" → "ice rune i"). */
	private static String plain(String text) {
		String s = ChatFormatting.stripFormatting(text);
		return s == null ? "" : s.replaceAll("[^A-Za-z0-9 ']", "").strip().replaceAll(" +", " ").toLowerCase(Locale.ROOT);
	}

	private static ItemStack findInInventory(String name) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return null;
		String want = plain(name);
		if (want.isEmpty()) return null;
		var inv = mc.player.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && plain(s.getHoverName().getString()).equals(want)) return s;
		}
		return null;
	}

	private static Map<String, ItemRepo.Entry> byNameMap = Map.of();
	private static int byNameFrom = -1;

	private static ItemRepo.Entry byName(String name) {
		List<ItemRepo.Entry> entries = ItemRepo.entries();
		if (entries.size() != byNameFrom) {
			Map<String, ItemRepo.Entry> map = new HashMap<>();
			for (ItemRepo.Entry e : entries) map.putIfAbsent(plain(e.name()), e);
			byNameMap = map;
			byNameFrom = entries.size();
		}
		return byNameMap.get(plain(name));
	}

	private static Found enchantedBook(String enchant, String level) {
		String key = enchantKey(enchant);
		double price = key == null ? -1 : ItemValue.valueOf("ENCHANTMENT_" + key.toUpperCase(Locale.ROOT) + "_" + roman(level));
		return new Found(new ItemStack(Items.ENCHANTED_BOOK), price, true, true);
	}

	/** Rune name as it shows ("End", "Prancin' Pumpkin") → {rune type, head texture}, from the bundled table. */
	private static Map<String, String[]> runes;

	private static String[] runeInfo(String shown) {
		if (runes == null) {
			Map<String, String[]> map = new HashMap<>();
			try (var in = RareDropEffect.class.getResourceAsStream("/assets/fancybars/data/runes.json")) {
				if (in != null) {
					var root = com.google.gson.JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
					for (var e : root.entrySet()) {
						if (!e.getValue().isJsonArray()) continue;
						var a = e.getValue().getAsJsonArray();
						map.put(e.getKey(), new String[]{a.get(0).getAsString(), a.get(1).getAsString()});
					}
				}
			} catch (Exception e) {
				FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Couldn't read rune list", e);
			}
			runes = map;
		}
		return runes.get(shown.strip().toLowerCase(Locale.ROOT));
	}

	/** A player head wearing the given skin texture. */
	public static ItemStack head(String hash) {
		ItemStack head = new ItemStack(Items.PLAYER_HEAD);
		try {
			String value = java.util.Base64.getEncoder().encodeToString(("{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}")
					.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			com.mojang.authlib.properties.PropertyMap map = net.minecraft.util.ExtraCodecs.PROPERTY_MAP.parse(com.mojang.serialization.JsonOps.INSTANCE,
					com.google.gson.JsonParser.parseString("[{\"name\":\"textures\",\"value\":\"" + value + "\"}]")).getOrThrow();
			head.set(net.minecraft.core.component.DataComponents.PROFILE, net.minecraft.world.item.component.ResolvableProfile.createResolved(
					new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(hash.getBytes(java.nio.charset.StandardCharsets.UTF_8)), "rune", map)));
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Couldn't build rune head", e);
		}
		return head;
	}

	/** Enchant name as it shows ("Chimera") → its id ("ultimate_chimera"), from the enchant list. */
	private static Map<String, String> enchantKeys;

	private static String enchantKey(String shown) {
		if (enchantKeys == null) {
			Map<String, String> map = new HashMap<>();
			try (var in = RareDropEffect.class.getResourceAsStream("/assets/fancybars/data/enchants.json")) {
				if (in != null) {
					var root = com.google.gson.JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
					for (var e : root.entrySet()) map.put(e.getValue().getAsJsonArray().get(0).getAsString().toLowerCase(Locale.ROOT), e.getKey());
				}
			} catch (Exception e) {
				FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Couldn't read enchant list", e);
			}
			enchantKeys = map;
		}
		return enchantKeys.get(shown.toLowerCase(Locale.ROOT));
	}

	private static int roman(String r) {
		int total = 0, prev = 0;
		for (int i = r.length() - 1; i >= 0; i--) {
			int v = switch (r.charAt(i)) {
				case 'I' -> 1;
				case 'V' -> 5;
				case 'X' -> 10;
				case 'L' -> 50;
				case 'C' -> 100;
				default -> 0;
			};
			total += v < prev ? -v : v;
			prev = Math.max(prev, v);
		}
		return total;
	}
}
