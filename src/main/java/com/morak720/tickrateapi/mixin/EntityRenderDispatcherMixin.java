package com.morak720.tickrateapi.mixin;

import com.morak720.tickrateapi.data.CustomTimer;
import com.morak720.tickrateapi.util.TickRateAreaUtil;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @ModifyVariable(method = "extractEntity", at = @At("HEAD"), argsOnly = true)
    private float tickrateapi$modifyPartialTicks(float partialTicks, Entity entity) {
        CustomTimer timer = TickRateAreaUtil.getClientTimer(entity.getUUID());
        if (timer != null) {
            return timer.getLivePartialTick(Util.getMillis());
        }
        return partialTicks;
    }
}
