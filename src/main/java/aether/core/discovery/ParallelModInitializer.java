package aether.core.discovery;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

public final class ParallelModInitializer {

    private ParallelModInitializer() {}

    public static List<List<ModMetadata>> computeWaves(List<ModMetadata> sortedMods) {
        if (sortedMods == null || sortedMods.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> waveOfId = new HashMap<>();
        int maxWave = 0;
        for (ModMetadata mod : sortedMods) {
            int wave = 0;
            for (String dep : mod.dependencies()) {
                Integer depWave = waveOfId.get(dep);
                if (depWave != null) {
                    wave = Math.max(wave, depWave + 1);
                }
            }
            waveOfId.put(mod.id(), wave);
            for (String alias : mod.provides()) {
                waveOfId.putIfAbsent(alias, wave);
            }
            maxWave = Math.max(maxWave, wave);
        }

        List<List<ModMetadata>> waves = new ArrayList<>(maxWave + 1);
        for (int i = 0; i <= maxWave; i++) {
            waves.add(new ArrayList<>());
        }
        for (ModMetadata mod : sortedMods) {
            waves.get(waveOfId.get(mod.id())).add(mod);
        }
        return waves.stream()
                .filter(w -> !w.isEmpty())
                .map(List::copyOf)
                .toList();
    }

    public static void initializeInWaves(List<ModMetadata> sortedMods, Consumer<ModMetadata> initializer) {
        List<List<ModMetadata>> waves = computeWaves(sortedMods);
        if (waves.isEmpty()) {
            return;
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (List<ModMetadata> wave : waves) {
                if (wave.size() == 1) {
                    initializer.accept(wave.getFirst());
                    continue;
                }
                List<Future<?>> futures = new ArrayList<>(wave.size());
                for (ModMetadata mod : wave) {
                    futures.add(executor.submit(() -> initializer.accept(mod)));
                }
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("Interrupted during parallel mod initialization", e);
                    } catch (ExecutionException e) {
                        if (e.getCause() instanceof RuntimeException re) {
                            throw re;
                        }
                        throw new RuntimeException("Parallel mod initialization failed", e.getCause());
                    }
                }
            }
        }
    }
}
