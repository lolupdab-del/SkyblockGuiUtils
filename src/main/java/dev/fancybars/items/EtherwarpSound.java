package dev.fancybars.items;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;

import org.lwjgl.stb.STBVorbis;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;

/**
 * Replaces Hypixel's etherwarp sound (an ender dragon hurt sound at a low pitch) with one you pick: a few Minecraft
 * sounds, the osu! hit click, or any .ogg / .wav file you put in the sounds folder.
 */
public final class EtherwarpSound {
	/** Hypixel plays the etherwarp as entity.ender_dragon.hurt at this pitch. */
	private static final float ETHERWARP_PITCH = 0.53968257f;
	private static final String FILE = "file:";
	private static final String OSU = "osu";

	public record Option(String key, Component label) {}

	private record Preset(String key, String label, SoundEvent sound) {}

	private static final Preset[] PRESETS = {
			new Preset("xp", "XP Orb", SoundEvents.EXPERIENCE_ORB_PICKUP),
			new Preset("levelup", "Level Up", SoundEvents.PLAYER_LEVELUP),
			new Preset("amethyst", "Amethyst Chime", SoundEvents.AMETHYST_BLOCK_CHIME),
			new Preset("pling", "Note Block Pling", SoundEvents.NOTE_BLOCK_PLING.value()),
			new Preset("bell", "Bell", SoundEvents.BELL_BLOCK),
			new Preset("enderman", "Enderman Teleport", SoundEvents.ENDERMAN_TELEPORT),
			new Preset("pop", "Item Pop", SoundEvents.ITEM_PICKUP),
	};

	/** Decoded audio by key, so a sound is only read from disk once. */
	private static final Map<String, Decoded> CACHE = new ConcurrentHashMap<>();

	private record Decoded(AudioFormat format, byte[] pcm) {}

	private EtherwarpSound() {}

