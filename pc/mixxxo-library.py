#!/usr/bin/env python3
"""
MIXXXO library server (PC side).

Gives the MIXXXO phone app the Mixxx track list and the track waveforms, so
its FX+LIB page can show the library and its MIX page the waveforms. It only
reads Mixxx's database and analysis files, it never writes to them.

HTTP on port 21929 (the phone finds the PC through mixxxo-bridge and then asks
here):
  GET /version         changes whenever the library may have changed
  GET /tracks          the "Tracks" view of the Mixxx library, sorted like Mixxx
                       sorts it. Text, UTF-8. First line:
                         MXT1 \t <version> \t <sort description> \t <count> \t <list name>
                       then one line per track:
                         id \t artist \t title \t duration ms \t BPM x 10 \t key
                       Optional: playlist=<id> (a playlist instead of all tracks),
                       sort=<column>&desc=0|1 (else Mixxx's own saved sort of the view);
                       columns: see PHONE_SORTS
  GET /playlists       the playlists: id \t name \t kind \t track count per line,
                       kind P = playlist, A = Auto DJ, H = history
  GET /wave?id=<id>    overview waveform of a track (Mixxx's own analysis):
                         "MXW1" + count (u16, big endian) + count x 4 bytes
                         (all, low, mid, high, each 0..255)
                       404 if Mixxx has not analysed the track yet.
  GET /wavefull?id=<id> the detailed waveform (for the moving waveform):
                         "MXW2" + points per second x 1000 (u32, big endian)
                         + count (u32) + count x 4 bytes (all, low, mid, high),
                         the whole thing zlib-compressed. 404: not analysed yet.
  GET /cover?id=<id>   the track's cover art as a small JPEG (128 x 128), made
                       with ffmpeg from the picture in the file or the cover
                       file next to it. 404: none.
  GET /latency         how late the PC's audio output is, in ms (PipeWire: the
                       running sink's latency + one graph cycle), "-1" if unknown.
                       The phone shows the beats that much later when its
                       AUTO DELAY is on, so they match what you hear.

Written by Claudinho (Claude Code).
"""
import argparse
import os
import sqlite3
import struct
import subprocess
import threading
import time
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

PORT = 21929

# Mixxx's column names (as in ColumnsSorting) -> SQL; unknown columns are skipped
SORT_COLUMNS = {
    "artist": "library.artist COLLATE NOCASE",
    "title": "library.title COLLATE NOCASE",
    "album": "library.album COLLATE NOCASE",
    "album_artist": "library.album_artist COLLATE NOCASE",
    "genre": "library.genre COLLATE NOCASE",
    "composer": "library.composer COLLATE NOCASE",
    "grouping": "library.grouping COLLATE NOCASE",
    "comment": "library.comment COLLATE NOCASE",
    "year": "library.year",
    "tracknumber": "CAST(library.tracknumber AS INTEGER)",
    "duration": "library.duration",
    "bpm": "library.bpm",
    "key": "library.key_id",
    "rating": "library.rating",
    "timesplayed": "library.timesplayed",
    "played": "library.played",
    "datetime_added": "library.datetime_added",
    "last_played_at": "library.last_played_at",
    "bitrate": "library.bitrate",
    "samplerate": "library.samplerate",
    "filetype": "library.filetype",
    "replaygain": "library.replaygain",
    "color": "library.color",
    "location": "track_locations.location",
    "id": "library.id",
}


# sorts the phone can ask for (the phone tells Mixxx to sort its view the same way)
PHONE_SORTS = {
    "artist": "library.artist COLLATE NOCASE",
    "title": "library.title COLLATE NOCASE",
    "album": "library.album COLLATE NOCASE",
    "genre": "library.genre COLLATE NOCASE",
    "year": "library.year",
    "bpm": "library.bpm",
    "key": "library.key_id",
    "duration": "library.duration",
    "datetime_added": "library.datetime_added",
    "timesplayed": "library.timesplayed",
    "position": "PlaylistTracks.position",
}


def clean(s):
    return (s or "").replace("\t", " ").replace("\n", " ").replace("\r", " ").strip()


