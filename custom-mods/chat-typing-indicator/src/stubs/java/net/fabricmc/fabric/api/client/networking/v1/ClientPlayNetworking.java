package net.fabricmc.fabric.api.client.networking.v1;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
public final class ClientPlayNetworking {
    public static <T extends CustomPacketPayload> boolean registerGlobalReceiver(
            CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler) { throw new AssertionError("stub"); }
    public static boolean canSend(CustomPacketPayload.Type<?> type) { throw new AssertionError("stub"); }
    public static void send(CustomPacketPayload payload) { throw new AssertionError("stub"); }
    @FunctionalInterface
    public interface PlayPayloadHandler<T extends CustomPacketPayload> {
        void receive(T payload, Context context);
    }
    public interface Context {
        Minecraft client();
        LocalPlayer player();
        PacketSender responseSender();
    }
}
