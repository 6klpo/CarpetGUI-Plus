package ml.mypals.carpetgui.network;

import net.minecraft.resources.Identifier;

public class PacketIDs {
   public static final Identifier REQUEST_RULES_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "request_rules");
   public static final Identifier SYNC_RULES_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "sync_rules");
   public static final Identifier HELLO_PACKET = Identifier.fromNamespaceAndPath("carpetguiplus", "hello");
   public static final Identifier REQUEST_RULE_STACK_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "request_rule_stack");
   public static final Identifier RULE_STACK_SYNC_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "rule_stack_sync");
   public static final Identifier REQUEST_FAKE_PLAYERS_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "request_fake_players");
   public static final Identifier FAKE_PLAYER_ACTION_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "fake_player_action");
   public static final Identifier FAKE_PLAYERS_SYNC_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "fake_players_sync");
   public static final Identifier FAKE_PLAYER_INVENTORY_ID = Identifier.fromNamespaceAndPath("carpetguiplus", "fake_player_inventory");
}
