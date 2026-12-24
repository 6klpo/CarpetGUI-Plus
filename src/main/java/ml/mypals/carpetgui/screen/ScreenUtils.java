package ml.mypals.carpetgui.screen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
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
      wrapper.child(makeTexture(initTex, w, h));
      wrapper.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         onClick.accept(wrapper);
         return true;
      });
      return wrapper;
   }

   public static Map.Entry<FlowLayout, FlowLayout> makeMasterContainer(int w, int h, FlowLayout root) {
      FlowLayout outline = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100));
      applyMenuSize(outline);
      outline.surface(UITheme.panel());
      FlowLayout content = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fill(93));
      outline.padding(Insets.none());
      root.padding(Insets.none());
      root.horizontalAlignment(HorizontalAlignment.CENTER);
      root.verticalAlignment(VerticalAlignment.CENTER);
      root.surface(Surface.blur(4.0F, 4.0F));
      outline.child(content);
      return Map.entry(outline, content);
   }

   public static void applyMenuSize(FlowLayout outline) {
      outline.sizing(Sizing.fill(CarpetGUIConfigManager.menuWidth), Sizing.fill(CarpetGUIConfigManager.menuHeight));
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
      FlowLayout saveDialog = UIContainers.verticalFlow(Sizing.fixed(200), Sizing.content());
      saveDialog.surface(Surface.VANILLA_TRANSLUCENT.and(Surface.outline(2010107855))).alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
      saveDialog.child(UIComponents.label(Component.translatable("gui.rulegroups.save_group")).color(Color.WHITE).shadow(true));
      TextBoxComponent nameBox = UIComponents.textBox(Sizing.fill(70));
      nameBox.setMaxLength(64);
      nameBox.text("modified_" + System.currentTimeMillis());
      saveDialog.child(nameBox);
      LabelComponent errorLabel = UIComponents.label(Component.literal(""));
      errorLabel.color(Color.ofArgb(0xFFFF5555));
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

   public static FlowLayout btn(Component label, Sizing ws, Sizing hs, Runnable action) {
      FlowLayout b = UIContainers.horizontalFlow(ws, hs);
      b.surface(UITheme.rowHover());
      b.verticalAlignment(VerticalAlignment.CENTER);
      b.horizontalAlignment(HorizontalAlignment.CENTER);
      b.carpetGUI$cursorStyle(CursorStyle.HAND);
      b.padding(Insets.of(0, 0, 2, 2));
      b.child(UIComponents.label(label).color(Color.WHITE));
      b.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> b.surface(UITheme.rowHover()));
      b.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> b.surface(UITheme.rowHover()));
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
