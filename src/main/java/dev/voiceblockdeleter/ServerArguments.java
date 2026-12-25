package dev.voiceblockdeleter;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.function.Supplier;

/**
 * Arguments for server commands. Since 26.4 Minecraft only accepts its own argument and suggestion classes, which 26.3
 * does not have. They are looked up by name, so one jar works on both.
 */
final class ServerArguments {
    private static final String ARGUMENTS = "net.minecraft.commands.arguments.";
    private static final String SUGGESTIONS = "net.minecraft.commands.suggestions.";
    private static final boolean OWN_CLASSES = exists(ARGUMENTS + "SerializableArgument");

    private ServerArguments() {}

    static ArgumentType<String> word() {
        return OWN_CLASSES ? make("StringArgument", "word") : StringArgumentType.word();
    }

    static ArgumentType<String> greedyString() {
        return OWN_CLASSES ? make("StringArgument", "greedyString") : StringArgumentType.greedyString();
    }

    static ArgumentType<Integer> integer(int min, int max) {
        return OWN_CLASSES ? make("IntegerArgument", "integer", min, max) : IntegerArgumentType.integer(min, max);
    }

    @SuppressWarnings("unchecked")
    static SuggestionProvider<CommandSourceStack> suggest(Supplier<? extends Iterable<String>> options) {
        if (!OWN_CLASSES) return (context, builder) -> Suggest.matching(options.get(), builder);
        try {
            Class<?> type = Class.forName(SUGGESTIONS + "ServerOnlyCustomSuggestion");
            InvocationHandler handler = (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return switch (method.getName()) {
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        default -> "Voice Block Deleter suggestions";
                    };
                }
                if (!Modifier.isAbstract(method.getModifiers())) return InvocationHandler.invokeDefault(proxy, method, args);
                return Suggest.matching(options.get(), (SuggestionsBuilder) args[args.length - 1]);
            };
            Object suggestion = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
            return (SuggestionProvider<CommandSourceStack>) Class.forName(SUGGESTIONS + "SuggestionProviders")
                    .getMethod("serverOnly", type).invoke(null, suggestion);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This Minecraft version changed its command suggestions", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> ArgumentType<T> make(String type, String name, Object... args) {
        try {
            Class<?>[] parameters = new Class<?>[args.length];
            Arrays.fill(parameters, int.class);
            Method method = Class.forName(ARGUMENTS + type).getMethod(name, parameters);
            return (ArgumentType<T>) method.invoke(null, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This Minecraft version changed its command arguments", e);
        }
    }

    private static boolean exists(String name) {
        try {
            Class.forName(name, false, ServerArguments.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}