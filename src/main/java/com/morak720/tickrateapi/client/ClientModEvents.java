package com.morak720.tickrateapi.client;

import com.morak720.tickrateapi.TickRateAPI;
import com.morak720.tickrateapi.network.TimerSyncPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;

@EventBusSubscriber(modid = TickRateAPI.MOD_ID, value = Dist.CLIENT)
public class ClientModEvents {

    @SubscribeEvent
    public static void registerClientPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(TimerSyncPayload.TYPE, ClientPacketHandler::handleTimerSync);
    }
}
