// NEUNEUNEUNEU - AKAI MIDImix mapping for Mixxx, 2 decks
//
// Shift key: Solo button (note 0x1B). Toggles on each press.
// Bank Left / Bank Right LEDs (0x19, 0x1A) are lit while shift is on.
//
//   button             unshifted                          shifted
//   Mute 7    (0x13)   move up, hold to keep moving       Tab: switch between the folder
//                                                         tree and the track list
//   Mute 8    (0x16)   move down, hold to keep moving     open / close the selected folder
//                                                         in the folder tree
//   Mute 1    (0x01)   deck 1 loop (selected beat size)   same
//   Mute 6    (0x10)   deck 2 loop on/off                 same
//                      (LED blinks in time with the loop while it is running)
//   Mute 2    (0x04)   deck 1 loop in          (bound in the XML)
//   Mute 3    (0x07)   deck 1 loop out         (bound in the XML)
//   Mute 4    (0x0A)   deck 2 loop in          (bound in the XML)
//   Mute 5    (0x0D)   deck 2 loop out         (bound in the XML)
//   Rec Arm 2 (0x06)   deck 1 beatjump backward (bound in the XML)
//   Rec Arm 3 (0x09)   deck 1 beatjump forward  (bound in the XML)
//   Rec Arm 4 (0x0C)   deck 2 beatjump backward (bound in the XML)
//   Rec Arm 5 (0x0F)   deck 2 beatjump forward  (bound in the XML)
//   Rec Arm 7 (0x15)   load track into deck 1  (bound in the XML)
//   Rec Arm 8 (0x18)   load track into deck 2  (bound in the XML)
//   Bank Left (0x19)   deck 1 beat size x2                deck 2 beat size x2
//   Bank Right (0x1A)  deck 1 beat size /2                deck 2 beat size /2
//
// MIXXXO phone app extras on MIDI channel 2 (a real MIDImix only uses channel 1),
// see "MIXXXO phone app" at the end of this file:
//   in   notes 0x01 / 0x02    deck 1 beat size x2 / /2 (no shift needed)
//        notes 0x03 / 0x04    deck 2 beat size x2 / /2
//        notes 0x05 / 0x06    deck 1 nudge back / forward (held, bound in the XML)
//        notes 0x07 / 0x08    deck 2 nudge back / forward
//        notes 0x09 / 0x0A    library Tab / open-close folder (no shift needed)
//        note 0x0B            SYNC: the app is told which track is selected
//        CC 0x01 + 0x21       move the library selection (14 bit, 8192 = 0)
//        CC 0x02 + 0x03       sort the track list (column, then order)
//   out  play position, track length, BPM, beat size of both decks and every
//        library move, so the app can show waveforms and follow the library
//
// Knobs, top (1) / middle (2) / bottom (3). Deck 1 uses columns 1-2, deck 2 is
// the mirror image on columns 6-5. Effects: column 7 = deck 1, column 8 = deck 2.
// Bound in the XML unless marked "script".
//                      deck 1                 deck 2
//   gain               col 1 knob 1 (0x10)    col 6 knob 1 (0x32)
//   filter to the left col 1 knob 2 (0x11)    col 6 knob 2 (0x33)   script; cuts highs and mids
//   filter to the right col 1 knob 3 (0x12)   col 6 knob 3 (0x34)   script; cuts lows
//           (both filter knobs rest fully right, turn left for more filter)
//   EQ high            col 2 knob 1 (0x14)    col 5 knob 1 (0x2E)   script
//   EQ mid             col 2 knob 2 (0x15)    col 5 knob 2 (0x2F)   script
//   EQ low             col 2 knob 3 (0x16)    col 5 knob 3 (0x30)   script
//   effect dry/wet     col 7 knob 1 (0x36)    col 8 knob 1 (0x3A)   script; knob x master fader
//   effect intensity   col 7 knob 2 (0x37)    col 8 knob 2 (0x3B)   super knob of the effect unit
//   effect select      col 7 knob 3 (0x38)    col 8 knob 3 (0x3C)   script; all off / FX 1 / FX 2 / FX 3 / FX 4 / all on
//           (effect unit 1 is routed to deck 1 and unit 2 to deck 2 at start)
//   Claudinho Rewind    col 3 knob 1 (0x18)    col 4 knob 1 (0x1C)   script; own LV2 plugin, see below
//     shifted: Claudinho Chaos (same knob)                              random slice mangler
//   Claudinho Spiral    col 3 knob 2 (0x19)    col 4 knob 2 (0x1D)   script; frequency-shifter echo
//   Claudinho Vox       col 3 knob 3 (0x1A)    col 4 knob 3 (0x1E)   script; talking vowel filter
//           (fully left = off; effect unit 3 is deck 1, effect unit 4 is deck 2)
//
// Faders:
//   Fader 1 (CC 0x13) deck 1 volume, Fader 6 (CC 0x35) deck 2 volume
//   Fader 2 (CC 0x17) deck 1 hard speed +/-8%, Fader 3 (CC 0x1B) deck 1 soft speed +/-1.5%   (script)
//   Fader 5 (CC 0x31) deck 2 hard speed +/-8%, Fader 4 (CC 0x1F) deck 2 soft speed +/-1.5%   (script)
//           (middle of the fader = no change, up = slower, down = faster; the two add up)
//   Fader 7 (CC 0x39) headphone volume up to 60% (script), Fader 8 (CC 0x3D) headphone cue / master mix
//           (both decks are put in the headphones at start)
//   Master fader (CC 0x3E) overall FX dry/wet for both decks              (script)

var MIDImix = {};
MIDImix.shifted = false;

// ---- Deck sides: the left side plays deck 1 or 3, the right side deck 2 or 4 ----
// Everything bound to [Channel1] in this mapping works on side[0], everything
// bound to [Channel2] on side[1]. The MIXXXO app switches a side with channel 2
// notes 0x11 (left) / 0x12 (right); a real MIDImix always stays on decks 1 + 2.
MIDImix.side = ["[Channel1]", "[Channel2]"];
MIDImix.sideDecks = [["[Channel1]", "[Channel3]"], ["[Channel2]", "[Channel4]"]];

// "[Channel1]" -> the deck the left side plays now, also inside other groups
// ("[EqualizerRack1_[Channel1]_Effect1]"), "[Channel2]" -> the right side's
MIDImix.deckGroup = function (group) {
    return group.replace(/\[Channel([12])\]/, function (m, n) { return MIDImix.side[n - 1]; });
};

// A script binding made to follow the sides
MIDImix.onSide = function (fn) {
    return function (channel, control, value, status, group) {
        return fn(channel, control, value, status, MIDImix.deckGroup(group));
    };
};
MIDImix.held = {};

MIDImix.shiftLedNotes = [0x19, 0x1A];
MIDImix.navLedNotes = [0x13, 0x16];

MIDImix.setLed = function (note, on) {
    midi.sendShortMsg(0x90, note, on ? 0x7F : 0x00);
};

