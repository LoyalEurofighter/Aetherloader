package aether.bench;

import aether.AetherLauncher;
import aether.BootstrapConfig;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class ModpackBenchmark {

    public static void main(String[] args) throws Exception {
        int fabricCount = 50;
        int forgeCount = 50;
        int totalMods = fabricCount + forgeCount;

        Path workDir = Files.createTempDirectory("aether-100mod-bench");
        Path modsDir = workDir.resolve("mods");
        Path srcDir = workDir.resolve("src");
        Path outDir = workDir.resolve("out");
        Path cacheDir = workDir.resolve("cache");
        Files.createDirectories(modsDir);
        Files.createDirectories(srcDir.resolve("bench/mods"));
        Files.createDirectories(outDir);

        List<Path> sources = new ArrayList<>(totalMods);
        for (int i = 0; i < fabricCount; i++) {
            Path src = srcDir.resolve("bench/mods/FabricMod" + i + ".java");
            Files.writeString(src, """
                    package bench.mods;
                    import aether.bridge.fabric.FabricLoaderApi;
                    import aether.bridge.fabric.ModInitializer;

                    public final class FabricMod%d implements ModInitializer {
                        @Override
                        public void onInitialize() {
                            FabricLoaderApi.getInstance().registry().register("fabric_%d:item", "ok");
                        }
                    }
                    """.formatted(i, i));
            sources.add(src);
        }
        for (int i = 0; i < forgeCount; i++) {
            Path src = srcDir.resolve("bench/mods/ForgeMod" + i + ".java");
            Files.writeString(src, """
                    package bench.mods;
                    import aether.bridge.forge.ForgeEventBus;
                    import aether.bridge.forge.Mod;

                    @Mod("forge_%d")
                    public final class ForgeMod%d {
                        public ForgeMod%d() {
                            ForgeEventBus.get().registry().register("forge_%d:item", "ok");
                        }
                    }
                    """.formatted(i, i, i, i));
            sources.add(src);
        }

        compileAll(sources, outDir);

        for (int i = 0; i < fabricCount; i++) {
            Path jar = modsDir.resolve("fabric_" + i + ".jar");
            String json = """
                    {
                      "schemaVersion": 1,
                      "id": "fabric_%d",
                      "version": "1.0.0",
                      "entrypoints": { "main": ["bench.mods.FabricMod%d"] }
                    }
                    """.formatted(i, i);
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jar))) {
                addEntry(jos, "fabric.mod.json", json.getBytes(StandardCharsets.UTF_8));
                addEntry(jos, "bench/mods/FabricMod" + i + ".class",
                        Files.readAllBytes(outDir.resolve("bench/mods/FabricMod" + i + ".class")));
            }
        }
        for (int i = 0; i < forgeCount; i++) {
            Path jar = modsDir.resolve("forge_" + i + ".jar");
            String toml = """
                    modLoader="javafml"
                    [[mods]]
                    modId="forge_%d"
                    version="1.0.0"
                    mainClass="bench.mods.ForgeMod%d"

                    [[dependencies.forge_%d]]
                    modId="fabric_%d"
                    """.formatted(i, i, i, i);
            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jar))) {
                addEntry(jos, "META-INF/mods.toml", toml.getBytes(StandardCharsets.UTF_8));
                addEntry(jos, "bench/mods/ForgeMod" + i + ".class",
                        Files.readAllBytes(outDir.resolve("bench/mods/ForgeMod" + i + ".class")));
            }
        }

        Path mappingsFile = workDir.resolve("mappings.tiny");
        Files.writeString(mappingsFile, "tiny\t2\t0\tintermediary\tnamed\nc\tnet/minecraft/class_1\tnet/minecraft/Dummy\n");

        BootstrapConfig config = new BootstrapConfig(
                null, BootstrapConfig.Side.CLIENT, null, modsDir, null, mappingsFile, cacheDir, false, List.of());
        AetherLauncher launcher = new AetherLauncher();

        AetherLauncher.BootReport cold = launcher.launchGame(config);
        AetherLauncher.BootReport warm = launcher.launchGame(config);

        if (cold.loadedMods().size() != totalMods || cold.registry().size() != totalMods) {
            throw new AssertionError("Expected " + totalMods + " mods and registry entries");
        }
        if (warm.diskCacheHits() != totalMods || warm.remappedClasses() != 0) {
            throw new AssertionError("Expected 100% disk cache hits on warm boot");
        }

        double coldInitMs = cold.initNanos() / 1_000_000.0;
        double warmInitMs = warm.initNanos() / 1_000_000.0;
        System.out.println("=== 100-MOD HYBRID MODPACK BENCHMARK (50 FABRIC + 50 FORGE) ===");
        System.out.printf("Parallel Discovery : %.2f ms (cold) | %.2f ms (warm)%n",
                cold.discoveryNanos() / 1_000_000.0, warm.discoveryNanos() / 1_000_000.0);
        System.out.printf("Parallel Indexing  : %.2f ms (cold) | %.2f ms (warm)%n",
                cold.indexNanos() / 1_000_000.0, warm.indexNanos() / 1_000_000.0);
        System.out.printf("Init + Remap/Cache : %.2f ms (cold, %d remapped) | %.2f ms (warm, %d cache hits, %.1fx faster)%n",
                coldInitMs, cold.remappedClasses(), warmInitMs, warm.diskCacheHits(), coldInitMs / Math.max(warmInitMs, 0.01));
    }

    private static void compileAll(List<Path> sources, Path outDir) {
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
            throw new IllegalStateException("Benchmark mod compilation failed");
        }
    }

    private static void addEntry(JarOutputStream jos, String name, byte[] data) throws IOException {
        jos.putNextEntry(new JarEntry(name));
        jos.write(data);
        jos.closeEntry();
    }
}
