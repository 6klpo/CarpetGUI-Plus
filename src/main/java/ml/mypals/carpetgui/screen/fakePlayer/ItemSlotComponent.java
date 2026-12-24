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
 * One 18x18 inventory slot rendered from the simplified server snapshot
 * (item id + count + display name). Clicks are handled by the screen, which
 * asks the server to move the real stack.
 */
public class ItemSlotComponent extends BaseUIComponent {
    private final ItemStack stack;
    private final String placeholder;
    /** Lit while this slot is part of an in-progress drag / shift-sweep. */
    private boolean dragHighlight = false;

    public ItemSlotComponent(FakePlayerInventoryPayload.SlotInfo info, String placeholder) {
        this.placeholder = placeholder;
        this.stack = toStack(info);
        this.carpetGUI$horizontalSizing(Sizing.fixed(18));
        this.carpetGUI$verticalSizing(Sizing.fixed(18));
        this.carpetGUI$cursorStyle(CursorStyle.HAND);
        if (!this.stack.isEmpty()) {
            String name = info.displayName() == null || info.displayName().isEmpty()
                    ? this.stack.getHoverName().getString() : info.displayName();
            this.tooltip(Component.literal(name + (info.count() > 1 ? " x" + info.count() : "")));
        } else if (placeholder != null && !placeholder.isEmpty()) {
            this.tooltip(Component.translatable(placeholder));
        }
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
        return 18;
    }

    @Override
    protected int determineVerticalContentSize(Sizing sizing) {
        return 18;
    }

    @Override
    public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
        graphics.fill(this.x, this.y, this.x + this.width, this.y + this.height,
                this.dragHighlight ? UITheme.BORDER_ACCENT : UITheme.BG_INSET);
        graphics.drawRectOutline(this.x, this.y, this.width, this.height,
                this.hovered || this.dragHighlight ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE);
        if (!this.stack.isEmpty()) {
            //? if <26.1 {
            /*graphics.renderItem(this.stack, this.x + 1, this.y + 1);
            graphics.renderItemDecorations(Minecraft.getInstance().font, this.stack, this.x + 1, this.y + 1);
            *///?} else {
            graphics.extractItem(this.stack, this.x + 1, this.y + 1);
            graphics.extractItemDecorations(Minecraft.getInstance().font, this.stack, this.x + 1, this.y + 1);
            //?}
        } else if (this.placeholder != null && !this.placeholder.isEmpty()) {
            String glyph = Component.translatable(this.placeholder).getString();
            glyph = glyph.isEmpty() ? glyph : glyph.substring(0, 1);
            if (!glyph.isEmpty()) {
                //? if <26.1 {
                /*graphics.drawString(Minecraft.getInstance().font, glyph,
                        this.x + (this.width - Minecraft.getInstance().font.width(glyph)) / 2,
                        this.y + 5, UITheme.TEXT_MUTED, false);
                *///?} else {
                graphics.text(Minecraft.getInstance().font, glyph,
                        this.x + (this.width - Minecraft.getInstance().font.width(glyph)) / 2,
                        this.y + 5, UITheme.TEXT_MUTED, false);
                //?}
            }
        }
    }
}
