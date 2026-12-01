package dev.fancybars.mining;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.items.ItemValue;
import dev.fancybars.items.list.ItemRepo;
import dev.fancybars.mixin.ContainerScreenAccessor;
import dev.fancybars.util.gui.Theme;

/**
 * Forge Cost: next to the Forge's "Confirm Process" menu, what the ingredients cost (bought with buy orders or
 * instantly), what the result sells for (with a sell offer or instantly, after bazaar tax) and the profit both ways.
 * The recipe comes from NEU's repo (the Item List's data) when it's known, otherwise from the items in the menu.
 */
public final class ForgeCost {
	private ForgeCost() {}

	private static final String TITLE = "Confirm Process";
	/** Hypixel's bazaar sales tax. */
	private static final double TAX = 0.0125;
	private static final Pattern COUNT_IN_NAME = Pattern.compile("^(.*?)\\s*x([\\d,]+)$");
	private static final Pattern COINS = Pattern.compile("([\\d,]+) Coins");

	/** One ingredient (or the result): how many, and the price each, both ways. -1 when unknown. */
	private record Part(String id, Component name, int count, double order, double insta, boolean bazaar) {}

	private record Plan(List<Part> inputs, long coins, @Nullable Part output, int seconds) {}

	private static @Nullable Plan plan;
	private static @Nullable AbstractContainerScreen<?> planFor;
	private static long planAt;
	private static boolean dumped;
	private static @Nullable Map<String, String> idsByName;

