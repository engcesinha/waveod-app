package com.waveod.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A pedal in memory, for trying the editor without one: real presets, blocks and models taken from the firmware's emulator. */
final class DemoPedal extends Pedal {
    private static final class P {
        String name = "", text = "";
        String[] options = new String[0];
        float min, max, step, def, value;
        boolean scene, synced;
        int knob;
        float baseValue;
        String baseText = "";

        P copy() {
            P p = new P();
            p.name = name; p.text = text; p.options = options; p.min = min; p.max = max; p.step = step; p.def = def;
            p.value = value; p.scene = scene; p.synced = synced; p.knob = knob; p.baseValue = baseValue; p.baseText = baseText;
            return p;
        }
    }

    private static final class B {
        int slot, menu, index, cell;
        boolean on;
        long id;
        String kind = "library", name = "", type = "";
        List<P> params = new ArrayList<>();

        B copy() {
            B b = new B();
            b.slot = slot; b.menu = menu; b.index = index; b.cell = cell; b.on = on; b.id = id; b.kind = kind; b.name = name; b.type = type;
            for (P p : params) b.params.add(p.copy());
            return b;
        }
    }

    private static final class S {
        String name = "";
        int volume = 50, tempo = 120, bpm = 120, scene;
        String[] scenes = {"A", "B", "C", "D"};
        List<B> blocks = new ArrayList<>();
        boolean dirty;
        int index;

        S copy() {
            S s = new S();
            s.name = name; s.volume = volume; s.tempo = tempo; s.bpm = bpm; s.scene = scene; s.scenes = scenes.clone();
            s.dirty = dirty; s.index = index;
            for (B b : blocks) s.blocks.add(b.copy());
            return s;
        }

        B bySlot(int slot) {
            for (B b : blocks) if (b.slot == slot) return b;
            return null;
        }

        B atCell(int cell) {
            for (B b : blocks) if (b.cell == cell) return b;
            return null;
        }

        List<B> ordered() {
            List<B> l = new ArrayList<>(blocks);
            Collections.sort(l, new Comparator<B>() {
                public int compare(B a, B b) { return Integer.compare(a.cell, b.cell); }
            });
            return l;
        }
    }

    private final List<Map<String, Object>> list = new ArrayList<>();
    private final Map<String, Object> catalogs, models;
    private final Map<Integer, S> store = new HashMap<>();
    private final Map<Integer, Map<String, Object>> rigs = new HashMap<>();
    private S ed;
    private int active;
    private long gen = 1;

    DemoPedal(String json) {
        super(null);
        Map<String, Object> root = Json.obj(Json.parse(json));
        for (Object o : Json.arr(root.get("presets"))) list.add(Json.obj(o));
        catalogs = Json.obj(root.get("catalog"));
        models = Json.obj(root.get("models"));
        for (Map.Entry<String, Object> e : Json.obj(root.get("rigs")).entrySet()) rigs.put(Integer.valueOf(e.getKey()), Json.obj(e.getValue()));
        for (int i = 0; i < list.size(); i++) if (Json.num(list.get(i).get("o")) != 2) { active = i; break; }
        ed = fetch(active).copy();
    }

    // ------------------------------------------------------------------ the stored presets
    private P param(Map<String, Object> m) {
        P p = new P();
        p.name = (String) m.get("n");
        p.min = Json.flt(m.get("min"));
        p.max = Json.flt(m.get("max"));
        p.step = Json.flt(m.get("st"));
        p.def = Json.flt(m.get("d"));
        p.value = p.baseValue = Json.flt(m.get("v"));
        p.text = p.baseText = (String) m.get("t");
        List<Object> o = Json.arr(m.get("o"));
        p.options = new String[o.size()];
        for (int i = 0; i < p.options.length; i++) p.options[i] = (String) o.get(i);
        p.scene = Boolean.TRUE.equals(m.get("sc"));
        p.synced = Boolean.TRUE.equals(m.get("sy"));
        return p;
    }

