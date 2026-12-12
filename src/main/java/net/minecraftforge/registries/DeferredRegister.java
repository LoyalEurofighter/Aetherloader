package net.minecraftforge.registries;

import aether.bridge.forge.ForgeEventBus;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class DeferredRegister<T> {

    private record PendingEntry<T>(String fullId, Supplier<? extends T> supplier, RegistryObject<T> holder) {}

    private final String registryName;
    private final String modId;
    private final List<PendingEntry<T>> entries = new ArrayList<>();

    private DeferredRegister(String registryName, String modId) {
        this.registryName = registryName;
        this.modId = modId;
    }

    public static <T> DeferredRegister<T> create(String registryName, String modId) {
        return new DeferredRegister<>(registryName, modId);
    }

    public <I extends T> RegistryObject<I> register(String name, Supplier<I> supplier) {
        String fullId = modId + ":" + name;
        RegistryObject<I> holder = new RegistryObject<>(fullId);
        @SuppressWarnings("unchecked")
        PendingEntry<T> pending = new PendingEntry<>(fullId, supplier, (RegistryObject<T>) holder);
        entries.add(pending);
        return holder;
    }

    public void register(IEventBus modEventBus) {
        for (PendingEntry<T> entry : entries) {
            T value = entry.supplier().get();
            entry.holder().bind(value);
            ForgeEventBus.get().registry().register(registryName + "/" + entry.fullId(), value);
        }
    }
}
