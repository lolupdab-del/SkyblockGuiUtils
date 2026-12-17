package dev.fancybars.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;

import dev.fancybars.config.FancyBarsConfig;

/**
 * Message stacking: when the same message arrives again right after itself, the earlier copy is removed and the new
 * one gets a count, "Message (2)", "(3)", and so on.
 */
@Mixin(ChatComponent.class)
public abstract class ChatStackMixin {
	@Shadow
	@Final
	private List<GuiMessage> allMessages;

	@Shadow
	protected abstract void refreshTrimmedMessages();

	/** The newest message, its text without colours, and how many times it came in a row. */
	@Unique
	private GuiMessage fancybars$last;
	@Unique
	private String fancybars$lastText;
	@Unique
	private int fancybars$count;
	@Unique
	private String fancybars$incoming;

	private static final String ADD_MESSAGE = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V";

	@ModifyVariable(method = ADD_MESSAGE, at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
	private Component fancybars$stack(Component content) {
		fancybars$incoming = null;
		if (!FancyBarsConfig.get().chatStacking) return content;
		String text = ChatFormatting.stripFormatting(content.getString());
		if (text == null || text.isBlank()) return content; // blank spacer lines aren't stacked
		text = text.strip();
		fancybars$incoming = text;
		boolean repeat = text.equals(fancybars$lastText) && fancybars$last != null && !allMessages.isEmpty() && allMessages.getFirst() == fancybars$last;
		if (!repeat) {
			fancybars$count = 1;
			return content;
		}
		fancybars$count++;
		allMessages.removeFirst();
		refreshTrimmedMessages();
		return content.copy().append(Component.literal(" (" + fancybars$count + ")").withStyle(ChatFormatting.GRAY));
	}

	@Inject(method = ADD_MESSAGE, at = @At("TAIL"), require = 0)
	private void fancybars$remember(Component content, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag, CallbackInfo ci) {
		fancybars$last = allMessages.isEmpty() ? null : allMessages.getFirst();
		fancybars$lastText = fancybars$incoming;
	}

	@Inject(method = "clearMessages", at = @At("HEAD"), require = 0)
	private void fancybars$forget(boolean history, CallbackInfo ci) {
		fancybars$last = null;
		fancybars$lastText = null;
		fancybars$count = 0;
	}
}
