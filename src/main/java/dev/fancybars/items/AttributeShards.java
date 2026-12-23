package dev.fancybars.items;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import dev.fancybars.FancyBarsMod;

/**
 * Attribute shards (Paragon Shard, Molthorn Shard, ...). They all share the item id ATTRIBUTE_SHARD, while the bazaar
 * lists each under its own id (SHARD_PARAGON), so this works out which shard a stack is. The table is bundled, from
 * the NotEnoughUpdates repo.
 */
public final class AttributeShards {
	public static final String ID = "ATTRIBUTE_SHARD";

	/** {@code name} is without "Shard"; {@code head} is "" when the texture isn't known. */
	public record Shard(String bazaarId, String name, String attribute, String rarity, String shardId, String head) {}

	/** The end of a shard's rarity line: "LEGENDARY COMBAT SHARD (ID L54)". */
	private static final Pattern ID_LINE = Pattern.compile("\\bSHARD \\(ID ([A-Z]+\\d+)\\)");
	/** "Paragon Shard", also as "BUY Paragon Shard" (bazaar orders) and "Paragon Shard x3" (reward chests). */
	private static final Pattern NAME = Pattern.compile("^(?:(?:BUY|SELL) )?(?<name>.+?)(?<shard> Shards?)?(?: x(?<count>[\\d,]+))?$");

	private static final Map<String, Shard> BY_ATTRIBUTE = new HashMap<>();
	private static final Map<String, Shard> BY_NAME = new HashMap<>();
	private static final Map<String, Shard> BY_SHARD_ID = new HashMap<>();
	private static final Map<String, Shard> BY_ATTRIBUTE_NAME = new HashMap<>();

	static {
		try (var in = AttributeShards.class.getResourceAsStream("/assets/fancybars/data/shards.json")) {
			if (in != null) {
				var root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
				for (Map.Entry<String, JsonElement> e : root.entrySet()) {
					if (!e.getValue().isJsonArray()) continue;
					JsonArray a = e.getValue().getAsJsonArray();
					Shard s = new Shard(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsString(), a.get(3).getAsString(), a.get(4).getAsString(), a.get(5).getAsString());
					BY_ATTRIBUTE.put(e.getKey(), s);
					BY_NAME.put(s.name().toLowerCase(Locale.ROOT), s);
					BY_SHARD_ID.put(s.shardId(), s);
					BY_ATTRIBUTE_NAME.put(s.attribute().toLowerCase(Locale.ROOT), s);
				}
			}
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't read the shard list", e);
		}
	}

	private AttributeShards() {}

	/** The shard this stack is (as an item or as an icon in a menu), or null if it isn't one. */
	public static @Nullable Shard of(ItemStack stack) {
		if (stack.isEmpty()) return null;
		CompoundTag data = ((dev.fancybars.mixin.CustomDataAccessor) (Object) stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).getTag();
		String id = data.getStringOr("id", "");
		boolean item = id.equals(ID);
		// some other SkyBlock item (Glacite Shard, Shard of the Shredded, ...)
		if (!item && !id.isEmpty()) return null;

		if (item) {
			for (String attribute : data.getCompoundOrEmpty("attributes").keySet()) {
				Shard s = BY_ATTRIBUTE.get(attribute.toLowerCase(Locale.ROOT));
				if (s != null) return s;
			}
		}
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore != null) {
			for (int i = lore.lines().size() - 1; i >= 0; i--) {
				String line = ChatFormatting.stripFormatting(lore.lines().get(i).getString());
				Matcher m = line == null ? null : ID_LINE.matcher(line);
				if (m != null && m.find()) return BY_SHARD_ID.get(m.group(1));
			}
		}
		// menu icons can come without an id: go by the name
		Component custom = stack.get(DataComponents.CUSTOM_NAME);
		if (custom == null) return null;
		String name = custom.getString();
		Shard named = byName(name);
		if (named != null) return named;
		var screen = Minecraft.getInstance().gui.screen();
		String title = screen == null ? "" : screen.getTitle().getString();
		// the Hunting Box leaves "Shard" out of the name; the Attribute Menu shows the attribute ("Slayer Discount IV")
		if (item || title.contains("Hunting Box")) {
			Matcher m = NAME.matcher(plain(name));
			if (m.matches()) {
				Shard s = BY_NAME.get(m.group("name").toLowerCase(Locale.ROOT));
				if (s != null) return s;
			}
		}
		if (title.contains("Attribute Menu")) return BY_ATTRIBUTE_NAME.get(plain(name).replaceFirst(" [IVX]+$", "").toLowerCase(Locale.ROOT));
		return null;
	}

	/** The shard called "Paragon Shard", or null (the name has to say Shard). */
	public static @Nullable Shard byName(String text) {
		Matcher m = NAME.matcher(plain(text));
		return m.matches() && m.group("shard") != null ? BY_NAME.get(m.group("name").toLowerCase(Locale.ROOT)) : null;
	}

	/** How many shards a stack stands for: its size, or the number in "Paragon Shard x3". */
	public static int count(ItemStack stack) {
		Matcher m = NAME.matcher(plain(stack.getHoverName().getString()));
		int written = 1;
		if (m.matches() && m.group("count") != null) {
			try {
				written = Integer.parseInt(m.group("count").replace(",", ""));
			} catch (NumberFormatException ignored) {}
		}
		return Math.max(Math.max(1, stack.getCount()), written);
	}

	/** An icon for the shard, named in its rarity's colour. */
	public static ItemStack icon(Shard shard) {
		ItemStack stack = shard.head().isEmpty() ? new ItemStack(Items.PRISMARINE_SHARD) : RareDropEffect.head(shard.head());
		int color = RarityBackground.color(shard.rarity());
		stack.set(DataComponents.CUSTOM_NAME, Component.literal(shard.name() + " Shard").withStyle(s -> s.withColor(color).withItalic(false)));
		return stack;
	}

	private static String plain(String text) {
		String s = ChatFormatting.stripFormatting(text);
		return s == null ? "" : s.strip();
	}
}
