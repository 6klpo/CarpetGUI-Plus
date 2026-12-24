package ml.mypals.carpetgui.ruleStack;

import com.mojang.brigadier.CommandDispatcher;
// NOTE: brigadier argument types are used unconditionally below, so they are
// imported unconditionally. Do not add a version-conditional import for a
// replacement argument API unless the use sites in register()/doUndoRule()
// are ported in the same conditional branches.
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import ml.mypals.carpetgui.CarpetGUI;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
//? if >=1.21.11 {
import net.minecraft.server.permissions.Permissions;
//?}

public final class RuleStackCommand {
   private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

   private RuleStackCommand() {
   }

   public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("rulestack").requires(permission())).then(((LiteralArgumentBuilder)Commands.literal("push").executes((c) -> doPush(c, ""))).then(Commands.argument("message", StringArgumentType.greedyString()).executes((c) -> doPush(c, StringArgumentType.getString(c, "message")))))).then(Commands.literal("pop").executes(RuleStackCommand::doPop))).then(Commands.literal("undo").then(Commands.argument("ruleKeys", StringArgumentType.greedyString()).executes(RuleStackCommand::doUndoRule))).then(Commands.literal("status").executes(RuleStackCommand::doStatus))).then(((LiteralArgumentBuilder)Commands.literal("show").executes(RuleStackCommand::doShowTop)).then(Commands.argument("layerId", StringArgumentType.word()).executes((c) -> doShowById(c, StringArgumentType.getString(c, "layerId")))))).then(Commands.literal("diff").executes(RuleStackCommand::doDiff))).then(Commands.literal("discard").executes(RuleStackCommand::discard))).then(((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("prefab").then(Commands.literal("list").executes(RuleStackCommand::doPrefabList))).then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.word()).then(Commands.argument("forkCurrent", BoolArgumentType.bool()).executes((c) -> doPrefabCreate(c, StringArgumentType.getString(c, "name"), BoolArgumentType.getBool(c, "forkCurrent"))))))).then(Commands.literal("delete").then(Commands.argument("name", StringArgumentType.word()).suggests(prefabs(true)).executes((c) -> doPrefabDelete(c, StringArgumentType.getString(c, "name")))))).then(Commands.literal("switch").then(Commands.argument("name", StringArgumentType.word()).suggests(prefabs(false)).executes((c) -> doPrefabSwitch(c, StringArgumentType.getString(c, "name")))))));
   }

   private static Predicate<CommandSourceStack> permission() {
      //? if >=26.4 {
      /*return Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_ADMIN));
      *///?} elif >=1.21.11 {
      return (src) -> src.permissions().hasPermission(Permissions.COMMANDS_ADMIN);
      //?} else {
      /*return (src) -> src.hasPermission(2);
      *///?}
   }

   private static SuggestionProvider<CommandSourceStack> prefabs(boolean includeActive) {
      //? if >=26.4 {
      /*return net.minecraft.commands.suggestions.SuggestionProviders.serverOnly((server, c, b) -> suggestPrefabs(b, includeActive));
      *///?} else {
      return (c, b) -> suggestPrefabs(b, includeActive);
      //?}
   }

   private static CompletableFuture<Suggestions> suggestPrefabs(SuggestionsBuilder b, boolean includeActive) {
      PrefabManager m = mgr();
      if (m != null) {
         m.getAllPrefabs().stream().filter((p) -> includeActive || !p.getName().equals(m.getActiveName())).forEach((p) -> b.suggest(p.getName()));
      }

      return b.buildFuture();
   }

   private static PrefabManager mgr() {
      return CarpetGUI.getPrefabManager();
   }

   private static boolean guard(CommandContext<CommandSourceStack> ctx) {
      if (mgr() == null) {
         failure(ctx, Component.translatable("commands.rulestack.not_init"));
         return true;
      } else {
         return false;
      }
   }

   private static String ts(long ms) {
      return FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()));
   }

   private static Component snapshotDisplay(RuleValueSnapshot snap, String baseColor) {
      MutableComponent base = Component.literal(baseColor + snap.value());
      if (snap.isDefault()) {
         base.append(Component.translatable("commands.rulestack.change.default_marker"));
      }

      return base;
   }

   private static Component renderChange(RuleChange c) {
      boolean valueChanged = !c.previousSnapshot().value().equals(c.newSnapshot().value());
      boolean defaultChanged = c.previousSnapshot().isDefault() != c.newSnapshot().isDefault();
      String ruleKey = c.ruleKey();
      if (ruleKey.startsWith("gamerule")) {
         String[] parts = ruleKey.split("\\$");
         ruleKey = parts[0] + "$" + parts[1].split(":")[1];
      }

      MutableComponent line = Component.translatable("commands.rulestack.change.line", new Object[]{Component.literal("§e" + ruleKey), snapshotDisplay(c.previousSnapshot(), "§c"), snapshotDisplay(c.newSnapshot(), "§a")});
      if (!valueChanged && defaultChanged) {
         line.append(Component.translatable(c.newSnapshot().isDefault() ? "commands.rulestack.change.became_default" : "commands.rulestack.change.removed_default"));
      }

      return line;
   }

   private static int doPush(CommandContext<CommandSourceStack> ctx, String msg) {
      if (guard(ctx)) {
         return 0;
      } else {
         PrefabManager.PushResult result = mgr().push(msg);
         if (result == null) {
            return failure(ctx, Component.translatable("commands.rulestack.push.no_changes"));
         } else {
            RuleLayer layer = result.layer();
            String translationKey = result.wasRedo() ? "commands.rulestack.push.redo" : "commands.rulestack.push.success";
            Component response = Component.translatable(translationKey, new Object[]{String.valueOf(layer.getId()), msg.isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{msg}), String.valueOf(layer.getChanges().size())});
            return success(ctx, response, true);
         }
      }
   }

   private static int doPop(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         RuleLayer layer = mgr().pop();
         if (layer == null) {
            failure(ctx, Component.translatable("commands.rulestack.pop.empty"));
            return 0;
         } else {
            MutableComponent msg = Component.translatable("commands.rulestack.pop.success", new Object[]{String.valueOf(layer.getId()), layer.getMessage().isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{layer.getMessage()}), String.valueOf(layer.getChanges().size())});
            msg.append(Component.literal(" ")).append(Component.translatable("commands.rulestack.pop.redo_hint"));

            for(RuleChange c : layer.getChanges()) {
               msg.append(Component.literal("\n  ")).append(renderChange(c));
            }

            success(ctx, msg, true);
            return 1;
         }
      }
   }

   /**
    * T18: single-rule undo — revert exactly one rule from the pending changes back to
    * its baseline value, leaving the rest of the pending layer untouched.
    */
   /**
    * T18-v2: selective undo — revert exactly the named rules (space-separated) from the
    * pending changes back to their baseline values; everything else stays untouched.
    */
   private static int doUndoRule(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      }
      String[] wanted = StringArgumentType.getString(ctx, "ruleKeys").split("\\s+");
      PrefabManager m = mgr();
      if (m == null) {
         failure(ctx, Component.translatable("commands.rulestack.pop.empty"));
         return 0;
      }
      List<RuleChange> pending = m.getPendingChanges();
      List<RuleChange> targets = new ArrayList<>();
      for (RuleChange c : pending) {
         for (String key : wanted) {
            if (c.ruleKey().equalsIgnoreCase(key)) {
               targets.add(c);
               break;
            }
         }
      }
      if (targets.isEmpty()) {
         failure(ctx, Component.translatable("commands.rulestack.undo.not_found", String.join(", ", wanted)));
         return 0;
      }
      // Only the named rules are reverted/dropped from pending; the rest of
      // the pending changes must stay pending (see PrefabManager).
      m.undoPendingChanges(targets, ctx.getSource());
      MutableComponent msg = Component.translatable("commands.rulestack.undo.success",
              new Object[]{String.valueOf(targets.size())});
      for (RuleChange c : targets) {
         msg.append(Component.literal("\n  ")).append(renderChange(c));
      }
      success(ctx, msg, true);
      return 1;
   }

   private static int discard(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         RuleLayer layer = mgr().discardAll();
         if (layer == null) {
            failure(ctx, Component.translatable("commands.rulestack.pop.empty"));
            return 0;
         } else {
            MutableComponent msg = Component.translatable("commands.rulestack.pop.success", new Object[]{String.valueOf(layer.getId()), layer.getMessage().isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{layer.getMessage()}), String.valueOf(layer.getChanges().size())});

            for(RuleChange c : layer.getChanges()) {
               msg.append(Component.literal("\n  ")).append(renderChange(c));
            }

            success(ctx, msg, true);
            return 1;
         }
      }
   }

   private static int doStatus(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         PrefabManager m = mgr();
         Prefab active = m.getActivePrefab();
         List<RuleChange> pending = m.getPendingChanges();
         MutableComponent msg = Component.translatable("commands.rulestack.status.header", new Object[]{m.getActiveName(), String.valueOf(active.getSize())});
         if (!pending.isEmpty()) {
            msg.append(Component.literal("\n")).append(Component.translatable("commands.rulestack.status.pending_warning", new Object[]{String.valueOf(pending.size())}));
         }

         // Real layers only: getLayers() also carries the append-only
         // history as synthetic layers for the GUI sync.
         List<RuleLayer> layers = active.getRealLayers();
         msg.append(Component.literal("\n")).append(Component.translatable("commands.rulestack.status.history", new Object[]{String.valueOf(m.getHistory().size())}));
         if (layers.isEmpty() && !active.hasFuture()) {
            msg.append(Component.literal("\n")).append(Component.translatable("commands.rulestack.status.empty_stack"));
         } else {
            List<RuleLayer> future = active.getFutureLayers();
            if (!future.isEmpty()) {
               msg.append(Component.literal("\n")).append(Component.translatable("commands.rulestack.status.future_header", new Object[]{String.valueOf(future.size())}));

               for(int i = future.size() - 1; i >= 0; --i) {
                  RuleLayer l = (RuleLayer)future.get(i);
                  boolean nextRedo = i == future.size() - 1;
                  msg.append(Component.translatable("commands.rulestack.status.future_entry", new Object[]{nextRedo ? "§b►§r " : "  ", String.valueOf(l.getId()), l.getMessage().isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{l.getMessage()}), String.valueOf(l.getChanges().size()), ts(l.getTimestamp())}));
               }
            }

            if (!layers.isEmpty()) {
               msg.append(Component.literal("\n")).append(Component.translatable("commands.rulestack.status.layer_list_header"));

               for(int i = layers.size() - 1; i >= 0; --i) {
                  RuleLayer l = (RuleLayer)layers.get(i);
                  boolean isTop = i == layers.size() - 1;
                  msg.append(Component.translatable("commands.rulestack.status.layer_entry", new Object[]{isTop ? "§a►§r " : "  ", String.valueOf(l.getId()), l.getMessage().isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{l.getMessage()}), String.valueOf(l.getChanges().size()), ts(l.getTimestamp())}));
               }
            }
         }

         success(ctx, msg, true);
         return 1;
      }
   }

   private static int doShowTop(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         RuleLayer layer = mgr().getActivePrefab().peek();
         if (layer == null) {
            failure(ctx, Component.translatable("commands.rulestack.show.empty"));
            return 0;
         } else {
            return renderLayer(ctx, layer);
         }
      }
   }

   private static int doShowById(CommandContext<CommandSourceStack> ctx, String idStr) {
      if (guard(ctx)) {
         return 0;
      } else {
         int id;
         try {
            id = Integer.parseInt(idStr);
         } catch (NumberFormatException var4) {
            failure(ctx, Component.translatable("commands.rulestack.show.invalid_id", new Object[]{idStr}));
            return 0;
         }

         Optional<RuleLayer> found = mgr().getActivePrefab().getRealLayers().stream().filter((l) -> l.getId() == id).findFirst();
         if (found.isEmpty()) {
            failure(ctx, Component.translatable("commands.rulestack.show.not_found", new Object[]{String.valueOf(id)}));
            return 0;
         } else {
            return renderLayer(ctx, (RuleLayer)found.get());
         }
      }
   }

   private static int renderLayer(CommandContext<CommandSourceStack> ctx, RuleLayer layer) {
      MutableComponent msg = Component.translatable("commands.rulestack.layer.header", new Object[]{String.valueOf(layer.getId()), layer.getMessage().isEmpty() ? Component.literal("") : Component.translatable("commands.rulestack.push.message_suffix", new Object[]{layer.getMessage()}), ts(layer.getTimestamp()), String.valueOf(layer.getChanges().size())});

      for(RuleChange c : layer.getChanges()) {
         msg.append(Component.literal("\n  ")).append(renderChange(c));
      }

      success(ctx, msg, false);
      return 1;
   }

   private static int doDiff(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         List<RuleChange> changes = mgr().getPendingChanges();
         if (changes.isEmpty()) {
            success(ctx, Component.translatable("commands.rulestack.diff.no_changes"), false);
            return 1;
         } else {
            MutableComponent msg = Component.translatable("commands.rulestack.diff.header", new Object[]{String.valueOf(changes.size())});

            for(RuleChange c : changes) {
               msg.append(Component.literal("\n  ")).append(renderChange(c));
            }

            success(ctx, msg, false);
            return 1;
         }
      }
   }

   private static int doPrefabList(CommandContext<CommandSourceStack> ctx) {
      if (guard(ctx)) {
         return 0;
      } else {
         PrefabManager m = mgr();
         MutableComponent msg = Component.translatable("commands.rulestack.prefab.list.header");

         for(Prefab p : m.getAllPrefabs()) {
            boolean active = p.getName().equals(m.getActiveName());
            msg.append(Component.translatable("commands.rulestack.prefab.list.entry", new Object[]{active ? "§a►§r " : "  ", p.getName(), String.valueOf(p.getSize())}));
         }

         success(ctx, msg, false);
         return 1;
      }
   }

   private static int doPrefabCreate(CommandContext<CommandSourceStack> ctx, String name, boolean fork) {
      if (guard(ctx)) {
         return 0;
      } else if (mgr().hasPrefab(name)) {
         failure(ctx, Component.translatable("commands.rulestack.prefab.create.exists", new Object[]{name}));
         return 0;
      } else {
         mgr().createPrefab(name, !fork);
         success(ctx, Component.translatable("commands.rulestack.prefab.create.success", new Object[]{name}), false);
         return 1;
      }
   }

   private static int doPrefabDelete(CommandContext<CommandSourceStack> ctx, String name) {
      if (guard(ctx)) {
         return 0;
      } else if (!mgr().hasPrefab(name)) {
         failure(ctx, Component.translatable("commands.rulestack.prefab.delete.not_found", new Object[]{name}));
         return 0;
      } else if (!mgr().deletePrefab(name)) {
         failure(ctx, Component.translatable("commands.rulestack.prefab.delete.is_active"));
         return 0;
      } else {
         success(ctx, Component.translatable("commands.rulestack.prefab.delete.success", new Object[]{name}), true);
         return 1;
      }
   }

   private static int doPrefabSwitch(CommandContext<CommandSourceStack> ctx, String name) {
      if (guard(ctx)) {
         return 0;
      } else {
         byte var10000;
         switch (mgr().switchPrefab(name)) {
            case NOT_FOUND:
               failure(ctx, Component.translatable("commands.rulestack.prefab.switch.not_found", new Object[]{name}));
               var10000 = 0;
               break;
            case ALREADY_ACTIVE:
               failure(ctx, Component.translatable("commands.rulestack.prefab.switch.already_active", new Object[]{name}));
               var10000 = 0;
               break;
            case SUCCESS_DIRTY:
               success(ctx, Component.translatable("commands.rulestack.prefab.switch.success_dirty", new Object[]{name}), true);
               var10000 = 1;
               break;
            default:
               success(ctx, Component.translatable("commands.rulestack.prefab.switch.success", new Object[]{name}), true);
               var10000 = 1;
         }

         return var10000;
      }
   }

   private static int send(CommandContext<CommandSourceStack> ctx, Component component, boolean success, boolean broadcast) {
      if (success) {
         //? if <1.20 {
         /*((CommandSourceStack)ctx.getSource()).sendSuccess(component, broadcast);
         *///?} else {
         ((CommandSourceStack)ctx.getSource()).sendSuccess(() -> component, broadcast);
         //?}
      } else {
         ((CommandSourceStack)ctx.getSource()).sendFailure(component);
      }

      return success ? 1 : 0;
   }

   private static int success(CommandContext<CommandSourceStack> ctx, Component component, boolean broadcast) {
      return send(ctx, component, true, broadcast);
   }

   private static int failure(CommandContext<CommandSourceStack> ctx, Component component) {
      return send(ctx, component, false, false);
   }
}
