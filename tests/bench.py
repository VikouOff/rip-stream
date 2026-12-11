"""Speed benchmark for a Rip Stream server: how long a share takes from "Rip it"
to files in the library, split into reading the link, matching and downloading.

    python tests/bench.py --server http://127.0.0.1:5050 --user NAME --password PASS \
        --music-dir /path/to/MUSIC_DIR [--arl ARL] [--only deezer-album,...] [--repeat 3] [--md out.md]

    python tests/bench.py --matching server/app.py [--songs 300]
        matching only, nothing downloaded: N songs of a big Deezer playlist looked up
        by "Artist - Title" the way Spotify / Apple Music / text shares are

Run it against a test server whose MUSIC_DIR starts empty: a song already in the
library is skipped ("already downloaded") and would make the numbers look better.
Every file a scenario writes is deleted after it, so each run starts from the same state.
Standard library only.
"""
import argparse
import json
import os
import statistics
import sys
import time
import urllib.error
import urllib.request

AUDIO = (".flac", ".mp3", ".m4a", ".opus", ".ogg")

# name: (input, format, fallback, what it measures)
SCENARIOS = {
    "text-track":     ("Daft Punk - One More Time", "flac+mp3", True, "typed \"Artist - Title\", 1 song"),
    "spotify-track":  ("https://open.spotify.com/track/0DiWol3AO6WpXZgp0goxAV", "flac+mp3", True, "Spotify song link"),
    "deezer-album":   ("https://www.deezer.com/album/302127", "flac", True, "Deezer album, 14 songs, FLAC only"),
    "deezer-album-mp3": ("https://www.deezer.com/album/302127", "mp3", True, "same album, MP3 320 only"),
    "spotify-album":  ("https://open.spotify.com/album/2noRn2Aes5aoNVsU6iWThc", "flac+mp3", True, "Spotify album, 14 songs matched on Deezer"),
    "deezer-playlist": ("https://www.deezer.com/playlist/1313621735", "flac+mp3", True, "Deezer playlist"),
    "soundcloud":     ("https://soundcloud.com/tavamusic1/night-study-lo-fi-study-beat", "flac+mp3", True, "SoundCloud song (yt-dlp, saved as MP3)"),
    # share a video, get its song: reading the post is the extra cost
    "tiktok":         ("https://www.tiktok.com/@teamsabrina/video/7369238555878657326", "flac+mp3", True, "TikTok video, its song"),
    "instagram":      ("https://www.instagram.com/reel/Ddx35bfJUz1/", "flac+mp3", True, "Instagram Reel, its song"),
    "youtube-short":  ("https://www.youtube.com/shorts/pwabL95B1Do", "flac+mp3", True, "YouTube Short, its song"),
    "facebook":       ("https://www.facebook.com/reel/1161564823070427", "flac+mp3", True, "Facebook Reel, its song"),
}


def api(base, method, path, body=None, token=None):
    h = {"Content-Type": "application/json"}
    if token:
        h["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base + path, method=method, headers=h,
                                 data=json.dumps(body).encode() if body is not None else None)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read())


def audio_files(d):
    out = {}
    for root, _, files in os.walk(d):
        for f in files:
            if f.lower().endswith(AUDIO):
                p = os.path.join(root, f)
                out[p] = os.path.getsize(p)
    return out


def run_one(base, token, music, inp, fmt, fallback):
    """One job, timed. The job log has no timestamps, so it is polled every 0.25 s and
    each line gets the time it first showed up."""
    before = audio_files(music) if music else {}
    t0 = time.time()
    job = api(base, "POST", "/api/jobs", {"input": inp, "format": fmt, "fallback": fallback}, token)
    seen, stamps = 0, []
    while True:
        time.sleep(0.25)
        j = api(base, "GET", f"/api/jobs/{job['id']}", token=token)
        now = time.time() - t0
        for e in j["log"][seen:]:
            stamps.append((now, e["m"]))
        seen = len(j["log"])
        if j["status"] not in ("queued", "running"):
            break
    total = time.time() - t0

    def first(*prefixes):
        return next((t for t, m in stamps if m.startswith(prefixes)), None)
    t_match = first("Matching ")
    # Deezer/Qobuz/Tidal: matched first, then one batch download. yt-dlp sources match
    # and download song by song: all of it counts as download.
    t_dl = first("Downloading ") or first("[1/")
    t_done = first("DONE", "Nothing to download")
    new = {p: s for p, s in audio_files(music).items() if p not in before} if music else {}
    for p in new:  # every run starts from the same library
        os.unlink(p)
    mb = sum(new.values()) / 1e6
    return {
        "status": j["status"], "songs": j.get("done", 0), "of": j.get("total", 0),
        "read": t_match if t_match is not None else (t_dl or total),
        "match": (t_dl - t_match) if (t_dl is not None and t_match is not None) else 0.0,
        "download": ((t_done or total) - (t_dl if t_dl is not None else (t_match or 0))),
        "total": total, "mb": mb, "files": len(new),
        "kinds": sorted({os.path.splitext(p)[1][1:] for p in new}),
        "skipped": sum(1 for _, m in stamps if "already downloaded" in m),
    }


