package net.minecraftforge.fml.javafmlmod;

import net.minecraftforge.eventbus.api.IEventBus;

public final class FMLJavaModLoadingContext {

    private static final FMLJavaModLoadingContext INSTANCE = new FMLJavaModLoadingContext();

    private IEventBus modEventBus;

    private FMLJavaModLoadingContext() {}

    public static FMLJavaModLoadingContext get() {
        return INSTANCE;
    }

    public void attachBus(IEventBus modEventBus) {
        this.modEventBus = modEventBus;
    }

    public IEventBus getModEventBus() {
        return modEventBus;
    }
}
