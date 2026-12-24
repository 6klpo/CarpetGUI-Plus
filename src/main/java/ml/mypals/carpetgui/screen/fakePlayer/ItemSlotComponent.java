package ml.mypals.carpetgui.screen.fakePlayer;

import ml.mypals.carpetgui.network.server.FakePlayerInventoryPayload;
import ml.mypals.carpetgui.ui.base.BaseUIComponent;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.theme.UITheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * One inventory slot rendered from the simplified server snapshot (item id
 * + count + display name). The slot edge is parameterised (18px normally,
 * shrinking to 14px in very narrow windows) and the item icon scales with
 * it, so the component bounds — which drive click, hover and drag
 * hit-testing — always match what is drawn. Clicks are handled by the
 * screen, which asks the server to move the real stack.
 */
public class ItemSlotComponent extends BaseUIComponent {
    /** Vanilla slot edge; the icon inside it is 16px. */
    public static final int DEFAULT_SIZE = 18;

    private final ItemStack stack;
    private final String placeholder;
    private final int size;
    /** Lit while this slot is part of an in-progress drag / shift-sweep. */
    private boolean dragHighlight = false;

    public ItemSlotComponent(FakePlayerInventoryPayload.SlotInfo info, String placeholder) {
        this(info, placeholder, DEFAULT_SIZE);
    }

    public ItemSlotComponent(FakePlayerInventoryPayload.SlotInfo info, String placeholder, int size) {
        this.placeholder = placeholder;
        this.stack = toStack(info);
        this.size = Math.max(10, Math.min(24, size));
        this.carpetGUI$horizontalSizing(Sizing.fixed(this.size));
        this.carpetGUI$verticalSizing(Sizing.fixed(this.size));
        this.carpetGUI$cursorStyle(CursorStyle.HAND);
        if (!this.stack.isEmpty()) {
            String name = info.displayName() == null || info.displayName().isEmpty()
                    ? this.stack.getHoverName().getString() : info.displayName();
            this.tooltip(Component.literal(name + (info.count() > 1 ? " x" + info.count() : "")));
        } else if (placeholder != null && !placeholder.isEmpty()) {
            this.tooltip(Component.translatable(placeholder));
        }
    }

    public int slotSize() {
        return this.size;
    }

    public void setDragHighlight(boolean highlight) {
        this.dragHighlight = highlight;
    }

    public static ItemStack toStack(FakePlayerInventoryPayload.SlotInfo info) {
        if (info == null || info.itemId() == null || info.itemId().isEmpty() || info.count() <= 0) {
            return ItemStack.EMPTY;
        }
        try {
            Identifier itemKey = Identifier.tryParse(info.itemId());
            //? if >=1.21.2 {
            /*Item item = itemKey == null ? null : BuiltInRegistries.ITEM.getValue(itemKey);
            *///?} else {
            Item item = itemKey == null ? null : BuiltInRegistries.ITEM.get(itemKey);
            //?}
            if (item == null || item == Items.AIR) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(item, info.count());
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    @Override
    protected int determineHorizontalContentSize(Sizing sizing) {
        return this.size;
    }

    @Override
    protected int determineVerticalContentSize(Sizing sizing) {
        return this.size;
    }

    @Override
    public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height,
                this.dragHighlight ? UITheme.BG_SELECTED : UITheme.BG_INSET);
        graphics.drawRectOutline(this.x, this.y, this.width, this.height,
                this.hovered || this.dragHighlight ? UITheme.ACCENT : UITheme.BORDER_SUBTLE);
        if (!this.stack.isEmpty()) {
            drawScaledItem(graphics);
        } else if (this.placeholder != null && !this.placeholder.isEmpty()) {
            String glyph = Component.translatable(this.placeholder).getString();
            glyph = glyph.isEmpty() ? glyph : glyph.substring(0, 1);
            if (!glyph.isEmpty()) {
                int glyphX = this.x + (this.width - Minecraft.getInstance().font.width(glyph)) / 2;
                int glyphY = this.y + Math.max(0, (this.height - 9) / 2);
                //? if <26.1 {
                /*graphics.drawString(Minecraft.getInstance().font, glyph,
                        glyphX, glyphY, UITheme.TEXT_MUTED, false);
                *///?} else {
                graphics.text(Minecraft.getInstance().font, glyph,
                        glyphX, glyphY, UITheme.TEXT_MUTED, false);
                //?}
            }
        }
    }

    /**
     * Draws the 16px vanilla icon (plus count decorations) scaled to fit
     * inside this slot with a 1px inset. At the default 18px this is the
     * unscaled vanilla draw; smaller slots scale icon and count together
     * so nothing spills over the slot border.
     */
    private void drawScaledItem(OwoUIGraphics graphics) {
        float scale = (this.size - 2) / 16.0F;
        if (scale == 1.0F) {
            //? if <26.1 {
            /*graphics.renderItem(this.stack, this.x + 1, this.y + 1);
            graphics.renderItemDecorations(Minecraft.getInstance().font, this.stack, this.x + 1, this.y + 1);
            *///?} else {
            graphics.extractItem(this.stack, this.x + 1, this.y + 1);
            graphics.extractItemDecorations(Minecraft.getInstance().font, this.stack, this.x + 1, this.y + 1);
            //?}
            return;
        }
        graphics.push();
        try {
            graphics.translate((float) (this.x + 1), (float) (this.y + 1));
            graphics.scale(scale, scale);
            //? if <26.1 {
            /*graphics.renderItem(this.stack, 0, 0);
            graphics.renderItemDecorations(Minecraft.getInstance().font, this.stack, 0, 0);
            *///?} else {
            graphics.extractItem(this.stack, 0, 0);
            graphics.extractItemDecorations(Minecraft.getInstance().font, this.stack, 0, 0);
            //?}
        } finally {
            graphics.pop();
        }
    }
}
