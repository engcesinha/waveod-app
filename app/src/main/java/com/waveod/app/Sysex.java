package com.waveod.app;

import java.util.ArrayList;
import java.util.List;

/** The editor protocol's messages and SysEx packets (port of waveod_studio/usb/htmidi.py). */
final class Sysex {
    private Sysex() {}

    static final int FLAG_REQ = 0x11, FLAG_DATA = 0x12, FLAG_NAK = 0x13;
    static final int CHUNK = 0xB8;
    private static final int[] HDR = {0x21, 0x25, 0x4D, 0x50, 0x00, 0x00};

    /** u32 cmd | u32 n | n bytes of LZO1X data (empty payload: n = 0 and no data), little endian. */
    static byte[] message(int cmd, byte[] payload) {
        if (payload == null || payload.length == 0) {
            byte[] m = new byte[8];
            put32(m, 0, cmd);
            return m;
        }
        byte[] z = Lzo.store(payload);
        byte[] m = new byte[8 + z.length];
        put32(m, 0, cmd);
        put32(m, 4, z.length);
        System.arraycopy(z, 0, m, 8, z.length);
        return m;
    }

    static List<byte[]> packets(byte[] msg, int flag) {
        int total = msg.length;
        if (total >= 1 << 14) throw new IllegalArgumentException("message of " + total + " bytes");
        List<byte[]> out = new ArrayList<>();
        for (int off = 0; off < total; off += CHUNK) {
            int n = Math.min(CHUNK, total - off);
            byte[] p = new byte[13 + 2 * n + 1];
            p[0] = (byte) 0xF0;
            for (int i = 0; i < 6; i++) p[1 + i] = (byte) HDR[i];
            int cs = 0;
            for (int i = 0; i < n; i++) {
                int b = msg[off + i] & 0xFF;
                p[13 + 2 * i] = (byte) (b >> 4);
                p[14 + 2 * i] = (byte) (b & 15);
                cs += (b >> 4) + (b & 15);
            }
            p[7] = (byte) (cs & 0x7F);
            p[8] = (byte) flag;
            p[9] = (byte) (total & 0x7F);
            p[10] = (byte) (total >> 7);
            p[11] = (byte) (off & 0x7F);
            p[12] = (byte) (off >> 7);
            p[p.length - 1] = (byte) 0xF7;
            out.add(p);
        }
        return out;
    }

    static void put32(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
        b[at + 2] = (byte) (v >> 16);
        b[at + 3] = (byte) (v >> 24);
    }

    static int get32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }

    /** One reassembled message. */
    static final class Msg {
        final int flag, cmd;
        final byte[] payload;
        Msg(int flag, int cmd, byte[] payload) { this.flag = flag; this.cmd = cmd; this.payload = payload; }
    }

    /** Feed the pedal's raw SysEx packets; returns a message when one is complete. */
    static final class Reassembler {
        private byte[] buf = new byte[0];
        private int total, got;

        Msg feed(byte[] p) {
            if (p.length < 14 || (p[0] & 0xFF) != 0xF0 || (p[p.length - 1] & 0xFF) != 0xF7 || p[3] != 0x4D || p[4] != 0x50)
                return null;
            int flag = p[8] & 0xFF;
            int tot = (p[9] & 0x7F) | (p[10] & 0x7F) << 7;
            int off = (p[11] & 0x7F) | (p[12] & 0x7F) << 7;
            int nn = (p.length - 1 - 13) / 2;
            if (flag == FLAG_NAK) return new Msg(flag, 0, null);
            if (off == 0) {
                buf = new byte[tot];
                total = tot;
                got = 0;
            }
            if (off != got || off + nn > total) {
                got = -1;
                return null;
            }
            for (int i = 0; i < nn; i++) buf[off + i] = (byte) ((p[13 + 2 * i] & 0x0F) << 4 | (p[14 + 2 * i] & 0x0F));
            got += nn;
            if (got != total || total < 8) return null;
            int cmd = get32(buf, 0), n = get32(buf, 4);
            if (n == 0) return new Msg(flag, cmd, new byte[0]);
            byte[] body = new byte[Math.max(0, Math.min(n, total - 8))];
            System.arraycopy(buf, 8, body, 0, body.length);
            try {
                return new Msg(flag, cmd, Lzo.decompress(body));
            } catch (RuntimeException e) {          // not every reply path compresses
                return new Msg(flag, cmd, body);
            }
        }
    }
}
