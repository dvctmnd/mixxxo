package app.mixxxo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.media.midi.MidiDeviceInfo;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.util.List;

/*
 * MIXXXO - an AKAI MIDImix with the NEUNEUNEUNEU layout on an Android phone or
 * tablet. Connected to the PC with Android's USB MIDI mode it is a MIDI
 * controller for Mixxx, sending exactly what a real MIDImix sends. Over Wi-Fi
 * it also shows the Mixxx library and the waveforms of the loaded tracks.
 * Written by Claudinho (Claude Code).
 */
public final class MainActivity extends Activity
        implements MidiLink.Listener, NetLink.Listener, MixxxoView.Callbacks, LibraryClient.Listener {

    private static final String PREF_LAYER = "page";   // MIX / FX / LIB / BOTH (the old "layer" had 3 pages)
    private static final String PREF_PORTRAIT = "portrait";
    private static final String PREF_SORT = "sort";             // index into SORTS, 0 = Mixxx's own
    private static final String PREF_DESC = "desc";
    private static final String PREF_AUTO_DELAY = "autoDelay";   // the screen shows the beats as late as you hear them
    private static final String PREF_TRIM = "delayTrim";         // fine-tuning of that, ms

    // the sorts of the settings menu: name, mixxxo-library column, Mixxx [Library],sort_column
    private static final String[] SORT_NAMES = {"Mixxx's own sort", "Artist", "Title", "Album", "Year", "Genre",
            "Duration", "BPM", "Key", "Date added", "Times played", "Playlist position"};
    private static final String[] SORT_KEYS = {null, "artist", "title", "album", "year", "genre",
            "duration", "bpm", "key", "datetime_added", "timesplayed", "position"};
    private static final int[] SORT_COLUMNS = {0, 1, 2, 3, 5, 6, 13, 15, 20, 17, 18, 23};

    private MixerModel model;
    private MixxxoView view;
    private MidiLink midi;
    private NetLink net;
    private LibraryClient library;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private int usbState = MidiLink.STATE_NONE;
    private String usbName;
    private boolean netConnected;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            // the whole screen, also beside a camera cut-out
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        // USB when it is connected, otherwise Wi-Fi (never both, Mixxx would get everything twice)
        model = new MixerModel((s, a, b) -> {
            if (usbState == MidiLink.STATE_CONNECTED && midi != null) {
                midi.send(s, a, b);
            } else if (net != null) {
                net.send(s, a, b);
            }
        });
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        model.setLayer(prefs.getInt(PREF_LAYER, MixerModel.LAYER_MIX));
        applyOrientation(prefs.getBoolean(PREF_PORTRAIT, false));
        int sort = Math.max(0, Math.min(SORT_KEYS.length - 1, prefs.getInt(PREF_SORT, 0)));
        model.sortColumn = SORT_COLUMNS[sort];
        model.sortDesc = prefs.getBoolean(PREF_DESC, false);
        view = new MixxxoView(this, model, this);
        model.searchAction = this::showSearch;
        model.plAction = (id, name) -> {
            library.setQuery(libraryQuery());   // the playlist's tracks (or all tracks again)
            if (id >= 0) {
                android.widget.Toast.makeText(this, "Open \"" + name + "\" in Mixxx too, then tap SYNC",
                        android.widget.Toast.LENGTH_LONG).show();
            }
        };
        model.plRefreshAction = this::refreshPlaylists;
        model.autoDelay = prefs.getBoolean(PREF_AUTO_DELAY, false);
        model.trimMs = prefs.getInt(PREF_TRIM, 0);
        model.autoDelayAction = () -> getPreferences(MODE_PRIVATE).edit()
                .putBoolean(PREF_AUTO_DELAY, model.autoDelay).apply();
        setContentView(view);
        midi = new MidiLink(this, this);
        net = new NetLink(Build.MODEL, this);
        net.start();
        library = new LibraryClient(net, this);
        model.libOut = this::sendLibrary;
        library.setQuery(libraryQuery());
        library.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        // Wi-Fi without power saving while MIXXXO is open: no packets held back
        if (wifiLock == null) {
            android.net.wifi.WifiManager wm =
                    (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) {
                @SuppressWarnings("deprecation")
                int mode = Build.VERSION.SDK_INT >= 29 ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                wifiLock = wm.createWifiLock(mode, "mixxxo:low-latency");
                wifiLock.setReferenceCounted(false);
            }
        }
        if (wifiLock != null) {
            wifiLock.acquire();
        }
        mainHandler.removeCallbacks(pinger);
        mainHandler.post(pinger);
    }

    /** Once a second a ping to Mixxx: measures the delay of the link (for AUTO DELAY). */
    private final Runnable pinger = new Runnable() {
        @Override
        public void run() {
            model.ping();
            mainHandler.postDelayed(this, 1000);
            if (model.autoDelay) {
                view.invalidate();   // the delay on the button
            }
        }
    };

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(pinger);
        if (wifiLock != null) {
            wifiLock.release();
        }
        // no button may stay held in Mixxx while the app is in the background
        model.releaseAll();
        view.invalidate();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        library.stop();
        net.stop();
        midi.shutdown();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    // ---- MidiLink.Listener ----

    @Override
    public void onMidiState(int state, String deviceName) {
        usbState = state;
        usbName = deviceName;
        showConnection();
    }

    @Override
    public void onMidiIn(int[] msgs, int count) {
        midiBlock(msgs, count);
    }

    /** A block of MIDI from Mixxx (USB or Wi-Fi), on the UI thread: one redraw for all of it. */
    private void midiBlock(int[] msgs, int count) {
        for (int i = 0; i < count; i++) {
            int m = msgs[i];
            model.midiIn(m >> 16 & 0xFF, m >> 8 & 0x7F, m & 0x7F);
        }
        checkWaves();
        view.postInvalidateOnAnimation();
    }

    // ---- NetLink.Listener (called from background threads) ----

    @Override
    public void onNetState(boolean connected, String pcName) {
        runOnUiThread(() -> {
            netConnected = connected;
            showConnection();
        });
    }

    @Override
    public void onNetMidiIn(int[] msgs, int count) {
        runOnUiThread(() -> midiBlock(msgs, count));
    }

    private void showConnection() {
        if (view == null) {
            return;
        }
        if (usbState == MidiLink.STATE_CONNECTED) {
            view.setMidiState(MidiLink.STATE_CONNECTED, usbName);
        } else if (netConnected) {
            view.setMidiState(MidiLink.STATE_CONNECTED, "WIFI");
        } else {
            view.setMidiState(usbState, null);
        }
    }

    // ---- LibraryClient.Listener (called from background threads) ----

    @Override
    public void onLibraryStatus(String status) {
        runOnUiThread(() -> {
            model.library.status = status;
            if (status.isEmpty() && model.playlists == null) {
                refreshPlaylists();   // the PC is reachable now
            }
            view.invalidate();
        });
    }

    @Override
    public void onAllTracks(Library fresh) {
        runOnUiThread(() -> {
            model.allUpdated(fresh);
            checkWaves();
            view.invalidate();
        });
    }

    @Override
    public void onTracks(Library fresh) {
        runOnUiThread(() -> {
            model.libraryUpdated(fresh);
            checkWaves();
            view.invalidate();
        });
    }

    @Override
    public void onWave(int trackId, byte[] wave, boolean missing, boolean failed) {
        runOnUiThread(() -> {
            for (MixerModel.Deck d : model.decks) {
                if (d.waveId != trackId) {
                    continue;
                }
                if (failed) {
                    d.waveId = -1;   // ask again with the next update from Mixxx
                } else {
                    d.wave = wave;
                    d.waveMissing = missing;
                    // not analysed yet: Mixxx analyses a track when it is loaded, ask again soon
                    d.waveRetryAt = missing ? System.currentTimeMillis() + 3000 : 0;
                }
            }
            view.invalidate();
        });
    }

    @Override
    public void onWaveFull(int trackId, byte[] wave, double rate, boolean missing, boolean failed) {
        runOnUiThread(() -> {
            for (MixerModel.Deck d : model.decks) {
                if (d.waveFullId != trackId) {
                    continue;
                }
                if (failed) {
                    d.waveFullId = -1;   // ask again with the next update from Mixxx
                } else {
                    d.waveFull = wave;
                    d.waveFullRate = rate;
                    d.waveFullMissing = missing;
                    d.waveFullRetryAt = missing ? System.currentTimeMillis() + 3000 : 0;
                }
            }
            view.invalidate();
        });
    }

    @Override
    public void onCover(int trackId, byte[] jpeg) {
        android.graphics.Bitmap b = jpeg == null ? null
                : android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        runOnUiThread(() -> {
            coverAsked.remove(trackId);
            view.setCover(trackId, b);
        });
    }

    @Override
    public void onAudioLatency(int ms) {
        runOnUiThread(() -> {
            if (model.audioLatencyMs != ms) {
                model.audioLatencyMs = ms;
                view.invalidate();
            }
        });
    }

    /** Asks the PC for the waveform of a newly loaded track. */
    private void checkWaves() {
        long now = System.currentTimeMillis();
        for (MixerModel.Deck d : model.decks) {
            if (d.trackId >= 0 && d.waveId != d.trackId) {
                d.waveId = d.trackId;
                d.wave = null;
                d.waveMissing = false;
                library.wantWave(d.trackId);
            } else if (d.trackId >= 0 && d.wave == null && d.waveMissing && d.waveRetryAt > 0 && now >= d.waveRetryAt) {
                d.waveRetryAt = 0;   // one request at a time
                library.wantWave(d.trackId);
            }
            if (d.trackId >= 0 && d.waveFullId != d.trackId) {
                d.waveFullId = d.trackId;
                d.waveFull = null;
                d.waveFullMissing = false;
                library.wantWaveFull(d.trackId);
            } else if (d.trackId >= 0 && d.waveFull == null && d.waveFullMissing && d.waveFullRetryAt > 0
                    && now >= d.waveFullRetryAt) {
                d.waveFullRetryAt = 0;
                library.wantWaveFull(d.trackId);
            }
            if (d.trackId >= 0 && !view.hasCover(d.trackId) && coverAsked.add(d.trackId)) {
                library.wantCover(d.trackId);
            }
        }
    }

    /** Covers asked for (each once). */
    private final java.util.Set<Integer> coverAsked = new java.util.HashSet<>();

    // ---- library commands: Mixxx's window gets the focus first ----

    /** Library MIDI waiting for the PC to focus Mixxx (status, data1, data2 each). */
    private final java.util.ArrayDeque<int[]> libQueue = new java.util.ArrayDeque<>();
    private boolean focusAsking;
    private long focusOkUntil, focusPingAt;
    /** After a focus request, library commands go straight out for this long. */
    private static final long FOCUS_OK_MS = 1500, FOCUS_PING_MS = 1000;

    private void sendLibrary(int s, int a, int b) {
        long now = android.os.SystemClock.uptimeMillis();
        if (!focusAsking && now < focusOkUntil) {
            model.sendRaw(s, a, b);
            focusOkUntil = now + FOCUS_OK_MS;
            if (now >= focusPingAt) {   // keep Mixxx focused while scrolling (it is given back after a quiet while)
                focusPingAt = now + FOCUS_PING_MS;
                library.focusMixxx(() -> { });
            }
            return;
        }
        libQueue.add(new int[]{s, a, b});
        if (focusAsking) {
            return;
        }
        focusAsking = true;
        library.focusMixxx(() -> mainHandler.post(() -> {
            focusAsking = false;
            long t = android.os.SystemClock.uptimeMillis();
            focusOkUntil = t + FOCUS_OK_MS;
            focusPingAt = t + FOCUS_PING_MS;
            while (!libQueue.isEmpty()) {
                int[] m = libQueue.poll();
                model.sendRaw(m[0], m[1], m[2]);
            }
        }));
    }

    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    // ---- library search (SEARCH on the LIB page) ----

    private void showSearch() {
        model.releaseAll();
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setHint("artist, title ...");
        input.setText(model.library.filter);
        input.setSelection(input.getText().length());
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Search the library")
                .setMessage("Only matching tracks are shown. Tap one: Mixxx's selection moves there "
                        + "(LOAD then loads it).")
                .setView(input)
                .setPositiveButton("Search", (d, w) -> applySearch(input.getText().toString()))
                .setNeutralButton("Show all", (d, w) -> applySearch(""))
                .setNegativeButton("Cancel", null)
                .create();
        input.setOnEditorActionListener((v, actionId, event) -> {
            applySearch(input.getText().toString());
            dialog.dismiss();
            return true;
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        input.requestFocus();
    }

    private void applySearch(String q) {
        model.library.setFilter(q);
        view.invalidate();
    }

    // ---- settings menu (the MIXXXO logo) ----

    private void applyOrientation(boolean portrait) {
        // fixed: turning the phone changes nothing
        setRequestedOrientation(portrait ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    }

    /** The /tracks query for the chosen list and sort. */
    private String libraryQuery() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        int list = model.plId;
        int sort = Math.max(0, Math.min(SORT_KEYS.length - 1, prefs.getInt(PREF_SORT, 0)));
        StringBuilder q = new StringBuilder();
        if (list >= 0) {
            q.append("playlist=").append(list);
        }
        if (SORT_KEYS[sort] != null) {
            q.append(q.length() > 0 ? "&" : "").append("sort=").append(SORT_KEYS[sort])
                    .append("&desc=").append(prefs.getBoolean(PREF_DESC, false) ? 1 : 0);
        }
        return q.toString();
    }

    @Override
    public void onSettings() {
        model.releaseAll();
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        boolean portrait = prefs.getBoolean(PREF_PORTRAIT, false);
        int sort = Math.max(0, Math.min(SORT_KEYS.length - 1, prefs.getInt(PREF_SORT, 0)));
        boolean desc = prefs.getBoolean(PREF_DESC, false);
        String[] items = {
            "Screen: " + (portrait ? "portrait" : "landscape") + "   (tap: " + (portrait ? "landscape" : "portrait") + ")",
            "Sort by: " + SORT_NAMES[sort],
            "Order: " + (desc ? "descending (Z-A, high-low)" : "ascending (A-Z, low-high)") + "   (tap: turn round)",
            "Auto delay: " + (model.autoDelay ? "on" : "off") + "   (tap: " + (model.autoDelay ? "off" : "on") + ")",
            "Delay fine-tuning: " + (model.trimMs > 0 ? "+" : "") + model.trimMs + " ms   " + delayInfo(),
        };
        new AlertDialog.Builder(this)
                .setTitle("MIXXXO settings")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        prefs.edit().putBoolean(PREF_PORTRAIT, !portrait).apply();
                        applyOrientation(!portrait);
                    } else if (which == 1) {
                        pickSort();
                    } else if (which == 3) {
                        model.autoDelay = !model.autoDelay;
                        model.autoDelayAction.run();
                        view.invalidate();
                    } else if (which == 4) {
                        pickTrim();
                    } else {
                        prefs.edit().putBoolean(PREF_DESC, !desc).apply();
                        sortChanged();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** What AUTO DELAY is made of, for the settings. */
    private String delayInfo() {
        return "(link " + (model.rttMs >= 0 ? model.rttMs / 2 + " ms" : "?") + ", PC audio "
                + (model.audioLatencyMs >= 0 ? model.audioLatencyMs + " ms" : "?") + ")";
    }

    private void pickTrim() {
        final int[] values = new int[21];
        String[] names = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = (i - 10) * 10;
            names[i] = (values[i] > 0 ? "+" : "") + values[i] + " ms"
                    + (values[i] > 0 ? "  (beats shown earlier)" : values[i] < 0 ? "  (beats shown later)" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Delay fine-tuning (by ear, with AUTO DELAY on)")
                .setItems(names, (d, which) -> {
                    model.trimMs = values[which];
                    getPreferences(MODE_PRIVATE).edit().putInt(PREF_TRIM, values[which]).apply();
                    view.invalidate();
                })
                .show();
    }

    private void pickSort() {
        new AlertDialog.Builder(this)
                .setTitle("Sort the library by")
                .setItems(SORT_NAMES, (d, which) -> {
                    getPreferences(MODE_PRIVATE).edit().putInt(PREF_SORT, which).apply();
                    sortChanged();
                })
                .show();
    }

    /** New sort: Mixxx sorts its list the same way (keeps its selection), the phone fetches the list again. */
    private void sortChanged() {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        int sort = Math.max(0, Math.min(SORT_KEYS.length - 1, prefs.getInt(PREF_SORT, 0)));
        model.sortColumn = SORT_COLUMNS[sort];
        model.sortDesc = prefs.getBoolean(PREF_DESC, false);
        model.sendSort();
        library.setQuery(libraryQuery());
    }

    /** Asks the PC for the playlists (the LIB page shows them). */
    private void refreshPlaylists() {
        library.fetchPlaylists(lines -> runOnUiThread(() -> {
            model.setPlaylists(lines);
            view.invalidate();
        }));
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---- MixxxoView.Callbacks ----

    @Override
    public void onLayerChanged(int layer) {
        getPreferences(MODE_PRIVATE).edit().putInt(PREF_LAYER, layer).apply();
    }

    @Override
    public void onPickDevice() {
        final List<MidiDeviceInfo> list = midi.devices();
        if (list.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No MIDI connection")
                    .setMessage("USB: plug the phone into the PC with a USB cable, open the USB notification "
                            + "(\"Charging this device via USB\") and choose MIDI.\n\n"
                            + "Wi-Fi: put the PC in the same network (e.g. this phone's hotspot) and run "
                            + "mixxxo-bridge on it. MIXXXO finds it by itself.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = MidiLink.nameOf(list.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("Send MIDI to")
                .setItems(names, (d, which) -> midi.pick(list.get(which)))
                .show();
    }
}
