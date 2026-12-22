package com.waveod.app;

import android.media.midi.MidiDevice;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** The pedal's USB MIDI port as Android's MIDI API gives it: SysEx packets in, SysEx packets out. */
final class MidiTransport implements Pedal.Transport {
    private final MidiDevice device;
    private final MidiInputPort toPedal;
    private final MidiOutputPort fromPedal;
    private final LinkedBlockingQueue<byte[]> rx = new LinkedBlockingQueue<>();
    private final ByteArrayOutputStream cur = new ByteArrayOutputStream();
    private boolean inSysex;

    MidiTransport(MidiDevice device) throws IOException {
        this.device = device;
        int in = device.getInfo().getInputPortCount(), out = device.getInfo().getOutputPortCount();
        if (in < 1 || out < 1) throw new IOException("o dispositivo não tem porta MIDI de entrada e de saída");
        toPedal = device.openInputPort(0);
        fromPedal = device.openOutputPort(0);
        if (toPedal == null || fromPedal == null) throw new IOException("não consegui abrir a porta MIDI (ocupada?)");
        fromPedal.connect(new MidiReceiver() {
            @Override
            public void onSend(byte[] data, int offset, int count, long timestamp) {
                feed(data, offset, count);
            }
        });
    }

    /** Bytes of the MIDI stream: SysEx messages F0 .. F7, which can arrive split over several calls. */
    private synchronized void feed(byte[] d, int off, int n) {
        for (int i = off; i < off + n; i++) {
            int b = d[i] & 0xFF;
            if (b >= 0xF8) continue;                                    // realtime bytes can sit inside a SysEx
            if (b == 0xF0) {
                cur.reset();
                inSysex = true;
            }
            if (!inSysex) continue;
            cur.write(b);
            if (b == 0xF7) {
                rx.add(cur.toByteArray());
                inSysex = false;
            }
        }
    }

    @Override
    public void send(byte[] sysex) throws IOException {
        toPedal.send(sysex, 0, sysex.length);
    }

    @Override
    public byte[] receive(long timeoutMs) throws InterruptedException {
        return rx.poll(timeoutMs, TimeUnit.MILLISECONDS);
    }

    @Override
    public void drain() {
        rx.clear();
    }

    void close() {
        try { fromPedal.close(); } catch (IOException ignored) { /* closing */ }
        try { toPedal.close(); } catch (IOException ignored) { /* closing */ }
        try { device.close(); } catch (IOException ignored) { /* closing */ }
    }
}