MIDImix.updateLeds = function () {
    var i;
    for (i = 0; i < MIDImix.shiftLedNotes.length; i++) {
        MIDImix.setLed(MIDImix.shiftLedNotes[i], MIDImix.shifted);
    }
    for (i = 0; i < MIDImix.navLedNotes.length; i++) {
        MIDImix.setLed(MIDImix.navLedNotes[i], MIDImix.held[MIDImix.navLedNotes[i]]);
    }
};

MIDImix.init = function (id, debugging) {
    MIDImix.shifted = false;
    MIDImix.held = {};
    MIDImix.updateLeds();
    MIDImix.loopLedStart();
    // Headphone cue is always on for all decks (there is no button for it)
    for (var c = 1; c <= 4; c++) { engine.setValue("[Channel" + c + "]", "pfl", 1); }
    MIDImix.side = ["[Channel1]", "[Channel2]"];
    MIDImix.rateFaders = {};
    MIDImix.filterKnobs = {};
    MIDImix.fxMaster = 1;
    MIDImix.fxUnitLevel = {};
    MIDImix.fxSwitchPos = {};
    for (var r = 1; r <= 4; r++) { MIDImix.rateEnsureRange("[Channel" + r + "]"); }
    // Effect unit 1 works on deck 1, effect unit 2 on deck 2
    engine.setValue("[EffectRack1_EffectUnit1]", "group_[Channel1]_enable", 1);
    engine.setValue("[EffectRack1_EffectUnit2]", "group_[Channel2]_enable", 1);
    // Claudinho FX: effect unit 3 on deck 1, effect unit 4 on deck 2
    MIDImix.cfxSetup();
    MIDImix.appStart();
};

MIDImix.shutdown = function () {
    MIDImix.appStop();
    for (var n = 0; n < MIDImix.navStops.length; n++) { MIDImix.navStops[n](); }
    MIDImix.loopLedStop();
    MIDImix.shifted = false;
    MIDImix.held = {};
    MIDImix.updateLeds();
};

// Toggle on press (value > 0), ignore release
MIDImix.shiftToggle = function (channel, control, value, status, group) {
    if (value === 0) { return; }
    MIDImix.shifted = !MIDImix.shifted;
    MIDImix.updateLeds();
};

MIDImix.isPress = function (status, value) {
    return (status & 0xF0) === 0x90 && value > 0;
};

// ---- Mute 7: move up / Mute 8: move down, repeats while held -----------------
// Shifted they do something else, see further down.
// One step on press. After navDelay ms of holding it repeats, getting faster
// the longer you hold: rows per second = startRate + accel * seconds held,
// capped at maxRate.
MIDImix.navDelay = 300;   // ms before holding starts repeating
MIDImix.navTick = 50;     // ms between repeat steps
MIDImix.navList = { startRate: 10, accel: 15, maxRate: 60 };
MIDImix.navStops = [];

MIDImix.navButton = function (dir) {
    var timer = 0, elapsed = 0, acc = 0;
    var stop = function () {
        if (timer) { engine.stopTimer(timer); timer = 0; }
    };
    MIDImix.navStops.push(stop);
    return function (channel, control, value, status, group) {
        var pressed = MIDImix.isPress(status, value);
        MIDImix.held[control] = pressed;
        MIDImix.setLed(control, pressed);
        stop();
        if (!pressed) { return; }

        var step = dir;
        var mode = MIDImix.navList;
        elapsed = 0;
        acc = 0;
        MIDImix.libraryMove(step);
        timer = engine.beginTimer(MIDImix.navTick, function () {
            elapsed += MIDImix.navTick;
            if (elapsed < MIDImix.navDelay) { return; }
            var heldSeconds = (elapsed - MIDImix.navDelay) / 1000;
            var rate = Math.min(mode.maxRate, mode.startRate + mode.accel * heldSeconds);
            acc += rate * MIDImix.navTick / 1000;
            var n = Math.floor(acc);
            if (n >= 1) {
                acc -= n;
                MIDImix.libraryMove(step * n);
            }
        });
    };
};

// Moves the library selection n rows (+ = down) and tells the MIXXXO app,
// whose library list follows these moves (see "MIXXXO phone app" below).
MIDImix.libraryMove = function (n) {
    engine.setValue("[Library]", "MoveVertical", n);
    MIDImix.appLibraryMoved(n);
};

// 1 = down, -1 = up
MIDImix.libraryUp = MIDImix.navButton(-1);     // Mute 7, unshifted
MIDImix.libraryDown = MIDImix.navButton(1);    // Mute 8, unshifted

// ---- Mute 7: up, shifted: Tab ------------------------------------------------
// Unshifted it moves up in the library (hold to keep moving). Shifted it is the
// Tab key: it moves on to the next part of the library (folder tree, track
// list, search box), which is how you get in and out of the folders.
// For the other way round use "MoveFocusBackward".
MIDImix.libraryUpOrTab = function (channel, control, value, status, group) {
    var pressed = MIDImix.isPress(status, value);
    if (pressed && MIDImix.shifted) {
        MIDImix.held[control] = true;
        MIDImix.setLed(control, true);
        MIDImix.libraryTab();
        return;
    }
    // Presses without shift and every release (this also stops the repeating)
    MIDImix.libraryUp(channel, control, value, status, group);
};

// ---- Mute 8: down, shifted: open / close folder --------------------------------
// Unshifted it moves down in the library (hold to keep moving). Shifted, with
// the folder tree in focus, it opens the selected folder (Library, Crates,
// Playlists, a directory ...), or closes it if it is already open.
// If something else is in focus (track list, search box) it first moves the
// focus to the folder tree, so that no track gets loaded by accident; press
// again to open the folder.
MIDImix.focusSidebar = 2;   // value of [Library],focused_widget for the folder tree

// Tab: on to the next part of the library (folder tree, track list, search box)
MIDImix.libraryTab = function () {
    engine.setValue("[Library]", "MoveFocusForward", 1);
    engine.setValue("[Library]", "MoveFocusForward", 0);
};

// Open / close the selected folder; first to the folder tree if it is not in focus
MIDImix.libraryFolder = function () {
    if (engine.getValue("[Library]", "focused_widget") !== MIDImix.focusSidebar) {
        engine.setValue("[Library]", "focused_widget", MIDImix.focusSidebar);
        return;
    }
    engine.setValue("[Library]", "GoToItem", 1);
    engine.setValue("[Library]", "GoToItem", 0);
};

MIDImix.libraryDownOrFolder = function (channel, control, value, status, group) {
    var pressed = MIDImix.isPress(status, value);
    if (pressed && MIDImix.shifted) {
        MIDImix.held[control] = true;
        MIDImix.setLed(control, true);
        MIDImix.libraryFolder();
        return;
    }
    // Presses without shift and every release (this also stops the repeating)
    MIDImix.libraryDown(channel, control, value, status, group);
};

// ---- Bank Left / Bank Right: beat size for loops and beatjumps ---------------
// Each press doubles (Bank Left) or halves (Bank Right) the beat size, so it
// goes ... 1/8, 1/4, 1/2, 1, 2, 4, 8 ... Unshifted = deck 1, shifted = deck 2.
// The loop size and the beatjump size of that deck are kept the same.
// A running beat loop is resized as well (that is how Mixxx treats the size).
MIDImix.beatSizeMin = 1 / 32;
MIDImix.beatSizeMax = 512;