    private S fetch(int index) {
        S s = store.get(index);
        if (s != null) return s;
        s = new S();
        s.index = index;
        Map<String, Object> e = list.get(index);
        Map<String, Object> r = rigs.get(index);
        if (Json.num(e.get("o")) == 2) {
            s.name = "";
        } else {
            if (r == null) r = rigs.values().iterator().next();     // a preset that was not dumped: the first one's chain
            s.name = r == rigs.get(index) ? (String) r.get("name") : (String) e.get("n");
            s.volume = Json.num(r.get("volume"));
            s.tempo = Json.num(r.get("tempo"));
            s.bpm = Json.num(r.get("bpm"));
            s.scene = Json.num(r.get("scene"));
            List<Object> sc = Json.arr(r.get("scenes"));
            for (int i = 0; i < 4 && i < sc.size(); i++) s.scenes[i] = (String) sc.get(i);
            for (Object bo : Json.arr(r.get("blocks"))) {
                Map<String, Object> bm = Json.obj(bo);
                B b = new B();
                b.slot = Json.num(bm.get("slot"));
                b.on = Boolean.TRUE.equals(bm.get("on"));
                b.menu = Json.num(bm.get("menu"));
                b.index = Json.num(bm.get("index"));
                b.id = ((Number) bm.get("id")).longValue();
                b.cell = Json.num(bm.get("cell"));
                b.kind = (String) bm.get("kind");
                b.name = (String) bm.get("name");
                b.type = (String) bm.get("type");
                for (Object po : Json.arr(bm.get("params"))) b.params.add(param(Json.obj(po)));
                s.blocks.add(b);
            }
        }
        store.put(index, s);
        return s;
    }

    // ------------------------------------------------------------------ Pedal
    @Override
    Info info() {
        Info i = new Info();
        i.protocol = 25;
        i.presets = list.size();
        i.active = active;
        i.modified = ed.dirty;
        i.version = "DEMO (sem pedal)";
        return i;
    }