	public static void init() {
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen inventory) {
				dragging = false;
				ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) -> renderPinned(inventory, graphics, mouseX, mouseY));
				net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, click) ->
						click.button() != 0 || !clickPinned(click.x(), click.y()));
				net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> {
					if (!dragging) return true;
					// dropped: remember where, as a fraction of the screen so it stays put when the window changes size
					dragging = false;
					int[] box = pinnedBox;
					if (box != null) {
						FancyBarsConfig c = FancyBarsConfig.get();
						c.forgePinnedX = box[0] / (float) s.width;
						c.forgePinnedY = box[1] / (float) s.height;
						FancyBarsConfig.save();
					}
					return false;
				});
				return;
			}
			if (!(screen instanceof AbstractContainerScreen<?> container)) return;
			if (!TITLE.equals(strip(screen.getTitle().getString()))) return;
			ItemValue.ensureLoaded();
			ItemRepo.ensureLoaded();
			ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, delta) -> {
				if (FancyBarsConfig.get().forgeCost) render(container, graphics, mouseX, mouseY);
			});
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
				if (click.button() != 0 || !FancyBarsConfig.get().forgeCost || pinButton == null || !inside(pinButton, click.x(), click.y())) return true;
				togglePin();
				return false;
			});
		});
	}

	// ---------------------------------------------------------------- pinning

	/** {x, y, w, h} of the Pin button as last drawn. */
	private static int @Nullable [] pinButton;

	private static boolean inside(int[] r, double mx, double my) {
		return mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3];
	}

	private static boolean pinnedIs(@Nullable Plan p) {
		FancyBarsConfig.PinnedRecipe pin = FancyBarsConfig.get().forgePinned;
		return pin != null && p != null && p.output() != null && pin.name.equals(strip(label(p.output()).getString()));
	}

	private static void togglePin() {
		Plan p = plan;
		FancyBarsConfig c = FancyBarsConfig.get();
		if (pinnedIs(p)) {
			c.forgePinned = null;
		} else if (p != null && p.output() != null) {
			FancyBarsConfig.PinnedRecipe pin = new FancyBarsConfig.PinnedRecipe();
			pin.name = strip(label(p.output()).getString());
			pin.coins = p.coins();
			for (Part part : p.inputs()) {
				FancyBarsConfig.PinnedItem item = new FancyBarsConfig.PinnedItem();
				item.id = part.id();
				item.name = strip(part.name().getString());
				item.count = part.count();
				item.bazaar = part.bazaar();
				pin.items.add(item);
			}
			c.forgePinned = pin;
		}
		FancyBarsConfig.save();
		Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1));
	}

	/** The pinned list in your inventory: {x, y, w} and where each row is, as last drawn. */
	private static int @Nullable [] pinnedBox;
	private static int pinnedRowsTop;
	private static boolean dragging;
	private static int dragDx, dragDy;
	private static final int PIN_ROW = 14;

	private static void renderPinned(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, int mx, int my) {
		FancyBarsConfig.PinnedRecipe pin = FancyBarsConfig.get().forgePinned;
		pinnedBox = null;
		if (pin == null || pin.items.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		Font font = mc.font;
		// how many of each you're carrying
		Map<String, Integer> have = new HashMap<>();
		for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
			String id = ItemValue.apiId(s);
			if (!id.isEmpty()) have.merge(id, s.getCount(), Integer::sum);
		}
		Component title = Component.literal("Pinned: ").withStyle(ChatFormatting.GRAY).append(Component.literal(pin.name).withStyle(ChatFormatting.GOLD));
		int nameW = 0, countW = 0;
		for (FancyBarsConfig.PinnedItem it : pin.items) {
			nameW = Math.max(nameW, Math.min(120, font.width(it.name)));
			countW = Math.max(countW, font.width(String.format(Locale.ROOT, "%,d/%,d", have.getOrDefault(it.id, 0), it.count)));
		}
		Component hint = Component.literal("Click to search · drag title to move").withStyle(ChatFormatting.DARK_GRAY);
		int w = Math.max(PAD * 2 + 12 + nameW + GAP + countW, Math.max(font.width(title) + PAD * 2 + 12, font.width(hint) + PAD * 2));
		int rows = pin.items.size() + (pin.coins > 0 ? 1 : 0);
		int h = PAD + LINE + 4 + rows * PIN_ROW + 2 + LINE + PAD - 2;

		ContainerScreenAccessor acc = (ContainerScreenAccessor) screen;
		FancyBarsConfig c = FancyBarsConfig.get();
		int x, y;
		if (dragging) {
			x = mx - dragDx;
			y = my - dragDy;
		} else if (c.forgePinnedX >= 0 && c.forgePinnedY >= 0) {
			x = Math.round(c.forgePinnedX * screen.width);
			y = Math.round(c.forgePinnedY * screen.height);
		} else {
			// not moved yet: to the right of the inventory
			x = acc.fancybars$getLeftPos() + acc.fancybars$getImageWidth() + 6;
			if (x + w > screen.width - 2) x = Math.max(2, screen.width - w - 2);
			y = acc.fancybars$getTopPos();
		}
		x = Math.clamp(x, 0, Math.max(0, screen.width - w));
		y = Math.clamp(y, 0, Math.max(0, screen.height - h));
		pinnedBox = new int[]{x, y, w, h};

		graphics.pose().pushMatrix();
		graphics.pose().identity();
		try {
			graphics.nextStratum();
			if (FancyBarsConfig.get().forgeCostBackground) Theme.panel(graphics, x, y, w, h);
			graphics.text(font, clip(font, title, w - PAD * 2 - 12), x + PAD, y + PAD, 0xFFFFFFFF, true);
			// unpin cross in the corner
			boolean overX = mx >= x + w - PAD - 9 && mx < x + w - PAD + 1 && my >= y + PAD - 1 && my < y + PAD + 9;
			graphics.text(font, "✕", x + w - PAD - 7, y + PAD, overX ? 0xFFFF5555 : 0xFFAAAAAA, true);
			int ly = y + PAD + LINE + 4;
			pinnedRowsTop = ly;
			for (FancyBarsConfig.PinnedItem it : pin.items) {
				boolean hover = mx >= x + 2 && mx < x + w - 2 && my >= ly - 1 && my < ly + PIN_ROW - 1;
				if (hover) graphics.fill(x + 2, ly - 1, x + w - 2, ly + PIN_ROW - 1, 0x30FFFFFF);
				ItemRepo.Entry e = ItemRepo.get(it.id);
				if (e != null) {
					graphics.pose().pushMatrix();
					graphics.pose().translate(x + PAD, ly);
					graphics.pose().scale(10 / 16f, 10 / 16f);
					graphics.item(e.stack(), 0, 0);
					graphics.pose().popMatrix();
				}
				int got = have.getOrDefault(it.id, 0);
				Component name = Component.literal(it.name).withStyle(hover ? ChatFormatting.YELLOW : ChatFormatting.WHITE);
				graphics.text(font, clip(font, name, nameW), x + PAD + 12, ly + 1, 0xFFFFFFFF, true);
				String count = String.format(Locale.ROOT, "%,d/%,d", got, it.count);
				graphics.text(font, count, x + w - PAD - font.width(count), ly + 1, got >= it.count ? 0xFF55FF55 : 0xFFFF5555, true);
				ly += PIN_ROW;
			}
			if (pin.coins > 0) {
				graphics.text(font, Component.literal("Coins").withStyle(ChatFormatting.GOLD), x + PAD + 12, ly + 1, 0xFFFFFFFF, true);
				String coins = shortCoins(pin.coins);
				graphics.text(font, coins, x + w - PAD - font.width(coins), ly + 1, 0xFFFFAA00, true);
				ly += PIN_ROW;
			}
			graphics.text(font, hint, x + PAD, ly + 2, 0xFFFFFFFF, true);
		} finally {
			graphics.pose().popMatrix();
		}
	}

	/** A click in your inventory: the ✕ unpins, a material searches the Bazaar (or the Auction House) for it. */
	private static boolean clickPinned(double mx, double my) {
		int[] box = pinnedBox;
		FancyBarsConfig.PinnedRecipe pin = FancyBarsConfig.get().forgePinned;
		if (box == null || pin == null || !inside(box, mx, my)) return false;
		Minecraft mc = Minecraft.getInstance();
		if (mx >= box[0] + box[2] - PAD - 9 && my < box[1] + PAD + 9) {
			FancyBarsConfig.get().forgePinned = null;
			FancyBarsConfig.save();
			return true;
		}
		if (my < pinnedRowsTop - 1) {
			// grabbed by the title: drag it around
			dragging = true;
			dragDx = (int) Math.round(mx) - box[0];
			dragDy = (int) Math.round(my) - box[1];
			return true;
		}
		int i = (int) Math.floor((my - pinnedRowsTop + 1) / PIN_ROW);
		if (i < 0 || i >= pin.items.size() || mc.getConnection() == null) return true;
		FancyBarsConfig.PinnedItem it = pin.items.get(i);
		mc.getConnection().sendCommand((it.bazaar ? "bz " : "ahs ") + it.name);
		return true;
	}

	private static String strip(String s) {
		String out = ChatFormatting.stripFormatting(s);
		return out == null ? s.trim() : out.trim();
	}

	// ---------------------------------------------------------------- reading the menu

	private static Plan read(AbstractContainerScreen<?> screen) {
		List<ItemStack> left = new ArrayList<>();
		ItemStack result = ItemStack.EMPTY;
		long coins = 0;
		for (Slot slot : screen.getMenu().slots) {
			if (slot.container instanceof Inventory || slot.getItem().isEmpty()) continue;
			int col = slot.getContainerSlot() % 9, row = slot.getContainerSlot() / 9;
			ItemStack stack = slot.getItem();
			if (col == 4 && row > 0) {
				// the Confirm button may name a coin cost
				coins = Math.max(coins, coinsIn(stack));
				continue;
			}
			// everything else that isn't a real SkyBlock item is glass panes and buttons
			if (idOf(stack).isEmpty()) continue;
			if (col <= 3) left.add(stack);
			else if (col >= 5 && result.isEmpty()) result = stack;
		}
		if (!dumped) {
			dumped = true;
			dump(screen);
		}
		String outId = idOf(result);
		// the repo's recipe has the exact amounts and coin cost
		if (!outId.isEmpty()) {
			for (ItemRepo.Recipe r : ItemRepo.recipesFor(outId)) {
				if (!r.type().equals("forge")) continue;
				Map<String, Integer> merged = new LinkedHashMap<>();
				for (ItemRepo.Ingredient in : r.inputs()) if (!in.id().isEmpty()) merged.merge(in.id(), in.count(), Integer::sum);
				List<Part> inputs = new ArrayList<>();
				for (Map.Entry<String, Integer> e : merged.entrySet()) inputs.add(buy(e.getKey(), nameOf(e.getKey(), null), e.getValue()));
				return new Plan(inputs, Math.max(coins, r.coins()), sell(outId, result.getHoverName(), Math.max(1, r.result().count())), r.seconds());
			}
		}
		// not in the repo: go by the items in the menu
		List<Part> inputs = new ArrayList<>();
		for (ItemStack s : left) {
			String id = idOf(s);
			inputs.add(buy(id, nameOf(id, s), countOf(s)));
		}
		Part out = result.isEmpty() ? null : sell(outId, result.getHoverName(), countOf(result));
		return new Plan(inputs, coins, out, 0);
	}

	private static long coinsIn(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		if (lore == null) return 0;
		for (Component line : lore.lines()) {
			Matcher m = COINS.matcher(strip(line.getString()));
			if (m.find()) return Long.parseLong(m.group(1).replace(",", ""));
		}
		return 0;
	}

	/** The SkyBlock id: from the item itself, else by matching its name against the item repo. */
	private static String idOf(ItemStack stack) {
		if (stack.isEmpty()) return "";
		String id = ItemValue.apiId(stack);
		if (!id.isEmpty()) return id;
		Matcher m = COUNT_IN_NAME.matcher(strip(stack.getHoverName().getString()));
		String name = m.matches() ? m.group(1) : strip(stack.getHoverName().getString());
		return names().getOrDefault(name.toLowerCase(Locale.ROOT), "");
	}

	private static int countOf(ItemStack stack) {
		Matcher m = COUNT_IN_NAME.matcher(strip(stack.getHoverName().getString()));
		if (m.matches()) return Math.max(stack.getCount(), Integer.parseInt(m.group(2).replace(",", "")));
		return Math.max(1, stack.getCount());
	}

	private static Map<String, String> names() {
		Map<String, String> map = idsByName;
		if (map != null && !map.isEmpty()) return map;
		map = new HashMap<>();
		for (ItemRepo.Entry e : ItemRepo.entries()) map.putIfAbsent(strip(e.name()).toLowerCase(Locale.ROOT), e.id());
		idsByName = map;
		return map;
	}

	private static Component nameOf(String id, @Nullable ItemStack stack) {
		ItemRepo.Entry e = id.isEmpty() ? null : ItemRepo.get(id);
		if (e != null) return e.stack().getHoverName();
		if (stack != null) {
			Matcher m = COUNT_IN_NAME.matcher(stack.getHoverName().getString());
			return m.matches() ? Component.literal(m.group(1)) : stack.getHoverName();
		}
		return Component.literal(id);
	}

	/** An ingredient: a buy order pays about the top buy order, buying instantly pays the lowest sell offer. */
	private static Part buy(String id, Component name, int count) {
		double[] bz = id.isEmpty() ? null : ItemValue.bazaar(id);
		if (bz != null) return new Part(id, name, count, ok(bz[1]), ok(bz[0]), true);
		double ah = id.isEmpty() ? -1 : ItemValue.auction(id);
		return new Part(id, name, count, ah, ah, false);
	}

	/** The result: a sell offer gets about the lowest sell offer, selling instantly gets the top buy order; bazaar tax off both. */
	private static Part sell(String id, Component name, int count) {
		double[] bz = id.isEmpty() ? null : ItemValue.bazaar(id);
		if (bz != null) return new Part(id, name, count, taxed(bz[0]), taxed(bz[1]), true);
		double ah = id.isEmpty() ? -1 : ItemValue.auction(id);
		return new Part(id, name, count, ah, ah, false);
	}

	private static double ok(double v) {
		return Double.isNaN(v) || v <= 0 ? -1 : v;
	}

	private static double taxed(double v) {
		return Double.isNaN(v) || v <= 0 ? -1 : v * (1 - TAX);
	}

	/** Writes the menu to the log once, so the layout can be checked if something isn't recognised. */
	private static void dump(AbstractContainerScreen<?> screen) {
		StringBuilder sb = new StringBuilder("[SkyblockGuiUtils] Confirm Process menu:");
		for (Slot slot : screen.getMenu().slots) {
			if (slot.container instanceof Inventory || slot.getItem().isEmpty()) continue;
			ItemStack s = slot.getItem();
			sb.append("\n  slot ").append(slot.getContainerSlot()).append(": ").append(s.getCount()).append("x ")
					.append(s.getHoverName().getString()).append(" id=").append(ItemValue.apiId(s));
			ItemLore lore = s.get(DataComponents.LORE);
			if (lore != null) for (Component l : lore.lines()) sb.append("\n      ").append(l.getString());
		}
		FancyBarsMod.LOGGER.info(sb.toString());
	}

	// ---------------------------------------------------------------- drawing

	private static final int PAD = 5;
	private static final int LINE = 10;
	private static final int GAP = 10;

	private static void render(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, int mx, int my) {
		long now = System.currentTimeMillis();
		if (planFor != screen || now - planAt > 500) {
			plan = read(screen);
			planFor = screen;
			planAt = now;
		}
		Plan p = plan;
		if (p == null || (p.inputs().isEmpty() && p.output() == null)) return;
		Font font = Minecraft.getInstance().font;

		// rows: name, buy-order column, instant column
		List<Component[]> rows = new ArrayList<>();
		rows.add(new Component[]{Component.literal("Ingredients").withStyle(ChatFormatting.GRAY),
				Component.literal("Buy Order").withStyle(ChatFormatting.GRAY), Component.literal("Insta-Buy").withStyle(ChatFormatting.GRAY)});
		double costOrder = p.coins(), costInsta = p.coins();
		boolean missing = false;
		for (Part part : p.inputs()) {
			rows.add(new Component[]{label(part), money(part.order() * part.count(), ChatFormatting.GOLD), money(part.insta() * part.count(), ChatFormatting.GOLD)});
			if (part.order() < 0 || part.insta() < 0) missing = true;
			costOrder += Math.max(0, part.order()) * part.count();
			costInsta += Math.max(0, part.insta()) * part.count();
		}
		if (p.coins() > 0) {
			rows.add(new Component[]{Component.literal("Coins").withStyle(ChatFormatting.GOLD), money(p.coins(), ChatFormatting.GOLD), money(p.coins(), ChatFormatting.GOLD)});
		}
		int totalRow = rows.size();
		rows.add(new Component[]{Component.literal("Total Cost").withStyle(ChatFormatting.YELLOW),
				money(costOrder, ChatFormatting.GOLD), money(costInsta, ChatFormatting.GOLD)});

		Part out = p.output();
		int outHeader = -1, profitRow = -1;
		double profitOrder = 0, profitInsta = 0;
		if (out != null) {
			outHeader = rows.size();
			rows.add(new Component[]{Component.literal("Result").withStyle(ChatFormatting.GRAY),
					Component.literal(out.bazaar() ? "Sell Offer" : "Lowest BIN").withStyle(ChatFormatting.GRAY),
					Component.literal(out.bazaar() ? "Insta-Sell" : "").withStyle(ChatFormatting.GRAY)});
			rows.add(new Component[]{label(out), money(out.order() * out.count(), ChatFormatting.GOLD),
					out.bazaar() ? money(out.insta() * out.count(), ChatFormatting.GOLD) : Component.empty()});
			if (out.order() < 0) missing = true;
			profitOrder = out.order() * out.count() - costOrder;
			profitInsta = (out.bazaar() ? out.insta() : out.order()) * out.count() - costInsta;
			// every way round: bought with buy orders or instantly, sold with a sell offer or instantly
			profitRow = rows.size();
			rows.add(new Component[]{Component.literal("Profit").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD),
					Component.literal("Buy Order").withStyle(ChatFormatting.GRAY), Component.literal("Insta-Buy").withStyle(ChatFormatting.GRAY)});
			double offer = out.order() < 0 ? Double.NaN : out.order() * out.count();
			rows.add(new Component[]{Component.literal(out.bazaar() ? "Sell Offer" : "Lowest BIN").withStyle(ChatFormatting.WHITE),
					profit(offer - costOrder), profit(offer - costInsta)});
			if (out.bazaar()) {
				double insta = out.insta() < 0 ? Double.NaN : out.insta() * out.count();
				rows.add(new Component[]{Component.literal("Insta-Sell").withStyle(ChatFormatting.WHITE),
						profit(insta - costOrder), profit(insta - costInsta)});
			}
		}

		List<Component> notes = new ArrayList<>();
		if (p.seconds() > 0) {
			MutableComponent time = Component.literal("Forge time: ").withStyle(ChatFormatting.GRAY).append(Component.literal(duration(p.seconds())).withStyle(ChatFormatting.WHITE));
			if (out != null && out.order() >= 0) {
				double perHour = profitOrder / (p.seconds() / 3600.0);
				time.append(Component.literal("  (" + signed(perHour) + "/h)").withStyle(perHour >= 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
			}
			notes.add(time);
		}
		notes.add(Component.literal(out != null && out.bazaar() ? "Sell prices are after 1.25% bazaar tax" : "Buy order = top buy order price").withStyle(ChatFormatting.DARK_GRAY));
		if (missing) notes.add(Component.literal("Some prices are still loading or unknown").withStyle(ChatFormatting.DARK_GRAY));

		int nameW = 0, aW = 0, bW = 0;
		for (Component[] r : rows) {
			nameW = Math.max(nameW, Math.min(140, font.width(r[0])));
			aW = Math.max(aW, font.width(r[1]));
			bW = Math.max(bW, font.width(r[2]));
		}
		int w = PAD * 2 + nameW + GAP + aW + GAP + bW;
		for (Component n : notes) w = Math.max(w, PAD * 2 + font.width(n));
		// room for the title and the Pin Recipe button side by side
		w = Math.max(w, PAD * 2 + font.width(Component.literal("Forge Cost").withStyle(ChatFormatting.BOLD)) + 12 + font.width("Pin Recipe") + 8);
		Component title = Component.literal("Forge Cost").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
		int h = PAD + LINE + 3 + rows.size() * LINE + 4 * 2 + 3 + notes.size() * LINE + PAD - 2;

		ContainerScreenAccessor acc = (ContainerScreenAccessor) screen;
		int x = acc.fancybars$getLeftPos() + acc.fancybars$getImageWidth() + 6;
		if (x + w > screen.width - 2) x = Math.max(2, acc.fancybars$getLeftPos() - w - 6);
		int y = Math.max(2, Math.min(acc.fancybars$getTopPos(), screen.height - h - 2));

		graphics.pose().pushMatrix();
		graphics.pose().identity();
		try {
			graphics.nextStratum();
			if (FancyBarsConfig.get().forgeCostBackground) Theme.panel(graphics, x, y, w, h);
			graphics.text(font, title, x + PAD, y + PAD, 0xFFFFFFFF, true);
			// Pin Recipe button in the top right
			if (out != null) {
				boolean pinned = pinnedIs(p);
				String label = pinned ? "✔ Pinned" : "Pin Recipe";
				int bw = font.width(label) + 8, bh = 12;
				int bx = x + w - PAD - bw + 2, by = y + PAD - 2;
				boolean hover = mx >= bx && mx < bx + bw && my >= by && my < by + bh;
				int fill = pinned ? (hover ? 0xA0306030 : 0x80204020) : (hover ? 0xA0505A6E : 0x80303644);
				graphics.fill(bx, by, bx + bw, by + bh, fill);
				graphics.fill(bx, by, bx + bw, by + 1, 0x40FFFFFF);
				graphics.text(font, label, bx + 4, by + 2, pinned ? 0xFF55FF55 : hover ? 0xFFFFFF55 : 0xFFFFFFFF, true);
				pinButton = new int[]{bx, by, bw, bh};
			} else {
				pinButton = null;
			}
			int ly = y + PAD + LINE + 3;
			int colA = x + w - PAD - bW - GAP;
			int colB = x + w - PAD;
			for (int i = 0; i < rows.size(); i++) {
				if (i == totalRow || i == outHeader || i == profitRow) {
					// a thin divider before each section
					graphics.fill(x + PAD, ly - 2, x + w - PAD, ly - 1, 0x40FFFFFF);
					ly += 4 - (i == outHeader ? 0 : 2);
				}
				Component[] r = rows.get(i);
				graphics.text(font, clip(font, r[0], nameW), x + PAD, ly, 0xFFFFFFFF, true);
				graphics.text(font, r[1], colA - font.width(r[1]), ly, 0xFFFFFFFF, true);
				graphics.text(font, r[2], colB - font.width(r[2]), ly, 0xFFFFFFFF, true);
				ly += LINE;
			}
			ly += 3;
			for (Component n : notes) {
				graphics.text(font, n, x + PAD, ly, 0xFFFFFFFF, true);
				ly += LINE;
			}
		} finally {
			graphics.pose().popMatrix();
		}
	}

	private static Component label(Part part) {
		MutableComponent c = Component.empty();
		if (part.count() > 1) c.append(Component.literal(String.format(Locale.ROOT, "%,dx ", part.count())).withStyle(ChatFormatting.GRAY));
		return c.append(part.name());
	}

	private static Component clip(Font font, Component c, int max) {
		if (font.width(c) <= max) return c;
		String s = c.getString();
		while (s.length() > 1 && font.width(s + "…") > max) s = s.substring(0, s.length() - 1);
		return Component.literal(s + "…").withStyle(c.getStyle());
	}

	private static Component money(double v, ChatFormatting color) {
		if (v < 0 || Double.isNaN(v)) return Component.literal("?").withStyle(ChatFormatting.DARK_GRAY);
		return Component.literal(shortCoins(v)).withStyle(color);
	}

	private static Component profit(double v) {
		if (Double.isNaN(v)) return Component.literal("?").withStyle(ChatFormatting.DARK_GRAY);
		return Component.literal(signed(v)).withStyle(v >= 0 ? ChatFormatting.GREEN : ChatFormatting.RED);
	}

	private static String signed(double v) {
		return (v >= 0 ? "+" : "-") + shortCoins(Math.abs(v));
	}

	/** 950, 12.5k, 3.42M, 1.2B. */
	private static String shortCoins(double v) {
		if (v >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
		if (v >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
		if (v >= 1e4) return String.format(Locale.ROOT, "%.1fk", v / 1e3);
		return String.format(Locale.ROOT, "%,.0f", v);
	}

	private static String duration(int seconds) {
		long d = seconds / 86400, h = seconds % 86400 / 3600, m = seconds % 3600 / 60;
		if (d > 0) return d + "d " + h + "h";
		if (h > 0) return h + "h" + (m > 0 ? " " + m + "m" : "");
		return Math.max(1, m) + "m";
	}
}
