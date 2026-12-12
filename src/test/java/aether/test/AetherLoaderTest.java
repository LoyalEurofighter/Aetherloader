package aether.test;

import aether.AetherLauncher;
import aether.core.mapping.MappingTable;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class AetherLoaderTest {

    public static final class FakeMinecraftRuntime {
        public static String getVersion() {
            return "1.21.4-aether-remapped";
        }
    }

    public static void onServerMainHead() {
        aether.bridge.fabric.FabricLoaderApi.getInstance()
                .registry()
                .register("mixin:server_main_head", "fired");
    }

    public static void main(String[] args) throws Exception {
        Path workDir = Files.createTempDirectory("aether-loader-test");
        Path modsDir = workDir.resolve("mods");
        Files.createDirectories(modsDir);

        buildFabricModJar(workDir, modsDir.resolve("fabric_core.jar"));
        buildForgeModJar(workDir, modsDir.resolve("forge_addon.jar"));

        String tinyV2 = """
                tiny\t2\t0\tintermediary\tnamed
                c\tnet/minecraft/class_1234\taether/test/AetherLoaderTest$FakeMinecraftRuntime
                \tm\t()Ljava/lang/String;\tmethod_5678\tgetVersion
                """;
        MappingTable mappings = MappingTable.parseTinyV2(tinyV2);

        AetherLauncher launcher = new AetherLauncher();
        AetherLauncher.BootReport report = launcher.launch(modsDir, mappings);

        assertTrue(report.loadedMods().size() == 2, "Expected 2 mods loaded");
        assertTrue(report.loadedMods().get(0).id().equals("fabric_core"), "Expected fabric_core loaded first via topological sort");
        assertTrue(report.loadedMods().get(1).id().equals("forge_addon"), "Expected forge_addon loaded second");
        assertTrue("1.21.4-aether-remapped".equals(report.registry().get("fabric_core:mc_version")),
                "Expected bytecode-remapped Minecraft version in registry, got: " + report.registry().get("fabric_core:mc_version"));
        assertTrue("forge_saw_fabric".equals(report.registry().get("forge_addon:interop_status")),
                "Expected Forge mod to read Fabric mod's registry entry");
        assertTrue("fabric_received_forge_event".equals(report.registry().get("fabric_core:event_status")),
                "Expected Fabric mod to receive Forge mod's event");

        System.out.println("=== AETHER LOADER INTEGRATION TEST PASSED ===");
        System.out.printf("Loaded mods      : %d (%s -> %s)%n",
                report.loadedMods().size(),
                report.loadedMods().get(0).id() + " [" + report.loadedMods().get(0).type() + "]",
                report.loadedMods().get(1).id() + " [" + report.loadedMods().get(1).type() + "]");
        System.out.printf("Indexed classes  : %d%n", report.indexedClasses());
        System.out.printf("Remapped classes : %d%n", report.remappedClasses());
        System.out.printf("Discovery time   : %.2f ms%n", report.discoveryNanos() / 1_000_000.0);
        System.out.printf("Index time       : %.2f ms%n", report.indexNanos() / 1_000_000.0);
        System.out.printf("Init + remap time: %.2f ms%n", report.initNanos() / 1_000_000.0);
        System.out.printf("Registry entries : %s%n", report.registry().snapshot());

        testGameBootstrap(workDir, modsDir, tinyV2);
    }

    private static void testGameBootstrap(Path workDir, Path modsDir, String tinyV2) throws Exception {
        Path mappingsFile = workDir.resolve("mappings.tiny");
        Files.writeString(mappingsFile, tinyV2);

        Path gameJar = workDir.resolve("minecraft_server.jar");
        Path srcDir = workDir.resolve("mc_src");
        Path outDir = workDir.resolve("mc_out");
        Files.createDirectories(srcDir.resolve("net/minecraft/server"));
        Files.createDirectories(outDir);

        Path serverMain = srcDir.resolve("net/minecraft/server/Main.java");
        Files.writeString(serverMain, """
                package net.minecraft.server;
                import aether.bridge.fabric.FabricLoaderApi;

                public final class Main {
                    public static void main(String[] args) {
                        String joined = String.join(",", args);
                        FabricLoaderApi.getInstance().registry().register("minecraft:server_args", joined);
                    }
                }
                """);

        compile(List.of(serverMain), outDir);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(gameJar))) {
            addEntry(jos, "net/minecraft/server/Main.class",
                    Files.readAllBytes(outDir.resolve("net/minecraft/server/Main.class")));
        }

        Path cacheDir = workDir.resolve("cache");
        String[] cliArgs = {
                "--game-jar", gameJar.toString(),
                "--side", "server",
                "--mods-dir", modsDir.toString(),
                "--mappings", mappingsFile.toString(),
                "--cache-dir", cacheDir.toString(),
                "--", "--nogui", "--port", "25565"
        };
        aether.BootstrapConfig config = aether.BootstrapConfig.parseArgs(cliArgs);

        AetherLauncher.BootReport coldReport = new AetherLauncher().launchGame(config);
        assertTrue("--nogui,--port,25565".equals(coldReport.registry().get("minecraft:server_args")),
                "Expected Minecraft server Main to receive pass-through args, got: " + coldReport.registry().get("minecraft:server_args"));
        assertTrue("fired".equals(coldReport.registry().get("mixin:server_main_head")),
                "Expected Mixin HEAD hook on net.minecraft.server.Main to fire");
        assertTrue(coldReport.indexedClasses() == 3, "Expected 3 indexed classes (2 mods + 1 game main)");
        assertTrue(coldReport.diskCacheHits() == 0, "Expected 0 disk cache hits on cold boot");

        AetherLauncher.BootReport warmReport = new AetherLauncher().launchGame(config);
        assertTrue("fired".equals(warmReport.registry().get("mixin:server_main_head")),
                "Expected Mixin HEAD hook to fire on warm cached boot");
        assertTrue(warmReport.diskCacheHits() == 3,
                "Expected 3 disk cache hits on warm boot, got: " + warmReport.diskCacheHits());
        assertTrue(warmReport.remappedClasses() == 0,
                "Expected 0 remapped classes on warm boot, got: " + warmReport.remappedClasses());

        System.out.println("=== MINECRAFT SERVER BOOTSTRAP + MIXIN + DISK CACHE TEST PASSED ===");
        System.out.printf("Cold boot init   : %.2f ms (cache hits: %d, remapped: %d)%n",
                coldReport.initNanos() / 1_000_000.0, coldReport.diskCacheHits(), coldReport.remappedClasses());
        System.out.printf("Warm boot init   : %.2f ms (cache hits: %d, remapped: %d)%n",
                warmReport.initNanos() / 1_000_000.0, warmReport.diskCacheHits(), warmReport.remappedClasses());
    }

    private static void buildFabricModJar(Path workDir, Path outputJar) throws IOException {
        Path srcDir = workDir.resolve("fabric_src");
        Path outDir = workDir.resolve("fabric_out");
        Files.createDirectories(srcDir.resolve("net/minecraft"));
        Files.createDirectories(srcDir.resolve("com/example/fabricmod"));
        Files.createDirectories(outDir);

        Path stubMc = srcDir.resolve("net/minecraft/class_1234.java");
        Files.writeString(stubMc, """
                package net.minecraft;
                public final class class_1234 {
                    public static String method_5678() {
                        throw new AssertionError("Should have been remapped!");
                    }
                }
                """);

        Path modSrc = srcDir.resolve("com/example/fabricmod/FabricCoreMod.java");
        Files.writeString(modSrc, """
                package com.example.fabricmod;
                import aether.bridge.fabric.FabricLoaderApi;
                import aether.bridge.fabric.ModInitializer;
                import net.minecraft.class_1234;

                public final class FabricCoreMod implements ModInitializer {
                    @Override
                    public void onInitialize() {
                        String version = class_1234.method_5678();
                        FabricLoaderApi.getInstance().registry().register("fabric_core:mc_version", version);
                        FabricLoaderApi.getInstance().eventBus().subscribe(String.class, msg -> {
                            if ("hello_from_forge".equals(msg)) {
                                FabricLoaderApi.getInstance().registry().register("fabric_core:event_status", "fabric_received_forge_event");
                            }
                        });
                    }
                }
                """);

        compile(List.of(stubMc, modSrc), outDir);

        String fabricJson = """
                {
                  "schemaVersion": 1,
                  "id": "fabric_core",
                  "version": "1.0.0",
                  "name": "Fabric Core Mod",
                  "entrypoints": {
                    "main": ["com.example.fabricmod.FabricCoreMod"]
                  },
                  "mixins": ["fabric_core.mixins.json"]
                }
                """;

        String mixinJson = """
                {
                  "required": true,
                  "hooks": [
                    {
                      "targetClass": "net.minecraft.server.Main",
                      "targetMethod": "main",
                      "targetDescriptor": "([Ljava/lang/String;)V",
                      "point": "HEAD",
                      "hookOwner": "aether/test/AetherLoaderTest",
                      "hookMethod": "onServerMainHead"
                    }
                  ]
                }
                """;

        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outputJar))) {
            addEntry(jos, "fabric.mod.json", fabricJson.getBytes(StandardCharsets.UTF_8));
            addEntry(jos, "fabric_core.mixins.json", mixinJson.getBytes(StandardCharsets.UTF_8));
            addEntry(jos, "com/example/fabricmod/FabricCoreMod.class",
                    Files.readAllBytes(outDir.resolve("com/example/fabricmod/FabricCoreMod.class")));
        }
    }

    private static void buildForgeModJar(Path workDir, Path outputJar) throws IOException {
        Path srcDir = workDir.resolve("forge_src");
        Path outDir = workDir.resolve("forge_out");
        Files.createDirectories(srcDir.resolve("com/example/forgemod"));
        Files.createDirectories(outDir);

        Path modSrc = srcDir.resolve("com/example/forgemod/ForgeAddonMod.java");
        Files.writeString(modSrc, """
                package com.example.forgemod;
                import aether.bridge.forge.ForgeEventBus;
                import aether.bridge.forge.Mod;

                @Mod("forge_addon")
                public final class ForgeAddonMod {
                    public ForgeAddonMod() {
                        Object fabricVer = ForgeEventBus.get().registry().get("fabric_core:mc_version");
                        if (fabricVer != null) {
                            ForgeEventBus.get().registry().register("forge_addon:interop_status", "forge_saw_fabric");
                        }
                        ForgeEventBus.get().post("hello_from_forge");
                    }
                }
                """);

        compile(List.of(modSrc), outDir);

        String modsToml = """
                modLoader="javafml"
                [[mods]]
                modId="forge_addon"
                version="1.0.0"
                displayName="Forge Addon Mod"
                mainClass="com.example.forgemod.ForgeAddonMod"

                [[dependencies.forge_addon]]
                modId="fabric_core"
                """;

        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(outputJar))) {
            addEntry(jos, "META-INF/mods.toml", modsToml.getBytes(StandardCharsets.UTF_8));
            addEntry(jos, "com/example/forgemod/ForgeAddonMod.class",
                    Files.readAllBytes(outDir.resolve("com/example/forgemod/ForgeAddonMod.class")));
        }
    }

    private static void compile(List<Path> sources, Path outDir) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        String cp = System.getProperty("java.class.path");
        String[] args = new String[4 + sources.size()];
        args[0] = "-cp";
        args[1] = cp;
        args[2] = "-d";
        args[3] = outDir.toString();
        for (int i = 0; i < sources.size(); i++) {
            args[4 + i] = sources.get(i).toString();
        }
        int result = compiler.run(null, null, null, args);
        if (result != 0) {
            throw new IllegalStateException("Compilation failed with exit code " + result);
        }
    }

    private static void addEntry(JarOutputStream jos, String name, byte[] data) throws IOException {
        jos.putNextEntry(new JarEntry(name));
        jos.write(data);
        jos.closeEntry();
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
