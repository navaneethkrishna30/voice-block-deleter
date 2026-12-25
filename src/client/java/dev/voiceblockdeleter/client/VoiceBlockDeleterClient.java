package dev.voiceblockdeleter.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.challengecore.client.ClientChallenges;
import dev.voiceblockdeleter.Payloads;
import dev.voiceblockdeleter.Suggest;
import dev.voiceblockdeleter.VoiceBlockDeleter;
import dev.voiceblockdeleter.WordMatcher;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public class VoiceBlockDeleterClient implements ClientModInitializer {
    private static final int SILENCE_WARNING_TICKS = 20 * 15;

    private final Path dir = FabricLoader.getInstance().getGameDir().resolve("voice-block-deleter");
    private final Path micFile = dir.resolve("microphone.txt");
    private VoiceListener listener;
    /** One voice challenge. Both listen to the same microphone. */
    private static final class Mode {
        final String challenge;
        final String what;
        final BiFunction<String, String, CustomPacketPayload> message;
        WordMatcher matcher; // null while not on a server that has it
        List<String> hints = List.of();
        boolean active; // the challenge runs and affects this player

        Mode(String challenge, String what, BiFunction<String, String, CustomPacketPayload> message) {
            this.challenge = challenge;
            this.what = what;
            this.message = message;
        }

        void words(List<String> names, List<String> soundsLike, List<String> alone) {
            matcher = new WordMatcher(names, soundsLike, alone);
            hints = new ArrayList<>(names);
        }
    }

    private final Mode blocks = new Mode(VoiceBlockDeleter.ID, "a block's name and it's gone", Payloads.Said::new);
    private final Mode mobs = new Mode("voice-mob-spawner", "a mob's name and it spawns", Payloads.MobSaid::new);
    private final List<Mode> modes = List.of(blocks, mobs);
    private volatile boolean showText;
    private volatile String lastHeard = "nothing yet";
    private boolean active; // at least one of them is
    private boolean announced;
    private int listeningTicks;

    @Override
    public void onInitializeClient() {
        listener = new VoiceListener(dir, readMic(), this::heard, this::problem);
        listener.start();

        ClientPlayNetworking.registerGlobalReceiver(Payloads.Words.TYPE, (words, context) -> {
            blocks.words(words.names(), words.soundsLike(), words.alone());
            if (words.soundsLike().contains("ore")) blocks.hints.add("ore");
            updateHints();
        });
        ClientPlayNetworking.registerGlobalReceiver(Payloads.MobWords.TYPE, (words, context) -> {
            mobs.words(words.names(), words.soundsLike(), words.alone());
            updateHints();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            for (Mode mode : modes) {
                mode.matcher = null;
                mode.active = false;
            }
            active = false;
            listener.setListening(false);
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        registerCommands();
    }

    private void tick(Minecraft client) {
        if (client.player == null) return;
        boolean changed = false;
        for (Mode mode : modes) {
            boolean on = mode.matcher != null && ClientChallenges.affectsMe(mode.challenge);
            changed |= on != mode.active;
            mode.active = on;
        }
        if (changed) {
            updateHints();
            announced &= !active; // say it again when another one starts
        }
        boolean now = modes.stream().anyMatch(m -> m.active);
        if (now != active) {
            active = now;
            if (!active && announced) chat("Your microphone is off again.", ChatFormatting.GRAY);
            announced = false;
            listeningTicks = 0;
            listener.setListening(active);
        }
        if (!active) return;
        if (!listener.ready()) {
            if (client.player.tickCount % 20 == 0) {
                client.player.sendOverlayMessage(Component.literal("Voice Block Deleter: " + listener.status()));
            }
            return;
        }
        if (!listener.micOpen()) return;
        if (!announced) {
            announced = true;
            chat("Your microphone is on. Say " + modes.stream().filter(m -> m.active).map(m -> m.what)
                    .collect(Collectors.joining(". Say ")) + "!", ChatFormatting.GREEN);
        }
        if (++listeningTicks == SILENCE_WARNING_TICKS && !listener.heardSound()) {
            chat("Your microphone is silent. Pick another with /blockvoice mic", ChatFormatting.RED);
        }
    }

    /** The speech model only expects the words that count right now. */
    private void updateHints() {
        listener.setHints(modes.stream().filter(m -> m.active).flatMap(m -> m.hints.stream()).distinct().toList());
    }

    private void heard(String text) {
        lastHeard = text;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (client.player == null || !active) return;
            if (showText) client.player.sendOverlayMessage(Component.literal("Heard: " + text));
            for (Mode mode : modes) {
                if (!mode.active) continue;
                for (WordMatcher.Hit hit : mode.matcher.find(text)) {
                    if (hit.said().length() <= 64) ClientPlayNetworking.send(mode.message.apply(hit.said(), hit.trigger()));
                }
            }
        });
    }

    private void problem(String message) {
        Minecraft.getInstance().execute(() -> chat(message, ChatFormatting.RED));
    }

    private static void chat(String message, ChatFormatting color) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.sendSystemMessage(Component.literal("[Voice Block Deleter] " + message).withStyle(color));
        }
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("blockvoice")
                .executes(c -> {
                    chat("Status: " + listener.status() + ". Microphone: "
                            + (listener.micName() == null ? "system default" : listener.micName())
                            + ", level " + listener.levelPercent() + "%. Last heard: " + lastHeard, ChatFormatting.GRAY);
                    return 1;
                })
                .then(literal("mute").executes(c -> mute(true)))
                .then(literal("unmute").executes(c -> mute(false)))
                .then(literal("showtext").executes(c -> {
                    showText = !showText;
                    chat(showText ? "Showing what I hear." : "No longer showing what I hear.", ChatFormatting.GRAY);
                    return 1;
                }))
                .then(literal("mic")
                        .executes(c -> {
                            chat("Type /blockvoice mic, a space, then choose: default, "
                                    + String.join(", ", VoiceListener.microphones()), ChatFormatting.GRAY);
                            return 1;
                        })
                        .then(argument("name", StringArgumentType.greedyString())
                                .suggests((c, b) -> {
                                    b.suggest("default");
                                    return Suggest.matching(VoiceListener.microphones(), b);
                                })
                                .executes(c -> chooseMic(StringArgumentType.getString(c, "name")))))));
    }

    private int mute(boolean value) {
        listener.setMuted(value);
        chat(value ? "Microphone off." : "Microphone on.", ChatFormatting.GRAY);
        return 1;
    }

    private int chooseMic(String name) {
        boolean system = name.equals("default");
        if (!system && !VoiceListener.microphones().contains(name)) {
            chat("No microphone called " + name, ChatFormatting.RED);
            return 0;
        }
        listener.setMic(system ? null : name);
        try {
            Files.createDirectories(dir);
            Files.writeString(micFile, system ? "" : name);
        } catch (IOException e) {
            VoiceBlockDeleter.LOG.warn("Could not save the microphone choice", e);
        }
        chat("Now using " + (system ? "the system default microphone" : name), ChatFormatting.GREEN);
        return 1;
    }

    private String readMic() {
        try {
            String name = Files.exists(micFile) ? Files.readString(micFile).trim() : "";
            return name.isEmpty() ? null : name;
        } catch (IOException e) {
            return null;
        }
    }
}
