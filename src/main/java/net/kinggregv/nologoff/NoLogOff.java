package net.kinggregv.nologoff;

import carpet.CarpetExtension;
import carpet.CarpetServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public class NoLogOff implements ModInitializer, CarpetExtension {
	public static final Logger LOGGER = LoggerFactory.getLogger("nologoff");

	@Override
	public void onInitialize() {
		CarpetServer.manageExtension(this);
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> KeyCommands.register(dispatcher));
		ServerLifecycleEvents.SERVER_STARTED.register(Keys::onServerStarted);
		ServerLifecycleEvents.SERVER_STARTED.register(StandIns::onServerStarted);
		ServerTickEvents.END_SERVER_TICK.register(Keys::tick);
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) StandIns.onDeath(player);
		});
	}

	@Override
	public void onGameStarted() {
		CarpetServer.settingsManager.parseSettingsClass(NoLogOffSettings.class);
	}

	@Override
	public Map<String, String> canHasTranslations(String lang) {
		return Map.of(
				"carpet.rule.noLogOff.desc", "When a player logs off, a simulated player takes their place until they come back",
				"carpet.rule.noLogOff.extra.0", "Players who get kicked or banned are not replaced");
	}
}