	public static Path folder() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("fancybars").resolve("sounds");
	}

	public static void openFolder() {
		try {
			Files.createDirectories(folder());
		} catch (IOException ignored) {
		}
		Util.getPlatform().openPath(folder());
	}

	/** Every choice: Hypixel's own sound, the presets, then your files. */
	public static List<Option> options() {
		List<Option> out = new ArrayList<>();
		out.add(new Option("", Component.translatable("fancybars.etherwarpSound.default")));
		for (Preset p : PRESETS) out.add(new Option(p.key(), Component.literal(p.label())));
		out.add(new Option(OSU, Component.literal("osu! Click")));
		for (String name : files()) out.add(new Option(FILE + name, Component.literal(name)));
		return out;
	}

	private static List<String> files() {
		List<String> names = new ArrayList<>();
		try {
			Files.createDirectories(folder());
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder())) {
				for (Path path : stream) if (Files.isRegularFile(path) && supported(path.getFileName().toString())) names.add(path.getFileName().toString());
			}
		} catch (IOException e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't read the sounds folder", e);
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	public static boolean supported(String name) {
		String n = name.toLowerCase(Locale.ROOT);
		return n.endsWith(".ogg") || n.endsWith(".wav");
	}

	/** Copies dropped sound files into the sounds folder; returns how many were added. */
	public static int addFiles(List<Path> paths) {
		int added = 0;
		for (Path path : paths) {
			String name = path.getFileName().toString();
			if (!supported(name) || !Files.isRegularFile(path)) continue;
			try {
				Files.createDirectories(folder());
				Files.copy(path, folder().resolve(name), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				CACHE.remove(FILE + name);
				added++;
			} catch (IOException e) {
				FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't copy sound " + name, e);
			}
		}
		return added;
	}

	// ---------------------------------------------------------------- detection

	/** True when this sound packet is your etherwarp and was replaced (so Minecraft shouldn't play it). */
	public static boolean onSoundPacket(ClientboundSoundPacket packet) {
		FancyBarsConfig c = FancyBarsConfig.get();
		if (c.etherwarpSound == null || c.etherwarpSound.isEmpty() || !SkyblockLocation.isOnSkyblock()) return false;
		if (!packet.getSound().value().location().equals(SoundEvents.ENDER_DRAGON_HURT.location())) return false;
		if (Math.abs(packet.getPitch() - ETHERWARP_PITCH) > 0.01f) return false;
		Minecraft mc = Minecraft.getInstance();
		var player = mc.player;
		// only your own warp (it plays where you land), not someone else's nearby
		if (player == null || player.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) > 8 * 8) return false;
		mc.execute(EtherwarpSound::play);
		return true;
	}

	// ---------------------------------------------------------------- playing

	/** Plays the chosen sound (also used by the Test button). */
	public static void play() {
		FancyBarsConfig c = FancyBarsConfig.get();
		String key = c.etherwarpSound == null ? "" : c.etherwarpSound;
		float volume = Math.clamp(c.etherwarpSoundVolume, 0, 2);
		float pitch = Math.clamp(c.etherwarpSoundPitch, 0.5f, 2);
		Minecraft mc = Minecraft.getInstance();
		if (key.isEmpty()) {
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ENDER_DRAGON_HURT, ETHERWARP_PITCH, volume));
			return;
		}
		for (Preset p : PRESETS) {
			if (p.key().equals(key)) {
				mc.getSoundManager().play(SimpleSoundInstance.forUI(p.sound(), pitch, volume));
				return;
			}
		}
		float master = mc.options.getFinalSoundSourceVolume(SoundSource.MASTER);
		float gain = volume * master;
		if (gain <= 0) return;
		Thread.ofVirtual().start(() -> {
			try {
				Decoded d = CACHE.get(key);
				if (d == null) {
					d = decode(key);
					if (d == null) return;
					CACHE.put(key, d);
				}
				playPcm(d, gain, pitch);
			} catch (Exception e) {
				FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Couldn't play etherwarp sound " + key, e);
			}
		});
	}

	private static Decoded decode(String key) throws Exception {
		byte[] data;
		String name;
		if (OSU.equals(key)) {
			name = "osu_click.wav";
			try (InputStream in = EtherwarpSound.class.getResourceAsStream("/assets/fancybars/sounds/osu_click.wav")) {
				if (in == null) return null;
				data = in.readAllBytes();
			}
		} else if (key.startsWith(FILE)) {
			name = key.substring(FILE.length());
			Path path = folder().resolve(name).normalize();
			if (!path.startsWith(folder().normalize()) || !Files.isRegularFile(path)) return null;
			data = Files.readAllBytes(path);
		} else {
			return null;
		}
		if (name.toLowerCase(Locale.ROOT).endsWith(".ogg")) return decodeOgg(data);
		try (AudioInputStream raw = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
			AudioFormat src = raw.getFormat();
			// anything that isn't plain 16-bit PCM (8-bit, float, compressed) is converted first
			AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, src.getSampleRate(), 16, src.getChannels(), src.getChannels() * 2, src.getSampleRate(), false);
			try (AudioInputStream converted = AudioSystem.getAudioInputStream(pcm, raw)) {
				return new Decoded(pcm, converted.readAllBytes());
			}
		}
	}

	private static Decoded decodeOgg(byte[] data) {
		ByteBuffer buffer = MemoryUtil.memAlloc(data.length);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			buffer.put(data).flip();
			IntBuffer channels = stack.mallocInt(1);
			IntBuffer rate = stack.mallocInt(1);
			ShortBuffer samples = STBVorbis.stb_vorbis_decode_memory(buffer, channels, rate);
			if (samples == null) return null;
			try {
				byte[] pcm = new byte[samples.remaining() * 2];
				for (int i = 0; i < pcm.length / 2; i++) {
					short s = samples.get(i);
					pcm[i * 2] = (byte) s;
					pcm[i * 2 + 1] = (byte) (s >> 8);
				}
				AudioFormat format = new AudioFormat(rate.get(0), 16, channels.get(0), true, false);
				return new Decoded(format, pcm);
			} finally {
				MemoryUtil.memFree(samples);
			}
		} finally {
			MemoryUtil.memFree(buffer);
		}
	}

	private static void playPcm(Decoded d, float gain, float pitch) throws Exception {
		AudioFormat f = d.format();
		// pitch by playing the samples faster / slower (like a record), which is what Minecraft's pitch does too
		AudioFormat shifted = new AudioFormat(f.getEncoding(), f.getSampleRate() * pitch, f.getSampleSizeInBits(), f.getChannels(), f.getFrameSize(), f.getFrameRate() * pitch, f.isBigEndian());
		Clip clip = AudioSystem.getClip();
		clip.open(shifted, d.pcm(), 0, d.pcm().length);
		if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
			FloatControl control = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
			float db = (float) (20 * Math.log10(Math.max(gain, 0.0001f)));
			control.setValue(Math.clamp(db, control.getMinimum(), control.getMaximum()));
		}
		clip.addLineListener(event -> {
			if (event.getType() == LineEvent.Type.STOP) clip.close();
		});
		clip.start();
	}
}
