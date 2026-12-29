package com.morak720.tickrateapi.util;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.morak720.tickrateapi.data.TickRateArea;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class TickRateSelectorMatcher {
    private static final Map<ServerLevel, LevelCache> CACHES = new IdentityHashMap<>();

    private TickRateSelectorMatcher() {}

    public static boolean matches(ServerLevel level, TickRateArea area, Entity entity) {
        if (!area.isEntitySelectorArea() || area.getSelector().isBlank()) {
            return false;
        }
        return getMatches(level, area).contains(entity.getUUID());
    }

    public static EntitySelector parse(String selector) throws CommandSyntaxException {
        return new EntitySelectorParser(new StringReader(selector), true).parse();
    }

    private static Set<UUID> getMatches(ServerLevel level, TickRateArea area) {
        LevelCache cache = CACHES.computeIfAbsent(level, unused -> new LevelCache());
        long tick = level.getServer().getTickCount();
        if (cache.tick != tick) {
            cache.tick = tick;
            cache.matches.clear();
        }

        Set<UUID> cached = cache.matches.get(area);
        if (cached != null) {
            return cached;
        }

        Set<UUID> resolved = resolve(level, area);
        cache.matches.put(area, resolved);
        return resolved;
    }

    private static Set<UUID> resolve(ServerLevel level, TickRateArea area) {
        try {
            EntitySelector selector = parse(area.getSelector());
            CommandSourceStack source = level.getServer()
                    .createCommandSourceStack()
                    .withLevel(level)
                    .withPosition(areaCenter(area))
                    .withSuppressedOutput();

            Set<UUID> matches = new HashSet<>();
            for (Entity entity : selector.findEntities(source)) {
                matches.add(entity.getUUID());
            }
            return matches;
        } catch (CommandSyntaxException ignored) {
            return Collections.emptySet();
        }
    }

    private static Vec3 areaCenter(TickRateArea area) {
        return new Vec3(area.getChunkX() * 16 + 8.0, 0.0, area.getChunkZ() * 16 + 8.0);
    }

    public static void invalidate(ServerLevel level) {
        CACHES.remove(level);
    }

    public static void invalidateAll() {
        CACHES.clear();
    }

    private static final class LevelCache {
        private long tick = Long.MIN_VALUE;
        private final Map<TickRateArea, Set<UUID>> matches = new HashMap<>();
    }
}
