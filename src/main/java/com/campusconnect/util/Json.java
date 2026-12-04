package com.campusconnect.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A tiny JSON writer and reader, so we don't need any outside library. */
public class Json {

    // ================= Writing =================

    public static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }

    public static String strings(List<String> list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(list.get(i)));
        }
        return sb.append(']').toString();
    }

    public static String objects(List<? extends JsonSerializable> list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(list.get(i).toJson());
        }
        return sb.append(']').toString();
    }

    // ================= Reading =================

    /** Turns '{"a": 1}' into a Map. Blank text gives an empty map. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) throws CampusException {
        if (text == null || text.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        Object value = new Parser(text).parseDocument();
        if (!(value instanceof Map)) {
            throw new CampusException("Expected a JSON object.");
        }
        return (Map<String, Object>) value;
    }

    /** Parses a top-level JSON array. */
    @SuppressWarnings("unchecked")
    public static List<Object> parseArray(String text) throws CampusException {
        Object value = new Parser(text).parseDocument();
        if (!(value instanceof List)) throw new CampusException("Expected a JSON array.");
        return (List<Object>) value;
    }

    public static String getString(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    public static long getLong(Map<String, Object> map, String key, long fallback) {
        Object value = map.get(key);
        return value instanceof Double ? ((Double) value).longValue() : fallback;
    }

    public static int getInt(Map<String, Object> map, String key, int fallback) {
        Object value = map.get(key);
        return value instanceof Double ? ((Double) value).intValue() : fallback;
    }

    /** Reads a list of short strings (like skills). Empty items are skipped. */
    public static List<String> getStrings(Map<String, Object> map, String key, int maxItems, int maxLength) {
        List<String> result = new ArrayList<>();
        Object value = map.get(key);
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item instanceof String && result.size() < maxItems) {
                    String s = ((String) item).trim();
                    if (!s.isEmpty()) {
                        result.add(s.length() > maxLength ? s.substring(0, maxLength) : s);
                    }
                }
            }
        }
        return result;
    }

    /** Reads one JSON value, character by character. */
    private static class Parser {
        private static final int MAX_DEPTH = 32; // stops "[[[[[..." from crashing the server
        private final String text;
        private int pos = 0;
        private int depth = 0;

        Parser(String text) {
            this.text = text;
        }

        Object parseDocument() throws CampusException {
            Object value = parseValue();
            skipSpaces();
            if (pos != text.length()) {
                throw fail();
            }
            return value;
        }

        private CampusException fail() {
            return new CampusException("The request was not valid JSON.");
        }

        private void skipSpaces() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }

        private char next() throws CampusException {
            if (pos >= text.length()) {
                throw fail();
            }
            return text.charAt(pos++);
        }

        private void expect(char c) throws CampusException {
            if (next() != c) {
                throw fail();
            }
        }

        private Object parseValue() throws CampusException {
            if (++depth > MAX_DEPTH) {
                throw fail();
            }
            try {
                return parseAny();
            } finally {
                depth--;
            }
        }

        private Object parseAny() throws CampusException {
            skipSpaces();
            if (pos >= text.length()) {
                throw fail();
            }
            char c = text.charAt(pos);
            if (c == '{') {
                return parseMap();
            }
            if (c == '[') {
                return parseList();
            }
            if (c == '"') {
                return parseString();
            }
            if (text.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            if (text.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            return parseNumber();
        }

        private Map<String, Object> parseMap() throws CampusException {
            Map<String, Object> map = new LinkedHashMap<>();
            expect('{');
            skipSpaces();
            if (pos < text.length() && text.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipSpaces();
                String key = parseString();
                skipSpaces();
                expect(':');
                map.put(key, parseValue());
                skipSpaces();
                char c = next();
                if (c == '}') {
                    return map;
                }
                if (c != ',') {
                    throw fail();
                }
            }
        }

        private List<Object> parseList() throws CampusException {
            List<Object> list = new ArrayList<>();
            expect('[');
            skipSpaces();
            if (pos < text.length() && text.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipSpaces();
                char c = next();
                if (c == ']') {
                    return list;
                }
                if (c != ',') {
                    throw fail();
                }
            }
        }

        private String parseString() throws CampusException {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char e = next();
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (pos + 4 > text.length()) {
                            throw fail();
                        }
                        try {
                            sb.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                        } catch (NumberFormatException ex) {
                            throw fail();
                        }
                        pos += 4;
                        break;
                    default: sb.append(e); // \" \\ \/
                }
            }
        }

        private Double parseNumber() throws CampusException {
            int start = pos;
            while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw fail();
            }
            try {
                return Double.valueOf(text.substring(start, pos));
            } catch (NumberFormatException e) {
                throw fail();
            }
        }
    }
}