    @Override
    List<Entry> presets() {
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> m = list.get(i);
            Entry e = new Entry();
            e.index = i;
            e.origin = Json.num(m.get("o"));
            e.place = Json.num(m.get("pl"));
            S s = store.get(i);
            e.name = s != null && e.origin != 2 ? s.name : (String) m.get("n");
            e.active = i == active;
            out.add(e);
        }
        return out;
    }

    @Override
    void load(int index) {
        active = index;
        ed = fetch(index).copy();
        ed.index = index;
        ed.dirty = false;
        gen++;
    }

    @Override
    void erase(int index) {
        S s = new S();
        s.index = index;
        store.put(index, s);
        list.get(index).put("o", 2.0);
        list.get(index).put("n", "");
        if (index == active) { ed = s.copy(); }
    }

    @Override
    Rig rig() {
        Rig g = new Rig();
        g.gen = gen;
        g.index = active;
        g.dirty = ed.dirty;
        g.volume = ed.volume;
        g.tempo = ed.tempo;
        g.bpm = ed.bpm;
        g.scene = ed.scene;
        g.name = ed.name;
        g.sceneNames = ed.scenes.clone();
        List<B> ord = ed.ordered();
        g.order = new int[ord.size()];
        for (int i = 0; i < g.order.length; i++) g.order[i] = ord.get(i).slot;
        g.blocks = new BlockInfo[ed.blocks.size()];
        for (int i = 0; i < g.blocks.length; i++) {
            B b = ed.blocks.get(i);
            BlockInfo bi = new BlockInfo();
            bi.slot = b.slot; bi.on = b.on; bi.menu = b.menu; bi.index = b.index; bi.id = b.id; bi.cell = b.cell;
            bi.kind = b.kind; bi.params = b.params.size(); bi.name = b.name; bi.type = b.type;
            g.blocks[i] = bi;
        }
        return g;
    }

    private Param out(P p, int k) {
        Param r = new Param();
        r.k = k; r.knob = p.knob; r.synced = p.synced; r.scene = p.scene; r.min = p.min; r.max = p.max; r.step = p.step;
        r.def = p.def; r.value = p.value; r.name = p.name; r.text = p.text; r.options = p.options;
        return r;
    }

    @Override
    List<Param> block(int slot) throws PedalException {
        B b = ed.bySlot(slot);
        if (b == null) throw new PedalException("bloco " + slot + " não existe");
        List<Param> l = new ArrayList<>();
        for (int k = 0; k < b.params.size(); k++) l.add(out(b.params.get(k), k));
        return l;
    }

    @Override
    List<Item> catalog(int menu) {
        List<Item> l = new ArrayList<>();
        Object c = catalogs.get(String.valueOf(menu));
        if (c == null) return l;
        for (Object o : Json.arr(c)) {
            Map<String, Object> m = Json.obj(o);
            Item it = new Item();
            it.index = Json.num(m.get("i"));
            it.id = ((Number) m.get("id")).longValue();
            it.kind = (String) m.get("k");
            it.name = (String) m.get("n");
            it.type = (String) m.get("t");
            l.add(it);
        }
        return l;
    }

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

    /** The text the pedal would show: an option's name, or the dumped text with its number swapped for the new value. */
    private static String format(P p, float v) {
        if (p.options.length > 0) {
            int i = Math.round((v - p.min) / (p.step > 0 ? p.step : 1f));
            return p.options[Math.max(0, Math.min(p.options.length - 1, i))];
        }
        Matcher m = NUMBER.matcher(p.baseText);
        String num;
        if (m.find()) {
            int dec = m.group(1) == null ? 0 : m.group(1).length() - 1;
            num = String.format(java.util.Locale.US, "%." + dec + "f", v);
            return p.baseText.substring(0, m.start()) + num + p.baseText.substring(m.end());
        }
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    private void fillModel(B b, int menu, int index, Item it) {
        b.menu = menu;
        b.index = index;
        b.id = it.id;
        b.kind = it.kind;
        b.name = it.name;
        b.type = it.type;
        b.params.clear();
        Object ps = models.get(menu + "/" + index);
        if (ps != null) for (Object po : Json.arr(ps)) b.params.add(param(Json.obj(po)));
    }

    private Item item(int menu, int index) {
        for (Item it : catalog(menu)) if (it.index == index) return it;
        return null;
    }

    @Override
    EditResult edit(int op, int a, int b, int c, float value, String text) {
        EditResult r = new EditResult();
        r.gen = gen;
        B blk = ed.bySlot(a);
        switch (op) {
            case EDIT_PARAM:
                if (blk == null || b < 0 || b >= blk.params.size()) { r.result = -21; return r; }
                P p = blk.params.get(b);
                float v = Math.max(p.min, Math.min(p.max, value));
                p.value = v;
                p.text = format(p, v);
                ed.dirty = true;
                r.param = out(p, b);
                break;
            case EDIT_ON:
                if (blk == null) { r.result = -21; return r; }
                blk.on = b != 0;
                ed.dirty = true;
                break;
            case EDIT_PLACE: {
                Item it = item(b, c);
                if (a < 0 || a > 11 || ed.atCell(a) != null || it == null) { r.result = -1; return r; }
                int slot = -1;
                for (int i = 0; i < 12 && slot < 0; i++) if (ed.bySlot(i) == null) slot = i;
                if (slot < 0) { r.result = -1; return r; }
                B nb = new B();
                nb.slot = slot; nb.cell = a; nb.on = true;
                fillModel(nb, b, c, it);
                ed.blocks.add(nb);
                ed.dirty = true;
                r.result = slot;
                break;
            }
            case EDIT_MOVE: {
                if (blk == null || b < 0 || b > 11) { r.result = -21; return r; }
                B other = ed.atCell(b);
                if (other != null) other.cell = blk.cell;
                blk.cell = b;
                ed.dirty = true;
                break;
            }
            case EDIT_REMOVE:
                if (blk == null) { r.result = -21; return r; }
                ed.blocks.remove(blk);
                ed.dirty = true;
                break;
            case EDIT_REPLACE: {
                Item it = item(b, c);
                if (blk == null || it == null) { r.result = -1; return r; }
                fillModel(blk, b, c, it);
                ed.dirty = true;
                break;
            }
            case EDIT_SCENE:
                ed.scene = Math.max(0, Math.min(3, a));
                break;
            case EDIT_VOLUME:
                ed.volume = Math.max(0, Math.min(100, a));
                ed.dirty = true;
                break;
            case EDIT_BPM:
                if (a < 40 || a > 300) { r.result = -21; return r; }
                ed.bpm = a;
                ed.dirty = true;
                break;
            case EDIT_NAME:
                ed.name = text == null ? "" : text;
                ed.dirty = true;
                break;
            case EDIT_SAVE: {
                if (a < 0 || a >= list.size()) { r.result = -21; return r; }
                S saved = ed.copy();
                saved.dirty = false;
                saved.index = a;
                store.put(a, saved);
                list.get(a).put("o", 0.0);
                list.get(a).put("n", saved.name);
                active = a;
                ed.dirty = false;
                ed.index = a;
                break;
            }
            default:
                r.result = -21;
                return r;
        }
        gen++;
        r.gen = gen;
        return r;
    }
}
