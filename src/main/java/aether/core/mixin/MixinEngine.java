package aether.core.mixin;

import aether.core.discovery.ModMetadata;
import aether.core.json.JsonParser;
import aether.core.mapping.ClassHierarchyGraph;
import aether.core.mapping.MappingTable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MixinEngine {

    public enum InjectionPoint {
        HEAD,
        TAIL,
        RETURN,
        INVOKE,
        FIELD
    }

    public enum Kind {
        INJECT,
        REDIRECT,
        MODIFY_ARG,
        MODIFY_VARIABLE,
        MODIFY_CONSTANT,
        OVERWRITE,
        ACCESSOR,
        INVOKER,
        WRAP_OPERATION,
        WRAP_WITH_CONDITION,
        MODIFY_EXPRESSION_VALUE
    }

    public record Hook(
            String targetClass,
            String targetMethod,
            String targetDescriptor,
            InjectionPoint point,
            Kind kind,
            String hookOwnerInternalName,
            String hookMethodName,
            String hookMethodDescriptor,
            boolean cancellable,
            String atTargetOwner,
            String atTargetName,
            String atTargetDescriptor,
            int argOrVarIndex,
            int ordinal,
            String constantMatch,
            int priority
    ) {
        public Hook(
                String targetClass,
                String targetMethod,
                String targetDescriptor,
                InjectionPoint point,
                String hookOwnerInternalName,
                String hookMethodName
        ) {
            this(
                    targetClass,
                    targetMethod,
                    targetDescriptor,
                    point,
                    Kind.INJECT,
                    hookOwnerInternalName,
                    hookMethodName,
                    "()V",
                    false,
                    "",
                    "",
                    "",
                    -1,
                    -1,
                    "",
                    1000
            );
        }
    }

    private static final Pattern HOOK_OBJECT = Pattern.compile("\\{([^{}]*)}", Pattern.DOTALL);
    private static final Pattern JSON_KV = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<Hook>> hooksByClass = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> overwriteClaims = new ConcurrentHashMap<>();

    public void loadMixinConfigs(List<ModMetadata> mods) throws IOException {
        loadMixinConfigs(mods, null, null);
    }

    public void loadMixinConfigs(List<ModMetadata> mods, MappingTable mappings, ClassHierarchyGraph hierarchy) throws IOException {
        for (ModMetadata mod : mods) {
            if (mod.mixinConfigs().isEmpty()) {
                continue;
            }
            try (JarFile jar = new JarFile(mod.jarPath().toFile())) {
                for (String configPath : mod.mixinConfigs()) {
                    JarEntry entry = jar.getJarEntry(configPath);
                    if (entry == null) {
                        continue;
                    }
                    String json;
                    try (InputStream in = jar.getInputStream(entry)) {
                        json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    parseAndRegisterConfig(jar, json, mappings, hierarchy);
                }
            }
        }
    }

    private void parseAndRegisterConfig(JarFile jar, String json, MappingTable mappings, ClassHierarchyGraph hierarchy) throws IOException {
        if (json.contains("\"hooks\"")) {
            parseLegacyHooksConfig(json);
        }
        Map<String, Object> root = JsonParser.parseObject(json);
        String pkg = root.get("package") instanceof String p ? p.replace('.', '/') : "";
        RefmapTable refmap = new RefmapTable();
        if (root.get("refmap") instanceof String refmapPath) {
            JarEntry refEntry = jar.getJarEntry(refmapPath);
            if (refEntry != null) {
                try (InputStream in = jar.getInputStream(refEntry)) {
                    refmap = RefmapTable.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        registerMixinList(jar, pkg, root.get("mixins"), refmap, mappings, hierarchy);
        registerMixinList(jar, pkg, root.get("client"), refmap, mappings, hierarchy);
        registerMixinList(jar, pkg, root.get("server"), refmap, mappings, hierarchy);
    }

    private void registerMixinList(
            JarFile jar,
            String pkg,
            Object listObj,
            RefmapTable refmap,
            MappingTable mappings,
            ClassHierarchyGraph hierarchy
    ) throws IOException {
        if (!(listObj instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (!(item instanceof String clsName)) {
                continue;
            }
            String rel = clsName.replace('.', '/');
            String fullInternal = pkg.isEmpty() ? rel : pkg + "/" + rel;
            JarEntry clsEntry = jar.getJarEntry(fullInternal + ".class");
            if (clsEntry == null) {
                clsEntry = jar.getJarEntry(rel + ".class");
            }
            if (clsEntry != null) {
                try (InputStream in = jar.getInputStream(clsEntry)) {
                    registerMixinClass(in.readAllBytes(), refmap, mappings, hierarchy);
                }
            }
        }
    }

    public MixinProcessor.ParsedMixin registerMixinClass(
            byte[] mixinClassBytes,
            RefmapTable refmap,
            MappingTable mappings,
            ClassHierarchyGraph hierarchy
    ) {
        MixinProcessor.ParsedMixin parsed = MixinProcessor.processClassBytes(mixinClassBytes, refmap, mappings, hierarchy);
        for (Hook h : parsed.hooks()) {
            registerHook(h);
        }
        return parsed;
    }

    private void parseLegacyHooksConfig(String json) {
        int hooksIdx = json.indexOf("\"hooks\"");
        if (hooksIdx < 0) {
            return;
        }
        String sub = json.substring(hooksIdx);
        Matcher objMatcher = HOOK_OBJECT.matcher(sub);
        while (objMatcher.find()) {
            Map<String, String> fields = new HashMap<>();
            Matcher kv = JSON_KV.matcher(objMatcher.group(1));
            while (kv.find()) {
                fields.put(kv.group(1), kv.group(2));
            }
            String targetClass = fields.get("targetClass");
            String targetMethod = fields.get("targetMethod");
            String targetDesc = fields.get("targetDescriptor");
            String point = fields.getOrDefault("point", "HEAD");
            String hookOwner = fields.get("hookOwner");
            String hookMethod = fields.get("hookMethod");
            if (targetClass != null && targetMethod != null && targetDesc != null && hookOwner != null && hookMethod != null) {
                registerHook(new Hook(
                        targetClass,
                        targetMethod,
                        targetDesc,
                        InjectionPoint.valueOf(point.toUpperCase()),
                        hookOwner,
                        hookMethod
                ));
            }
        }
    }

    public void registerHook(Hook hook) {
        if (hook.kind() == Kind.OVERWRITE) {
            String key = hook.targetClass() + "#" + hook.targetMethod() + hook.targetDescriptor();
            String existing = overwriteClaims.putIfAbsent(key, hook.hookOwnerInternalName());
            if (existing != null && !existing.equals(hook.hookOwnerInternalName())) {
                throw new IllegalStateException("Mixin @Overwrite conflict on " + key + ": claimed by " + existing + " and " + hook.hookOwnerInternalName());
            }
        }
        CopyOnWriteArrayList<Hook> list = hooksByClass.computeIfAbsent(hook.targetClass(), _ -> new CopyOnWriteArrayList<>());
        list.add(hook);
    }

    public boolean hasHooks(String className) {
        List<Hook> hooks = hooksByClass.get(className);
        return hooks != null && !hooks.isEmpty();
    }

    public List<Hook> hooksFor(String className) {
        List<Hook> hooks = hooksByClass.get(className);
        if (hooks == null || hooks.isEmpty()) {
            return List.of();
        }
        return hooks.stream()
                .sorted(Comparator.comparingInt(Hook::priority))
                .toList();
    }

    public String fingerprint(String className) {
        List<Hook> hooks = hooksFor(className);
        if (hooks.isEmpty()) {
            return "no-hooks";
        }
        StringBuilder sb = new StringBuilder();
        for (Hook h : hooks) {
            sb.append(h.kind()).append(':')
                    .append(h.targetMethod()).append(h.targetDescriptor())
                    .append('@').append(h.point())
                    .append("->").append(h.hookOwnerInternalName()).append('#').append(h.hookMethodName()).append(';');
        }
        return sb.toString();
    }

    public byte[] transform(String className, byte[] classBytes) {
        List<Hook> hooks = hooksFor(className);
        if (hooks.isEmpty()) {
            return classBytes;
        }
        return MixinTransformer.transform(classBytes, hooks);
    }
}