MIDImix.beatSizeChange = function (grp, factor) {
    var size = engine.getValue(grp, "beatloop_size") * factor;
    size = Math.max(MIDImix.beatSizeMin, Math.min(MIDImix.beatSizeMax, size));
    engine.setValue(grp, "beatloop_size", size);
    engine.setValue(grp, "beatjump_size", size);
};

MIDImix.beatSizeButton = function (factor) {
    return function (channel, control, value, status, group) {
        if (!MIDImix.isPress(status, value)) { return; }
        MIDImix.beatSizeChange(MIDImix.side[MIDImix.shifted ? 1 : 0], factor);
    };
};

MIDImix.beatSizeUp = MIDImix.beatSizeButton(2);      // Bank Left
MIDImix.beatSizeDown = MIDImix.beatSizeButton(0.5);  // Bank Right

// ---- Mute 1 / Mute 6: loop with the selected beat size (same with or without shift) ----
// LOOP always starts a beat loop of the selected beat size at the play position,
// also when another loop (e.g. one set with loop in / loop out, or one of another
// size) is running: that loop is replaced. Pressing LOOP again while the beat loop
// of the selected size is running switches it off.
MIDImix.loopToggle = function (channel, control, value, status, group) {
    if (!MIDImix.isPress(status, value)) { return; }
    var size = engine.getValue(group, "beatloop_size");
    var sameRunning = engine.getValue(group, "loop_enabled")
        && engine.getValue(group, "beatloop_" + size + "_enabled");
    var key = sameRunning ? "reloop_toggle" : "beatloop_activate";
    engine.setValue(group, key, 1);
    engine.setValue(group, key, 0);
};

// ---- Loop LEDs: blink in time with the running loop --------------------------
// One blink per pass through the loop: lit for the first half, dark for the
// second half, taken from the real play position so it stays in sync.
// Paused inside an active loop = steady on. No loop = off.
MIDImix.loopLeds = [0x01, 0x10];   // left side, right side
MIDImix.loopLedTick = 20;         // ms between LED updates
MIDImix.loopLedFastest = 0.12;    // loops shorter than this (seconds) just flicker
MIDImix.loopLedTimer = 0;
MIDImix.loopLedState = {};
MIDImix.loopLedFlip = false;

MIDImix.loopLedWanted = function (group) {
    if (!engine.getValue(group, "loop_enabled")) { return false; }
    if (!engine.getValue(group, "play")) { return true; }
    var start = engine.getValue(group, "loop_start_position");
    var len = engine.getValue(group, "loop_end_position") - start;
    if (start < 0 || len <= 0) { return true; }
    var rate = engine.getValue(group, "track_samplerate");
    if (rate > 0 && len / (rate * 2) < MIDImix.loopLedFastest) {
        return MIDImix.loopLedFlip;
    }
    var pos = engine.getValue(group, "playposition") * engine.getValue(group, "track_samples");
    var phase = (((pos - start) % len) + len) % len / len;
    return phase < 0.5;
};

MIDImix.loopLedUpdate = function () {
    MIDImix.loopLedFlip = !MIDImix.loopLedFlip;
    for (var i = 0; i < MIDImix.loopLeds.length; i++) {
        var on = MIDImix.loopLedWanted(MIDImix.side[i]);
        if (MIDImix.loopLedState[i] !== on) {
            MIDImix.loopLedState[i] = on;
            MIDImix.setLed(MIDImix.loopLeds[i], on);
        }
    }
};

MIDImix.loopLedStart = function () {
    MIDImix.loopLedStop();
    MIDImix.loopLedTimer = engine.beginTimer(MIDImix.loopLedTick, MIDImix.loopLedUpdate);
};

MIDImix.loopLedStop = function () {
    if (MIDImix.loopLedTimer) { engine.stopTimer(MIDImix.loopLedTimer); MIDImix.loopLedTimer = 0; }
    MIDImix.loopLedState = {};
    for (var i = 0; i < MIDImix.loopLeds.length; i++) { MIDImix.setLed(MIDImix.loopLeds[i], false); }
};

// ---- Faders 2+3 (deck 1) / 5+4 (deck 2): hard and soft speed faders ----------
// Each deck has a hard fader for big speed changes and a soft fader for fine
// ones. Both work in both directions: middle of the fader = no change,
// up = slower, down = faster. The deck speed is the two added together.
//   rateHardPercent: what the hard fader does at the very top / bottom (+/-)
//   rateSoftPercent: the same for the soft fader
// The faders count as "in the middle" until they are first moved.
MIDImix.rateHardPercent = 8;
MIDImix.rateSoftPercent = 1.5;
MIDImix.rateFaders = {};

// The pitch range of the deck must be big enough for hard + soft together.
// If it is smaller, it is raised to the next size Mixxx offers.
MIDImix.rateRanges = [0.04, 0.06, 0.08, 0.10, 0.16, 0.24, 0.50, 0.90];

MIDImix.rateEnsureRange = function (group) {
    var need = (MIDImix.rateHardPercent + MIDImix.rateSoftPercent) / 100;
    if (engine.getValue(group, "rateRange") >= need - 1e-9) { return; }
    for (var i = 0; i < MIDImix.rateRanges.length; i++) {
        if (MIDImix.rateRanges[i] >= need - 1e-9) {
            engine.setValue(group, "rateRange", MIDImix.rateRanges[i]);
            return;
        }
    }
};

MIDImix.rateFader = function (kind) {
    return function (channel, control, value, status, group) {
        var f = MIDImix.rateFaders[group];
        if (!f) { f = MIDImix.rateFaders[group] = { hard: 0, soft: 0 }; }
        // 64 = middle = 0, top (127) = -1 (slower), bottom (0) = +1 (faster)
        f[kind] = Math.min(1, (64 - value) / 63);
        var percent = f.hard * MIDImix.rateHardPercent + f.soft * MIDImix.rateSoftPercent;
        var range = engine.getValue(group, "rateRange");   // e.g. 0.10 for 10%
        if (!(range > 0)) { return; }
        // rate_dir is -1 when Mixxx is set so that "down" on the pitch slider is faster
        var dir = engine.getValue(group, "rate_dir") < 0 ? -1 : 1;
        var rate = Math.max(-1, Math.min(1, percent / 100 / range));
        engine.setValue(group, "rate", rate * dir);
    };
};

MIDImix.rateHard = MIDImix.rateFader("hard");
MIDImix.rateSoft = MIDImix.rateFader("soft");

// ---- FX dry/wet: dry/wet knob per deck x master fader --------------------------
// Column 7 knob 1 = effect dry/wet of deck 1 (effect unit 1),
// Column 8 knob 1 = effect dry/wet of deck 2 (effect unit 2),
// master fader    = overall FX level for both decks.
// The dry/wet mix of a unit is its own knob multiplied by the master fader, so
// the master fader fades the effects of both decks together and each knob sets
// how much its deck gets. Either one at zero = dry (no effect) on that deck.
// The knobs and the master fader count as fully up until they are first moved.
MIDImix.fxUnits = ["[EffectRack1_EffectUnit1]", "[EffectRack1_EffectUnit2]"];
MIDImix.fxMaster = 1;
MIDImix.fxUnitLevel = {};

