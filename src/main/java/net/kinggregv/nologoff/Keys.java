package net.kinggregv.nologoff;

import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import com.mojang.serialization.Codec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What players want their stand-in to press, set with /key and /walk. It stays set until the player
 * changes it.
 */
public final class Keys {
	/** Instead of a number of ticks: the key is held the whole time. */
	public static final int HOLD = 0;

	private static final WorldFile<Map<UUID, Map<Key, Integer>>> FILE = new WorldFile<>("no-log-off-keys.json",
			Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.unboundedMap(Key.CODEC, Codec.INT)), Map.of());

	/** For each player the keys, and for how many ticks each is pressed and then not pressed, or {@link #HOLD}. */
	private static final Map<UUID, Map<Key, Integer>> wanted = new HashMap<>();
	private static final Map<UUID, Presser> pressers = new HashMap<>();

	private Keys() {
	}

	static void onServerStarted(MinecraftServer server) {
		wanted.clear();
		pressers.clear();
		FILE.load(server).forEach((id, keys) -> {
			if (!keys.isEmpty()) wanted.put(id, new EnumMap<>(keys));
		});
	}

	public static Map<Key, Integer> get(ServerPlayer player) {
		return wanted.getOrDefault(player.getUUID(), Map.of());
	}

	public static void set(MinecraftServer server, ServerPlayer player, Map<Key, Integer> keys) {
		if (keys.isEmpty()) wanted.remove(player.getUUID());
		else wanted.put(player.getUUID(), new EnumMap<>(keys));
		FILE.save(server, wanted);
	}

	static void tick(MinecraftServer server) {
		pressers.values().removeIf(presser -> server.getPlayerList().getPlayer(presser.player.getUUID()) != presser.player);
		if (wanted.isEmpty()) return;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			Map<Key, Integer> keys = wanted.get(player.getUUID());
			if (keys == null || !player.isAlive() || !StandIns.isStandIn(player)) continue;
			pressers.computeIfAbsent(player.getUUID(), id -> new Presser(player)).tick(keys);
		}
	}

	/** Presses the keys of one stand-in. */
	private static final class Presser {
		private final ServerPlayer player;
		private final EntityPlayerActionPack actions;
		private final Set<Key> down = EnumSet.noneOf(Key.class);
		private int ticks;
		private boolean justClicked;

		private Presser(ServerPlayer player) {
			this.player = player;
			this.actions = ((ServerPlayerInterface) player).getActionPack();
		}

		private void tick(Map<Key, Integer> keys) {
			if (this.justClicked) {
				// Carpet's held left click only mines; the click before it is what hits mobs
				this.justClicked = false;
				if (this.down.contains(Key.LEFT_CLICK)) this.actions.start(ActionType.ATTACK, Action.continuous());
			}
			boolean walkingChanged = false;
			for (Map.Entry<Key, Integer> entry : keys.entrySet()) {
				Key key = entry.getKey();
				int time = entry.getValue();
				boolean press = time <= HOLD || this.ticks / time % 2 == 0;
				if (press == this.down.contains(key)) continue;
				if (press) this.down.add(key);
				else this.down.remove(key);
				if (key.walks()) walkingChanged = true;
				else change(key, press);
			}
			if (walkingChanged) {
				this.actions.setForward(direction(Key.W, Key.S));
				this.actions.setStrafing(direction(Key.A, Key.D));
			}
			if (this.down.contains(Key.CTRL) && !this.down.contains(Key.SHIFT) && !this.player.isSprinting()) {
				this.actions.setSprinting(true); // hitting something stops a sprint
			}
			this.ticks++;
		}

		private float direction(Key plus, Key minus) {
			return (this.down.contains(plus) ? 1 : 0) - (this.down.contains(minus) ? 1 : 0);
		}

		private void change(Key key, boolean press) {
			switch (key) {
				case SHIFT -> this.actions.setSneaking(press);
				case CTRL -> {
					if (!press) this.actions.setSprinting(false);
				}
				case SPACE -> this.actions.start(ActionType.JUMP, press ? Action.continuous() : null);
				case RIGHT_CLICK -> this.actions.start(ActionType.USE, press ? Action.continuous() : null);
				case LEFT_CLICK -> {
					this.actions.start(ActionType.ATTACK, press ? Action.once() : null);
					this.justClicked = press;
				}
				default -> throw new IllegalArgumentException(key.name());
			}
		}
	}
}