def bench_server(a):
    base = a.server.rstrip("/")
    login = {"username": a.user, "password": a.password}
    if a.arl:
        login["arl"] = a.arl
    token = api(base, "POST", "/api/login", login)["token"]
    names = a.only.split(",") if a.only else list(SCENARIOS)
    rows = []
    for name in names:
        inp, fmt, fb, what = SCENARIOS[name]
        runs = []
        for i in range(a.repeat):
            r = run_one(base, token, a.music_dir, inp, fmt, fb)
            runs.append(r)
            print(f"{name:18} run {i + 1}: {r['status']:6} {r['songs']}/{r['of']} songs  "
                  f"read {r['read']:5.1f}s  match {r['match']:5.1f}s  download {r['download']:6.1f}s  "
                  f"total {r['total']:6.1f}s  {r['mb']:6.1f} MB {','.join(r['kinds'])}", flush=True)
        med = {k: statistics.median(r[k] for r in runs) for k in ("read", "match", "download", "total", "mb", "songs")}
        med.update(name=name, what=what, fmt=fmt, of=runs[0]["of"], kinds=runs[0]["kinds"],
                   skipped=max(r["skipped"] for r in runs), status=runs[-1]["status"])
        rows.append(med)
    return rows


def bench_matching(a):
    """Matching only (no server, nothing downloaded)."""
    import asyncio
    import importlib.util
    os.environ.setdefault("JOBS_FILE", "/tmp/ripstream-bench-jobs.json")
    spec = importlib.util.spec_from_file_location("app", a.matching)
    app = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(app)
    t0 = time.time()
    res = app.deezer_get_playlist_info(a.playlist)
    read = time.time() - t0
    every = res[1] if isinstance(res, tuple) else res
    tracks = every[:a.songs]

    async def go():
        t0, found = time.time(), 0
        for t in tracks:
            # what a Spotify / Apple Music / typed share gives: just artist and title
            found += bool(await app._match_track("deezer", None, {"name": t["name"], "artists": [t["artist"]]}))
            await asyncio.sleep(0.2)  # the pace the server keeps between lookups
        return time.time() - t0, found
    secs, found = asyncio.run(go())
    n = len(tracks)
    print(f"read Deezer playlist: {len(every)} songs in {read:.1f}s")
    print(f"matched {found}/{n} songs by artist + title in {secs:.0f}s = {secs / n:.2f}s per song")


def markdown(rows):
    out = ["| Scenario | Songs | Read link | Match | Download | Total | Per song | Size | Files |",
           "|---|---:|---:|---:|---:|---:|---:|---:|---|"]
    for r in rows:
        per = r["total"] / r["songs"] if r["songs"] else 0
        out.append(f"| {r['what']} | {r['songs']:.0f}/{r['of']} | {r['read']:.1f} s | {r['match']:.1f} s | "
                   f"{r['download']:.1f} s | **{r['total']:.1f} s** | {per:.1f} s | {r['mb']:.0f} MB | "
                   f"{', '.join(r['kinds']) or '-'} |")
    return "\n".join(out)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--server")
    p.add_argument("--user")
    p.add_argument("--password")
    p.add_argument("--arl", default=os.environ.get("RIPSTREAM_ARL", ""))
    p.add_argument("--music-dir", help="the server's MUSIC_DIR (sizes, and cleanup after each run)")
    p.add_argument("--only", help="comma-separated: " + ", ".join(SCENARIOS))
    p.add_argument("--repeat", type=int, default=1, help="runs per scenario (median is reported)")
    p.add_argument("--md", help="also write the results table (Markdown) here")
    p.add_argument("--matching", help="path to server/app.py: matching-only benchmark")
    p.add_argument("--songs", type=int, default=300)
    p.add_argument("--playlist", type=int, default=6397793304, help="Deezer playlist used by --matching")
    a = p.parse_args()
    if a.matching:
        return bench_matching(a)
    if not (a.server and a.user and a.password):
        p.error("--server, --user and --password are needed (or --matching)")
    if a.music_dir and audio_files(a.music_dir) and not os.environ.get("BENCH_ALLOW_NONEMPTY"):
        sys.exit(f"{a.music_dir} already holds music: songs already there are skipped and skew the numbers. "
                 "Use an empty test library (or set BENCH_ALLOW_NONEMPTY=1).")
    rows = bench_server(a)
    table = markdown(rows)
    print("\n" + table)
    if a.md:
        open(a.md, "w", encoding="utf-8").write(table + "\n")


if __name__ == "__main__":
    main()
