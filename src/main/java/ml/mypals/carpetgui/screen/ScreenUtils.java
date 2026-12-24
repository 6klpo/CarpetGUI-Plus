package ml.mypals.carpetgui.screen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.screen.ruleGroup.RuleGroupLoader;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import ml.mypals.carpetgui.ui.component.ButtonComponent;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.TextBoxComponent;
import ml.mypals.carpetgui.ui.component.TextureComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.OverlayContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.ParentUIComponent;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;

public class ScreenUtils {
   public static final Identifier RESET = rl("ui/reset.png");
   public static final Identifier NO = rl("ui/x.png");
   public static final Identifier LOCK_ON = rl("ui/lock.png");
   public static final Identifier LOCK_OFF = rl("ui/unlock.png");
   public static final Identifier LOVE_ON = rl("ui/loved.png");
   public static final Identifier LOVE_OFF = rl("ui/love.png");
   public static final Identifier TRUE_TEX = rl("ui/true_t.png");
   public static final Identifier FALSE_TEX = rl("ui/false_t.png");

   public static boolean isKeyDown(int keyCode) {
      //? if >=26.3 {
      /*return InputConstants.isKeyDown(keyCode);
      *///?} elif >=1.21.9 {
      return InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), keyCode);
      //?} else {
      /*com.mojang.blaze3d.platform.Window win = Minecraft.getInstance().getWindow();
      return InputConstants.isKeyDown(win.getWindow(), keyCode);
      *///?}
   }

   /**
    * Opens a folder in the OS file manager, creating it first so the call does
    * not silently fail on a fresh install. The 26.3 branch mirrors the existing
    * Blaze3D.openPath usage; older versions use Util.getPlatform().openFile
    * (the stonecutter replacement only rewrites the exact GROUPS_DIR call form,
    * so the conditional here is what keeps every version self-consistent).
    */
   public static void openFolder(Path dir) {
      try {
         Files.createDirectories(dir);
      } catch (IOException ignored) {
         // Still try to open; the platform call below is a no-op if it is missing.
      }
      //? if >=26.3 {
      /*com.mojang.blaze3d.Blaze3D.openPath(dir);
      *///?} else {
      Util.getPlatform().openFile(dir.toFile());
      //?}
   }

   public static FlowLayout buildSpriteToggle(Identifier initTex, int w, int h, Consumer<FlowLayout> onClick) {
      FlowLayout wrapper = UIContainers.horizontalFlow(Sizing.fixed(w + 2), Sizing.fixed(h));
      wrapper.verticalAlignment(VerticalAlignment.CENTER);
      wrapper.horizontalAlignment(HorizontalAlignment.CENTER);
      wrapper.carpetGUI$cursorStyle(CursorStyle.HAND);
      // Bare icons gave no hover affordance; a rounded chip lifts under
      // the mouse and disappears at rest, so rows stay clean. Size is
      // unchanged, so callers' control-width math still holds.
      wrapper.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> wrapper.surface(
            Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 5, false)));
      wrapper.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> wrapper.surface(Surface.BLANK));
      wrapper.child(makeTexture(initTex, w, h));
      wrapper.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         onClick.accept(wrapper);
         return true;
      });
      return wrapper;
   }

   // ------------------------------------------------------------------
   // Adaptive window sizing (shared API).
   //
   // All screenW/screenH parameters below are LAYOUT (virtual) pixels:
   // the space the UI tree is inflated with, i.e. the GUI-scaled screen
   // size divided by the uiScale factor (see OwoUIAdapter). Callers that
   // only have Screen.width/height must convert first with
   // virtualWidth/virtualHeight, or every breakpoint and fixed size will
   // be off by the uiScale factor. makeMasterContainer and
   // refreshMasterContainer take raw Screen.width/height and convert
   // internally, matching their existing call sites.
   // ------------------------------------------------------------------

   /** Smallest master-window width in layout pixels. */
   public static final int WINDOW_MIN_WIDTH = 300;
   /** Largest master-window width in layout pixels. */
   public static final int WINDOW_MAX_WIDTH = 980;
   /** Smallest master-window height in layout pixels. */
   public static final int WINDOW_MIN_HEIGHT = 200;
   /** Largest master-window height in layout pixels. */
   public static final int WINDOW_MAX_HEIGHT = 640;
   /** Total screen margin kept around the master window (4px per side). */
   public static final int WINDOW_SCREEN_INSET = 8;
   /** windowWidth below this is the single-column (narrow) layout. */
   public static final int NARROW_WINDOW_WIDTH = 560;
   /** windowWidth below this is the compact layout. */
   public static final int COMPACT_WINDOW_WIDTH = 760;
   /** Horizontal padding reserved inside the master window. */
   public static final int CONTENT_HORIZONTAL_PADDING = 24;
   /**
    * Share of the master-window height reserved for the tab bar that
    * ScreenTabBar inserts as outline child 0 (Sizing.fill(7)). The content
    * area takes the exact remainder, so tab bar + content == window height
    * with no rounding gap. If the tab bar height ever changes, change this
    * with it.
    */
   public static final int TAB_BAR_HEIGHT_PERCENT = 7;

   /** Outline -> content, so resize/menu changes can re-apply fixed sizes. */
   private static final Map<FlowLayout, FlowLayout> MASTER_CONTENT = new WeakHashMap<>();

   /** Converts a GUI-scaled screen width to layout (virtual) pixels. */
   public static int virtualWidth(int screenW) {
      return Math.max(0, Math.round((float)screenW * 100.0F / (float)Math.max(1, CarpetGUIConfigManager.uiScale)));
   }

   /** Converts a GUI-scaled screen height to layout (virtual) pixels. */
   public static int virtualHeight(int screenH) {
      return Math.max(0, Math.round((float)screenH * 100.0F / (float)Math.max(1, CarpetGUIConfigManager.uiScale)));
   }

   /**
    * Master-window width for a layout-space screen width: menuWidth% of the
    * screen, clamped to [min(300, screenW-8), min(980, screenW-8)]. Below
    * 340px the window simply takes screenW-8 (near-fullscreen) instead of
    * squeezing a percentage of an already tiny screen.
    */
   public static int windowWidth(int screenW) {
      int available = Math.max(0, screenW - WINDOW_SCREEN_INSET);
      if (screenW < WINDOW_MIN_WIDTH + 40) {
         return available;
      }
      int desired = Math.round((float)screenW * (float)CarpetGUIConfigManager.menuWidth / 100.0F);
      int lo = Math.min(WINDOW_MIN_WIDTH, available);
      int hi = Math.min(WINDOW_MAX_WIDTH, available);
      return Math.max(lo, Math.min(hi, desired));
   }

   /**
    * Master-window height for a layout-space screen height: menuHeight% of
    * the screen, clamped to [min(200, screenH-8), min(640, screenH-8)].
    * (No near-fullscreen special case: the clamp interval already collapses
    * to screenH-8 once screenH-8 drops below 200.)
    */
   public static int windowHeight(int screenH) {
      int available = Math.max(0, screenH - WINDOW_SCREEN_INSET);
      int desired = Math.round((float)screenH * (float)CarpetGUIConfigManager.menuHeight / 100.0F);
      int lo = Math.min(WINDOW_MIN_HEIGHT, available);
      int hi = Math.min(WINDOW_MAX_HEIGHT, available);
      return Math.max(lo, Math.min(hi, desired));
   }

   /** True when the master window is too narrow for a side panel. */
   public static boolean isNarrow(int screenW) {
      return windowWidth(screenW) < NARROW_WINDOW_WIDTH;
   }

   /** True when the master window should use compact panel widths. */
   public static boolean isCompact(int screenW) {
      return windowWidth(screenW) < COMPACT_WINDOW_WIDTH;
   }

   /**
    * Width for a page's left/side panel.
    *
    * <p><b>0 means single-column</b>: in the narrow layout there is no side
    * panel, and the page must stack its panels vertically (or hide the side
    * panel behind a toggle) instead of mounting a 0px panel. Compact layout
    * gets a fixed 150px panel; the regular layout gets 28% of the window
    * clamped to [170, 260].
    */
   public static int leftPanelWidth(int screenW) {
      if (isNarrow(screenW)) {
         return 0;
      }
      if (isCompact(screenW)) {
         return 150;
      }
      int desired = Math.round((float)windowWidth(screenW) * 0.28F);
      return Math.max(170, Math.min(260, desired));
   }

   /** Usable content width inside the master window (window minus padding). */
   public static int contentWidth(int screenW) {
      return Math.max(0, windowWidth(screenW) - CONTENT_HORIZONTAL_PADDING);
   }

   /** Tab-bar height inside a master window of the given layout height. */
   public static int tabBarHeight(int screenH) {
      return Math.round((float)windowHeight(screenH) * (float)TAB_BAR_HEIGHT_PERCENT / 100.0F);
   }

   /** Content-area height: the master window minus the tab-bar strip. */
   public static int contentHeight(int screenH) {
      return Math.max(0, windowHeight(screenH) - tabBarHeight(screenH));
   }

   /**
    * Builds the centered master window (outline) and its content row.
    * {@code w}/{@code h} are the raw Screen.width/height; they are converted
    * to layout pixels here. The outline gets a fixed pixel size from
    * {@link #windowWidth}/{@link #windowHeight} (not a bare fill%, which had
    * no pixel floor/ceiling and squeezed or stretched without bound), and
    * the content row fills the height remaining under the tab bar. Because
    * the size is fixed, it is re-applied on window resize by
    * {@link #refreshMasterContainer} (called from BaseOwoScreen.init) and on
    * menu-size/uiScale changes by {@link #applyMenuSize}.
    */
   public static Map.Entry<FlowLayout, FlowLayout> makeMasterContainer(int w, int h, FlowLayout root) {
      int screenW = virtualWidth(w);
      int screenH = virtualHeight(h);
      FlowLayout outline = UIContainers.verticalFlow(
         Sizing.fixed(windowWidth(screenW)), Sizing.fixed(windowHeight(screenH)));
      outline.surface(UITheme.window());
      FlowLayout content = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(contentHeight(screenH)));
      outline.padding(Insets.none());
      root.padding(Insets.none());
      root.horizontalAlignment(HorizontalAlignment.CENTER);
      root.verticalAlignment(VerticalAlignment.CENTER);
      root.surface(UITheme.screenVeil());
      outline.child(content);
      synchronized (MASTER_CONTENT) {
         MASTER_CONTENT.put(outline, content);
      }
      return Map.entry(outline, content);
   }

   private static void applyMasterSize(FlowLayout outline, int screenW, int screenH) {
      outline.sizing(Sizing.fixed(windowWidth(screenW)), Sizing.fixed(windowHeight(screenH)));
      FlowLayout content;
      synchronized (MASTER_CONTENT) {
         content = MASTER_CONTENT.get(outline);
      }
      if (content != null) {
         content.sizing(Sizing.fill(100), Sizing.fixed(contentHeight(screenH)));
      }
   }

   /**
    * Re-applies the fixed master-window size after a menu-size or uiScale
    * change (SettingsPanel). Reads the current GUI-scaled window size and
    * converts it to layout pixels; a no-op before the client window exists.
    */
   public static void applyMenuSize(FlowLayout outline) {
      if (outline == null || Minecraft.getInstance() == null || Minecraft.getInstance().getWindow() == null) {
         return;
      }
      int screenW = virtualWidth(Minecraft.getInstance().getWindow().getGuiScaledWidth());
      int screenH = virtualHeight(Minecraft.getInstance().getWindow().getGuiScaledHeight());
      applyMasterSize(outline, screenW, screenH);
   }

   /**
    * Re-applies the fixed master-window size for the outline mounted under
    * {@code root} after a window resize. {@code w}/{@code h} are the raw
    * Screen.width/height. No-op when the root holds no master container.
    */
   public static void refreshMasterContainer(ParentUIComponent root, int w, int h) {
      if (root == null) {
         return;
      }
      int screenW = virtualWidth(w);
      int screenH = virtualHeight(h);
      for (ml.mypals.carpetgui.ui.core.UIComponent child : root.children()) {
         if (child instanceof FlowLayout outline) {
            boolean registered;
            synchronized (MASTER_CONTENT) {
               registered = MASTER_CONTENT.containsKey(outline);
            }
            if (registered) {
               applyMasterSize(outline, screenW, screenH);
            }
         }
      }
   }

   public static Identifier rl(String path) {
      return Identifier.fromNamespaceAndPath("carpetguiplus", path);
   }

   public static void swapTexture(FlowLayout wrapper, Identifier newTex, int w, int h) {
      wrapper.clearChildren();
      wrapper.child(makeTexture(newTex, w, h));
   }

   public static TextureComponent makeTexture(Identifier tex, int w, int h) {
      TextureComponent t = UIComponents.texture(tex, 0, 0, w, h, w, h);
      t.sizing(Sizing.fixed(w), Sizing.fixed(h));
      return t;
   }

   public static DialogResult createSaveGroupDialog(Consumer<String> saveAction, Consumer<String> cancelAction) {
      // Dialog follows the master window: 200px normally, never wider than
      // the content area on narrow screens / large GUI scales.
      int dialogWidth = 200;
      if (Minecraft.getInstance() != null && Minecraft.getInstance().getWindow() != null) {
         int screenW = virtualWidth(Minecraft.getInstance().getWindow().getGuiScaledWidth());
         dialogWidth = Math.max(0, Math.min(200, contentWidth(screenW)));
      }
      FlowLayout saveDialog = UIContainers.verticalFlow(Sizing.fixed(dialogWidth), Sizing.content());
      saveDialog.surface(UITheme.dialog()).alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
      saveDialog.child(UIComponents.label(Component.translatable("gui.rulegroups.save_group")).color(Color.ofArgb(UITheme.TEXT_PRIMARY)).shadow(true).truncate(true).maxWidth(Math.max(1, dialogWidth - 10)));
      TextBoxComponent nameBox = UIComponents.textBox(Sizing.fill(70));
      nameBox.setMaxLength(64);
      nameBox.text("modified_" + System.currentTimeMillis());
      saveDialog.child(nameBox);
      LabelComponent errorLabel = UIComponents.label(Component.literal(""));
      errorLabel.color(Color.ofArgb(0xFFFF5555));
      errorLabel.truncate(true).maxWidth(Math.max(1, dialogWidth - 10));
      saveDialog.child(errorLabel);
      FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fill(80), Sizing.fixed(26));
      buttons.gap(8).horizontalAlignment(HorizontalAlignment.CENTER);
      ButtonComponent cancel = UIComponents.button(Component.translatable("gui.rulegroups.cancel"), (b) -> cancelAction.accept(""));
      cancel.sizing(Sizing.fill(40), Sizing.fixed(22));
      ButtonComponent saveBtn = UIComponents.button(Component.translatable("gui.rulegroups.save"), (b) -> {
         String groupName = nameBox.getValue().trim();
         if (groupName.isEmpty()) {
            groupName = "modified_" + System.currentTimeMillis();
         }
         // The name becomes a file name: reject separators/traversal here and
         // keep the dialog open so the user can fix it (loader re-checks too).
         if (!RuleGroupLoader.isValidGroupName(groupName)) {
            errorLabel.text(Component.translatable("gui.rulegroups.invalid_name"));
            return;
         }
         saveAction.accept(groupName);
         cancelAction.accept(groupName);
      });
      saveBtn.sizing(Sizing.fill(40), Sizing.fixed(22));
      buttons.child(cancel);
      buttons.child(saveBtn);
      saveDialog.child(buttons);
      saveDialog.padding(Insets.of(5));
      OverlayContainer<FlowLayout> dialogOverlay = UIContainers.<FlowLayout>overlay(saveDialog);
      dialogOverlay.surface(Surface.flat(UITheme.BG_SCRIM));
      dialogOverlay.closeOnClick(true);
      return new DialogResult(dialogOverlay, saveDialog);
   }

   public static void showSaveGroupDialog(FlowLayout rootComponent, OverlayContainer<FlowLayout> dialogOverlay) {
      if (dialogOverlay.carpetGUI$parent() == null) {
         rootComponent.child(rootComponent.children().size(), dialogOverlay);
      }
   }

   public static void hideSaveDialog(FlowLayout rootComponent, OverlayContainer<FlowLayout> dialogOverlay) {
      if (dialogOverlay != null && dialogOverlay.carpetGUI$parent() != null) {
         rootComponent.removeChild(dialogOverlay);
      }

   }

   public static String truncateWithEllipsis(String text, Font font, int maxWidth) {
      if (text == null || text.isEmpty()) {
         return text == null ? "" : text;
      }
      if (font.width(text) <= maxWidth) {
         return text;
      } else {
         String ellipsis = "...";

         for(int i = text.length() - 1; i > 0; --i) {
            String var10000 = text.substring(0, i);
            String candidate = var10000 + ellipsis;
            if (font.width(candidate) <= maxWidth) {
               return candidate;
            }
         }

         char var6 = text.charAt(0);
         return var6 + ellipsis;
      }
   }

   // ------------------------------------------------------------------
   // Mockup-C surfaces (neutral Windows-gray acrylic, no teal): rounded
   // cards/pills shared by rule rows and generic buttons, matching the
   // category cards / export pills RulesEditScreen already draws.
   // Surface.acrylic clamps the radius to half the smaller side, so
   // PILL_RADIUS simply means "fully rounded ends" at any height.
   // ------------------------------------------------------------------

   public static final int CARD_RADIUS = 8;
   public static final int PILL_RADIUS = 999;

   // Accent at a given alpha, derived from UITheme.ACCENT so the hue
   // stays single-sourced in the theme.
   private static int accentAlpha(int alpha) {
      return (alpha << 24) | (UITheme.ACCENT & 0xFFFFFF);
   }

   // List card: subtle white fill at rest, lifted fill + brighter edge +
   // soft shadow on hover. "Selected" (e.g. a modified rule) is a
   // restrained accent tint rather than the full BG_SELECTED slab, so a
   // list with many selected rows stays neutral gray overall. Shadow is
   // hover-only: dozens of resting shadows would bleed into neighbours
   // and multiply fill calls for no hierarchy gain.
   public static Surface cardSurface(boolean hover, boolean selected) {
      if (selected) {
         return Surface.acrylic(accentAlpha(hover ? 0x47 : 0x26),
               hover ? UITheme.BORDER_ACCENT : accentAlpha(0x66),
               UITheme.BORDER_HIGHLIGHT, CARD_RADIUS, hover);
      }
      return Surface.acrylic(hover ? UITheme.BG_HOVER : UITheme.BG_ROW,
            hover ? UITheme.BORDER_HIGHLIGHT : UITheme.BORDER_SUBTLE,
            UITheme.BORDER_HIGHLIGHT, CARD_RADIUS, hover);
   }

   // Generic pill button: neutral fill at rest, accent tint + accent
   // border + soft shadow on hover (same states as the export pills).
   public static Surface pillSurface(boolean hover) {
      return Surface.acrylic(hover ? UITheme.BG_SELECTED : UITheme.BG_HOVER,
            hover ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE,
            UITheme.BORDER_HIGHLIGHT, PILL_RADIUS, hover);
   }

   public static FlowLayout btn(Component label, Sizing ws, Sizing hs, Runnable action) {
      FlowLayout b = UIContainers.horizontalFlow(ws, hs);
      // Was a flat BG_HOVER square in both states (hover was a no-op);
      // now a rounded pill that visibly lifts on hover. Callers that
      // re-apply their own surface after btn() (FakePlayerScreen) still
      // win, since their subscribers run after these.
      b.surface(pillSurface(false));
      b.verticalAlignment(VerticalAlignment.CENTER);
      b.horizontalAlignment(HorizontalAlignment.CENTER);
      b.carpetGUI$cursorStyle(CursorStyle.HAND);
      b.padding(Insets.of(0, 0, 4, 4));
      // Button captions stay on one line and ellipsize when FlowLayout
      // shrinks the button in a narrow row, instead of wrapping/clipping.
      b.child(UIComponents.label(label).color(Color.ofArgb(UITheme.TEXT_PRIMARY)).truncate(true));
      b.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> b.surface(pillSurface(true)));
      b.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> b.surface(pillSurface(false)));
      b.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         action.run();
         return true;
      });
      return b;
   }

   public static Component buildTooltip(RuleData ruleData, String query) {
      MutableComponent tip = Component.literal("");
      tip.append(highlight(ruleData.localName.isEmpty() ? ruleData.name : ruleData.localName, query).copy().withStyle(ChatFormatting.WHITE)).append("\n");
      // Description simplification: by default only the first sentence/line is shown; the
      // full text expands while Shift is held. Long descriptions are hard to parse at a glance.
      String fullDesc = ruleData.localDescription.isEmpty() ? ruleData.description : ruleData.localDescription;
      String shownDesc = firstSentence(fullDesc);
      boolean shiftHeld = isKeyDown(340) || isKeyDown(344);
      if (shiftHeld) {
         tip.append(highlight(fullDesc, query).copy().withStyle(ChatFormatting.GRAY));
      } else {
         tip.append(highlight(shownDesc, query).copy().withStyle(ChatFormatting.GRAY));
         if (!shownDesc.equals(fullDesc)) {
            tip.append("\n").append(Component.translatable("gui.screen.tooltip.extra").copy().withStyle(ChatFormatting.DARK_GRAY));
         }
      }
      tip.append("\n").append(Component.translatable("gui.screen.tooltip.defaultValue").withStyle(ChatFormatting.DARK_GREEN)).append(": " + ruleData.defaultValue).append("\n").append(Component.translatable("gui.screen.tooltip.currentValue").withStyle(ChatFormatting.DARK_GREEN)).append(": " + ruleData.value).append("\n").append(Component.translatable("gui.screen.tooltip.suggestions").withStyle(ChatFormatting.BLUE)).append(":");
      tip.append(" [");

      for(int i = 0; i < ruleData.suggestions.size(); ++i) {
         String var10001 = (String)ruleData.suggestions.get(i);
         tip.append(Component.literal(var10001 + (i + 1 < ruleData.suggestions.size() ? ", " : "")).withStyle(ChatFormatting.GRAY));
      }

      tip.append("]");
      return tip;
   }

   /**
    * First "sentence" of a description: cut at the first newline, then at the first
    * Chinese/ASCII sentence ender, capped at 60 chars so the tooltip stays readable.
    */
   public static String firstSentence(String text) {
      if (text == null || text.isEmpty()) {
         return text;
      }
      // Drop machine-extra sections appended after a line break by TranslationHelper.
      int nl = text.indexOf('\n');
      String line = nl >= 0 ? text.substring(0, nl) : text;
      if (line.length() <= 60) {
         return line;
      }
      // Find the earliest sentence ender within the cap.
      int cut = -1;
      for (int i = 0; i < line.length() && i < 60; i++) {
         char c = line.charAt(i);
         if (c == '。' || c == '；' || c == ';' || c == '.' && (i + 1 >= line.length() || line.charAt(i + 1) == ' ')) {
            cut = i + 1;
            break;
         }
      }
      if (cut <= 0) {
         // No clean sentence end: hard-wrap at a word boundary before the cap.
         cut = Math.min(60, line.length());
         int space = line.lastIndexOf(' ', cut);
         if (space > 20) {
            cut = space;
         }
      }
      return line.substring(0, cut) + "…";
   }

   public static Component highlight(String text, String query) {
      if (query != null && !query.isEmpty()) {
         MutableComponent result = Component.empty().copy();
         String lowerText = text.toLowerCase();
         String lowerQuery = query.toLowerCase();
         int start = 0;

         while(true) {
            int idx = lowerText.indexOf(lowerQuery, start);
            if (idx == -1) {
               if (start < text.length()) {
                  result.append(Component.nullToEmpty(text.substring(start)));
               }

               return result;
            }

            if (idx > start) {
               result.append(Component.nullToEmpty(text.substring(start, idx)));
            }

            result.append(Component.nullToEmpty(text.substring(idx, idx + query.length())).copy().withStyle((style) -> style.withColor(ChatFormatting.YELLOW).withBold(true)));
            start = idx + query.length();
         }
      } else {
         return Component.nullToEmpty(text);
      }
   }

   public static record DialogResult(OverlayContainer<FlowLayout> overlay, FlowLayout dialog) {
   }

   public static final class ScaleHelper {
      public static final int DESIGN_WIDTH = 420;
      public static final int DESIGN_HEIGHT = 200;
      public static final int PAD_TOP = 2;
      public static final int PAD_RIGHT = 2;
      public static final int PAD_BOTTOM = 2;
      public static final int PAD_LEFT = 2;
      public static final double SCALE_MIN = 0.7;
      public static final double SCALE_MAX = 1.2;

      public static Result compute(int screenW, int screenH) {
         return compute(screenW, screenH, 420, 200);
      }

      public static Result compute(int screenW, int screenH, int designW, int designH) {
         int availableW = screenW - 2 - 2;
         int availableH = screenH - 2 - 2;
         double scale = Math.min((double)availableW / (double)designW, (double)availableH / (double)designH);
         scale = Math.max(0.7, Math.min(scale, 1.2));
         return new Result(scale, (int)((double)designW * scale), (int)((double)designH * scale));
      }

      private ScaleHelper() {
      }

      public static record Result(double scale, int width, int height) {
      }
   }
}
