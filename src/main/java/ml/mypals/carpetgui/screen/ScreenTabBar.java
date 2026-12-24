package ml.mypals.carpetgui.screen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import ml.mypals.carpetgui.network.client.RequestFakePlayersPayload;
import ml.mypals.carpetgui.network.client.RequestRuleStackPayload;
import ml.mypals.carpetgui.screen.fakePlayer.FakePlayerScreen;
import ml.mypals.carpetgui.screen.ruleGroup.RuleGroupScreen;
import ml.mypals.carpetgui.screen.ruleStack.RuleStackScreen;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.Positioning;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

public class ScreenTabBar {
   public static void build(FlowLayout root, Tab activeTab) {
      build(root, activeTab, () -> {});
   }
   public static void build(FlowLayout root, Tab activeTab, Runnable onLayoutChanged) {
      FlowLayout tabBar = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(7));
      tabBar.surface(UITheme.inset());
      tabBar.verticalAlignment(VerticalAlignment.CENTER);
      tabBar.gap(4);
      tabBar.padding(Insets.of(3, 3, 6, 6));
      // Equal-share tabs: the window width is split between the tabs after
      // reserving room for padding, gaps and the settings gear pinned to the
      // right edge, so narrow windows / large GUI scales truncate labels
      // instead of pushing tabs (or the gear) off-screen. The cap keeps the
      // strip from stretching absurdly on very wide windows.
      int screenW = ScreenUtils.virtualWidth(Minecraft.getInstance().getWindow().getGuiScaledWidth());
      int windowW = Math.max(160, ScreenUtils.windowWidth(screenW));
      int tabCount = ScreenTabBar.Tab.values().length;
      int tabW = Math.max(36, Math.min(140, (windowW - 8 - 22 - 2 * (tabCount - 1)) / tabCount));
      int labelBudget = Math.max(24, tabW - 12);

      for(Tab tab : ScreenTabBar.Tab.values()) {
         boolean isActive = tab == activeTab;
         Component fullLabel = Component.translatable(tab.key);
         String shown = ScreenUtils.truncateWithEllipsis(fullLabel.getString(), Minecraft.getInstance().font, labelBudget);
         LabelComponent label = UIComponents.label(Component.literal(shown));
         label.maxWidth(labelBudget);
         label.color(isActive ? Color.ofArgb(UITheme.TEXT_PRIMARY) : Color.ofArgb(UITheme.TEXT_MUTED));
         label.shadow(isActive);
         FlowLayout btn = UIContainers.horizontalFlow(Sizing.fixed(tabW), Sizing.fill(100));
         btn.verticalAlignment(VerticalAlignment.CENTER);
         btn.horizontalAlignment(HorizontalAlignment.CENTER);
         btn.padding(Insets.horizontal(6));
         btn.carpetGUI$tooltip(fullLabel);
         btn.carpetGUI$cursorStyle(CursorStyle.HAND);
         // Pill tabs (mockup-C hierarchy, neutral acrylic): active tab is a
         // rounded blue-accent pill with a soft shadow + bright shadowed
         // label; inactive tabs are quiet rounded pills that lift on hover,
         // so the selected state never relies on text color alone.
         btn.surface(isActive
               ? Surface.acrylic(UITheme.BG_SELECTED, UITheme.BORDER_ACCENT, UITheme.BORDER_HIGHLIGHT, 10, true)
               : Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 10, false));
         btn.child(label);
         if (!isActive) {
            btn.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> btn.surface(
                  Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 10, false)));
            btn.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> btn.surface(
                  Surface.acrylic(UITheme.BG_ROW, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 10, false)));
            btn.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, b) -> {
               onTabClick(tab);
               Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
               return true;
            });
         }

         tabBar.child(btn);
      }

      FlowLayout settings = ScreenUtils.btn(Component.literal("⚙"), Sizing.fixed(16), Sizing.fill(80), () -> SettingsPanel.toggle(root, onLayoutChanged));
      settings.carpetGUI$positioning(Positioning.relative(100, 50));
      settings.carpetGUI$tooltip(Component.translatable("gui.settings.title"));
      tabBar.child(settings);
      root.child(0, tabBar);
   }

   private static void onTabClick(Tab tab) {
      switch (tab.ordinal()) {
         case 0:
            CarpetGUIClientPacketHandler.openRuleEditScreen(true);
            break;
         case 1:
            Minecraft.getInstance().setScreenAndShow(new RuleStackScreen());
            CarpetGUIClientPacketHandler.send(new RequestRuleStackPayload());
            break;
         case 2:
            Minecraft.getInstance().setScreenAndShow(new RuleGroupScreen());
            break;
         case 3:
            Minecraft.getInstance().setScreenAndShow(new FakePlayerScreen());
            CarpetGUIClientPacketHandler.send(new RequestFakePlayersPayload());
      }

   }

   public static enum Tab {
      RULES(0, "gui.tab.rules"),
      STACK(1, "gui.tab.stack"),
      GROUPS(2, "gui.tab.groups"),
      BOTS(3, "gui.tab.bots");

      public final int index;
      public final String key;

      private Tab(int index, String key) {
         this.index = index;
         this.key = key;
      }

      private static Tab[] $values() {
         return new Tab[]{RULES, STACK, GROUPS, BOTS};
      }
   }
}