MIDImix.fxApply = function () {
    for (var i = 0; i < MIDImix.fxUnits.length; i++) {
        var unit = MIDImix.fxUnits[i];
        var level = MIDImix.fxUnitLevel[unit];
        if (level === undefined) { level = 1; }
        engine.setParameter(unit, "mix", level * MIDImix.fxMaster);
    }
};

MIDImix.fxMix = function (channel, control, value, status, group) {
    MIDImix.fxMaster = value / 127;
    MIDImix.fxApply();
};

MIDImix.fxUnitMix = function (channel, control, value, status, group) {
    MIDImix.fxUnitLevel[group] = value / 127;
    MIDImix.fxApply();
};

// ---- Column 7 / 8, knob 3: effect select with 6 positions ---------------------
// The knob travel is cut into 6 equal parts, from left to right:
//   1. all off   2. only FX 1 on   3. only FX 2 on   4. only FX 3 on
//   5. only FX 4 on   6. all on
// FX 4 is the 4th effect slot of the unit (the 4th effect row in the MIXXXO skin);
// pick its effect there. With an empty slot that position is simply dry.
// Column 7 = effect unit 1 (deck 1), column 8 = effect unit 2 (deck 2).
// The MIXXXO phone app's FX SELECT knob clicks into these 6 positions.
// fxSwitchSlack keeps the switch from flickering when the knob sits right on the
// border between two positions: it has to go that far past the border (as a
// part of one position's width) before it changes.
// Nothing is switched until the knob is first moved.
MIDImix.fxSwitchStates = [
    [0, 0, 0, 0],
    [1, 0, 0, 0],
    [0, 1, 0, 0],
    [0, 0, 1, 0],
    [0, 0, 0, 1],
    [1, 1, 1, 1]
];
MIDImix.fxSwitchSlack = 0.1;
MIDImix.fxSwitchPos = {};

MIDImix.fxSwitch = function (channel, control, value, status, group) {
    var count = MIDImix.fxSwitchStates.length;
    var x = value / 127 * count;                     // 0 .. 6
    var pos = Math.min(count - 1, Math.floor(x));
    var cur = MIDImix.fxSwitchPos[group];
    if (cur === pos) { return; }
    if (cur !== undefined && value > 0 && value < 127 &&
            x > cur - MIDImix.fxSwitchSlack && x < cur + 1 + MIDImix.fxSwitchSlack) {
        return;
    }
    MIDImix.fxSwitchPos[group] = pos;
    var state = MIDImix.fxSwitchStates[pos];
    var prefix = group.slice(0, -1) + "_Effect";     // [EffectRack1_EffectUnit1_Effect
    for (var i = 0; i < state.length; i++) {
        engine.setValue(prefix + (i + 1) + "]", "enabled", state[i]);
    }
};

// ---- EQ: high / mid / low knobs, column 2 (deck 1) and column 5 (deck 2) ------
// Done in the script so that the middle of the knob (MIDI 64) lands exactly on
// the middle of the EQ knob in Mixxx (no boost, no cut).
MIDImix.eqParams = { low: "parameter1", mid: "parameter2", high: "parameter3" };

// MIDI 0..127 -> 0..1 with 64 landing exactly on the middle (0.5)
MIDImix.knobCentered = function (value) {
    return value <= 64 ? value / 128 : 0.5 + (value - 64) / 126;
};

MIDImix.eqKnob = function (band) {
    return function (channel, control, value, status, group) {
        engine.setParameter(group, MIDImix.eqParams[band], MIDImix.knobCentered(value));
    };
};

MIDImix.eqHigh = MIDImix.eqKnob("high");
MIDImix.eqMid = MIDImix.eqKnob("mid");
MIDImix.eqLow = MIDImix.eqKnob("low");

// ---- Fader 7: headphone volume, limited ---------------------------------------
// The top of the fader is headVolumeMax of the way round the headphone volume
// knob in Mixxx (0.6 = 60%), so the whole fader travel is spread over that part.
MIDImix.headVolumeMax = 0.6;

MIDImix.headVolume = function (channel, control, value, status, group) {
    engine.setParameter("[Master]", "headGain", value / 127 * MIDImix.headVolumeMax);
};

// ---- Column 1 (deck 1) / 6 (deck 2), knob 2 + 3: filter knob, split over two knobs
// The filter knob in Mixxx (quick effect super knob) is off in the middle.
//   knob 2 turns it from the middle to the left  (cuts highs, then mids)
//   knob 3 turns it from the middle to the right (cuts lows)
// Both knobs work the same way round: they rest fully clockwise (right) and
// you turn them left for more filter. Both at rest = middle = filter off.
// Each knob spreads its whole travel over one half of the filter knob. If both
// are turned at once they work against each other.
// The knobs count as being at rest until they are first moved.
MIDImix.filterKnobs = {};

MIDImix.filterKnob = function (side) {
    return function (channel, control, value, status, group) {
        var k = MIDImix.filterKnobs[group];
        if (!k) { k = MIDImix.filterKnobs[group] = { left: 0, right: 0 }; }
        k[side] = 1 - value / 127;
        engine.setParameter(group, "super1", 0.5 - k.left / 2 + k.right / 2);
    };
};

MIDImix.filterLeft = MIDImix.filterKnob("left");
MIDImix.filterRight = MIDImix.filterKnob("right");

// ---- Columns 3 / 4: Claudinho FX ---------------------------------------------
// Four own effects that Mixxx doesn't have, written as LV2 plugins by
// Claudinho (Claude Code). Source, build script and Mixxx setup script:
// ~/.mixxx/claudinho-fx/, installed in ~/.lv2/claudinho.lv2.
// Effect unit 3 (deck 1, column 3) and effect unit 4 (deck 2, column 4) each
// hold, in this order:
//   slot 1  Claudinho Rewind  reverse echo: the last beat played backwards
//   slot 2  Claudinho Spiral  frequency-shifter echo, left spirals up, right down
//   slot 3  Claudinho Vox     talking vowel filter, sweeps u - o - a - e - i
//   slot 4  Claudinho Chaos   random slice mangler: stutter, reverse, chipmunk,
//                             octave down, tape stop, robot, gate
// Knob 1 (top) is Rewind, or Chaos while shift (Solo) is on. Knob 2 = Spiral,
// knob 3 = Vox. Each knob sets the amount of its effect: fully left = off (the
// sound passes untouched), fully right = full effect. Kick and bass stay out of
// the effects. Rewind and Spiral tails ring out after the knob goes back down.
// Soft takeover on the top knob: after switching between Rewind and Chaos, the
// knob only takes over once it passes the value that effect is set to.
// The units run fully wet: the plugins mix in the dry sound themselves.
MIDImix.cfxUnits = { "[Channel1]": "[EffectRack1_EffectUnit3]", "[Channel2]": "[EffectRack1_EffectUnit4]" };
MIDImix.cfxUnitOfSide = ["[EffectRack1_EffectUnit3]", "[EffectRack1_EffectUnit4]"];
MIDImix.fxUnitOfSide = ["[EffectRack1_EffectUnit1]", "[EffectRack1_EffectUnit2]"];
MIDImix.cfxSlots = 4;
MIDImix.cfxShiftedSlot = { 1: 4 };   // with shift on, the knob for slot 1 drives slot 4
// Effects whose "time" (parameter2) follows the deck's BPM: slot -> beats
MIDImix.cfxTimed = { 1: 1, 2: 0.5, 4: 0.5 };   // Rewind 1 beat, Spiral 1/8, Chaos slices 1/8

