package com.morak720.tickrateapi.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TickRateSavedData extends SavedData {
    public static final Codec<TickRateSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            TickRateArea.CODEC.listOf().optionalFieldOf("Areas", List.of()).forGetter(data -> data.areas)
    ).apply(instance, TickRateSavedData::new));

    public static final SavedDataType<TickRateSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("tickrateapi", "areas"),
            TickRateSavedData::new,
            CODEC
    );

    private final List<TickRateArea> areas = new ArrayList<>();

    public TickRateSavedData() {}

    public TickRateSavedData(List<TickRateArea> areas) {
        this.areas.addAll(areas);
    }

    public void addArea(TickRateArea area) {
        this.areas.add(area);
        this.setDirty();
    }

    public void removeArea(TickRateArea area) {
        this.areas.remove(area);
        this.setDirty();
    }

    public void replaceArea(int index, TickRateArea area) {
        this.areas.set(index, area);
        this.setDirty();
    }

    public int removeAreasByCreator(UUID creatorUuid) {
        int before = this.areas.size();
        this.areas.removeIf(area -> area.getCreatorUuid().equals(creatorUuid));
        int removed = before - this.areas.size();
        if (removed > 0) {
            this.setDirty();
        }
        return removed;
    }

    public void clearAreas() {
        this.areas.clear();
        this.setDirty();
    }

    public List<TickRateArea> getAreas() {
        return areas;
    }

    public static TickRateSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }
}
