package aether.test;

import aether.core.access.AccessWidenerEngine;
import aether.core.discovery.ModMetadata;
import aether.core.discovery.ModType;
import aether.core.mapping.MappingTable;
import aether.runtime.HybridEventBus;
import aether.runtime.UnifiedRegistry;
import aether.runtime.UnifiedResourceMerger;
import aether.bridge.forge.ForgeEventBus;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

public final class Milestones2To4Test {

    public static final class SecretTarget {
        private final int secretValue = 42;
        private int secretMethod() { return secretValue; }
    }

    public static void main(String[] args) throws Exception {
        testMilestone2Mappings();
        testMilestone3AccessWidenerAndCallback();
        testMilestone4DeferredRegisterAndResources();
        System.out.println("=== MILESTONES 2, 3, AND 4 VERIFICATION PASSED ===");
    }

    private static void testMilestone2Mappings() {
        String proguard = """
                net.minecraft.world.item.Item -> abc:
                    1:1:java.lang.String getDescriptionId() -> a
                    int maxStackSize -> b
                """;
        String tsrg2 = """
                tsrg2 left right
                abc net/minecraft/world/item/Item
                \tm_41467_ ()Ljava/lang/String; getDescriptionId
                \tf_41370_ maxStackSize
                """;
        MappingTable merged = MappingTable.parseProGuard(proguard);
        merged.mergeFrom(MappingTable.parseTsrg2(tsrg2));

        assertTrue("net/minecraft/world/item/Item".equals(merged.remapClass("abc")), "ProGuard class remap failed");
        assertTrue("getDescriptionId".equals(merged.remapMethod("abc", "a", "()Ljava/lang/String;")), "ProGuard method remap failed");
        assertTrue("getDescriptionId".equals(merged.remapMethod("abc", "m_41467_", "()Ljava/lang/String;")), "TSRG2 method remap failed");
        assertTrue("maxStackSize".equals(merged.remapField("abc", "f_41370_", "I")), "TSRG2 field remap failed");
    }

    private static void testMilestone3AccessWidenerAndCallback() throws Exception {
        CallbackInfo ci = new CallbackInfo("tick", true);
        ci.cancel();
        assertTrue(ci.isCancelled(), "CallbackInfo cancellation failed");

        AccessWidenerEngine aw = new AccessWidenerEngine();
        aw.parseFabricAccessWidener("""
                accessWidener v2 named
                accessible field aether/test/Milestones2To4Test$SecretTarget secretValue I
                """);
        aw.parseForgeAccessTransformer("""
                public aether.test.Milestones2To4Test$SecretTarget secretMethod()I
                """);

        String targetName = SecretTarget.class.getName();
        byte[] rawBytes;
        try (var in = SecretTarget.class.getResourceAsStream("Milestones2To4Test$SecretTarget.class")) {
            rawBytes = in.readAllBytes();
        }
        byte[] widened = aw.transform(targetName, rawBytes);

        ClassLoader isolated = new ClassLoader(Milestones2To4Test.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(targetName)) {
                    return defineClass(name, widened, 0, widened.length);
                }
                return super.loadClass(name, resolve);
            }
        };
        Class<?> widenedClass = isolated.loadClass(targetName);
        int fieldMods = widenedClass.getDeclaredField("secretValue").getModifiers();
        int methodMods = widenedClass.getDeclaredMethod("secretMethod").getModifiers();
        assertTrue(Modifier.isPublic(fieldMods) && !Modifier.isFinal(fieldMods), "Fabric AccessWidener failed to widen field");
        assertTrue(Modifier.isPublic(methodMods), "Forge AccessTransformer failed to widen method");
    }

    private static void testMilestone4DeferredRegisterAndResources() throws Exception {
        UnifiedRegistry registry = new UnifiedRegistry();
        HybridEventBus bus = new HybridEventBus();
        ForgeEventBus.get().attachRuntime(registry, bus);

        DeferredRegister<String> items = DeferredRegister.create("items", "forge_content");
        RegistryObject<String> ruby = items.register("ruby", () -> "RubyItem");
        items.register(IEventBus.wrap(bus));

        assertTrue(ruby.isPresent() && "RubyItem".equals(ruby.get()), "DeferredRegister RegistryObject not bound");
        assertTrue("RubyItem".equals(registry.get("items/forge_content:ruby")), "DeferredRegister did not write to UnifiedRegistry");

        Path tmp = Files.createTempDirectory("aether-m4-res");
        Path fabricJar = tmp.resolve("fabric.jar");
        Path forgeJar = tmp.resolve("forge.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(fabricJar))) {
            jos.putNextEntry(new JarEntry("assets/fabric_mod/lang/en_us.json"));
            jos.write("{\"item\":\"Fabric\"}".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(forgeJar))) {
            jos.putNextEntry(new JarEntry("data/forge_mod/recipes/ruby.json"));
            jos.write("{\"type\":\"crafting\"}".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }

        UnifiedResourceMerger merger = new UnifiedResourceMerger();
        merger.indexFromMods(List.of(
                new ModMetadata("fabric_mod", "Fabric", "1.0", ModType.FABRIC, fabricJar, List.of(), List.of(), List.of()),
                new ModMetadata("forge_mod", "Forge", "1.0", ModType.FORGE, forgeJar, List.of(), List.of(), List.of())
        ));
        assertTrue(merger.size() == 2, "Expected 2 merged resources");
        assertTrue(merger.getResource("assets/fabric_mod/lang/en_us.json") != null, "Missing Fabric asset");
        assertTrue(merger.getResource("data/forge_mod/recipes/ruby.json") != null, "Missing Forge data recipe");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }
}
