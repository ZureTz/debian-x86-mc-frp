package net.zuretz.chattyping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ChatTypingIndicatorMod implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger(TypingPayloads.MOD_ID);
    private static final String CARPET_FAKE_PLAYER_CLASS = "carpet.patches.EntityPlayerMPFake";

    private static final ChatTypingLogic.ServerTypingTracker TRACKER = new ChatTypingLogic.ServerTypingTracker();
    private static volatile Class<?> easyAuthPlayerInterface;
    private static volatile Method easyAuthIsAuthenticatedMethod;
    private static volatile boolean easyAuthResolved;
    private static int pruneTickCounter = 0;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(
                TypingPayloads.TypingUpdatePayload.TYPE,
                TypingPayloads.TypingUpdatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(
                TypingPayloads.TypingStatePayload.TYPE,
                TypingPayloads.TypingStatePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(
                TypingPayloads.TypingUpdatePayload.TYPE,
                (payload, context) -> {
                    ServerPlayer player = context.player();
                    MinecraftServer server = context.server();
                    if (player == null || server == null || isCarpetFakePlayer(player)) {
                        return;
                    }
                    if (!isPlayerAuthenticated(player)) {
                        return;
                    }
                    ChatTypingLogic.TypingPlayerEntry entry = buildPlayerEntry(player);
                    if (TRACKER.updatePlayer(entry, payload.typing(), System.currentTimeMillis())) {
                        broadcastTypingState(server);
                    }
                });

        // Immediately clear typing indicator the instant a chat message is sent
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (sender != null && sender.level() != null && sender.level().getServer() != null) {
                if (TRACKER.removePlayer(sender.getUUID())) {
                    broadcastTypingState(sender.level().getServer());
                }
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joiner = handler.getPlayer();
            if (joiner != null && !TRACKER.isEmpty()
                    && ServerPlayNetworking.canSend(joiner, TypingPayloads.TypingStatePayload.TYPE)) {
                ServerPlayNetworking.send(joiner, new TypingPayloads.TypingStatePayload(TRACKER.snapshot()));
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer leaving = handler.getPlayer();
            if (leaving != null && TRACKER.removePlayer(leaving.getUUID())) {
                broadcastTypingState(server);
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            pruneTickCounter++;
            if (pruneTickCounter >= 10) {
                pruneTickCounter = 0;
                if (TRACKER.pruneExpired(System.currentTimeMillis())) {
                    broadcastTypingState(server);
                }
            }
        });

        LOGGER.info("[ChatTypingIndicator] Initialized multiplayer typing indicator");
    }

    private static void broadcastTypingState(MinecraftServer server) {
        if (server == null || server.getPlayerList() == null) {
            return;
        }
        TypingPayloads.TypingStatePayload packet = new TypingPayloads.TypingStatePayload(TRACKER.snapshot());
        for (ServerPlayer target : server.getPlayerList().getPlayers()) {
            if (target != null && !isCarpetFakePlayer(target)
                    && ServerPlayNetworking.canSend(target, TypingPayloads.TypingStatePayload.TYPE)) {
                ServerPlayNetworking.send(target, packet);
            }
        }
    }

    private static ChatTypingLogic.TypingPlayerEntry buildPlayerEntry(ServerPlayer player) {
        Component display = player.getDisplayName();
        String fallback = player.getScoreboardName();
        if (display == null) {
            return new ChatTypingLogic.TypingPlayerEntry(player.getUUID(), fallback, List.of());
        }
        String plain = ChatTypingLogic.sanitizeName(display.getString());
        List<ChatTypingLogic.StyledSpan> spans = new ArrayList<>();
        display.visitWithoutResult((style, text) -> {
            if (text != null && !text.isEmpty() && spans.size() < ChatTypingLogic.MAX_SPANS_PER_NAME) {
                TextColor tc = style.getColor();
                int rgb = tc != null ? (tc.getValue() & 0xFFFFFF) : -1;
                spans.add(new ChatTypingLogic.StyledSpan(text, rgb, style.isBold()));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return new ChatTypingLogic.TypingPlayerEntry(player.getUUID(), plain, spans);
    }

    private static boolean isCarpetFakePlayer(ServerPlayer player) {
        return player != null && CARPET_FAKE_PLAYER_CLASS.equals(player.getClass().getName());
    }

    private static boolean isPlayerAuthenticated(ServerPlayer player) {
        if (!easyAuthResolved) {
            easyAuthResolved = true;
            try {
                Class<?> cls = Class.forName("xyz.nikitacartes.easyauth.interfaces.PlayerAuth");
                easyAuthIsAuthenticatedMethod = cls.getMethod("easyAuth$isAuthenticated");
                easyAuthPlayerInterface = cls;
            } catch (Throwable ignored) {
                easyAuthPlayerInterface = null;
                easyAuthIsAuthenticatedMethod = null;
            }
        }
        Class<?> iface = easyAuthPlayerInterface;
        Method method = easyAuthIsAuthenticatedMethod;
        if (iface != null && method != null && iface.isInstance(player)) {
            try {
                return Boolean.TRUE.equals(method.invoke(player));
            } catch (Throwable ignored) {
                return false;
            }
        }
        return true;
    }
}
