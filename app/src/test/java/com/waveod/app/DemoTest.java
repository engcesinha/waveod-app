package com.waveod.app;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class DemoTest {
    static int failed;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
        if (!ok) failed++;
    }

    public static void main(String[] a) throws Exception {
        DemoPedal d = new DemoPedal(new String(Files.readAllBytes(Paths.get(a[0])), "UTF-8"));
        Pedal.Info info = d.info();
        List<Pedal.Entry> pl = d.presets();
        check(pl.size() == 240 && info.presets == 240, "240 presets, active " + info.active + " '" + pl.get(info.active).name + "'");
        Pedal.Rig r = d.rig();
        check(r.blocks.length > 5 && r.order.length == r.blocks.length, "rig: " + r.blocks.length + " blocks, '" + r.name + "'");
        Pedal.BlockInfo b0 = r.blocks[0];
        List<Pedal.Param> ps = d.block(b0.slot);
        check(!ps.isEmpty(), b0.name + ": " + ps.size() + " params, first " + ps.get(0).name + "=" + ps.get(0).text);
        Pedal.EditResult e = d.edit(Pedal.EDIT_PARAM, b0.slot, 0, 0, ps.get(0).max, null);
        check(e.result == 0 && e.param.value == ps.get(0).max, "param edit -> '" + e.param.text + "'");
        e = d.edit(Pedal.EDIT_ON, b0.slot, b0.on ? 0 : 1, 0, 0f, null);
        check(d.rig().bySlot(b0.slot).on != b0.on && d.rig().dirty, "on/off and dirty flag");
        List<Pedal.Item> cat = d.catalog(b0.menu);
        check(cat.size() > 1, "catalog of menu " + b0.menu + ": " + cat.size());
        e = d.edit(Pedal.EDIT_REPLACE, b0.slot, b0.menu, cat.get(1).index, 0f, null);
        check(e.result == 0 && d.rig().bySlot(b0.slot).name.equals(cat.get(1).name), "replace -> " + d.rig().bySlot(b0.slot).name + " with " + d.block(b0.slot).size() + " params");
        int before = d.rig().blocks.length;
        int placed = -1;
        List<Pedal.Item> amps = d.catalog(4);
        for (int cell = 0; cell < 12 && placed < 0; cell++) {
            e = d.edit(Pedal.EDIT_PLACE, cell, 4, amps.get(0).index, 0f, null);
            if (e.result >= 0) placed = e.result;
        }
        check(placed >= 0 && d.rig().blocks.length == before + 1, "place an amp (" + amps.get(0).name + ") in slot " + placed + ", " + d.block(placed).size() + " params");
        e = d.edit(Pedal.EDIT_REMOVE, placed, 0, 0, 0f, null);
        check(d.rig().blocks.length == before, "remove");
        d.edit(Pedal.EDIT_NAME, 0, 0, 0, 0f, "Meu Teste");
        e = d.edit(Pedal.EDIT_SAVE, 20, 0, 0, 0f, null);
        check(e.result == 0 && d.presets().get(20).name.equals("Meu Teste"), "save as preset 21 -> '" + d.presets().get(20).name + "'");
        d.load(1);
        check(d.rig().index == 1 && !d.rig().dirty, "load preset 2: '" + d.rig().name + "' " + d.rig().blocks.length + " blocks");
        d.load(20);
        check(d.rig().name.equals("Meu Teste"), "preset 21 reloads with the edit");
        d.erase(20);
        check(d.presets().get(20).origin == 2, "erase");
        System.out.println(failed == 0 ? "0 failed" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
