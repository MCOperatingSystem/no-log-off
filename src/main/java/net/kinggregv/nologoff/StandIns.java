package net.kinggregv.nologoff;

import carpet.fakes.ServerPlayerInterface;
import carpet.patches.EntityPlayerMPFake;
import carpet.patches.FakeClientConnection;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The simulated players standing in for people who logged off.
 *
 * <p>{@link #present} is everyone whose body is in the world: real players and stand-ins, but not
 * bots someone spawned with /player. It is saved in the world folder on every change, so everyone
 * gets a stand-in again when the server starts, even after a crash.
 */
public final class StandIns {
	private static final Codec<List<GameProfile>> FILE_CODEC = ExtraCodecs.STORED_GAME_PROFILE.codec().listOf();

	private static final Map<UUID, GameProfile> present = new LinkedHashMap<>();
	/** Players whose stand-in just made room for them, but who aren't in the world yet. */
	private static final Set<UUID> returning = new HashSet<>();
	/** Stand-ins that died this tick and are about to be removed. */
	private static final Set<UUID> died = new HashSet<>();

	private StandIns() {
	}

	public static boolean isStandIn(ServerPlayer player) {
		return player instanceof EntityPlayerMPFake && present.containsKey(player.getUUID());
	}

	/** Whether the player left by themselves (quit, crashed, timed out, idle) and wasn't kicked or banned. */
	private static boolean loggedOff(Component reason) {
		String key = key(reason);
		if (key.startsWith("disconnect.")) return true;
		return key.startsWith("multiplayer.disconnect.") && switch (key.substring("multiplayer.disconnect.".length())) {
			case "kicked", "banned", "banned.reason", "ip_banned", "banned_ip.reason", "not_whitelisted",
					"duplicate_login", "server_shutdown" -> false;
			default -> true;
		};
	}

	/** Whether an admin or a mod removed the player. */
	public static boolean isKick(Component reason) {
		return !loggedOff(reason) && switch (key(reason)) {
			// a stand-in doesn't need to be on the whitelist, and stays in the world when the server stops
			case "multiplayer.disconnect.not_whitelisted", "multiplayer.disconnect.duplicate_login",
					"multiplayer.disconnect.server_shutdown" -> false;
			default -> true;
		};
	}

	/** The translation key of the reason. Kicks with a reason typed by an admin have none. */
	private static String key(Component reason) {
		return reason.getContents() instanceof TranslatableContents text ? text.getKey() : "";
	}

	public static boolean isDuplicateLogin(DisconnectionDetails details) {
		return key(details.reason()).equals("multiplayer.disconnect.duplicate_login");
	}

	// ---- events ------------------------------------------------------------

	static void onServerStarted(MinecraftServer server) {
		present.clear();
		returning.clear();
		died.clear();
		List<GameProfile> saved = load(server);
		if (!NoLogOffSettings.noLogOff) saved = List.of();
		for (GameProfile profile : saved) {
			if (server.getPlayerList().getBans().isBanned(new NameAndId(profile))) continue;
			present.put(profile.id(), profile);
			if (!spawn(server, profile, null)) present.remove(profile.id());
		}
		save(server);
	}

	public static void onJoin(MinecraftServer server, ServerPlayer player) {
		if (player instanceof EntityPlayerMPFake) return;
		returning.remove(player.getUUID());
		present.put(player.getUUID(), player.getGameProfile());
		save(server);
	}

	static void onDeath(ServerPlayer player) {
		if (isStandIn(player)) died.add(player.getUUID());
	}

	/**
	 * Called before a stand-in is removed and its player data saved.
	 *
	 * @return whether to announce that it left
	 */
	public static boolean beforeStandInLeaves(ServerPlayer standIn, DisconnectionDetails details) {
		if (died.remove(standIn.getUUID())) {
			// Carpet heals dying simulated players. Saved as dead, the player gets the death screen
			// when they come back and respawns as usual, instead of standing where they died.
			standIn.setHealth(0);
			return false;
		}
		return !isDuplicateLogin(details);
	}

	public static void afterLeave(MinecraftServer server, ServerPlayer player, DisconnectionDetails details) {
		UUID id = player.getUUID();
		if (!present.containsKey(id) || key(details.reason()).equals("multiplayer.disconnect.server_shutdown")) return;

		if (player instanceof EntityPlayerMPFake) {
			if (isDuplicateLogin(details) && !player.isDeadOrDying()) {
				returning.add(id);
				return;
			}
		} else if (NoLogOffSettings.noLogOff && loggedOff(details.reason()) && server.isRunning()
				&& spawn(server, player.getGameProfile(), player)) {
			return;
		}
		present.remove(id);
		save(server);
	}

	/** The connection of someone who was still joining closed: their stand-in goes back. */
	public static void onJoinAborted(MinecraftServer server, GameProfile profile) {
		if (!returning.remove(profile.id()) || !server.isRunning()) return;
		if (server.getPlayerList().getPlayer(profile.id()) != null) return;
		if (server.getPlayerList().getBans().isBanned(new NameAndId(profile)) || !spawn(server, profile, null)) {
			present.remove(profile.id());
			save(server);
		}
	}

	/** Stand-ins among the online players, which don't take up a slot on the server. */
	public static int count(List<ServerPlayer> players) {
		return (int) players.stream().filter(StandIns::isStandIn).count();
	}

	// ---- spawning ----------------------------------------------------------

	/**
	 * Puts a simulated player where the player's saved data says they are, the way the game places
	 * a joining player.
	 *
	 * @param old the player who just left, or null when the server starts
	 */
	private static boolean spawn(MinecraftServer server, GameProfile profile, ServerPlayer old) {
		PlayerList playerList = server.getPlayerList();
		if (old != null && (old.isDeadOrDying() || old.isSpectator())) return false;
		if (playerList.getPlayer(profile.id()) != null) return false;

		try (ProblemReporter.ScopedCollector problems = new ProblemReporter.ScopedCollector(NoLogOff.LOGGER)) {
			Optional<ValueInput> saved = playerList.loadPlayerData(new NameAndId(profile))
					.map(tag -> TagValueInput.create(problems, server.registryAccess(), tag));
			if (saved.isEmpty()) return false;
			ValueInput data = saved.get();
			ServerPlayer.SavedPosition at = data.read(ServerPlayer.SavedPosition.MAP_CODEC).orElse(ServerPlayer.SavedPosition.EMPTY);
			ServerLevel level = at.dimension().map(server::getLevel).orElse(null);
			if (level == null || at.position().isEmpty()) return false;
			Vec3 pos = at.position().get();
			Vec2 rotation = at.rotation().orElse(Vec2.ZERO);

			ClientInformation options = old != null ? old.clientInformation() : ClientInformation.createDefault();
			EntityPlayerMPFake standIn = EntityPlayerMPFake.respawnFake(server, level, profile, options);
			standIn.load(data);
			if (standIn.isDeadOrDying() || standIn.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) return false;
			standIn.isAShadow = true;
			standIn.snapTo(pos, rotation.x, rotation.y);

			// after a restart nothing is loaded yet, and a player in unloaded chunks falls through the ground
			int chunkX = standIn.getBlockX() >> 4;
			int chunkZ = standIn.getBlockZ() >> 4;
			for (int x = -1; x <= 1; x++) {
				for (int z = -1; z <= 1; z++) level.getChunk(chunkX + x, chunkZ + z);
			}

			playerList.placeNewPlayer(new FakeClientConnection(PacketFlow.SERVERBOUND), standIn,
					CommonListenerCookie.createInitial(profile, false));
			standIn.loadAndSpawnEnderPearls(data);
			standIn.loadAndSpawnParentVehicle(data);
			// players can't be hurt while their game is loading; logging off is no escape from a fight
			standIn.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
			if (old != null) {
				// keeps doing what "/player NAME use continuous" and the like told the player to do
				((ServerPlayerInterface) standIn).getActionPack().copyFrom(((ServerPlayerInterface) old).getActionPack());
			}
			NoLogOff.LOGGER.info("A simulated player is standing in for {}", profile.name());
			return true;
		}
	}

	// ---- saving ------------------------------------------------------------

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("no-log-off.json");
	}

	private static List<GameProfile> load(MinecraftServer server) {
		Path file = file(server);
		if (!Files.exists(file)) return List.of();
		try {
			JsonElement json = JsonParser.parseString(Files.readString(file));
			return FILE_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
		} catch (IOException | RuntimeException e) {
			NoLogOff.LOGGER.error("Could not read {}", file, e);
			return List.of();
		}
	}

	private static void save(MinecraftServer server) {
		Path file = file(server);
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			JsonElement json = FILE_CODEC.encodeStart(JsonOps.INSTANCE, List.copyOf(present.values())).getOrThrow();
			Files.writeString(temp, json.toString());
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			NoLogOff.LOGGER.error("Could not write {}", file, e);
		}
	}
}
