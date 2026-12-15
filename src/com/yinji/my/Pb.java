package com.yinji.my;

import java.nio.charset.StandardCharsets;

/**
 * 极简 protobuf wire 读取器：只读，支持 varint / 64 位 / 长度定界 / 32 位。
 * 不生成代码、不依赖 protobuf 运行时，字段编号见 Field 常量表。
 */
public final class Pb {

    private final byte[] b;
    private int i;
    private final int end;

    /** 当前字段编号 */
    public int field;
    /** 当前字段 wire type */
    public int wire;
    /** wire 0/1/5 的数值，或 wire 2 的字节长度 */
    public long value;
    /** wire 2 的负载起始偏移与长度 */
    public int off;
    public int len;

    public Pb(byte[] b) { this(b, 0, b.length); }

    public Pb(byte[] b, int off, int end) {
        this.b = b;
        this.i = off;
        this.end = end;
    }

    /** 前进到下一个字段；没有更多字段时返回 false */
    public boolean next() {
        if (i >= end) return false;
        long key = readVarint();
        field = (int) (key >>> 3);
        wire = (int) (key & 7);
        switch (wire) {
            case 0: value = readVarint(); break;
            case 1: value = readFixed64(); break;
            case 5: value = readFixed32(); break;
            case 2: {
                int n = (int) readVarint();
                off = i;
                len = n;
                i += n;
                value = n & 0xffffffffL;
                break;
            }
            default:
                throw new IllegalStateException("不支持的 wire type " + wire + "（字段 " + field + "）");
        }
        if (i > end) throw new IllegalStateException("protobuf 数据越界（字段 " + field + "）");
        return true;
    }

    /** 当前长度定界字段的副本 */
    public byte[] bytes() {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }

    /** 当前长度定界字段的只读视图（不再复制） */
    public Pb sub() { return new Pb(b, off, off + len); }

    public String str() { return new String(b, off, len, StandardCharsets.UTF_8); }

    /** 当前长度定界字段按 packed 重复标量读取（varint 序列） */
    public long[] varints() {
        int stop = off + len;
        int p = off;
        int n = 0;
        while (p < stop) {
            while ((b[p] & 0x80) != 0) p++;
            p++;
            n++;
        }
        long[] out = new long[n];
        p = off;
        for (int k = 0; k < n; k++) {
            long r = 0;
            int sh = 0;
            while (true) {
                int c = b[p++] & 0xff;
                r |= ((long) (c & 0x7f)) << sh;
                if ((c & 0x80) == 0) break;
                sh += 7;
            }
            out[k] = r;
        }
        return out;
    }

    /** wire 0 按无符号 32 位解释，用于 int32 字段 */
    public int int32() { return (int) value; }

    public boolean bool() { return value != 0; }

    private long readVarint() {
        long r = 0;
        int s = 0;
        while (true) {
            if (i >= end) throw new IllegalStateException("varint 截断");
            int c = b[i++] & 0xff;
            r |= ((long) (c & 0x7f)) << s;
            if ((c & 0x80) == 0) return r;
            s += 7;
            if (s > 63) throw new IllegalStateException("varint 过长");
        }
    }

    private long readFixed64() {
        long r = 0;
        for (int k = 0; k < 8; k++) r |= ((long) (b[i++] & 0xff)) << (8 * k);
        return r;
    }

    private long readFixed32() {
        long r = 0;
        for (int k = 0; k < 4; k++) r |= ((long) (b[i++] & 0xff)) << (8 * k);
        return r;
    }

    /** gRPC 长度前缀帧（1 字节压缩标志 + 4 字节长度）剥壳 */
    public static byte[] unframe(byte[] raw) {
        if (raw.length < 5 || raw[0] != 0) return raw;
        int n = ((raw[1] & 0xff) << 24) | ((raw[2] & 0xff) << 16) | ((raw[3] & 0xff) << 8) | (raw[4] & 0xff);
        if (n != raw.length - 5) return raw;
        byte[] out = new byte[n];
        System.arraycopy(raw, 5, out, 0, n);
        return out;
    }
}