MIDImix.cfxSlot = function (unit, n) {
    return unit.slice(0, -1) + "_Effect" + n + "]";   // [EffectRack1_EffectUnit3_Effect1]
};

MIDImix.cfxSetup = function () {
    for (var deck in MIDImix.cfxUnits) {
        var unit = MIDImix.cfxUnits[deck];
        engine.setValue(unit, "group_" + deck + "_enable", 1);
        engine.setValue(unit, "enabled", 1);
        engine.setParameter(unit, "mix", 1);
        for (var n = 1; n <= MIDImix.cfxSlots; n++) {
            engine.setValue(MIDImix.cfxSlot(unit, n), "enabled", 1);
        }
        for (var from in MIDImix.cfxShiftedSlot) {
            engine.softTakeover(MIDImix.cfxSlot(unit, from), "parameter1", true);
            engine.softTakeover(MIDImix.cfxSlot(unit, MIDImix.cfxShiftedSlot[from]), "parameter1", true);
        }
    }
    for (var c = 1; c <= 4; c++) {
        engine.makeConnection("[Channel" + c + "]", "bpm", MIDImix.cfxTempo);
    }
    MIDImix.cfxTempo(engine.getValue("[Channel1]", "bpm"), "[Channel1]");
    MIDImix.cfxTempo(engine.getValue("[Channel2]", "bpm"), "[Channel2]");
};

// Keeps the timed effects in step with the deck's current BPM (speed faders included).
MIDImix.cfxTempo = function (bpm, deck) {
    var sideIdx = MIDImix.side.indexOf(deck);
    if (sideIdx < 0) { return; }   // a deck no side plays right now
    var unit = MIDImix.cfxUnitOfSide[sideIdx];
    var beatMs = bpm > 0 ? 60000 / bpm : 500;   // no track loaded: as if 120 BPM
    for (var slot in MIDImix.cfxTimed) {
        var ms = Math.max(10, Math.min(2000, beatMs * MIDImix.cfxTimed[slot]));
        engine.setValue(MIDImix.cfxSlot(unit, slot), "parameter2", ms);
    }
};

MIDImix.cfxKnob = function (channel, control, value, status, group) {
    if (MIDImix.shifted) {
        var m = group.match(/^(.*_Effect)(\d+)\]$/);
        if (m && MIDImix.cfxShiftedSlot[m[2]]) {
            group = m[1] + MIDImix.cfxShiftedSlot[m[2]] + "]";
        }
    }
    if (!engine.getValue(group, "enabled")) { engine.setValue(group, "enabled", 1); }
    engine.setParameter(group, "parameter1", value / 127);
};

// ---- MIXXXO phone app (MIDI channel 2) ------------------------------------------
// The MIXXXO app (~/.mixxx/mixxxo-android) is a MIDImix on a phone. Besides the
// MIDImix messages it uses a few of its own on MIDI channel 2, which a real
// MIDImix never sends and ignores when it gets them.
//
// From the app:
//   note 0x01 / 0x02   deck 1 beat size x2 / /2      note 0x03 / 0x04  same for deck 2
//   note 0x05 / 0x06   deck 1 nudge back / forward   note 0x07 / 0x08  same for deck 2
//                      (rate_temp_down / rate_temp_up while held, bound in the XML)
//   note 0x09          library Tab (= Mute 7 shifted)
//   note 0x0A          library open / close folder (= Mute 8 shifted)
//   note 0x0B          SYNC: track list focused, the app is told which track is selected
//   note 0x0C          ping, velocity = a number 1..127: answered at once with CC 0x46
//                      = the same number (the app measures the delay of the link)
//   note 0x0D / 0x0E   NEXT left / right: the track list selection moves one row
//                      down (shift: up), then that track is loaded into the deck
//   note 0x0F / 0x10   PLAY NEXT left / right: the same, then the deck plays it
//   note 0x11 / 0x12   left side deck 1 <-> 3 / right side deck 2 <-> 4
//   notes 0x05..0x08   nudge as above; with shift on: beat jump back / forward
//   CC 0x01 then 0x21  move the library selection by (MSB * 128 + LSB) - 8192 rows
//   CC 0x02 then 0x03  sort the track list: 0x02 = column ([Library],sort_column:
//                      1 artist, 2 title, 3 album, 5 year, 6 genre, 13 duration,
//                      15 BPM, 17 date added, 18 times played, 20 key, 23 position),
//                      0x03 = order (0 ascending, 1 descending) and sorts
//
// To the app (CC, status 0xB1). 14 bit values are sent MSB first (CC n), then
// LSB (CC n + 0x20); the LSB completes the value:
//   0x02 / 0x03            deck 1 / 2 play position, 0 .. 16383 = start .. end
//   0x0A / 0x0B            deck 1 / 2 BPM of the track x 10
//   0x0C / 0x0D            deck 1 / 2 beat size x 32 (1/32 .. 512)
//   0x0E                   the library selection moved by n rows: n + 8192 (14 bit);
//                          only moves of the track list (it wraps around at the ends)
//   0x1D + 0x3D            BPM x 10 of the selected track (14 bit), then
//   0x1A 0x1B 0x1C         its length in 1/100 s (21 bit, 0 = nothing selected):
//                          after SYNC and a little after every library move
//                          (found out with the preview deck, see appProbeStart)
//   0x0F / 0x10            deck 1 / 2 load counter (0..127, +1 for every track loaded)
//   0x12 / 0x13            deck 1 / 2 BPM now (speed faders included) x 10 (14 bit)
//   0x14 / 0x15            deck 1 / 2 beat phase in a bar of 4 beats, 0 .. 16383 (14 bit):
//                          (beats counted mod 4 + beat_distance) / 4
//   0x16 / 0x17            deck 1 / 2 loop on (1) / off (0)
//   0x18 / 0x19            deck 1 / 2 playing (1) / stopped (0)
//   0x40 0x41 0x42         deck 1 play position in ms, 21 bit (0x42 completes it),
//   0x43 0x44 0x45         deck 2: sent with every position change, before the phase
//   0x46                   answer to a ping (note 0x0C), the ping's number
//   0x47 / 0x48            the deck the left / right side plays: 1 or 3 / 2 or 4. All
//                          deck values here ("deck 1" / "deck 2") are of that deck.
//   0x49..0x4B, 0x4C..0x4E left side: loop start, loop end in ms (21 bit each; the
//   0x50..0x52, 0x53..0x55 right side      last CC completes it; end <= start: no loop)
//   0x04 0x05 0x06         deck 1 track length in 1/100 s, 21 bit: bits 14-20, 7-13, 0-6
//   0x07 0x08 0x09         the same for deck 2 (0x06 / 0x09 complete the value)
// Everything is sent when it changes and all of it again every 2 seconds, so an
// app that connects later catches up. The app finds the loaded track in the
// Mixxx database by its length and BPM.
MIDImix.app = { timer: 0, tick: 0, msb: 64, sent: {},
    loads: { "[Channel1]": 0, "[Channel2]": 0, "[Channel3]": 0, "[Channel4]": 0 },
    beats: { "[Channel1]": 0, "[Channel2]": 0, "[Channel3]": 0, "[Channel4]": 0 }, lastDist: {} };
