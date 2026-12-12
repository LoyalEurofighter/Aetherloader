package aether.core.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TomlConfigIO {

    private TomlConfigIO() {}

    public static Map<String, Object> parse(String content) {
        Map<String, Object> values = new LinkedHashMap<>();
        String currentSection = "";
        for (String raw : content.split("\n")) {
            int commentIdx = findCommentStart(raw);
            String line = (commentIdx >= 0 ? raw.substring(0, commentIdx) : raw).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length() - 1).trim();
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String valStr = line.substring(eq + 1).trim();
            String fullKey = currentSection.isEmpty() ? key : currentSection + "." + key;
            values.put(fullKey, parseValue(valStr));
        }
        return values;
    }

    public static String serialize(Map<String, Object> values) {
        StringBuilder root = new StringBuilder();
        Map<String, Map<String, Object>> sections = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String fullKey = entry.getKey();
            int dot = fullKey.lastIndexOf('.');
            if (dot < 0) {
                root.append(fullKey).append(" = ").append(formatValue(entry.getValue())).append('\n');
            } else {
                String section = fullKey.substring(0, dot);
                String subKey = fullKey.substring(dot + 1);
                sections.computeIfAbsent(section, _ -> new LinkedHashMap<>()).put(subKey, entry.getValue());
            }
        }
        for (Map.Entry<String, Map<String, Object>> sec : sections.entrySet()) {
            if (!root.isEmpty()) {
                root.append('\n');
            }
            root.append('[').append(sec.getKey()).append("]\n");
            for (Map.Entry<String, Object> kv : sec.getValue().entrySet()) {
                root.append(kv.getKey()).append(" = ").append(formatValue(kv.getValue())).append('\n');
            }
        }
        return root.toString();
    }

    public static Map<String, Object> loadFile(Path path) throws IOException {
        if (path == null || !Files.isRegularFile(path)) {
            return new LinkedHashMap<>();
        }
        return parse(Files.readString(path));
    }

    public static void saveFile(Path path, Map<String, Object> values) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        Files.writeString(path, serialize(values));
    }

    private static Object parseValue(String raw) {
        if ((raw.startsWith("\"") && raw.endsWith("\"")) || (raw.startsWith("'") && raw.endsWith("'"))) {
            return raw.substring(1, raw.length() - 1);
        }
        if (raw.equals("true")) {
            return Boolean.TRUE;
        }
        if (raw.equals("false")) {
            return Boolean.FALSE;
        }
        try {
            if (raw.contains(".")) {
                return Double.parseDouble(raw);
            }
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    private static String formatValue(Object val) {
        if (val instanceof String s) {
            return "\"" + s.replace("\"", "\\\"") + "\"";
        }
        return String.valueOf(val);
    }

    private static int findCommentStart(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == '#' && !inQuotes) {
                return i;
            }
        }
        return -1;
    }
}
