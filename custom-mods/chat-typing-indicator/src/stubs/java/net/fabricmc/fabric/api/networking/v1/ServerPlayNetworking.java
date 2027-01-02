package net.fabricmc.fabric.api.networking.v1;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
public final class ServerPlayNetworking {
    public static <T extends CustomPacketPayload> boolean registerGlobalReceiver(
            CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler) { throw new AssertionError("stub"); }
    public static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) { throw new AssertionError("stub"); }
    public static void send(ServerPlayer player, CustomPacketPayload payload) { throw new AssertionError("stub"); }
    @FunctionalInterface
    public interface PlayPayloadHandler<T extends CustomPacketPayload> {
        void receive(T payload, Context context);
    }
    public interface Context {
        MinecraftServer server();
        ServerPlayer player();
        PacketSender responseSender();
    }
}
