package net.fabricmc.fabric.api.message.v1;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
public final class ServerMessageEvents {
    public static final Event<ChatMessage> CHAT_MESSAGE = null;
    @FunctionalInterface
    public interface ChatMessage {
        void onChatMessage(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound params);
    }
}
