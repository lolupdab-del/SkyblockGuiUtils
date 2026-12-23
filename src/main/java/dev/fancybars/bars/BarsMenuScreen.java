package dev.fancybars.bars;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import dev.fancybars.FancyBarsMod;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.protection.ItemProtection;
import dev.fancybars.util.EnumUtils;
import dev.fancybars.util.gui.ModernButton;
import dev.fancybars.util.gui.ModernToggle;
import dev.fancybars.util.gui.SearchField;
import dev.fancybars.util.gui.Theme;

/**
 * The Fancy Bars config menu: title box + category sidebar on the left, search bar and navigation on top,
 * and a scrolling list of cards on the right. Everything is drawn with smooth textures and the Inter font.
 */
public class BarsMenuScreen extends Screen {
	private static final int SIDEBAR_WIDTH = 112;
	private static final int HEADER_HEIGHT = 30;
	private static final int TAB_HEIGHT = 20;
	private static final int FOOTER_HEIGHT = 18;
	private int tabsBottom;
	private static final int GAP = 5;
	private static final int TOP_HEIGHT = 30;
	private static final int CONTENT_PADDING = 8;
	private static final int ITEM_GAP = 0;
	private static final int SWATCH = 12;

	private static Category category = Category.HOME;
	private static Tab tab = Tab.HOME;
	private static String search = "";

	// Feature list (left) + that feature's settings (right), on every tab except Home and search results
	private static final int LIST_W = 128;
	private static final int ROW_H = 18;
	/** The feature picked on each tab (its section title), kept until you log off. */
	private static final java.util.Map<Tab, String> selectedFeature = new java.util.EnumMap<>(Tab.class);
	private final List<Section> sections = new ArrayList<>();
	/** The tab {@link #sections} were built for (they lag a tick behind a tab switch). */
	private Tab sectionsTab;
	private boolean split;
	private int listW;

	/** One feature on a tab: its title, its settings, and its main on/off switch when it has one. */
	private static final class Section {
		final String id;
		final Component title;
		final List<Item> items = new ArrayList<>();
		@Nullable ToggleItem master;

		Section(Component title) {
			this.id = title.getString();
			this.title = title;
		}
	}

	private final @Nullable Screen parent;
	private final FancyStatusBars bars = FancyStatusBars.INSTANCE;
	private final FancyBarsConfig config = FancyBarsConfig.get();

	private int x0;
	private int y0;
	private int totalWidth;
	private int editGuiW;
	private ModernButton editGuiButton;

	/** The corner Edit GUI button is hidden on Home (Home has its own). */
	private boolean onHome() {
		return tab == Tab.HOME && search.isBlank();
	}
	private int totalHeight;
	private int contentX;
	private int contentY;
	private int contentW;
	private int contentH;

	private final List<Item> items = new ArrayList<>();
	private final List<AbstractWidget> contentWidgets = new ArrayList<>();
	private float scroll = 0;
	private float scrollTarget = 0;
	private int contentHeight = 0;
	private long lastFrame = Util.getMillis();
	private long openedAt = -1;
	private boolean rebuildNextTick = false;
	private boolean focusSearch = false;

	// Themed hover tooltips (descriptions only show when you hover something)
	private final java.util.Map<AbstractWidget, Component> widgetTips = new java.util.IdentityHashMap<>();
	private @Nullable Component pendingTip;
	private @Nullable Object tipOwner;
	private long tipSince;
	private int tipMouseX;
	private int tipMouseY;

	private void tip(Object owner, Component text) {
		if (pendingTip == null) {
			pendingTip = text;
			if (owner != tipOwner) {
				tipOwner = owner;
				tipSince = Util.getMillis();
			}
		}
	}

	private <W extends AbstractWidget> W tipFor(W widget, Component text) {
		widgetTips.put(widget, text);
		return widget;
	}

	public BarsMenuScreen(@Nullable Screen parent) {
		super(Component.translatable("fancybars.menu.title"));
		this.parent = parent;
	}

	/** Where the menu was last left (tab, search and scroll), kept until you log off. */
	private static float rememberedScroll = 0;
	/** A setting to scroll to and highlight after jumping there from search. */
	private static @Nullable String pendingJump;
	private @Nullable Item highlight;
	private @Nullable Tab hoverJump;
	private long highlightUntil;
	private final java.util.Map<Item, Category> searchOrigin = new java.util.IdentityHashMap<>();

	/** Opens the menu where it was last left. */
	public static BarsMenuScreen openLast(@Nullable Screen parent) {
		return new BarsMenuScreen(parent);
	}

	/** Back to Home (called when you log off). */
	public static void resetMemory() {
		category = Category.HOME;
		tab = Tab.HOME;
		search = "";
		rememberedScroll = 0;
		selectedFeature.clear();
	}

	public static BarsMenuScreen openAt(@Nullable Screen parent, Category start) {
		rememberedScroll = 0;
		category = start;
		tab = Tab.of(start);
		search = "";
		return new BarsMenuScreen(parent);
	}

	public @Nullable Screen getParent() {
		return parent;
	}

	// ================================================================ Layout

	@Override
	protected void init() {
		super.init();
		if (openedAt < 0) {
			openedAt = Util.getMillis();
			scroll = scrollTarget = rememberedScroll;
		}
		bars.updatePositions(false);
		widgetTips.clear();
		dev.fancybars.gifs.GifStore.ensureLoaded();
		ItemProtection.refreshFromInventory();

		totalWidth = Math.min(width - 20, 520);
		totalHeight = Math.min(height - 16, 320);
		x0 = (width - totalWidth) / 2;
		y0 = (height - totalHeight) / 2;

		// Header: brand · page name ........ search  [x]
		int searchW = Math.min(150, totalWidth / 3);
		SearchField searchField = new SearchField(searchW, 16, search, Component.translatable("fancybars.menu.search"), text -> {
			search = text;
			scrollTarget = scroll = 0;
			focusSearch = true;
			rebuildNextTick = true;
		});
		searchField.setPosition(x0 + totalWidth - 8 - 18 - 4 - searchW, y0 + (HEADER_HEIGHT - 16) / 2);
		addRenderableWidget(searchField);
		if (focusSearch) {
			setFocused(searchField);
			focusSearch = false;
		}
		ModernButton close = new ModernButton(16, 16, Component.literal("✕"), this::onClose);
		tipFor(close, Component.translatable("gui.done"));
		close.setPosition(x0 + totalWidth - 8 - 16, y0 + (HEADER_HEIGHT - 16) / 2);
		addRenderableWidget(close);

		// Edit GUI, always in the bottom-right of the footer
		Component editLabel = Component.translatable("fancybars.menu.editGui");
		editGuiW = Theme.width(font, editLabel) + 16;
		editGuiButton = new ModernButton(editGuiW, 14, editLabel, ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new BarEditorScreen(BarsMenuScreen.this)));
		tipFor(editGuiButton, Component.translatable("fancybars.menu.editGui.@Tooltip"));
		editGuiButton.setPosition(x0 + totalWidth - 8 - editGuiW, y0 + totalHeight - FOOTER_HEIGHT + (FOOTER_HEIGHT - 14) / 2);
		editGuiButton.visible = !onHome();
		addRenderableWidget(editGuiButton);

		// Category tabs across the top, wrapping onto a second row when needed
		int tx = x0 + 6;
		int ty = y0 + HEADER_HEIGHT;
		for (Tab c : Tab.values()) {
			int tw = Theme.width(font, c.label()) + 16;
			if (tx + tw > x0 + totalWidth - 6) {
				tx = x0 + 6;
				ty += TAB_HEIGHT;
			}
			SidebarItem item = new SidebarItem(c, tw, TAB_HEIGHT);
			item.setPosition(tx, ty);
			addRenderableWidget(item);
			tx += tw;
		}
		tabsBottom = ty + TAB_HEIGHT;

		// tabs other than Home show their features in a list on the left and the picked one's settings on the right
		split = search.isBlank() && tab != Tab.HOME;
		listW = split ? Math.min(LIST_W, totalWidth / 3) : 0;
		contentX = x0 + 10 + (split ? listW + 10 : 0);
		contentY = tabsBottom + 1 + CONTENT_PADDING;
		contentW = totalWidth - 20 - (split ? listW + 10 : 0);
		contentH = y0 + totalHeight - FOOTER_HEIGHT - CONTENT_PADDING - contentY;

		// Content
		buildItems();
		if (split && sections.size() <= 1) {
			// a tab with a single feature (Spotify) doesn't need a list: full width instead
			split = false;
			listW = 0;
			contentX = x0 + 10;
			contentW = totalWidth - 20;
			buildItems();
		}
		contentWidgets.clear();
		for (Item item : items) {
			for (AbstractWidget widget : item.widgets) {
				contentWidgets.add(widget);
				addWidget(widget);
			}
		}
		layoutContent();

		// Feature list
		if (split && !sections.isEmpty()) {
			int rowH = Math.max(13, Math.min(ROW_H, contentH / sections.size()));
			int ry = contentY;
			for (Section s : sections) {
				// the row first, then the feature's main switch on top of it (the row's clickable area stops short of
				// the switch, and the switch is drawn above the picked row's highlight instead of under it)
				int switchSpace = s.master != null ? ModernToggle.SWITCH_WIDTH + 6 : 0;
				FeatureRow row = new FeatureRow(s, listW - switchSpace, rowH);
				row.setPosition(x0 + 10, ry);
				addRenderableWidget(row);
				if (s.master != null) {
					ModernToggle toggle = s.master.toggle;
					toggle.setPosition(x0 + 10 + listW - ModernToggle.SWITCH_WIDTH - 4, ry + (rowH - ModernToggle.SWITCH_HEIGHT) / 2);
					toggle.visible = true;
					addRenderableWidget(toggle);
					tipFor(toggle, s.master.tooltip != null ? s.master.tooltip : s.title);
				}
				ry += rowH;
			}
		}

