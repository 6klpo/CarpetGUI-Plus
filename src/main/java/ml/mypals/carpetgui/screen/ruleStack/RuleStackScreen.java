package ml.mypals.carpetgui.screen.ruleStack;

import ml.mypals.carpetgui.ui.theme.UITheme;
import com.mojang.blaze3d.platform.InputConstants;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import ml.mypals.carpetgui.CarpetGUIClient;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import ml.mypals.carpetgui.network.client.RequestRuleStackPayload;
import ml.mypals.carpetgui.network.server.RuleStackSyncPayload;
import ml.mypals.carpetgui.ruleStack.RuleHistoryEntry;
import ml.mypals.carpetgui.screen.ScreenTabBar;
import ml.mypals.carpetgui.screen.ScreenUtils;
import ml.mypals.carpetgui.ui.base.BaseOwoScreen;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.TextBoxComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.ScrollContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIAdapter;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.NotNull;

public class RuleStackScreen extends BaseOwoScreen<FlowLayout> {
   private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
   private static final DateTimeFormatter HISTORY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
   /** History cards built per page; the rest load on demand so a huge history cannot stall opening the page. */
   private static final int HISTORY_PAGE_SIZE = 100;
   public static RuleStackScreen INSTANCE = null;
   private Integer selectedLayerId = null;
   /** True while the left pane shows the full append-only history (the default view). */
   private boolean historyView = true;
   /** History entries of the current sync, newest first. */
   private List<HistoryView> currentHistory = List.of();
   private int historyRendered = 0;
   private FlowLayout historyMoreButton = null;
   /** Seq of the history entry clicked as rollback target, if any. */
   private Long selectedHistorySeq = null;
   /** Rendered history cards by seq, so selection highlight updates in place. */
   private final java.util.Map<Long, FlowLayout> historyCards = new java.util.HashMap<>();
   private FlowLayout historySelectionBar = null;
   /** Two-step confirm for multi-layer rollback: first click arms, second runs. */
   private boolean rollbackArmed = false;
   private int pendingRefreshTicks = 0;
   private PrefabPanel prefabPanel;
   private LabelComponent prefabNameLabel;
   private FlowLayout prefabDynamic;
   private FlowLayout timelineLayout;
   private FlowLayout changesLayout;
   /** True while the changes pane shows the pending (uncommitted) view. */
   private boolean pendingView = false;
   /** ruleKeys that are still pending (uncommitted); checkboxes shown for these. */
   private final java.util.Set<String> pendingRuleKeys = new java.util.HashSet<>();
   /** T18-v2: user-selected pending rules for selective rollback. */
   private final java.util.Set<String> selectedForUndo = new java.util.HashSet<>();
   private FlowLayout bottomButtonLayout;
   private LabelComponent changesHeaderLabel;
   private TextBoxComponent pushMessageBox;
   // Responsive layout state (shared ScreenUtils breakpoints).
   private boolean narrowMode = false;
   private int sidePanelWidth = 190;
   private int mainPanelWidth = 400;
   private int lastAppliedWindowW = -1;
   private FlowLayout mainPanel;
   private FlowLayout sidePanel;
   private ScrollContainer<FlowLayout> timelineScroll;

   public RuleStackScreen() {
      this.prefabPanel = RuleStackScreen.PrefabPanel.NONE;
   }

