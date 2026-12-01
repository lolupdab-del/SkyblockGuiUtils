package dev.fancybars.util.gui;

import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Minimal smooth search box: type to filter, Backspace to delete, Ctrl+Backspace / Esc-free clear via the ✕.
 */
public class SearchField extends AbstractWidget {
	private int maxLength = 40;

	private String text;
	private final Consumer<String> onChange;
	private final Component placeholder;
	private float hover = 0;
	private long lastFrame = Util.getMillis();
	/** While this says so, the box is drawn like Minecraft's own text field (from your resource pack). */
	private java.util.function.BooleanSupplier vanillaLook = () -> false;

	public SearchField(int width, int height, String initial, Component placeholder, Consumer<String> onChange) {
		super(0, 0, width, height, placeholder);
		this.text = initial;
		this.placeholder = placeholder;
		this.onChange = onChange;
	}

	public SearchField maxLength(int maxLength) {
		this.maxLength = maxLength;
		return this;
	}

	/** Draws the box like Minecraft's own text field while {@code when} is true. */
	public SearchField vanillaLook(java.util.function.BooleanSupplier when) {
		this.vanillaLook = when;
		return this;
	}

	public String getText() {
		return text;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		boolean focused = isFocused();
		hover = Theme.approach(hover, isHovered() || focused ? 1 : 0, 8, lastFrame);
		lastFrame = Util.getMillis();
		if (vanillaLook.getAsBoolean()) {
			renderVanilla(graphics, mouseX, mouseY, focused);
			return;
		}
		Font font = Theme.font();

		int border = focused ? Theme.ACCENT : Theme.lerpColor(Theme.CARD_BORDER, Theme.SELECTED_BORDER, hover);
		Theme.card(graphics, getX(), getY(), getWidth(), getHeight(), Theme.RADIUS, Theme.lerpColor(0xFF312128, 0xFF3A272F, hover), border);

		int textX = getX() + 8;
		// text stays inside the box (it used to run past the edge): long text is cut off, and while typing it scrolls
		// so the end and the caret stay in view
		int room = getWidth() - 8 - (text.isEmpty() ? 6 : 18);
		graphics.enableScissor(getX() + 2, getY(), getX() + 8 + room, getBottom());
		if (text.isEmpty() && !focused) {
			Theme.textInBox(graphics, font, placeholder, textX, getY(), getHeight(), Theme.TEXT_MUTED);
		} else {
			Component shown = Component.literal(text);
			int textW = Theme.width(font, shown);
			int shift = focused ? Math.max(0, textW + 3 - room) : 0;
			Theme.textInBox(graphics, font, shown, textX - shift, getY(), getHeight(), Theme.TEXT);
			if (focused && (Util.getMillis() / 500) % 2 == 0) {
				int caretX = textX - shift + textW + 1;
				int caretTop = Math.round(getY() + (getHeight() - Theme.UI_CAP) / 2f) - 2;
				graphics.fill(caretX, caretTop, caretX + 1, caretTop + Math.round(Theme.UI_CAP) + 4, Theme.night(Theme.ACCENT));
			}
		}
		graphics.disableScissor();
		if (!text.isEmpty()) {
			Theme.centeredInBox(graphics, font, Component.literal("✕"), getRight() - 9, getY(), getHeight(), isClearHovered(mouseX, mouseY) ? Theme.TEXT : Theme.TEXT_MUTED);
		}
		if (isHovered()) graphics.requestCursor(isClearHovered(mouseX, mouseY) ? CursorTypes.POINTING_HAND : CursorTypes.IBEAM);
	}

	private static final net.minecraft.resources.Identifier FIELD = net.minecraft.resources.Identifier.withDefaultNamespace("widget/text_field");
	private static final net.minecraft.resources.Identifier FIELD_FOCUSED = net.minecraft.resources.Identifier.withDefaultNamespace("widget/text_field_highlighted");

	/** Minecraft's text field look: its sprite, its font and colours. */
	private void renderVanilla(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean focused) {
		Font font = Minecraft.getInstance().font;
		graphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, focused ? FIELD_FOCUSED : FIELD, getX(), getY(), getWidth(), getHeight());
		int textX = getX() + 4;
		int textY = getY() + (getHeight() - 8) / 2;
		int room = getWidth() - 8 - (text.isEmpty() ? 0 : 10);
		graphics.enableScissor(getX() + 2, getY(), textX + room, getBottom());
		if (text.isEmpty() && !focused) {
			graphics.text(font, Component.literal(placeholder.getString()), textX, textY, 0xFF707070, true);
		} else {
			int textW = font.width(text);
			int shift = focused ? Math.max(0, textW + 6 - room) : 0;
			graphics.text(font, Component.literal(text), textX - shift, textY, 0xFFE0E0E0, true);
			if (focused && (Util.getMillis() / 500) % 2 == 0) graphics.text(font, Component.literal("_"), textX - shift + textW, textY, 0xFFD0D0D0, true);
		}
		graphics.disableScissor();
		if (!text.isEmpty()) {
			boolean over = isClearHovered(mouseX, mouseY);
			graphics.text(font, Component.literal("2715"), getRight() - 11, textY, over ? 0xFFFFFFFF : 0xFFA0A0A0, true);
		}
		if (isHovered()) graphics.requestCursor(isClearHovered(mouseX, mouseY) ? CursorTypes.POINTING_HAND : CursorTypes.IBEAM);
	}

	private boolean isClearHovered(double mouseX, double mouseY) {
		return !text.isEmpty() && mouseX >= getRight() - 16 && mouseX < getRight() && mouseY >= getY() && mouseY < getBottom();
	}

	@Override
	public void onClick(MouseButtonEvent click, boolean doubled) {
		if (isClearHovered(click.x(), click.y())) setText("");
	}

	public void setText(String newText) {
		if (newText.equals(text)) return;
		text = newText;
		onChange.accept(text);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (!isFocused()) return false;
		String typed = event.codepointAsString();
		if (text.length() < maxLength && !typed.isEmpty() && typed.codePointAt(0) >= 32) {
			setText(text + typed);
			return true;
		}
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!isFocused()) return false;
		if (event.key() == InputConstants.KEY_BACKSPACE) {
			if (!text.isEmpty()) {
				boolean word = Minecraft.getInstance().hasControlDown();
				if (word) {
					String trimmed = text.stripTrailing();
					int space = trimmed.lastIndexOf(' ');
					setText(space < 0 ? "" : trimmed.substring(0, space + 1));
				} else {
					setText(text.substring(0, text.length() - 1));
				}
			}
			return true;
		}
		if (event.isPaste()) {
			String clip = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\r\\n]", "");
			setText((text + clip).substring(0, Math.min(maxLength, text.length() + clip.length())));
			return true;
		}
		return false;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, Component.literal(text.isEmpty() ? placeholder.getString() : text));
	}
}
