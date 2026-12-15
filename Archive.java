package com.yinji.mynotes.offline;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Keep the original UTF-8 bytes, including extension fields and number formatting. */
final class Archive {
    private static final int LIMIT = 12 * 1024 * 1024;
    private static final String[] FIELDS = {
        "_memberCards", "_supportCards", "_liveMusicResults", "_characters",
        "_characterFriendships", "_bandItems", "_items", "_normalMissions", "_liveMusics"
    };
    final int[] numbers = new int[FIELDS.length];
    final byte[] bytes;
    final boolean isHistory;
    int batches;
    String id = "";

    static Archive read(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法打开文件");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) != -1;) {
            if (n + data.size() > LIMIT) throw new IOException("文件超过 12 MiB");
            data.write(buf, 0, n);
        }
        return new Archive(data.toByteArray());
    }

    private Archive(byte[] data) throws IOException {
        bytes = data;
        boolean player = false, history = false;
        String schema = null;
        try (JsonReader r = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(data), StandardCharsets.UTF_8.newDecoder()))) {
            r.beginObject();
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "schema":
                        if (schema != null) throw new IOException();
                        schema = r.nextString();
                        break;
                    case "player":
                        if (player) throw new IOException();
                        player = true;
                        readPlayer(r);
                        break;
                    case "batches":
                        if (history) throw new IOException();
                        history = true;
                        batches = count(r);
                        break;
                    default: r.skipValue();
                }
            }
            r.endObject();
            if (r.peek() != JsonToken.END_DOCUMENT) throw new IOException();
        }
        if (history == player || !(history ? "haneoka-gacha-history-v1" :
                "haneoka-game-save-v1").equals(schema)) throw new IOException();
        isHistory = history;
    }

    private void readPlayer(JsonReader r) throws IOException {
        r.beginObject();
        while (r.hasNext()) {
            String key = r.nextName();
            if (key.equals("_profileId") && (r.peek() == JsonToken.STRING || r.peek() == JsonToken.NUMBER)) {
                String value = r.nextString();
                if (value.matches("[0-9]{1,40}")) id = value;
                continue;
            }
            int i = 0;
            while (i < FIELDS.length && !FIELDS[i].equals(key)) i++;
            if (i == FIELDS.length || r.peek() == JsonToken.NULL) r.skipValue();
            else numbers[i] = count(r);
        }
        r.endObject();
    }

    private static int count(JsonReader r) throws IOException {
        int size = 0;
        r.beginArray();
        while (r.hasNext()) { r.skipValue(); size++; }
        r.endArray();
        return size;
    }

    void write(OutputStream out) throws IOException {
        if (out == null) throw new IOException();
        out.write(bytes);
        out.flush();
    }
}
