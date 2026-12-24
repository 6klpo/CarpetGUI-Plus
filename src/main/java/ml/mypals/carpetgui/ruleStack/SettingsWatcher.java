package ml.mypals.carpetgui.ruleStack;


import carpet.CarpetServer;
//? if <1.19 {
/*import carpet.settings.ParsedRule;
import carpet.settings.SettingsManager;
*///?} else {
import carpet.api.settings.CarpetRule;
//?}
import ml.mypals.carpetgui.CarpetGUI;
import ml.mypals.carpetgui.accessors.CommandSourceStackAccessor;
import ml.mypals.carpetgui.mixin.accessors.GameRulesAccessor;
import ml.mypals.carpetgui.mixin.accessors.SettingsManagerAccessor;
import ml.mypals.carpetgui.settings.GamerulesDefaultValueSorter;
import net.minecraft.commands.CommandSourceStack;
//? if <1.21.11 {
/*import net.minecraft.world.level.GameRules;
*///?} else {
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleType;
import net.minecraft.world.level.gamerules.GameRuleTypeVisitor;
import net.minecraft.world.level.gamerules.GameRules;
//?}
import org.jetbrains.annotations.NotNull;

import java.util.*;

import static ml.mypals.carpetgui.CarpetGUI.*;
import static ml.mypals.carpetgui.CarpetGUI.getCarpetDefaultsConfigFile;


public final class SettingsWatcher {

    private SettingsWatcher() {
    }

    /**
     * Snapshot value for a rule. String (and other) values keep their case --
     * they are case-sensitive. Only boolean/enum values are canonicalised to
     * lower case, so comparisons of those ignore case without destroying
     * string values.
     */
    private static String normalizeValue(Class<?> type, Object value) {
        String v = String.valueOf(value);
        if (type != null && (type == Boolean.class || type == Boolean.TYPE
                || type.isEnum() || Enum.class.isAssignableFrom(type))) {
            return v.toLowerCase(Locale.ROOT);
        }
        return v;
    }


    public static Map<String, RuleValueSnapshot> takeSnapshot() {
        Map<String, Set<String>> defaultedRules = readAllDefaults();

        Map<String, RuleValueSnapshot> snap = new LinkedHashMap<>();
        CarpetGUI.forEachCarpetManager(mgr -> {
            //? if <1.19 {
            /*String id = CarpetGUI.getManagerIdentifier(mgr);
            Set<String> defaults = defaultedRules.getOrDefault(id, Set.of());
            for (ParsedRule<?> rule : mgr.getRules()) {
                String key = id + ":" + rule.name;
                String val = normalizeValue(rule.type, rule.get());
                boolean isDefault = defaults.contains(rule.name);
                snap.put(key, new RuleValueSnapshot(val, isDefault));
            }
            *///?} else {
            String id = mgr.identifier();
            Set<String> defaults = defaultedRules.getOrDefault(id, Set.of());
            for (CarpetRule<?> rule : mgr.getCarpetRules()) {
                String key = id + ":" + rule.name();
                String val = normalizeValue(rule.type(), rule.value());
                boolean isDefault = defaults.contains(rule.name());
                snap.put(key, new RuleValueSnapshot(val, isDefault));
            }
            //?}
        });

        //? if <1.21.11 {
        /*((GameRulesAccessor) getGamerules()).carpetGUI$getRules().forEach(
                (k, v) -> {
                    String key = "gamerule$" + k.getCategory().getDescriptionId() + ":" + k.getId();
                    String val = v.toString();
                    snap.put(key, new RuleValueSnapshot(val, false));
                }
        );
        *///?} else {
        GameRules gameRules = getGamerules();
        gameRules.availableRules().toList().forEach(
                (rule) -> {
                    String key = "gamerule$" + rule.category() + ":" + rule.id();
                    String val = gameRules.get(rule).toString();
                    snap.put(key, new RuleValueSnapshot(val, false));
                }
        );
        //?}

        return snap;
    }

    private static Map<String, Set<String>> readAllDefaults() {
        Map<String, Set<String>> result = new HashMap<>();
        CarpetGUI.forEachCarpetManager(mgr -> {
            // Only THIS manager's own .conf: mixing every manager's defaults
            // into every manager marked same-named rules of other managers as
            // "default" too.
            String id = CarpetGUI.getManagerIdentifier(mgr);
            Set<String> names = new HashSet<>(readDefaultSettingsFromConf(getCarpetDefaultsConfigFile(mgr)));
            // carpet-org-addition keeps its defaults in its own config.json;
            // attribute those only to its manager, not to everyone.
            if (id != null && id.toLowerCase(Locale.ROOT).contains("org")) {
                names.addAll(readDefaultSettingsFromOrgConf());
            }
            result.put(id, names);
        });
        return result;
    }


