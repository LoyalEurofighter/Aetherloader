package aether.cli;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.core.profile.StartupProfiler;

public final class AetherMain {

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || hasHelpFlag(args)) {
            printUsage();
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
                """);
    }
}
