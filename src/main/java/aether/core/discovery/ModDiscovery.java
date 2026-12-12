package aether.core.discovery;

import aether.core.json.JsonParser;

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
import java.util.LinkedHashMap;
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

    private static final Pattern TOML_KV = Pattern.compile(
            "^\\s*([A-Za-z0-9_.-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|(true|false))");
    private static final Pattern INLINE_KV = Pattern.compile(
            "([A-Za-z0-9_.-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    public List<ModMetadata> discoverAndSort(Path modsDir) throws IOException {
        return discoverAndSort(modsDir, null);
    }

    public List<ModMetadata> discoverAndSort(Path modsDir, Path jijExtractRoot) throws IOException {
        if (modsDir == null || !Files.isDirectory(modsDir)) {
            return List.of();
        }
        List<Path> topLevelJars;
        try (Stream<Path> stream = Files.list(modsDir)) {
            topLevelJars = stream
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
        if (topLevelJars.isEmpty()) {
            return List.of();
        }

        Path extractBase = jijExtractRoot != null ? jijExtractRoot : Files.createTempDirectory("aether-jij");
        List<ModMetadata> discovered = new ArrayList<>();
        List<ModMetadata> nestedDiscovered = new ArrayList<>();

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Callable<ModMetadata>> tasks = topLevelJars.stream()
                    .map(jar -> (Callable<ModMetadata>) () -> inspectJar(jar, false))
                    .toList();
            for (Future<ModMetadata> future : executor.invokeAll(tasks)) {
                ModMetadata meta = future.get();
                if (meta != null) {
                    discovered.add(meta);
                }
            }
            List<Callable<List<ModMetadata>>> jijTasks = topLevelJars.stream()
                    .map(jar -> (Callable<List<ModMetadata>>) () -> inspectNestedJars(jar, extractBase))
                    .toList();
            for (Future<List<ModMetadata>> future : executor.invokeAll(jijTasks)) {
                nestedDiscovered.addAll(future.get());
            }
        } catch (Exception e) {
            throw new IOException("Parallel mod discovery failed", e);
        }

        List<ModMetadata> all = new ArrayList<>(discovered);
        all.addAll(nestedDiscovered);
        return topologicalSort(all);
    }

    private List<ModMetadata> inspectNestedJars(Path parentJar, Path extractBase) throws IOException {
        Path subDir = extractBase.resolve(stripExt(parentJar));
        List<Path> extracted = JarInJarExtractor.extractNestedJars(parentJar, subDir);
        List<ModMetadata> result = new ArrayList<>();
        for (Path nested : extracted) {
            ModMetadata meta = inspectJar(nested, true);
            if (meta != null) {
                result.add(meta);
            }
        }
        return result;
    }

    private ModMetadata inspectJar(Path jarPath, boolean nested) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry fabricJson = jar.getJarEntry("fabric.mod.json");
            if (fabricJson != null) {
                return parseFabricMod(jar, fabricJson, jarPath, nested);
            }
            JarEntry neoforgeToml = jar.getJarEntry("META-INF/neoforge.mods.toml");
            if (neoforgeToml != null) {
                return parseForgeMod(jar, neoforgeToml, jarPath, ModType.NEOFORGE, nested);
            }
            JarEntry forgeToml = jar.getJarEntry("META-INF/mods.toml");
            if (forgeToml != null) {
                return parseForgeMod(jar, forgeToml, jarPath, ModType.FORGE, nested);
            }
            if (nested) {
                String fallbackId = "jij_" + stripExt(jarPath).replaceAll("[^A-Za-z0-9_]", "_");
                return new ModMetadata(fallbackId, stripExt(jarPath), "1.0.0", ModType.FORGE, jarPath, List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), true);
            }
            return null;
        }
    }

    private ModMetadata parseFabricMod(JarFile jar, JarEntry entry, Path jarPath, boolean nested) throws IOException {
        String content = readEntry(jar, entry);
        Map<String, Object> root = JsonParser.parseObject(content);

        String id = root.get("id") instanceof String s ? s : stripExt(jarPath);
        String name = root.get("name") instanceof String s ? s : id;
        String version = root.get("version") instanceof String s ? s : "0.0.0";

        List<String> entrypoints = new ArrayList<>();
        if (root.get("entrypoints") instanceof Map<?, ?> epMap) {
            for (String key : List.of("main", "client", "server")) {
                extractEntrypointList(epMap.get(key), entrypoints);
            }
        }

        Map<String, String> depRanges = parseConstraintMap(root.get("depends"));
        Map<String, String> breaksRanges = parseConstraintMap(root.get("breaks"));
        Map<String, String> conflictsRanges = parseConstraintMap(root.get("conflicts"));

        List<String> dependencies = new ArrayList<>();
        for (String depId : depRanges.keySet()) {
            if (!isBuiltinDependency(depId)) {
                dependencies.add(depId);
            }
        }

        List<String> provides = new ArrayList<>();
        if (root.get("provides") instanceof List<?> providesList) {
            for (Object item : providesList) {
                if (item instanceof String s && !s.isBlank()) {
                    provides.add(s);
                }
            }
        }

        List<String> mixinConfigs = new ArrayList<>();
        if (root.get("mixins") instanceof List<?> mixinsList) {
            for (Object item : mixinsList) {
                if (item instanceof String s) {
                    mixinConfigs.add(s);
                } else if (item instanceof Map<?, ?> m && m.get("config") instanceof String cfg) {
                    mixinConfigs.add(cfg);
                }
            }
        }

        Map<String, String> adapters = new LinkedHashMap<>();
        if (root.get("languageAdapters") instanceof Map<?, ?> adapterMap) {
            for (Map.Entry<?, ?> e : adapterMap.entrySet()) {
                adapters.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
            }
        }

        return new ModMetadata(
                id,
                name,
                version,
                ModType.FABRIC,
                jarPath,
                List.copyOf(entrypoints),
                List.copyOf(dependencies),
                List.copyOf(mixinConfigs),
                Map.copyOf(depRanges),
                Map.copyOf(breaksRanges),
                Map.copyOf(conflictsRanges),
                Map.copyOf(adapters),
                nested,
                List.copyOf(provides)
        );
    }

    private static void extractEntrypointList(Object rawList, List<String> out) {
        if (!(rawList instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof String s) {
                out.add(s);
            } else if (item instanceof Map<?, ?> m && m.get("value") instanceof String v) {
                String adapter = m.get("adapter") instanceof String a ? a : "";
                out.add(adapter.isEmpty() || adapter.equals("default") ? v : adapter + "::" + v);
            }
        }
    }

    private static Map<String, String> parseConstraintMap(Object rawObj) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawObj instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                Object val = e.getValue();
                if (val instanceof List<?> list) {
                    StringBuilder joined = new StringBuilder();
                    for (Object item : list) {
                        if (!joined.isEmpty()) {
                            joined.append(" || ");
                        }
                        joined.append(item);
                    }
                    map.put(String.valueOf(e.getKey()), joined.toString());
                } else {
                    map.put(String.valueOf(e.getKey()), String.valueOf(val));
                }
            }
        }
        return map;
    }

    private static boolean isBuiltinDependency(String modId) {
        return switch (modId) {
            case "minecraft", "java", "fabricloader", "mixinextras", "forge", "neoforge", "fml" -> true;
            default -> false;
        };
    }

    private ModMetadata parseForgeMod(JarFile jar, JarEntry entry, Path jarPath, ModType type, boolean nested) throws IOException {
        String content = readEntry(jar, entry);
        String manifestVersion = null;
        List<String> mixinConfigs = new ArrayList<>();
        var manifest = jar.getManifest();
        if (manifest != null) {
            var attrs = manifest.getMainAttributes();
            manifestVersion = attrs.getValue("Implementation-Version");
            String rawMixins = attrs.getValue("MixinConfigs");
            if (rawMixins != null && !rawMixins.isBlank()) {
                for (String item : rawMixins.split(",")) {
                    String trimmed = item.trim();
                    if (!trimmed.isEmpty() && !mixinConfigs.contains(trimmed)) {
                        mixinConfigs.add(trimmed);
                    }
                }
            }
        }

        String modId = null;
        String displayName = null;
        String version = "0.0.0";
        String mainClass = null;
        List<String> provides = new ArrayList<>();
        List<String> dependencies = new ArrayList<>();
        Map<String, String> depRanges = new LinkedHashMap<>();

        String section = "";
        String pendingDepId = null;
        String pendingRange = "*";
        boolean pendingMandatory = true;
        boolean primaryModBlockSeen = false;
        boolean inSecondaryModBlock = false;

        for (String rawLine : content.split("\n")) {
            String line = stripTomlComment(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[")) {
                if ("deps".equals(section) && pendingDepId != null && pendingMandatory && !isBuiltinDependency(pendingDepId)) {
                    if (!dependencies.contains(pendingDepId)) {
                        dependencies.add(pendingDepId);
                    }
                    depRanges.put(pendingDepId, pendingRange);
                }
                pendingDepId = null;
                pendingRange = "*";
                pendingMandatory = true;
                if (line.startsWith("[[dependencies")) {
                    section = "deps";
                } else if (line.startsWith("[[mods]]")) {
                    section = "mods";
                    inSecondaryModBlock = primaryModBlockSeen;
                    primaryModBlockSeen = true;
                } else if (line.startsWith("[[mixins]]")) {
                    section = "mixins";
                } else {
                    section = "other";
                }
                continue;
            }

            if (line.contains("{") && line.contains("modId") && section.isEmpty()) {
                Matcher inline = INLINE_KV.matcher(line);
                while (inline.find()) {
                    String k = inline.group(1);
                    String v = inline.group(2) != null ? inline.group(2) : inline.group(3);
                    if ("modId".equals(k) && modId == null) {
                        modId = v;
                    } else if ("displayName".equals(k) && displayName == null) {
                        displayName = v;
                    } else if ("version".equals(k) && "0.0.0".equals(version)) {
                        version = v;
                    } else if ("mainClass".equals(k) && mainClass == null) {
                        mainClass = v;
                    }
                }
                continue;
            }

            Matcher m = TOML_KV.matcher(line);
            if (!m.find()) {
                continue;
            }
            String key = m.group(1);
            String val = m.group(2) != null ? m.group(2) : (m.group(3) != null ? m.group(3) : m.group(4));
            if (val == null) {
                continue;
            }
            if ("deps".equals(section)) {
                switch (key) {
                    case "modId" -> pendingDepId = val;
                    case "versionRange" -> pendingRange = val;
                    case "mandatory" -> pendingMandatory = !"false".equalsIgnoreCase(val);
                    case "type" -> {
                        if ("optional".equalsIgnoreCase(val) || "discouraged".equalsIgnoreCase(val)) {
                            pendingMandatory = false;
                        }
                    }
                    default -> {}
                }
            } else if ("mixins".equals(section)) {
                if ("config".equals(key) && !mixinConfigs.contains(val)) {
                    mixinConfigs.add(val);
                }
            } else if ("mods".equals(section) || section.isEmpty()) {
                if (inSecondaryModBlock) {
                    if ("modId".equals(key) && !val.equals(modId) && !provides.contains(val)) {
                        provides.add(val);
                    }
                    continue;
                }
                switch (key) {
                    case "modId" -> modId = val;
                    case "displayName" -> displayName = val;
                    case "version" -> version = val;
                    case "mainClass" -> mainClass = val;
                    default -> {}
                }
            }
        }
        if ("deps".equals(section) && pendingDepId != null && pendingMandatory && !isBuiltinDependency(pendingDepId)) {
            if (!dependencies.contains(pendingDepId)) {
                dependencies.add(pendingDepId);
            }
            depRanges.put(pendingDepId, pendingRange);
        }

        if ("${file.jarVersion}".equals(version) || version.contains("${")) {
            version = (manifestVersion != null && !manifestVersion.isBlank()) ? manifestVersion : "1.0.0";
        }
        String id = modId != null ? modId : stripExt(jarPath);
        String name = displayName != null ? displayName : id;
        List<String> entrypoints = mainClass != null ? List.of(mainClass) : scanForForgeModClasses(jar);
        return new ModMetadata(id, name, version, type, jarPath, entrypoints, List.copyOf(dependencies), List.copyOf(mixinConfigs), Map.copyOf(depRanges), Map.of(), Map.of(), Map.of(), nested, List.copyOf(provides));
    }

    private static String stripTomlComment(String line) {
        boolean inDouble = false;
        boolean inSingle = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '#' && !inDouble && !inSingle) {
                return line.substring(0, i);
            }
        }
        return line;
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
            ModMetadata existing = byId.get(mod.id());
            if (existing == null) {
                byId.put(mod.id(), mod);
            } else if (existing.nestedJar() || mod.nestedJar()) {
                if (SemVer.parse(mod.version()).compareTo(SemVer.parse(existing.version())) > 0 && !existing.nestedJar()) {
                    byId.put(mod.id(), mod);
                } else if (existing.nestedJar() && !mod.nestedJar()) {
                    byId.put(mod.id(), mod);
                } else if (existing.nestedJar() && mod.nestedJar() && SemVer.parse(mod.version()).compareTo(SemVer.parse(existing.version())) > 0) {
                    byId.put(mod.id(), mod);
                }
            } else {
                throw new IllegalStateException("Duplicate mod id detected: " + mod.id());
            }
        }

        List<ModMetadata> uniqueMods = new ArrayList<>(byId.values());
        uniqueMods.sort(Comparator.comparing(ModMetadata::id));

        Map<String, ModMetadata> resolvedLookup = new HashMap<>(byId);
        for (ModMetadata mod : uniqueMods) {
            for (String alias : mod.provides()) {
                resolvedLookup.putIfAbsent(alias, mod);
            }
        }

        for (ModMetadata mod : uniqueMods) {
            for (Map.Entry<String, String> e : mod.breaksRanges().entrySet()) {
                ModMetadata target = resolvedLookup.get(e.getKey());
                if (target != null && SemVer.matches(target.version(), e.getValue())) {
                    throw new IllegalStateException("Mod '" + mod.id() + "' breaks '" + target.id() + "' version " + target.version() + " (matches " + e.getValue() + ")");
                }
            }
            for (Map.Entry<String, String> e : mod.conflictsRanges().entrySet()) {
                ModMetadata target = resolvedLookup.get(e.getKey());
                if (target != null && SemVer.matches(target.version(), e.getValue())) {
                    throw new IllegalStateException("Mod '" + mod.id() + "' conflicts with '" + target.id() + "' version " + target.version());
                }
            }
        }

        Map<String, Integer> inDegree = new HashMap<>();
        Map<String, Set<String>> dependents = new HashMap<>();
        for (ModMetadata mod : uniqueMods) {
            inDegree.putIfAbsent(mod.id(), 0);
            for (String dep : mod.dependencies()) {
                ModMetadata depMeta = resolvedLookup.get(dep);
                if (depMeta == null) {
                    throw new IllegalStateException("Mod '" + mod.id() + "' requires missing dependency '" + dep + "'");
                }
                String reqRange = mod.dependencyRanges().getOrDefault(dep, "*");
                if (!reqRange.startsWith("[") && !reqRange.startsWith("(") && !SemVer.matches(depMeta.version(), reqRange)) {
                    throw new IllegalStateException("Mod '" + mod.id() + "' requires '" + dep + "' " + reqRange + " but found " + depMeta.version());
                }
                if (!depMeta.id().equals(mod.id()) && dependents.computeIfAbsent(depMeta.id(), _ -> new HashSet<>()).add(mod.id())) {
                    inDegree.merge(mod.id(), 1, Integer::sum);
                }
            }
        }

        Queue<String> ready = new ArrayDeque<>();
        for (ModMetadata mod : uniqueMods) {
            if (inDegree.get(mod.id()) == 0) {
                ready.add(mod.id());
            }
        }

        List<ModMetadata> ordered = new ArrayList<>(uniqueMods.size());
        Set<String> visited = new HashSet<>();
        while (!ready.isEmpty()) {
            String current = ready.poll();
            if (!visited.add(current)) {
                continue;
            }
            ordered.add(byId.get(current));
            for (String next : dependents.getOrDefault(current, Set.of())) {
                int remaining = inDegree.merge(next, -1, Integer::sum);
                if (remaining == 0) {
                    ready.add(next);
                }
            }
        }

        if (ordered.size() != uniqueMods.size()) {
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