class Library:
    def __init__(self, mixxx_dir):
        self.dir = mixxx_dir
        self.db_path = os.path.join(mixxx_dir, "mixxxdb.sqlite")
        self.lock = threading.RLock()
        self.cache_key = None
        self.cache_tracks = None
        self.full_cache = {}
        self.cover_cache = {}

    def connect(self):
        return sqlite3.connect(f"file:{self.db_path}?mode=ro", uri=True, timeout=5)

    def version(self):
        v = 0
        for suffix in ("", "-wal", "-journal"):
            try:
                v = max(v, os.stat(self.db_path + suffix).st_mtime_ns)
            except OSError:
                pass
        return str(v)

    def sorting(self, db):
        """Mixxx's sort of the Tracks view: 'duration 1 title 1 ...' (first = main sort).

        The number is read as 1 = ascending, 0 = descending: that is how the list
        shows up in Mixxx (checked on the phone against Mixxx, 2026-12-08).
        """
        row = db.execute("SELECT value FROM settings WHERE name = 'mixxx.db.model.library.ColumnsSorting'").fetchone()
        words = (row[0] if row else "").split()
        order, names = [], []
        for name, direction in zip(words[0::2], words[1::2]):
            sql = SORT_COLUMNS.get(name)
            if sql is None:
                continue
            desc = direction != "1"
            order.append(f"{sql} {'DESC' if desc else 'ASC'}")
            names.append(name.replace("_", " ").upper() + (" DESC" if desc else ""))
        if not order:
            order, names = ["library.artist COLLATE NOCASE ASC"], ["ARTIST"]
        order.append("library.id ASC")
        return ", ".join(order), names[0]

    def playlists(self):
        with self.connect() as db:
            rows = db.execute(
                "SELECT p.id, p.name, p.hidden, (SELECT COUNT(*) FROM PlaylistTracks t WHERE t.playlist_id = p.id) "
                "FROM Playlists p ORDER BY p.hidden = 2, p.hidden, "
                "CASE WHEN p.hidden = 2 THEN -p.id ELSE p.position END, p.name").fetchall()
        lines = []
        for pid, name, hidden, count in rows:
            if name == "historyPlaceholder":   # Mixxx-internal
                continue
            kind = "A" if hidden == 1 else "H" if hidden == 2 else "P"
            lines.append(f"{pid}\t{clean(name)}\t{kind}\t{count}")
        return ("\n".join(lines) + "\n").encode("utf-8")

    def tracks(self, playlist=None, sort=None, desc=False):
        with self.lock:
            version = self.version()
            key = (version, playlist, sort, desc)
            if key == self.cache_key:
                return self.cache_tracks
            with self.connect() as db:
                if sort in PHONE_SORTS and (sort != "position" or playlist is not None):
                    order = f"{PHONE_SORTS[sort]} {'DESC' if desc else 'ASC'}, library.id ASC"
                    sort_name = sort.replace("_", " ").upper() + (" DESC" if desc else "")
                elif playlist is not None:
                    order, sort_name = "PlaylistTracks.position ASC", "POSITION"
                else:
                    order, sort_name = self.sorting(db)
                cols = ("library.id, library.artist, library.title, library.duration, library.bpm, library.key "
                        "FROM library JOIN track_locations ON library.location = track_locations.id ")
                if playlist is None:
                    list_name = "ALL TRACKS"
                    rows = db.execute(
                        f"SELECT {cols} WHERE library.mixxx_deleted = 0 AND track_locations.fs_deleted = 0 "
                        f"ORDER BY {order}").fetchall()
                else:
                    row = db.execute("SELECT name, hidden FROM Playlists WHERE id = ?", (playlist,)).fetchone()
                    if row is None:
                        # the phone remembers a list that is gone (deleted in Mixxx): show all tracks
                        return self.tracks(None, sort, desc)
                    list_name = ("HISTORY " if row[1] == 2 else "") + clean(row[0]).upper()
                    rows = db.execute(
                        f"SELECT {cols} JOIN PlaylistTracks ON PlaylistTracks.track_id = library.id "
                        f"WHERE PlaylistTracks.playlist_id = ? ORDER BY {order}", (playlist,)).fetchall()
            lines = [f"MXT1\t{version}\t{sort_name}\t{len(rows)}\t{list_name}"]
            for tid, artist, title, duration, bpm, key in rows:
                lines.append(f"{tid}\t{clean(artist)}\t{clean(title)}\t{round((duration or 0) * 1000)}"
                             f"\t{round((bpm or 0) * 10)}\t{clean(key)}")
            self.cache_key = key
            self.cache_tracks = ("\n".join(lines) + "\n").encode("utf-8")
            return self.cache_tracks

    def wave(self, track_id):
        with self.connect() as db:
            row = db.execute("SELECT id FROM track_analysis WHERE track_id = ? AND type = '2' "
                             "ORDER BY id DESC LIMIT 1", (track_id,)).fetchone()
        if row is None:
            return None
        try:
            with open(os.path.join(self.dir, "analysis", str(row[0])), "rb") as f:
                raw = f.read()
        except OSError:
            return None
        return encode_wave(*decode_waveform(raw))

    def wave_full(self, track_id):
        """The detailed waveform (Mixxx's type 1, 441 points / s), at about 147 points / s, cached."""
        with self.connect() as db:
            row = db.execute("SELECT id FROM track_analysis WHERE track_id = ? AND type = '1' "
                             "ORDER BY id DESC LIMIT 1", (track_id,)).fetchone()
        if row is None:
            return None
        with self.lock:
            hit = self.full_cache.get(track_id)
            if hit is not None and hit[0] == row[0]:
                return hit[1]
        try:
            with open(os.path.join(self.dir, "analysis", str(row[0])), "rb") as f:
                raw = f.read()
        except OSError:
            return None
        rate, all_, low, mid, high = decode_waveform_full(raw)
        body = zlib.compress(encode_wave_full(rate, all_, low, mid, high, FULL_GROUP), 6)
        with self.lock:
            self.full_cache[track_id] = (row[0], body)
            while len(self.full_cache) > 8:
                self.full_cache.pop(next(iter(self.full_cache)))
        return body

    def cover(self, track_id):
        """Cover art as a 128 x 128 JPEG (ffmpeg), cached; None if the track has none."""
        with self.lock:
            if track_id in self.cover_cache:
                return self.cover_cache[track_id]
        with self.connect() as db:
            row = db.execute("SELECT library.coverart_type, library.coverart_location, track_locations.location "
                             "FROM library JOIN track_locations ON library.location = track_locations.id "
                             "WHERE library.id = ?", (track_id,)).fetchone()
        jpeg = None
        if row is not None and row[2]:
            ctype, cloc, track = row
            sources = []
            if ctype == 2 and cloc:   # a picture file (Mixxx keeps it relative to the track's folder)
                sources.append(cloc if os.path.isabs(cloc) else os.path.join(os.path.dirname(track), cloc))
            sources.append(track)     # the picture in the file itself
            for src in sources:
                jpeg = ffmpeg_cover(src)
                if jpeg:
                    break
        with self.lock:
            self.cover_cache[track_id] = jpeg
            while len(self.cover_cache) > 64:
                self.cover_cache.pop(next(iter(self.cover_cache)))
        return jpeg


