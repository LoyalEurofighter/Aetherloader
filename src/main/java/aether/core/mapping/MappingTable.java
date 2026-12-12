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
        return methodMappings.getOrDefault(ownerInternalName + "#" + name + descriptor, name);
    }

    public String remapField(String ownerInternalName, String name, String descriptor) {
        return fieldMappings.getOrDefault(ownerInternalName + "#" + name + ":" + descriptor, name);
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
}
