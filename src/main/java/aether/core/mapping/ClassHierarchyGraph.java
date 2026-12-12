package aether.core.mapping;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class ClassHierarchyGraph {

    public record Node(String superName, List<String> interfaces) {}

    private final ConcurrentHashMap<String, Node> nodes = new ConcurrentHashMap<>();

    public void indexClassBytes(byte[] rawBytes) {
        ClassModel model = ClassFile.of().parse(rawBytes);
        String name = model.thisClass().asInternalName();
        String superName = model.superclass().map(ClassEntry::asInternalName).orElse(null);
        List<String> interfaces = model.interfaces().stream().map(ClassEntry::asInternalName).toList();
        nodes.put(name, new Node(superName, interfaces));
    }

    public void register(String internalName, String superInternalName, List<String> interfaces) {
        nodes.put(internalName, new Node(superInternalName, interfaces != null ? List.copyOf(interfaces) : List.of()));
    }

    public void indexJar(Path jarPath) throws IOException {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return;
        }
        ClassFile cf = ClassFile.of();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        ClassModel model = cf.parse(in.readAllBytes());
                        String name = model.thisClass().asInternalName();
                        String superName = model.superclass().map(ClassEntry::asInternalName).orElse(null);
                        List<String> interfaces = model.interfaces().stream().map(ClassEntry::asInternalName).toList();
                        nodes.putIfAbsent(name, new Node(superName, interfaces));
                    }
                }
            }
        }
    }

    public List<String> superTypesBfs(String internalName) {
        List<String> result = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Queue<String> queue = new ArrayDeque<>();
        queue.add(internalName);
        visited.add(internalName);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            result.add(cur);
            Node node = nodes.get(cur);
            if (node == null) {
                continue;
            }
            if (node.superName() != null && visited.add(node.superName())) {
                queue.add(node.superName());
            }
            for (String iface : node.interfaces()) {
                if (visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return result;
    }

    public String remapMethodInherited(MappingTable table, String ownerInternalName, String name, String descriptor) {
        for (String candidate : superTypesBfs(ownerInternalName)) {
            String mapped = table.remapMethod(candidate, name, descriptor);
            if (!mapped.equals(name)) {
                return mapped;
            }
        }
        return table.remapMethod(ownerInternalName, name, descriptor);
    }

    public String remapFieldInherited(MappingTable table, String ownerInternalName, String name, String descriptor) {
        for (String candidate : superTypesBfs(ownerInternalName)) {
            String mapped = table.remapField(candidate, name, descriptor);
            if (!mapped.equals(name)) {
                return mapped;
            }
        }
        return table.remapField(ownerInternalName, name, descriptor);
    }

    public int size() {
        return nodes.size();
    }
}
