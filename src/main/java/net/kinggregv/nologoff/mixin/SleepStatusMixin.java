package net.kinggregv.nologoff.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.kinggregv.nologoff.StandIns;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Stand-ins don't go to bed, so they aren't counted when the others want to skip the night. */
@Mixin(SleepStatus.class)
public class SleepStatusMixin {
	@WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isSpectator()Z"))
	private boolean nologoff$ignoreStandIns(ServerPlayer player, Operation<Boolean> original) {
		return StandIns.isStandIn(player) || original.call(player);
	}
}
