package ml.mypals.carpetgui.screen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.SliderComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.OverlayContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.ParentUIComponent;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

public class SettingsPanel {
   private static OverlayContainer<FlowLayout> current;

   public static void toggle(FlowLayout outline, Runnable onLayoutChanged) {
      if (isOpen(outline.carpetGUI$parent())) {
         close();
      } else {
         open(outline, onLayoutChanged);
      }
   }

   public static boolean isOpen(ParentUIComponent root) {
      return current != null && root != null && current.carpetGUI$parent() == root;
   }

   public static void close() {
      if (current != null) {
         current.carpetGUI$remove();
      }

      current = null;
   }

   private static void open(FlowLayout outline, Runnable onLayoutChanged) {
      ParentUIComponent root = outline.carpetGUI$parent();
      if (root instanceof FlowLayout) {
         current = create(outline, onLayoutChanged);
         ((FlowLayout)root).child(current);
      }
   }

   private static final int SLIDER_WIDTH = 80;
   private static final int COLUMN_GAP = 6;
   private static final String[] SLIDER_KEYS = new String[]{"gui.settings.ui_scale"};

   private static OverlayContainer<FlowLayout> create(FlowLayout outline, Runnable onLayoutChanged) {
      Font font = Minecraft.getInstance().font;
      int labelWidth = 0;
      for(String key : SLIDER_KEYS) {
         labelWidth = Math.max(labelWidth, font.width(Component.translatable(key)));
      }

      int valueWidth = font.width(percent(CarpetGUIConfigManager.MAX_UI_SCALE));
      // Clamp the panel inside the window: shrink the slider first, then the
      // label column (its text truncates), so a narrow window / large GUI
      // scale never pushes the dialog off-screen.
      int screenW = ScreenUtils.virtualWidth(Minecraft.getInstance().getWindow().getGuiScaledWidth());
      int maxInner = Math.max(120, Math.min(ScreenUtils.contentWidth(screenW), ScreenUtils.windowWidth(screenW)) - 28);
      int sliderWidth = SLIDER_WIDTH;
      if (labelWidth + sliderWidth + valueWidth + COLUMN_GAP * 2 > maxInner) {
         sliderWidth = Math.max(44, maxInner - labelWidth - valueWidth - COLUMN_GAP * 2);
      }
      if (labelWidth + sliderWidth + valueWidth + COLUMN_GAP * 2 > maxInner) {
         labelWidth = Math.max(36, maxInner - sliderWidth - valueWidth - COLUMN_GAP * 2);
      }
      int innerWidth = labelWidth + sliderWidth + valueWidth + COLUMN_GAP * 2;
      FlowLayout panel = UIContainers.verticalFlow(Sizing.fixed(innerWidth + 12), Sizing.content());
      panel.surface(UITheme.dialog()).alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
      panel.padding(Insets.of(6));
      panel.gap(4);
      LabelComponent title = UIComponents.label(Component.literal(ScreenUtils.truncateWithEllipsis(
            Component.translatable("gui.settings.title").getString(), font, innerWidth)));
      title.color(Color.ofArgb(UITheme.TEXT_PRIMARY)).shadow(true);
      title.carpetGUI$tooltip(Component.translatable("gui.settings.title"));
      panel.child(title);
      Runnable onChanged = () -> {
         ScreenUtils.applyMenuSize(outline);
         onLayoutChanged.run();
      };
      List<Runnable> syncs = new ArrayList();
      panel.child(sliderRow(labelWidth, sliderWidth, valueWidth, "gui.settings.ui_scale", CarpetGUIConfigManager.MIN_UI_SCALE, CarpetGUIConfigManager.MAX_UI_SCALE, () -> CarpetGUIConfigManager.uiScale, CarpetGUIConfigManager::setUiScale, () -> {}, syncs, true));
      // T9: window mode is a choice, not a slider — players want fullscreen OR
      // centered window, nothing in between. Two presets, click to apply + persist.
      FlowLayout modeRow = UIContainers.horizontalFlow(Sizing.fixed(innerWidth), Sizing.fixed(16));
      modeRow.gap(COLUMN_GAP).horizontalAlignment(HorizontalAlignment.CENTER);
      modeRow.carpetGUI$margins(Insets.top(4));
      int modeBtn = (innerWidth - COLUMN_GAP) / 2;
      modeRow.child(ScreenUtils.btn(btnLabel("gui.settings.mode_fullscreen", modeBtn), Sizing.fixed(modeBtn), Sizing.fill(100), () -> {
         CarpetGUIConfigManager.setMenuSize(100, 100);
         syncs.forEach(Runnable::run);
         onChanged.run();
      }));
      modeRow.child(ScreenUtils.btn(btnLabel("gui.settings.mode_window", modeBtn), Sizing.fixed(modeBtn), Sizing.fill(100), () -> {
         CarpetGUIConfigManager.setMenuSize(72, 70);
         syncs.forEach(Runnable::run);
         onChanged.run();
      }));
      panel.child(modeRow);
      int buttonWidth = (innerWidth - COLUMN_GAP) / 2;
      FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fixed(innerWidth), Sizing.fixed(16));
      buttons.gap(COLUMN_GAP).horizontalAlignment(HorizontalAlignment.CENTER);
      buttons.carpetGUI$margins(Insets.top(4));
      buttons.child(ScreenUtils.btn(btnLabel("gui.settings.reset", buttonWidth).copy().withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), Sizing.fixed(buttonWidth), Sizing.fill(100), () -> {
         CarpetGUIConfigManager.resetUiConfig();
         syncs.forEach(Runnable::run);
         onChanged.run();
      }));
      buttons.child(ScreenUtils.btn(btnLabel("gui.settings.close", buttonWidth), Sizing.fixed(buttonWidth), Sizing.fill(100), SettingsPanel::close));
      panel.child(buttons);
      OverlayContainer<FlowLayout> overlay = UIContainers.<FlowLayout>overlay(panel);
      overlay.surface(Surface.flat(UITheme.BG_SCRIM));
      overlay.closeOnClick(true);
      return overlay;
   }

   /** Button label truncated to the button's inner width (full text stays in the tooltip). */
   private static Component btnLabel(String key, int buttonWidth) {
      return Component.literal(ScreenUtils.truncateWithEllipsis(
            Component.translatable(key).getString(), Minecraft.getInstance().font, Math.max(24, buttonWidth - 6)));
   }

   private static FlowLayout sliderRow(int labelWidth, int sliderWidth, int valueWidth, String key, int min, int max, IntSupplier getter, IntConsumer setter, Runnable onChanged, List<Runnable> syncs, boolean applyOnRelease) {
      FlowLayout row = UIContainers.horizontalFlow(Sizing.content(), Sizing.fixed(14));
      row.verticalAlignment(VerticalAlignment.CENTER);
      row.gap(COLUMN_GAP);
      FlowLayout labelBox = UIContainers.horizontalFlow(Sizing.fixed(labelWidth), Sizing.fill(100));
      labelBox.verticalAlignment(VerticalAlignment.CENTER);
      LabelComponent rowLabel = UIComponents.label(Component.literal(ScreenUtils.truncateWithEllipsis(
            Component.translatable(key).getString(), Minecraft.getInstance().font, labelWidth)));
      rowLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      rowLabel.maxWidth(labelWidth);
      rowLabel.carpetGUI$tooltip(Component.translatable(key));
      labelBox.child(rowLabel);
      row.child(labelBox);
      LabelComponent valueLabel = UIComponents.label(percent(getter.getAsInt()));
      valueLabel.color(Color.ofArgb(UITheme.ACCENT));
      SliderComponent slider = UIComponents.slider(Sizing.fixed(sliderWidth), min, max, getter.getAsInt());
      slider.onChanged((value) -> {
         if (applyOnRelease) {
            valueLabel.text(percent(value));
         } else {
            setter.accept(value);
            valueLabel.text(percent(getter.getAsInt()));
            onChanged.run();
         }
      });
      slider.onReleased(() -> {
         if (applyOnRelease) {
            setter.accept(slider.value());
            onChanged.run();
         }

         CarpetGUIConfigManager.saveUiConfig();
      });
      row.child(slider);
      FlowLayout valueBox = UIContainers.horizontalFlow(Sizing.fixed(valueWidth), Sizing.fill(100));
      valueBox.alignment(HorizontalAlignment.RIGHT, VerticalAlignment.CENTER);
      valueBox.child(valueLabel);
      row.child(valueBox);
      syncs.add(() -> {
         slider.value(getter.getAsInt());
         valueLabel.text(percent(getter.getAsInt()));
      });
      return row;
   }

   private static Component percent(int value) {
      return Component.literal(value + "%");
   }
}
