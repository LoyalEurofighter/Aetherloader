package aether;

import aether.bridge.fabric.FabricLoaderApi;
import aether.bridge.fabric.ModInitializer;
import aether.bridge.forge.ForgeEventBus;
import aether.bridge.forge.Mod;
import aether.core.access.AccessWidenerEngine;
import aether.core.cache.BytecodeDiskCache;
import aether.core.classloader.AetherClassLoader;
import aether.core.discovery.ModDiscovery;
import aether.core.discovery.ModMetadata;
import aether.core.discovery.ModType;
import aether.core.mapping.BytecodeRemapper;
import aether.core.mapping.MappingTable;
import aether.core.mixin.MixinEngine;
import aether.runtime.HybridEventBus;
import aether.runtime.UnifiedRegistry;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class AetherLauncher {

    public record BootReport(
            List<ModMetadata> loadedMods,
            int indexedClasses,
            long remappedClasses,
            long diskCacheHits,
            long discoveryNanos,
            long indexNanos,
            long initNanos,
            UnifiedRegistry registry,
            HybridEventBus eventBus
    ) {}

    public BootReport launch(Path modsDir, MappingTable mappings) throws Exception {
        BootstrapConfig config = new BootstrapConfig(null, BootstrapConfig.Side.CLIENT, null, modsDir, null, null, null, false, List.of());
        return launchInternal(config, mappings);
    }

    public BootReport launchGame(BootstrapConfig config) throws Exception {
        MappingTable mappings = config.mappingsFile() != null && Files.isRegularFile(config.mappingsFile())
                ? MappingTable.parseTinyV2(Files.readString(config.mappingsFile()))
                : new MappingTable();
        return launchInternal(config, mappings);
    }

    private BootReport launchInternal(BootstrapConfig config, MappingTable mappings) throws Exception {
        UnifiedRegistry registry = new UnifiedRegistry();
        HybridEventBus eventBus = new HybridEventBus();
        MixinEngine mixinEngine = new MixinEngine();
        AccessWidenerEngine accessWidener = new AccessWidenerEngine();
        BytecodeDiskCache diskCache = new BytecodeDiskCache(config.cacheDir());
        FabricLoaderApi.getInstance().attachRuntime(registry, eventBus, mixinEngine);
        ForgeEventBus.get().attachRuntime(registry, eventBus);
        EnvType envType = config.side() == BootstrapConfig.Side.SERVER ? EnvType.SERVER : EnvType.CLIENT;
        FabricLoader.getInstance().reset(envType);
        IEventBus forgeBus = IEventBus.wrap(eventBus);
        FMLJavaModLoadingContext.get().attachBus(forgeBus);
        MinecraftForge.attachBus(forgeBus);
        ServerLifecycleEvents.attachBus(eventBus);
        ServerTickEvents.attachBus(eventBus);

        long t0 = System.nanoTime();
        ModDiscovery discovery = new ModDiscovery();
        List<ModMetadata> mods = discovery.discoverAndSort(config.modsDir());
        mixinEngine.loadMixinConfigs(mods);
        accessWidener.loadFromMods(mods);
        long t1 = System.nanoTime();

        BytecodeRemapper remapper = new BytecodeRemapper(mappings);
        try (AetherClassLoader classLoader = new AetherClassLoader(AetherLauncher.class.getClassLoader(), remapper, mixinEngine, accessWidener, diskCache)) {
            classLoader.indexMods(mods);
            classLoader.indexGameJar(config.gameJar());
            classLoader.indexLibraryDir(config.libsDir());
            long t2 = System.nanoTime();

            for (ModMetadata mod : mods) {
                FabricLoaderApi.getInstance().markModLoaded(mod.id());
                FabricLoader.getInstance().registerMod(mod.id(), mod.name(), mod.version());
            }

            for (ModMetadata mod : mods) {
                if (mod.type() == ModType.FABRIC) {
                    bootFabricMod(mod, classLoader, envType);
                } else {
                    bootForgeMod(mod, classLoader);
                }
            }
            long t3 = System.nanoTime();

            if (config.gameJar() != null) {
                invokeGameMain(classLoader, config.resolvedMainClass(), config.gameArgs());
            }

            return new BootReport(
                    mods,
                    classLoader.indexedClassCount(),
                    remapper.remappedCount(),
                    diskCache.hits(),
                    t1 - t0,
                    t2 - t1,
                    t3 - t2,
                    registry,
                    eventBus
            );
        }
    }

    private void invokeGameMain(ClassLoader classLoader, String mainClassName, List<String> gameArgs) throws Exception {
        Thread.currentThread().setContextClassLoader(classLoader);
        Class<?> mainClass = Class.forName(mainClassName, true, classLoader);
        Method mainMethod = mainClass.getMethod("main", String[].class);
        String[] argsArray = gameArgs.toArray(String[]::new);
        mainMethod.invoke(null, (Object) argsArray);
    }

    private void bootFabricMod(ModMetadata mod, ClassLoader classLoader, EnvType envType) throws Exception {
        for (String entrypoint : mod.entrypoints()) {
            Class<?> clazz = Class.forName(entrypoint, true, classLoader);
            Object instance = clazz.getDeclaredConstructor().newInstance();
            if (instance instanceof net.fabricmc.api.ModInitializer realInit) {
                realInit.onInitialize();
            } else if (instance instanceof ClientModInitializer clientInit && envType == EnvType.CLIENT) {
                clientInit.onInitializeClient();
            } else if (instance instanceof DedicatedServerModInitializer serverInit && envType == EnvType.SERVER) {
                serverInit.onInitializeServer();
            } else if (instance instanceof ModInitializer initializer) {
                initializer.onInitialize();
            } else {
                throw new IllegalStateException("Fabric entrypoint " + entrypoint + " does not implement ModInitializer");
            }
        }
    }

    private void bootForgeMod(ModMetadata mod, ClassLoader classLoader) throws Exception {
        for (String entrypoint : mod.entrypoints()) {
            Class<?> clazz = Class.forName(entrypoint, true, classLoader);
            boolean hasForgeMod = clazz.isAnnotationPresent(net.minecraftforge.fml.common.Mod.class)
                    || clazz.isAnnotationPresent(Mod.class);
            if (!hasForgeMod) {
                throw new IllegalStateException("Forge entrypoint " + entrypoint + " is missing @Mod annotation");
            }
            clazz.getDeclaredConstructor().newInstance();
        }
    }
}
