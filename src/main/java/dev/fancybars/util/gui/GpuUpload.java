package dev.fancybars.util.gui;

import java.util.Locale;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;

import net.minecraft.client.renderer.texture.DynamicTexture;

import dev.fancybars.FancyBarsMod;

/**
 * Uploads images to textures in a way AMD cards on Vulkan get right.
 * <p>
 * Minecraft's Vulkan texture upload copies the pixels into a shared staging buffer without keeping them 4-byte
 * aligned (font glyphs are one byte per pixel, so after one of those the next image can start at an odd byte).
 * Vulkan requires 4-byte alignment there; NVIDIA copes, but AMD reads the image shifted by a byte, which turns white
 * text and corners yellow with black edges. Copying from a buffer of our own starts every image at byte 0.
 */
public final class GpuUpload {
	private static Boolean vulkan;

	private GpuUpload() {}

	/** Uploads a dynamic texture's whole image (use instead of {@code texture.upload()}). */
	public static void upload(DynamicTexture texture) {
		write(texture.getTexture(), texture.getPixels(), 0, 0);
	}

	/** Writes {@code image} into {@code texture} with its top-left at {@code x, y}. */
	public static void write(GpuTexture texture, NativeImage image, int x, int y) {
		GpuDevice device = RenderSystem.getDevice();
		CommandEncoder encoder = device.createCommandEncoder();
		if (!vulkan(device)) {
			encoder.writeToTexture(texture, image, 0, 0, x, y);
			return;
		}
		int w = image.getWidth();
		int h = image.getHeight();
		// closing only queues the buffer to be freed once the GPU is done with it
		try (GpuBuffer buffer = device.createBuffer(() -> "SkyblockGuiUtils texture upload", GpuBuffer.USAGE_COPY_SRC | GpuBuffer.USAGE_COPY_DST, image.getPixelBytes())) {
			encoder.copyBufferToTexture(buffer.slice(), 0, 0, w, h, texture, x, y, w, h, 0, 0);
		} catch (RuntimeException e) {
			FancyBarsMod.LOGGER.warn("[SkyblockGuiUtils] Aligned texture upload failed, using Minecraft's", e);
			vulkan = false;
			encoder.writeToTexture(texture, image, 0, 0, x, y);
		}
	}

	private static boolean vulkan(GpuDevice device) {
		if (vulkan == null) {
			String backend;
			try {
				backend = device.getDeviceInfo().backendName();
			} catch (RuntimeException e) {
				backend = "";
			}
			vulkan = backend != null && backend.toLowerCase(Locale.ROOT).contains("vulkan");
		}
		return vulkan;
	}
}
