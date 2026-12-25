package ml.mypals.carpetgui.network.server;

import java.util.List;
import ml.mypals.carpetgui.CarpetGUI;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.fakePlayer.FakePlayerManager;
import ml.mypals.carpetgui.network.client.FakePlayerActionPayload;
import ml.mypals.carpetgui.network.client.RequestFakePlayersPayload;
import ml.mypals.carpetgui.network.client.RequestRuleStackPayload;
import ml.mypals.carpetgui.network.client.RequestRulesPayload;
import ml.mypals.carpetgui.ruleStack.Prefab;
import ml.mypals.carpetgui.ruleStack.PrefabManager;
import ml.mypals.carpetgui.ruleStack.RuleChange;
import ml.mypals.carpetgui.ruleStack.RuleLayer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
//? if <1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
*///?}
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public class CarpetGUIServerPacketHandler {
   public static void handleRequestRules(RequestRulesPayload payload, ServerPlayer player, MinecraftServer server) {
      server.execute(() -> {
         String lang = payload.lang();
         List<RuleData> allRules = CarpetGUI.getRules(lang);
         List<String> known = payload.knownRuleNames();
         List<RuleData> toSend = known.isEmpty() ? allRules : allRules.stream().filter((r) -> !known.contains(r.name)).toList();
         //? if <1.19.4 {
         /*FriendlyByteBuf buf = PacketByteBufs.create();
         new RulesPacketPayload(toSend, CarpetGUI.getDefaults(), !known.isEmpty()).write(buf);
         ServerPlayNetworking.send(player, RulesPacketPayload.ID, buf);
         *///?} else {
         ServerPlayNetworking.send(player, new RulesPacketPayload(toSend, CarpetGUI.getDefaults(), !known.isEmpty()));
         //?}
      });
   }

   public static void handleRequestRuleStack(RequestRuleStackPayload payload, ServerPlayer player, MinecraftServer server) {
      server.execute(() -> {
         PrefabManager mgr = CarpetGUI.getPrefabManager();
         if (mgr != null) {
            Prefab active = mgr.getActivePrefab();
            List<RuleStackSyncPayload.LayerInfo> layerInfos = active.getLayers().stream().map(CarpetGUIServerPacketHandler::convertLayerToInfo).toList();
            List<RuleStackSyncPayload.LayerInfo> futureLayerInfos = active.getFutureLayers().stream().map(CarpetGUIServerPacketHandler::convertLayerToInfo).toList();
            List<RuleStackSyncPayload.ChangeInfo> pending = mgr.getPendingChanges().stream().map(CarpetGUIServerPacketHandler::convertChangeToInfo).toList();
            //? if <1.19.4 {
            /*FriendlyByteBuf buf = PacketByteBufs.create();
            new RuleStackSyncPayload(mgr.getActiveName(), mgr.getAllPrefabs().stream().map(Prefab::getName).toList(), layerInfos, pending, futureLayerInfos).write(buf);
            ServerPlayNetworking.send(player, RuleStackSyncPayload.ID, buf);
            *///?} else {
            ServerPlayNetworking.send(player, new RuleStackSyncPayload(mgr.getActiveName(), mgr.getAllPrefabs().stream().map(Prefab::getName).toList(), layerInfos, pending, futureLayerInfos));
            //?}
         }
      });
   }

   public static void handleRequestFakePlayers(RequestFakePlayersPayload payload, ServerPlayer player, MinecraftServer server) {
      server.execute(() -> {
         FakePlayerManager manager = CarpetGUI.getFakePlayerManager(server);
         if (!manager.isAllowed(player)) {
            sendFakePlayers(player, new FakePlayersSyncPayload(List.of(), List.of(), List.of(), "gui.bots.notice.no_permission", ""));
            return;
         }
         sendFakePlayers(player, new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), "", ""));
      });
   }

   public static void handleFakePlayerAction(FakePlayerActionPayload payload, ServerPlayer player, MinecraftServer server) {
      server.execute(() -> {
         FakePlayerManager manager = CarpetGUI.getFakePlayerManager(server);
         String name = payload.name() == null ? "" : payload.name().trim();
         if (!manager.isAllowed(player)) {
            sendFakePlayers(player, new FakePlayersSyncPayload(List.of(), List.of(), List.of(), "gui.bots.notice.no_permission", ""));
            return;
         }
         switch (payload.action()) {
            case FakePlayerActionPayload.ACTION_SPAWN -> {
               manager.returnCursorIfOtherBot(player, name);
               String notice = manager.spawn(player, name);
               sendFakePlayers(player, new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, ""));
               // The bot may only become visible in the player list a few
               // ticks after the spawn command returns; re-sync shortly
               // after instead of leaving the page stale until a manual
               // refresh (the client also polls every ~250ms).
               scheduleResync(server, player, manager, name);
            }
            case FakePlayerActionPayload.ACTION_KILL -> {
               // Held cursor stack goes back before the bot leaves, while
               // its source slot still exists.
               manager.returnCursor(player);
               String notice = manager.kill(name);
               sendFakePlayers(player, new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, ""));
               scheduleResync(server, player, manager, name);
            }
            case FakePlayerActionPayload.ACTION_DELETE_RECORD -> {
               String notice = manager.deleteRecord(name);
               sendFakePlayers(player, new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
               scheduleResync(server, player, manager, name);
            }
            case FakePlayerActionPayload.ACTION_INVENTORY -> {
               // Opening another bot's page returns a held stack; polling
               // the same bot's page must not (the cursor is in use).
               manager.returnCursorIfOtherBot(player, name);
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, ""));
            }
            case FakePlayerActionPayload.ACTION_TAKE_FROM_BOT -> {
               manager.returnCursor(player);
               String notice = manager.transfer(player, name, true, payload.slot(), payload.half());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
            }
            case FakePlayerActionPayload.ACTION_GIVE_TO_BOT -> {
               manager.returnCursor(player);
               String notice = manager.transfer(player, name, false, payload.slot(), payload.half());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
            }
            case FakePlayerActionPayload.ACTION_TRANSFER_BATCH -> {
               String notice = manager.transferBatch(player, name, payload.slots());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
            }
            case FakePlayerActionPayload.ACTION_CLICK_SLOT -> {
               String notice = manager.clickSlot(player, name, payload.slot(), payload.half());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
            }
            case FakePlayerActionPayload.ACTION_DRAG_DISTRIBUTE -> {
               String notice = manager.dragDistribute(player, name, payload.slots(), payload.half());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
            }
            case FakePlayerActionPayload.ACTION_BOT_COMMAND -> {
               String notice = manager.botCommand(name, payload.slot());
               sendFakePlayerInventory(player, manager.inventoryPayload(player, name, notice));
               // Sneak / continuous states settle a tick later; re-sync so
               // toggle buttons calibrate against the real bot state.
               scheduleResync(server, player, manager, name);
            }
            case FakePlayerActionPayload.ACTION_BATCH_SPAWN -> {
               FakePlayerManager.BatchResult result = manager.batchSpawn(player, name);
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               // Staggered joins can take ~2s for a full batch; the
               // client's 250ms poll covers the tail.
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_BATCH_SPAWN_AUTO -> {
               // Count-only batch summon: slot carries how many (server
               // clamps to 1-20 and auto-generates the names).
               FakePlayerManager.BatchResult result = manager.batchSpawnAuto(player, payload.slot());
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_SPAWN_ALL -> {
               // name = group id ("" = single/manual bots).
               FakePlayerManager.BatchResult result = manager.spawnAll(player, name);
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_KILL_ALL -> {
               manager.returnCursor(player);
               FakePlayerManager.BatchResult result = manager.killAll(name);
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_SET_BOT_REMARK -> {
               String notice = manager.setBotRemark(name, payload.text());
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
            }
            case FakePlayerActionPayload.ACTION_SET_GROUP_REMARK -> {
               String notice = manager.setGroupRemark(name, payload.text());
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
            }
            case FakePlayerActionPayload.ACTION_DELETE_GROUP -> {
               manager.returnCursor(player);
               FakePlayerManager.BatchResult result = manager.deleteGroup(name);
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_SET_CARE -> {
               String notice = manager.setCare(name, payload.slot(), payload.half());
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
            }
            case FakePlayerActionPayload.ACTION_SET_AUTO_JOIN -> {
               String notice = manager.setAutoJoin(name, payload.half());
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), notice, name));
            }
            case FakePlayerActionPayload.ACTION_STOP_ALL_GROUP -> {
               FakePlayerManager.BatchResult result = manager.stopAllGroup(name);
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), result.noticeKey(), result.noticeArg()));
               scheduleResync(server, player, manager, "", 1, 5, 15);
            }
            case FakePlayerActionPayload.ACTION_REMOTE_SPAWN -> {
               String notice = manager.remoteSpawn(player, name, payload.text());
               String spawned = manager.lastRemoteSpawnName;
               sendFakePlayers(player, new FakePlayersSyncPayload(
                       manager.listBots(), manager.listGroups(), manager.listDimensions(), notice,
                       spawned.isEmpty() ? name : spawned));
               if (!spawned.isEmpty()) {
                  sendFakePlayerInventory(player, manager.inventoryPayload(player, spawned, ""));
                  scheduleResync(server, player, manager, spawned);
               }
            }
            case FakePlayerActionPayload.ACTION_RETURN_CURSOR -> {
               manager.returnCursor(player);
               if (!name.isEmpty()) {
                  sendFakePlayerInventory(player, manager.inventoryPayload(player, name, ""));
               }
            }
            default -> sendFakePlayers(player,
                    new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), "gui.bots.notice.unknown_action", name));
         }
      });
   }

   /**
    * Re-send the bot list + open inventory a few ticks after an action
    * whose effect (join/leave, sneak state) may only be visible then.
    * Three quick beats (1, 5 and 15 ticks) land the change as soon as
    * it is visible without spamming: each is one small list packet plus
    * one inventory snapshot, and only for the player who pressed the
    * button. The panel no longer pauses singleplayer, so these delays
    * are real game ticks while it stays open.
    */
   private static void scheduleResync(MinecraftServer server, ServerPlayer player,
                                      FakePlayerManager manager, String name) {
      scheduleResync(server, player, manager, name, 1, 5, 15);
   }

   private static void scheduleResync(MinecraftServer server, ServerPlayer player,
                                      FakePlayerManager manager, String name, int... delays) {
      for (int delay : delays) {
         try {
            java.util.concurrent.CompletableFuture.delayedExecutor(delay * 50L,
                    java.util.concurrent.TimeUnit.MILLISECONDS).execute(() -> server.execute(() -> {
               try {
                  if (player.connection == null || !manager.isAllowed(player)) {
                     return;
                  }
                  sendFakePlayers(player, new FakePlayersSyncPayload(manager.listBots(), manager.listGroups(), manager.listDimensions(), "", ""));
                  if (name != null && !name.isEmpty()) {
                     sendFakePlayerInventory(player, manager.inventoryPayload(player, name, ""));
                  }
               } catch (Exception ignored) {
                  // Player left / server stopping: nothing to sync to.
               }
            }));
         } catch (Exception ignored) {
            // Server already shutting down; the immediate sync was sent.
         }
      }
   }

   private static void sendFakePlayers(ServerPlayer player, FakePlayersSyncPayload payload) {
      //? if <1.19.4 {
      /*FriendlyByteBuf buf = PacketByteBufs.create();
      payload.write(buf);
      ServerPlayNetworking.send(player, FakePlayersSyncPayload.ID, buf);
      *///?} else {
      ServerPlayNetworking.send(player, payload);
      //?}
   }

   private static void sendFakePlayerInventory(ServerPlayer player, FakePlayerInventoryPayload payload) {
      //? if <1.19.4 {
      /*FriendlyByteBuf buf = PacketByteBufs.create();
      payload.write(buf);
      ServerPlayNetworking.send(player, FakePlayerInventoryPayload.ID, buf);
      *///?} else {
      ServerPlayNetworking.send(player, payload);
      //?}
   }

   private static RuleStackSyncPayload.LayerInfo convertLayerToInfo(RuleLayer layer) {
      return new RuleStackSyncPayload.LayerInfo(layer.getId(), layer.getMessage(), layer.getTimestamp(), layer.getChanges().stream().map(CarpetGUIServerPacketHandler::convertChangeToInfo).toList());
   }

   private static RuleStackSyncPayload.ChangeInfo convertChangeToInfo(RuleChange c) {
      return new RuleStackSyncPayload.ChangeInfo(c.ruleKey(), c.previousSnapshot().value(), c.previousSnapshot().isDefault(), c.newSnapshot().value(), c.newSnapshot().isDefault());
   }
}
