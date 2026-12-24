package app.mixxxo;

/*
 * MIXXXO - the AKAI MIDImix with the NEUNEUNEUNEU layout, as a model:
 * where every control is, what MIDI it sends and how touches move it.
 * Pure Java (no Android classes), so it can be tested on a PC.
 *
 * Every knob, fader and button of the MIDImix sends exactly the MIDI message of
 * the same control on a real AKAI MIDImix (channel 1), so the NEUNEUNEUNEU Mixxx
 * mapping works as for the real thing. LEDs light up from the MIDI Mixxx sends
 * back. The few things a MIDImix cannot do (beat size per deck without shift,
 * moving the library selection to a tapped row) use MIDI channel 2, which a real
 * MIDImix never sends; Mixxx answers on channel 2 with play positions, track
 * lengths, BPM, beat sizes and library moves (see the end of NEUNEUNEUNEU.js).
 *
 * Coordinates are "design units". Landscape: the screen is DESIGN_H (720) units
 * high and as many units wide as the screen's shape allows (at least 1280).
 * Portrait: 720 wide and 1280 high, the master section is a band on top, the
 * faders (FX MIX too) one row of 9. The layout says where every control and
 * background panel is; the screen only draws what it is given.
 *
 * Three pages (the switch under the shift indicator):
 *   MIX     the big faders view: long faders, EQ / gain / filter knobs, loop, beat
 *           size, nudge and transport per deck, moving waveforms
 *   FX      per deck all effects (Claudinho REWIND / SPIRAL / VOX, FX WET / AMOUNT /
 *           SELECT) and all loop and jump buttons (LOOP, LOOP IN, LOOP OUT, JUMP -/+,
 *           BEAT x2 / /2, PLAY) plus the faders at the bottom
 *   LIB     the playlists of Mixxx (nothing else); tap one to go into it and see its
 *           tracks, "< PLAYLISTS" goes back. LOAD and PLAY of each deck beside it.
 * Hidden controls keep their values; switching pages sends nothing to Mixxx.
 */
public final class MixerModel {

    public interface MidiOut {
        void send(int status, int data1, int data2);
    }

    public enum Kind { KNOB, FADER, BUTTON }

    public static final int DESIGN_H = 720;
    public static final int MIN_DESIGN_W = 1280;

    // colours (ARGB)
    public static final int DECK1 = 0xFF3EC6FF;
    public static final int DECK2 = 0xFFFF9A3E;
    public static final int MAGIC = 0xFFC86BFF;
    public static final int FX = 0xFFFF5AA0;
    public static final int LIB = 0xFFB4B4C8;
    public static final int MIX = 0xFF6EE68C;
    public static final int SHIFT = 0xFFFFDC50;
    public static final int GAIN = 0xFF5BE38A;      // gain knobs
    public static final int FILTER = 0xFFF2F2F7;    // filter knobs: white
    public static final int BASS = 0xFFFF3B3B;      // EQ LOW knobs: red, like the bass in the waveforms

    // vertical layout (design units)
    public static final int PANEL_Y = 4;
    public static final int PANEL_H = 712;
    public static final int KNOB_Y0 = 40;
    public static final int KNOB_CELL_H = 104;
    public static final int KNOB_R = 32;
    public static final int MUTE_Y = 360;
    public static final int REC_Y = 412;
    public static final int BTN_H = 44;
    public static final int FADER_Y = 466;
    public static final int FADER_H = 246;
    public static final int FADER_TOP = 498;      // track of a fader at FADER_Y: its y + 32 ..
    public static final int FADER_BOTTOM = 696;   // .. its y + h - 16
    public static final int STRIP_X0 = 12;
    public static final int MASTER_W = 164;
    // FX and LIB (landscape): panels on top, faders at the bottom
    public static final int TOP_BOTTOM = 458;         // everything above the faders ends here
    public static final int FADER_PANEL_Y = 462;
    // MIX, top to bottom: knobs, faders, loop / beat buttons, track + waveform
    public static final int MIX_KNOB_BOTTOM = 258;
    public static final int MIX_ROW_Y0 = 30;
    public static final int MIX_ROW_H = 114;
    public static final int MIX_FADER_PANEL_Y = 262;
    public static final int MIX_FADER_Y = 266;
    public static final int MIX_FADER_H = 230;
    public static final int MIX_BTN_PANEL_Y = 500;
    public static final int MIX_BTN_Y0 = 508;       // second row: + BTN_H + 4
    public static final int MIX_WAVE_PANEL_Y = 610;
    public static final int WAVE_Y = 636;
    public static final int WAVE_H = 74;
    // FX page (landscape): two big knob rows per deck, then PLAY / LOOP
    public static final int FX_PAGE_ROW_Y0 = 36;
    public static final int FX_PAGE_ROW_H = 112;
    // knob rows, big buttons, library list
    public static final int FX_ROW_Y0 = 36;
    public static final int FX_ROW_H = 150;
    public static final int FX_BTN_Y = 362;
    public static final int FX_BTN_H = 88;
    public static final int LIB_ROW_Y = 64;
    public static final int LIB_ROW_H = 28;
    public static final int LIB_ROWS = 10;
    public static final int LIB_BTN_H = 40;
    // page switch in the master section
    public static final int LAYER_Y = 176;
    public static final int LAYER_H = 40;
    // nudge buttons in the master section (deck 1 row, deck 2 row), above SHIFT
    public static final int NUDGE_Y = 252;
    /** MIX big faders: deck 1 VOLUME, FX MIX (-1), deck 2 VOLUME (the speed has + / - buttons). */
    static final int[] BIG_FADER_ORDER = {0, -1, 5};
    public static final int NUDGE_ROW = 52;

    public static final int LAYER_MIX = 0, LAYER_FX = 1, LAYER_LIB = 2;
    public static final String[] LAYER_NAMES = {"MIX", "FX", "LIB"};
    /** Widths of the three page buttons; together MASTER_W - 16. */
    public static final int[] LAYER_W = {49, 49, 50};
    public static final int PL_ROW_H = 44;   // one playlist in the list
    // knob CCs of the MIX / FX pages, row by row, left to right over both decks
    static final int[] MIX_GRID = {0x10, 0x11, 0x12, 0x34, 0x33, 0x32, 0x14, 0x15, 0x16, 0x30, 0x2F, 0x2E};
    static final int[] FX_GRID = {0x18, 0x19, 0x1A, 0x1E, 0x1D, 0x1C, 0x36, 0x37, 0x38, 0x3C, 0x3B, 0x3A};

    // FX SELECT clicks into the 6 positions of NEUNEUNEUNEU's effect select
    // (knob travel cut into 6 equal parts): the middle of each part, the ends for OFF / ALL
    public static final int[] FX_SELECT_STEPS = {0, 32, 53, 74, 95, 127};
    public static final String[] FX_SELECT_NAMES = {"OFF", "FX 1", "FX 2", "FX 3", "FX 4", "ALL"};

    static final int KNOB_DRAG = 200;     // finger travel for the whole knob range
    static final long DOUBLE_TAP_MS = 350;
    static final long LOAD_MATCH_MS = 4000;   // a track change this soon after LOAD came from the phone

    public static final int NOTE_BANK_LEFT = 0x19;
    public static final int NOTE_BANK_RIGHT = 0x1A;
    public static final int NOTE_SOLO = 0x1B;
    public static final int CC_MASTER = 0x3E;
    // MIDImix notes used by the pages
    static final int NOTE_UP = 0x13, NOTE_DOWN = 0x16, NOTE_LOAD1 = 0x15, NOTE_LOAD2 = 0x18;
    static final int NOTE_PLAY1 = 0x03, NOTE_PLAY2 = 0x12, NOTE_LOOP1 = 0x01, NOTE_LOOP2 = 0x10;
    // MIX: the deck buttons, 4 per row, deck 1 then deck 2 (negative = beat size button of the app)
    static final int BEAT_UP1 = -1, BEAT_DOWN1 = -2, BEAT_UP2 = -3, BEAT_DOWN2 = -4;
    static final int[][] MIX_BUTTONS = {
        {0x01, 0x04, 0x07, BEAT_UP1}, {0x03, 0x06, 0x09, BEAT_DOWN1},
        {BEAT_UP2, 0x0A, 0x0D, 0x10}, {BEAT_DOWN2, 0x0C, 0x0F, 0x12},
    };
    // channel 2 (app only): out = to Mixxx, in = from Mixxx
    static final int CH2_NOTE = 0x91, CH2_CC = 0xB1;
    static final int CC_MOVE = 0x01;          // + 0x21: move the library selection (14 bit, 8192 = 0)
    static final int CC_SORT_COLUMN = 0x02;   // then 0x03 = order: sort Mixxx's track list
    static final int NOTE_SYNC = 0x0B;        // channel 2 note: selection to the first row
    static final int CC_IN_TOP = 0x11;        // from Mixxx: 1 = selection on the first row
    static final int CC_IN_NOW = 0x12;        // deck 1, deck 2 = 0x13: BPM now x 10 (14 bit)
    static final int CC_IN_PHASE = 0x14;      // deck 1, deck 2 = 0x15: place in a bar of 4 beats (14 bit)
    static final int CC_IN_LOOP = 0x16;       // deck 1, deck 2 = 0x17: loop on / off
    static final int CC_IN_PLAY = 0x18;       // deck 1, deck 2 = 0x19: playing / stopped
    static final int CC_IN_SEL_LEN = 0x1A;    // 0x1A..0x1C: length of the selected track (21 bit, 1/100 s)
    static final int CC_IN_SEL_BPM = 0x1D;    // + 0x3D: BPM x 10 of the selected track (sent first)
    static final int CC_IN_POS = 0x02;        // deck 1, deck 2 = 0x03   (14 bit)
    static final int CC_IN_LEN = 0x04;        // deck 1 0x04..0x06, deck 2 0x07..0x09 (21 bit, 1/100 s)
    static final int CC_IN_BPM = 0x0A;        // deck 1, deck 2 = 0x0B   (14 bit, x 10)
    static final int CC_IN_SIZE = 0x0C;       // deck 1, deck 2 = 0x0D   (14 bit, beats x 32)
    static final int CC_IN_MOVED = 0x0E;      // library moved (14 bit, 8192 = 0)
    static final int CC_IN_LOADS = 0x0F;      // deck 1, deck 2 = 0x10   load counter
    static final int CC_IN_POS_MS = 0x40;     // deck 1 0x40..0x42, deck 2 0x43..0x45: play position in ms (21 bit)
    static final int CC_IN_PONG = 0x46;       // answer to a ping: its number
    static final int NOTE_PING = 0x0C;        // channel 2 note, velocity = ping number
    static final int NOTE_LOAD_NEXT1 = 0x0D, NOTE_LOAD_NEXT2 = 0x0E;   // channel 2: next track of the list into deck 1 / 2
    static final int NOTE_PLAY_NEXT1 = 0x0F, NOTE_PLAY_NEXT2 = 0x10;   // channel 2: the same, then play it
    static final int NOTE_SWITCH1 = 0x11, NOTE_SWITCH2 = 0x12;         // channel 2: left side deck 1 <-> 3, right 2 <-> 4
    static final int CC_IN_DECK_NO = 0x47;    // left side, right = 0x48: the deck the side plays (1..4)
    static final int CC_IN_LOOP_MS = 0x49;    // left 0x49..0x4E, right 0x50..0x55: loop start, end in ms (21 bit each)
    /** Knobs and faders of each side (they are kept per deck: deck 3 has its own values). */
    static final int[][] SIDE_CCS = {
        {0x10, 0x11, 0x12, 0x14, 0x15, 0x16, 0x13, 0x17, 0x1B},
        {0x32, 0x33, 0x34, 0x2E, 0x2F, 0x30, 0x35, 0x31, 0x1F},
    };
    /** EQ knobs per side: low, mid, high. */
    static final int[][] EQ_CCS = {{0x16, 0x15, 0x14}, {0x30, 0x2F, 0x2E}};

