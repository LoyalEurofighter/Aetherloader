package aether.core.hooks;

import aether.core.mixin.MixinEngine;
import aether.runtime.HybridEventBus;
import aether.runtime.UnifiedRegistry;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;

import java.util.concurrent.atomic.AtomicLong;

public final class MinecraftCoreHooks {

    private static volatile HybridEventBus activeEventBus;
    private static volatile UnifiedRegistry activeRegistry;
    private static final AtomicLong tickCounter = new AtomicLong();
    private static final AtomicLong clientTickCounter = new AtomicLong();
    private static final AtomicLong resourceReloadCount = new AtomicLong();
    private static final AtomicLong registryBootstrapCount = new AtomicLong();

    private MinecraftCoreHooks() {}

    public static void registerAll(MixinEngine mixinEngine, HybridEventBus eventBus, UnifiedRegistry registry) {
        activeEventBus = eventBus;
        activeRegistry = registry;
        String hookOwner = MinecraftCoreHooks.class.getName().replace('.', '/');

        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.server.MinecraftServer",
                "runServer",
                "()V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onServerStarting"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.server.MinecraftServer",
                "initServer",
                "()Z",
                MixinEngine.InjectionPoint.RETURN,
                hookOwner,
                "onServerStarted"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.server.MinecraftServer",
                "tickServer",
                "(Ljava/util/function/BooleanSupplier;)V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onServerTickStart"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.server.MinecraftServer",
                "tickServer",
                "(Ljava/util/function/BooleanSupplier;)V",
                MixinEngine.InjectionPoint.RETURN,
                hookOwner,
                "onServerTickEnd"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.client.Minecraft",
                "run",
                "()V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onClientStart"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.client.Minecraft",
                "tick",
                "()V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onClientTickStart"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.core.registries.BuiltInRegistries",
                "bootStrap",
                "()V",
                MixinEngine.InjectionPoint.RETURN,
                hookOwner,
                "onRegistriesBootstrap"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.server.packs.repository.PackRepository",
                "reload",
                "()V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onPackRepositoryReload"
        ));
        mixinEngine.registerHook(new MixinEngine.Hook(
                "net.minecraft.network.Connection",
                "channelActive",
                "()V",
                MixinEngine.InjectionPoint.HEAD,
                hookOwner,
                "onConnectionActive"
        ));
    }

    public static void onServerStarting() {
        HybridEventBus bus = activeEventBus;
        if (bus != null) {
            bus.post(new ServerStartingEvent("MinecraftServer"));
        }
    }

    public static void onServerStarted() {
        HybridEventBus bus = activeEventBus;
        if (bus != null) {
            bus.post(new ServerStartedEvent("MinecraftServer"));
        }
    }

    public static void onServerTickStart() {
        tickCounter.incrementAndGet();
        HybridEventBus bus = activeEventBus;
        if (bus != null) {
            bus.post(new TickEvent.ServerTickEvent(TickEvent.Phase.START));
        }
    }

    public static void onServerTickEnd() {
        HybridEventBus bus = activeEventBus;
        if (bus != null) {
            bus.post(new TickEvent.ServerTickEvent(TickEvent.Phase.END));
        }
    }

    public static void onClientStart() {
        UnifiedRegistry reg = activeRegistry;
        if (reg != null) {
            reg.register("aether:client_hook", "active");
        }
    }

    public static void onClientTickStart() {
        clientTickCounter.incrementAndGet();
    }

    public static void onRegistriesBootstrap() {
        registryBootstrapCount.incrementAndGet();
    }

    public static void onPackRepositoryReload() {
        resourceReloadCount.incrementAndGet();
    }

    public static void onConnectionActive() {
    }

    public static long serverTicksObserved() {
        return tickCounter.get();
    }

    public static long clientTicksObserved() {
        return clientTickCounter.get();
    }

    public static long registryBootstrapsObserved() {
        return registryBootstrapCount.get();
    }

    public static long resourceReloadsObserved() {
        return resourceReloadCount.get();
    }

    public static void resetCounters() {
        tickCounter.set(0);
        clientTickCounter.set(0);
        registryBootstrapCount.set(0);
        resourceReloadCount.set(0);
    }
}
