package aether.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class AetherInstaller {

    public record InstallResult(String target, Path primaryConfig, Path installedJar) {}

    private AetherInstaller() {}

    public static InstallResult installOfficial(Path mcDir, String mcVersion, Path loaderJar) throws IOException {
        String version = (mcVersion == null || mcVersion.isBlank()) ? "1.20.1" : mcVersion;
        String profileId = "aether-loader-" + version;
        Path versionDir = mcDir.resolve("versions").resolve(profileId);
        Files.createDirectories(versionDir);

        Path targetJar = installLibraryJar(mcDir.resolve("libraries"), loaderJar);
        Path versionJson = versionDir.resolve(profileId + ".json");
        String json = """
                {
                  "id": "%s",
                  "inheritsFrom": "%s",
                  "type": "release",
                  "mainClass": "aether.cli.AetherMain",
                  "arguments": {
                    "game": ["--side", "client"]
                  },
                  "libraries": [
                    {
                      "name": "dev.aether:aether-loader:1.0.0"
                    }
                  ]
                }
                """.formatted(escape(profileId), escape(version));
        Files.writeString(versionJson, json);
        return new InstallResult("official", versionJson, targetJar);
    }

    public static InstallResult installPrismOrMultiMc(Path instanceDir, String mcVersion, Path loaderJar)
            throws IOException {
        String version = (mcVersion == null || mcVersion.isBlank()) ? "1.20.1" : mcVersion;
        Path patchesDir = instanceDir.resolve("patches");
        Files.createDirectories(patchesDir);

        Path targetJar = installLibraryJar(instanceDir.resolve("libraries"), loaderJar);

        Path instanceCfg = instanceDir.resolve("instance.cfg");
        Files.writeString(instanceCfg, """
                InstanceType=OneSix
                name=Aether Hybrid %s
                """.formatted(version));

        Path mmcPack = instanceDir.resolve("mmc-pack.json");
        Files.writeString(mmcPack, """
                {
                  "components": [
                    {
                      "important": true,
                      "uid": "net.minecraft",
                      "version": "%s"
                    },
                    {
                      "cachedName": "Aether Loader",
                      "uid": "dev.aether.loader",
                      "version": "1.0.0"
                    }
                  ],
                  "formatVersion": 1
                }
                """.formatted(escape(version)));

        Path patchJson = patchesDir.resolve("dev.aether.loader.json");
        Files.writeString(patchJson, """
                {
                  "formatVersion": 1,
                  "name": "Aether Loader",
                  "uid": "dev.aether.loader",
                  "version": "1.0.0",
                  "mainClass": "aether.cli.AetherMain",
                  "requires": [
                    {
                      "equals": "%s",
                      "uid": "net.minecraft"
                    }
                  ],
                  "libraries": [
                    {
                      "name": "dev.aether:aether-loader:1.0.0"
                    }
                  ]
                }
                """.formatted(escape(version)));

        return new InstallResult("prism", mmcPack, targetJar);
    }

    private static Path installLibraryJar(Path librariesRoot, Path loaderJar) throws IOException {
        Path dest = librariesRoot.resolve("dev/aether/aether-loader/1.0.0/aether-loader-1.0.0.jar");
        Files.createDirectories(dest.getParent());
        if (loaderJar != null && Files.isRegularFile(loaderJar)) {
            Files.copy(loaderJar, dest, StandardCopyOption.REPLACE_EXISTING);
        }
        return dest;
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
