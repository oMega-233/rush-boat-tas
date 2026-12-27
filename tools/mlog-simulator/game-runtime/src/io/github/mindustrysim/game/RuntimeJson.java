package io.github.mindustrysim.game;

import arc.util.serialization.JsonWriter;
import java.io.StringWriter;
import java.util.*;

/** Ordered JSON receipts, preserving the existing official/T5 numeric representation. */
public final class RuntimeJson {
    public static Map<String,Object> map(Object... pairs) {
        Map<String,Object> result = new LinkedHashMap<>();
        for (int i=0; i<pairs.length; i+=2) result.put((String)pairs[i], pairs[i+1]);
        return result;
    }
    public static void write(JsonWriter writer, Object value) throws Exception {
        if (value instanceof Map<?,?> map) {
            writer.object();
            for (var entry:map.entrySet()) { writer.name(entry.getKey().toString()); write(writer,entry.getValue()); }
            writer.pop();
        } else if (value instanceof Iterable<?> items) {
            writer.array(); for (Object item:items) write(writer,item); writer.pop();
        } else writer.value(value);
    }
    public static String json(Object value) throws Exception {
        StringWriter text=new StringWriter(); JsonWriter writer=new JsonWriter(text);
        writer.setOutputType(JsonWriter.OutputType.json); write(writer,value); writer.close();
        return text.toString();
    }
    private RuntimeJson() { }
}
