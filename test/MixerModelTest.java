package app.mixxxo;

import java.util.*;

/** PC test of the three-page MIXXXO model (no Android needed): sh test/run.sh */
public class MixerModelTest {
    static int fails = 0, checks = 0;

    static void ok(String what, boolean cond) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL: " + what);
        }
    }

    static List<MixerModel.Control> visible(MixerModel m) {
        List<MixerModel.Control> v = new ArrayList<>();
        for (MixerModel.Control c : m.controls) {
            if (c.visible) v.add(c);
        }
        return v;
    }

    static boolean overlap(MixerModel.Control a, MixerModel.Control b) {
        return a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
    }

    static boolean has(MixerModel m, String label) {
        for (MixerModel.Control c : visible(m)) {
            if (label.equals(c.label)) return true;
        }
        return false;
    }

    static void page(String name, MixerModel m) {
        List<MixerModel.Control> v = visible(m);
        for (MixerModel.Control c : v) {
            ok(name + ": " + c.label + " inside the screen",
                    c.x >= 0 && c.y >= 0 && c.x + c.w <= m.designW && c.y + c.h <= m.designH && c.w > 0 && c.h > 0);
        }
        for (int i = 0; i < v.size(); i++) {
            for (int j = i + 1; j < v.size(); j++) {
                MixerModel.Control a = v.get(i), b = v.get(j);
                ok(name + ": " + a.label + " / " + b.label + " do not overlap", !overlap(a, b));
            }
        }
        int[] lb = m.layerBox;
        int bx = lb[0];
        boolean seg = m.layerW.length == 3;
        for (int i = 0; i < 3 && seg; i++) {
            if (m.layerAt(bx + m.layerW[i] / 2, lb[1] + 5) != i) seg = false;
            bx += m.layerW[i];
        }
        ok(name + ": three page buttons MIX / FX / LIB", seg && Arrays.equals(MixerModel.LAYER_NAMES, new String[]{"MIX", "FX", "LIB"}));
    }

    static String[] lines() {
        return new String[]{"10\tHouse\tP\t12", "11\tAuto DJ\tA\t5", "12\tTech\tP\t30", "13\tHistory 1\tH\t7"};
    }

    public static void main(String[] a) {
        List<int[]> sent = new ArrayList<>();
        for (boolean portrait : new boolean[]{false, true}) {
            MixerModel m = new MixerModel((s, d1, d2) -> sent.add(new int[]{s, d1, d2}));
            if (portrait) m.layoutPortrait(); else m.layout(1600);
            String o = portrait ? "portrait" : "landscape";

            // MIX: always the big faders, no BIG FADERS button
            m.setLayer(MixerModel.LAYER_MIX);
            page(o + " MIX", m);
            ok(o + " MIX: no BIG FADERS button", !has(m, "BIG FADERS"));
            ok(o + " MIX: volume faders", has(m, "VOLUME") && has(m, "FX MIX"));

            // FX: every effect, loop and jump
            m.setLayer(MixerModel.LAYER_FX);
            page(o + " FX", m);
            for (String l : new String[]{"REWIND", "SPIRAL", "VOX", "FX WET", "FX AMOUNT", "FX SELECT",
                    "LOOP", "LOOP IN", "LOOP OUT", "JUMP -", "JUMP +", "BEAT x2", "BEAT /2", "PLAY"}) {
                ok(o + " FX: " + l + " is there", has(m, l));
            }

            // BOTH is gone
            m.setLayer(3);
            ok(o + ": no fourth page", m.layer == MixerModel.LAYER_FX);

            // LIB: playlists only
            final int[] opened = {-2};
            final int[] refreshed = {0};
            m.plAction = (id, name) -> opened[0] = id;
            m.plRefreshAction = () -> refreshed[0]++;
            m.setLayer(MixerModel.LAYER_LIB);
            ok(o + " LIB: playlists are asked for", refreshed[0] == 1);
            page(o + " LIB list", m);
            ok(o + " LIB list: no track buttons", !has(m, "UP") && !has(m, "DOWN") && !has(m, "TAB") && !has(m, "SEARCH")
                    && !has(m, "SYNC") && !has(m, "< PLAYLISTS"));
            ok(o + " LIB list: nothing yet", m.playlists == null);
            m.setPlaylists(lines());
            ok(o + " LIB list: only real playlists (no Auto DJ, no history)", m.playlists.length == 2
                    && m.playlists[0][1].equals("House") && m.playlists[1][1].equals("Tech"));
            ok(o + " LIB list: rows fit", m.libRows >= 3);
            // tap the 2nd playlist
            int tx = m.libX + 40, ty = m.libRowY + MixerModel.PL_ROW_H + 10;
            ok(o + " LIB list: touch on the list", m.libraryTap(tx, ty));
            m.plUp(ty);
            ok(o + " LIB list: tap opens the playlist", m.plId == 12 && opened[0] == 12 && !m.library.loaded);
            page(o + " LIB playlist", m);
            ok(o + " LIB playlist: track buttons and back", has(m, "UP") && has(m, "DOWN") && has(m, "SEARCH")
                    && has(m, "SYNC") && has(m, "< PLAYLISTS"));
            // tracks arrive
            m.libraryUpdated(Library.parse("MXT1\t1\tBPM\t2\tTECH\n1\tA\tOne\t200000\t1740\t1A\n2\tB\tTwo\t210000\t1700\t2A\n"));
            ok(o + " LIB playlist: tracks shown", m.library.loaded && m.library.viewCount() == 2);
            // back
            MixerModel.Control back = null;
            for (MixerModel.Control c : visible(m)) if ("< PLAYLISTS".equals(c.label)) back = c;
            m.touch(new int[]{1}, new int[]{back.x + 5}, new int[]{back.y + 5}, 1, 1000);
            m.touch(new int[0], new int[0], new int[0], 0, 1100);
            ok(o + " LIB playlist: back shows the list again", m.plId == -1 && opened[0] == -1 && refreshed[0] == 2);
            page(o + " LIB list again", m);

            // scrolling
            String[] many = new String[40];
            for (int i = 0; i < many.length; i++) many[i] = (100 + i) + "\tList " + i + "\tP\t1";
            m.setPlaylists(many);
            int y0 = m.libRowY + 20;
            m.libraryTap(m.libX + 40, y0);
            m.plDrag(y0 - 3 * MixerModel.PL_ROW_H);
            m.plUp(y0 - 3 * MixerModel.PL_ROW_H);
            ok(o + " LIB list: dragging scrolls and opens nothing", m.plFirst == 3 && m.plId == -1);
            m.libraryTap(m.libX + 40, y0);
            m.plDrag(y0 + 100000);
            m.plUp(0);
            ok(o + " LIB list: scroll stops at the top", m.plFirst == 0);
        }
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
