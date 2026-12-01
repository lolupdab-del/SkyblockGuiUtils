package dev.fancybars.spotify;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;

/**
 * Spotify through the official Web API: log in once in your browser (PKCE, no password ever touches the mod),
 * then see what's playing and control it. Reading what's playing works on any account; controlling playback
 * (pause, skip, volume, seek, shuffle, repeat) is a Spotify Premium feature.
 */
public final class Spotify {
	public static final int PORT = 43821;
	public static final String REDIRECT = "http://127.0.0.1:" + PORT + "/callback";
	private static final String SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing";
	private static final Path TOKEN_FILE = FancyBarsMod.CONFIG_DIR.resolve("spotify.json");
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	/** What's playing right now. */
	public static final class State {
		public boolean active;
		public boolean playing;
		public String title = "";
		public String artist = "";
		public String album = "";
		public String artUrl = "";
		public long progressMs;
		public long durationMs;
		public int volume = -1;
		public boolean shuffle;
		/** off, context or track. */
		public String repeat = "off";
		public String device = "";
		/** When this state was fetched, to move the progress bar smoothly between polls. */
		long fetchedAt;

		public long progressNow() {
			if (!playing) return progressMs;
			return Math.min(durationMs, progressMs + (Util.getMillis() - fetchedAt));
		}
	}

	private static volatile State state = new State();
	private static @Nullable String accessToken;
	private static long accessExpires;
	private static @Nullable String refreshToken;
	private static volatile String status = "";
	private static volatile boolean busy;
	private static long nextPoll;
	private static int artCounter;
	/** The login listener that's waiting for Spotify's redirect, if any. */
	private static volatile @Nullable ServerSocket pendingLogin;

	private Spotify() {}

	public static void init() {
		loadTokens();
		dev.fancybars.util.Perf.onTick("Tick Spotify", mc -> {
			FancyBarsConfig config = FancyBarsConfig.get();
			if (config.spotifyEnabled && config.spotifyBrokeMode) {
				// Broke Mode: read the song from the Spotify app itself (no login needed)
				wasBroke = true;
				if (busy) return;
				long now = Util.getMillis();
				if (now < nextPoll) return;
				nextPoll = now + 1000;
				busy = true;
				CompletableFuture.runAsync(() -> state = applyHolds(BrokeMode.poll(state)), FancyBarsMod.VIRTUAL_THREAD_EXECUTOR).whenComplete((v, e) -> busy = false);
				return;
			}
			if (wasBroke) {
				wasBroke = false;
				BrokeMode.stop();
				state = new State();
			}
			if (!config.spotifyEnabled || refreshToken == null || busy) return;
			long now = Util.getMillis();
			if (now < nextPoll) return;
			boolean watching = mc.gui.screen() instanceof SpotifyScreen || config.spotifyHud
					|| config.spotifyInventory && mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen;
			nextPoll = now + (watching ? (state.playing ? 1500 : 4000) : 10000);
			busy = true;
			CompletableFuture.runAsync(Spotify::poll, FancyBarsMod.VIRTUAL_THREAD_EXECUTOR).whenComplete((v, e) -> busy = false);
		});
	}

	public static State state() {
		return state;
	}

	private static boolean wasBroke;

	public static boolean brokeMode() {
		boolean on = FancyBarsConfig.get().spotifyBrokeMode;
		if (on) wasBroke = true;
		return on;
	}

	public static boolean connected() {
		return refreshToken != null || brokeMode();
	}

	public static String status() {
		return status;
	}

	// ---------------------------------------------------------------- Login (Authorization Code + PKCE)

