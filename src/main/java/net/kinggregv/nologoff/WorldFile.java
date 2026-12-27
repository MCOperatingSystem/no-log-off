package net.kinggregv.nologoff;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A JSON file in the world folder. */
record WorldFile<T>(String name, Codec<T> codec, T empty) {
	private Path path(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve(this.name);
	}

	T load(MinecraftServer server) {
		Path file = path(server);
		if (!Files.exists(file)) return this.empty;
		try {
			JsonElement json = JsonParser.parseString(Files.readString(file));
			return this.codec.parse(JsonOps.INSTANCE, json).getOrThrow();
		} catch (IOException | RuntimeException e) {
			NoLogOff.LOGGER.error("Could not read {}", file, e);
			return this.empty;
		}
	}

	void save(MinecraftServer server, T value) {
		Path file = path(server);
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			JsonElement json = this.codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
			Files.writeString(temp, json.toString());
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | RuntimeException e) {
			NoLogOff.LOGGER.error("Could not write {}", file, e);
		}
	}
}