FULL_GROUP = 3   # 441 points / s -> 147


def ffmpeg_cover(path):
    try:
        r = subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", path, "-an", "-map", "0:v:0",
                            "-frames:v", "1", "-vf", "scale=128:128:force_original_aspect_ratio=increase,crop=128:128",
                            "-f", "image2pipe", "-c:v", "mjpeg", "-q:v", "4", "-"],
                           capture_output=True, timeout=10)
    except (OSError, subprocess.SubprocessError):
        return None
    return r.stdout if r.returncode == 0 and len(r.stdout) > 100 else None


def audio_latency_ms():
    """PipeWire: latency of the running audio sink (Bluetooth adds ~200 ms) + one graph cycle. -1 = unknown."""
    try:
        import json
        r = subprocess.run(["pw-dump"], capture_output=True, timeout=3)
        objs = json.loads(r.stdout or b"[]")
    except (OSError, subprocess.SubprocessError, ValueError):
        return -1
    quantum, rate = 1024, 48000
    sink_ns = None
    for o in objs:
        for m in o.get("metadata") or []:
            if m.get("key") == "clock.quantum" and isinstance(m.get("value"), int):
                quantum = m["value"]
            elif m.get("key") == "clock.force-quantum" and isinstance(m.get("value"), int) and m["value"] > 0:
                quantum = m["value"]
            elif m.get("key") == "clock.rate" and isinstance(m.get("value"), int):
                rate = m["value"]
    for o in objs:
        info = o.get("info") or {}
        props = info.get("props") or {}
        if props.get("media.class") != "Audio/Sink" or info.get("state") != "running":
            continue
        ns = 0
        for lat in (info.get("params") or {}).get("Latency") or []:
            if lat.get("direction") == "Input":
                ns = max(ns, int(lat.get("minNs") or 0) + int(1e9 * (lat.get("minRate") or 0) / max(1, rate))
                         + int(1e9 * (lat.get("minQuantum") or 0) * quantum / max(1, rate)))
        sink_ns = max(sink_ns or 0, ns)
    if sink_ns is None:
        return -1
    return round(sink_ns / 1e6 + 1000.0 * quantum / max(1, rate))


