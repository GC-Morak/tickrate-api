package com.morak720.tickrateapi.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.UUID;

public class TickRateArea {
    public static final int MIN_TICK_RATE = 1;
    public static final int MAX_TICK_RATE = 2000;
    public static final int VANILLA_TICK_RATE = 20;

    public enum TargetType {
        BLOCK,
        WORLD,
        PLAYER,
        ALL,
        ENTITY
    }

    public static final Codec<TickRateArea> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("ChunkX").forGetter(TickRateArea::getChunkX),
            Codec.INT.fieldOf("ChunkZ").forGetter(TickRateArea::getChunkZ),
            Codec.INT.fieldOf("Radius").forGetter(TickRateArea::getRadius),
            Codec.INT.fieldOf("TargetTickRate").forGetter(TickRateArea::getTargetTickRate),
            UUIDUtil.CODEC.fieldOf("CreatorUuid").forGetter(TickRateArea::getCreatorUuid),
            Codec.BOOL.fieldOf("ToggleOnLeave").forGetter(TickRateArea::isToggleOnLeave),
            Codec.STRING.optionalFieldOf("TargetType", TargetType.WORLD.name()).forGetter(area -> area.getTargetType().name()),
            Codec.STRING.optionalFieldOf("Selector", "").forGetter(TickRateArea::getSelector),
            Codec.INT.optionalFieldOf("BlockTickRate").forGetter(area -> java.util.Optional.of(area.getBlockTickRate()))
    ).apply(instance, TickRateArea::fromCodec));

    private final int chunkX;
    private final int chunkZ;
    private final int radius;
    private final int targetTickRate;
    private final UUID creatorUuid;
    private final boolean toggleOnLeave;
    private final TargetType targetType;
    private final String selector;
    private final int blockTickRate;

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave) {
        this(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, TargetType.WORLD, "");
    }

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, TargetType targetType) {
        this(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, targetType, "");
    }

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, TargetType targetType, String selector) {
        this(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, targetType, selector, targetTickRate);
    }

    public TickRateArea(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, TargetType targetType, String selector, int blockTickRate) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.radius = radius;
        this.targetTickRate = targetTickRate;
        this.creatorUuid = creatorUuid;
        this.toggleOnLeave = toggleOnLeave;
        this.targetType = targetType;
        this.selector = selector == null ? "" : selector;
        this.blockTickRate = blockTickRate;
    }

    private static TickRateArea fromCodec(int chunkX, int chunkZ, int radius, int targetTickRate, UUID creatorUuid, boolean toggleOnLeave, String targetTypeName, String selector, java.util.Optional<Integer> blockTickRate) {
        TargetType targetType = TargetType.WORLD;
        try {
            targetType = TargetType.valueOf(targetTypeName);
        } catch (IllegalArgumentException ignored) {
            targetType = TargetType.WORLD;
        }
        return new TickRateArea(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, targetType, selector, blockTickRate.orElse(targetTickRate));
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

    public int getBlockTickRate() {
        return blockTickRate;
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

    public String getSelector() {
        return selector;
    }

    public boolean containsChunk(int chunkX, int chunkZ) {
        return Math.abs(chunkX - this.chunkX) <= radius && Math.abs(chunkZ - this.chunkZ) <= radius;
    }

    public boolean affectsPlayers() {
        return targetType == TargetType.PLAYER || targetType == TargetType.ALL;
    }

    public boolean affectsWorld() {
        return targetType == TargetType.WORLD || targetType == TargetType.ALL;
    }

    public boolean affectsBlocks() {
        return targetType == TargetType.BLOCK || targetType == TargetType.WORLD || targetType == TargetType.ALL;
    }

    public boolean isEntitySelectorArea() {
        return targetType == TargetType.ENTITY;
    }

    public TickRateArea withTickRate(int newTickRate) {
        int newBlockTickRate = blockTickRate;
        if (targetType == TargetType.BLOCK || (affectsBlocks() && blockTickRate == targetTickRate)) {
            newBlockTickRate = newTickRate;
        }
        return new TickRateArea(chunkX, chunkZ, radius, newTickRate, creatorUuid, toggleOnLeave, targetType, selector, newBlockTickRate);
    }

    public TickRateArea withBlockTickRate(int newBlockTickRate) {
        if (targetType == TargetType.BLOCK) {
            return withTickRate(newBlockTickRate);
        }
        return new TickRateArea(chunkX, chunkZ, radius, targetTickRate, creatorUuid, toggleOnLeave, targetType, selector, newBlockTickRate);
    }
}
