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
   private TextBoxComponent searchBox;
   private FlowLayout searchRow;
   private FlowLayout searchDropdown;
   private FlowLayout searchScrim;
   private final List<FlowLayout> dropdownRows = new ArrayList<>();
   private final List<Runnable> dropdownActions = new ArrayList<>();
   private int dropdownSel = -1;
   private boolean suppressDropdown = false;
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
   private final Map<UIComponent, Integer> categoryRowWidths = new HashMap();
   // Responsive layout state, recomputed from the shared ScreenUtils breakpoints.
   private boolean narrowMode = false;
   private int sidePanelWidth = 170;
   private int mainPanelWidth = 400;
   private int searchHistoryHeight = 0;
   private int lastAppliedWindowW = -1;
   private String lastFilterQuery = "";
   private int lastFilterCount = 0;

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
      if (this.leftPanel != null) {
         this.applyPanelWidths();
      }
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

   /** Recomputes panel widths from the shared breakpoints (narrow = single column). */
   private void computePanelWidths() {
      int windowW = Math.max(240, ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width)));
      this.narrowMode = ScreenUtils.isNarrow(ScreenUtils.virtualWidth(this.width)) || ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)) <= 0;
      this.sidePanelWidth = this.narrowMode ? 0 : Math.max(120, ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)));
      this.mainPanelWidth = this.narrowMode ? windowW - 4 : Math.max(220, windowW - this.sidePanelWidth - 10);
      if (!this.narrowMode && this.mainPanelWidth + this.sidePanelWidth > windowW) {
         this.sidePanelWidth = Math.max(110, windowW - this.mainPanelWidth);
      }
   }

   private int contentHeight() {
      return Math.max(140, ScreenUtils.contentHeight(ScreenUtils.virtualHeight(this.height)));
   }

   /** Width of the category column (full width in narrow single-column mode). */
   private int sideBudget() {
      return this.narrowMode ? this.mainPanelWidth : this.sidePanelWidth;
   }

   private String truncated(String text, int budget) {
      return ScreenUtils.truncateWithEllipsis(text == null ? "" : text,
            Minecraft.getInstance().font, Math.max(24, budget));
   }

   private int rulesScrollHeight() {
      int panelH = this.narrowMode ? this.contentHeight() - 125 : this.contentHeight();
      // Panel padding/gaps + search row (26) + history + export bar (24)
      // pinned under the rule list.
      return Math.max(60, panelH - 16 - 26 - this.searchHistoryHeight - 4);
   }

   /** Rounded pill button (mockup-C style, neutral acrylic + blue hover). */
   private FlowLayout pillButton(String labelKey, int labelBudget, Sizing width, Runnable action) {
      FlowLayout btn = UIContainers.horizontalFlow(width, Sizing.fixed(22));
      btn.verticalAlignment(VerticalAlignment.CENTER);
      btn.horizontalAlignment(HorizontalAlignment.CENTER);
      btn.padding(Insets.horizontal(8));
      btn.carpetGUI$cursorStyle(CursorStyle.HAND);
      btn.surface(Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 11, false));
      LabelComponent label = UIComponents.label(Component.literal(
            this.truncated(Component.translatable(labelKey).getString(), labelBudget)));
      label.maxWidth(labelBudget);
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      btn.child(label);
      btn.carpetGUI$tooltip(Component.translatable(labelKey));
      btn.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> btn.surface(
            Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 11, true)));
      btn.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> btn.surface(
            Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 11, false)));
      btn.carpetGUI$mouseDown().subscribe((MouseDown)(ev, b) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         action.run();
         return true;
      });
      return btn;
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
      this.computePanelWidths();
      this.lastAppliedWindowW = ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width));
      this.leftPanel = UIContainers.verticalFlow(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.mainPanelWidth),
            this.narrowMode ? Sizing.fixed(Math.max(120, this.contentHeight() - 125)) : Sizing.fill(100));
      leftPanel.padding(Insets.of(8));
      leftPanel.gap(4);
      leftPanel.surface(UITheme.panel());
      this.searchRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(26));
      this.searchRow.verticalAlignment(VerticalAlignment.CENTER);
      this.searchRow.padding(Insets.of(3, 3, 8, 8));
      this.searchRow.surface(Surface.acrylic(UITheme.BG_INSET, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 13, false));
      TextureComponent searchIcon = UIComponents.texture(Identifier.fromNamespaceAndPath("carpetguiplus", "ui/search.png"), 0, 0, 10, 11, 10, 11);
      searchIcon.sizing(Sizing.fixed(10), Sizing.fixed(11));
      searchIcon.carpetGUI$margins(Insets.of(0, 0, 2, 0));
      this.searchRow.child(searchIcon);
      // Fixed width reserving room for the icon + paddings, so the box always
      // fits its row at any window width (recomputed in applyPanelWidths).
      this.searchBox = UIComponents.textBox(Sizing.fixed(Math.max(80, this.mainPanelWidth - 52)));
      this.searchBox.setMaxLength(100);
      this.searchBox.onChanged().subscribe(this::onSearch);
      this.searchBox.carpetGUI$focusGained().subscribe((FocusGained)(source) -> { this.updateSearchDropdown(); });
      // History is recorded when the search is "committed" (focus lost,
      // Enter, screen closed, history chip clicked), not on every debounced
      // remount while typing, so half-typed prefixes never enter history.
      this.searchBox.carpetGUI$focusLost().subscribe((FocusLost)() -> this.commitSearchHistory());
      this.searchRow.child(this.searchBox);
      leftPanel.child(this.searchRow);
      this.rulesListLayout = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
      this.rulesScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fixed(this.rulesScrollHeight()), this.rulesListLayout);
      this.rulesScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.SCROLLBAR_THUMB)));
      this.rulesListLayout.cullOutside(this.rulesScroll);
      leftPanel.child(this.rulesScroll);
      // Category side panel: fixed breakpoint width (compact 150, regular
      // 170-260); in narrow mode it becomes the full-width strip on top.
      this.rightPanel = UIContainers.verticalFlow(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.sidePanelWidth),
            this.narrowMode ? Sizing.content() : Sizing.fill(100));
      rightPanel.padding(Insets.of(8));
      rightPanel.gap(4);
      rightPanel.surface(UITheme.panel());
      this.currentCategoryLabel = UIComponents.label(Component.literal(""));
      this.currentCategoryLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      this.currentCategoryLabel.carpetGUI$margins(Insets.of(2, 6, 4, 0));
      rightPanel.child(this.currentCategoryLabel);
      this.categoriesListLayout = UIContainers.verticalFlow(Sizing.fill(98), Sizing.content());
      this.categoriesListLayout.gap(4);
      this.categoriesListLayout.padding(Insets.of(4));
      // Tab strip: functions / gameplay / managers (one page at a time instead of one long list).
      FlowLayout tabStrip = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      tabStrip.gap(4);
      tabStrip.carpetGUI$margins(Insets.of(0, 4, 0, 0));
      this.tabFunctions = this.buildTabButton("gui.category.tab.functions", 0);
      this.tabGameplay = this.buildTabButton("gui.category.tab.gameplay", 1);
      this.tabManagers = this.buildTabButton("gui.category.tab.managers", 2);
      tabStrip.child(this.tabFunctions);
      tabStrip.child(this.tabGameplay);
      tabStrip.child(this.tabManagers);
      rightPanel.child(tabStrip);
      this.categoriesScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100),
            this.narrowMode ? Sizing.fixed(52) : Sizing.fixed(Math.max(60, this.contentHeight() - 70)),
            this.categoriesListLayout);
      this.categoriesScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.SCROLLBAR_THUMB)));
      this.categoriesScroll.surface(UITheme.inset());
      this.categoriesScroll.scrollbarThiccness(3);
      rightPanel.child(this.categoriesScroll);
      // Narrow: single column, category strip folded on top of the rule list.
      // Otherwise: rule list + category side panel side by side.
      FlowLayout body = this.narrowMode
            ? UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100))
            : UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
      body.gap(6);
      body.padding(Insets.of(2));
      if (this.narrowMode) {
         body.child(rightPanel);
         body.child(leftPanel);
      } else {
         body.child(leftPanel);
         body.child(rightPanel);
      }
      ((FlowLayout)master.getValue()).child(body);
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
      if (this.handleDropdownKey(keyCode)) {
         return true;
      }
      // Enter / keypad Enter in the search box commits the query to history.
      if ((keyCode == 257 || keyCode == 335) && this.isSearchFocused()) {
         this.commitSearchHistory();
         this.closeSearchDropdown();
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
      if (this.handleDropdownKey(input.key())) {
         return true;
      }
      // Enter / keypad Enter in the search box commits the query to history.
      if ((input.key() == InputConstants.KEY_RETURN || input.key() == InputConstants.KEY_NUMPADENTER)
              && this.isSearchFocused()) {
         this.commitSearchHistory();
         this.closeSearchDropdown();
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
      this.updateSearchDropdown();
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
   }

   private boolean isSearchFocused() {
      return this.uiAdapter != null && this.searchBox != null
              && this.uiAdapter.rootComponent.carpetGUI$focusHandler() != null
              && this.uiAdapter.rootComponent.carpetGUI$focusHandler().focused() == this.searchBox;
   }

   /** Dropdown under the search box: history when empty, matching rules while typing. */
   private void updateSearchDropdown() {
      if (this.suppressDropdown || this.searchBox == null || this.uiAdapter == null || !this.isSearchFocused()) {
         return;
      }
      String query = this.searchBox.getValue() == null ? "" : this.searchBox.getValue().trim();
      List<String> labels = new ArrayList<>();
      List<Runnable> actions = new ArrayList<>();
      if (query.isEmpty()) {
         List<String> history = CarpetGUIConfigManager.readSearchHistory();
         for (String term : history) {
            if (labels.size() >= 8) break;
            labels.add(term);
            actions.add(() -> this.pickSearch(term));
         }
         if (!history.isEmpty()) {
            labels.add(Component.translatable("gui.search.history.clear").getString());
            actions.add(() -> {
               CarpetGUIConfigManager.clearSearchHistory();
               this.lastRecordedQuery = this.searchBox.getValue();
               this.updateSearchDropdown();
            });
         }
      } else {
         String lower = query.toLowerCase(Locale.ROOT);
         List<RuleData> matches = CarpetGUIClient.cachedCompleteRules.values().stream()
               .filter(r -> this.searchIndexFor(r).contains(lower))
               .sorted(Comparator.comparingInt((RuleData r) -> {
                  String n = r.name == null ? "" : r.name.toLowerCase(Locale.ROOT);
                  String l = r.localName == null ? "" : r.localName.toLowerCase(Locale.ROOT);
                  if (n.startsWith(lower) || l.startsWith(lower)) return 0;
                  if (n.contains(lower) || l.contains(lower)) return 1;
                  return 2;
               }).thenComparing(r -> r.name == null ? "" : r.name.toLowerCase(Locale.ROOT)))
               .limit(8).toList();
         for (RuleData r : matches) {
            String local = r.localName == null || r.localName.isEmpty() || r.localName.equals(r.name)
                  ? r.name : r.localName + " (" + r.name + ")";
            labels.add(local);
            String pick = r.name;
            actions.add(() -> this.pickSearch(pick));
         }
      }
      if (labels.isEmpty()) {
         this.closeSearchDropdown();
         return;
      }
      this.showSearchDropdown(labels, actions);
   }

   private void pickSearch(String term) {
      this.suppressDropdown = true;
      this.closeSearchDropdown();
      this.lastRecordedQuery = "";
      this.searchBox.setValue(term);
      this.commitSearchHistory();
      this.onSearch(term);
      this.searchDebounceTicks = 0;
      this.remountRules(false);
      this.suppressDropdown = false;
      Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
   }

   private void showSearchDropdown(List<String> labels, List<Runnable> actions) {
      FlowLayout root = this.rootComponent();
      if (root == null || this.searchRow == null) return;
      this.closeSearchDropdown();
      this.dropdownActions.clear();
      this.dropdownActions.addAll(actions);
      this.dropdownRows.clear();
      this.dropdownSel = -1;
      FlowLayout dropdown = UIContainers.verticalFlow(Sizing.fixed(Math.max(160, this.searchRow.carpetGUI$fullSize().width())), Sizing.content());
      dropdown.padding(Insets.of(4));
      dropdown.gap(2);
      dropdown.surface(Surface.acrylic(UITheme.BG_FLYOUT, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 8, true));
      int budget = Math.max(80, this.searchRow.carpetGUI$fullSize().width() - 24);
      for (int i = 0; i < labels.size(); i++) {
         int idx = i;
         FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
         row.verticalAlignment(VerticalAlignment.CENTER);
         row.padding(Insets.of(0, 0, 8, 8));
         row.carpetGUI$cursorStyle(CursorStyle.HAND);
         LabelComponent label = UIComponents.label(Component.literal(this.truncated(labels.get(i), budget)));
         label.maxWidth(budget);
         label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
         row.child(label);
         row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> this.highlightDropdown(idx));
         row.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
            this.dropdownActions.get(idx).run();
            return true;
         });
         this.dropdownRows.add(row);
         dropdown.child(row);
      }
      FlowLayout scrim = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100));
      scrim.surface(Surface.BLANK);
      scrim.carpetGUI$positioning(Positioning.absolute(0, 0));
      scrim.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
         this.closeSearchDropdown();
         return true;
      });
      dropdown.carpetGUI$positioning(Positioning.absolute(
            this.searchRow.carpetGUI$x(),
            this.searchRow.carpetGUI$y() + this.searchRow.carpetGUI$fullSize().height() + 2));
      root.child(scrim);
      root.child(dropdown);
      this.searchScrim = scrim;
      this.searchDropdown = dropdown;
   }

   private void highlightDropdown(int idx) {
      this.dropdownSel = idx;
      for (int i = 0; i < this.dropdownRows.size(); i++) {
         this.dropdownRows.get(i).surface(i == idx
               ? Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false)
               : Surface.BLANK);
      }
   }

   private void closeSearchDropdown() {
      if (this.searchDropdown != null && this.searchDropdown.carpetGUI$parent() != null) {
         this.searchDropdown.carpetGUI$parent().removeChild(this.searchDropdown);
      }
      if (this.searchScrim != null && this.searchScrim.carpetGUI$parent() != null) {
         this.searchScrim.carpetGUI$parent().removeChild(this.searchScrim);
      }
      this.searchDropdown = null;
      this.searchScrim = null;
      this.dropdownSel = -1;
   }

   private boolean handleDropdownKey(int keyCode) {
      if (this.searchDropdown == null || !this.isSearchFocused()) return false;
      if (keyCode == 256) { this.closeSearchDropdown(); return true; }
      if (keyCode == 264 && !this.dropdownRows.isEmpty()) {
         this.highlightDropdown(Math.min(this.dropdownRows.size() - 1, this.dropdownSel + 1));
         return true;
      }
      if (keyCode == 265 && !this.dropdownRows.isEmpty()) {
         this.highlightDropdown(Math.max(0, this.dropdownSel - 1));
         return true;
      }
      if ((keyCode == 257 || keyCode == 335) && this.dropdownSel >= 0
            && this.dropdownSel < this.dropdownActions.size()) {
         this.dropdownActions.get(this.dropdownSel).run();
         return true;
      }
      return false;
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

   /**
    * Re-applies breakpoint widths after the settings slider / a resize.
    * Structural mode (narrow single column vs two columns) is chosen at
    * build time; within a mode every fixed width follows the new window.
    */
   private void applyPanelWidths() {
      if (this.leftPanel == null || this.rightPanel == null) {
         return;
      }
      int windowW = ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width));
      if (windowW == this.lastAppliedWindowW) {
         return;
      }
      this.lastAppliedWindowW = windowW;
      boolean wasNarrow = this.narrowMode;
      this.computePanelWidths();
      this.narrowMode = wasNarrow;
      if (this.narrowMode) {
         this.leftPanel.sizing(Sizing.fill(100), Sizing.fixed(Math.max(120, this.contentHeight() - 125)));
         this.rightPanel.sizing(Sizing.fill(100), Sizing.content());
      } else {
         this.leftPanel.sizing(Sizing.fixed(this.mainPanelWidth), Sizing.fill(100));
         this.rightPanel.sizing(Sizing.fixed(this.sidePanelWidth), Sizing.fill(100));
      }
      if (this.searchBox != null) {
         this.searchBox.carpetGUI$horizontalSizing(Sizing.fixed(Math.max(80, this.mainPanelWidth - 52)));
      }
      if (this.rulesScroll != null) {
         this.rulesScroll.sizing(Sizing.fill(100), Sizing.fixed(this.rulesScrollHeight()));
      }
      if (this.categoriesScroll != null && !this.narrowMode) {
         this.categoriesScroll.sizing(Sizing.fill(100), Sizing.fixed(Math.max(60, this.contentHeight() - 70)));
      }
      this.updateFilterLabel(this.lastFilterQuery, this.lastFilterCount);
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
      this.lastFilterQuery = query;
      this.lastFilterCount = count;
      String full = text.getString();
      this.currentCategoryLabel.text(Component.literal(this.truncated(full, this.sideBudget() - 16)));
      this.currentCategoryLabel.maxWidth(Math.max(40, this.sideBudget() - 16));
      this.currentCategoryLabel.carpetGUI$tooltip(Component.literal(full));
   }

   private static Surface categoryCard(boolean selected, boolean hover) {
      if (selected) {
         return Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 7, true);
      }
      return Surface.acrylic(hover ? UITheme.BG_HOVER : UITheme.BG_ROW,
            UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 7, false);
   }

   private boolean isCategorySelected(String name) {
      return Objects.equals(name, RulesEditScreen.DefaultCategory.ALL.getName())
            ? activeFilters.isEmpty() : activeFilters.contains(name);
   }

   private void updateCategoryHighlights() {
      this.categoryRows.forEach((name, row) -> {
         boolean selected = this.isCategorySelected(name);
         row.surface(categoryCard(selected, false));
         this.categoryMarks.get(name).text(Component.literal(selected ? "✔" : ""));
         for (UIComponent child : row.children()) {
            if (child instanceof LabelComponent label && child != this.categoryMarks.get(name)) {
               label.color(Color.ofArgb(selected ? UITheme.TEXT_PRIMARY : UITheme.TEXT_SECONDARY));
               label.shadow(selected);
            }
         }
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
      if (this.narrowMode) {
         // Folded strip: category chips packed into lines inside the short
         // top scroll area; every category stays reachable by scrolling.
         int budget = Math.max(140, this.mainPanelWidth - 24);
         int lineW = 0;
         FlowLayout line = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
         line.gap(4);
         for (UIComponent row : rows) {
            int w = this.categoryRowWidths.getOrDefault(row, 80);
            if (lineW > 0 && lineW + w > budget) {
               this.categoriesListLayout.child(line);
               line = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
               line.gap(4);
               lineW = 0;
            }
            line.child(row);
            lineW += w + 4;
         }
         this.categoriesListLayout.child(line);
      } else {
         this.categoriesListLayout.children(new ArrayList<>(rows));
      }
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
      tab.surface(active
            ? Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 9, true)
            : Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 9, false));
      for (UIComponent child : tab.children()) {
         if (child instanceof LabelComponent label) {
            label.color(Color.ofArgb(active ? UITheme.TEXT_PRIMARY : UITheme.TEXT_MUTED));
            label.shadow(active);
         }
      }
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
      // Three equal shares of the side column (full width when narrow).
      FlowLayout tab = UIContainers.horizontalFlow(Sizing.fill(33), Sizing.content());
      tab.padding(Insets.of(3, 3, 4, 4));
      tab.verticalAlignment(VerticalAlignment.CENTER);
      tab.horizontalAlignment(HorizontalAlignment.CENTER);
      tab.carpetGUI$cursorStyle(CursorStyle.HAND);
      int budget = Math.max(30, this.sideBudget() / 3 - 10);
      LabelComponent label = UIComponents.label(Component.literal(
            this.truncated(Component.translatable(labelKey).getString(), budget)));
      label.maxWidth(budget);
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      tab.carpetGUI$tooltip(Component.translatable(labelKey));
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

   /**
    * Category row shell: full-width list row normally, fixed-width chip in
    * narrow mode (packed into lines by applyCategoryTab). Widths are
    * recorded for the packing pass.
    */
   private FlowLayout newCategoryRow(String displayName) {
      int chipW = Math.max(56, Math.min(150,
            Minecraft.getInstance().font.width(displayName) + 30));
      FlowLayout row = UIContainers.horizontalFlow(
            this.narrowMode ? Sizing.fixed(chipW) : Sizing.fill(100), Sizing.fixed(26));
      row.padding(Insets.of(5, 5, 8, 8));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.carpetGUI$cursorStyle(CursorStyle.HAND);
      this.categoryRowWidths.put(row, chipW);
      return row;
   }

   private int categoryLabelBudget(String displayName) {
      if (this.narrowMode) {
         return Math.max(36, Math.min(150, Minecraft.getInstance().font.width(displayName) + 30) - 28);
      }
      // Side width minus padding, check mark and the scrollbar.
      return Math.max(40, this.sidePanelWidth - 38);
   }

   private String categoryLabelText(String displayName) {
      return this.truncated(displayName, this.categoryLabelBudget(displayName));
   }

   private FlowLayout buildOfficialCategoryRow(String filterKey, String displayName) {
      FlowLayout row = this.newCategoryRow(displayName);
      LabelComponent label = UIComponents.label(Component.literal(this.categoryLabelText(displayName)));
      label.maxWidth(this.categoryLabelBudget(displayName));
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
      row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
         if (!this.isCategorySelected(filterKey)) row.surface(categoryCard(false, true));
      });
      row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> this.updateCategoryHighlights());
      return row;
   }

   private FlowLayout buildCategoryRow(String name) {
      String displayName = RulesEditScreen.DefaultCategory.getDisplayName(name).getString();
      FlowLayout row = this.newCategoryRow(displayName);
      LabelComponent label = UIComponents.label(Component.literal(this.categoryLabelText(displayName)));
      label.maxWidth(this.categoryLabelBudget(displayName));
      label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      row.carpetGUI$tooltip(Component.literal(displayName));
      row.child(label);
      LabelComponent mark = UIComponents.label(Component.literal(""));
      mark.color(Color.ofArgb(UITheme.ACCENT));
      mark.carpetGUI$positioning(Positioning.relative(100, 50));
      row.child(mark);
      row.carpetGUI$tooltip(Component.literal(displayName + "\n")
            .append(Component.translatable("gui.category.multiselect_hint")));
      this.categoryRows.put(name, row);
      this.categoryMarks.put(name, mark);
      row.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         boolean additive = ScreenUtils.isKeyDown(340) || ScreenUtils.isKeyDown(344) || ScreenUtils.isKeyDown(341) || ScreenUtils.isKeyDown(345);
         this.toggleFilter(name, additive);
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         return true;
      });
      row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
         if (!this.isCategorySelected(name)) row.surface(categoryCard(false, true));
      });
      row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> this.updateCategoryHighlights());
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
      this.closeSearchDropdown();
      RuleWidget.closeActiveDropdown();
      super.removed();
   }

   public void onClose() {
      this.closeSearchDropdown();
      RuleWidget.closeActiveDropdown();
      if (!this.instantAffect) {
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
