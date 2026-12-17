package dev.fancybars.kuudra;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.commands.Commands;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.gui.Theme;

/**
 * Kuudra Party Finder autokick: when someone joins your Kuudra group through the Party Finder, their Kuudra runs and
 * magical power are looked up (through the mod's lookup service) and they're kicked if they're under your limits.
 */
public final class KuudraKick {
	/** Kuudra groups say "joined the group!"; dungeon groups say "joined the dungeon group!". */
	private static final Pattern PF_JOINED = Pattern.compile("^Party Finder > (?:\\[[^]]+] )?(\\w{1,16}) joined the group!");
	/** The tiers as the lookup service names them, Basic to Infernal. */
	public static final String[] TIERS = {"basic", "hot", "burning", "fiery", "infernal"};
	private static final long CACHE_MS = 5 * 60_000;
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private record Stats(int[] runs, int magicalPower, long at) {}

	private static final Map<String, Stats> CACHE = new ConcurrentHashMap<>();

	private KuudraKick() {}

	/** Turned off (and hidden from the menu) until the Hypixel API app is approved. */
	public static final boolean AVAILABLE = false;

	public static void init() {
		if (!AVAILABLE) return;
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay) return;
			String text = ChatFormatting.stripFormatting(message.getString());
			if (text != null) onChat(text.trim());
		});
	}

	private static void onChat(String text) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (!c.kuudraKick) return;
		Matcher m = PF_JOINED.matcher(text);
		if (!m.find()) return;
		String name = m.group(1);
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && name.equalsIgnoreCase(mc.player.getGameProfile().name())) return;
		FancyBarsMod.VIRTUAL_THREAD_EXECUTOR.execute(() -> check(name));
	}

	private static void check(String name) {
		try {
			Stats stats = stats(name);
			Minecraft.getInstance().execute(() -> decide(name, stats));
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Kuudra check for " + name + " failed: " + e.getMessage());
			Minecraft.getInstance().execute(() -> say(Component.translatable("fancybars.kuudraKick.failed", name, String.valueOf(e.getMessage())).withStyle(ChatFormatting.GRAY)));
		}
	}

	/** Runs counted for the limit: one tier, or every tier added up. */
	public static int counted(int[] runs, int tier) {
		if (tier >= 1 && tier <= TIERS.length) return runs[tier - 1];
		int total = 0;
		for (int r : runs) total += r;
		return total;
	}

	private static void decide(String name, Stats stats) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (!c.kuudraKick) return;
		int runs = counted(stats.runs(), c.kuudraKickTier);
		int mp = stats.magicalPower();
		boolean lowRuns = runs < c.kuudraKickMinRuns;
		boolean lowMp = mp < c.kuudraKickMinMp;
		Component tier = Component.translatable("fancybars.kuudraKick.tier." + c.kuudraKickTier);
		MutableComponent line = Component.literal(name + ": ").withStyle(ChatFormatting.WHITE)
				.append(Component.literal(runs + " ").withStyle(lowRuns ? ChatFormatting.RED : ChatFormatting.GREEN))
				.append(tier.copy().withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" runs, ").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(mp + " ").withStyle(lowMp ? ChatFormatting.RED : ChatFormatting.GREEN))
				.append(Component.literal("MP").withStyle(ChatFormatting.GRAY));
		if (lowRuns || lowMp) {
			line.append(Component.literal(" - kicking").withStyle(ChatFormatting.RED));
			say(line);
			// tell them why in party chat first (the queue sends these in order, about a second apart)
			Commands.send("pc " + reason(name, runs, mp, lowRuns, lowMp, tier.getString()));
			Commands.send("p kick " + name);
		} else {
			say(line);
		}
	}

	/** "Kicking Name: 12/50 Infernal runs, 980/1200 MP" (only the stats that are too low). */
	private static String reason(String name, int runs, int mp, boolean lowRuns, boolean lowMp, String tier) {
		FancyBarsConfig c = FancyBarsConfig.get();
		StringBuilder out = new StringBuilder("Kicking ").append(name).append(": ");
		if (lowRuns) out.append(runs).append('/').append(c.kuudraKickMinRuns).append(' ').append(tier).append(" runs");
		if (lowRuns && lowMp) out.append(", ");
		if (lowMp) out.append(mp).append('/').append(c.kuudraKickMinMp).append(" MP");
		return out.toString();
	}

	// ---------------------------------------------------------------- lookup service

	/**
	 * The mod's own lookup service (worker/kuudra-worker.js, a Cloudflare Worker). It holds the Hypixel API key, so
	 * nobody types a key into the mod, which Hypixel's API policy forbids for public mods.
	 */
	static final String LOOKUP_URL = "https://sgu-lookup.lolupdab.workers.dev";

	/** Name → UUID from this PC (Mojang refuses the lookup service's servers). Falls back to sending the name. */
	private static String uuid(String name) {
		try {
			HttpResponse<String> mojang = HTTP.send(HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
					.timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
			if (mojang.statusCode() == 200) {
				String id = JsonParser.parseString(mojang.body()).getAsJsonObject().get("id").getAsString();
				if (id.matches("[0-9a-fA-F]{32}")) return id;
			}
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Mojang lookup for " + name + " failed", e);
		}
		return name;
	}

	private static Stats stats(String name) throws Exception {
		String key = name.toLowerCase(Locale.ROOT);
		Stats cached = CACHE.get(key);
		if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_MS) return cached;

		HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(URI.create(LOOKUP_URL + "/kuudra/" + uuid(name)))
				.header("User-Agent", "SkyblockGuiUtils/" + FancyBarsMod.VERSION)
				.timeout(Duration.ofSeconds(20)).GET().build(), HttpResponse.BodyHandlers.ofString());
		JsonObject body;
		try {
			body = JsonParser.parseString(response.body()).getAsJsonObject();
		} catch (Exception e) {
			throw new Exception("lookup service error " + response.statusCode());
		}
		if (response.statusCode() != 200) throw new Exception(body.has("error") ? body.get("error").getAsString() : "lookup service error " + response.statusCode());

		int[] runs = new int[TIERS.length];
		JsonObject r = obj(body, "runs");
		if (r != null) {
			for (int i = 0; i < TIERS.length; i++) runs[i] = r.has(TIERS[i]) ? r.get(TIERS[i]).getAsInt() : 0;
		}
		int mp = body.has("mp") ? body.get("mp").getAsInt() : 0;

		Stats stats = new Stats(runs, mp, System.currentTimeMillis());
		CACHE.put(key, stats);
		return stats;
	}

	private static JsonObject obj(JsonObject parent, String name) {
		JsonElement e = parent.get(name);
		return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
	}

	private static void say(Component message) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) mc.player.sendSystemMessage(Theme.chatPrefix().append(message));
	}
}
