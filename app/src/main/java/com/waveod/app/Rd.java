package com.waveod.app;

/** Little-endian fields and {u8 n, bytes} UTF-8 texts of an answer. */
final class Rd {
    private final byte[] d;
    private int at;

    Rd(byte[] d) { this.d = d; }

    int left() { return d.length - at; }
    int u8() { return d[at++] & 0xFF; }
    int i8() { return d[at++]; }
    int u16() { int v = Pedal.u16(d, at); at += 2; return v; }
    int i16() { return (short) u16(); }
    int i32() { int v = Sysex.get32(d, at); at += 4; return v; }
    long u32() { return i32() & 0xFFFFFFFFL; }
    float f32() { return Float.intBitsToFloat(i32()); }

    String text() {
        int n = u8();
        String s = new String(d, at, n, java.nio.charset.StandardCharsets.UTF_8);
        at += n;
        return s;
    }
}