# ---- Mixxx waveform files: qCompress (4 byte length + zlib) of a protobuf ----

def _varint(b, i):
    r = s = 0
    while True:
        x = b[i]
        i += 1
        r |= (x & 0x7F) << s
        s += 7
        if x < 0x80:
            return r, i


def _fields(b):
    i = 0
    while i < len(b):
        k, i = _varint(b, i)
        f, t = k >> 3, k & 7
        if t == 0:
            v, i = _varint(b, i)
        elif t == 1:
            v = b[i:i + 8]
            i += 8
        elif t == 2:
            n, i = _varint(b, i)
            v = b[i:i + n]
            i += n
        elif t == 5:
            v = b[i:i + 4]
            i += 4
        else:
            raise ValueError("bad protobuf")
        yield f, t, v


def _signal(b):
    """Signal message: field 1 holds the values (plain or packed)."""
    out = []
    for f, t, v in _fields(b):
        if f != 1:
            continue
        if t == 0:
            out.append(v)
        elif t == 2:
            i = 0
            while i < len(v):
                x, i = _varint(v, i)
                out.append(x)
    return out


def decode_waveform(raw):
    """-> (all, low, mid, high), each a list of stereo-interleaved values 0..255."""
    data = zlib.decompress(raw[4:])
    all_, low, mid, high = [], [], [], []
    for f, t, v in _fields(data):
        if f == 3 and t == 2:
            all_ = _signal(v)
        elif f == 4 and t == 2:
            for ff, tt, vv in _fields(v):
                if tt == 2 and ff in (1, 2, 3):
                    (low, mid, high)[ff - 1][:] = _signal(vv)
    return all_, low, mid, high


def decode_waveform_full(raw):
    """-> (points per second, all, low, mid, high) of a detailed waveform file."""
    data = zlib.decompress(raw[4:])
    rate = 441.0
    for f, t, v in _fields(data):
        if f == 1 and t == 1:
            rate = struct.unpack("<d", v)[0]
            break
    return (rate,) + decode_waveform(raw)