    public static Map<String, RuleValueSnapshot> makeDefaultSnapshot() {
        Map<String, RuleValueSnapshot> snap = new LinkedHashMap<>();
        CarpetGUI.forEachCarpetManager(mgr -> {
            //? if <1.19 {
            /*String id = CarpetGUI.getManagerIdentifier(mgr);
            for (ParsedRule<?> rule : mgr.getRules()) {
                snap.put(id + ":" + rule.name,
                        new RuleValueSnapshot(normalizeValue(rule.type, rule.defaultAsString), false));
            }
            *///?} else {
            String id = mgr.identifier();
            for (CarpetRule<?> rule : mgr.getCarpetRules()) {
                snap.put(id + ":" + rule.name(),
                        new RuleValueSnapshot(normalizeValue(rule.type(), rule.defaultValue()), false));
            }
            //?}
        });

        //? if <1.21.11 {
        /*GamerulesDefaultValueSorter.gamerulesDefaultValues.forEach(
                (k, v) -> {
                    String key = "gamerule$" + k.getCategory().getDescriptionId() + ":" + k.getId();
                    snap.put(key, new RuleValueSnapshot(v, false));
                }
        );
        *///?} else {
        GameRules gameRules = getGamerules();
        gameRules.availableRules().toList().forEach(
                (rule) -> {
                    String key = "gamerule$" + rule.category() + ":" + rule.id();
                    snap.put(key, new RuleValueSnapshot(rule.defaultValue().toString(), false));
                }
        );
        //?}
        return snap;
    }

