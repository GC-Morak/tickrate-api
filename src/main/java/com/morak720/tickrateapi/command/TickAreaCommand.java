package com.morak720.tickrateapi.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.morak720.tickrateapi.data.TickRateArea;
import com.morak720.tickrateapi.data.TickRateSavedData;
import com.morak720.tickrateapi.util.TickRateSelectorMatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public class TickAreaCommand {
    private static final SuggestionProvider<CommandSourceStack> TARGET_TYPES =
            (context, builder) -> SharedSuggestionProvider.suggest(new String[]{"block", "world", "entity", "player", "all"}, builder);

    private static final SuggestionProvider<CommandSourceStack> SELECTOR_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(new String[]{
                    "@e", "@e[", "@a", "@a[", "@p", "@n", "@n["
            }, builder);

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("tickrate")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)) // Equivale ao antigo OP nível 2
                        .then(Commands.literal("area")
                                .then(Commands.argument("target_tick_rate", IntegerArgumentType.integer(TickRateArea.MIN_TICK_RATE, TickRateArea.MAX_TICK_RATE))
                                        .then(Commands.argument("chunk_radius", IntegerArgumentType.integer(0))
                                                .executes(context -> executeArea(context, false, "world", ""))
                                                .then(Commands.argument("toggle_on_leave", BoolArgumentType.bool())
                                                        .executes(context -> executeArea(context,
                                                                BoolArgumentType.getBool(context, "toggle_on_leave"),
                                                                "world",
                                                                ""))
                                                        .then(Commands.literal("entity")
                                                                .then(Commands.argument("selector", StringArgumentType.greedyString())
                                                                        .suggests(SELECTOR_SUGGESTIONS)
                                                                        .executes(context -> executeArea(context,
                                                                                BoolArgumentType.getBool(context, "toggle_on_leave"),
                                                                                "entity",
                                                                                StringArgumentType.getString(context, "selector")))))
                                                        .then(Commands.argument("target_type", StringArgumentType.word())
                                                                .suggests(TARGET_TYPES)
                                                                .executes(context -> executeArea(context,
                                                                        BoolArgumentType.getBool(context, "toggle_on_leave"),
                                                                        StringArgumentType.getString(context, "target_type"),
                                                                        "")))))))
                        .then(Commands.literal("edit")
                                .then(Commands.argument("target_tick_rate", IntegerArgumentType.integer(TickRateArea.MIN_TICK_RATE, TickRateArea.MAX_TICK_RATE))
                                        .executes(context -> executeEdit(context, null))
                                        .then(Commands.argument("target_type", StringArgumentType.word())
                                                .suggests(TARGET_TYPES)
                                                .executes(context -> executeEdit(context,
                                                        StringArgumentType.getString(context, "target_type"))))))
                        .then(Commands.literal("clear")
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(TickAreaCommand::executeClear)))
                        .then(Commands.literal("reset")
                                .executes(TickAreaCommand::executeReset)));
    }

    private static int executeArea(CommandContext<CommandSourceStack> context, boolean toggleOnLeave, String targetTypeStr, String selector)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException(); // Lança exceção se não for executado por um Player

        int targetTickRate = IntegerArgumentType.getInteger(context, "target_tick_rate");
        int chunkRadius = IntegerArgumentType.getInteger(context, "chunk_radius");

        ServerLevel level = player.level();
        ChunkPos centerChunk = ChunkPos.containing(player.blockPosition());
        UUID creatorUuid = player.getUUID();

        TickRateArea.TargetType targetType = parseTargetType(targetTypeStr);
        if (targetType == TickRateArea.TargetType.ENTITY) {
            if (selector == null || selector.isBlank()) {
                source.sendFailure(Component.literal("A categoria entity exige um seletor, por exemplo @e[type=minecraft:zombie]."));
                return 0;
            }
            try {
                TickRateSelectorMatcher.parse(selector);
            } catch (CommandSyntaxException e) {
                source.sendFailure(Component.literal("Seletor inválido: " + e.getMessage()));
                return 0;
            }
        } else {
            selector = "";
        }

        // Registra a nova área no banco de dados persistente da dimensão atual
        TickRateSavedData data = TickRateSavedData.get(level);
        TickRateArea area = new TickRateArea(centerChunk.x(), centerChunk.z(), chunkRadius, targetTickRate, creatorUuid,
                toggleOnLeave, targetType, selector);
        data.addArea(area);

        return 1;
    }

    private static int executeEdit(CommandContext<CommandSourceStack> context, String targetTypeStr)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        int targetTickRate = IntegerArgumentType.getInteger(context, "target_tick_rate");
        TickRateArea.TargetType targetType = targetTypeStr == null ? null : parseTargetType(targetTypeStr);

        ServerLevel level = player.level();
        ChunkPos playerChunk = ChunkPos.containing(player.blockPosition());
        TickRateSavedData data = TickRateSavedData.get(level);
        List<TickRateArea> areas = data.getAreas();

        int edited = 0;
        for (int i = 0; i < areas.size(); i++) {
            TickRateArea area = areas.get(i);
            if (!area.containsChunk(playerChunk.x(), playerChunk.z())) {
                continue;
            }
            if (targetType == TickRateArea.TargetType.BLOCK) {
                if (!area.affectsBlocks()) {
                    continue;
                }
                data.replaceArea(i, area.withBlockTickRate(targetTickRate));
                edited++;
                continue;
            }
            if (targetType != null && area.getTargetType() != targetType) {
                continue;
            }
            data.replaceArea(i, area.withTickRate(targetTickRate));
            edited++;
        }

        if (edited == 0) {
            source.sendFailure(Component.literal("Nenhuma área do TickRate cobre este chunk."));
            return 0;
        }

        int editedCount = edited;
        source.sendSuccess(() -> Component.literal("Tickrate atualizado para " + targetTickRate + " em " + editedCount + " área(s)."), true);
        return editedCount;
    }

    private static int executeClear(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        Collection<NameAndId> profiles = GameProfileArgument.getGameProfiles(context, "player");

        int removed = 0;
        for (NameAndId profile : profiles) {
            for (ServerLevel level : source.getServer().getAllLevels()) {
                removed += TickRateSavedData.get(level).removeAreasByCreator(profile.id());
            }
        }

        if (removed == 0) {
            source.sendFailure(Component.literal("Nenhuma área encontrada para o jogador informado."));
            return 0;
        }

        int removedCount = removed;
        source.sendSuccess(() -> Component.literal("Removidas " + removedCount + " área(s) criadas pelo jogador informado."), true);
        return removedCount;
    }

    private static int executeReset(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();

        // Recupera o storage e limpa todas as áreas, resetando o estado
        TickRateSavedData data = TickRateSavedData.get(level);
        int clearedCount = data.getAreas().size();
        data.clearAreas();

        return 1;
    }

    private static TickRateArea.TargetType parseTargetType(String targetTypeStr) {
        try {
            return TickRateArea.TargetType.valueOf(targetTypeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            return TickRateArea.TargetType.WORLD;
        }
    }
}
