package app.mixxxo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/*
 * Draws the MIXXXO mixer and turns touches into MixerModel updates.
 * Everything is drawn in design units (720 high) and scaled to the screen.
 */
final class MixxxoView extends View {

    interface Callbacks {
        void onPickDevice();             // the USB box in the master section was tapped
        void onLayerChanged(int layer);  // MIX / FX / LIB / BOTH was tapped
        void onSettings();               // the MIXXXO logo was tapped
    }

    private static final int BG = 0xFF101015;
    private static final int PANEL = 0xFF1B1B23;
    private static final int PANEL_LINE = 0xFF2C2C38;
    private static final int ROW_ALT = 0xFF20202A;
    private static final int WAVE_BG = 0xFF0B0B10;
    private static final int TEXT = 0xFFE6E6EE;
    private static final int TEXT_DIM = 0xFF8A8A9A;
    private static final int KNOB = 0xFF262630;
    private static final int TRACK = 0xFF3A3A48;
    private static final int BTN = 0xFF262630;
    private static final int OK = 0xFF6EE68C;
    private static final int BAD = 0xFFFF5555;
    private static final int LAYER_ON = 0xFFFF6A00;   // MIXXXO orange
    private static final int LED_OFF = 0xFF2A2A34;
    private static final float SPAN = 135f;   // knob travel each side of 12 o'clock, degrees

    private final MixerModel model;
    private final Callbacks callbacks;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flat = new Paint();   // waveform columns: no anti-aliasing
    private final RectF rect = new RectF();
    private float scale = 1f, offX, offY;
    private int midiState = MidiLink.STATE_NONE;
    private String midiName;

    // waveform columns, worked out once per track and width
    private final byte[][] waveFor = new byte[2][];
    private final int[] waveForW = new int[2];
    private final int[][] waveColor = new int[2][];
    private final int[][] waveDim = new int[2][];
    private final float[][] waveAmp = new float[2][];

    /** Moving waveform: how many beats of the track fit across it. */
    private static final int SCROLL_BEATS = 16;

    /** The points the moving waveform is drawn from (the detailed waveform, else the overview). */
    private static final class Src {
        Object key;
        int n;
        double perMs;          // points per ms of the track
        float[] amp;
        int[] color, dim;
        byte[] lo, mi, hi;
    }
    private final Src[] src = {new Src(), new Src()};

