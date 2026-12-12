package aether.core.access;

import aether.core.discovery.ModMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.AccessFlags;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class AccessWidenerEngine {

    private final Set<String> widenedClasses = ConcurrentHashMap.newKeySet();
    private final Set<String> widenedFields = ConcurrentHashMap.newKeySet();
    private final Set<String> widenedMethods = ConcurrentHashMap.newKeySet();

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
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("accessWidener")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            String targetType = parts[1];
            String owner = parts[2].replace('/', '.');
            switch (targetType) {
                case "class" -> widenedClasses.add(owner);
                case "field" -> {
                    if (parts.length >= 4) {
                        widenedFields.add(owner + "#" + parts[3]);
                    }
                }
                case "method" -> {
                    if (parts.length >= 4) {
                        widenedMethods.add(owner + "#" + parts[3]);
                    }
                }
                default -> {}
            }
        }
    }

    public void parseForgeAccessTransformer(String content) {
        for (String raw : content.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2) {
                continue;
            }
            String owner = parts[1].replace('/', '.');
            if (parts.length == 2) {
                widenedClasses.add(owner);
            } else {
                String member = parts[2];
                int paren = member.indexOf('(');
                if (paren > 0) {
                    widenedMethods.add(owner + "#" + member.substring(0, paren));
                } else {
                    widenedFields.add(owner + "#" + member);
                }
            }
        }
    }

    public boolean affects(String className) {
        if (widenedClasses.contains(className)) {
            return true;
        }
        String prefix = className + "#";
        return widenedFields.stream().anyMatch(k -> k.startsWith(prefix))
                || widenedMethods.stream().anyMatch(k -> k.startsWith(prefix));
    }

    public byte[] transform(String className, byte[] rawBytes) {
        if (!affects(className)) {
            return rawBytes;
        }
        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(rawBytes);

        ClassTransform transform = (builder, element) -> {
            if (element instanceof AccessFlags flags && widenedClasses.contains(className)) {
                int mask = (flags.flagsMask() & ~0x0016) | 0x0001;
                builder.withFlags(mask);
                return;
            }
            if (element instanceof FieldModel fm && widenedFields.contains(className + "#" + fm.fieldName().stringValue())) {
                int mask = (fm.flags().flagsMask() & ~0x0016) | 0x0001;
                builder.withField(fm.fieldName(), fm.fieldType(), fb -> fb.withFlags(mask));
                return;
            }
            if (element instanceof MethodModel mm && widenedMethods.contains(className + "#" + mm.methodName().stringValue())) {
                int mask = (mm.flags().flagsMask() & ~0x0016) | 0x0001;
                builder.transformMethod(mm, (mb, me) -> {
                    if (me instanceof AccessFlags) {
                        mb.withFlags(mask);
                    } else {
                        mb.with(me);
                    }
                });
                return;
            }
            builder.with(element);
        };

        return cf.transformClass(model, transform);
    }

    private static String read(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
