package net.kinggregv.nologoff.mixin;

import carpet.patches.EntityPlayerMPFake;
import carpet.patches.NetHandlerPlayServerFake;
import net.kinggregv.nologoff.StandIns;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before 26.4.1, Carpet's simulated players ignore kicks and bans. Stand-ins shouldn't. */
@Mixin(NetHandlerPlayServerFake.class)
public abstract class NetHandlerPlayServerFakeMixin extends ServerGamePacketListenerImpl {
	private NetHandlerPlayServerFakeMixin(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
		super(server, connection, player, cookie);
	}

	// Carpet 26.4.1 doesn't have this method, and does it by itself
	@Inject(method = "disconnect(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"), cancellable = true, require = 0)
	private void nologoff$allowKick(Component reason, CallbackInfo ci) {
		if (StandIns.isStandIn(this.player) && StandIns.isKick(reason)) {
			((EntityPlayerMPFake) this.player).kill(reason);
			ci.cancel();
		}
	}
}