    public static void applyRule(String ruleKey, RuleValueSnapshot snapshot, CommandSourceStack source) {
        boolean silentOrg = ((CommandSourceStackAccessor) source).carpetGUI$getSilent();
        ((CommandSourceStackAccessor) source).carpetGUI$setSilent(true);
        try {
        //? if <1.21.11 {
        /*int sep = ruleKey.indexOf(':');
        *///?} else {
        int sep = ruleKey.indexOf("]:")+1;//identify gamerules
        //?}
        if (sep < 0) {
            CarpetGUI.LOGGER.warn("[RuleStack] Cannot apply malformed rule key '{}'", ruleKey);
            return;
        }
        String managerId;
        String gameruleId = ruleKey.substring(0, sep);
        if(gameruleId.isEmpty()){
            sep = ruleKey.indexOf(":");
            if (sep < 0) {
                CarpetGUI.LOGGER.warn("[RuleStack] Cannot apply malformed rule key '{}'", ruleKey);
                return;
            }
            managerId = ruleKey.substring(0, sep);
        }else {
            managerId = gameruleId;
        }
        String ruleName = ruleKey.substring(sep + 1);

        if (managerId.startsWith("gamerule")) {
            //? if <1.21.11 {
            /*GameRules gameRules = source.getServer().getGameRules();
            GameRules.Key<?> key = findRuleKey(ruleName, gameRules);

            if (key == null) {
                CarpetGUI.LOGGER.warn("[RuleStack] Unknown gamerule '{}' (key '{}')", ruleName, ruleKey);
                return;
            }

            GameRules.Value<?> value = gameRules.getRule((GameRules.Key<?>) key);

            try {
                if (value instanceof GameRules.BooleanValue booleanValue) {
                    boolean sv = Boolean.parseBoolean(snapshot.value());
                    if (!(booleanValue.get() == sv)) {
                        booleanValue.set(sv, source.getServer());
                    }
                } else if (value instanceof GameRules.IntegerValue integerValue) {
                    int sv = Integer.parseInt(snapshot.value());
                    if (!(integerValue.get() == sv)) {
                        //? if <1.18 {
                        /^integerValue.tryDeserialize(snapshot.value());
                        ^///?} else {
                        integerValue.set(sv, source.getServer());
                        //?}
                    }
                }
            } catch (Exception e) {
                CarpetGUI.LOGGER.warn("[RuleStack] Failed to apply gamerule '{}' = '{}': {}", ruleKey, snapshot.value(), e.toString());
            }
            *///?} else {
            GameRules gameRules = getGamerules();
            GameRule<?> rule = findRule(ruleName, gameRules);
            if (rule == null) {
                CarpetGUI.LOGGER.warn("[RuleStack] Unknown gamerule '{}' (key '{}')", ruleName, ruleKey);
                return;
            }
            try{
                if(rule.gameRuleType() == GameRuleType.BOOL){
                    gameRules.set((GameRule<Boolean>)rule, Boolean.parseBoolean(snapshot.value()), CarpetServer.minecraft_server);
                }else if(rule.gameRuleType() == GameRuleType.INT){
                    gameRules.set((GameRule<Integer>)rule, Integer.parseInt(snapshot.value()), CarpetServer.minecraft_server);
                }
            }catch (Exception e){
                CarpetGUI.LOGGER.warn("[RuleStack] Failed to apply gamerule '{}' = '{}': {}", ruleKey, snapshot.value(), e.toString());
            }
            //?}
        } else {
            boolean[] managerMatched = {false};
            CarpetGUI.forEachCarpetManager(mgr -> {
                //? if <1.19 {
                /*if (!CarpetGUI.getManagerIdentifier(mgr).equals(managerId)) return;
                managerMatched[0] = true;
                ParsedRule<?> rule = mgr.getRule(ruleName);
                if (rule == null) {
                    CarpetGUI.LOGGER.warn("[RuleStack] Unknown rule '{}' in manager '{}'", ruleName, managerId);
                    return;
                }
                try {
                    if (snapshot.isDefault()) {
                        ((SettingsManagerAccessor) mgr).carpetGUI$setDefault(source, rule, snapshot.value());
                    } else {
                        ((SettingsManagerAccessor) mgr).carpetGUI$removeDefault(source, rule);
                    }
                    ((SettingsManagerAccessor) mgr).carpetGUI$setRule(source, rule, snapshot.value());
                } catch (Exception e) {
                    CarpetGUI.LOGGER.warn("[RuleStack] Failed to apply rule '{}' = '{}': {}", ruleKey, snapshot.value(), e.toString());
                }
                *///?} else {
                if (!mgr.identifier().equals(managerId)) return;
                managerMatched[0] = true;
                CarpetRule<?> rule = mgr.getCarpetRule(ruleName);
                if (rule == null) {
                    CarpetGUI.LOGGER.warn("[RuleStack] Unknown rule '{}' in manager '{}'", ruleName, managerId);
                    return;
                }
                try {
                    if (snapshot.isDefault()) {
                        ((SettingsManagerAccessor) mgr).carpetGUI$setDefault(source, rule, snapshot.value());
                    } else {
                        ((SettingsManagerAccessor) mgr).carpetGUI$removeDefault(source, rule);
                    }
                    ((SettingsManagerAccessor) mgr).carpetGUI$setRule(source, rule, snapshot.value());
                } catch (Exception e) {
                    CarpetGUI.LOGGER.warn("[RuleStack] Failed to apply rule '{}' = '{}': {}", ruleKey, snapshot.value(), e.toString());
                }
                //?}
            });
            if (!managerMatched[0]) {
                CarpetGUI.LOGGER.warn("[RuleStack] No carpet manager '{}' for rule key '{}'", managerId, ruleKey);
            }
        }
        } finally {
            // Always restore the caller's silent flag, including on the
            // early returns above and on unexpected exceptions.
            ((CommandSourceStackAccessor) source).carpetGUI$setSilent(silentOrg);
        }
    }

    //? if <1.21.11 {
    /*private static GameRules.Key<?> findRuleKey(String name, GameRules gameRules) {
        final GameRules.Key<?>[] result = new GameRules.Key<?>[1];

        gameRules.visitGameRuleTypes(new GameRules.GameRuleTypeVisitor() {
            @Override
            public <T extends GameRules.Value<T>> void visit(GameRules.@NotNull Key<T> key, GameRules.@NotNull Type<T> type) {
                if (key.getId().equals(name)) {
                    result[0] = key;
                }
            }
        });

        return result[0];
    }
    *///?} else {
    private static GameRule<?> findRule(String name, GameRules gameRules) {
        final GameRule<?>[] result = new GameRule[1];

        gameRules.visitGameRuleTypes(new  GameRuleTypeVisitor() {
            @Override
            public <T> void visit(@NotNull GameRule<T> gameRule) {
                String path = gameRule.getIdentifier().getPath();
                if (path.equals(name)) {
                    result[0] = gameRule;
                }
            }
        });

        return result[0];
    }

    //?}
}