MIDImix.appTickMs = 20;         // the shortest timer Mixxx allows
MIDImix.appResendTicks = 100;   // everything again every 100 x 20 ms = 2 s
MIDImix.appDecks = [
    { side: 0, deckNo: 0x47, loopStart: 0x49, loopEnd: 0x4C, playLed: 0x03, posMs: 0x40, pos: 0x02, bpm: 0x0A, size: 0x0C, load: 0x0F, len: 0x04, now: 0x12, phase: 0x14, loop: 0x16, play: 0x18 },
    { side: 1, deckNo: 0x48, loopStart: 0x50, loopEnd: 0x53, playLed: 0x12, posMs: 0x43, pos: 0x03, bpm: 0x0B, size: 0x0D, load: 0x10, len: 0x07, now: 0x13, phase: 0x15, loop: 0x17, play: 0x19 }
];
// [Library],focused_widget value of the track list. MoveVertical only moves the
// track list when it has the focus (and the Mixxx window is the active window:
// Mixxx turns the moves into key presses). The list wraps around at both ends.
MIDImix.focusTrackList = 3;


MIDImix.appCc = function (cc, value) {
    midi.sendShortMsg(0xB1, cc, value & 0x7F);
};

MIDImix.appSend14 = function (cc, value) {
    value = Math.max(0, Math.min(16383, Math.round(value)));
    MIDImix.appCc(cc, value >> 7);
    MIDImix.appCc(cc + 0x20, value);
};

MIDImix.appLibraryMoved = function (n) {
    if (engine.getValue("[Library]", "focused_widget") !== MIDImix.focusTrackList) { return; }
    MIDImix.appSend14(0x0E, n + 8192);
    // a little after the last move, tell the app which track is really selected
    MIDImix.app.probeAt = MIDImix.app.tick + MIDImix.appProbeDelayTicks;
};

// ---- Which track is selected? -------------------------------------------------
// A mapping cannot read the library, so the selected track is loaded into the
// preview deck (silent, nothing plays) and its length and BPM go to the app,
// which finds the track in its list: the app's list then shows exactly what
// Mixxx has selected, whatever happened in Mixxx meanwhile (mouse, search ...).
// Steps: eject the preview deck, wait until it is empty, LoadSelectedTrack, wait
// until it is loaded, send. Nothing selected (or timeout): length 0 is sent.
// To the app: CC 0x1D + 0x3D BPM x 10 of the selected track (14 bit), then
// CC 0x1A 0x1B 0x1C its length in 1/100 s (21 bit, 0x1C completes it, 0 = none).
MIDImix.appPreview = "[PreviewDeck1]";
MIDImix.appProbeDelayTicks = 12;   // 12 x 20 ms after the last move
MIDImix.appProbeTimeoutTicks = 100;

MIDImix.appProbeStart = function () {
    var g = MIDImix.appPreview;
    if (engine.getValue(g, "play")) {   // someone is listening to the preview deck: leave it alone
        MIDImix.app.probe = null;
        return;
    }
    engine.setValue(g, "eject", 1);
    engine.setValue(g, "eject", 0);
    MIDImix.app.probe = { step: "eject", since: MIDImix.app.tick };
};

MIDImix.appProbeSend = function (lenCs, bpm10) {
    MIDImix.appSend14(0x1D, bpm10);
    MIDImix.appCc(0x1A, lenCs >> 14);
    MIDImix.appCc(0x1B, lenCs >> 7);
    MIDImix.appCc(0x1C, lenCs);
};

MIDImix.appProbeTick = function () {
    var app = MIDImix.app, g = MIDImix.appPreview;
    if (app.probeAt !== undefined && app.tick >= app.probeAt) {
        delete app.probeAt;
        MIDImix.appProbeStart();
    }
    var p = app.probe;
    if (!p) { return; }
    var waited = app.tick - p.since;
    if (p.step === "eject") {
        if (engine.getValue(g, "track_loaded") === 0 || waited > 10) {
            engine.setValue(g, "LoadSelectedTrack", 1);
            engine.setValue(g, "LoadSelectedTrack", 0);
            app.probe = { step: "load", since: app.tick };
        }
    } else if (engine.getValue(g, "track_loaded") > 0 && engine.getValue(g, "duration") > 0) {
        app.probe = null;
        MIDImix.appProbeSend(Math.min(2097151, Math.round(engine.getValue(g, "duration") * 100)),
                Math.round(engine.getValue(g, "file_bpm") * 10));
    } else if (waited > MIDImix.appProbeTimeoutTicks) {
        app.probe = null;
        MIDImix.appProbeSend(0, 0);   // nothing selected (or not a track list)
    }
};

// SYNC from the app: the track list gets the focus, then the app is told which
// track is selected (the app moves its list there).
MIDImix.appSync = function (channel, control, value, status, group) {
    if (!MIDImix.isPress(status, value)) { return; }
    if (engine.getValue("[Library]", "focused_widget") !== MIDImix.focusTrackList) {
        engine.setValue("[Library]", "focused_widget", MIDImix.focusTrackList);
    }
    MIDImix.appProbeStart();
};

MIDImix.appBeatSize = function (channel, control, value, status, group) {
    if (!MIDImix.isPress(status, value)) { return; }
    MIDImix.beatSizeChange(MIDImix.side[control <= 0x02 ? 0 : 1], control % 2 ? 2 : 0.5);
};

MIDImix.appTab = function (channel, control, value, status, group) {
    if (MIDImix.isPress(status, value)) { MIDImix.libraryTab(); }
};

MIDImix.appFolder = function (channel, control, value, status, group) {
    if (MIDImix.isPress(status, value)) { MIDImix.libraryFolder(); }
};

MIDImix.appSortColumn = function (channel, control, value, status, group) {
    MIDImix.app.sortColumn = value;
};

// sort_column_toggle with another column sorts by it (ascending); writing
// sort_column itself would also flip the order. Then the order is set.
MIDImix.appSortOrder = function (channel, control, value, status, group) {
    var col = MIDImix.app.sortColumn;
    if (!col) { return; }
    if (engine.getValue("[Library]", "sort_column") !== col) {
        engine.setValue("[Library]", "sort_column_toggle", col);
    }
    if (engine.getValue("[Library]", "sort_order") !== (value ? 1 : 0)) {
        engine.setValue("[Library]", "sort_order", value ? 1 : 0);
    }
};

