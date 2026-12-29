package bdengine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** BDEngine PRJ2 + gzip decoder. No Minecraft renderer or server dependencies. */
public final class BdeReader {
    static final int MAX_BYTES = 192 * 1024 * 1024;
    static final int MAX_NODES = 100_000;
    static final double[] IDENTITY = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};

    final java.util.Map<String,byte[]> assets=new java.util.HashMap<>();
    public JsonObject read(InputStream source) throws IOException {
        assets.clear();
        byte[] compressed = source.readNBytes(MAX_BYTES + 1);
        if (compressed.length > MAX_BYTES) throw new IOException("Compressed scene too large");
        byte[] data;
        if (compressed.length >= 2 && (compressed[0] & 255) == 31 && (compressed[1] & 255) == 139) {
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                data = gzip.readNBytes(MAX_BYTES + 1);
            }
        } else data = compressed;
        if (data.length > MAX_BYTES) throw new IOException("Decompressed scene too large");
        final int offset, length;
        if (data.length >= 4 && data[0] == 'P' && data[1] == 'R' && data[2] == 'J' && data[3] == '2') {
            ByteBuffer bb=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if(data.length<9)throw new IOException("Truncated PRJ2 header");
            bb.position(5);
            int files=bb.getInt(),start=-1,bytes=0;
            if(files<1||files>30000)throw new IOException("Invalid entry count");
            for(int i=0;i<files;i++){
                if(bb.remaining()<6)throw new IOException("Missing PRJ2 entry");
                int nameLength=Short.toUnsignedInt(bb.getShort());
                if(nameLength>bb.remaining()-4)throw new IOException("Invalid entry name");
                String name=new String(data,bb.position(),nameLength,StandardCharsets.UTF_8);
                bb.position(bb.position()+nameLength);
                int count=bb.getInt();
                if(count<0||count>bb.remaining())throw new IOException("Invalid entry length");
                if(name.equals("scene.json")){start=bb.position();bytes=count;}
                if(name.startsWith("custom-models/"))assets.put(name,java.util.Arrays.copyOfRange(data,bb.position(),bb.position()+count));
                bb.position(bb.position()+count);
            }
            if(start<0||bytes==0)throw new IOException("Missing scene.json");
            offset=start;length=bytes;
        } else {
            offset = 0;
            length = data.length;
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(new String(data, offset, length, StandardCharsets.UTF_8));
        } catch (RuntimeException ex) {
            throw new IOException("Invalid BDE JSON", ex);
        }
        if (parsed.isJsonArray()) {
            JsonArray roots = parsed.getAsJsonArray();
            if (roots.size() == 0) throw new IOException("Empty BDE root list");
            parsed = roots.get(0);
        }
        if (!parsed.isJsonObject()) throw new IOException("BDE root is not an object");
        JsonObject root = parsed.getAsJsonObject();
        return root;
    }
    record TextDisplay(String original,String ru,String en,JsonObject options) {
        String localized(String language) {
            String text=language.startsWith("ru")?ru:en;
            return text.isEmpty()?original:text;
        }
    }

    static TextDisplay textDisplay(JsonObject node) {
        JsonObject state=obj(node,"defaultTextState");
        JsonObject options=obj(state,"options").deepCopy();
        for(var e:obj(node,"options").entrySet())options.add(e.getKey(),e.getValue());
        JsonObject props=props(node);
        return new TextDisplay(string(state,"text",string(node,"name","")),
            string(props,"ru",""),string(props,"en",""),options);
    }

    static JsonObject props(JsonObject node) {
        JsonObject props=obj(node,"customProperties");
        for(var entry:array(node,"customProperties")){
            var property=entry.getAsJsonObject();
            String key=string(property,"key",string(property,"name",""));
            if(!key.isEmpty())props.add(key,property.get("value"));
        }
        return props;
    }

    static double[] readMatrix(JsonObject node) throws IOException {
        JsonArray values = array(node, "transforms");
        if (values.size() != 16) values = array(node, "defaultTransform");
        if (values.size() != 16) return IDENTITY;
        double[] matrix = new double[16];
        try {
            for (int i = 0; i < 16; i++) {
                matrix[i] = values.get(i).getAsDouble();
                if (!Double.isFinite(matrix[i])) throw new IOException("Nonfinite transform");
            }
        } catch (RuntimeException e) { throw new IOException("Malformed transform", e); }
        return matrix;
    }

    static double[] multiply(double[] a, double[] b) {
        double[] out = new double[16];
        for (int row = 0; row < 4; row++)
            for (int col = 0; col < 4; col++)
                for (int k = 0; k < 4; k++)
                    out[row * 4 + col] += a[row * 4 + k] * b[k * 4 + col];
        return out;
    }

    static JsonObject obj(JsonObject parent, String key) {
        JsonElement v = parent == null ? null : parent.get(key);
        return v != null && v.isJsonObject() ? v.getAsJsonObject() : new JsonObject();
    }
    static JsonArray array(JsonObject parent, String key) {
        JsonElement v = parent == null ? null : parent.get(key);
        return v != null && v.isJsonArray() ? v.getAsJsonArray() : new JsonArray();
    }
    static boolean flag(JsonObject node, String key) {
        JsonElement v = node.get(key);
        return v != null && v.isJsonPrimitive() && v.getAsBoolean();
    }
    static String string(JsonObject node, String key, String fallback) {
        JsonElement v = node.get(key);
        return v != null && v.isJsonPrimitive() ? v.getAsString() : fallback;
    }
}
