package ml.mypals.carpetgui.screen.ruleGroup;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import ml.mypals.carpetgui.CarpetGUIClient;
import ml.mypals.carpetgui.localCache.RulesCacheManager;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import ml.mypals.carpetgui.screen.ScreenTabBar;
import ml.mypals.carpetgui.screen.ScreenUtils;
import ml.mypals.carpetgui.ui.base.BaseOwoScreen;
import ml.mypals.carpetgui.ui.component.ButtonComponent;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.TextBoxComponent;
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
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.NotNull;

@Environment(EnvType.CLIENT)
public class RuleGroupScreen extends BaseOwoScreen<FlowLayout> {
   private FlowLayout leftContent;
   private FlowLayout rightContent;
   public boolean requestingRulesForNewGroup = false;
   private List<TextBoxComponent> currentBoxes = new ArrayList();
   private RuleGroup currentGroup;
   private OverlayContainer<FlowLayout> confirmOverlay;
   // Responsive layout state (shared ScreenUtils breakpoints).
   private boolean narrowMode = false;
   private int sidePanelWidth = 170;
   private int editorWidth = 400;
   private int lastAppliedWindowW = -1;
   private FlowLayout editorPanel;
   private ScrollContainer<FlowLayout> editorScroll;
   private ScrollContainer<FlowLayout> groupScroll;
   private FlowLayout bottomBar;

   protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
      return OwoUIAdapter.<FlowLayout>create(this, UIContainers::verticalFlow);
   }

   protected void build(FlowLayout root) {
      ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.GROUPS, this::applyPanelWidths);
   }

   protected void init() {
      super.init();
      if (this.editorPanel != null) {
         this.applyPanelWidths();
      }
   }

   private void computePanelWidths() {
      int windowW = Math.max(240, ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width)));
      this.narrowMode = ScreenUtils.isNarrow(ScreenUtils.virtualWidth(this.width)) || ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)) <= 0;
      this.sidePanelWidth = this.narrowMode ? 0 : Math.max(120, ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)));
      // Reserve body gap(6) + padding(4) so editor + group cards fit.
      this.editorWidth = this.narrowMode ? windowW - 4 : Math.max(220, windowW - this.sidePanelWidth - 10);
      if (!this.narrowMode && this.editorWidth + this.sidePanelWidth > windowW) {
         this.sidePanelWidth = Math.max(110, windowW - this.editorWidth);
      }
   }

   private int contentHeight() {
      return Math.max(140, ScreenUtils.contentHeight(ScreenUtils.virtualHeight(this.height)));
   }

   /** Group-list column width (full width in narrow single-column mode). */
   private int sideBudget() {
      return this.narrowMode ? this.editorWidth : this.sidePanelWidth;
   }

   private String truncated(String text, int budget) {
      return ScreenUtils.truncateWithEllipsis(text == null ? "" : text,
            Minecraft.getInstance().font, Math.max(24, budget));
   }

   private int bottomBarHeight() {
      return this.editorWidth < 420 ? 52 : 26;
   }

   private int editorScrollHeight() {
      int panelH = this.narrowMode ? this.contentHeight() - 76 : this.contentHeight();
      return Math.max(60, panelH - this.bottomBarHeight() - 34);
   }

   /** Re-applies breakpoint widths after the settings slider / a resize. */
   private void applyPanelWidths() {
      if (this.editorPanel == null) {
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
      this.editorPanel.sizing(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.editorWidth),
            this.narrowMode ? Sizing.fixed(Math.max(120, this.contentHeight() - 76)) : Sizing.fill(100));
      if (this.groupScroll != null && !this.narrowMode) {
         this.groupScroll.sizing(Sizing.fixed(this.sidePanelWidth), Sizing.fill(100));
      }
      if (this.editorScroll != null) {
         this.editorScroll.sizing(Sizing.fill(100), Sizing.fixed(this.editorScrollHeight()));
      }
      if (this.bottomBar != null) {
         FlowLayout rebuilt = this.buildBottomBar();
         this.bottomBar.clearChildren();
         this.bottomBar.children(new ArrayList<>(rebuilt.children()));
         this.bottomBar.sizing(Sizing.fill(100), Sizing.fixed(this.bottomBarHeight()));
      }
      this.syncBoxesToCommands();
      this.rebuildLeftPanel();
      this.rebuildRightPanel();
   }

   protected FlowLayout buildMain(FlowLayout root) {
      Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
      this.computePanelWidths();
      CarpetGUIClient.cachedManagers = RulesCacheManager.loadKnownManagers();
      List<RuleGroup> groups = RuleGroupLoader.loadAll();
      this.leftContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      this.leftContent.gap(4);
      this.leftContent.padding(Insets.of(6));
      if (!groups.isEmpty()) {
         this.currentGroup = mutableCopy((RuleGroup)groups.get(0));
      }

      this.computePanelWidths();
      this.lastAppliedWindowW = ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width));
      this.editorScroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fixed(this.editorScrollHeight()), this.leftContent);
      this.editorScroll.surface(Surface.flat(UITheme.BG_INSET));
      this.bottomBar = this.buildBottomBar();
      this.editorPanel = UIContainers.verticalFlow(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.editorWidth),
            this.narrowMode ? Sizing.fixed(Math.max(120, this.contentHeight() - 76)) : Sizing.fill(100));
      this.editorPanel.padding(Insets.of(8));
      this.editorPanel.gap(6);
      this.editorPanel.surface(UITheme.panel());
      this.editorPanel.child(this.editorScroll);
      this.editorPanel.child(this.bottomBar);
      this.rightContent = UIContainers.verticalFlow(Sizing.fill(98), Sizing.content());
      this.rightContent.gap(4);
      this.rightContent.padding(Insets.of(6));
      // Populates group entries or the empty-state card, and the editor
      // rows or its empty-state hint — never a blank dark page.
      this.rebuildRightPanel();
      this.rebuildLeftPanel();

      this.groupScroll = UIContainers.<FlowLayout>verticalScroll(
            this.narrowMode ? Sizing.fill(100) : Sizing.fixed(this.sidePanelWidth),
            this.narrowMode ? Sizing.fixed(72) : Sizing.fill(100), this.rightContent);
      this.groupScroll.surface(UITheme.panel());
      // Narrow: single column, group list folded into a strip on top of the
      // command editor. Otherwise editor + group side panel.
      FlowLayout body = this.narrowMode
            ? UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100))
            : UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(100));
      body.gap(6);
      body.padding(Insets.of(2));
      if (this.narrowMode) {
         body.child(this.groupScroll);
         body.child(this.editorPanel);
      } else {
         body.child(this.editorPanel);
         body.child(this.groupScroll);
      }
      ((FlowLayout)master.getValue()).child(body);
      root.child((UIComponent)master.getKey());
      return (FlowLayout)master.getKey();
   }

   public void onFilesDrop(@NotNull List<Path> files) {
      Path saveDir = RuleGroupLoader.GROUPS_DIR;
      int imported = 0;
      int skipped = 0;
      Minecraft mc = Minecraft.getInstance();

      for(Path path : files) {
         if (!path.getFileName().toString().toLowerCase().endsWith(".txt")) {
            ++skipped;
            continue;
         }

         String incomingBase = path.getFileName().toString().replaceFirst("(?i)\\.txt$", "");
         if (!RuleGroupLoader.isValidGroupName(incomingBase)) {
            ++skipped;
            continue;
         }
         try {
            Files.createDirectories(saveDir);
            Path target = saveDir.resolve(path.getFileName());
            if (!RuleGroupLoader.isDirectChildOfGroupsDir(target)) {
               ++skipped;
               continue;
            }
            if (Files.exists(target)) {
               // Never overwrite an existing group silently; rename the incoming file instead.
               String base = path.getFileName().toString().replaceFirst("\\.txt$", "");
               Path candidate = saveDir.resolve(base + "-imported.txt");
               int n = 2;
               while (Files.exists(candidate)) {
                  candidate = saveDir.resolve(base + "-imported-" + n + ".txt");
                  ++n;
               }
               target = candidate;
               ++skipped;
            }
            Files.copy(path, target);
            ++imported;
         } catch (IOException e) {
            RuleGroupLoader.LOGGER.error("Failed to import dropped file '{}'", path.getFileName(), e);
         }
      }

      this.rebuildRightPanel();
      if (mc.player != null && (imported > 0 || skipped > 0)) {
         final int importColor = (imported > 0 ? UITheme.SUCCESS : UITheme.WARN_AMBER) & 0xFFFFFF;
         //? if <26.1 {
         /*mc.player.displayClientMessage(Component.translatable("gui.rulegroups.import_result", imported, skipped).withStyle(style -> style.withColor(TextColor.fromRgb(importColor))), true);
         *///?} else {
         mc.player.sendOverlayMessage(Component.translatable("gui.rulegroups.import_result", imported, skipped).withStyle(style -> style.withColor(TextColor.fromRgb(importColor))));
         //?}
      }
   }

   private FlowLayout buildBottomBar() {
      // Four actions: one row when the editor is wide enough, otherwise two
      // rows of two equal buttons. Labels truncate to their button.
      boolean twoRows = this.editorWidth < 420;
      FlowLayout bar = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fixed(this.bottomBarHeight()));
      bar.padding(Insets.of(2));
      bar.gap(2);
      int btnBudget = Math.max(40, (twoRows ? this.editorWidth / 2 : this.editorWidth / 4) - 16);
      java.util.function.BiFunction<String, Runnable, FlowLayout> makeBtn = (key, action) -> {
         // Rounded pill button (neutral acrylic, blue hover lift).
         FlowLayout b = UIContainers.horizontalFlow(Sizing.fill(twoRows ? 49 : 24), Sizing.fixed(22));
         b.verticalAlignment(VerticalAlignment.CENTER);
         b.horizontalAlignment(HorizontalAlignment.CENTER);
         b.padding(Insets.horizontal(8));
         b.carpetGUI$cursorStyle(CursorStyle.HAND);
         b.surface(Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 11, false));
         LabelComponent label = UIComponents.label(Component.literal(this.truncated(
               Component.translatable(key).getString(), btnBudget)));
         label.maxWidth(btnBudget);
         label.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
         b.child(label);
         b.carpetGUI$tooltip(Component.translatable(key));
         b.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> b.surface(
               Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 11, true)));
         b.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> b.surface(
               Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 11, false)));
         b.carpetGUI$mouseDown().subscribe((MouseDown)(ev, btn) -> {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            action.run();
            return true;
         });
         return b;
      };
      FlowLayout exec = makeBtn.apply("gui.rulegroups.execute", this::executeCurrent);
      FlowLayout addCmd = makeBtn.apply("gui.rulegroups.addcommand", this::addCommandToCurrentGroup);
      FlowLayout file = makeBtn.apply("gui.rulegroups.file", () -> ScreenUtils.openFolder(RuleGroupLoader.GROUPS_DIR));
      FlowLayout newGroup = makeBtn.apply("gui.rulegroups.new", () -> {
         this.requestingRulesForNewGroup = true;
         CarpetGUIClientPacketHandler.openRuleEditScreen(false);
      });
      FlowLayout row1 = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(22));
      row1.gap(4).horizontalAlignment(HorizontalAlignment.CENTER);
      row1.child(exec);
      row1.child(addCmd);
      bar.child(row1);
      if (twoRows) {
         FlowLayout row2 = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(22));
         row2.gap(4).horizontalAlignment(HorizontalAlignment.CENTER);
         row2.child(file);
         row2.child(newGroup);
         bar.child(row2);
      } else {
         row1.child(file);
         row1.child(newGroup);
      }
      return bar;
   }

   private static RuleGroup mutableCopy(RuleGroup group) {
      return group == null ? null : new RuleGroup(group.name(), group.filePath(), new ArrayList<>(group.commands()));
   }

   /** Centered rounded empty-state card: title + hint lines. */
   private FlowLayout emptyStateCard(int textBudget, String titleKey, String... hintLines) {
      FlowLayout card = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      card.surface(Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 8, true));
      card.padding(Insets.of(14, 14, 12, 12));
      card.gap(6);
      card.horizontalAlignment(HorizontalAlignment.CENTER);
      LabelComponent title = UIComponents.label(Component.translatable(titleKey));
      title.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      title.shadow(true);
      card.child(title);
      for (String line : hintLines) {
         LabelComponent hint = UIComponents.label(Component.literal(this.truncated(line, textBudget)));
         hint.maxWidth(Math.max(40, textBudget));
         hint.color(Color.ofArgb(UITheme.TEXT_SECONDARY));
         hint.carpetGUI$tooltip(Component.literal(line));
         card.child(hint);
      }
      return card;
   }

   /** Rebuilds the left rows from scratch so every textbox is bound 1:1 to its command. */
   private void rebuildLeftPanel() {
      if (this.leftContent == null) {
         return;
      }
      this.leftContent.clearChildren();
      this.currentBoxes = new ArrayList<>();
      if (this.currentGroup == null) {
         this.leftContent.child(this.emptyStateCard(this.editorWidth - 70, "gui.rulegroups.empty",
               Component.translatable("gui.rulegroups.empty.hint2").getString(),
               Component.translatable("gui.rulegroups.empty.hint",
                     RuleGroupLoader.GROUPS_DIR.toString()).getString()));
      } else if (this.currentGroup.commands().isEmpty()) {
         this.leftContent.child(this.emptyStateCard(this.editorWidth - 70, "gui.rulegroups.no_commands",
               Component.translatable("gui.rulegroups.no_commands.hint").getString()));
      } else {
         for (RuleCommand cmd : this.currentGroup.commands()) {
            this.leftContent.child(this.buildRow(cmd, this.currentBoxes));
         }
      }
   }

   /**
    * Folds current textbox contents back into the command list. Index-based, but
    * only ever called while boxes and commands are parallel (rebuildLeftPanel
    * re-establishes that after every structural change such as deleting a row).
    */
   private void syncBoxesToCommands() {
      if (this.currentGroup == null) {
         return;
      }
      List<RuleCommand> cmds = this.currentGroup.commands();
      List<RuleCommand> updated = new ArrayList<>(cmds.size());
      for (int i = 0; i < cmds.size(); i++) {
         RuleCommand cm = cmds.get(i);
         String val = i < this.currentBoxes.size() ? this.currentBoxes.get(i).getValue() : cm.value();
         updated.add(new RuleCommand(cm.id(), cm.prefix(), cm.ruleName(), val, cm.locked(), cm.removeDefault(), cm.understandable()));
      }
      this.currentGroup = new RuleGroup(this.currentGroup.name(), this.currentGroup.filePath(), updated);
   }

   private void addCommandToCurrentGroup() {
      if (this.currentGroup != null) {
         this.syncBoxesToCommands();
         int id = this.currentGroup.commands().stream().mapToInt(RuleCommand::id).max().orElse(-1) + 1;
         this.currentGroup.commands().add(new RuleCommand(id, null, null, "", false, false));
         this.rebuildLeftPanel();
      }
   }

   private void saveCurrent() {
      if (this.currentGroup != null) {
         this.syncBoxesToCommands();
         if (!RuleGroupLoader.save(this.currentGroup)) {
            this.showOverlayMessage(Component.translatable("gui.rulegroups.save_failed").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
         }
      }
   }

   private void showOverlayMessage(Component msg) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         //? if <26.1 {
         /*mc.player.displayClientMessage(msg, true);
         *///?} else {
         mc.player.sendOverlayMessage(msg);
         //?}
      }
   }

   private void executeCurrent() {
      if (this.currentGroup == null) {
         return;
      }
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.getConnection() == null) {
         this.showOverlayMessage(Component.translatable("gui.tip.not_connected").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
         return;
      }
      this.syncBoxesToCommands();
      List<String> lines = new ArrayList<>();
      List<String> customLines = new ArrayList<>();
      for (RuleCommand cmd : this.currentGroup.commands()) {
         String result = cmd.toCommand(cmd.value());
         if (result == null || result.isBlank()) {
            continue;
         }
         lines.add(result);
         if (cmd.needsExecutionConfirmation()) {
            customLines.add(result);
         }
      }
      if (lines.isEmpty()) {
         return;
      }
      // Imported group files can contain arbitrary commands (/op, /stop, ...).
      // Plain manager/gamerule assignments run directly; anything else needs an
      // explicit confirmation listing exactly what will be sent.
      if (customLines.isEmpty()) {
         this.doExecute(lines);
      } else {
         this.showCustomCommandConfirmation(customLines, () -> this.doExecute(lines));
      }
   }

   private void doExecute(List<String> lines) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player == null || mc.getConnection() == null) {
         this.showOverlayMessage(Component.translatable("gui.tip.not_connected").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
         return;
      }
      int sent = 0;
      for (String result : lines) {
         //? if <1.19 {
         /*mc.getConnection().send(new net.minecraft.network.protocol.game.ServerboundChatPacket(result));
         *///?} else {
         if (result.startsWith("/")) {
            mc.getConnection().sendCommand(result.substring(1));
         } else {
            mc.getConnection().sendChat(result);
         }
         //?}
         ++sent;
      }
      // Commands are fire-and-forget: there is no ack channel, so say "sent",
      // not "applied" — a server rejection shows up in chat.
      this.showOverlayMessage(Component.translatable("gui.rulegroups.execute_sent", sent).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))));
   }

   private void showCustomCommandConfirmation(List<String> customLines, Runnable onConfirm) {
      this.hideConfirmation();
      int dialogW = Math.max(180, Math.min(280,
            Math.min(ScreenUtils.contentWidth(ScreenUtils.virtualWidth(this.width)), ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width)) - 16)));
      FlowLayout dialog = UIContainers.verticalFlow(Sizing.fixed(dialogW), Sizing.content());
      dialog.surface(UITheme.dialog())
            .alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
      dialog.padding(Insets.of(6));
      dialog.gap(4);
      dialog.child(UIComponents.label(Component.literal(this.truncated(
            Component.translatable("gui.rulegroups.confirm_custom.title").getString(), dialogW - 16)))
            .color(Color.ofArgb(UITheme.WARN_AMBER)).shadow(true));
      dialog.child(UIComponents.label(Component.literal(this.truncated(
            Component.translatable("gui.rulegroups.confirm_custom.body", customLines.size()).getString(), dialogW - 16)))
            .color(Color.ofArgb(UITheme.TEXT_PRIMARY)));
      int shown = 0;
      for (String line : customLines) {
         if (++shown > 8) {
            dialog.child(UIComponents.label(Component.literal("… +" + (customLines.size() - 8))).color(Color.ofArgb(UITheme.TEXT_SECONDARY)));
            break;
         }
         String display = this.truncated(line, dialogW - 16);
         ml.mypals.carpetgui.ui.component.LabelComponent lineLabel =
               UIComponents.label(Component.literal(display)).color(Color.ofArgb(UITheme.DANGER));
         lineLabel.maxWidth(Math.max(60, dialogW - 16));
         lineLabel.carpetGUI$tooltip(Component.literal(line));
         dialog.child(lineLabel);
      }
      FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fill(90), Sizing.fixed(26));
      buttons.gap(8).horizontalAlignment(HorizontalAlignment.CENTER);
      ButtonComponent cancel = UIComponents.button(Component.literal(this.truncated(
            Component.translatable("gui.rulegroups.cancel").getString(), dialogW / 2 - 18)), (b) -> this.hideConfirmation());
      cancel.sizing(Sizing.fill(45), Sizing.fixed(22));
      ButtonComponent confirm = UIComponents.button(Component.literal(this.truncated(
            Component.translatable("gui.rulegroups.confirm_custom.execute").getString(), dialogW / 2 - 18))
            .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), (b) -> {
         this.hideConfirmation();
         onConfirm.run();
      });
      confirm.sizing(Sizing.fill(45), Sizing.fixed(22));
      buttons.child(cancel);
      buttons.child(confirm);
      dialog.child(buttons);
      this.confirmOverlay = UIContainers.<FlowLayout>overlay(dialog);
      this.confirmOverlay.surface(Surface.flat(UITheme.BG_SCRIM));
      this.confirmOverlay.closeOnClick(true);
      FlowLayout root = (FlowLayout)this.uiAdapter.rootComponent;
      root.child(root.children().size(), this.confirmOverlay);
   }

   private void hideConfirmation() {
      if (this.confirmOverlay != null && this.confirmOverlay.carpetGUI$parent() != null) {
         this.confirmOverlay.carpetGUI$parent().removeChild(this.confirmOverlay);
      }
      this.confirmOverlay = null;
   }

   @Override
   public void removed() {
      this.hideConfirmation();
      super.removed();
   }

   private FlowLayout buildGroupEntry(RuleGroup group) {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(26));
      row.padding(Insets.horizontal(8));
      boolean selected = this.currentGroup != null && this.currentGroup.name().equals(group.name());
      row.surface(selected
            ? Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 7, true)
            : Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 7, false));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.horizontalAlignment(HorizontalAlignment.CENTER);
      row.carpetGUI$cursorStyle(CursorStyle.HAND);
      int nameBudget = Math.max(48, this.sideBudget() - 34);
      String displayName = ScreenUtils.truncateWithEllipsis(group.name(), Minecraft.getInstance().font, nameBudget);
      UIComponent nameLabel = UIComponents.label(Component.literal(displayName)).color(Color.ofArgb(UITheme.TEXT_PRIMARY)).carpetGUI$horizontalSizing(Sizing.fixed(nameBudget));
      nameLabel.tooltip(Component.literal(group.name()));
      row.child(nameLabel);
      row.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         this.setGroup(group);
         this.rebuildRightPanel();
         return true;
      });
      FlowLayout del = ScreenUtils.buildSpriteToggle(ScreenUtils.NO, 10, 11, (wrapper) -> {
         boolean wasCurrent = this.currentGroup != null && this.currentGroup.name().equals(group.name());
         RuleGroupLoader.delete(group);
         if (wasCurrent) {
            // Clear selection before rebuilding so rebuildRightPanel picks the
            // next group (or none) and refreshes the left panel to match.
            this.currentGroup = null;
            this.leftContent.clearChildren();
            this.currentBoxes = new ArrayList<>();
         }
         this.rebuildRightPanel();
      });
      del.sizing(Sizing.fixed(14), Sizing.fixed(14));
      row.child(del);
      return row;
   }

   private void rebuildRightPanel() {
      if (this.rightContent == null) {
         return;
      }
      List<RuleGroup> groups = RuleGroupLoader.loadAll();
      boolean currentStillExists = this.currentGroup != null
            && groups.stream().anyMatch((g) -> g.name().equals(this.currentGroup.name()));
      if (!currentStillExists) {
         // Deleted (or never selected): fall back to the first remaining group
         // and rebuild the left panel so UI and currentGroup cannot diverge.
         this.currentGroup = groups.isEmpty() ? null : mutableCopy(groups.get(0));
         this.rebuildLeftPanel();
      }
      this.rightContent.clearChildren();
      if (groups.isEmpty()) {
         this.rightContent.child(this.emptyStateCard(this.sideBudget() - 50, "gui.rulegroups.no_commands",
               Component.translatable("gui.rulegroups.empty.hint2").getString()));
      }
      for (RuleGroup group : groups) {
         this.rightContent.child(this.buildGroupEntry(group));
      }
   }

   private FlowLayout buildRow(RuleCommand cmd, List<TextBoxComponent> valueBoxes) {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(99), Sizing.fixed(20));
      row.padding(Insets.horizontal(6));
      row.gap(4);
      row.surface(Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.horizontalAlignment(HorizontalAlignment.LEFT);
      row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> row.surface(
            Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false)));
      row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> row.surface(
            Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false)));
      String text = cmd.value() != null ? cmd.value() : "";
      TextBoxComponent box;
      int rowW = Math.max(200, this.editorWidth - 16);
      if (cmd.prefix() != null) {
         int prefixW = ScreenUtils.isCompact(ScreenUtils.virtualWidth(this.width)) || this.narrowMode ? 46 : 62;
         int nameW = Math.max(64, Math.min(190, rowW * 38 / 100));
         int boxW = Math.max(56, rowW - prefixW - nameW - 16);
         ml.mypals.carpetgui.ui.component.LabelComponent prefixLabel = UIComponents.label(
               Component.literal(this.truncated(cmd.prefix(), prefixW - 4))
               .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF))));
         prefixLabel.maxWidth(prefixW - 4);
         prefixLabel.carpetGUI$horizontalSizing(Sizing.fixed(prefixW));
         prefixLabel.carpetGUI$tooltip(Component.literal(cmd.prefix()));
         row.child(prefixLabel);
         String translatedName = cmd.ruleName();
         RuleData ruleData = findRuleData(cmd);
         if (ruleData != null && ruleData.localName != null && !ruleData.localName.isEmpty()) {
            translatedName = ruleData.localName;
         }

         String displayName = ScreenUtils.truncateWithEllipsis(translatedName, Minecraft.getInstance().font, nameW - 4);
         UIComponent nameLabel = UIComponents.label(Component.literal(displayName)).color(cmd.locked() || cmd.removeDefault() ? Color.ofArgb(UITheme.MODIFIED_GOLD) : Color.ofArgb(UITheme.TEXT_PRIMARY)).carpetGUI$horizontalSizing(Sizing.fixed(nameW));
         String defaultHint = cmd.removeDefault() ? Component.translatable("gui.tip.remove_default").getString()
               : cmd.locked() ? Component.translatable("gui.tip.default").getString() : "";
         nameLabel.tooltip(Component.literal(defaultHint + translatedName));
         row.child(nameLabel);
         box = UIComponents.textBox(Sizing.fixed(boxW));
      } else {
         box = UIComponents.textBox(Sizing.fixed(Math.max(80, rowW - 16)));
      }

      box.carpetGUI$focusGained().subscribe((FocusGained)(focusSource) -> Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)));
      box.carpetGUI$focusLost().subscribe(this::saveCurrent);
      box.setMaxLength(114514);
      box.text(text);
      valueBoxes.add(box);
      row.child(box);
      TextBoxComponent capturedBox = box;
      FlowLayout delRow = ScreenUtils.buildSpriteToggle(ScreenUtils.NO, 10, 11, (wrapper) -> {
         if (this.currentGroup == null) {
            return;
         }
         // Capture the row index from its textbox, fold pending edits in, then
         // rebuild every row: removing only the UI row left currentBoxes longer
         // than commands, so later saves/executes read the wrong box per command.
         int index = this.currentBoxes.indexOf(capturedBox);
         this.syncBoxesToCommands();
         if (index >= 0 && index < this.currentGroup.commands().size()) {
            this.currentGroup.commands().remove(index);
         } else {
            this.currentGroup.commands().remove(cmd);
         }
         this.rebuildLeftPanel();
         this.saveCurrent();
      });
      delRow.sizing(Sizing.fixed(12), Sizing.fixed(12));
      row.child(delRow);
      return row;
   }

   private void setGroup(RuleGroup group) {
      if (group == null) {
         return;
      }
      if (this.currentGroup != null && !this.currentGroup.name().equals(group.name())) {
         // Persist pending textbox edits of the group we are leaving.
         this.saveCurrent();
      }
      this.currentGroup = mutableCopy(group);
      this.rebuildLeftPanel();
   }

   /**
    * Finds the cached rule for a command, matching on manager + name so two
    * managers exposing the same rule name do not cross-wire. Falls back to a
    * name-only match only when it is unambiguous.
    */
   private static RuleData findRuleData(RuleCommand cmd) {
      if (cmd.ruleName() == null) {
         return null;
      }
      RuleData nameOnly = null;
      int nameMatches = 0;
      for (RuleData rule : CarpetGUIClient.cachedCompleteRules.values()) {
         if (rule == null || !cmd.ruleName().equals(rule.name)) {
            continue;
         }
         nameMatches++;
         nameOnly = rule;
         boolean managerMatches = "gamerule".equals(cmd.prefix())
               ? rule.isGamerule
               : cmd.prefix() != null && cmd.prefix().equalsIgnoreCase(rule.manager);
         if (managerMatches) {
            return rule;
         }
      }
      return nameMatches == 1 ? nameOnly : null;
   }
}
