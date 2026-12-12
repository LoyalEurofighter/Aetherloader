package aether.core.discovery;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Annotation;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ModDiscovery {

    private static final Pattern JSON_STRING = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern JSON_MAIN_ENTRYPOINTS = Pattern.compile("\"main\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern JSON_MIXINS_ARRAY = Pattern.compile("\"mixins\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern JSON_DEPENDS_BLOCK = Pattern.compile("\"depends\"\\s*:\\s*\\{(.*?)}", Pattern.DOTALL);
    private static final Pattern QUOTED_ITEM = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern TOML_KV = Pattern.compile("^\\s*([A-Za-z0-9_.-]+)\\s*=\\s*\"([^\"]*)\"");

    public List<ModMetadata> discoverAndSort(Path modsDir) throws IOException {
        if (!Files.isDirectory(modsDir)) {
            return List.of();
        }
        List<Path> jars;
        try (Stream<Path> stream = Files.list(modsDir)) {
            jars = stream
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }

        List<ModMetadata> discovered = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<ModMetadata>> tasks = jars.stream()
                    .map(jar -> (Callable<ModMetadata>) () -> inspectJar(jar))
                    .toList();
            List<Future<ModMetadata>> futures = executor.invokeAll(tasks);
            for (Future<ModMetadata> future : futures) {
                ModMetadata meta = future.get();
                if (meta != null) {
                    discovered.add(meta);
                }
            }
        } catch (Exception e) {
            throw new IOException("Parallel mod discovery failed", e);
        }

        return topologicalSort(discovered);
    }

    private ModMetadata inspectJar(Path jarPath) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry fabricJson = jar.getJarEntry("fabric.mod.json");
            if (fabricJson != null) {
                return parseFabricMod(jar, fabricJson, jarPath);
            }
            JarEntry neoforgeToml = jar.getJarEntry("META-INF/neoforge.mods.toml");
            if (neoforgeToml != null) {
                return parseForgeMod(jar, neoforgeToml, jarPath, ModType.NEOFORGE);
            }
            JarEntry forgeToml = jar.getJarEntry("META-INF/mods.toml");
            if (forgeToml != null) {
                return parseForgeMod(jar, forgeToml, jarPath, ModType.FORGE);
            }
            return null;
        }
    }

    private ModMetadata parseFabricMod(JarFile jar, JarEntry entry, Path jarPath) throws IOException {
        String content = readEntry(jar, entry);
        Map<String, String> fields = new HashMap<>();
        Matcher kv = JSON_STRING.matcher(content);
        while (kv.find()) {
            fields.putIfAbsent(kv.group(1), kv.group(2));
        }

        List<String> entrypoints = new ArrayList<>();
        Matcher epMatcher = JSON_MAIN_ENTRYPOINTS.matcher(content);
        if (epMatcher.find()) {
            Matcher item = QUOTED_ITEM.matcher(epMatcher.group(1));
            while (item.find()) {
                entrypoints.add(item.group(1));
            }
        }

        List<String> dependencies = new ArrayList<>();
        Matcher depMatcher = JSON_DEPENDS_BLOCK.matcher(content);
        if (depMatcher.find()) {
            Matcher depKv = JSON_STRING.matcher(depMatcher.group(1));
            while (depKv.find()) {
                String depId = depKv.group(1);
                if (!depId.equals("minecraft") && !depId.equals("java") && !depId.equals("fabricloader")) {
                    dependencies.add(depId);
                }
            }
        }

        List<String> mixinConfigs = new ArrayList<>();
        Matcher mixinMatcher = JSON_MIXINS_ARRAY.matcher(content);
        if (mixinMatcher.find()) {
            Matcher item = QUOTED_ITEM.matcher(mixinMatcher.group(1));
            while (item.find()) {
                mixinConfigs.add(item.group(1));
            }
        }

        String id = fields.getOrDefault("id", stripExt(jarPath));
        String name = fields.getOrDefault("name", id);
        String version = fields.getOrDefault("version", "0.0.0");
        return new ModMetadata(id, name, version, ModType.FABRIC, jarPath, List.copyOf(entrypoints), List.copyOf(dependencies), List.copyOf(mixinConfigs));
    }

    private ModMetadata parseForgeMod(JarFile jar, JarEntry entry, Path jarPath, ModType type) throws IOException {
        String content = readEntry(jar, entry);
        String modId = null;
        String displayName = null;
        String version = "0.0.0";
        String mainClass = null;
        List<String> dependencies = new ArrayList<>();
        boolean inDependencySection = false;

        for (String rawLine : content.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("[[dependencies")) {
                inDependencySection = true;
                continue;
            }
            if (line.startsWith("[[mods]]")) {
                inDependencySection = false;
                continue;
            }
            Matcher m = TOML_KV.matcher(line);
            if (!m.find()) {
                continue;
            }
            String key = m.group(1);
            String val = m.group(2);
            if (inDependencySection) {
                if (key.equals("modId") && !val.equals("minecraft") && !val.equals("forge") && !val.equals("neoforge")) {
                    dependencies.add(val);
                }
            } else {
                switch (key) {
                    case "modId" -> modId = val;
                    case "displayName" -> displayName = val;
                    case "version" -> version = val;
                    case "mainClass" -> mainClass = val;
                    default -> {}
                }
            }
        }

        String id = modId != null ? modId : stripExt(jarPath);
        String name = displayName != null ? displayName : id;
        List<String> entrypoints = mainClass != null ? List.of(mainClass) : scanForForgeModClasses(jar);
        return new ModMetadata(id, name, version, type, jarPath, entrypoints, List.copyOf(dependencies), List.of());
    }

    private List<String> scanForForgeModClasses(JarFile jar) throws IOException {
        List<String> found = new ArrayList<>();
        ClassFile cf = ClassFile.of();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.isDirectory() || !entry.getName().endsWith(".class")) {
                continue;
            }
            byte[] bytes;
            try (InputStream in = jar.getInputStream(entry)) {
                bytes = in.readAllBytes();
            }
            ClassModel model = cf.parse(bytes);
            boolean hasModAnnotation = model.elementStream()
                    .filter(RuntimeVisibleAnnotationsAttribute.class::isInstance)
                    .map(RuntimeVisibleAnnotationsAttribute.class::cast)
                    .flatMap(attr -> attr.annotations().stream())
                    .map(Annotation::classSymbol)
                    .anyMatch(sym -> {
                        String desc = sym.descriptorString();
                        return desc.equals("Lnet/minecraftforge/fml/common/Mod;")
                                || desc.equals("Laether/bridge/forge/Mod;");
                    });
            if (hasModAnnotation) {
                String className = entry.getName().substring(0, entry.getName().length() - 6).replace('/', '.');
                found.add(className);
            }
        }
        return List.copyOf(found);
    }

    private List<ModMetadata> topologicalSort(List<ModMetadata> mods) {
        Map<String, ModMetadata> byId = new HashMap<>();
        for (ModMetadata mod : mods) {
            if (byId.put(mod.id(), mod) != null) {
                throw new IllegalStateException("Duplicate mod id detected: " + mod.id());
            }
        }

        Map<String, Integer> inDegree = new HashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        for (ModMetadata mod : mods) {
            inDegree.putIfAbsent(mod.id(), 0);
            for (String dep : mod.dependencies()) {
                if (!byId.containsKey(dep)) {
                    throw new IllegalStateException("Mod '" + mod.id() + "' requires missing dependency '" + dep + "'");
                }
                dependents.computeIfAbsent(dep, _ -> new ArrayList<>()).add(mod.id());
                inDegree.merge(mod.id(), 1, Integer::sum);
            }
        }

        Queue<String> ready = new ArrayDeque<>();
        for (ModMetadata mod : mods) {
            if (inDegree.get(mod.id()) == 0) {
                ready.add(mod.id());
            }
        }

        List<ModMetadata> ordered = new ArrayList<>(mods.size());
        Set<String> visited = new HashSet<>();
        while (!ready.isEmpty()) {
            String current = ready.poll();
            if (!visited.add(current)) {
                continue;
            }
            ordered.add(byId.get(current));
            for (String next : dependents.getOrDefault(current, List.of())) {
                int remaining = inDegree.merge(next, -1, Integer::sum);
                if (remaining == 0) {
                    ready.add(next);
                }
            }
        }

        if (ordered.size() != mods.size()) {
            throw new IllegalStateException("Circular mod dependency detected");
        }
        return ordered;
    }

    private static String readEntry(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String stripExt(Path path) {
        String name = path.getFileName().toString();
        return name.endsWith(".jar") ? name.substring(0, name.length() - 4) : name;
    }
}
