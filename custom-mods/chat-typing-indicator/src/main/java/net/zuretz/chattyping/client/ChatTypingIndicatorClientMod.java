package net.zuretz.chattyping.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.resources.Identifier;
import net.zuretz.chattyping.TypingPayloads;

public final class ChatTypingIndicatorClientMod implements ClientModInitializer {
    private static final Identifier HUD_ID =
            Identifier.fromNamespaceAndPath(TypingPayloads.MOD_ID, "typing_overlay");

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(
                TypingPayloads.TypingStatePayload.TYPE,
                (payload, context) -> ChatTypingClientBridge.onReceiveServerState(payload.entries()));

        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> ChatTypingClientBridge.resetAll());

        ClientTickEvents.END_CLIENT_TICK.register(ChatTypingClientBridge::onClientTick);

        HudElementRegistry.addLast(HUD_ID, ChatTypingClientBridge::renderOnHud);

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) ->
                ScreenEvents.afterExtract(screen).register(ChatTypingClientBridge::renderOnScreen));
    }
}