    /** Cover icons by track id (a few, the newest kept). */
    private final java.util.LinkedHashMap<Integer, Bitmap> covers = new java.util.LinkedHashMap<Integer, Bitmap>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<Integer, Bitmap> e) {
            return size() > 12;
        }
    };
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    // reused touch arrays
    private final int[] ids = new int[16], xs = new int[16], ys = new int[16];
    private int usbBoxFinger = -1, logoFinger = -1;
    /** The time this frame is drawn for (ms), for the moving play position and beat lights. */
    private long frameTime;

    MixxxoView(Context context, MixerModel model, Callbacks callbacks) {
        super(context);
        this.model = model;
        this.callbacks = callbacks;
        Typeface mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        text.setTypeface(mono);
        text.setTextSize(15f);
        text.setTextAlign(Paint.Align.CENTER);
        title.setTypeface(mono);
        title.setTextSize(32f);
        title.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        setBackgroundColor(BG);
        setHapticFeedbackEnabled(true);
    }

    /** A track's cover icon arrived (null: it has none). */
    void setCover(int trackId, Bitmap b) {
        covers.put(trackId, b);
        invalidate();
    }

    boolean hasCover(int trackId) {
        return covers.containsKey(trackId);
    }

    void setMidiState(int state, String name) {
        midiState = state;
        midiName = name;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if (h > w) {
            // portrait: 720 x 1280 design units, scaled to fit, centred
            model.layoutPortrait();
            scale = Math.min(w / (float) MixerModel.PORTRAIT_W, h / (float) MixerModel.PORTRAIT_H);
        } else {
            // landscape: 720 design units high; wider screens get wider strips, narrower ones are letterboxed
            scale = h / (float) MixerModel.DESIGN_H;
            int designW = (int) (w / scale);
            if (designW < MixerModel.MIN_DESIGN_W) {
                scale = w / (float) MixerModel.MIN_DESIGN_W;
                designW = MixerModel.MIN_DESIGN_W;
            }
            model.layout(designW);
        }
        offX = (w - model.designW * scale) / 2f;
        offY = (h - model.designH * scale) / 2f;
    }

    // ---- touch ----

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        final int action = e.getActionMasked();
        final int lifted = action == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        int n = 0;
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount() && n < 16; i++) {
                if (i == lifted) {
                    continue;
                }
                ids[n] = e.getPointerId(i);
                xs[n] = (int) ((e.getX(i) - offX) / scale);
                ys[n] = (int) ((e.getY(i) - offY) / scale);
                n++;
            }
        }
        // the USB box in the master section opens the device list, the page
        // buttons switch right away, taps on the library list select a track
        boolean tapped = false;
        if (action == MotionEvent.ACTION_DOWN && android.os.Build.VERSION.SDK_INT >= 30) {
            // touch events as they come, not bundled once per frame: less delay
            requestUnbufferedDispatch(e);
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int i = e.getActionIndex();
            int x = (int) ((e.getX(i) - offX) / scale), y = (int) ((e.getY(i) - offY) / scale);
            if (MixerModel.inside(model.usb, x, y)) {
                usbBoxFinger = e.getPointerId(i);
            }
            if (MixerModel.inside(model.logo, x, y)) {
                logoFinger = e.getPointerId(i);
            }
            int l = model.layerAt(x, y);
            if (l >= 0 && l != model.layer) {
                model.setLayer(l);
                callbacks.onLayerChanged(l);
                tapped = true;
            }
            if (model.libraryTap(x, y)) {
                tapped = true;
            }
        }
        if (action == MotionEvent.ACTION_MOVE && model.plId < 0 && model.libW > 0) {
            model.plDrag((int) ((e.getY(0) - offY) / scale));   // scrolls the playlists
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (action == MotionEvent.ACTION_UP) {
                model.plUp((int) ((e.getY(0) - offY) / scale));   // a tap opens a playlist
            } else {
                model.plCancel();
            }
        }
        if (usbBoxFinger >= 0 && (action == MotionEvent.ACTION_UP
                || (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == usbBoxFinger))) {
            usbBoxFinger = -1;
            callbacks.onPickDevice();
        }
        if (logoFinger >= 0 && (action == MotionEvent.ACTION_UP
                || (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == logoFinger))) {
            logoFinger = -1;
            callbacks.onSettings();
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            usbBoxFinger = -1;
            logoFinger = -1;
        }

        int fb = model.touch(ids, xs, ys, n, SystemClock.uptimeMillis());
        if (tapped) {
            fb = Math.max(fb, MixerModel.FEEDBACK_PRESS);
        }
        if (fb == MixerModel.FEEDBACK_STEP) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        } else if (fb == MixerModel.FEEDBACK_PRESS) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (fb == MixerModel.FEEDBACK_HOME) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        invalidate();
        return true;
    }

    // ---- drawing helpers ----

    private static int mix(int a, int b, int t) {   // t: 0 = a, 255 = b
        int it = 255 - t;
        int r = (((a >> 16) & 0xFF) * it + ((b >> 16) & 0xFF) * t) / 255;
        int g = (((a >> 8) & 0xFF) * it + ((b >> 8) & 0xFF) * t) / 255;
        int bl = ((a & 0xFF) * it + (b & 0xFF) * t) / 255;
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private void box(Canvas c, float x, float y, float w, float h, int color) {
        fill.setColor(color);
        c.drawRect(x, y, x + w, y + h, fill);
    }

    private void frame(Canvas c, float x, float y, float w, float h, int color, float t) {
        stroke.setColor(color);
        stroke.setStrokeWidth(t);
        stroke.setStrokeCap(Paint.Cap.BUTT);
        c.drawRect(x + t / 2, y + t / 2, x + w - t / 2, y + h - t / 2, stroke);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    private void label(Canvas c, String s, float cx, float top, int color) {
        text.setColor(color);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(s, cx, top - text.ascent(), text);
    }

    private void labelLeft(Canvas c, String s, float x, float top, int color) {
        text.setColor(color);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(s, x, top - text.ascent(), text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    private void labelRight(Canvas c, String s, float x, float top, int color) {
        text.setColor(color);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText(s, x, top - text.ascent(), text);
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Centred label, made smaller when it is wider than maxW. */
    private void labelFit(Canvas c, String s, float cx, float top, int color, float maxW) {
        float size = text.getTextSize(), tw = text.measureText(s);
        if (tw > maxW && tw > 0) {
            text.setTextSize(Math.max(9f, size * maxW / tw));
            float shift = (size - text.getTextSize()) / 2f;
            label(c, s, cx, top + shift, color);
            text.setTextSize(size);
        } else {
            label(c, s, cx, top, color);
        }
    }

    /** s cut to fit maxW with the current text size ("~" marks the cut). */
    private String fit(String s, float maxW) {
        if (text.measureText(s) <= maxW) {
            return s;
        }
        int n = text.breakText(s, true, Math.max(0, maxW - text.measureText("~")), null);
        return s.substring(0, Math.max(0, n)) + "~";
    }

    private static String time(int seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    private static String bpmText(int bpm10) {
        return bpm10 / 10 + "." + bpm10 % 10;
    }

    // ---- drawing ----

    @Override
    protected void onDraw(Canvas c) {
        frameTime = MixerModel.clock();
        c.save();
        c.translate(offX, offY);
        c.scale(scale, scale);
        drawPanels(c);
        drawPhaseBars(c);
        for (int d = 0; d < 2; d++) {
            if (model.bpmLabel[d][0] > 0) {
                text.setTextSize(14f);
                labelRight(c, model.bpmNow(d) + " BPM", model.bpmLabel[d][0], model.bpmLabel[d][1] + 1,
                        d == 0 ? MixerModel.DECK1 : MixerModel.DECK2);
                text.setTextSize(15f);
            }
        }
        for (int d = 0; d < 2; d++) {
            if (model.deckHead[d][2] > 0) {
                drawDeckHead(c, d);
            }
        }
        if (model.showWaves) {
            for (int d = 0; d < 2; d++) {
                if (model.info[d][2] > 0) {
                    drawDeckInfo(c, d);
                }
                int[] r = model.wave[d];
                drawWave(c, d, r[0], r[1], r[2], r[3], d == 0 ? MixerModel.DECK1 : MixerModel.DECK2);
            }
        }
        if (model.libW > 0) {
            drawLibrary(c);
        }
        for (int d = 0; d < 2; d++) {
            if (model.beatDisplay[d][2] > 0) {
                drawBeatDisplay(c, d);
            }
        }
        drawMaster(c);
        for (MixerModel.Control ctl : model.controls) {
            if (!ctl.visible) {
                continue;
            }
            switch (ctl.kind) {
                case KNOB: drawKnob(c, ctl); break;
                case FADER: drawFader(c, ctl); break;
                default: drawButton(c, ctl); break;
            }
        }
        c.restore();
        if (model.animating()) {
            postInvalidateOnAnimation();   // play position and beat lights move on every frame
        }
    }

    /** The page's background panels and divider lines, as the model laid them out. */
    private void drawPanels(Canvas c) {
        for (MixerModel.Panel p : model.panels) {
            if (p.line) {
                box(c, p.x, p.y, p.w, 1, PANEL_LINE);
                continue;
            }
            box(c, p.x, p.y, p.w, p.h, PANEL);
            if (p.bar != 0) {
                box(c, p.x, p.y, p.w, 3, p.bar);
            }
            if (p.title == null) {
                continue;
            }
            int col = p.bar != 0 ? p.bar : TEXT_DIM;
            if (p.number > 0) {   // BOTH: strip number and name
                text.setTextSize(p.w < 100 ? 11f : 15f);
                labelLeft(c, String.valueOf(p.number), p.x + 4, p.y + 8, TEXT_DIM);
                float avail = p.w - 20;
                if (text.measureText(p.title) > avail - 20) {
                    float size = text.getTextSize();
                    text.setTextSize(Math.max(8f, Math.min(size, size * avail / text.measureText(p.title))));
                    labelLeft(c, p.title, p.x + 16, p.y + 9, col);
                } else {
                    label(c, p.title, p.x + p.w / 2f + 6, p.y + 8, col);
                }
                text.setTextSize(15f);
            } else if (p.titleLeft) {
                labelLeft(c, p.title, p.x + 10, p.y + 8, col);
            } else {
                label(c, p.title, p.x + p.w / 2f, p.y + 8, col);
            }
        }
    }

    /** MIX: the deck's beat size (loop and beat jump size), big, next to BEAT x2 / BEAT /2. */
    private void drawBeatDisplay(Canvas c, int d) {
        int[] r = model.beatDisplay[d];
        int col = d == 0 ? MixerModel.DECK1 : MixerModel.DECK2;
        float cx = r[0] + r[2] / 2f, h = r[3];
        box(c, r[0], r[1], r[2], r[3], WAVE_BG);
        frame(c, r[0], r[1], r[2], r[3], col, 2);
        // BPM now on top, beat size below
        text.setTextSize(19f);
        labelFit(c, model.bpmNow(d), cx, r[1] + h * 0.08f, TEXT, r[2] - 6);
        text.setTextSize(10f);
        label(c, "BPM", cx, r[1] + h * 0.08f + 21, TEXT_DIM);
        box(c, r[0] + 6, r[1] + h / 2f, r[2] - 12, 1, PANEL_LINE);
        String size = model.beatSize(d);
        text.setTextSize(size.length() > 3 ? 15f : 19f);
        labelFit(c, size, cx, r[1] + h / 2f + 5, col, r[2] - 6);
        text.setTextSize(10f);
        label(c, "BEATS", cx, r[1] + h / 2f + 27, TEXT_DIM);
        text.setTextSize(15f);
    }

    /** Beat phase of both decks: 16 LEDs = a bar of 4 beats; green while the beat grids are aligned. */
    private void drawPhaseBars(Canvas c) {
        boolean aligned = model.aligned(frameTime);
        for (int d = 0; d < 2; d++) {
            int[] r = model.phaseBars[d];
            if (r[2] == 0) {
                continue;
            }
            int col = d == 0 ? MixerModel.DECK1 : MixerModel.DECK2;
            MixerModel.Deck deck = model.decks[d];
            boolean has = deck.lengthCs > 0;
            int lit = has ? (int) (model.phaseNow(d, frameTime) * 16) % 16 : -1;
            float cell = (r[2] - 3 * 2f) / 16f;   // a little gap after every 4 LEDs
            for (int i = 0; i < 16; i++) {
                float lx = r[0] + i * cell + (i / 4) * 2f;
                int on = aligned ? OK : col;
                int color = i == lit ? on : i % 4 == 0 && has ? mix(LED_OFF, col, 60) : LED_OFF;
                box(c, lx + 0.5f, r[1], cell - 1f, r[3], color);
            }
        }
    }

    /** MIX: DECK n, track name, BPM and time left above the waveform. */
    private void drawDeckInfo(Canvas c, int d) {
        int x = model.info[d][0], y = model.info[d][1], w = model.info[d][2];
        int col = d == 0 ? MixerModel.DECK1 : MixerModel.DECK2;
        MixerModel.Deck deck = model.decks[d];
        String deckName = "DECK " + model.deckNo(d);
        labelLeft(c, deckName, x, y, col);
        float nameX = x + text.measureText(deckName) + 14;
        float right = x + w;
        if (deck.lengthCs > 0) {
            // time left at the speed the deck plays now
            int left = (int) ((1 - model.posNow(d, frameTime)) * deck.lengthCs / 100.0 / model.rate(d));
            String bpm = model.bpmNow(d);
            String info = (bpm.equals("-") ? "" : bpm + " BPM  ") + "-" + time(left);
            labelRight(c, info, right, y, col);
            right -= text.measureText(info) + 14;
        }
        String name;
        int nameColor = TEXT;
        Library.Track t = deck.trackId >= 0 ? model.trackById(deck.trackId) : null;
        if (t != null) {
            name = t.name;
        } else if (!deck.heard) {
            name = "NO DATA FROM MIXXX";
            nameColor = TEXT_DIM;
        } else if (deck.lengthCs == 0) {
            name = "NO TRACK";
            nameColor = TEXT_DIM;
        } else {
            name = model.library.loaded ? "TRACK NOT IN THE LIST" : "TRACK (NO LIBRARY)";
            nameColor = TEXT_DIM;
        }
        text.setTextSize(14f);
        labelLeft(c, fit(name, right - nameX), nameX, y + 1, nameColor);
        text.setTextSize(15f);
    }

    /** The deck's waveform: the moving one (play position in the middle, beat grid) and the overview strip under it. */
    private void drawWave(Canvas c, int d, int x, int y, int w, int h, int col) {
        if (h >= 50) {
            int oh = 14;
            drawScroll(c, d, x, y, w, h - oh - 3, col);
            drawOverview(c, d, x, y + h - oh, w, oh, false);
        } else {
            drawOverview(c, d, x, y, w, h, true);
        }
    }

    /** Why there is no waveform ("" = no track). */
    private String waveMessage(MixerModel.Deck deck) {
        return deck.lengthCs == 0 ? ""
                : !model.library.loaded ? "NO WAVEFORM: LIBRARY NOT CONNECTED"
                : deck.trackId < 0 ? "NO WAVEFORM: TRACK NOT FOUND"
                : deck.waveMissing ? "WAITING FOR MIXXX TO ANALYSE THE TRACK" : "LOADING WAVEFORM";
    }

    /**
     * Moving waveform: the play position stays in the middle, the track runs
     * through it; SCROLL_BEATS beats across. Beat lines from Mixxx's beat grid,
     * the first beat of each bar in the deck's colour.
     */
    private void drawScroll(Canvas c, int d, int x, int y, int w, int h, int col) {
        MixerModel.Deck deck = model.decks[d];
        box(c, x, y, w, h, WAVE_BG);
        float cx = x + w / 2f;
        if (deck.lengthCs > 0) {
            double nowMs = model.trackMsNow(d, frameTime);
            double beatLen = MixerModel.beatLenMs(deck);
            double span = beatLen > 0 ? SCROLL_BEATS * beatLen : 8000;
            double msPerPx = span / w;
            Src s = waveSource(d);
            double gL = model.eqGain(d, 0), gM = model.eqGain(d, 1), gH = model.eqGain(d, 2);
            boolean flatEq = Math.abs(gL - 1) < 0.02 && Math.abs(gM - 1) < 0.02 && Math.abs(gH - 1) < 0.02;
            // the loop: shaded while it runs, outlined while it is only set
            if (deck.loopEndMs > deck.loopStartMs) {
                float lx0 = cx + (float) ((deck.loopStartMs - nowMs) / msPerPx);
                float lx1 = cx + (float) ((deck.loopEndMs - nowMs) / msPerPx);
                float a0 = Math.max(x, lx0), a1 = Math.min(x + w, lx1);
                if (a1 > a0) {
                    box(c, a0, y, a1 - a0, h, deck.loopOn ? 0x38FFDC50 : 0x14FFFFFF);
                }
                int edge = deck.loopOn ? MixerModel.SHIFT : 0x80FFFFFF;
                if (lx0 >= x && lx0 <= x + w) {
                    box(c, lx0 - 1, y, 2, h, edge);
                }
                if (lx1 >= x && lx1 <= x + w) {
                    box(c, lx1 - 1, y, 2, h, edge);
                }
            }
            if (s != null) {
                float mid = y + h / 2f, half = h / 2f - 1;
                int halfW = w / 2;
                for (int px = 0; px < w; px++) {
                    double t = nowMs + (px - halfW) * msPerPx;
                    if (t < 0) {
                        continue;
                    }
                    int i0 = (int) (t * s.perMs), i1 = (int) ((t + msPerPx) * s.perMs);
                    if (i0 >= s.n) {
                        break;
                    }
                    int best = i0;
                    for (int i = i0 + 1; i <= i1 && i < s.n; i++) {
                        if (s.amp[i] > s.amp[best]) {
                            best = i;
                        }
                    }
                    float a;
                    int color;
                    if (flatEq) {
                        a = s.amp[best] * half;
                        color = px < halfW ? s.dim[best] : s.color[best];
                    } else {   // the EQ knobs change the bands: height and colour follow
                        int lo = s.lo[best] & 0xFF, mi = s.mi[best] & 0xFF, hi = s.hi[best] & 0xFF;
                        float l = (float) (lo * gL), m = (float) (mi * gM), h2 = (float) (hi * gH);
                        float sum = lo + mi + hi;
                        a = s.amp[best] * half * (sum > 0 ? Math.min(1.6f, (l + m + h2) / sum) : 0);
                        float mx = Math.max(1, Math.max(l, Math.max(m, h2)));
                        color = 0xFF000000 | (int) (255 * l / mx) << 16 | (int) (217 * m / mx) << 8 | (int) (255 * h2 / mx);
                        if (px < halfW) {
                            color = mix(color, WAVE_BG, 110);
                        }
                    }
                    a = Math.min(a, half);
                    if (a < 0.5f) {
                        continue;
                    }
                    flat.setColor(color);
                    c.drawRect(x + px, mid - a, x + px + 1, mid + a, flat);
                }
            } else {
                box(c, x, y + h / 2f, w, 1, PANEL_LINE);
                text.setTextSize(13f);
                label(c, waveMessage(deck), cx, y + h / 2f - 20, TEXT_DIM);
                text.setTextSize(15f);
            }
            if (deck.anchorValid && beatLen > 0) {
                double half = w / 2.0 * msPerPx;
                long k0 = (long) Math.ceil((nowMs - half - deck.anchorMs) / beatLen);
                long k1 = (long) Math.floor((nowMs + half - deck.anchorMs) / beatLen);
                for (long k = k0; k <= k1; k++) {
                    float bx = cx + (float) ((deck.anchorMs + k * beatLen - nowMs) / msPerPx);
                    if ((((deck.anchorIdx + k) % 4) + 4) % 4 == 0) {
                        box(c, bx - 1.5f, y, 3, h, (col & 0x00FFFFFF) | 0xD0000000);
                        box(c, bx - 5, y, 10, 4, col);
                        box(c, bx - 5, y + h - 4, 10, 4, col);
                    } else {
                        box(c, bx - 0.5f, y, 1, h, 0x70FFFFFF);
                    }
                }
            }
        }
        box(c, cx - 1.5f, y, 3, h, 0xFFFFFFFF);
        if (deck.lengthCs > 0) {
            drawEqBadge(c, d, x + 4, y + 4, Math.min(44, h - 8));
            if (deck.loopOn) {
                text.setTextSize(13f);
                String t = "LOOP " + model.beatSize(d);
                float tw = text.measureText(t) + 12;
                box(c, x + w - tw - 4, y + 4, tw, 18, MixerModel.SHIFT);
                label(c, t, x + w - 4 - tw / 2f, y + 5, BG);
                text.setTextSize(15f);
            }
        }
        frame(c, x, y, w, h, TRACK, 1);
    }

    /** EQ of the deck as the phone's knobs set it: three bars L M H (line = flat), KILL when a band is off. */
    private void drawEqBadge(Canvas c, int d, float x, float y, float h) {
        int[] colors = {0xFFFF3B3B, 0xFF3BD96B, 0xFF4A8CFF};
        String[] names = {"L", "M", "H"};
        box(c, x, y, 42, h, 0xC0101015);
        float base = y + h - 12, full = h - 16, unity = full / 2f;
        text.setTextSize(9f);
        for (int b = 0; b < 3; b++) {
            double g = model.eqGain(d, b);
            float bx = x + 4 + b * 13;
            float bh = (float) Math.min(full, g <= 1 ? g * unity : unity + (g - 1) / 3 * unity);
            box(c, bx, base - bh, 9, Math.max(1, bh), g < 0.02 ? 0xFF404048 : colors[b]);
            label(c, g < 0.02 ? "X" : names[b], bx + 4.5f, base + 1, g < 0.02 ? BAD : TEXT_DIM);
        }
        box(c, x + 2, base - unity, 38, 1, 0x90FFFFFF);
        text.setTextSize(15f);
    }

    /** The points for the moving waveform of a deck, worked out once per track. */
    private Src waveSource(int d) {
        MixerModel.Deck deck = model.decks[d];
        byte[] data;
        double perMs;
        if (deck.waveFull != null && deck.waveFullId == deck.trackId && deck.waveFullRate > 0) {
            data = deck.waveFull;
            perMs = deck.waveFullRate / 1000.0;
        } else if (deck.wave != null && deck.waveId == deck.trackId && deck.lengthCs > 0) {
            data = deck.wave;
            perMs = (data.length / 4) / (deck.lengthCs * 10.0);
        } else {
            return null;
        }
        Src s = src[d];
        if (s.key == data) {
            return s;
        }
        int n = data.length / 4;
        int peak = 1;
        for (int i = 0; i < n; i++) {
            peak = Math.max(peak, data[4 * i] & 0xFF);
        }
        s.amp = new float[n];
        s.color = new int[n];
        s.dim = new int[n];
        s.lo = new byte[n];
        s.mi = new byte[n];
        s.hi = new byte[n];
        for (int i = 0; i < n; i++) {
            int lo = data[4 * i + 1] & 0xFF, mi = data[4 * i + 2] & 0xFF, hi = data[4 * i + 3] & 0xFF;
            s.lo[i] = data[4 * i + 1];
            s.mi[i] = data[4 * i + 2];
            s.hi[i] = data[4 * i + 3];
            int m = Math.max(1, Math.max(lo, Math.max(mi, hi)));
            int color = 0xFF000000 | (255 * lo / m) << 16 | (217 * mi / m) << 8 | (255 * hi / m);
            s.color[i] = color;
            s.dim[i] = mix(color, WAVE_BG, 110);
            s.amp[i] = (data[4 * i] & 0xFF) / (float) peak;
        }
        s.n = n;
        s.perMs = perMs;
        s.key = data;
        return s;
    }

    /** Overview of the whole track with Mixxx's colours (red bass, green mids, blue highs) and the play position. */
    private void drawOverview(Canvas c, int d, int x, int y, int w, int h, boolean message) {
        MixerModel.Deck deck = model.decks[d];
        box(c, x, y, w, h, WAVE_BG);
        float playX = deck.lengthCs > 0 ? x + w * (float) model.posNow(d, frameTime) : -1;
        byte[] wave = deck.wave != null && deck.waveId == deck.trackId ? deck.wave : null;
        if (wave != null && wave.length >= 4) {
            prepareWave(d, wave, w);
            float mid = y + h / 2f, half = h / 2f - 1;
            int[] colors = waveColor[d], dims = waveDim[d];
            float[] amps = waveAmp[d];
            for (int px = 0; px < w; px++) {
                float a = amps[px] * half;
                if (a < 0.5f) {
                    continue;
                }
                flat.setColor(x + px < playX ? dims[px] : colors[px]);
                c.drawRect(x + px, mid - a, x + px + 1, mid + a, flat);
            }
        } else {
            box(c, x, y + h / 2f, w, 1, PANEL_LINE);
            String msg = waveMessage(deck);
            if (message && !msg.isEmpty()) {
                text.setTextSize(13f);
                label(c, msg, x + w / 2f, y + h / 2f - 20, TEXT_DIM);
                text.setTextSize(15f);
            }
        }
        if (deck.lengthCs > 0 && deck.loopEndMs > deck.loopStartMs) {
            float len = deck.lengthCs * 10f;
            float l0 = x + w * deck.loopStartMs / len, l1 = x + w * deck.loopEndMs / len;
            box(c, l0, y, Math.max(2, l1 - l0), h, deck.loopOn ? 0x70FFDC50 : 0x30FFFFFF);
        }
        if (playX >= 0) {
            box(c, playX - 1, y, 3, h, 0xFFFFFFFF);
        }
        frame(c, x, y, w, h, TRACK, 1);
    }

    /** MIX big faders: the deck's cover icon and BPM, then DECK n, time left and the track. */
    private void drawDeckHead(Canvas c, int d) {
        int[] r = model.deckHead[d];
        int col = d == 0 ? MixerModel.DECK1 : MixerModel.DECK2;
        MixerModel.Deck deck = model.decks[d];
        int icon = 72;
        float ix = d == 0 ? r[0] : r[0] + r[2] - icon, iy = r[1];
        Bitmap b = deck.trackId >= 0 ? covers.get(deck.trackId) : null;
        if (b != null) {
            rect.set(ix, iy, ix + icon, iy + icon);
            c.drawBitmap(b, null, rect, bitmapPaint);
        } else {   // no cover: a record in the deck's colour
            box(c, ix, iy, icon, icon, mix(BG, col, 40));
            fill.setColor(0xFF15151B);
            c.drawCircle(ix + icon / 2f, iy + icon / 2f, icon / 2f - 6, fill);
            fill.setColor(deck.lengthCs > 0 ? col : TEXT_DIM);
            c.drawCircle(ix + icon / 2f, iy + icon / 2f, 9, fill);
        }
        frame(c, ix, iy, icon, icon, col, 2);
        // BPM next to the icon
        float bx = d == 0 ? r[0] + icon + 8 : r[0], bw = r[2] - icon - 8, bcx = bx + bw / 2f;
        text.setTextSize(30f);
        labelFit(c, model.bpmNow(d), bcx, iy + 6, TEXT, bw);
        text.setTextSize(12f);
        label(c, "BPM", bcx, iy + 44, col);
        String size = model.beatSize(d);
        label(c, "LOOP " + size, bcx, iy + 58, TEXT_DIM);
        // DECK n and time left, then the track in two lines
        float ty = iy + icon + 6;
        text.setTextSize(14f);
        labelLeft(c, "DECK " + model.deckNo(d), r[0], ty, col);
        if (deck.lengthCs > 0) {
            int left = (int) ((1 - model.posNow(d, frameTime)) * deck.lengthCs / 100.0 / model.rate(d));
            labelRight(c, "-" + time(left), r[0] + r[2], ty, col);
        }
        Library.Track t = deck.trackId >= 0 ? model.trackById(deck.trackId) : null;
        String one, two = "";
        int nameColor = TEXT;
        if (t != null) {
            int cut = t.name.indexOf(" - ");
            if (cut > 0) {
                one = t.name.substring(cut + 3);
                two = t.name.substring(0, cut);
            } else {
                one = t.name;
            }
        } else {
            nameColor = TEXT_DIM;
            one = !deck.heard ? "NO DATA FROM MIXXX" : deck.lengthCs == 0 ? "NO TRACK" : "TRACK NOT IN THE LIST";
        }
        text.setTextSize(13f);
        labelLeft(c, fit(one, r[2]), r[0], ty + 18, nameColor);
        labelLeft(c, fit(two, r[2]), r[0], ty + 34, TEXT_DIM);
        text.setTextSize(15f);
    }

    /** Works out colour and height of every waveform column once per track and width. */
    private void prepareWave(int d, byte[] wave, int w) {
        if (waveFor[d] == wave && waveForW[d] == w) {
            return;
        }
        int n = wave.length / 4;
        int peak = 1;
        for (int i = 0; i < n; i++) {
            peak = Math.max(peak, wave[4 * i] & 0xFF);
        }
        int[] colors = new int[w], dims = new int[w];
        float[] amps = new float[w];
        for (int px = 0; px < w; px++) {
            int i0 = (int) ((long) px * n / w), i1 = Math.max(i0 + 1, (int) ((long) (px + 1) * n / w));
            int a = 0;
            long lo = 0, mi = 0, hi = 0;
            for (int i = i0; i < i1 && i < n; i++) {
                a = Math.max(a, wave[4 * i] & 0xFF);
                lo += wave[4 * i + 1] & 0xFF;
                mi += wave[4 * i + 2] & 0xFF;
                hi += wave[4 * i + 3] & 0xFF;
            }
            long m = Math.max(1, Math.max(lo, Math.max(mi, hi)));
            int color = 0xFF000000 | (int) (255 * lo / m) << 16 | (int) (217 * mi / m) << 8 | (int) (255 * hi / m);
            colors[px] = color;
            dims[px] = mix(color, WAVE_BG, 150);
            amps[px] = a / (float) peak;
        }
        waveFor[d] = wave;
        waveForW[d] = w;
        waveColor[d] = colors;
        waveDim[d] = dims;
        waveAmp[d] = amps;
    }

    /** LIB page: the playlists of Mixxx, nothing else. */
    private void drawPlaylists(Canvas c) {
        int x = model.libX, w = model.libW, top = model.libY;
        String[][] pl = model.playlists;
        text.setTextSize(13f);
        if (pl == null || pl.length == 0) {
            float cy = top + model.libH / 3f;
            label(c, pl == null ? model.library.status.isEmpty() ? model.plStatus : model.library.status
                    : model.plStatus, x + w / 2f, cy, TEXT_DIM);
            label(c, "THE PLAYLISTS COME FROM mixxxo-library", x + w / 2f, cy + 30, TEXT_DIM);
            label(c, "ON THE PC, OVER WI-FI", x + w / 2f, cy + 50, TEXT_DIM);
            text.setTextSize(15f);
            return;
        }
        labelRight(c, pl.length + (pl.length == 1 ? " PLAYLIST" : " PLAYLISTS"), x + w - 16, top + 10,
                MixerModel.LIB);
        labelLeft(c, "TAP A PLAYLIST TO OPEN IT", x + 16, model.libInfoY, TEXT_DIM);
        int rowH = MixerModel.PL_ROW_H;
        text.setTextSize(17f);
        for (int i = 0; i < model.libRows && model.plFirst + i < pl.length; i++) {
            String[] p = pl[model.plFirst + i];
            int y = model.libRowY + i * rowH;
            box(c, x + 8, y, w - 16, rowH - 4, ROW_ALT);
            box(c, x + 8, y, 5, rowH - 4, MixerModel.LIB);
            float cw = text.measureText("0000");
            labelRight(c, p[2], x + w - 20, y + (rowH - 4 - (text.descent() - text.ascent())) / 2f, TEXT_DIM);
            labelLeft(c, fit(p[1], w - 16 - 24 - cw - 20), x + 24,
                    y + (rowH - 4 - (text.descent() - text.ascent())) / 2f, TEXT);
        }
        // scroll bar
        if (pl.length > model.libRows) {
            float trackH = model.libRows * rowH;
            float bh = Math.max(24f, trackH * model.libRows / pl.length);
            float by = model.libRowY + (trackH - bh) * model.plFirst / (pl.length - model.libRows);
            box(c, x + w - 6, by, 3, bh, TEXT_DIM);
        }
        text.setTextSize(15f);
    }

    private void drawLibrary(Canvas c) {
        int x = model.libX, w = model.libW, top = model.libY;
        Library lib = model.library;
        if (model.plId < 0) {
            drawPlaylists(c);
            return;
        }
        // BACK button on the left, the playlist's name next to it; SEARCH and SYNC on the right
        text.setTextSize(13f);
        if (lib.loaded) {
            float lx = x + 8 + 130 + 12;
            labelLeft(c, fit(model.plName, x + w - 250 - lx), lx, top + 10, TEXT);
        }
        if (!lib.loaded) {
            float cy = top + model.libH / 3f;
            label(c, lib.status.isEmpty() ? "LOADING " + model.plName.toUpperCase(java.util.Locale.ROOT) + " ..."
                    : lib.status, x + w / 2f, cy, TEXT_DIM);
            label(c, "THE LIST COMES FROM mixxxo-library", x + w / 2f, cy + 30, TEXT_DIM);
            label(c, "ON THE PC, OVER WI-FI", x + w / 2f, cy + 50, TEXT_DIM);
            text.setTextSize(15f);
            return;
        }
        int n = lib.viewCount();
        // info line: where Mixxx's selection is, or the search
        String pos = (lib.cursor < 0 ? "-" : String.valueOf(lib.cursor + 1)) + " / " + lib.tracks.length;
        labelRight(c, pos, x + w - 16, model.libInfoY, MixerModel.LIB);
        float infoW = w - 32 - text.measureText(pos) - 16;
        String info;
        int infoColor = TEXT_DIM;
        if (model.selState == MixerModel.SEL_NOT_IN_LIST) {
            Library.Track other = model.selOtherId >= 0 ? model.trackById(model.selOtherId) : null;
            info = "MIXXX HAS SELECTED " + (other != null ? other.name : "A TRACK") + " - NOT IN THIS LIST";
            infoColor = BAD;
        } else if (!lib.filter.isEmpty()) {
            info = "SEARCH \"" + lib.filter + "\": " + n + (n == 1 ? " TRACK" : " TRACKS");
            infoColor = TEXT;
        } else if (model.gotoTarget >= 0) {
            info = "MOVING MIXXX THERE ...";
        } else {
            info = "SORTED BY " + lib.sort;
        }
        labelLeft(c, fit(info, infoW), x + 16, model.libInfoY, infoColor);
        int first = model.libraryFirstRow();
        int rowH = MixerModel.LIB_ROW_H;
        for (int i = 0; i < model.libRows && first + i < n; i++) {
            int idx = lib.viewTrack(first + i);
            Library.Track t = lib.tracks[idx];
            int y = model.libRowY + i * rowH;
            boolean sel = idx == lib.cursor;
            if (sel) {
                box(c, x + 8, y, w - 16, rowH - 2, MixerModel.LIB);
            } else if (idx == model.gotoTarget) {
                frame(c, x + 8, y, w - 16, rowH - 2, MixerModel.LIB, 2);
            } else if ((first + i) % 2 == 1) {
                box(c, x + 8, y, w - 16, rowH - 2, ROW_ALT);
            }
            // loaded in deck 1 / deck 2
            if (model.decks[0].trackId == t.id) {
                box(c, x + 8, y, 4, rowH - 2, MixerModel.DECK1);
            }
            if (model.decks[1].trackId == t.id) {
                box(c, x + 13, y, 4, rowH - 2, MixerModel.DECK2);
            }
            String bpm = t.bpm10 > 0 ? String.valueOf((t.bpm10 + 5) / 10) : "-";
            labelRight(c, bpm, x + w - 16, y + 6, sel ? BG : TEXT_DIM);
            float nameW = w - 16 - 10 - 8 - text.measureText("000") - 10;
            labelLeft(c, fit(t.name, nameW), x + 20, y + 6, sel ? BG : TEXT);
        }
        if (n == 0) {
            label(c, lib.filter.isEmpty() ? "THIS LIST IS EMPTY" : "NOTHING FOUND", x + w / 2f,
                    top + model.libH / 3f, TEXT_DIM);
        }
        text.setTextSize(15f);
    }

    private void drawKnob(Canvas c, MixerModel.Control k) {
        boolean shifted = model.shiftOn() && k.labelShift != null;
        int col = shifted ? MixerModel.SHIFT : k.color;
        float cx = k.x + k.w / 2f, cy = k.cy, r = k.r;
        labelFit(c, model.labelOf(k), cx, k.y + 4, shifted || k.tinted ? col : TEXT, k.w - 4);
        // track and value arc (Android angles: 0 = 3 o'clock; ours: 0 = 12 o'clock)
        float ring = r + 5.5f;
        rect.set(cx - ring, cy - ring, cx + ring, cy + ring);
        stroke.setStrokeWidth(r >= 48 ? 7f : 5f);
        stroke.setColor(TRACK);
        c.drawArc(rect, -90f - SPAN, 2 * SPAN, false, stroke);
        float aVal = -SPAN + 2 * SPAN * k.value / 127f;
        float aFrom = k.home == 64 ? 0f : k.home == 127 ? SPAN : -SPAN;
        if (k.value != k.home) {
            stroke.setColor(col);
            c.drawArc(rect, -90f + Math.min(aFrom, aVal), Math.abs(aVal - aFrom), false, stroke);
        }
        if (k.steps != null) {   // a dot on the ring for every position
            fill.setColor(TEXT_DIM);
            for (int v : k.steps) {
                double a = Math.toRadians(-SPAN + 2 * SPAN * v / 127f);
                c.drawCircle(cx + (float) Math.sin(a) * ring, cy - (float) Math.cos(a) * ring, 2.5f, fill);
            }
        }
        int body = k.tinted ? mix(KNOB, col, 60) : KNOB;
        fill.setColor(k.finger >= 0 ? mix(body, col, 70) : body);
        c.drawCircle(cx, cy, r, fill);
        if (k.tinted) {   // coloured rim
            stroke.setColor(mix(KNOB, col, 170));
            stroke.setStrokeWidth(2f);
            c.drawCircle(cx, cy, r - 1, stroke);
        }
        double rad = Math.toRadians(aVal);
        float sx = (float) Math.sin(rad), sy = (float) -Math.cos(rad);
        stroke.setColor(TEXT);
        String step = MixerModel.stepName(k);
        if (step == null) {
            c.drawLine(cx + sx * 8, cy + sy * 8, cx + sx * (r - 6), cy + sy * (r - 6), stroke);
        } else {   // short pointer at the rim, the position's name in the middle
            boolean small = r < 40;
            float in = r - (small ? 10 : 14);
            c.drawLine(cx + sx * in, cy + sy * in, cx + sx * (r - 4), cy + sy * (r - 4), stroke);
            text.setTextSize(small ? 12f : 15f);
            text.setColor(k.value == 0 ? TEXT_DIM : col);
            c.drawText(step, cx, cy - (text.ascent() + text.descent()) / 2f, text);
            text.setTextSize(15f);
        }
    }

    private void drawFader(Canvas c, MixerModel.Control f) {
        float cx = f.x + f.w / 2f;
        final int top = MixerModel.faderTop(f), bottom = MixerModel.faderBottom(f);
        labelFit(c, model.labelOf(f), cx, f.y + 2, TEXT, f.w - 4);
        box(c, cx - 3, top, 6, bottom - top, TRACK);
        int cap = bottom - f.value * (bottom - top) / 127;
        int home = bottom - f.home * (bottom - top) / 127;
        if (f.home == 64) {
            box(c, cx - 18, home - 1, 36, 3, TEXT_DIM);
        }
        int from = f.home == 64 ? home : bottom;
        box(c, cx - 3, Math.min(cap, from), 6, Math.abs(cap - from), f.color);
        for (int i = 0; i <= 10; i++) {
            int y = top + i * (bottom - top) / 10;
            int len = i % 5 == 0 ? 10 : 6;
            box(c, cx + 14, y, len, 1, PANEL_LINE);
            box(c, cx - 14 - len, y, len, 1, PANEL_LINE);
        }
        int capColor = f.finger >= 0 ? mix(0xFFD0D0D8, f.color, 90) : 0xFFD0D0D8;
        float cw = Math.min(56, f.w - 10), ch = 24;
        box(c, cx - cw / 2, cap - ch / 2, cw, ch, capColor);
        box(c, cx - cw / 2, cap - 1, cw, 3, f.color);
        frame(c, cx - cw / 2, cap - ch / 2, cw, ch, 0xFF60606C, 1);
    }

    private void drawButton(Canvas c, MixerModel.Control b) {
        boolean lit = model.isLit(b);
        boolean shifted = model.shiftOn() && b.labelShift != null;
        int col = shifted ? MixerModel.SHIFT : b.color;
        int bg = lit ? col : BTN;
        if (b.pressed) {
            bg = mix(bg, 0xFFFFFFFF, 110);
        }
        box(c, b.x, b.y, b.w, b.h, bg);
        frame(c, b.x, b.y, b.w, b.h, lit ? mix(col, 0xFFFFFFFF, 80) : mix(BTN, col, 150), 2);
        if (b.big) {
            text.setTextSize(22f);
        }
        labelFit(c, model.labelOf(b), b.x + b.w / 2f, b.y + (b.h - (text.descent() - text.ascent())) / 2f,
                lit ? BG : col, b.w - 8);
        text.setTextSize(15f);
    }

    private void drawMaster(Canvas c) {
        // logo = settings menu
        int[] lg = model.logo;
        float cx = lg[0] + lg[2] / 2f;
        String t = "MIXXXO";
        boolean small = lg[3] < 50;   // MIX big faders: one row, the logo is a button
        if (small) {
            box(c, lg[0], lg[1], lg[2], lg[3], BTN);
            title.setTextSize(Math.min(24f, 32f * (lg[2] - 12) / title.measureText(t)));
        }
        float tw = title.measureText(t), cw = tw / t.length();
        float ty = small ? lg[1] + (lg[3] - (title.descent() - title.ascent())) / 2f : lg[1] + 4;
        title.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < t.length(); i++) {
            title.setColor(mix(0xFFFF6A00, 0xFFD61E8F, i * 255 / 5));
            c.drawText(t.substring(i, i + 1), cx - tw / 2 + i * cw, ty - title.ascent(), title);
        }
        title.setTextSize(32f);
        if (!small) {
            text.setTextSize(13f);
            label(c, "TAP: SETTINGS", cx, lg[1] + lg[3] - 15, TEXT_DIM);
            text.setTextSize(15f);
        }

        // MIDI connection (tap = pick a device)
        int[] u = model.usb;
        int dot = BAD;
        String state = "NO PC";
        if (midiState == MidiLink.STATE_CONNECTED) {
            dot = OK;
            state = midiName != null && midiName.length() <= 9 ? midiName : "CONNECTED";
        } else if (midiState == MidiLink.STATE_UNSUPPORTED) {
            state = "NO MIDI";
        }
        box(c, u[0], u[1], u[2], u[3], BTN);
        fill.setColor(dot);
        c.drawCircle(u[0] + 16, u[1] + u[3] / 2f, 6, fill);
        labelLeft(c, fit(state.toUpperCase(), u[2] - 36), u[0] + 30, u[1] + (u[3] - 16) / 2f - 1, dot);

        int[] si = model.shiftInd;
        boolean sh = model.shiftOn();
        if (si[2] > 0) {
            box(c, si[0], si[1], si[2], si[3], sh ? MixerModel.SHIFT : BTN);
            label(c, sh ? "SHIFT ON" : "SHIFT OFF", si[0] + si[2] / 2f, si[1] + (si[3] - 16) / 2f, sh ? BG : TEXT_DIM);
        }

        // page switch: MIX | FX | LIB | BOTH
        int[] lb = model.layerBox;
        int bx = lb[0];
        text.setTextSize(13f);
        for (int i = 0; i < model.layerW.length; i++) {
            int sw = model.layerW[i];
            boolean on = model.layer == i;
            box(c, bx + 1, lb[1], sw - 2, lb[3], on ? LAYER_ON : BTN);
            label(c, MixerModel.LAYER_NAMES[i], bx + sw / 2f, lb[1] + (lb[3] - (text.descent() - text.ascent())) / 2f,
                    on ? BG : TEXT_DIM);
            bx += sw;
        }
        text.setTextSize(15f);

        if (model.beatLabelX >= 0) {
            label(c, "BEAT " + model.beatSize(0) + " | " + model.beatSize(1), model.beatLabelX, model.beatLabelY,
                    TEXT_DIM);
        }
    }
}
