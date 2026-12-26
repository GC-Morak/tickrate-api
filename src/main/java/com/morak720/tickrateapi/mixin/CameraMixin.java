package com.morak720.tickrateapi.mixin;

import com.morak720.tickrateapi.data.CustomTimer;
import com.morak720.tickrateapi.util.TickRateAreaUtil;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public class CameraMixin {

    @Shadow
    private Entity entity;

    @Inject(method = "getCameraEntityPartialTicks", at = @At("RETURN"), cancellable = true)
    private void tickrateapi$modifyPartialTicks(DeltaTracker deltaTracker, CallbackInfoReturnable<Float> cir) {
        if (this.entity != null) {
            CustomTimer timer = TickRateAreaUtil.getClientTimer(this.entity.getUUID());
            if (timer != null) {
                cir.setReturnValue(timer.getLivePartialTick(Util.getMillis()));
            }
        }
    }
}
