package com.yinji.my;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** 极简 protobuf 写入器：只需 varint / string / message / uint32，够拼登录请求。 */
public final class PbOut {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    public PbOut str(int field, String v) {
        if (v == null || v.isEmpty()) return this;
        return bytes(field, v.getBytes(StandardCharsets.UTF_8));
    }

    public PbOut bytes(int field, byte[] v) {
        if (v == null || v.length == 0) return this;
        tag(field, 2);
        varint(v.length);
        out.write(v, 0, v.length);
        return this;
    }

    public PbOut msg(int field, PbOut sub) {
        return bytes(field, sub.toByteArray());
    }

    public PbOut u32(int field, long v) {
        if (v == 0) return this;
        tag(field, 0);
        varint(v);
        return this;
    }

    private void tag(int field, int wire) {
        varint(((long) field << 3) | wire);
    }

    private void varint(long v) {
        while (true) {
            int b = (int) (v & 0x7f);
            v >>>= 7;
            if (v != 0) out.write(b | 0x80);
            else {
                out.write(b);
                return;
            }
        }
    }

    public byte[] toByteArray() { return out.toByteArray(); }
}
