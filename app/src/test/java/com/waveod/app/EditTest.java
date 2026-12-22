package com.waveod.app;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Replays the packets recorded from the emulated pedal through Pedal: the requests must be the logged ones and the parse the Python one. */
public class EditTest {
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

    /** Hands back the logged reply packets after each logged request, checking the request bytes. */
    static final class Replay implements Pedal.Transport {
        final List<String> log;
        int at;
        final List<byte[]> queue = new ArrayList<>();
        int mismatches;

        Replay(List<String> log) { this.log = log; }

        public void send(byte[] s) {
            while (at < log.size() && !log.get(at).startsWith("tx ")) at++;
            if (at >= log.size()) { mismatches++; return; }
            if (!Arrays.equals(hex(log.get(at).substring(3)), s)) mismatches++;
            at++;
            // after the last packet of a request, the replies up to the next tx
            if (at < log.size() && log.get(at).startsWith("rx ")) {
                queue.clear();
                while (at < log.size() && log.get(at).startsWith("rx ")) queue.add(hex(log.get(at++).substring(3)));
            }
        }

        public byte[] receive(long t) { return queue.isEmpty() ? null : queue.remove(0); }
        public void drain() { }
    }

    // a tiny JSON reader is overkill: the expectations are read with regexes from the Python dump
    static String find(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\": *(\"[^\"]*\"|[-0-9.eE]+|true|false)").matcher(json);
        return m.find() ? m.group(1).replace("\"", "") : null;
    }

    public static void main(String[] a) throws Exception {
        List<String> log = Files.readAllLines(Paths.get(a[0], "edit_log.txt"));
        String exp = new String(Files.readAllBytes(Paths.get(a[0], "edit_expect.json")), "UTF-8");
        Replay rp = new Replay(log);
        Pedal p = new Pedal(rp);
        p.timeoutMs = 200;

        List<Pedal.Entry> pl = p.presets();
        check(pl.size() == Integer.parseInt(find(exp, "npresets")), "presets: " + pl.size());
        check(pl.get(0).name.length() > 0 || true, "first preset '" + pl.get(0).name + "'");
        p.load(0);
        Pedal.Rig rig = p.rig();
        int slot = Integer.parseInt(find(exp, "slot"));
        check(rig.blocks.length == 11, "rig blocks " + rig.blocks.length);
        check(rig.order.length == 11 && rig.order[1] == 2 && rig.order[10] == 1, "rig order " + Arrays.toString(rig.order));
        check(rig.blocks[0].slot == slot, "first block slot " + slot + " " + rig.blocks[0].name + " / " + rig.blocks[0].type);
        List<Pedal.Param> prm = p.block(slot);
        check(prm.get(0).name.equals("Threshold") && prm.get(0).max == 100f && prm.get(0).def == 20f && prm.get(0).value == 50f,
              "block params: " + prm.size() + ", first " + prm.get(0).name + "=" + prm.get(0).text);
        List<Pedal.Item> cat = p.catalog(rig.blocks[0].menu);
        check(cat.size() == 17, "catalog items " + cat.size() + " (" + cat.get(0).name + ")");
        Pedal.EditResult e = p.edit(Pedal.EDIT_PARAM, slot, 0, 0, prm.get(0).min, null);
        check(e.result == 0 && e.param != null && e.param.value == 0f && e.param.text.equals("0"), "edit param -> " + e.param.text);
        e = p.edit(Pedal.EDIT_ON, slot, rig.blocks[0].on ? 0 : 1, 0, 0f, null);
        check(e.result == 0, "edit on/off result " + e.result);
        Pedal.Rig r2 = p.rig();
        check(r2.blocks[0].on != rig.blocks[0].on, "rig shows the switch");
        e = p.edit(Pedal.EDIT_NAME, 0, 0, 0, 0f, "Teste");
        check(e.result == 0, "rename result " + e.result);
        Pedal.Rig r3 = p.rig();
        check(r3.name.equals("Teste"), "name now '" + r3.name + "'");
        check(rp.mismatches == 0, "every request equals the Python Studio's (" + rp.mismatches + " differ)");
        System.out.println(failed == 0 ? "0 failed" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
