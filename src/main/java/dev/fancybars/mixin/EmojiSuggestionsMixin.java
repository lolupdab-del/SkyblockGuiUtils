package dev.fancybars.mixin;

import java.util.concurrent.CompletableFuture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.client.gui.components.CommandSuggestions;

import dev.fancybars.chat.Emoji;
import dev.fancybars.config.FancyBarsConfig;

/**
 * Tab in the chat box: when the word you're typing starts with ':', suggest :emoji: names instead of player names
 * (the chat box's own Tab completion, so it looks and works like completing a name).
 */
@Mixin(CommandSuggestions.class)
public abstract class EmojiSuggestionsMixin {
	@WrapOperation(method = "updateCommandInfo", at = @At(value = "INVOKE", target = "Lnet/minecraft/commands/SharedSuggestionProvider;suggest(Ljava/lang/Iterable;Lcom/mojang/brigadier/suggestion/SuggestionsBuilder;)Ljava/util/concurrent/CompletableFuture;"), require = 0)
	private CompletableFuture<Suggestions> fancybars$emojiSuggestions(Iterable<String> names, SuggestionsBuilder builder, Operation<CompletableFuture<Suggestions>> original) {
		String word = builder.getRemaining();
		if (FancyBarsConfig.get().chatEmoji && word.length() >= 2 && word.charAt(0) == ':' && word.indexOf(':', 1) < 0) {
			for (Emoji.E e : Emoji.search(word.substring(1), 50)) builder.suggest(e.shortcode(), Emoji.component(e, net.minecraft.network.chat.Style.EMPTY));
			return builder.buildFuture();
		}
		return original.call(names, builder);
	}
}
