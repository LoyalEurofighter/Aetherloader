package aether.core.mapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class MappingTable {

    private final Map<String, String> classMappings = new HashMap<>();
    private final Map<String, String> methodMappings = new HashMap<>();
    private final Map<String, String> fieldMappings = new HashMap<>();
    private String sourceNamespace;
    private String targetNamespace;

    public String sourceNamespace() {
        return sourceNamespace;
    }

    public String targetNamespace() {
        return targetNamespace;
    }

    public int classCount() {
        return classMappings.size();
    }

    public int methodCount() {
        return methodMappings.size();
    }

    public int fieldCount() {
        return fieldMappings.size();
    }

    public void mapClass(String sourceInternalName, String targetInternalName) {
        classMappings.put(sourceInternalName, targetInternalName);
    }

    public void mapMethod(String ownerInternalName, String sourceName, String descriptor, String targetName) {
        methodMappings.put(ownerInternalName + "#" + sourceName + descriptor, targetName);
    }

    public void mapField(String ownerInternalName, String sourceName, String descriptor, String targetName) {
        fieldMappings.put(ownerInternalName + "#" + sourceName + ":" + descriptor, targetName);
    }

    public String remapClass(String internalName) {
        return classMappings.getOrDefault(internalName, internalName);
    }

    public String remapMethod(String ownerInternalName, String name, String descriptor) {
        String exact = methodMappings.get(ownerInternalName + "#" + name + descriptor);
        if (exact != null) {
            return exact;
        }
        return methodMappings.getOrDefault(ownerInternalName + "#" + name + "*", name);
    }

    public String remapField(String ownerInternalName, String name, String descriptor) {
        String exact = fieldMappings.get(ownerInternalName + "#" + name + ":" + descriptor);
        if (exact != null) {
            return exact;
        }
        return fieldMappings.getOrDefault(ownerInternalName + "#" + name + ":*", name);
    }

    public String remapDescriptor(String descriptor) {
        StringBuilder out = new StringBuilder(descriptor.length());
        int i = 0;
        while (i < descriptor.length()) {
            char c = descriptor.charAt(i);
            if (c == 'L') {
                int semi = descriptor.indexOf(';', i);
                if (semi > i) {
                    String internalName = descriptor.substring(i + 1, semi);
                    out.append('L').append(remapClass(internalName)).append(';');
                    i = semi + 1;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    public boolean isEmpty() {
        return classMappings.isEmpty() && methodMappings.isEmpty() && fieldMappings.isEmpty();
    }

    public void mergeFrom(MappingTable other) {
        this.classMappings.putAll(other.classMappings);
        this.methodMappings.putAll(other.methodMappings);
        this.fieldMappings.putAll(other.fieldMappings);
    }

    public MappingTable reverse() {
        MappingTable reversed = new MappingTable();
        reversed.sourceNamespace = this.targetNamespace;
        reversed.targetNamespace = this.sourceNamespace;
        for (Map.Entry<String, String> entry : classMappings.entrySet()) {
            reversed.mapClass(entry.getValue(), entry.getKey());
        }
        for (Map.Entry<String, String> entry : methodMappings.entrySet()) {
            String key = entry.getKey();
            String dstName = entry.getValue();
            int hash = key.indexOf('#');
            if (hash <= 0) {
                continue;
            }
            String owner = key.substring(0, hash);
            String rest = key.substring(hash + 1);
            String srcName;
            String desc;
            if (rest.endsWith("*")) {
                srcName = rest.substring(0, rest.length() - 1);
                desc = "*";
            } else {
                int paren = rest.indexOf('(');
                if (paren < 0) {
                    continue;
                }
                srcName = rest.substring(0, paren);
                desc = rest.substring(paren);
            }
            String newOwner = remapClass(owner);
            String newDesc = "*".equals(desc) ? "*" : remapDescriptor(desc);
            reversed.mapMethod(newOwner, dstName, newDesc, srcName);
        }
        for (Map.Entry<String, String> entry : fieldMappings.entrySet()) {
            String key = entry.getKey();
            String dstName = entry.getValue();
            int hash = key.indexOf('#');
            int colon = key.indexOf(':', hash + 1);
            if (hash <= 0 || colon < 0) {
                continue;
            }
            String owner = key.substring(0, hash);
            String srcName = key.substring(hash + 1, colon);
            String desc = key.substring(colon + 1);
            String newOwner = remapClass(owner);
            String newDesc = "*".equals(desc) ? "*" : remapDescriptor(desc);
            reversed.mapField(newOwner, dstName, newDesc, srcName);
        }
        return reversed;
    }

    public static MappingTable loadFromPath(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".jar") || name.endsWith(".zip")) {
            try (JarFile jar = new JarFile(path.toFile())) {
                JarEntry entry = jar.getJarEntry("mappings/mappings.tiny");
                if (entry == null) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        JarEntry candidate = entries.nextElement();
                        if (!candidate.isDirectory() && candidate.getName().endsWith(".tiny")) {
                            entry = candidate;
                            break;
                        }
                    }
                }
                if (entry == null) {
                    throw new IOException("No .tiny mapping entry found in " + path);
                }
                try (InputStream in = jar.getInputStream(entry)) {
                    return parseAuto(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return parseAuto(Files.readString(path, StandardCharsets.UTF_8));
    }

    public static MappingTable parseAuto(String content) {
        for (String line : content.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            if (line.startsWith("v1\t")) {
                return parseTinyV1(content);
            }
            if (line.startsWith("tiny\t")) {
                return parseTinyV2(content);
            }
            if (line.startsWith("tsrg2 ")) {
                return parseTsrg2(content);
            }
            break;
        }
        return parseProGuard(content);
    }

    public static MappingTable parseTinyV1(String tinyContent) {
        MappingTable table = new MappingTable();
        for (String line : tinyContent.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            if (line.startsWith("v1\t")) {
                String[] parts = line.split("\t");
                if (parts.length >= 3) {
                    table.sourceNamespace = parts[1];
                    table.targetNamespace = parts[2];
                }
                continue;
            }
            String[] parts = line.split("\t");
            if (parts.length == 0) {
                continue;
            }
            switch (parts[0]) {
                case "CLASS" -> {
                    if (parts.length >= 3) {
                        table.mapClass(parts[1], parts[2]);
                    }
                }
                case "FIELD" -> {
                    if (parts.length >= 5) {
                        table.mapField(parts[1], parts[3], parts[2], parts[4]);
                    }
                }
                case "METHOD" -> {
                    if (parts.length >= 5) {
                        table.mapMethod(parts[1], parts[3], parts[2], parts[4]);
                    }
                }
                default -> {}
            }
        }
        return table;
    }

    public static MappingTable parseTinyV2(String tinyContent) {
        MappingTable table = new MappingTable();
        String currentClass = null;
        for (String line : tinyContent.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            if (line.startsWith("tiny\t")) {
                String[] parts = line.split("\t");
                if (parts.length >= 5) {
                    table.sourceNamespace = parts[3];
                    table.targetNamespace = parts[4];
                }
                continue;
            }
            if (line.startsWith("c\t")) {
                String[] parts = line.split("\t");
                if (parts.length >= 3) {
                    currentClass = parts[1];
                    table.mapClass(parts[1], parts[2]);
                }
            } else if (line.startsWith("\tm\t") && currentClass != null) {
                String[] parts = line.trim().split("\t");
                if (parts.length >= 4) {
                    table.mapMethod(currentClass, parts[2], parts[1], parts[3]);
                }
            } else if (line.startsWith("\tf\t") && currentClass != null) {
                String[] parts = line.trim().split("\t");
                if (parts.length >= 4) {
                    table.mapField(currentClass, parts[2], parts[1], parts[3]);
                }
            }
        }
        return table;
    }

    public static MappingTable parseTsrg2(String tsrgContent) {
        MappingTable table = new MappingTable();
        String currentClass = null;
        for (String rawLine : tsrgContent.split("\n")) {
            if (rawLine.isBlank() || rawLine.startsWith("tsrg2 ")) {
                continue;
            }
            if (!rawLine.startsWith("\t")) {
                String[] parts = rawLine.trim().split("\\s+");
                if (parts.length >= 2) {
                    currentClass = parts[0];
                    table.mapClass(parts[0], parts[1]);
                }
            } else if (currentClass != null) {
                String[] parts = rawLine.trim().split("\\s+");
                if (parts.length >= 3 && parts[1].startsWith("(")) {
                    table.mapMethod(currentClass, parts[0], parts[1], parts[2]);
                } else if (parts.length >= 2) {
                    table.mapField(currentClass, parts[0], "*", parts[1]);
                }
            }
        }
        return table;
    }

    public static MappingTable parseProGuard(String proguardContent) {
        MappingTable table = new MappingTable();
        String currentObfClass = null;
        for (String rawLine : proguardContent.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (!rawLine.startsWith(" ") && line.endsWith(":") && line.contains(" -> ")) {
                String[] parts = line.substring(0, line.length() - 1).split(" -> ");
                if (parts.length == 2) {
                    String named = parts[0].trim().replace('.', '/');
                    String obf = parts[1].trim().replace('.', '/');
                    currentObfClass = obf;
                    table.mapClass(obf, named);
                }
            } else if (currentObfClass != null && line.contains(" -> ")) {
                String[] parts = line.split(" -> ");
                if (parts.length == 2) {
                    String left = parts[0].trim();
                    String obfName = parts[1].trim();
                    int colon = left.lastIndexOf(':');
                    if (colon >= 0) {
                        left = left.substring(colon + 1).trim();
                    }
                    int paren = left.indexOf('(');
                    if (paren > 0) {
                        int space = left.lastIndexOf(' ', paren);
                        if (space > 0) {
                            String namedMethod = left.substring(space + 1, paren).trim();
                            table.mapMethod(currentObfClass, obfName, "*", namedMethod);
                        }
                    } else {
                        int space = left.lastIndexOf(' ');
                        if (space > 0) {
                            String namedField = left.substring(space + 1).trim();
                            table.mapField(currentObfClass, obfName, "*", namedField);
                        }
                    }
                }
            }
        }
        return table;
    }
}
