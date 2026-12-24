package net.kinggregv.nologoff.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.kinggregv.nologoff.StandIns;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(PlayerList.class)
public class PlayerListMixin {
	@Shadow @Final private MinecraftServer server;
	@Shadow @Final private List<ServerPlayer> players;

	/** Chat only says that the player left, not that they joined again right after. */
	@WrapWithCondition(method = "placeNewPlayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean nologoff$announceJoin(PlayerList list, Component message, boolean overlay,
			Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
		return !StandIns.isStandIn(player);
	}

	@Inject(method = "placeNewPlayer", at = @At("TAIL"))
	private void nologoff$onJoin(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
		StandIns.onJoin(this.server, player);
	}

	/** Without this a server full of stand-ins would turn away everyone, even the people they stand in for. */
	@ModifyExpressionValue(method = "canPlayerLogin", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"))
	private int nologoff$standInsTakeNoSlot(int size) {
		return size - StandIns.count(this.players);
	}
}
