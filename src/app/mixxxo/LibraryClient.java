package app.mixxxo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/*
 * Fetches the Mixxx track list and the waveforms from mixxxo-library on the PC
 * (HTTP, port 21929). The PC is the one mixxxo-bridge answers from, so this
 * needs the Wi-Fi link, also when the MIDI itself goes over USB.
 *
 * Two background threads: one asks every few seconds whether the library
 * changed and fetches the list when it did, one fetches waveforms on request.
 * The listener is called from these threads.
 */
final class LibraryClient {

    interface Listener {
        void onLibraryStatus(String status);
        void onTracks(Library fresh);
        /** All tracks (fetched besides the list shown while that is a playlist), to find loaded tracks. */
        void onAllTracks(Library fresh);
        /** wave: 4 bytes per point (all, low, mid, high); null with missing = not analysed; failed = try again. */
        void onWave(int trackId, byte[] wave, boolean missing, boolean failed);
        /** Detailed waveform (pointsPerSecond points / s), same rules as onWave. */
        void onWaveFull(int trackId, byte[] wave, double pointsPerSecond, boolean missing, boolean failed);
        /** Cover icon as JPEG bytes, null = the track has none (or the PC could not be asked). */
        void onCover(int trackId, byte[] jpeg);
        /** The PC's audio output delay in ms, -1 = unknown. */
        void onAudioLatency(int ms);
    }

    private static final int KIND_WAVE = 0, KIND_FULL = 1, KIND_COVER = 2;

    static final int PORT = 21929;
    static final long POLL_MS = 3000;
    static final int TIMEOUT_MS = 4000;

    private final NetLink net;
    private final Listener listener;
    private final LinkedBlockingQueue<int[]> waves = new LinkedBlockingQueue<>();
    private volatile boolean running;
    private Thread poll, fetch;
    private String version;
    private volatile String query = "";   // playlist / sort for /tracks

    LibraryClient(NetLink net, Listener listener) {
        this.net = net;
        this.listener = listener;
    }

    synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        poll = new Thread(this::pollLoop, "mixxxo-library");
        fetch = new Thread(this::waveLoop, "mixxxo-waves");
        poll.setDaemon(true);
        fetch.setDaemon(true);
        poll.start();
        fetch.start();
    }

    synchronized void stop() {
        running = false;
        if (poll != null) {
            poll.interrupt();
            fetch.interrupt();
        }
    }

    /** Which list and sort to fetch ("playlist=24&sort=bpm&desc=1", "" = all tracks, Mixxx's sort); fetches it now. */
    void setQuery(String q) {
        query = q;
        version = null;
        Thread t = poll;
        if (t != null) {
            t.interrupt();
        }
    }

    interface PlaylistsResult {
        /** lines "id \t name \t kind \t count", or null if the PC could not be asked. */
        void onPlaylists(String[] lines);
    }

    /** Asks the PC to give Mixxx's window the focus; done runs (on this thread) when it is answered. */
    void focusMixxx(Runnable done) {
        focusPool.execute(() -> {
            InetAddress pc = net.pcAddress();
            if (pc != null) {
                try {
                    get(pc, "/focus");
                } catch (IOException ignored) {
                    // old library server or no Wi-Fi: send anyway
                }
            }
            done.run();
        });
    }

    private final java.util.concurrent.ExecutorService focusPool =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "mixxxo-focus");
                t.setPriority(Thread.MAX_PRIORITY);
                return t;
            });

    /** Fetches the playlists in the background. */
    void fetchPlaylists(PlaylistsResult result) {
        new Thread(() -> {
            InetAddress pc = net.pcAddress();
            String[] lines = null;
            if (pc != null) {
                try {
                    String t = new String(get(pc, "/playlists"), StandardCharsets.UTF_8).trim();
                    lines = t.isEmpty() ? new String[0] : t.split("\n");
                } catch (IOException ignored) {
                    // stays null
                }
            }
            result.onPlaylists(lines);
        }, "mixxxo-playlists").start();
    }

    void wantWave(int trackId) {
        waves.offer(new int[]{KIND_WAVE, trackId});
    }

    void wantWaveFull(int trackId) {
        waves.offer(new int[]{KIND_FULL, trackId});
    }

    void wantCover(int trackId) {
        waves.offer(new int[]{KIND_COVER, trackId});
    }

    private void pollLoop() {
        String shown = null;
        while (running) {
            InetAddress pc = net.pcAddress();
            String status;
            if (pc == null) {
                status = "LIBRARY: WAITING FOR WI-FI LINK";
                version = null;
            } else {
                try {
                    String v = new String(get(pc, "/version"), StandardCharsets.UTF_8).trim();
                    if (!v.equals(version)) {
                        String q = query;
                        Library fresh = Library.parse(new String(get(pc, "/tracks" + (q.isEmpty() ? "" : "?" + q)),
                                StandardCharsets.UTF_8));
                        Library everything = fresh;
                        if (fresh != null && q.contains("playlist=")) {
                            everything = Library.parse(new String(get(pc, "/tracks"), StandardCharsets.UTF_8));
                        }
                        if (fresh != null && everything != null && q.equals(query)) {   // not for a list left meanwhile
                            version = v;
                            listener.onTracks(fresh);
                            listener.onAllTracks(everything);
                        }
                    }
                    status = "";
                    try {
                        listener.onAudioLatency(parseInt(new String(get(pc, "/latency"), StandardCharsets.UTF_8)));
                    } catch (NotFound e) {
                        listener.onAudioLatency(-1);   // older library server
                    }
                } catch (IOException e) {
                    status = "LIBRARY: mixxxo-library NOT RUNNING";
                    version = null;
                }
            }
            if (!status.equals(shown)) {
                shown = status;
                listener.onLibraryStatus(status);
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                if (!running) {
                    return;
                }
                // setQuery: fetch right away
            }
        }
    }

    private static int parseInt(String t) {
        try {
            return Integer.parseInt(t.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void waveLoop() {
        while (running) {
            int kind, id;
            try {
                int[] next = waves.poll(1, TimeUnit.SECONDS);
                if (next == null) {
                    continue;
                }
                kind = next[0];
                id = next[1];
            } catch (InterruptedException e) {
                return;
            }
            InetAddress pc = net.pcAddress();
            try {
                if (pc == null) {
                    throw new IOException("no PC");
                }
                if (kind == KIND_COVER) {
                    listener.onCover(id, get(pc, "/cover?id=" + id));
                } else if (kind == KIND_FULL) {
                    byte[] b = inflate(get(pc, "/wavefull?id=" + id));
                    if (b.length < 12 || b[0] != 'M' || b[1] != 'X' || b[2] != 'W' || b[3] != '2') {
                        throw new IOException("not a waveform");
                    }
                    long rate = u32(b, 4), n = u32(b, 8);
                    byte[] wave = new byte[(int) Math.min(n * 4, b.length - 12)];
                    System.arraycopy(b, 12, wave, 0, wave.length);
                    listener.onWaveFull(id, wave, rate / 1000.0, false, false);
                } else {
                    byte[] b = get(pc, "/wave?id=" + id);
                    if (b.length < 6 || b[0] != 'M' || b[1] != 'X' || b[2] != 'W' || b[3] != '1') {
                        throw new IOException("not a waveform");
                    }
                    int n = (b[4] & 0xFF) << 8 | (b[5] & 0xFF);
                    byte[] wave = new byte[Math.min(n * 4, b.length - 6)];
                    System.arraycopy(b, 6, wave, 0, wave.length);
                    listener.onWave(id, wave, false, false);
                }
            } catch (NotFound e) {
                if (kind == KIND_COVER) {
                    listener.onCover(id, null);
                } else if (kind == KIND_FULL) {
                    listener.onWaveFull(id, null, 0, true, false);
                } else {
                    listener.onWave(id, null, true, false);
                }
            } catch (IOException e) {
                if (kind == KIND_COVER) {
                    listener.onCover(id, null);
                } else if (kind == KIND_FULL) {
                    listener.onWaveFull(id, null, 0, false, true);
                } else {
                    listener.onWave(id, null, false, true);
                }
                try {
                    Thread.sleep(2000);   // the PC is not reachable right now
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    private static long u32(byte[] b, int i) {
        return (b[i] & 0xFFL) << 24 | (b[i + 1] & 0xFFL) << 16 | (b[i + 2] & 0xFFL) << 8 | (b[i + 3] & 0xFFL);
    }

    private static byte[] inflate(byte[] z) throws IOException {
        java.util.zip.Inflater inf = new java.util.zip.Inflater();
        try {
            inf.setInput(z);
            ByteArrayOutputStream out = new ByteArrayOutputStream(z.length * 3);
            byte[] buf = new byte[65536];
            while (!inf.finished()) {
                int r = inf.inflate(buf);
                if (r == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    throw new IOException("bad waveform data");
                }
                out.write(buf, 0, r);
            }
            return out.toByteArray();
        } catch (java.util.zip.DataFormatException e) {
            throw new IOException(e);
        } finally {
            inf.end();
        }
    }

    private static final class NotFound extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private static byte[] get(InetAddress pc, String path) throws IOException {
        String host = pc.getHostAddress();
        URL url = new URL("http", host.indexOf(':') >= 0 ? "[" + host + "]" : host, PORT, path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setUseCaches(false);
        try {
            int code = c.getResponseCode();
            if (code == 404) {
                throw new NotFound();
            }
            if (code != 200) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    out.write(buf, 0, r);
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
