package net.kinggregv.nologoff.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.kinggregv.nologoff.ServerDisconnect;
import net.kinggregv.nologoff.StandIns;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin extends ServerCommonPacketListenerImpl {
	@Shadow public ServerPlayer player;
	@Unique private boolean nologoff$announceLeave = true;

	private ServerGamePacketListenerImplMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
		super(server, connection, cookie);
	}

	@Inject(method = "onDisconnect", at = @At("HEAD"), cancellable = true)
	private void nologoff$beforeLeave(DisconnectionDetails details, CallbackInfo ci) {
		if (!StandIns.isStandIn(this.player)) return;
		if (this.server.getPlayerList().getPlayer(this.player.getUUID()) != this.player) {
			// Carpet removes a dying simulated player a tick later; by then its owner may have taken over
			ci.cancel();
			return;
		}
		this.nologoff$announceLeave = StandIns.beforeStandInLeaves(this.player, this.nologoff$reason(details));
	}

	@WrapWithCondition(method = "removePlayerFromWorld", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private boolean nologoff$announceLeave(PlayerList list, Component message, boolean overlay) {
		return this.nologoff$announceLeave;
	}

	@Inject(method = "onDisconnect", at = @At("TAIL"))
	private void nologoff$afterLeave(DisconnectionDetails details, CallbackInfo ci) {
		StandIns.afterLeave(this.server, this.player, this.nologoff$reason(details));
	}

	@Unique
	private Component nologoff$reason(DisconnectionDetails details) {
		Component fromServer = ((ServerDisconnect) this).nologoff$reason();
		return fromServer != null ? fromServer : details.reason();
	}
}
