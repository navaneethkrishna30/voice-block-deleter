package dev.voiceblockdeleter;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.challengecore.Challenge;
import dev.challengecore.ChallengeCore;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The second voice challenge: say a mob's name and one spawns on every player. */
final class MobSpawner {
    private static final long REPEAT_MILLIS = 1500;
    private static final String TAG = "voice-mob";
    private static final double NEARBY = 64;
    /** You have to find the first one of these yourself, so the Nether and the End still matter. */
    private static final Set<EntityType<?>> NEED_ONE_NEARBY = Set.of(EntityTypes.BLAZE, EntityTypes.ENDERMAN);
    private static final float DRAGON_HEALTH = 10;

    private final Challenge challenge = Challenge.register("voice-mob-spawner", "Voice Mob Spawner", "Say a mob's name and it spawns on everyone.")
            .setting(100, 10, 1000, n -> "at most " + n + " spoken mobs alive")
            .onStart(this::started);
    private final Map<EntityType<?>, Long> lastUsed = new HashMap<>();
    private final MobWords words = new MobWords();

    void register() {
        PayloadTypeRegistry.clientboundPlay().register(Payloads.MobWords.TYPE, Payloads.MobWords.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.MobSaid.TYPE, Payloads.MobSaid.CODEC);
        ServerLifecycleEvents.SERVER_STARTING.register(server -> lastUsed.clear());
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (ServerPlayNetworking.canSend(player, Payloads.MobWords.TYPE)) {
                ServerPlayNetworking.send(player, new Payloads.MobWords(words.names, words.soundsLike, words.alone));
            } else if (challenge.isOn(server)) {
                VoiceBlockDeleter.warnOutdated(player);
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Payloads.MobSaid.TYPE, (payload, context) -> {
            if (challenge.affects(context.player())) {
                said(context.server(), context.player().getName().getString(), context.player(), payload.word(), payload.trigger());
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(Commands.literal("mobspawner")
                .then(op("start").executes(c -> ChallengeCore.report(c.getSource(), challenge,
                        challenge.start(c.getSource().getServer()), "is already on for everyone")))
                .then(op("stop").executes(c -> ChallengeCore.report(c.getSource(), challenge,
                        challenge.stop(c.getSource().getServer()), "is already off")))
                .then(op("clear").executes(c -> clear(c.getSource())))
                .then(op("say").then(Commands.argument("text", ServerArguments.greedyString())
                        .executes(c -> say(c.getSource(), StringArgumentType.getString(c, "text")))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> op(String name) {
        return Commands.literal(name).requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)));
    }

    private void started(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!ServerPlayNetworking.canSend(p, Payloads.MobWords.TYPE)) VoiceBlockDeleter.warnOutdated(p);
        }
    }

    /** Pretends someone said this. */
    private int say(CommandSourceStack source, String text) {
        if (!challenge.isRunning(source.getServer())) {
            source.sendFailure(Component.literal("Voice Mob Spawner is not running."));
            return 0;
        }
        var hits = new WordMatcher(words.names, words.soundsLike, words.alone).find(text);
        hits.forEach(h -> said(source.getServer(), source.getTextName(), source.getEntity(), h.said(), h.trigger()));
        if (hits.isEmpty()) source.sendFailure(Component.literal("No mob name in that."));
        return hits.size();
    }

    private void said(MinecraftServer server, String who, Entity speaker, String word, String trigger) {
        EntityType<?> type = words.mob(trigger);
        if (type == null) return;
        long now = System.currentTimeMillis();
        Long last = lastUsed.get(type);
        if (last != null && now - last < REPEAT_MILLIS) return;
        lastUsed.put(type, now);

        String result;
        if (NEED_ONE_NEARBY.contains(type) && (speaker == null || !isNearby(type, speaker))) {
            result = ", but nobody has found one here yet";
        } else {
            int room = challenge.value(server) - spoken(server).size();
            int count = 0;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (count < room && player.isAlive() && !player.isSpectator() && spawn(type, player)) count++;
            }
            result = count > 0 ? "" : room <= 0 ? ", but there are too many mobs already" : ", but it could not spawn";
        }
        VoiceBlockDeleter.LOG.info("{} said \"{}\"{}", who, word, result);
        server.getPlayerList().broadcastSystemMessage(Component.empty()
                .append(Component.literal(who).withStyle(ChatFormatting.YELLOW))
                .append(" said \"" + WordMatcher.normalize(word) + "\"" + (result.isEmpty() ? ", spawning: " : ": "))
                .append(type.getDescription().copy().withStyle(ChatFormatting.RED)).append(result), false);
    }

    private static boolean isNearby(EntityType<?> type, Entity speaker) {
        return speaker.level().getEntities(speaker, speaker.getBoundingBox().inflate(NEARBY),
                e -> e.getType() == type && e.isAlive() && !e.entityTags().contains(TAG)).stream().findAny().isPresent();
    }

    private static boolean spawn(EntityType<?> type, ServerPlayer player) {
        ServerLevel level = player.level();
        BlockPos at = freeSpot(type, player);
        Entity mob = type.spawn(level, at, EntitySpawnReason.COMMAND);
        if (mob == null) return false;
        mob.addTag(TAG);
        if (mob instanceof EnderDragon dragon) {
            dragon.setFightOrigin(at);
            dragon.setHealth(DRAGON_HEALTH);
        }
        return true;
    }

    /** A few blocks away where it fits, or right on the player. */
    private static BlockPos freeSpot(EntityType<?> type, ServerPlayer player) {
        RandomSource random = player.getRandom();
        for (int i = 0; i < 24; i++) {
            BlockPos at = player.blockPosition().offset(random.nextInt(7) - 3, random.nextInt(4) - 1, random.nextInt(7) - 3);
            boolean floor = !player.level().getBlockState(at.below()).getCollisionShape(player.level(), at.below()).isEmpty();
            if (floor && player.level().noCollision(type.getSpawnAABB(at.getX() + 0.5, at.getY(), at.getZ() + 0.5))) return at;
        }
        return player.blockPosition();
    }

    private static List<Entity> spoken(MinecraftServer server) {
        List<Entity> out = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            level.getAllEntities().forEach(e -> {
                if (e.entityTags().contains(TAG)) out.add(e);
            });
        }
        return out;
    }

