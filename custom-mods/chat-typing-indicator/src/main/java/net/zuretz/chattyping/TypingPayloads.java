package net.zuretz.chattyping;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class TypingPayloads {
    public static final String MOD_ID = "chat_typing_indicator";

    private TypingPayloads() {
    }

    /**
     * C2S payload: client notifies server whether it is currently typing a public chat message.
     */
    public record TypingUpdatePayload(boolean typing) implements CustomPacketPayload {
        public static final Identifier ID = Identifier.fromNamespaceAndPath(MOD_ID, "typing");
        public static final CustomPacketPayload.Type<TypingUpdatePayload> TYPE = new CustomPacketPayload.Type<>(ID);
        public static final StreamCodec<RegistryFriendlyByteBuf, TypingUpdatePayload> CODEC = StreamCodec.of(
                (buf, payload) -> buf.writeBoolean(payload.typing()),
                buf -> new TypingUpdatePayload(buf.readBoolean())
        );

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * S2C payload: server broadcasts the ordered list of currently typing players (with Styled Nicknames spans).
     */
    public record TypingStatePayload(List<ChatTypingLogic.TypingPlayerEntry> entries) implements CustomPacketPayload {
        public static final Identifier ID = Identifier.fromNamespaceAndPath(MOD_ID, "state");
        public static final CustomPacketPayload.Type<TypingStatePayload> TYPE = new CustomPacketPayload.Type<>(ID);
        public static final StreamCodec<RegistryFriendlyByteBuf, TypingStatePayload> CODEC = StreamCodec.of(
                TypingStatePayload::encode,
                TypingStatePayload::decode
        );

        public TypingStatePayload {
            entries = entries == null ? List.of() : List.copyOf(entries);
        }

        private static void encode(RegistryFriendlyByteBuf buf, TypingStatePayload payload) {
            List<ChatTypingLogic.TypingPlayerEntry> list = payload.entries();
            int count = Math.min(list.size(), ChatTypingLogic.MAX_BROADCAST_TYPERS);
            buf.writeInt(count);
            for (int i = 0; i < count; i++) {
                ChatTypingLogic.TypingPlayerEntry entry = list.get(i);
                UUID id = entry.uuid();
                buf.writeLong(id.getMostSignificantBits());
                buf.writeLong(id.getLeastSignificantBits());
                buf.writeUtf(ChatTypingLogic.sanitizeName(entry.plainName()));

                List<ChatTypingLogic.StyledSpan> spans = entry.spans();
                int spanCount = Math.min(spans.size(), ChatTypingLogic.MAX_SPANS_PER_NAME);
                buf.writeInt(spanCount);
                for (int j = 0; j < spanCount; j++) {
                    ChatTypingLogic.StyledSpan sp = spans.get(j);
                    buf.writeUtf(sp.text());
                    buf.writeInt(sp.rgbColor());
                    buf.writeBoolean(sp.bold());
                }
            }
        }

        private static TypingStatePayload decode(RegistryFriendlyByteBuf buf) {
            int count = Math.max(0, Math.min(buf.readInt(), ChatTypingLogic.MAX_BROADCAST_TYPERS));
            List<ChatTypingLogic.TypingPlayerEntry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                UUID id = new UUID(buf.readLong(), buf.readLong());
                String plain = ChatTypingLogic.sanitizeName(buf.readUtf());
                int spanCount = Math.max(0, Math.min(buf.readInt(), ChatTypingLogic.MAX_SPANS_PER_NAME));
                List<ChatTypingLogic.StyledSpan> spans = new ArrayList<>(spanCount);
                for (int j = 0; j < spanCount; j++) {
                    String text = buf.readUtf();
                    int rgb = buf.readInt();
                    boolean bold = buf.readBoolean();
                    if (!text.isEmpty()) {
                        spans.add(new ChatTypingLogic.StyledSpan(text, rgb, bold));
                    }
                }
                entries.add(new ChatTypingLogic.TypingPlayerEntry(id, plain, spans));
            }
            return new TypingStatePayload(entries);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
