package net.minecraftforge.registries;

import aether.bridge.forge.ForgeEventBus;
import aether.runtime.UnifiedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class DeferredRegister<T> {

    private record PendingEntry<T>(String fullId, Supplier<? extends T> supplier, RegistryObject<T> holder) {}

    private final String registryName;
    private final String modId;
    private final IForgeRegistry<T> targetForgeRegistry;
    private final ResourceKey<? extends Registry<T>> registryKey;
    private final List<PendingEntry<T>> entries = new ArrayList<>();

    private DeferredRegister(
            String registryName,
            String modId,
            IForgeRegistry<T> targetForgeRegistry,
            ResourceKey<? extends Registry<T>> registryKey) {
        this.registryName = registryName;
        this.modId = modId;
        this.targetForgeRegistry = targetForgeRegistry;
        this.registryKey = registryKey;
    }

    @SuppressWarnings("unchecked")
    public static <T> DeferredRegister<T> create(String registryName, String modId) {
        IForgeRegistry<T> resolved = (IForgeRegistry<T>) ForgeRegistries.resolveByName(registryName);
        ResourceKey<? extends Registry<T>> key = resolved != null ? resolved.getRegistryKey() : null;
        return new DeferredRegister<>(registryName, modId, resolved, key);
    }

    public static <T> DeferredRegister<T> create(IForgeRegistry<T> registry, String modId) {
        return new DeferredRegister<>(
                registry.getRegistryKey().location().toString(),
                modId,
                registry,
                registry.getRegistryKey());
    }

    @SuppressWarnings("unchecked")
    public static <T> DeferredRegister<T> create(ResourceKey<? extends Registry<T>> registryKey, String modId) {
        IForgeRegistry<T> resolved = ForgeRegistries.getRegistry(registryKey);
        return new DeferredRegister<>(
                registryKey.location().toString(),
                modId,
                resolved,
                registryKey);
    }

    public <I extends T> RegistryObject<I> register(String name, Supplier<I> supplier) {
        String fullId = modId + ":" + name;
        RegistryObject<I> holder = new RegistryObject<>(fullId);
        @SuppressWarnings("unchecked")
        PendingEntry<T> pending = new PendingEntry<>(fullId, supplier, (RegistryObject<T>) holder);
        entries.add(pending);
        return holder;
    }

    @SuppressWarnings("unchecked")
    public void register(IEventBus modEventBus) {
        UnifiedRegistry unified = ForgeEventBus.get().registry();
        for (PendingEntry<T> entry : entries) {
            T value = entry.supplier().get();
            entry.holder().bind(value);
            if (unified != null) {
                unified.register(registryName + "/" + entry.fullId(), value);
            }
            ResourceLocation location = ResourceLocation.parse(entry.fullId());
            if (targetForgeRegistry != null) {
                targetForgeRegistry.register(location, value);
            } else if (registryKey != null) {
                Registry<T> vanilla = (Registry<T>) BuiltInRegistries.byLocation(registryKey.location());
                if (vanilla != null) {
                    boolean wasFrozen = vanilla.isFrozen();
                    if (wasFrozen) {
                        vanilla.unfreeze();
                    }
                    try {
                        Registry.register(vanilla, location, value);
                    } finally {
                        if (wasFrozen) {
                            vanilla.freeze();
                        }
                    }
                }
            }
        }
        if (modEventBus != null && registryKey != null) {
            modEventBus.post(new RegisterEvent(registryKey));
        }
    }
}
