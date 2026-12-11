"""Dry run: feed share links through the server's real resolution code and
record what would be downloaded, without downloading anything.

usage: python tests/linktest.py server/app.py [deezer|qobuz|tidal|youtube|soundcloud] < tests/links.tsv
(run with the server's venv; needs internet; downloads nothing)

Lines are `label<TAB>link`, or `label<TAB>expect<TAB>link` for video links
(tests/links-media.tsv), where expect is one of:
  song:<text>   a song is found and "<artist> - <title>" contains <text>
  original      the post uses its own sound: no song, finished without error
  nosong        the site gives no song data: no song, finished without error
"""
import asyncio, importlib.util, json, os, sys, time

os.environ.setdefault("JOBS_FILE", "/tmp/claude-linktest-jobs.json")
spec = importlib.util.spec_from_file_location("app", sys.argv[1])
app = importlib.util.module_from_spec(spec)
spec.loader.exec_module(app)
SOURCE = sys.argv[2] if len(sys.argv) > 2 else "deezer"

class WS:
    noninteractive = True
    def __init__(self): self.log, self.result, self.urls = [], [], []
    async def send_json(self, m): self.log.append((m.get("type"), m.get("text")))
    async def close(self): pass

async def ask(ws, prompt, options=None): return "y"

def rec(kind):
    async def f(ws, session, *a, **k):
        if kind == "tracks":
            tracks, pl = a[0], (a[1] if len(a) > 1 else k.get("playlist_name"))
            first = tracks[0] if tracks else {}
            ws.urls += [t["url"] for t in tracks if t.get("url")]  # direct download links
            ws.result.append(f"{len(tracks)} track(s)" + (f" → playlist '{pl}'" if pl else "")
                             + (f" e.g. {', '.join(first.get('artists') or [])} - {first.get('name')}" if first else ""))
        return True
    return f

async def run_rip_url(url, send, label="", config_path=None):
    CURRENT.result.append("rip " + url)
    return 0

async def artist_bg(artist, config_path=None, log=None, temp_config=False):
    CURRENT.result.append(f"artist discography: {artist['name']} ({artist.get('nb_album')} albums)")
    return {"completed": 1, "failed": 0}

async def noop(*a, **k): return None

app.ask = ask
app.run_rip_url = run_rip_url
app._download_artist_bg = artist_bg
app.download_tracks = rec("tracks")
app.download_tracks_from_spotify = rec("tracks")
app.download_tracks_alt = rec("tracks")
app.trigger_navidrome_rescan = noop
app.make_playlists_public = noop
app._source_config = lambda session, source: "/nonexistent.toml"
app.session_sources = lambda p: {k: True for k in app.SOURCES}

async def one(label, text, expect=None):
    global CURRENT
    ws = CURRENT = WS()
    session = {"config_path": "/nonexistent.toml", "user": "test", "source": SOURCE}
    t0 = time.time()
    try:
        await asyncio.wait_for(app.handle_input(ws, session, text), 240)
    except Exception as e:
        ws.log.append(("error", f"EXC {e.__class__.__name__}: {e}"))
    errs = [m for t, m in ws.log if t == "error"]
    rips = [r for r in ws.result if r.startswith("rip ")]
    other = [r for r in ws.result if not r.startswith("rip ")]
    summary = "; ".join(other + ([f"{len(rips)} rip(s) e.g. {rips[0][4:]}"] if rips else []))
    ok = bool(ws.result) and not errs
    head = next((m for t, m in ws.log if t == "info" and m.split(":")[0] in
                 ("Track", "Album", "Playlist", "Artist")), "")
    if expect is not None:
        song = next((m for t, m in ws.log if t == "info" and m.startswith("Song from ")), "")
        done = next((m for t, m in ws.log if t == "success" and m.startswith("DONE.")), "")
        if expect.startswith("song:"):
            ok = bool(song) and expect[5:].lower() in song.lower() and bool(other) and not rips \
                and not ws.urls and not errs  # a video's own audio is never downloaded
        elif expect == "original":
            ok = not song and not ws.result and not errs and "original" in done.lower()
        else:  # nosong
            ok = not song and not ws.result and not errs and "doesn't say" in done
        head = song or done
        summary = summary or done
    print(json.dumps({"label": label, "ok": ok, "secs": round(time.time() - t0),
                      "what": head[:90], "result": summary[:160], "errors": errs[:2]}), flush=True)

async def main():
    for line in sys.stdin:
        if line.strip() and not line.startswith("#"):
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 3:
                await one(parts[0], parts[2], parts[1])
            else:
                await one(parts[0], parts[1])

asyncio.run(main())
