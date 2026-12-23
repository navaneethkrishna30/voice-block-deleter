package dev.sayitgone;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class SayItGone implements ModInitializer {
    public static final String ID = "say-it-gone";
    public static final Logger LOG = LoggerFactory.getLogger("Say It Gone");
    private static final long REPEAT_MILLIS = 1500;

    private final BlockRemover remover = new BlockRemover();
    private final Map<String, Long> lastUsed = new HashMap<>();
    private WordList words;
    private boolean paused;

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(Payloads.Words.TYPE, Payloads.Words.CODEC);
        PayloadTypeRegistry.playC2S().register(Payloads.Said.TYPE, Payloads.Said.CODEC);

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            paused = false;
            lastUsed.clear();
            try {
                words = WordList.load();
                LOG.info("Listening for {} words, radius {}", words.names.size() + words.soundsLike.size(), words.radius);
            } catch (IOException e) {
                throw new IllegalStateException("Could not load the word list", e);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> remover.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> remover.tick());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!sendWords(handler.getPlayer())) {
                handler.getPlayer().sendSystemMessage(Component.literal(
                        "You don't have the Say It Gone mod, so your voice won't count.").withStyle(ChatFormatting.RED));
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Payloads.Said.TYPE, (payload, context) ->
                said(context.server(), context.player().getName().getString(), payload.word(), payload.trigger()));

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
                Commands.literal("blockgone")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("say").then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(c -> say(c.getSource(), StringArgumentType.getString(c, "text")))))
                        .then(Commands.literal("pause").executes(c -> setPaused(c.getSource(), true)))
                        .then(Commands.literal("resume").executes(c -> setPaused(c.getSource(), false)))
                        .then(Commands.literal("reload").executes(c -> reload(c.getSource())))));
    }

    private boolean sendWords(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, Payloads.Words.TYPE)) return false;
        ServerPlayNetworking.send(player, new Payloads.Words(words.names, words.soundsLike));
        return true;
    }

    private void said(MinecraftServer server, String who, String word, String trigger) {
        WordList.Target target = words.target(trigger);
        if (target == null || paused) return;
        long now = System.currentTimeMillis();
        Long last = lastUsed.get(target.name());
        if (last != null && now - last < REPEAT_MILLIS) return;
        lastUsed.put(target.name(), now);

        int count = remover.remove(server, target.blocks(), words.radius);
        LOG.info("{} said \"{}\": {} x{}", who, word, target.name(), count);
        if (count == 0) return; // nothing nearby, so no need to fill the chat
        server.getPlayerList().broadcastSystemMessage(Component.empty()
                .append(Component.literal(who).withStyle(ChatFormatting.YELLOW))
                .append(" said \"" + WordMatcher.normalize(word) + "\" → ")
                .append(Component.literal(target.name() + " gone").withStyle(ChatFormatting.RED))
                .append(Component.literal(" (" + count + ")").withStyle(ChatFormatting.GRAY)), false);
    }

    private int say(CommandSourceStack source, String text) {
        var hits = new WordMatcher(words.names, words.soundsLike).find(text);
        hits.forEach(h -> said(source.getServer(), source.getTextName(), h.said(), h.trigger()));
        if (hits.isEmpty()) source.sendFailure(Component.literal("No block name in that."));
        return hits.size();
    }

    private int setPaused(CommandSourceStack source, boolean value) {
        paused = value;
        source.sendSuccess(() -> Component.literal(value ? "Say It Gone is paused." : "Say It Gone is on."), true);
        return 1;
    }

    private int reload(CommandSourceStack source) {
        try {
            words = WordList.load();
        } catch (IOException e) {
            source.sendFailure(Component.literal("Word list not loaded: " + e.getMessage()));
            return 0;
        }
        source.getServer().getPlayerList().getPlayers().forEach(this::sendWords);
        source.sendSuccess(() -> Component.literal("Word list reloaded."), true);
        return 1;
    }
}
