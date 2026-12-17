package dev.fancybars.chat;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.gui.Theme;

/**
 * Emoji in chat: :skull: (or a real emoji character) shows as a Twemoji picture. The pictures are a bitmap font
 * bundled with the mod (assets/fancybars/font/emoji_s1..4, one per GUI scale so they stay sharp). Twemoji by
 * Twitter and contributors (https://github.com/jdecked/twemoji), graphics licensed CC-BY 4.0.
 */
public final class Emoji {
	public record E(int cp, String code) {
		public String shortcode() {
			return ":" + code + ":";
		}

		public String character() {
			return new String(Character.toChars(cp));
		}
	}

	/** One piece of a message: plain text, or an emoji. */
	public record Seg(@Nullable String text, @Nullable E emoji) {}

	/** Short names for the popular ones (also suggested first). Everything else uses its Unicode name. */
	/** Short names for the popular ones (also the "Popular" order in the picker). Everything else uses its Unicode name. */
	private static final Object[] ALIASES = {
			0x1F602, "joy", 0x1F62D, "sob", 0x1F480, "skull", 0x2764, "heart", 0x1F525, "fire", 0x1F44D, "thumbsup",
			0x1F60D, "heart_eyes", 0x1F923, "rofl", 0x1F914, "thinking", 0x1F64F, "pray", 0x1F62E, "open_mouth", 0x1F440, "eyes",
			0x1F97A, "pleading", 0x1F60E, "sunglasses", 0x1F622, "cry", 0x1F621, "rage", 0x1F644, "eyeroll", 0x1F60A, "blush",
			0x1F389, "tada", 0x1F44F, "clap", 0x1F4AF, "100", 0x2728, "sparkles", 0x1F973, "party", 0x1F970, "smiling_hearts",
			0x1F600, "grinning", 0x1F603, "smiley", 0x1F604, "smile", 0x1F601, "grin", 0x1F606, "laughing", 0x1F605, "sweat_smile",
			0x1F609, "wink", 0x1F618, "kiss", 0x1F60B, "yum", 0x1F61B, "tongue", 0x1F61C, "wink_tongue", 0x1F92A, "zany",
			0x1F642, "slight_smile", 0x1F643, "upside_down", 0x1F60F, "smirk", 0x1F612, "unamused", 0x1F610, "neutral",
			0x1F611, "expressionless", 0x1F928, "raised_eyebrow", 0x1F9D0, "monocle", 0x1F913, "nerd", 0x1F929, "star_struck",
			0x1F633, "flushed", 0x1F631, "scream", 0x1F628, "fearful", 0x1F630, "cold_sweat", 0x1F625, "sad_relieved",
			0x1F614, "pensive", 0x1F61E, "disappointed", 0x1F629, "weary", 0x1F62B, "tired_face", 0x1F971, "yawn",
			0x1F634, "sleeping", 0x1F60C, "relieved", 0x1F620, "angry", 0x1F624, "triumph", 0x1F92F, "mind_blown",
			0x1F62C, "grimace", 0x1F635, "dizzy_face", 0x1F974, "woozy", 0x1F922, "nauseated", 0x1F92E, "vomit",
			0x1F975, "hot_face", 0x1F976, "cold_face", 0x1F637, "mask", 0x1F910, "zipper_mouth", 0x1F911, "money_mouth",
			0x1F917, "hug", 0x1F92D, "hand_over_mouth", 0x1F92B, "shush", 0x1F925, "liar", 0x1F920, "cowboy",
			0x1F972, "smile_tear", 0x1F979, "holding_tears", 0x1FAE0, "melting", 0x1FAE1, "salute", 0x1FAE3, "peeking",
			0x1F608, "smiling_imp", 0x1F47F, "imp", 0x1F921, "clown", 0x1F47B, "ghost", 0x1F47D, "alien", 0x1F916, "robot",
			0x1F4A9, "poop", 0x1F648, "see_no_evil", 0x1F649, "hear_no_evil", 0x1F64A, "speak_no_evil", 0x1F5FF, "moai",
			0x1F937, "shrug", 0x1F926, "facepalm", 0x1F44E, "thumbsdown", 0x1F44C, "ok_hand", 0x270C, "v", 0x1F91E, "crossed_fingers",
			0x1F918, "metal", 0x1F919, "call_me", 0x1F44B, "wave", 0x1F44A, "punch", 0x1F4AA, "muscle", 0x1F64C, "raised_hands",
			0x1F91D, "handshake", 0x1F449, "point_right", 0x1F448, "point_left", 0x1F446, "point_up", 0x1F447, "point_down",
			0x1F496, "sparkling_heart", 0x1F495, "two_hearts", 0x1F494, "broken_heart", 0x1F9E1, "orange_heart",
			0x1F49B, "yellow_heart", 0x1F49A, "green_heart", 0x1F499, "blue_heart", 0x1F49C, "purple_heart",
			0x1F5A4, "black_heart", 0x1F90D, "white_heart", 0x1F498, "cupid", 0x2B50, "star", 0x1F31F, "glowing_star",
			0x26A1, "zap", 0x1F4A5, "boom", 0x1F4A6, "sweat_drops", 0x1F4A8, "dash", 0x1F4A4, "zzz", 0x2705, "check",
			0x274C, "x", 0x26A0, "warning", 0x1F6A8, "siren", 0x1F48E, "gem", 0x1F4B0, "moneybag", 0x1F4B8, "money_wings",
			0x1F3C6, "trophy", 0x1F947, "first_place", 0x1F381, "gift", 0x1F382, "cake", 0x1F355, "pizza", 0x1F37A, "beer",
			0x2615, "coffee", 0x1F3AE, "video_game", 0x1F3B5, "note", 0x1F3B6, "notes", 0x1F4F1, "phone", 0x1F4F8, "camera",
			0x1F4A1, "bulb", 0x1F512, "lock", 0x2694, "swords", 0x1F5E1, "dagger", 0x1F3F9, "bow", 0x1F6E1, "shield",
			0x2620, "skull_crossbones", 0x1F409, "dragon", 0x1F577, "spider", 0x1F9DF, "zombie", 0x1F40D, "snake",
			0x1F43A, "wolf", 0x1F431, "cat", 0x1F436, "dog", 0x1F984, "unicorn", 0x1F308, "rainbow", 0x2600, "sun",
			0x1F319, "moon", 0x2744, "snowflake", 0x1F30A, "wave_water", 0x1F680, "rocket", 0x1F383, "pumpkin",
			0x1F384, "xmas_tree", 0x1F37E, "champagne", 0x1F451, "crown", 0x1F9E0, "brain", 0x1F445, "tongue_out",
			0x1F444, "lips", 0x1F48B, "kiss_mark", 0x1F4AC, "speech", 0x1F4AD, "thought", 0x1F51D, "top",
	};

