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
import aether.core.hooks.MinecraftCoreHooks;
import aether.core.launch.VersionManifestParser;
import aether.core.mapping.BytecodeRemapper;
import aether.core.mapping.ClassHierarchyGraph;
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
import net.fabricmc.loader.api.ModContainer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.fml.event.lifecycle.InterModProcessEvent;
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
                ? MappingTable.loadFromPath(config.mappingsFile())
                : new MappingTable();
        if ("official".equals(mappings.sourceNamespace()) && "intermediary".equals(mappings.targetNamespace())) {
            mappings = mappings.reverse();
        }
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
        DistExecutor.setCurrentDist(config.side() == BootstrapConfig.Side.SERVER ? Dist.DEDICATED_SERVER : Dist.CLIENT);
        FabricLoader.getInstance().reset(envType);
        ModLoadingContext.get().reset();
        IEventBus forgeBus = IEventBus.wrap(eventBus);
        FMLJavaModLoadingContext.get().attachBus(forgeBus);
        MinecraftForge.attachBus(forgeBus);
        ServerLifecycleEvents.attachBus(eventBus);
        ServerTickEvents.attachBus(eventBus);
        MinecraftCoreHooks.registerAll(mixinEngine, eventBus, registry);

        long t0 = System.nanoTime();
        ClassHierarchyGraph hierarchy = new ClassHierarchyGraph();
        accessWidener.attachHierarchy(hierarchy);
        ModDiscovery discovery = new ModDiscovery();
        Path jijDir = config.cacheDir() != null ? config.cacheDir().resolve("jij") : null;
        List<ModMetadata> mods = discovery.discoverAndSort(config.modsDir(), jijDir);
        mixinEngine.loadMixinConfigs(mods, mappings, hierarchy);
        accessWidener.loadFromMods(mods);
        long t1 = System.nanoTime();

        BytecodeRemapper remapper = new BytecodeRemapper(mappings, hierarchy);
        VersionManifestParser.VersionManifest manifest = null;
        if (config.manifestFile() != null && Files.isRegularFile(config.manifestFile())) {
            manifest = VersionManifestParser.parse(config.manifestFile(), config.libsDir());
            if (config.nativesDir() != null) {
                VersionManifestParser.extractNatives(manifest.nativeJars(), config.nativesDir());
            }
        }

        try (AetherClassLoader classLoader = new AetherClassLoader(AetherLauncher.class.getClassLoader(), remapper, mixinEngine, accessWidener, diskCache)) {
            classLoader.indexMods(mods);
            classLoader.indexGameJar(config.gameJar());
            if (manifest != null) {
                classLoader.indexLibraryJars(manifest.resolvedJars());
            }
            classLoader.indexLibraryDir(config.libsDir());
            long t2 = System.nanoTime();

            for (ModMetadata mod : mods) {
                FabricLoaderApi.getInstance().markModLoaded(mod.id());
                FabricLoader.getInstance().registerMod(mod.id(), mod.name(), mod.version(), mod.jarPath());
            }

            for (ModMetadata mod : mods) {
                if (mod.type() == ModType.FABRIC) {
                    bootFabricMod(mod, classLoader, envType);
                } else {
                    ModLoadingContext.get().setActiveNamespace(mod.id());
                    bootForgeMod(mod, classLoader);
                }
            }

            for (ModConfig cfg : ModLoadingContext.get().getRegisteredConfigs()) {
                cfg.load(FabricLoader.getInstance().getConfigDir());
            }

            FMLCommonSetupEvent commonSetup = new FMLCommonSetupEvent();
            forgeBus.post(commonSetup);
            commonSetup.drainWorkQueue();

            if (envType == EnvType.CLIENT) {
                FMLClientSetupEvent clientSetup = new FMLClientSetupEvent();
                forgeBus.post(clientSetup);
                clientSetup.drainWorkQueue();
            }

            forgeBus.post(new InterModEnqueueEvent());
            forgeBus.post(new InterModProcessEvent());
            long t3 = System.nanoTime();

            if (config.gameJar() != null) {
                String resolvedMain = (config.mainClass() != null && !config.mainClass().isBlank())
                        ? config.mainClass()
                        : (manifest != null ? manifest.mainClass() : config.resolvedMainClass());
                invokeGameMain(classLoader, resolvedMain, config.gameArgs());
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
        ModContainer provider = FabricLoader.getInstance().getModContainer(mod.id()).orElse(null);
        for (String rawEntrypoint : mod.entrypoints()) {
            String adapterKey = null;
            String entrypoint = rawEntrypoint;
            int sep = rawEntrypoint.indexOf("::");
            if (sep > 0) {
                String candidateLeft = rawEntrypoint.substring(0, sep);
                if (mod.languageAdapters().containsKey(candidateLeft)) {
                    adapterKey = candidateLeft;
                    entrypoint = rawEntrypoint.substring(sep + 2);
                }
            }

            Object instance;
            if (adapterKey != null) {
                Class<?> adapterCls = Class.forName(mod.languageAdapters().get(adapterKey), true, classLoader);
                var adapter = (net.fabricmc.loader.api.LanguageAdapter) adapterCls.getDeclaredConstructor().newInstance();
                instance = adapter.create(provider, entrypoint, Object.class);
            } else if (entrypoint.contains("::")) {
                int memberSep = entrypoint.indexOf("::");
                String targetClassName = entrypoint.substring(0, memberSep);
                String memberName = entrypoint.substring(memberSep + 2);
                Class<?> targetClass = Class.forName(targetClassName, true, classLoader);
                instance = resolveMemberEntrypoint(targetClass, memberName);
            } else {
                Class<?> clazz = Class.forName(entrypoint, true, classLoader);
                instance = clazz.getDeclaredConstructor().newInstance();
            }
            FabricLoader.getInstance().registerEntrypoint("main", instance, provider);
            if (instance instanceof net.fabricmc.api.ModInitializer realInit) {
                realInit.onInitialize();
            } else if (instance instanceof ClientModInitializer clientInit) {
                FabricLoader.getInstance().registerEntrypoint("client", instance, provider);
                if (envType == EnvType.CLIENT) {
                    clientInit.onInitializeClient();
                }
            } else if (instance instanceof DedicatedServerModInitializer serverInit) {
                FabricLoader.getInstance().registerEntrypoint("server", instance, provider);
                if (envType == EnvType.SERVER) {
                    serverInit.onInitializeServer();
                }
            } else if (instance instanceof ModInitializer initializer) {
                initializer.onInitialize();
            } else {
                throw new IllegalStateException("Fabric entrypoint " + entrypoint + " does not implement ModInitializer");
            }
        }
    }

    private Object resolveMemberEntrypoint(Class<?> targetClass, String memberName) throws Exception {
        for (java.lang.reflect.Method method : targetClass.getDeclaredMethods()) {
            if (method.getName().equals(memberName) && method.getParameterCount() == 0) {
                method.setAccessible(true);
                Object owner = java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        ? null
                        : targetClass.getDeclaredConstructor().newInstance();
                return (net.fabricmc.api.ModInitializer) () -> {
                    try {
                        method.invoke(owner);
                    } catch (Exception e) {
                        throw new RuntimeException("Failed invoking method entrypoint " + targetClass.getName() + "::" + memberName, e);
                    }
                };
            }
        }
        java.lang.reflect.Field field = targetClass.getDeclaredField(memberName);
        field.setAccessible(true);
        Object owner = java.lang.reflect.Modifier.isStatic(field.getModifiers())
                ? null
                : targetClass.getDeclaredConstructor().newInstance();
        return field.get(owner);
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
