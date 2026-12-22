package com.waveod.app;

import java.util.Arrays;

/** LZO1X as the pedal's editor protocol uses it (port of waveod_studio/usb/htmidi.py). */
final class Lzo {
    private Lzo() {}

    /** A valid LZO1X stream holding the data as one literal run (what the pedal's decompressor expects). */
    static byte[] store(byte[] data) {
        int n = data.length;
        if (n == 0) return new byte[] {0x11, 0, 0};
        byte[] head;
        if (n <= 238) {
            head = new byte[] {(byte) (n + 17)};
        } else {
            int k = (n - 18) / 255, r = (n - 18) % 255;
            if (r == 0) { k -= 1; r = 255; }
            head = new byte[k + 2];
            head[0] = 0;
            head[k + 1] = (byte) r;
        }
        byte[] out = new byte[head.length + n + 3];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(data, 0, out, head.length, n);
        out[out.length - 3] = 0x11;
        return out;
    }

    private static final class Out {
        byte[] b = new byte[1 << 14];
        int n;

        void add(byte[] src, int at, int cnt) {
            ensure(cnt);
            System.arraycopy(src, at, b, n, cnt);
            n += cnt;
        }

        void ensure(int cnt) {
            if (n + cnt > b.length) b = Arrays.copyOf(b, Math.max(b.length * 2, n + cnt));
        }

        void copyMatch(int pos, int cnt) {
            if (pos < 0 || pos >= n) throw new IndexOutOfBoundsException("bad match");
            ensure(cnt);
            for (int i = 0; i < cnt; i++) b[n + i] = b[pos + i];
            n += cnt;
        }
    }

    private static int u(byte[] s, int i) { return s[i] & 0xFF; }

    /** Throws IndexOutOfBoundsException on a stream it cannot follow. */
    static byte[] decompress(byte[] src) {
        Out out = new Out();
        int ip = 0, t = 0;
        final int START = 0, LOOP = 1, FIRST = 2, MATCH = 3, DONE = 4, NEXT = 5;
        int state = START;
        while (true) {
            switch (state) {
                case START:
                    if (u(src, 0) > 17) {
                        t = u(src, 0) - 17;
                        ip = 1;
                        out.add(src, ip, t);
                        ip += t;
                        state = t >= 4 ? FIRST : NEXT;
                    } else {
                        state = LOOP;
                    }
                    break;
                case LOOP:
                    t = u(src, ip++);
                    if (t >= 16) { state = MATCH; break; }
                    if (t == 0) {
                        int e = 0;
                        while (u(src, ip) == 0) { e += 255; ip++; }
                        t = e + 15 + u(src, ip++);
                    }
                    out.add(src, ip, t + 3);
                    ip += t + 3;
                    state = FIRST;
                    break;
                case FIRST: {
                    t = u(src, ip++);
                    if (t >= 16) { state = MATCH; break; }
                    int pos = out.n - (1 + 0x0800) - (t >> 2) - (u(src, ip) << 2);
                    ip++;
                    out.copyMatch(pos, 3);
                    state = DONE;
                    break;
                }
                case MATCH: {
                    if (t >= 64) {
                        int pos = out.n - 1 - ((t >> 2) & 7) - (u(src, ip) << 3);
                        ip++;
                        out.copyMatch(pos, (t >> 5) - 1 + 2);
                    } else if (t >= 32) {
                        t &= 31;
                        if (t == 0) {
                            int e = 0;
                            while (u(src, ip) == 0) { e += 255; ip++; }
                            t = e + 31 + u(src, ip++);
                        }
                        int pos = out.n - 1 - ((u(src, ip) | u(src, ip + 1) << 8) >> 2);
                        ip += 2;
                        out.copyMatch(pos, t + 2);
                    } else if (t >= 16) {
                        int pos = out.n - ((t & 8) << 11);
                        t &= 7;
                        if (t == 0) {
                            int e = 0;
                            while (u(src, ip) == 0) { e += 255; ip++; }
                            t = e + 7 + u(src, ip++);
                        }
                        pos -= (u(src, ip) | u(src, ip + 1) << 8) >> 2;
                        ip += 2;
                        if (pos == out.n) return Arrays.copyOf(out.b, out.n);
                        pos -= 0x4000;
                        out.copyMatch(pos, t + 2);
                    } else {
                        int pos = out.n - 1 - (t >> 2) - (u(src, ip) << 2);
                        ip++;
                        out.copyMatch(pos, 2);
                    }
                    state = DONE;
                    break;
                }
                case DONE:
                    t = u(src, ip - 2) & 3;
                    if (t == 0) { state = LOOP; break; }
                    out.add(src, ip, t);
                    ip += t;
                    state = NEXT;
                    break;
                default:      /* NEXT */
                    t = u(src, ip++);
                    state = MATCH;
                    break;
            }
        }
    }
}
