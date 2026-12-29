package com.morak720.tickrateapi.mixin;

import com.morak720.tickrateapi.data.TickRateArea;
import com.morak720.tickrateapi.util.TickRateAreaUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public class ServerLevelMixin {
    @Unique
    private static final ThreadLocal<Boolean> tickrateapi$acceleratingChunk = ThreadLocal.withInitial(() -> false);

    @Inject(method = "tickChunk", at = @At("HEAD"), cancellable = true)
    public void onTickChunk(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (level.isClientSide() || tickrateapi$acceleratingChunk.get()) {
            return;
        }

        TickRateArea area = TickRateAreaUtil.getActiveWorldArea(level, chunk.getPos());
        if (area == null) {
            return;
        }

        int ticksToRun = TickRateAreaUtil.localTicksThisServerTick(level.getServer().getTickCount(), area.getBlockTickRate());
        if (ticksToRun <= 0) {
            ci.cancel(); // Pula os ticks casuais (física, plantações, fluidos)
            return;
        }

        if (ticksToRun > 1) {
            tickrateapi$acceleratingChunk.set(true);
            try {
                for (int i = 1; i < ticksToRun; i++) {
                    level.tickChunk(chunk, randomTickSpeed);
                }
            } finally {
                tickrateapi$acceleratingChunk.set(false);
            }
        }
    }
}
