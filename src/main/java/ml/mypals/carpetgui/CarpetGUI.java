package ml.mypals.carpetgui;

import carpet.CarpetExtension;
import carpet.CarpetServer;
import carpet.CarpetSettings;
//? if <1.19 {
/*import carpet.settings.ParsedRule;
import carpet.settings.SettingsManager;
*///?} else {
import carpet.api.settings.CarpetRule;
import carpet.api.settings.RuleHelper;
import carpet.api.settings.SettingsManager;
//?}
import carpet.utils.Translations;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.google.gson.stream.JsonReader;
import ml.mypals.carpetgui.fakePlayer.FakePlayerManager;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.network.client.FakePlayerActionPayload;
import ml.mypals.carpetgui.network.client.RequestFakePlayersPayload;
import ml.mypals.carpetgui.network.client.RequestRuleStackPayload;
import ml.mypals.carpetgui.network.client.RequestRulesPayload;
import ml.mypals.carpetgui.network.server.CarpetGUIServerPacketHandler;
import ml.mypals.carpetgui.network.server.FakePlayerInventoryPayload;
import ml.mypals.carpetgui.network.server.FakePlayersSyncPayload;
import ml.mypals.carpetgui.network.server.HelloPacketPayload;
import ml.mypals.carpetgui.network.server.RuleStackSyncPayload;
import ml.mypals.carpetgui.network.server.RulesPacketPayload;
import ml.mypals.carpetgui.ruleStack.PrefabManager;
import ml.mypals.carpetgui.ruleStack.RuleStackCommand;
import net.fabricmc.api.ModInitializer;
//? if <1.19 {
/*import net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback;
*///?} else {
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
//?}
//? if >=1.20.5 {
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
//?}
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
//? if < 1.21.11 {
/*import net.minecraft.world.level.GameRules;
import net.minecraft.commands.CommandSourceStack;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import ml.mypals.carpetgui.mixin.accessors.GameRulesAccessor;
import ml.mypals.carpetgui.mixin.accessors.TypeAccessor;
import java.util.Objects;
import static ml.mypals.carpetgui.settings.GamerulesDefaultValueSorter.gamerulesDefaultValues;
*///?} else {
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
//?}
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CarpetGUI implements ModInitializer, CarpetExtension {
   public static final Gson GSON = new Gson();
   public static final String MOD_ID = "carpetguiplus";
   public static final Logger LOGGER = LoggerFactory.getLogger("carpetguiplus");
   public static final String VERSION = /*$ mod_version*/ "2.0.0";
   public static final String MINECRAFT = /*$ minecraft*/ "26.2";
   private static PrefabManager prefabManager;
   private static FakePlayerManager fakePlayerManager;
   private static MinecraftServer fakePlayerManagerServer;
   /** Serializes the global CarpetSettings.language swaps in getRules. */
   private static final Object LANGUAGE_LOCK = new Object();

   public void onInitialize() {
      CarpetServer.manageExtension(this);
      //? if <1.19 {
      /*CommandRegistrationCallback.EVENT.register((dispatcher, dedicated) -> RuleStackCommand.register(dispatcher));
      *///?} else {
      CommandRegistrationCallback.EVENT.register((CommandRegistrationCallback)(commandDispatcher, commandBuildContext, commandSelection) -> RuleStackCommand.register(commandDispatcher));
      //?}
      //? if >=1.20.5 {
      PayloadTypeRegistry.serverboundPlay().register(RequestRulesPayload.ID, RequestRulesPayload.CODEC);
      PayloadTypeRegistry.serverboundPlay().register(RequestRuleStackPayload.ID, RequestRuleStackPayload.CODEC);
      PayloadTypeRegistry.serverboundPlay().register(RequestFakePlayersPayload.ID, RequestFakePlayersPayload.CODEC);
      PayloadTypeRegistry.serverboundPlay().register(FakePlayerActionPayload.ID, FakePlayerActionPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(RulesPacketPayload.ID, RulesPacketPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(HelloPacketPayload.ID, HelloPacketPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(RuleStackSyncPayload.ID, RuleStackSyncPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(FakePlayersSyncPayload.ID, FakePlayersSyncPayload.CODEC);
      PayloadTypeRegistry.clientboundPlay().register(FakePlayerInventoryPayload.ID, FakePlayerInventoryPayload.CODEC);
      ServerPlayNetworking.registerGlobalReceiver(RequestRulesPayload.ID, (payload, context) -> CarpetGUIServerPacketHandler.handleRequestRules(payload, context.player(),
         //? if <1.21.9 {
         /*java.util.Objects.requireNonNull(context.player().getServer())
         *///?} else {
         context.server()
         //?}
      ));
      ServerPlayNetworking.registerGlobalReceiver(RequestRuleStackPayload.ID, (payload, context) -> CarpetGUIServerPacketHandler.handleRequestRuleStack(payload, context.player(),
         //? if <1.21.9 {
         /*java.util.Objects.requireNonNull(context.player().getServer())
         *///?} else {
         context.server()
         //?}
      ));
      ServerPlayNetworking.registerGlobalReceiver(RequestFakePlayersPayload.ID, (payload, context) -> CarpetGUIServerPacketHandler.handleRequestFakePlayers(payload, context.player(),
         //? if <1.21.9 {
         /*java.util.Objects.requireNonNull(context.player().getServer())
         *///?} else {
         context.server()
         //?}
      ));
      ServerPlayNetworking.registerGlobalReceiver(FakePlayerActionPayload.ID, (payload, context) -> CarpetGUIServerPacketHandler.handleFakePlayerAction(payload, context.player(),
         //? if <1.21.9 {
         /*java.util.Objects.requireNonNull(context.player().getServer())
         *///?} else {
         context.server()
         //?}
      ));
      //?} elif >=1.19.4 {
      /*ServerPlayNetworking.registerGlobalReceiver(RequestRuleStackPayload.ID.getId(),
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestRuleStack(RequestRuleStackPayload.ID.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(RequestRulesPayload.ID.getId(),
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestRules(RequestRulesPayload.ID.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(RequestFakePlayersPayload.ID.getId(),
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestFakePlayers(RequestFakePlayersPayload.ID.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(FakePlayerActionPayload.ID.getId(),
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleFakePlayerAction(FakePlayerActionPayload.ID.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      *///?} else {
      /*ServerPlayNetworking.registerGlobalReceiver(RequestRuleStackPayload.ID,
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestRuleStack(RequestRuleStackPayload.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(RequestRulesPayload.ID,
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestRules(RequestRulesPayload.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(RequestFakePlayersPayload.ID,
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleRequestFakePlayers(RequestFakePlayersPayload.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      ServerPlayNetworking.registerGlobalReceiver(FakePlayerActionPayload.ID,
              (server, player, handler, buf, responseSender) ->
                      CarpetGUIServerPacketHandler.handleFakePlayerAction(FakePlayerActionPayload.read(buf), player, java.util.Objects.requireNonNull(player.getServer()))
      );
      *///?}
      //? if <1.19.4 {
      /*ServerPlayConnectionEvents.JOIN.register((impl, sender, server) -> {
         net.minecraft.network.FriendlyByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
         new HelloPacketPayload().write(buf);
         sender.sendPacket(HelloPacketPayload.ID, buf);
      });
      *///?} else {
      ServerPlayConnectionEvents.JOIN.register((ServerPlayConnectionEvents.Join)(impl, sender, server) -> sender.sendPacket(new HelloPacketPayload()));
      //?}
      ServerPlayConnectionEvents.JOIN.register((impl, sender, server) -> {
         try {
            getFakePlayerManager(server).onJoin(impl.player);
         } catch (Exception e) {
            LOGGER.warn("[FakePlayers] Join tracking failed", e);
         }
      });
      ServerTickEvents.END_SERVER_TICK.register(server -> {
         try {
            if (fakePlayerManager != null && fakePlayerManagerServer == server) {
               fakePlayerManager.tickCare();
            }
         } catch (Exception e) {
            LOGGER.warn("[FakePlayers] Care tick failed", e);
         }
      });
      ServerPlayConnectionEvents.DISCONNECT.register((impl, server) -> {
         try {
            if (fakePlayerManager != null && fakePlayerManagerServer == server) {
               fakePlayerManager.onLeave(impl.player);
            }
         } catch (Exception e) {
            LOGGER.warn("[FakePlayers] Leave tracking failed", e);
         }
      });
   }

   public static synchronized FakePlayerManager getFakePlayerManager(MinecraftServer server) {
      if (fakePlayerManager == null || fakePlayerManagerServer != server) {
         fakePlayerManager = new FakePlayerManager(server);
         fakePlayerManagerServer = server;
      }
      return fakePlayerManager;
   }

   /**
    * Validates a client-supplied language id before it is assigned to the
    * global {@code CarpetSettings.language}. Only plain locale ids
    * ("zh_cn", "en_us", ...) and "none" pass; anything else (null, empty,
    * path-like junk) falls back so a bad packet can never corrupt the
    * server-wide language setting.
    */
   private static String normalizeRuleLang(String lang, String fallback) {
      if (lang == null) {
         return fallback;
      }
      String normalized = lang.trim().toLowerCase(java.util.Locale.ROOT);
      return normalized.matches("[a-z]{2,3}(_[a-z]{2})?|none") ? normalized : fallback;
   }

   public static List<RuleData> getRules(String lang) {
      // Hold the lock across all managers so concurrent requests in different
      // languages cannot interleave their global language swaps.
      synchronized (LANGUAGE_LOCK) {
         List<RuleData> rules = new ArrayList(getRules(CarpetServer.settingsManager, lang));

         for(CarpetExtension carpetExtension : CarpetServer.extensions) {
            //? if <1.19 {
            /*SettingsManager settingsManager = carpetExtension.customSettingsManager();
            *///?} else {
            SettingsManager settingsManager = carpetExtension.extensionSettingsManager();
            //?}
            if (settingsManager != null && !settingsManager.equals(CarpetServer.settingsManager)) {
               rules.addAll(getRules(settingsManager, lang));
            }
         }

         rules.addAll(getGamerulesAsRules());
         return rules;
      }
   }

   public static List<RuleData> getGamerulesAsRules() {
      List<RuleData> fakeCarpetRules = new ArrayList<>();
      MinecraftServer server = CarpetServer.minecraft_server;
      if (server == null) {
         return new ArrayList<>();
      } else {
         //? if <1.21.11 {
         /*GameRulesAccessor rulesAccessor = ((GameRulesAccessor) getGamerules());
         for (Map.Entry<GameRules.Key<?>, GameRules.Value<?>> entry : rulesAccessor.carpetGUI$getRules().entrySet()) {
            GameRules.Key<?> rule = entry.getKey();
            GameRules.Value<?> value = entry.getValue();
            GameRules.Type<?> type = ((TypeAccessor) value).carpetGUI$getType();
            RequiredArgumentBuilder<CommandSourceStack, ?> argumentBuilder = type.createArgument("");

            fakeCarpetRules.add(new RuleData(
                    "gamerule",
                    rule.getId(),
                    rule.getId(),
                    value.getClass(),
                    gamerulesDefaultValues.get(rule),
                    String.valueOf(server.getGameRules().getRule(rule)),
                    rule.getDescriptionId(),
                    rule.getDescriptionId(),
                    argumentBuilder.getType().getExamples().stream().toList(),
                    List.of(Map.entry("gamerule", "gui.category.gamerules : " + rule.getCategory().getDescriptionId()))
            ));
         }
         *///?} else {
         GameRules gameRules = getGamerules();

         for(GameRule<?> rule : gameRules.availableRules().toList()) {
            fakeCarpetRules.add(new RuleData("gamerule", rule.id(), rule.id(), rule.valueClass(), rule.defaultValue().toString(), String.valueOf(gameRules.get(rule)), rule.getDescriptionId(), rule.getDescriptionId(), rule.argument().getExamples().stream().toList(), List.of(Map.entry("gamerule", "gui.category.gamerules : " + String.valueOf(rule.category().getDescriptionId())))));
         }
         //?}

         return fakeCarpetRules;
      }
   }

   public static GameRules getGamerules() {
      MinecraftServer server = CarpetServer.minecraft_server;
      //? if <1.21.11 {
      /*return server.getGameRules();
      *///?} else if <26.1 {
      /*return server.getWorldData().getGameRules();
      *///?} else {
      return server.getGameRules();
      //?}
   }

   public static String getManagerIdentifier(SettingsManager manager) {
      //? if <1.19 {
      /*try {
         return (String) manager.getClass().getMethod("get" + "Identifier").invoke(manager);
      } catch (Exception e) {
         return "carpet";
      }
      *///?} else {
      return manager.identifier();
      //?}
   }

   //? if <1.19 {
   /*public static List<RuleData> getRules(SettingsManager settingsManager, String lang) {
      synchronized (LANGUAGE_LOCK) {
         List<RuleData> rules = new ArrayList<>();
         String managerID = getManagerIdentifier(settingsManager);
         String originalLang = CarpetSettings.language;
         String targetLang = normalizeRuleLang(lang, "none");
         if (targetLang.equals("en_us")) {
            targetLang = "none";
         }
         try {
            CarpetSettings.language = "none";
            try {
               Translations.updateLanguage(null);
            } catch (Exception ignored) {}
            Map<ParsedRule<?>, String> enNames = new HashMap<>();
            Map<ParsedRule<?>, String> enDescs = new HashMap<>();
            settingsManager.getRules().forEach((rulex) -> {
               enNames.put(rulex, rulex.name);
               enDescs.put(rulex, rulex.translatedDescription());
            });
            CarpetSettings.language = targetLang;
            try {
               Translations.updateLanguage(null);
            } catch (Exception ignored) {
               CarpetSettings.language = "none";
               try { Translations.updateLanguage(null); } catch (Exception ignored2) {}
            }

            for(ParsedRule<?> rule : settingsManager.getRules()) {
               String localName = rule.translatedName();
               String localDescription = rule.translatedDescription();
               List<Map.Entry<String, String>> translatedCategories = rule.categories.stream().map((cat) -> Map.entry(cat, Translations.tr("category." + managerID + "." + cat, Translations.tr("category." + cat, cat)))).toList();
               String enName = (String)enNames.get(rule);
               rules.add(new RuleData(managerID, enName, localName, rule.type, rule.defaultAsString.toLowerCase(), enName.equals("language") ? (originalLang == null ? "none" : originalLang) : rule.getAsString().toLowerCase(), (String)enDescs.get(rule), localDescription, rule.options.stream().toList(), translatedCategories));
            }
            return rules;
         } finally {
            // Always restore the server-wide language, even on failure.
            CarpetSettings.language = originalLang;
            try {
               Translations.updateLanguage(null);
            } catch (Exception ignored) {}
         }
      }
   }
   *///?} else {
   public static List<RuleData> getRules(SettingsManager settingsManager, String lang) {
      synchronized (LANGUAGE_LOCK) {
         List<RuleData> rules = new ArrayList<>();
         String managerID = settingsManager.identifier();
         String originalLang = CarpetSettings.language;
         String targetLang = normalizeRuleLang(lang, "en_us");
         try {
            CarpetSettings.language = "en_us";
            Translations.updateLanguage();
            Map<CarpetRule<?>, String> enNames = new HashMap<>();
            Map<CarpetRule<?>, String> enDescs = new HashMap<>();
            settingsManager.getCarpetRules().forEach((rulex) -> {
               enNames.put(rulex, rulex.name());
               enDescs.put(rulex, RuleHelper.translatedDescription(rulex));
            });
            CarpetSettings.language = targetLang;
            Translations.updateLanguage();

            for(CarpetRule<?> rule : settingsManager.getCarpetRules()) {
               String localName = RuleHelper.translatedName(rule);
               String localDescription = RuleHelper.translatedDescription(rule);
               List<Map.Entry<String, String>> translatedCategories = rule.categories().stream().map((cat) -> Map.entry(cat, RuleHelper.translatedCategory(managerID, cat))).toList();
               String enName = (String)enNames.get(rule);
               rules.add(new RuleData(managerID, enName, localName, rule.type(), rule.defaultValue().toString().toLowerCase(), enName.equals("language") ? (originalLang == null ? "en_us" : originalLang) : rule.value().toString().toLowerCase(), (String)enDescs.get(rule), localDescription, rule.suggestions().stream().toList(), translatedCategories));
            }
            return rules;
         } finally {
            // Always restore the server-wide language, even on failure.
            CarpetSettings.language = originalLang;
            try {
               Translations.updateLanguage();
            } catch (Exception ignored) {}
         }
      }
   }
   //?}

   public static String getDefaults() {
      StringBuilder defaults = new StringBuilder();
      forEachCarpetManager((settingsManager) -> readDefaultSettingsFromConf(getCarpetDefaultsConfigFile(settingsManager)).forEach((c) -> defaults.append(c).append(";")));
      readDefaultSettingsFromOrgConf().forEach((c) -> defaults.append(c).append(";"));
      return defaults.toString();
   }

   public static List<String> readDefaultSettingsFromConf(Path path) {
      try {
         BufferedReader reader = Files.newBufferedReader(path);
         String line = "";
         List<String> result = new ArrayList<>();

         while((line = reader.readLine()) != null) {
            line = line.replaceAll("[\\r\\n]", "");
            String[] fields = line.split("\\s+", 2);
            if (fields.length > 1 && (!result.isEmpty() || !fields[0].startsWith("#")) && !fields[1].startsWith("#")) {
               result.add(fields[0]);
            }
         }

         return result;
      } catch (IOException var5) {
         return new ArrayList<>();
      }
   }

   public static List<String> readDefaultSettingsFromOrgConf() {
      if (!FabricLoader.getInstance().isModLoaded("carpet-org-addition")) {
         return new ArrayList<>();
      } else {
         try {
            BufferedReader reader = Files.newBufferedReader(getOrgDefaultsConfigFile());


            List<String> var9;
            try {
               //? if <=1.17.1 {
               /*JsonParser parser = new JsonParser();
               JsonObject root = parser.parse(new JsonReader(reader)).getAsJsonObject();
               *///?} else {
               JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
               //?}
               JsonObject rules = root.getAsJsonObject("rules");
               List<String> result = new ArrayList<>();
               if (rules != null) {
                  for(Map.Entry<String, JsonElement> entry : rules.entrySet()) {
                     result.add((String)entry.getKey());
                  }
               }

               var9 = result;
            } catch (Throwable var7) {
               if (reader != null) {
                  try {
                     reader.close();
                  } catch (Throwable var6) {
                     var7.addSuppressed(var6);
                  }
               }

               throw var7;
            }

            if (reader != null) {
               reader.close();
            }

            return var9;
         } catch (Exception var8) {
            return new ArrayList<>();
         }
      }
   }

   public static Path getCarpetDefaultsConfigFile(SettingsManager settingsManager) {
      return CarpetServer.minecraft_server.getWorldPath(LevelResource.ROOT).resolve(getManagerIdentifier(settingsManager) + ".conf");
   }

   public static Path getOrgDefaultsConfigFile() {
      return CarpetServer.minecraft_server.getWorldPath(LevelResource.ROOT).resolve("carpetorgaddition/config.json");
   }

   /**
    * T14 真根因修复：服务端打包规则用的是 carpet 的 RuleHelper.translatedName，它只查
    * carpet 自带 lang + 各 CarpetExtension.canHasTranslations() 提供的映射。我们从未实现
    * canHasTranslations，所以内置 seed 和用户 config 覆写永远不在查找路径上——这就是
    * "翻译从做到现在没生效"的根因。实现后，seed（28 条内置中文）+ config
    * (carpetguiplus/translations/zh_cn.json 的用户覆写) 将真正进入显示链路。
    */
   @Override
   public Map<String, String> canHasTranslations(String lang) {
      LOGGER.info("canHasTranslations called with lang={}", lang);
      if (lang == null || !lang.toLowerCase().startsWith("zh")) {
         return null;
      }
      Map<String, String> out = new HashMap<>();
      // 1) jar 内置 seed
      try (java.io.InputStream in = CarpetGUI.class.getClassLoader()
              .getResourceAsStream("/assets/carpetguiplus/translations_seed_zh_cn.json")) {
         if (in != null) {
            com.google.gson.JsonObject seed = GSON.fromJson(
                    new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8),
                    com.google.gson.JsonObject.class);
            if (seed != null) {
               for (Map.Entry<String, com.google.gson.JsonElement> e : seed.entrySet()) {
                  if (!e.getKey().startsWith("//") && e.getValue().isJsonPrimitive()) {
                     out.put(e.getKey(), e.getValue().getAsString());
                  }
               }
            }
         }
      } catch (Exception e) {
         LOGGER.warn("Failed to load built-in translation seed", e);
      }
      // 2) 用户覆写（优先级最高，覆盖 seed）
      try {
         java.nio.file.Path file = FabricLoader.getInstance().getConfigDir()
                 .resolve("carpetguiplus").resolve("translations").resolve("zh_cn.json");
         if (java.nio.file.Files.exists(file)) {
            com.google.gson.JsonObject user = GSON.fromJson(
                    java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8),
                    com.google.gson.JsonObject.class);
            if (user != null) {
               for (Map.Entry<String, com.google.gson.JsonElement> e : user.entrySet()) {
                  if (!e.getKey().startsWith("//") && e.getValue().isJsonPrimitive()) {
                     out.put(e.getKey(), e.getValue().getAsString());
                  }
               }
            }
         }
      } catch (Exception e) {
         LOGGER.warn("Failed to load user translation overrides", e);
      }
      LOGGER.info("canHasTranslations returning {} entries for {}", out.size(), lang);
      return out.isEmpty() ? null : out;
   }

   /** Marker files recording that a one-time default was already applied. */
   private static Path defaultMarker(String name) {
      return FabricLoader.getInstance().getConfigDir()
              .resolve("carpetguiplus").resolve(name);
   }

   private static boolean hasDefaultMarker(String name) {
      try {
         return Files.exists(defaultMarker(name));
      } catch (Exception e) {
         return false;
      }
   }

   private static void writeDefaultMarker(String name) {
      try {
         Path marker = defaultMarker(name);
         Files.createDirectories(marker.getParent());
         Files.writeString(marker, "applied\n");
      } catch (Exception e) {
         LOGGER.warn("[CarpetGUI Plus] Failed to record default marker {}", name, e);
      }
   }

   public void onServerLoadedWorlds(MinecraftServer server) {
      // CarpetGUI Plus defaults Carpet's own language rule to Simplified Chinese,
      // but only as a first-run default: a marker records that the default was
      // applied once, so a user who later switches back to en_us (or any other
      // language) is never forced back to zh_cn. An unset language
      // (null/empty/none) still defaults to zh_cn.
      try {
         String lang = CarpetSettings.language;
         boolean unset = lang == null || lang.isBlank() || lang.equalsIgnoreCase("none");
         boolean firstRun = !hasDefaultMarker(".language-default-applied");
         if (unset || (firstRun && lang.equalsIgnoreCase("en_us"))) {
            CarpetSettings.language = "zh_cn";
            LOGGER.info("[CarpetGUI Plus] Carpet language defaulted to zh_cn");
         }
         if (firstRun) {
            writeDefaultMarker(".language-default-applied");
         }
      } catch (Exception e) {
         LOGGER.warn("[CarpetGUI Plus] Failed to default Carpet language to zh_cn", e);
      }
      // Fake-player page needs Carpet's commandPlayer rule; default it once so
      // users don't have to know to turn it on first: fully enabled ("true") in
      // singleplayer, ops-only on a dedicated server. A marker ensures a user
      // who later turns it off is not overridden on the next world load.
      // Reflection because the field type differs across Carpet versions
      // (boolean in old versions, String "true"/"false"/"ops" in newer ones).
      if (!hasDefaultMarker(".commandplayer-default-applied")) {
         try {
            boolean singleplayer = server != null && server.isSingleplayer();
            String desired = singleplayer ? "true" : "ops";
            java.lang.reflect.Field commandPlayer = CarpetSettings.class.getField("commandPlayer");
            Class<?> type = commandPlayer.getType();
            if (type == boolean.class || type == Boolean.class) {
               // Boolean fields cannot express "ops"; enabled is the closest
               // equivalent (old Carpet gated /player behind ops anyway).
               commandPlayer.set(null, Boolean.TRUE);
            } else if (type == String.class) {
               commandPlayer.set(null, desired);
            } else if (type.isEnum()) {
               Object value = null;
               for (Object constant : type.getEnumConstants()) {
                  if (((Enum<?>) constant).name().equalsIgnoreCase(desired)) {
                     value = constant;
                     break;
                  }
               }
               if (value == null) {
                  throw new IllegalStateException("commandPlayer enum has no " + desired + " value");
               }
               commandPlayer.set(null, value);
            } else {
               throw new IllegalStateException("unsupported commandPlayer type " + type.getName());
            }
            writeDefaultMarker(".commandplayer-default-applied");
            LOGGER.info("[CarpetGUI Plus] Carpet commandPlayer rule defaulted to {} ({})",
                    desired, singleplayer ? "singleplayer" : "dedicated server");
         } catch (Exception e) {
            // No marker on failure: retry on the next world load.
            LOGGER.warn("[CarpetGUI Plus] Failed to default commandPlayer", e);
         }
      }
      prefabManager = new PrefabManager(server);
      prefabManager.init();
      // Auto-join bots queue through the same staggered spawn queue.
      getFakePlayerManager(server).autoJoinOnServerStart();
   }

   public void onServerClosed(MinecraftServer server) {
      prefabManager = null;
      if (fakePlayerManager != null && fakePlayerManagerServer == server) {
         try {
            fakePlayerManager.recordAllOnlineAsLeft();
         } catch (Exception e) {
            LOGGER.warn("[FakePlayers] Shutdown recording failed", e);
         }
      }
      fakePlayerManager = null;
      fakePlayerManagerServer = null;
   }

   public static PrefabManager getPrefabManager() {
      return prefabManager;
   }

   public static void forEachCarpetManager(Consumer<SettingsManager> consumer) {
      consumer.accept(CarpetServer.settingsManager);

      for(CarpetExtension e : CarpetServer.extensions) {
         //? if <1.19 {
         /*SettingsManager manager = e.customSettingsManager();
         *///?} else {
         SettingsManager manager = e.extensionSettingsManager();
         //?}
         if (manager != null) {
            consumer.accept(manager);
         }
      }

   }
}
