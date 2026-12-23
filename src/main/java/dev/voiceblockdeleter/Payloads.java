package dev.voiceblockdeleter;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.List;

public final class Payloads {
    private Payloads() {}

    private static final StreamCodec<RegistryFriendlyByteBuf, List<String>> STRINGS =
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).cast();

    /** Server to client: the words to listen for. */
    public record Words(List<String> names, List<String> soundsLike, List<String> alone) implements CustomPacketPayload {
        public static final Type<Words> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VoiceBlockDeleter.ID, "words"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Words> CODEC =
                StreamCodec.composite(STRINGS, Words::names, STRINGS, Words::soundsLike,
                        STRINGS, Words::alone, Words::new);

        @Override
        public Type<Words> type() {
            return TYPE;
        }
    }

    /** Client to server: only the matching word, never the rest of what was said. */
    public record Said(String word, String trigger) implements CustomPacketPayload {
        public static final Type<Said> TYPE = new Type<>(Identifier.fromNamespaceAndPath(VoiceBlockDeleter.ID, "said"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Said> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), Said::word, ByteBufCodecs.stringUtf8(64), Said::trigger, Said::new);

        @Override
        public Type<Said> type() {
            return TYPE;
        }
    }
}