    // channel 2 notes to Mixxx: 1..4 beat size x2 / /2 (deck 1, deck 2),
    // 5..8 nudge back / forward (deck 1, deck 2), held = pitch bend,
    // 9 library Tab, 10 library open / close folder

    public static final class Control {
        public final Kind kind;
        public int x, y, w, h;          // touch and drawing area
        public final int num;           // CC (knob, fader) or note (button)
        public final int channel;       // 0 = MIDI channel 1 (MIDImix), 1 = channel 2 (app only)
        public final String label;
        public final String labelShift; // label while shift is on, null = same
        public int color;
        public boolean tinted;          // knobs: the knob itself is coloured too
        public final int home;          // knob / fader home value
        public int value;               // CC value 0..127
        public boolean pressed;         // button held
        public int finger = -1;         // pointer id holding it
        public boolean visible = true;  // shown on the current page
        public boolean big;             // drawn with big letters
        public int r, cy;               // knobs: radius and centre y
        public int[] steps;             // knobs that click into positions: their values, else null
        public String[] stepNames;
        int startY;
        int startValue;
        boolean holdHome;
        long lastTap;

        Control(Kind kind, int num, String label, String labelShift, int color, int home) {
            this(kind, 0, num, label, labelShift, color, home);
        }

        Control(Kind kind, int channel, int num, String label, String labelShift, int color, int home) {
            this.kind = kind;
            this.channel = channel;
            this.num = num;
            this.label = label;
            this.labelShift = labelShift;
            this.color = color;
            this.home = home;
            this.value = home;
        }
    }

    public static final class Strip {
        public final String header;
        public final int headerColor;
        public final int deckColor;     // colour of its fader panel (MIX / FX / LIB)
        public int x, w;
        Strip(String header, int headerColor, int deckColor) {
            this.header = header;
            this.headerColor = headerColor;
            this.deckColor = deckColor;
        }
    }

    /** What Mixxx tells about a deck (channel 2), and the waveform the phone has for it. */
    public static final class Deck {
        public boolean heard;           // anything came from Mixxx for this deck
        public int pos;                 // play position 0..16383
        public int lengthCs;            // track length in 1/100 s, 0 = no track
        public int bpm10;               // BPM x 10 of the track
        public int sizeX32;             // beat size x 32, 0 = unknown
        public int loads = -1;          // load counter of the mapping
        public int trackId = -1;        // the loaded track in the library list, -1 = not known
        public byte[] wave;             // mixxxo-library waveform (4 bytes per point), null = none
        public int waveId = -1;         // track the wave is for (or is being fetched for)
        public boolean waveMissing;     // the PC has no waveform for it (not analysed yet)
        public long waveRetryAt;        // when to ask again for a missing waveform
        public int bpmNow10;            // BPM now (speed faders included) x 10, 0 = unknown
        public int phase;               // place in a bar of 4 beats, 0..16383
        public boolean loopOn, playing;
        long posAt, phaseAt;            // when pos / phase came (ms), to move them on between updates
        // smoothed play clock: the position in ms at estAt (phone clock), moved on with the speed
        public boolean estValid;
        public double estMs;
        long estAt;
        boolean hasMs;                  // the mapping sends the position in ms (else from the 14 bit position)
        long msAt;
        int rawMs;                      // last position in ms from Mixxx
        int ms2, ms1;
        // beat grid: a beat at track time anchorMs, its place in the bar anchorIdx (0..3)
        public boolean anchorValid;
        public double anchorMs;
        public int anchorIdx;
        /** Detailed waveform for the moving view: 4 bytes per point, waveFullRate points per second. */
        public byte[] waveFull;
        public double waveFullRate;
        public int waveFullId = -1;
        public boolean waveFullMissing;
        public long waveFullRetryAt;
        /** Loop of the deck in ms of the track (end <= start: none), from Mixxx. */
        public int loopStartMs, loopEndMs;
        int ls2, ls1, ls0, le2, le1;
        long loadPressedAt;
        int msbPos, msbBpm, msbSize, msbNow, msbPhase, len2, len1, loadsIn = -1;
    }

    public final Control[] controls;
    public final Strip[] strips = new Strip[8];
    public final Deck[] decks = {new Deck(), new Deck()};
    public final Library library = new Library();
    public int masterX;
    public int designW = MIN_DESIGN_W;
    public int designH = DESIGN_H;
    public boolean portrait;
    public int layer = LAYER_MIX;
    public final int[] led = new int[128];

