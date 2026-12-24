package ml.mypals.carpetgui.screen.ruleStack;

import ml.mypals.carpetgui.ui.theme.UITheme;
import com.mojang.blaze3d.platform.InputConstants;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ml.mypals.carpetgui.CarpetGUIClient;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import ml.mypals.carpetgui.network.client.RequestRuleStackPayload;
import ml.mypals.carpetgui.network.server.RuleStackSyncPayload;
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
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.NotNull;

public class RuleStackScreen extends BaseOwoScreen<FlowLayout> {
   private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
   public static RuleStackScreen INSTANCE = null;
   private Integer selectedLayerId = null;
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
      ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.STACK);
   }

   protected FlowLayout buildMain(FlowLayout root) {
      INSTANCE = this;
      Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
      ((FlowLayout)master.getValue()).child(this.buildLeftPanel());
      ((FlowLayout)master.getValue()).child(this.buildRightPanel());
      root.child((UIComponent)master.getKey());
      this.requestSync();
      return (FlowLayout)master.getKey();
   }

   private FlowLayout buildLeftPanel() {
      FlowLayout panel = UIContainers.verticalFlow(Sizing.fill(66), Sizing.content());
      panel.allowOverflow();
      this.changesLayout = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
      ScrollContainer<FlowLayout> scroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(100), this.changesLayout);
      scroll.surface(Surface.flat(UITheme.BG_INSET));
      scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.WHITE));
      scroll.padding(Insets.of(2, 2, 2, 2));
      panel.child(scroll);
      return panel;
   }

   private FlowLayout buildRightPanel() {
      FlowLayout panel = UIContainers.verticalFlow(Sizing.fill(34), Sizing.fill(100));
      panel.surface(Surface.flat(UITheme.BG_INSET));
      panel.padding(Insets.of(2));
      FlowLayout prefabSection = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      prefabSection.carpetGUI$margins(Insets.bottom(5));
      panel.child(prefabSection);
      this.prefabNameLabel = UIComponents.label(Component.translatable("gui.rulestack.prefab", new Object[]{"…"}).withStyle(ChatFormatting.YELLOW));
      this.prefabNameLabel.color(Color.WHITE);
      this.prefabNameLabel.carpetGUI$margins(Insets.bottom(3));
      prefabSection.child(this.prefabNameLabel);
      FlowLayout prefabBtns = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(5));
      prefabBtns.gap(3);
      prefabBtns.child(ScreenUtils.btn(Component.translatable("gui.rulestack.btn.switch"), Sizing.fill(20), Sizing.fill(100), () -> this.togglePrefabPanel(RuleStackScreen.PrefabPanel.LIST)));
      prefabBtns.child(ScreenUtils.btn(Component.translatable("gui.rulestack.btn.new_prefab"), Sizing.fill(20), Sizing.fill(100), () -> this.togglePrefabPanel(RuleStackScreen.PrefabPanel.NEW_INPUT)));
      prefabSection.child(prefabBtns);
      this.prefabDynamic = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.prefabDynamic.carpetGUI$margins(Insets.top(3));
      this.prefabDynamic.horizontalAlignment(HorizontalAlignment.CENTER);
      this.prefabDynamic.verticalAlignment(VerticalAlignment.CENTER);
      prefabSection.child(this.prefabDynamic);
      this.timelineLayout = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      ScrollContainer<FlowLayout> timelineScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(60), this.timelineLayout);
      timelineScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.WHITE));
      panel.child(timelineScroll);
      String hint = Component.translatable("gui.rulestack.message_hint").getString();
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
      this.bottomButtonLayout = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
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
      FlowLayout pushButton = ScreenUtils.btn(Component.translatable("gui.rulestack.btn.push"), Sizing.fill(29), Sizing.fill(100), () -> {
         String msg = this.pushMessageBox.getValue().trim();
         String var10001 = msg.isEmpty() ? "" : " " + msg;
         this.sendCmd("rulestack push" + var10001);
         this.pushMessageBox.setValue("");
         this.pushMessageBox.setSuggestion(Component.translatable("gui.rulestack.message_hint").getString());
      });
      if (pushTooltip != null) {
         pushButton.tooltip(pushTooltip);
      }

      this.bottomButtonLayout.child(pushButton);
      FlowLayout popBtn = ScreenUtils.btn(Component.translatable("gui.rulestack.btn.pop"), Sizing.fill(29), Sizing.fill(100), () -> {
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
      this.bottomButtonLayout.child(popBtn);
      this.bottomButtonLayout.child(ScreenUtils.btn(Component.translatable("gui.rulestack.btn.discard"), Sizing.fill(20), Sizing.fill(100), () -> this.sendCmd("rulestack discard")));
      this.bottomButtonLayout.child(ScreenUtils.btn(Component.translatable("gui.rulestack.btn.export_history"), Sizing.fill(22), Sizing.fill(100), this::exportLayerHistory));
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
            row.surface(Surface.flat(active ? 1084948394 : 285212671));
            LabelComponent lbl = UIComponents.label(Component.literal((active ? "> " : "  ") + name));
            lbl.color(Color.WHITE);
            if (!data.pendingChanges().isEmpty()) {
               row.tooltip(Component.translatable("gui.rulestack.switch_warning"));
            }
            row.child(lbl);
            row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
               if (data.pendingChanges().isEmpty() || ScreenUtils.isKeyDown(340)) {
                  row.surface(row.surface().and(Surface.outline(Color.WHITE.argb())));
               }
            });
            row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> row.surface(Surface.flat(active ? 1084948394 : 285212671)));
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
      if (data == null || data.layers().isEmpty()) {
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.none").withStyle(ChatFormatting.GOLD), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.none").withStyle(ChatFormatting.GOLD));
            //?}
         }
         return;
      }

      java.util.List<String> lines = new java.util.ArrayList<>();
      lines.add("# RuleStack layer history - exported " + java.time.LocalDateTime.now());
      lines.add("# Layers are oldest first; apply top-to-bottom to replay the session.");
      for (var layer : data.layers()) {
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
            /*mc.player.displayClientMessage(Component.translatable("gui.export.done", out.getFileName().toString()).withStyle(ChatFormatting.GREEN), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.done", out.getFileName().toString()).withStyle(ChatFormatting.GREEN));
            //?}
         }
      } catch (Exception e) {
         ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader.LOGGER.error("Failed to export layer history", e);
         if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(Component.translatable("gui.export.failed").withStyle(ChatFormatting.RED), true);
            *///?} else {
            mc.player.sendOverlayMessage(Component.translatable("gui.export.failed").withStyle(ChatFormatting.RED));
            //?}
         }
      }
   }

   private void fillNewPrefabInput() {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(21));
      row.gap(3);
      TextBoxComponent nameBox = UIComponents.textBox(Sizing.fill(80));
      nameBox.setMaxLength(256);
      nameBox.setSuggestion("…");
      nameBox.carpetGUI$focusGained().subscribe((FocusGained)(s) -> nameBox.setSuggestion(""));
      row.child(nameBox);
      FlowLayout newButton = ScreenUtils.btn(Component.translatable("gui.rulegroups.save"), Sizing.fill(18), Sizing.fill(98), () -> {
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
            this.timelineLayout.child(UIComponents.label(Component.translatable("gui.rulestack.loading").withStyle(ChatFormatting.GRAY)));
         } else {
            List<RuleStackSyncPayload.LayerInfo> layers = data.layers();
            List<RuleStackSyncPayload.LayerInfo> futureLayers = data.futureLayers();
            boolean hasPending = !data.pendingChanges().isEmpty();
            boolean hasFuture = !futureLayers.isEmpty();
            int total = (hasPending ? 1 : 0) + futureLayers.size() + layers.size() + 1;
            int pos = 0;
            if (hasPending) {
               if (this.selectedLayerId == null) {
                  this.selectedLayerId = -1;
               }

               boolean sel = Integer.valueOf(-1).equals(this.selectedLayerId);
               this.timelineLayout.child(this.timelineNode(Component.translatable("gui.rulestack.pending_changes", new Object[]{String.valueOf(data.pendingChanges().size())}).withStyle(ChatFormatting.YELLOW), (Long)null, data.pendingChanges().size(), sel, false, pos < total - 1, RuleStackScreen.NodeStyle.PENDING, this::selectPending));
               ++pos;
            }

            for(int i = 0; i < futureLayers.size(); ++i) {
               RuleStackSyncPayload.LayerInfo layer = (RuleStackSyncPayload.LayerInfo)futureLayers.get(i);
               boolean isNextRedo = i == futureLayers.size() - 1;
               int var10000 = layer.id();
               MutableComponent label = Component.literal("↩ #" + var10000 + " ").withStyle(isNextRedo ? ChatFormatting.AQUA : ChatFormatting.DARK_AQUA);
               if (!layer.message().isEmpty()) {
                  label.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE));
               }

               boolean sel = Integer.valueOf(layer.id()).equals(this.selectedLayerId);
               this.timelineLayout.child(this.timelineNode(label, layer.timestamp(), layer.changes().size(), sel, pos > 0, pos < total - 1, isNextRedo ? RuleStackScreen.NodeStyle.FUTURE_NEXT : RuleStackScreen.NodeStyle.FUTURE, () -> this.selectLayer(layer, true)));
               ++pos;
            }

            for(int i = layers.size() - 1; i >= 0; --i) {
               RuleStackSyncPayload.LayerInfo layer = (RuleStackSyncPayload.LayerInfo)layers.get(i);
               if (this.selectedLayerId == null && i == layers.size() - 1 && !hasPending) {
                  this.selectedLayerId = layer.id();
               }

               boolean sel = Integer.valueOf(layer.id()).equals(this.selectedLayerId);
               MutableComponent label = Component.literal("#" + layer.id() + " ").withStyle(ChatFormatting.YELLOW);
               if (!layer.message().isEmpty()) {
                  label.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE).withStyle(ChatFormatting.WHITE));
               }

               this.timelineLayout.child(this.timelineNode(label, layer.timestamp(), layer.changes().size(), sel, pos > 0, pos < total - 1, i == layers.size() - 1 ? RuleStackScreen.NodeStyle.HEAD : RuleStackScreen.NodeStyle.NORMAL, () -> this.selectLayer(layer, false)));
               ++pos;
            }

            this.timelineLayout.child(this.timelineNode(Component.translatable("gui.rulestack.base").withStyle(ChatFormatting.GRAY), (Long)null, 0, false, pos > 0, false, RuleStackScreen.NodeStyle.BASE, (Runnable)null));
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
            return Component.translatable("gui.rulestack.push_hint.redo", new Object[]{redoLabel}).withStyle(ChatFormatting.AQUA);
         } else {
            return hasFuture ? Component.translatable("gui.rulestack.push_hint.discard_future", new Object[]{String.valueOf(data.futureLayers().size())}).withStyle(ChatFormatting.GOLD) : null;
         }
      }
   }

   private FlowLayout timelineNode(Component label, Long timestamp, int changeCount, boolean selected, boolean topLine, boolean bottomLine, NodeStyle style, Runnable onClick) {
      FlowLayout entry = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(36));
      entry.verticalAlignment(VerticalAlignment.CENTER);
      entry.padding(Insets.right(4));
      boolean isFuture = style == RuleStackScreen.NodeStyle.FUTURE || style == RuleStackScreen.NodeStyle.FUTURE_NEXT;
      if (selected) {
         int selColor = isFuture ? 631963647 : 631963562;
         int outColor = isFuture ? 1616248831 : 1621819306;
         entry.surface(Surface.flat(selColor).and(Surface.outline(outColor)));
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
         int lineColor = isFuture ? 1722469580 : -1716868438;
         topConnector.surface(Surface.flat(lineColor));
      }

      gutter.child(topConnector);
      FlowLayout dot = UIContainers.horizontalFlow(Sizing.fixed(8), Sizing.fixed(8));
      int dotColor;
      if (selected) {
         dotColor = isFuture ? -11141121 : -10027162;
      } else if (style == RuleStackScreen.NodeStyle.FUTURE_NEXT) {
         dotColor = -11154211;
      } else if (style == RuleStackScreen.NodeStyle.FUTURE) {
         dotColor = -13408649;
      } else if (style == RuleStackScreen.NodeStyle.BASE) {
         dotColor = -1;
      } else if (style == RuleStackScreen.NodeStyle.HEAD) {
         dotColor = -15597807;
      } else if (style == RuleStackScreen.NodeStyle.PENDING) {
         dotColor = -338365;
      } else {
         dotColor = -1431655766;
      }

      dot.surface(Surface.flat(dotColor));
      gutter.child(dot);
      FlowLayout bottomConnector = UIContainers.horizontalFlow(Sizing.fixed(2), Sizing.fill(100));
      if (bottomLine) {
         int lineColor = isFuture ? 1722469580 : -1716868438;
         bottomConnector.surface(Surface.flat(lineColor));
      }

      gutter.child(bottomConnector);
      entry.child(gutter);
      FlowLayout content = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100));
      content.verticalAlignment(VerticalAlignment.CENTER);
      content.padding(Insets.left(3));
      LabelComponent lbl = UIComponents.label(label);
      if (style == RuleStackScreen.NodeStyle.FUTURE && !selected) {
         lbl.color(Color.ofArgb(-1433883990));
      } else {
         lbl.color(selected ? Color.ofArgb(-1) : Color.WHITE);
      }

      content.child(lbl);
      if (changeCount > 0 || timestamp != null) {
         String var10000 = changeCount > 0 ? changeCount + " ch" : "";
         String meta = var10000 + (timestamp != null ? (changeCount > 0 ? "  " : "") + ts(timestamp) : "");
         content.child(UIComponents.label(Component.literal(meta).withStyle(ChatFormatting.DARK_GREEN)));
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

   private void selectLayer(RuleStackSyncPayload.LayerInfo layer, boolean isFuture) {
      this.selectedLayerId = layer.id();
      this.rebuildTimeline();
      MutableComponent header = Component.literal("#" + layer.id() + " ").withStyle(ChatFormatting.YELLOW);
      if (!layer.message().isEmpty()) {
         header.append(Component.literal("\"" + layer.message() + "\"").withStyle(ChatFormatting.UNDERLINE).withStyle(ChatFormatting.WHITE));
      }

      header.append(Component.literal(" (" + layer.changes().size() + " ch)"));
      if (isFuture) {
         header.append(Component.literal(" ").append(Component.translatable("gui.rulestack.future_marker").withStyle(ChatFormatting.AQUA)));
      }

      this.rebuildChanges(layer.changes(), header, false);
   }

   private void selectPending() {
      this.selectedLayerId = -1;
      this.rebuildTimeline();
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (data != null) {
         this.rebuildChanges(data.pendingChanges(), Component.translatable("gui.rulestack.pending_changes", new Object[]{String.valueOf(data.pendingChanges().size())}).withStyle(ChatFormatting.AQUA), true);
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
         if (changes.isEmpty()) {
            this.changesLayout.child(UIComponents.label(Component.translatable("gui.rulestack.no_changes").withStyle(ChatFormatting.WHITE)));
         } else {
            for(RuleStackSyncPayload.ChangeInfo c : changes) {
               this.changesLayout.child(this.changeCard(c));
            }

         }
      }
   }

   private FlowLayout changeCard(RuleStackSyncPayload.ChangeInfo c) {
      FlowLayout card = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      card.surface(UITheme.panel().and(Surface.outline(301989887)));
      card.padding(Insets.of(4, 4, 7, 7));
      card.carpetGUI$margins(Insets.bottom(1));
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

      nameLabel.child(UIComponents.label(Component.literal(translatedName)));
      nameLabel.child(UIComponents.label(Component.literal("[" + managerId + "]").withStyle(ChatFormatting.BLUE)));
      card.child(nameLabel);
      FlowLayout valRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.content());
      valRow.gap(5);
      valRow.verticalAlignment(VerticalAlignment.CENTER);
      valRow.padding(Insets.top(3));
      valRow.child(this.valueLabel(c.prevValue(), c.prevIsDefault(), "§c"));
      valRow.child(UIComponents.label(Component.literal("->")));
      valRow.child(this.valueLabel(c.newValue(), c.newIsDefault(), "§a"));
      // T18-v2: selective rollback — pending cards get a checkbox; the bottom-right
      // button undoes exactly the checked ones. Committed history stays read-only.
      boolean isPending = this.pendingView && this.pendingRuleKeys.contains(c.ruleKey() == null ? "" : c.ruleKey());
      if (isPending) {
         final String key = c.ruleKey();
         boolean checked = this.selectedForUndo.contains(key);
         FlowLayout check = UIContainers.horizontalFlow(Sizing.fixed(16), Sizing.fixed(16));
         check.surface(Surface.flat(checked ? UITheme.BG_SELECTED : UITheme.BG_INSET)
                 .and(Surface.outline(checked ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE)));
         check.verticalAlignment(VerticalAlignment.CENTER);
         check.horizontalAlignment(HorizontalAlignment.CENTER);
         check.child(UIComponents.label(Component.literal(checked ? "✔" : "")).color(Color.WHITE));
         check.carpetGUI$cursorStyle(CursorStyle.HAND);
         check.carpetGUI$mouseDown().subscribe((MouseDown)(ev3, btn3) -> {
            if (this.selectedForUndo.contains(key)) {
               this.selectedForUndo.remove(key);
            } else {
               this.selectedForUndo.add(key);
            }
            this.refreshCardCheck(key);
            return true;
         });
         card.child(check);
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
                         String.valueOf(data.pendingChanges().size())).withStyle(ChatFormatting.AQUA),
                 true, true);
      }
   }

   private LabelComponent valueLabel(String val, boolean isDefault, String color) {
      MutableComponent comp = Component.literal(color + val);
      if (isDefault) {
         comp.append(Component.translatable("commands.rulestack.change.default_marker"));
      }

      return UIComponents.label(comp);
   }

   public void onSync() {
      RuleStackData data = CarpetGUIClient.cachedRuleStackData;
      if (this.prefabNameLabel != null) {
         String name = data != null ? data.activePrefabName() : "…";
         this.prefabNameLabel.text(Component.translatable("gui.rulestack.prefab", new Object[]{name}).withStyle(ChatFormatting.YELLOW));
      }

      if (this.prefabPanel == RuleStackScreen.PrefabPanel.LIST) {
         this.prefabDynamic.clearChildren();
         this.fillPrefabList();
      }

      this.selectedLayerId = null;
      this.rebuildTimeline();
      if (data != null && this.selectedLayerId != null) {
         if (this.selectedLayerId == -1) {
            if (data.pendingChanges().isEmpty()) {
               this.selectedLayerId = null;
               this.clearChangesPane();
            } else {
               this.selectPending();
            }
         } else {
            int id = this.selectedLayerId;
            Optional<RuleStackSyncPayload.LayerInfo> found = data.layers().stream().filter((l) -> l.id() == id).findFirst();
            if (found.isPresent()) {
               this.selectLayer((RuleStackSyncPayload.LayerInfo)found.get(), false);
               return;
            }

            Optional<RuleStackSyncPayload.LayerInfo> foundFuture = data.futureLayers().stream().filter((l) -> l.id() == id).findFirst();
            if (foundFuture.isPresent()) {
               this.selectLayer((RuleStackSyncPayload.LayerInfo)foundFuture.get(), true);
               return;
            }

            this.selectedLayerId = null;
            this.clearChangesPane();
         }

      }
   }

   private void clearChangesPane() {
      this.pendingView = false;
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
      FUTURE_NEXT;

      private static NodeStyle[] $values() {
         return new NodeStyle[]{NORMAL, PENDING, HEAD, BASE, FUTURE, FUTURE_NEXT};
      }
   }
}
