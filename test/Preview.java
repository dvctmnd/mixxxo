package app.mixxxo;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Draws the layout of every page as boxes (PNG), for looking at the design on a PC: sh test/preview.sh OUTDIR */
public class Preview {
    static void rect(Graphics2D g, int[] r, Color c, String label) {
        if (r[2] <= 0) return;
        g.setColor(c);
        g.drawRect(r[0], r[1], r[2], r[3]);
        if (label != null) { g.drawString(label, r[0] + 3, r[1] + 14); }
    }

    public static void main(String[] a) throws Exception {
        for (boolean portrait : new boolean[]{false, true}) {
            for (int layer = 0; layer < 3; layer++) {
                MixerModel m = new MixerModel((s, d1, d2) -> { });
                if (portrait) m.layoutPortrait(); else m.layout(1600);
                m.setLayer(layer);
                m.setPlaylists(new String[]{"1\tHouse\tP\t12", "2\tTech\tP\t30", "3\tDnB\tP\t99"});
                BufferedImage img = new BufferedImage(m.designW, m.designH, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                g.setColor(new Color(0x101018)); g.fillRect(0, 0, m.designW, m.designH);
                g.setFont(new Font("SansSerif", Font.PLAIN, 12));
                for (MixerModel.Panel p : m.panels) {
                    g.setColor(p.line ? new Color(0x555566) : new Color(0x2A2A38));
                    if (p.line) g.drawLine(p.x, p.y, p.x + p.w, p.y); else g.fillRect(p.x, p.y, p.w, p.h);
                    if (p.title != null) { g.setColor(Color.GRAY); g.drawString(p.title, p.x + 4, p.y + 14); }
                }
                for (MixerModel.Control c : m.controls) {
                    if (!c.visible) continue;
                    g.setColor(new Color(c.color & 0xFFFFFF).darker());
                    if (c.kind == MixerModel.Kind.KNOB) {
                        g.fillOval(c.x + c.w / 2 - c.r, c.cy - c.r, 2 * c.r, 2 * c.r);
                        g.setColor(Color.WHITE); g.drawString(m.labelOf(c), c.x + 3, c.y + 14);
                    } else if (c.kind == MixerModel.Kind.FADER) {
                        g.fillRect(c.x + c.w / 2 - 4, c.y + 28, 8, c.h - 40);
                        g.setColor(Color.WHITE); g.drawString(m.labelOf(c), c.x + 3, c.y + 14);
                    } else {
                        g.fillRect(c.x, c.y, c.w, c.h);
                        g.setColor(Color.WHITE); g.drawString(m.labelOf(c), c.x + 4, c.y + c.h / 2 + 5);
                    }
                }
                rect(g, m.logo, Color.ORANGE, "MIXXXO"); rect(g, m.usb, Color.CYAN, "USB"); rect(g, m.shiftInd, Color.YELLOW, "shift");
                rect(g, m.layerBox, Color.GREEN, "MIX FX LIB");
                for (int d = 0; d < 2; d++) {
                    rect(g, m.phaseBars[d], Color.MAGENTA, "beat" + d); rect(g, m.wave[d], Color.PINK, "wave" + d);
                    rect(g, m.info[d], Color.PINK, "info"); rect(g, m.deckHead[d], Color.LIGHT_GRAY, "head" + d);
                    rect(g, m.beatDisplay[d], Color.WHITE, "beat size");
                }
                if (m.libW > 0) { g.setColor(Color.GRAY); g.drawRect(m.libX, m.libY, m.libW, m.libH); }
                g.dispose();
                ImageIO.write(img, "png", new File(a[0], (portrait ? "portrait-" : "landscape-") + MixerModel.LAYER_NAMES[layer] + ".png"));
            }
        }
    }
}
