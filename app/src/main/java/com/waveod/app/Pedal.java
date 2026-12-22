package com.waveod.app;

import java.io.IOException;

/** Talking to the waveod firmware over the editor protocol (port of the parts of waveod_studio/protocol.py the app uses). */
final class Pedal {
    /** A way to send and receive SysEx packets: USB MIDI on the phone, a log in the tests. */
    interface Transport {
        void send(byte[] sysex) throws IOException;

        /** The next SysEx packet from the pedal, or null after timeoutMs. */
        byte[] receive(long timeoutMs) throws InterruptedException;

        /** Forget what has arrived and not been read. */
        void drain();
    }

    static final int INFO = 0x1F000001, CONTROLS = 0x1F000020, SCREEN = 0x1F000021;
    static final String[] BUTTONS = {"MENU", "EXIT", "EFX", "SAVE", "DRUM", "GLOBAL", "CTRL", "EXP", "A", "B", "C", "D",
        "UP", "DOWN", "FS1", "FS2"};
    static final int SCREEN_W = 480, SCREEN_H = 272;

    static final class Info {
        int protocol, presets, active;
        boolean modified;
        String version = "";
    }

    static final class PedalException extends IOException {
        PedalException(String m) { super(m); }
    }

    private final Transport t;
    long timeoutMs = 4000;

    Pedal(Transport t) { this.t = t; }

    byte[] request(int cmd, byte[] payload, int retries) throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            t.drain();
            for (byte[] p : Sysex.packets(Sysex.message(cmd, payload), Sysex.FLAG_REQ)) t.send(p);
            Sysex.Reassembler rx = new Sysex.Reassembler();
            long end = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                byte[] p = t.receive(left);
                if (p == null) break;
                Sysex.Msg m = rx.feed(p);
                if (m == null) continue;
                if (m.flag == Sysex.FLAG_NAK) throw new PedalException("pedal rejected the packet (NAK)");
                if (m.cmd == cmd) return m.payload;
            }
            if (attempt >= retries) throw new PedalException(String.format("no answer to %#010x", cmd));
        }
    }

    Info info() throws IOException, InterruptedException {
        byte[] r = request(INFO, null, 1);
        if (r.length < 52 || r[0] != 'W' || r[1] != 'V' || r[2] != 'O' || r[3] != 'D')
            throw new PedalException("not a waveod pedal");
        Info i = new Info();
        i.protocol = u16(r, 4);
        i.presets = u16(r, 6);
        i.active = u16(r, 8);
        i.modified = r[10] != 0;
        int e = 28;
        while (e < 52 && r[e] != 0) e++;
        i.version = new String(r, 28, e - 28, java.nio.charset.StandardCharsets.ISO_8859_1);
        return i;
    }

    /** Rows y .. y + n of the display as 0xFFRRGGBB ints into dst (SCREEN_W per row); returns the rows delivered. */
    int screenRows(int y, int n, int[] dst) throws IOException, InterruptedException {
        byte[] p = new byte[8];
        Sysex.put32(p, 0, y);
        Sysex.put32(p, 4, n);
        byte[] r = request(SCREEN, p, 1);
        if (r.length < 8) throw new PedalException("screen: short answer");
        int at = Sysex.get32(r, 0), cnt = Sysex.get32(r, 4);
        if (at != y || cnt <= 0 || cnt > n || r.length < 8 + cnt * SCREEN_W * 4)
            throw new PedalException("screen: row " + y);
        for (int i = 0; i < cnt * SCREEN_W; i++) dst[y * SCREEN_W + i] = Sysex.get32(r, 8 + 4 * i) | 0xFF000000;
        return cnt;
    }

    /**
     * Lay a state over the pedal's controls: buttons held (bit n = BUTTONS[n]), detents for MENU, K1, K2, K3, the touch
     * (-1 the panel's, 0 up at the last point, 1 down at x, y). The pedal goes back to its own controls 2 s after the
     * last call, so a held button needs the state sent again.
     */
    void controls(int mask, int[] turn, int touch, int x, int y) throws IOException, InterruptedException {
        byte[] p = new byte[40];
        Sysex.put32(p, 0, mask);
        for (int i = 0; i < 4; i++) Sysex.put32(p, 4 + 4 * i, turn == null ? 0 : turn[i]);
        Sysex.put32(p, 20, touch);
        Sysex.put32(p, 24, x);
        Sysex.put32(p, 28, y);
        for (int i = 0; i < 3; i++) { p[32 + 2 * i] = (byte) 0xFF; p[33 + 2 * i] = (byte) 0xFF; }
        request(CONTROLS, p, 0);
    }

    static int buttonBit(String name) {
        for (int i = 0; i < BUTTONS.length; i++) if (BUTTONS[i].equals(name)) return 1 << i;
        throw new IllegalArgumentException(name);
    }

    static int u16(byte[] b, int at) { return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8; }
}
