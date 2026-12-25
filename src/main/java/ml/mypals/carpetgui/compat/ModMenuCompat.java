package ml.mypals.carpetgui.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Optional Mod Menu entrypoint (beta.11): the "config" button in the mod
 * list opens the same CarpetGUI Plus screen as F9. Mod Menu is a
 * compile-only dependency and is NOT required at runtime: without it this
 * class is never loaded (Fabric only resolves the "modmenu" entrypoint
 * when Mod Menu asks for it), so the mod runs fine either way.
 */
public class ModMenuCompat implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            CarpetGUIClientPacketHandler.openRuleEditScreen(true);
            Screen current = Minecraft.getInstance().screen;
            return current != null ? current : parent;
        };
    }
}