    /** A background panel (or a thin divider line) of the current page, for drawing. */
    public static final class Panel {
        public final int x, y, w, h;
        public final boolean line;
        public final int bar;           // colour of the bar on top, 0 = none
        public final String title;      // null = none
        public final boolean titleLeft;
        public final int number;        // strip number shown left of the title, 0 = none
        Panel(int x, int y, int w, int h, boolean line, int bar, String title, boolean titleLeft, int number) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.line = line;
            this.bar = bar;
            this.title = title;
            this.titleLeft = titleLeft;
            this.number = number;
        }
    }

    public final java.util.List<Panel> panels = new java.util.ArrayList<>();
    // master parts: x, y, w, h
    public final int[] logo = new int[4], usb = new int[4], shiftInd = new int[4], layerBox = new int[4];
    public int[] layerW = LAYER_W;
    public int nudgeLabelX = -1, nudgeLabelY, beatLabelX = -1, beatLabelY;
    // MIX: per deck the track line (x, y, w) and the waveform (x, y, w, h); showWaves = MIX page
    public final int[][] info = new int[2][4];
    public final int[][] wave = new int[2][4];
    /** MIX: the beat size display of each deck (x, y, w, h), w = 0: not shown. */
    public final int[][] beatDisplay = new int[2][4];
    /** All tracks of the library (to name and find the loaded tracks, also while a playlist is shown). */
    public final Library all = new Library();
    public boolean showWaves;
    // FX+LIB: the library panel, its info line, list rows and SYNC button; libW = 0: not shown
    public int libX, libY, libW, libH, libInfoY, libRowY, libRows = LIB_ROWS;
    /** The two beat phase LED bars (x, y, w, h), deck 1 and deck 2. */
    public final int[][] phaseBars = new int[2][4];
    /** FX / LIB: where the BPM of each deck goes (right edge x, top y), x = 0: not shown. */
    public final int[][] bpmLabel = new int[2][2];
    private final MidiOut out;
    /**
     * Library commands (moves, UP / DOWN, TAB, FOLDER, SYNC) go out through this:
     * the app first has the PC give Mixxx's window the focus (Mixxx ignores
     * library moves while another window is active). Default: straight out.
     */
    public MidiOut libOut;
    private final Control bankLeft, bankRight, solo, masterFader;
    private final Control[] beatButtons = new Control[4];
    private final Control[] nudgeButtons = new Control[4];
    /** Per deck: speed +1.0 %, +0.1 %, the display (tap = back to 0), -0.1 %, -1.0 %. */
    private final Control[][] speedBtn = new Control[2][5];
    private final Control tabButton, folderButton, syncButton, searchButton, backButton, autoButton, mainButton;
    private final Control[] loadNext = new Control[2], playNext = new Control[2], switchButtons = new Control[2];
    /** The deck each side plays: left 1 or 3, right 2 or 4 (Mixxx says). */
    public final int[] sideDeck = {1, 2};
    /** Knob / fader values per deck (1..4) of the side controls, for switching decks. */
    private final int[][] bank = new int[5][];
    private final Control[] ccControl = new Control[128];
    /** MIX big faders (landscape): per deck the header with cover, BPM and track (x, y, w, h), w = 0: not shown. */
    public final int[][] deckHead = new int[2][4];
    /** Runs when SEARCH is pressed (the app opens its search box). */
    public Runnable searchAction;
    /** Controls with this channel only act on the phone, they send no MIDI. */
    public static final int LOCAL = 9;
    private final Control[] stripFaders = new Control[8];
    private final Control[][] stripKnobs = new Control[8][3];
    private final Control[] stripMute = new Control[8], stripRec = new Control[8];
    private final Control[] knobByCc = new Control[128];
    private final Control[] buttonByNote = new Control[128];
    private int msbMoved;
    private int step = 1;

    public MixerModel(MidiOut out) {
        this.libOut = out;
        this.out = out;
        java.util.List<Control> c = new java.util.ArrayList<>();
        // header, header colour, knob CCs, knob labels, knob shift labels, knob homes, knob colour,
        // mute note, rec note, mute label, mute shift label, rec label, mute colour, rec colour,
        // fader CC, fader label, fader home, fader colour  -  the NEUNEUNEUNEU layout
        Object[][] defs = {
            {"DECK 1", DECK1, new int[]{0x10, 0x11, 0x12}, new String[]{"GAIN", "FILTER HM", "FILTER LO"}, new String[3], new int[]{64, 127, 127}, DECK1,
                0x01, 0x03, "LOOP", null, "PLAY", DECK1, DECK1, 0x13, "VOLUME", 0, DECK1},
            {"DECK 1", DECK1, new int[]{0x14, 0x15, 0x16}, new String[]{"EQ HIGH", "EQ MID", "EQ LOW"}, new String[3], new int[]{64, 64, 64}, DECK1,
                0x04, 0x06, "LOOP IN", null, "JUMP -", DECK1, DECK1, 0x17, "SPEED HARD", 64, DECK1},
            {"D1 CLAUDINHO", MAGIC, new int[]{0x18, 0x19, 0x1A}, new String[]{"REWIND", "SPIRAL", "VOX"}, new String[]{"CHAOS", null, null}, new int[]{0, 0, 0}, MAGIC,
                0x07, 0x09, "LOOP OUT", null, "JUMP +", DECK1, DECK1, 0x1B, "SPEED SOFT", 64, DECK1},
            {"D2 CLAUDINHO", MAGIC, new int[]{0x1C, 0x1D, 0x1E}, new String[]{"REWIND", "SPIRAL", "VOX"}, new String[]{"CHAOS", null, null}, new int[]{0, 0, 0}, MAGIC,
                0x0A, 0x0C, "LOOP IN", null, "JUMP -", DECK2, DECK2, 0x1F, "SPEED SOFT", 64, DECK2},
            {"DECK 2", DECK2, new int[]{0x2E, 0x2F, 0x30}, new String[]{"EQ HIGH", "EQ MID", "EQ LOW"}, new String[3], new int[]{64, 64, 64}, DECK2,
                0x0D, 0x0F, "LOOP OUT", null, "JUMP +", DECK2, DECK2, 0x31, "SPEED HARD", 64, DECK2},
            {"DECK 2", DECK2, new int[]{0x32, 0x33, 0x34}, new String[]{"GAIN", "FILTER HM", "FILTER LO"}, new String[3], new int[]{64, 127, 127}, DECK2,
                0x10, 0x12, "LOOP", null, "PLAY", DECK2, DECK2, 0x35, "VOLUME", 0, DECK2},
            {"D1 FX", FX, new int[]{0x36, 0x37, 0x38}, new String[]{"FX WET", "FX AMOUNT", "FX SELECT"}, new String[3], new int[]{0, 0, 0}, FX,
                0x13, 0x15, "UP", "TAB", "LOAD 1", LIB, DECK1, 0x39, "PHONES", 0, MIX},
            {"D2 FX", FX, new int[]{0x3A, 0x3B, 0x3C}, new String[]{"FX WET", "FX AMOUNT", "FX SELECT"}, new String[3], new int[]{0, 0, 0}, FX,
                0x16, 0x18, "DOWN", "FOLDER", "LOAD 2", LIB, DECK2, 0x3D, "CUE MIX", 64, MIX},
        };
        for (int i = 0; i < 8; i++) {
            Object[] d = defs[i];
            strips[i] = new Strip((String) d[0], (Integer) d[1], (Integer) d[17]);
            int[] cc = (int[]) d[2];
            String[] lab = (String[]) d[3];
            String[] labS = (String[]) d[4];
            int[] home = (int[]) d[5];
            for (int k = 0; k < 3; k++) {
                Control knob = new Control(Kind.KNOB, cc[k], lab[k], labS[k], (Integer) d[6], home[k]);
                knobByCc[cc[k]] = knob;
                stripKnobs[i][k] = knob;
                c.add(knob);
            }
            Control mute = new Control(Kind.BUTTON, (Integer) d[7], (String) d[9], (String) d[10], (Integer) d[12], 0);
            Control rec = new Control(Kind.BUTTON, (Integer) d[8], (String) d[11], null, (Integer) d[13], 0);
            buttonByNote[mute.num] = mute;
            buttonByNote[rec.num] = rec;
            stripMute[i] = mute;
            stripRec[i] = rec;
            c.add(mute);
            c.add(rec);
            stripFaders[i] = new Control(Kind.FADER, (Integer) d[14], (String) d[15], null, (Integer) d[17], (Integer) d[16]);
            c.add(stripFaders[i]);
        }
        bankLeft = new Control(Kind.BUTTON, NOTE_BANK_LEFT, "x2", "D2 x2", SHIFT, 0);
        bankRight = new Control(Kind.BUTTON, NOTE_BANK_RIGHT, "/2", "D2 /2", SHIFT, 0);
        solo = new Control(Kind.BUTTON, NOTE_SOLO, "SHIFT", null, SHIFT, 0);
        c.add(bankLeft);
        c.add(bankRight);
        c.add(solo);
        masterFader = new Control(Kind.FADER, CC_MASTER, "FX MIX", null, MIX, 127);
        c.add(masterFader);
        // beat size per deck without shift (app only, channel 2 notes 1..4)
        for (int i = 0; i < 4; i++) {
            beatButtons[i] = new Control(Kind.BUTTON, 1, i + 1, i % 2 == 0 ? "BEAT x2" : "BEAT /2", null,
                    i < 2 ? DECK1 : DECK2, 0);
            c.add(beatButtons[i]);
        }
        // nudge per deck (app only, channel 2 notes 5..8): back = slower, forward = faster while held
        // with shift on (in the mapping) they jump back / forward by the beat size
        String[] nudge = {"<<", ">>", "<<", ">>"}, jump = {"JUMP <", "JUMP >", "JUMP <", "JUMP >"};
        for (int i = 0; i < 4; i++) {
            nudgeButtons[i] = new Control(Kind.BUTTON, 1, i + 5, nudge[i], jump[i], i < 2 ? DECK1 : DECK2, 0);
            c.add(nudgeButtons[i]);
        }
        // library Tab / open-close folder without shift (app only, channel 2 notes 9, 10)
        tabButton = new Control(Kind.BUTTON, 1, 0x09, "TAB", null, LIB, 0);
        folderButton = new Control(Kind.BUTTON, 1, 0x0A, "FOLDER", null, LIB, 0);
        c.add(tabButton);
        c.add(folderButton);
        // SYNC (channel 2 note 11): Mixxx's track list selection to the first row
        syncButton = new Control(Kind.BUTTON, 1, NOTE_SYNC, "SYNC", null, LIB, 0);
        c.add(syncButton);
        searchButton = new Control(Kind.BUTTON, LOCAL, 0, "SEARCH", null, LIB, 0);
        c.add(searchButton);
        backButton = new Control(Kind.BUTTON, LOCAL, 1, "< PLAYLISTS", null, LIB, 0);
        c.add(backButton);
        String[] speedLabel = {"+1.0", "+0.1", "0.0%", "-0.1", "-1.0"};
        for (int d = 0; d < 2; d++) {
            for (int k = 0; k < 5; k++) {
                speedBtn[d][k] = new Control(Kind.BUTTON, LOCAL, 10 + d * 5 + k, speedLabel[k], null, deckColor(d), 0);
                c.add(speedBtn[d][k]);
            }
        }
        autoButton = new Control(Kind.BUTTON, LOCAL, 2, "AUTO DELAY", null, SHIFT, 0);
        c.add(autoButton);
        // SYNC TO MAIN: every knob and fader of the phone sent to Mixxx again, so Mixxx matches the phone
        mainButton = new Control(Kind.BUTTON, LOCAL, 3, "SYNC TO MAIN", null, MIX, 0);
        c.add(mainButton);
        // LOAD NEXT (channel 2 notes 0x0D / 0x0E): next row of Mixxx's track list into the deck
        // NEXT / PLAY NEXT (shift: PREV / PLAY PREV), deck switch per side
        for (int d = 0; d < 2; d++) {
            int col = d == 0 ? DECK1 : DECK2;
            loadNext[d] = new Control(Kind.BUTTON, 1, d == 0 ? NOTE_LOAD_NEXT1 : NOTE_LOAD_NEXT2, "NEXT", "PREV", col, 0);
            playNext[d] = new Control(Kind.BUTTON, 1, d == 0 ? NOTE_PLAY_NEXT1 : NOTE_PLAY_NEXT2, "PLAY NEXT", "PLAY PREV", col, 0);
            switchButtons[d] = new Control(Kind.BUTTON, 1, d == 0 ? NOTE_SWITCH1 : NOTE_SWITCH2,
                    d == 0 ? "DECK 1 | 3" : "DECK 2 | 4", null, col, 0);
            c.add(loadNext[d]);
            c.add(playNext[d]);
            c.add(switchButtons[d]);
        }
        controls = c.toArray(new Control[0]);
        for (Control k : controls) {
            if (k.kind != Kind.BUTTON && k.channel == 0) {
                ccControl[k.num] = k;
            }
        }
        for (int cc : new int[]{0x10, 0x32}) {
            knobByCc[cc].color = GAIN;
            knobByCc[cc].tinted = true;
        }
        for (int cc : new int[]{0x11, 0x12, 0x33, 0x34}) {
            knobByCc[cc].color = FILTER;
            knobByCc[cc].tinted = true;
        }
        for (int cc : new int[]{0x16, 0x30}) {
            knobByCc[cc].color = BASS;
            knobByCc[cc].tinted = true;
        }
        for (int cc : new int[]{0x38, 0x3C}) {
            knobByCc[cc].steps = FX_SELECT_STEPS;
            knobByCc[cc].stepNames = FX_SELECT_NAMES;
        }
        layout(MIN_DESIGN_W);
    }

    // portrait: 720 wide, 1280 high
    public static final int PORTRAIT_W = 720;
    public static final int PORTRAIT_H = 1280;
    static final int[] PORTRAIT_LAYER_W = {70, 70, 70};
    /** MIX / FX / LIB: the faders from left to right (strip numbers): deck 1, headphones, deck 2 mirrored. */
    static final int[] FADER_ORDER = {0, 6, 7, 5};
    /** Portrait: the same with FX MIX (-1) in the middle. */
    static final int[] PORTRAIT_FADER_ORDER = {0, 6, -1, 7, 5};

    /** Landscape: spreads everything over the given width (design units, 720 high). */
    public void layout(int width) {
        portrait = false;
        designW = Math.max(MIN_DESIGN_W, width);
        designH = DESIGN_H;
        relayout();
    }

    /** Portrait: 720 wide, 1280 high, the master section as a band on top. */
    public void layoutPortrait() {
        portrait = true;
        designW = PORTRAIT_W;
        designH = PORTRAIT_H;
        relayout();
    }

    private void relayout() {
        panels.clear();
        for (Control c : controls) {
            c.visible = false;
            c.big = false;
        }
        showWaves = false;
        libW = 0;
        beatDisplay[0][2] = beatDisplay[1][2] = 0;
        bpmLabel[0][0] = bpmLabel[1][0] = 0;
        deckHead[0][2] = deckHead[1][2] = 0;
        info[0][2] = info[1][2] = 0;
        nudgeLabelX = -1;
        beatLabelX = -1;
        if (portrait) {
            layoutPortraitPage();
        } else {
            layoutLandscapePage();
        }
    }

    // ---- building blocks ----

    private void panel(int x, int y, int w, int h, int bar, String title) {
        panels.add(new Panel(x, y, w, h, false, bar, title, false, 0));
    }

    private void line(int x, int y, int w) {
        panels.add(new Panel(x, y, w, 1, true, 0, null, false, 0));
    }

    private static void set(int[] r, int x, int y, int w, int h) {
        r[0] = x;
        r[1] = y;
        r[2] = w;
        r[3] = h;
    }

    private static void show(Control c, int x, int y, int w, int h) {
        c.visible = true;
        place(c, x, y, w, h);
    }

    private static void showKnob(Control c, int x, int y, int w, int h) {
        c.visible = true;
        placeKnob(c, x, y, w, h);
    }

    private static int deckColor(int d) {
        return d == 0 ? DECK1 : DECK2;
    }

    /** MIX / FX+LIB knobs: deck 1 in the panel at x0, deck 2 (mirrored grid) at x1, 3 per row. */
    private void gridKnobs(int[] grid, int x0, int x1, int dw, int rowY0, int rowH) {
        for (int g = 0; g < grid.length; g++) {
            int row = g / 6, col = g % 6, cell = col % 3;
            int px = col / 3 == 0 ? x0 : x1;
            int a = px + cell * dw / 3, b = px + (cell + 1) * dw / 3;
            showKnob(knobByCc[grid[g]], a, rowY0 + row * rowH, b - a, rowH);
        }
    }

    /** MIX: the 4 x 2 loop / transport / beat buttons of each deck, the beat size display next to BEAT. */
    private void mixButtons(int x0, int x1, int dw, int y0, int h, int gap, int dispW) {
        int bw = (dw - 16 - 40 - dispW) / 4;
        for (int r = 0; r < 4; r++) {
            int d = r / 2, hx = d == 0 ? x0 : x1, y = y0 + (r % 2) * (h + gap);
            int bx = hx + 8 + (d == 1 ? dispW + 10 : 0);
            for (int k = 0; k < 4; k++) {
                int n = MIX_BUTTONS[r][k];
                show(n < 0 ? beatButtons[-n - 1] : buttonByNote[n], bx + k * (bw + 10), y, bw, h);
            }
        }
        set(beatDisplay[0], x0 + 8 + 4 * (bw + 10), y0, dispW, 2 * h + gap);
        set(beatDisplay[1], x1 + 8, y0, dispW, 2 * h + gap);
    }

    /** MIX / FX / LIB: the faders in one row, deck 2 on the right (FADER_ORDER), each with its panel. */
    private void faderColumns(int[] order, int x0, int colStep, int colW, int y, int h, int faderInset) {
        for (int c = 0; c < order.length; c++) {
            int x = x0 + c * colStep, s = order[c];
            panel(x, y, colW, h, s < 0 ? MIX : strips[s].deckColor, null);
            show(s < 0 ? masterFader : stripFaders[s], x, y + faderInset, colW, h - faderInset - 4);
        }
    }

    /** The faders of `order` spread over `total` width from x0, with a gap of 4 between them. */
    private void faderRow(int[] order, int x0, int total, int y, int h, int faderInset) {
        int w = (total - 4 * (order.length - 1)) / order.length;
        faderColumns(order, x0, w + 4, w, y, h, faderInset);
    }

    /** Two big buttons per deck in a row (deck 2 mirrored): pairs[d] = {outer, inner} notes. */
    private void bigPairs(int[][] pairs, int x0, int x1, int dw, int y, int h) {
        int bw = (dw - 16 - 10) / 2;
        for (int d = 0; d < 2; d++) {
            for (int k = 0; k < 2; k++) {
                Control b = buttonByNote[pairs[d][k]];
                show(b, (d == 0 ? x0 : x1) + 8 + k * (bw + 10), y, bw, h);
                b.big = true;
            }
        }
    }

    /** LIB: library panel; the list fills it down to the buttons (UP, DOWN, TAB, FOLDER). */
    private void library(int x, int y, int w, int h, int btnY, int btnH, boolean oneRow) {
        panels.add(new Panel(x, y, w, h, false, LIB, plId < 0 ? "PLAYLISTS" : null, true, 0));
        libX = x;
        libY = y;
        libW = w;
        libH = h;
        libInfoY = y + 44;
        libRowY = y + 66;
        if (plId < 0) {
            // only the playlists: the list fills the whole panel
            libRows = (y + h - 8 - libRowY) / PL_ROW_H;
            plClamp();
            return;
        }
        libRows = (btnY - 12 - libRowY) / LIB_ROW_H;
        show(backButton, x + 8, y + 6, 130, 32);
        show(syncButton, x + w - 118, y + 6, 110, 32);
        show(searchButton, x + w - 236, y + 6, 110, 32);
        line(x + 12, btnY - 8, w - 24);
        Control[] lib = {buttonByNote[NOTE_UP], buttonByNote[NOTE_DOWN], tabButton, folderButton};
        int cols = oneRow ? 4 : 2;
        int bw = (w - 16 - 10 * (cols - 1)) / cols;
        int rowH = oneRow ? btnH : (btnH - 8) / 2;
        for (int k = 0; k < 4; k++) {
            show(lib[k], x + 8 + (k % cols) * (bw + 10), btnY + (k / cols) * (rowH + 8), bw, rowH);
        }
    }

    // ---- landscape ----

    private void layoutLandscapePage() {
        if (layer == LAYER_MIX) {
            layoutBigLandscape();
            return;
        }
        step = (designW - STRIP_X0 - MASTER_W - 12) / 8;
        int stripW = step - 4;
        masterX = STRIP_X0 + 8 * step;
        for (int s = 0; s < 8; s++) {
            strips[s].x = STRIP_X0 + s * step;
            strips[s].w = stripW;
        }
        // master column
        panel(masterX, PANEL_Y, MASTER_W, PANEL_H, 0, null);
        set(logo, masterX + 8, 8, MASTER_W - 16, 66);
        set(usb, masterX + 8, 84, MASTER_W - 16, 30);
        set(shiftInd, masterX + 8, 126, MASTER_W - 16, 40);
        set(layerBox, masterX + 8, LAYER_Y, MASTER_W - 16, LAYER_H);
        layerW = LAYER_W;
        set(phaseBars[0], masterX + 8, 222, MASTER_W - 16, 12);
        set(phaseBars[1], masterX + 8, 236, MASTER_W - 16, 12);
        for (int n = 0; n < 4; n++) {
            show(nudgeButtons[n], masterX + (n % 2 == 0 ? 8 : 86), NUDGE_Y + (n / 2) * NUDGE_ROW, 70, BTN_H);
        }
        show(solo, masterX + 8, REC_Y, MASTER_W - 16, BTN_H);
        show(autoButton, masterX + 8, MUTE_Y, 70, BTN_H);
        show(mainButton, masterX + 86, MUTE_Y, 70, BTN_H);
        show(masterFader, masterX, FADER_Y, MASTER_W, FADER_H);
        int half = 4 * step - 4, x1 = STRIP_X0 + 4 * step, end = PANEL_Y + PANEL_H;
        if (layer == LAYER_FX) {
            // per deck: Claudinho effects, FX unit, then every loop / jump / beat button
            for (int d = 0; d < 2; d++) {
                int x = d == 0 ? STRIP_X0 : x1;
                panel(x, PANEL_Y, half, TOP_BOTTOM - PANEL_Y, deckColor(d), "DECK " + (d + 1) + "  FX");
                line(x + 12, FX_PAGE_ROW_Y0 + FX_PAGE_ROW_H, half - 24);
                line(x + 12, FX_PAGE_ROW_Y0 + 2 * FX_PAGE_ROW_H + 4, half - 24);
            }
            gridKnobs(FX_GRID, STRIP_X0, x1, half, FX_PAGE_ROW_Y0, FX_PAGE_ROW_H);
            mixButtons(STRIP_X0, x1, half, FX_PAGE_ROW_Y0 + 2 * FX_PAGE_ROW_H + 12, 70, 6, 70);
            bpmLabels(STRIP_X0 + half - 10, x1 + half - 10, PANEL_Y + 8);
        } else {
            // LIB: deck 1 LOAD / PLAY left, the playlists in the middle, deck 2 right
            int span = 8 * step - 4, dw = 200, px1 = STRIP_X0 + span - dw;
            int[] load = {NOTE_LOAD1, NOTE_LOAD2}, play = {NOTE_PLAY1, NOTE_PLAY2};
            for (int d = 0; d < 2; d++) {
                int x = d == 0 ? STRIP_X0 : px1;
                panels.add(new Panel(x, PANEL_Y, dw, TOP_BOTTOM - PANEL_Y, false, deckColor(d), "DECK " + (d + 1),
                        true, 0));
                Control l = buttonByNote[load[d]], p = buttonByNote[play[d]];
                show(l, x + 8, 36, dw - 16, 230);
                show(p, x + 8, 276, dw - 16, TOP_BOTTOM - 8 - 276);
                l.big = p.big = true;
            }
            library(STRIP_X0 + dw + 4, PANEL_Y, span - 2 * dw - 8, TOP_BOTTOM - PANEL_Y, 404, 46, true);
            bpmLabels(STRIP_X0 + dw - 8, px1 + dw - 8, PANEL_Y + 8);
        }
        faderRow(FADER_ORDER, STRIP_X0, 8 * step - 4, FADER_PANEL_Y, end - FADER_PANEL_Y, FADER_Y - FADER_PANEL_Y);
    }

    /**
     * MIX big faders, landscape. Left to right: deck 1 (cover + BPM, nudge, loop and
     * its size, LOAD NEXT + PLAY at the bottom), speed faders, EQ, gain + filters,
     * VOLUME 1, FX MIX, VOLUME 2, then the same mirrored for deck 2. Over the middle
     * the beat LEDs and the master row (settings, USB, pages, BIG FADERS, AUTO DELAY,
     * SHIFT), under it the moving waveforms. Fills the whole screen.
     */
    /** The speed buttons of deck side d stacked in a column: +1.0, +0.1, display, -0.1, -1.0. */
    private void speedButtons(int d, int x, int y, int w, int h) {
        int gap = 6, bh = (h - 4 * gap) / 5;
        for (int k = 0; k < 5; k++) {
            show(speedBtn[d][k], x, y + k * (bh + gap), w, bh);
            speedBtn[d][k].big = true;
        }
    }

    /** The speed buttons of deck side d in one row: -1.0, -0.1, display, +0.1, +1.0. */
    private void speedRow(int d, int x, int y, int w, int h) {
        int gap = 6, dispW = w * 24 / 100, bw = (w - dispW - 4 * gap) / 4;
        int[] order = {4, 3, 2, 1, 0};
        int bx = x;
        for (int k : order) {
            int cw = k == 2 ? dispW : bw;
            show(speedBtn[d][k], bx, y, cw, h);
            speedBtn[d][k].big = k == 2;
            bx += cw + gap;
        }
    }

    private void layoutBigLandscape() {
        final int W = designW, top = PANEL_Y, end = PANEL_Y + PANEL_H, gap = 4;
        int dw = Math.max(170, Math.min(230, W * 12 / 100));
        int[] dx = {4, W - 4 - dw};
        int cx0 = 4 + dw + 6, cw = W - 2 * (4 + dw + 6);
        masterX = cx0;
        step = cw / 8;
        for (int s = 0; s < 8; s++) {
            strips[s].x = cx0 + s * step;
            strips[s].w = step - 4;
        }
        // beat LEDs on top, deck 1 above deck 2
        set(phaseBars[0], cx0, 6, cw, 16);
        set(phaseBars[1], cx0, 25, cw, 16);
        // master row
        int rowY = 46, rowH = 38;
        int[] weight = {13, 12, 19, 12, 15, 15, 12};
        int unit = (cw - 6 * 8) / 98, rest = cw - 6 * 8 - 98 * unit;
        int[] w = new int[7];
        for (int i = 0; i < 7; i++) {
            w[i] = weight[i] * unit + (i == 2 ? rest : 0);
        }
        int x = cx0;
        set(logo, x, rowY, w[0], rowH);
        x += w[0] + 8;
        set(usb, x, rowY, w[1], rowH);
        x += w[1] + 8;
        int lbw = w[2] + 8 + w[3];
        set(layerBox, x, rowY, lbw, rowH);
        int lw = lbw / 3;
        layerW = new int[]{lw, lw, lbw - 2 * lw};
        x += lbw + 8;
        show(autoButton, x, rowY, w[4], rowH);
        x += w[4] + 8;
        show(mainButton, x, rowY, w[5], rowH);
        x += w[5] + 8;
        show(solo, x, rowY, w[6], rowH);
        set(shiftInd, 0, 0, 0, 0);   // SHIFT lights up instead
        // waveforms at the bottom, faders and knobs between
        int waveH = 92, waveY = end - 2 * waveH - gap;
        int py = rowY + rowH + 8, ph = waveY - gap - py;
        for (int d = 0; d < 2; d++) {
            int wy = waveY + d * (waveH + gap);
            panel(cx0, wy, cw, waveH, deckColor(d), null);
            set(wave[d], cx0 + 6, wy + 6, cw - 12, waveH - 10);
        }
        showWaves = true;
        // columns: SPEED 1, EQ, GAIN, VOLUME 1, FX MIX, VOLUME 2, GAIN, EQ, SPEED 2
        int sw = cw * 14 / 100, kw = cw * 11 / 100, fw = (cw - 2 * sw - 4 * kw - 8 * gap) / 3;
        int[][] eq = {{0x14, 0x15, 0x16}, {0x2E, 0x2F, 0x30}}, gain = {{0x10, 0x11, 0x12}, {0x32, 0x33, 0x34}};
        int[] cols = {-30, -10, -20, 0, -1, 5, -21, -11, -31};   // strip faders, -1 FX MIX, -1d knobs, -3d speed
        x = cx0;
        int knobY = py + 28, rowKnob = (ph - 30) / 3;
        for (int col : cols) {
            if (col <= -30) {
                int d = (-col) % 10;
                panel(x, py, sw, ph, deckColor(d), "D" + (d + 1) + " SPEED");
                speedButtons(d, x + 6, py + 30, sw - 12, ph - 36);
                x += sw + gap;
            } else if (col <= -10) {
                int d = (-col) % 10;
                boolean isEq = -col < 20;
                panel(x, py, kw, ph, deckColor(d), "D" + (d + 1) + (isEq ? " EQ" : " GAIN"));
                for (int k = 0; k < 3; k++) {
                    showKnob(knobByCc[(isEq ? eq : gain)[d][k]], x, knobY + k * rowKnob, kw, rowKnob);
                }
                x += kw + gap;
            } else {
                panel(x, py, fw, ph, col < 0 ? MIX : strips[col].deckColor, null);
                show(col < 0 ? masterFader : stripFaders[col], x, py + 4, fw, ph - 8);
                x += fw + gap;
            }
        }
        // deck columns
        for (int d = 0; d < 2; d++) {
            int xd = dx[d], col = deckColor(d), in = xd + 8, iw = dw - 16, half = (iw - 8) / 2;
            panel(xd, top, dw, PANEL_H, col, null);
            set(deckHead[d], in, top + 10, iw, 128);
            int y = top + 144;
            show(switchButtons[d], in, y, iw, 40);
            y += 40 + 8;
            show(nudgeButtons[2 * d], in, y, half, 104);
            show(nudgeButtons[2 * d + 1], in + half + 8, y, iw - half - 8, 104);
            nudgeButtons[2 * d].big = nudgeButtons[2 * d + 1].big = true;
            y += 104 + 10;
            Control loop = buttonByNote[d == 0 ? NOTE_LOOP1 : NOTE_LOOP2];
            show(loop, in, y, iw, 86);
            loop.big = true;
            y += 86 + 8;
            show(beatButtons[2 * d], in, y, half, 66);
            show(beatButtons[2 * d + 1], in + half + 8, y, iw - half - 8, 66);
            y += 66 + 10;
            line(in, y - 5, iw);
            Control play = buttonByNote[d == 0 ? NOTE_PLAY1 : NOTE_PLAY2];
            int bh = end - 8 - y, nh = (bh - 8) / 2;
            // deck 1: PLAY NEXT over NEXT, PLAY beside them (towards the middle); deck 2 mirrored
            int nx = d == 0 ? in : in + half + 8, nw = d == 0 ? half : iw - half - 8;
            show(playNext[d], nx, y, nw, nh);
            show(loadNext[d], nx, y + nh + 8, nw, bh - nh - 8);
            show(play, d == 0 ? in + half + 8 : in, y, d == 0 ? iw - half - 8 : half, bh);
            play.big = true;
        }
    }

    // ---- portrait ----

    private void layoutPortraitPage() {
        final int x0 = 8, dw = 350, x1 = 362, colStep = 78, colW = 74, end = PORTRAIT_H - 4;
        step = colStep;
        for (int s = 0; s < 8; s++) {
            strips[s].x = x0 + s * colStep;
            strips[s].w = colW;
        }
        masterX = x0 + 8 * colStep;
        // master band on top
        panel(4, 4, PORTRAIT_W - 8, 112, 0, null);
        set(logo, 8, 8, 170, 52);
        set(usb, 186, 18, 150, 30);
        set(shiftInd, 0, 0, 0, 0);   // the SHIFT button lights up instead
        set(phaseBars[0], 344, 12, 150, 18);
        set(phaseBars[1], 344, 34, 150, 18);
        set(layerBox, 502, 12, 210, 40);
        layerW = PORTRAIT_LAYER_W;
        int[] nudgeX = {8, 88, 556, 636};
        for (int n = 0; n < 4 && layer != LAYER_MIX; n++) {
            show(nudgeButtons[n], nudgeX[n], 66, 76, BTN_H);
        }
        show(solo, 332, 66, 106, BTN_H);
        show(autoButton, 172, 66, 74, BTN_H);
        show(mainButton, 250, 66, 74, BTN_H);
        if (layer == LAYER_MIX) {
            layoutPortraitMix(x0, x1, dw, end);
            return;
        }
        if (layer == LAYER_FX) {
            for (int d = 0; d < 2; d++) {
                int x = d == 0 ? x0 : x1;
                panel(x, 120, dw, 420, deckColor(d), "DECK " + (d + 1) + "  FX");
                line(x + 12, 258, dw - 24);
                line(x + 12, 372, dw - 24);
            }
            gridKnobs(FX_GRID, x0, x1, dw, 148, 112);
            mixButtons(x0, x1, dw, 384, 72, 8, 56);
            bpmLabels(x0 + dw - 10, x1 + dw - 10, 128);
            portraitWaves(544, 230);
        } else {
            int[] load = {NOTE_LOAD1, NOTE_LOAD2}, play = {NOTE_PLAY1, NOTE_PLAY2};
            for (int d = 0; d < 2; d++) {
                int x = d == 0 ? x0 : x1;
                panels.add(new Panel(x, 120, dw, 160, false, deckColor(d), "DECK " + (d + 1), true, 0));
            }
            int[][] pairs = {{NOTE_PLAY1, NOTE_LOAD1}, {NOTE_LOAD2, NOTE_PLAY2}};
            bigPairs(pairs, x0, x1, dw, 148, 124);
            bpmLabels(x0 + dw - 10, x1 + dw - 10, 128);
            library(x0, 284, PORTRAIT_W - 16, 722, 960, 44, true);
        }
        faderRow(PORTRAIT_FADER_ORDER, x0, PORTRAIT_W - 16, 1010, end - 1010, 4);
    }

    /**
     * Portrait MIX, top to bottom: both waveforms, per deck the transport (LOOP, PLAY,
     * beat size, nudge, NEXT / PLAY NEXT, deck switch), EQ and GAIN knobs, the speed
     * buttons, and at the bottom the long faders (VOLUME 1, FX MIX, VOLUME 2).
     */
    private void layoutPortraitMix(int x0, int x1, int dw, int end) {
        portraitWaves(120, 92);
        int y = 316;
        for (int d = 0; d < 2; d++) {
            int x = d == 0 ? x0 : x1, col = deckColor(d), in = x + 8, iw = dw - 16, half = (iw - 8) / 2;
            panel(x, y, dw, 312, col, null);
            Control loop = buttonByNote[d == 0 ? NOTE_LOOP1 : NOTE_LOOP2], play = buttonByNote[d == 0 ? NOTE_PLAY1 : NOTE_PLAY2];
            int r = y + 8;
            show(loop, in, r, half, 70);
            show(play, in + half + 8, r, iw - half - 8, 70);
            loop.big = play.big = true;
            r += 70 + 8;
            int bw = (iw - 16 - 72) / 2;
            show(beatButtons[2 * d], in, r, bw, 54);
            show(beatButtons[2 * d + 1], in + bw + 8 + 72 + 8, r, bw, 54);
            set(beatDisplay[d], in + bw + 8, r, 72, 54);
            r += 54 + 8;
            show(nudgeButtons[2 * d], in, r, half, 54);
            show(nudgeButtons[2 * d + 1], in + half + 8, r, iw - half - 8, 54);
            nudgeButtons[2 * d].big = nudgeButtons[2 * d + 1].big = true;
            r += 54 + 8;
            show(playNext[d], in, r, half, 54);
            show(loadNext[d], in + half + 8, r, iw - half - 8, 54);
            r += 54 + 8;
            show(switchButtons[d], in, r, iw, 36);
        }
        int kw = (dw - 4) / 2;
        int[] eqX = {x0, x1 + dw - kw}, gainX = {x0 + kw + 4, x1};
        bigFaderKnobs(eqX, gainX, kw, 662, 88, 632, 296);
        for (int d = 0; d < 2; d++) {
            int x = d == 0 ? x0 : x1;
            panel(x, 932, dw, 82, deckColor(d), null);
            speedRow(d, x + 8, 942, dw - 16, 62);
        }
        faderRow(BIG_FADER_ORDER, x0, PORTRAIT_W - 16, 1018, end - 1018, 4);
    }

    private void bpmLabels(int right0, int right1, int y) {
        bpmLabel[0][0] = right0;
        bpmLabel[0][1] = y;
        bpmLabel[1][0] = right1;
        bpmLabel[1][1] = y;
    }

    /** Portrait: track line + waveform of both decks, full width, deck 2 below deck 1. */
    private void portraitWaves(int y, int h) {
        for (int d = 0; d < 2; d++) {
            int wy = y + d * (h + 4);
            panel(8, wy, PORTRAIT_W - 16, h, deckColor(d), null);
            set(info[d], 18, wy + 8, PORTRAIT_W - 36, 0);
            set(wave[d], 18, wy + 30, PORTRAIT_W - 36, h - 38);
        }
        showWaves = true;
    }

    private static void place(Control c, int x, int y, int w, int h) {
        c.x = x;
        c.y = y;
        c.w = w;
        c.h = h;
    }

    /** A knob fills its cell: label on top, the knob as big as the rest allows. */
    private static void placeKnob(Control c, int x, int y, int w, int h) {
        place(c, x, y, w, h);
        c.r = Math.min((h - 22) / 2 - 9, w / 2 - 12);
        c.cy = y + 22 + (h - 22) / 2;
    }

    private void letGoHidden() {
        for (Control c : controls) {
            if (!c.visible && c.finger >= 0) {
                c.finger = -1;
                if (c.kind == Kind.BUTTON) {
                    button(c, false);
                }
            }
        }
    }

    /**
     * MIX big faders: per deck a column of EQ knobs (HIGH / MID / LOW from top to
     * bottom) at the outside and a column GAIN / FILTER HM / FILTER LO, the faders
     * between the decks (deck 1, headphones, deck 2) as long as the space allows.
     * eqX / gainX: left edges of the two knob columns of each deck, kw their width.
     */
    private void bigFaderKnobs(int[] eqX, int[] gainX, int kw, int y0, int rowH, int panelY, int panelH) {
        int[][] eq = {{0x14, 0x15, 0x16}, {0x2E, 0x2F, 0x30}}, gain = {{0x10, 0x11, 0x12}, {0x32, 0x33, 0x34}};
        for (int d = 0; d < 2; d++) {
            int col = deckColor(d);
            panel(eqX[d], panelY, kw, panelH, col, "D" + (d + 1) + " EQ");
            panel(gainX[d], panelY, kw, panelH, col, "D" + (d + 1) + " GAIN");
            for (int k = 0; k < 3; k++) {
                showKnob(knobByCc[eq[d][k]], eqX[d], y0 + k * rowH, kw, rowH);
                showKnob(knobByCc[gain[d][k]], gainX[d], y0 + k * rowH, kw, rowH);
            }
        }
    }

    /** Switches the page. Controls that disappear are let go. */
    public void setLayer(int l) {
        if (l < LAYER_MIX || l > LAYER_LIB || l == layer) {
            return;
        }
        layer = l;
        if (l == LAYER_LIB && plRefreshAction != null) {
            plRefreshAction.run();   // the playlists may have changed in Mixxx
        }
        relayout();
        for (Control c : controls) {
            if (!c.visible && c.finger >= 0) {
                c.finger = -1;
                if (c.kind == Kind.BUTTON) {
                    button(c, false);
                }
            }
        }
    }

    /** The page button at (x, y), or -1. */
    public int layerAt(int x, int y) {
        if (y < layerBox[1] || y >= layerBox[1] + layerBox[3]) {
            return -1;
        }
        int bx = layerBox[0];
        for (int i = 0; i < layerW.length; i++) {
            if (x >= bx && x < bx + layerW[i]) {
                return i;
            }
            bx += layerW[i];
        }
        return -1;
    }

    public static boolean inside(int[] r, int x, int y) {
        return x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3];
    }

    /** Index of the position a clicking knob (steps != null) is in. */
    public static int stepIndex(Control c) {
        int best = 0;
        for (int i = 1; i < c.steps.length; i++) {
            if (Math.abs(c.steps[i] - c.value) < Math.abs(c.steps[best] - c.value)) {
                best = i;
            }
        }
        return best;
    }

    /** Name of the position a clicking knob is in ("FX 4"), null for normal knobs. */
    public static String stepName(Control c) {
        return c.steps == null ? null : c.stepNames[stepIndex(c)];
    }

    /** Shift is on while the mapping lights Bank Left. */
    public boolean shiftOn() {
        return led[NOTE_BANK_LEFT] > 0;
    }

    public String labelOf(Control c) {
        for (int d = 0; d < 2; d++) {
            if (c == speedBtn[d][2]) {
                return speedText(d);
            }
        }
        if (c == autoButton) {
            return autoDelay ? "DLY " + (-leadMs()) + "ms" : "AUTO DLY";
        }
        if (c == switchButtons[0] || c == switchButtons[1]) {
            int d = c == switchButtons[0] ? 0 : 1;
            return "DECK " + sideDeck[d] + "  >  " + (sideDeck[d] <= 2 ? sideDeck[d] + 2 : sideDeck[d] - 2);
        }
        if (c.channel == 0 && (c.num == NOTE_LOOP1 || c.num == NOTE_LOOP2) && c.kind == Kind.BUTTON) {
            Deck d = decks[c.num == NOTE_LOOP1 ? 0 : 1];
            if (d.sizeX32 > 0) {
                return "LOOP " + beatSizeText(d.sizeX32);
            }
        }
        return shiftOn() && c.labelShift != null ? c.labelShift : c.label;
    }

    /** Beat size (x 32) as text: "4", "1/2", "1.5". */
    public static String beatSizeText(int x32) {
        if (x32 % 32 == 0) {
            return String.valueOf(x32 / 32);
        }
        if (32 % x32 == 0) {
            return "1/" + (32 / x32);
        }
        return String.valueOf(Math.round(x32 / 3.2) / 10.0);
    }

    // ---- library (FX+LIB page) ----

    /** First list row shown: the selection stays in view, a little above the middle. */
    public int libraryFirstRow() {
        int n = library.viewCount();
        int row = library.cursor >= 0 ? library.viewRow(library.cursor) : -1;
        return Math.max(0, Math.min(Math.max(0, row) - (libRows - 1) / 2, n - libRows));
    }

    /**
     * A finger came down at (x, y): a tap on a list row moves Mixxx's selection
     * there. True if it was on the list.
     */
    public boolean libraryTap(int x, int y) {
        if (libW == 0) {
            return false;
        }
        if (plId < 0) {
            // playlist list: a tap opens it, dragging scrolls
            if (x < libX + 8 || x >= libX + libW - 8 || y < libRowY || y >= libRowY + libRows * PL_ROW_H) {
                return false;
            }
            plDownY = y;
            plDownFirst = plFirst;
            plDragged = false;
            return true;
        }
        if (!library.loaded) {
            return false;
        }
        if (x < libX + 8 || x >= libX + libW - 8 || y < libRowY || y >= libRowY + libRows * LIB_ROW_H) {
            return false;
        }
        int row = libraryFirstRow() + (y - libRowY) / LIB_ROW_H;
        if (row < library.viewCount()) {
            gotoTrack(library.viewTrack(row));
        }
        return true;
    }

    // ---- speed: + / - buttons instead of the hard and soft faders ----
    // The mapping adds a hard fader (+/- 8 %) and a soft fader (+/- 1.5 %); the buttons set both
    // faders so that their sum is the wanted speed, in steps of 0.1 %. 64 = 0, lower = faster.

    static final double SPEED_HARD = 8, SPEED_SOFT = 1.5;

    private static double faderUnit(int value) {
        return Math.min(1, (64 - value) / 63.0);
    }

    private Control speedFader(int d, boolean hard) {
        return stripFaders[d == 0 ? (hard ? 1 : 2) : (hard ? 4 : 3)];
    }

    /** The speed of deck side d (0 / 1) in percent, + = faster, from the two fader values. */
    public double speedPct(int d) {
        return faderUnit(speedFader(d, true).value) * SPEED_HARD + faderUnit(speedFader(d, false).value) * SPEED_SOFT;
    }

    public String speedText(int d) {
        double p = Math.round(speedPct(d) * 10) / 10.0;
        return (p > 0 ? "+" : "") + String.format(java.util.Locale.ROOT, "%.1f", p) + "%";
    }

    /** Sets the speed of side d to pct percent (rounded to 0.1, within +/- 9.5). */
    public void speedSet(int d, double pct) {
        pct = Math.max(-(SPEED_HARD + SPEED_SOFT), Math.min(SPEED_HARD + SPEED_SOFT, Math.round(pct * 10) / 10.0));
        int h = (int) Math.max(-63, Math.min(63, Math.round(pct / SPEED_HARD * 63)));
        double rest = pct - h * SPEED_HARD / 63;
        int f = (int) Math.max(-63, Math.min(63, Math.round(rest / SPEED_SOFT * 63)));
        setValue(speedFader(d, true), 64 - h);
        setValue(speedFader(d, false), 64 - f);
    }

    private void speedPress(int d, int k) {
        double[] step = {1.0, 0.1, 0, -0.1, -1.0};
        if (k == 2) {
            speedSet(d, 0);
        } else {
            speedSet(d, Math.round(speedPct(d) * 10) / 10.0 + step[k]);
        }
    }

    // ---- playlists (LIB page shows only these until one is opened) ----

    /** A playlist was opened (id) or left (-1): the app fetches the right list. */
    public interface PlaylistAction {
        void changed(int id, String name);
    }

    /** Playlists of Mixxx: {id, name, track count}; null = not here yet. */
    public String[][] playlists;
    public String plStatus = "LOADING PLAYLISTS ...";
    /** The playlist that is open, -1 = the list of playlists is shown. */
    public int plId = -1;
    public String plName = "";
    /** First playlist row shown (scrolled by dragging). */
    public int plFirst;
    public PlaylistAction plAction;
    /** Runs when the playlists should be fetched (page LIB shown, back to the list). */
    public Runnable plRefreshAction;
    private int plDownY = -1, plDownFirst;
    private boolean plDragged;

    /** The playlists arrived (lines "id TAB name TAB kind TAB count" of the PC), null = the PC did not answer. */
    public void setPlaylists(String[] lines) {
        if (lines == null) {
            if (playlists == null) {
                plStatus = "THE PC DOES NOT ANSWER";
            }
            return;
        }
        java.util.List<String[]> list = new java.util.ArrayList<>();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length >= 3 && f[2].equals("P")) {   // playlists only: no Auto DJ, no history sessions
                list.add(new String[]{f[0], f[1], f.length > 3 ? f[3] : ""});
            }
        }
        playlists = list.toArray(new String[0][]);
        plStatus = "NO PLAYLISTS IN MIXXX";
        plClamp();
    }

    private void plClamp() {
        int n = playlists == null ? 0 : playlists.length;
        plFirst = Math.max(0, Math.min(plFirst, n - libRows));
    }

    /** Finger moved while it is on the playlist list. */
    public void plDrag(int y) {
        if (plDownY < 0) {
            return;
        }
        if (Math.abs(y - plDownY) > 14) {
            plDragged = true;
        }
        if (plDragged) {
            plFirst = plDownFirst + (plDownY - y) / PL_ROW_H;
            plClamp();
        }
    }

    /** The touch was cancelled: no tap. */
    public void plCancel() {
        plDownY = -1;
    }

    /** Finger lifted: without dragging that was a tap on a playlist. */
    public void plUp(int y) {
        if (plDownY < 0) {
            return;
        }
        boolean tap = !plDragged;
        int downY = plDownY;
        plDownY = -1;
        if (tap && playlists != null) {
            int i = plFirst + (downY - libRowY) / PL_ROW_H;
            if (i >= 0 && i < playlists.length) {
                openPlaylist(playlists[i]);
            }
        }
    }

    private void openPlaylist(String[] p) {
        int id;
        try {
            id = Integer.parseInt(p[0].trim());
        } catch (NumberFormatException e) {
            return;
        }
        plId = id;
        plName = p[1];
        library.reset("LOADING " + p[1].toUpperCase(java.util.Locale.ROOT) + " ...");
        selState = SEL_UNKNOWN;
        selOtherId = -1;
        gotoTarget = -1;
        relayout();
        letGoHidden();
        if (plAction != null) {
            plAction.changed(id, p[1]);
        }
    }

    /** Back to the list of playlists. */
    public void closePlaylist() {
        if (plId < 0) {
            return;
        }
        plId = -1;
        plName = "";
        plFirst = 0;
        library.reset("");
        selState = SEL_UNKNOWN;
        selOtherId = -1;
        gotoTarget = -1;
        relayout();
        letGoHidden();
        if (plAction != null) {
            plAction.changed(-1, "");
        }
        if (plRefreshAction != null) {
            plRefreshAction.run();
        }
    }

    /** Mixxx's sort_column of the chosen sort (0 = leave Mixxx's own sort alone) and its order. */
    public int sortColumn;
    public boolean sortDesc;

    /** Tells Mixxx to sort its track list like the phone's list (nothing if sortColumn is 0). */
    public void sendSort() {
        if (sortColumn > 0) {
            out.send(CH2_CC, CC_SORT_COLUMN, sortColumn & 0x7F);
            out.send(CH2_CC, CC_SORT_COLUMN + 1, sortDesc ? 1 : 0);
        }
    }

    // ---- what Mixxx has selected (it tells after SYNC and after every move) ----

    public static final int SEL_UNKNOWN = 0, SEL_IN_LIST = 1, SEL_NOT_IN_LIST = 2, SEL_NONE = 3;
    /** What Mixxx's selection is, as far as the phone knows. */
    public int selState = SEL_UNKNOWN;
    /** The selected track when it is not in the list shown (from all tracks), -1 = unknown. */
    public int selOtherId = -1;
    /** A tapped / searched track Mixxx is being moved to (track index), -1 = none. */
    public int gotoTarget = -1;
    int gotoTries;
    static final int GOTO_TRIES = 4;
    int msbSel, selLen2, selLen1, selBpm10;

    /** Moves Mixxx's selection to a track of the list; checked and corrected when Mixxx says where it is. */
    public void gotoTrack(int index) {
        gotoTarget = index;
        gotoTries = 0;
        stepGoto();
    }

    private void stepGoto() {
        if (gotoTarget < 0 || library.cursor == gotoTarget) {
            gotoTarget = -1;
            return;
        }
        gotoTries++;
        libraryMove(library.cursor < 0 ? gotoTarget + 1 : gotoTarget - library.cursor);
    }

    /** Mixxx says which track is selected (length 1/100 s, BPM x 10; length 0 = nothing). */
    void selected(int lengthCs, int bpm10) {
        if (lengthCs == 0) {
            library.cursor = -1;
            selState = SEL_NONE;
            gotoTarget = -1;
            return;
        }
        int near = gotoTarget >= 0 ? gotoTarget : library.cursor;
        int idx = library.loaded ? library.find(lengthCs, bpm10, near) : -1;
        if (idx >= 0) {
            library.cursor = idx;
            selState = SEL_IN_LIST;
            selOtherId = -1;
        } else {
            selState = SEL_NOT_IN_LIST;
            int a = all.loaded ? all.find(lengthCs, bpm10, 0) : -1;
            selOtherId = a < 0 ? -1 : all.tracks[a].id;
            gotoTarget = -1;
            return;
        }
        if (gotoTarget >= 0) {
            if (library.cursor == gotoTarget || gotoTries >= GOTO_TRIES) {
                gotoTarget = -1;
            } else {
                stepGoto();
            }
        }
    }

    /** Asks Mixxx to move its library selection; the phone follows when Mixxx reports the move. */
    void libraryMove(int n) {
        int v = Math.max(0, Math.min(16383, n + 8192));
        libOut.send(CH2_CC, CC_MOVE, v >> 7);
        libOut.send(CH2_CC, CC_MOVE + 0x20, v & 0x7F);
    }

    /** A new track list (the one shown) arrived from the PC. */
    public void libraryUpdated(Library fresh) {
        library.update(fresh);
        for (Deck d : decks) {
            identify(d, false);
        }
    }

    /** All tracks of the library arrived (only fetched while a playlist is shown). */
    public void allUpdated(Library fresh) {
        all.update(fresh);
        for (Deck d : decks) {
            identify(d, false);
        }
    }

    /** A track by its id: from the list shown, else from all tracks. */
    public Library.Track trackById(int id) {
        Library.Track t = library.byId(id);
        return t != null ? t : all.byId(id);
    }

    /**
     * Finds the deck's track: in the list shown (after a LOAD from the phone the
     * list selection follows it), else among all tracks of the library.
     */
    private void identify(Deck d, boolean loadFromPhone) {
        if (d.lengthCs <= 0) {
            d.trackId = -1;
            return;
        }
        int idx = library.loaded ? library.find(d.lengthCs, d.bpm10, library.cursor) : -1;
        if (idx >= 0) {
            d.trackId = library.tracks[idx].id;
            if (loadFromPhone) {
                library.cursor = idx;   // Mixxx loaded its selected row: that is where the selection is
            }
            return;
        }
        int a = all.loaded ? all.find(d.lengthCs, d.bpm10, 0) : -1;
        d.trackId = a < 0 ? -1 : all.tracks[a].id;
    }

    // ---- what the screen shows between Mixxx's updates ----

    /** Milliseconds, for moving the play position / beat phase on between updates. */
    public static long clock() {
        return System.nanoTime() / 1000000L;
    }

    /** How far a playing deck's position / phase is moved on past the last update (ms). */
    static final long EXTRAPOLATE_MS = 120;
    /** A playing deck stops moving on when Mixxx has said nothing for this long. */
    static final long FREEZE_MS = 1000;

    /** Speed of a deck: BPM now / BPM of the track (1 = normal). */
    public double rate(int d) {
        Deck k = decks[d];
        return k.bpmNow10 > 0 && k.bpm10 > 0 ? k.bpmNow10 / (double) k.bpm10 : 1.0;
    }

    // ---- delay: the screen shows what you hear ----

    /** AUTO DELAY on: everything moving is shown as late as the PC's audio comes out. */
    public boolean autoDelay;
    /** Runs when AUTO DELAY was switched (the app remembers it). */
    public Runnable autoDelayAction;
    /** The PC's audio output delay in ms (mixxxo-library /latency), -1 = unknown. */
    public int audioLatencyMs = -1;
    /** Fine-tuning by ear (settings), ms: + = the screen earlier. */
    public int trimMs;
    /** Round trip phone -> Mixxx -> phone in ms (lower median of the last pings), -1 = not measured. */
    public int rttMs = -1;
    private final int[] rtts = new int[8];
    private int rttCount, pingSeq;
    private long pingAt;

    /** Sends a ping (channel 2 note 0x0C); Mixxx answers at once with CC 0x46 (call about once a second). */
    public void ping() {
        pingSeq = pingSeq % 127 + 1;
        pingAt = clock();
        out.send(CH2_NOTE, NOTE_PING, pingSeq);
    }

    private void pong(int seq) {
        if (seq != pingSeq || pingAt == 0) {
            return;
        }
        int rtt = (int) Math.min(2000, clock() - pingAt);
        pingAt = 0;
        rtts[rttCount++ % rtts.length] = rtt;
        int n = Math.min(rttCount, rtts.length);
        int[] sorted = java.util.Arrays.copyOf(rtts, n);
        java.util.Arrays.sort(sorted);
        rttMs = sorted[(n - 1) / 2];
    }

    /**
     * How far ahead of the last news from Mixxx the screen is (ms): the way here
     * (half the round trip and half a 20 ms report) minus the PC's audio delay,
     * plus the fine-tuning. Negative: the screen shows things later than Mixxx
     * plays them, as late as they come out of the speakers. 0 while AUTO DELAY is off.
     */
    public int leadMs() {
        if (!autoDelay) {
            return 0;
        }
        int net = (rttMs >= 0 ? rttMs / 2 : 15) + 10;
        return net - Math.max(0, audioLatencyMs) + trimMs;
    }

    /** A play position (ms) from Mixxx: the smoothed play clock follows it, jumps snap. */
    public void feedPosition(Deck d, int ms, long at) {
        double predicted = d.estValid ? d.estMs + (d.playing ? (at - d.estAt) * rateOf(d) : 0) : ms;
        double err = ms - predicted;
        if (!d.estValid || !d.playing || Math.abs(err) > 60) {
            d.estMs = ms;
        } else {
            d.estMs = predicted + err * 0.15;   // small steps: no shaking from report jitter
        }
        d.estAt = at;
        d.estValid = true;
    }

    private static double rateOf(Deck k) {
        return k.bpmNow10 > 0 && k.bpm10 > 0 ? k.bpmNow10 / (double) k.bpm10 : 1.0;
    }

    /** A beat at track time anchorMs (from the phase that came with the position), smoothed the same way. */
    private void feedAnchor(Deck d) {
        if (d.bpm10 <= 0 || d.lengthCs <= 0) {
            d.anchorValid = false;
            return;
        }
        double beatLen = beatLenMs(d), beats = d.phase / 16384.0 * 4;
        double frac = beats - Math.floor(beats);
        double ms = d.rawMs - frac * beatLen;
        int idx = (int) Math.floor(beats) & 3;
        if (d.anchorValid) {
            long k = Math.round((ms - d.anchorMs) / beatLen);
            double shifted = d.anchorMs + k * beatLen;
            int sIdx = (int) (((d.anchorIdx + k) % 4 + 4) % 4);
            if (sIdx == idx && Math.abs(ms - shifted) < 25) {
                d.anchorMs = shifted + (ms - shifted) * 0.2;
                d.anchorIdx = idx;
                return;
            }
        }
        d.anchorMs = ms;
        d.anchorIdx = idx;
        d.anchorValid = true;
    }

    /** One beat in track time (ms), 0 if the BPM is not known. */
    public static double beatLenMs(Deck d) {
        return d.bpm10 > 0 ? 600000.0 / d.bpm10 : 0;
    }

    /** Play position in ms of the track, as the screen shows it now (moved on, delay applied). */
    public double trackMsNow(int d, long now) {
        Deck k = decks[d];
        double len = k.lengthCs * 10.0;
        if (!k.estValid) {
            double ms = k.pos / 16383.0 * len;
            if (k.playing) {
                ms += (Math.min(EXTRAPOLATE_MS, Math.max(0, now - k.posAt)) + leadMs()) * rate(d);
            }
            return Math.max(0, Math.min(len, ms));
        }
        double ms = k.estMs;
        if (k.playing) {
            long dt = Math.min(now - k.estAt, FREEZE_MS);
            ms += (dt + leadMs()) * rate(d);
        }
        return Math.max(0, Math.min(len, ms));
    }

    /** Play position 0..1 now: the smoothed play clock. */
    public double posNow(int d, long now) {
        Deck k = decks[d];
        if (k.lengthCs <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, trackMsNow(d, now) / (k.lengthCs * 10.0)));
    }

    /** Place in a bar of 4 beats, 0..1 now: from the beat grid and the play clock (the same as the waveform). */
    public double phaseNow(int d, long now) {
        Deck k = decks[d];
        if (k.anchorValid && k.estValid && k.bpm10 > 0) {
            double beats = (trackMsNow(d, now) - k.anchorMs) / beatLenMs(k) + k.anchorIdx;
            double p = beats / 4;
            return p - Math.floor(p);
        }
        double p = k.phase / 16384.0;
        if (k.playing && k.bpmNow10 > 0) {
            long dt = Math.min(EXTRAPOLATE_MS, Math.max(0, now - k.phaseAt)) + leadMs();
            p += dt * (k.bpmNow10 / 10.0) / 60000.0 / 4.0;
        }
        return p - Math.floor(p);
    }

    /** Beat grids aligned: both decks play and their beats are within ALIGNED_BEATS of each other. */
    static final double ALIGNED_BEATS = 0.04;

    public boolean aligned(long now) {
        if (!decks[0].playing || !decks[1].playing || decks[0].lengthCs == 0 || decks[1].lengthCs == 0) {
            return false;
        }
        double a = phaseNow(0, now) * 4, b = phaseNow(1, now) * 4;
        double diff = (a - Math.floor(a)) - (b - Math.floor(b));
        diff -= Math.round(diff);
        return Math.abs(diff) < ALIGNED_BEATS;
    }

    /** Anything moving, so the screen draws again every frame. */
    public boolean animating() {
        return decks[0].playing || decks[1].playing;
    }

    public static String bpmText(int bpm10) {
        return bpm10 / 10 + "." + bpm10 % 10;
    }

    /** BPM now of a deck as text ("172.4"), "-" while unknown. */
    public String bpmNow(int d) {
        Deck k = decks[d];
        int b = k.bpmNow10 > 0 ? k.bpmNow10 : k.bpm10;
        return b > 0 ? bpmText(b) : "-";
    }

    /** A button is lit: LOOP while the loop runs (steady), SHIFT while shift is on, else Mixxx's LED. */
    public boolean isLit(Control c) {
        if (c.kind != Kind.BUTTON) {
            return false;
        }
        if (c.channel == 0 && c.num == NOTE_LOOP1) {
            return decks[0].loopOn;
        }
        if (c.channel == 0 && c.num == NOTE_LOOP2) {
            return decks[1].loopOn;
        }
        if (c == solo) {
            return shiftOn();
        }
        if (c == autoButton) {
            return autoDelay;
        }
        if (c == switchButtons[0] || c == switchButtons[1]) {
            return sideDeck[c == switchButtons[0] ? 0 : 1] > 2;
        }
        return c.channel == 0 && led[c.num] > 0;
    }

    /** The beat size of a deck as text, "?" while Mixxx has not said. */
    public String beatSize(int d) {
        return decks[d].sizeX32 > 0 ? beatSizeText(decks[d].sizeX32) : "?";
    }

    // ---- MIDI ----

    private void setValue(Control c, int v) {
        v = Math.max(0, Math.min(127, v));
        if (v != c.value) {
            c.value = v;
            out.send(0xB0 | c.channel, c.num, v);
        }
    }

    private void button(Control c, boolean down) {
        if (down == c.pressed) {
            return;
        }
        c.pressed = down;
        if (c.channel == LOCAL) {
            if (down && c == searchButton && searchAction != null) {
                searchAction.run();
            }
            if (down && c == mainButton) {
                syncToMain();
            }
            if (down && c == autoButton) {
                autoDelay = !autoDelay;
                if (autoDelayAction != null) {
                    autoDelayAction.run();
                }
            }
            if (down && c == backButton) {
                closePlaylist();
            }
            for (int d = 0; d < 2; d++) {
                for (int k = 0; k < 5; k++) {
                    if (down && c == speedBtn[d][k]) {
                        speedPress(d, k);
                    }
                }
            }
            return;
        }
        if (down) {
            if (c == syncButton) {
                sendSort();   // the list Mixxx shows may have changed: sort it like the phone's again
            }
            (isLibrary(c) ? libOut : out).send(0x90 | c.channel, c.num, 0x7F);
            if (c.channel == 0 && (c.num == NOTE_LOAD1 || c.num == NOTE_LOAD2)) {
                decks[c.num == NOTE_LOAD1 ? 0 : 1].loadPressedAt = System.currentTimeMillis();
            }
            if (c == loadNext[0] || c == loadNext[1] || c == playNext[0] || c == playNext[1]) {
                decks[c == loadNext[0] || c == playNext[0] ? 0 : 1].loadPressedAt = System.currentTimeMillis();
            }
        } else {
            (isLibrary(c) ? libOut : out).send(0x80 | c.channel, c.num, 0x00);
        }
    }

    /**
     * SYNC TO MAIN: sends the value of every knob and fader of the phone (all
     * pages, hidden ones too) to Mixxx, so Mixxx is set exactly like the phone:
     * volumes, speed, EQ, gain, filters, FX. Buttons are not sent (they toggle).
     * While shift is on the knobs with a shift meaning are left out (they would
     * set the shifted effect).
     */
    public void syncToMain() {
        boolean shift = shiftOn();
        for (Control c : controls) {
            if (c.kind == Kind.BUTTON || c.channel != 0 || (shift && c.labelShift != null)) {
                continue;
            }
            out.send(0xB0, c.num, c.value);
        }
    }

    /** The deck number a side plays now (1..4). */
    public int deckNo(int side) {
        return sideDeck[side];
    }

    /**
     * Mixxx says which deck a side plays. On a change the side's knobs and faders
     * take the values they had for that deck (kept per deck, nothing is sent) and
     * everything known about the old deck is dropped.
     */
    void sideIs(int side, int deckNo) {
        if (deckNo < 1 || deckNo > 4 || deckNo == sideDeck[side]) {
            return;
        }
        int old = sideDeck[side];
        int[] ccs = SIDE_CCS[side];
        int[] keep = new int[ccs.length];
        for (int i = 0; i < ccs.length; i++) {
            keep[i] = ccControl[ccs[i]].value;
        }
        bank[old] = keep;
        int[] back = bank[deckNo];
        for (int i = 0; i < ccs.length; i++) {
            Control k = ccControl[ccs[i]];
            k.value = back != null ? back[i] : k.home;
        }
        sideDeck[side] = deckNo;
        decks[side] = new Deck();
    }

    /** EQ gain of a side's band (0 low, 1 mid, 2 high) as the phone's knob sets it: 0 = kill, 1 = flat, up to 4. */
    public double eqGain(int side, int band) {
        int v = ccControl[EQ_CCS[side][band]].value;
        double p = v <= 64 ? v / 128.0 : 0.5 + (v - 64) / 126.0;
        return p <= 0.5 ? p * 2 : 1 + (p - 0.5) * 6;
    }

    /** Sends MIDI straight out (for the library queue of the app). */
    public void sendRaw(int status, int d1, int d2) {
        out.send(status, d1, d2);
    }

    /** Buttons that move or focus things in Mixxx's library (they need the Mixxx window active). */
    boolean isLibrary(Control c) {
        return c == syncButton || c == tabButton || c == folderButton || c == loadNext[0] || c == loadNext[1]
                || c == playNext[0] || c == playNext[1]
                || (c.channel == 0 && (c.num == NOTE_LIB_UP || c.num == NOTE_LIB_DOWN));
    }

    static final int NOTE_LIB_UP = 0x13, NOTE_LIB_DOWN = 0x16;   // MIDImix UP (shift: TAB), DOWN (shift: FOLDER)

    public void midiIn(int status, int d1, int d2) {
        if (d1 < 0 || d1 > 127) {
            return;
        }
        if (status == CH2_CC) {
            appIn(d1, d2 & 0x7F);
            return;
        }
        if ((status & 0x0F) != 0) {
            return;   // LEDs are on channel 1
        }
        if ((status & 0xF0) == 0x90) {
            led[d1] = d2;
        } else if ((status & 0xF0) == 0x80) {
            led[d1] = 0;
        }
    }

    /** Channel 2 CC from the mapping: deck state and library moves. */
    private void appIn(int cc, int v) {
        switch (cc) {
            case CC_IN_POS: case CC_IN_POS + 1:
                decks[cc - CC_IN_POS].msbPos = v;
                return;
            case CC_IN_POS + 0x20: case CC_IN_POS + 0x21: {
                Deck d = decks[cc - CC_IN_POS - 0x20];
                d.pos = d.msbPos << 7 | v;
                d.posAt = clock();
                d.heard = true;
                if (!d.hasMs || d.posAt - d.msAt > 1000) {   // old mapping: the clock from the 14 bit position
                    d.rawMs = (int) Math.round(d.pos / 16383.0 * d.lengthCs * 10.0);
                    feedPosition(d, d.rawMs, d.posAt);
                }
                return;
            }
            case CC_IN_NOW: case CC_IN_NOW + 1:
                decks[cc - CC_IN_NOW].msbNow = v;
                return;
            case CC_IN_NOW + 0x20: case CC_IN_NOW + 0x21: {
                Deck d = decks[cc - CC_IN_NOW - 0x20];
                d.bpmNow10 = d.msbNow << 7 | v;
                return;
            }
            case CC_IN_PHASE: case CC_IN_PHASE + 1:
                decks[cc - CC_IN_PHASE].msbPhase = v;
                return;
            case CC_IN_PHASE + 0x20: case CC_IN_PHASE + 0x21: {
                Deck d = decks[cc - CC_IN_PHASE - 0x20];
                d.phase = d.msbPhase << 7 | v;
                d.phaseAt = clock();
                feedAnchor(d);
                return;
            }
            case CC_IN_LOOP: case CC_IN_LOOP + 1:
                decks[cc - CC_IN_LOOP].loopOn = v > 0;
                return;
            case CC_IN_PLAY: case CC_IN_PLAY + 1:
                decks[cc - CC_IN_PLAY].playing = v > 0;
                return;
            case CC_IN_BPM: case CC_IN_BPM + 1:
                decks[cc - CC_IN_BPM].msbBpm = v;
                return;
            case CC_IN_BPM + 0x20: case CC_IN_BPM + 0x21: {
                Deck d = decks[cc - CC_IN_BPM - 0x20];
                d.bpm10 = d.msbBpm << 7 | v;
                return;
            }
            case CC_IN_SIZE: case CC_IN_SIZE + 1:
                decks[cc - CC_IN_SIZE].msbSize = v;
                return;
            case CC_IN_SIZE + 0x20: case CC_IN_SIZE + 0x21: {
                Deck d = decks[cc - CC_IN_SIZE - 0x20];
                d.sizeX32 = d.msbSize << 7 | v;
                return;
            }
            case CC_IN_MOVED:
                msbMoved = v;
                return;
            case CC_IN_MOVED + 0x20:
                library.moved((msbMoved << 7 | v) - 8192);
                return;
            case CC_IN_SEL_BPM:
                msbSel = v;
                return;
            case CC_IN_SEL_BPM + 0x20:
                selBpm10 = msbSel << 7 | v;
                return;
            case CC_IN_SEL_LEN:
                selLen2 = v;
                return;
            case CC_IN_SEL_LEN + 1:
                selLen1 = v;
                return;
            case CC_IN_SEL_LEN + 2:
                selected(selLen2 << 14 | selLen1 << 7 | v, selBpm10);
                return;
            case CC_IN_TOP:
                if (v == 1 && library.tracks.length > 0) {
                    library.cursor = 0;
                }
                return;
            case CC_IN_LOADS: case CC_IN_LOADS + 1:
                decks[cc - CC_IN_LOADS].loadsIn = v;
                return;
            case CC_IN_PONG:
                pong(v);
                return;
            case CC_IN_DECK_NO: case CC_IN_DECK_NO + 1:
                sideIs(cc - CC_IN_DECK_NO, v);
                return;
            default:
                break;
        }
        if ((cc >= CC_IN_LOOP_MS && cc < CC_IN_LOOP_MS + 6) || (cc >= CC_IN_LOOP_MS + 7 && cc < CC_IN_LOOP_MS + 13)) {
            int side = cc >= CC_IN_LOOP_MS + 7 ? 1 : 0, k = cc - CC_IN_LOOP_MS - 7 * side;
            Deck d = decks[side];
            switch (k) {
                case 0: d.ls2 = v; break;
                case 1: d.ls1 = v; break;
                case 2: d.ls0 = v; break;
                case 3: d.le2 = v; break;
                case 4: d.le1 = v; break;
                default:
                    d.loopStartMs = d.ls2 << 14 | d.ls1 << 7 | d.ls0;
                    d.loopEndMs = d.le2 << 14 | d.le1 << 7 | v;
                    break;
            }
            return;
        }
        if (cc >= CC_IN_POS_MS && cc < CC_IN_POS_MS + 6) {
            int k = cc - CC_IN_POS_MS;
            Deck d = decks[k / 3];
            if (k % 3 == 0) {
                d.ms2 = v;
            } else if (k % 3 == 1) {
                d.ms1 = v;
            } else {
                d.rawMs = d.ms2 << 14 | d.ms1 << 7 | v;
                d.hasMs = true;
                d.msAt = clock();
                feedPosition(d, d.rawMs, d.msAt);
            }
            return;
        }
        if (cc >= CC_IN_LEN && cc < CC_IN_LEN + 6) {
            int k = cc - CC_IN_LEN;
            Deck d = decks[k / 3];
            if (k % 3 == 0) {
                d.len2 = v;
            } else if (k % 3 == 1) {
                d.len1 = v;
            } else {
                int len = d.len2 << 14 | d.len1 << 7 | v;
                d.heard = true;
                if (len != d.lengthCs || d.loadsIn != d.loads || d.trackId < 0) {
                    boolean newTrack = len != d.lengthCs || d.loadsIn != d.loads;
                    if (newTrack) {
                        d.estValid = false;
                        d.anchorValid = false;
                    }
                    d.lengthCs = len;
                    d.loads = d.loadsIn;
                    boolean fromPhone = newTrack
                            && System.currentTimeMillis() - d.loadPressedAt < LOAD_MATCH_MS;
                    if (fromPhone) {
                        d.loadPressedAt = 0;
                    }
                    identify(d, fromPhone);
                }
            }
        }
    }

    // ---- touch ----

    /** Result of a touch update, so the screen can give haptic feedback. */
    public static final int FEEDBACK_NONE = 0, FEEDBACK_STEP = 1, FEEDBACK_PRESS = 2, FEEDBACK_HOME = 3;

    private Control hit(int x, int y) {
        for (Control c : controls) {
            if (c.visible && x >= c.x && x < c.x + c.w && y >= c.y && y < c.y + c.h) {
                return c;
            }
        }
        return null;
    }

    /** Top of a fader's track (value 127). */
    public static int faderTop(Control f) {
        return f.y + 32;
    }

    /** Bottom of a fader's track (value 0). */
    public static int faderBottom(Control f) {
        return f.y + f.h - 16;
    }

    private static int faderValueAt(Control f, int y) {
        int top = faderTop(f), bottom = faderBottom(f);
        return (bottom - y) * 127 / (bottom - top);
    }

    /**
     * All fingers that touch the screen right now: ids[i] at (xs[i], ys[i]) in design units.
     * Returns FEEDBACK_* for the strongest event of this update.
     */
    public int touch(int[] ids, int[] xs, int[] ys, int count, long nowMs) {
        int feedback = FEEDBACK_NONE;
        for (Control c : controls) {
            if (c.finger < 0) {
                continue;
            }
            boolean still = false;
            for (int t = 0; t < count; t++) {
                if (ids[t] == c.finger) {
                    still = true;
                    break;
                }
            }
            if (!still) {
                c.finger = -1;
                if (c.kind == Kind.BUTTON) {
                    button(c, false);
                }
            }
        }
        for (int t = 0; t < count; t++) {
            Control held = null;
            for (Control c : controls) {
                if (c.finger == ids[t]) {
                    held = c;
                    break;
                }
            }
            if (held != null) {
                feedback = Math.max(feedback, drag(held, ys[t]));
            } else {
                Control c = hit(xs[t], ys[t]);
                if (c != null && c.finger < 0) {
                    feedback = Math.max(feedback, grab(c, ids[t], ys[t], nowMs));
                }
            }
        }
        return feedback;
    }

    private int grab(Control c, int id, int y, long now) {
        c.finger = id;
        boolean doubleTap = c.kind != Kind.BUTTON && c.lastTap != 0 && now - c.lastTap < DOUBLE_TAP_MS;
        c.lastTap = doubleTap ? 0 : now;
        switch (c.kind) {
            case KNOB:
                if (doubleTap) {
                    setValue(c, c.home);
                }
                c.startY = y;
                // clicking knobs: every position gets the same finger travel
                c.startValue = c.steps == null ? c.value : stepIndex(c) * 127 / (c.steps.length - 1);
                return doubleTap ? FEEDBACK_HOME : FEEDBACK_NONE;
            case FADER:
                c.startY = y;
                c.holdHome = doubleTap;
                setValue(c, doubleTap ? c.home : faderValueAt(c, y));
                return doubleTap ? FEEDBACK_HOME : FEEDBACK_NONE;
            default:
                button(c, true);
                return FEEDBACK_PRESS;
        }
    }

    private int drag(Control c, int y) {
        switch (c.kind) {
            case KNOB:
                int raw = c.startValue + (c.startY - y) * 127 / KNOB_DRAG;
                if (c.steps == null) {
                    setValue(c, raw);
                    break;
                }
                int last = c.steps.length - 1;
                int idx = Math.max(0, Math.min(last, Math.round(raw * last / 127f)));
                if (c.steps[idx] != c.value) {
                    setValue(c, c.steps[idx]);
                    return FEEDBACK_STEP;
                }
                break;
            case FADER:
                if (c.holdHome && y > c.startY - 8 && y < c.startY + 8) {
                    break;
                }
                c.holdHome = false;
                setValue(c, faderValueAt(c, y));
                break;
            default:
                break;
        }
        return FEEDBACK_NONE;
    }

    /** Lets go of everything (app paused / closed), so no button stays held in Mixxx. */
    public void releaseAll() {
        touch(new int[0], new int[0], new int[0], 0, 0);
    }
}