	private static final List<E> ALL = new ArrayList<>();
	private static final List<E> POPULAR = new ArrayList<>();
	private static final Map<String, E> BY_CODE = new HashMap<>();
	private static final Map<Integer, E> BY_CP = new HashMap<>();
	private static final FontDescription[] FONTS = new FontDescription[5];

	static {
		for (int s = 1; s <= 4; s++) FONTS[s] = new FontDescription.Resource(FancyBarsMod.id("emoji_s" + s));
		FONTS[0] = FONTS[1];
		Map<Integer, String> alias = new LinkedHashMap<>();
		for (int i = 0; i < ALIASES.length; i += 2) alias.put((Integer) ALIASES[i], (String) ALIASES[i + 1]);
		// only the emoji that are in the bundled font
		try (InputStream in = Emoji.class.getResourceAsStream("/assets/fancybars/data/emoji.txt")) {
			if (in != null) {
				BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
				for (String line; (line = reader.readLine()) != null; ) {
					if (line.isBlank()) continue;
					int cp = Integer.parseInt(line.trim(), 16);
					String code = alias.get(cp);
					if (code == null) {
						String name = Character.getName(cp);
						if (name == null) continue;
						code = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
					}
					if (BY_CODE.containsKey(code)) continue;
					E e = new E(cp, code);
					ALL.add(e);
					BY_CODE.put(code, e);
					BY_CP.put(cp, e);
				}
			}
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't read the emoji list", e);
		}
		for (int cp : alias.keySet()) {
			E e = BY_CP.get(cp);
			if (e != null) POPULAR.add(e);
		}
	}

	private Emoji() {}

	public static List<E> all() {
		return Collections.unmodifiableList(ALL);
	}

	public static @Nullable E byCode(String code) {
		return BY_CODE.get(code.toLowerCase(Locale.ROOT));
	}

