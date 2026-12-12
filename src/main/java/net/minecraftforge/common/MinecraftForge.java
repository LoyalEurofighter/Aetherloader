package net.minecraftforge.common;

import aether.runtime.HybridEventBus;
import net.minecraftforge.eventbus.api.IEventBus;

public final class MinecraftForge {

    public static IEventBus EVENT_BUS = IEventBus.wrap(new HybridEventBus());

    private MinecraftForge() {}

    public static void attachBus(IEventBus bus) {
        EVENT_BUS = bus;
    }
}