    private static int clear(CommandSourceStack source) {
        List<Entity> all = spoken(source.getServer());
        all.forEach(Entity::discard);
        source.sendSuccess(() -> Component.literal(all.size() + " spoken mobs removed."), true);
        return all.size();
    }

    /** Which words stand for which mob. */
    static final class MobWords {
        /** Shorter names, such as cat or bee, only count as separate words: "catch" and "been" are safe. */
        private static final int SHORTEST_INSIDE_WORDS = 5;
        /** These belong to no spawn group in the game, but count too. */
        private static final Set<String> EXTRA = Set.of("villager", "iron_golem", "snow_golem", "copper_golem");
        private static final Set<String> NEVER = Set.of("giant", "illusioner", "mannequin");
        /** Other names and mishearings. They only count as separate words. */
        private static final Map<String, List<String>> SOUNDS_LIKE = Map.ofEntries(
                Map.entry("creeper", List.of("creepa", "creep her")),
                Map.entry("enderman", List.of("endermen", "ender man", "ender men", "endem")),
                Map.entry("ender_dragon", List.of("dragon", "enderdragon")),
                Map.entry("ghast", List.of("gast", "guest")),
                Map.entry("happy_ghast", List.of("happy guest", "happy gast")),
                Map.entry("wither", List.of("wherewithal", "withers")),
                Map.entry("zombified_piglin", List.of("pigman", "zombie pigman", "zombie piglin", "zombified pig", "so if i piglin", "zombie fight begin")),
                Map.entry("piglin", List.of("pig lin", "piglet")),
                Map.entry("hoglin", List.of("hog lin", "hogland")),
                Map.entry("iron_golem", List.of("golem", "golems", "iron column", "hiding column", "iron willem")),
                Map.entry("snow_golem", List.of("snow gallon", "snow column")),
                Map.entry("piglin_brute", List.of("pigeon brute", "piglin root")),
                Map.entry("wither_skeleton", List.of("with a skeleton")),
                Map.entry("drowned", List.of("drown")),
                Map.entry("wolf", List.of("wolves")),
                Map.entry("blaze", List.of("blaise")),
                Map.entry("vex", List.of("vecs", "vexes")),
                Map.entry("fox", List.of("foxes")),
                Map.entry("pillager", List.of("pillage her")),
                Map.entry("evoker", List.of("invoker")),
                Map.entry("shulker", List.of("shocker", "sulker")),
                Map.entry("axolotl", List.of("axel lottle", "axolottle", "axolot")),
                Map.entry("mooshroom", List.of("mushroom cow")),
                Map.entry("allay", List.of("a lay", "ally")),
                Map.entry("silverfish", List.of("silver fish")),
                Map.entry("stray", List.of("astray")));

