package com.waveod.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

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

    // ------------------------------------------------------------------ presets and the chain editor (protocols 8, 10, 24)
    static final int LIST = 0x1F000002, GET = 0x1F000003, LOAD = 0x1F000005, RIG = 0x1F000015, BLOCK = 0x1F000016,
        CATALOG = 0x1F000017, EDIT = 0x1F000018, ERASE = 0x1F000029;
    static final int EDIT_PARAM = 0, EDIT_ON = 1, EDIT_PLACE = 2, EDIT_MOVE = 3, EDIT_REMOVE = 4, EDIT_REPLACE = 5,
        EDIT_SCENE = 8, EDIT_VOLUME = 9, EDIT_BPM = 10, EDIT_SAVE = 11, EDIT_NAME = 17;
    static final String[] MENUS = {"Dynamics", "FX", "Wah", "Drive", "Amp", "Cab", "IR", "EQ", "Mod", "Delay", "Reverb",
        "Clone", "Loop", "Send", "Return", "Volume"};
    static final String[] KINDS = {"library", "builtin", "module", "missing", "missing"};

    static final class Entry {
        int index, origin, place;
        String name;
        boolean active;
    }

    static final class Param {
        int k, knob;
        boolean synced, scene;
        float min, max, step, def, value;
        String name, text;
        String[] options;
    }

    static final class BlockInfo {
        int slot, menu, index, cell, params;
        boolean on;
        long id;
        String kind, name, type;
    }

    static final class Rig {
        long gen;
        int index, volume, tempo, bpm, scene;
        boolean dirty;
        String name;
        String[] sceneNames = new String[4];
        int[] order;
        BlockInfo[] blocks;
        BlockInfo bySlot(int slot) {
            for (BlockInfo b : blocks) if (b.slot == slot) return b;
            return null;
        }
    }

    static final class Item {
        int index;
        long id;
        String kind, name, type;
    }

    static final class EditResult {
        int result;
        long gen;
        Param param;
    }

    List<Entry> presets() throws IOException, InterruptedException {
        byte[] r = request(LIST, null, 1);
        int count = u16(r, 0), active = u16(r, 2);
        List<Entry> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int o = 4 + 19 * i;
            Entry e = new Entry();
            e.index = i;
            e.origin = r[o];
            e.place = r[o + 1];
            int n = 0;
            while (n < 17 && r[o + 2 + n] != 0) n++;
            e.name = new String(r, o + 2, n, java.nio.charset.StandardCharsets.ISO_8859_1);
            e.active = i == active;
            out.add(e);
        }
        return out;
    }

    void load(int index) throws IOException, InterruptedException {
        byte[] p = new byte[4];
        Sysex.put32(p, 0, index);
        request(LOAD, p, 0);
    }

    void erase(int index) throws IOException, InterruptedException {
        byte[] p = new byte[4];
        Sysex.put32(p, 0, index);
        timeoutMs = 8000;
        try { request(ERASE, p, 0); } finally { timeoutMs = 4000; }
    }

    private static Param readParam(Rd r, int k) {
        Param p = new Param();
        p.k = k;
        p.knob = r.u8();
        int flags = r.u8();
        p.synced = (flags & 1) != 0;
        p.scene = (flags & 2) != 0;
        p.min = r.f32();
        p.max = r.f32();
        p.step = r.f32();
        p.def = r.f32();
        p.value = r.f32();
        p.name = r.text();
        p.text = r.text();
        p.options = new String[r.u8()];
        for (int i = 0; i < p.options.length; i++) p.options[i] = r.text();
        return p;
    }

    Rig rig() throws IOException, InterruptedException {
        Rd r = new Rd(request(RIG, null, 1));
        Rig g = new Rig();
        g.gen = r.u32();
        r.u32();                                   // loads
        g.index = r.u16();
        g.dirty = r.u8() != 0;
        g.volume = r.u8();
        g.tempo = r.u16();
        for (int i = 0; i < 9; i++) r.u8();        // route: mode, split, merge, 6 joints
        g.scene = r.u8();
        r.u8();                                    // editing a scene
        g.name = r.text();
        for (int i = 0; i < 4; i++) g.sceneNames[i] = r.text();
        g.order = new int[r.u8()];
        for (int i = 0; i < g.order.length; i++) g.order[i] = r.i8();
        g.blocks = new BlockInfo[r.u8()];
        for (int i = 0; i < g.blocks.length; i++) {
            BlockInfo b = new BlockInfo();
            b.slot = r.u8();
            b.on = r.u8() != 0;
            b.menu = r.i8();
            b.index = r.i16();
            b.id = r.u32();
            b.cell = r.i8();
            int kind = r.u8();
            b.kind = kind < KINDS.length ? KINDS[kind] : "?";
            b.params = r.u8();
            b.name = r.text();
            b.type = r.text();
            g.blocks[i] = b;
        }
        while (r.left() > 0) {                     // the tagged tails: lanes (1), bpm (2), scenes (3)
            int tag = r.u8();
            if (tag == 2) { g.bpm = r.u16(); r.u16(); } else break;
        }
        return g;
    }

    List<Param> block(int slot) throws IOException, InterruptedException {
        byte[] p = new byte[4];
        Sysex.put32(p, 0, slot);
        Rd r = new Rd(request(BLOCK, p, 1));
        long got = r.u32();
        int err = r.i32();
        if (got != slot || err != 0) throw new PedalException("bloco " + slot + " não existe");
        int n = r.u8();
        List<Param> out = new ArrayList<>(n);
        for (int k = 0; k < n; k++) out.add(readParam(r, k));
        return out;
    }

    List<Item> catalog(int menu) throws IOException, InterruptedException {
        List<Item> items = new ArrayList<>();
        int first = 0;
        while (true) {
            byte[] p = new byte[8];
            Sysex.put32(p, 0, menu);
            Sysex.put32(p, 4, first);
            Rd r = new Rd(request(CATALOG, p, 1));
            r.u32();
            long count = r.u32();
            r.u32();
            int n = r.u8();
            for (int i = 0; i < n; i++) {
                Item it = new Item();
                it.index = r.u16();
                it.id = r.u32();
                int kind = r.u8();
                it.kind = kind < KINDS.length ? KINDS[kind] : "?";
                it.name = r.text();
                it.type = r.text();
                items.add(it);
            }
            if (n == 0 || items.isEmpty() || items.get(items.size() - 1).index + 1 >= count) return items;
            first = items.get(items.size() - 1).index + 1;
        }
    }

    /** A live edit (wv_rig_msgs.c); `text` follows the value as {u8 n, bytes} (EDIT_NAME). */
    EditResult edit(int op, int a, int b, int c, float value, String text) throws IOException, InterruptedException {
        byte[] t = text == null ? new byte[0] : text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int tl = Math.min(255, t.length);
        byte[] p = new byte[20 + (text == null ? 0 : 1 + tl)];
        Sysex.put32(p, 0, op);
        Sysex.put32(p, 4, a);
        Sysex.put32(p, 8, b);
        Sysex.put32(p, 12, c);
        Sysex.put32(p, 16, Float.floatToRawIntBits(value));
        if (text != null) {
            p[20] = (byte) tl;
            System.arraycopy(t, 0, p, 21, tl);
        }
        Rd r = new Rd(request(EDIT, p, 0));
        r.u32();
        EditResult e = new EditResult();
        e.result = r.i32();
        e.gen = r.u32();
        if (op == EDIT_PARAM && e.result == 0 && r.left() > 0) e.param = readParam(r, b);
        return e;
    }

    static int buttonBit(String name) {
        for (int i = 0; i < BUTTONS.length; i++) if (BUTTONS[i].equals(name)) return 1 << i;
        throw new IllegalArgumentException(name);
    }

    static int u16(byte[] b, int at) { return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8; }
}
