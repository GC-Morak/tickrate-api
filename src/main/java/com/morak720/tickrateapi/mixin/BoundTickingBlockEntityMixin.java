package com.morak720.tickrateapi.mixin;

import com.morak720.tickrateapi.data.TickRateArea;
import com.morak720.tickrateapi.util.TickRateAreaUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public class BoundTickingBlockEntityMixin {
    @Shadow @Final LevelChunk this$0;

    @Unique
    private boolean tickrateapi$accelerating;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    public void onTick(CallbackInfo ci) {
        Level level = this$0.getLevel();

        // 1. Isola totalmente o lado do cliente
        if (level.isClientSide() || this.tickrateapi$accelerating) {
            return;
        }

        // Lado do Servidor
        ServerLevel serverLevel = (ServerLevel) level;
        TickingBlockEntity ticker = (TickingBlockEntity) (Object) this;
        BlockPos pos = ticker.getPos();
        ChunkPos chunkPos = ChunkPos.containing(pos);

        TickRateArea area = TickRateAreaUtil.getActiveWorldArea(serverLevel, chunkPos);
        if (area == null) {
            return;
        }

        int ticksToRun = TickRateAreaUtil.localTicksThisServerTick(serverLevel.getServer().getTickCount(), area.getBlockTickRate());
        if (ticksToRun <= 0) {
            ci.cancel(); // Pula o tick de máquinas/fornalhas/etc. nesta rodada
            return;
        }

        if (ticksToRun > 1) {
            this.tickrateapi$accelerating = true;
            try {
                for (int i = 1; i < ticksToRun; i++) {
                    ticker.tick();
                }
            } finally {
                this.tickrateapi$accelerating = false;
            }
        }
    }
}
