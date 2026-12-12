package aether.cli;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.core.profile.StartupProfiler;

import java.nio.file.Path;

public final class AetherMain {

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || hasHelpFlag(args)) {
            printUsage();
            return;
        }
        String installTarget = findOption(args, "--install");
        if (installTarget != null) {
            runInstaller(args, installTarget);
            return;
        }
        BootstrapConfig config = BootstrapConfig.parseArgs(args);
        AetherLauncher launcher = new AetherLauncher();
        AetherLauncher.BootReport report = launcher.launchGame(config);
        if (config.profile()) {
            System.out.print(StartupProfiler.formatReport(report));
        } else {
            System.out.printf("[Aether] Booted %d mods (%d classes indexed, %d remapped) in %.2f ms%n",
                    report.loadedMods().size(),
                    report.indexedClasses(),
                    report.remappedClasses(),
                    (report.discoveryNanos() + report.indexNanos() + report.initNanos()) / 1_000_000.0);
        }
    }

    private static void runInstaller(String[] args, String target) throws Exception {
        String mcVersion = findOption(args, "--mc-version");
        String outputOpt = findOption(args, "--output");
        String loaderJarOpt = findOption(args, "--loader-jar");
        Path outputDir = Path.of(outputOpt != null ? outputOpt : ".");
        Path loaderJar = loaderJarOpt != null ? Path.of(loaderJarOpt) : detectSelfJar();

        AetherInstaller.InstallResult result = switch (target.toLowerCase()) {
            case "official" -> AetherInstaller.installOfficial(outputDir, mcVersion, loaderJar);
            case "prism", "multimc" -> AetherInstaller.installPrismOrMultiMc(outputDir, mcVersion, loaderJar);
            default -> throw new IllegalArgumentException("Unsupported --install target: " + target);
        };
        System.out.printf("[AetherInstaller] Installed %s profile at %s%n", result.target(), result.primaryConfig());
    }

    private static Path detectSelfJar() {
        try {
            Path p = Path.of(AetherMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return p.toString().endsWith(".jar") ? p : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String findOption(String[] args, String flag) {
        for (int i = 0; i < args.length - 1; i++) {
            if (flag.equals(args[i])) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static boolean hasHelpFlag(String[] args) {
        for (String arg : args) {
            if (arg.equals("--help") || arg.equals("-h")) {
                return true;
            }
        }
        return false;
    }

    private static void printUsage() {
        System.out.println("""
                Aether Loader - Hybrid Fabric + Forge Minecraft Mod Loader
                Usage:
                  java -cp build/classes aether.cli.AetherMain \\
                    --game-jar <minecraft.jar> \\
                    [--side client|server] \\
                    [--main-class <fqcn>] \\
                    [--mods-dir <dir>] \\
                    [--libs-dir <dir>] \\
                    [--manifest <1.20.1.json>] \\
                    [--natives-dir <dir>] \\
                    [--mappings <tiny-v2.tiny>] \\
                    [-- <pass-through minecraft args...>]
                  java -cp build/classes aether.cli.AetherMain \\
                    --install official|prism|multimc \\
                    --output <dir> \\
                    [--mc-version 1.20.1] \\
                    [--loader-jar <aether-loader.jar>]
                """);
    }
}
