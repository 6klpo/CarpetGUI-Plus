package ml.mypals.carpetgui.screen.rulesEditScreen;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import ml.mypals.carpetgui.CarpetGUIClient;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.screen.ScreenUtils;
import ml.mypals.carpetgui.screen.ruleGroup.RuleCommand;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import ml.mypals.carpetgui.ui.component.DropdownComponent;
import ml.mypals.carpetgui.ui.component.LabelComponent;
import ml.mypals.carpetgui.ui.component.TextBoxComponent;
import ml.mypals.carpetgui.ui.component.UIComponents;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.ScrollContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.Positioning;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;

public class RuleWidget {
   private static final int NARROW_INPUT_WIDTH = 70;
   private static final int INPUT_TEXT_PADDING = 12;
   // Mockup-C card geometry: one pitch for every row (narrow included)
   // so the scroll-list rhythm never changes with content. Separation
   // comes from the bottom margin — rulesListLayout itself has no gap.
   private static final int ROW_HEIGHT = 30;
   private static final int ROW_SEPARATION = 4;
   private static final int ROW_PADDING_V = 5;
   private static final int ROW_PADDING_LEFT = 10;
   private static final int ROW_PADDING_RIGHT = 8;
   private static final int ROW_COLUMN_GAP = 8;
   private static final int CONTROL_GAP = 6;
   // Horizontal chrome the name/control columns cannot use.
   private static final int ROW_CHROME = ROW_PADDING_LEFT + ROW_PADDING_RIGHT + ROW_COLUMN_GAP;
   private final RuleData ruleData;
   private final RulesEditScreen screen;
   private final String orgName;
   private final boolean isTrueFalseRule;
   /** Currently expanded preset dropdown (screen-wide, only one open at a time). */
   private static DropdownComponent activeDropdown;
   /** Full-screen transparent pad under the open dropdown: any click on it closes. */
   private static FlowLayout activeScrim;
   private final String catsText;
   private String query;
   private boolean isGamerule;
   private boolean isLocked;
   private boolean isFavorited;
   private boolean currentBoolValue;
   private FlowLayout row;
   private boolean hovered;
   private LabelComponent nameLabel;
   private LabelComponent catsLabel;
   private FlowLayout wideInputWrapper;
   /** Pixel budget for the name/categories column, set by buildContent from the window width. */
   private int nameBudget = 160;
   /** Width reserved for the fixed control cluster (toggle/input + icon buttons). */
   private int controlWidth = 70;
   private int mainControlWidth = 54;
   
   public RuleWidget(RuleData ruleData, RulesEditScreen screen) {
      this.query = "";
      this.ruleData = ruleData;
      this.screen = screen;
      this.orgName = ruleData.name;
      this.isGamerule = ruleData.isGamerule;
      this.isTrueFalseRule = ruleData.suggestions.size() == 2 && ((Set)ruleData.suggestions.stream().map(String::toLowerCase).collect(Collectors.toSet())).equals(Set.of("true", "false"));
      StringBuilder cats = new StringBuilder();

      for(String c : ruleData.categories.stream().map(Map.Entry::getValue).toList()) {
         cats.append(c).append(" | ");
      }

      if (cats.length() > 3) {
         cats.setLength(cats.length() - 3);
      }

      this.catsText = cats.toString();
   }

   public RuleData getRuleData() {
      return this.ruleData;
   }

