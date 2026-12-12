package net.minecraftforge.common;

import net.minecraftforge.eventbus.api.IEventBus;

public final class MinecraftForge {

    public static IEventBus EVENT_BUS;

    private MinecraftForge() {}

    public static void attachBus(IEventBus bus) {
        EVENT_BUS = bus;
    }
}
