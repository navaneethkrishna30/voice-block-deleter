package dev.voiceblockdeleter;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.challengecore.Challenge;
import dev.challengecore.ChallengeCore;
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
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class VoiceBlockDeleter implements ModInitializer {
    public static final String ID = "voice-block-deleter";
    public static final Logger LOG = LoggerFactory.getLogger("Voice Block Deleter");
    private static final long REPEAT_MILLIS = 1500;

    private final Challenge challenge = Challenge.register(ID, "Voice Block Deleter", "Say a block's name and it's gone.")
            .onStart(this::started).onStop(this::stopped);
    private final BlockRemover remover = new BlockRemover();
    private final Map<String, Long> lastUsed = new HashMap<>();
    private WordList words;
    private Session session = new Session();

    @Override
    public void onInitialize() {
        new MobSpawner().register();
        PayloadTypeRegistry.clientboundPlay().register(Payloads.Words.TYPE, Payloads.Words.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.Said.TYPE, Payloads.Said.CODEC);

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            lastUsed.clear();
            session = Session.load();
            try {
                words = WordList.load();
                LOG.info("Listening for {} words, {}", words.size(), session.area.describe());
            } catch (IOException e) {
                throw new IllegalStateException("Could not load the word list", e);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> session.save());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> remover.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> remover.tick());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!sendWords(handler.getPlayer()) && challenge.isOn(server)) warnOutdated(handler.getPlayer());
        });
        ServerPlayNetworking.registerGlobalReceiver(Payloads.Said.TYPE, (payload, context) -> {
            if (challenge.affects(context.player())) {
                said(context.server(), context.player().getName().getString(), payload.word(), payload.trigger());
            }
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
                Commands.literal("blockdeleter")
                        .then(Commands.literal("stats")
                                .executes(c -> stats(c.getSource()))
                                .then(Commands.argument("player", ServerArguments.word())
                                        .suggests(ServerArguments.suggest(() -> session.players.keySet()))
                                        .executes(c -> stats(c.getSource(), StringArgumentType.getString(c, "player")))))
                        .then(op("start").executes(c -> start(c.getSource())))
                        .then(op("stop").executes(c -> stop(c.getSource())))
                        .then(op("pause").executes(c -> pause(c.getSource())))
                        .then(op("resume").executes(c -> resume(c.getSource())))
                        .then(op("set-deletion-radius").then(
                                Commands.argument("blocks", ServerArguments.integer(0, Area.MAX_RADIUS)).executes(c ->
                                        setArea(c.getSource(), new Area(false, IntegerArgumentType.getInteger(c, "blocks"))))))
                        .then(op("set-deletion-chunks").then(
                                Commands.argument("chunks", ServerArguments.integer(0, Area.MAX_CHUNKS)).executes(c ->
                                        setArea(c.getSource(), new Area(true, IntegerArgumentType.getInteger(c, "chunks"))))))
                        .then(op("say").then(Commands.argument("text", ServerArguments.greedyString())
                                .executes(c -> say(c.getSource(), StringArgumentType.getString(c, "text")))))
                        .then(op("reload").executes(c -> reload(c.getSource())))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> op(String name) {
        return Commands.literal(name).requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)));
    }

    private boolean sendWords(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, Payloads.Words.TYPE)) return false;
        ServerPlayNetworking.send(player, new Payloads.Words(words.names, words.soundsLike, words.alone));
        return true;
    }

    private void said(MinecraftServer server, String who, String word, String trigger) {
        WordList.Target target = words.target(trigger);
        if (target == null || !challenge.isRunning(server)) return;
        long now = System.currentTimeMillis();
        Long last = lastUsed.get(target.name());
        if (last != null && now - last < REPEAT_MILLIS) return;
        lastUsed.put(target.name(), now);

        int count = remover.remove(server, target.blocks(), session.area);
        LOG.info("{} said \"{}\": {} x{}", who, word, target.name(), count);
        if (count > 0) session.count(who, target.name(), count);
        broadcast(server, Component.empty()
                .append(Component.literal(who).withStyle(ChatFormatting.YELLOW))
                .append(" said \"" + WordMatcher.normalize(word) + "\", deleting the block ")
                .append(Component.literal(target.name()).withStyle(ChatFormatting.RED)));
    }

    private int say(CommandSourceStack source, String text) {
        if (!challenge.isRunning(source.getServer())) {
            source.sendFailure(Component.literal("Voice Block Deleter is not running."));
            return 0;
        }
        var hits = new WordMatcher(words.names, words.soundsLike, words.alone).find(text);
        hits.forEach(h -> said(source.getServer(), source.getTextName(), h.said(), h.trigger()));
        if (hits.isEmpty()) source.sendFailure(Component.literal("No block name in that."));
        return hits.size();
    }

    /** A new game: from off to on, by any command. */
    private void started(MinecraftServer server) {
        session.players.clear();
        session.save();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!ServerPlayNetworking.canSend(p, Payloads.Words.TYPE)) warnOutdated(p);
        }
    }

    private void stopped(MinecraftServer server) {
        remover.clear();
        session.save();
        if (!session.players.isEmpty()) broadcast(server, ranking());
    }

    static void warnOutdated(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("Your voice won't count: you need the newest Voice Block Deleter modpack.")
                .withStyle(ChatFormatting.RED));
    }

    private int start(CommandSourceStack source) {
        return ChallengeCore.report(source, challenge, challenge.start(source.getServer()), "is already on for everyone");
    }

    private int stop(CommandSourceStack source) {
        return ChallengeCore.report(source, challenge, challenge.stop(source.getServer()), "is already off");
    }

    private int pause(CommandSourceStack source) {
        return ChallengeCore.report(source, challenge, challenge.setPaused(source.getServer(), true), "is not running");
    }

    private int resume(CommandSourceStack source) {
        return ChallengeCore.report(source, challenge, challenge.setPaused(source.getServer(), false), "is not paused");
    }

    private int setArea(CommandSourceStack source, Area area) {
        session.area = area;
        session.save();
        LOG.info("{}: area is {}", source.getTextName(), area.describe());
        broadcast(source.getServer(), Component.literal("Blocks now disappear in " + area.describe() + ".")
                .withStyle(ChatFormatting.GOLD));
        return 1;
    }

    private int stats(CommandSourceStack source) {
        source.sendSuccess(this::ranking, false);
        return 1;
    }

    private int stats(CommandSourceStack source, String name) {
        Session.Player p = session.players.get(name);
        if (p == null) {
            source.sendFailure(Component.literal(name + " has not deleted anything this game."));
            return 0;
        }
        MutableComponent out = Component.literal(name).withStyle(ChatFormatting.YELLOW).append(Component.literal(
                ": " + number(p.totalBlocks()) + " blocks, " + p.totalWords() + " words").withStyle(ChatFormatting.WHITE));
        for (var w : p.topWords(10)) {
            out.append(Component.literal("\n  " + w.getKey() + ": " + number(w.getValue()) + " blocks, said "
                    + p.timesSaid.get(w.getKey()) + "x").withStyle(ChatFormatting.GRAY));
        }
        source.sendSuccess(() -> out, false);
        return 1;
    }

    private MutableComponent ranking() {
        MutableComponent out = Component.literal("Voice Block Deleter, this game").withStyle(ChatFormatting.GOLD);
        if (session.players.isEmpty()) {
            return out.append(Component.literal("\n  Nothing deleted yet.").withStyle(ChatFormatting.GRAY));
        }
        int place = 1;
        for (var e : session.ranking()) {
            Session.Player p = e.getValue();
            var top = p.topWords(1).getFirst();
            out.append(Component.literal("\n" + place++ + ". ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(e.getKey()).withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(" " + number(p.totalBlocks()) + " blocks").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(", " + p.totalWords() + " words, worst: " + top.getKey())
                            .withStyle(ChatFormatting.GRAY));
        }
        return out;
    }

    private static void broadcast(MinecraftServer server, Component message) {
        server.getPlayerList().broadcastSystemMessage(message, false);
    }

    private static String number(long n) {
        return String.format(java.util.Locale.ROOT, "%,d", n);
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
