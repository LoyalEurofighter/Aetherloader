package aether.core.profile;

import aether.AetherLauncher;

public final class StartupProfiler {

    private StartupProfiler() {}

    public static String formatReport(AetherLauncher.BootReport report) {
        double discoveryMs = report.discoveryNanos() / 1_000_000.0;
        double indexMs = report.indexNanos() / 1_000_000.0;
        double initMs = report.initNanos() / 1_000_000.0;
        double totalMs = discoveryMs + indexMs + initMs;

        long totalTransformed = report.remappedClasses() + report.diskCacheHits();
        double hitRate = totalTransformed == 0 ? 100.0 : (report.diskCacheHits() * 100.0) / totalTransformed;

        Runtime rt = Runtime.getRuntime();
        double usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);

        return """
                === AETHER LOADER STARTUP PROFILE ===
                Mods Loaded      : %d
                Indexed Classes  : %d
                Discovery        : %.2f ms
                Parallel Indexing: %.2f ms
                Init + Transform : %.2f ms
                Total Boot Time  : %.2f ms
                Disk Cache Hits  : %d (%.1f%% hit rate, %d remapped)
                JVM Heap Used    : %.1f MB
                =====================================
                """.formatted(
                report.loadedMods().size(),
                report.indexedClasses(),
                discoveryMs,
                indexMs,
                initMs,
                totalMs,
                report.diskCacheHits(),
                hitRate,
                report.remappedClasses(),
                usedMb
        );
    }
}
