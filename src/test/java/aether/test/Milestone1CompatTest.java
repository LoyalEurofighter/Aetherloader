package aether.test;

import aether.AetherLauncher;
import aether.core.mapping.MappingTable;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class Milestone1CompatTest {

    public static final class DummySetupEvent extends Event {
        public boolean handledByForge = false;
    }

    public static void main(String[] args) throws Exception {
        Path workDir = Files.createTempDirectory("aether-m1-compat");
        Path modsDir = workDir.resolve("mods");
        Files.createDirectories(modsDir);

        buildRealFabricMod(workDir, modsDir.resolve("real_fabric_mod.jar"));
        buildRealForgeMod(workDir, modsDir.resolve("real_forge_mod.jar"));

        AetherLauncher.BootReport report = new AetherLauncher().launch(modsDir, new MappingTable());

        DummySetupEvent setupEvent = new DummySetupEvent();
        FMLJavaModLoadingContext.get().getModEventBus().post(setupEvent);

        if (report.loadedMods().size() != 2) {
            throw new AssertionError("Expected 2 mods loaded");
        }
        if (!"CLIENT:true".equals(report.registry().get("real_fabric_mod:env_and_forge_present"))) {
            throw new AssertionError("Expected real Fabric mod to detect CLIENT env and real_forge_mod");
        }
        if (!setupEvent.handledByForge) {
            throw new AssertionError("Expected real Forge @Mod class (discovered via bytecode scan) to handle @SubscribeEvent");
        }
        System.out.println("=== MILESTONE 1 REAL FABRIC + FORGE API COMPAT TEST PASSED ===");
    }

    private static void buildRealFabricMod(Path workDir, Path jarPath) throws IOException {
        Path srcDir = workDir.resolve("f_src");
        Path outDir = workDir.resolve("f_out");
        Files.createDirectories(srcDir.resolve("com/real/fabric"));
        Files.createDirectories(outDir);

        Path src = srcDir.resolve("com/real/fabric/RealFabricMod.java");
        Files.writeString(src, """
                package com.real.fabric;
                import aether.bridge.fabric.FabricLoaderApi;
                import net.fabricmc.api.ModInitializer;
                import net.fabricmc.loader.api.FabricLoader;

                public final class RealFabricMod implements ModInitializer {
                    @Override
                    public void onInitialize() {
                        String env = FabricLoader.getInstance().getEnvironmentType().name();
                        boolean hasForge = FabricLoader.getInstance().isModLoaded("real_forge_mod");
                        FabricLoaderApi.getInstance().registry().register(
                                "real_fabric_mod:env_and_forge_present", env + ":" + hasForge);
                    }
                }
                """);

        compile(List.of(src), outDir);
        String json = """
                {
                  "schemaVersion": 1,
                  "id": "real_fabric_mod",
                  "version": "1.0.0",
                  "name": "Real Fabric Mod",
                  "entrypoints": { "main": ["com.real.fabric.RealFabricMod"] }
                }
                """;
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
            addEntry(jos, "fabric.mod.json", json.getBytes(StandardCharsets.UTF_8));
            addEntry(jos, "com/real/fabric/RealFabricMod.class",
                    Files.readAllBytes(outDir.resolve("com/real/fabric/RealFabricMod.class")));
        }
    }

    private static void buildRealForgeMod(Path workDir, Path jarPath) throws IOException {
        Path srcDir = workDir.resolve("fg_src");
        Path outDir = workDir.resolve("fg_out");
        Files.createDirectories(srcDir.resolve("com/real/forge"));
        Files.createDirectories(outDir);

        Path src = srcDir.resolve("com/real/forge/RealForgeMod.java");
        Files.writeString(src, """
                package com.real.forge;
                import aether.test.Milestone1CompatTest;
                import net.minecraftforge.eventbus.api.SubscribeEvent;
                import net.minecraftforge.fml.common.Mod;
                import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

                @Mod("real_forge_mod")
                public final class RealForgeMod {
                    public RealForgeMod() {
                        FMLJavaModLoadingContext.get().getModEventBus().register(this);
                    }

                    @SubscribeEvent
                    public void onSetup(Milestone1CompatTest.DummySetupEvent event) {
                        event.handledByForge = true;
                    }
                }
                """);

        compile(List.of(src), outDir);
        String toml = """
                modLoader="javafml"
                [[mods]]
                modId="real_forge_mod"
                version="1.0.0"
                displayName="Real Forge Mod"
                """;
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
            addEntry(jos, "META-INF/mods.toml", toml.getBytes(StandardCharsets.UTF_8));
            addEntry(jos, "com/real/forge/RealForgeMod.class",
                    Files.readAllBytes(outDir.resolve("com/real/forge/RealForgeMod.class")));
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
        if (compiler.run(null, null, null, args) != 0) {
            throw new IllegalStateException("Compilation failed");
        }
    }

    private static void addEntry(JarOutputStream jos, String name, byte[] data) throws IOException {
        jos.putNextEntry(new JarEntry(name));
        jos.write(data);
        jos.closeEntry();
    }
}
