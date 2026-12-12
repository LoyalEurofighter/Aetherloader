package aether.core.mixin;

import aether.core.json.JsonParser;
import aether.core.mapping.ClassHierarchyGraph;
import aether.core.mapping.MappingTable;

import java.util.HashMap;
import java.util.Map;

public final class RefmapTable {

    public record TargetMember(String ownerInternalName, String name, String descriptor) {
        public static TargetMember parse(String refString, String defaultOwnerInternalName) {
            if (refString == null || refString.isEmpty()) {
                return new TargetMember(defaultOwnerInternalName, "", "");
            }
            String owner = defaultOwnerInternalName;
            String rest = refString;
            int semi = rest.indexOf(';');
            if (rest.startsWith("L") && semi > 1) {
                owner = rest.substring(1, semi);
                rest = rest.substring(semi + 1);
            }
            int paren = rest.indexOf('(');
            if (paren >= 0) {
                return new TargetMember(owner, rest.substring(0, paren), rest.substring(paren));
            }
            int colon = rest.indexOf(':');
            if (colon >= 0) {
                return new TargetMember(owner, rest.substring(0, colon), rest.substring(colon + 1));
            }
            return new TargetMember(owner, rest, "");
        }
    }

    private final Map<String, Map<String, String>> mappingsByMixin = new HashMap<>();

    public static RefmapTable parse(String jsonContent) {
        RefmapTable table = new RefmapTable();
        if (jsonContent == null || jsonContent.isBlank()) {
            return table;
        }
        Map<String, Object> root = JsonParser.parseObject(jsonContent);
        mergeSection(table, root.get("mappings"));
        if (root.get("data") instanceof Map<?, ?> dataMap) {
            for (Object section : dataMap.values()) {
                mergeSection(table, section);
            }
        }
        return table;
    }

    private static void mergeSection(RefmapTable table, Object sectionObj) {
        if (!(sectionObj instanceof Map<?, ?> section)) {
            return;
        }
        for (Map.Entry<?, ?> entry : section.entrySet()) {
            String mixinClass = String.valueOf(entry.getKey()).replace('.', '/');
            if (entry.getValue() instanceof Map<?, ?> refEntries) {
                Map<String, String> targetMap = table.mappingsByMixin.computeIfAbsent(mixinClass, _ -> new HashMap<>());
                for (Map.Entry<?, ?> ref : refEntries.entrySet()) {
                    targetMap.put(String.valueOf(ref.getKey()), String.valueOf(ref.getValue()));
                }
            }
        }
    }

    public String resolveRaw(String mixinInternalName, String key) {
        Map<String, String> map = mappingsByMixin.get(mixinInternalName.replace('.', '/'));
        if (map == null) {
            return key;
        }
        return map.getOrDefault(key, key);
    }

    public TargetMember resolveToRuntime(
            String mixinInternalName,
            String keyOrSignature,
            String defaultOwnerInternal,
            MappingTable mappingTable,
            ClassHierarchyGraph hierarchy
    ) {
        String rawRef = resolveRaw(mixinInternalName, keyOrSignature);
        TargetMember parsed = TargetMember.parse(rawRef, defaultOwnerInternal);
        if (mappingTable == null || mappingTable.isEmpty()) {
            return parsed;
        }
        String newOwner = mappingTable.remapClass(parsed.ownerInternalName());
        if (parsed.descriptor().startsWith("(")) {
            String newName = hierarchy != null
                    ? hierarchy.remapMethodInherited(mappingTable, parsed.ownerInternalName(), parsed.name(), parsed.descriptor())
                    : mappingTable.remapMethod(parsed.ownerInternalName(), parsed.name(), parsed.descriptor());
            String newDesc = mappingTable.remapDescriptor(parsed.descriptor());
            return new TargetMember(newOwner, newName, newDesc);
        } else if (!parsed.descriptor().isEmpty()) {
            String newName = hierarchy != null
                    ? hierarchy.remapFieldInherited(mappingTable, parsed.ownerInternalName(), parsed.name(), parsed.descriptor())
                    : mappingTable.remapField(parsed.ownerInternalName(), parsed.name(), parsed.descriptor());
            String newDesc = mappingTable.remapDescriptor(parsed.descriptor());
            return new TargetMember(newOwner, newName, newDesc);
        }
        return new TargetMember(newOwner, parsed.name(), parsed.descriptor());
    }

    public int size() {
        return mappingsByMixin.size();
    }
}
