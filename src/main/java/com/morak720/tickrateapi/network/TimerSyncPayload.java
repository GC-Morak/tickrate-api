package com.morak720.tickrateapi.network;

import com.morak720.tickrateapi.TickRateAPI;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.UUID;

public record TimerSyncPayload(UUID entityUuid, int targetTickrate, boolean isReset) implements CustomPacketPayload {
    public static final Type<TimerSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(TickRateAPI.MOD_ID, "timer_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TimerSyncPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC,
            TimerSyncPayload::entityUuid,
            ByteBufCodecs.VAR_INT,
            TimerSyncPayload::targetTickrate,
            ByteBufCodecs.BOOL,
            TimerSyncPayload::isReset,
            TimerSyncPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