	public static void login() {
		String clientId = FancyBarsConfig.get().spotifyClientId.trim();
		if (clientId.isEmpty()) {
			status = "Paste your Client ID first";
			return;
		}
		String verifier = randomString(64);
		String challenge;
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
			challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
		} catch (Exception e) {
			status = "Couldn't start login";
			return;
		}
		String stateParam = randomString(16);
		String url = "https://accounts.spotify.com/authorize?client_id=" + enc(clientId) + "&response_type=code&redirect_uri=" + enc(REDIRECT)
				+ "&code_challenge_method=S256&code_challenge=" + challenge + "&state=" + stateParam + "&scope=" + enc(SCOPES);
		// pressing Connect again replaces the old login instead of failing with "address in use"
		ServerSocket old = pendingLogin;
		if (old != null) {
			try {
				old.close();
			} catch (Exception ignored) {
			}
		}
		ServerSocket server;
		try {
			server = new ServerSocket();
			server.setReuseAddress(true);
			server.bind(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), PORT), 1);
			server.setSoTimeout(180_000);
		} catch (Exception e) {
			status = "Port " + PORT + " is busy. Restart Minecraft and press Connect once.";
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't open the Spotify login port", e);
			return;
		}
		pendingLogin = server;
		status = "Waiting for you to log in in your browser…";
		FancyBarsMod.VIRTUAL_THREAD_EXECUTOR.execute(() -> waitForCallback(server, clientId, verifier, stateParam));
		Util.getPlatform().openUri(url);
	}

	/** A tiny one-shot web server on 127.0.0.1 that catches Spotify's redirect with the login code. */
	private static void waitForCallback(ServerSocket server, String clientId, String verifier, String expectedState) {
		try (server) {
			while (true) {
				try (Socket socket = server.accept()) {
					BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
					String line = in.readLine();
					if (line == null || !line.startsWith("GET /callback")) {
						respond(socket, 404, "Not found");
						continue;
					}
					String query = line.split(" ")[1];
					Map<String, String> params = new HashMap<>();
					int q = query.indexOf('?');
					if (q >= 0) {
						for (String pair : query.substring(q + 1).split("&")) {
							int eq = pair.indexOf('=');
							if (eq > 0) params.put(pair.substring(0, eq), java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
						}
					}
					if (params.containsKey("error") || !expectedState.equals(params.get("state")) || !params.containsKey("code")) {
						respond(socket, 400, "<h2>Spotify login was cancelled or failed.</h2><p>You can close this tab and try again in Minecraft.</p>");
						status = "Login cancelled";
						return;
					}
					boolean ok = exchange("grant_type=authorization_code&code=" + enc(params.get("code")) + "&redirect_uri=" + enc(REDIRECT)
							+ "&client_id=" + enc(clientId) + "&code_verifier=" + enc(verifier));
					respond(socket, 200, ok ? "<h2>SkyblockGuiUtils is connected to Spotify!</h2><p>You can close this tab and go back to Minecraft.</p>"
							: "<h2>Couldn't finish the Spotify login.</h2><p>Check the Client ID and redirect URI, then try again.</p>");
					status = ok ? "Connected" : "Login failed (check the Client ID / redirect URI)";
					nextPoll = 0;
					return;
				}
			}
		} catch (java.net.SocketTimeoutException e) {
			status = "Login timed out, press Connect to try again";
		} catch (java.net.SocketException e) {
			// closed because Connect was pressed again: the new login takes over
		} catch (Exception e) {
			status = "Login failed: " + e.getMessage();
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Spotify login failed", e);
		} finally {
			if (pendingLogin == server) pendingLogin = null;
		}
	}

	private static void respond(Socket socket, int code, String html) throws Exception {
		byte[] body = ("<html><body style=\"font-family:sans-serif;background:#0b1430;color:#e8eefa;text-align:center;padding-top:60px\">" + html + "</body></html>")
				.getBytes(StandardCharsets.UTF_8);
		OutputStream out = socket.getOutputStream();
		out.write(("HTTP/1.1 " + code + " OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
		out.write(body);
		out.flush();
	}

	private static synchronized boolean exchange(String form) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create("https://accounts.spotify.com/api/token"))
					.header("Content-Type", "application/x-www-form-urlencoded").timeout(Duration.ofSeconds(15))
					.POST(HttpRequest.BodyPublishers.ofString(form)).build();
			HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Spotify token request failed: {} {}", response.statusCode(), response.body());
				if (response.statusCode() == 400 && form.startsWith("grant_type=refresh_token")) disconnect();
				return false;
			}
			JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
			accessToken = json.get("access_token").getAsString();
			accessExpires = System.currentTimeMillis() + json.get("expires_in").getAsLong() * 1000 - 30_000;
			if (json.has("refresh_token")) refreshToken = json.get("refresh_token").getAsString();
			saveTokens();
			return true;
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Spotify token request failed", e);
			return false;
		}
	}

	private static @Nullable String token() {
		if (refreshToken == null) return null;
		if (accessToken == null || System.currentTimeMillis() > accessExpires) {
			String clientId = FancyBarsConfig.get().spotifyClientId.trim();
			if (!exchange("grant_type=refresh_token&refresh_token=" + enc(refreshToken) + "&client_id=" + enc(clientId))) return null;
		}
		return accessToken;
	}

	public static void disconnect() {
		accessToken = null;
		refreshToken = null;
		state = new State();
		status = "Disconnected";
		try {
			Files.deleteIfExists(TOKEN_FILE);
		} catch (Exception ignored) {
		}
	}

	private static void loadTokens() {
		try {
			if (!Files.exists(TOKEN_FILE)) return;
			JsonObject json = JsonParser.parseString(Files.readString(TOKEN_FILE)).getAsJsonObject();
			if (json.has("refresh_token")) refreshToken = json.get("refresh_token").getAsString();
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't read Spotify login", e);
		}
	}

	private static void saveTokens() {
		try {
			JsonObject json = new JsonObject();
			if (refreshToken != null) json.addProperty("refresh_token", refreshToken);
			Files.createDirectories(TOKEN_FILE.getParent());
			Files.writeString(TOKEN_FILE, json.toString());
		} catch (Exception e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't save Spotify login", e);
		}
	}

	// ---------------------------------------------------------------- Playback state

	private static void poll() {
		String token = token();
		if (token == null) return;
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.spotify.com/v1/me/player?additional_types=episode"))
					.header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(10)).GET().build();
			HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() == 204 || response.body().isBlank()) {
				state = new State();
				status = "Nothing playing. Start Spotify on any device.";
				return;
			}
			if (response.statusCode() == 401) {
				accessToken = null;
				return;
			}
			if (response.statusCode() == 429) {
				nextPoll = Util.getMillis() + 10_000;
				return;
			}
			if (response.statusCode() != 200) return;
			JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
			State s = new State();
			s.active = true;
			s.fetchedAt = Util.getMillis();
			s.playing = bool(json, "is_playing");
			s.progressMs = json.has("progress_ms") && !json.get("progress_ms").isJsonNull() ? json.get("progress_ms").getAsLong() : 0;
			s.shuffle = bool(json, "shuffle_state");
			s.repeat = json.has("repeat_state") ? json.get("repeat_state").getAsString() : "off";
			if (json.has("device") && json.get("device").isJsonObject()) {
				JsonObject device = json.getAsJsonObject("device");
				s.device = str(device, "name");
				s.volume = device.has("volume_percent") && !device.get("volume_percent").isJsonNull() ? device.get("volume_percent").getAsInt() : -1;
			}
			if (json.has("item") && json.get("item").isJsonObject()) {
				JsonObject item = json.getAsJsonObject("item");
				s.title = str(item, "name");
				s.durationMs = item.has("duration_ms") ? item.get("duration_ms").getAsLong() : 0;
				StringBuilder artists = new StringBuilder();
				if (item.has("artists")) {
					for (JsonElement a : item.getAsJsonArray("artists")) {
						if (!artists.isEmpty()) artists.append(", ");
						artists.append(str(a.getAsJsonObject(), "name"));
					}
				} else if (item.has("show")) {
					artists.append(str(item.getAsJsonObject("show"), "name"));
				}
				s.artist = artists.toString();
				JsonObject album = item.has("album") ? item.getAsJsonObject("album") : item.has("show") ? item.getAsJsonObject("show") : null;
				if (album != null) {
					s.album = str(album, "name");
					if (album.has("images")) {
						JsonArray images = album.getAsJsonArray("images");
						// biggest image (640 px) so the art stays sharp
						String best = "";
						int bestSize = 0;
						for (JsonElement img : images) {
							JsonObject o = img.getAsJsonObject();
							int w = o.has("width") && !o.get("width").isJsonNull() ? o.get("width").getAsInt() : 300;
							if (w > bestSize) {
								bestSize = w;
								best = str(o, "url");
							}
						}
						if (best.isEmpty() && !images.isEmpty()) best = str(images.get(0).getAsJsonObject(), "url");
						s.artUrl = best;
					}
				}
			}
			state = applyHolds(s);
			status = "Connected";
		} catch (Exception e) {
			FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Spotify poll failed", e);
		}
	}

	private static boolean bool(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsBoolean();
	}

	private static String str(JsonObject o, String key) {
		return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
	}

	// ---------------------------------------------------------------- Controls (Premium)

	private static void command(String method, String path) {
		FancyBarsMod.VIRTUAL_THREAD_EXECUTOR.execute(() -> {
			String token = token();
			if (token == null) return;
			try {
				HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("https://api.spotify.com/v1/me/player" + path))
						.header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(10));
				builder.method(method, HttpRequest.BodyPublishers.noBody());
				HttpResponse<String> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
				if (response.statusCode() == 403) status = "Controls need Spotify Premium";
				else if (response.statusCode() == 404) status = "No active device. Start playing in Spotify first.";
				// refresh soon so the GUI catches up
				nextPoll = Util.getMillis() + 350;
			} catch (Exception e) {
				FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Spotify command failed", e);
			}
		});
	}

	public static void togglePlay() {
		State s = state;
		s.progressMs = s.progressNow();
		s.playing = !s.playing;
		HELD_PLAYING.set(s.playing);
		s.fetchedAt = Util.getMillis();
		if (brokeMode()) {
			BrokeMode.playPause();
			return;
		}
		command("PUT", s.playing ? "/play" : "/pause");
	}

	public static void next() {
		if (brokeMode()) {
			BrokeMode.next();
			return;
		}
		command("POST", "/next");
	}

	public static void previous() {
		if (brokeMode()) {
			BrokeMode.previous();
			return;
		}
		command("POST", "/previous");
	}

	// Spotify takes a moment to apply a change, so polls right after it still report the old value; keep showing the
	// value you picked until Spotify catches up (or 4 s pass) instead of flicking back and forth
	private static final dev.fancybars.util.Held<Integer> HELD_VOLUME = new dev.fancybars.util.Held<>(4000);
	private static final dev.fancybars.util.Held<Boolean> HELD_PLAYING = new dev.fancybars.util.Held<>(4000);
	private static final dev.fancybars.util.Held<Boolean> HELD_SHUFFLE = new dev.fancybars.util.Held<>(4000);
	private static final dev.fancybars.util.Held<String> HELD_REPEAT = new dev.fancybars.util.Held<>(4000);
	private static volatile long heldProgress = -1;
	private static volatile long heldProgressAt;
	private static volatile long progressHeldUntil;

	private static State applyHolds(State s) {
		long now = Util.getMillis();
		s.volume = HELD_VOLUME.filter(s.volume);
		boolean wasPlaying = s.playing;
		s.playing = HELD_PLAYING.filter(s.playing);
		if (s.playing != wasPlaying) s.fetchedAt = now;
		s.shuffle = HELD_SHUFFLE.filter(s.shuffle);
		s.repeat = HELD_REPEAT.filter(s.repeat);
		if (heldProgress >= 0) {
			long expected = heldProgress + (s.playing ? now - heldProgressAt : 0);
			if (now < progressHeldUntil && Math.abs(s.progressMs - expected) > 2500) {
				s.progressMs = expected;
				s.fetchedAt = now;
			} else heldProgress = -1;
		}
		return s;
	}

	public static void setVolume(int percent) {
		state.volume = Math.clamp(percent, 0, 100);
		HELD_VOLUME.set(state.volume);
		if (brokeMode()) {
			BrokeMode.setVolume(state.volume);
			return;
		}
		command("PUT", "/volume?volume_percent=" + state.volume);
	}

	public static void seek(long ms) {
		State s = state;
		s.progressMs = Math.clamp(ms, 0, s.durationMs);
		heldProgress = s.progressMs;
		heldProgressAt = Util.getMillis();
		progressHeldUntil = heldProgressAt + 4000;
		s.fetchedAt = Util.getMillis();
		if (brokeMode()) {
			BrokeMode.seek(s.progressMs);
			return;
		}
		command("PUT", "/seek?position_ms=" + s.progressMs);
	}

	public static void toggleShuffle() {
		if (brokeMode()) return;
		state.shuffle = !state.shuffle;
		HELD_SHUFFLE.set(state.shuffle);
		command("PUT", "/shuffle?state=" + state.shuffle);
	}

	public static void cycleRepeat() {
		String next = switch (state.repeat) {
			case "off" -> "context";
			case "context" -> "track";
			default -> "off";
		};
		state.repeat = next;
		HELD_REPEAT.set(next);
		if (brokeMode()) return;
		command("PUT", "/repeat?state=" + next);
	}

	// ---------------------------------------------------------------- Album art

	private static final Map<String, java.awt.image.BufferedImage> ORIGINALS = new java.util.concurrent.ConcurrentHashMap<>();
	private static final Map<String, Identifier> ART_TEXTURES = new java.util.concurrent.ConcurrentHashMap<>();
	private static final java.util.Set<String> ART_PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * Album cover as a texture of exactly {@code pixels} x {@code pixels} real screen pixels, resized in high quality
	 * and with anti-aliased rounded corners baked in, so it's drawn 1:1 and never looks pixelated.
	 */
	public static @Nullable Identifier art(String url, int pixels, float cornerFraction) {
		if (url == null || url.isEmpty() || pixels <= 0) return null;
		String key = url + "@" + pixels + "@" + Math.round(cornerFraction * 100);
		Identifier id = ART_TEXTURES.get(key);
		if (id != null) return id;
		java.awt.image.BufferedImage original = ORIGINALS.get(url);
		if (original == null) {
			if (ART_PENDING.add(url)) {
				FancyBarsMod.VIRTUAL_THREAD_EXECUTOR.execute(() -> {
					try {
						HttpResponse<byte[]> response = HTTP.send(HttpRequest.newBuilder(URI.create(hiRes(url))).timeout(Duration.ofSeconds(15)).GET().build(),
								HttpResponse.BodyHandlers.ofByteArray());
						java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(new ByteArrayInputStream(response.body()));
						if (image != null) ORIGINALS.put(url, image);
					} catch (Exception e) {
						FancyBarsMod.LOGGER.debug("[SkyblockGuiUtils] Album art download failed", e);
					} finally {
						ART_PENDING.remove(url);
					}
				});
			}
			return null;
		}
		if (ART_PENDING.add(key)) {
			FancyBarsMod.VIRTUAL_THREAD_EXECUTOR.execute(() -> {
				try {
					int[] argb = resizeRounded(original, pixels, cornerFraction);
					Minecraft.getInstance().execute(() -> {
						NativeImage tex = new NativeImage(pixels, pixels, false);
						for (int y = 0; y < pixels; y++) for (int x = 0; x < pixels; x++) tex.setPixel(x, y, argb[y * pixels + x]);
						Identifier texId = FancyBarsMod.id("spotify/art_" + artCounter++);
						DynamicTexture texture = new DynamicTexture(() -> "SkyblockGuiUtils album art", tex);
						Minecraft.getInstance().getTextureManager().register(texId, texture);
						dev.fancybars.util.gui.GpuUpload.upload(texture);
						ART_TEXTURES.put(key, texId);
						ART_PENDING.remove(key);
						if (ART_TEXTURES.size() > 24) {
							for (String old : new java.util.ArrayList<>(ART_TEXTURES.keySet())) {
								if (!old.startsWith(url) && ART_TEXTURES.size() > 12) Minecraft.getInstance().getTextureManager().release(ART_TEXTURES.remove(old));
							}
						}
						if (ORIGINALS.size() > 6) ORIGINALS.keySet().removeIf(u -> !u.equals(url));
					});
				} catch (Exception e) {
					ART_PENDING.remove(key);
				}
			});
		}
		return null;
	}

	/** Spotify CDN art comes in 64 / 300 / 640 px versions; always fetch the 640 px one. */
	private static String hiRes(String url) {
		return url.replace("ab67616d00004851", "ab67616d0000b273").replace("ab67616d00001e02", "ab67616d0000b273");
	}

	/** Smooth multi-step downscale + anti-aliased rounded-corner mask. */
	private static int[] resizeRounded(java.awt.image.BufferedImage source, int size, float cornerFraction) {
		java.awt.image.BufferedImage current = source;
		int w = source.getWidth();
		int h = source.getHeight();
		// halve with bilinear until close, then one bicubic step: avoids the shimmer of a single big downscale
		while (w / 2 >= size && h / 2 >= size) {
			w /= 2;
			h /= 2;
			current = scaled(current, w, h, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		}
		current = scaled(current, size, size, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		// rounded mask drawn 4x bigger and shrunk = clean edges
		int ss = size * 4;
		java.awt.image.BufferedImage mask = new java.awt.image.BufferedImage(ss, ss, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = mask.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(java.awt.Color.WHITE);
		float r = ss * cornerFraction * 2;
		g.fill(new java.awt.geom.RoundRectangle2D.Float(0, 0, ss, ss, r, r));
		g.dispose();
		java.awt.image.BufferedImage small = scaled(mask, size, size, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		int[] out = current.getRGB(0, 0, size, size, null, 0, size);
		int[] m = small.getRGB(0, 0, size, size, null, 0, size);
		for (int i = 0; i < out.length; i++) {
			int alpha = (m[i] >>> 24);
			out[i] = (alpha << 24) | (out[i] & 0xFFFFFF);
		}
		return out;
	}

	private static java.awt.image.BufferedImage scaled(java.awt.image.BufferedImage src, int w, int h, Object interpolation) {
		java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = dst.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, interpolation);
		g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(src, 0, 0, w, h, null);
		g.dispose();
		return dst;
	}

	// ---------------------------------------------------------------- Helpers

	private static String enc(String s) {
		return URLEncoder.encode(s, StandardCharsets.UTF_8);
	}

	private static String randomString(int length) {
		String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
		SecureRandom random = new SecureRandom();
		StringBuilder sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
		return sb.toString();
	}

	public static String time(long ms) {
		long s = ms / 1000;
		return s / 60 + ":" + String.format("%02d", s % 60);
	}
}
