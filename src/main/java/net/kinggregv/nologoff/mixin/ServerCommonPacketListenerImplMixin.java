package net.kinggregv.nologoff.mixin;

import net.kinggregv.nologoff.ServerDisconnect;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Remembers why the server disconnects someone. The game closes the connection on another thread and
 * sometimes only reports "Disconnected" for a kick, the same as when a player quits.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public class ServerCommonPacketListenerImplMixin implements ServerDisconnect {
	@Unique private Component nologoff$reason;

	@Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
	private void nologoff$rememberReason(DisconnectionDetails details, CallbackInfo ci) {
		if (this.nologoff$reason == null) this.nologoff$reason = details.reason();
	}

	@Override
	public Component nologoff$reason() {
		return this.nologoff$reason;
	}
}
