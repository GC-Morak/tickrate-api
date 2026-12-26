package com.morak720.tickrateapi.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;

public class TickRateArea {
    public enum TargetType {
        WORLD,
        PLAYER,
        ALL
    }

    public static final Codec<TickRateArea> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("ChunkX").forGetter(TickRateArea::getChunkX),
            Codec.INT.fieldOf("ChunkZ").forGetter(TickRateArea::getChunkZ),
            Codec.INT.fieldOf("Radius").forGetter(TickRateArea::getRadius),
            Codec.INT.fieldOf("TargetTickRate").forGetter(TickRateArea::getTargetTickRate),
            UUIDUtil.CODEC.fieldOf("CreatorUuid").forGetter(TickRateArea::getCreatorUuid),
            Codec.BOOL.fieldOf("ToggleOnLeave").forGetter(TickRateArea::isToggleOnLeave),
            Codec.STRING.optionalFieldOf("TargetType", TargetType.WORLD.name()).forGetter(area -> area.getTargetType().name())
    ).apply(instance, TickRateArea::fromCodec));

    private final int chunkX;
    private final int chunkZ;
    private final int radius;
    private final int targetTickRate;
    private final UUID creatorUuid;
    private final boolean toggleOnLeave;
    private final TargetType targetType;

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave) {
        this(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, TargetType.WORLD);
    }

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, TargetType targetType) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.radius = radius;
        this.targetTickRate = targetTickRate;
        this.creatorUuid = creatorUuid;
        this.toggleOnLeave = toggleOnLeave;
        this.targetType = targetType;
    }

    private static TickRateArea fromCodec(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, String targetTypeName) {
        TargetType targetType = TargetType.WORLD;
        try {
            targetType = TargetType.valueOf(targetTypeName);
        } catch (IllegalArgumentException ignored) {
            targetType = TargetType.WORLD;
        }
        return new TickRateArea(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, targetType);
    }

    public int getChunkX() {
        return chunkX;
    }

    public int getChunkZ() {
        return chunkZ;
    }

    public int getRadius() {
        return radius;
    }

    public int getTargetTickRate() {
        return targetTickRate;
    }

    public UUID getCreatorUuid() {
        return creatorUuid;
    }

    public boolean isToggleOnLeave() {
        return toggleOnLeave;
    }

    public TargetType getTargetType() {
        return targetType;
    }
}
