package ml.mypals.carpetgui.screen.rulesEditScreen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;
import ml.mypals.carpetgui.CarpetGUIClient;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.screen.ScreenTabBar;
import ml.mypals.carpetgui.screen.ScreenUtils;
import ml.mypals.carpetgui.screen.SettingsPanel;
import ml.mypals.carpetgui.screen.ruleGroup.RuleCommand;
import ml.mypals.carpetgui.screen.ruleGroup.RuleGroup;
import ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader;
import ml.mypals.carpetgui.screen.ruleGroup.RuleGroupScreen;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import ml.mypals.carpetgui.ui.base.BaseOwoScreen;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.TextBoxComponent;
import ml.mypals.carpetgui.ui.component.TextureComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.OverlayContainer;
import ml.mypals.carpetgui.ui.container.ScrollContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIAdapter;
import ml.mypals.carpetgui.ui.core.Positioning;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.util.FocusHandler;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;
//?}
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RulesEditScreen extends BaseOwoScreen<FlowLayout> {
   private static final Logger log = LoggerFactory.getLogger(RulesEditScreen.class);
   public boolean instantAffect;
   private FlowLayout saveDialog;
   private OverlayContainer<FlowLayout> dialogOverlay;
   public double lastRuleListScroll = (double)0.0F;
   // Combined with AND; empty means "all". Static so the selection survives reopening the screen.
   private static final LinkedHashSet<String> activeFilters = new LinkedHashSet();
   private static final int SEARCH_DEBOUNCE_TICKS = 2;
   private static final String MANAGER_FILTER_PREFIX = "manager:";
   private static final String CATEGORY_FILTER_PREFIX = "category:";
   private String lastQuery = "";
   private int searchDebounceTicks = 0;
   private boolean searchDebounceKeepScroll = false;
   private FlowLayout leftPanel;
   private FlowLayout rightPanel;
   private FlowLayout rulesListLayout;
   private FlowLayout categoriesListLayout;
   private LabelComponent currentCategoryLabel;
   private LabelComponent translationHintLabel;
   private TextBoxComponent searchBox;
   private FlowLayout searchHistoryRow;
   private String lastRecordedQuery = "";
   /** Active category tab: 0=functions, 1=gameplay, 2=managers. */
   private int activeCategoryTab = 0;
   private FlowLayout tabFunctions;
   private FlowLayout tabGameplay;
   private FlowLayout tabManagers;
   private final java.util.List<UIComponent> rowsFunctions = new ArrayList<>();
   private final java.util.List<UIComponent> rowsGameplay = new ArrayList<>();
   private final java.util.List<UIComponent> rowsManagers = new ArrayList<>();
   private ScrollContainer<FlowLayout> categoriesScroll;
   private ScrollContainer<FlowLayout> rulesScroll;
   private final Map<String, RuleWidget> ruleWidgets = new HashMap();
   private final Map<RuleData, String> searchIndex = new IdentityHashMap();
   private final Map<String, FlowLayout> categoryRows = new HashMap();
   private final Map<String, LabelComponent> categoryMarks = new HashMap();

   public RulesEditScreen(boolean instantAffect) {
      this.instantAffect = instantAffect;
   }

   protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
      return OwoUIAdapter.<FlowLayout>create(this, UIContainers::verticalFlow);
   }

   protected void build(FlowLayout root) {
      ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.RULES, this::applyPanelWidths);
      // Any click anywhere on the root closes the open preset dropdown (T7).
      root.carpetGUI$mouseDown().subscribe((ml.mypals.carpetgui.ui.event.UIEvents.MouseDown)(ev, btn) -> {
         RuleWidget.closeActiveDropdown();
         return false;
      });
   }

   protected void init() {
      super.init();
      if (this.uiAdapter != null && this.searchBox != null) {
         FocusHandler focusHandler = this.uiAdapter.rootComponent.carpetGUI$focusHandler();
         if (focusHandler != null && focusHandler.focused() == null) {
            focusHandler.focus(this.searchBox, UIComponent.FocusSource.MOUSE_CLICK);
         }
      }
   }

   @Override
   public void tick() {
      super.tick();
      if (this.searchDebounceTicks > 0 && --this.searchDebounceTicks == 0) {
         this.remountRules(this.searchDebounceKeepScroll);
      }
   }

   protected FlowLayout buildMain(FlowLayout root) {
      Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
      ScreenUtils.DialogResult dialogResult = ScreenUtils.createSaveGroupDialog(this::saveModifiedRulesAsGroup, (ingnored) -> {
         ScreenUtils.hideSaveDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
         if (!this.instantAffect) {
            this.instantAffect = true;
            Minecraft.getInstance().setScreenAndShow(new RuleGroupScreen());
         }

      });
      this.saveDialog = dialogResult.dialog();
      this.dialogOverlay = dialogResult.overlay();
      this.leftPanel = UIContainers.verticalFlow(Sizing.fill(100 - CarpetGUIConfigManager.categoryPanelWidth), Sizing.fill(100));
      leftPanel.padding(Insets.of(5));
      FlowLayout searchRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(10));
      searchRow.verticalAlignment(VerticalAlignment.CENTER);
      searchRow.padding(Insets.of(2, 2, 4, 4));
      searchRow.surface(UITheme.inset());
      TextureComponent searchIcon = UIComponents.texture(Identifier.fromNamespaceAndPath("carpetguiplus", "ui/search.png"), 0, 0, 10, 11, 10, 11);
      searchIcon.sizing(Sizing.fixed(10), Sizing.fixed(11));
      searchIcon.carpetGUI$margins(Insets.of(0, 0, 2, 0));
      searchRow.child(searchIcon);
      // FILL sizing resolves against the row's full child space, so icon (fixed 10px) +
      // textbox (fill(100)) overflowed the row by ~12px. Reserve room for icon + gap.
      this.searchBox = UIComponents.textBox(Sizing.fill(97));
      this.searchBox.setMaxLength(100);
      this.searchBox.onChanged().subscribe(this::onSearch);
      this.searchBox.carpetGUI$focusGained().subscribe((FocusGained)(source) -> this.onSearch(this.searchBox.getValue()));
      // History is recorded when the search is "committed" (focus lost,
      // Enter, screen closed, history chip clicked), not on every debounced
      // remount while typing, so half-typed prefixes never enter history.
      this.searchBox.carpetGUI$focusLost().subscribe((FocusLost)() -> this.commitSearchHistory());
      searchRow.child(this.searchBox);
      leftPanel.child(searchRow);
      this.searchHistoryRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      this.searchHistoryRow.verticalAlignment(VerticalAlignment.CENTER);
      this.searchHistoryRow.padding(Insets.of(2, 2, 4, 4));
      leftPanel.child(this.searchHistoryRow);
      this.rebuildSearchHistory();
      this.rulesListLayout = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
      this.rulesScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(82), this.rulesListLayout);
      this.rulesScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
      this.rulesListLayout.cullOutside(this.rulesScroll);
      leftPanel.child(this.rulesScroll);
      // Panel width follows its content (longest category name) instead of a fixed percent.
      this.rightPanel = UIContainers.verticalFlow(Sizing.content(8), Sizing.fill(100));
      rightPanel.padding(Insets.of(5));
      this.currentCategoryLabel = UIComponents.label(Component.literal(""));
      this.currentCategoryLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      this.currentCategoryLabel.carpetGUI$margins(Insets.of(2, 6, 4, 0));
      rightPanel.child(this.currentCategoryLabel);
      this.translationHintLabel = UIComponents.label(Component.literal(""));
      this.translationHintLabel.color(Color.ofArgb(UITheme.WARN_AMBER));
      this.translationHintLabel.carpetGUI$margins(Insets.of(0, 6, 2, 0));
      rightPanel.child(this.translationHintLabel);
      this.categoriesListLayout = UIContainers.verticalFlow(Sizing.fill(98), Sizing.content());
      // Tab strip: functions / gameplay / managers (one page at a time instead of one long list).
      FlowLayout tabStrip = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      tabStrip.carpetGUI$margins(Insets.of(0, 4, 0, 0));
      this.tabFunctions = this.buildTabButton("gui.category.tab.functions", 0);
      this.tabGameplay = this.buildTabButton("gui.category.tab.gameplay", 1);
      this.tabManagers = this.buildTabButton("gui.category.tab.managers", 2);
      tabStrip.child(this.tabFunctions);
      tabStrip.child(this.tabGameplay);
      tabStrip.child(this.tabManagers);
      rightPanel.child(tabStrip);
      this.categoriesScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(100), this.categoriesListLayout);
      this.categoriesScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
      this.categoriesScroll.surface(UITheme.inset());
      this.categoriesScroll.scrollbarThiccness(10);
      rightPanel.child(this.categoriesScroll);
      FlowLayout exportBar = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      exportBar.padding(Insets.of(4, 4, 2, 2));
      exportBar.child(ScreenUtils.btn(Component.translatable("gui.category.export"), Sizing.fill(50), Sizing.content(), this::exportModifiedRules));
      exportBar.child(ScreenUtils.btn(Component.translatable("gui.rulegroups.file"), Sizing.fill(50), Sizing.content(), () ->
              ScreenUtils.openFolder(RuleGroupLoader.GROUPS_DIR)));
      rightPanel.child(exportBar);
      ((FlowLayout)master.getValue()).child(leftPanel);
      ((FlowLayout)master.getValue()).child(rightPanel);
      root.child((UIComponent)master.getKey());
      this.rebuildCategoriesList();
      this.remountRules(false);
      //? if <1.21.9 {
      /*ScreenKeyboardEvents.afterKeyPress(this).register((screen, key, scancode, modifiers) -> {
         if ((modifiers & 2) != 0 && key == 83) {
            ScreenUtils.showSaveGroupDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
         }
      });
      *///?} else {
      ScreenKeyboardEvents.afterKeyPress(this).register((ScreenKeyboardEvents.AfterKeyPress)(screen, key) -> {
         if (key.hasControlDown() && key.key() == InputConstants.KEY_S) {
            ScreenUtils.showSaveGroupDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
         }
      });
      //?}
      return (FlowLayout)master.getKey();
   }

   //? if <1.21.9 {
   /*@Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if ((Screen.hasControlDown() || (modifiers & 2) != 0) && keyCode == 83) {
         ScreenUtils.showSaveGroupDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
         return true;
      }
      // Enter / keypad Enter in the search box commits the query to history.
      if ((keyCode == 257 || keyCode == 335) && this.isSearchFocused()) {
         this.commitSearchHistory();
         return true;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }
   *///?} else {
   @Override
   public boolean keyPressed(KeyEvent input) {
      if (input.hasControlDown() && input.key() == InputConstants.KEY_S) {
         ScreenUtils.showSaveGroupDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
         return true;
      }
      // Enter / keypad Enter in the search box commits the query to history.
      if ((input.key() == InputConstants.KEY_RETURN || input.key() == InputConstants.KEY_NUMPADENTER)
              && this.isSearchFocused()) {
         this.commitSearchHistory();
         return true;
      }
      return super.keyPressed(input);
   }
   //?}

   private static final DateTimeFormatter EXPORT_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

   /** Writes all currently modified rules as an executable command list into the groups folder. */
   private void exportModifiedRules() {
      List<RuleCommand> commands = collectModifiedRuleCommands();
      if (commands.isEmpty()) {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.none").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.none").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))));
            //?}
         }
         return;
      }
      String stamp = LocalDateTime.now().format(EXPORT_STAMP);
      RuleGroup group = new RuleGroup("exported-" + stamp, RuleGroupLoader.GROUPS_DIR.resolve("exported-" + stamp + ".txt"), commands);
      boolean ok = RuleGroupLoader.save(group);
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         Component msg = ok
                 ? Component.translatable("gui.export.done", group.name()).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF)))
                 : Component.translatable("gui.export.failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF)));
         //? if <26.1 {
         /*mc.player.displayClientMessage(msg, true);
         *///?} else {
         mc.player.sendOverlayMessage(msg);
         //?}
      }
      if (ok) {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0F));
      }
   }

   private List<RuleCommand> collectModifiedRuleCommands() {
      return CarpetGUIClient.cachedCompleteRules.values().stream()
              .filter((r) -> !Objects.equals(r.defaultValue, r.value) || CarpetGUIClient.defaultRules.contains(r.name))
              .map((rule) -> {
                 String prefix = rule.isGamerule ? "gamerule" : rule.manager;
                 return new RuleCommand(-1, prefix, rule.name, rule.value, CarpetGUIClient.defaultRules.contains(rule.name), true);
              })
              .toList();
   }

   private void saveModifiedRulesAsGroup(String groupName) {
      List<RuleData> modifiedRules = CarpetGUIClient.cachedCompleteRules.values().stream().filter((r) -> !Objects.equals(r.defaultValue, r.value) || CarpetGUIClient.defaultRules.contains(r.name)).toList();
      if (!modifiedRules.isEmpty()) {
         List<RuleCommand> commands = modifiedRules.stream().map((rule) -> {
            String prefix = rule.isGamerule ? "gamerule" : rule.manager;
            return new RuleCommand(-1, prefix, rule.name, rule.value, CarpetGUIClient.defaultRules.contains(rule.name), true);
         }).toList();
         Path path = RuleGroupLoader.resolveGroupFile(groupName);
         Minecraft mc = Minecraft.getInstance();
         if (path == null) {
            if (mc.player != null) {
               //? if <26.1 {
               /*mc.player.displayClientMessage(Component.translatable("gui.rulegroups.invalid_name").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), true);
               *///?} else {
               mc.player.sendOverlayMessage(Component.translatable("gui.rulegroups.invalid_name").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
               //?}
            }
            return;
         }
         RuleGroup group = new RuleGroup(groupName, path, commands);
         boolean success = RuleGroupLoader.save(group);
         if (success) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.RESPAWN_ANCHOR_CHARGE, 5.0F));
         } else if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.rulegroups.save_failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.rulegroups.save_failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
            //?}
         }

      }
   }

   public void onSearch(String input) {
      if (Objects.equals(input, this.lastQuery)) {
         // Typed and erased back to the applied query: cancel the pending refresh.
         this.searchDebounceTicks = 0;
         return;
      }

      // Debounce so typing (including IME commits) only triggers one rebuild after a short pause.
      // Keep the scroll position while refining a query; start from the top otherwise.
      this.searchDebounceKeepScroll = !input.isEmpty() && !this.lastQuery.isEmpty();
      this.searchDebounceTicks = SEARCH_DEBOUNCE_TICKS;
   }

   /**
    * Records the current search-box text into history. Called only at
    * commit points (focus lost, Enter, screen removed, history chip
    * clicked), never while typing, so intermediate prefixes are not
    * recorded. Repeated commits of the same text are ignored.
    */
   private void commitSearchHistory() {
      if (this.searchBox == null) {
         return;
      }
      String query = this.searchBox.getValue();
      if (query.trim().isEmpty()) {
         this.lastRecordedQuery = "";
         return;
      }
      if (Objects.equals(query, this.lastRecordedQuery)) {
         return;
      }
      this.lastRecordedQuery = query;
      CarpetGUIConfigManager.recordSearchHistory(query);
      this.rebuildSearchHistory();
   }

   private boolean isSearchFocused() {
      return this.uiAdapter != null && this.searchBox != null
              && this.uiAdapter.rootComponent.carpetGUI$focusHandler() != null
              && this.uiAdapter.rootComponent.carpetGUI$focusHandler().focused() == this.searchBox;
   }

   /** Rebuilds the search-history chip row under the search box (click a chip to refill). */
   private void rebuildSearchHistory() {
      if (this.searchHistoryRow == null) {
         return;
      }
      this.searchHistoryRow.clearChildren();
      LabelComponent title = UIComponents.label(Component.translatable("gui.search.history"));
      title.color(Color.ofArgb(UITheme.TEXT_SECONDARY));
      title.carpetGUI$margins(Insets.of(0, 0, 0, 4));
      this.searchHistoryRow.child(title);
      List<String> history = CarpetGUIConfigManager.readSearchHistory();
      if (history.isEmpty()) {
         LabelComponent empty = UIComponents.label(Component.translatable("gui.search.history.empty"));
         empty.color(Color.ofArgb(UITheme.TEXT_MUTED));
         this.searchHistoryRow.child(empty);
         return;
      }
      int shown = 0;
      for (String term : history) {
         if (++shown > 5) {
            break;
         }
         this.searchHistoryRow.child(this.buildSearchHistoryChip(term));
      }
      FlowLayout clear = UIContainers.horizontalFlow(Sizing.content(), Sizing.content());
      clear.padding(Insets.of(2, 2, 5, 5));
      clear.carpetGUI$margins(Insets.of(0, 0, 0, 4));
      clear.verticalAlignment(VerticalAlignment.CENTER);
      clear.carpetGUI$cursorStyle(CursorStyle.HAND);
      LabelComponent clearLabel = UIComponents.label(Component.translatable("gui.search.history.clear"));
      clearLabel.color(Color.ofArgb(UITheme.DANGER));
      clear.child(clearLabel);
      clear.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
         CarpetGUIConfigManager.clearSearchHistory();
         // Remember the text still in the box as "already recorded" so the
         // next commit point (focus lost / screen close) does not instantly
         // re-add the very history the user just cleared.
         this.lastRecordedQuery = this.searchBox == null ? "" : this.searchBox.getValue();
         this.rebuildSearchHistory();
         return true;
      });
      this.searchHistoryRow.child(clear);
   }

   private FlowLayout buildSearchHistoryChip(String term) {
      FlowLayout chip = UIContainers.horizontalFlow(Sizing.content(), Sizing.content());
      chip.padding(Insets.of(2, 2, 5, 5));
      chip.carpetGUI$margins(Insets.of(0, 0, 0, 4));
      chip.verticalAlignment(VerticalAlignment.CENTER);
      chip.carpetGUI$cursorStyle(CursorStyle.HAND);
      chip.surface(UITheme.row().and(Surface.outline(UITheme.BORDER_SUBTLE)));
      String display = term.length() > 14 ? term.substring(0, 14) + "…" : term;
      LabelComponent label = UIComponents.label(Component.literal(display));
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      chip.child(label);
      chip.carpetGUI$tooltip(Component.literal(term));
      chip.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
         this.searchBox.setValue(term);
         // Re-using a history term counts as a fresh search: move it to the
         // front of the history.
         this.commitSearchHistory();
         this.onSearch(term);
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         return true;
      });
      return chip;
   }

   /** Root component for overlays that must escape scroll-container clipping (e.g. dropdown lists). */
   public FlowLayout rootComponent() {
      return this.uiAdapter == null ? null : (FlowLayout) this.uiAdapter.rootComponent;
   }

   public void refreshScreen() {
      this.remountRules(true);
   }

   public boolean isFilterActive(DefaultCategory filter) {
      return activeFilters.contains(filter.getName());
   }

   private void applyPanelWidths() {
      this.leftPanel.sizing(Sizing.fill(100) , Sizing.fill(100)); // left keeps filling; right takes content width
      this.rightPanel.sizing(Sizing.content(8), Sizing.fill(100));
      this.ruleWidgets.values().forEach(RuleWidget::applyInputWidth);
   }

   private void toggleFilter(String name, boolean additive) {
      if (Objects.equals(name, RulesEditScreen.DefaultCategory.ALL.getName())) {
         activeFilters.clear();
      } else if (additive) {
         if (!activeFilters.remove(name)) {
            activeFilters.add(name);
         }
      } else if (activeFilters.size() == 1 && activeFilters.contains(name)) {
         activeFilters.clear();
      } else {
         activeFilters.clear();
         activeFilters.add(name);
      }

      this.updateCategoryHighlights();
      this.remountRules(false);
   }
   private void remountRules(boolean keepScroll) {
      // Rows are about to be replaced; an open dropdown/scrim anchored to the
      // old rows would otherwise linger on the root and block clicks.
      RuleWidget.closeActiveDropdown();
      this.searchDebounceTicks = 0;
      double roffset = this.rulesScroll.scrollOffset();
      int rmax = this.rulesScroll.maxScroll();
      this.lastRuleListScroll = keepScroll && rmax != 0 ? roffset / (double)rmax : (double)0.0F;
      String query = this.searchBox.getValue();
      this.lastQuery = query;
      // No history recording here: remountRules also runs mid-typing (after
      // the short debounce), which used to record half-typed prefixes.
      // commitSearchHistory() handles recording at commit points instead;
      // the prefix coalescing in CarpetGUIConfigManager stays as a safety
      // net for queries committed in stages.
      Predicate<RuleData> visible = this.filterPredicate(query);
      if (!query.isEmpty()) {
         String lowerQuery = query.toLowerCase(Locale.ROOT);
         visible = visible.and((r) -> this.searchIndexFor(r).contains(lowerQuery));
      }

      List<RuleData> rules = CarpetGUIClient.cachedCompleteRules.values().stream().filter(visible).toList();
      this.rebuildRulesList(rules.stream(), query);
      this.updateFilterLabel(query, rules.size());
      this.rulesScroll.scrollTo(this.lastRuleListScroll);
   }

   private Predicate<RuleData> filterPredicate(String query) {
      Set<String> defaults = new HashSet(CarpetGUIClient.defaultRules);
      Set<String> favorites = new HashSet(CarpetGUIClient.favoriteRules);
      Set<String> recent = new HashSet(CarpetGUIClient.recentRules);
      if (activeFilters.isEmpty()) {
         return query.isEmpty() ? predicateFor(RulesEditScreen.DefaultCategory.ALL.getName(), defaults, favorites, recent) : (r) -> true;
      } else {
         Predicate<RuleData> combined = (r) -> true;

         for(String filter : activeFilters) {
            combined = combined.and(predicateFor(filter, defaults, favorites, recent));
         }

         return combined;
      }
   }

   private static Predicate<RuleData> predicateFor(String filter, Set<String> defaults, Set<String> favorites, Set<String> recent) {
      if (filter.startsWith(MANAGER_FILTER_PREFIX)) {
         String manager = filter.substring(MANAGER_FILTER_PREFIX.length());
         return (r) -> manager.equals(r.isGamerule ? "gamerule" : r.manager);
      }

      if (filter.startsWith(CATEGORY_FILTER_PREFIX)) {
         String categoryId = filter.substring(CATEGORY_FILTER_PREFIX.length());
         return (r) -> r.categories.stream().anyMatch((e) -> Objects.equals(e.getKey(), categoryId));
      }

      if (Objects.equals(filter, RulesEditScreen.DefaultCategory.DEFAULT.getName())) {
         return (r) -> defaults.contains(r.name);
      } else if (Objects.equals(filter, RulesEditScreen.DefaultCategory.FAVORITE.getName())) {
         return (r) -> favorites.contains(r.name);
      } else if (Objects.equals(filter, RulesEditScreen.DefaultCategory.RECENT.getName())) {
         return (r) -> recent.contains(r.name);
      } else if (Objects.equals(filter, RulesEditScreen.DefaultCategory.MODIFIED.getName())) {
         return (r) -> !r.defaultValue.equals(r.value);
      } else if (Objects.equals(filter, RulesEditScreen.DefaultCategory.GAMERULES.getName())) {
         return (r) -> !r.categories.isEmpty() && ((String)((Map.Entry)r.categories.get(0)).getKey()).equals("gamerule");
      } else if (Objects.equals(filter, RulesEditScreen.DefaultCategory.ALL.getName())) {
         return (r) -> !r.categories.isEmpty() && !((String)((Map.Entry)r.categories.get(0)).getKey()).equals("gamerule");
      } else {
         return (r) -> r.categories.stream().anyMatch((e) -> Objects.equals(e.getValue(), filter));
      }
   }

   private String searchIndexFor(RuleData rule) {
      return this.searchIndex.computeIfAbsent(rule, (r) -> {
         StringBuilder sb = new StringBuilder(128);
         appendSearchPart(sb, r.name);
         appendSearchPart(sb, r.manager);
         appendSearchPart(sb, r.localName);
         appendSearchPart(sb, r.description);
         appendSearchPart(sb, r.localDescription);
         if (r.categories != null) {
            for(Map.Entry<String, String> entry : r.categories) {
               appendSearchPart(sb, entry.getKey());
               appendSearchPart(sb, entry.getValue());
            }
         }
         return sb.toString();
      });
   }

   private static void appendSearchPart(StringBuilder sb, String part) {
      if (part != null && !part.isEmpty()) {
         sb.append(part.toLowerCase(Locale.ROOT)).append('\n');
      }
   }

   private void updateFilterLabel(String query, int count) {
      MutableComponent text;
      if (activeFilters.isEmpty()) {
         text = query.isEmpty() ? RulesEditScreen.DefaultCategory.getDisplayName(RulesEditScreen.DefaultCategory.ALL.getName()).copy() : Component.translatable("gui.category.searching");
      } else {
         text = Component.literal("");
         boolean first = true;

         for(String filter : activeFilters) {
            if (!first) {
               text.append(" + ");
            }

            text.append(RulesEditScreen.DefaultCategory.getDisplayName(filter));
            first = false;
         }
      }

      // T17: show the count for every state, including plain "全部" (it used to be the
      // only view without a number, which read as inconsistent).
      text.append(" - " + count);

      this.currentCategoryLabel.text(text);
   }

   /**
    * Counts rules whose localized name is still the raw rule id (i.e. no translation was found for
    * the current language) and shows a hint with the list of offenders in the tooltip.
    */
   private void updateTranslationHint() {
      if (this.translationHintLabel == null) {
         return;
      }

      List<String> missing = CarpetGUIClient.cachedCompleteRules.values().stream()
              .filter((r) -> Objects.equals(r.localName, r.name) && r.name.length() > 3)
              .map((r) -> r.manager + ":" + r.name)
              .sorted()
              .toList();

      if (missing.isEmpty()) {
         this.translationHintLabel.text(Component.literal(""));
         this.translationHintLabel.carpetGUI$tooltip(java.util.List.<net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent>of());
         return;
      }

      this.translationHintLabel.text(Component.translatable("gui.translation.missing", missing.size()));
      MutableComponent tip = Component.translatable("gui.translation.missing.tip").append("\n");
      int shown = 0;
      for (String entry : missing) {
         if (++shown > 40) {
            tip.append(Component.literal("… +" + (missing.size() - 40)).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
            break;
         }
         tip.append(Component.literal(entry + "\n").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
      }
      this.translationHintLabel.tooltip(tip);
   }

   private void updateCategoryHighlights() {
      this.categoryRows.forEach((name, row) -> {
         boolean selected = Objects.equals(name, RulesEditScreen.DefaultCategory.ALL.getName()) ? activeFilters.isEmpty() : activeFilters.contains(name);
         row.surface(selected ? UITheme.selected().and(Surface.outline(UITheme.BORDER_ACCENT)) : UITheme.row());
         this.categoryMarks.get(name).text(Component.literal(selected ? "✔" : ""));
      });
   }

   private void rebuildCategoriesList() {
      // Drop filters this server doesn't know, otherwise the list would be stuck empty.
      activeFilters.removeIf((f) -> {
         if (f.startsWith(MANAGER_FILTER_PREFIX)) {
            String manager = f.substring(MANAGER_FILTER_PREFIX.length());
            return CarpetGUIClient.cachedCompleteRules.values().stream()
                  .noneMatch((r) -> manager.equals(r.isGamerule ? "gamerule" : r.manager));
         }
         if (f.startsWith(CATEGORY_FILTER_PREFIX)) {
            String categoryId = f.substring(CATEGORY_FILTER_PREFIX.length());
            return CarpetGUIClient.cachedCompleteRules.values().stream()
                  .noneMatch((r) -> r.categories.stream().anyMatch((e) -> Objects.equals(e.getKey(), categoryId)));
         }
         return !CarpetGUIClient.cachedCategories.contains(f);
      });
      this.categoryRows.clear();
      this.categoryMarks.clear();
      this.updateTranslationHint();
      // Build the three tab pages; only the active one is displayed (crowded single list -> tabs).
      this.rowsFunctions.clear();
      this.rowsGameplay.clear();
      this.rowsManagers.clear();

      // Page 1 "functions": ALL / DEFAULT / GAMERULES / FAVORITE / RECENT / MODIFIED
      CarpetGUIClient.cachedCategories.forEach((c) -> this.rowsFunctions.add(this.buildCategoryRow(c)));

      // Page 2 "gameplay": carpet's official rule categories (survival/creative/tnt/...)
      java.util.LinkedHashMap<String, String> officialCategories = new java.util.LinkedHashMap<>();
      for(RuleData r : CarpetGUIClient.cachedCompleteRules.values()) {
         for(Map.Entry<String, String> e : r.categories) {
            if ("gamerule".equals(e.getKey()) || "unkown".equals(e.getKey())) {
               continue;
            }
            officialCategories.putIfAbsent(e.getKey(), e.getValue());
         }
      }
      officialCategories.forEach((id, displayName) -> this.rowsGameplay.add(this.buildOfficialCategoryRow(CATEGORY_FILTER_PREFIX + id, displayName)));

      // Page 3 "managers": one row per rule source mod
      java.util.Set<String> managers = new java.util.TreeSet<>();
      CarpetGUIClient.cachedCompleteRules.values().forEach((r) -> managers.add(r.isGamerule ? "gamerule" : r.manager));
      managers.removeIf(Objects::isNull);
      managers.forEach((m) -> this.rowsManagers.add(this.buildCategoryRow(MANAGER_FILTER_PREFIX + m)));

      this.applyCategoryTab();
      this.updateCategoryHighlights();
   }

   /** Shows only the active tab's rows and recolors the tab strip. */
   private void applyCategoryTab() {
      RuleWidget.closeActiveDropdown();
      java.util.List<UIComponent> rows = this.activeCategoryTab == 1 ? this.rowsGameplay
              : this.activeCategoryTab == 2 ? this.rowsManagers : this.rowsFunctions;
      this.categoriesListLayout.clearChildren();
      this.categoriesListLayout.children(new ArrayList<>(rows));
      this.refreshTabStrip();
   }

   private void refreshTabStrip() {
      this.setTabActive(this.tabFunctions, this.activeCategoryTab == 0);
      this.setTabActive(this.tabGameplay, this.activeCategoryTab == 1);
      this.setTabActive(this.tabManagers, this.activeCategoryTab == 2);
   }

   private void setTabActive(FlowLayout tab, boolean active) {
      if (tab == null) {
         return;
      }
      tab.surface(active ? UITheme.selected().and(Surface.outline(UITheme.BORDER_ACCENT)) : UITheme.row());
   }

   private void switchCategoryTab(int index) {
      if (this.activeCategoryTab == index) {
         return;
      }
      this.activeCategoryTab = index;
      this.applyCategoryTab();
      Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
   }

   private FlowLayout buildTabButton(String labelKey, int index) {
      FlowLayout tab = UIContainers.horizontalFlow(Sizing.content(), Sizing.content());
      tab.padding(Insets.of(3, 3, 6, 6));
      tab.verticalAlignment(VerticalAlignment.CENTER);
      tab.carpetGUI$cursorStyle(CursorStyle.HAND);
      LabelComponent label = UIComponents.label(Component.translatable(labelKey));
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      tab.child(label);
      tab.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
         this.switchCategoryTab(index);
         return true;
      });
      return tab;
   }

   private void rebuildRulesList(Stream<RuleData> stream, String query) {
      Comparator<RuleData> order = activeFilters.contains(RulesEditScreen.DefaultCategory.RECENT.getName()) ? Comparator.comparingInt((rule) -> {
         int index = CarpetGUIClient.recentRules.indexOf(rule.name);
         return index < 0 ? Integer.MAX_VALUE : index;
      }) : Comparator.comparingInt((rule) -> {
         return rule.name.isEmpty() ? 0 : Character.toLowerCase(rule.name.charAt(0));
      });
      List<UIComponent> rows = stream.sorted(order).map((r) -> {
         RuleWidget widget = this.getRuleWidget(r);
         widget.applyQuery(query);
         return (UIComponent)widget.getRow();
      }).toList();
      this.rulesListLayout.replaceChildren(rows);
   }

   private RuleWidget getRuleWidget(RuleData rule) {
      // Same rule name under different managers must not share a widget.
      String key = (rule.isGamerule ? "gamerule" : String.valueOf(rule.manager)) + "\u0000" + rule.name;
      RuleWidget widget = this.ruleWidgets.get(key);
      if (widget == null || widget.getRuleData() != rule) {
         widget = new RuleWidget(rule, this);
         this.ruleWidgets.put(key, widget);
      }

      return widget;
   }

   private FlowLayout buildOfficialCategoryRow(String filterKey, String displayName) {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(22));
      row.padding(Insets.of(4, 4, 6, 6));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.carpetGUI$cursorStyle(CursorStyle.HAND);
      LabelComponent label = UIComponents.label(Component.literal(displayName));
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      row.child(label);
      LabelComponent mark = UIComponents.label(Component.literal(""));
      mark.color(Color.ofArgb(UITheme.ACCENT));
      mark.carpetGUI$positioning(Positioning.relative(100, 50));
      row.child(mark);
      row.carpetGUI$tooltip(Component.literal(filterKey.substring(CATEGORY_FILTER_PREFIX.length())));
      this.categoryRows.put(filterKey, row);
      this.categoryMarks.put(filterKey, mark);
      row.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         boolean additive = ScreenUtils.isKeyDown(340) || ScreenUtils.isKeyDown(344) || ScreenUtils.isKeyDown(341) || ScreenUtils.isKeyDown(345);
         this.toggleFilter(filterKey, additive);
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         return true;
      });
      return row;
   }

   private FlowLayout buildCategoryRow(String name) {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(22));
      row.padding(Insets.of(4, 4, 6, 6));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.carpetGUI$cursorStyle(CursorStyle.HAND);
      LabelComponent label = UIComponents.label(RulesEditScreen.DefaultCategory.getDisplayName(name));
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      row.child(label);
      LabelComponent mark = UIComponents.label(Component.literal(""));
      mark.color(Color.ofArgb(UITheme.ACCENT));
      mark.carpetGUI$positioning(Positioning.relative(100, 50));
      row.child(mark);
      row.carpetGUI$tooltip(Component.translatable("gui.category.multiselect_hint"));
      this.categoryRows.put(name, row);
      this.categoryMarks.put(name, mark);
      row.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         boolean additive = ScreenUtils.isKeyDown(340) || ScreenUtils.isKeyDown(344) || ScreenUtils.isKeyDown(341) || ScreenUtils.isKeyDown(345);
         this.toggleFilter(name, additive);
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         return true;
      });
      return row;
   }

   public static boolean matchesRule(List<String> parts, String input) {
      if (input != null && !input.isEmpty() && parts != null && !parts.isEmpty()) {
         String lower = input.toLowerCase();

         for(String part : parts) {
            if (part.toLowerCase().contains(lower) || part.contains(input)) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   @Override
   public void removed() {
      // Closing / tab-switching away commits the current query even if the
      // search box never lost focus first. (onClose is not used for this:
      // it can show the save dialog and keep the screen open.)
      this.commitSearchHistory();
      RuleWidget.closeActiveDropdown();
      super.removed();
   }

   public void onClose() {
      RuleWidget.closeActiveDropdown();
      if (SettingsPanel.isOpen((FlowLayout)this.uiAdapter.rootComponent)) {
         SettingsPanel.close();
      } else if (!this.instantAffect) {
         ScreenUtils.showSaveGroupDialog((FlowLayout)this.uiAdapter.rootComponent, this.dialogOverlay);
      } else {
         super.onClose();
      }

   }

   public static enum DefaultCategory {
      ALL("all"),
      DEFAULT("default"),
      GAMERULES("gamerules"),
      FAVORITE("favorite"),
      RECENT("recent"),
      MODIFIED("modified");

      private final String name;

      private DefaultCategory(String name) {
         this.name = name;
      }

      public String getName() {
         return this.name;
      }

      public static Component getDisplayName(String name) {
         if (name == null) {
            return Component.literal("");
         }
         for(DefaultCategory df : values()) {
            if (df.getName().equals(name)) {
               return Component.translatable("gui.category." + name);
            }
         }
         // Filter keys are internal ("manager:carpet", "category:survival");
         // never show them raw in the label or the category list.
         if (name.startsWith(MANAGER_FILTER_PREFIX)) {
            String manager = name.substring(MANAGER_FILTER_PREFIX.length());
            if ("gamerule".equals(manager)) {
               return Component.translatable("gui.category.gamerules");
            }
            if ("carpet".equals(manager)) {
               return Component.literal("Carpet");
            }
            return Component.literal(prettifyId(manager));
         }
         if (name.startsWith(CATEGORY_FILTER_PREFIX)) {
            String categoryId = name.substring(CATEGORY_FILTER_PREFIX.length());
            for (RuleData rule : CarpetGUIClient.cachedCompleteRules.values()) {
               for (Map.Entry<String, String> entry : rule.categories) {
                  if (categoryId.equals(entry.getKey()) && entry.getValue() != null && !entry.getValue().isEmpty()) {
                     return Component.literal(entry.getValue());
                  }
               }
            }
            return Component.literal(prettifyId(categoryId));
         }
         // Cached category display names are already human-readable; a missing
         // translation key renders as the key itself, which is the same text.
         return Component.translatable(name);
      }

      private static String prettifyId(String id) {
         if (id == null || id.isEmpty()) {
            return "";
         }
         String spaced = id.replace('_', ' ').replace('-', ' ').trim();
         return spaced.isEmpty() ? id
               : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
      }
   }
}
