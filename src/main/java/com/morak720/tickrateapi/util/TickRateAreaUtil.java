package com.morak720.tickrateapi.util;

import com.morak720.tickrateapi.data.CustomTimer;
import com.morak720.tickrateapi.data.TickRateArea;
import com.morak720.tickrateapi.data.TickRateSavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class TickRateAreaUtil {
    private static final Map<UUID, CustomTimer> SERVER_TIMERS = new HashMap<>();
    private static final Map<UUID, CustomTimer> CLIENT_TIMERS = new HashMap<>();

    public static TickRateArea getActiveAreaForEntity(Entity entity) {
        if (entity.level().isClientSide()) {
            return null;
        }

        ServerLevel level = (ServerLevel) entity.level();
        ChunkPos entityChunk = entity.chunkPosition();
        boolean player = entity instanceof Player;

        for (TickRateArea area : TickRateSavedData.get(level).getAreas()) {
            if (!area.containsChunk(entityChunk.x(), entityChunk.z())) {
                continue;
            }
            if (area.isEntitySelectorArea()) {
                if (TickRateSelectorMatcher.matches(level, area, entity)) {
                    return area;
                }
                continue;
            }
            if (player ? area.affectsPlayers() : area.affectsWorld()) {
                return area;
            }
        }
        return null;
    }

    public static TickRateArea getActiveWorldArea(ServerLevel level, ChunkPos chunkPos) {
        TickRateArea blockArea = null;
        TickRateArea worldArea = null;

        for (TickRateArea area : TickRateSavedData.get(level).getAreas()) {
            if (!area.containsChunk(chunkPos.x(), chunkPos.z()) || !area.affectsBlocks()) {
                continue;
            }
            if (area.getTargetType() == TickRateArea.TargetType.BLOCK) {
                if (blockArea == null) {
                    blockArea = area;
                }
            } else if (worldArea == null) {
                worldArea = area;
            }
        }

        return blockArea != null ? blockArea : worldArea;
    }

    public static int localTicksThisServerTick(long tickCount, int targetTickRate) {
        if (targetTickRate <= 0) {
            return 0;
        }
        long previous = Math.floorDiv((tickCount - 1L) * (long) targetTickRate, TickRateArea.VANILLA_TICK_RATE);
        long current = Math.floorDiv(tickCount * (long) targetTickRate, TickRateArea.VANILLA_TICK_RATE);
        return (int) Math.max(0L, current - previous);
    }

    public static int maxTicksPerCall(float targetTickRate) {
        int expected = Math.max(1, (int) Math.ceil(targetTickRate / (float) TickRateArea.VANILLA_TICK_RATE));
        return Math.max(10, expected * 2);
    }

    public static Map<UUID, CustomTimer> getServerTimers() {
        return SERVER_TIMERS;
    }

    public static Map<UUID, CustomTimer> getClientTimers() {
        return CLIENT_TIMERS;
    }

    public static CustomTimer getServerTimer(UUID uuid) {
        return SERVER_TIMERS.get(uuid);
    }

    public static CustomTimer getClientTimer(UUID uuid) {
        return CLIENT_TIMERS.get(uuid);
    }

    public static void putServerTimer(UUID uuid, CustomTimer timer) {
        SERVER_TIMERS.put(uuid, timer);
    }

    public static void putClientTimer(UUID uuid, CustomTimer timer) {
        CLIENT_TIMERS.put(uuid, timer);
    }

    public static void removeServerTimer(UUID uuid) {
        SERVER_TIMERS.remove(uuid);
    }

    public static void removeClientTimer(UUID uuid) {
        CLIENT_TIMERS.remove(uuid);
    }
}
