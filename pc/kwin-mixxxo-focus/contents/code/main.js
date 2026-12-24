// MIXXXO: library moves from the phone (Mixxx's MoveVertical etc.) only work
// while the Mixxx window has the keyboard focus. mixxxo-library triggers these
// shortcuts (through kglobalaccel, no keys need to be bound):
//   "MIXXXO Focus Mixxx"  remembers the active window and activates Mixxx
//   "MIXXXO Give Back"    activates the remembered window again, if Mixxx is
//                         still the active window (nobody clicked elsewhere)
var previous = null;
var ours = null;

function isMixxx(w) {
    return w && w.normalWindow && String(w.resourceClass).toLowerCase().indexOf("mixxx") >= 0;
}

function mixxxWindow() {
    var list = workspace.windowList();
    for (var i = 0; i < list.length; i++) {
        if (isMixxx(list[i]) && !list[i].minimized) { return list[i]; }
    }
    for (var j = 0; j < list.length; j++) {
        if (isMixxx(list[j])) { return list[j]; }
    }
    return null;
}

registerShortcut("MIXXXO Focus Mixxx", "MIXXXO: give Mixxx the focus", "", function () {
    var active = workspace.activeWindow;
    if (isMixxx(active)) { return; }
    var m = mixxxWindow();
    if (!m) { return; }
    previous = active;
    ours = m;
    workspace.activeWindow = m;
});

registerShortcut("MIXXXO Give Back", "MIXXXO: focus back to the window before", "", function () {
    if (previous && ours && workspace.activeWindow === ours && workspace.windowList().indexOf(previous) >= 0) {
        workspace.activeWindow = previous;
    }
    previous = null;
    ours = null;
});
