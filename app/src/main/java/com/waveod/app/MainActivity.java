package com.waveod.app;

import android.app.Activity;
import android.content.Context;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;

/** Remote control of the waveod pedal: its display on the phone, with every button, knob and touch. */
public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ScreenView screen;
    private TextView status;
    private Thread worker;
    private volatile boolean running;
    private MidiTransport transport;

    // state sent to the pedal; the worker thread reads it and the UI thread writes it
    private final Object lock = new Object();
    private int heldMask, touch = -1, tx, ty;
    private final int[] turn = new int[4];
    private boolean dirty;
    private long heldUntil;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101010);
        status = new TextView(this);
        status.setTextColor(0xFFCCCCCC);
        status.setPadding(16, 8, 16, 8);
        status.setText("Ligue o pedal na porta USB do celular.");
        root.addView(status);
        screen = new ScreenView(this);
        screen.setTouchListener((state, x, y) -> {
            synchronized (lock) {
                touch = state;
                tx = x;
                ty = y;
                dirty = true;
                lock.notifyAll();
            }
        });
        root.addView(screen, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 16 buttons
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        for (int i = 0; i < Pedal.BUTTONS.length; i++) {
            Button bt = new Button(this);
            bt.setText(Pedal.BUTTONS[i]);
            bt.setAllCaps(false);
            final int bit = 1 << i;
            bt.setOnTouchListener((v, e) -> {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) { setHeld(bit, true); v.setPressed(true); }
                else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) { setHeld(bit, false); v.setPressed(false); }
                return true;
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            grid.addView(bt, lp);
        }
        root.addView(grid);

        // knobs: MENU encoder and K1..K3, one detent per tap
        String[] names = {"MENU", "K1", "K2", "K3"};
        for (int k = 0; k < 4; k++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = new TextView(this);
            t.setText(names[k]);
            t.setTextColor(0xFFFFFFFF);
            t.setMinWidth(120);
            row.addView(t);
            row.addView(turnButton(k, -5, "−−"));
            row.addView(turnButton(k, -1, "−"));
            row.addView(turnButton(k, 1, "+"));
            row.addView(turnButton(k, 5, "++"));
            root.addView(row);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    private Button turnButton(int knob, int d, String label) {
        Button bt = new Button(this);
        bt.setText(label);
        bt.setOnClickListener(v -> {
            synchronized (lock) {
                turn[knob] += d;
                dirty = true;
                lock.notifyAll();
            }
        });
        return bt;
    }

    private void setHeld(int bit, boolean down) {
        synchronized (lock) {
            if (down) heldMask |= bit; else heldMask &= ~bit;
            dirty = true;
            lock.notifyAll();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        worker = new Thread(this::run, "pedal");
        worker.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        running = false;
        if (worker != null) worker.interrupt();
        if (transport != null) { transport.close(); transport = null; }
    }

    private void say(String s) { ui.post(() -> status.setText(s)); }

    private MidiTransport open() throws Exception {
        MidiManager mm = (MidiManager) getSystemService(Context.MIDI_SERVICE);
        MidiDeviceInfo[] list = mm.getDevices();
        for (MidiDeviceInfo d : list) {
            if (d.getInputPortCount() < 1 || d.getOutputPortCount() < 1) continue;
            final MidiDeviceInfo want = d;
            final Object[] box = new Object[1];
            final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            mm.openDevice(want, dev -> { box[0] = dev; done.countDown(); }, ui);
            done.await(5, java.util.concurrent.TimeUnit.SECONDS);
            if (box[0] != null) return new MidiTransport((android.media.midi.MidiDevice) box[0]);
        }
        return null;
    }

    private void run() {
        int[] frame = new int[Pedal.SCREEN_W * Pedal.SCREEN_H];
        while (running) {
            try {
                if (transport == null) {
                    transport = open();
                    if (transport == null) { say("Nenhum pedal MIDI USB encontrado. Conecte-o (cabo OTG) e aguarde."); Thread.sleep(1500); continue; }
                }
                Pedal p = new Pedal(transport);
                Pedal.Info info = p.info();
                say("Pedal " + info.version + " · protocolo " + info.protocol + " · preset " + (info.active + 1) + "/" + info.presets
                    + (info.modified ? " (modificado)" : ""));
                int y = 0;
                while (running) {
                    pushControls(p);
                    int n = p.screenRows(y, 4, frame);
                    y += n;
                    if (y >= Pedal.SCREEN_H) {
                        y = 0;
                        final int[] copy = frame.clone();
                        ui.post(() -> screen.setFrame(copy));
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                say("Sem comunicação: " + e.getMessage() + " — tentando de novo");
                if (transport != null) { transport.close(); transport = null; }
                try { Thread.sleep(1500); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** Send the controls when something changed, or often enough that a held button stays held (the pedal drops it after 2 s). */
    private void pushControls(Pedal p) throws IOException, InterruptedException {
        int mask, t, x, y;
        int[] tr = new int[4];
        synchronized (lock) {
            long now = System.currentTimeMillis();
            boolean hold = heldMask != 0 || touch == 1;
            if (!dirty && !(hold && now > heldUntil)) return;
            mask = heldMask; t = touch; x = tx; y = ty;
            System.arraycopy(turn, 0, tr, 0, 4);
            java.util.Arrays.fill(turn, 0);
            dirty = false;
            heldUntil = now + 800;
            if (touch == 0) touch = -1;          // a release goes once, then the pedal's own panel again
        }
        p.controls(mask, tr, t, x, y);
    }
}