        /** Everyday words that these are often heard as. They only count when nothing else was said. */
        private static final Map<String, List<String>> ALONE = Map.ofEntries(
                Map.entry("pig", List.of("peg", "pink", "pick")),
                Map.entry("witch", List.of("which", "wedge", "rich")),
                Map.entry("sheep", List.of("ship", "shape", "cheap")),
                Map.entry("bat", List.of("bad", "vat")),
                Map.entry("mooshroom", List.of("mushroom")),
                Map.entry("cow", List.of("cao", "kau")),
                Map.entry("allay", List.of("ali", "ellie", "alley")),
                Map.entry("bee", List.of("b", "be")),
                Map.entry("bogged", List.of("bugged")),
                Map.entry("cod", List.of("card", "cut", "cord")),
                Map.entry("endermite", List.of("it does might")),
                Map.entry("frog", List.of("frock")),
                Map.entry("goat", List.of("got")),
                Map.entry("husk", List.of("hask", "ask")),
                Map.entry("polar_bear", List.of("polar")),
                Map.entry("sniffer", List.of("see for")),
                Map.entry("squid", List.of("click")),
                Map.entry("vex", List.of("mix", "vix", "wix", "lix", "licks")));

        final List<String> names = new ArrayList<>();
        final List<String> soundsLike = new ArrayList<>();
        final List<String> alone = new ArrayList<>();
        private final Map<String, EntityType<?>> byTrigger = new HashMap<>();

        MobWords() {
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                String id = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
                boolean mob = type.getCategory() != MobCategory.MISC || EXTRA.contains(id);
                if (!mob || !type.canSummon() || NEVER.contains(id)) continue;
                String name = id.replace('_', ' ');
                if (name.length() >= SHORTEST_INSIDE_WORDS) names.add(name);
                else separate(type, name);
                byTrigger.put(name, type);
                if (name.length() >= SHORTEST_INSIDE_WORDS && name.contains(" ")) separate(type, name + "s");
                for (String other : SOUNDS_LIKE.getOrDefault(id, List.of())) separate(type, other);
                for (String word : ALONE.getOrDefault(id, List.of())) {
                    alone.add(word);
                    byTrigger.put(word, type);
                }
            }
        }

        private void separate(EntityType<?> type, String word) {
            for (String form : word.endsWith("s") ? List.of(word) : List.of(word, word + "s")) {
                if (byTrigger.putIfAbsent(form, type) == null) soundsLike.add(form);
            }
        }

        EntityType<?> mob(String trigger) {
            return byTrigger.get(trigger);
        }
    }
}
