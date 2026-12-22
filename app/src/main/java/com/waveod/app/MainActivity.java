package com.waveod.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.AdapterView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Editor of the waveod pedal: presets, the chain, each block's model and parameters, scenes, volume, save. */
public class MainActivity extends Activity {
    private static final int BG = 0xFF101418, PANEL = 0xFF1B2229, ACCENT = 0xFF35C4E0, TEXT = 0xFFEAF0F4, DIM = 0xFF8A98A3;

    private interface Job<T> { T run(Pedal p) throws Exception; }
    private interface Done<T> { void ok(T v); }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private MidiTransport transport;
    private Pedal pedal;
    private Pedal.Info info;

    private FrameLayout0 frame;
    private TextView title;
    private LinearLayout content;
    private int level;                       // 0 presets, 1 chain editor, 2 block parameters
    private List<Pedal.Entry> presets = new ArrayList<>();
    private Pedal.Rig rig;
    private int blockSlot = -1;
    private boolean demo;

    /** A plain vertical container (the title bar over the content). */
    private static final class FrameLayout0 extends LinearLayout {
        FrameLayout0(Context c) { super(c); setOrientation(VERTICAL); setBackgroundColor(BG); }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        frame = new FrameLayout0(this);
        title = text("WaveOD", 20, TEXT, true);
        title.setPadding(dp(16), dp(14), dp(16), dp(6));
        frame.addView(title);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        frame.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(frame);
        startDemo();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        if (transport != null) transport.close();
    }

    // ------------------------------------------------------------------ helpers
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void message(String s) {
        content.removeAllViews();
        TextView t = text(s, 16, DIM, false);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        content.addView(t);
    }

    /** Runs a pedal job off the UI thread; failures show a message with a retry. */
    private <T> void job(Job<T> j, Done<T> done) {
        final Pedal p = pedal;
        io.execute(() -> {
            try {
                final T v = j.run(p);
                if (done != null) ui.post(() -> done.ok(v));
            } catch (InterruptedException e) {
                // leaving
            } catch (final Exception e) {
                ui.post(() -> failed(e));
            }
        });
    }

    private void failed(Exception e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        content.removeAllViews();
        TextView t = text("Sem comunicação com o pedal: " + m, 16, 0xFFFF8A80, false);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        content.addView(t);
        content.addView(button("Tentar de novo", v -> { pedal = null; connect(); }));
        content.addView(button("Voltar ao modo demo", v -> startDemo()));
    }

    // ------------------------------------------------------------------ connection
    /** A pedal in memory: the whole editor works without hardware. */
    private void startDemo() {
        try {
            java.io.InputStream in = getAssets().open("demo.json");
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            io.execute(() -> {
                if (transport != null) { transport.close(); transport = null; }
            });
            pedal = new DemoPedal(new String(bo.toByteArray(), "UTF-8"));
            demo = true;
            info = pedal.info();
            job(Pedal::presets, l -> { presets = l; showPresets(); });
        } catch (Exception e) {
            failed(e);
        }
    }

    private void connect() {
        message("Conectando ao pedal… ligue-o na USB do celular (cabo OTG).");
        io.execute(() -> {
            try {
                if (transport != null) { transport.close(); transport = null; }
                MidiTransport t = openDevice();
                if (t == null) throw new java.io.IOException("nenhum dispositivo MIDI USB encontrado");
                transport = t;
                Pedal p = new Pedal(t);
                final Pedal.Info i = p.info();
                final List<Pedal.Entry> list = p.presets();
                pedal = p;
                info = i;
                demo = false;
                ui.post(() -> { presets = list; showPresets(); });
            } catch (InterruptedException e) {
                // leaving
            } catch (final Exception e) {
                ui.post(() -> failed(e));
            }
        });
    }

