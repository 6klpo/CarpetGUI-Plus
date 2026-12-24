package ml.mypals.carpetgui.screen.fakePlayer;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

/**
 * Fake-player (Carpet bot) management page: recorded bots for this world on
 * the left, the selected bot's inventory plus your own on the right.
 * Clicking a slot asks the server to move the stack to the other inventory
 * (left click = whole stack, right click = half).
 */
@Environment(EnvType.CLIENT)
public class FakePlayerScreen extends BaseOwoScreen<FlowLayout> {
    public static FakePlayerScreen INSTANCE = null;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private List<FakePlayersSyncPayload.BotInfo> bots = new ArrayList<>();
    private FakePlayerInventoryPayload inventory = null;
    private String selectedName = null;
    private FlowLayout listContent;
    private FlowLayout inventoryContent;
    private LabelComponent noticeLabel;
    private TextBoxComponent nameBox;
    private int pendingRefreshTicks = 0;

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
        clearInstance();
        super.onClose();
    }

    @Override
    public void removed() {
        // Tab switches replace the screen without going through onClose;
        // without this, INSTANCE would keep pointing at a dead screen and
        // sync packets would update it instead of the visible one.
        clearInstance();
        super.removed();
    }

    private void clearInstance() {
        if (INSTANCE == this) {
            INSTANCE = null;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (this.pendingRefreshTicks > 0 && --this.pendingRefreshTicks == 0) {
            requestSync();
            if (this.selectedName != null) {
                sendAction(this.selectedName, FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
            }
        }
    }

    protected FlowLayout buildMain(FlowLayout root) {
        INSTANCE = this;
        Map.Entry<FlowLayout, FlowLayout> master = ScreenUtils.makeMasterContainer(this.width, this.height, root);
        ((FlowLayout) master.getValue()).child(buildLeftPanel());
        ((FlowLayout) master.getValue()).child(buildRightPanel());
        root.child((UIComponent) master.getKey());
        requestSync();
        return (FlowLayout) master.getKey();
    }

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
        scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.WHITE));
        panel.child(scroll);
        rebuildList();
        return panel;
    }

    private void rebuildList() {
        if (this.listContent == null) {
            return;
        }
        this.listContent.clearChildren();
        if (this.bots.isEmpty()) {
            this.listContent.child(UIComponents.label(
                    Component.translatable("gui.bots.empty").withStyle(ChatFormatting.GRAY)));
            return;
        }
        for (FakePlayersSyncPayload.BotInfo bot : this.bots) {
            this.listContent.child(buildBotRow(bot));
        }
    }

    private FlowLayout buildBotRow(FakePlayersSyncPayload.BotInfo bot) {
        boolean selected = bot.name().equals(this.selectedName);
        FlowLayout row = UIContainers.verticalFlow(Sizing.fill(99), Sizing.content());
        row.surface(selected ? UITheme.selected() : UITheme.row());
        row.padding(Insets.of(3));
        row.gap(2);

        FlowLayout top = UIContainers.horizontalFlow(Sizing.fill(100), Sizing.fixed(14));
        top.gap(3);
        top.verticalAlignment(VerticalAlignment.CENTER);
        String state = Component.translatable(bot.online() ? "gui.bots.online" : "gui.bots.offline").getString();
        LabelComponent name = UIComponents.label(Component.literal(
                (bot.online() ? "§a● " : "§8● ") + bot.name() + " §7" + state));
        name.color(Color.WHITE);
        name.carpetGUI$horizontalSizing(Sizing.fill(38));
        top.child(name);
        if (bot.online()) {
            top.child(ScreenUtils.btn(Component.translatable("gui.bots.kill"),
                    Sizing.content(), Sizing.fixed(13), () -> {
                        sendAction(bot.name(), FakePlayerActionPayload.ACTION_KILL, 0, false);
                        scheduleRefresh();
                    }));
        } else {
            top.child(ScreenUtils.btn(Component.translatable("gui.bots.spawn"),
                    Sizing.content(), Sizing.fixed(13), () -> {
                        this.selectedName = bot.name();
                        sendAction(bot.name(), FakePlayerActionPayload.ACTION_SPAWN, 0, false);
                        scheduleRefresh();
                    }));
        }
        top.child(ScreenUtils.btn(Component.translatable("gui.bots.inventory"),
                Sizing.content(), Sizing.fixed(13), () -> {
                    this.selectedName = bot.name();
                    sendAction(bot.name(), FakePlayerActionPayload.ACTION_INVENTORY, 0, false);
                    rebuildList();
                }));
        if (!bot.online()) {
            top.child(ScreenUtils.btn(Component.translatable("gui.bots.delete"),
                    Sizing.content(), Sizing.fixed(13), () -> {
                        sendAction(bot.name(), FakePlayerActionPayload.ACTION_DELETE_RECORD, 0, false);
                        scheduleRefresh();
                    }));
        }
        row.child(top);

        String dimension = bot.dimension().replace("minecraft:", "");
        String info = String.format("%s  %d, %d, %d  %s", dimension,
                (int) Math.floor(bot.x()), (int) Math.floor(bot.y()), (int) Math.floor(bot.z()),
                bot.gameMode());
        LabelComponent infoLabel = UIComponents.label(Component.literal(info).withStyle(ChatFormatting.GRAY));
        row.child(infoLabel);

        String times = Component.translatable("gui.bots.last_join", formatTime(bot.lastJoin())).getString()
                + "  " + Component.translatable("gui.bots.last_leave", formatTime(bot.lastLeave())).getString();
        row.child(UIComponents.label(Component.literal(times).withStyle(ChatFormatting.DARK_GRAY)));
        return row;
    }

    private static String formatTime(long millis) {
        if (millis <= 0) {
            return "-";
        }
        return FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()));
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
        scroll.scrollbar(ScrollContainer.Scrollbar.flat(Color.WHITE));
        panel.child(scroll);
        rebuildInventory();
        return panel;
    }

    private void rebuildInventory() {
        if (this.inventoryContent == null) {
            return;
        }
        this.inventoryContent.clearChildren();
        if (this.inventory == null) {
            this.inventoryContent.child(UIComponents.label(
                    Component.translatable("gui.bots.inventory_hint").withStyle(ChatFormatting.GRAY)));
            return;
        }
        String title = Component.translatable("gui.bots.inventory_title", this.inventory.name()).getString();
        LabelComponent titleLabel = UIComponents.label(Component.literal(title).withStyle(ChatFormatting.YELLOW));
        titleLabel.color(Color.WHITE);
        this.inventoryContent.child(titleLabel);
        this.inventoryContent.child(UIComponents.label(
                Component.translatable("gui.bots.transfer_hint").withStyle(ChatFormatting.GRAY)));

        if (!this.inventory.online()) {
            this.inventoryContent.child(UIComponents.label(
                    Component.translatable("gui.bots.inventory_offline").withStyle(ChatFormatting.GOLD)));
            return;
        }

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

    private LabelComponent sectionLabel(String key) {
        LabelComponent label = UIComponents.label(Component.translatable(key).withStyle(ChatFormatting.GRAY));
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
        final int clickedSlot = slot;
        // Capture the bot this inventory snapshot belongs to. selectedName
        // can already point at another bot (clicked in the list, sync not
        // back yet); transferring against it would move items to/from the
        // wrong bot.
        final String botName = this.inventory.name();
        component.carpetGUI$mouseDown().subscribe((MouseDown) (event, doubled) -> {
            // Left = whole stack, right = half. Middle (and any other)
            // button is explicitly ignored instead of falling through to a
            // whole-stack transfer.
            if (event.button() != 0 && event.button() != 1) {
                return false;
            }
            boolean half = event.button() == 1;
            sendAction(botName,
                    botSide ? FakePlayerActionPayload.ACTION_TAKE_FROM_BOT
                            : FakePlayerActionPayload.ACTION_GIVE_TO_BOT,
                    clickedSlot, half);
            return true;
        });
        return component;
    }

    // ---------------------------------------------------------------- events

    public void onSync(FakePlayersSyncPayload payload) {
        this.bots = new ArrayList<>(payload.bots());
        showNotice(payload.noticeKey(), payload.noticeArg());
        rebuildList();
    }

    public void onInventory(FakePlayerInventoryPayload payload) {
        this.inventory = payload;
        this.selectedName = payload.name();
        if (payload.noticeKey() != null && !payload.noticeKey().isEmpty()) {
            showNotice(payload.noticeKey(), payload.name());
        }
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
        this.selectedName = name;
        sendAction(name, FakePlayerActionPayload.ACTION_SPAWN, 0, false);
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        this.pendingRefreshTicks = 10;
    }

    private void requestSync() {
        if (Minecraft.getInstance().getConnection() != null) {
            CarpetGUIClientPacketHandler.send(new RequestFakePlayersPayload());
        }
    }

    private void sendAction(String name, int action, int slot, boolean half) {
        if (name == null || name.isEmpty() || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        CarpetGUIClientPacketHandler.send(new FakePlayerActionPayload(name, action, slot, half));
    }
}
