package aether.test;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.cli.AetherInstaller;
import aether.cli.AetherMain;
import aether.core.cache.JarRemapCache;
import aether.core.discovery.ModMetadata;
import aether.core.discovery.ModType;
import aether.core.discovery.ParallelModInitializer;
import aether.core.hooks.MinecraftCoreHooks;
import aether.core.json.JsonParser;
import aether.core.mapping.MappingTable;
import aether.core.memory.MemoryDeduplicator;
import aether.runtime.ClientRenderBridge;
import aether.runtime.PackRepositoryBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class PhaseETest {

    public static final AtomicInteger fabricServerInits = new AtomicInteger();
    public static final AtomicInteger forgeServerInits = new AtomicInteger();
    public static final AtomicInteger serverTicksSeenByFabric = new AtomicInteger();
    public static final AtomicInteger serverTicksSeenByForge = new AtomicInteger();
    public static final AtomicInteger serverLevelLoads = new AtomicInteger();
    public static final AtomicInteger clientInitCount = new AtomicInteger();
    public static final AtomicInteger forgeClientSetupCount = new AtomicInteger();

    public static final class ServerFabricMod1 implements ModInitializer {
        @Override public void onInitialize() {
            fabricServerInits.incrementAndGet();
            BuiltInRegistries.unfreezeAll();
            Registry.register(BuiltInRegistries.ITEM, ResourceLocation.of("fab1", "core_dust"), "Fab1CoreDust");
            ServerLifecycleEvents.SERVER_STARTED.register(_ ->
                    MinecraftForge.EVENT_BUS.post(new LevelEvent.Load("Overworld")));
            ServerTickEvents.START_SERVER_TICK.register(serverTicksSeenByFabric::incrementAndGet);
        }
    }

    public static final class ServerFabricMod2 implements ModInitializer {
        @Override public void onInitialize() {
            fabricServerInits.incrementAndGet();
            Registry.register(BuiltInRegistries.ITEM, ResourceLocation.of("fab2", "gear"), "Fab2Gear");
        }
    }

    public static final class ServerFabricMod3 implements ModInitializer {
        @Override public void onInitialize() {
            fabricServerInits.incrementAndGet();
            Registry.register(BuiltInRegistries.BLOCK, ResourceLocation.of("fab3", "conduit"), "Fab3Conduit");
        }
    }

    public static final class ServerFabricMod4 implements ModInitializer {
        @Override public void onInitialize() {
            fabricServerInits.incrementAndGet();
            ServerPlayNetworking.registerGlobalReceiver(ResourceLocation.of("fab4", "ping"),
                    (srv, player, h, in, responder) -> responder.sendPacket(
                            ResourceLocation.of("fab4", "ping"),
                            PacketByteBufs.create().writeInt(in.readInt() + 1)));
        }
    }

    public static final class ServerFabricMod5 implements ModInitializer {
        @Override public void onInitialize() {
            fabricServerInits.incrementAndGet();
            Registry.register(BuiltInRegistries.ITEM, ResourceLocation.of("fab5", "crystal"), "Fab5Crystal");
        }
    }

    @Mod("forge1")
    public static final class ServerForgeMod1 {
        public ServerForgeMod1() {
            forgeServerInits.incrementAndGet();
            DeferredRegister<Object> items = DeferredRegister.create(ForgeRegistries.ITEMS, "forge1");
            items.register("wrench", () -> "Forge1Wrench");
            items.register(FMLJavaModLoadingContext.get().getModEventBus());
            MinecraftForge.EVENT_BUS.register(this);
        }

        @SubscribeEvent
        public void onTick(TickEvent.ServerTickEvent ev) {
            if (ev.phase() == TickEvent.Phase.START) {
                serverTicksSeenByForge.incrementAndGet();
            }
        }

        @SubscribeEvent
        public void onLevelLoad(LevelEvent.Load ev) {
            serverLevelLoads.incrementAndGet();
        }
    }

    @Mod("forge2")
    public static final class ServerForgeMod2 {
        public ServerForgeMod2() {
            forgeServerInits.incrementAndGet();
            ForgeRegistries.ITEMS.register(ResourceLocation.of("forge2", "plate"), "Forge2Plate");
        }
    }

    @Mod("forge3")
    public static final class ServerForgeMod3 {
        public ServerForgeMod3() {
            forgeServerInits.incrementAndGet();
            ForgeRegistries.BLOCKS.register(ResourceLocation.of("forge3", "furnace"), "Forge3Furnace");
        }
    }

    @Mod("forge4")
    public static final class ServerForgeMod4 {
        public ServerForgeMod4() {
            forgeServerInits.incrementAndGet();
            ForgeRegistries.ITEMS.register(ResourceLocation.of("forge4", "ingot"), "Forge4Ingot");
        }
    }

    @Mod("forge5")
    public static final class ServerForgeMod5 {
        public ServerForgeMod5() {
            forgeServerInits.incrementAndGet();
            ForgeRegistries.ITEMS.register(ResourceLocation.of("forge5", "coil"), "Forge5Coil");
        }
    }

    public static final class ClientFabricUiMod implements ClientModInitializer {
        @Override
        public void onInitializeClient() {
            clientInitCount.incrementAndGet();
            ResourceLocation modelId = ResourceLocation.of("clientfab", "block/neon_panel");
            ModelLoadingPlugin.register(ctx -> ctx.addModels(modelId));
            BlockRenderLayerMap.INSTANCE.putBlock("NeonPanelBlock", "translucent");
            ClientRenderBridge.get().registerModel(modelId, new ClientRenderBridge.BakedModelAdapter(
                    modelId, "NeonPanelBaked", true, true, true));
        }
    }

    @Mod("clientforge")
    public static final class ClientForgeUiMod {
        public ClientForgeUiMod() {
            FMLJavaModLoadingContext.get().getModEventBus().addListener(FMLClientSetupEvent.class, ev ->
                    ev.enqueueWork(() -> {
                        forgeClientSetupCount.incrementAndGet();
                        ClientRenderBridge.get().setRenderType("ForgeFramedGlass", "cutout");
                    }));
        }
    }

    public static void main(String[] args) throws Exception {
        testTinyV1AndReverseMappings();
        testMilestone24DedicatedServerHarness();
        testMilestone25ClientHarness();
        testMilestone26WholeJarCacheDedupParallelAndInstaller();
        System.out.println("PASS: PhaseETest (Tiny v1 + reverse, M24 server harness, M25 client harness, M26 cache/dedup/parallel/installer) passed");
    }

    private static void testTinyV1AndReverseMappings() throws Exception {
        String tinyV1 = """
                v1\tofficial\tintermediary
                CLASS\ta\tnet/minecraft/class_7833
                CLASS\taaa\tnet/minecraft/class_1269
                FIELD\ta\tLa;\ta\tfield_40713
                METHOD\ta\t(Laaa;)La;\tb\tmethod_46349
                """;
        MappingTable forward = MappingTable.parseTinyV1(tinyV1);
        assertTrue("official".equals(forward.sourceNamespace()), "Expected official source namespace");
        assertTrue("intermediary".equals(forward.targetNamespace()), "Expected intermediary target namespace");
        assertTrue("net/minecraft/class_7833".equals(forward.remapClass("a")), "Forward class remap failed");
        assertTrue("field_40713".equals(forward.remapField("a", "a", "La;")), "Forward field remap failed");
        assertTrue("method_46349".equals(forward.remapMethod("a", "b", "(Laaa;)La;")), "Forward method remap failed");

        MappingTable reversed = forward.reverse();
        assertTrue("intermediary".equals(reversed.sourceNamespace()), "Reversed source namespace mismatch");
        assertTrue("official".equals(reversed.targetNamespace()), "Reversed target namespace mismatch");
        assertTrue("a".equals(reversed.remapClass("net/minecraft/class_7833")), "Reversed class remap failed");
        assertTrue("aaa".equals(reversed.remapClass("net/minecraft/class_1269")), "Reversed secondary class remap failed");
        assertTrue("a".equals(reversed.remapField("net/minecraft/class_7833", "field_40713", "Lnet/minecraft/class_7833;")),
                "Reversed field remap with descriptor failed");
        assertTrue("b".equals(reversed.remapMethod("net/minecraft/class_7833", "method_46349",
                "(Lnet/minecraft/class_1269;)Lnet/minecraft/class_7833;")),
                "Reversed method remap with descriptor failed");

        Path tmpDir = Files.createTempDirectory("aether-tinyv1-jar");
        try {
            Path jarPath = tmpDir.resolve("intermediary-test.jar");
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
                jos.putNextEntry(new JarEntry("mappings/mappings.tiny"));
                jos.write(tinyV1.getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
            MappingTable fromJar = MappingTable.loadFromPath(jarPath).reverse();
            assertTrue("a".equals(fromJar.remapClass("net/minecraft/class_7833")), "JAR load + reverse failed");
            assertTrue("b".equals(fromJar.remapMethod("net/minecraft/class_7833", "method_46349",
                    "(Lnet/minecraft/class_1269;)Lnet/minecraft/class_7833;")),
                    "JAR load + reverse method failed");
        } finally {
            deleteRecursively(tmpDir);
        }
    }

    private static void testMilestone24DedicatedServerHarness() throws Exception {
        Path root = Files.createTempDirectory("aether-m24-server");
        try {
            Path modsDir = root.resolve("mods");
            Files.createDirectories(modsDir);
            createFabricModJar(modsDir.resolve("fab1.jar"), "fab1", ServerFabricMod1.class.getName(), "main", Map.of());
            createFabricModJar(modsDir.resolve("fab2.jar"), "fab2", ServerFabricMod2.class.getName(), "main", Map.of());
            createFabricModJar(modsDir.resolve("fab3.jar"), "fab3", ServerFabricMod3.class.getName(), "main", Map.of());
            createFabricModJar(modsDir.resolve("fab4.jar"), "fab4", ServerFabricMod4.class.getName(), "main", Map.of());
            createFabricModJar(modsDir.resolve("fab5.jar"), "fab5", ServerFabricMod5.class.getName(), "main", Map.of());

            createForgeModJar(modsDir.resolve("forge1.jar"), "forge1", ServerForgeMod1.class.getName());
            createForgeModJar(modsDir.resolve("forge2.jar"), "forge2", ServerForgeMod2.class.getName());
            createForgeModJar(modsDir.resolve("forge3.jar"), "forge3", ServerForgeMod3.class.getName());
            createForgeModJar(modsDir.resolve("forge4.jar"), "forge4", ServerForgeMod4.class.getName());
            createForgeModJar(modsDir.resolve("forge5.jar"), "forge5", ServerForgeMod5.class.getName());

            Path serverJar = buildHundredTickServerJar(root.resolve("mock-server-1.20.1.jar"));
            MinecraftCoreHooks.resetCounters();
            BootstrapConfig cfg = new BootstrapConfig(
                    serverJar,
                    BootstrapConfig.Side.SERVER,
                    "net.minecraft.server.MinecraftServer",
                    modsDir,
                    null,
                    null,
                    root.resolve("cache"),
                    false,
                    List.of());

            AetherLauncher.BootReport report = new AetherLauncher().launchGame(cfg);
            assertTrue(report.loadedMods().size() == 10, "Expected 10 mods (5 Fabric + 5 Forge), got " + report.loadedMods().size());
            assertTrue(fabricServerInits.get() == 5, "Expected 5 Fabric server inits, got " + fabricServerInits.get());
            assertTrue(forgeServerInits.get() == 5, "Expected 5 Forge server inits, got " + forgeServerInits.get());
            assertTrue(MinecraftCoreHooks.serverTicksObserved() == 100,
                    "Expected 100 server ticks, got " + MinecraftCoreHooks.serverTicksObserved());
            assertTrue(serverTicksSeenByFabric.get() == 100, "Fabric tick count mismatch: " + serverTicksSeenByFabric.get());
            assertTrue(serverTicksSeenByForge.get() == 100, "Forge tick count mismatch: " + serverTicksSeenByForge.get());
            assertTrue(serverLevelLoads.get() == 1, "LevelEvent.Load mismatch: " + serverLevelLoads.get());

            assertTrue("Fab1CoreDust".equals(ForgeRegistries.ITEMS.getValue(ResourceLocation.of("fab1", "core_dust"))),
                    "Forge should see Fabric registered item");
            assertTrue("Forge1Wrench".equals(BuiltInRegistries.ITEM.get(ResourceLocation.of("forge1", "wrench"))),
                    "Fabric should see Forge registered item");

            AtomicInteger clientAck = new AtomicInteger();
            ClientPlayNetworking.registerGlobalReceiver(ResourceLocation.of("fab4", "ping"),
                    (c, h, in, r) -> clientAck.set(in.readInt()));
            ClientPlayNetworking.send(ResourceLocation.of("fab4", "ping"), PacketByteBufs.create().writeInt(99));
            assertTrue(clientAck.get() == 100, "Server networking round-trip failed");
        } finally {
            deleteRecursively(root);
        }
    }

    private static void testMilestone25ClientHarness() throws Exception {
        Path root = Files.createTempDirectory("aether-m25-client");
        try {
            Path modsDir = root.resolve("mods");
            Files.createDirectories(modsDir);
            createFabricModJar(modsDir.resolve("clientfab.jar"), "clientfab",
                    ClientFabricUiMod.class.getName(), "client",
                    Map.of("assets/clientfab/lang/en_us.json", "{\"block.clientfab.neon_panel\":\"Neon Panel\"}"));
            createForgeModJar(modsDir.resolve("clientforge.jar"), "clientforge", ClientForgeUiMod.class.getName());

            Path clientJar = buildMockClientJar(root.resolve("mock-client-1.20.1.jar"));
            MinecraftCoreHooks.resetCounters();
            BootstrapConfig cfg = new BootstrapConfig(
                    clientJar,
                    BootstrapConfig.Side.CLIENT,
                    "net.minecraft.client.Minecraft",
                    modsDir,
                    null,
                    null,
                    root.resolve("cache"),
                    false,
                    List.of());

            AetherLauncher.BootReport report = new AetherLauncher().launchGame(cfg);
            PackRepositoryBridge.get().indexMods(report.loadedMods());
            assertTrue(clientInitCount.get() == 1, "ClientModInitializer did not run");
            assertTrue(forgeClientSetupCount.get() == 1, "FMLClientSetupEvent work did not run");
            assertTrue(MinecraftCoreHooks.clientTicksObserved() == 5,
                    "Expected 5 client ticks, got " + MinecraftCoreHooks.clientTicksObserved());

            var extraModels = ModelLoadingPlugin.collectExtraModels();
            assertTrue(extraModels.contains(ResourceLocation.of("clientfab", "block/neon_panel")),
                    "Client model loading plugin missed model");
            assertTrue("translucent".equals(ClientRenderBridge.get().getRenderType("NeonPanelBlock")),
                    "ClientRenderBridge missing Fabric translucent layer");
            assertTrue("cutout".equals(ClientRenderBridge.get().getRenderType("ForgeFramedGlass")),
                    "ClientRenderBridge missing Forge cutout layer");
            assertTrue("Neon Panel".equals(PackRepositoryBridge.get().getMergedLang("clientfab", "en_us")
                    .get("block.clientfab.neon_panel")), "Client lang asset missing");
        } finally {
            deleteRecursively(root);
        }
    }

    private static void testMilestone26WholeJarCacheDedupParallelAndInstaller() throws Exception {
        Path root = Files.createTempDirectory("aether-m26-opt");
        try {
            Path srcJar = root.resolve("sample-mod.jar");
            createFabricModJar(srcJar, "samplemod", ServerFabricMod1.class.getName(), "main", Map.of());
            JarRemapCache jarCache = new JarRemapCache(root.resolve("jar-cache"));
            AtomicInteger remappedEntries = new AtomicInteger();

            Path first = jarCache.getOrRemapJar(srcJar, "map-v1", bytes -> {
                remappedEntries.incrementAndGet();
                return bytes;
            });
            Path second = jarCache.getOrRemapJar(srcJar, "map-v1", bytes -> {
                remappedEntries.incrementAndGet();
                return bytes;
            });
            assertTrue(first.equals(second) && Files.isRegularFile(first), "Warm cache path mismatch");
            assertTrue(jarCache.misses() == 1 && jarCache.hits() == 1 && remappedEntries.get() == 0,
                    "Expected 1 miss + 1 hit without .class inside sample-mod.jar, got hits="
                            + jarCache.hits() + " misses=" + jarCache.misses());

            Path classJar = buildMockClientJar(root.resolve("class-mod.jar"));
            jarCache.getOrRemapJar(classJar, "map-v1", bytes -> {
                remappedEntries.incrementAndGet();
                return bytes;
            });
            jarCache.getOrRemapJar(classJar, "map-v1", bytes -> {
                remappedEntries.incrementAndGet();
                return bytes;
            });
            assertTrue(remappedEntries.get() == 1, "Warm hit should not re-remap classes: " + remappedEntries.get());

            jarCache.getOrRemapJar(classJar, "map-v2", bytes -> {
                remappedEntries.incrementAndGet();
                return bytes;
            });
            assertTrue(remappedEntries.get() == 2, "Mapping fingerprint change should invalidate whole-JAR cache");

            MemoryDeduplicator dedup = new MemoryDeduplicator();
            List<Map<String, String>> interned = new ArrayList<>(5000);
            for (int i = 0; i < 5000; i++) {
                String facing = switch (i & 3) {
                    case 0 -> "north";
                    case 1 -> "south";
                    case 2 -> "east";
                    default -> "west";
                };
                String lit = (i % 2 == 0) ? "true" : "false";
                interned.add(dedup.internPropertyMap(Map.of("facing", facing, "lit", lit)));
            }
            MemoryDeduplicator.Stats stats = dedup.stats();
            assertTrue(stats.mapRequests() == 5000 && stats.uniqueMaps() == 4,
                    "Expected 4 unique blockstate maps from 5000 requests, got " + stats.uniqueMaps());
            assertTrue(interned.get(0) == interned.get(4), "Identical property maps must share reference equality");

            ModMetadata baseA = new ModMetadata("base_a", "Base A", "1.0.0", ModType.FABRIC, srcJar, List.of(), List.of(), List.of());
            ModMetadata baseB = new ModMetadata("base_b", "Base B", "1.0.0", ModType.FORGE, srcJar, List.of(), List.of(), List.of());
            ModMetadata child = new ModMetadata("child", "Child", "1.0.0", ModType.FABRIC, srcJar, List.of(), List.of("base_a", "base_b"), List.of());
            List<List<ModMetadata>> waves = ParallelModInitializer.computeWaves(List.of(baseA, baseB, child));
            assertTrue(waves.size() == 2 && waves.get(0).size() == 2 && waves.get(1).size() == 1,
                    "Unexpected parallel waves: " + waves);

            List<String> initOrder = Collections.synchronizedList(new ArrayList<>());
            Map<String, Long> startOrder = new ConcurrentHashMap<>();
            ParallelModInitializer.initializeInWaves(List.of(baseA, baseB, child), m -> {
                if ("child".equals(m.id())) {
                    assertTrue(startOrder.containsKey("base_a") && startOrder.containsKey("base_b"),
                            "Child initialized before dependency wave finished");
                }
                startOrder.put(m.id(), System.nanoTime());
                initOrder.add(m.id());
            });
            assertTrue(initOrder.size() == 3 && "child".equals(initOrder.get(2)),
                    "Child must be in wave 2 after bases: " + initOrder);

            Path fakeLoaderJar = root.resolve("aether-loader.jar");
            Files.writeString(fakeLoaderJar, "fake-jar-bytes");

            Path officialMcDir = root.resolve("official-mc");
            AetherMain.main(new String[]{
                    "--install", "official",
                    "--mc-version", "1.20.1",
                    "--output", officialMcDir.toString(),
                    "--loader-jar", fakeLoaderJar.toString()
            });
            Path officialJson = officialMcDir.resolve("versions/aether-loader-1.20.1/aether-loader-1.20.1.json");
            Map<String, Object> parsedOfficial = JsonParser.parseObject(Files.readString(officialJson));
            assertTrue("aether.cli.AetherMain".equals(parsedOfficial.get("mainClass"))
                    && "1.20.1".equals(parsedOfficial.get("inheritsFrom")),
                    "Invalid Official Launcher profile JSON");

            Path prismInstance = root.resolve("prism-instance");
            AetherInstaller.InstallResult prismResult = AetherInstaller.installPrismOrMultiMc(
                    prismInstance, "1.20.1", fakeLoaderJar);
            Map<String, Object> parsedMmc = JsonParser.parseObject(Files.readString(prismResult.primaryConfig()));
            Map<String, Object> parsedPatch = JsonParser.parseObject(
                    Files.readString(prismInstance.resolve("patches/dev.aether.loader.json")));
            assertTrue(parsedMmc.get("components") instanceof List<?> comps && comps.size() == 2,
                    "Invalid mmc-pack.json");
            assertTrue("aether.cli.AetherMain".equals(parsedPatch.get("mainClass")),
                    "Invalid Prism patch JSON");
            assertTrue(Files.isRegularFile(prismResult.installedJar()), "Installed loader JAR missing");
        } finally {
            deleteRecursively(root);
        }
    }

    private static void createFabricModJar(
            Path outJar,
            String modId,
            String entrypointClass,
            String entrypointSection,
            Map<String, String> extraFiles) throws Exception {
        String fmj = """
                {
                  "schemaVersion": 1,
                  "id": "%s",
                  "version": "1.0.0",
                  "name": "%s",
                  "entrypoints": {
                    "%s": ["%s"]
                  }
                }
                """.formatted(modId, modId, entrypointSection, entrypointClass);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            jos.putNextEntry(new JarEntry("fabric.mod.json"));
            jos.write(fmj.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            for (Map.Entry<String, String> e : extraFiles.entrySet()) {
                jos.putNextEntry(new JarEntry(e.getKey()));
                jos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
        }
    }

    private static void createForgeModJar(Path outJar, String modId, String modClass) throws Exception {
        String modsToml = """
                modLoader="javafml"
                loaderVersion="[47,)"
                [[mods]]
                modId="%s"
                version="1.0.0"
                displayName="%s"
                mainClass="%s"
                """.formatted(modId, modId, modClass);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            jos.putNextEntry(new JarEntry("META-INF/mods.toml"));
            jos.write(modsToml.getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
    }

    private static Path buildHundredTickServerJar(Path outJar) throws Exception {
        ClassDesc serverDesc = ClassDesc.of("net.minecraft.server.MinecraftServer");
        byte[] serverBytes = ClassFile.of().build(serverDesc, cb -> {
            cb.withMethodBody("initServer", MethodTypeDesc.ofDescriptor("()Z"), 0x0009, code -> {
                code.ldc(1);
                code.ireturn();
            });
            cb.withMethodBody("tickServer", MethodTypeDesc.ofDescriptor("(Ljava/util/function/BooleanSupplier;)V"), 0x0009, code ->
                    code.return_());
            cb.withMethodBody("runServer", MethodTypeDesc.ofDescriptor("()V"), 0x0009, code -> {
                code.invokestatic(serverDesc, "initServer", MethodTypeDesc.ofDescriptor("()Z"));
                code.pop();
                code.iconst_0();
                code.istore(0);
                var loopHead = code.newLabel();
                var loopEnd = code.newLabel();
                code.labelBinding(loopHead);
                code.iload(0);
                code.bipush(100);
                code.if_icmpge(loopEnd);
                code.aconst_null();
                code.invokestatic(serverDesc, "tickServer", MethodTypeDesc.ofDescriptor("(Ljava/util/function/BooleanSupplier;)V"));
                code.iinc(0, 1);
                code.goto_(loopHead);
                code.labelBinding(loopEnd);
                code.return_();
            });
            cb.withMethodBody("main", MethodTypeDesc.ofDescriptor("([Ljava/lang/String;)V"), 0x0009, code -> {
                code.invokestatic(serverDesc, "runServer", MethodTypeDesc.ofDescriptor("()V"));
                code.return_();
            });
        });
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            jos.putNextEntry(new JarEntry("net/minecraft/server/MinecraftServer.class"));
            jos.write(serverBytes);
            jos.closeEntry();
        }
        return outJar;
    }

    private static Path buildMockClientJar(Path outJar) throws Exception {
        ClassDesc clientDesc = ClassDesc.of("net.minecraft.client.Minecraft");
        byte[] clientBytes = ClassFile.of().build(clientDesc, cb -> {
            cb.withMethodBody("tick", MethodTypeDesc.ofDescriptor("()V"), 0x0009, code -> code.return_());
            cb.withMethodBody("run", MethodTypeDesc.ofDescriptor("()V"), 0x0009, code -> {
                for (int i = 0; i < 5; i++) {
                    code.invokestatic(clientDesc, "tick", MethodTypeDesc.ofDescriptor("()V"));
                }
                code.return_();
            });
            cb.withMethodBody("main", MethodTypeDesc.ofDescriptor("([Ljava/lang/String;)V"), 0x0009, code -> {
                code.invokestatic(clientDesc, "run", MethodTypeDesc.ofDescriptor("()V"));
                code.return_();
            });
        });
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outJar))) {
            jos.putNextEntry(new JarEntry("net/minecraft/client/Minecraft.class"));
            jos.write(clientBytes);
            jos.closeEntry();
        }
        return outJar;
    }

    private static void deleteRecursively(Path root) throws Exception {
        if (!Files.exists(root)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : walk.sorted((a, b) -> b.compareTo(a)).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
