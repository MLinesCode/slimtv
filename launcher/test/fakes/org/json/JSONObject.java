package org.json;

import java.util.LinkedHashMap;
import java.util.Map;

/** JSON mínimo con la misma forma que el de Android. */
public class JSONObject {
    final Map<String, Object> map = new LinkedHashMap<>();
    public JSONObject() { }
    public JSONObject(String s) throws JSONException {
        Parser p = new Parser(s);
        Object v = p.value();
        if (!(v instanceof JSONObject)) throw new JSONException("no es un objeto");
        map.putAll(((JSONObject) v).map);
    }
    public JSONObject put(String k, Object v) { if (v == null) map.remove(k); else map.put(k, v); return this; }
    public JSONObject put(String k, boolean v) { return put(k, (Object) v); }
    public JSONObject put(String k, int v) { return put(k, (Object) v); }
    public JSONObject put(String k, long v) { return put(k, (Object) v); }
    public boolean has(String k) { return map.containsKey(k); }
    public String optString(String k) { return optString(k, ""); }
    public String optString(String k, String d) { Object v = map.get(k); return v == null ? d : String.valueOf(v); }
    public int optInt(String k) { return optInt(k, 0); }
    public int optInt(String k, int d) { return (int) optLong(k, d); }
    public long optLong(String k, long d) { Object v = map.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
    public boolean optBoolean(String k) { return Boolean.TRUE.equals(map.get(k)); }
    public JSONObject getJSONObject(String k) { return (JSONObject) map.get(k); }
    public JSONArray getJSONArray(String k) throws JSONException {
        Object v = map.get(k);
        if (v instanceof JSONArray) return (JSONArray) v;
        throw new JSONException(k + " no es una lista");
    }
    @Override public String toString() { return text(this); }

    static String text(Object v) {
        if (v instanceof JSONObject) {
            StringBuilder s = new StringBuilder("{");
            for (Map.Entry<String, Object> e : ((JSONObject) v).map.entrySet()) {
                s.append(s.length() > 1 ? "," : "").append(text(e.getKey())).append(':').append(text(e.getValue()));
            }
            return s.append('}').toString();
        }
        if (v instanceof JSONArray) {
            StringBuilder s = new StringBuilder("[");
            for (Object o : ((JSONArray) v).list) s.append(s.length() > 1 ? "," : "").append(text(o));
            return s.append(']').toString();
        }
        if (v instanceof String) return '"' + ((String) v).replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        return String.valueOf(v);
    }

    private static final class Parser {
        private final String s;
        private int i;
        Parser(String s) { this.s = s; }

        private char next() throws JSONException {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
            if (i >= s.length()) throw new JSONException("texto incompleto");
            return s.charAt(i++);
        }

        Object value() throws JSONException {
            char c = next();
            if (c == '{') {
                JSONObject o = new JSONObject();
                if (next() == '}') return o;
                for (i--; ; ) {
                    if (next() != '"') throw new JSONException("clave");
                    String k = string();
                    if (next() != ':') throw new JSONException(":");
                    o.map.put(k, value());
                    c = next();
                    if (c == '}') return o;
                    if (c != ',') throw new JSONException(",");
                }
            }
            if (c == '[') {
                JSONArray a = new JSONArray();
                if (next() == ']') return a;
                for (i--; ; ) {
                    a.list.add(value());
                    c = next();
                    if (c == ']') return a;
                    if (c != ',') throw new JSONException(",");
                }
            }
            if (c == '"') return string();
            int from = i - 1;
            while (i < s.length() && ",]} \n".indexOf(s.charAt(i)) < 0) i++;
            String w = s.substring(from, i);
            if (w.equals("true") || w.equals("false")) return w.equals("true");
            try { return Long.parseLong(w); } catch (NumberFormatException e) { throw new JSONException(w); }
        }

        private String string() throws JSONException {
            StringBuilder b = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c == '\\' && i < s.length()) { c = s.charAt(i++); if (c == 'n') c = '\n'; }
                b.append(c);
            }
            throw new JSONException("texto sin cerrar");
        }
    }
}
