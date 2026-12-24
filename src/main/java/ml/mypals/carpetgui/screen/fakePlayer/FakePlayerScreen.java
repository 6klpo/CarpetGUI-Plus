package ml.mypals.carpetgui.screen.fakePlayer;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import ml.mypals.carpetgui.network.client.FakePlayerActionPayload;
import ml.mypals.carpetgui.network.client.RequestFakePlayersPayload;
import ml.mypals.carpetgui.network.server.FakePlayerInventoryPayload;
import ml.mypals.carpetgui.network.server.FakePlayersSyncPayload;
import ml.mypals.carpetgui.screen.ScreenTabBar;
import ml.mypals.carpetgui.screen.ScreenUtils;
import ml.mypals.carpetgui.ui.base.BaseOwoScreen;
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
import ml.mypals.carpetgui.ui.theme.UITheme;
import ml.mypals.carpetgui.ui.util.FocusHandler;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
//? if <26.1 {
/*import net.minecraft.client.gui.GuiGraphics;
*///?} else {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?}
//? if >=1.21.9 {
import net.minecraft.client.input.MouseButtonEvent;
//?}
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

/**
 * Fake-player (Carpet bot) management page: recorded bots for this world on
 * the left, the selected bot's inventory plus your own on the right.
 *
 * Inventory interaction mirrors vanilla containers, but every operation is
 * executed by the server against a server-held cursor stack: left click
 * picks up / places / merges / swaps a whole stack, right click picks up
 * half and places one, press-drag distributes (left = even split, right =
 * one per slot), Shift+click quick-moves a stack to the other inventory
 * and Shift+hold sweeping across slots quick-moves every slot swept over.
 * The panel never pauses singleplayer (see BaseOwoScreen), and the page
 * polls the server every ~250ms while open (skipping drags, rebuilding
 * only on change) plus a burst of syncs right after every action, so
 * bots appearing or leaving show up immediately; spawn/kill also render
 * optimistically in a "pending" state until the next sync confirms them.
 * Clicking anywhere on a bot row selects it and opens its detail
 * (inventory + actions) on the right.
 *
 * Layout is responsive to the window width (see the ScreenUtils
 * breakpoints): two columns normally, a narrower list when compact, and a
 * single column with a chip picker on top when narrow, so large GUI
 * scales and small windows never squeeze or overlap the panels.
 */
@Environment(EnvType.CLIENT)
public class FakePlayerScreen extends BaseOwoScreen<FlowLayout> {
    public static FakePlayerScreen INSTANCE = null;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    // Bot-command sub-codes, mirroring FakePlayerManager.CMD_* (kept local
    // so the client never class-loads the server-side manager).
    private static final int CMD_ATTACK_ONCE = 0;
    private static final int CMD_ATTACK_CONTINUOUS = 1;
    private static final int CMD_ATTACK_STOP = 2;
    private static final int CMD_USE_ONCE = 3;
    private static final int CMD_USE_CONTINUOUS = 4;
    private static final int CMD_USE_STOP = 5;
    private static final int CMD_SNEAK = 6;
    private static final int CMD_UNSNEAK = 7;
    private static final int CMD_JUMP = 8;
    private static final int CMD_DROP = 9;
    private static final int CMD_SWAP_HANDS = 10;
    private static final int CMD_STOP_ALL = 11;

    private static final int DRAG_NONE = 0;
    private static final int DRAG_DISTRIBUTE = 1;
    private static final int DRAG_SHIFT_SWEEP = 2;
    /** Encoded slot ids: bot 0-40, player 100-135 (see payload docs). */
    private static final int PLAYER_SLOT_OFFSET = 100;

    private List<FakePlayersSyncPayload.BotInfo> bots = new ArrayList<>();
    private List<FakePlayersSyncPayload.GroupInfo> groups = new ArrayList<>();
    /** Optimistic group for a just-confirmed batch summon, until sync lands. */
    private FakePlayersSyncPayload.GroupInfo pendingGroup = null;
    private final Set<String> collapsedGroups = new LinkedHashSet<>();
    private OverlayContainer<FlowLayout> remarkOverlay;
    private String remarkDraftBot = null;
    private String remarkDraft = null;
    private FakePlayerInventoryPayload inventory = null;
    private String selectedName = null;
    private FlowLayout contentContainer;
    private FlowLayout listContent;
    private FlowLayout selectedContent;
    private FlowLayout inventoryContent;
    private ScrollContainer<FlowLayout> listScroll;
    private ScrollContainer<FlowLayout> inventoryScroll;
    private LabelComponent noticeLabel;
    private TextBoxComponent nameBox;
    /** Last count used in the batch-summon popup, offered again next time. */
    private int lastBatchCount = 5;
    private OverlayContainer<FlowLayout> batchOverlay;
    private TextBoxComponent batchCountBox;
    private LabelComponent batchPreviewLabel;
    // Responsive layout state, recomputed from the shared ScreenUtils
    // breakpoints. Fixed pixel widths are baked into the panels at build
    // time, so a resize / GUI-scale / window-mode change that alters the
    // layout key rebuilds the panels in place (see applyResponsiveLayout).
    private boolean narrowLayout = false;
    private boolean cursorCallbackRegistered = false;
    private String builtLayoutKey = null;
    private int spawnControlsHeight = 16;
    private double pendingListScroll = -1;
    private double pendingInventoryScroll = -1;
    /** Ticks at which a post-action sync burst is due (see scheduleRefresh). */
    private final java.util.TreeSet<Integer> pendingRefreshDue = new java.util.TreeSet<>();
    private int tickCounter = 0;
    private int lastSyncRequestTick = -100;
    private int lastInventoryRequestTick = -100;

    /** Optimistic spawn/kill: name -> tick at which the pending state expires. */
    private final Map<String, Integer> pendingSpawn = new LinkedHashMap<>();
    private final Map<String, Integer> pendingKill = new LinkedHashMap<>();
    /** Synthetic rows for brand-new names not yet in the server list. */
    private final Map<String, FakePlayersSyncPayload.BotInfo> optimisticBots = new LinkedHashMap<>();

    /** Local toggle states; calibrated from every inventory sync. */
    private boolean attackContinuous = false;
    private boolean useContinuous = false;
    private boolean sneaking = false;

    private int dragMode = DRAG_NONE;
    private int dragButton = -1;
    private boolean dragRight = false;
    private String dragBotName = null;
    private final Set<Integer> dragSlots = new LinkedHashSet<>();
    private final Map<Integer, ItemSlotComponent> slotComponents = new HashMap<>();
    private boolean cursorReturnSent = false;
    /** Latest inventory sync received mid-drag; applied on release. */
    private FakePlayerInventoryPayload deferredInventory = null;