MIDImix.appMoveMsb = function (channel, control, value, status, group) {
    MIDImix.app.msb = value;
};

MIDImix.appMove = function (channel, control, value, status, group) {
    var n = MIDImix.app.msb * 128 + value - 8192;
    MIDImix.app.msb = 64;
    if (n === 0) { return; }
    // a tap on a list row: the track list must have the focus
    if (engine.getValue("[Library]", "focused_widget") !== MIDImix.focusTrackList) {
        engine.setValue("[Library]", "focused_widget", MIDImix.focusTrackList);
    }
    MIDImix.libraryMove(n);
};

// Ping from the app: answered at once with the same number (CC 0x46).
MIDImix.appPing = function (channel, control, value, status, group) {
    if ((status & 0xF0) === 0x90 && value > 0) { MIDImix.appCc(0x46, value); }
};

// LOAD NEXT from the app (note 0x0D deck 1, 0x0E deck 2): next row of the track
// list, then load it a few ticks later (once Mixxx has moved the selection).
MIDImix.appLoadNextTicks = 4;
MIDImix.appPlayNextTimeoutTicks = 250;   // 5 s for the track to load, then PLAY NEXT gives up
MIDImix.appLoadNext = function (channel, control, value, status, group) {
    if (!MIDImix.isPress(status, value)) { return; }
    if (engine.getValue("[Library]", "focused_widget") !== MIDImix.focusTrackList) {
        engine.setValue("[Library]", "focused_widget", MIDImix.focusTrackList);
    }
    MIDImix.libraryMove(MIDImix.shifted ? -1 : 1);
    var deck = MIDImix.side[control === 0x0D || control === 0x0F ? 0 : 1];
    MIDImix.app.loadNext = { group: deck, play: control >= 0x0F,
        at: MIDImix.app.tick + MIDImix.appLoadNextTicks };
};

// Left side deck 1 <-> 3, right side deck 2 <-> 4 (app notes 0x11 / 0x12)
MIDImix.appSwitchDeck = function (channel, control, value, status, group) {
    if (!MIDImix.isPress(status, value)) { return; }
    var i = control === 0x11 ? 0 : 1;
    var pair = MIDImix.sideDecks[i];
    var old = MIDImix.side[i], now = old === pair[0] ? pair[1] : pair[0];
    MIDImix.side[i] = now;
    // the side's effect units follow it
    var units = [MIDImix.fxUnitOfSide[i], MIDImix.cfxUnitOfSide[i]];
    for (var u = 0; u < units.length; u++) {
        engine.setValue(units[u], "group_" + now + "_enable", 1);
        engine.setValue(units[u], "group_" + old + "_enable", 0);
    }
    MIDImix.cfxTempo(engine.getValue(now, "bpm"), now);
    delete MIDImix.app.sent[now];   // everything about the new deck to the app
    MIDImix.app.sentSide = null;
    MIDImix.loopLedState = {};
};

// Nudge from the app (notes 0x05..0x08, held = slower / faster); with shift on
// they jump back / forward by the beat size instead.
MIDImix.appNudgeHeld = {};
MIDImix.appNudge = function (channel, control, value, status, group) {
    var deck = MIDImix.side[control <= 0x06 ? 0 : 1];
    var forward = control % 2 === 0;
    if (MIDImix.isPress(status, value)) {
        var key = MIDImix.shifted ? (forward ? "beatjump_forward" : "beatjump_backward")
            : (forward ? "rate_temp_up" : "rate_temp_down");
        MIDImix.appNudgeHeld[control] = { deck: deck, key: key };
        engine.setValue(deck, key, 1);
        if (MIDImix.shifted) { engine.setValue(deck, key, 0); }
    } else {
        var h = MIDImix.appNudgeHeld[control];
        if (h) { engine.setValue(h.deck, h.key, 0); delete MIDImix.appNudgeHeld[control]; }
    }
};

// Plain controls that the XML used to bind straight to [Channel1] / [Channel2]:
// done here so they follow the sides. key per "status midino".
MIDImix.directKeys = {};
MIDImix.directKeys["80 4"] = "loop_in";
MIDImix.directKeys["80 6"] = "beatjump_backward";
MIDImix.directKeys["80 7"] = "loop_out";
MIDImix.directKeys["80 9"] = "beatjump_forward";
MIDImix.directKeys["80 a"] = "loop_in";
MIDImix.directKeys["80 c"] = "beatjump_backward";
MIDImix.directKeys["80 d"] = "loop_out";
MIDImix.directKeys["80 f"] = "beatjump_forward";
MIDImix.directKeys["90 12"] = "play";
MIDImix.directKeys["90 15"] = "LoadSelectedTrack";
MIDImix.directKeys["90 18"] = "LoadSelectedTrack";
MIDImix.directKeys["90 3"] = "play";
MIDImix.directKeys["90 4"] = "loop_in";
MIDImix.directKeys["90 6"] = "beatjump_backward";
MIDImix.directKeys["90 7"] = "loop_out";
MIDImix.directKeys["90 9"] = "beatjump_forward";
MIDImix.directKeys["90 a"] = "loop_in";
MIDImix.directKeys["90 c"] = "beatjump_backward";
MIDImix.directKeys["90 d"] = "loop_out";
MIDImix.directKeys["90 f"] = "beatjump_forward";
MIDImix.directKeys["b0 10"] = "pregain";
MIDImix.directKeys["b0 13"] = "volume";
MIDImix.directKeys["b0 32"] = "pregain";
MIDImix.directKeys["b0 35"] = "volume";
MIDImix.direct = function (channel, control, value, status, group) {
    var key = MIDImix.directKeys[(status & 0xF0).toString(16) + " " + control.toString(16)];
    if (!key) { return; }
    var deck = MIDImix.deckGroup(group);
    var type = status & 0xF0;
    if (type === 0xB0) {
        engine.setParameter(deck, key, key === "volume" ? value / 127 : MIDImix.knobCentered(value));
        return;
    }
    var pressed = type === 0x90 && value > 0;
    if (key === "play") {
        if (pressed) { engine.setValue(deck, "play", engine.getValue(deck, "play") ? 0 : 1); }
    } else if (key === "LoadSelectedTrack") {
        if (pressed) { engine.setValue(deck, key, 1); engine.setValue(deck, key, 0); }
    } else {
        engine.setValue(deck, key, pressed ? 1 : 0);
    }
};