		// arrived here from a search result: scroll to that setting and flash it
		if (pendingJump != null) {
			String target = pendingJump;
			pendingJump = null;
			for (Item item : items) {
				if (item.searchable && item.searchText.equals(target)) {
					scrollTarget = scroll = Math.clamp(item.y - contentY - 30 + scroll, 0, maxScroll());
					layoutContent();
					highlight = item;
					highlightUntil = Util.getMillis() + 1600;
					break;
				}
			}
		}
	}

	/** Leaves search and opens the page that holds {@code item}, scrolled to it. */
	private void jumpTo(Item item, Category c) {
		tab = Tab.of(c);
		category = c;
		search = "";
		pendingJump = item.searchText;
		scroll = scrollTarget = 0;
		rebuildNextTick = true;
	}

	/** Sound files dropped on the menu are added to the etherwarp sounds. */
	@Override
	public void onFilesDrop(List<java.nio.file.Path> paths) {
		int added = dev.fancybars.items.EtherwarpSound.addFiles(paths);
		if (added > 0) {
			rebuildWidgets();
			if (minecraft.player != null) minecraft.player.sendOverlayMessage(Component.translatable("fancybars.etherwarpSound.added", added).withStyle(net.minecraft.ChatFormatting.GREEN));
		}
	}

	private void switchCategory(Tab t) {
		tab = t;
		category = t.categories[0];
		search = "";
		scroll = scrollTarget = 0;
		rebuildNextTick = true;
	}

	private void layoutContent() {
		int y = contentY - Math.round(scroll);
		int total = 0;
		for (Item item : items) {
			item.y = y;
			item.layout(contentX, y, contentW - 6);
			if (item.height <= 0) continue; // collapsed (e.g. a closed dropdown's rows)
			y += item.height + ITEM_GAP;
			total += item.height + ITEM_GAP;
		}
		contentHeight = Math.max(0, total - ITEM_GAP);
		for (AbstractWidget widget : contentWidgets) {
			widget.visible = widget.getBottom() > contentY && widget.getY() < contentY + contentH;
		}
	}

	private float maxScroll() {
		return Math.max(0, contentHeight - contentH);
	}

	// ================================================================ Content

	private void buildItems() {
		items.clear();
		String query = search.trim().toLowerCase(Locale.ROOT);
		if (!query.isEmpty()) {
			List<Item> matches = new ArrayList<>();
			searchOrigin.clear();
			for (Category c : Category.values()) {
				for (Item item : c == Category.HOME ? homeItems() : itemsFor(c)) {
					if (item.searchable && item.searchText.toLowerCase(Locale.ROOT).contains(query)) {
						matches.add(item);
						searchOrigin.put(item, c);
					}
				}
			}
			items.add(new HeaderItem(Component.translatable("fancybars.menu.results", search), matches.isEmpty() ? Component.translatable("fancybars.menu.noResults") : null));
			items.addAll(matches);
		} else {
			if (tab == Tab.HOME) {
				items.addAll(homeItems());
			} else {
				List<Item> all = new ArrayList<>();
				for (Category c : tab.categories) {
					List<Item> list = itemsFor(c);
					// grouped tabs: every part gets its own section label
					if (tab.categories.length > 1 && (list.isEmpty() || !(list.getFirst() instanceof HeaderItem))) all.add(new HeaderItem(c.label(), null));
					all.addAll(list);
				}
				if (tab == Tab.BARS) {
					all.add(new HeaderItem(Component.translatable("fancybars.menu.layout"), null));
					all.add(resetLayoutRow());
				}
				if (!split) {
					items.addAll(all);
					return;
				}
				splitIntoSections(all);
				if (sections.isEmpty()) {
					items.addAll(all);
					return;
				}
				Section shown = pickSection();
				items.addAll(shown.items);
			}
		}
	}

	/** Each section label starts a feature; a feature whose first setting is an on/off switch shows it in the list. */
	private void splitIntoSections(List<Item> all) {
		sections.clear();
		sectionsTab = tab;
		Section current = null;
		for (Item item : all) {
			if (item instanceof HeaderItem header) {
				current = new Section(header.title);
				sections.add(current);
			} else if (current == null) {
				current = new Section(tab.label());
				sections.add(current);
			}
			current.items.add(item);
		}
		// a label with nothing under it (Settings' "General", directly followed by Appearance) isn't a feature
		sections.removeIf(s -> s.items.stream().allMatch(item -> item instanceof HeaderItem));
		for (Section s : sections) {
			long settings = s.items.stream().filter(item -> !(item instanceof HeaderItem)).count();
			for (Item item : s.items) {
				if (item instanceof HeaderItem) continue;
				// only a switch that turns the whole feature on or off, and never the feature's only setting (that
				// would leave its page empty)
				if (item instanceof ToggleItem toggle && isFeatureSwitch(toggle.key) && settings > 1) {
					s.master = toggle;
					s.items.remove(toggle);
				}
				break;
			}
		}
	}

	/** Settings that turn a whole feature on or off (as opposed to the first option of a feature). */
	private static final java.util.Set<String> FEATURE_SWITCHES = java.util.Set.of("enableBars", "rarityBackground", "rarityOutline", "chestValue",
			"glowingDroppedItems", "etherwarpOutline", "screenImagesInScreens", "swordBlock", "titlesShown", "bossBarShown",
			"storageOverlay", "enableVanillaStyleManaBar");

	private static boolean isFeatureSwitch(String key) {
		return key.endsWith("Enabled") || FEATURE_SWITCHES.contains(key);
	}

	/** The feature to show: the one jumped to from search, else the last one picked on this tab, else the first. */
	private Section pickSection() {
		if (pendingJump != null) {
			for (Section s : sections) {
				boolean here = s.master != null && s.master.searchText.equals(pendingJump);
				for (Item item : s.items) here |= item.searchable && item.searchText.equals(pendingJump);
				if (here) {
					selectedFeature.put(tab, s.id);
					return s;
				}
			}
		}
		String wanted = selectedFeature.get(tab);
		for (Section s : sections) if (s.id.equals(wanted)) return s;
		return sections.getFirst();
	}

	private void selectFeature(Section s) {
		if (s.id.equals(selectedFeature.get(tab))) return;
		selectedFeature.put(tab, s.id);
		scroll = scrollTarget = 0;
		rebuildNextTick = true;
	}

	/** A feature in the list on the left: its name, highlighted when picked. */
	private class FeatureRow extends AbstractWidget {
		private final Section section;
		private float hover = 0;
		private long last = Util.getMillis();

		FeatureRow(Section section, int w, int h) {
			super(0, 0, w, h, section.title);
			this.section = section;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			boolean selected = section.id.equals(selectedFeature.get(tab)) || selectedFeature.get(tab) == null && sections.getFirst() == section;
			hover = Theme.approach(hover, isHovered() ? 1 : 0, 8, last);
			last = Util.getMillis();
			if (selected) Theme.roundedRect(graphics, getX(), getY() + 1, listW, getHeight() - 2, 3, Theme.SELECTED);
			else if (hover > 0.01f) Theme.roundedRect(graphics, getX(), getY() + 1, listW, getHeight() - 2, 3, Theme.withAlpha(Theme.SURFACE_HOVER, 0.6f * hover));
			if (selected) Theme.fillF(graphics, getX(), getY() + 3, 1.5f, getHeight() - 6, Theme.ACCENT);
			int color = selected ? Theme.TEXT : Theme.lerpColor(Theme.TEXT_MUTED, Theme.TEXT_SOFT, hover);
			Theme.textInBox(graphics, font, clip(section.title, getWidth() - 10), getX() + 7, getY(), getHeight(), color);
			if (isHovered()) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		public void onClick(MouseButtonEvent click, boolean doubled) {
			selectFeature(section);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}

	/** Home: quick actions, what's new in this version, then the last 5 updates (click one to open it). */
	private List<Item> homeItems() {
		List<Item> list = new ArrayList<>();
		list.add(new ActionRowItem());
		List<dev.fancybars.util.Changelog.Entry> log = dev.fancybars.util.Changelog.entries();
		if (!log.isEmpty()) {
			list.add(new HeaderItem(Component.translatable("fancybars.home.whatsNew", log.getFirst().version()), null));
			list.add(new ChangelogItem(log.getFirst(), true));
			if (log.size() > 1) list.add(new HeaderItem(Component.translatable("fancybars.home.pastUpdates"), Component.translatable("fancybars.home.pastUpdatesHint")));
			for (int i = 1; i < Math.min(log.size(), 6); i++) list.add(new ChangelogItem(log.get(i), false));
		}
		return list;
	}

	private static final java.util.Set<String> OPEN_VERSIONS = new java.util.HashSet<>();

	/** One version of the changelog: a row with the version and date, expanding to its added / fixed lists. */
	private class ChangelogItem extends Item {
		private final dev.fancybars.util.Changelog.Entry entry;
		private final boolean always;
		private final List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
		private final List<Boolean> bullet = new ArrayList<>();
		private final List<Integer> lineColors = new ArrayList<>();
		private int wrapWidth = -1;
		private int lastX;
		private int lastW;
		private static final int HEAD = 24;
		private static final int LINE = 11;

		ChangelogItem(dev.fancybars.util.Changelog.Entry entry, boolean always) {
			this.entry = entry;
			this.always = always;
			this.height = HEAD;
			this.searchable = false; // update notes never show up in search
			this.searchText = "changelog update what's new " + entry.version() + " " + String.join(" ", entry.added()) + " " + String.join(" ", entry.fixed());
		}

		private boolean open() {
			return always || OPEN_VERSIONS.contains(entry.version());
		}

		@Override
		void layout(int x, int y, int w) {
			lastX = x;
			lastW = w;
			if (w != wrapWidth) {
				wrapWidth = w;
				lines.clear();
				bullet.clear();
				lineColors.clear();
				addSection("fancybars.home.added", entry.added(), w);
				addSection("fancybars.home.fixed", entry.fixed(), w);
			}
			height = open() ? HEAD + lines.size() * LINE + 8 : HEAD;
		}

		private void addSection(String key, List<String> points, int w) {
			if (points == null || points.isEmpty()) return;
			lines.add(Theme.bold(Component.translatable(key)).getVisualOrderText());
			bullet.add(false);
			lineColors.add(Theme.TEXT_MUTED);
			for (String p : points) {
				boolean first = true;
				for (net.minecraft.util.FormattedCharSequence line : font.split(Theme.styled(Component.literal(p)), w - 34)) {
					lines.add(line);
					bullet.add(first);
					lineColors.add(Theme.TEXT_SOFT);
					first = false;
				}
			}
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = !always && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + HEAD;
			row(graphics, x, y, w, height, hovered);
			Component version = Theme.mono(Component.literal("v" + entry.version()));
			Theme.drawAtCapTop(graphics, font, version, x + 8, y + (HEAD - Theme.MONO_CAP) / 2f, Theme.MONO_CAP, Theme.colorAt(graphics, Theme.ACCENT, x));
			int count = (entry.added() == null ? 0 : entry.added().size()) + (entry.fixed() == null ? 0 : entry.fixed().size());
			Component summary = Component.translatable("fancybars.home.changes", count);
			Theme.textInBox(graphics, font, summary, x + 70, y, HEAD, Theme.TEXT);
			Theme.monoInBox(graphics, font, Component.literal(entry.date()), x + w - (always ? 8 : 22), y, HEAD, Theme.TEXT_DISABLED);
			if (!always) {
				// chevron
				float cx = x + w - 11;
				float cy = y + HEAD / 2f;
				boolean isOpen = open();
				for (int i = 0; i < 3; i++) {
					float dy = isOpen ? 1 - i : i - 1;
					Theme.fillF(graphics, cx - i - 0.5f, cy + dy * 0.9f, i * 2 + 1, 0.9f, Theme.TEXT_MUTED);
				}
				if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
			}
			if (open()) {
				int ly = y + HEAD;
				for (int i = 0; i < lines.size(); i++) {
					boolean isBullet = bullet.get(i);
					boolean isHeading = lineColors.get(i) == Theme.TEXT_MUTED;
					int tx = isHeading ? x + 8 : x + 22;
					if (isBullet) Theme.roundedRect(graphics, x + 14, ly + LINE / 2f - 1.25f, 2.5f, 2.5f, 1.25f, Theme.ACCENT);
					Theme.drawSeqInBox(graphics, font, lines.get(i), tx, ly, LINE, lineColors.get(i));
					ly += LINE;
				}
			}
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (always || mouseX < lastX || mouseX >= lastX + lastW || mouseY < y || mouseY >= y + HEAD) return false;
			if (!OPEN_VERSIONS.remove(entry.version())) OPEN_VERSIONS.add(entry.version());
			layoutContent();
			return true;
		}
	}

	private List<Item> itemsFor(Category c) {
		List<Item> list = new ArrayList<>();
		switch (c) {
			case HOME -> {
				list.add(new ActionRowItem());
				list.add(new InfoCardItem(Component.translatable("fancybars.home.title"), List.of(
						Component.translatable("fancybars.home.line1"),
						Component.translatable("fancybars.home.line2"),
						Component.translatable("fancybars.home.line3"),
						Component.translatable("fancybars.home.line4")), true));
				list.add(new InfoCardItem(Component.translatable("fancybars.home.changesTitle"), List.of(
						Component.translatable("fancybars.home.change1"),
						Component.translatable("fancybars.home.change2"),
						Component.translatable("fancybars.home.change3")), false));
			}
			case BARS -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.bars"), null));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY,
						() -> minecraft.gui.setScreen(BarEditorScreen.barsOnly(BarsMenuScreen.this)))));
				for (StatusBarType type : StatusBarType.values()) {
					StatusBar bar = bars.statusBars.get(type);
					if (bar != null) list.add(new BarItem(bar));
				}
				list.add(new HeaderItem(Component.translatable("fancybars.bars.options"), null));
				list.add(new ToggleItem("enableBars", () -> config.enableBars, value -> config.enableBars = value));
				list.add(new ToggleItem("enableBarsRift", () -> config.enableBarsRift, value -> config.enableBarsRift = value));
				list.add(new ToggleItem("riftHealthHP", () -> config.riftHealthHP, value -> config.riftHealthHP = value));
				list.add(new ToggleItem("showEstimatedTilde", () -> config.showEstimatedTilde, value -> config.showEstimatedTilde = value));
				list.add(new ToggleItem("hideMana", () -> config.hideMana, value -> config.hideMana = value));
				list.add(new CycleItem());
			}
			case STYLE -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.style"), null));
				for (FancyBarsConfig.BarStyle style : FancyBarsConfig.BarStyle.values()) list.add(new StyleItem(style));
				list.add(new ToggleItem("smoothBarText", () -> config.smoothBarText, value -> config.smoothBarText = value));
			}
			case ITEMS -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.protection"), null));
				list.add(new ToggleItem("itemProtectionEnabled", () -> config.itemProtectionEnabled, value -> config.itemProtectionEnabled = value));
				list.add(new ToggleItem("protectionChatNotification", () -> config.protectionChatNotification, value -> config.protectionChatNotification = value));
				list.add(new StarItem());
				list.add(new ToggleItem("protectionStarInFront", () -> config.protectionStarInFront, value -> config.protectionStarInFront = value));
				list.add(new ProtectedItemsItem());
				list.add(new DropdownSearchItem(() -> protectedOpen && ItemProtection.protectedCount() > 0, protectedQuery, v -> protectedQuery = v, "fancybars.protection.search"));
				for (String uuid : new ArrayList<>(config.protectedItems)) list.add(new ProtectedRowItem(uuid));
				list.add(new HeaderItem(Component.translatable("fancybars.rarityBackground.title"), null));
				list.add(new ToggleItem("rarityBackground", () -> config.rarityBackground, value -> config.rarityBackground = value));
				list.add(new ToggleItem("rarityBackgroundHotbar", () -> config.rarityBackgroundHotbar, value -> config.rarityBackgroundHotbar = value));
				list.add(new ValueCycleItem("rarityBackgroundStyle", new int[]{0, 1, 4, 2, 3}, () -> config.rarityBackgroundStyle,
						value -> config.rarityBackgroundStyle = value, dev.fancybars.items.RarityBackground::styleName));
				list.add(new SliderItem("rarityBackgroundOpacity", 0.05f, 1, 0.01f, true, () -> config.rarityBackgroundOpacity, value -> config.rarityBackgroundOpacity = value));
				list.add(new HeaderItem(Component.translatable("fancybars.rarityOutline.title"), null));
				list.add(new ToggleItem("rarityOutline", () -> config.rarityOutline, value -> config.rarityOutline = value));
				list.add(new ToggleItem("rarityOutlineHotbar", () -> config.rarityOutlineHotbar, value -> config.rarityOutlineHotbar = value));
				list.add(new SliderItem("rarityOutlineThickness", 0.25f, 1.5f, 0.25f, false, () -> config.rarityOutlineThickness, value -> config.rarityOutlineThickness = value));
				list.add(new SliderItem("rarityOutlineOpacity", 0.05f, 1, 0.01f, true, () -> config.rarityOutlineOpacity, value -> config.rarityOutlineOpacity = value));
				list.add(new HeaderItem(Component.translatable("fancybars.chestValue.title"), null));
				list.add(new ToggleItem("chestValue", () -> config.chestValue, value -> config.chestValue = value));
				list.add(new ToggleItem("chestValueOwnInventory", () -> config.chestValueOwnInventory, value -> config.chestValueOwnInventory = value));
				list.add(new ToggleItem("chestValueInDungeons", () -> config.chestValueInDungeons, value -> config.chestValueInDungeons = value));
				list.add(new ToggleItem("chestValueBackground", () -> config.chestValueBackground, value -> config.chestValueBackground = value));
				list.add(new ToggleItem("chestValueHighlight", () -> config.chestValueHighlight, value -> config.chestValueHighlight = value));
				list.add(new ToggleItem("chestValueCompact", () -> config.chestValueCompact, value -> config.chestValueCompact = value));
				list.add(new ToggleItem("chestValueAscending", () -> config.chestValueAscending, value -> config.chestValueAscending = value));
				list.add(new ToggleItem("chestValueIgnoreSoulbound", () -> config.chestValueIgnoreSoulbound, value -> config.chestValueIgnoreSoulbound = value));
				list.add(new SliderItem("chestValueItems", 1, 50, 1, false, () -> (float) config.chestValueItems, value -> config.chestValueItems = Math.round(value)));
				list.add(new SliderItem("chestValueHideBelow", 0, 10000000, 50000, false, () -> (float) config.chestValueHideBelow, value -> config.chestValueHideBelow = Math.round(value)));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.CHEST_VALUE))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.CHEST_VALUE.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.glowingDroppedItems.title"), null));
				list.add(new ToggleItem("glowingDroppedItems", () -> config.glowingDroppedItems, value -> config.glowingDroppedItems = value));
				list.add(new SliderItem("glowingDroppedItemsRange", 4, 100, 1, false, () -> config.glowingDroppedItemsRange, value -> config.glowingDroppedItemsRange = value));
				list.add(new HeaderItem(Component.translatable("fancybars.etherwarp.title"), null));
				list.add(new ToggleItem("etherwarpOutline", () -> config.etherwarpOutline, value -> config.etherwarpOutline = value));
				list.add(new SwatchItem("etherwarpColor", () -> new Color(config.etherwarpColor, false), color -> config.etherwarpColor = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("etherwarpShowInvalid", () -> config.etherwarpShowInvalid, value -> config.etherwarpShowInvalid = value));
				list.add(new SwatchItem("etherwarpInvalidColor", () -> new Color(config.etherwarpInvalidColor, false), color -> config.etherwarpInvalidColor = color.getRGB() & 0xFFFFFF));
				list.add(new ValueCycleItem("etherwarpStyle", new int[]{0, 1, 2}, () -> config.etherwarpStyle,
						value -> config.etherwarpStyle = value, v -> Component.translatable("fancybars.etherwarp.style." + v)));
				list.add(new SliderItem("etherwarpFillOpacity", 0.05f, 1, 0.01f, true, () -> config.etherwarpFillOpacity, value -> config.etherwarpFillOpacity = value));
				list.add(new SliderItem("etherwarpLineWidth", 1, 8, 0.5f, false, () -> config.etherwarpLineWidth, value -> config.etherwarpLineWidth = value));
				List<dev.fancybars.items.EtherwarpSound.Option> sounds = dev.fancybars.items.EtherwarpSound.options();
				int[] soundIndexes = new int[sounds.size()];
				for (int i = 0; i < soundIndexes.length; i++) soundIndexes[i] = i;
				list.add(new ValueCycleItem("etherwarpSound", soundIndexes, () -> {
					for (int i = 0; i < sounds.size(); i++) if (sounds.get(i).key().equals(config.etherwarpSound)) return i;
					return 0;
				}, value -> {
					config.etherwarpSound = sounds.get(value).key();
					dev.fancybars.items.EtherwarpSound.play();
				}, v -> sounds.get(v).label()));
				list.add(new SliderItem("etherwarpSoundVolume", 0, 2, 0.05f, true, () -> config.etherwarpSoundVolume, value -> config.etherwarpSoundVolume = value));
				list.add(new SliderItem("etherwarpSoundPitch", 0.5f, 2, 0.05f, false, () -> config.etherwarpSoundPitch, value -> config.etherwarpSoundPitch = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.etherwarpSound.test"), ModernButton.Style.PRIMARY, dev.fancybars.items.EtherwarpSound::play),
						new ModernButton(10, 20, Component.translatable("fancybars.etherwarpSound.openFolder"), dev.fancybars.items.EtherwarpSound::openFolder)));
				list.add(new HeaderItem(Component.translatable("fancybars.itemList.title"), null));
				list.add(new ToggleItem("itemListEnabled", () -> config.itemListEnabled, value -> config.itemListEnabled = value));
				list.add(new SliderItem("itemListColumns", 0, 20, 1, false, () -> (float) config.itemListColumns, value -> config.itemListColumns = Math.round(value)));
				list.add(new SliderItem("itemListRows", 0, 30, 1, false, () -> (float) config.itemListRows, value -> config.itemListRows = Math.round(value)));
				list.add(new ToggleItem("itemListBackground", () -> config.itemListBackground, value -> config.itemListBackground = value));
				list.add(new ValueCycleItem("itemListSort", new int[]{0, 1, 2, 3, 4, 5}, () -> config.itemListSort,
						value -> config.itemListSort = value, v -> Component.translatable("fancybars.itemList.sort." + v)));
				list.add(new ToggleItem("itemListHideInDungeons", () -> config.itemListHideInDungeons, value -> config.itemListHideInDungeons = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.ITEM_LIST))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.ITEM_LIST.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.itemValue"), null));
				list.add(new ToggleItem("itemValueEnabled", () -> config.itemValueEnabled, value -> config.itemValueEnabled = value));
				list.add(new ToggleItem("itemValueEstimated", () -> config.itemValueEstimated, value -> config.itemValueEstimated = value));
				list.add(new ToggleItem("itemValueLowestBin", () -> config.itemValueLowestBin, value -> config.itemValueLowestBin = value));
				list.add(new ToggleItem("itemValueAvgBin", () -> config.itemValueAvgBin, value -> config.itemValueAvgBin = value));
				list.add(new ToggleItem("itemValueBazaar", () -> config.itemValueBazaar, value -> config.itemValueBazaar = value));
				list.add(new ToggleItem("itemValueNpc", () -> config.itemValueNpc, value -> config.itemValueNpc = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.itemCustomization"), null));
				list.add(new ToggleItem("itemCustomizationEnabled", () -> config.itemCustomizationEnabled, value -> config.itemCustomizationEnabled = value));
				list.add(new ToggleItem("itemCustomizationButton", () -> config.itemCustomizationButton, value -> config.itemCustomizationButton = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.items.open"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new dev.fancybars.items.ItemChangerScreen(BarsMenuScreen.this))),
						new ModernButton(10, 20, Component.translatable("fancybars.items.resetAll"), () -> minecraft.gui.setScreen(new ConfirmPopup(BarsMenuScreen.this,
								Component.translatable("fancybars.items.resetAll.title"),
								Component.translatable("fancybars.items.resetAll.message"),
								() -> {
									config.customItemModels.clear();
									config.customItemNames.clear();
									config.customGlint.clear();
									config.customDyeColors.clear();
									config.customAnimatedDyes.clear();
									config.customArmorTrims.clear();
									config.customArmorModel.clear();
									config.customHelmetTextures.clear();
									config.customAnimatedHelmetTextures.clear();
									dev.fancybars.items.Customization.clearCaches();
									FancyBarsConfig.save();
								})))));
				list.add(new HeaderItem(Component.translatable("fancybars.glint.title"), Component.translatable("fancybars.glint.hint")));
				list.add(new GlintPreviewItem());
				list.add(new ToggleItem("glintCustom", () -> config.glintCustom, value -> {
					config.glintCustom = value;
					dev.fancybars.items.GlintCustomizer.changed();
				}));
				List<String> glintTextures = dev.fancybars.items.GlintCustomizer.textures();
				int[] glintIndexes = new int[glintTextures.size()];
				for (int i = 0; i < glintIndexes.length; i++) glintIndexes[i] = i;
				list.add(new ValueCycleItem("glintTexture", glintIndexes, () -> Math.max(0, glintTextures.indexOf(config.glintTexture)), value -> {
					config.glintTexture = glintTextures.get(value);
					dev.fancybars.items.GlintCustomizer.changed();
				}, v -> Component.literal(dev.fancybars.items.GlintCustomizer.label(glintTextures.get(v)))));
				list.add(new ValueCycleItem("glintColorMode", new int[]{0, 1, 2}, () -> config.glintColorMode, value -> {
					config.glintColorMode = value;
					dev.fancybars.items.GlintCustomizer.changed();
				}, v -> Component.translatable("fancybars.glint.colorMode." + v)));
				list.add(new SwatchItem("glintColor", () -> new Color(config.glintColor, false), color -> {
					config.glintColor = color.getRGB() & 0xFFFFFF;
					dev.fancybars.items.GlintCustomizer.changed();
				}));
				list.add(new SliderItem("glintStrength", 0, 3, 0.05f, true, () -> config.glintStrength, value -> {
					config.glintStrength = value;
					dev.fancybars.items.GlintCustomizer.changed();
				}));
				list.add(new SliderItem("glintSpeed", 0, 5, 0.05f, true, () -> config.glintSpeed, value -> config.glintSpeed = value));
				list.add(new SliderItem("glintSize", 0.25f, 4, 0.05f, true, () -> config.glintSize, value -> config.glintSize = value));
				list.add(new ToggleItem("glintArmor", () -> config.glintArmor, value -> {
					config.glintArmor = value;
					dev.fancybars.items.GlintCustomizer.changed();
				}));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.glint.openFolder"), ModernButton.Style.PRIMARY, dev.fancybars.items.GlintCustomizer::openFolder),
						new ModernButton(10, 20, Component.translatable("fancybars.glint.reload"), () -> {
							dev.fancybars.items.GlintCustomizer.changed();
							rebuildNextTick = true;
						}),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> {
							config.glintTexture = "vanilla";
							config.glintColorMode = 0;
							config.glintColor = 0x8A5CFF;
							config.glintStrength = 1;
							config.glintSpeed = 1;
							config.glintSize = 1;
							config.glintArmor = true;
							dev.fancybars.items.GlintCustomizer.changed();
							FancyBarsConfig.save();
							rebuildNextTick = true;
						})));
			}
			case GIFS -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.gifs"), null));
				list.add(new ToggleItem("gifsEnabled", () -> config.gifsEnabled, value -> config.gifsEnabled = value));
				list.add(new ToggleItem("gifsHideRecipeBook", () -> config.gifsHideRecipeBook, value -> config.gifsHideRecipeBook = value));
				list.add(new GifActionsItem());
				List<dev.fancybars.gifs.GifStore.Gif> gifs = dev.fancybars.gifs.GifStore.all();
				if (gifs.isEmpty()) {
					list.add(new InfoCardItem(Component.translatable("fancybars.gifs.emptyTitle"), List.of(
							Component.translatable("fancybars.gifs.empty1"),
							Component.translatable("fancybars.gifs.empty2"),
							Component.translatable("fancybars.gifs.empty3")), false));
				} else {
					for (dev.fancybars.gifs.GifStore.Gif gif : gifs) list.add(new GifItem(gif));
				}
				list.add(new HeaderItem(Component.translatable("fancybars.category.screenImages"), null));
				list.add(new ToggleItem("screenImagesInScreens", () -> config.screenImagesInScreens, value -> config.screenImagesInScreens = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.screenImages(BarsMenuScreen.this))),
						new ModernButton(10, 20, Component.translatable("fancybars.gifs.openFolder"), dev.fancybars.gifs.ScreenImages::openFolder),
						new ModernButton(10, 20, Component.translatable("fancybars.gifs.reload"), () -> {
							dev.fancybars.gifs.ScreenImages.reload();
							rebuildNextTick = true;
						})));
				List<dev.fancybars.gifs.ScreenImages.Image> images = dev.fancybars.gifs.ScreenImages.all();
				if (images.isEmpty()) {
					list.add(new InfoCardItem(Component.translatable("fancybars.screenImages.emptyTitle"), List.of(
							Component.translatable("fancybars.screenImages.empty1"),
							Component.translatable("fancybars.screenImages.empty2")), false));
				} else {
					for (dev.fancybars.gifs.ScreenImages.Image image : images) list.add(new ScreenImageItem(image));
				}
			}
			case DUNGEONS -> {
				list.add(new HeaderItem(Component.translatable("fancybars.lag.title"), null));
				list.add(new ToggleItem("lagReportEnabled", () -> config.lagReportEnabled, value -> config.lagReportEnabled = value));
				list.add(new ToggleItem("lagReportParty", () -> config.lagReportParty, value -> config.lagReportParty = value));
				list.add(new ToggleItem("lagReportCustom", () -> config.lagReportCustom, value -> config.lagReportCustom = value));
				list.add(new TextFieldItem("lagReportFormat", () -> config.lagReportFormat, value -> config.lagReportFormat = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.secrets"), null));
				list.add(new SecretsPreviewItem());
				list.add(new ToggleItem("secretsEnabled", () -> config.secretsEnabled, value -> config.secretsEnabled = value));
				list.add(new ToggleItem("secretsShowChest", () -> config.secretsShowChest, value -> config.secretsShowChest = value));
				list.add(new ToggleItem("secretsShowWord", () -> config.secretsShowWord, value -> config.secretsShowWord = value));
				list.add(new ToggleItem("secretsHideActionBar", () -> config.secretsHideActionBar, value -> config.secretsHideActionBar = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.SECRETS))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.SECRETS.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.melody"), Component.translatable("fancybars.melody.description")));
				list.add(new ToggleItem("melodyEnabled", () -> config.melodyEnabled, value -> config.melodyEnabled = value));
				list.add(new ToggleItem("melodyProgress", () -> config.melodyProgress, value -> config.melodyProgress = value));
				list.add(new ToggleItem("melodySendCoords", () -> config.melodySendCoords, value -> config.melodySendCoords = value));
				list.add(new ToggleItem("melodyGui", () -> config.melodyGui, value -> config.melodyGui = value));
				list.add(new ValueCycleItem("melodyShowPlayer", new int[]{0, 1, 2, 3}, () -> config.melodyShowPlayer, value -> config.melodyShowPlayer = value,
						value -> Component.translatable("fancybars.melody.showPlayer." + value)));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.MELODY))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.MELODY.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.terminals"), Component.translatable("fancybars.terminals.description")));
				list.add(new ToggleItem("termStatusEnabled", () -> config.termStatusEnabled, value -> config.termStatusEnabled = value));
				list.add(new ToggleItem("termHud", () -> config.termHud, value -> config.termHud = value));
				list.add(new ValueCycleItem("termShow", new int[]{0, 1, 2, 3, 4}, () -> config.termShow, value -> config.termShow = value,
						value -> Component.translatable("fancybars.terminals.show." + value)));
				list.add(new ValueCycleItem("termStyle", new int[]{0, 1, 2, 3}, () -> config.termStyle, value -> config.termStyle = value,
						value -> Component.translatable("fancybars.terminals.style." + value)));
				list.add(new SwatchItem("termColor", () -> new Color(config.termColor, false), color -> config.termColor = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("termThroughWalls", () -> config.termThroughWalls, value -> config.termThroughWalls = value));
				list.add(new ToggleItem("termHideDefault", () -> config.termHideDefault, value -> config.termHideDefault = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.TERM_INFO))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.TERM_INFO.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.rareDrops"), null));
				list.add(new RareDropsPreviewItem());
				list.add(new ToggleItem("rareDropsEnabled", () -> config.rareDropsEnabled, value -> config.rareDropsEnabled = value));
				list.add(new ToggleItem("rareDropsHud", () -> config.rareDropsHud, value -> config.rareDropsHud = value));
				list.add(new ToggleItem("rareDropsBackground", () -> config.rareDropsBackground, value -> config.rareDropsBackground = value));
				list.add(new ToggleItem("rareDropsChat", () -> config.rareDropsChat, value -> config.rareDropsChat = value));
				list.add(new ToggleItem("rareDropEffect", () -> config.rareDropEffect, value -> config.rareDropEffect = value));
				list.add(new ValueCycleItem("rareDropEffectMin", new int[]{0, 1, 2, 3}, () -> config.rareDropEffectMin,
						value -> config.rareDropEffectMin = value, v -> Component.translatable("fancybars.rareDropEffect.tier." + v)));
				list.add(new ToggleItem("rareDropEffectDungeon", () -> config.rareDropEffectDungeon, value -> config.rareDropEffectDungeon = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.RARE_DROPS))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.RARE_DROPS.reset()),
						new ModernButton(10, 20, Component.translatable("fancybars.rareDrops.resetCounts"), () -> minecraft.gui.setScreen(new ConfirmPopup(BarsMenuScreen.this,
								Component.translatable("fancybars.rareDrops.resetCounts.title"),
								Component.translatable("fancybars.rareDrops.resetCounts.message"),
								() -> {
									dev.fancybars.dungeons.RareDropTracker.reset();
									rebuildNextTick = true;
								})))));
				List<dev.fancybars.dungeons.RareDropTracker.Drop> history = dev.fancybars.dungeons.RareDropTracker.data().history;
				if (!history.isEmpty()) {
					List<Component> recent = new ArrayList<>();
					for (int i = history.size() - 1; i >= Math.max(0, history.size() - 5); i--) {
						dev.fancybars.dungeons.RareDropTracker.Drop drop = history.get(i);
						recent.add(Component.translatable("fancybars.rareDrops.recentLine",
								Component.literal(dev.fancybars.dungeons.RareDropTracker.color(drop.item) + drop.item),
								drop.floor.isEmpty() ? "?" : drop.floor, drop.runs,
								new java.text.SimpleDateFormat("MMM d").format(new java.util.Date(drop.time))));
					}
					list.add(new InfoCardItem(Component.translatable("fancybars.rareDrops.recent"), recent, false));
				}
				list.add(new RareDropsHeaderItem());
				list.add(new DropdownSearchItem(() -> rareDropsOpen, rareDropsQuery, v -> rareDropsQuery = v, "fancybars.rareDrops.search"));
				for (dev.fancybars.dungeons.RareDropTracker.RareItem item : dev.fancybars.dungeons.RareDropTracker.byFloor()) list.add(new RareDropRowItem(item));
			}
			case ACTION_BAR -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.actionBar"), null));
				list.add(new ActionBarPreviewItem());
				list.add(new ToggleItem("actionBarShown", () -> config.actionBarShown, value -> config.actionBarShown = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.ACTION_BAR))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.ACTION_BAR.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.actionBar.parts"), null));
				list.add(new ToggleItem("actionBarHideHealth", () -> config.actionBarHideHealth, value -> config.actionBarHideHealth = value));
				list.add(new ToggleItem("actionBarHideDefense", () -> config.actionBarHideDefense, value -> config.actionBarHideDefense = value));
				list.add(new ToggleItem("actionBarHideMana", () -> config.actionBarHideMana, value -> config.actionBarHideMana = value));
				list.add(new ToggleItem("hideMana", () -> config.hideMana, value -> config.hideMana = value));
				list.add(new ToggleItem("actionBarHideSkillXp", () -> config.actionBarHideSkillXp, value -> config.actionBarHideSkillXp = value));
				list.add(new ToggleItem("actionBarHideSecrets", () -> config.actionBarHideSecrets, value -> config.actionBarHideSecrets = value));
				list.add(new ToggleItem("actionBarHideVitality", () -> config.actionBarHideVitality, value -> config.actionBarHideVitality = value));
				list.add(new ToggleItem("actionBarHideRiftTime", () -> config.actionBarHideRiftTime, value -> config.actionBarHideRiftTime = value));
				list.add(new HeaderItem(Component.translatable("fancybars.actionBar.look"), null));
				list.add(new ToggleItem("actionBarCustomize", () -> config.actionBarCustomize, value -> config.actionBarCustomize = value));
				list.add(new ToggleItem("actionBarSmoothFont", () -> config.actionBarSmoothFont, value -> config.actionBarSmoothFont = value));
				list.add(new ToggleItem("actionBarShadow", () -> config.actionBarShadow, value -> config.actionBarShadow = value));
				list.add(new ToggleItem("actionBarFade", () -> config.actionBarFade, value -> config.actionBarFade = value));
				list.add(new ToggleItem("actionBarBackground", () -> config.actionBarBackground, value -> config.actionBarBackground = value));
				list.add(new SliderItem("actionBarBackgroundOpacity", 0.01f, 1, 0.01f, true, () -> config.actionBarBackgroundOpacity / 100f,
						value -> config.actionBarBackgroundOpacity = Math.round(value * 100)));
				list.add(new ToggleItem("actionBarUseCustomColor", () -> config.actionBarUseCustomColor, value -> config.actionBarUseCustomColor = value));
				list.add(new SwatchItem("actionBarColor", () -> new Color(config.actionBarColor, false), color -> config.actionBarColor = color.getRGB() | 0xFF000000));
			}
			case HUD -> {
				list.add(new HeaderItem(Component.translatable("fancybars.hud.general"), null));
				list.add(new ToggleItem("hudAlways", () -> config.hudAlways, value -> config.hudAlways = value));
				list.add(new HeaderItem(Component.translatable("fancybars.perf.title"), null));
				list.add(new ToggleItem("perfEnabled", () -> config.perfEnabled, value -> config.perfEnabled = value));
				list.add(new ToggleItem("perfShowFps", () -> config.perfShowFps, value -> config.perfShowFps = value));
				list.add(new ToggleItem("perfShowTps", () -> config.perfShowTps, value -> config.perfShowTps = value));
				list.add(new ToggleItem("perfColorTps", () -> config.perfColorTps, value -> config.perfColorTps = value));
				list.add(new SwatchItem("perfTextColor", () -> new Color(config.perfTextColor, false), color -> config.perfTextColor = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("perfBackground", () -> config.perfBackground, value -> config.perfBackground = value));
				list.add(new SwatchItem("perfBackgroundColor", () -> new Color(config.perfBackgroundColor, false), color -> config.perfBackgroundColor = color.getRGB() & 0xFFFFFF));
				list.add(new SliderItem("perfBackgroundOpacity", 0.01f, 1, 0.01f, true, () -> config.perfBackgroundOpacity, value -> config.perfBackgroundOpacity = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.PERFORMANCE))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.PERFORMANCE.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.clock.title"), null));
				list.add(new ToggleItem("clockEnabled", () -> config.clockEnabled, value -> config.clockEnabled = value));
				list.add(new ToggleItem("clock24h", () -> config.clock24h, value -> config.clock24h = value));
				list.add(new ToggleItem("clockSeconds", () -> config.clockSeconds, value -> config.clockSeconds = value));
				list.add(new ToggleItem("clockShowDate", () -> config.clockShowDate, value -> config.clockShowDate = value));
				list.add(new SwatchItem("clockTextColor", () -> new Color(config.clockTextColor, false), color -> config.clockTextColor = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("clockBackground", () -> config.clockBackground, value -> config.clockBackground = value));
				list.add(new SwatchItem("clockBackgroundColor", () -> new Color(config.clockBackgroundColor, false), color -> config.clockBackgroundColor = color.getRGB() & 0xFFFFFF));
				list.add(new SliderItem("clockBackgroundOpacity", 0.01f, 1, 0.01f, true, () -> config.clockBackgroundOpacity, value -> config.clockBackgroundOpacity = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.CLOCK))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.CLOCK.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.armor.title"), null));
				list.add(new ToggleItem("armorEnabled", () -> config.armorEnabled, value -> config.armorEnabled = value));
				list.add(new ToggleItem("armorHorizontal", () -> config.armorHorizontal, value -> config.armorHorizontal = value));
				list.add(new ToggleItem("armorBackground", () -> config.armorBackground, value -> config.armorBackground = value));
				list.add(new ToggleItem("armorBorder", () -> config.armorBorder, value -> config.armorBorder = value));
				list.add(new ToggleItem("armorBarrier", () -> config.armorBarrier, value -> config.armorBarrier = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.ARMOR))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.ARMOR.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.gummy.title"), null));
				list.add(new ToggleItem("gummyEnabled", () -> config.gummyEnabled, value -> config.gummyEnabled = value));
				list.add(new ToggleItem("gummyBackground", () -> config.gummyBackground, value -> config.gummyBackground = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.GUMMY))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.GUMMY.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.pet.title"), null));
				list.add(new ToggleItem("petEnabled", () -> config.petEnabled, value -> config.petEnabled = value));
				list.add(new ToggleItem("petBackground", () -> config.petBackground, value -> config.petBackground = value));
				list.add(new ToggleItem("petShowIcon", () -> config.petShowIcon, value -> config.petShowIcon = value));
				list.add(new ToggleItem("petRarityBackground", () -> config.petRarityBackground, value -> config.petRarityBackground = value));
				list.add(new ToggleItem("petXpRing", () -> config.petXpRing, value -> config.petXpRing = value));
				list.add(new ToggleItem("petRingRarity", () -> config.petRingRarity, value -> config.petRingRarity = value));
				list.add(new SwatchItem("petRingColor", () -> new Color(config.petRingColor, false), color -> config.petRingColor = color.getRGB() & 0xFFFFFF));
				list.add(new SliderItem("petBackgroundSize", 0, 1, 0.01f, true, () -> config.petBackgroundSize, value -> config.petBackgroundSize = value));
				list.add(new ToggleItem("petSeparator", () -> config.petSeparator, value -> config.petSeparator = value));
				list.add(new SwatchItem("petSeparatorColor", () -> new Color(config.petSeparatorColor, false), color -> config.petSeparatorColor = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("petRingUnfilled", () -> new Color(config.petRingUnfilled, false), color -> config.petRingUnfilled = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("petShowLevel", () -> config.petShowLevel, value -> config.petShowLevel = value));
				list.add(new ToggleItem("petShowSkin", () -> config.petShowSkin, value -> config.petShowSkin = value));
				list.add(new ToggleItem("petShowXp", () -> config.petShowXp, value -> config.petShowXp = value));
				list.add(new ToggleItem("petShowHeldItem", () -> config.petShowHeldItem, value -> config.petShowHeldItem = value));
				list.add(new ToggleItem("petItemIcon", () -> config.petItemIcon, value -> config.petItemIcon = value));
				list.add(new SliderItem("petItemIconSize", 0.5f, 2, 0.05f, true, () -> config.petItemIconSize, value -> config.petItemIconSize = value));
				list.add(new ToggleItem("petItemIconBackground", () -> config.petItemIconBackground, value -> config.petItemIconBackground = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.PET))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.PET.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.keystrokes"), null));
				list.add(new ToggleItem("keystrokesEnabled", () -> config.keystrokesEnabled, value -> config.keystrokesEnabled = value));
				list.add(new ValueCycleItem("keystrokesMode", new int[]{0, 1, 2}, () -> config.keystrokesMode,
						value -> config.keystrokesMode = value, dev.fancybars.hud.Keystrokes::modeName));
				list.add(new ToggleItem("keystrokesLeftCps", () -> config.keystrokesLeftCps, value -> config.keystrokesLeftCps = value));
				list.add(new ToggleItem("keystrokesRightCps", () -> config.keystrokesRightCps, value -> config.keystrokesRightCps = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.KEYSTROKES))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.KEYSTROKES.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.crosshair"), null));
				list.add(new ToggleItem("crosshairEnabled", () -> config.crosshairEnabled, value -> config.crosshairEnabled = value));
				list.add(new ToggleItem("crosshairInThirdPerson", () -> config.crosshairInThirdPerson, value -> config.crosshairInThirdPerson = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.crosshair.edit"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new dev.fancybars.crosshair.CrosshairEditorScreen(BarsMenuScreen.this)))));
				list.add(new HeaderItem(Component.translatable("fancybars.category.inventoryHud"), null));
				list.add(new ToggleItem("invHudEnabled", () -> config.invHudEnabled, value -> config.invHudEnabled = value));
				list.add(new ToggleItem("invHudBackground", () -> config.invHudBackground, value -> config.invHudBackground = value));
				list.add(new ToggleItem("invHudSlots", () -> config.invHudSlots, value -> config.invHudSlots = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.INVENTORY))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.INVENTORY.reset())));
			}
			case COMMANDS -> {
				list.add(new HeaderItem(Component.translatable("fancybars.commands.gfs"), null));
				list.add(new ToggleItem("gfsSuggestions", () -> config.gfsSuggestions, value -> config.gfsSuggestions = value));
				list.add(new HeaderItem(Component.translatable("fancybars.commands.calculator"), null));
				list.add(new ToggleItem("calculatorEnabled", () -> config.calculatorEnabled, value -> config.calculatorEnabled = value));
				list.add(new TextFieldItem("calculatorTriggers", () -> config.calculatorTriggers, value -> config.calculatorTriggers = value));
				list.add(new InfoCardItem(Component.translatable("fancybars.commands.calcExamples"), List.of(
						Component.translatable("fancybars.commands.calc1"),
						Component.translatable("fancybars.commands.calc2"),
						Component.translatable("fancybars.commands.calc3")), false));
				list.add(new HeaderItem(Component.translatable("fancybars.commands.shortcuts"), Component.translatable("fancybars.commands.shortcutsHint")));
				for (FancyBarsConfig.CommandAlias alias : config.commandAliases) list.add(new AliasRowItem(alias));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.commands.addShortcut"), ModernButton.Style.PRIMARY, () -> {
					config.commandAliases.add(new FancyBarsConfig.CommandAlias());
					FancyBarsConfig.save();
					rebuildNextTick = true;
				})));
				list.add(new HeaderItem(Component.translatable("fancybars.commands.shitters"), Component.translatable("fancybars.commands.shittersHint")));
				list.add(new ToggleItem("shitterAutoKick", () -> config.shitterAutoKick, value -> config.shitterAutoKick = value));
				list.add(new ShitterAddItem());
				for (String ign : new ArrayList<>(config.shitterList)) list.add(new ShitterRowItem(ign));
				if (dev.fancybars.kuudra.KuudraKick.AVAILABLE) {
				list.add(new HeaderItem(Component.translatable("fancybars.kuudraKick.title"), Component.translatable("fancybars.kuudraKick.hint")));
				list.add(new ToggleItem("kuudraKick", () -> config.kuudraKick, value -> config.kuudraKick = value));
				list.add(new TextFieldItem("kuudraKickMinRuns", () -> String.valueOf(config.kuudraKickMinRuns), value -> config.kuudraKickMinRuns = number(value)));
				list.add(new ValueCycleItem("kuudraKickTier", new int[]{5, 4, 3, 2, 1, 0}, () -> config.kuudraKickTier,
						value -> config.kuudraKickTier = value, v -> Component.translatable("fancybars.kuudraKick.tier." + v)));
				list.add(new TextFieldItem("kuudraKickMinMp", () -> String.valueOf(config.kuudraKickMinMp), value -> config.kuudraKickMinMp = number(value)));
				}
			}
			case SPOTIFY -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.spotify"), null));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.spotify.open"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new dev.fancybars.spotify.SpotifyScreen(BarsMenuScreen.this))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.SPOTIFY)))));
				list.add(new ToggleItem("spotifyEnabled", () -> config.spotifyEnabled, value -> config.spotifyEnabled = value));
				list.add(new ToggleItem("spotifyBrokeMode", () -> config.spotifyBrokeMode, value -> config.spotifyBrokeMode = value));
				list.add(new ToggleItem("spotifyHud", () -> config.spotifyHud, value -> config.spotifyHud = value));
				list.add(new ToggleItem("spotifyHudBackground", () -> config.spotifyHudBackground, value -> config.spotifyHudBackground = value));
				list.add(new ValueCycleItem("spotifyHudTime", new int[]{0, 1, 2}, () -> config.spotifyHudTime,
						value -> config.spotifyHudTime = value, v -> Component.translatable("fancybars.spotify.hudTime." + v)));
				list.add(new ToggleItem("spotifyInventory", () -> config.spotifyInventory, value -> config.spotifyInventory = value));
				list.add(new ToggleItem("spotifyPanelBackground", () -> config.spotifyPanelBackground, value -> config.spotifyPanelBackground = value));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.spotify.resetPanel"), () -> {
					config.spotifyPanelMoved = false;
					FancyBarsConfig.save();
				})));
				list.add(new InfoCardItem(Component.translatable("fancybars.spotify.aboutTitle"), List.of(
						Component.translatable(dev.fancybars.spotify.Spotify.connected() ? "fancybars.spotify.connected" : "fancybars.spotify.notConnected"),
						Component.translatable("fancybars.spotify.premium"),
						Component.translatable("fancybars.spotify.keys")), false));
			}
			case CHAT -> {
				list.add(new HeaderItem(Component.translatable("fancybars.chatEmoji.title"), Component.translatable("fancybars.chatEmoji.hint")));
				list.add(new ToggleItem("chatEmoji", () -> config.chatEmoji, value -> config.chatEmoji = value));
				list.add(new HeaderItem(Component.translatable("fancybars.chatStacking.title"), Component.translatable("fancybars.chatStacking.hint")));
				list.add(new ToggleItem("chatStacking", () -> config.chatStacking, value -> config.chatStacking = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.chatTabs"), null));
				list.add(new ToggleItem("chatTabsEnabled", () -> config.chatTabsEnabled, value -> {
					config.chatTabsEnabled = value;
					dev.fancybars.chat.ChatTabs.applyFilter();
				}));
				list.add(new ToggleItem("chatTabsSwitchChannel", () -> config.chatTabsSwitchChannel, value -> config.chatTabsSwitchChannel = value));
				list.add(new ToggleItem("chatTabsPrefill", () -> config.chatTabsPrefill, value -> config.chatTabsPrefill = value));
				String group = "";
				for (dev.fancybars.chat.ChatFilters.Filter filter : dev.fancybars.chat.ChatFilters.ALL) {
					if (!filter.group().equals(group)) {
						group = filter.group();
						list.add(new HeaderItem(Component.translatable("fancybars.chat.group." + group), null));
					}
					String id = filter.id();
					list.add(new ToggleItem("chat." + id, () -> config.chatFilters.contains(id), value -> {
						if (value) config.chatFilters.add(id);
						else config.chatFilters.remove(id);
					}));
				}
			}
			case COMBAT -> {
				list.add(new HeaderItem(Component.translatable("fancybars.voidgloomLasers.title"), Component.translatable("fancybars.voidgloomLasers.hint")));
				list.add(new ToggleItem("voidgloomLasers", () -> config.voidgloomLasers, value -> config.voidgloomLasers = value));
				list.add(new ToggleItem("voidgloomLasersOwnOnly", () -> config.voidgloomLasersOwnOnly, value -> config.voidgloomLasersOwnOnly = value));
				list.add(new SliderItem("voidgloomLasersScale", 1, 5, 0.25f, false, () -> config.voidgloomLasersScale, value -> config.voidgloomLasersScale = value));
				list.add(new HeaderItem(Component.translatable("fancybars.endProtectorAlert.title"), Component.translatable("fancybars.endProtectorAlert.hint")));
				list.add(new ToggleItem("endProtectorAlert", () -> config.endProtectorAlert, value -> config.endProtectorAlert = value));
				list.add(new HeaderItem(Component.translatable("fancybars.bossTag.title"), Component.translatable("fancybars.bossTag.hint")));
				list.add(new ToggleItem("bossTagEnabled", () -> config.bossTagEnabled, value -> config.bossTagEnabled = value));
				list.add(new ToggleItem("bossTagBackground", () -> config.bossTagBackground, value -> config.bossTagBackground = value));
				list.add(new ToggleItem("bossTagShowOwner", () -> config.bossTagShowOwner, value -> config.bossTagShowOwner = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.BOSS_TAG))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.BOSS_TAG.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.bestiary"), null));
				list.add(new ToggleItem("bestiaryEnabled", () -> config.bestiaryEnabled, value -> config.bestiaryEnabled = value));
				list.add(new ToggleItem("bestiaryBackground", () -> config.bestiaryBackground, value -> config.bestiaryBackground = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.BESTIARY))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.BESTIARY.reset()),
						new ModernButton(10, 20, Component.translatable("fancybars.bestiary.resetSession"), dev.fancybars.combat.BestiaryTracker::resetSession)));
				list.add(new BestiaryHeaderItem());
				list.add(new DropdownSearchItem(() -> bestiaryOpen, bestiaryQuery, v -> bestiaryQuery = v, "fancybars.bestiary.search"));
				// the mobs you track first, then the rest in bestiary order
				java.util.List<dev.fancybars.combat.BestiaryTracker.Mob> mobs = new java.util.ArrayList<>(dev.fancybars.combat.BestiaryTracker.mobs());
				mobs.sort(java.util.Comparator.comparing((dev.fancybars.combat.BestiaryTracker.Mob m) -> !dev.fancybars.combat.BestiaryTracker.isTracked(m.name())));
				for (dev.fancybars.combat.BestiaryTracker.Mob mob : mobs) list.add(new BestiaryRowItem(mob));
			}
			case MINING -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.commissions"), null));
				list.add(new ToggleItem("commissionsEnabled", () -> config.commissionsEnabled, value -> config.commissionsEnabled = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.COMMISSIONS))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.COMMISSIONS.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.ghosts"), null));
				list.add(new ToggleItem("ghostHitboxes", () -> config.ghostHitboxes, value -> config.ghostHitboxes = value));
				list.add(new SwatchItem("ghostHitboxColor", () -> new Color(config.ghostHitboxColor, false), color -> config.ghostHitboxColor = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("hideGhostAura", () -> config.hideGhostAura, value -> config.hideGhostAura = value));
				list.add(new ToggleItem("ghostTrackerEnabled", () -> config.ghostTrackerEnabled, value -> config.ghostTrackerEnabled = value));
				list.add(new ToggleItem("ghostTrackerBackground", () -> config.ghostTrackerBackground, value -> config.ghostTrackerBackground = value));
				list.add(new ToggleItem("ghostTrackerShowAll", () -> config.ghostTrackerShowAll, value -> config.ghostTrackerShowAll = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.GHOSTS))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.GHOSTS.reset()),
						new ModernButton(10, 20, Component.translatable("fancybars.ghosts.resetTracker"), () -> dev.fancybars.mining.Ghosts.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.forge"), null));
				list.add(new ToggleItem("forgeTrackerEnabled", () -> config.forgeTrackerEnabled, value -> config.forgeTrackerEnabled = value));
				list.add(new ToggleItem("forgeCost", () -> config.forgeCost, value -> config.forgeCost = value));
				list.add(new ToggleItem("forgeCostBackground", () -> config.forgeCostBackground, value -> config.forgeCostBackground = value));
				list.add(new ToggleItem("pickaxeAbilityTimer", () -> config.pickaxeAbilityTimer, value -> config.pickaxeAbilityTimer = value));
				list.add(new ToggleItem("pickaxeBarVertical", () -> config.pickaxeBarVertical, value -> config.pickaxeBarVertical = value));
				list.add(new ToggleItem("forgeNotify", () -> config.forgeNotify, value -> config.forgeNotify = value));
				list.add(new ToggleItem("forgeTrackerBackground", () -> config.forgeTrackerBackground, value -> config.forgeTrackerBackground = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.FORGE))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.FORGE.reset())));
			}
			case PLAYER -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.playerSize"), null));
				list.add(new ToggleItem("playerSizeEnabled", () -> config.playerSizeEnabled, value -> config.playerSizeEnabled = value));
				list.add(new SliderItem("playerSizeWidth", () -> config.playerSizeWidth, value -> config.playerSizeWidth = value));
				list.add(new SliderItem("playerSizeHeight", () -> config.playerSizeHeight, value -> config.playerSizeHeight = value));
				list.add(new SliderItem("playerSizeLength", () -> config.playerSizeLength, value -> config.playerSizeLength = value));
				list.add(new ToggleItem("playerSizeShowOthers", () -> config.playerSizeShowOthers, value -> config.playerSizeShowOthers = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.fullbright"), null));
				list.add(new ToggleItem("fullbright", () -> config.fullbright, value -> config.fullbright = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.particleHider"), null));
				list.add(new ToggleItem("hideParticles", () -> config.hideParticles, value -> {
					config.hideParticles = value;
					// the ones already flying disappear straight away too
					if (value && net.minecraft.client.Minecraft.getInstance().particleEngine != null) net.minecraft.client.Minecraft.getInstance().particleEngine.clearParticles();
				}));
				list.add(new HeaderItem(Component.translatable("fancybars.category.gauntlet"), null));
				list.add(new ToggleItem("gauntletOnHand", () -> config.gauntletOnHand, value -> config.gauntletOnHand = value));
				list.add(new SliderItem("gauntletSize", 0.5f, 1.5f, 0.05f, false, () -> config.gauntletSize, value -> config.gauntletSize = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.swordBlock"), null));
				list.add(new ToggleItem("swordBlock", () -> config.swordBlock, value -> config.swordBlock = value));
				list.add(new ToggleItem("swordBlockSwing", () -> config.swordBlockSwing, value -> config.swordBlockSwing = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.invisibleArm"), null));
				list.add(new ToggleItem("showArmWhileInvisible", () -> config.showArmWhileInvisible, value -> config.showArmWhileInvisible = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.viewmodel"), null));
				list.add(new ToggleItem("viewmodelEnabled", () -> config.viewmodelEnabled, value -> config.viewmodelEnabled = value));
				list.add(new ToggleItem("viewmodelIgnoreHaste", () -> config.viewmodelIgnoreHaste, value -> config.viewmodelIgnoreHaste = value));
				list.add(new ToggleItem("viewmodelNoSwing", () -> config.viewmodelNoSwing, value -> config.viewmodelNoSwing = value));
				list.add(new ToggleItem("viewmodelSwingInPlace", () -> config.viewmodelSwingInPlace, value -> config.viewmodelSwingInPlace = value));
				list.add(new ToggleItem("viewmodelSwingInPlaceItemsOnly", () -> config.viewmodelSwingInPlaceItemsOnly, value -> config.viewmodelSwingInPlaceItemsOnly = value));
				list.add(new ToggleItem("viewmodelNoReequip", () -> config.viewmodelNoReequip, value -> config.viewmodelNoReequip = value));
				list.add(new SliderItem("viewmodelSwingSpeed", 0.25f, 3, 0.01f, true, () -> config.viewmodelSwingSpeed, value -> config.viewmodelSwingSpeed = value));
				list.add(new ToggleItem("viewmodelApplyToHand", () -> config.viewmodelApplyToHand, value -> config.viewmodelApplyToHand = value));
				list.add(new HeaderItem(Component.translatable("fancybars.viewmodel.item"), null));
				list.add(new SliderItem("viewmodelX", -1, 1, 0.01f, false, () -> config.viewmodelItemX, value -> config.viewmodelItemX = value));
				list.add(new SliderItem("viewmodelY", -1, 1, 0.01f, false, () -> config.viewmodelItemY, value -> config.viewmodelItemY = value));
				list.add(new SliderItem("viewmodelZ", -1, 1, 0.01f, false, () -> config.viewmodelItemZ, value -> config.viewmodelItemZ = value));
				list.add(new SliderItem("viewmodelRotX", -180, 180, 1, false, () -> config.viewmodelItemRotX, value -> config.viewmodelItemRotX = value));
				list.add(new SliderItem("viewmodelRotY", -180, 180, 1, false, () -> config.viewmodelItemRotY, value -> config.viewmodelItemRotY = value));
				list.add(new SliderItem("viewmodelRotZ", -180, 180, 1, false, () -> config.viewmodelItemRotZ, value -> config.viewmodelItemRotZ = value));
				list.add(new SliderItem("viewmodelScale", 0.1f, 2, 0.01f, true, () -> config.viewmodelItemScale, value -> config.viewmodelItemScale = value));
				list.add(new HeaderItem(Component.translatable("fancybars.viewmodel.arm"), null));
				list.add(new SliderItem("viewmodelX", -1, 1, 0.01f, false, () -> config.viewmodelArmX, value -> config.viewmodelArmX = value));
				list.add(new SliderItem("viewmodelY", -1, 1, 0.01f, false, () -> config.viewmodelArmY, value -> config.viewmodelArmY = value));
				list.add(new SliderItem("viewmodelZ", -1, 1, 0.01f, false, () -> config.viewmodelArmZ, value -> config.viewmodelArmZ = value));
				list.add(new SliderItem("viewmodelRotX", -180, 180, 1, false, () -> config.viewmodelArmRotX, value -> config.viewmodelArmRotX = value));
				list.add(new SliderItem("viewmodelRotY", -180, 180, 1, false, () -> config.viewmodelArmRotY, value -> config.viewmodelArmRotY = value));
				list.add(new SliderItem("viewmodelRotZ", -180, 180, 1, false, () -> config.viewmodelArmRotZ, value -> config.viewmodelArmRotZ = value));
				list.add(new SliderItem("viewmodelScale", 0.1f, 2, 0.01f, true, () -> config.viewmodelArmScale, value -> config.viewmodelArmScale = value));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.viewmodel.reset"), () -> {
					config.viewmodelItemX = config.viewmodelItemY = config.viewmodelItemZ = 0;
					config.viewmodelItemRotX = config.viewmodelItemRotY = config.viewmodelItemRotZ = 0;
					config.viewmodelItemScale = 1;
					config.viewmodelArmX = config.viewmodelArmY = config.viewmodelArmZ = 0;
					config.viewmodelArmRotX = config.viewmodelArmRotY = config.viewmodelArmRotZ = 0;
					config.viewmodelArmScale = 1;
					config.viewmodelSwingSpeed = 1;
					config.viewmodelNoReequip = false;
					FancyBarsConfig.save();
					rebuildNextTick = true;
				})));
				list.add(new HeaderItem(Component.translatable("fancybars.category.capes"), null));
				list.add(new ToggleItem("capeEnabled", () -> config.capeEnabled, value -> config.capeEnabled = value));
				list.add(new CapeGridItem());
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.capeEditor.open"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new dev.fancybars.capes.CapeEditorScreen(BarsMenuScreen.this))),
						new ModernButton(10, 20, Component.translatable("fancybars.capes.openFolder"), dev.fancybars.capes.Capes::openCustomFolder),
						new ModernButton(10, 20, Component.translatable("fancybars.capes.reloadCustom"), () -> {
							dev.fancybars.capes.Capes.reloadCustom();
							rebuildNextTick = true;
						})));
				list.add(new HeaderItem(Component.translatable("fancybars.category.wallLicker"), null));
				list.add(new ToggleItem("wallLickerEnabled", () -> config.wallLickerEnabled, value -> config.wallLickerEnabled = value));
				list.add(new ToggleItem("wallLickerSound", () -> config.wallLickerSound, value -> config.wallLickerSound = value));
				list.add(new ToggleItem("wallLickerIgnoreDungeonbreaker", () -> config.wallLickerIgnoreDungeonbreaker, value -> config.wallLickerIgnoreDungeonbreaker = value));
				list.add(new SliderItem("wallLickerVolume", 0.01f, 1, 0.01f, true, () -> config.wallLickerVolume / 100f,
						value -> config.wallLickerVolume = Math.round(value * 100)));
				list.add(new InfoCardItem(Component.translatable("fancybars.wallLicker.statsTitle"), List.of(
						Component.translatable("fancybars.wallLicker.allTime", config.wallLicks),
						Component.translatable("fancybars.wallLicker.thisRun", config.wallLicksRun)), false));
				String sound = dev.fancybars.fun.WallLicker.soundName();
				list.add(new InfoCardItem(Component.translatable("fancybars.wallLicker.soundTitle"), List.of(
						sound != null ? Component.translatable("fancybars.wallLicker.soundFound", sound) : Component.translatable("fancybars.wallLicker.noSound"),
						Component.translatable("fancybars.wallLicker.howTo")), false));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.wallLicker.openFolder"), ModernButton.Style.PRIMARY, dev.fancybars.fun.WallLicker::openFolder),
						new ModernButton(10, 20, Component.translatable("fancybars.wallLicker.test"), dev.fancybars.fun.WallLicker::playSound),
						new ModernButton(10, 20, Component.translatable("fancybars.wallLicker.refresh"), () -> rebuildNextTick = true)));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.WALL_LICKER))),
						new ModernButton(10, 20, Component.translatable("fancybars.wallLicker.resetCount"), () -> minecraft.gui.setScreen(new ConfirmPopup(BarsMenuScreen.this,
								Component.translatable("fancybars.wallLicker.resetTitle"),
								Component.translatable("fancybars.wallLicker.resetMessage", config.wallLicks),
								() -> {
									config.wallLicks = 0;
									config.wallLicksRun = 0;
									FancyBarsConfig.save();
									rebuildNextTick = true;
								})))));
				list.add(new HeaderItem(Component.translatable("fancybars.category.nametag"), null));
				list.add(new ToggleItem("ownNametagInF5", () -> config.ownNametagInF5, value -> config.ownNametagInF5 = value));
				list.add(new ToggleItem("hideOwnFireF5", () -> config.hideOwnFireF5, value -> config.hideOwnFireF5 = value));
			}
			case SCREEN -> {
				// Minecraft's own HUD pieces: hide them, or move titles, the boss bar, the hotbar and item names
				list.add(new HeaderItem(Component.translatable("fancybars.category.islandScoreboard"), null));
				list.add(new ToggleItem("islandScoreboard", () -> config.islandScoreboard, value -> config.islandScoreboard = value));
				list.add(new ToggleItem("islandScoreboardAnimations", () -> config.islandScoreboardAnimations, value -> config.islandScoreboardAnimations = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.SCOREBOARD))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.SCOREBOARD.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.compactTab"), null));
				list.add(new ToggleItem("compactTabEnabled", () -> config.compactTabEnabled, value -> config.compactTabEnabled = value));
				list.add(new ToggleItem("compactTabHideAds", () -> config.compactTabHideAds, value -> config.compactTabHideAds = value));
				list.add(new ToggleItem("compactTabBackground", () -> config.compactTabBackground, value -> config.compactTabBackground = value));
				list.add(new ToggleItem("compactTabHeads", () -> config.compactTabHeads, value -> config.compactTabHeads = value));
				list.add(new ToggleItem("compactTabToggle", () -> config.compactTabToggle, value -> config.compactTabToggle = value));
				list.add(new HeaderItem(Component.translatable("fancybars.vanillaHud.title"), null));
				list.add(new ToggleItem("hideVanillaHearts", () -> config.hideVanillaHearts, value -> config.hideVanillaHearts = value));
				list.add(new ToggleItem("hideAbsorptionHearts", () -> config.hideAbsorptionHearts, value -> config.hideAbsorptionHearts = value));
				list.add(new ToggleItem("hideVanillaHunger", () -> config.hideVanillaHunger, value -> config.hideVanillaHunger = value));
				list.add(new ToggleItem("hideVanillaArmor", () -> config.hideVanillaArmor, value -> config.hideVanillaArmor = value));
				list.add(new ToggleItem("hideInventoryEffects", () -> config.hideInventoryEffects, value -> config.hideInventoryEffects = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.titles"), null));
				list.add(new ToggleItem("titlesShown", () -> config.titlesShown, value -> config.titlesShown = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.TITLE))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.TITLE.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.editor.element.bossBar"), null));
				list.add(new ToggleItem("bossBarShown", () -> config.bossBarShown, value -> config.bossBarShown = value));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.BOSS_BAR))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.BOSS_BAR.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.hotbar"), null));
				list.add(new ButtonRowItem(
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.HOTBAR))),
						new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), () -> MovableElement.HOTBAR.reset())));
				list.add(new HeaderItem(Component.translatable("fancybars.category.heldItem"), null));
				list.add(new ToggleItem("heldItemNameEnabled", () -> config.heldItemNameEnabled, value -> config.heldItemNameEnabled = value));
				list.add(new HeldItemActionsItem());
			}
			case INVENTORY -> {
				// things shown in menus and your inventory (GIFs and screen images follow on the same tab)
				list.add(new HeaderItem(Component.translatable("fancybars.storage.title"), null));
				list.add(new ToggleItem("storageOverlay", () -> config.storageOverlay, value -> config.storageOverlay = value));
				list.add(new ValueCycleItem("storageStyle", new int[]{0, 1}, () -> config.storageStyle,
						value -> config.storageStyle = value, v -> Component.translatable("fancybars.storage.style." + v)));
				list.add(new SliderItem("storageSwitchDelay", 150, 1500, 10, false, () -> (float) config.storageSwitchDelay, value -> config.storageSwitchDelay = Math.round(value)));
				list.add(new SliderItem("storageOverlayColumns", 1, 6, 1, false, () -> (float) config.storageOverlayColumns, value -> config.storageOverlayColumns = Math.round(value)));
				list.add(new HeaderItem(Component.translatable("fancybars.category.backpackPreview"), null));
				list.add(new ToggleItem("backpackPreviewEnabled", () -> config.backpackPreviewEnabled, value -> config.backpackPreviewEnabled = value));
				list.add(new ToggleItem("backpackPreviewNeedsShift", () -> config.backpackPreviewNeedsShift, value -> config.backpackPreviewNeedsShift = value));
				list.add(new HeaderItem(Component.translatable("fancybars.category.equipmentDisplay"), null));
				list.add(new ToggleItem("equipmentDisplayEnabled", () -> config.equipmentDisplayEnabled, value -> config.equipmentDisplayEnabled = value));
			}
			case NAMES -> {
				list.add(new HeaderItem(Component.translatable("fancybars.nick.title"), Component.translatable("fancybars.nick.hint")));
				list.add(new ToggleItem("nicknamesEnabled", () -> config.nicknamesEnabled, value -> {
					config.nicknamesEnabled = value;
					dev.fancybars.players.Nicknames.refreshNameTags();
				}));
				list.add(new ToggleItem("sharedNamesEnabled", () -> config.sharedNamesEnabled, value -> {
					config.sharedNamesEnabled = value;
					dev.fancybars.players.Nicknames.refreshNameTags();
				}));
				list.add(new SliderItem("nameFlowSize", 2, 40, 0.5f, false, () -> config.nameFlowSize, value -> config.nameFlowSize = value));
				for (FancyBarsConfig.Nickname nickname : config.nicknames) list.add(new NicknameRowItem(nickname));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.nick.add"), ModernButton.Style.PRIMARY, () -> {
					config.nicknames.add(new FancyBarsConfig.Nickname());
					FancyBarsConfig.save();
					rebuildNextTick = true;
				})));
			}
			case GENERAL -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.general"), null));
				list.add(new HeaderItem(Component.translatable("fancybars.appearance.title"), Component.translatable("fancybars.appearance.hint")));
				list.add(new ToggleItem("minecraftFont", () -> config.minecraftFont, value -> {
					config.minecraftFont = value;
					rebuildNextTick = true;
				}));
				list.add(new ToggleItem("minecraftFontShadow", () -> config.minecraftFontShadow, value -> config.minecraftFontShadow = value));
				list.add(new ToggleItem("customColors", () -> config.customColors, value -> config.customColors = value));
				list.add(new PresetItem());
				list.add(new SwatchItem("themeAccent", () -> new Color(config.themeAccent, false), color -> {
					config.themeAccent = color.getRGB() & 0xFFFFFF;
					config.customColors = true;
				}));
				list.add(new SwatchItem("themeBackground", () -> new Color(config.themeBackground, false), color -> {
					config.themeBackground = color.getRGB() & 0xFFFFFF;
					config.customColors = true;
				}));
				list.add(new SwatchItem("themeText", () -> new Color(config.themeText, false), color -> {
					config.themeText = color.getRGB() & 0xFFFFFF;
					config.customColors = true;
				}));
				list.add(new SliderItem("panelOpacity", 0.3f, 1, 0.01f, true, () -> config.panelOpacity, value -> config.panelOpacity = value));
				list.add(new SliderItem("hudOpacity", 0, 1.5f, 0.01f, true, () -> config.hudOpacity, value -> config.hudOpacity = value));
				list.add(new HeaderItem(Component.translatable("fancybars.appearance.borders"), null));
				list.add(new SliderItem("borderThickness", 0, 6, 0.06f, false, () -> config.borderThickness, value -> config.borderThickness = value));
				list.add(new ToggleItem("customBorder", () -> config.customBorder, value -> config.customBorder = value));
				list.add(new SwatchItem("borderColor", () -> new Color(config.borderColor, false), color -> {
					config.borderColor = color.getRGB() & 0xFFFFFF;
					config.customBorder = true;
				}));
				list.add(new SliderItem("borderOpacity", 0, 1, 0.01f, true, () -> config.borderOpacity, value -> config.borderOpacity = value));
				list.add(new ToggleItem("hudBorders", () -> config.hudBorders, value -> config.hudBorders = value));
				list.add(new ToggleItem("textHudBackgrounds", () -> config.textHudBackgrounds, value -> config.textHudBackgrounds = value));
				list.add(new ToggleItem("chromaBorder", () -> config.chromaBorder, value -> config.chromaBorder = value));
				list.add(new HeaderItem(Component.translatable("fancybars.appearance.effects"), null));
				list.add(new ToggleItem("chromaAccent", () -> config.chromaAccent, value -> config.chromaAccent = value));
				list.add(new SliderItem("chromaSpeed", 0.1f, 5, 0.05f, false, () -> config.chromaSpeed, value -> config.chromaSpeed = value));
				list.add(new ToggleItem("chromaShader", () -> config.chromaShader, value -> config.chromaShader = value));
				list.add(new SliderItem("chromaShaderSize", 1, 100, 1, false, () -> config.chromaShaderSize, value -> config.chromaShaderSize = value));
				list.add(new SliderItem("chromaShaderSpeed", 0.5f, 60, 0.5f, false, () -> config.chromaShaderSpeed, value -> config.chromaShaderSpeed = value));
				list.add(new SliderItem("chromaShaderSaturation", 0, 1, 0.01f, true, () -> config.chromaShaderSaturation, value -> config.chromaShaderSaturation = value));
				list.add(new ValueCycleItem("chromaShaderDirection", new int[]{0, 1, 2, 3}, () -> config.chromaShaderDirection,
						value -> config.chromaShaderDirection = value, v -> Component.translatable("fancybars.chroma.direction." + v)));
				list.add(new ChromaPreviewItem());
				list.add(new ToggleItem("chromaMaxEnchants", () -> config.chromaMaxEnchants, value -> config.chromaMaxEnchants = value));
				list.add(new ValueCycleItem("enchantMaxStyle", new int[]{0, 1, 2, 3}, () -> config.enchantMaxStyle,
						value -> config.enchantMaxStyle = value, v -> Component.translatable("fancybars.enchant.style." + v)));
				list.add(new SwatchItem("enchantMaxColor", () -> new Color(config.enchantMaxColor, false), color -> config.enchantMaxColor = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantMaxCustom1", () -> new Color(config.enchantMaxCustom1, false), color -> config.enchantMaxCustom1 = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantMaxCustom2", () -> new Color(config.enchantMaxCustom2, false), color -> config.enchantMaxCustom2 = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantMaxCustom3", () -> new Color(config.enchantMaxCustom3, false), color -> config.enchantMaxCustom3 = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("enchantBelowMax", () -> config.enchantBelowMax, value -> config.enchantBelowMax = value));
				list.add(new SwatchItem("enchantBelowMaxColor", () -> new Color(config.enchantBelowMaxColor, false), color -> config.enchantBelowMaxColor = color.getRGB() & 0xFFFFFF));
				list.add(new ValueCycleItem("enchantUltStyle", new int[]{0, 1, 2, 3}, () -> config.enchantUltStyle,
						value -> config.enchantUltStyle = value, v -> Component.translatable("fancybars.enchant.style." + v)));
				list.add(new SwatchItem("enchantUltColor", () -> new Color(config.enchantUltColor, false), color -> config.enchantUltColor = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantUltCustom1", () -> new Color(config.enchantUltCustom1, false), color -> config.enchantUltCustom1 = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantUltCustom2", () -> new Color(config.enchantUltCustom2, false), color -> config.enchantUltCustom2 = color.getRGB() & 0xFFFFFF));
				list.add(new SwatchItem("enchantUltCustom3", () -> new Color(config.enchantUltCustom3, false), color -> config.enchantUltCustom3 = color.getRGB() & 0xFFFFFF));
				list.add(new ToggleItem("menuAnimations", () -> config.menuAnimations, value -> config.menuAnimations = value));
				list.add(new SliderItem("animationSpeed", 0.25f, 3, 0.01f, true, () -> config.animationSpeed, value -> config.animationSpeed = value));
				list.add(new SliderItem("glowStrength", 0, 2, 0.01f, true, () -> config.glowStrength, value -> config.glowStrength = value));
				list.add(new SliderItem("shadowStrength", 0, 1, 0.01f, true, () -> config.shadowStrength, value -> config.shadowStrength = value));
				list.add(new SliderItem("tooltipDelay", 0, 1.5f, 0.015f, false, () -> config.tooltipDelay, value -> config.tooltipDelay = value));
				list.add(new SliderItem("cornerRoundness", 0, 2, 0.01f, true, () -> config.cornerRoundness, value -> config.cornerRoundness = value));
				list.add(new SliderItem("backdropDarkness", 0, 1, 0.01f, true, () -> config.backdropDarkness, value -> config.backdropDarkness = value));
				list.add(new ButtonRowItem(new ModernButton(10, 20, Component.translatable("fancybars.appearance.reset"), () -> {
					config.customColors = false;
					config.themeAccent = 0x4D63F0;
					config.themeBackground = 0x0A0D20;
					config.themeText = 0xEEF0FF;
					config.panelOpacity = 1;
					config.hudOpacity = 1;
					config.cornerRoundness = 1;
					config.backdropDarkness = 0.4f;
					config.borderThickness = 1;
					config.customBorder = false;
					config.borderColor = 0x4D63F0;
					config.borderOpacity = 0.6f;
					config.hudBorders = true;
					config.textHudBackgrounds = false;
					config.chromaAccent = false;
					config.chromaBorder = false;
					config.chromaSpeed = 1;
					config.chromaShader = true;
					config.chromaShaderSize = 30;
					config.chromaShaderSpeed = 6;
					config.chromaShaderSaturation = 0.75f;
					config.chromaShaderDirection = 0;
					config.menuAnimations = true;
					config.animationSpeed = 1;
					config.glowStrength = 1;
					config.shadowStrength = 1;
					config.tooltipDelay = 0.35f;
					FancyBarsConfig.save();
					rebuildNextTick = true;
				})));
			}
			case VANILLA_MANA -> {
				list.add(new HeaderItem(Component.translatable("fancybars.category.vanillaMana"), null));
				list.add(new ToggleItem("enableVanillaStyleManaBar", () -> config.enableVanillaStyleManaBar, value -> config.enableVanillaStyleManaBar = value));
				list.add(new ToggleItem("enableVanillaStyleManaBarBlinking", () -> config.enableVanillaStyleManaBarBlinking, value -> config.enableVanillaStyleManaBarBlinking = value));
				list.add(new ToggleItem("useHungerBarSprites", () -> config.useHungerBarSprites, value -> config.useHungerBarSprites = value));
			}
		}
		return list;
	}

	// ================================================================ Rendering

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		Theme.backdrop(graphics, width, height);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		// Smooth scrolling
		float dt = Math.min(0.1f, (Util.getMillis() - lastFrame) / 1000f);
		lastFrame = Util.getMillis();
		scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
		if (Math.abs(scrollTarget - scroll) > 0.1f) {
			scroll += (scrollTarget - scroll) * Math.min(1, dt * 14);
			layoutContent();
		} else if (scroll != scrollTarget) {
			scroll = scrollTarget;
			layoutContent();
		}

		float offset = Theme.openOffset(openedAt);
		Theme.pushOffset(graphics, offset);
		int my = mouseY - Math.round(offset);

		// One window: header, tabs, content, footer, separated by hairlines
		Theme.panel(graphics, x0, y0, totalWidth, totalHeight);
		Theme.hline(graphics, x0 + 1, x0 + totalWidth - 1, y0 + HEADER_HEIGHT, Theme.DIVIDER);
		Theme.hline(graphics, x0 + 1, x0 + totalWidth - 1, tabsBottom, Theme.DIVIDER);
		Theme.hline(graphics, x0 + 1, x0 + totalWidth - 1, y0 + totalHeight - FOOTER_HEIGHT, Theme.DIVIDER);
		// feature list | settings
		if (split) Theme.vline(graphics, x0 + 10 + listW + 5, tabsBottom + 1, y0 + totalHeight - FOOTER_HEIGHT, Theme.DIVIDER);

		// Brand mark + wordmark, divider, current page
		int iconSize = 14;
		float hx = x0 + 9;
		dev.fancybars.hud.Watermark.drawIcon(graphics, Theme.brandIcon(), hx, y0 + (HEADER_HEIGHT - iconSize) / 2f, iconSize, 255);
		hx += iconSize + 6;
		Component brand = Theme.bold(Theme.brand());
		Theme.drawAtCapTop(graphics, font, brand, hx, y0 + (HEADER_HEIGHT - Theme.UI_CAP) / 2f, Theme.UI_CAP, 0xFFFFFFFF);
		hx += font.width(brand) + 9;
		Theme.vline(graphics, hx, y0 + 9, y0 + HEADER_HEIGHT - 9, Theme.PANEL_BORDER);
		hx += 9;
		Component page = search.isBlank() ? tab.label() : Component.translatable("fancybars.menu.searchResults");
		if (split && !sections.isEmpty() && sectionsTab == tab && !rebuildNextTick) {
			Section shown = sections.getFirst();
			for (Section s : sections) if (s.id.equals(selectedFeature.get(tab))) shown = s;
			if (sections.size() > 1) page = page.copy().append(Component.literal("  ›  ").withColor(Theme.night(Theme.TEXT_DISABLED) & 0xFFFFFF)).append(shown.title.copy().withColor(Theme.night(Theme.TEXT_MUTED) & 0xFFFFFF));
		}
		Theme.textInBox(graphics, font, page, hx, y0, HEADER_HEIGHT, Theme.TEXT);

		// Footer
		if (editGuiButton != null) editGuiButton.visible = !onHome();
		Component footer = Theme.mono(Component.literal("v" + FancyBarsMod.VERSION + "  ·  /sgu  ·  R reset  ·  shift-scroll 10%"));
		Theme.drawAtCapTop(graphics, font, footer, x0 + 10, y0 + totalHeight - FOOTER_HEIGHT + (FOOTER_HEIGHT - Theme.MONO_CAP) / 2f, Theme.MONO_CAP, Theme.TEXT_DISABLED);

		// Fixed widgets (search, nav, sidebar)
		pendingTip = null;
		super.extractRenderState(graphics, mouseX, my, a);
		for (GuiEventListener child : children()) {
			if (child instanceof AbstractWidget widget && !contentWidgets.contains(widget) && widget.visible && widget.isMouseOver(mouseX, my) && widgetTips.containsKey(widget)) {
				tip(widget, widgetTips.get(widget));
			}
		}

		// Scrolling content
		graphics.enableScissor(contentX - 2, contentY - 2, contentX + contentW + 2, contentY + contentH + 2);
		boolean mouseInContent = mouseX >= contentX && mouseX < contentX + contentW && my >= contentY && my < contentY + contentH;
		int contentMouseY = mouseInContent ? my : -1000;
		for (Item item : items) {
			if (item.y + item.height < contentY || item.y > contentY + contentH) continue;
			item.render(graphics, contentX, item.y, contentW - 6, mouseX, contentMouseY);
			if (item == highlight) {
				// flash the setting you jumped to from search
				float left = (highlightUntil - Util.getMillis()) / 1600f;
				if (left > 0) {
					float pulse = Math.min(1, left * 2.5f);
					Theme.roundedRect(graphics, contentX, item.y, contentW - 6, item.height, 3, Theme.withAlpha(Theme.ACCENT, 0.16f * pulse));
					Theme.roundedOutline(graphics, contentX, item.y, contentW - 6, item.height, 3, Theme.withAlpha(Theme.ACCENT, pulse));
				} else highlight = null;
			}
			if (!search.isBlank() && searchOrigin.containsKey(item) && item.isHovered(contentX, contentW - 6, mouseX, contentMouseY)) {
				// a search result can be clicked to go to it (hint shown in the footer)
				hoverJump = Tab.of(searchOrigin.get(item));
				graphics.requestCursor(CursorTypes.POINTING_HAND);
			}
		}
		for (AbstractWidget widget : contentWidgets) {
			if (widget.visible) widget.extractRenderState(graphics, mouseX, contentMouseY, a);
		}
		graphics.disableScissor();
		if (hoverJump != null) {
			Component hint = Component.translatable("fancybars.menu.goTo", hoverJump.label());
			Theme.textInBox(graphics, font, hint, x0 + totalWidth - (onHome() ? 10 : 16 + editGuiW) - Theme.width(font, hint), y0 + totalHeight - FOOTER_HEIGHT, FOOTER_HEIGHT, Theme.ACCENT_LIGHT);
			hoverJump = null;
		}
		if (mouseInContent) {
			for (AbstractWidget widget : contentWidgets) {
				if (widget.visible && widget.isMouseOver(mouseX, my) && widgetTips.containsKey(widget)) tip(widget, widgetTips.get(widget));
			}
		}
		if (mouseInContent && pendingTip == null) {
			for (Item item : items) {
				if (item.tooltip != null && item.isHovered(contentX, contentW - 6, mouseX, my)) tip(item, item.tooltip);
			}
		}

		// Scrollbar
		if (maxScroll() > 0) {
			int trackX = contentX + contentW - 3;
			float visibleFrac = contentH / (float) contentHeight;
			int thumbH = Math.max(16, Math.round(contentH * visibleFrac));
			int thumbY = contentY + Math.round((contentH - thumbH) * (scroll / maxScroll()));
			Theme.roundedRect(graphics, trackX, contentY, 3, contentH, 1, 0x30FFFFFF);
			Theme.roundedRect(graphics, trackX, thumbY, 3, thumbH, 1, 0xB0FFC4E1);
		}

		Theme.popOffset(graphics);
		dev.fancybars.util.gui.Dropdown.renderOverlay(graphics, mouseX, my);

		// Tooltip (after a short delay, drawn on top of everything)
		if (pendingTip == null) {
			tipOwner = null;
		} else if (Util.getMillis() - tipSince > Math.round(config.tooltipDelay * 1000)) {
			drawTooltip(graphics, pendingTip, mouseX, mouseY);
		}
	}

	private void drawTooltip(GuiGraphicsExtractor graphics, Component text, int mouseX, int mouseY) {
		graphics.nextStratum();
		List<net.minecraft.util.FormattedCharSequence> lines = font.split(Theme.styled(text), 190);
		int w = 0;
		for (net.minecraft.util.FormattedCharSequence line : lines) w = Math.max(w, font.width(line));
		w += 16;
		int lineH = 11;
		int h = lines.size() * lineH + 9;
		int x = mouseX + 10;
		int y = mouseY + 12;
		if (x + w > width - 4) x = mouseX - w - 6;
		if (y + h > height - 4) y = mouseY - h - 6;
		x = Math.max(4, x);
		y = Math.max(4, y);
		float fade = Math.min(1, (Util.getMillis() - tipSince - Math.round(config.tooltipDelay * 1000)) / 120f);
		Theme.shadow(graphics, x, y, w, h, 6, 0, 2);
		Theme.card(graphics, x, y, w, h, 6, Theme.withAlpha(0xF536232B, fade), Theme.withAlpha(Theme.SELECTED_BORDER, fade));
		int ly = y + 5;
		for (net.minecraft.util.FormattedCharSequence line : lines) {
			Theme.drawSeqInBox(graphics, font, line, x + 8, ly, lineH, Theme.withAlpha(Theme.TEXT_SOFT, fade));
			ly += lineH;
		}
	}

	// ================================================================ Input

	private boolean inContent(double mouseX, double mouseY) {
		return mouseX >= contentX && mouseX < contentX + contentW && mouseY >= contentY && mouseY < contentY + contentH;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (dev.fancybars.util.gui.Dropdown.clickOverlay(click.x(), click.y())) return true;
		if (inContent(click.x(), click.y())) {
			// right-clicking a search result takes you to where that setting lives
			if (!search.isBlank() && click.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
				for (Item item : items) {
					Category origin = searchOrigin.get(item);
					if (origin != null && itemHit(item, click.x(), click.y())) {
						jumpTo(item, origin);
						return true;
					}
				}
			}
			if (super.mouseClicked(click, doubled)) return true;
			for (Item item : items) {
				if (item.mouseClicked(click.x(), click.y())) return true;
			}
			return false;
		}
		// Don't let scrolled-away content widgets catch clicks outside the content area
		List<AbstractWidget> hidden = new ArrayList<>();
		for (AbstractWidget widget : contentWidgets) {
			if (widget.visible) {
				widget.visible = false;
				hidden.add(widget);
			}
		}
		boolean result = super.mouseClicked(click, doubled);
		for (AbstractWidget widget : hidden) widget.visible = true;
		return result;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		if (dev.fancybars.util.gui.Dropdown.scrollOverlay(mouseX, mouseY, vertical)) return true;
		if (inContent(mouseX, mouseY) && maxScroll() > 0) {
			scrollTarget = Math.clamp(scrollTarget - (float) vertical * 24, 0, maxScroll());
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
	}

	@Override
	public void tick() {
		super.tick();
		if (rebuildNextTick) {
			rebuildNextTick = false;
			rebuildWidgets();
		}
	}

	@Override
	public void removed() {
		super.removed();
		bars.updatePositions(false);
		bars.saveBarConfig();
		FancyBarsConfig.save();
	}

	@Override
	public void onClose() {
		rememberedScroll = scrollTarget;
		dev.fancybars.util.gui.Dropdown.close();
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ================================================================ Categories / sidebar

	public enum Category {
		HOME("fancybars.category.home"),
		BARS("fancybars.category.bars"),
		STYLE("fancybars.category.style"),
		ITEMS("fancybars.category.items"),
		GIFS("fancybars.category.gifs"),
		DUNGEONS("fancybars.category.dungeons"),
		ACTION_BAR("fancybars.category.actionBar"),
		HUD("fancybars.category.hud"),
		MINING("fancybars.category.mining"),
		COMBAT("fancybars.category.combat"),
		CHAT("fancybars.category.chat"),
		SPOTIFY("fancybars.category.spotify"),
		COMMANDS("fancybars.category.commands"),
		PLAYER("fancybars.category.player"),
		GENERAL("fancybars.category.general"),
		VANILLA_MANA("fancybars.category.vanillaMana"),
		SCREEN("fancybars.category.screen"),
		INVENTORY("fancybars.category.inventory"),
		NAMES("fancybars.nick.title");

		private final String key;

		Category(String key) {
			this.key = key;
		}

		public Component label() {
			return Component.translatable(key);
		}
	}

	/** The broad sections shown as tabs; each one holds one or more pages of settings. */
	public enum Tab {
		HOME("fancybars.category.home", Category.HOME),
		/** Your status bars: which bars, how they look, the vanilla-style mana bar and the action bar they replace. */
		BARS("fancybars.category.bars", Category.BARS, Category.STYLE, Category.VANILLA_MANA, Category.ACTION_BAR),
		/** Extra HUD elements the mod adds (FPS, armor, pet, keystrokes, crosshair, inventory HUD). */
		HUD("fancybars.category.hud", Category.HUD),
		/** Minecraft's own HUD: hide hearts/hunger/armor, move titles, boss bar, hotbar, held item name. */
		SCREEN("fancybars.tab.screen", Category.SCREEN),
		ITEMS("fancybars.category.items", Category.ITEMS),
		/** Menus and your inventory: storage overlay, backpack preview, GIFs and screen images. */
		INVENTORY("fancybars.tab.inventory", Category.INVENTORY, Category.GIFS),
		/** Chat tabs and filters, nicknames and custom names, command shortcuts. */
		CHAT("fancybars.category.chat", Category.CHAT, Category.NAMES, Category.COMMANDS),
		PLAYER("fancybars.category.player", Category.PLAYER),
		/** SkyBlock-only features: dungeons, mining and combat. */
		SKYBLOCK("fancybars.tab.skyblock", Category.DUNGEONS, Category.MINING, Category.COMBAT),
		SPOTIFY("fancybars.category.spotify", Category.SPOTIFY),
		SETTINGS("fancybars.tab.settings", Category.GENERAL);

		private final String key;
		final Category[] categories;

		Tab(String key, Category... categories) {
			this.key = key;
			this.categories = categories;
		}

		public Component label() {
			return Component.translatable(key);
		}

		static Tab of(Category c) {
			for (Tab t : values()) for (Category x : t.categories) if (x == c) return t;
			return HOME;
		}
	}

	private class SidebarItem extends AbstractWidget {
		private final Tab target;
		private float hover = 0;
		private long last = Util.getMillis();

		SidebarItem(Tab target, int w, int h) {
			super(0, 0, w, h, target.label());
			this.target = target;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			boolean selected = search.isBlank() && tab == target;
			hover = Theme.approach(hover, isHovered() ? 1 : 0, 8, last);
			last = Util.getMillis();
			// Linear tabs: no background, accent underline on the open one
			if (selected) Theme.fillF(graphics, getX() + 3, getY() + getHeight() - 1.25f, getWidth() - 6, 1.25f, Theme.ACCENT);
			int textColor = selected ? Theme.TEXT : Theme.lerpColor(Theme.TEXT_MUTED, Theme.TEXT_SOFT, hover);
			Theme.centeredInBox(graphics, font, getMessage(), getX() + getWidth() / 2f, getY(), getHeight() - 1, textColor);
			if (isHovered()) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		public void onClick(MouseButtonEvent click, boolean doubled) {
			switchCategory(target);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}

	// ================================================================ Items

	private abstract static class Item {
		int y;
		int height;
		boolean searchable = false;
		String searchText = "";
		@Nullable Component tooltip;
		final List<AbstractWidget> widgets = new ArrayList<>();

		abstract void layout(int x, int y, int w);

		abstract void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY);

		boolean mouseClicked(double mouseX, double mouseY) {
			return false;
		}

		boolean isHovered(int x, int w, int mouseX, int mouseY) {
			return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + height;
		}
	}

	/** A Linear settings row: no box, a hairline underneath, a faint highlight on hover. */
	private void row(GuiGraphicsExtractor graphics, int x, int y, int w, int height, boolean hovered) {
		if (hovered) Theme.roundedRect(graphics, x, y, w, height, 3, Theme.withAlpha(Theme.SURFACE_HOVER, 0.6f));
		Theme.hline(graphics, x, x + w, y + height - 0.6f, 0xFF1A1C20);
	}

	private boolean itemHit(Item item, double mouseX, double mouseY) {
		return mouseX >= contentX && mouseX < contentX + contentW - 6 && mouseY >= item.y && mouseY < item.y + item.height;
	}

	/** Big title with an optional description line. */
	private class HeaderItem extends Item {
		private final Component title;
		private final @Nullable Component description;

		HeaderItem(Component title, @Nullable Component description) {
			this.title = title;
			this.description = description;
			this.height = description != null ? 36 : 24;
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			// Linear section label: small semibold grey, description underneath
			Theme.boldInBox(graphics, font, title, x + 2, y + 10, 12, Theme.TEXT_MUTED);
			if (description != null) Theme.textInBox(graphics, font, clip(description, w - 4), x + 2, y + 23, 10, Theme.TEXT_DISABLED);
		}
	}

	/** Row of three big buttons at the top of the home page. */
	private class ActionRowItem extends Item {
		private final ModernButton edit;

		ActionRowItem() {
			height = 26;
			edit = new ModernButton(10, 26, Component.translatable("fancybars.menu.editGui"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(new BarEditorScreen(BarsMenuScreen.this)));
			tipFor(edit, Component.translatable("fancybars.menu.editGui.@Tooltip"));
			widgets.add(edit);
		}

		@Override
		void layout(int x, int y, int w) {
			edit.setWidth(w);
			edit.setPosition(x, y);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {}
	}

	/** Bars tab, at the bottom: put every bar back where it started. */
	private Item resetLayoutRow() {
		ModernButton reset = new ModernButton(10, 20, Component.translatable("fancybars.menu.resetLayout"), () -> minecraft.gui.setScreen(new ConfirmPopup(BarsMenuScreen.this,
				Component.translatable("fancybars.bars.config.resetTitle"),
				Component.translatable("fancybars.bars.config.reset"),
				() -> {
					bars.resetBarPositions();
					bars.statusBars.values().forEach(bar -> {
						bar.enabled = true;
						bar.scale = 1;
					});
					bars.updatePositions(false);
					bars.saveBarConfig();
				})));
		Item row = new ButtonRowItem(reset);
		row.searchable = true;
		row.searchText = Component.translatable("fancybars.menu.resetLayout").getString() + " bars positions";
		return row;
	}


	/** Card with a big title and bullet lines (like an info / changelog box). */
	private class InfoCardItem extends Item {
		private final Component title;
		private final List<Component> lines;
		private final boolean accentTitle;

		InfoCardItem(Component title, List<Component> lines, boolean accentTitle) {
			this.title = title;
			this.lines = lines;
			this.accentTitle = accentTitle;
			this.height = 32 + lines.size() * 12 + 8;
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			int tx = x + 12;
			Component heading = accentTitle
					? Component.empty().append(Theme.brand()).append(" ").append(title.copy().withColor(Theme.night(Theme.TEXT) & 0xFFFFFF))
					: title.copy().withColor(Theme.night(Theme.TEXT) & 0xFFFFFF);
			Theme.titleInBox(graphics, font, heading, tx, y + 6, 20, 0xFFFFFFFF);
			int ly = y + 32;
			for (Component line : lines) {
				Theme.textInBox(graphics, font, clip(Component.literal("•  ").append(line), w - 28), x + 14, ly, 10, Theme.TEXT_SOFT);
				ly += 12;
			}
		}
	}

	/** Setting card: name + description on the left, switch on the right. Clicking the card flips it. */
	private class ToggleItem extends Item {
		private final String key;
		private final ModernToggle toggle;

		ToggleItem(String key, Supplier<Boolean> getter, Consumer<Boolean> setter) {
			this.key = key;
			this.height = 26;
			this.tooltip = Component.translatable("fancybars.config." + key + ".@Tooltip");
			this.searchable = true;
			this.searchText = Component.translatable("fancybars.config." + key).getString() + " " + Component.translatable("fancybars.config." + key + ".@Tooltip").getString();
			this.toggle = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, getter.get(), value -> {
				setter.accept(value);
				FancyBarsConfig.save();
			});
			widgets.add(toggle);
		}

		@Override
		void layout(int x, int y, int w) {
			toggle.setPosition(x + w - ModernToggle.SWITCH_WIDTH - 10, y + (height - ModernToggle.SWITCH_HEIGHT) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config." + key), w - 60), x + 10, y, height, Theme.TEXT);
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (height > 0 && itemHit(this, mouseX, mouseY)) {
				toggle.toggle();
				return true;
			}
			return false;
		}
	}

	/** Intelligence display selector. */
	private class CycleItem extends Item {
		private final dev.fancybars.util.gui.Dropdown dropdown;

		CycleItem() {
			this.height = 26;
			this.searchable = true;
			this.searchText = Component.translatable("fancybars.config.intelligenceDisplay").getString() + " mana overflow";
			this.tooltip = Component.translatable("fancybars.config.intelligenceDisplay.@Tooltip");
			var values = config.intelligenceDisplay.getDeclaringClass().getEnumConstants();
			List<Component> options = new ArrayList<>();
			for (var v : values) options.add(Component.translatable(v.translationKey()));
			dropdown = new dev.fancybars.util.gui.Dropdown(dev.fancybars.util.gui.Dropdown.fitWidth(options, 116), 18, null, options,
					() -> config.intelligenceDisplay.ordinal(), i -> {
						config.intelligenceDisplay = values[i];
						FancyBarsConfig.save();
					});
			widgets.add(dropdown);
		}

		@Override
		void layout(int x, int y, int w) {
			dropdown.setPosition(x + w - dropdown.getWidth() - 8, y + (height - dropdown.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config.intelligenceDisplay"), w - dropdown.getWidth() - 30), x + 10, y, height, Theme.TEXT);
		}
	}

	/** One bar: preview, name, where it is, shown + icon switches and colour swatches. */
	private class BarItem extends Item {
		private final StatusBar bar;
		private final ModernToggle shown;
		private final ModernToggle icon;
		private final List<ColorSwatch> swatches = new ArrayList<>();

		BarItem(StatusBar bar) {
			this.bar = bar;
			this.height = 38;
			this.searchable = true;
			this.searchText = bar.getName().getString() + " bar color colour icon";
			shown = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, bar.enabled, value -> {
				bars.setBarEnabled(bar, value);
				bars.saveBarConfig();
				rebuildNextTick = true;
			});
			tipFor(shown, Component.translatable("fancybars.menu.shown.@Tooltip"));
			icon = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, bar.getIconPosition() != StatusBar.IconPosition.OFF, value -> {
				bar.setIconPosition(value ? StatusBar.IconPosition.LEFT : StatusBar.IconPosition.OFF);
				bars.saveBarConfig();
			});
			tipFor(icon, Component.translatable("fancybars.menu.icon.@Tooltip"));
			icon.active = bar.enabled;
			widgets.add(shown);
			widgets.add(icon);

			swatches.add(new ColorSwatch(Component.translatable("fancybars.menu.barColor"), () -> bar.getColors()[0], color -> bar.getColors()[0] = color));
			if (bar.hasOverflow()) {
				String key = bar.getType() == StatusBarType.HEALTH ? "fancybars.menu.absorptionColor" : bar.getType() == StatusBarType.INTELLIGENCE ? "fancybars.menu.overflowManaColor" : "fancybars.bars.config.overflowColor";
				swatches.add(new ColorSwatch(Component.translatable(key), () -> bar.getColors()[1], color -> bar.getColors()[1] = color));
			}
			swatches.add(new ColorSwatch(Component.translatable("fancybars.bars.config.textColor"), () -> bar.getTextColor() != null ? bar.getTextColor() : bar.getColors()[0], bar::setTextColor));
			widgets.addAll(swatches);
		}

		@Override
		void layout(int x, int y, int w) {
			// Fixed three-slot colour area so the switches line up between bars
			int colorsLeft = x + w - 10 - 3 * SWATCH - 2 * 5;
			for (int i = 0; i < swatches.size(); i++) {
				swatches.get(i).setPosition(colorsLeft + i * (SWATCH + 5), y + 20);
			}
			icon.setPosition(colorsLeft - 14 - ModernToggle.SWITCH_WIDTH, y + 20);
			shown.setPosition(icon.getX() - 14 - ModernToggle.SWITCH_WIDTH, y + 20);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);

			// Name + location, preview underneath
			Theme.boldInBox(graphics, font, bar.getName(), x + 10, y + 5, 11, bar.enabled ? Theme.TEXT : Theme.TEXT_DISABLED);
			Component where = !bar.enabled ? Component.translatable("fancybars.menu.where.hidden")
					: bar.anchor != null ? Component.translatable("fancybars.menu.where.hotbar")
					: Component.translatable("fancybars.menu.where.free", Math.round(bar.scale * 100));
			Theme.textInBox(graphics, font, where, x + 14 + Theme.boldWidth(font, bar.getName()), y + 5, 11, Theme.TEXT_MUTED);
			bar.extractPreview(graphics, x + 10, y + 21, Math.min(110, shown.getX() - x - 24));

			// Column captions above the controls
			int captionY = y + 5;
			Theme.centeredInBox(graphics, font, Component.translatable("fancybars.menu.header.shown"), shown.getX() + ModernToggle.SWITCH_WIDTH / 2f, captionY, 11, Theme.TEXT_MUTED);
			Theme.centeredInBox(graphics, font, Component.translatable("fancybars.menu.header.icon"), icon.getX() + ModernToggle.SWITCH_WIDTH / 2f, captionY, 11, Theme.TEXT_MUTED);
			int colorsLeft = swatches.getFirst().getX();
			int colorsRight = colorsLeft + 3 * SWATCH + 2 * 5;
			Theme.centeredInBox(graphics, font, Component.translatable("fancybars.menu.header.colors"), (colorsLeft + colorsRight) / 2f, captionY, 11, Theme.TEXT_MUTED);
		}
	}

	/** Selectable bar style card with a live preview. */
	private class StyleItem extends Item {
		private final FancyBarsConfig.BarStyle style;

		StyleItem(FancyBarsConfig.BarStyle style) {
			this.style = style;
			this.height = 30;
			this.searchable = true;
			this.searchText = Component.translatable(style.translationKey()).getString() + " style texture bars";
			this.tooltip = Component.translatable(style.translationKey() + ".description");
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean selected = config.barStyle == style;
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			Theme.card(graphics, x, y, w, height, Theme.RADIUS,
					selected ? Theme.SELECTED : hovered ? Theme.CARD_HOVER : Theme.CARD,
					selected ? Theme.ACCENT : hovered ? Theme.SELECTED_BORDER : Theme.CARD_BORDER);

			// Radio button
			int rx = x + 10;
			int ry = y + (height - 12) / 2;
			Theme.circle(graphics, rx, ry, 12, selected ? Theme.ACCENT : 0xFF6B4E5A);
			Theme.circle(graphics, rx + 2, ry + 2, 8, selected ? Theme.SELECTED : 0xFF332229);
			if (selected) Theme.circle(graphics, rx + 3, ry + 3, 6, Theme.ACCENT);

			Theme.boldInBox(graphics, font, Component.translatable(style.translationKey()), x + 30, y, height, Theme.TEXT);

			// Live preview of health + mana drawn in this style
			int previewWidth = Math.min(120, w / 2 - 20);
			FancyBarsConfig.BarStyle previous = config.barStyle;
			config.barStyle = style;
			StatusBar health = bars.statusBars.get(StatusBarType.HEALTH);
			StatusBar mana = bars.statusBars.get(StatusBarType.INTELLIGENCE);
			int px = x + w - previewWidth - 10;
			if (health != null) health.extractPreview(graphics, px, y + 4, previewWidth);
			if (mana != null) mana.extractPreview(graphics, px, y + 16, previewWidth);
			config.barStyle = previous;
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (itemHit(this, mouseX, mouseY)) {
				config.barStyle = style;
				FancyBarsConfig.save();
				return true;
			}
			return false;
		}
	}

	/** Star colour + corner picker with live slot previews. */
	private class StarItem extends Item {
		private static final int SLOT = 22;
		private final ColorSwatch swatch;
		private final net.minecraft.world.item.ItemStack sample = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
		private int slotsX;

		StarItem() {
			this.height = 30;
			this.searchable = true;
			this.searchText = Component.translatable("fancybars.protection.star").getString() + " star colour color corner protection";
			this.tooltip = Component.translatable("fancybars.protection.star.description");
			swatch = new ColorSwatch(Component.translatable("fancybars.protection.starColor"),
					() -> new Color(config.protectionStarColor, false),
					color -> {
						config.protectionStarColor = color.getRGB() | 0xFF000000;
						FancyBarsConfig.save();
					});
			widgets.add(swatch);
		}

		@Override
		void layout(int x, int y, int w) {
			slotsX = x + w - 8 - 4 * SLOT - 3 * 4;
			swatch.setPosition(slotsX - SWATCH - 12, y + (height - SWATCH) / 2);
		}

		private FancyBarsConfig.@Nullable StarCorner cornerAt(double mouseX, double mouseY) {
			for (FancyBarsConfig.StarCorner corner : FancyBarsConfig.StarCorner.values()) {
				int sx = slotsX + corner.ordinal() * (SLOT + 4);
				int sy = y + (height - SLOT) / 2;
				if (mouseX >= sx && mouseX < sx + SLOT && mouseY >= sy && mouseY < sy + SLOT) return corner;
			}
			return null;
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.boldInBox(graphics, font, Component.translatable("fancybars.protection.star"), x + 10, y, height, Theme.TEXT);

			FancyBarsConfig.StarCorner hoveredCorner = cornerAt(mouseX, mouseY);
			for (FancyBarsConfig.StarCorner corner : FancyBarsConfig.StarCorner.values()) {
				int sx = slotsX + corner.ordinal() * (SLOT + 4);
				int sy = y + (height - SLOT) / 2;
				boolean selected = config.protectionStarCorner == corner;
				boolean hovered = hoveredCorner == corner;
				Theme.card(graphics, sx, sy, SLOT, SLOT, 4, selected ? Theme.SELECTED : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
						selected ? Theme.ACCENT : hovered ? Theme.SELECTED_BORDER : Theme.CARD_BORDER);
				graphics.item(sample, sx + 3, sy + 3);
				graphics.nextStratum();
				ItemProtection.drawStar(graphics, sx + 3, sy + 3, corner, config.protectionStarColor);
				if (hovered) {
					tip(corner, Component.translatable(corner.translationKey()));
					graphics.requestCursor(CursorTypes.POINTING_HAND);
				}
			}
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			FancyBarsConfig.StarCorner corner = cornerAt(mouseX, mouseY);
			if (corner != null) {
				config.protectionStarCorner = corner;
				FancyBarsConfig.save();
				return true;
			}
			return false;
		}
	}

	/** Protected item count + clear all. The items themselves are listed below as {@link ProtectedRowItem}s. */
	private class ProtectedItemsItem extends Item {
		private final ModernButton clear;

		ProtectedItemsItem() {
			this.height = 26;
			this.searchable = true;
			this.searchText = "protected items protect keybind clear";
			Component key = ItemProtection.protectKey != null ? ItemProtection.protectKey.getTranslatedKeyMessage() : Component.literal("V");
			this.tooltip = Component.translatable("fancybars.protection.howTo", key);
			clear = new ModernButton(80, 18, Component.translatable("fancybars.protection.clearAll"), () -> minecraft.gui.setScreen(new ConfirmPopup(BarsMenuScreen.this,
					Component.translatable("fancybars.protection.clearAll.title"),
					Component.translatable("fancybars.protection.clearAll.message", ItemProtection.protectedCount()),
					ItemProtection::clearAll)));
			clear.active = ItemProtection.protectedCount() > 0;
			widgets.add(clear);
		}

		private int lastX, lastW;

		@Override
		void layout(int x, int y, int w) {
			lastX = x;
			lastW = w;
			clear.setPosition(x + w - clear.getWidth() - 4, y + (height - clear.getHeight()) / 2);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (ItemProtection.protectedCount() == 0 || mouseX < lastX || mouseX >= clear.getX() - 2 || mouseY < y || mouseY >= y + height) return false;
			protectedOpen = !protectedOpen;
			layoutContent();
			return true;
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			int count = ItemProtection.protectedCount();
			if (count > 0) {
				boolean hovered = mouseX >= x && mouseX < clear.getX() - 2 && mouseY >= y && mouseY < y + height;
				row(graphics, x, y, w, height, hovered);
				if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
				// chevron after the count
				float cx = x + 2 + Theme.boldWidth(font, Component.translatable(count == 1 ? "fancybars.protection.countOne" : "fancybars.protection.count", count)) + 14;
				float cy = y + height / 2f;
				for (int i = 0; i < 3; i++) {
					float dy = protectedOpen ? 1 - i : i - 1;
					Theme.fillF(graphics, cx - i - 0.5f, cy + dy * 0.9f, i * 2 + 1, 0.9f, Theme.TEXT_MUTED);
				}
				x += 6;
			}
			Theme.boldInBox(graphics, font, Component.translatable(count == 1 ? "fancybars.protection.countOne" : "fancybars.protection.count", count), x + 2, y, height, Theme.TEXT);
			if (count == 0) {
				Component key = ItemProtection.protectKey != null ? ItemProtection.protectKey.getTranslatedKeyMessage() : Component.literal("V");
				Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.protection.empty", key), w - 110), x + 2 + Theme.boldWidth(font, Component.translatable("fancybars.protection.count", 0)) + 8, y, height, Theme.TEXT_MUTED);
			}
		}
	}

	/** Protected items dropdown: open or closed, and what it's filtered by. */
	private static boolean protectedOpen = false;
	private static String protectedQuery = "";

	private static boolean bestiaryOpen = false;
	private static String bestiaryQuery = "";

	/** "Tracked Mobs (N)": click to open or close the mob list. */
	private class BestiaryHeaderItem extends Item {
		private int lastX, lastW;

		BestiaryHeaderItem() {
			this.height = 26;
			this.searchable = true;
			this.searchText = "tracked mobs bestiary list";
		}

		@Override
		void layout(int x, int y, int w) {
			lastX = x;
			lastW = w;
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (mouseX < lastX || mouseX >= lastX + lastW || mouseY < y || mouseY >= y + height) return false;
			bestiaryOpen = !bestiaryOpen;
			layoutContent();
			return true;
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + height;
			row(graphics, x, y, w, height, hovered);
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
			Component title = Component.translatable("fancybars.bestiary.trackedCount", dev.fancybars.combat.BestiaryTracker.trackedCount(), dev.fancybars.combat.BestiaryTracker.mobs().size());
			Theme.boldInBox(graphics, font, title, x + 8, y, height, Theme.TEXT);
			float cx = x + w - 11;
			float cy = y + height / 2f;
			for (int i = 0; i < 3; i++) {
				float dy = bestiaryOpen ? 1 - i : i - 1;
				Theme.fillF(graphics, cx - i - 0.5f, cy + dy * 0.9f, i * 2 + 1, 0.9f, Theme.TEXT_MUTED);
			}
		}
	}

	/** One bestiary mob: its picture, island, name and a switch to track it. */
	private class BestiaryRowItem extends Item {
		private final dev.fancybars.combat.BestiaryTracker.Mob mob;
		private final ModernToggle toggle;

		BestiaryRowItem(dev.fancybars.combat.BestiaryTracker.Mob mob) {
			this.mob = mob;
			this.height = 26;
			this.searchable = true;
			this.searchText = mob.name() + " " + mob.island() + " bestiary mob";
			this.tooltip = Component.translatable("fancybars.bestiary.track.@Tooltip");
			toggle = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, dev.fancybars.combat.BestiaryTracker.isTracked(mob.name()),
					value -> dev.fancybars.combat.BestiaryTracker.setTracked(mob.name(), value));
			widgets.add(toggle);
		}

		@Override
		void layout(int x, int y, int w) {
			String q = bestiaryQuery.trim().toLowerCase(Locale.ROOT);
			boolean shown = !search.isBlank() || bestiaryOpen && (q.isEmpty() || mob.name().toLowerCase(Locale.ROOT).contains(q) || mob.island().toLowerCase(Locale.ROOT).contains(q));
			height = shown ? 26 : 0;
			if (shown) toggle.setPosition(x + w - ModernToggle.SWITCH_WIDTH - 10, y + (height - ModernToggle.SWITCH_HEIGHT) / 2);
			else toggle.setPosition(-10000, -10000);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			if (height <= 0) return;
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			graphics.item(mob.icon(), x + 5, y + (height - 16) / 2);
			Component name = Component.literal(mob.color() + mob.name());
			// the kills remembered from /be, next to the name
			Component kills = dev.fancybars.combat.BestiaryTracker.killsText(mob);
			if (kills != null) name = name.copy().append(Component.literal("  ")).append(kills);
			Component island = Component.literal(mob.island());
			int islandX = toggle.getX() - Math.min(90, Theme.width(font, island)) - 10;
			Theme.textInBox(graphics, font, clip(name, islandX - (x + 27) - 6), x + 27, y, height, 0xFFFFFFFF);
			Theme.textInBox(graphics, font, clip(island, 90), islandX, y, height, Theme.TEXT_MUTED);
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (itemHit(this, mouseX, mouseY)) {
				toggle.toggle();
				return true;
			}
			return false;
		}
	}

	private static boolean rareDropsOpen = false;
	private static String rareDropsQuery = "";

	/** "Tracked Drops (N)" — click to open or close the list. */
	private class RareDropsHeaderItem extends Item {
		private int lastX, lastW;

		RareDropsHeaderItem() {
			this.height = 26;
			this.searchable = true;
			this.searchText = "tracked drops rare drop dungeon list";
		}

		@Override
		void layout(int x, int y, int w) {
			lastX = x;
			lastW = w;
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (mouseX < lastX || mouseX >= lastX + lastW || mouseY < y || mouseY >= y + height) return false;
			rareDropsOpen = !rareDropsOpen;
			layoutContent();
			return true;
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + height;
			row(graphics, x, y, w, height, hovered);
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
			int tracked = 0;
			for (var item : dev.fancybars.dungeons.RareDropTracker.ITEMS) if (dev.fancybars.dungeons.RareDropTracker.isTracked(item.name())) tracked++;
			Component title = Component.translatable("fancybars.rareDrops.trackedCount", tracked, dev.fancybars.dungeons.RareDropTracker.ITEMS.size());
			Theme.boldInBox(graphics, font, title, x + 8, y, height, Theme.TEXT);
			float cx = x + w - 11;
			float cy = y + height / 2f;
			for (int i = 0; i < 3; i++) {
				float dy = rareDropsOpen ? 1 - i : i - 1;
				Theme.fillF(graphics, cx - i - 0.5f, cy + dy * 0.9f, i * 2 + 1, 0.9f, Theme.TEXT_MUTED);
			}
		}
	}

	/** Search box inside an open dropdown list. */
	private class DropdownSearchItem extends Item {
		private final dev.fancybars.util.gui.SearchField field;
		private final java.util.function.BooleanSupplier open;

		DropdownSearchItem(java.util.function.BooleanSupplier open, String query, Consumer<String> onChange, String placeholderKey) {
			this.open = open;
			this.height = 0;
			this.searchable = false;
			field = new dev.fancybars.util.gui.SearchField(160, 16, query, Component.translatable(placeholderKey), value -> {
				onChange.accept(value);
				layoutContent();
			}).maxLength(60);
			widgets.add(field);
		}

		@Override
		void layout(int x, int y, int w) {
			boolean shown = open.getAsBoolean() && search.isBlank();
			height = shown ? 22 : 0;
			field.setWidth(w - 16);
			if (shown) field.setPosition(x + 8, y + (height - field.getHeight()) / 2);
			else field.setPosition(-10000, -10000);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {}
	}

	/** One protected item: icon, name and a remove button. */
	private class ProtectedRowItem extends Item {
		private final String uuid;
		private final ModernButton remove;

		ProtectedRowItem(String uuid) {
			this.uuid = uuid;
			this.height = 26;
			FancyBarsConfig.ProtectedItem info = config.protectedItemInfo.get(uuid);
			this.searchable = true;
			this.searchText = (info != null ? info.name : "") + " protected";
			this.tooltip = Component.translatable("fancybars.protection.uuid", uuid);
			remove = new ModernButton(56, 16, Component.translatable("fancybars.protection.remove"), () -> {
				ItemProtection.remove(uuid);
				rebuildNextTick = true;
			});
			widgets.add(remove);
		}

		@Override
		void layout(int x, int y, int w) {
			FancyBarsConfig.ProtectedItem info = config.protectedItemInfo.get(uuid);
			String name = info != null ? info.name.toLowerCase(Locale.ROOT) : "";
			boolean shown = !search.isBlank() || protectedOpen && (protectedQuery.isBlank() || name.contains(protectedQuery.trim().toLowerCase(Locale.ROOT)));
			height = shown ? 26 : 0;
			if (shown) remove.setPosition(x + w - remove.getWidth() - 6, y + (height - remove.getHeight()) / 2);
			else remove.setPosition(-10000, -10000);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			if (height <= 0) return;
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			graphics.item(ItemProtection.iconFor(uuid), x + 5, y + (height - 16) / 2);
			FancyBarsConfig.ProtectedItem info = config.protectedItemInfo.get(uuid);
			Component name = info != null && !info.name.isEmpty()
					? Component.literal(info.name).withColor(info.color & 0xFFFFFF)
					: Component.translatable("fancybars.protection.unknownItem").withColor(Theme.night(Theme.TEXT_MUTED) & 0xFFFFFF);
			Theme.textInBox(graphics, font, clip(name, w - 100), x + 27, y, height, 0xFFFFFFFF);
			if (ItemProtection.findInInventory(uuid) != null) {
				Component carried = Component.translatable("fancybars.protection.carried");
				Theme.textInBox(graphics, font, carried, remove.getX() - Theme.width(font, carried) - 8, y, height, Theme.TEXT_MUTED);
			}
		}
	}

	/** Buttons for the held item name: move it in the editor, or reset it. */
	private class HeldItemActionsItem extends Item {
		private final ModernButton move;
		private final ModernButton reset;

		HeldItemActionsItem() {
			this.height = 20;
			this.searchable = true;
			this.searchText = "held item name tooltip move position reset";
			move = new ModernButton(10, 20, Component.translatable("fancybars.heldItem.move"), ModernButton.Style.PRIMARY, () -> minecraft.gui.setScreen(BarEditorScreen.only(BarsMenuScreen.this, MovableElement.HELD_ITEM)));
			reset = new ModernButton(10, 20, Component.translatable("fancybars.heldItem.reset"), HeldItemName::reset);
			widgets.add(move);
			widgets.add(reset);
		}

		@Override
		void layout(int x, int y, int w) {
			int bw = (w - 6) / 2;
			move.setWidth(bw);
			reset.setWidth(w - 6 - bw);
			move.setPosition(x, y);
			reset.setPosition(x + bw + 6, y);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {}
	}

	/** Open folder / reload / show all for inventory GIFs. */
	private class GifActionsItem extends Item {
		private final ModernButton edit;
		private final ModernButton open;
		private final ModernButton reload;
		private final ModernButton showAll;

		GifActionsItem() {
			this.height = 20;
			edit = tipFor(new ModernButton(10, 20, Component.translatable("fancybars.gifs.editLayout"), ModernButton.Style.PRIMARY, () -> dev.fancybars.gifs.GifInventory.openEditor(BarsMenuScreen.this)),
					Component.translatable("fancybars.gifs.editLayout.@Tooltip"));
			edit.active = config.gifsEnabled && minecraft.player != null;
			open = tipFor(new ModernButton(10, 20, Component.translatable("fancybars.gifs.openFolder"), dev.fancybars.gifs.GifInventory::openFolder),
					Component.translatable("fancybars.gifs.openFolder.@Tooltip"));
			reload = tipFor(new ModernButton(10, 20, Component.translatable("fancybars.gifs.reload"), () -> {
				dev.fancybars.gifs.GifStore.reload();
				rebuildNextTick = true;
			}), Component.translatable("fancybars.gifs.reload.@Tooltip"));
			showAll = new ModernButton(10, 20, Component.translatable("fancybars.gifs.showAll"), () -> {
				dev.fancybars.gifs.GifInventory.showAll();
				rebuildNextTick = true;
			});
			widgets.add(edit);
			widgets.add(open);
			widgets.add(reload);
			widgets.add(showAll);
		}

		@Override
		void layout(int x, int y, int w) {
			int bw = (w - 18) / 4;
			ModernButton[] buttons = {edit, open, reload, showAll};
			for (int i = 0; i < buttons.length; i++) {
				buttons[i].setWidth(i == buttons.length - 1 ? w - 18 - bw * 3 : bw);
				buttons[i].setPosition(x + i * (bw + 6), y);
			}
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {}
	}

	/** One GIF: animated preview, name, size and a shown switch. */
	private class GifItem extends Item {
		private static final int PREVIEW_W = 52;
		private static final int PREVIEW_H = 36;
		private final dev.fancybars.gifs.GifStore.Gif gif;
		private final ModernToggle shown;

		GifItem(dev.fancybars.gifs.GifStore.Gif gif) {
			this.gif = gif;
			this.height = PREVIEW_H + 8;
			this.searchable = true;
			this.searchText = gif.name + " gif";
			shown = tipFor(new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, !gif.hidden, value -> {
				gif.hidden = !value;
				dev.fancybars.gifs.GifStore.save();
			}), Component.translatable("fancybars.gifs.shown.@Tooltip"));
			widgets.add(shown);
		}

		@Override
		void layout(int x, int y, int w) {
			shown.setPosition(x + w - ModernToggle.SWITCH_WIDTH - 10, y + (height - ModernToggle.SWITCH_HEIGHT) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);

			// Preview box (letterboxed to keep the GIF's aspect ratio)
			int bx = x + 4;
			int by = y + 4;
			Theme.roundedRect(graphics, bx, by, PREVIEW_W, PREVIEW_H, 4, 0xFF201318);
			if (gif.ready) {
				float s = Math.min(PREVIEW_W / (float) Math.max(1, gif.srcW), PREVIEW_H / (float) Math.max(1, gif.srcH));
				int pw = Math.max(1, Math.round(gif.srcW * s));
				int ph = Math.max(1, Math.round(gif.srcH * s));
				dev.fancybars.gifs.GifStore.draw(graphics, gif, bx + (PREVIEW_W - pw) / 2, by + (PREVIEW_H - ph) / 2, pw, ph, gif.hidden ? 0.35f : 1f);
			} else {
				Theme.centeredInBox(graphics, font, Component.translatable(gif.error != null ? "fancybars.gifs.failed" : "fancybars.gifs.loading"), bx + PREVIEW_W / 2f, by, PREVIEW_H, gif.error != null ? 0xFFFF7070 : Theme.TEXT_MUTED);
			}
			Theme.roundedOutline(graphics, bx, by, PREVIEW_W, PREVIEW_H, 4, Theme.CARD_BORDER);

			Component name = Component.literal(gif.name.replaceAll("(?i)\\.gif$", ""));
			Theme.textInBox(graphics, font, clip(name, w - PREVIEW_W - 60), bx + PREVIEW_W + 10, y + 7, 12, gif.hidden ? Theme.TEXT_DISABLED : Theme.TEXT);
			Component details = gif.ready
					? Component.translatable("fancybars.gifs.details", gif.w, gif.h, gif.frameCount(), Math.round(gif.opacity * 100))
					: Component.translatable(gif.error != null ? "fancybars.gifs.failed" : "fancybars.gifs.loading");
			Theme.textInBox(graphics, font, clip(details, w - PREVIEW_W - 60), bx + PREVIEW_W + 10, y + 22, 12, Theme.TEXT_MUTED);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (itemHit(this, mouseX, mouseY)) {
				shown.toggle();
				return true;
			}
			return false;
		}
	}

	/** Live preview of the dungeon secrets display. */
	/** A live sample of the chroma with the current settings. */
	private class ChromaPreviewItem extends Item {
		ChromaPreviewItem() {
			this.height = 56;
			this.searchable = true;
			this.searchText = "chroma preview sample rainbow";
		}

		@Override
		void layout(int x, int y, int w) {}

		/** White, marked for the shader; or the rainbow colour of the moment when SkyHanni Chroma is off. */
		private int color(int alpha, float offset) {
			if (config.chromaShader) return dev.fancybars.util.gui.Chroma.mark(alpha << 24 | 0xFFFFFF);
			return alpha << 24 | Theme.rgb(Theme.chromaHue(offset), 0.85f, 0.62f);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.textInBox(graphics, font, Component.translatable("fancybars.chroma.preview"), x + 10, y + 4, 12, Theme.TEXT_MUTED);
			// a filled bar, a hairline box and some text: the shapes chroma gets used on
			float bx = x + 10;
			float bw = w - 20;
			dev.fancybars.util.gui.Ring.fillRounded(graphics, bx, y + 20, bw * 0.62f, 8, 4, color(255, 0));
			dev.fancybars.util.gui.Ring.fillRounded(graphics, bx + bw * 0.62f + 6, y + 20, bw * 0.38f - 6, 8, 4, color(90, 0.3f));
			float boxW = Math.min(150, bw * 0.45f);
			dev.fancybars.util.gui.Ring.outlinePx(graphics, bx, y + 33, boxW, 17, 4, Math.max(1, Theme.guiScale()), color(255, 0.5f));
			Component word = Theme.bold(Component.literal("SkyblockGuiUtils"));
			Theme.drawAtCapTop(graphics, font, word, bx + boxW / 2f - font.width(word) / 2f, y + 33 + (17 - Theme.UI_CAP) / 2f, Theme.UI_CAP, color(255, 0.5f));
			Component sample = Theme.styled(Component.literal("The quick brown fox jumps over the lazy dog"));
			Theme.drawAtCapTop(graphics, font, sample, bx + boxW + 10, y + 33 + (17 - Theme.UI_CAP) / 2f, Theme.UI_CAP, color(255, 0.7f));
		}
	}

	/** A few glinting items so changes to the enchant glint show right away. */
	private class GlintPreviewItem extends Item {
		private final List<net.minecraft.world.item.ItemStack> stacks = new ArrayList<>();

		GlintPreviewItem() {
			this.height = 46;
			this.searchable = true;
			this.searchText = "enchant glint preview";
			for (net.minecraft.world.item.Item item : new net.minecraft.world.item.Item[]{net.minecraft.world.item.Items.DIAMOND_SWORD,
					net.minecraft.world.item.Items.DIAMOND_CHESTPLATE, net.minecraft.world.item.Items.ENCHANTED_BOOK,
					net.minecraft.world.item.Items.BOW, net.minecraft.world.item.Items.GOLDEN_APPLE, net.minecraft.world.item.Items.NETHERITE_PICKAXE}) {
				net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(item);
				stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
				stacks.add(stack);
			}
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			float s = 2;
			float step = 16 * s + 10;
			float startX = x + (w - (stacks.size() * step - 10)) / 2f;
			for (int i = 0; i < stacks.size(); i++) {
				var pose = graphics.pose();
				pose.pushMatrix();
				pose.translate(startX + i * step, y + (height - 16 * s) / 2f - 1);
				pose.scale(s, s);
				graphics.item(stacks.get(i), 0, 0);
				pose.popMatrix();
			}
		}
	}

	private class SecretsPreviewItem extends Item {
		SecretsPreviewItem() {
			this.height = 40;
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			int[] size = dev.fancybars.dungeons.DungeonSecrets.size(5, 10);
			float px = x + (w - size[0]) / 2f;
			float py = y + (height - size[1]) / 2f;
			graphics.nextStratum();
			dev.fancybars.dungeons.DungeonSecrets.renderAt(graphics, px, py, 1, 5, 10);
		}
	}

	/** Live preview of the rare drop tracker with your real numbers. */
	private class RareDropsPreviewItem extends Item {
		RareDropsPreviewItem() {
			this.height = Math.min(dev.fancybars.dungeons.RareDropTracker.size(false)[1], 140) + 12;
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			int[] size = dev.fancybars.dungeons.RareDropTracker.size(false);
			graphics.nextStratum();
			graphics.enableScissor(x + 2, y + 2, x + w - 2, y + height - 2);
			dev.fancybars.dungeons.RareDropTracker.renderAt(graphics, x + (w - size[0]) / 2f, y + 6, 1, false);
			graphics.disableScissor();
		}
	}

	/** One rare item: icon, name, how many you've had, and whether it's tracked. */
	private class RareDropRowItem extends Item {
		private final dev.fancybars.dungeons.RareDropTracker.RareItem item;
		private final ModernToggle toggle;

		RareDropRowItem(dev.fancybars.dungeons.RareDropTracker.RareItem item) {
			this.item = item;
			this.height = 26;
			this.searchable = true;
			this.searchText = item.name() + " rare drop dungeon";
			this.tooltip = Component.translatable("fancybars.rareDrops.track.@Tooltip");
			toggle = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, dev.fancybars.dungeons.RareDropTracker.isTracked(item.name()), value -> {
				if (value) config.rareDropsUntracked.remove(item.name());
				else config.rareDropsUntracked.add(item.name());
				FancyBarsConfig.save();
			});
			widgets.add(toggle);
		}

		@Override
		void layout(int x, int y, int w) {
			String floor = dev.fancybars.dungeons.RareDropTracker.floorOf(item.name());
			String q = rareDropsQuery.trim().toLowerCase(Locale.ROOT);
			boolean shown = !search.isBlank() || rareDropsOpen && (q.isEmpty() || item.name().toLowerCase(Locale.ROOT).contains(q) || floor.toLowerCase(Locale.ROOT).contains(q));
			height = shown ? 26 : 0;
			if (shown) toggle.setPosition(x + w - ModernToggle.SWITCH_WIDTH - 10, y + (height - ModernToggle.SWITCH_HEIGHT) / 2);
			else toggle.setPosition(-10000, -10000);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			if (height <= 0) return;
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			graphics.item(dev.fancybars.dungeons.RareDropTracker.icon(item.name()), x + 5, y + (height - 16) / 2);
			// floor tag, then the name
			Component floor = Theme.mono(Component.literal(dev.fancybars.dungeons.RareDropTracker.floorOf(item.name())));
			Theme.monoInBox(graphics, font, floor, x + 27 + 36, y, height, Theme.TEXT_MUTED); // right-aligned
			int nameX = x + 27 + 44;
			Theme.textInBox(graphics, font, clip(Component.literal(item.color() + item.name()), w - 110 - 46), nameX, y, height, 0xFFFFFFFF);
			int count = dev.fancybars.dungeons.RareDropTracker.data().counts.getOrDefault(item.name(), 0);
			Component countText = Component.literal("×" + count);
			Theme.textInBox(graphics, font, countText, toggle.getX() - Theme.width(font, countText) - 10, y, height, count > 0 ? Theme.TEXT : Theme.TEXT_MUTED);
			if (hovered) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			if (itemHit(this, mouseX, mouseY)) {
				toggle.toggle();
				return true;
			}
			return false;
		}
	}

	/** Live preview of the action bar with the current look settings. */
	private class ActionBarPreviewItem extends Item {
		ActionBarPreviewItem() {
			this.height = 40;
		}

		@Override
		void layout(int x, int y, int w) {}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Component text = dev.fancybars.actionbar.ActionBar.current();
			if (text == null || text.getString().isBlank()) text = dev.fancybars.actionbar.ActionBar.sample();
			int[] size = dev.fancybars.actionbar.ActionBar.size(text);
			float scale = Math.min(1, (w - 16) / (float) size[0]);
			graphics.nextStratum();
			graphics.enableScissor(x + 2, y + 2, x + w - 2, y + height - 2);
			dev.fancybars.actionbar.ActionBar.draw(graphics, text, x + w / 2f, y + height / 2f, scale, config.actionBarShown ? 1 : 0.35f);
			graphics.disableScissor();
		}
	}

	/** A labelled button cycling through a fixed set of integer values. */
	/** A label with a dropdown menu of choices on the right. */
	private class ValueCycleItem extends Item {
		private final String key;
		private final dev.fancybars.util.gui.Dropdown dropdown;

		ValueCycleItem(String key, int[] values, Supplier<Integer> getter, Consumer<Integer> setter, java.util.function.IntFunction<Component> label) {
			this.key = key;
			this.height = 26;
			this.searchable = true;
			this.tooltip = Component.translatable("fancybars.config." + key + ".@Tooltip");
			StringBuilder search = new StringBuilder(Component.translatable("fancybars.config." + key).getString() + " " + this.tooltip.getString());
			List<Component> options = new ArrayList<>();
			for (int v : values) {
				options.add(label.apply(v));
				search.append(' ').append(label.apply(v).getString());
			}
			this.searchText = search.toString();
			dropdown = new dev.fancybars.util.gui.Dropdown(dev.fancybars.util.gui.Dropdown.fitWidth(options, 90), 18, null, options, () -> {
				int current = getter.get();
				for (int i = 0; i < values.length; i++) if (values[i] == current) return i;
				return 0;
			}, i -> {
				setter.accept(values[i]);
				FancyBarsConfig.save();
			});
			widgets.add(dropdown);
		}

		@Override
		void layout(int x, int y, int w) {
			dropdown.setPosition(x + w - dropdown.getWidth() - 8, y + (height - dropdown.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config." + key), w - dropdown.getWidth() - 30), x + 10, y, height, Theme.TEXT);
		}
	}

	/** A label with a text box on the right. */
	/** The whole number typed in a box (anything that isn't a digit is ignored; empty is 0). */
	private static int number(String text) {
		String digits = text.replaceAll("[^0-9]", "");
		if (digits.isEmpty()) return 0;
		try {
			return Integer.parseInt(digits.length() > 9 ? digits.substring(0, 9) : digits);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private class TextFieldItem extends Item {
		private final String key;
		private final dev.fancybars.util.gui.SearchField field;

		TextFieldItem(String key, Supplier<String> getter, Consumer<String> setter) {
			this.key = key;
			this.height = 26;
			this.searchable = true;
			this.tooltip = Component.translatable("fancybars.config." + key + ".@Tooltip");
			this.searchText = Component.translatable("fancybars.config." + key).getString();
			field = new dev.fancybars.util.gui.SearchField(120, 16, getter.get(), Component.translatable("fancybars.config." + key), value -> {
				setter.accept(value);
				FancyBarsConfig.save();
			}).maxLength(120);
			widgets.add(field);
		}

		@Override
		void layout(int x, int y, int w) {
			field.setPosition(x + w - field.getWidth() - 8, y + (height - field.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config." + key), w - 140), x + 10, y, height, Theme.TEXT);
		}
	}

	/** One shortcut: [ /short ]  →  [ /full command ]  ✕ */
	private class AliasRowItem extends Item {
		private final dev.fancybars.util.gui.SearchField from;
		private final dev.fancybars.util.gui.SearchField to;
		private final ModernButton remove;

		AliasRowItem(FancyBarsConfig.CommandAlias alias) {
			this.height = 26;
			this.searchable = true;
			this.searchText = "shortcut alias command " + alias.from + " " + alias.to;
			from = new dev.fancybars.util.gui.SearchField(70, 16, alias.from, Component.translatable("fancybars.commands.shortPlaceholder"), value -> {
				alias.from = value;
				FancyBarsConfig.save();
			}).maxLength(32);
			to = new dev.fancybars.util.gui.SearchField(120, 16, alias.to, Component.translatable("fancybars.commands.fullPlaceholder"), value -> {
				alias.to = value;
				FancyBarsConfig.save();
			}).maxLength(120);
			remove = new ModernButton(20, 16, Component.literal("✕"), () -> {
				config.commandAliases.remove(alias);
				FancyBarsConfig.save();
				rebuildNextTick = true;
			});
			tipFor(remove, Component.translatable("fancybars.commands.removeShortcut"));
			widgets.add(from);
			widgets.add(to);
			widgets.add(remove);
		}

		@Override
		void layout(int x, int y, int w) {
			int fy = y + (height - 16) / 2;
			int fromW = Math.max(60, (w - 70) / 3);
			from.setWidth(fromW);
			from.setPosition(x + 18, fy);
			remove.setPosition(x + w - 26, fy);
			int toX = x + 18 + fromW + 24;
			to.setWidth(remove.getX() - 6 - toX - 10);
			to.setPosition(toX + 10, fy);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.boldInBox(graphics, font, Component.literal("/"), x + 8, y, height, Theme.TEXT_MUTED);
			Theme.centeredInBox(graphics, font, Component.literal("→"), from.getRight() + 12, y, height, Theme.ACCENT);
			Theme.boldInBox(graphics, font, Component.literal("/"), to.getX() - 9, y, height, Theme.TEXT_MUTED);
		}
	}

	/** One nickname: [ IGN ]  →  [ Nickname ]  ✕ */
	private class NicknameRowItem extends Item {
		private final dev.fancybars.util.gui.SearchField ign;
		private final dev.fancybars.util.gui.SearchField name;
		private final ModernButton remove;

		NicknameRowItem(FancyBarsConfig.Nickname nickname) {
			this.height = 26;
			this.searchable = true;
			this.searchText = "nickname nick custom name player " + nickname.ign + " " + nickname.name;
			ign = new dev.fancybars.util.gui.SearchField(90, 16, nickname.ign, Component.translatable("fancybars.commands.ignPlaceholder"), value -> {
				nickname.ign = value.trim();
				FancyBarsConfig.save();
				dev.fancybars.players.Nicknames.refreshNameTags();
			}).maxLength(16);
			name = new dev.fancybars.util.gui.SearchField(120, 16, nickname.name, Component.translatable("fancybars.nick.namePlaceholder"), value -> {
				nickname.name = value;
				FancyBarsConfig.save();
				dev.fancybars.players.Nicknames.refreshNameTags();
			}).maxLength(64);
			remove = new ModernButton(20, 16, Component.literal("✕"), () -> {
				config.nicknames.remove(nickname);
				FancyBarsConfig.save();
				dev.fancybars.players.Nicknames.refreshNameTags();
				rebuildNextTick = true;
			});
			tipFor(remove, Component.translatable("fancybars.nick.remove"));
			widgets.add(ign);
			widgets.add(name);
			widgets.add(remove);
		}

		@Override
		void layout(int x, int y, int w) {
			int fy = y + (height - 16) / 2;
			int ignW = Math.max(70, (w - 70) / 3);
			ign.setWidth(ignW);
			ign.setPosition(x + 8, fy);
			remove.setPosition(x + w - 26, fy);
			int nameX = x + 8 + ignW + 24;
			name.setWidth(remove.getX() - 6 - nameX);
			name.setPosition(nameX, fy);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.centeredInBox(graphics, font, Component.literal("→"), ign.getRight() + 12, y, height, Theme.ACCENT);
		}
	}

	/** Add a name to the shitter list. */
	private class ShitterAddItem extends Item {
		private final dev.fancybars.util.gui.SearchField name;
		private final ModernButton add;

		ShitterAddItem() {
			this.height = 26;
			this.searchable = true;
			this.searchText = "shitter list add player ign";
			name = new dev.fancybars.util.gui.SearchField(140, 16, "", Component.translatable("fancybars.commands.ignPlaceholder"), value -> {}).maxLength(16);
			add = new ModernButton(60, 16, Component.translatable("fancybars.commands.add"), ModernButton.Style.PRIMARY, () -> {
				String ign = name.getText().trim();
				if (ign.matches("\\w{1,16}")) {
					dev.fancybars.commands.Commands.addShitter(ign);
					rebuildNextTick = true;
				}
			});
			widgets.add(name);
			widgets.add(add);
		}

		@Override
		void layout(int x, int y, int w) {
			int fy = y + (height - 16) / 2;
			add.setPosition(x + w - add.getWidth() - 6, fy);
			name.setWidth(add.getX() - 6 - (x + 6));
			name.setPosition(x + 6, fy);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
		}
	}

	/** One name on the shitter list with a remove button. */
	private class ShitterRowItem extends Item {
		private final String ign;
		private final ModernButton remove;

		ShitterRowItem(String ign) {
			this.ign = ign;
			this.height = 22;
			this.searchable = true;
			this.searchText = ign + " shitter list";
			remove = new ModernButton(56, 16, Component.translatable("fancybars.protection.remove"), () -> {
				dev.fancybars.commands.Commands.removeShitter(ign);
				rebuildNextTick = true;
			});
			widgets.add(remove);
		}

		@Override
		void layout(int x, int y, int w) {
			remove.setPosition(x + w - remove.getWidth() - 6, y + (height - remove.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			Theme.boldInBox(graphics, font, Component.literal(ign).withColor(0xFF6B6B), x + 10, y, height, 0xFFFFFFFF);
		}
	}

	/** One screen image: preview, name, on/off and opacity. */
	private class ScreenImageItem extends Item {
		private final dev.fancybars.gifs.ScreenImages.Image image;
		private final ModernToggle toggle;
		private final dev.fancybars.util.gui.ModernSlider opacity;

		ScreenImageItem(dev.fancybars.gifs.ScreenImages.Image image) {
			this.image = image;
			this.height = 40;
			this.searchable = true;
			this.searchText = image.name + " screen image picture";
			toggle = new ModernToggle(ModernToggle.SWITCH_WIDTH, ModernToggle.SWITCH_HEIGHT, null, image.settings().enabled, value -> {
				image.settings().enabled = value;
				FancyBarsConfig.save();
			});
			opacity = new dev.fancybars.util.gui.ModernSlider(80, 16, 0.01f, 1, 0.01f, image.settings().opacity, value -> image.settings().opacity = value, FancyBarsConfig::save);
			tipFor(opacity, Component.translatable("fancybars.screenImages.opacity"));
			widgets.add(toggle);
			widgets.add(opacity);
		}

		@Override
		void layout(int x, int y, int w) {
			toggle.setPosition(x + w - ModernToggle.SWITCH_WIDTH - 10, y + (height - ModernToggle.SWITCH_HEIGHT) / 2);
			opacity.setPosition(toggle.getX() - opacity.getWidth() - 8, y + (height - opacity.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			int box = height - 8;
			Theme.roundedRect(graphics, x + 4, y + 4, box, box, 4, 0xFF111320);
			if (image.ready) {
				float s = Math.min((float) box / image.srcW, (float) box / image.srcH);
				float iw = image.srcW * s;
				float ih = image.srcH * s;
				dev.fancybars.gifs.ScreenImages.draw(graphics, image, x + 4 + (box - iw) / 2, y + 4 + (box - ih) / 2, iw, ih, 1);
			}
			Component name = image.error != null ? Component.translatable("fancybars.gifs.failed") : Component.literal(image.name);
			Theme.textInBox(graphics, font, clip(name, w - box - 200), x + box + 12, y, height, image.error != null ? 0xFFFF7070 : Theme.TEXT);
			Component pct = Component.literal(Math.round(image.settings().opacity * 100) + "%");
			Theme.textInBox(graphics, font, pct, opacity.getX() - Theme.width(font, pct) - 6, y, height, Theme.TEXT_MUTED);
		}
	}

	/** Grid of every cape (front side preview) plus None and Custom; click one to wear it. */
	private class CapeGridItem extends Item {
		private static final int CELL_W = 30;
		private static final int CELL_H = 42;
		private static final int GAP = 4;
		private final List<String> ids = new ArrayList<>();
		private int gridX;
		private int columns = 1;

		CapeGridItem() {
			this.searchable = true;
			this.searchText = "cape capes custom migrator minecon vanilla";
			ids.add(dev.fancybars.capes.Capes.NONE);
			ids.add(dev.fancybars.capes.Capes.CUSTOM);
			for (dev.fancybars.capes.Capes.Cape cape : dev.fancybars.capes.Capes.ALL) ids.add(cape.id());
			this.height = CELL_H + 12;
		}

		@Override
		void layout(int x, int y, int w) {
			columns = Math.max(1, (w - 12 + GAP) / (CELL_W + GAP));
			int rows = (ids.size() + columns - 1) / columns;
			int gridW = columns * (CELL_W + GAP) - GAP;
			gridX = x + (w - gridW) / 2;
			this.height = rows * (CELL_H + GAP) - GAP + 12;
		}

		private int indexAt(double mouseX, double mouseY) {
			int col = (int) Math.floor((mouseX - gridX) / (CELL_W + GAP));
			int row = (int) Math.floor((mouseY - y - 6) / (CELL_H + GAP));
			if (col < 0 || col >= columns || row < 0) return -1;
			double inX = mouseX - gridX - col * (CELL_W + GAP);
			double inY = mouseY - y - 6 - row * (CELL_H + GAP);
			if (inX >= CELL_W || inY >= CELL_H) return -1;
			int index = row * columns + col;
			return index < ids.size() ? index : -1;
		}

		private Component label(String id) {
			if (id.equals(dev.fancybars.capes.Capes.NONE)) return Component.translatable("fancybars.capes.none");
			if (id.equals(dev.fancybars.capes.Capes.CUSTOM)) return Component.translatable("fancybars.capes.custom");
			dev.fancybars.capes.Capes.Cape cape = dev.fancybars.capes.Capes.byId(id);
			return Component.literal(cape != null ? cape.name() : id);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			row(graphics, x, y, w, height, false);
			int hovered = isHovered(x, w, mouseX, mouseY) ? indexAt(mouseX, mouseY) : -1;
			for (int i = 0; i < ids.size(); i++) {
				String id = ids.get(i);
				int cx = gridX + (i % columns) * (CELL_W + GAP);
				int cy = y + 6 + (i / columns) * (CELL_H + GAP);
				// skip cells scrolled out of view (they also wouldn't need downloading yet)
				if (cy + CELL_H < contentY || cy > contentY + contentH) continue;
				boolean selected = config.cape.equals(id);
				Theme.card(graphics, cx, cy, CELL_W, CELL_H, 4, selected ? Theme.SELECTED : i == hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
						selected ? Theme.ACCENT : i == hovered ? Theme.SELECTED_BORDER : Theme.CARD_BORDER);
				if (id.equals(dev.fancybars.capes.Capes.NONE)) {
					Theme.centeredInBox(graphics, font, Component.literal("✕"), cx + CELL_W / 2f, cy, CELL_H, Theme.TEXT_MUTED);
				} else {
					dev.fancybars.capes.Capes.Loaded tex = dev.fancybars.capes.Capes.get(id);
					if (tex != null) {
						// front of the cape: 10 x 16 at (1, 1) on a 64 x 32 layout, drawn 2x
						float unit = tex.width() / 64f;
						org.joml.Matrix3x2fStack pose = graphics.pose();
						pose.pushMatrix();
						pose.translate(cx + 5, cy + 5);
						pose.scale(2 / unit, 2 / unit);
						graphics.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, tex.texture(), 0, 0, unit, unit, Math.round(10 * unit), Math.round(16 * unit), tex.width(), tex.height());
						pose.popMatrix();
					} else {
						Theme.centeredInBox(graphics, font, Component.literal(id.equals(dev.fancybars.capes.Capes.CUSTOM) ? "+" : "…"), cx + CELL_W / 2f, cy, CELL_H, Theme.TEXT_MUTED);
					}
				}
				if (i == hovered) {
					tip(id, label(id));
					graphics.requestCursor(CursorTypes.POINTING_HAND);
				}
			}
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			int index = indexAt(mouseX, mouseY);
			if (index < 0) return false;
			config.cape = ids.get(index);
			config.capeEnabled = !config.cape.equals(dev.fancybars.capes.Capes.NONE);
			FancyBarsConfig.save();
			rebuildNextTick = true;
			return true;
		}
	}

	/** Ready-made colour themes: click one to use it (turns Custom Colors on). */
	private class PresetItem extends Item {
		private static final String[] NAMES = {"night", "ocean", "forest", "crimson", "sunset", "purple", "sakura", "mono"};
		private static final int[][] COLORS = {
				{0x4D63F0, 0x0A0D20, 0xEEF0FF}, {0x3FD0E0, 0x06202A, 0xE6F7FA}, {0x5ED17A, 0x0B1F14, 0xE8F5EC}, {0xFF5A6A, 0x220A10, 0xFBEAEC},
				{0xFF9F45, 0x25120A, 0xFFF1E6}, {0xB57CFF, 0x170E2A, 0xF1EAFF}, {0xFF8FC8, 0x25121C, 0xFBEFF5}, {0xD0D0D0, 0x141414, 0xF2F2F2}};
		private static final int SIZE = 18;

		PresetItem() {
			this.height = 30;
			this.searchable = true;
			this.searchText = "theme preset colour color appearance";
		}

		@Override
		void layout(int x, int y, int w) {}

		private int index(double mouseX, double mouseY, int x, int w) {
			int startX = x + w - 10 - NAMES.length * (SIZE + 4) + 4;
			for (int i = 0; i < NAMES.length; i++) {
				int sx = startX + i * (SIZE + 4);
				int sy = this.y + (height - SIZE) / 2;
				if (mouseX >= sx && mouseX < sx + SIZE && mouseY >= sy && mouseY < sy + SIZE) return i;
			}
			return -1;
		}

		private int lastX;
		private int lastW;

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			lastX = x;
			lastW = w;
			row(graphics, x, y, w, height, false);
			Theme.boldInBox(graphics, font, Component.translatable("fancybars.appearance.presets"), x + 10, y, height, Theme.TEXT);
			int hovered = index(mouseX, mouseY, x, w);
			int startX = x + w - 10 - NAMES.length * (SIZE + 4) + 4;
			for (int i = 0; i < NAMES.length; i++) {
				int sx = startX + i * (SIZE + 4);
				int sy = y + (height - SIZE) / 2;
				boolean active = config.customColors && config.themeAccent == COLORS[i][0] && config.themeBackground == COLORS[i][1];
				Theme.roundedRect(graphics, sx, sy, SIZE, SIZE, SIZE / 2, 0xFF000000 | COLORS[i][1]);
				Theme.roundedRect(graphics, sx + 4, sy + 4, SIZE - 8, SIZE - 8, (SIZE - 8) / 2, 0xFF000000 | COLORS[i][0]);
				if (active || i == hovered) Theme.roundedOutline(graphics, sx - 1, sy - 1, SIZE + 2, SIZE + 2, SIZE / 2 + 1, active ? 0xFFFFFFFF : 0x99FFFFFF);
				if (i == hovered) {
					tip(NAMES[i], Component.translatable("fancybars.appearance.preset." + NAMES[i]));
					graphics.requestCursor(CursorTypes.POINTING_HAND);
				}
			}
		}

		@Override
		boolean mouseClicked(double mouseX, double mouseY) {
			int i = index(mouseX, mouseY, lastX, lastW);
			if (i < 0) return false;
			config.customColors = true;
			config.themeAccent = COLORS[i][0];
			config.themeBackground = COLORS[i][1];
			config.themeText = COLORS[i][2];
			FancyBarsConfig.save();
			rebuildNextTick = true;
			return true;
		}
	}

	/** A labelled slider for a player size axis (25% – 300%). */
	private class SliderItem extends Item {
		private final String key;
		private final Supplier<Float> getter;
		private final dev.fancybars.util.gui.ModernSlider slider;

		private boolean percent = true;

		SliderItem(String key, float min, float max, float step, boolean percent, Supplier<Float> getter, Consumer<Float> setter) {
			this(key, getter, setter, min, max, step);
			this.percent = percent;
		}

		SliderItem(String key, Supplier<Float> getter, Consumer<Float> setter) {
			this(key, getter, setter, dev.fancybars.players.PlayerSizes.MIN, dev.fancybars.players.PlayerSizes.MAX, 0.01f);
		}

		SliderItem(String key, Supplier<Float> getter, Consumer<Float> setter, float min, float max, float step) {
			this.key = key;
			this.getter = getter;
			this.height = 26;
			this.searchable = true;
			this.tooltip = Component.translatable("fancybars.config." + key + ".@Tooltip");
			this.searchText = Component.translatable("fancybars.config." + key).getString() + " size scale";
			slider = new dev.fancybars.util.gui.ModernSlider(130, 16, min, max, step, getter.get(), setter, FancyBarsConfig::save);
			widgets.add(slider);
		}

		@Override
		void layout(int x, int y, int w) {
			slider.setPosition(x + w - slider.getWidth() - 8, y + (height - slider.getHeight()) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config." + key), w - 200), x + 10, y, height, Theme.TEXT);
			float v = getter.get();
			Component value = Component.literal(key.equals("tooltipDelay") ? String.format("%.2fs", v) : key.equals("borderThickness") ? String.format("%.1fpx", v) : key.endsWith("Speed") && !percent ? String.format("%.1fx", v)
					: percent ? Math.round(v * 100) + "%" : key.contains("Rot") ? Math.round(v) + "°" : key.endsWith("Range") ? Math.round(v) + " blocks" : String.format("%.2f", v));
			Theme.monoInBox(graphics, font, value, slider.getX() - 8, y, height, Theme.TEXT_MUTED);
		}
	}

	/** A labelled colour swatch. */
	private class SwatchItem extends Item {
		private final String key;
		private final ColorSwatch swatch;

		SwatchItem(String key, Supplier<Color> getter, Consumer<Color> setter) {
			this.key = key;
			this.height = 26;
			this.searchable = true;
			this.tooltip = Component.translatable("fancybars.config." + key + ".@Tooltip");
			this.searchText = Component.translatable("fancybars.config." + key).getString() + " colour color";
			swatch = new ColorSwatch(Component.translatable("fancybars.config." + key), getter, color -> {
				setter.accept(color);
				FancyBarsConfig.save();
			});
			widgets.add(swatch);
		}

		@Override
		void layout(int x, int y, int w) {
			swatch.setPosition(x + w - SWATCH - 12, y + (height - SWATCH) / 2);
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {
			boolean hovered = isHovered(x, w, mouseX, mouseY);
			row(graphics, x, y, w, height, hovered);
			Theme.textInBox(graphics, font, clip(Component.translatable("fancybars.config." + key), w - 60), x + 10, y, height, Theme.TEXT);
		}
	}

	/** A row of equally wide buttons. */
	private class ButtonRowItem extends Item {
		private final ModernButton[] buttons;

		ButtonRowItem(ModernButton... buttons) {
			this.buttons = buttons;
			this.height = 20;
			for (ModernButton button : buttons) widgets.add(button);
		}

		@Override
		void layout(int x, int y, int w) {
			int gap = 6;
			int bw = (w - gap * (buttons.length - 1)) / buttons.length;
			for (int i = 0; i < buttons.length; i++) {
				buttons[i].setWidth(i == buttons.length - 1 ? w - (bw + gap) * (buttons.length - 1) : bw);
				buttons[i].setPosition(x + i * (bw + gap), y);
			}
		}

		@Override
		void render(GuiGraphicsExtractor graphics, int x, int y, int w, int mouseX, int mouseY) {}
	}

	private Component clip(Component text, int maxWidth) {
		if (Theme.width(font, text) <= maxWidth) return text;
		String s = text.getString();
		while (!s.isEmpty() && Theme.width(font, Component.literal(s + "…")) > maxWidth) s = s.substring(0, s.length() - 1);
		return Component.literal(s.stripTrailing() + "…");
	}

	// ================================================================ Small widgets / popups

	/** Smooth rounded colour square that opens the colour picker. */
	private class ColorSwatch extends AbstractWidget {
		private final Supplier<Color> getter;
		private final Consumer<Color> setter;
		private float hover = 0;
		private long last = Util.getMillis();

		ColorSwatch(Component label, Supplier<Color> getter, Consumer<Color> setter) {
			super(0, 0, SWATCH, SWATCH, label);
			this.getter = getter;
			this.setter = setter;
			widgetTips.put(this, label);
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			hover = Theme.approach(hover, isHoveredOrFocused() ? 1 : 0, 8, last);
			last = Util.getMillis();
			if (hover > 0.01f) Theme.glow(graphics, getX(), getY(), getWidth(), getHeight(), 4, hover * 0.6f);
			Theme.roundedRect(graphics, getX(), getY(), getWidth(), getHeight(), 4, getter.get().getRGB() | 0xFF000000);
			Theme.roundedOutline(graphics, getX(), getY(), getWidth(), getHeight(), 4, Theme.lerpColor(0x66FFFFFF, Theme.ACCENT_LIGHT, hover));
			if (isHovered()) graphics.requestCursor(CursorTypes.POINTING_HAND);
		}

		@Override
		public void onClick(MouseButtonEvent click, boolean doubled) {
			minecraft.gui.setScreen(new EditBarColorPopup(getMessage(), BarsMenuScreen.this, color -> {
				setter.accept(color);
				bars.saveBarConfig();
			}, getter.get().getRGB()));
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}

	/** Themed yes/no confirmation popup. */
	private static class ConfirmPopup extends Screen {
		private final Screen background;
		private final Component message;
		private final Runnable onConfirm;
		private int px;
		private int py;
		private int pw;
		private int ph;

		ConfirmPopup(Screen background, Component title, Component message, Runnable onConfirm) {
			super(title);
			this.background = background;
			this.message = message;
			this.onConfirm = onConfirm;
		}

		@Override
		protected void init() {
			super.init();
			background.resize(width, height);
			pw = 230;
			int lines = font.split(Theme.styled(message), pw - 28).size();
			ph = 62 + lines * 11;
			px = (width - pw) / 2;
			py = (height - ph) / 2;
			ModernButton no = new ModernButton(90, 22, Component.translatable("gui.no"), this::onClose);
			ModernButton yes = new ModernButton(90, 22, Component.translatable("gui.yes"), ModernButton.Style.PRIMARY, () -> {
				onConfirm.run();
				onClose();
			});
			no.setPosition(width / 2 - 94, py + ph - 32);
			yes.setPosition(width / 2 + 4, py + ph - 32);
			addRenderableWidget(no);
			addRenderableWidget(yes);
		}

		@Override
		public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			background.extractBackground(graphics, -1, -1, a);
			graphics.nextStratum();
			background.extractRenderState(graphics, -1, -1, a);
			graphics.nextStratum();
			graphics.fill(0, 0, width, height, 0x80000000);
		}

		@Override
		public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
			Theme.panel(graphics, px, py, pw, ph);
			Theme.titleInBox(graphics, font, getTitle(), px + 14, py + 8, 18, Theme.TEXT);
			graphics.textWithWordWrap(font, Theme.styled(message), px + 14, py + 32, pw - 28, Theme.TEXT_SOFT, false);
			super.extractRenderState(graphics, mouseX, mouseY, a);
		}

		@Override
		public void onClose() {
			minecraft.gui.setScreen(background);
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