    @Override
    protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.<FlowLayout>create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        // The settings panel's window-mode switch resizes the window without
        // going through init(); the callback re-runs the responsive layout.
        ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.BOTS, this::applyResponsiveLayout);
    }

    @Override
    protected void init() {
        // Resize and GUI-scale changes land here (super re-inflates the
        // existing tree at the new size); swap the panels if the breakpoint
        // layout no longer matches the window.
        super.init();
        applyResponsiveLayout();
    }

    @Override
    public void onClose() {
        finishScreen();
        super.onClose();
    }

    @Override
    public void removed() {
        // Tab switches replace the screen without going through onClose;
        // without this, INSTANCE would keep pointing at a dead screen and
        // sync packets would update it instead of the visible one.
        finishScreen();
        super.removed();
    }

    private void finishScreen() {
        hideBatchPopup();
        hideRemarkPopup();
        // Stop polling (tick only runs while this screen is open, and
        // INSTANCE is cleared) and give any held cursor stack back.
        cancelDrag();
        if (!this.cursorReturnSent && cursorHeld()) {
            this.cursorReturnSent = true;
            sendAction(this.inventory.name(),
                    FakePlayerActionPayload.ACTION_RETURN_CURSOR, 0, false);
        }
        if (INSTANCE == this) {
            INSTANCE = null;
        }
    }

    @Override
    public void tick() {
        super.tick();
        // Scroll positions captured before a responsive panel rebuild are
        // restored once the new containers have been laid out.
        if (this.pendingListScroll >= 0 && this.listScroll != null) {
            this.listScroll.scrollTo(this.pendingListScroll);
            this.pendingListScroll = -1;
        }
        if (this.pendingInventoryScroll >= 0 && this.inventoryScroll != null) {
            this.inventoryScroll.scrollTo(this.pendingInventoryScroll);
            this.pendingInventoryScroll = -1;
        }
        this.tickCounter++;
        // Post-action burst beats (~100/300/700ms after the click). The
        // immediate beat already went out in scheduleRefresh itself.
        while (!this.pendingRefreshDue.isEmpty()
                && this.pendingRefreshDue.first() <= this.tickCounter) {
            this.pendingRefreshDue.pollFirst();
            requestSync(true);
            requestInventorySync();
        }
        // ~250ms poll while the page is open: bots spawned/killed
        // elsewhere (chat commands, other players) and inventory changes
        // appear on their own. Skipped mid-drag so a rebuild cannot
        // interrupt a sweep/distribute gesture (the release sends its
        // own burst); unchanged responses rebuild nothing (onSync /
        // onInventory compare before rebuilding), so this stays cheap.
        if (this.tickCounter % 5 == 0 && this.dragMode == DRAG_NONE) {
            requestSync();
            requestInventorySync();
        }
        boolean pendingChanged = expirePending(this.pendingSpawn) | expirePending(this.pendingKill);
        if (pendingChanged) {
            rebuildList();
        }
    }

    private boolean expirePending(Map<String, Integer> pending) {
        boolean changed = pending.values().removeIf(expiry -> this.tickCounter > expiry);
        if (changed) {
            this.optimisticBots.keySet().removeIf(name -> !this.pendingSpawn.containsKey(name)
                    && this.bots.stream().noneMatch(bot -> bot.name().equals(name)));
        }
        return changed;
    }

    protected FlowLayout buildMain(FlowLayout root) {
        INSTANCE = this;
        Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
        this.contentContainer = master.getValue();
        applyPanels();
        root.child((UIComponent) master.getKey());
        // Draw the server-held cursor stack following the mouse, above the
        // panels. Registered once per screen instance (build runs once;
        // responsive rebuilds only swap the panels below), bound to this
        // screen by Fabric.
        if (!this.cursorCallbackRegistered) {
            this.cursorCallbackRegistered = true;
            //? if <26.1 {
            /*ScreenEvents.afterRender(this).register((screen, drawContext, mouseX, mouseY, tickDelta) ->
                    drawCursor(drawContext, mouseX, mouseY));
            *///?} elif >=26.4 {
            /*ScreenEvents.afterExtract(this).register((screen, drawContext) ->
                    drawCursor(drawContext, drawContext.mouseX(), drawContext.mouseY()));
            *///?} else {
            ScreenEvents.afterExtract(this).register((ScreenEvents.AfterExtract) (screen, drawContext, mouseX, mouseY, tickDelta) ->
                    drawCursor(drawContext, mouseX, mouseY));
            //?}
        }
        requestSync();
        return (FlowLayout) master.getKey();
    }

    // ------------------------------------------------------------ responsive
    //
    // Breakpoints come from ScreenUtils: narrow (window < 560) is a single
    // column — spawn controls, a wrapped chip strip for picking a bot, the
    // selected bot's full row, then the inventories in their own vertical
    // scroll. Compact (< 760) keeps two columns with a 150px list; regular
    // windows get a 170-260px list. Every fixed width below is derived from
    // these helpers at panel-build time, and applyResponsiveLayout rebuilds
    // the panels whenever the derived layout changes (resize, GUI scale,
    // settings window-mode), preserving input text, notice and scroll.

    private int windowWidth() {
        return Math.max(160, ScreenUtils.windowWidth(ScreenUtils.virtualWidth(this.width)));
    }

    /** Height of the area under the tab bar. */
    private int contentHeight() {
        return Math.max(120, ScreenUtils.contentHeight(ScreenUtils.virtualHeight(this.height)));
    }

    private boolean computeNarrow() {
        return ScreenUtils.isNarrow(ScreenUtils.virtualWidth(this.width)) || ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)) <= 0;
    }

    private int leftWidth() {
        return computeNarrow() ? 0 : Math.max(120, ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width)));
    }

    private int rightWidth() {
        if (computeNarrow()) {
            return windowWidth();
        }
        // Never let the two fixed columns exceed the window, whatever
        // contentWidth reports.
        return Math.max(160, Math.min(ScreenUtils.contentWidth(ScreenUtils.virtualWidth(this.width)),
                windowWidth() - leftWidth()));
    }

    /** Usable width inside the inventory panel (padding + scrollbar reserved). */
    private int availWidth() {
        return Math.max(90, rightWidth() - (computeNarrow() ? 28 : 24));
    }

    private int slotGap() {
        return availWidth() >= 134 ? 1 : 0;
    }

    /**
     * Slot edge for the 9-wide grids: 18px whenever 9*18+8 gaps fit, then
     * shrinking with the available width down to a 14px floor (below that
     * the gap drops to 0 first). Scaling the slots — instead of scrolling
     * the grid sideways — keeps every slot visible and keeps hit-testing
     * identical to rendering, since the component bounds are the slot.
     */
    private int slotSize() {
        return Math.max(14, Math.min(18, (availWidth() - 8 * slotGap()) / 9));
    }

    private String layoutKey() {
        return windowWidth() + "x" + ScreenUtils.windowHeight(ScreenUtils.virtualHeight(this.height))
                + ":" + computeNarrow() + ":" + ScreenUtils.isCompact(ScreenUtils.virtualWidth(this.width))
                + ":" + ScreenUtils.leftPanelWidth(ScreenUtils.virtualWidth(this.width))
                + ":" + ScreenUtils.contentWidth(ScreenUtils.virtualWidth(this.width))
                + ":" + slotSize();
    }

    private void applyPanels() {
        this.narrowLayout = computeNarrow();
        this.builtLayoutKey = layoutKey();
        this.contentContainer.clearChildren();
        if (this.narrowLayout) {
            this.contentContainer.child(buildNarrowPanel());
        } else {
            this.contentContainer.child(buildLeftPanel());
            this.contentContainer.child(buildRightPanel());
        }
    }

    private void applyResponsiveLayout() {
        if (this.contentContainer == null || layoutKey().equals(this.builtLayoutKey)) {
            return;
        }
        String nameText = this.nameBox == null ? "" : this.nameBox.getValue();
        Component notice = this.noticeLabel == null ? null : this.noticeLabel.text();
        boolean nameFocused = this.uiAdapter != null && this.nameBox != null
                && this.uiAdapter.rootComponent.carpetGUI$focusHandler() != null
                && this.uiAdapter.rootComponent.carpetGUI$focusHandler().focused() == this.nameBox;
        double listProgress = scrollProgress(this.listScroll);
        double inventoryProgress = scrollProgress(this.inventoryScroll);
        // The batch popup is sized from the window; close it for the panel
        // rebuild and reopen it at the new width with the typed count kept.
        boolean batchPopupOpen = this.batchOverlay != null
                && this.batchOverlay.carpetGUI$parent() != null;
        String batchCountText = batchPopupOpen && this.batchCountBox != null
                ? this.batchCountBox.getValue() : null;
        if (batchPopupOpen) {
            hideBatchPopup();
        }
        // Slot components are about to be replaced; a drag in flight would
        // otherwise finish against stale components.
        cancelDrag();
        applyPanels();
        if (!nameText.isEmpty() && this.nameBox != null) {
            this.nameBox.setValue(nameText);
        }
        if (notice != null && this.noticeLabel != null) {
            this.noticeLabel.text(notice);
        }
        if (nameFocused && this.uiAdapter != null && this.nameBox != null) {
            FocusHandler focusHandler = this.uiAdapter.rootComponent.carpetGUI$focusHandler();
            if (focusHandler != null) {
                focusHandler.focus(this.nameBox, UIComponent.FocusSource.MOUSE_CLICK);
            }
        }
        this.pendingListScroll = listProgress;
        this.pendingInventoryScroll = inventoryProgress;
        if (batchPopupOpen) {
            openBatchPopup(batchCountText);
        }
    }

    private static double scrollProgress(ScrollContainer<FlowLayout> scroll) {
        if (scroll == null || scroll.maxScroll() <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, scroll.scrollOffset() / scroll.maxScroll()));
    }

    private String truncate(String text, int budget) {
        return ScreenUtils.truncateWithEllipsis(text == null ? "" : text,
                Minecraft.getInstance().font, Math.max(12, budget));
    }

    private static MutableComponent colored(String text, int color) {
        return Component.literal(text)
                .withStyle(style -> style.withColor(TextColor.fromRgb(color & 0xFFFFFF)));
    }

    /** Single-line label truncated to budget, full text on hover. */
    private LabelComponent truncatedLabel(String text, int budget, int color) {
        String shown = truncate(text, budget);
        LabelComponent label = UIComponents.label(colored(shown, color));
        if (!shown.equals(text)) {
            label.tooltip(Component.literal(text));
        }
        return label;
    }

    /** Label that wraps inside its column instead of overflowing it. */
    private LabelComponent wrappingLabel(Component text, int color) {
        LabelComponent label = UIComponents.label(text);
        label.color(Color.ofArgb(color));
        label.carpetGUI$horizontalSizing(Sizing.fill(100));
        return label;
    }

    /**
     * Pill-ish button surface: fully rounded ends (radius = half height)
     * over the neutral acrylic tints. ScreenUtils.btn repaints a flat
     * hover fill on enter/leave, so re-apply the pill after it — these
     * subscribers run after btn's own and win.
     */
    private static void pillSurface(FlowLayout button, int height, boolean highlighted) {
        int radius = Math.max(3, height / 2);
        Surface rest = Surface.acrylic(
                highlighted ? UITheme.BG_SELECTED : UITheme.BG_ROW,
                highlighted ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE,
                UITheme.BORDER_HIGHLIGHT, radius, false);
        Surface hover = Surface.acrylic(
                highlighted ? UITheme.BG_SELECTED : UITheme.BG_HOVER,
                highlighted ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE,
                UITheme.BORDER_HIGHLIGHT, radius, false);
        button.surface(rest);
        button.carpetGUI$mouseEnter().subscribe((MouseEnter) () -> button.surface(hover));
        button.carpetGUI$mouseLeave().subscribe((MouseLeave) () -> button.surface(rest));
    }

    /** Fixed-width pill button; label truncates to fit, full text on hover. */
    private FlowLayout fixedBtn(Component full, int width, int height, int color, Runnable action) {
        String plain = full.getString();
        String shown = truncate(plain, width - 10);
        FlowLayout button = ScreenUtils.btn(colored(shown, color),
                Sizing.fixed(width), Sizing.fixed(height), action);
        pillSurface(button, height, false);
        if (!shown.equals(plain)) {
            button.carpetGUI$tooltip(full);
        }
        return button;
    }

    private ItemStack cursorStack() {
        if (this.inventory == null || this.inventory.cursor() == null
                || this.inventory.cursor().isEmpty()) {
            return ItemStack.EMPTY;
        }
        return ItemSlotComponent.toStack(this.inventory.cursor());
    }

    private boolean cursorHeld() {
        return !cursorStack().isEmpty();
    }

    //? if <26.1 {
    /*private void drawCursor(GuiGraphics graphics, int mouseX, int mouseY) {
        ItemStack stack = cursorStack();
        if (stack.isEmpty()) {
            return;
        }
        graphics.renderItem(stack, mouseX - 8, mouseY - 8);
        graphics.renderItemDecorations(Minecraft.getInstance().font, stack, mouseX - 8, mouseY - 8);
    }
    *///?} else {
    private void drawCursor(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        ItemStack stack = cursorStack();
        if (stack.isEmpty()) {
            return;
        }
        graphics.extractItem(stack, mouseX - 8, mouseY - 8);
        graphics.extractItemDecorations(Minecraft.getInstance().font, stack, mouseX - 8, mouseY - 8);
    }
    //?}

    // Screen-level release: a drag must finish even when the button is let
    // go outside any slot (component mouse-up only fires over a slot).
    //? if >=1.21.9 {
    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        onMouseReleased(event.button());
        return super.mouseReleased(event);
    }
    //?} else {
    /*@Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        onMouseReleased(button);
        return super.mouseReleased(mouseX, mouseY, button);
    }
    *///?}

    // ------------------------------------------------------------------ left

    /**
     * Header controls, always stacked so nothing can overlap or truncate
     * (beta.5 screenshot: input + spawn + refresh squeezed onto one row):
     * the name input takes a full-width row of its own, then spawn /
     * batch summon / refresh share the row(s) below — one row of three
     * when the column is wide enough for the longest label, otherwise
     * two rows. Same in narrow mode, where panelInner is the full window
     * width. The all-online/all-offline actions live on each group
     * section header instead, scoped to that group.
     */
    private FlowLayout buildSpawnControls(int panelInner) {
        int inner = Math.max(60, panelInner);
        // Three across needs ~52px per pill for "批量召唤"/"Batch summon".
        boolean threeAcross = inner >= 156;
        int buttonRows = threeAcross ? 1 : 2;
        // Input row 18 + gap 4 + button rows of 16 with 4px gaps.
        this.spawnControlsHeight = 18 + 4 + buttonRows * 16 + (buttonRows - 1) * 4;

        this.nameBox = UIComponents.textBox(Sizing.fixed(inner));
        // Long enough for a batch spec (bot*5 / bot1,bot2,...), not just one name.
        this.nameBox.setMaxLength(128);
        this.nameBox.setSuggestion(Component.translatable("gui.bots.name_hint").getString());
        this.nameBox.carpetGUI$focusGained().subscribe((FocusGained) (s) -> this.nameBox.setSuggestion(""));

        FlowLayout box = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        box.gap(4);
        FlowLayout inputRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        inputRow.verticalAlignment(VerticalAlignment.CENTER);
        inputRow.child(this.nameBox);
        box.child(inputRow);

        // Refresh is a manual sync burst, not just the throttled poll.
        List<FlowLayout> buttons = new ArrayList<>();
        int perRow = threeAcross ? 3 : 2;
        int buttonW = Math.max(30, (inner - (perRow - 1) * 4) / perRow);
        buttons.add(fixedBtn(Component.translatable("gui.bots.spawn_new"),
                buttonW, 16, UITheme.TEXT_PRIMARY, this::spawnFromInput));
        buttons.add(fixedBtn(Component.translatable("gui.bots.batch_summon"),
                buttonW, 16, UITheme.TEXT_PRIMARY,
                () -> openBatchPopup(String.valueOf(this.lastBatchCount))));
        buttons.add(fixedBtn(Component.translatable("gui.bots.refresh"),
                buttonW, 16, UITheme.TEXT_PRIMARY, this::scheduleRefresh));
        for (int i = 0; i < buttons.size(); i += perRow) {
            FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
            row.gap(4);
            row.verticalAlignment(VerticalAlignment.CENTER);
            for (int j = i; j < Math.min(i + perRow, buttons.size()); j++) {
                row.child(buttons.get(j));
            }
            box.child(row);
        }
        return box;
    }

    private LabelComponent buildNoticeLabel() {
        this.noticeLabel = wrappingLabel(Component.empty(), UITheme.WARN_AMBER);
        return this.noticeLabel;
    }

    private FlowLayout buildLeftPanel() {
        int panelW = leftWidth();
        FlowLayout panel = UIContainers.verticalFlow(Sizing.fixed(panelW), Sizing.fill(99));
        panel.padding(Insets.of(6));
        panel.gap(6);
        panel.child(buildSpawnControls(panelW - 12));
        panel.child(buildNoticeLabel());

        this.listContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.listContent.gap(4);
        this.listContent.padding(Insets.of(4));
        int scrollH = Math.max(40, contentHeight() - this.spawnControlsHeight - 42);
        this.listScroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fixed(scrollH), this.listContent);
        this.listScroll.surface(Surface.flat(UITheme.BG_INSET));
        this.listScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(this.listScroll);
        rebuildList();
        return panel;
    }

    /**
     * Narrow single column: spawn controls and a wrapped chip strip for
     * picking a bot stay pinned at the top, the selected bot's full row
     * (state, position, spawn/kill/delete) sits under it, and
     * the inventories scroll below. No function is dropped versus the
     * two-column layout.
     */
    private FlowLayout buildNarrowPanel() {
        int inner = windowWidth() - 12;
        FlowLayout panel = UIContainers.verticalFlow(Sizing.fill(100), Sizing.fill(99));
        panel.padding(Insets.of(6));
        panel.gap(6);
        panel.child(buildSpawnControls(inner));
        panel.child(buildNoticeLabel());

        this.listContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.listContent.gap(4);
        this.listContent.padding(Insets.of(4));
        int chipsH = contentHeight() < 260 ? 40 : 56;
        this.listScroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fixed(chipsH), this.listContent);
        this.listScroll.surface(Surface.flat(UITheme.BG_INSET));
        this.listScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(this.listScroll);

        this.selectedContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        panel.child(this.selectedContent);

        this.inventoryContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.inventoryContent.gap(4);
        int inventoryH = Math.max(48, contentHeight() - this.spawnControlsHeight
                - chipsH - selectedRowHeightEstimate() - 48);
        this.inventoryScroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fixed(inventoryH), this.inventoryContent);
        this.inventoryScroll.surface(Surface.flat(UITheme.BG_INSET));
        this.inventoryScroll.padding(Insets.of(4));
        this.inventoryScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(this.inventoryScroll);
        rebuildList();
        rebuildInventory();
        return panel;
    }

    /** Height reserved for the selected bot's row in the narrow column. */
    private int selectedRowHeightEstimate() {
        FakePlayersSyncPayload.BotInfo selected = findBot(this.selectedName);
        if (selected == null) {
            return 24;
        }
        return selected.dimension() == null || selected.dimension().isEmpty() ? 56 : 72;
    }

    private FakePlayersSyncPayload.BotInfo findBot(String name) {
        if (name == null) {
            return null;
        }
        for (FakePlayersSyncPayload.BotInfo bot : this.bots) {
            if (bot.name().equals(name)) {
                return bot;
            }
        }
        return this.optimisticBots.get(name);
    }

    private List<FakePlayersSyncPayload.BotInfo> shownBots() {
        List<FakePlayersSyncPayload.BotInfo> shown = new ArrayList<>();
        for (FakePlayersSyncPayload.BotInfo bot : this.optimisticBots.values()) {
            if (this.bots.stream().noneMatch(b -> b.name().equals(bot.name()))) {
                shown.add(bot);
            }
        }
        shown.addAll(this.bots);
        return shown;
    }

    private List<FakePlayersSyncPayload.GroupInfo> displayGroups() {
        List<FakePlayersSyncPayload.GroupInfo> out = new ArrayList<>(this.groups);
        if (this.pendingGroup != null
                && this.optimisticBots.values().stream()
                        .anyMatch(bot -> "pending".equals(bot.groupId()))) {
            out.add(this.pendingGroup);
        }
        return out;
    }

    private void rebuildList() {
        if (this.listContent == null) {
            return;
        }
        List<FakePlayersSyncPayload.BotInfo> shown = shownBots();
        if (this.narrowLayout) {
            rebuildChips(shown);
            rebuildSelected(shown);
            return;
        }
        this.listContent.clearChildren();
        if (shown.isEmpty() && displayGroups().isEmpty()) {
            this.listContent.child(wrappingLabel(
                    Component.translatable("gui.bots.empty"), UITheme.TEXT_SECONDARY));
            return;
        }
        int rowW = Math.max(80, leftWidth() - 28);
        // Single/manual bots first, then each batch 小组 (max 20 bots)
        // under its own collapsible header with scoped actions.
        List<FakePlayersSyncPayload.BotInfo> single = groupBots(shown, "");
        this.listContent.child(buildGroupHeader(single, rowW, null));
        if (single.isEmpty()) {
            this.listContent.child(wrappingLabel(
                    Component.translatable("gui.bots.group_single_empty"), UITheme.TEXT_MUTED));
        }
        for (FakePlayersSyncPayload.BotInfo bot : single) {
            this.listContent.child(buildBotRow(bot, rowW));
        }
        for (FakePlayersSyncPayload.GroupInfo group : displayGroups()) {
            List<FakePlayersSyncPayload.BotInfo> members = groupBots(shown, group.id());
            this.listContent.child(buildGroupHeader(members, rowW, group));
            if (!this.collapsedGroups.contains(group.id())) {
                if (members.isEmpty()) {
                    this.listContent.child(wrappingLabel(
                            Component.translatable("gui.bots.group_batch_empty"), UITheme.TEXT_MUTED));
                }
                for (FakePlayersSyncPayload.BotInfo bot : members) {
                    this.listContent.child(buildBotRow(bot, rowW));
                }
            }
        }
    }

    /** Bots of one group ("" = single/manual), server order kept. */
    private static List<FakePlayersSyncPayload.BotInfo> groupBots(
            List<FakePlayersSyncPayload.BotInfo> shown, String groupId) {
        List<FakePlayersSyncPayload.BotInfo> group = new ArrayList<>();
        for (FakePlayersSyncPayload.BotInfo bot : shown) {
            if (groupId.equals(bot.groupId() == null ? "" : bot.groupId())) {
                group.add(bot);
            }
        }
        return group;
    }

    private static String displayName(FakePlayersSyncPayload.BotInfo bot) {
        return bot.remark() == null || bot.remark().isEmpty()
                ? bot.name() : bot.name() + " (" + bot.remark() + ")";
    }

    /**
     * Section header: title (group name + remark + online/total) plus
     * scoped pills — all-online/all-offline, and for a 小组 also remark
     * edit and delete-group. Title click collapses a 小组. Buttons pack
     * into rows so nothing squeezes or overlaps at any width.
     */
    private FlowLayout buildGroupHeader(List<FakePlayersSyncPayload.BotInfo> group,
                                        int width,
                                        FakePlayersSyncPayload.GroupInfo info) {
        long online = group.stream().filter(FakePlayersSyncPayload.BotInfo::online).count();
        String title;
        if (info == null) {
            title = Component.translatable("gui.bots.group_single").getString();
        } else {
            title = (this.collapsedGroups.contains(info.id()) ? "▸ " : "▾ ") + info.name()
                    + (info.remark() == null || info.remark().isEmpty()
                            ? "" : " (" + info.remark() + ")");
        }
        title += " " + online + "/" + group.size();
        String gid = info == null ? "" : info.id();

        FlowLayout header = UIContainers.verticalFlow(Sizing.fixed(width), Sizing.content());
        header.gap(3);
        header.carpetGUI$margins(Insets.top(4));
        FlowLayout titleBox = UIContainers.horizontalFlow(Sizing.fixed(width), Sizing.fixed(16));
        titleBox.verticalAlignment(VerticalAlignment.CENTER);
        titleBox.child(truncatedLabel(title, Math.max(24, width - 2), UITheme.TEXT_PRIMARY));
        if (info != null) {
            titleBox.carpetGUI$cursorStyle(CursorStyle.HAND);
            titleBox.carpetGUI$mouseDown().subscribe((MouseDown) (event, doubled) -> {
                if (event.button() != 0) {
                    return false;
                }
                if (!this.collapsedGroups.remove(info.id())) {
                    this.collapsedGroups.add(info.id());
                }
                rebuildList();
                return true;
            });
        }
        header.child(titleBox);

        List<FlowLayout> buttons = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        addRowButton(buttons, widths, Component.translatable("gui.bots.spawn_all"),
                UITheme.TEXT_PRIMARY, width, () -> spawnAllGroup(gid));
        addRowButton(buttons, widths, Component.translatable("gui.bots.kill_all"),
                UITheme.DANGER, width, () -> killAllGroup(gid));
        if (info != null && !"pending".equals(info.id())) {
            addRowButton(buttons, widths, Component.translatable("gui.bots.remark"),
                    UITheme.TEXT_PRIMARY, width, () -> openRemarkPopup(
                            Component.translatable("gui.bots.group_remark_title", info.name()).getString(),
                            info.remark(), remark -> sendTextAction(info.id(),
                                    FakePlayerActionPayload.ACTION_SET_GROUP_REMARK, remark)));
            addRowButton(buttons, widths, Component.translatable("gui.bots.delete_group"),
                    UITheme.DANGER, width, () -> openConfirmPopup(
                            Component.translatable("gui.bots.delete_group_confirm", info.name()).getString(),
                            () -> {
                                this.groups.removeIf(g -> g.id().equals(info.id()));
                                this.bots.removeIf(b -> info.id().equals(b.groupId()));
                                rebuildList();
                                sendTextAction(info.id(),
                                        FakePlayerActionPayload.ACTION_DELETE_GROUP, "");
                            }));
        }
        FlowLayout buttonRow = null;
        int rowUsed = 0;
        for (int i = 0; i < buttons.size(); i++) {
            int buttonW = widths.get(i);
            if (buttonRow == null || rowUsed + 3 + buttonW > width) {
                buttonRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(15));
                buttonRow.gap(3);
                header.child(buttonRow);
                rowUsed = 0;
            }
            buttonRow.child(buttons.get(i));
            rowUsed += (rowUsed > 0 ? 3 : 0) + buttonW;
        }
        return header;
    }

    /** Small modal: one remark textbox (max 32) + cancel/save. */
    private void openRemarkPopup(String title, String initial,
                                 java.util.function.Consumer<String> onSave) {
        hideRemarkPopup();
        int dialogW = Math.max(160, Math.min(300, windowWidth() - 16));
        int inner = dialogW - 16;
        FlowLayout dialog = UIContainers.verticalFlow(Sizing.fixed(dialogW), Sizing.content());
        dialog.surface(UITheme.dialog())
                .alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
        dialog.padding(Insets.of(8));
        dialog.gap(6);
        dialog.child(truncatedLabel(title, inner, UITheme.TEXT_PRIMARY));
        TextBoxComponent box = UIComponents.textBox(Sizing.fixed(inner));
        box.setMaxLength(32);
        box.setValue(initial == null ? "" : initial);
        box.setSuggestion(Component.translatable("gui.bots.remark_hint").getString());
        dialog.child(box);
        FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        buttons.gap(6);
        int buttonW = Math.max(40, (inner - 6) / 2);
        buttons.child(fixedBtn(Component.translatable("gui.bots.cancel"),
                buttonW, 18, UITheme.TEXT_PRIMARY, this::hideRemarkPopup));
        buttons.child(fixedBtn(Component.translatable("gui.bots.save"),
                buttonW, 18, UITheme.TEXT_PRIMARY, () -> {
                    String value = box.getValue().trim();
                    hideRemarkPopup();
                    onSave.accept(value);
                }));
        dialog.child(buttons);
        this.remarkOverlay = UIContainers.<FlowLayout>overlay(dialog);
        this.remarkOverlay.surface(Surface.flat(UITheme.BG_SCRIM));
        this.remarkOverlay.closeOnClick(true);
        FlowLayout root = (FlowLayout) this.uiAdapter.rootComponent;
        root.child(root.children().size(), this.remarkOverlay);
    }

    /** Small modal confirm (delete group). */
    private void openConfirmPopup(String text, Runnable onConfirm) {
        hideRemarkPopup();
        int dialogW = Math.max(160, Math.min(300, windowWidth() - 16));
        int inner = dialogW - 16;
        FlowLayout dialog = UIContainers.verticalFlow(Sizing.fixed(dialogW), Sizing.content());
        dialog.surface(UITheme.dialog())
                .alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
        dialog.padding(Insets.of(8));
        dialog.gap(6);
        dialog.child(wrappingLabel(Component.literal(text), UITheme.TEXT_PRIMARY));
        FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        buttons.gap(6);
        int buttonW = Math.max(40, (inner - 6) / 2);
        buttons.child(fixedBtn(Component.translatable("gui.bots.cancel"),
                buttonW, 18, UITheme.TEXT_PRIMARY, this::hideRemarkPopup));
        buttons.child(fixedBtn(Component.translatable("gui.bots.delete"),
                buttonW, 18, UITheme.DANGER, () -> {
                    hideRemarkPopup();
                    onConfirm.run();
                }));
        dialog.child(buttons);
        this.remarkOverlay = UIContainers.<FlowLayout>overlay(dialog);
        this.remarkOverlay.surface(Surface.flat(UITheme.BG_SCRIM));
        this.remarkOverlay.closeOnClick(true);
        FlowLayout root = (FlowLayout) this.uiAdapter.rootComponent;
        root.child(root.children().size(), this.remarkOverlay);
    }

    private void hideRemarkPopup() {
        if (this.remarkOverlay != null && this.remarkOverlay.carpetGUI$parent() != null) {
            this.remarkOverlay.carpetGUI$parent().removeChild(this.remarkOverlay);
        }
        this.remarkOverlay = null;
    }

    private void sendTextAction(String name, int action, String text) {
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(
                new FakePlayerActionPayload(name, action, 0, false, text));
        scheduleRefresh();
    }

    /**
     * Narrow mode: bot picker as chips packed into wrapped rows, under the
     * same two group headers as the wide list (with their scoped
     * all-online/all-offline pills and the collapsible batch section).
     */
    private void rebuildChips(List<FakePlayersSyncPayload.BotInfo> shown) {
        this.listContent.clearChildren();
        if (shown.isEmpty() && displayGroups().isEmpty()) {
            this.listContent.child(wrappingLabel(
                    Component.translatable("gui.bots.empty"), UITheme.TEXT_SECONDARY));
            return;
        }
        int inner = Math.max(60, windowWidth() - 28);
        List<FakePlayersSyncPayload.BotInfo> single = groupBots(shown, "");
        this.listContent.child(buildGroupHeader(single, inner, null));
        if (single.isEmpty()) {
            this.listContent.child(wrappingLabel(
                    Component.translatable("gui.bots.group_single_empty"), UITheme.TEXT_MUTED));
        }
        addChips(single, inner);
        for (FakePlayersSyncPayload.GroupInfo group : displayGroups()) {
            List<FakePlayersSyncPayload.BotInfo> members = groupBots(shown, group.id());
            this.listContent.child(buildGroupHeader(members, inner, group));
            if (!this.collapsedGroups.contains(group.id())) {
                if (members.isEmpty()) {
                    this.listContent.child(wrappingLabel(
                            Component.translatable("gui.bots.group_batch_empty"), UITheme.TEXT_MUTED));
                }
                addChips(members, inner);
            }
        }
    }

    private void addChips(List<FakePlayersSyncPayload.BotInfo> group, int inner) {
        FlowLayout row = null;
        int rowUsed = 0;
        for (FakePlayersSyncPayload.BotInfo bot : group) {
            int chipW = chipWidth(bot, inner);
            if (row == null || rowUsed + 3 + chipW > inner) {
                row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
                row.gap(3);
                this.listContent.child(row);
                rowUsed = 0;
            }
            row.child(buildBotChip(bot, chipW));
            rowUsed += (rowUsed > 0 ? 3 : 0) + chipW;
        }
    }

    private String botStateText(FakePlayersSyncPayload.BotInfo bot) {
        boolean spawning = this.pendingSpawn.containsKey(bot.name()) && !bot.online();
        boolean killing = this.pendingKill.containsKey(bot.name()) && bot.online();
        String stateKey = spawning ? "gui.bots.pending_spawn"
                : killing ? "gui.bots.pending_kill"
                : bot.online() ? "gui.bots.online" : "gui.bots.offline";
        return Component.translatable(stateKey).getString();
    }

    private int botDotColor(FakePlayersSyncPayload.BotInfo bot) {
        boolean spawning = this.pendingSpawn.containsKey(bot.name()) && !bot.online();
        boolean killing = this.pendingKill.containsKey(bot.name()) && bot.online();
        return spawning || killing ? UITheme.WARN_AMBER
                : bot.online() ? UITheme.SUCCESS : UITheme.TEXT_MUTED;
    }

    private int chipWidth(FakePlayersSyncPayload.BotInfo bot, int inner) {
        int textW = Minecraft.getInstance().font.width(
                "● " + displayName(bot) + " " + botStateText(bot));
        return Math.max(36, Math.min(Math.min(inner, 170), textW + 12));
    }

    private FlowLayout buildBotChip(FakePlayersSyncPayload.BotInfo bot, int chipW) {
        boolean selected = bot.name().equals(this.selectedName);
        String state = botStateText(bot);
        FlowLayout chip = UIContainers.horizontalFlow(Sizing.fixed(chipW), Sizing.fixed(16));
        chip.surface(Surface.acrylic(selected ? UITheme.BG_SELECTED : UITheme.BG_ROW,
                selected ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE,
                UITheme.BORDER_HIGHLIGHT, 8, false));
        chip.padding(Insets.of(0, 0, 8, 8));
        chip.verticalAlignment(VerticalAlignment.CENTER);
        chip.carpetGUI$cursorStyle(CursorStyle.HAND);
        int nameBudget = chipW - 12
                - Minecraft.getInstance().font.width("● ")
                - Minecraft.getInstance().font.width(" " + state);
        MutableComponent text = colored("● ", botDotColor(bot));
        text.append(colored(truncate(displayName(bot), nameBudget), UITheme.TEXT_PRIMARY));
        text.append(colored(" " + state, UITheme.TEXT_SECONDARY));
        chip.child(UIComponents.label(text));
        chip.carpetGUI$tooltip(Component.literal(displayName(bot) + " " + state));
        chip.carpetGUI$mouseDown().subscribe((MouseDown) (event, doubled) -> {
            if (event.button() != 0) {
                return false;
            }
            selectBot(bot.name());
            return true;
        });
        return chip;
    }

    /** Select a bot and open its detail (inventory + actions) at once. */
    private void selectBot(String name) {
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        this.selectedName = name;
        sendAction(name, FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
        rebuildList();
    }

    /** Narrow mode: the selected bot's full row under the chip strip. */
    private void rebuildSelected(List<FakePlayersSyncPayload.BotInfo> shown) {
        if (this.selectedContent == null) {
            return;
        }
        this.selectedContent.clearChildren();
        FakePlayersSyncPayload.BotInfo selected = null;
        for (FakePlayersSyncPayload.BotInfo bot : shown) {
            if (bot.name().equals(this.selectedName)) {
                selected = bot;
                break;
            }
        }
        if (selected == null) {
            this.selectedContent.child(wrappingLabel(
                    Component.translatable("gui.bots.inventory_hint"), UITheme.TEXT_SECONDARY));
            return;
        }
        this.selectedContent.child(buildBotRow(selected, Math.max(80, windowWidth() - 12)));
    }

    private FlowLayout buildBotRow(FakePlayersSyncPayload.BotInfo bot, int rowW) {
        boolean selected = bot.name().equals(this.selectedName);
        boolean spawning = this.pendingSpawn.containsKey(bot.name()) && !bot.online();
        boolean killing = this.pendingKill.containsKey(bot.name()) && bot.online();
        int inner = Math.max(40, rowW - 12);
        FlowLayout row = UIContainers.verticalFlow(Sizing.fixed(rowW), Sizing.content());
        row.surface(Surface.acrylic(selected ? UITheme.BG_SELECTED : UITheme.BG_ROW,
                selected ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE,
                UITheme.BORDER_HIGHLIGHT, 6, false));
        row.padding(Insets.of(6));
        row.gap(3);
        row.carpetGUI$cursorStyle(CursorStyle.HAND);
        // Whole row selects and opens the detail. Child buttons are
        // dispatched first and consume their clicks, so spawn/kill/delete
        // never also trigger selection.
        row.carpetGUI$mouseDown().subscribe((MouseDown) (event, doubled) -> {
            if (event.button() != 0) {
                return false;
            }
            selectBot(bot.name());
            return true;
        });

        String state = botStateText(bot);
        int nameBudget = inner
                - Minecraft.getInstance().font.width("● ")
                - Minecraft.getInstance().font.width(" " + state);
        MutableComponent nameText = colored("● ", botDotColor(bot));
        nameText.append(colored(truncate(displayName(bot), nameBudget), UITheme.TEXT_PRIMARY));
        nameText.append(colored(" " + state, UITheme.TEXT_SECONDARY));
        LabelComponent name = UIComponents.label(nameText);
        name.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
        if (Minecraft.getInstance().font.width(displayName(bot)) > nameBudget) {
            name.tooltip(Component.literal(displayName(bot)));
        }
        row.child(name);

        // Action buttons get their own packed row(s) under the name instead
        // of competing with it for the same line, so a compact 150px list
        // never squeezes either.
        List<FlowLayout> buttons = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        if (!spawning && !killing) {
            if (bot.online()) {
                addRowButton(buttons, widths, Component.translatable("gui.bots.kill"),
                        UITheme.DANGER, inner, () -> doKill(bot.name()));
            } else {
                addRowButton(buttons, widths, Component.translatable("gui.bots.spawn"),
                        UITheme.TEXT_PRIMARY, inner, () -> doSpawn(bot.name()));
            }
        }
        if (!bot.online() && !spawning) {
            addRowButton(buttons, widths, Component.translatable("gui.bots.delete"),
                    UITheme.DANGER, inner, () -> {
                        // Optimistic: drop the row (and its detail) now;
                        // the sync burst restores it if the server refuses.
                        this.optimisticBots.remove(bot.name());
                        this.bots.removeIf(b -> b.name().equals(bot.name()));
                        if (bot.name().equals(this.selectedName)) {
                            this.selectedName = null;
                            this.inventory = null;
                            rebuildInventory();
                        }
                        rebuildList();
                        sendAction(bot.name(), FakePlayerActionPayload.ACTION_DELETE_RECORD, 0, false);
                    });
        }
        FlowLayout buttonRow = null;
        int rowUsed = 0;
        for (int i = 0; i < buttons.size(); i++) {
            int buttonW = widths.get(i);
            if (buttonRow == null || rowUsed + 3 + buttonW > inner) {
                buttonRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(15));
                buttonRow.gap(3);
                row.child(buttonRow);
                rowUsed = 0;
            }
            buttonRow.child(buttons.get(i));
            rowUsed += (rowUsed > 0 ? 3 : 0) + buttonW;
        }

        if (bot.dimension() == null || bot.dimension().isEmpty()) {
            // Optimistic row for a brand-new name: no position known yet.
            row.child(truncatedLabel(
                    Component.translatable("gui.bots.pending_spawn").getString(),
                    inner, UITheme.TEXT_SECONDARY));
            return row;
        }
        String dimension = bot.dimension().replace("minecraft:", "");
        String info = String.format("%s  %d, %d, %d  %s", dimension,
                (int) Math.floor(bot.x()), (int) Math.floor(bot.y()), (int) Math.floor(bot.z()),
                bot.gameMode());
        row.child(truncatedLabel(info, inner, UITheme.TEXT_SECONDARY));

        String times = Component.translatable("gui.bots.last_join", formatTime(bot.lastJoin())).getString()
                + "  " + Component.translatable("gui.bots.last_leave", formatTime(bot.lastLeave())).getString();
        row.child(truncatedLabel(times, inner, UITheme.TEXT_MUTED));
        return row;
    }

    private void addRowButton(List<FlowLayout> buttons, List<Integer> widths,
                              Component label, int color, int inner, Runnable action) {
        int width = Math.max(28, Math.min(inner,
                Minecraft.getInstance().font.width(label.getString()) + 14));
        buttons.add(fixedBtn(label, width, 15, color, action));
        widths.add(width);
    }

    private static String formatTime(long millis) {
        if (millis <= 0) {
            return "-";
        }
        return FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()));
    }

    private void doSpawn(String name) {
        this.selectedName = name;
        this.pendingKill.remove(name);
        // Optimistic: show the bot as spawning immediately instead of
        // waiting for the join to become visible server-side. The next
        // sync (server re-sync, burst or poll) confirms it; the
        // pending state expires after ~5s if the spawn truly failed.
        this.pendingSpawn.put(name, this.tickCounter + 100);
        if (this.bots.stream().noneMatch(bot -> bot.name().equals(name))) {
            // Brand-new single summon: single group (an existing record
            // keeps its own group, handled by shownBots dedupe).
            this.optimisticBots.putIfAbsent(name, new FakePlayersSyncPayload.BotInfo(
                    name, false, 0, 0, 0, "", 0, 0, "", 0, 0, false, "", ""));
        }
        rebuildList();
        sendAction(name, FakePlayerActionPayload.ACTION_SPAWN, 0, false);
    }

    private void doKill(String name) {
        this.pendingSpawn.remove(name);
        this.pendingKill.put(name, this.tickCounter + 100);
        rebuildList();
        sendAction(name, FakePlayerActionPayload.ACTION_KILL, 0, false);
    }

    // ----------------------------------------------------------------- right

    private FlowLayout buildRightPanel() {
        FlowLayout panel = UIContainers.verticalFlow(Sizing.fixed(rightWidth()), Sizing.fill(99));
        panel.surface(Surface.flat(UITheme.BG_INSET));
        panel.padding(Insets.of(8));
        this.inventoryContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.inventoryContent.gap(4);
        this.inventoryScroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fixed(Math.max(40, contentHeight() - 16)),
                this.inventoryContent);
        this.inventoryScroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(this.inventoryScroll);
        rebuildInventory();
        return panel;
    }

    private void rebuildInventory() {
        if (this.inventoryContent == null) {
            return;
        }
        this.slotComponents.clear();
        this.inventoryContent.clearChildren();
        if (this.inventory == null) {
            this.inventoryContent.child(wrappingLabel(
                    Component.translatable("gui.bots.inventory_hint"), UITheme.TEXT_SECONDARY));
            return;
        }
        String title = Component.translatable("gui.bots.inventory_title", this.inventory.name()).getString();
        this.inventoryContent.child(truncatedLabel(title, availWidth(), UITheme.ACCENT));
        this.inventoryContent.child(wrappingLabel(
                Component.translatable("gui.bots.transfer_hint"), UITheme.TEXT_SECONDARY));
        buildBotRemarkEditor();

        if (!this.inventory.online()) {
            this.inventoryContent.child(wrappingLabel(
                    Component.translatable("gui.bots.inventory_offline"), UITheme.WARN_AMBER));
            return;
        }

        buildActionControls();
        buildBatchButtons();

        int size = slotSize();
        // Equipment row: head, chest, legs, feet, offhand.
        this.inventoryContent.child(sectionLabel("gui.bots.equipment"));
        FlowLayout equipment = slotRow(size);
        equipment.child(slotComponent(this.inventory.botSlots(), 39, "gui.bots.slot.head", true, size));
        equipment.child(slotComponent(this.inventory.botSlots(), 38, "gui.bots.slot.chest", true, size));
        equipment.child(slotComponent(this.inventory.botSlots(), 37, "gui.bots.slot.legs", true, size));
        equipment.child(slotComponent(this.inventory.botSlots(), 36, "gui.bots.slot.feet", true, size));
        equipment.child(slotComponent(this.inventory.botSlots(), 40, "gui.bots.slot.offhand", true, size));
        this.inventoryContent.child(equipment);

        this.inventoryContent.child(sectionLabel("gui.bots.bot_inventory"));
        for (int row = 0; row < 3; row++) {
            this.inventoryContent.child(gridRow(this.inventory.botSlots(), 9 + row * 9, true, size));
        }
        this.inventoryContent.child(gridRow(this.inventory.botSlots(), 0, true, size));

        this.inventoryContent.child(sectionLabel("gui.bots.your_inventory"));
        for (int row = 0; row < 3; row++) {
            this.inventoryContent.child(gridRow(this.inventory.playerSlots(), 9 + row * 9, false, size));
        }
        this.inventoryContent.child(gridRow(this.inventory.playerSlots(), 0, false, size));
    }

    /** Bot remark editor in the detail panel (persisted server-side). */
    private void buildBotRemarkEditor() {
        String botName = this.inventory.name();
        FakePlayersSyncPayload.BotInfo bot = findBot(botName);
        String current = bot == null || bot.remark() == null ? "" : bot.remark();
        FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        row.gap(4);
        row.verticalAlignment(VerticalAlignment.CENTER);
        int labelW = Minecraft.getInstance().font.width(
                Component.translatable("gui.bots.remark").getString()) + 4;
        row.child(UIComponents.label(colored(
                Component.translatable("gui.bots.remark").getString(), UITheme.TEXT_PRIMARY)));
        int boxW = Math.max(60, availWidth() - labelW - 52);
        TextBoxComponent box = UIComponents.textBox(Sizing.fixed(boxW));
        box.setMaxLength(32);
        box.setValue(botName.equals(this.remarkDraftBot) && this.remarkDraft != null
                ? this.remarkDraft : current);
        box.setSuggestion(Component.translatable("gui.bots.remark_hint").getString());
        box.onChanged().subscribe((TextBoxComponent.OnChanged) value -> {
            this.remarkDraftBot = botName;
            this.remarkDraft = value;
        });
        row.child(box);
        row.child(fixedBtn(Component.translatable("gui.bots.save"), 44, 16,
                UITheme.TEXT_PRIMARY, () -> {
                    this.remarkDraft = null;
                    this.remarkDraftBot = null;
                    sendTextAction(botName,
                            FakePlayerActionPayload.ACTION_SET_BOT_REMARK,
                            box.getValue().trim());
                }));
        this.inventoryContent.child(row);
    }

    private void buildBatchButtons() {
        String botName = this.inventory.name();
        // Capture this snapshot: by click time the page may show another
        // bot, and the slot list must belong to the captured botName.
        FakePlayerInventoryPayload snapshot = this.inventory;
        int buttonW = Math.max(30, Math.min(160, (availWidth() - 3) / 2));
        FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
        row.gap(3);
        row.child(fixedBtn(Component.translatable("gui.bots.take_all"),
                buttonW, 15, UITheme.TEXT_PRIMARY, () -> {
                    List<Integer> slots = new ArrayList<>();
                    for (FakePlayerInventoryPayload.SlotInfo info : snapshot.botSlots()) {
                        if (!info.isEmpty()) {
                            slots.add(info.slot());
                        }
                    }
                    sendBatch(botName, slots);
                }));
        row.child(fixedBtn(Component.translatable("gui.bots.give_all"),
                buttonW, 15, UITheme.TEXT_PRIMARY, () -> {
                    List<Integer> slots = new ArrayList<>();
                    for (FakePlayerInventoryPayload.SlotInfo info : snapshot.playerSlots()) {
                        if (!info.isEmpty()) {
                            slots.add(PLAYER_SLOT_OFFSET + info.slot());
                        }
                    }
                    sendBatch(botName, slots);
                }));
        this.inventoryContent.child(row);
    }

    private void buildActionControls() {
        String botName = this.inventory.name();
        this.inventoryContent.child(sectionLabel("gui.bots.actions"));
        // Nine actions in three equal columns at every width (narrow
        // included): the column width follows the panel, labels truncate
        // with the full text on hover, so rows can never overflow.
        int buttonW = Math.max(30, Math.min(160, (availWidth() - 6) / 3));
        List<FlowLayout> buttons = new ArrayList<>();
        buttons.add(actionBtn("gui.bots.action.attack_once", buttonW,
                () -> sendBotCommand(botName, CMD_ATTACK_ONCE)));
        buttons.add(toggleBtn("gui.bots.action.attack_continuous", this.attackContinuous, buttonW, () -> {
            this.attackContinuous = !this.attackContinuous;
            sendBotCommand(botName, this.attackContinuous ? CMD_ATTACK_CONTINUOUS : CMD_ATTACK_STOP);
            rebuildInventory();
        }));
        buttons.add(actionBtn("gui.bots.action.use_once", buttonW,
                () -> sendBotCommand(botName, CMD_USE_ONCE)));
        buttons.add(toggleBtn("gui.bots.action.use_continuous", this.useContinuous, buttonW, () -> {
            this.useContinuous = !this.useContinuous;
            sendBotCommand(botName, this.useContinuous ? CMD_USE_CONTINUOUS : CMD_USE_STOP);
            rebuildInventory();
        }));
        buttons.add(toggleBtn("gui.bots.action.sneak", this.sneaking, buttonW, () -> {
            this.sneaking = !this.sneaking;
            sendBotCommand(botName, this.sneaking ? CMD_SNEAK : CMD_UNSNEAK);
            rebuildInventory();
        }));
        buttons.add(actionBtn("gui.bots.action.jump", buttonW,
                () -> sendBotCommand(botName, CMD_JUMP)));
        buttons.add(actionBtn("gui.bots.action.drop", buttonW,
                () -> sendBotCommand(botName, CMD_DROP)));
        buttons.add(actionBtn("gui.bots.action.swap_hands", buttonW,
                () -> sendBotCommand(botName, CMD_SWAP_HANDS)));
        buttons.add(fixedBtn(Component.translatable("gui.bots.action.stop_all"),
                buttonW, 15, UITheme.DANGER, () -> {
                    this.attackContinuous = false;
                    this.useContinuous = false;
                    this.sneaking = false;
                    sendBotCommand(botName, CMD_STOP_ALL);
                    rebuildInventory();
                }));
        for (int i = 0; i < buttons.size(); i += 3) {
            FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
            row.gap(3);
            for (int j = i; j < Math.min(i + 3, buttons.size()); j++) {
                row.child(buttons.get(j));
            }
            this.inventoryContent.child(row);
        }
    }

    private FlowLayout actionBtn(String key, int buttonW, Runnable action) {
        return fixedBtn(Component.translatable(key), buttonW, 15, UITheme.TEXT_PRIMARY, action);
    }

    private FlowLayout toggleBtn(String key, boolean on, int buttonW, Runnable action) {
        String base = Component.translatable(key).getString();
        String state = Component.translatable(
                on ? "gui.bots.action.on" : "gui.bots.action.off").getString();
        // Keep the on/off marker visible: only the base label truncates.
        int baseBudget = buttonW - 10 - Minecraft.getInstance().font.width(" " + state);
        String label = truncate(base, baseBudget) + " " + state;
        FlowLayout button = ScreenUtils.btn(
                colored(label, on ? UITheme.ACCENT : UITheme.TEXT_MUTED),
                Sizing.fixed(buttonW), Sizing.fixed(15), action);
        pillSurface(button, 15, on);
        if (!label.equals(base + " " + state)) {
            button.carpetGUI$tooltip(Component.literal(base + " " + state));
        }
        return button;
    }

    private void sendBotCommand(String botName, int code) {
        sendAction(botName, FakePlayerActionPayload.ACTION_BOT_COMMAND, code, false);
    }

    private LabelComponent sectionLabel(String key) {
        LabelComponent label = UIComponents.label(colored(
                truncate(Component.translatable(key).getString(), availWidth()),
                UITheme.TEXT_SECONDARY));
        label.carpetGUI$margins(Insets.top(6));
        return label;
    }

    private FlowLayout slotRow(int size) {
        FlowLayout row = UIContainers.horizontalFlow(Sizing.content(), Sizing.fixed(size));
        row.gap(slotGap());
        row.horizontalAlignment(HorizontalAlignment.LEFT);
        return row;
    }

    private FlowLayout gridRow(List<FakePlayerInventoryPayload.SlotInfo> slots,
                               int start, boolean botSide, int size) {
        FlowLayout row = slotRow(size);
        for (int i = 0; i < 9; i++) {
            row.child(slotComponent(slots, start + i, "", botSide, size));
        }
        return row;
    }

    private ItemSlotComponent slotComponent(List<FakePlayerInventoryPayload.SlotInfo> slots,
                                            int slot, String placeholder, boolean botSide, int size) {
        FakePlayerInventoryPayload.SlotInfo info = null;
        for (FakePlayerInventoryPayload.SlotInfo candidate : slots) {
            if (candidate.slot() == slot) {
                info = candidate;
                break;
            }
        }
        if (info == null) {
            info = new FakePlayerInventoryPayload.SlotInfo(slot, "", 0, "");
        }
        ItemSlotComponent component = new ItemSlotComponent(info, placeholder, size);
        final int encoded = botSide ? slot : PLAYER_SLOT_OFFSET + slot;
        final boolean nonempty = !info.isEmpty();
        // Capture the bot this inventory snapshot belongs to. selectedName
        // can already point at another bot (clicked in the list, sync not
        // back yet); operating against it would move items to/from the
        // wrong bot.
        final String botName = this.inventory.name();
        component.setDragHighlight(this.dragSlots.contains(encoded)
                && botName.equals(this.dragBotName));
        this.slotComponents.put(encoded, component);
        component.carpetGUI$mouseDown().subscribe((MouseDown) (event, doubled) -> {
            // Middle (and any other) button is explicitly ignored.
            if (event.button() != 0 && event.button() != 1) {
                return false;
            }
            boolean shift = ScreenUtils.isKeyDown(340) || ScreenUtils.isKeyDown(344);
            if (shift && event.button() == 0) {
                // Shift+hold sweep: every slot swept over quick-moves its
                // whole stack to the other inventory, each slot once.
                // While holding a cursor stack this is a vanilla no-op.
                if (cursorHeld()) {
                    return true;
                }
                startDrag(DRAG_SHIFT_SWEEP, 0, false, botName);
                collectDragSlot(encoded, nonempty);
                return true;
            }
            if (cursorHeld()) {
                // Press-drag with a held stack: collect slots until
                // release, then distribute (left) / place one each
                // (right). A press-release on one slot is a plain click.
                startDrag(DRAG_DISTRIBUTE, event.button(), event.button() == 1, botName);
                collectDragSlot(encoded, nonempty);
                return true;
            }
            // Plain click: pick up whole stack (left) or half (right).
            sendAction(botName, FakePlayerActionPayload.ACTION_CLICK_SLOT,
                    encoded, event.button() == 1);
            return true;
        });
        component.carpetGUI$mouseEnter().subscribe((MouseEnter) () -> {
            if (this.dragMode != DRAG_NONE && botName.equals(this.dragBotName)) {
                collectDragSlot(encoded, nonempty);
            }
        });
        return component;
    }

    // ------------------------------------------------------------------ drag

    private void startDrag(int mode, int button, boolean right, String botName) {
        cancelDrag();
        this.dragMode = mode;
        this.dragButton = button;
        this.dragRight = right;
        this.dragBotName = botName;
    }

    private void collectDragSlot(int encoded, boolean nonempty) {
        if (!this.dragSlots.add(encoded)) {
            return; // each slot triggers at most once per gesture
        }
        ItemSlotComponent component = this.slotComponents.get(encoded);
        if (component != null) {
            component.setDragHighlight(true);
        }
        if (this.dragMode == DRAG_SHIFT_SWEEP && nonempty) {
            // Sweep transfers immediately as slots are swept over; the
            // direction comes from which inventory the slot belongs to.
            sendBatch(this.dragBotName, List.of(encoded));
        }
    }

    private void onMouseReleased(int button) {
        if (this.dragMode == DRAG_NONE || button != this.dragButton) {
            return;
        }
        int mode = this.dragMode;
        boolean right = this.dragRight;
        String botName = this.dragBotName;
        List<Integer> slots = new ArrayList<>(this.dragSlots);
        cancelDrag();
        if (this.deferredInventory != null) {
            FakePlayerInventoryPayload deferred = this.deferredInventory;
            this.deferredInventory = null;
            onInventory(deferred);
        }
        boolean refreshed = false;
        if (mode == DRAG_DISTRIBUTE && botName != null && !slots.isEmpty()) {
            if (slots.size() == 1) {
                // Press-release without sweeping: plain place/merge/swap.
                // sendAction already schedules the sync burst.
                sendAction(botName, FakePlayerActionPayload.ACTION_CLICK_SLOT,
                        slots.get(0), right);
                refreshed = true;
            } else if (Minecraft.getInstance().getConnection() != null) {
                CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(
                        botName, FakePlayerActionPayload.ACTION_DRAG_DISTRIBUTE, 0, right, slots, ""));
            }
        }
        // Shift-sweep already transferred slot by slot while sweeping;
        // its mid-drag bursts only queued beats, so refresh now too.
        if (!refreshed) {
            scheduleRefresh();
        }
    }

    private void cancelDrag() {
        for (int encoded : this.dragSlots) {
            ItemSlotComponent component = this.slotComponents.get(encoded);
            if (component != null) {
                component.setDragHighlight(false);
            }
        }
        this.dragSlots.clear();
        this.dragMode = DRAG_NONE;
        this.dragButton = -1;
        this.dragBotName = null;
    }

    // ---------------------------------------------------------------- events

    public void onSync(FakePlayersSyncPayload payload) {
        List<FakePlayersSyncPayload.BotInfo> previous = this.bots;
        List<FakePlayersSyncPayload.GroupInfo> previousGroups = this.groups;
        this.bots = new ArrayList<>(payload.bots());
        this.groups = new ArrayList<>(payload.groups());
        // Confirm optimistic states against the authoritative list.
        boolean pendingChanged = false;
        for (FakePlayersSyncPayload.BotInfo bot : this.bots) {
            if (bot.online()) {
                pendingChanged |= this.pendingSpawn.remove(bot.name()) != null;
                pendingChanged |= this.optimisticBots.remove(bot.name()) != null;
            } else {
                pendingChanged |= this.pendingKill.remove(bot.name()) != null;
            }
        }
        showNotice(payload.noticeKey(), payload.noticeArg());
        // Polling re-sends the same list every second; only rebuild when
        // something actually changed so scroll/hover state is untouched.
        if (pendingChanged || !this.bots.equals(previous) || !this.groups.equals(previousGroups)) {
            rebuildList();
            // Known records changed under the open popup: refresh its
            // auto-name preview so it never promises a taken name.
            if (this.batchOverlay != null && this.batchOverlay.carpetGUI$parent() != null) {
                updateBatchPreview();
            }
        }
    }

    public void onInventory(FakePlayerInventoryPayload payload) {
        // A delayed re-sync for a bot the user has already switched away
        // from must not flip the page back. Legitimate responses always
        // match selectedName, which is set before the request is sent.
        if (this.selectedName != null && !payload.name().equals(this.selectedName)) {
            return;
        }
        // Server re-syncs now arrive within ticks of an action, possibly
        // mid-drag; rebuilding the slots then would break the gesture.
        // Keep the newest snapshot and apply it on release instead.
        if (this.dragMode != DRAG_NONE) {
            this.deferredInventory = payload;
            return;
        }
        showNotice(payload.noticeKey(), payload.name());
        this.selectedName = payload.name();
        if (this.inventory != null
                && this.inventory.name().equals(payload.name())
                && this.inventory.online() == payload.online()
                && this.inventory.botSlots().equals(payload.botSlots())
                && this.inventory.playerSlots().equals(payload.playerSlots())
                && this.inventory.cursor().equals(payload.cursor())
                && this.inventory.attackContinuous() == payload.attackContinuous()
                && this.inventory.useContinuous() == payload.useContinuous()
                && this.inventory.sneaking() == payload.sneaking()) {
            return; // unchanged poll response: keep the current widgets
        }
        this.inventory = payload;
        this.cursorReturnSent = false;
        // Calibrate toggle buttons against the server-reported state.
        this.attackContinuous = payload.attackContinuous();
        this.useContinuous = payload.useContinuous();
        this.sneaking = payload.sneaking();
        rebuildInventory();
        rebuildList();
    }

    private void showNotice(String noticeKey, String noticeArg) {
        if (this.noticeLabel == null || noticeKey == null || noticeKey.isEmpty()) {
            return;
        }
        Component notice = noticeArg == null || noticeArg.isEmpty()
                ? Component.translatable(noticeKey)
                : Component.translatable(noticeKey, noticeArg);
        this.noticeLabel.text(notice);
    }

    private void spawnFromInput() {
        String name = this.nameBox.getValue().trim();
        if (name.isEmpty()) {
            return;
        }
        // Batch spec (bot*5, bot1,bot2, bot1-5): the server parses and
        // validates every name. Mirror its expansion (capped like the
        // server) for optimistic pending rows; the sync burst confirms
        // or drops them.
        if (name.matches(".*[,;\\s*].*") || name.matches("[A-Za-z_][A-Za-z0-9_]*[0-9]+-[0-9]+")) {
            // Typed batch format stays as a hidden bonus; it creates a
            // new 小组 like the popup does.
            this.pendingGroup = new FakePlayersSyncPayload.GroupInfo("pending",
                    Component.translatable("gui.bots.group_new").getString(), "",
                    System.currentTimeMillis());
            for (String botName : expandBatchNames(name)) {
                this.pendingKill.remove(botName);
                this.pendingSpawn.put(botName, this.tickCounter + 160);
                if (this.bots.stream().noneMatch(bot -> bot.name().equals(botName))) {
                    this.optimisticBots.putIfAbsent(botName, new FakePlayersSyncPayload.BotInfo(
                            botName, false, 0, 0, 0, "", 0, 0, "", 0, 0, true, "pending", ""));
                }
            }
            
            rebuildList();
            sendAction(name, FakePlayerActionPayload.ACTION_BATCH_SPAWN, 0, false);
            return;
        }
        doSpawn(name);
    }

    /** All-online scoped to one group; the other group is untouched. */
    private void spawnAllGroup(String groupId) {
        for (FakePlayersSyncPayload.BotInfo bot : this.bots) {
            if (groupId.equals(bot.groupId()) && !bot.online()) {
                this.pendingKill.remove(bot.name());
                this.pendingSpawn.put(bot.name(), this.tickCounter + 160);
            }
        }
        rebuildList();
        sendTextAction(groupId, FakePlayerActionPayload.ACTION_SPAWN_ALL, "");
    }

    /** All-offline scoped to one group; the other group is untouched. */
    private void killAllGroup(String groupId) {
        for (FakePlayersSyncPayload.BotInfo bot : this.bots) {
            if (groupId.equals(bot.groupId()) && bot.online()) {
                this.pendingSpawn.remove(bot.name());
                this.pendingKill.put(bot.name(), this.tickCounter + 160);
            }
        }
        rebuildList();
        sendTextAction(groupId, FakePlayerActionPayload.ACTION_KILL_ALL, "");
    }

    // ------------------------------------------------------- batch popup

    /**
     * Batch-summon popup: asks only how many. Names are fully automatic
     * (bot + next free numbers) with a live preview; confirm sends just
     * the count and the server generates the final names, avoiding
     * existing records and online real players. Acrylic dialog + pill
     * buttons in the neutral gray theme; width follows the window so
     * narrow mode never overflows.
     */
    private void openBatchPopup(String initialCount) {
        hideBatchPopup();
        int dialogW = Math.max(140, Math.min(280, windowWidth() - 16));
        int inner = dialogW - 16;
        FlowLayout dialog = UIContainers.verticalFlow(Sizing.fixed(dialogW), Sizing.content());
        dialog.surface(UITheme.dialog())
                .alignment(HorizontalAlignment.CENTER, VerticalAlignment.CENTER);
        dialog.padding(Insets.of(8));
        dialog.gap(6);
        dialog.child(truncatedLabel(
                Component.translatable("gui.bots.batch_summon").getString(),
                inner, UITheme.TEXT_PRIMARY));
        dialog.child(wrappingLabel(
                Component.translatable("gui.bots.batch_hint"), UITheme.TEXT_SECONDARY));

        FlowLayout countRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        countRow.gap(6);
        countRow.verticalAlignment(VerticalAlignment.CENTER);
        countRow.horizontalAlignment(HorizontalAlignment.CENTER);
        countRow.child(UIComponents.label(colored(
                Component.translatable("gui.bots.batch_count").getString(),
                UITheme.TEXT_PRIMARY)));
        this.batchCountBox = UIComponents.textBox(Sizing.fixed(52));
        this.batchCountBox.setMaxLength(2);
        this.batchCountBox.setFilter(value -> value.matches("[0-9]{0,2}"));
        this.batchCountBox.setValue(initialCount == null ? "" : initialCount);
        this.batchCountBox.onChanged().subscribe(
                (TextBoxComponent.OnChanged) value -> updateBatchPreview());
        countRow.child(this.batchCountBox);
        countRow.child(UIComponents.label(colored("(1-20)", UITheme.TEXT_MUTED)));
        dialog.child(countRow);

        this.batchPreviewLabel = wrappingLabel(Component.empty(), UITheme.TEXT_SECONDARY);
        dialog.child(this.batchPreviewLabel);

        FlowLayout buttons = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(18));
        buttons.gap(6);
        int buttonW = Math.max(40, (inner - 6) / 2);
        buttons.child(fixedBtn(Component.translatable("gui.bots.cancel"),
                buttonW, 18, UITheme.TEXT_PRIMARY, this::hideBatchPopup));
        buttons.child(fixedBtn(Component.translatable("gui.bots.batch_confirm"),
                buttonW, 18, UITheme.TEXT_PRIMARY, this::confirmBatchSummon));
        dialog.child(buttons);

        this.batchOverlay = UIContainers.<FlowLayout>overlay(dialog);
        this.batchOverlay.surface(Surface.flat(UITheme.BG_SCRIM));
        this.batchOverlay.closeOnClick(true);
        FlowLayout root = (FlowLayout) this.uiAdapter.rootComponent;
        root.child(root.children().size(), this.batchOverlay);
        updateBatchPreview();
        if (this.uiAdapter != null) {
            FocusHandler focusHandler = this.uiAdapter.rootComponent.carpetGUI$focusHandler();
            if (focusHandler != null) {
                focusHandler.focus(this.batchCountBox, UIComponent.FocusSource.MOUSE_CLICK);
            }
        }
    }

    private void hideBatchPopup() {
        if (this.batchOverlay != null && this.batchOverlay.carpetGUI$parent() != null) {
            this.batchOverlay.carpetGUI$parent().removeChild(this.batchOverlay);
        }
        this.batchOverlay = null;
        this.batchCountBox = null;
        this.batchPreviewLabel = null;
    }

    /** Parsed popup count, or -1 when empty / outside 1-20. */
    private int batchCount() {
        if (this.batchCountBox == null) {
            return -1;
        }
        try {
            int count = Integer.parseInt(this.batchCountBox.getValue().trim());
            return count >= 1 && count <= 20 ? count : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Client preview of the auto names: bot + next numbers avoiding every
     * known record (both groups). The server repeats this authoritatively
     * and also avoids online real players, so a name taken by a real
     * player shifts the actual names by one number.
     */
    private List<String> previewBatchNames(int count) {
        Set<String> taken = new LinkedHashSet<>();
        for (FakePlayersSyncPayload.BotInfo bot : shownBots()) {
            taken.add(bot.name().toLowerCase(java.util.Locale.ROOT));
        }
        List<String> names = new ArrayList<>(count);
        for (int n = 1; names.size() < count; n++) {
            String candidate = "bot" + n;
            if (taken.add(candidate)) {
                names.add(candidate);
            }
        }
        return names;
    }

    private void updateBatchPreview() {
        if (this.batchPreviewLabel == null) {
            return;
        }
        int count = batchCount();
        if (count < 0) {
            this.batchPreviewLabel.color(Color.ofArgb(UITheme.WARN_AMBER));
            this.batchPreviewLabel.text(Component.translatable("gui.bots.batch_count_invalid"));
            return;
        }
        this.batchPreviewLabel.color(Color.ofArgb(UITheme.TEXT_SECONDARY));
        List<String> names = previewBatchNames(count);
        // Cap the displayed list so a 20-bot preview cannot push the
        // dialog off a short/narrow window; first names + last still
        // show the numbering the server will use.
        String shown = names.size() <= 10
                ? String.join(", ", names)
                : String.join(", ", names.subList(0, 8)) + ", …, " + names.get(names.size() - 1);
        this.batchPreviewLabel.text(Component.translatable("gui.bots.batch_preview", shown));
    }

    private void confirmBatchSummon() {
        int count = batchCount();
        if (count < 0) {
            updateBatchPreview();
            return;
        }
        this.lastBatchCount = count;
        this.pendingGroup = new FakePlayersSyncPayload.GroupInfo("pending",
                Component.translatable("gui.bots.group_new").getString(), "",
                System.currentTimeMillis());
        // Optimistic batch-group rows for the previewed names; the sync
        // burst confirms them (or the server's shifted names replace
        // them and these expire).
        for (String botName : previewBatchNames(count)) {
            this.pendingKill.remove(botName);
            this.pendingSpawn.put(botName, this.tickCounter + 160);
            if (this.bots.stream().noneMatch(bot -> bot.name().equals(botName))) {
                this.optimisticBots.putIfAbsent(botName, new FakePlayersSyncPayload.BotInfo(
                        botName, false, 0, 0, 0, "", 0, 0, "", 0, 0, true, "pending", ""));
            }
        }
        
        hideBatchPopup();
        rebuildList();
        sendGlobalAction(FakePlayerActionPayload.ACTION_BATCH_SPAWN_AUTO, count);
    }

    /**
     * Best-effort client mirror of the server's batch expansion
     * (comma/space names, bot*5, bot1-5), capped at the server's batch
     * limit of 20. Only used for optimistic rows — the server re-parses
     * and validates authoritatively.
     */
    private static List<String> expandBatchNames(String spec) {
        List<String> names = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String token : spec.trim().split("[,;\\s]+")) {
            if (token.isEmpty()) {
                continue;
            }
            List<String> expanded = new ArrayList<>();
            java.util.regex.Matcher count = java.util.regex.Pattern
                    .compile("^([A-Za-z0-9_]{1,14})[*xX]([0-9]{1,3})$").matcher(token);
            java.util.regex.Matcher range = java.util.regex.Pattern
                    .compile("^([A-Za-z_][A-Za-z0-9_]*?)([0-9]{1,3})-([0-9]{1,3})$").matcher(token);
            if (count.matches()) {
                int total = Math.min(20, Integer.parseInt(count.group(2)));
                for (int i = 1; i <= total; i++) {
                    expanded.add(count.group(1) + i);
                }
            } else if (range.matches()) {
                int from = Integer.parseInt(range.group(2));
                int to = Math.min(Integer.parseInt(range.group(3)), from + 19);
                for (int i = from; i <= to; i++) {
                    expanded.add(range.group(1) + i);
                }
            } else {
                expanded.add(token);
            }
            for (String name : expanded) {
                if (name.matches("[A-Za-z0-9_]{1,16}")
                        && seen.add(name.toLowerCase(java.util.Locale.ROOT))
                        && names.size() < 20) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    /**
     * Sync burst after any action: one request right now plus beats at
     * ~100/300/700ms (2/6/14 ticks), so join/leave/state changes land as
     * soon as the server can see them instead of on the next poll. Beats
     * deduplicate in the set, so overlapping actions don't multiply
     * traffic. Mid-drag only the beats are queued (no immediate request
     * per swept slot); the release schedules its own burst.
     */
    private void scheduleRefresh() {
        if (this.dragMode == DRAG_NONE) {
            requestSync(true);
            requestInventorySync();
        }
        this.pendingRefreshDue.add(this.tickCounter + 2);
        this.pendingRefreshDue.add(this.tickCounter + 6);
        this.pendingRefreshDue.add(this.tickCounter + 14);
    }

    private void requestSync() {
        requestSync(false);
    }

    private void requestSync(boolean force) {
        // Poll/manual requests throttle to one per 4 ticks (the 250ms
        // poll is 5); forced post-action beats bypass that but never
        // send twice in the same tick.
        int sinceLast = this.tickCounter - this.lastSyncRequestTick;
        if (sinceLast <= 0 || (!force && sinceLast < 4)) {
            return;
        }
        if (Minecraft.getInstance().getConnection() != null) {
            this.lastSyncRequestTick = this.tickCounter;
            CarpetGUIClientPacketHandler.send(new RequestFakePlayersPayload());
        }
    }

    /** Re-request the open bot's inventory, unless a drag is in flight. */
    private void requestInventorySync() {
        if (this.selectedName != null && this.dragMode == DRAG_NONE
                && this.tickCounter != this.lastInventoryRequestTick) {
            this.lastInventoryRequestTick = this.tickCounter;
            sendAction(this.selectedName, FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
        }
    }

    private void sendBatch(String botName, List<Integer> slots) {
        if (botName == null || slots.isEmpty()
                || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(
                botName, FakePlayerActionPayload.ACTION_TRANSFER_BATCH, 0, false, slots, ""));
        scheduleRefresh();
    }

    private void sendAction(String name, int action, int slot, boolean half) {
        if (name == null || name.isEmpty() || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(name, action, slot, half));
        // Every mutating action (spawn/kill/delete/batch/bot command/
        // slot click) refreshes immediately; pure reads (inventory poll,
        // cursor return on close) must not, or refresh would loop.
        if (action != FakePlayerActionPayload.ACTION_INVENTORY
                && action != FakePlayerActionPayload.ACTION_RETURN_CURSOR) {
            scheduleRefresh();
        }
    }

    /**
     * Whole-group actions carry no bot name; slot scopes them (spawn/kill
     * all: 0 = single group, 1 = batch group; auto batch summon: count).
     */
    private void sendGlobalAction(int action, int slot) {
        if (Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload("", action, slot, false));
        scheduleRefresh();
    }
}