MIDImix.appTick = function () {
    var all = MIDImix.app.tick++ % MIDImix.appResendTicks === 0;
    var ln = MIDImix.app.loadNext;
    if (ln && MIDImix.app.tick >= ln.at) {
        MIDImix.app.loadNext = null;
        if (ln.play) {
            MIDImix.app.playNext = { group: ln.group, loads: MIDImix.app.loads[ln.group],
                until: MIDImix.app.tick + MIDImix.appPlayNextTimeoutTicks };
        }
        engine.setValue(ln.group, "LoadSelectedTrack", 1);
        engine.setValue(ln.group, "LoadSelectedTrack", 0);
    }
    var pn = MIDImix.app.playNext;
    if (pn) {
        if (MIDImix.app.loads[pn.group] !== pn.loads && engine.getValue(pn.group, "track_loaded") > 0
                && engine.getValue(pn.group, "duration") > 0) {
            MIDImix.app.playNext = null;
            engine.setValue(pn.group, "play", 1);
        } else if (MIDImix.app.tick > pn.until) {
            MIDImix.app.playNext = null;   // not loaded (e.g. Mixxx does not load into a playing deck)
        }
    }
    MIDImix.appProbeTick();
    for (var i = 0; i < MIDImix.appDecks.length; i++) {
        var d = MIDImix.appDecks[i];
        d.group = MIDImix.side[d.side];
        var loaded = engine.getValue(d.group, "track_loaded") > 0;
        // beats counted from the beat_distance wrapping round (backwards too); mod 4 = place in a bar
        var dist = loaded ? engine.getValue(d.group, "beat_distance") : 0;
        var lastDist = MIDImix.app.lastDist[d.group];
        if (lastDist === undefined) {
            lastDist = dist;   // first reading: nothing to count yet
        }
        if (dist < lastDist - 0.5) {
            MIDImix.app.beats[d.group]++;
        } else if (dist > lastDist + 0.5) {
            MIDImix.app.beats[d.group]--;
        }
        MIDImix.app.lastDist[d.group] = dist;
        var beat = ((MIDImix.app.beats[d.group] % 4) + 4) % 4;
        var vals = {
            pos: loaded ? Math.round(engine.getValue(d.group, "playposition") * 16383) : 0,
            posMs: loaded ? Math.round(engine.getValue(d.group, "playposition") * engine.getValue(d.group, "duration") * 1000) : 0,
            now: loaded ? Math.round(engine.getValue(d.group, "bpm") * 10) : 0,
            phase: Math.round((beat + dist) / 4 * 16383) % 16384,
            loop: engine.getValue(d.group, "loop_enabled") ? 1 : 0,
            play: loaded && engine.getValue(d.group, "play") ? 1 : 0,
            bpm: loaded ? Math.round(engine.getValue(d.group, "file_bpm") * 10) : 0,
            size: Math.round(engine.getValue(d.group, "beatloop_size") * 32),
            load: MIDImix.app.loads[d.group] & 0x7F,
            len: loaded ? Math.min(2097151, Math.round(engine.getValue(d.group, "duration") * 100)) : 0,
            deckNo: Number(d.group.charAt(8)),
            loopStart: -1,
            loopEnd: -1
        };
        var sr = engine.getValue(d.group, "track_samplerate");
        if (loaded && sr > 0) {
            var ls = engine.getValue(d.group, "loop_start_position"), le = engine.getValue(d.group, "loop_end_position");
            if (ls >= 0 && le > ls) {
                vals.loopStart = Math.round(ls / (2 * sr) * 1000);
                vals.loopEnd = Math.round(le / (2 * sr) * 1000);
            }
        }
        var last = MIDImix.app.sent[d.group] || {};
        if (all || vals.deckNo !== last.deckNo || MIDImix.app.sentSide !== MIDImix.side.join()) {
            MIDImix.appCc(d.deckNo, vals.deckNo);
        }
        if (all || vals.play !== last.play) { MIDImix.setLed(d.playLed, vals.play); }
        if (all || vals.loopStart !== last.loopStart || vals.loopEnd !== last.loopEnd) {
            var s0 = Math.max(0, Math.min(2097151, vals.loopStart)), e0 = Math.max(0, Math.min(2097151, vals.loopEnd));
            MIDImix.appCc(d.loopStart, s0 >> 14);
            MIDImix.appCc(d.loopStart + 1, s0 >> 7);
            MIDImix.appCc(d.loopStart + 2, s0);
            MIDImix.appCc(d.loopEnd, e0 >> 14);
            MIDImix.appCc(d.loopEnd + 1, e0 >> 7);
            MIDImix.appCc(d.loopEnd + 2, e0);
        }
        if (all || vals.pos !== last.pos) { MIDImix.appSend14(d.pos, Math.max(0, vals.pos)); }
        if (all || vals.posMs !== last.posMs) {
            var ms = Math.max(0, Math.min(2097151, vals.posMs));
            MIDImix.appCc(d.posMs, ms >> 14);
            MIDImix.appCc(d.posMs + 1, ms >> 7);
            MIDImix.appCc(d.posMs + 2, ms);
        }
        if (all || vals.size !== last.size) { MIDImix.appSend14(d.size, vals.size); }
        if (all || vals.now !== last.now) { MIDImix.appSend14(d.now, vals.now); }
        if (all || vals.phase !== last.phase) { MIDImix.appSend14(d.phase, vals.phase); }
        if (all || vals.loop !== last.loop) { MIDImix.appCc(d.loop, vals.loop); }
        if (all || vals.play !== last.play) { MIDImix.appCc(d.play, vals.play); }
        // load counter and BPM first: the track length completes a track change
        if (all || vals.load !== last.load || vals.bpm !== last.bpm || vals.len !== last.len) {
            MIDImix.appCc(d.load, vals.load);
            MIDImix.appSend14(d.bpm, vals.bpm);
            MIDImix.appCc(d.len, vals.len >> 14);
            MIDImix.appCc(d.len + 1, vals.len >> 7);
            MIDImix.appCc(d.len + 2, vals.len);
        }
        MIDImix.app.sent[d.group] = vals;
    }
    MIDImix.app.sentSide = MIDImix.side.join();
};

MIDImix.appTrackLoaded = function (value, group) {
    if (value > 0) {
        MIDImix.app.loads[group]++;
        MIDImix.app.beats[group] = 0;
        delete MIDImix.app.lastDist[group];
    }
};

MIDImix.appStart = function () {
    MIDImix.appStop();
    MIDImix.app.tick = 0;
    MIDImix.app.sent = {};
    for (var c = 1; c <= 4; c++) {
        engine.makeConnection("[Channel" + c + "]", "track_loaded", MIDImix.appTrackLoaded);
    }
    MIDImix.app.timer = engine.beginTimer(MIDImix.appTickMs, MIDImix.appTick);
};

MIDImix.appStop = function () {
    if (MIDImix.app.timer) { engine.stopTimer(MIDImix.app.timer); MIDImix.app.timer = 0; }
};

// ---- Deck sides for the script bindings (see MIDImix.side at the top) ----
MIDImix.loopToggle = MIDImix.onSide(MIDImix.loopToggle);
MIDImix.rateHard = MIDImix.onSide(MIDImix.rateHard);
MIDImix.rateSoft = MIDImix.onSide(MIDImix.rateSoft);
MIDImix.filterLeft = MIDImix.onSide(MIDImix.filterLeft);
MIDImix.filterRight = MIDImix.onSide(MIDImix.filterRight);
MIDImix.eqHigh = MIDImix.onSide(MIDImix.eqHigh);
MIDImix.eqMid = MIDImix.onSide(MIDImix.eqMid);
MIDImix.eqLow = MIDImix.onSide(MIDImix.eqLow);
