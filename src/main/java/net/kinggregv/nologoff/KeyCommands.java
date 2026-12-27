package net.kinggregv.nologoff;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.TimeArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * What a player's stand-in does once they log off. Every player can use these for themselves.
 *
 * <pre>
 * /walk forward|back|left|right|stop
 * /key hold KEY
 * /key press KEY TIME    pressed for TIME, not pressed for TIME, and again
 * /key release KEY
 * /key clear
 * /key [list]
 * </pre>
 */
final class KeyCommands {
	private static final Map<String, Key> NAMES = new LinkedHashMap<>();
	private static final Map<String, Key> DIRECTIONS = new LinkedHashMap<>();

	static {
		for (Key key : Key.values()) NAMES.put(key.getSerializedName(), key);
		// walking left and right are A and D, or /walk
		NAMES.put("left", Key.LEFT_CLICK);
		NAMES.put("right", Key.RIGHT_CLICK);

		DIRECTIONS.put("forward", Key.W);
		DIRECTIONS.put("back", Key.S);
		DIRECTIONS.put("left", Key.A);
		DIRECTIONS.put("right", Key.D);
	}

	private KeyCommands() {
	}

	static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		LiteralArgumentBuilder<CommandSourceStack> walk = literal("walk")
				.then(literal("stop").executes(c -> change(c, keys -> keys.keySet().removeIf(Key::walks))));
		DIRECTIONS.forEach((name, key) -> walk.then(literal(name).executes(c -> change(c, keys -> {
			keys.keySet().removeIf(Key::walks);
			keys.put(key, Keys.HOLD);
		}))));
		dispatcher.register(walk);

		LiteralArgumentBuilder<CommandSourceStack> hold = literal("hold");
		LiteralArgumentBuilder<CommandSourceStack> press = literal("press");
		LiteralArgumentBuilder<CommandSourceStack> release = literal("release");
		NAMES.forEach((name, key) -> {
			hold.then(literal(name).executes(c -> change(c, keys -> keys.put(key, Keys.HOLD))));
			press.then(literal(name).then(argument("time", TimeArgument.time(1)).executes(c -> {
				int time = c.getArgument("time", Integer.class);
				return change(c, keys -> keys.put(key, time));
			})));
			release.then(literal(name).executes(c -> change(c, keys -> keys.remove(key))));
		});
		dispatcher.register(literal("key")
				.executes(KeyCommands::list)
				.then(literal("list").executes(KeyCommands::list))
				.then(literal("clear").executes(c -> change(c, Map::clear)))
				.then(hold).then(press).then(release));
	}

	private static int change(CommandContext<CommandSourceStack> context, Consumer<Map<Key, Integer>> change) throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();
		Map<Key, Integer> keys = new EnumMap<>(Key.class);
		keys.putAll(Keys.get(player));
		change.accept(keys);
		Keys.set(context.getSource().getServer(), player, keys);
		return list(context);
	}

	private static int list(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		Map<Key, Integer> keys = Keys.get(context.getSource().getPlayerOrException());
		context.getSource().sendSuccess(() -> describe(keys), false);
		return keys.size();
	}

	/** Everything the stand-in will do, also shown when the player joins so nobody forgets about it. */
	static Component describe(Map<Key, Integer> keys) {
		if (keys.isEmpty()) return Component.literal("When you log off, your player will stand still.");
		MutableComponent text = Component.literal("When you log off, your player will:");
		keys.forEach((key, time) -> text.append(Component.literal("\n- " + (time <= Keys.HOLD
				? "hold " + key.label()
				: "press " + key.label() + " for " + seconds(time) + ", then let go for " + seconds(time) + ", and repeat"))
				.withStyle(ChatFormatting.GRAY)));
		return text;
	}

	private static String seconds(int ticks) {
		return ticks % 20 == 0 ? ticks / 20 + "s" : ticks / 20.0 + "s";
	}
}
