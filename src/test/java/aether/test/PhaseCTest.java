package aether.test;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.core.config.TomlConfigIO;
import aether.core.discovery.ModDiscovery;
import aether.core.discovery.ModMetadata;
import aether.core.discovery.SemVer;
import aether.core.hooks.MinecraftCoreHooks;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.ModContainer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.event.lifecycle.InterModEnqueueEvent;
import net.minecraftforge.fml.event.lifecycle.InterModProcessEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class PhaseCTest {

    public static final class CustomAdapter implements LanguageAdapter {
        @Override
        @SuppressWarnings("unchecked")
        public <T> T create(ModContainer mod, String value, Class<T> type) {
            return (T) new AdapterBackedFabricMod();
        }
    }

    public static final class AdapterBackedFabricMod implements ModInitializer {
        public static final AtomicInteger serverStarts = new AtomicInteger();
        public static final AtomicInteger serverTicks = new AtomicInteger();

        @Override
        public void onInitialize() {
            ServerLifecycleEvents.SERVER_STARTING.register(_ -> serverStarts.incrementAndGet());
            ServerTickEvents.START_SERVER_TICK.register(serverTicks::incrementAndGet);
        }
    }

    @Mod("phasec_forge")
    public static final class PhaseCForgeMod {
        public static final AtomicInteger fmlLifecycleCount = new AtomicInteger();
        public static final AtomicInteger workRan = new AtomicInteger();
        public static final AtomicInteger distRan = new AtomicInteger();
        public static final AtomicInteger forgeServerStarts = new AtomicInteger();
        public static final AtomicInteger forgeServerStarted = new AtomicInteger();
        public static final AtomicInteger forgeTicks = new AtomicInteger();

        public PhaseCForgeMod() {
            ModConfig cfg = ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON);
            cfg.set("general.maxThreads", 4L);
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> distRan::incrementAndGet);

            FMLJavaModLoadingContext.get().getModEventBus().addListener(FMLCommonSetupEvent.class, ev -> {
                fmlLifecycleCount.incrementAndGet();
                ev.enqueueWork(workRan::incrementAndGet);
            });
            FMLJavaModLoadingContext.get().getModEventBus().addListener(FMLClientSetupEvent.class, ev -> fmlLifecycleCount.incrementAndGet());
            FMLJavaModLoadingContext.get().getModEventBus().addListener(InterModEnqueueEvent.class, ev -> fmlLifecycleCount.incrementAndGet());
            FMLJavaModLoadingContext.get().getModEventBus().addListener(InterModProcessEvent.class, ev -> fmlLifecycleCount.incrementAndGet());

            MinecraftForge.EVENT_BUS.register(this);
        }

        @SubscribeEvent
        public void onStarting(ServerStartingEvent ev) {
            forgeServerStarts.incrementAndGet();
        }

        @SubscribeEvent
        public void onStarted(ServerStartedEvent ev) {
            forgeServerStarted.incrementAndGet();
        }

        @SubscribeEvent
        public void onTick(TickEvent.ServerTickEvent ev) {
            if (ev.phase() == TickEvent.Phase.START) {
                forgeTicks.incrementAndGet();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        testSemVerAndConflicts();
        testTomlConfigRoundTrip();
        testJarInJarFabricFmlAndCoreHooks();
        System.out.println("=== PHASE C (MILESTONES 14-16) VERIFICATION PASSED ===");
    }

    private static void testSemVerAndConflicts() {
        if (!SemVer.matches("1.20.1", ">=1.20.0 <1.21.0")) throw new AssertionError("SemVer AND range failed");
        if (!SemVer.matches("1.4.2", "^1.2.0")) throw new AssertionError("SemVer caret failed");
        if (SemVer.matches("2.0.0", "^1.2.0")) throw new AssertionError("SemVer caret upper bound failed");
        if (!SemVer.matches("1.2.9", "~1.2.3")) throw new AssertionError("SemVer tilde failed");
        if (!SemVer.matches("2.0.0", "1.0.0 || >=2.0.0")) throw new AssertionError("SemVer OR failed");
    }

    private static void testTomlConfigRoundTrip() throws Exception {
        Path cfgDir = Files.createTempDirectory("aether-toml");
        ModConfig cfg = new ModConfig(ModConfig.Type.COMMON, "examplemod");
        cfg.set("optimization.virtualThreads", true);
        cfg.set("optimization.cacheSizeMb", 256L);
        cfg.set("general.greeting", "hello aether");
        cfg.save(cfgDir);

        ModConfig reloaded = new ModConfig(ModConfig.Type.COMMON, "examplemod");
        reloaded.load(cfgDir);
        if (!Boolean.TRUE.equals(reloaded.get("optimization.virtualThreads"))
                || !Long.valueOf(256L).equals(reloaded.get("optimization.cacheSizeMb"))
                || !"hello aether".equals(reloaded.get("general.greeting"))) {
            throw new AssertionError("ModConfig TOML round-trip mismatch: " + reloaded.asMap());
        }
        Map<String, Object> parsed = TomlConfigIO.parse("[section]\nflag = true # inline comment\n");
        if (!Boolean.TRUE.equals(parsed.get("section.flag"))) {
            throw new AssertionError("TomlConfigIO inline comment strip failed");
        }
    }

    private static void testJarInJarFabricFmlAndCoreHooks() throws Exception {
        Path root = Files.createTempDirectory("aether-phase-c-full");
        Path modsDir = root.resolve("mods");
        Path cfgDir = root.resolve("config");
        Files.createDirectories(modsDir);
        Files.createDirectories(cfgDir);
        FabricLoader.getInstance().setDirectories(root, cfgDir);

        Path nestedFabric = root.resolve("nested-lib.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(nestedFabric))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write("""
                    {"schemaVersion":1,"id":"jij_helper","version":"1.5.0","name":"JiJ Helper"}
                    """.getBytes());
            jos.closeEntry();
        }

        Path fabricModJar = modsDir.resolve("fabric-host.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(fabricModJar))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write("""
                    {
                      "schemaVersion": 1,
                      "id": "phasec_fabric",
                      "version": "1.0.0",
                      "depends": { "jij_helper": ">=1.0.0" },
                      "languageAdapters": { "custom": "aether.test.PhaseCTest$CustomAdapter" },
                      "entrypoints": {
                        "main": [{ "adapter": "custom", "value": "aether.test.PhaseCTest$AdapterBackedFabricMod" }]
                      },
                      "jars": [{ "file": "META-INF/jars/nested-lib.jar" }]
                    }
                    """.getBytes());
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("assets/phasec_fabric/hello.txt"));
            jos.write("asset-ok".getBytes());
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("META-INF/jars/nested-lib.jar"));
            jos.write(Files.readAllBytes(nestedFabric));
            jos.closeEntry();
        }

        Path nestedForge = root.resolve("forge-embedded.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(nestedForge))) {
            jos.putNextEntry(new JarEntry("META-INF/mods.toml"));
            jos.write("""
                    [[mods]]
                    modId = "forge_jij_dep"
                    version = "2.1.0"
                    displayName = "Forge JiJ Dep"
                    """.getBytes());
            jos.closeEntry();
        }

        Path forgeModJar = modsDir.resolve("forge-host.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(forgeModJar))) {
            jos.putNextEntry(new JarEntry("META-INF/mods.toml"));
            jos.write("""
                    [[mods]]
                    modId = "phasec_forge"
                    version = "1.0.0"
                    displayName = "Phase C Forge"
                    mainClass = "aether.test.PhaseCTest$PhaseCForgeMod"
                    """.getBytes());
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("META-INF/jarjar/metadata.json"));
            jos.write("""
                    {"jars":[{"path":"META-INF/jarjar/forge-embedded.jar"}]}
                    """.getBytes());
            jos.closeEntry();
            jos.putNextEntry(new JarEntry("META-INF/jarjar/forge-embedded.jar"));
            jos.write(Files.readAllBytes(nestedForge));
            jos.closeEntry();
        }

        Path mcServerJar = root.resolve("mock-mc-server-1.20.1.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(mcServerJar))) {
            byte[] serverBytes = ClassFile.of().build(ClassDesc.of("net.minecraft.server.MinecraftServer"), cb -> {
                cb.withMethodBody("initServer", MethodTypeDesc.ofDescriptor("()Z"), 0x0009, code -> {
                    code.ldc(1);
                    code.ireturn();
                });
                cb.withMethodBody("tickServer", MethodTypeDesc.ofDescriptor("(Ljava/util/function/BooleanSupplier;)V"), 0x0009, code -> {
                    code.return_();
                });
                cb.withMethodBody("runServer", MethodTypeDesc.ofDescriptor("()V"), 0x0009, code -> {
                    code.invokestatic(ClassDesc.of("net.minecraft.server.MinecraftServer"), "initServer", MethodTypeDesc.ofDescriptor("()Z"));
                    code.pop();
                    code.aconst_null();
                    code.invokestatic(ClassDesc.of("net.minecraft.server.MinecraftServer"), "tickServer", MethodTypeDesc.ofDescriptor("(Ljava/util/function/BooleanSupplier;)V"));
                    code.aconst_null();
                    code.invokestatic(ClassDesc.of("net.minecraft.server.MinecraftServer"), "tickServer", MethodTypeDesc.ofDescriptor("(Ljava/util/function/BooleanSupplier;)V"));
                    code.return_();
                });
                cb.withMethodBody("main", MethodTypeDesc.ofDescriptor("([Ljava/lang/String;)V"), 0x0009, code -> {
                    code.invokestatic(ClassDesc.of("net.minecraft.server.MinecraftServer"), "runServer", MethodTypeDesc.ofDescriptor("()V"));
                    code.return_();
                });
            });
            jos.putNextEntry(new JarEntry("net/minecraft/server/MinecraftServer.class"));
            jos.write(serverBytes);
            jos.closeEntry();
        }

        MinecraftCoreHooks.resetCounters();
        BootstrapConfig cfg = new BootstrapConfig(
                mcServerJar,
                BootstrapConfig.Side.CLIENT,
                "net.minecraft.server.MinecraftServer",
                modsDir,
                null,
                null,
                root.resolve("cache"),
                false,
                List.of()
        );
        AetherLauncher.BootReport report = new AetherLauncher().launchGame(cfg);
        if (report.loadedMods().size() != 4) {
            throw new AssertionError("Expected 4 mods (2 top-level + 2 Jar-in-Jar), got " + report.loadedMods().size());
        }
        if (PhaseCForgeMod.fmlLifecycleCount.get() != 4 || PhaseCForgeMod.workRan.get() != 1 || PhaseCForgeMod.distRan.get() != 1) {
            throw new AssertionError("Forge FML lifecycle events/work/DistExecutor failed: "
                    + PhaseCForgeMod.fmlLifecycleCount.get() + "/" + PhaseCForgeMod.workRan.get() + "/" + PhaseCForgeMod.distRan.get());
        }
        if (!Files.isRegularFile(cfgDir.resolve("phasec_forge-common.toml"))) {
            throw new AssertionError("Expected ModConfig TOML file to be created");
        }
        if (AdapterBackedFabricMod.serverStarts.get() != 1 || PhaseCForgeMod.forgeServerStarts.get() != 1 || PhaseCForgeMod.forgeServerStarted.get() != 1) {
            throw new AssertionError("MinecraftCoreHooks failed to fire Fabric+Forge server start events");
        }
        if (AdapterBackedFabricMod.serverTicks.get() != 2 || PhaseCForgeMod.forgeTicks.get() != 2 || MinecraftCoreHooks.serverTicksObserved() != 2) {
            throw new AssertionError("MinecraftCoreHooks failed to fire 2 server ticks to Fabric+Forge");
        }
        if (FabricLoader.getInstance().getEntrypointContainers("main", ModInitializer.class).isEmpty()) {
            throw new AssertionError("FabricLoader.getEntrypointContainers failed");
        }
        var modContainer = FabricLoader.getInstance().getModContainer("phasec_fabric").orElseThrow();
        if (modContainer.findPath("assets/phasec_fabric/hello.txt").isEmpty()) {
            throw new AssertionError("ModContainer.findPath failed for JAR asset");
        }

        ModDiscovery discovery = new ModDiscovery();
        Path conflictMods = Files.createTempDirectory("aether-conflict-mods");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(conflictMods.resolve("a.jar")))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write("{\"id\":\"mod_a\",\"version\":\"1.0.0\",\"breaks\":{\"mod_b\":\"^1.0.0\"}}".getBytes());
            jos.closeEntry();
        }
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(conflictMods.resolve("b.jar")))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write("{\"id\":\"mod_b\",\"version\":\"1.2.0\"}".getBytes());
            jos.closeEntry();
        }
        boolean threwConflict = false;
        try {
            discovery.discoverAndSort(conflictMods);
        } catch (IllegalStateException expected) {
            threwConflict = true;
        }
        if (!threwConflict) {
            throw new AssertionError("Expected SemVer breaks conflict check to fail");
        }
    }
}
