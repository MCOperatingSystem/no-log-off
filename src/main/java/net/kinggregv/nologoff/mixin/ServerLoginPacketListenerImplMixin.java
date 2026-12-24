package net.kinggregv.nologoff.mixin;

import com.mojang.authlib.GameProfile;
import net.kinggregv.nologoff.StandIns;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLoginPacketListenerImpl.class)
public class ServerLoginPacketListenerImplMixin {
	@Shadow @Final private MinecraftServer server;
	@Unique private GameProfile nologoff$profile;

	@Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"))
	private void nologoff$rememberProfile(GameProfile profile, CallbackInfo ci) {
		this.nologoff$profile = profile;
	}

	@Inject(method = "onDisconnect", at = @At("TAIL"))
	private void nologoff$joinAborted(DisconnectionDetails details, CallbackInfo ci) {
		if (this.nologoff$profile != null) StandIns.onJoinAborted(this.server, this.nologoff$profile);
	}
}