def encode_wave_full(rate, all_, low, mid, high, group):
    """Stereo points -> one point per `group` (loudest of all, mean of the bands)."""
    n = min(len(all_), len(low), len(mid), len(high)) // 2
    m = n // group
    out = bytearray(b"MXW2" + struct.pack(">II", round(rate / group * 1000), m))
    for k in range(m):
        a0, a1 = 2 * k * group, 2 * (k + 1) * group
        out += bytes((min(255, max(all_[a0:a1])), min(255, sum(low[a0:a1]) // (a1 - a0)),
                      min(255, sum(mid[a0:a1]) // (a1 - a0)), min(255, sum(high[a0:a1]) // (a1 - a0))))
    return bytes(out)


def encode_wave(all_, low, mid, high):
    n = min(len(all_), len(low), len(mid), len(high)) // 2
    out = bytearray(b"MXW1" + struct.pack(">H", n))
    for i in range(n):
        a, b = 2 * i, 2 * i + 1
        out += bytes((min(255, max(all_[a], all_[b])), min(255, (low[a] + low[b]) // 2),
                      min(255, (mid[a] + mid[b]) // 2), min(255, (high[a] + high[b]) // 2)))
    return bytes(out)


class Focus:
    """Gives the Mixxx window the keyboard focus for library moves from the phone
    (Mixxx ignores MoveVertical & co. while another window is active), and gives
    it back to the window that had it when the phone has been quiet for a while.
    Uses the KWin script mixxxo-focus (install.sh installs it), triggered through
    kglobalaccel; without KDE it does nothing."""

    GIVE_BACK_S = 4.0

    def __init__(self):
        self.lock = threading.Lock()
        self.last = 0.0
        self.taken = False
        self.timer = None

    @staticmethod
    def shortcut(name):
        try:
            subprocess.run(["gdbus", "call", "--session", "--dest", "org.kde.kglobalaccel",
                            "--object-path", "/component/kwin",
                            "--method", "org.kde.kglobalaccel.Component.invokeShortcut", name],
                           capture_output=True, timeout=1)
        except (OSError, subprocess.SubprocessError):
            pass

    def take(self):
        """Mixxx gets the focus (if another window has it). Returns once it should have it."""
        with self.lock:
            self.last = time.monotonic()
            self.shortcut("MIXXXO Focus Mixxx")
            first = not self.taken
            self.taken = True
            if self.timer is None:
                self.timer = threading.Timer(self.GIVE_BACK_S, self.check)
                self.timer.daemon = True
                self.timer.start()
        if first:
            time.sleep(0.03)   # let KWin activate the window before the moves arrive

    def check(self):
        with self.lock:
            self.timer = None
            wait = self.last + self.GIVE_BACK_S - time.monotonic()
            if wait > 0:
                self.timer = threading.Timer(wait, self.check)
                self.timer.daemon = True
                self.timer.start()
                return
            self.taken = False
            self.shortcut("MIXXXO Give Back")


class Handler(BaseHTTPRequestHandler):
    focus = Focus()
    library = None
    verbose = False

    def reply(self, code, body, ctype="text/plain; charset=utf-8"):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        try:
            if url.path == "/version":
                self.reply(200, self.library.version().encode())
            elif url.path == "/tracks":
                q = parse_qs(url.query)
                playlist = int(q["playlist"][0]) if "playlist" in q else None
                sort = q.get("sort", [None])[0]
                desc = q.get("desc", ["0"])[0] == "1"
                self.reply(200, self.library.tracks(playlist, sort, desc))
            elif url.path == "/focus":
                self.focus.take()
                self.reply(200, b"ok\n")
            elif url.path == "/playlists":
                self.reply(200, self.library.playlists())
            elif url.path == "/wave":
                tid = int(parse_qs(url.query).get("id", ["0"])[0])
                body = self.library.wave(tid)
                if body is None:
                    self.reply(404, b"not analysed\n")
                else:
                    self.reply(200, body, "application/octet-stream")
            elif url.path == "/wavefull":
                tid = int(parse_qs(url.query).get("id", ["0"])[0])
                body = self.library.wave_full(tid)
                if body is None:
                    self.reply(404, b"not analysed\n")
                else:
                    self.reply(200, body, "application/octet-stream")
            elif url.path == "/cover":
                tid = int(parse_qs(url.query).get("id", ["0"])[0])
                body = self.library.cover(tid)
                if body is None:
                    self.reply(404, b"no cover\n")
                else:
                    self.reply(200, body, "image/jpeg")
            elif url.path == "/latency":
                self.reply(200, f"{audio_latency_ms()}\n".encode())
            else:
                self.reply(404, b"MIXXXO library: /version /tracks /playlists /wave?id=N /wavefull?id=N "
                                b"/cover?id=N /latency /focus\n")
        except (ValueError, sqlite3.Error, zlib.error, IndexError) as e:
            self.reply(500, f"error: {e}\n".encode())

    def log_message(self, fmt, *args):
        if self.verbose:
            super().log_message(fmt, *args)


def main():
    p = argparse.ArgumentParser(description="MIXXXO library server: Mixxx track list and waveforms for the phone app")
    p.add_argument("--mixxx-dir", default=os.path.expanduser("~/.mixxx"))
    p.add_argument("--port", type=int, default=PORT)
    p.add_argument("--verbose", action="store_true")
    a = p.parse_args()
    Handler.library = Library(a.mixxx_dir)
    Handler.verbose = a.verbose
    server = ThreadingHTTPServer(("0.0.0.0", a.port), Handler)
    print(f"mixxxo-library: serving {a.mixxx_dir} on port {a.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
