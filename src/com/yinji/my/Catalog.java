package com.yinji.my;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 抽卡目录：把服务端返回的裸 id 翻成卡池名、抽数、产物名。
 *
 * <p>数据由 {@code tools/build_catalog.py} 从 haneoka 公开数据集（MasterGacha /
 * MasterGachaProduct / MasterGachaPrize 的投影）生成，打进 assets/catalog.json，
 * 所以离线也能标注，不依赖运行时联网。
 */
public final class Catalog {

    private static Catalog instance;

    private final Map<String, String> pools = new HashMap<>();
    private final Map<String, Integer> products = new HashMap<>();
    private final Map<String, int[]> prizes = new HashMap<>();
    private final Map<String, String> resources = new HashMap<>();
    public String release = "";

    public static synchronized Catalog get(Context ctx) {
        if (instance == null) instance = new Catalog(ctx);
        return instance;
    }

    private Catalog(Context ctx) {
        try {
            JSONObject root = new JSONObject(read(ctx.getAssets().open("catalog.json")));
            release = root.optString("release");
            JSONObject p = root.optJSONObject("pools");
            if (p != null) {
                for (Iterator<String> it = p.keys(); it.hasNext(); ) {
                    String k = it.next();
                    pools.put(k, p.optString(k));
                }
            }
            JSONObject pr = root.optJSONObject("products");
            if (pr != null) {
                for (Iterator<String> it = pr.keys(); it.hasNext(); ) {
                    String k = it.next();
                    products.put(k, pr.optInt(k));
                }
            }
            JSONObject pz = root.optJSONObject("prizes");
            if (pz != null) {
                for (Iterator<String> it = pz.keys(); it.hasNext(); ) {
                    String k = it.next();
                    org.json.JSONArray a = pz.optJSONArray(k);
                    if (a != null && a.length() >= 2) {
                        prizes.put(k, new int[]{a.optInt(0), a.optInt(1), a.optInt(2, 1)});
                    }
                }
            }
            JSONObject rs = root.optJSONObject("resources");
            if (rs != null) {
                for (Iterator<String> it = rs.keys(); it.hasNext(); ) {
                    String k = it.next();
                    resources.put(k, rs.optString(k));
                }
            }
        } catch (Exception ignored) {
            // 目录坏了不该挡住同步：名称退化成 id
        }
    }

    /** 卡池名，未知返回 "池 id" */
    public String pool(long gachaId) {
        String s = pools.get(String.valueOf(gachaId));
        return s == null || s.isEmpty() ? "池 " + gachaId : s;
    }

    /** 该商品抽几张；未知返回 0 */
    public int draws(long productId) {
        Integer n = products.get(String.valueOf(productId));
        return n == null ? 0 : n;
    }

    /** 产物名，未知返回 "产物 id" */
    public String prize(long prizeId) {
        int[] p = prizes.get(String.valueOf(prizeId));
        if (p == null) return "产物 " + prizeId;
        String name = resources.get(p[0] + ":" + p[1]);
        if (name == null || name.isEmpty()) name = "产物 " + prizeId;
        return p[2] > 1 ? name + "×" + p[2] : name;
    }

    public boolean loaded() {
        return !pools.isEmpty() || !prizes.isEmpty();
    }

    private static String read(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
