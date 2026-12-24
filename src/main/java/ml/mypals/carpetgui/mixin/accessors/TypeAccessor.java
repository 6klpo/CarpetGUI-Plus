package ml.mypals.carpetgui.mixin.accessors;
//? if <1.21.11 {
/*import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(GameRules.Value.class)
public interface TypeAccessor {
    @Accessor("type")
    GameRules.Type<?> carpetGUI$getType();
}
*///?} else {
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
// Empty stub on >=1.21.11 with a common target; see GamerulesMixin.
@Mixin(GameRules.class)
public interface TypeAccessor {
}
//?}