	/** Emoji whose name contains {@code query}; popular ones and names that start with it come first. */
	public static List<E> search(String query, int limit) {
		String q = query.toLowerCase(Locale.ROOT);
		List<E> starts = new ArrayList<>();
		List<E> contains = new ArrayList<>();
		for (E e : POPULAR) if (e.code().startsWith(q)) starts.add(e);
		for (E e : ALL) {
			if (starts.contains(e)) continue;
			if (e.code().startsWith(q)) starts.add(e);
			else if (q.length() >= 2 && e.code().contains(q)) contains.add(e);
		}
		starts.addAll(contains);
		return starts.size() > limit ? new ArrayList<>(starts.subList(0, limit)) : starts;
	}

	/** Splits text into plain parts and emoji (:shortcodes: and real emoji characters). */
	public static List<Seg> parse(String text) {
		List<Seg> out = new ArrayList<>();
		StringBuilder plain = new StringBuilder();
		int i = 0;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (c == ':') {
				int end = text.indexOf(':', i + 1);
				if (end > i + 1 && end - i <= 64) {
					E e = BY_CODE.get(text.substring(i + 1, end).toLowerCase(Locale.ROOT));
					if (e != null) {
						flush(out, plain);
						out.add(new Seg(null, e));
						i = end + 1;
						continue;
					}
				}
			}
			int cp = text.codePointAt(i);
			int len = Character.charCount(cp);
			E e = BY_CP.get(cp);
			if (e != null) {
				flush(out, plain);
				out.add(new Seg(null, e));
				// the "show as emoji" marker that often follows is part of it
				if (i + len < text.length() && text.charAt(i + len) == '️') len++;
			} else {
				plain.appendCodePoint(cp);
			}
			i += len;
		}
		flush(out, plain);
		return out;
	}

	private static void flush(List<Seg> out, StringBuilder plain) {
		if (plain.isEmpty()) return;
		out.add(new Seg(plain.toString(), null));
		plain.setLength(0);
	}

	// ---------------------------------------------------------------- chat

	/** The emoji font for the current GUI scale (each one is drawn pixel-for-pixel at its scale). */
	public static FontDescription font() {
		return FONTS[Math.min(4, Theme.guiScale())];
	}

	/** An emoji as text: its picture, not tinted by the message colour and without a text shadow. */
	public static MutableComponent component(E e, Style around) {
		return Component.literal(e.character()).withStyle(around.withFont(font()).withColor(0xFFFFFF).withShadowColor(0));
	}

	/** The message with every :shortcode: and emoji character turned into its picture (or the message itself if it has none). */
	public static Component replace(Component message) {
		if (!FancyBarsConfig.get().chatEmoji) return message;
		List<Object[]> pieces = new ArrayList<>(); // {style, text}
		boolean[] any = {false};
		message.visit((style, text) -> {
			pieces.add(new Object[]{style, text});
			if (!any[0] && (text.indexOf(':') >= 0 || hasEmojiChar(text))) {
				for (Seg s : parse(text)) {
					if (s.emoji() != null) {
						any[0] = true;
						break;
					}
				}
			}
			return Optional.empty();
		}, Style.EMPTY);
		if (!any[0]) return message;
		MutableComponent out = Component.empty();
		for (Object[] piece : pieces) {
			Style style = (Style) piece[0];
			String text = (String) piece[1];
			// Hypixel puts § colour codes inside the text: carry the active ones past each emoji
			String carry = "";
			for (Seg s : parse(text)) {
				if (s.emoji() != null) {
					out.append(component(s.emoji(), style));
				} else {
					out.append(Component.literal(carry + s.text()).withStyle(style));
					carry = activeCodes(carry + s.text());
				}
			}
		}
		return out;
	}

	private static boolean hasEmojiChar(String text) {
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			if (BY_CP.containsKey(cp)) return true;
			i += Character.charCount(cp);
		}
		return false;
	}

	/** The § formatting codes still in effect at the end of {@code text} (a colour code resets the others). */
	private static String activeCodes(String text) {
		StringBuilder codes = new StringBuilder();
		for (int i = 0; i + 1 < text.length(); i++) {
			if (text.charAt(i) != '§') continue;
			char code = Character.toLowerCase(text.charAt(i + 1));
			if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f') || code == 'r') codes.setLength(0);
			if (code != 'r') codes.append('§').append(code);
			i++;
		}
		return codes.toString();
	}
}
