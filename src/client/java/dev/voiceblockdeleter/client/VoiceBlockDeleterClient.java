package dev.voiceblockdeleter.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.voiceblockdeleter.Payloads;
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
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class VoiceBlockDeleterClient implements ClientModInitializer {
    private static final int SILENCE_WARNING_TICKS = 20 * 15;

    private final Path dir = FabricLoader.getInstance().getGameDir().resolve("voice-block-deleter");
    private final Path micFile = dir.resolve("microphone.txt");
    private VoiceListener listener;
    private volatile WordMatcher matcher; // null while not on a Voice Block Deleter server
    private volatile boolean showText;
    private volatile String lastHeard = "nothing yet";
    private boolean announced;
    private int listeningTicks;

    @Override
    public void onInitializeClient() {
        listener = new VoiceListener(dir, readMic(), this::heard, this::problem);
        listener.start();

        ClientPlayNetworking.registerGlobalReceiver(Payloads.Words.TYPE, (words, context) -> {
            matcher = new WordMatcher(words.names(), words.soundsLike(), words.alone());
            announced = false;
            listeningTicks = 0;
            listener.setListening(true);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            matcher = null;
            listener.setListening(false);
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        registerCommands();
    }

    private void tick(Minecraft client) {
        if (matcher == null || client.player == null) return;
        if (!listener.ready()) {
            if (client.player.tickCount % 20 == 0) {
                client.player.displayClientMessage(Component.literal("Voice Block Deleter: " + listener.status()), true);
            }
            return;
        }
        if (!listener.micOpen()) return;
        if (!announced) {
            announced = true;
            chat("Your microphone is on. Say a block's name and it's gone!", ChatFormatting.GREEN);
        }
        if (++listeningTicks == SILENCE_WARNING_TICKS && !listener.heardSound()) {
            chat("Your microphone is silent. Pick another with /blockvoice mic", ChatFormatting.RED);
        }
    }

    private void heard(String text) {
        lastHeard = text;
        WordMatcher m = matcher;
        if (m == null) return;
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (client.player == null || matcher == null) return;
            if (showText) client.player.displayClientMessage(Component.literal("Heard: " + text), true);
            for (WordMatcher.Hit hit : m.find(text)) {
                if (hit.said().length() <= 64 && ClientPlayNetworking.canSend(Payloads.Said.TYPE)) {
                    ClientPlayNetworking.send(new Payloads.Said(hit.said(), hit.trigger()));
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
            player.displayClientMessage(Component.literal("[Voice Block Deleter] " + message).withStyle(color), false);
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
                                    return SharedSuggestionProvider.suggest(VoiceListener.microphones(), b);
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
