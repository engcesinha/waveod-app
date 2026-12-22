package com.waveod.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** Runs on the PC against packets captured from the emulated pedal: java ProtocolTest vectors/. */
public class ProtocolTest {
    static int failed;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) failed++;
    }

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    public static void main(String[] a) throws Exception {
        String dir = a[0];
        List<String> lines = Files.readAllLines(Paths.get(dir, "log.txt"));
        byte[] shot = Files.readAllBytes(Paths.get(dir, "screen.bgra"));
        int tx = 0, txOk = 0, rx = 0, rxMsgs = 0;
        Sysex.Reassembler txr = new Sysex.Reassembler(), rxr = new Sysex.Reassembler();
        int[] frame = new int[Pedal.SCREEN_W * Pedal.SCREEN_H];
        int rowsGot = 0, lzoMatches = 0;
        for (String ln : lines) {
            String[] f = ln.split(" ");
            byte[] p = hex(f[1]);
            if (f[0].equals("tx")) {
                tx++;
                Sysex.Msg m = txr.feed(p);
                if (m != null) {                         // a whole request: our encoder must give the same packets back
                    byte[] again = Sysex.message(m.cmd, m.payload);
                    boolean same = true;
                    List<byte[]> ps = Sysex.packets(again, m.flag);
                    // the log holds this request's packets: the last ps.size() tx entries; compare the last one
                    same = java.util.Arrays.equals(ps.get(ps.size() - 1), p);
                    if (same) txOk++;
                    else System.out.println("  tx differs: cmd " + Integer.toHexString(m.cmd));
                }
            } else {
                rx++;
                Sysex.Msg m = rxr.feed(p);
                if (m != null) {
                    rxMsgs++;
                    if (m.cmd == Pedal.SCREEN && m.payload.length >= 8) {
                        int at = Sysex.get32(m.payload, 0), n = Sysex.get32(m.payload, 4);
                        for (int i = 0; i < n * Pedal.SCREEN_W; i++)
                            frame[at * Pedal.SCREEN_W + i] = Sysex.get32(m.payload, 8 + 4 * i) | 0xFF000000;
                        rowsGot += n;
                    }
                }
            }
        }
        check(tx > 0 && txOk > 0, "requests re-encoded identical: " + txOk);
        check(rxMsgs > 0, "replies reassembled: " + rxMsgs + " of " + rx + " packets");
        check(rowsGot >= Pedal.SCREEN_H, "screen rows decoded: " + rowsGot);
        int diff = 0;
        for (int i = 0; i < frame.length; i++)
            if (frame[i] != (Sysex.get32(shot, 4 * i) | 0xFF000000)) diff++;
        check(diff == 0, "frame equals the Python decode (" + diff + " pixels differ)");
        // LZO round trip, sizes around the encoder's two forms
        for (int n : new int[] {0, 1, 17, 238, 239, 255, 256, 273, 510, 7680, 15000}) {
            byte[] d = new byte[n];
            for (int i = 0; i < n; i++) d[i] = (byte) (i * 31 + 7);
            byte[] back = Lzo.decompress(Lzo.store(d));
            check(java.util.Arrays.equals(d, back), "lzo store/decompress " + n + " bytes");
        }
        // the control requests: what Pedal.controls sends must be the packets the Python Studio sent
        List<byte[]> sent = new ArrayList<>();
        Pedal p = new Pedal(new Pedal.Transport() {
            public void send(byte[] s) { sent.add(s); }
            public byte[] receive(long t) { return null; }
            public void drain() { }
        });
        p.timeoutMs = 20;
        try { p.controls(Pedal.buttonBit("MENU"), null, -1, 0, 0); } catch (IOException e) { /* no answer, as planned */ }
        try { p.controls(0, null, -1, 0, 0); } catch (IOException e) { /* no answer, as planned */ }
        List<byte[]> logged = new ArrayList<>();
        Sysex.Reassembler r2 = new Sysex.Reassembler();
        for (String ln : lines) {
            String[] f = ln.split(" ");
            if (!f[0].equals("tx")) continue;
            Sysex.Msg m = r2.feed(hex(f[1]));
            if (m != null && m.cmd == Pedal.CONTROLS) logged.add(hex(f[1]));
        }
        check(sent.size() == 2 && logged.size() >= 2, "control packets counted: sent " + sent.size() + ", logged " + logged.size());
        check(java.util.Arrays.equals(sent.get(0), logged.get(0)) && java.util.Arrays.equals(sent.get(1), logged.get(1)),
              "controls(MENU) and controls() packets equal the Python Studio's");
        System.out.println(failed == 0 ? "0 failed" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
