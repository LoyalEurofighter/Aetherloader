package aether;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public record BootstrapConfig(
        Path gameJar,
        Side side,
        String mainClass,
        Path modsDir,
        Path libsDir,
        Path mappingsFile,
        Path cacheDir,
        boolean profile,
        List<String> gameArgs,
        Path manifestFile,
        Path nativesDir
) {
    public BootstrapConfig(
            Path gameJar,
            Side side,
            String mainClass,
            Path modsDir,
            Path libsDir,
            Path mappingsFile,
            Path cacheDir,
            boolean profile,
            List<String> gameArgs
    ) {
        this(gameJar, side, mainClass, modsDir, libsDir, mappingsFile, cacheDir, profile, gameArgs, null, null);
    }
    public enum Side {
        CLIENT("net.minecraft.client.main.Main"),
        SERVER("net.minecraft.server.Main");

        private final String defaultMainClass;

        Side(String defaultMainClass) {
            this.defaultMainClass = defaultMainClass;
        }

        public String defaultMainClass() {
            return defaultMainClass;
        }
    }

    public String resolvedMainClass() {
        return mainClass != null && !mainClass.isBlank() ? mainClass : side.defaultMainClass();
    }

    public static BootstrapConfig parseArgs(String[] args) {
        Path gameJar = null;
        Side side = Side.CLIENT;
        String mainClass = null;
        Path modsDir = Path.of("mods");
        Path libsDir = null;
        Path mappingsFile = null;
        Path cacheDir = Path.of(".aether-cache");
        boolean profile = false;
        Path manifestFile = null;
        Path nativesDir = null;
        List<String> gameArgs = new ArrayList<>();

        boolean passThrough = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (passThrough) {
                gameArgs.add(arg);
                continue;
            }
            if (arg.equals("--")) {
                passThrough = true;
                continue;
            }
            switch (arg) {
                case "--game-jar" -> gameJar = Path.of(nextValue(args, ++i, "--game-jar"));
                case "--side" -> side = Side.valueOf(nextValue(args, ++i, "--side").toUpperCase());
                case "--main-class" -> mainClass = nextValue(args, ++i, "--main-class");
                case "--mods-dir" -> modsDir = Path.of(nextValue(args, ++i, "--mods-dir"));
                case "--libs-dir", "--libraries-dir" -> libsDir = Path.of(nextValue(args, ++i, "--libs-dir"));
                case "--manifest" -> manifestFile = Path.of(nextValue(args, ++i, "--manifest"));
                case "--natives-dir" -> nativesDir = Path.of(nextValue(args, ++i, "--natives-dir"));
                case "--mappings" -> mappingsFile = Path.of(nextValue(args, ++i, "--mappings"));
                case "--cache-dir" -> cacheDir = Path.of(nextValue(args, ++i, "--cache-dir"));
                case "--profile" -> profile = true;
                default -> gameArgs.add(arg);
            }
        }

        return new BootstrapConfig(gameJar, side, mainClass, modsDir, libsDir, mappingsFile, cacheDir, profile, List.copyOf(gameArgs), manifestFile, nativesDir);
    }

    private static String nextValue(String[] args, int idx, String flag) {
        if (idx >= args.length) {
            throw new IllegalArgumentException("Missing value for flag " + flag);
        }
        return args[idx];
    }
}
