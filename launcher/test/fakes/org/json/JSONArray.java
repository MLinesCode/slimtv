package org.json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class JSONArray {
    final List<Object> list = new ArrayList<>();
    public JSONArray() { }
    public JSONArray(Collection<?> c) { list.addAll(c); }
    public int length() { return list.size(); }
    public JSONArray put(Object o) { list.add(o); return this; }
    public JSONObject getJSONObject(int i) { return (JSONObject) list.get(i); }
    public String getString(int i) throws JSONException {
        if (i >= list.size()) throw new JSONException("índice");
        return String.valueOf(list.get(i));
    }
    @Override public String toString() { return JSONObject.text(this); }
}
