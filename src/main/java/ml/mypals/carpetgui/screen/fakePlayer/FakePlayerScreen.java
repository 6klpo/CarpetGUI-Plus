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
import ml.mypals.carpetgui.ui.container.ScrollContainer;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIAdapter;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.event.UIEvents.*;
import ml.mypals.carpetgui.ui.theme.UITheme;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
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
 * The page polls the server once a second while open (and the server
 * re-syncs a few ticks after spawn/kill), so bots appearing or leaving
 * show up without a manual refresh; spawn/kill also render optimistically
 * in a "pending" state until the next sync confirms them.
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
    private FakePlayerInventoryPayload inventory = null;
    private String selectedName = null;
    private FlowLayout listContent;
    private FlowLayout inventoryContent;
    private LabelComponent noticeLabel;
    private TextBoxComponent nameBox;
    private int pendingRefreshTicks = 0;
    private int tickCounter = 0;
    private int lastSyncRequestTick = -100;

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

    @Override
    protected @NotNull OwoUIAdapter<FlowLayout> createAdapter() {
        return OwoUIAdapter.<FlowLayout>create(this, UIContainers::verticalFlow);
    }

    @Override
    protected void build(FlowLayout root) {
        ScreenTabBar.build(this.buildMain(root), ScreenTabBar.Tab.BOTS);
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
        this.tickCounter++;
        if (this.pendingRefreshTicks > 0 && --this.pendingRefreshTicks == 0) {
            requestSync();
            if (this.selectedName != null && this.dragMode == DRAG_NONE) {
                sendAction(this.selectedName, FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
            }
        }
        // Once-a-second poll while the page is open: bots spawned/killed
        // elsewhere (chat commands, other players) appear on their own.
        // The inventory half is skipped mid-drag so a rebuild cannot
        // interrupt a sweep/distribute gesture.
        if (this.tickCounter % 20 == 0) {
            requestSync();
            if (this.selectedName != null && this.dragMode == DRAG_NONE) {
                sendAction(this.selectedName, FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
            }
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
        ((FlowLayout) master.getValue()).child(buildLeftPanel());
        ((FlowLayout) master.getValue()).child(buildRightPanel());
        root.child((UIComponent) master.getKey());
        // Draw the server-held cursor stack following the mouse, above the
        // panels. Registered once per screen instance (build runs once;
        // resize only re-layouts), bound to this screen by Fabric.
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
        requestSync();
        return (FlowLayout) master.getKey();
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
     *///?} else {
    /*@Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        onMouseReleased(button);
        return super.mouseReleased(mouseX, mouseY, button);
    }
   //?}

    // ------------------------------------------------------------------ left

    private FlowLayout buildLeftPanel() {
        FlowLayout panel = UIContainers.verticalFlow(Sizing.fill(44), Sizing.fill(99));
        panel.padding(Insets.of(2));
        panel.gap(2);

        FlowLayout addRow = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(16));
        addRow.gap(3);
        addRow.verticalAlignment(VerticalAlignment.CENTER);
        this.nameBox = UIComponents.textBox(Sizing.fill(55));
        this.nameBox.setMaxLength(16);
        this.nameBox.setSuggestion(Component.translatable("gui.bots.name_hint").getString());
        this.nameBox.carpetGUI$focusGained().subscribe((FocusGained) (s) -> this.nameBox.setSuggestion(""));
        addRow.child(this.nameBox);
        addRow.child(ScreenUtils.btn(Component.translatable("gui.bots.spawn_new"),
                Sizing.content(), Sizing.fixed(14), this::spawnFromInput));
        addRow.child(ScreenUtils.btn(Component.translatable("gui.bots.refresh"),
                Sizing.content(), Sizing.fixed(14), this::requestSync));
        panel.child(addRow);

        this.noticeLabel = UIComponents.label(Component.empty());
        this.noticeLabel.color(Color.ofArgb(UITheme.WARN_AMBER));
        panel.child(this.noticeLabel);

        this.listContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.listContent.gap(2);
        this.listContent.padding(Insets.of(2));
        ScrollContainer<FlowLayout> scroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fill(88), this.listContent);
        scroll.surface(Surface.flat(UITheme.BG_INSET));
        scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(scroll);
        rebuildList();
        return panel;
    }

    private void rebuildList() {
        if (this.listContent == null) {
            return;
        }
        this.listContent.clearChildren();
        List<FakePlayersSyncPayload.BotInfo> shown = new ArrayList<>();
        for (FakePlayersSyncPayload.BotInfo bot : this.optimisticBots.values()) {
            if (this.bots.stream().noneMatch(b -> b.name().equals(bot.name()))) {
                shown.add(bot);
            }
        }
        shown.addAll(this.bots);
        if (shown.isEmpty()) {
            this.listContent.child(UIComponents.label(
                    Component.translatable("gui.bots.empty").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)))));
            return;
        }
        for (FakePlayersSyncPayload.BotInfo bot : shown) {
            this.listContent.child(buildBotRow(bot));
        }
    }

    private FlowLayout buildBotRow(FakePlayersSyncPayload.BotInfo bot) {
        boolean selected = bot.name().equals(this.selectedName);
        boolean spawning = this.pendingSpawn.containsKey(bot.name()) && !bot.online();
        boolean killing = this.pendingKill.containsKey(bot.name()) && bot.online();
        FlowLayout row = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
        row.surface(selected ? UITheme.selected() : UITheme.row());
        row.padding(Insets.of(3));
        row.gap(2);

        FlowLayout top = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
        top.gap(3);
        top.verticalAlignment(VerticalAlignment.CENTER);
        String stateKey = spawning ? "gui.bots.pending_spawn"
                : killing ? "gui.bots.pending_kill"
                : bot.online() ? "gui.bots.online" : "gui.bots.offline";
        int dotColor = spawning || killing ? UITheme.WARN_AMBER
                : bot.online() ? UITheme.SUCCESS : UITheme.TEXT_MUTED;
        MutableComponent nameText = Component.literal("● ")
                .withStyle(style -> style.withColor(TextColor.fromRgb(dotColor & 0xFFFFFF)));
        nameText.append(Component.literal(bot.name())
                .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_PRIMARY & 0xFFFFFF))));
        nameText.append(Component.literal(" " + Component.translatable(stateKey).getString())
                .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
        LabelComponent name = UIComponents.label(nameText);
        name.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
        name.carpetGUI$horizontalSizing(Sizing.fill(38));
        top.child(name);
        if (!spawning && !killing) {
            if (bot.online()) {
                top.child(ScreenUtils.btn(Component.translatable("gui.bots.kill").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))),
                        Sizing.content(), Sizing.fixed(13), () -> doKill(bot.name())));
            } else {
                top.child(ScreenUtils.btn(Component.translatable("gui.bots.spawn"),
                        Sizing.content(), Sizing.fixed(13), () -> doSpawn(bot.name())));
            }
        }
        top.child(ScreenUtils.btn(Component.translatable("gui.bots.inventory"),
                Sizing.content(), Sizing.fixed(13), () -> {
                    this.selectedName = bot.name();
                    sendAction(bot.name(), FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
                    rebuildList();
                }));
        if (!bot.online() && !spawning) {
            top.child(ScreenUtils.btn(Component.translatable("gui.bots.delete").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))),
                    Sizing.content(), Sizing.fixed(13), () -> {
                        this.optimisticBots.remove(bot.name());
                        sendAction(bot.name(), FakePlayerActionPayload.ACTION_DELETE_RECORD, 0, false);
                        scheduleRefresh();
                    }));
        }
        row.child(top);

        if (bot.dimension() == null || bot.dimension().isEmpty()) {
            // Optimistic row for a brand-new name: no position known yet.
            row.child(UIComponents.label(Component.translatable("gui.bots.pending_spawn")
                    .withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)))));
            return row;
        }
        String dimension = bot.dimension().replace("minecraft:", "");
        String info = String.format("%s  %d, %d, %d  %s", dimension,
                (int) Math.floor(bot.x()), (int) Math.floor(bot.y()), (int) Math.floor(bot.z()),
                bot.gameMode());
        LabelComponent infoLabel = UIComponents.label(Component.literal(info).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
        row.child(infoLabel);

        String times = Component.translatable("gui.bots.last_join", formatTime(bot.lastJoin())).getString()
                + "  " + Component.translatable("gui.bots.last_leave", formatTime(bot.lastLeave())).getString();
        row.child(UIComponents.label(Component.literal(times).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_MUTED & 0xFFFFFF)))));
        return row;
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
        // sync (delayed server re-sync or the 1s poll) confirms it; the
        // pending state expires after ~5s if the spawn truly failed.
        this.pendingSpawn.put(name, this.tickCounter + 100);
        if (this.bots.stream().noneMatch(bot -> bot.name().equals(name))) {
            this.optimisticBots.put(name, new FakePlayersSyncPayload.BotInfo(
                    name, false, 0, 0, 0, "", 0, 0, "", 0, 0));
        }
        rebuildList();
        sendAction(name, FakePlayerActionPayload.ACTION_SPAWN, 0, false);
        scheduleRefresh();
    }

    private void doKill(String name) {
        this.pendingSpawn.remove(name);
        this.pendingKill.put(name, this.tickCounter + 100);
        rebuildList();
        sendAction(name, FakePlayerActionPayload.ACTION_KILL, 0, false);
        scheduleRefresh();
    }

    // ----------------------------------------------------------------- right

    private FlowLayout buildRightPanel() {
        FlowLayout panel = UIContainers.verticalFlow(Sizing.fill(56), Sizing.fill(99));
        panel.surface(Surface.flat(UITheme.BG_INSET));
        panel.padding(Insets.of(4));
        this.inventoryContent = UIContainers.verticalFlow(Sizing.fill(100), Sizing.content());
        this.inventoryContent.gap(2);
        ScrollContainer<FlowLayout> scroll = UIContainers.<FlowLayout>verticalScroll(
                Sizing.fill(100), Sizing.fill(100), this.inventoryContent);
        scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.ofArgb(UITheme.ACCENT_DIM)));
        panel.child(scroll);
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
            this.inventoryContent.child(UIComponents.label(
                    Component.translatable("gui.bots.inventory_hint").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)))));
            return;
        }
        String title = Component.translatable("gui.bots.inventory_title", this.inventory.name()).getString();
        LabelComponent titleLabel = UIComponents.label(Component.literal(title).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.ACCENT & 0xFFFFFF))));
        titleLabel.color(Color.ofArgb(UITheme.TEXT_PRIMARY));
        this.inventoryContent.child(titleLabel);
        this.inventoryContent.child(UIComponents.label(
                Component.translatable("gui.bots.transfer_hint").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF)))));

        if (!this.inventory.online()) {
            this.inventoryContent.child(UIComponents.label(
                    Component.translatable("gui.bots.inventory_offline").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.WARN_AMBER & 0xFFFFFF)))));
            return;
        }

        buildActionControls();
        buildBatchButtons();

        // Equipment row: head, chest, legs, feet, offhand.
        this.inventoryContent.child(sectionLabel("gui.bots.equipment"));
        FlowLayout equipment = slotRow();
        equipment.child(slotComponent(this.inventory.botSlots(), 39, "gui.bots.slot.head", true));
        equipment.child(slotComponent(this.inventory.botSlots(), 38, "gui.bots.slot.chest", true));
        equipment.child(slotComponent(this.inventory.botSlots(), 37, "gui.bots.slot.legs", true));
        equipment.child(slotComponent(this.inventory.botSlots(), 36, "gui.bots.slot.feet", true));
        equipment.child(slotComponent(this.inventory.botSlots(), 40, "gui.bots.slot.offhand", true));
        this.inventoryContent.child(equipment);

        this.inventoryContent.child(sectionLabel("gui.bots.bot_inventory"));
        for (int row = 0; row < 3; row++) {
            this.inventoryContent.child(gridRow(this.inventory.botSlots(), 9 + row * 9, true));
        }
        this.inventoryContent.child(gridRow(this.inventory.botSlots(), 0, true));

        this.inventoryContent.child(sectionLabel("gui.bots.your_inventory"));
        for (int row = 0; row < 3; row++) {
            this.inventoryContent.child(gridRow(this.inventory.playerSlots(), 9 + row * 9, false));
        }
        this.inventoryContent.child(gridRow(this.inventory.playerSlots(), 0, false));
    }

    private void buildBatchButtons() {
        String botName = this.inventory.name();
        // Capture this snapshot: by click time the page may show another
        // bot, and the slot list must belong to the captured botName.
        FakePlayerInventoryPayload snapshot = this.inventory;
        FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
        row.gap(3);
        row.child(ScreenUtils.btn(Component.translatable("gui.bots.take_all"),
                Sizing.content(), Sizing.fixed(13), () -> {
                    List<Integer> slots = new ArrayList<>();
                    for (FakePlayerInventoryPayload.SlotInfo info : snapshot.botSlots()) {
                        if (!info.isEmpty()) {
                            slots.add(info.slot());
                        }
                    }
                    sendBatch(botName, slots);
                }));
        row.child(ScreenUtils.btn(Component.translatable("gui.bots.give_all"),
                Sizing.content(), Sizing.fixed(13), () -> {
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
        FlowLayout row1 = actionRow();
        row1.child(actionBtn("gui.bots.action.attack_once", () -> sendBotCommand(botName, CMD_ATTACK_ONCE)));
        row1.child(toggleBtn("gui.bots.action.attack_continuous", this.attackContinuous, () -> {
            this.attackContinuous = !this.attackContinuous;
            sendBotCommand(botName, this.attackContinuous ? CMD_ATTACK_CONTINUOUS : CMD_ATTACK_STOP);
            rebuildInventory();
        }));
        row1.child(actionBtn("gui.bots.action.use_once", () -> sendBotCommand(botName, CMD_USE_ONCE)));
        this.inventoryContent.child(row1);

        FlowLayout row2 = actionRow();
        row2.child(toggleBtn("gui.bots.action.use_continuous", this.useContinuous, () -> {
            this.useContinuous = !this.useContinuous;
            sendBotCommand(botName, this.useContinuous ? CMD_USE_CONTINUOUS : CMD_USE_STOP);
            rebuildInventory();
        }));
        row2.child(toggleBtn("gui.bots.action.sneak", this.sneaking, () -> {
            this.sneaking = !this.sneaking;
            sendBotCommand(botName, this.sneaking ? CMD_SNEAK : CMD_UNSNEAK);
            rebuildInventory();
        }));
        row2.child(actionBtn("gui.bots.action.jump", () -> sendBotCommand(botName, CMD_JUMP)));
        this.inventoryContent.child(row2);

        FlowLayout row3 = actionRow();
        row3.child(actionBtn("gui.bots.action.drop", () -> sendBotCommand(botName, CMD_DROP)));
        row3.child(actionBtn("gui.bots.action.swap_hands", () -> sendBotCommand(botName, CMD_SWAP_HANDS)));
        row3.child(ScreenUtils.btn(Component.translatable("gui.bots.action.stop_all").withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.DANGER & 0xFFFFFF))), Sizing.content(), Sizing.fixed(13), () -> {
            this.attackContinuous = false;
            this.useContinuous = false;
            this.sneaking = false;
            sendBotCommand(botName, CMD_STOP_ALL);
            rebuildInventory();
        }));
        this.inventoryContent.child(row3);
    }

    private FlowLayout actionRow() {
        FlowLayout row = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
        row.gap(3);
        return row;
    }

    private FlowLayout actionBtn(String key, Runnable action) {
        return ScreenUtils.btn(Component.translatable(key),
                Sizing.content(), Sizing.fixed(13), action);
    }

    private FlowLayout toggleBtn(String key, boolean on, Runnable action) {
        String label = Component.translatable(key).getString() + " "
                + Component.translatable(on ? "gui.bots.action.on" : "gui.bots.action.off").getString();
        return ScreenUtils.btn(Component.literal(label)
                .withStyle(style -> style.withColor(TextColor.fromRgb((on ? UITheme.ACCENT : UITheme.TEXT_MUTED) & 0xFFFFFF))),
                Sizing.content(), Sizing.fixed(13), action);
    }

    private void sendBotCommand(String botName, int code) {
        sendAction(botName, FakePlayerActionPayload.ACTION_BOT_COMMAND, code, false);
    }

    private LabelComponent sectionLabel(String key) {
        LabelComponent label = UIComponents.label(Component.translatable(key).withStyle(style -> style.withColor(TextColor.fromRgb(UITheme.TEXT_SECONDARY & 0xFFFFFF))));
        label.carpetGUI$margins(Insets.top(4));
        return label;
    }

    private FlowLayout slotRow() {
        FlowLayout row = UIContainers.horizontalFlow(Sizing.content(), Sizing.fixed(18));
        row.gap(1);
        row.horizontalAlignment(HorizontalAlignment.LEFT);
        return row;
    }

    private FlowLayout gridRow(List<FakePlayerInventoryPayload.SlotInfo> slots, int start, boolean botSide) {
        FlowLayout row = slotRow();
        for (int i = 0; i < 9; i++) {
            row.child(slotComponent(slots, start + i, "", botSide));
        }
        return row;
    }

    private ItemSlotComponent slotComponent(List<FakePlayerInventoryPayload.SlotInfo> slots,
                                            int slot, String placeholder, boolean botSide) {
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
        ItemSlotComponent component = new ItemSlotComponent(info, placeholder);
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
        if (mode == DRAG_DISTRIBUTE && botName != null && !slots.isEmpty()) {
            if (slots.size() == 1) {
                // Press-release without sweeping: plain place/merge/swap.
                sendAction(botName, FakePlayerActionPayload.ACTION_CLICK_SLOT,
                        slots.get(0), right);
            } else if (Minecraft.getInstance().getConnection() != null) {
                CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(
                        botName, FakePlayerActionPayload.ACTION_DRAG_DISTRIBUTE, 0, right, slots));
            }
        }
        // Shift-sweep already transferred slot by slot while sweeping.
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
        this.bots = new ArrayList<>(payload.bots());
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
        if (pendingChanged || !this.bots.equals(previous)) {
            rebuildList();
        }
    }

    public void onInventory(FakePlayerInventoryPayload payload) {
        // A delayed re-sync for a bot the user has already switched away
        // from must not flip the page back. Legitimate responses always
        // match selectedName, which is set before the request is sent.
        if (this.selectedName != null && !payload.name().equals(this.selectedName)) {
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
        doSpawn(name);
    }

    private void scheduleRefresh() {
        this.pendingRefreshTicks = 10;
    }

    private void requestSync() {
        // Throttle: poll + manual refresh + post-action refresh can land
        // in the same tick; one list request per half second is plenty.
        if (this.tickCounter - this.lastSyncRequestTick < 10) {
            return;
        }
        if (Minecraft.getInstance().getConnection() != null) {
            this.lastSyncRequestTick = this.tickCounter;
            CarpetGUIClientPacketHandler.send(new RequestFakePlayersPayload());
        }
    }

    private void sendBatch(String botName, List<Integer> slots) {
        if (botName == null || slots.isEmpty()
                || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(
                botName, FakePlayerActionPayload.ACTION_TRANSFER_BATCH, 0, false, slots));
    }

    private void sendAction(String name, int action, int slot, boolean half) {
        if (name == null || name.isEmpty() || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(name, action, slot, half));
    }
}
