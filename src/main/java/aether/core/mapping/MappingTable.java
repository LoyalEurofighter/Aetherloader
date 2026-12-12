package aether.core.mapping;

import java.util.HashMap;
import java.util.Map;

public final class MappingTable {

    private final Map<String, String> classMappings = new HashMap<>();
    private final Map<String, String> methodMappings = new HashMap<>();
    private final Map<String, String> fieldMappings = new HashMap<>();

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

    public static MappingTable parseTinyV2(String tinyContent) {
        MappingTable table = new MappingTable();
        String currentClass = null;
        for (String line : tinyContent.split("\n")) {
            if (line.isBlank() || line.startsWith("tiny\t")) {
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
