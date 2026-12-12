package aether.core.access;

import aether.core.discovery.ModMetadata;
import aether.core.mapping.ClassHierarchyGraph;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.AccessFlags;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class AccessWidenerEngine {

    public enum Modifier {
        PUBLIC,
        PROTECTED,
        REMOVE_FINAL,
        ADD_FINAL
    }

    private final Map<String, EnumSet<Modifier>> classRules = new ConcurrentHashMap<>();
    private final Map<String, EnumSet<Modifier>> fieldRules = new ConcurrentHashMap<>();
    private final Map<String, EnumSet<Modifier>> methodRules = new ConcurrentHashMap<>();
    private final Set<String> allFieldsWildcard = ConcurrentHashMap.newKeySet();
    private final Set<String> allMethodsWildcard = ConcurrentHashMap.newKeySet();
    private final Map<String, EnumSet<Modifier>> wildcardFieldModifiers = new ConcurrentHashMap<>();
    private final Map<String, EnumSet<Modifier>> wildcardMethodModifiers = new ConcurrentHashMap<>();
    private ClassHierarchyGraph hierarchy;

    public void attachHierarchy(ClassHierarchyGraph hierarchy) {
        this.hierarchy = hierarchy;
    }

    public void loadFromMods(List<ModMetadata> mods) throws IOException {
        for (ModMetadata mod : mods) {
            try (JarFile jar = new JarFile(mod.jarPath().toFile())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (name.endsWith(".accesswidener")) {
                        parseFabricAccessWidener(read(jar, entry));
                    } else if (name.equals("META-INF/accesstransformer.cfg")) {
                        parseForgeAccessTransformer(read(jar, entry));
                    }
                }
            }
        }
    }

    public void parseFabricAccessWidener(String content) {
        for (String raw : content.split("\n")) {
            int hashIdx = raw.indexOf('#');
            String line = (hashIdx >= 0 ? raw.substring(0, hashIdx) : raw).trim();
            if (line.isEmpty() || line.startsWith("accessWidener")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            String accessMode = parts[0].replace("transitive-", "");
            EnumSet<Modifier> mods = EnumSet.noneOf(Modifier.class);
            switch (accessMode) {
                case "accessible", "extendable" -> {
                    mods.add(Modifier.PUBLIC);
                    mods.add(Modifier.REMOVE_FINAL);
                }
                case "mutable" -> mods.add(Modifier.REMOVE_FINAL);
                default -> mods.add(Modifier.PUBLIC);
            }

            String targetType = parts[1];
            String owner = parts[2].replace('/', '.');
            switch (targetType) {
                case "class" -> mergeRule(classRules, owner, mods);
                case "field" -> {
                    if (parts.length >= 4) {
                        mergeRule(fieldRules, owner + "#" + parts[3], mods);
                    }
                }
                case "method" -> {
                    if (parts.length >= 4) {
                        mergeRule(methodRules, owner + "#" + parts[3], mods);
                    }
                }
                default -> {}
            }
        }
    }

    public void parseForgeAccessTransformer(String content) {
        for (String raw : content.split("\n")) {
            int hashIdx = raw.indexOf('#');
            String line = (hashIdx >= 0 ? raw.substring(0, hashIdx) : raw).trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2) {
                continue;
            }
            EnumSet<Modifier> mods = parseForgeModifiers(parts[0]);
            String owner = parts[1].replace('/', '.');
            if (parts.length == 2) {
                mergeRule(classRules, owner, mods);
            } else {
                String member = parts[2];
                if (member.equals("*")) {
                    allFieldsWildcard.add(owner);
                    mergeRule(wildcardFieldModifiers, owner, mods);
                } else if (member.equals("*()")) {
                    allMethodsWildcard.add(owner);
                    mergeRule(wildcardMethodModifiers, owner, mods);
                } else {
                    int paren = member.indexOf('(');
                    if (paren > 0) {
                        mergeRule(methodRules, owner + "#" + member.substring(0, paren), mods);
                    } else {
                        mergeRule(fieldRules, owner + "#" + member, mods);
                    }
                }
            }
        }
    }

    private EnumSet<Modifier> parseForgeModifiers(String token) {
        EnumSet<Modifier> set = EnumSet.noneOf(Modifier.class);
        if (token.startsWith("public")) {
            set.add(Modifier.PUBLIC);
        } else if (token.startsWith("protected")) {
            set.add(Modifier.PROTECTED);
        }
        if (token.endsWith("-f")) {
            set.add(Modifier.REMOVE_FINAL);
        } else if (token.endsWith("+f")) {
            set.add(Modifier.ADD_FINAL);
        }
        if (set.isEmpty()) {
            set.add(Modifier.PUBLIC);
        }
        return set;
    }

    public boolean affects(String className) {
        if (classRules.containsKey(className)
                || allFieldsWildcard.contains(className)
                || allMethodsWildcard.contains(className)) {
            return true;
        }
        String prefix = className + "#";
        if (fieldRules.keySet().stream().anyMatch(k -> k.startsWith(prefix))
                || methodRules.keySet().stream().anyMatch(k -> k.startsWith(prefix))) {
            return true;
        }
        if (hierarchy != null) {
            for (String superInternal : hierarchy.superTypesBfs(className.replace('.', '/'))) {
                String superDot = superInternal.replace('/', '.');
                if (!superDot.equals(className) && affectsDirect(superDot)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean affectsDirect(String className) {
        if (classRules.containsKey(className) || allFieldsWildcard.contains(className) || allMethodsWildcard.contains(className)) {
            return true;
        }
        String prefix = className + "#";
        return fieldRules.keySet().stream().anyMatch(k -> k.startsWith(prefix))
                || methodRules.keySet().stream().anyMatch(k -> k.startsWith(prefix));
    }

    public byte[] transform(String className, byte[] rawBytes) {
        if (!affects(className)) {
            return rawBytes;
        }
        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(rawBytes);
        EnumSet<Modifier> clsMods = classRules.get(className);

        ClassTransform transform = (builder, element) -> {
            if (element instanceof AccessFlags flags && clsMods != null) {
                builder.withFlags(applyModifiers(flags.flagsMask(), clsMods));
                return;
            }
            if (element instanceof FieldModel fm) {
                EnumSet<Modifier> fMods = resolveFieldModifiers(className, fm.fieldName().stringValue());
                if (fMods != null) {
                    int mask = applyModifiers(fm.flags().flagsMask(), fMods);
                    builder.withField(fm.fieldName(), fm.fieldType(), fb -> fb.withFlags(mask));
                    return;
                }
            }
            if (element instanceof MethodModel mm) {
                EnumSet<Modifier> mMods = resolveMethodModifiers(className, mm.methodName().stringValue());
                if (mMods != null) {
                    int mask = applyModifiers(mm.flags().flagsMask(), mMods);
                    builder.transformMethod(mm, (mb, me) -> {
                        if (me instanceof AccessFlags) {
                            mb.withFlags(mask);
                        } else {
                            mb.with(me);
                        }
                    });
                    return;
                }
            }
            builder.with(element);
        };

        return cf.transformClass(model, transform);
    }

    private EnumSet<Modifier> resolveFieldModifiers(String className, String fieldName) {
        EnumSet<Modifier> combined = EnumSet.noneOf(Modifier.class);
        addIfPresent(combined, fieldRules.get(className + "#" + fieldName));
        if (allFieldsWildcard.contains(className)) {
            addIfPresent(combined, wildcardFieldModifiers.get(className));
        }
        if (hierarchy != null) {
            for (String sup : hierarchy.superTypesBfs(className.replace('.', '/'))) {
                String supDot = sup.replace('/', '.');
                if (!supDot.equals(className)) {
                    addIfPresent(combined, fieldRules.get(supDot + "#" + fieldName));
                    addIfPresent(combined, wildcardFieldModifiers.get(supDot));
                }
            }
        }
        return combined.isEmpty() ? null : combined;
    }

    private EnumSet<Modifier> resolveMethodModifiers(String className, String methodName) {
        EnumSet<Modifier> combined = EnumSet.noneOf(Modifier.class);
        addIfPresent(combined, methodRules.get(className + "#" + methodName));
        if (allMethodsWildcard.contains(className)) {
            addIfPresent(combined, wildcardMethodModifiers.get(className));
        }
        if (hierarchy != null) {
            for (String sup : hierarchy.superTypesBfs(className.replace('.', '/'))) {
                String supDot = sup.replace('/', '.');
                if (!supDot.equals(className)) {
                    addIfPresent(combined, methodRules.get(supDot + "#" + methodName));
                    addIfPresent(combined, wildcardMethodModifiers.get(supDot));
                }
            }
        }
        return combined.isEmpty() ? null : combined;
    }

    private static int applyModifiers(int origMask, EnumSet<Modifier> mods) {
        int mask = origMask;
        if (mods.contains(Modifier.PUBLIC)) {
            mask = (mask & ~0x0006) | 0x0001;
        } else if (mods.contains(Modifier.PROTECTED)) {
            mask = (mask & ~0x0002) | 0x0004;
        }
        if (mods.contains(Modifier.REMOVE_FINAL)) {
            mask = mask & ~0x0010;
        } else if (mods.contains(Modifier.ADD_FINAL)) {
            mask = mask | 0x0010;
        }
        return mask;
    }

    private static void addIfPresent(EnumSet<Modifier> dst, EnumSet<Modifier> src) {
        if (src != null) {
            dst.addAll(src);
        }
    }

    private static void mergeRule(Map<String, EnumSet<Modifier>> map, String key, EnumSet<Modifier> mods) {
        map.merge(key, mods, (a, b) -> {
            EnumSet<Modifier> copy = EnumSet.copyOf(a);
            copy.addAll(b);
            return copy;
        });
    }

    private static String read(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