   // The row is built once and reused across searches/category switches.
   public FlowLayout getRow() {
      if (this.row == null) {
         this.row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(ROW_HEIGHT));
         // Rounded card, not UITheme.panel(): the panel fill is the same
         // opaque gray as the window, so rows used to vanish into one
         // slab with no separation. The card is a subtle white fill over
         // the panel, lifted on hover; modified rules get the selected
         // accent tint (see ScreenUtils.cardSurface).
         this.row.padding(Insets.of(ROW_PADDING_V, ROW_PADDING_V, ROW_PADDING_LEFT, ROW_PADDING_RIGHT));
         this.row.carpetGUI$margins(Insets.of(0, ROW_SEPARATION, 0, 0));
         this.row.gap(ROW_COLUMN_GAP);
         this.row.verticalAlignment(VerticalAlignment.CENTER);
         this.row.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> {
            this.hovered = true;
            this.applyRowSurface();
         });
         this.row.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> {
            this.hovered = false;
            this.applyRowSurface();
         });
         this.buildContent();
      } else {
         // Remount (search/category switch): a stale hover flag would
         // leave the card lifted under a mouse no longer over it.
         this.hovered = false;
         this.applyRowSurface();
      }

      return this.row;
   }

   // Card state from hover + modified; called on enter/leave, remount
   // and every content rebuild (value changes flip the selected tint).
   private void applyRowSurface() {
      if (this.row != null) {
         boolean modified = !Objects.equals(this.ruleData.value, this.ruleData.defaultValue);
         this.row.surface(ScreenUtils.cardSurface(this.hovered, modified));
      }
   }

   // Categories line: muted secondary text. Accent is for selection /
   // focus only — painting every row's categories bright blue was the
   // loudest part of the old rows. Search matches still highlight.
   private MutableComponent catsComponent(String query) {
      return ScreenUtils.highlight(this.truncated(this.catsText, this.nameBudget), query)
            .copy().withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_MUTED & 0xFFFFFF)));
   }

   // Highlight depends on the query, so this must be called before every mount.
   public void applyQuery(String newQuery) {
      if (Objects.equals(this.query, newQuery)) {
         return;
      }

      this.query = newQuery;
      if (this.row != null) {
         this.nameLabel.text(this.nameText(newQuery));
         if (this.catsLabel != null) {
            this.catsLabel.text(this.catsComponent(newQuery));
         }
         this.nameLabel.tooltip(ScreenUtils.buildTooltip(this.ruleData, newQuery));
      }
   }

   private void refresh() {
      // Rebuilding the row orphans any open preset dropdown anchored to it.
      closeActiveDropdown();
      this.row.clearChildren();
      this.buildContent();
   }

   private String truncated(String text, int budget) {
      return ScreenUtils.truncateWithEllipsis(text == null ? "" : text, Minecraft.getInstance().font, Math.max(24, budget));
   }

   /** Name text truncated to the column budget; the modified marker is always kept. */
   private MutableComponent nameText(String query) {
      boolean modified = !Objects.equals(this.ruleData.value, this.ruleData.defaultValue);
      String mark = modified ? " ✱" : "";
      int markW = mark.isEmpty() ? 0 : Minecraft.getInstance().font.width(mark);
      MutableComponent text = ScreenUtils.highlight(this.truncated(this.ruleData.localName + " : ", this.nameBudget - markW), query).copy();
      text.append(Component.literal(mark).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))));
      return text;
   }

   /**
    * Width available to one rule row: window minus the category side panel
    * (0 in narrow single-column mode) minus panel/scrollbar padding.
    */
   private int rowWidth() {
      int screenW = ScreenUtils.virtualWidth(this.screen.width);
      int side = ScreenUtils.leftPanelWidth(screenW);
      return Math.max(200, ScreenUtils.windowWidth(screenW) - side - 24);
   }

   private boolean narrow() {
      return ScreenUtils.isNarrow(ScreenUtils.virtualWidth(this.screen.width));
   }

   private boolean compact() {
      return ScreenUtils.isCompact(ScreenUtils.virtualWidth(this.screen.width));
   }

   private void buildContent() {
      this.isLocked = CarpetGUIClient.defaultRules.contains(this.orgName);
      this.isFavorited = CarpetGUIClient.favoriteRules.contains(this.orgName);
      this.currentBoolValue = this.ruleData.value.equalsIgnoreCase("true");
      FlowLayout row = this.row;
      // Fixed control cluster on the right, name column takes the rest and
      // truncates: controls are never squeezed by a long rule name, and the
      // name never pushes controls off the row on narrow windows.
      // Value may have just changed (refresh after an edit): sync the
      // card's selected tint before rebuilding the controls.
      this.applyRowSurface();
      int iconCount = 1 + (this.isGamerule ? 0 : 1)
            + (!Objects.equals(this.ruleData.value, this.ruleData.defaultValue) ? 1 : 0);
      int iconsW = iconCount * 12 + iconCount * CONTROL_GAP;
      int mainControlW = this.isTrueFalseRule ? 30
            : !this.ruleData.suggestions.isEmpty() ? this.computeSuggestionWidth() : this.computeInputWidth();
      int rowW = this.rowWidth();
      // Keep at least ~76px for the name: shrink a wide input before the name.
      if (!this.isTrueFalseRule && rowW - ROW_CHROME - iconsW - mainControlW < 76) {
         mainControlW = Math.max(MIN_INPUT_PX, rowW - ROW_CHROME - iconsW - 76);
      }
      this.mainControlWidth = mainControlW;
      this.controlWidth = mainControlW + iconsW;
      this.nameBudget = Math.max(48, rowW - ROW_CHROME - this.controlWidth);
      FlowLayout leftCol = UIContainers.verticalFlow(Sizing.fixed(this.nameBudget), Sizing.fill(100));
      leftCol.verticalAlignment(VerticalAlignment.CENTER);
      leftCol.gap(2);
      this.nameLabel = UIComponents.label(this.nameText(this.query));
      this.nameLabel.maxWidth(this.nameBudget);
      // Hierarchy: name stays primary white; "modified" is carried by
      // the gold marker in nameText plus the card's selected tint, not
      // by painting the whole name gold.
      this.nameLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      this.nameLabel.tooltip(ScreenUtils.buildTooltip(this.ruleData, this.query));
      leftCol.child(this.nameLabel);
      // Categories line is the first thing to go when space is tight; the
      // full text remains in the name tooltip.
      if (!this.narrow() && this.nameBudget >= 110) {
         this.catsLabel = UIComponents.label(this.catsComponent(this.query));
         this.catsLabel.maxWidth(this.nameBudget);
         this.catsLabel.color(Color.ofArgb(UITheme.TEXT_MUTED));
         leftCol.child(this.catsLabel);
      } else {
         this.catsLabel = null;
      }
      row.child(leftCol);
      FlowLayout rightCol = UIContainers.horizontalFlow(Sizing.fixed(this.controlWidth), Sizing.fill(100));
      rightCol.horizontalAlignment(HorizontalAlignment.RIGHT);
      // Centered in the taller card; TOP pinned controls to the card's
      // top edge and read as misaligned against the two-line name.
      rightCol.verticalAlignment(VerticalAlignment.CENTER);
      rightCol.gap(CONTROL_GAP);
      if (this.isTrueFalseRule) {
         rightCol.child(this.buildBoolToggle());
      } else {
         this.buildTextInput(rightCol);
      }

      if (!Objects.equals(this.ruleData.value, this.ruleData.defaultValue)) {
         rightCol.child(ScreenUtils.buildSpriteToggle(ScreenUtils.RESET, 10, 11, (wrapper) -> {
            String action = !this.isGamerule && this.isLocked ? "setDefault" : null;
            boolean ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, action, this.orgName, this.ruleData.defaultValue));
            if (ok) {
               this.ruleData.value = this.ruleData.defaultValue;
            }
            this.refresh();
            if (ok) {
               this.screen.refreshScreen();
            }
         }));
      }

      if (!this.isGamerule) {
         rightCol.child(ScreenUtils.buildSpriteToggle(this.isLocked ? ScreenUtils.LOCK_ON : ScreenUtils.LOCK_OFF, 10, 11, (wrapper) -> {
            boolean targetLocked = !this.isLocked;
            boolean ok;
            if (targetLocked) {
               ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, "setDefault", this.orgName, this.ruleData.value));
            } else {
               // Unlocking = removeDefault, then re-apply the current value as a plain setting.
               ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, "removeDefault", this.orgName, null))
                     && this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, null, this.orgName, this.ruleData.value));
            }
            if (!ok) {
               // Not sent (e.g. disconnected): roll back by leaving state and icon untouched.
               this.refresh();
               return;
            }
            this.isLocked = targetLocked;
            if (this.isLocked) {
               if (!CarpetGUIClient.defaultRules.contains(this.orgName)) {
                  CarpetGUIClient.defaultRules.add(this.orgName);
               }
            } else {
               CarpetGUIClient.defaultRules.remove(this.orgName);
            }
            ScreenUtils.swapTexture(wrapper, this.isLocked ? ScreenUtils.LOCK_ON : ScreenUtils.LOCK_OFF, 10, 11);
            this.screen.refreshScreen();
         }));
      }

      rightCol.child(ScreenUtils.buildSpriteToggle(this.isFavorited ? ScreenUtils.LOVE_ON : ScreenUtils.LOVE_OFF, 10, 11, (wrapper) -> {
         this.isFavorited = !this.isFavorited;
         if (this.isFavorited) {
            CarpetGUIConfigManager.addFavoriteRule(this.orgName);
            CarpetGUIClient.favoriteRules.add(this.orgName);
         } else {
            CarpetGUIConfigManager.removeFavoriteRule(this.orgName);
            CarpetGUIClient.favoriteRules.remove(this.orgName);
         }

         if (this.screen.isFilterActive(RulesEditScreen.DefaultCategory.FAVORITE)) {
            this.screen.refreshScreen();
         }

         ScreenUtils.swapTexture(wrapper, this.isFavorited ? ScreenUtils.LOVE_ON : ScreenUtils.LOVE_OFF, 10, 11);
      }));
      row.child(rightCol);
   }

   private FlowLayout buildBoolToggle() {
      FlowLayout wrapper = UIContainers.horizontalFlow(Sizing.fixed(30), Sizing.fixed(13));
      wrapper.carpetGUI$cursorStyle(CursorStyle.HAND);
      // Hover chip behind the switch texture, same affordance as the
      // icon toggles; transparent at rest so the switch reads alone.
      wrapper.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> wrapper.surface(
            Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_SUBTLE, UITheme.BORDER_HIGHLIGHT, 6, false)));
      wrapper.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> wrapper.surface(Surface.BLANK));
      wrapper.child(ScreenUtils.makeTexture(this.currentBoolValue ? ScreenUtils.TRUE_TEX : ScreenUtils.FALSE_TEX, 30, 13));
      wrapper.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         boolean newValue = !this.currentBoolValue;
         boolean ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, null, this.orgName, Boolean.toString(newValue)));
         if (ok) {
            this.currentBoolValue = newValue;
            this.ruleData.value = newValue ? "true" : "false";
         }
         this.refresh();
         if (ok) {
            this.screen.refreshScreen();
         }
         return true;
      });
      return wrapper;
   }

   private void buildTextInput(FlowLayout rightCol) {
      // Rules with preset options (e.g. language) render as a dedicated dropdown button:
      // the old textbox+dropdown combo lived inside a ScrollContainer, whose scissor
      // clipping cut the expanded entry list off-screen entirely.
      if (!this.ruleData.suggestions.isEmpty()) {
         this.buildPresetDropdown(rightCol);
         return;
      }

      FlowLayout content = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
      TextBoxComponent box = UIComponents.textBox(Sizing.fill(100));
      box.setMaxLength(114514);
      box.setSuggestion(this.ruleData.value);

      box.carpetGUI$focusGained().subscribe((FocusGained)(focusSource) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         box.setSuggestion("");
      });
      box.carpetGUI$focusLost().subscribe((FocusLost)() -> {
         String val = box.getValue().trim();
         if (!val.isEmpty()) {
            boolean ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, null, this.orgName, val));
            if (ok) {
               this.ruleData.value = val;
            }
            // On failure ruleData keeps the old value, so the rebuilt row
            // shows the previous value again instead of the rejected edit.
            this.refresh();
            if (ok) {
               this.screen.refreshScreen();
            }
         }

      });
      content.child(box);

      // T10/T12: EditBox has no content measurement, so Sizing.content rendered a black
      // bar. Use a fixed pixel width derived from the meaningful value (last word wins —
      // long enum descriptions are noise; cap between NARROW and a sane max).
      int w = Math.min(this.computeInputWidth(), Math.max(MIN_INPUT_PX, this.mainControlWidth));
      FlowLayout wrapper = UIContainers.verticalFlow(Sizing.fixed(w), Sizing.fill(100));
      this.wideInputWrapper = wrapper;
      wrapper.verticalAlignment(VerticalAlignment.CENTER);
      ScrollContainer<FlowLayout> scroll = UIContainers.<FlowLayout>verticalScroll(Sizing.fill(100), Sizing.fill(100), content);
      scroll.scrollbarThiccness(5);
      wrapper.child(scroll);
      rightCol.child(wrapper);
   }

   /**
    * Preset-option rules (suggestions non-empty) get a value button + expandable list.
    * The expanded list is attached to the screen's root component so the scroll
    * container's scissor clipping cannot cut it off.
    */
   private void buildPresetDropdown(FlowLayout rightCol) {
      // T11: same content-sizing trap — the value button collapsed. Fixed width from
      // the longest suggestion so the control is actually visible and clickable.
      int w = Math.min(this.computeSuggestionWidth(), Math.max(MIN_INPUT_PX, this.mainControlWidth));
      FlowLayout wrapper = UIContainers.verticalFlow(Sizing.fixed(w), Sizing.fill(100));
      this.wideInputWrapper = wrapper;
      wrapper.verticalAlignment(VerticalAlignment.CENTER);

      DropdownComponent dropdown = UIComponents.dropdown(Sizing.fill(100));
      dropdown.closeWhenNotHovered(false);
      dropdown.carpetGUI$positioning(Positioning.absolute(0, 0));
      for (String suggestion : this.ruleData.suggestions) {
         dropdown.button(Component.literal(suggestion), (d) -> {
            closeActiveDropdown();
            boolean ok = this.sendCommand(RuleCommand.buildRuleCommand(this.ruleData.manager, null, this.orgName, suggestion));
            if (ok) {
               this.ruleData.value = suggestion;
            }
            this.refresh();
            if (ok) {
               this.screen.refreshScreen();
            }
         });
      }

      FlowLayout valueButton = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
      valueButton.padding(Insets.of(2, 2, 8, 6));
      valueButton.gap(2);
      valueButton.verticalAlignment(VerticalAlignment.CENTER);
      // Rounded inset pill so the control reads as a widget on the card.
      // Accent border is the hover/focus cue only — at rest it was a
      // permanent bright-blue square outline on every preset row.
      Surface valueRest = Surface.acrylic(UITheme.BG_INSET, UITheme.BORDER_SUBTLE,
            UITheme.BORDER_HIGHLIGHT, ScreenUtils.PILL_RADIUS, false);
      Surface valueHover = Surface.acrylic(UITheme.BG_HOVER, UITheme.BORDER_ACCENT,
            UITheme.BORDER_HIGHLIGHT, ScreenUtils.PILL_RADIUS, true);
      valueButton.surface(valueRest);
      LabelComponent valueLabel = UIComponents.label(Component.literal(this.truncated(this.ruleData.value, w - 24)));
      valueLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
      valueLabel.maxWidth(Math.max(24, w - 24));
      valueButton.child(valueLabel);
      valueButton.child(UIComponents.label(Component.literal("▾")).color(Color.ofArgb(UITheme.ACCENT)));
      valueButton.carpetGUI$tooltip(Component.literal(this.ruleData.value));
      valueButton.carpetGUI$mouseEnter().subscribe((MouseEnter)() -> valueButton.surface(valueHover));
      valueButton.carpetGUI$mouseLeave().subscribe((MouseLeave)() -> valueButton.surface(valueRest));
      valueButton.carpetGUI$mouseDown().subscribe((MouseDown)(mouseButtonEvent, btn) -> {
         Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
         FlowLayout root = this.screen.rootComponent();
         if (root == null) {
            return true;
         }
         if (activeDropdown == dropdown) {
            closeActiveDropdown();
            return true;
         }
         if (dropdown.carpetGUI$parent() == null) {
            root.queue(() -> {
               // Never leave a previous dropdown/scrim mounted under the new one.
               closeActiveDropdown();
               // T16-a: fixed pixel width — fill(100) re-anchors to the root and
               // stretched the list across the whole screen when mounted here.
               int listW = Math.max(computeSuggestionWidth(), valueButton.carpetGUI$fullSize().width());
               // Clamp the expanded list inside the window on both axes.
               listW = Math.min(listW, Math.max(80, ScreenUtils.contentWidth(ScreenUtils.virtualWidth(this.screen.width)) - 8));
               int listX = Math.max(0, Math.min(valueButton.carpetGUI$x(), ScreenUtils.virtualWidth(this.screen.width) - listW - 4));
               dropdown.sizing(Sizing.fixed(listW), Sizing.content());
               dropdown.carpetGUI$positioning(Positioning.absolute(
                       listX,
                       valueButton.carpetGUI$y() + valueButton.carpetGUI$fullSize().height()));
               // T16-b: modal scrim under the list — clicking anywhere outside the
               // list lands on the pad and closes the dropdown. Immune to coordinate drift.
               FlowLayout scrim = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(100));
               scrim.surface(Surface.BLANK);
               scrim.carpetGUI$positioning(Positioning.absolute(0, 0));
               scrim.carpetGUI$mouseDown().subscribe((MouseDown)(ev2, btn2) -> {
                  closeActiveDropdown();
                  return true;
               });
               root.child(scrim);
               root.child(dropdown);
               activeDropdown = dropdown;
               activeScrim = scrim;
            });
         }
         return true;
      });

      wrapper.child(valueButton);
      rightCol.child(wrapper);
   }

   public void applyInputWidth() {
      // Panel widths changed (settings slider): rebuild the row content so
      // the name budget / control width follow the new window size. Only
      // mounted rows need it; unmounted ones rebuild on next mount anyway.
      if (this.row != null && this.row.carpetGUI$parent() != null) {
         this.refresh();
      }
   }

   private static final int MIN_INPUT_PX = 46;
   private static final int MAX_INPUT_PX = 130;

   /**
    * T12: the meaningful part of a value is usually its tail ("some.long.enum.VANILLA" →
    * width of "VANILLA" + padding). Measure the last segment after '.'/'_'/' ' and clamp.
    */
   private int computeInputWidth() {
      Font font = Minecraft.getInstance().font;
      String v = this.ruleData.value == null ? "" : this.ruleData.value;
      String meaningful = v;
      int dot = Math.max(v.lastIndexOf('.'), Math.max(v.lastIndexOf('_'), v.lastIndexOf(' ')));
      if (dot >= 0 && dot + 1 < v.length()) {
         meaningful = v.substring(dot + 1);
      }
      int def = this.ruleData.defaultValue == null ? 0 : font.width(this.ruleData.defaultValue);
      int w = Math.max(font.width(meaningful) + 14, Math.min(def + 14, 80));
      int cap = this.narrow() ? 76 : this.compact() ? 100 : MAX_INPUT_PX;
      return Math.max(MIN_INPUT_PX, Math.min(cap, w));
   }

   private int computeSuggestionWidth() {
      Font font = Minecraft.getInstance().font;
      int widest = 0;
      for (String sg : this.ruleData.suggestions) {
         widest = Math.max(widest, font.width(sg == null ? "" : sg));
      }
      if (widest == 0) {
         widest = font.width(this.ruleData.value);
      }
      int cap = this.narrow() ? 84 : this.compact() ? 110 : MAX_INPUT_PX + 20;
      return Math.max(MIN_INPUT_PX, Math.min(cap, widest + 18));
   }

   private boolean needsWideInput() {
      if (this.ruleData.type == String.class) {
         return true;
      }

      Font font = Minecraft.getInstance().font;
      int widest = Math.max(font.width(this.ruleData.value), font.width(this.ruleData.defaultValue));
      for(String suggestion : this.ruleData.suggestions) {
         widest = Math.max(widest, font.width(suggestion));
      }

      return widest + INPUT_TEXT_PADDING > NARROW_INPUT_WIDTH;
   }

   /** Removes the currently open dropdown from the screen root, if any. */
   public static void closeActiveDropdown() {
      DropdownComponent open = activeDropdown;
      if (open != null && open.carpetGUI$parent() != null) {
         open.carpetGUI$parent().removeChild(open);
      }
      activeDropdown = null;
      FlowLayout pad = activeScrim;
      if (pad != null && pad.carpetGUI$parent() != null) {
         pad.carpetGUI$parent().removeChild(pad);
      }
      activeScrim = null;
   }

   private void recordRecent() {
      CarpetGUIClient.recentRules.removeIf((r) -> r.equalsIgnoreCase(this.orgName));
      CarpetGUIClient.recentRules.add(0, this.orgName);
      if (CarpetGUIClient.recentRules.size() > CarpetGUIConfigManager.MAX_RECENT_RULES) {
         CarpetGUIClient.recentRules.remove(CarpetGUIClient.recentRules.size() - 1);
      }
      CarpetGUIConfigManager.recordRecentRule(this.orgName);
   }

   /**
    * Sends a rule command, or stages it in queued-group mode.
    *
    * @return true when the change was sent or staged, so callers may update the
    *         local value; false when it could not be sent at all (disconnected),
    *         in which case callers must roll back their optimistic update.
    *         A sent command can still be rejected by the server (no permission,
    *         invalid value): there is no ack channel, so the overlay says "sent"
    *         and the server's chat feedback remains the source of truth.
    */
   private boolean sendCommand(String cmd) {
      ClientPacketListener conn = Minecraft.getInstance().getConnection();
      if (this.screen.instantAffect && conn != null) {
         recordRecent();
         //? if <1.19 {
         /*conn.send(new net.minecraft.network.protocol.game.ServerboundChatPacket("/" + cmd));
         *///?} else {
         conn.sendCommand(cmd);
         //?}
         var player = Minecraft.getInstance().player;
         if (player != null) {
            //? if <26.1 {
            /*player.displayClientMessage(Component.translatable("gui.tip.command_sent", cmd).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))), true);
            *///?} else {
            player.sendOverlayMessage(Component.translatable("gui.tip.command_sent", cmd).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.SUCCESS & 0xFFFFFF))));
            //?}
         }
         return true;
      } else if (!this.screen.instantAffect) {
         // Changes are queued into a rule group instead of applied; remind the user how they get applied.
         var player = Minecraft.getInstance().player;
         if (player != null) {
            //? if <26.1 {
            /*player.displayClientMessage(Component.translatable("gui.tip.queued_group").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))), true);
            *///?} else {
            player.sendOverlayMessage(Component.translatable("gui.tip.queued_group").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.MODIFIED_GOLD & 0xFFFFFF))));
            //?}
         }
         return true;
      } else {
         // Not connected: the change cannot reach the server.
         var player = Minecraft.getInstance().player;
         if (player != null) {
            //? if <26.1 {
            /*player.displayClientMessage(Component.translatable("gui.tip.not_connected").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), true);
            *///?} else {
            player.sendOverlayMessage(Component.translatable("gui.tip.not_connected").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))));
            //?}
         }
         return false;
      }
   }
}
