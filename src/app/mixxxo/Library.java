package app.mixxxo;

/*
 * The Mixxx track list on the phone (LIB page) and where the selection is.
 * Pure Java (no Android classes), so it can be tested on a PC.
 *
 * The list comes from mixxxo-library on the PC: the "Tracks" view of the Mixxx
 * database, sorted like Mixxx sorts it. Mixxx never says which row is selected,
 * so the phone follows every move the mapping reports (UP / DOWN, taps on the
 * list) the way Mixxx moves its selection (wrapping around at the ends). Using
 * the mouse or keyboard in Mixxx, a search or another view (crate, playlist)
 * makes the two drift apart; SYNC puts both on the first row again, and loading
 * a track from the phone puts the phone back on the row that was really loaded.
 */
public final class Library {

    public static final class Track {
        public final int id;
        public final String name;        // "artist - title" or just the title
        public final int durationMs;
        public final int bpm10;          // BPM x 10, 0 = unknown
        public final String key;

        public Track(int id, String artist, String title, int durationMs, int bpm10, String key) {
            this.id = id;
            String t = title == null || title.isEmpty() ? "(no title)" : title;
            this.name = artist == null || artist.isEmpty() ? t : artist + " - " + t;
            this.durationMs = durationMs;
            this.bpm10 = bpm10;
            this.key = key == null ? "" : key;
        }
    }

    /** Length tolerance when finding the loaded track: Mixxx's deck length vs. the database. */
    static final int MATCH_MS = 100;
    /** BPM tolerance (x 10). */
    static final int MATCH_BPM10 = 5;

    public Track[] tracks = new Track[0];
    public String version = "";
    public String sort = "";
    public String listName = "ALL TRACKS";
    public boolean loaded;     // a list has arrived
    public String status = "LIBRARY: WAITING FOR WI-FI LINK";
    /** Selected row as Mixxx has it (index into tracks), -1 = nothing selected. */
    public int cursor = -1;
    /** Phone search: the words every shown track must contain ("" = all tracks shown). */
    public String filter = "";
    /** Rows shown while searching (indexes into tracks), null = all. */
    private int[] view;

    /** Search the list on the phone: only tracks whose name contains all words of q. */
    public void setFilter(String q) {
        filter = q == null ? "" : q.trim();
        rebuildView();
    }

    private void rebuildView() {
        if (filter.isEmpty()) {
            view = null;
            return;
        }
        String[] words = filter.toLowerCase(java.util.Locale.ROOT).split("\\s+");
        int[] hits = new int[tracks.length];
        int n = 0;
        for (int i = 0; i < tracks.length; i++) {
            String name = tracks[i].name.toLowerCase(java.util.Locale.ROOT);
            boolean all = true;
            for (String w : words) {
                if (!name.contains(w)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                hits[n++] = i;
            }
        }
        view = java.util.Arrays.copyOf(hits, n);
    }

    /** Number of rows shown (search hits, or all tracks). */
    public int viewCount() {
        return view == null ? tracks.length : view.length;
    }

    /** Track index of shown row i. */
    public int viewTrack(int i) {
        return view == null ? i : view[i];
    }

    /** Shown row of a track index, -1 if it is not shown. */
    public int viewRow(int trackIndex) {
        if (view == null) {
            return trackIndex < tracks.length ? trackIndex : -1;
        }
        int r = java.util.Arrays.binarySearch(view, trackIndex);
        return r >= 0 ? r : -1;
    }

    /** Parses the /tracks answer of mixxxo-library; null if it is not one. */
    public static Library parse(String text) {
        String[] lines = text.split("\n");
        if (lines.length == 0) {
            return null;
        }
        String[] head = lines[0].split("\t", -1);
        if (head.length < 4 || !head[0].equals("MXT1")) {
            return null;
        }
        Library l = new Library();
        l.version = head[1];
        l.sort = head[2];
        if (head.length > 4 && !head[4].isEmpty()) {
            l.listName = head[4];
        }
        java.util.List<Track> list = new java.util.ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t", -1);
            if (f.length < 6) {
                continue;
            }
            try {
                list.add(new Track(Integer.parseInt(f[0]), f[1], f[2], Integer.parseInt(f[3]),
                        Integer.parseInt(f[4]), f[5]));
            } catch (NumberFormatException ignored) {
                // a broken line: skip it
            }
        }
        l.tracks = list.toArray(new Track[0]);
        l.loaded = true;
        return l;
    }

    /** Forgets the list (another playlist is being opened): nothing shown until the new one arrives. */
    public void reset(String statusText) {
        tracks = new Track[0];
        view = null;
        filter = "";
        cursor = -1;
        loaded = false;
        version = "";
        status = statusText;
    }

    /** Takes over a newly fetched list; the selection stays on the same track. */
    public void update(Library fresh) {
        int id = cursor >= 0 && cursor < tracks.length ? tracks[cursor].id : -1;
        tracks = fresh.tracks;
        version = fresh.version;
        sort = fresh.sort;
        listName = fresh.listName;
        rebuildView();
        loaded = true;
        status = "";
        if (id >= 0) {
            int i = indexOf(id);
            cursor = i >= 0 ? i : Math.min(cursor, tracks.length - 1);
        } else {
            cursor = Math.min(cursor, tracks.length - 1);
        }
    }

    public int indexOf(int id) {
        for (int i = 0; i < tracks.length; i++) {
            if (tracks[i].id == id) {
                return i;
            }
        }
        return -1;
    }

    public Track byId(int id) {
        int i = indexOf(id);
        return i < 0 ? null : tracks[i];
    }

    /**
     * The mapping moved Mixxx's selection by n rows. Same as Mixxx's track list:
     * it wraps around at both ends; with nothing selected the first step down
     * selects the first row, the first step up the last row.
     */
    public void moved(int n) {
        int count = tracks.length;
        if (!loaded || count == 0 || n == 0) {
            return;
        }
        if (cursor < 0 || cursor >= count) {
            cursor = n > 0 ? 0 : count - 1;
            n -= n > 0 ? 1 : -1;
        }
        cursor = (int) (((cursor + (long) n) % count + count) % count);
    }

    /**
     * Finds the track Mixxx loaded from its length (1/100 s) and BPM (x 10, 0 = unknown):
     * the closest length within MATCH_MS, a matching BPM first, then the row nearest
     * to `near`. -1 if no track fits.
     */
    public int find(int lengthCs, int bpm10, int near) {
        int best = -1;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < tracks.length; i++) {
            Track t = tracks[i];
            int dMs = Math.abs(t.durationMs - lengthCs * 10);
            if (dMs > MATCH_MS) {
                continue;
            }
            boolean bpmOk = bpm10 <= 0 || t.bpm10 <= 0 || Math.abs(t.bpm10 - bpm10) <= MATCH_BPM10;
            long score = (bpmOk ? 0L : 1L << 40) + (long) dMs * 100000L + Math.abs(i - Math.max(0, near));
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }
}