   private static String ts(long ms) {
      return FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()));
   }

   public void tick() {
      super.tick();
      if (this.pendingRefreshTicks > 0 && --this.pendingRefreshTicks == 0) {
         this.requestSync();
      }

   }

   @Override
   public void onClose() {
      this.clearInstance();
      super.onClose();
   }

   @Override
   public void removed() {
      // Tab switches replace the screen without going through onClose;
      // without this, INSTANCE would keep pointing at a dead screen and
      // sync packets would update it instead of the visible one.
      this.clearInstance();
      super.removed();
   }

   private void clearInstance() {
      if (INSTANCE == this) {
         INSTANCE = null;
      }
   }

   protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
      return OwoUIAdapter.<FlowLayout>create(this, UIContainers::verticalFlow);
   }

   protected void build(FlowLayout root) {
      ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.STACK, this::applyPanelWidths);
   }

   protected void init() {
      super.init();
      if (this.mainPanel != null) {
         this.applyPanelWidths();
      }
   }

   private void computePanelWidths() {
      int windowW = Math.max(240, ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width)));
      this.narrowMode = ScreenUtils.isNarrow(ScreenUtils.virtualWidth(this.width)) || ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)) <= 0;
      this.sidePanelWidth = this.narrowMode ? 0 : Math.max(140, ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)));
      this.mainPanelWidth = this.narrowMode ? windowW : Math.max(220, windowW - this.sidePanelWidth);
      if (!this.narrowMode && this.mainPanelWidth + this.sidePanelWidth > windowW) {
         this.sidePanelWidth = Math.max(130, windowW - this.mainPanelWidth);
      }
   }

   private int contentHeight() {
      return Math.max(140, ScreenUtils.contentHeight(ScreenUtils.virtualHeight(this.height)));
   }

   /** Timeline/prefab column width (full width in narrow single-column mode). */
   private int sideBudget() {
      return this.narrowMode ? this.mainPanelWidth : this.sidePanelWidth;
   }

   /** Inner width of one change/history card. */
   private int cardWidth() {
      return Math.max(180, this.mainPanelWidth - 22);
   }

   private String truncated(String text, int budget) {
      return ScreenUtils.truncateWithEllipsis(text == null ? "" : text,
            Minecraft.getInstance().font, Math.max(24, budget));
   }

   private int narrowStripHeight() {
      return Math.max(128, Math.min(176, this.contentHeight() * 42 / 100));
   }

   private int timelineHeight() {
      if (this.narrowMode) {
         // Strip: prefab buttons + timeline + push box + bottom buttons.
         return Math.max(36, this.narrowStripHeight() - 104);
      }
      return Math.max(60, this.contentHeight() - 150);
   }

   /** Re-applies breakpoint widths after the settings slider / a resize. */
   private void applyPanelWidths() {
      if (this.mainPanel == null || this.sidePanel == null) {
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
         this.sidePanel.sizing(Sizing.fill(100), Sizing.fixed(this.narrowStripHeight()));
         this.mainPanel.sizing(Sizing.fill(100),
               Sizing.fixed(Math.max(100, this.contentHeight() - this.narrowStripHeight())));
      } else {
         this.mainPanel.sizing(Sizing.fixed(this.mainPanelWidth), Sizing.fill(100));
         this.sidePanel.sizing(Sizing.fixed(this.sidePanelWidth), Sizing.fill(100));
      }
      if (this.timelineScroll != null) {
         this.timelineScroll.sizing(Sizing.fill(100), Sizing.fixed(this.timelineHeight()));
      }
      this.buildBottomButtons();
      this.rebuildTimeline();
      if (this.historyView) {
         this.showHistory();
      } else if (this.pendingView) {
         this.selectPending();
      } else if (Integer.valueOf(0).equals(this.selectedLayerId)) {
         this.selectBase();
      } else if (this.selectedLayerId != null && CarpetGUIClient.cachedRuleStackData != null) {
         for (RuleStackSyncPayload.LayerInfo layer : realLayers(CarpetGUIClient.cachedRuleStackData)) {
            if (layer.id() == this.selectedLayerId) {
               this.selectLayer(layer, false);
               break;
            }
         }
      }
   }

   protected FlowLayout buildMain(FlowLayout root) {
      INSTANCE = this;
      Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
      this.computePanelWidths();
      this.lastAppliedWindowW = ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width));
      // Narrow: single column, prefab/timeline controls folded into a strip
      // on top of the records. Otherwise records + timeline side panel.
      FlowLayout body = this.narrowMode
            ? UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100))
            : UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
      FlowLayout left = this.buildLeftPanel();
      FlowLayout right = this.buildRightPanel();
      if (this.narrowMode) {
         body.child(right);
         body.child(left);
      } else {
         body.child(left);
         body.child(right);
      }
      ((FlowLayout)master.getValue()).child(body);
      root.child((UIComponent)master.getKey());
      this.requestSync();
      return (FlowLayout)master.getKey();
   }

   private FlowLayout buildLeftPanel() {
      FlowLayout panel = UIContainers.verticalFlow(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.mainPanelWidth),
            this.narrowMode ? Sizing.fixed(Math.max(100, this.contentHeight() - this.narrowStripHeight())) : Sizing.fill(100));
      this.mainPanel = panel;
      panel.allowOverflow();
      this.changesLayout = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
      this.changesLayout.gap(4);
      ScrollContainer<FlowLayout> scroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(100), this.changesLayout);
      scroll.surface(Surface.flat(UITheme.BG_INSET));
      scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.SCROLLBAR_THUMB)));
      scroll.padding(Insets.of(5, 5, 5, 5));
      panel.child(scroll);
      return panel;
   }

   private FlowLayout buildRightPanel() {
      FlowLayout panel = UIContainers.verticalFlow(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.sidePanelWidth),
            this.narrowMode ? Sizing.fixed(this.narrowStripHeight()) : Sizing.fill(100));
      this.sidePanel = panel;
      panel.surface(Surface.flat(UITheme.BG_INSET));
      panel.padding(Insets.of(2));
      FlowLayout prefabSection = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      prefabSection.carpetGUI$margins(Insets.bottom(5));
      panel.child(prefabSection);
      this.prefabNameLabel = UIComponents.label(Component.translatable("gui.rulestack.prefab", new Object[]{"…"}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))));
      this.prefabNameLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      this.prefabNameLabel.carpetGUI$margins(Insets.bottom(3));
      prefabSection.child(this.prefabNameLabel);
      FlowLayout prefabBtns = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
      prefabBtns.gap(3);
      int prefabBtnBudget = Math.max(36, this.sideBudget() / 2 - 12);
      FlowLayout switchBtn = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.switch").getString(), prefabBtnBudget)),
            Sizing.fill(49), Sizing.fill(100), () -> this.togglePrefabPanel(RuleStackScreen.PrefabPanel.LIST));
      switchBtn.carpetGUI$tooltip(Component.translatable("gui.rulestack.btn.switch"));
      prefabBtns.child(switchBtn);
      FlowLayout newPrefabBtn = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.new_prefab").getString(), prefabBtnBudget)),
            Sizing.fill(49), Sizing.fill(100), () -> this.togglePrefabPanel(RuleStackScreen.PrefabPanel.NEW_INPUT));
      newPrefabBtn.carpetGUI$tooltip(Component.translatable("gui.rulestack.btn.new_prefab"));
      prefabBtns.child(newPrefabBtn);
      prefabSection.child(prefabBtns);
      this.prefabDynamic = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.prefabDynamic.carpetGUI$margins(Insets.top(3));
      this.prefabDynamic.horizontalAlignment(HorizontalAlignment.CENTER);
      this.prefabDynamic.verticalAlignment(VerticalAlignment.CENTER);
      prefabSection.child(this.prefabDynamic);
      this.timelineLayout = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.timelineScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fixed(this.timelineHeight()), this.timelineLayout);
      this.timelineScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.SCROLLBAR_THUMB)));
      panel.child(this.timelineScroll);
      String hint = this.truncated(Component.translatable("gui.rulestack.message_hint").getString(), this.sideBudget() - 16);
      this.pushMessageBox = UIComponents.textBox(Sizing.fill(100));
      this.pushMessageBox.setMaxLength(100);
      this.pushMessageBox.setSuggestion(hint);
      this.pushMessageBox.carpetGUI$focusGained().subscribe((FocusGained)(s) -> this.pushMessageBox.setSuggestion(""));
      this.pushMessageBox.carpetGUI$focusLost().subscribe((FocusLost)() -> {
         if (this.pushMessageBox.getValue().isEmpty()) {
            this.pushMessageBox.setSuggestion(hint);
         }

      });
      this.pushMessageBox.carpetGUI$margins(Insets.top(4));
      panel.child(this.pushMessageBox);
      this.bottomButtonLayout = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.bottomButtonLayout.gap(4);
      this.bottomButtonLayout.carpetGUI$margins(Insets.top(2));
      this.bottomButtonLayout.horizontalAlignment(HorizontalAlignment.CENTER);
      this.buildBottomButtons();
      panel.child(this.bottomButtonLayout);
      return panel;
   }

   private void buildBottomButtons() {
      this.bottomButtonLayout.clearChildren();
      Component pushTooltip = this.rebuildPushHint();
      // One row of four on a wide side panel, two rows of two when compact
      // or narrow; labels truncate to their button either way.
      boolean twoRows = this.sideBudget() < 230;
      int btnBudget = Math.max(36, (twoRows ? this.sideBudget() / 2 : this.sideBudget() / 4) - 12);
      Sizing btnW = Sizing.fill(twoRows ? 49 : 24);
      FlowLayout pushButton = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.push").getString(), btnBudget)), btnW, Sizing.fixed(16), () -> {
         String msg = this.pushMessageBox.getValue().trim();
         String var10001 = msg.isEmpty() ? "" : " " + msg;
         this.sendCmd("rulestack push" + var10001);
         this.pushMessageBox.setValue("");
         this.pushMessageBox.setSuggestion(this.truncated(
               Component.translatable("gui.rulestack.message_hint").getString(), this.sideBudget() - 16));
      });
      if (pushTooltip != null) {
         pushButton.tooltip(pushTooltip);
      }
      FlowLayout popBtn = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.pop").getString(), btnBudget)), btnW, Sizing.fixed(16), () -> {
         boolean selective = !this.selectedForUndo.isEmpty();
         if (selective) {
            this.sendCmd("rulestack undo " + String.join(" ", this.selectedForUndo));
            this.selectedForUndo.clear();
         } else {
            this.sendCmd("rulestack pop");
         }
         // T20: refresh immediately — request a fresh sync so the pending view
         // rebuilds with post-rollback data instead of waiting for a manual re-tab.
         this.sendCmd("rulestack status");
         CarpetGUIClientPacketHandler.send(new RequestRuleStackPayload());
      });
      popBtn.tooltip(Component.translatable("gui.rulestack.btn.pop.tip"));
      FlowLayout discardBtn = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.discard").getString(), btnBudget))
            .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))),
            btnW, Sizing.fixed(16), () -> this.sendCmd("rulestack discard"));
      FlowLayout exportBtn = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulestack.btn.export_history").getString(), btnBudget)),
            btnW, Sizing.fixed(16), this::exportLayerHistory);
      exportBtn.carpetGUI$tooltip(Component.translatable("gui.rulestack.btn.export_history"));
      FlowLayout row1 = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
      row1.gap(4).horizontalAlignment(HorizontalAlignment.CENTER);
      row1.child(pushButton);
      row1.child(popBtn);
      this.bottomButtonLayout.child(row1);
      if (twoRows) {
         FlowLayout row2 = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
         row2.gap(4).horizontalAlignment(HorizontalAlignment.CENTER);
         row2.carpetGUI$margins(Insets.top(2));
         row2.child(discardBtn);
         row2.child(exportBtn);
         this.bottomButtonLayout.child(row2);
      } else {
         row1.child(discardBtn);
         row1.child(exportBtn);
      }
   }

   private void togglePrefabPanel(PrefabPanel target) {
      this.prefabDynamic.clearChildren();
      if (this.prefabPanel == target) {
         this.prefabPanel = RuleStackScreen.PrefabPanel.NONE;
      } else {
         this.prefabPanel = target;
         if (target == RuleStackScreen.PrefabPanel.LIST) {
            this.fillPrefabList();
         } else {
            this.fillNewPrefabInput();
         }

      }
   }

   private void fillPrefabList() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data != null) {
         FlowLayout list = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
         list.surface(UITheme.panel());
         list.padding(Insets.of(2));

         for(String name : data.allPrefabNames()) {
            boolean active = name.equals(data.activePrefabName());
            FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
            row.padding(Insets.of(2, 2, 0, 0));
            row.verticalAlignment(VerticalAlignment.CENTER);
            row.surface(active ? UITheme.selected().and(Surface.outline(UITheme.BORDER_ACCENT)) : UITheme.row());
            LabelComponent lbl = UIComponents.label(Component.literal(
                  this.truncated((active ? "> " : "  ") + name, this.sideBudget() - 20)));
            lbl.maxWidth(Math.max(48, this.sideBudget() - 20));
            lbl.carpetGUI$tooltip(Component.literal(name));
            lbl.color(active ? Color.ofArgb(UITheme.ACCENT) : Color.ofArgb(UITheme.TEXT_PRIMARY));
            if (!data.pendingChanges().isEmpty()) {
               row.tooltip(Component.translatable("gui.rulestack.switch_warning"));
            }
            row.child(lbl);
            row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
               if (data.pendingChanges().isEmpty() || ScreenUtils.isKeyDown(340)) {
                  row.surface(row.surface().and(Surface.outline(UITheme.BORDER_ACCENT)));
               }
            });
            row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> row.surface(active ? UITheme.selected().and(Surface.outline(UITheme.BORDER_ACCENT)) : UITheme.row()));
            if (!active) {
               row.carpetGUI$cursorStyle(CursorStyle.HAND);
               row.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
                  if (!data.pendingChanges().isEmpty() && !ScreenUtils.isKeyDown(340)) {
                     return false;
                  } else {
                     this.sendCmd("rulestack prefab switch " + name);
                     return true;
                  }
               });
            }

            list.child(row);
         }

         this.prefabDynamic.child(list);
      }
   }

   private static final java.time.format.DateTimeFormatter HISTORY_STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

   /** Dumps the whole rule-stack layer history as an executable command list into the groups folder. */
   private void exportLayerHistory() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      Minecraft mc = Minecraft.getInstance();
      // Real committed layers only: history entries ride along in the same
      // list as synthetic layers and must not be replayed as commands.
      List<RuleStackSyncPayload.LayerInfo> realLayers = data == null ? List.of() : realLayers(data);
      if (data == null || realLayers.isEmpty()) {
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.none").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.none").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))));
            //?}
         }
         return;
      }

      java.util.List<String> lines = new java.util.ArrayList<>();
      lines.add("# RuleStack layer history - exported " + java.time.LocalDateTime.now());
      lines.add("# Layers are oldest first; apply top-to-bottom to replay the session.");
      for (var layer : realLayers) {
         String layerTitle = "# layer #" + layer.id() + (layer.message().isEmpty() ? "" : " message: " + layer.message()) + " " + java.time.Instant.ofEpochMilli(layer.timestamp());
         lines.add(layerTitle);
         for (var change : layer.changes()) {
            // Reconstruct the command: gamerule needs no manager prefix; carpet rules use manager:name keys.
            String manager = change.managerId();
            String prefix = "gamerule".equals(manager) ? "gamerule" : manager;
            String setDefault = change.newIsDefault() && !"gamerule".equals(manager) ? " setDefault" : "";
            lines.add("/" + prefix + setDefault + " " + change.ruleName() + " " + change.newValue());
         }
      }

      try {
         java.nio.file.Files.createDirectories(ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader.GROUPS_DIR);
         String stamp = java.time.LocalDateTime.now().format(HISTORY_STAMP);
         java.nio.file.Path out = ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader.GROUPS_DIR.resolve("history-" + stamp + ".txt");
         java.nio.file.Files.write(out, lines, java.nio.charset.StandardCharsets.UTF_8);
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.done", out.getFileName().toString()).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.done", out.getFileName().toString()).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))));
            //?}
         }
      } catch (Exception e) {
         ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader.LOGGER.error("Failed to export layer history", e);
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
            //?}
         }
      }
   }

   private void fillNewPrefabInput() {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(21));
      row.gap(3);
      TextBoxComponent nameBox = UIComponents.textBox(Sizing.fill(74));
      nameBox.setMaxLength(256);
      nameBox.setSuggestion("…");
      nameBox.carpetGUI$focusGained().subscribe((FocusGained)(s) -> nameBox.setSuggestion(""));
      row.child(nameBox);
      FlowLayout newButton = this.pillBtn(Component.literal(this.truncated(
            Component.translatable("gui.rulegroups.save").getString(), Math.max(30, this.sideBudget() / 4 - 8))),
            Sizing.fill(24), Sizing.fill(98), () -> {
         String n = nameBox.getValue().trim();
         if (!n.isEmpty()) {
            this.sendCmd("rulestack prefab create " + n + " " + (ScreenUtils.isKeyDown(342) ? "true" : "false"));
            this.prefabDynamic.clearChildren();
            this.prefabPanel = RuleStackScreen.PrefabPanel.NONE;
         }
      });
      newButton.tooltip(Component.translatable("gui.tip.fork_current"));
      row.child(newButton);
      this.prefabDynamic.child(row);
   }

   private void rebuildTimeline() {
      if (this.timelineLayout != null) {
         this.timelineLayout.clearChildren();
         RuleStackData data = CarpetGUIClient.cachedRuleStackData;
         if (data == null) {
            this.timelineLayout.child(UIComponents.label(Component.translatable("gui.rulestack.loading").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)))));
         } else {
            // data.layers() = real committed layers + append-only history
            // as synthetic layers; separate them before rendering.
            List<RuleStackSyncPayload.LayerInfo> layers = realLayers(data);
            List<HistoryView> history = historyViews(data);
            this.currentHistory = history;
            List<RuleStackSyncPayload.LayerInfo> futureLayers = data.futureLayers();
            boolean hasPending = !data.pendingChanges().isEmpty();
            int historyTotal = history.isEmpty() ? 0 : history.get(0).total();
            int total = 1 + (hasPending ? 1 : 0) + futureLayers.size() + layers.size() + 1;
            int pos = 0;
            // Full history is the default view: every recorded change,
            // newest first, including ones already undone/discarded.
            this.timelineLayout.child(this.timelineNode(Component.translatable("gui.rulestack.history.title", new Object[]{String.valueOf(historyTotal)}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))), (Long)null, 0, this.historyView, false, pos < total - 1, RuleStackScreen.NodeStyle.HISTORY, this::selectHistory));
            ++pos;
            if (hasPending) {
               boolean sel = !this.historyView && Integer.valueOf(-1).equals(this.selectedLayerId);
               this.timelineLayout.child(this.timelineNode(Component.translatable("gui.rulestack.pending_changes", new Object[]{String.valueOf(data.pendingChanges().size())}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))), (Long)null, data.pendingChanges().size(), sel, pos > 0, pos < total - 1, RuleStackScreen.NodeStyle.PENDING, this::selectPending));
               ++pos;
            }

            for(int i = 0; i < futureLayers.size(); ++i) {
               RuleStackSyncPayload.LayerInfo layer = (RuleStackSyncPayload.LayerInfo)futureLayers.get(i);
               boolean isNextRedo = i == futureLayers.size() - 1;
               int var10000 = layer.id();
               MutableComponent label = Component.literal("↩ #" + var10000 + " ").withStyle(style -> style.withColor(TextColor.fromRgb((isNextRedo ? UITheme.ACCENT : UITheme.ACCENT_DIM) & 0xFFFFFF)));
               if (!layer.message().isEmpty()) {
                  label.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE));
               }

               boolean sel = !this.historyView && Integer.valueOf(layer.id()).equals(this.selectedLayerId);
               this.timelineLayout.child(this.timelineNode(label, layer.timestamp(), layer.changes().size(), sel, pos > 0, pos < total - 1, isNextRedo ? RuleStackScreen.NodeStyle.FUTURE_NEXT : RuleStackScreen.NodeStyle.FUTURE, () -> { this.rollbackArmed = false; this.selectLayer(layer, true); }));
               ++pos;
            }

            for(int i = layers.size() - 1; i >= 0; --i) {
               RuleStackSyncPayload.LayerInfo layer = (RuleStackSyncPayload.LayerInfo)layers.get(i);
               boolean sel = !this.historyView && Integer.valueOf(layer.id()).equals(this.selectedLayerId);
               MutableComponent label = Component.literal("#" + layer.id() + " ").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)));
               if (!layer.message().isEmpty()) {
                  label.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_PRIMARY & 0xFFFFFF))));
               }

               this.timelineLayout.child(this.timelineNode(label, layer.timestamp(), layer.changes().size(), sel, pos > 0, pos < total - 1, i == layers.size() - 1 ? RuleStackScreen.NodeStyle.HEAD : RuleStackScreen.NodeStyle.NORMAL, () -> { this.rollbackArmed = false; this.selectLayer(layer, false); }));
               ++pos;
            }

            boolean baseSel = !this.historyView && Integer.valueOf(0).equals(this.selectedLayerId);
            this.timelineLayout.child(this.timelineNode(Component.translatable("gui.rulestack.base").withStyle(s -> s.withColor(TextColor.fromRgb(UITheme.TEXT_MUTED & 0xFFFFFF))), (Long)null, 0, baseSel, pos > 0, false, RuleStackScreen.NodeStyle.BASE, () -> { this.rollbackArmed = false; this.selectBase(); }));
            this.buildBottomButtons();
         }
      }
   }

   private Component rebuildPushHint() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data == null) {
         return null;
      } else {
         boolean hasPending = !data.pendingChanges().isEmpty();
         boolean hasFuture = !data.futureLayers().isEmpty();
         if (hasFuture && !hasPending) {
            RuleStackSyncPayload.LayerInfo next = (RuleStackSyncPayload.LayerInfo)data.futureLayers().get(data.futureLayers().size() - 1);
            int var10000 = next.id();
            String redoLabel = "#" + var10000 + (next.message().isEmpty() ? "" : " \"" + next.message() + "\"");
            return Component.translatable("gui.rulestack.push_hint.redo", new Object[]{redoLabel}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)));
         } else {
            return hasFuture ? Component.translatable("gui.rulestack.push_hint.discard_future", new Object[]{String.valueOf(data.futureLayers().size())}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))) : null;
         }
      }
   }

   private FlowLayout timelineNode(Component label, Long timestamp, int changeCount, boolean selected, boolean topLine, boolean bottomLine, NodeStyle style, Runnable onClick) {
      FlowLayout entry = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(36));
      entry.verticalAlignment(VerticalAlignment.CENTER);
      entry.padding(Insets.right(4));
      entry.carpetGUI$margins(Insets.bottom(2));
      boolean isFuture = style == RuleStackScreen.NodeStyle.FUTURE || style == RuleStackScreen.NodeStyle.FUTURE_NEXT;
      if (selected) {
         entry.surface(Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_ACCENT, 6, false));
      } else if (isFuture) {
         entry.surface(UITheme.panel());
      }

      if (onClick != null) {
         entry.carpetGUI$cursorStyle(CursorStyle.HAND);
      }

      FlowLayout gutter = UIContainers.verticalFlow(Sizing.fixed(16), Sizing.fill(100));
      gutter.horizontalAlignment(HorizontalAlignment.CENTER);
      FlowLayout topConnector = UIContainers.horizontalFlow(Sizing.fixed(2), Sizing.fixed(13));
      if (topLine) {
         int lineColor = isFuture ? UITheme.ACCENT_DIM : UITheme.TEXT_MUTED;
         topConnector.surface(Surface.flat(lineColor));
      }

      gutter.child(topConnector);
      FlowLayout dot = UIContainers.horizontalFlow(Sizing.fixed(8), Sizing.fixed(8));
      int dotColor;
      if (selected) {
         dotColor = UITheme.ACCENT;
      } else if (style == RuleStackScreen.NodeStyle.FUTURE_NEXT) {
         dotColor = UITheme.ACCENT;
      } else if (style == RuleStackScreen.NodeStyle.FUTURE) {
         dotColor = UITheme.ACCENT_DIM;
      } else if (style == RuleStackScreen.NodeStyle.BASE) {
         dotColor = UITheme.TEXT_MUTED;
      } else if (style == RuleStackScreen.NodeStyle.HEAD) {
         dotColor = UITheme.SUCCESS;
      } else if (style == RuleStackScreen.NodeStyle.PENDING) {
         dotColor = UITheme.MODIFIED_GOLD;
      } else if (style == RuleStackScreen.NodeStyle.HISTORY) {
         dotColor = UITheme.SUCCESS;
      } else {
         dotColor = UITheme.TEXT_SECONDARY;
      }

      dot.surface(Surface.flat(dotColor));
      gutter.child(dot);
      FlowLayout bottomConnector = UIContainers.horizontalFlow(Sizing.fixed(2), Sizing.fill(100));
      if (bottomLine) {
         int lineColor = isFuture ? UITheme.ACCENT_DIM : UITheme.TEXT_MUTED;
         bottomConnector.surface(Surface.flat(lineColor));
      }

      gutter.child(bottomConnector);
      entry.child(gutter);
      int nodeBudget = Math.max(60, this.sideBudget() - 30);
      FlowLayout content = UIContainers.verticalFlow(Sizing.fixed(nodeBudget), Sizing.fill(100));
      content.verticalAlignment(VerticalAlignment.CENTER);
      content.padding(Insets.left(3));
      LabelComponent lbl = UIComponents.label(Component.literal(this.truncated(label.getString(), nodeBudget - 4)));
      lbl.maxWidth(Math.max(48, nodeBudget - 4));
      lbl.carpetGUI$tooltip(label);
      if (style == RuleStackScreen.NodeStyle.FUTURE && !selected) {
         lbl.color(Color.ofArgb(UITheme.TEXT_MUTED));
      } else {
         lbl.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      }

      content.child(lbl);
      if (changeCount > 0 || timestamp != null) {
         String var10000 = changeCount > 0 ? changeCount + " ch" : "";
         String meta = var10000 + (timestamp != null ? (changeCount > 0 ? "  " : "") + ts(timestamp) : "");
         LabelComponent metaLabel = UIComponents.label(Component.literal(this.truncated(meta, nodeBudget - 4))
               .withStyle(s -> s.withColor(TextColor.fromRgb(UITheme.TEXT_MUTED & 0xFFFFFF))));
         metaLabel.maxWidth(Math.max(48, nodeBudget - 4));
         content.child(metaLabel);
      }

      entry.child(content);
      if (onClick != null) {
         entry.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            onClick.run();
            return true;
         });
      }

      return entry;
   }

   // ---- Append-only history (synthetic layers in data.layers()) ----

   /** One decoded history entry; see RuleHistoryEntry for the encoding. */
   private record HistoryView(long seq, String source, boolean undone, int total,
                              String prefab, String detail,
                              RuleStackSyncPayload.LayerInfo layer) {
   }

   private static boolean isHistoryLayer(RuleStackSyncPayload.LayerInfo layer) {
      // Real layer ids are positive; history ids are -(seq + 1) <= -2.
      return layer.id() <= -2 && layer.message() != null
            && layer.message().startsWith(RuleHistoryEntry.SYNC_PREFIX);
   }

   private static List<RuleStackSyncPayload.LayerInfo> realLayers(RuleStackData data) {
      List<RuleStackSyncPayload.LayerInfo> result = new java.util.ArrayList<>();
      for (RuleStackSyncPayload.LayerInfo layer : data.layers()) {
         if (!isHistoryLayer(layer)) {
            result.add(layer);
         }
      }
      return result;
   }

   /** History entries, newest first. Malformed encodings degrade to defaults instead of breaking the page. */
   private static List<HistoryView> historyViews(RuleStackData data) {
      List<HistoryView> result = new java.util.ArrayList<>();
      List<RuleStackSyncPayload.LayerInfo> layers = data.layers();
      for (int i = layers.size() - 1; i >= 0; --i) {
         RuleStackSyncPayload.LayerInfo layer = layers.get(i);
         if (!isHistoryLayer(layer)) {
            continue;
         }
         String[] parts = layer.message().split("\\|", -1);
         long seq = parts.length > 1 ? parseLong(parts[1], -layer.id() - 1L) : -layer.id() - 1L;
         String source = parts.length > 2 ? parts[2] : "MANUAL";
         boolean undone = parts.length > 3 && "1".equals(parts[3]);
         int total = parts.length > 4 ? (int) parseLong(parts[4], 0L) : 0;
         String prefab = parts.length > 5 ? decode(parts[5]) : "";
         String detail = parts.length > 6 ? decode(parts[6]) : "";
         result.add(new HistoryView(seq, source, undone, total, prefab, detail, layer));
      }
      return result;
   }

   private static long parseLong(String s, long fallback) {
      try {
         return Long.parseLong(s);
      } catch (Exception e) {
         return fallback;
      }
   }

   private static String decode(String s) {
      if (s == null || s.isEmpty()) {
         return "";
      }
      try {
         return new String(java.util.Base64.getUrlDecoder().decode(s),
               java.nio.charset.StandardCharsets.UTF_8);
      } catch (Exception e) {
         return "";
      }
   }

   private void selectHistory() {
      this.selectedLayerId = null;
      this.rollbackArmed = false;
      this.showHistory();
      this.rebuildTimeline();
   }

   /**
    * Full history in the left pane, newest first, inside the existing
    * scroll container. Cards are built a page at a time (see
    * HISTORY_PAGE_SIZE) so thousands of entries do not stall the page;
    * "show more" appends the next page without rebuilding earlier cards.
    */
   private void showHistory() {
      this.historyView = true;
      this.pendingView = false;
      this.pendingRuleKeys.clear();
      this.selectedForUndo.clear();
      this.historyRendered = 0;
      this.historyMoreButton = null;
      if (this.changesLayout == null) {
         return;
      }
      this.changesLayout.clearChildren();
      this.historyCards.clear();
      int total = this.currentHistory.isEmpty() ? 0 : this.currentHistory.get(0).total();
      // One continuous, append-only list: changes, rollbacks and redos are
      // all appended here and never removed; rolling back only adds entries
      // (and marks the reverted ones), it does not erase the record.
      LabelComponent header = UIComponents.label(
            Component.translatable("gui.rulestack.history.title", String.valueOf(total))
                  .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_PRIMARY & 0xFFFFFF))));
      header.maxWidth(this.cardWidth());
      this.changesLayout.child(header);
      LabelComponent hint = UIComponents.label(
            Component.translatable("gui.rulestack.history.hint")
                  .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
      hint.maxWidth(this.cardWidth());
      this.changesLayout.child(hint);
      this.historySelectionBar = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.changesLayout.child(this.historySelectionBar);
      this.refreshHistorySelectionBar();
      if (total > this.currentHistory.size()) {
         // Server caps the synced tail; persisted history is complete.
         LabelComponent note = UIComponents.label(
               Component.translatable("gui.rulestack.history.truncated",
                     String.valueOf(this.currentHistory.size()), String.valueOf(total)).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))));
         note.carpetGUI$margins(Insets.bottom(1));
         note.maxWidth(this.cardWidth());
         this.changesLayout.child(note);
      }
      if (this.currentHistory.isEmpty()) {
         LabelComponent empty = UIComponents.label(
               Component.translatable("gui.rulestack.history.empty").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
         empty.maxWidth(this.cardWidth());
         this.changesLayout.child(empty);
         return;
      }
      this.appendHistoryPage();
   }

   private void appendHistoryPage() {
      int from = this.historyRendered;
      int to = Math.min(this.currentHistory.size(), from + HISTORY_PAGE_SIZE);
      for (int i = from; i < to; ++i) {
         HistoryView entry = this.currentHistory.get(i);
         FlowLayout card = this.historyCard(entry);
         this.historyCards.put(entry.seq(), card);
         this.changesLayout.child(card);
      }
      this.historyRendered = to;
      if (to < this.currentHistory.size()) {
         int remaining = this.currentHistory.size() - to;
         this.historyMoreButton = this.pillBtn(
               Component.literal(this.truncated(Component.translatable(
                     "gui.rulestack.history.more", String.valueOf(remaining)).getString(), this.cardWidth() - 12)),
               Sizing.fill(100), Sizing.fixed(16), () -> {
                  if (this.historyMoreButton != null) {
                     this.changesLayout.removeChild(this.historyMoreButton);
                     this.historyMoreButton = null;
                  }
                  this.appendHistoryPage();
               });
         this.changesLayout.child(this.historyMoreButton);
      }
   }

   private FlowLayout historyCard(HistoryView entry) {
      FlowLayout card = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      boolean selected = Long.valueOf(entry.seq()).equals(this.selectedHistorySeq);
      card.surface(cardSurface(selected));
      card.padding(Insets.of(6, 6, 8, 8));
      card.carpetGUI$cursorStyle(CursorStyle.HAND);
      card.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
         if (!Long.valueOf(entry.seq()).equals(this.selectedHistorySeq)) {
            card.surface(cardSurface(false).and(Surface.acrylic(UITheme.BG_HOVER, 0, 0, 6, false)));
         }
      });
      card.carpetGUI$mouseLeave().subscribe((MouseLeave)() ->
            card.surface(cardSurface(Long.valueOf(entry.seq()).equals(this.selectedHistorySeq))));
      card.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         this.selectHistoryEntry(entry);
         return true;
      });
      if (entry.layer().changes().isEmpty()) {
         return card;
      }
      RuleStackSyncPayload.ChangeInfo c = entry.layer().changes().get(0);
      String managerId = c.managerId();
      if (managerId.startsWith("gamerule")) {
         managerId = managerId.split("\\$")[0];
      }
      FlowLayout nameLabel = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      nameLabel.gap(5);
      nameLabel.verticalAlignment(VerticalAlignment.CENTER);
      String translatedName = c.ruleName();
      if (CarpetGUIClient.cachedCompleteRules.containsKey(c.ruleName())) {
         RuleData ruleData = (RuleData)CarpetGUIClient.cachedCompleteRules.get(c.ruleName());
         translatedName = ruleData.localName;
         nameLabel.tooltip(ScreenUtils.buildTooltip(ruleData, ""));
      }
      // Name truncates to whatever the fixed manager/source/undone tags leave.
      String managerTag = "[" + this.truncated(managerId, 72) + "]";
      Component source = sourceLabel(entry.source());
      int tagsW = Minecraft.getInstance().font.width(managerTag)
            + Minecraft.getInstance().font.width(source) + 15
            + (entry.undone() ? Minecraft.getInstance().font.width(
                  Component.translatable("gui.rulestack.history.undone")) + 5 : 0);
      LabelComponent histName = UIComponents.label(Component.literal(
            this.truncated(translatedName, this.cardWidth() - tagsW))
            .withStyle(style -> style.withColor(TextColor.fromRgb((entry.undone() ? UITheme.TEXT_MUTED : UITheme.TEXT_PRIMARY) & 0xFFFFFF))));
      histName.maxWidth(Math.max(48, this.cardWidth() - tagsW));
      histName.carpetGUI$tooltip(Component.literal(translatedName));
      nameLabel.child(histName);
      nameLabel.child(UIComponents.label(Component.literal(managerTag).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)))));
      nameLabel.child(UIComponents.label(source));
      if (entry.undone()) {
         nameLabel.child(UIComponents.label(
               Component.translatable("gui.rulestack.history.undone").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF)))));
      }
      card.child(nameLabel);
      StringBuilder meta = new StringBuilder(
            HISTORY_FMT.format(LocalDateTime.ofInstant(
                  Instant.ofEpochMilli(entry.layer().timestamp()), ZoneId.systemDefault())));
      if (!entry.prefab().isEmpty()) {
         meta.append("  ").append(entry.prefab());
      }
      if (!entry.detail().isEmpty()) {
         meta.append("  ").append(entry.detail());
      }
      FlowLayout metaRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      metaRow.padding(Insets.top(2));
      LabelComponent metaLabel = UIComponents.label(Component.literal(this.truncated(meta.toString(), this.cardWidth() - 4))
            .withStyle(s -> s.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
      metaLabel.maxWidth(Math.max(60, this.cardWidth() - 4));
      metaLabel.carpetGUI$tooltip(Component.literal(meta.toString()));
      metaRow.child(metaLabel);
      card.child(metaRow);
      FlowLayout valRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      valRow.gap(5);
      valRow.verticalAlignment(VerticalAlignment.CENTER);
      valRow.padding(Insets.top(3));
      int valBudget = Math.max(40, (this.cardWidth() - 34) / 2);
      valRow.child(this.valueLabel(c.prevValue(), c.prevIsDefault(), entry.undone() ? UITheme.TEXT_MUTED : UITheme.DANGER, valBudget));
      valRow.child(UIComponents.label(Component.literal("->")));
      valRow.child(this.valueLabel(c.newValue(), c.newIsDefault(), entry.undone() ? UITheme.TEXT_MUTED : UITheme.SUCCESS, valBudget));
      card.child(valRow);
      return card;
   }

   private static Component sourceLabel(String source) {
      return switch (source == null ? "" : source) {
         case "PREFAB" -> Component.translatable("gui.rulestack.history.source.prefab").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF)));
         case "ROLLBACK" -> Component.translatable("gui.rulestack.history.source.rollback").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF)));
         case "REDO" -> Component.translatable("gui.rulestack.history.source.redo").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)));
         default -> Component.translatable("gui.rulestack.history.source.manual").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)));
      };
   }

   // ---- Selectable rollback (mockup-C cards + "roll back to here") ----
   //
   // The backend has no "goto layer / goto history entry" command: only
   // one-step pop (undo top layer, layer kept for redo), push (redo when
   // there are no pending changes; with pending changes push would commit
   // them and clear the redo frames, so redo-to-here is blocked then), and
   // selective undo of pending rules. So a chosen target is translated
   // here into N pops or N pushes. History itself is append-only on the
   // server: executing a rollback appends rollback entries and marks the
   // reverted ones, nothing is removed from the list above.

   /** Rounded, separated card surface; accent-tinted when selected. Neutral theme grays only. */
   private static Surface cardSurface(boolean selected) {
      Surface base = Surface.acrylic(UITheme.BG_PANEL, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false);
      return selected
            ? base.and(Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_ACCENT, 6, false))
            : base;
   }

   /** Pill-ish button (radius = half the 16px height), neutral or accent-tinted. */
   private FlowLayout pillBtn(Component label, Sizing w, Sizing h, Runnable action) {
      return this.pillBtn(label, w, h, action, false);
   }

   private FlowLayout pillBtn(Component label, Sizing w, Sizing h, Runnable action, boolean accent) {
      FlowLayout b = UIContainers.horizontalFlow(w, h);
      b.verticalAlignment(VerticalAlignment.CENTER);
      b.horizontalAlignment(HorizontalAlignment.CENTER);
      b.padding(Insets.of(0, 0, 6, 6));
      Surface base = accent
            ? Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_ACCENT, 8, false)
            : Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 8, false);
      b.surface(base);
      b.carpetGUI$cursorStyle(CursorStyle.HAND);
      b.child(UIComponents.label(label).color(Color.ofArgb(UITheme.TEXT_PRIMARY)).truncate(true));
      b.carpetGUI$mouseEnter().subscribe((MouseEnter)() ->
            b.surface(base.and(Surface.acrylic(UITheme.BG_HOVER, 0, 0, 8, false))));
      b.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> b.surface(base));
      b.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         action.run();
         return true;
      });
      return b;
   }

   /** Steps needed to reach a target layer (0 = baseline). */
   private record RollbackPlan(int pops, int pushes, boolean blockedByPending) {
      boolean alreadyHere() {
         return this.pops == 0 && this.pushes == 0;
      }
   }

   /** Plan for target layer id (0 = baseline, &gt;0 = committed or future layer); null if it no longer exists. */
   private RollbackPlan rollbackPlan(Integer targetId) {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data == null || targetId == null) {
         return null;
      }
      List<RuleStackSyncPayload.LayerInfo> layers = realLayers(data);
      if (targetId == 0) {
         return new RollbackPlan(layers.size(), 0, false);
      }
      for (int i = 0; i < layers.size(); ++i) {
         if (layers.get(i).id() == targetId) {
            return new RollbackPlan(layers.size() - 1 - i, 0, false);
         }
      }
      List<RuleStackSyncPayload.LayerInfo> future = data.futureLayers();
      for (int i = 0; i < future.size(); ++i) {
         if (future.get(i).id() == targetId) {
            // Next redo is the last future layer; push only redoes while
            // nothing is pending (otherwise it commits and clears redo).
            return new RollbackPlan(0, future.size() - i, !data.pendingChanges().isEmpty());
         }
      }
      return null;
   }

   /**
    * Maps a history entry to the layer-stack state right after it:
    * rollback/redo entries carry their layer id in the detail; a manual
    * entry maps to the earliest layer (committed or redoable) that was
    * pushed at/after it containing exactly that transition. Returns the
    * layer id, 0 for baseline, or null when no such layer exists (never
    * pushed, redo frame already discarded, other prefab, prefab switch):
    * entry-level rollback is not supported by the backend, so those
    * entries can only be read, and the user picks a layer instead.
    */
   private Integer mapEntryToTarget(HistoryView entry) {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data == null || (!entry.prefab().isEmpty() && !entry.prefab().equals(data.activePrefabName()))) {
         return null;
      }
      List<RuleStackSyncPayload.LayerInfo> layers = realLayers(data);
      List<RuleStackSyncPayload.LayerInfo> future = data.futureLayers();
      if (("ROLLBACK".equals(entry.source()) || "REDO".equals(entry.source()))
            && entry.detail().startsWith("#")) {
         int id = (int) parseLong(entry.detail().substring(1), -1L);
         if (id <= 0) {
            return null;
         }
         for (int i = 0; i < layers.size(); ++i) {
            if (layers.get(i).id() == id) {
               // Redo target is the layer itself; rollback target is the
               // state under it.
               return "REDO".equals(entry.source()) ? id : (i > 0 ? layers.get(i - 1).id() : 0);
            }
         }
         for (int i = 0; i < future.size(); ++i) {
            if (future.get(i).id() == id) {
               if ("REDO".equals(entry.source())) {
                  return id;
               }
               // State after that pop: the layer under it, which is the
               // next future entry (popped later) or the current head.
               if (i + 1 < future.size()) {
                  return future.get(i + 1).id();
               }
               return layers.isEmpty() ? 0 : layers.get(layers.size() - 1).id();
            }
         }
         return null;
      }
      if (entry.layer().changes().isEmpty()) {
         return null;
      }
      RuleStackSyncPayload.ChangeInfo c = entry.layer().changes().get(0);
      RuleStackSyncPayload.LayerInfo best = null;
      for (List<RuleStackSyncPayload.LayerInfo> pool : List.of(layers, future)) {
         for (RuleStackSyncPayload.LayerInfo layer : pool) {
            if (layer.timestamp() < entry.layer().timestamp()) {
               continue;
            }
            for (RuleStackSyncPayload.ChangeInfo lc : layer.changes()) {
               if (lc.ruleKey().equals(c.ruleKey())
                     && lc.prevValue().equals(c.prevValue()) && lc.newValue().equals(c.newValue())
                     && lc.prevIsDefault() == c.prevIsDefault() && lc.newIsDefault() == c.newIsDefault()
                     && (best == null || layer.timestamp() < best.timestamp())) {
                  best = layer;
               }
            }
         }
      }
      return best == null ? null : best.id();
   }

   private void selectHistoryEntry(HistoryView entry) {
      Long previous = this.selectedHistorySeq;
      this.rollbackArmed = false;
      // Clicking the selected entry again deselects it.
      this.selectedHistorySeq = Long.valueOf(entry.seq()).equals(previous) ? null : entry.seq();
      if (previous != null && this.historyCards.containsKey(previous)) {
         this.historyCards.get(previous).surface(cardSurface(false));
      }
      if (this.selectedHistorySeq != null && this.historyCards.containsKey(entry.seq())) {
         this.historyCards.get(entry.seq()).surface(cardSurface(true));
      }
      this.refreshHistorySelectionBar();
   }

   private void refreshHistorySelectionBar() {
      if (this.historySelectionBar == null) {
         return;
      }
      this.historySelectionBar.clearChildren();
      if (this.selectedHistorySeq == null) {
         return;
      }
      HistoryView entry = null;
      for (HistoryView e : this.currentHistory) {
         if (e.seq() == this.selectedHistorySeq) {
            entry = e;
            break;
         }
      }
      if (entry == null) {
         this.selectedHistorySeq = null;
         return;
      }
      Integer target = this.mapEntryToTarget(entry);
      Component selectedLabel = target == null
            ? Component.translatable("gui.rulestack.rollback.selected_record")
            : target == 0
                  ? Component.translatable("gui.rulestack.rollback.selected_record_base")
                  : Component.translatable("gui.rulestack.rollback.selected_record_layer", String.valueOf(target));
      this.historySelectionBar.child(this.buildRollbackBar(target, selectedLabel, this::refreshHistorySelectionBar));
   }

   /**
    * Selection bar shown above the list: what is selected, how many layers
    * reaching it takes, and the pill "roll back to here" button (two-step
    * confirm). Unreachable targets explain themselves instead of a button.
    */
   private FlowLayout buildRollbackBar(Integer targetId, Component selectedLabel, Runnable refresh) {
      FlowLayout bar = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      bar.surface(Surface.acrylic(UITheme.BG_INSET, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false));
      bar.padding(Insets.of(6, 6, 8, 8));
      bar.gap(4);
      LabelComponent sel = UIComponents.label(Component.literal(
            this.truncated(selectedLabel.getString(), this.cardWidth() - 8))
            .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF))));
      sel.maxWidth(Math.max(60, this.cardWidth() - 8));
      sel.carpetGUI$tooltip(selectedLabel);
      bar.child(sel);
      RollbackPlan plan = this.rollbackPlan(targetId);
      if (targetId == null || plan == null) {
         bar.child(this.barHint("gui.rulestack.rollback.unmapped", UITheme.WARN_AMBER));
         return bar;
      }
      if (plan.alreadyHere()) {
         bar.child(this.barHint("gui.rulestack.rollback.already", UITheme.SUCCESS));
         return bar;
      }
      if (plan.blockedByPending()) {
         bar.child(this.barHint("gui.rulestack.rollback.pending_redo", UITheme.WARN_AMBER));
         return bar;
      }
      String steps = Component.translatable(
            plan.pops() > 0 ? "gui.rulestack.rollback.steps_pop" : "gui.rulestack.rollback.steps_redo",
            String.valueOf(Math.max(plan.pops(), plan.pushes()))).getString();
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (plan.pops() > 0 && data != null && !data.pendingChanges().isEmpty()) {
         bar.child(this.barHint("gui.rulestack.rollback.pending_warn", UITheme.WARN_AMBER));
      }
      String buttonText = this.rollbackArmed
            ? Component.translatable("gui.rulestack.rollback.confirm", steps).getString()
            : Component.translatable("gui.rulestack.rollback.to_here").getString() + " · " + steps;
      FlowLayout button = this.pillBtn(
            Component.literal(this.truncated(buttonText, this.cardWidth() - 24)),
            Sizing.fill(100), Sizing.fixed(18), () -> {
               if (!this.rollbackArmed) {
                  this.rollbackArmed = true;
                  refresh.run();
               } else {
                  this.executeRollback(plan);
               }
            }, true);
      button.carpetGUI$tooltip(Component.literal(buttonText));
      bar.child(button);
      return bar;
   }

   private LabelComponent barHint(String key, int color) {
      Component text = Component.translatable(key);
      LabelComponent hint = UIComponents.label(Component.literal(
            this.truncated(text.getString(), this.cardWidth() - 8))
            .withStyle(style -> style.withColor(TextColor.fromRgb(color & 0xFFFFFF))));
      hint.maxWidth(Math.max(60, this.cardWidth() - 8));
      hint.carpetGUI$tooltip(text);
      return hint;
   }

   /** Runs the plan as repeated one-step pop/push commands, in order. */
   private void executeRollback(RollbackPlan plan) {
      this.rollbackArmed = false;
      this.selectedHistorySeq = null;
      for (int i = 0; i < plan.pops(); ++i) {
         this.sendCmd("rulestack pop");
      }
      for (int i = 0; i < plan.pushes(); ++i) {
         this.sendCmd("rulestack push");
      }
      this.sendCmd("rulestack status");
      CarpetGUIClientPacketHandler.send(new RequestRuleStackPayload());
   }

   /** Rebuilds the current layer/base view (used to refresh its rollback bar). */
   private void refreshLayerView() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data == null || this.selectedLayerId == null) {
         return;
      }
      if (this.selectedLayerId == 0) {
         this.selectBase();
         return;
      }
      for (RuleStackSyncPayload.LayerInfo layer : realLayers(data)) {
         if (layer.id() == this.selectedLayerId) {
            this.selectLayer(layer, false);
            return;
         }
      }
      for (RuleStackSyncPayload.LayerInfo layer : data.futureLayers()) {
         if (layer.id() == this.selectedLayerId) {
            this.selectLayer(layer, true);
            return;
         }
      }
   }

   private void selectLayer(RuleStackSyncPayload.LayerInfo layer, boolean isFuture) {
      this.historyView = false;
      this.selectedLayerId = layer.id();
      this.rebuildTimeline();
      MutableComponent header = Component.literal("#" + layer.id() + " ").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)));
      if (!layer.message().isEmpty()) {
         header.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_PRIMARY & 0xFFFFFF))));
      }

      header.append(Component.literal(" (" + layer.changes().size() + " ch)"));
      if (isFuture) {
         header.append(Component.literal(" ").append(Component.translatable("gui.rulestack.future_marker").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)))));
      }

      this.rebuildChanges(layer.changes(), header, false);
   }

   /** Baseline as rollback target: reaching it pops every committed layer. */
   private void selectBase() {
      this.historyView = false;
      this.selectedLayerId = 0;
      this.rebuildTimeline();
      this.rebuildChanges(List.of(),
            Component.translatable("gui.rulestack.base").withStyle(s -> s.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))),
            false);
   }

   private void selectPending() {
      this.historyView = false;
      this.selectedLayerId = -1;
      this.rebuildTimeline();
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data != null) {
         this.rebuildChanges(data.pendingChanges(), Component.translatable("gui.rulestack.pending_changes", new Object[]{String.valueOf(data.pendingChanges().size())}).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))), true);
      }
   }

   private void rebuildChanges(List<RuleStackSyncPayload.ChangeInfo> changes, Component header, boolean pendingView) {
      this.rebuildChanges(changes, header, pendingView, false);
   }

   private void rebuildChanges(List<RuleStackSyncPayload.ChangeInfo> changes, Component header, boolean pendingView, boolean keepSelection) {
      // The pending view is identified by this state flag, set by the
      // caller that knows which view it is showing. (It used to sniff the
      // header text for the Chinese word for "uncommitted", which broke
      // the selective-rollback checkboxes in every other language.)
      this.pendingView = pendingView;
      this.historyView = false;
      this.pendingRuleKeys.clear();
      if (!keepSelection) {
         this.selectedForUndo.clear();
      }
      if (this.pendingView) {
         for (RuleStackSyncPayload.ChangeInfo c : changes) {
            if (c.ruleKey() != null) {
               this.pendingRuleKeys.add(c.ruleKey());
            }
         }
      }
      if (this.changesHeaderLabel != null) {
         this.changesHeaderLabel.text(header);
      }

      if (this.changesLayout != null) {
         this.changesLayout.clearChildren();
         if (!this.pendingView && this.selectedLayerId != null && this.selectedLayerId >= 0) {
            Component selectedLabel = this.selectedLayerId == 0
                  ? Component.translatable("gui.rulestack.rollback.selected_base")
                  : Component.translatable("gui.rulestack.rollback.selected_layer", String.valueOf(this.selectedLayerId));
            this.changesLayout.child(this.buildRollbackBar(this.selectedLayerId, selectedLabel, this::refreshLayerView));
         }
         if (changes.isEmpty() && !Integer.valueOf(0).equals(this.selectedLayerId)) {
            LabelComponent none = UIComponents.label(Component.translatable("gui.rulestack.no_changes").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
            none.maxWidth(this.cardWidth());
            this.changesLayout.child(none);
         } else {
            for(RuleStackSyncPayload.ChangeInfo c : changes) {
               this.changesLayout.child(this.changeCard(c));
            }

         }
      }
   }

   private FlowLayout changeCard(RuleStackSyncPayload.ChangeInfo c) {
      FlowLayout card = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      card.surface(cardSurface(false));
      card.padding(Insets.of(6, 6, 8, 8));
      String managerId = c.managerId();
      if (managerId.startsWith("gamerule")) {
         managerId = managerId.split("\\$")[0];
      }

      FlowLayout nameLabel = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      nameLabel.gap(5);
      nameLabel.verticalAlignment(VerticalAlignment.CENTER);
      String translatedName = c.ruleName();
      if (CarpetGUIClient.cachedCompleteRules.containsKey(c.ruleName())) {
         RuleData ruleData = (RuleData)CarpetGUIClient.cachedCompleteRules.get(c.ruleName());
         translatedName = ruleData.localName;
         nameLabel.tooltip(ScreenUtils.buildTooltip(ruleData, ""));
      }

      String managerTag = "[" + this.truncated(managerId, 72) + "]";
      int nameBudget = Math.max(48, this.cardWidth() - Minecraft.getInstance().font.width(managerTag) - 10);
      LabelComponent changeName = UIComponents.label(Component.literal(this.truncated(translatedName, nameBudget)));
      changeName.maxWidth(nameBudget);
      changeName.carpetGUI$tooltip(Component.literal(translatedName));
      nameLabel.child(changeName);
      nameLabel.child(UIComponents.label(Component.literal(managerTag).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF)))));
      card.child(nameLabel);
      FlowLayout valRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      valRow.gap(5);
      valRow.verticalAlignment(VerticalAlignment.CENTER);
      valRow.padding(Insets.top(3));
      // T18-v2: selective rollback — pending cards get a fixed-size checkbox
      // at the end of the value row; values truncate around it.
      boolean isPending = this.pendingView && this.pendingRuleKeys.contains(c.ruleKey() == null ? "" : c.ruleKey());
      int valBudget = Math.max(36, (this.cardWidth() - 34 - (isPending ? 24 : 0)) / 2);
      valRow.child(this.valueLabel(c.prevValue(), c.prevIsDefault(), UITheme.DANGER, valBudget));
      valRow.child(UIComponents.label(Component.literal("->")));
      valRow.child(this.valueLabel(c.newValue(), c.newIsDefault(), UITheme.SUCCESS, valBudget));
      if (isPending) {
         final String key = c.ruleKey();
         boolean checked = this.selectedForUndo.contains(key);
         FlowLayout check = UIContainers.horizontalFlow(Sizing.fixed(16), Sizing.fixed(16));
         check.surface(Surface.flat(checked ? UITheme.BG_SELECTED : UITheme.BG_INSET)
                 .and(Surface.outline(checked ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE)));
         check.verticalAlignment(VerticalAlignment.CENTER);
         check.horizontalAlignment(HorizontalAlignment.CENTER);
         check.child(UIComponents.label(Component.literal(checked ? "✔" : "")).color(Color.ofArgb(UITheme.ACCENT)));
         check.carpetGUI$cursorStyle(CursorStyle.HAND);
         check.carpetGUI$tooltip(Component.translatable("gui.rulestack.btn.pop.tip"));
         check.carpetGUI$mouseDown().subscribe((MouseDown)(ev3, btn3) -> {
            if (this.selectedForUndo.contains(key)) {
               this.selectedForUndo.remove(key);
            } else {
               this.selectedForUndo.add(key);
            }
            this.refreshCardCheck(key);
            return true;
         });
         valRow.child(check);
      }
      card.child(valRow);
      return card;
   }

   /** Re-renders just the checkbox marker for the given rule key. */
   private void refreshCardCheck(String key) {
      // Simplest correct refresh: rebuild the whole changes view with current selections.
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data != null && !data.pendingChanges().isEmpty()) {
         this.rebuildChanges(data.pendingChanges(),
                 Component.translatable("gui.rulestack.pending_changes",
                         String.valueOf(data.pendingChanges().size())).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))),
                 true, true);
      }
   }

   private LabelComponent valueLabel(String val, boolean isDefault, int color, int budget) {
      String marker = isDefault
            ? Component.translatable("commands.rulestack.change.default_marker").getString() : "";
      int markerW = marker.isEmpty() ? 0 : Minecraft.getInstance().font.width(marker);
      MutableComponent comp = Component.literal(this.truncated(val, Math.max(24, budget - markerW)))
            .withStyle(style -> style.withColor(TextColor.fromRgb(color & 0xFFFFFF)));
      if (isDefault) {
         comp.append(Component.literal(marker));
      }
      LabelComponent label = UIComponents.label(comp);
      label.maxWidth(Math.max(36, budget));
      label.carpetGUI$tooltip(Component.literal(val == null ? "" : val));
      return label;
   }

   public void onSync() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (this.prefabNameLabel != null) {
         String name = data != null ? data.activePrefabName() : "…";
         String full = Component.translatable("gui.rulestack.prefab", new Object[]{name}).getString();
         this.prefabNameLabel.text(Component.literal(this.truncated(full, this.sideBudget() - 10))
               .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF))));
         this.prefabNameLabel.maxWidth(Math.max(60, this.sideBudget() - 10));
         this.prefabNameLabel.carpetGUI$tooltip(Component.literal(full));
      }

      if (this.prefabPanel == RuleStackScreen.PrefabPanel.LIST) {
         this.prefabDynamic.clearChildren();
         this.fillPrefabList();
      }

      // Default to the full history view on every sync: the record page
      // shows all recorded changes (newest first), not just the latest
      // pending diff. Pending/layer views are one timeline click away,
      // and selective undo still works from the pending view.
      this.selectedLayerId = null;
      this.selectedHistorySeq = null;
      this.rollbackArmed = false;
      this.historyView = true;
      this.rebuildTimeline();
      if (data != null) {
         this.showHistory();
      }
   }

   private void clearChangesPane() {
      this.pendingView = false;
      this.historyView = false;
      this.pendingRuleKeys.clear();
      if (this.changesHeaderLabel != null) {
         this.changesHeaderLabel.text(Component.translatable("gui.rulestack.select_layer"));
      }

      if (this.changesLayout != null) {
         this.changesLayout.clearChildren();
      }

   }

   private void requestSync() {
      CarpetGUIClientPacketHandler.send(new RequestRuleStackPayload());
   }

   private void sendCmd(String cmd) {
      ClientPacketListener conn = Minecraft.getInstance().getConnection();
      if (conn != null) {
         //? if <1.19 {
         /*conn.send(new net.minecraft.network.protocol.game.ServerboundChatPacket("/" + cmd));
         *///?} else {
         conn.sendCommand(cmd);
         //?}
         this.pendingRefreshTicks = 3;
      }

   }

   private static enum PrefabPanel {
      NONE,
      LIST,
      NEW_INPUT;

      private static PrefabPanel[] $values() {
         return new PrefabPanel[]{NONE, LIST, NEW_INPUT};
      }
   }

   private static enum NodeStyle {
      NORMAL,
      PENDING,
      HEAD,
      BASE,
      FUTURE,
      FUTURE_NEXT,
      HISTORY;

      private static NodeStyle[] $values() {
         return new NodeStyle[]{NORMAL, PENDING, HEAD, BASE, FUTURE, FUTURE_NEXT, HISTORY};
      }
   }
}
