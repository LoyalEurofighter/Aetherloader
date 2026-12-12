package aether.test;

import aether.AetherLauncher;
import aether.BootstrapConfig;
import aether.core.launch.VersionManifestParser;
import aether.core.mapping.BytecodeRemapper;
import aether.core.mapping.ClassHierarchyGraph;
import aether.core.mapping.MappingTable;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.constant.ClassDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class PhaseATest {

    public static void main(String[] args) throws Exception {
        testVersionManifestAndNatives();
        testInheritanceAndLambdaRemapping();
        System.out.println("=== PHASE A (MILESTONES 7-8) VERIFICATION PASSED ===");
    }

    private static void testVersionManifestAndNatives() throws Exception {
        Path tempDir = Files.createTempDirectory("aether-phase-a-manifest");
        Path libsDir = tempDir.resolve("libraries");
        Path nativesDir = tempDir.resolve("natives");
        Path modsDir = tempDir.resolve("mods");
        Files.createDirectories(modsDir);

        Path nativeJar = libsDir.resolve("org/lwjgl/lwjgl/3.3.1/lwjgl-3.3.1-natives-linux.jar");
        Files.createDirectories(nativeJar.getParent());
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(nativeJar))) {
            jos.putNextEntry(new JarEntry("liblwjgl_mock.so"));
            jos.write("ELF-MOCK".getBytes());
            jos.closeEntry();
        }

        Path libJar = libsDir.resolve("com/google/guava/guava/31.1-jre/guava-31.1-jre.jar");
        Files.createDirectories(libJar.getParent());
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(libJar))) {
            byte[] helperBytes = ClassFile.of().build(ClassDesc.of("test.lib.GuavaMock"), cb -> {
                cb.withMethodBody("ping", MethodTypeDesc.ofDescriptor("()Ljava/lang/String;"), 0x0009, code -> {
                    code.ldc("guava-ok");
                    code.areturn();
                });
            });
            jos.putNextEntry(new JarEntry("test/lib/GuavaMock.class"));
            jos.write(helperBytes);
            jos.closeEntry();
        }

        Path gameJar = tempDir.resolve("mock-mc-1.20.1.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(gameJar))) {
            byte[] mainBytes = ClassFile.of().build(ClassDesc.of("net.minecraft.client.main.MockMain"), cb -> {
                cb.withMethodBody("main", MethodTypeDesc.ofDescriptor("([Ljava/lang/String;)V"), 0x0009, code -> {
                    code.ldc("aether.phaseA.booted");
                    code.invokestatic(ClassDesc.of("test.lib.GuavaMock"), "ping", MethodTypeDesc.ofDescriptor("()Ljava/lang/String;"));
                    code.invokestatic(ClassDesc.of("java.lang.System"), "setProperty", MethodTypeDesc.ofDescriptor("(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"));
                    code.pop();
                    code.return_();
                });
            });
            jos.putNextEntry(new JarEntry("net/minecraft/client/main/MockMain.class"));
            jos.write(mainBytes);
            jos.closeEntry();
        }

        String manifestJson = """
                {
                  "id": "1.20.1",
                  "mainClass": "net.minecraft.client.main.MockMain",
                  "assetIndex": { "id": "5" },
                  "libraries": [
                    {
                      "name": "com.google.guava:guava:31.1-jre",
                      "downloads": {
                        "artifact": { "path": "com/google/guava/guava/31.1-jre/guava-31.1-jre.jar" }
                      }
                    },
                    {
                      "name": "com.example:win-only:1.0",
                      "rules": [{ "action": "allow", "os": { "name": "windows" } }],
                      "downloads": {
                        "artifact": { "path": "com/example/win-only/1.0/win-only-1.0.jar" }
                      }
                    },
                    {
                      "name": "org.lwjgl:lwjgl:3.3.1",
                      "natives": { "linux": "natives-linux" },
                      "downloads": {
                        "classifiers": {
                          "natives-linux": { "path": "org/lwjgl/lwjgl/3.3.1/lwjgl-3.3.1-natives-linux.jar" }
                        }
                      }
                    }
                  ]
                }
                """;

        VersionManifestParser.VersionManifest linuxManifest = VersionManifestParser.parse(manifestJson, libsDir, "linux");
        if (linuxManifest.resolvedJars().size() != 1) {
            throw new AssertionError("Expected 1 OS-filtered artifact JAR on linux, got " + linuxManifest.resolvedJars().size());
        }
        if (linuxManifest.nativeJars().size() != 1) {
            throw new AssertionError("Expected 1 native JAR on linux, got " + linuxManifest.nativeJars().size());
        }

        Path manifestFile = tempDir.resolve("1.20.1.json");
        Files.writeString(manifestFile, manifestJson);

        BootstrapConfig config = BootstrapConfig.parseArgs(new String[]{
                "--game-jar", gameJar.toString(),
                "--mods-dir", modsDir.toString(),
                "--libs-dir", libsDir.toString(),
                "--manifest", manifestFile.toString(),
                "--natives-dir", nativesDir.toString(),
                "--cache-dir", tempDir.resolve("cache").toString()
        });
        new AetherLauncher().launchGame(config);

        if (!"guava-ok".equals(System.getProperty("aether.phaseA.booted"))) {
            throw new AssertionError("Expected MockMain to resolve manifest library GuavaMock");
        }
        if (!Files.isRegularFile(nativesDir.resolve("liblwjgl_mock.so"))) {
            throw new AssertionError("Expected liblwjgl_mock.so to be extracted to nativesDir");
        }
    }

    private static void testInheritanceAndLambdaRemapping() {
        MappingTable table = new MappingTable();
        table.mapClass("net/minecraft/class_Base", "net/minecraft/world/BaseEntity");
        table.mapClass("net/minecraft/class_Sub", "net/minecraft/world/SubEntity");
        table.mapMethod("net/minecraft/class_Base", "method_tick", "()V", "tickEntity");

        ClassHierarchyGraph graph = new ClassHierarchyGraph();
        graph.register("net/minecraft/class_Sub", "net/minecraft/class_Base", List.of());

        BytecodeRemapper remapper = new BytecodeRemapper(table, graph);

        byte[] rawSub = ClassFile.of().build(ClassDesc.of("test.mod.CustomMob"), cb -> {
            cb.withSuperclass(ClassDesc.ofInternalName("net/minecraft/class_Sub"));
            cb.withMethodBody("method_tick", MethodTypeDesc.ofDescriptor("()V"), 0x0001, code -> {
                code.aload(0);
                code.invokespecial(ClassDesc.ofInternalName("net/minecraft/class_Sub"), "method_tick", MethodTypeDesc.ofDescriptor("()V"));
                code.return_();
            });
            cb.withMethodBody("makeCallback", MethodTypeDesc.ofDescriptor("(Lnet/minecraft/class_Sub;)Ljava/lang/Runnable;"), 0x0009, code -> {
                DirectMethodHandleDesc bsm = MethodHandleDesc.ofMethod(
                        DirectMethodHandleDesc.Kind.STATIC,
                        ClassDesc.of("java.lang.invoke.LambdaMetafactory"),
                        "metafactory",
                        MethodTypeDesc.ofDescriptor("(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;")
                );
                DirectMethodHandleDesc impl = MethodHandleDesc.ofMethod(
                        DirectMethodHandleDesc.Kind.VIRTUAL,
                        ClassDesc.ofInternalName("net/minecraft/class_Sub"),
                        "method_tick",
                        MethodTypeDesc.ofDescriptor("()V")
                );
                code.aload(0);
                code.invokedynamic(DynamicCallSiteDesc.of(
                        bsm,
                        "run",
                        MethodTypeDesc.ofDescriptor("(Lnet/minecraft/class_Sub;)Ljava/lang/Runnable;"),
                        MethodTypeDesc.ofDescriptor("()V"),
                        impl,
                        MethodTypeDesc.ofDescriptor("()V")
                ));
                code.areturn();
            });
        });

        byte[] remapped = remapper.remapClassBytes("test.mod.CustomMob", rawSub);
        ClassModel model = ClassFile.of().parse(remapped);

        String superInternal = model.superclass().orElseThrow().asInternalName();
        if (!"net/minecraft/world/SubEntity".equals(superInternal)) {
            throw new AssertionError("Expected superclass header to remap to SubEntity, got " + superInternal);
        }

        boolean foundInheritedTickMethod = model.methods().stream()
                .anyMatch(m -> m.methodName().stringValue().equals("tickEntity"));
        if (!foundInheritedTickMethod) {
            throw new AssertionError("Expected overridden method_tick to inherit remap to tickEntity via ClassHierarchyGraph");
        }
    }
}