    private MidiTransport openDevice() throws Exception {
        MidiManager mm = (MidiManager) getSystemService(Context.MIDI_SERVICE);
        if (mm == null) throw new java.io.IOException("este aparelho não tem MIDI");
        for (MidiDeviceInfo d : mm.getDevices()) {
            if (d.getInputPortCount() < 1 || d.getOutputPortCount() < 1) continue;
            final MidiDevice[] box = new MidiDevice[1];
            final CountDownLatch done = new CountDownLatch(1);
            mm.openDevice(d, dev -> { box[0] = dev; done.countDown(); }, ui);
            done.await(8, TimeUnit.SECONDS);
            if (box[0] != null) return new MidiTransport(box[0]);
        }
        return null;
    }

    // ------------------------------------------------------------------ 1. the presets
    private void showPresets() {
        level = 0;
        title.setText(demo ? "WaveOD  ·  DEMO (sem pedal)" : "WaveOD  ·  " + info.version);
        content.removeAllViews();
        content.addView(demo
            ? button("Conectar ao pedal (USB)", v -> connect())
            : button("Modo demo (sem pedal)", v -> startDemo()));
        ListView lv = new ListView(this);
        lv.setBackgroundColor(BG);
        lv.setAdapter(new BaseAdapter() {
            public int getCount() { return presets.size(); }
            public Object getItem(int i) { return presets.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup g) {
                TextView t = v instanceof TextView ? (TextView) v : text("", 17, TEXT, false);
                Pedal.Entry e = presets.get(i);
                t.setPadding(dp(16), dp(12), dp(16), dp(12));
                t.setText(String.format("%03d   %s", i + 1, e.origin == 2 ? "(vazio)" : e.name));
                t.setTextColor(e.active ? ACCENT : (e.origin == 2 ? DIM : TEXT));
                t.setTypeface(e.active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                return t;
            }
        });
        lv.setOnItemClickListener((p, v, i, id) -> openPreset(i));
        lv.setOnItemLongClickListener((p, v, i, id) -> {
            final int n = i;
            new AlertDialog.Builder(this).setTitle("Preset " + (n + 1))
                .setItems(new String[] {"Abrir", "Apagar"}, (d, w) -> {
                    if (w == 0) openPreset(n); else confirmErase(n);
                }).show();
            return true;
        });
        content.addView(lv, new LinearLayout.LayoutParams(-1, -1));
        // go to the one that is playing
        for (int i = 0; i < presets.size(); i++) if (presets.get(i).active) { lv.setSelection(i); break; }
    }

    private void confirmErase(final int n) {
        new AlertDialog.Builder(this).setTitle("Apagar o preset " + (n + 1) + "?")
            .setMessage("Ele fica vazio. Faça backup antes (waveod Studio).")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Apagar", (d, w) -> job(p -> { p.erase(n); return p.presets(); }, l -> { presets = l; showPresets(); }))
            .show();
    }

    private void openPreset(final int n) {
        message("Abrindo o preset " + (n + 1) + "…");
        job(p -> { p.load(n); return new Object[] {p.rig(), p.presets()}; }, o -> {
            rig = (Pedal.Rig) o[0];
            @SuppressWarnings("unchecked") List<Pedal.Entry> l = (List<Pedal.Entry>) o[1];
            presets = l;
            showChain();
        });
    }

    // ------------------------------------------------------------------ 2. the chain
    private void refreshChain() {
        job(Pedal::rig, r -> { rig = r; showChain(); });
    }

    private void showChain() {
        level = 1;
        title.setText(String.format("%03d  %s%s%s", rig.index + 1, rig.name, rig.dirty ? "  ●" : "", demo ? "  [DEMO]" : ""));
        content.removeAllViews();

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.addView(button("Nome", v -> askText("Nome do preset", rig.name, 16, s -> editThen(Pedal.EDIT_NAME, 0, 0, 0, 0f, s))));
        bar.addView(button("BPM " + (rig.bpm > 0 ? rig.bpm : rig.tempo), v -> askNumber("BPM (40 a 300)", rig.bpm > 0 ? rig.bpm : rig.tempo, n -> editThen(Pedal.EDIT_BPM, n, 0, 0, 0f, null))));
        bar.addView(button("Gravar", v -> askNumber("Gravar no preset número", rig.index + 1, n -> confirmSave(n - 1))));
        content.addView(bar);

        LinearLayout scenes = new LinearLayout(this);
        scenes.setGravity(Gravity.CENTER_VERTICAL);
        scenes.addView(text("  Cena ", 14, DIM, false));
        for (int i = 0; i < 4; i++) {
            final int n = i;
            Button b = button(String.valueOf((char) ('A' + i)), v -> editThen(Pedal.EDIT_SCENE, n, 0, 0, 0f, null));
            if (rig.scene == i) b.setTextColor(ACCENT);
            scenes.addView(b);
        }
        content.addView(scenes);

        LinearLayout vol = new LinearLayout(this);
        vol.setGravity(Gravity.CENTER_VERTICAL);
        vol.addView(text("  Volume ", 14, DIM, false));
        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(rig.volume);
        final TextView vt = text(String.valueOf(rig.volume), 14, TEXT, false);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) { vt.setText(String.valueOf(v)); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) {
                final int v = s.getProgress();
                job(p -> p.edit(Pedal.EDIT_VOLUME, v, 0, 0, 0f, null), null);
            }
        });
        vol.addView(sb, new LinearLayout.LayoutParams(0, -2, 1f));
        vol.addView(vt);
        content.addView(vol);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        content.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        for (int pos = 0; pos < rig.order.length; pos++) {
            final Pedal.BlockInfo b = rig.bySlot(rig.order[pos]);
            if (b == null) continue;
            final int position = pos;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(PANEL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.setMargins(dp(8), dp(4), dp(8), dp(4));
            row.setLayoutParams(rp);
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            Switch sw = new Switch(this);
            sw.setChecked(b.on);
            sw.setOnClickListener(v -> editThen(Pedal.EDIT_ON, b.slot, ((Switch) v).isChecked() ? 1 : 0, 0, 0f, null));
            row.addView(sw);
            LinearLayout names = new LinearLayout(this);
            names.setOrientation(LinearLayout.VERTICAL);
            names.setPadding(dp(12), 0, 0, 0);
            names.addView(text(b.name, 17, b.on ? TEXT : DIM, true));
            names.addView(text(b.type + (b.params > 0 ? "  ·  " + b.params + " ajustes" : ""), 13, DIM, false));
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(v -> showParams(b.slot));
            row.setOnLongClickListener(v -> { blockMenu(b, position); return true; });
            list.addView(row);
        }
        list.addView(button("+ Adicionar bloco", v -> pickMenuForNew()));
        TextView hint = text("Toque no bloco para ajustar. Segure para trocar o modelo, mover ou remover.", 12, DIM, false);
        hint.setPadding(dp(16), dp(4), dp(16), dp(16));
        list.addView(hint);
        list.addView(button("Voltar à lista de presets", v -> job(Pedal::presets, l -> { presets = l; showPresets(); })));
    }

    private void blockMenu(final Pedal.BlockInfo b, final int position) {
        new AlertDialog.Builder(this).setTitle(b.name)
            .setItems(new String[] {"Trocar o modelo", "Mover para cima", "Mover para baixo", "Remover"}, (d, w) -> {
                if (w == 0) pickModel(b.menu, item -> editThen(Pedal.EDIT_REPLACE, b.slot, b.menu, item.index, 0f, null));
                else if (w == 1 || w == 2) {
                    int to = position + (w == 1 ? -1 : 1);
                    if (to < 0 || to >= rig.order.length) { toast("Já está na ponta"); return; }
                    Pedal.BlockInfo other = rig.bySlot(rig.order[to]);
                    if (other == null) return;
                    editThen(Pedal.EDIT_MOVE, b.slot, other.cell, 0, 0f, null);
                } else new AlertDialog.Builder(this).setTitle("Remover " + b.name + "?").setNegativeButton("Cancelar", null)
                    .setPositiveButton("Remover", (dd, ww) -> editThen(Pedal.EDIT_REMOVE, b.slot, 0, 0, 0f, null)).show();
            }).show();
    }

    private void pickMenuForNew() {
        new AlertDialog.Builder(this).setTitle("Que tipo de bloco?")
            .setItems(Pedal.MENUS, (d, w) -> {
                final int menu = w;
                pickModel(menu, item -> placeNew(menu, item.index));
            }).show();
    }

    private void placeNew(final int menu, final int index) {
        // the pedal refuses a cell that is taken or hidden: try the cells in order until one takes it
        job(p -> {
            for (int cell = 0; cell < 12; cell++) {
                Pedal.EditResult r = p.edit(Pedal.EDIT_PLACE, cell, menu, index, 0f, null);
                if (r.result >= 0) return p.rig();
            }
            throw new java.io.IOException("não há lugar livre na cadeia");
        }, r -> { rig = r; showChain(); });
    }

    private interface PickItem { void picked(Pedal.Item item); }

    private void pickModel(int menu, final PickItem done) {
        job(p -> p.catalog(menu), items -> {
            if (items.isEmpty()) { toast("Sem modelos nesta categoria"); return; }
            String[] names = new String[items.size()];
            for (int i = 0; i < names.length; i++) names[i] = items.get(i).name + (items.get(i).type.isEmpty() ? "" : "   ·  " + items.get(i).type);
            new AlertDialog.Builder(this).setTitle(Pedal.MENUS[Math.max(0, Math.min(15, menu))])
                .setItems(names, (d, w) -> done.picked(items.get(w))).show();
        });
    }

    /** One structural edit, then the chain again. */
    private void editThen(final int op, final int a, final int b, final int c, final float v, final String text) {
        job(p -> {
            Pedal.EditResult r = p.edit(op, a, b, c, v, text);
            if (r.result < 0) throw new java.io.IOException("o pedal recusou a edição (" + r.result + ")");
            return p.rig();
        }, r -> { rig = r; showChain(); });
    }

    private void confirmSave(final int index) {
        if (index < 0 || index >= presets.size()) { toast("Número fora da faixa"); return; }
        new AlertDialog.Builder(this).setTitle("Gravar no preset " + (index + 1) + "?")
            .setMessage(index == rig.index ? "Substitui a versão gravada deste preset." : "Substitui o que está no preset " + (index + 1) + ".")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Gravar", (d, w) -> job(p -> {
                Pedal.EditResult r = p.edit(Pedal.EDIT_SAVE, index, 0, 0, 0f, null);
                if (r.result < 0) throw new java.io.IOException("o pedal recusou a gravação (" + r.result + ")");
                return new Object[] {p.rig(), p.presets()};
            }, o -> {
                rig = (Pedal.Rig) o[0];
                @SuppressWarnings("unchecked") List<Pedal.Entry> l = (List<Pedal.Entry>) o[1];
                presets = l;
                toast("Gravado");
                showChain();
            })).show();
    }

    // ------------------------------------------------------------------ 3. a block's parameters
    private final java.util.HashMap<Integer, Float> sending = new java.util.HashMap<>();
    private final java.util.HashMap<Integer, Float> latest = new java.util.HashMap<>();

    private void showParams(final int slot) {
        blockSlot = slot;
        level = 2;
        Pedal.BlockInfo b = rig.bySlot(slot);
        title.setText(b == null ? "Bloco" : b.name + "  ·  " + b.type);
        message("Lendo os ajustes…");
        job(p -> p.block(slot), params -> {
            content.removeAllViews();
            ScrollView sv = new ScrollView(this);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), dp(4), dp(12), dp(16));
            sv.addView(col);
            for (Pedal.Param pr : params) col.addView(paramRow(slot, pr));
            if (params.isEmpty()) col.addView(text("Este bloco não tem ajustes.", 16, DIM, false));
            col.addView(button("Voltar à cadeia", v -> refreshChain()));
            content.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        });
    }

    private View paramRow(final int slot, final Pedal.Param pr) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout head = new LinearLayout(this);
        TextView name = text(pr.name, 15, TEXT, true);
        final TextView val = text(pr.text, 15, ACCENT, false);
        val.setGravity(Gravity.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(val);
        row.addView(head);
        name.setOnLongClickListener(v -> { sendParam(slot, pr.k, pr.def, val, null); return true; });   // long press: the default

        if (pr.options.length > 0 && pr.max - pr.min <= pr.options.length + 0.5f) {
            Spinner sp = new Spinner(this);
            sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, pr.options));
            int sel = Math.round((pr.value - pr.min) / (pr.step > 0 ? pr.step : 1f));
            sp.setSelection(Math.max(0, Math.min(pr.options.length - 1, sel)));
            final boolean[] first = {true};
            sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                    if (first[0]) { first[0] = false; return; }
                    sendParam(slot, pr.k, pr.min + pos * (pr.step > 0 ? pr.step : 1f), val, null);
                }
                public void onNothingSelected(AdapterView<?> a) { }
            });
            row.addView(sp);
        } else {
            final float step = pr.step > 0 ? pr.step : (pr.max - pr.min) / 100f;
            final int steps = Math.max(1, Math.round((pr.max - pr.min) / step));
            SeekBar sb = new SeekBar(this);
            sb.setMax(steps);
            sb.setProgress(Math.round((pr.value - pr.min) / step));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    if (user) sendParam(slot, pr.k, pr.min + p * step, val, s);
                }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { sendParam(slot, pr.k, pr.min + s.getProgress() * step, val, s); }
            });
            row.addView(sb);
        }
        return row;
    }

    /** Send a parameter, at most one request in flight per parameter; the last value wins. */
    private void sendParam(final int slot, final int k, float value, final TextView val, final SeekBar sb) {
        final int key = slot * 256 + k;
        synchronized (sending) {
            latest.put(key, value);
            if (sending.containsKey(key)) return;
            sending.put(key, value);
        }
        io.execute(() -> {
            while (true) {
                final float v;
                synchronized (sending) {
                    Float l = latest.get(key);
                    if (l == null) { sending.remove(key); return; }
                    latest.remove(key);
                    v = l;
                }
                try {
                    final Pedal.EditResult r = pedal.edit(Pedal.EDIT_PARAM, slot, k, 0, v, null);
                    if (r.param != null) ui.post(() -> val.setText(r.param.text));
                } catch (final Exception e) {
                    synchronized (sending) { sending.remove(key); latest.remove(key); }
                    ui.post(() -> failed(e));
                    return;
                }
                synchronized (sending) {
                    if (!latest.containsKey(key)) { sending.remove(key); return; }
                }
            }
        });
    }

    // ------------------------------------------------------------------ dialogs
    private interface Str { void got(String s); }
    private interface Num { void got(int n); }

    private void askText(String title, String initial, int max, final Str done) {
        final EditText e = new EditText(this);
        e.setText(initial);
        e.setSelection(initial.length());
        e.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(max)});
        new AlertDialog.Builder(this).setTitle(title).setView(e).setNegativeButton("Cancelar", null)
            .setPositiveButton("OK", (d, w) -> done.got(e.getText().toString())).show();
    }

    private void askNumber(String title, int initial, final Num done) {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(initial));
        new AlertDialog.Builder(this).setTitle(title).setView(e).setNegativeButton("Cancelar", null)
            .setPositiveButton("OK", (d, w) -> {
                try { done.got(Integer.parseInt(e.getText().toString().trim())); } catch (NumberFormatException x) { toast("Número inválido"); }
            }).show();
    }

    @Override
    public void onBackPressed() {
        if (level == 2) refreshChain();
        else if (level == 1) job(Pedal::presets, l -> { presets = l; showPresets(); });
        else super.onBackPressed();
    }
}
