"""
streamrip-web — Web UI terminal-style pour streamrip.
Permet de telecharger musique via Spotify/Deezer/search en FLAC
haute qualite, avec auto-rescan Navidrome.
"""
import asyncio
import contextvars
import signal
import hashlib
import json
import os
import re
import secrets
import subprocess
import time
import urllib.parse
import urllib.request
import uuid
from difflib import SequenceMatcher
from pathlib import Path
from typing import Optional

import requests
from fastapi import (
    FastAPI,
    Request,
    WebSocket,
    WebSocketDisconnect,
    HTTPException,
)
from fastapi.responses import HTMLResponse, FileResponse
from pydantic import BaseModel

# ============================================================
# Configuration
# ============================================================
# ---- Configuration (override with environment variables, see .env.example) ----
_VENV_BIN = os.environ.get("RIPSTREAM_VENV_BIN", "/opt/streamrip-venv/bin")
RIP_BIN = os.environ.get("RIP_BIN", f"{_VENV_BIN}/rip")
YTDLP_BIN = os.environ.get("YTDLP_BIN", f"{_VENV_BIN}/yt-dlp")
# YouTube asks servers in data centers to "sign in to confirm you're not a bot":
# a cookies.txt exported from a logged-in browser gets past it (docs/TROUBLESHOOTING.md).
YTDLP_COOKIES = os.environ.get("YTDLP_COOKIES", "").strip()
# one YouTube / SoundCloud song may take this long (s) before it's given up
YTDLP_TIMEOUT = int(os.environ.get("YTDLP_TIMEOUT", "300") or 300)


def _ytdlp_cmd(*args) -> list:
    extra = ["--cookies", YTDLP_COOKIES] if YTDLP_COOKIES and os.path.isfile(YTDLP_COOKIES) else []
    return [YTDLP_BIN, *extra, *args]


YT_BOT_CHECK = "YouTube is blocking this server (\"confirm you're not a bot\"): set YTDLP_COOKIES to a cookies.txt from a logged-in browser. See Troubleshooting."
MUSIC_DIR = os.environ.get("MUSIC_DIR", "/var/lib/navidrome/music/FLAC")
NAVIDROME_URL = os.environ.get("NAVIDROME_URL", "http://localhost:4533")
NAVIDROME_DB = os.environ.get("NAVIDROME_DB", "/var/lib/navidrome/data/navidrome.db")
APK_PATH = os.environ.get("APK_PATH", "/opt/streamrip-web/dist/rip-stream.apk")
# How close a title/artist must be to accept a Deezer match (0-1).
MIN_MATCH_SCORE = float(os.environ.get("MIN_MATCH_SCORE", "0.55"))
# Where the music lives: "local" (a folder on this server) or "drive" (MUSIC_DIR is an
# rclone mount of Google Drive; docs/STORAGE.md). With "drive", new files are written
# to rclone's cache on this disk (DRIVE_CACHE_DIR) and uploaded in the background, and
# Navidrome is told to rescan (its file watcher doesn't see changes on a mount).
STORAGE = "drive" if os.environ.get("STORAGE", "local").strip().lower() == "drive" else "local"
DRIVE_CACHE_DIR = os.environ.get("DRIVE_CACHE_DIR", "").strip()
# A job doesn't start with less free space than this in MUSIC_DIR (MB).
MIN_FREE_MB = int(os.environ.get("MIN_FREE_MB", "300") or 0)
# Deezer download quality: 2 = FLAC, 1 = MP3 320, 0 = MP3 128 (empty = keep config).
DEEZER_QUALITY = os.environ.get("DEEZER_QUALITY", "").strip()
# streamrip quality per source: Tidal 0-3 (2 = FLAC 16/44.1, 3 = up to 24-bit),
# Qobuz 1-4 (2 = FLAC 16/44.1, 3 = 24/96, 4 = 24/192)
TIDAL_QUALITY = os.environ.get("TIDAL_QUALITY", "").strip()
QOBUZ_QUALITY = os.environ.get("QOBUZ_QUALITY", "").strip()
# Source used when the app / CLI doesn't pick one
DEFAULT_SOURCE = os.environ.get("DEFAULT_SOURCE", "deezer").strip().lower() or "deezer"
MAX_SEARCH_RESULTS = 5
SPOTIFY_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        "AppleWebKit/537.36 (KHTML, like Gecko) "
        "Chrome/126.0 Safari/537.36"
    ),
    "Accept": "text/html,application/xhtml+xml",
    "Accept-Language": "en-US,en;q=0.9",
}

app = FastAPI(title="streamrip-web")

CONNECTED_CLIENTS = set()
ACTIVE_TASKS = {}

# ============================================================
# Sessions (login via Navidrome + ARL Deezer par utilisateur)
# ============================================================
BASE_CONFIG_PATH = os.environ.get("STREAMRIP_CONFIG", "/root/.config/streamrip/config.toml")
SESSION_CONFIG_DIR = os.environ.get("SESSION_CONFIG_DIR", "/tmp/streamrip-sessions")
SESSION_TTL = 24 * 3600  # secondes

# token -> {user, navidrome_url, arl, config_path, ts}
SESSIONS = {}
STATIC_DIR = Path(os.environ.get("STATIC_DIR", Path(__file__).parent / "static")).resolve()


def purge_expired_sessions():
    now = time.time()
    for token in list(SESSIONS):
        if now - SESSIONS[token]["ts"] > SESSION_TTL:
            sess = SESSIONS.pop(token)
            try:
                os.unlink(sess["config_path"])
            except OSError:
                pass


def validate_navidrome(base_url: str, username: str, password: str):
    """Valide user/mdp contre l'API Subsonic d'une instance Navidrome.
    Retourne (ok, message d'erreur)."""
    base = (base_url or "").strip().rstrip("/")
    if not base:
        return False, "URL Navidrome manquante"
    if not base.startswith(("http://", "https://")):
        base = "https://" + base
    salt = secrets.token_hex(8)
    token = hashlib.md5((password + salt).encode()).hexdigest()
    try:
        r = requests.get(
            f"{base}/rest/ping.view",
            params={
                "u": username,
                "t": token,
                "s": salt,
                "v": "1.16.1",
                "c": "streamrip-web",
                "f": "json",
            },
            timeout=10,
        )
        resp = r.json().get("subsonic-response", {})
        if resp.get("status") == "ok":
            return True, ""
        return False, resp.get("error", {}).get("message", "identifiants invalides")
    except Exception as e:
        return False, f"Navidrome injoignable ({base}): {e}"


def validate_deezer_arl(arl: str):
    """Vérifie que l'ARL est une session Deezer valide (USER_ID != 0)."""
    arl = (arl or "").strip()
    if len(arl) < 100 or not re.fullmatch(r"[a-f0-9]+", arl):
        return False
    try:
        r = requests.post(
            "https://www.deezer.com/ajax/gw-light.php",
            params={
                "method": "deezer.getUserData",
                "input": 3,
                "api_version": "1.0",
                "api_token": "",
            },
            headers={
                "Cookie": f"arl={arl}",
                "User-Agent": SPOTIFY_HEADERS["User-Agent"],
            },
            json={},
            timeout=15,
        )
        if r.status_code != 200:
            return False
        user_id = r.json().get("results", {}).get("USER", {}).get("USER_ID", 0)
        return str(user_id) not in ("", "0", "None")
    except Exception:
        return False


def write_session_config(token: str, arl: str) -> str:
    """Genere une config streamrip dediee a la session, avec l'ARL de
    l'utilisateur (la config de base ne contient plus aucune ARL)."""
    template = Path(BASE_CONFIG_PATH).read_text(encoding="utf-8")
    content = re.sub(r'(?m)^arl\s*=.*$', f'arl = "{arl}"', template)
    # Every download of this login lands in MUSIC_DIR, whatever folder the base config names.
    content = _toml_set(content, "downloads", "folder", MUSIC_DIR)
    for section, q, allowed in (("deezer", DEEZER_QUALITY, "012"), ("tidal", TIDAL_QUALITY, "0123"),
                                ("qobuz", QOBUZ_QUALITY, "1234")):
        if q and len(q) == 1 and q in allowed:
            # only the `quality` line inside that section
            content = re.sub(rf'(?ms)^(\[{section}\][^\[]*?^quality\s*=\s*)\d+',
                             lambda m, q=q: m.group(1) + q, content)
    os.makedirs(SESSION_CONFIG_DIR, mode=0o700, exist_ok=True)
    path = os.path.join(SESSION_CONFIG_DIR, f"{token}.toml")
    with open(path, "w", encoding="utf-8") as f:
        f.write(content)
    os.chmod(path, 0o600)
    return path

import sys as _sys
if str(Path(__file__).resolve().parent) not in _sys.path:
    _sys.path.insert(0, str(Path(__file__).resolve().parent))
import media_sources as MEDIA  # noqa: E402  "share any video, get the song"

try:  # server-wide logins (scripts/setup.sh --accounts), see accounts.py
    import accounts as ACCOUNTS
except ImportError:  # pragma: no cover
    ACCOUNTS = None

SPOTIFY_CLIENT_ID = os.environ.get("SPOTIFY_CLIENT_ID", "")
SPOTIFY_CLIENT_SECRET = os.environ.get("SPOTIFY_CLIENT_SECRET", "")
_spotify_token = {"value": "", "expires": 0}


def get_spotify_api_token():
    import time
    now = time.time()
    if _spotify_token["value"] and now < _spotify_token["expires"]:
        return _spotify_token["value"]
    if not SPOTIFY_CLIENT_ID or not SPOTIFY_CLIENT_SECRET:
        return None
    try:
        r = requests.post(
            "https://accounts.spotify.com/api/token",
            data={"grant_type": "client_credentials"},
            auth=(SPOTIFY_CLIENT_ID, SPOTIFY_CLIENT_SECRET),
            timeout=15,
        )
        if r.status_code == 200:
            d = r.json()
            _spotify_token["value"] = d["access_token"]
            _spotify_token["expires"] = now + d.get("expires_in", 3600) - 60
            return d["access_token"]
    except Exception:
        pass
    return None


def _fetch_spotify_name(etype, sp_id, token):
    try:
        r = requests.get(
            f"https://api.spotify.com/v1/{etype}s/{sp_id}",
            params={"fields": "name"},
            headers={"Authorization": f"Bearer {token}"},
            timeout=10,
        )
        if r.status_code == 200:
            return r.json().get("name", "")
    except Exception:
        pass
    return ""


def _fetch_via_spotify_api(etype, sp_id, entity, access_token):
    name = entity.get("name") or entity.get("title", "?")
    if etype == "playlist":
        endpoint = f"https://api.spotify.com/v1/playlists/{sp_id}/tracks"
        fields = "items(track(name,artists(name),external_ids(isrc),duration_ms,is_local)),next"
    else:
        endpoint = f"https://api.spotify.com/v1/albums/{sp_id}/tracks"
        fields = "items(name,artists(name),external_ids(isrc)),next"

    all_tracks = []
    offset = 0
    while True:
        try:
            r = requests.get(
                endpoint,
                params={"limit": 100 if etype == "playlist" else 50, "offset": offset, "fields": fields},
                headers={"Authorization": f"Bearer {access_token}"},
                timeout=20,
            )
            if r.status_code != 200:
                break
            data = r.json()
            for item in data.get("items", []):
                track = item.get("track", item) if etype == "playlist" else item
                if track.get("name") and not track.get("is_local"):
                    all_tracks.append({
                        "name": track["name"],
                        "artists": [a["name"] for a in track.get("artists", [])],
                        "isrc": track.get("external_ids", {}).get("isrc", ""),
                        "duration": track.get("duration_ms", 0) / 1000,
                    })
            if not data.get("next"):
                break
            offset += 100 if etype == "playlist" else 50
        except Exception:
            break

    if not all_tracks:
        return {"error": "Spotify API returned no tracks"}
    return {"type": etype, "name": name, "tracks": all_tracks}


def deezer_search_by_isrc(isrc):
    try:
        url = f"https://api.deezer.com/track/isrc:{isrc}"
        req = urllib.request.Request(url, headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=10) as r:
            data = json.loads(r.read().decode("utf-8"))
            if "error" not in data:
                return data
    except Exception:
        pass
    return None


# ============================================================
# Spotify embed scraper (no credentials needed)
# ============================================================
async def get_spotify_metadata(spotify_url: str):
    sp_id = spotify_url.split("/")[-1].split("?")[0]

    # The server's Spotify login (setup.sh --accounts) can read private and
    # collaborative playlists; the app-only token can't.
    loop0 = asyncio.get_event_loop()
    user_token = await loop0.run_in_executor(None, ACCOUNTS.spotify_user_token) if ACCOUNTS else ""
    api_token = user_token or get_spotify_api_token()
    if user_token and "/playlist/" in spotify_url:
        result = _fetch_via_spotify_api(
            "playlist", sp_id,
            {"name": await loop0.run_in_executor(None, _fetch_spotify_name, "playlist", sp_id, user_token)
             or "Playlist"}, user_token)
        if "error" not in result:
            return result
        api_token = get_spotify_api_token()  # e.g. Spotify's own playlists: embed page below
    if api_token:
        loop = asyncio.get_event_loop()
        if "/playlist/" in spotify_url:
            name = await loop.run_in_executor(None, _fetch_spotify_name, "playlist", sp_id, api_token)
            result = _fetch_via_spotify_api("playlist", sp_id, {"name": name or "Playlist"}, api_token)
            if "error" not in result:
                return result
        elif "/album/" in spotify_url:
            name = await loop.run_in_executor(None, _fetch_spotify_name, "album", sp_id, api_token)
            result = _fetch_via_spotify_api("album", sp_id, {"name": name or "Album"}, api_token)
            if "error" not in result:
                return result
        elif "/track/" in spotify_url:
            def fetch_track():
                return requests.get(
                    f"https://api.spotify.com/v1/tracks/{sp_id}",
                    params={"fields": "name,artists(name),external_ids(isrc)"},
                    headers={"Authorization": f"Bearer {api_token}"},
                    timeout=15,
                )
            r = await loop.run_in_executor(None, fetch_track)
            if r.status_code == 200:
                t = r.json()
                return {
                    "type": "track",
                    "name": t.get("name", "?"),
                    "artists": [a["name"] for a in t.get("artists", [])],
                    "isrc": t.get("external_ids", {}).get("isrc", ""),
                }

    embed_url = spotify_url.replace(
        "open.spotify.com/", "open.spotify.com/embed/", 1
    ).split("?")[0]

    loop = asyncio.get_event_loop()

    def fetch():
        return requests.get(embed_url, headers=SPOTIFY_HEADERS, timeout=20)

    try:
        response = await loop.run_in_executor(None, fetch)
    except Exception as e:
        return {"error": f"HTTP error: {e}"}

    if response.status_code != 200:
        return {"error": f"Spotify returned HTTP {response.status_code}"}

    text = response.text
    m = re.search(
        r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', text, re.DOTALL
    )
    if not m:
        return {"error": "Could not find __NEXT_DATA__ on Spotify page"}

    try:
        data = json.loads(m.group(1))
    except json.JSONDecodeError as e:
        return {"error": f"JSON decode error: {e}"}

    access_token = None
    try:
        access_token = (
            data.get("props", {}).get("pageProps", {})
            .get("state", {}).get("settings", {})
            .get("session", {}).get("accessToken")
        )
    except (KeyError, TypeError, AttributeError):
        pass

    entity = (
        data.get("props", {})
        .get("pageProps", {})
        .get("state", {})
        .get("data", {})
        .get("entity")
    )
    if not entity:
        return {"error": "No entity in Spotify metadata"}

    etype = entity.get("type")
    sp_id = entity.get("uri", "").split(":")[-1] if entity.get("uri") else ""
    if not sp_id:
        parts = spotify_url.split("/")
        sp_id = parts[-1].split("?")[0] if parts else ""

    if etype in ("playlist", "album") and access_token and sp_id:
        enriched = _fetch_via_spotify_api(etype, sp_id, entity, access_token)
        if "error" not in enriched:
            return enriched

    return _normalize_spotify_entity(entity)


def _embed_artists(t):
    """Embed pages give artists either as a list or as a 'subtitle' string."""
    names = [a.get("name", "") for a in t.get("artists") or [] if isinstance(a, dict)]
    if not names and t.get("subtitle"):
        names = [x.strip() for x in re.split(r",\s*", t["subtitle"].replace("\u00a0", " ")) if x.strip()]
    return names


def _normalize_spotify_entity(entity):
    etype = entity.get("type")
    # Spotify embed met les donnees directement dans entity (pas dans entity.track)
    if etype == "track":
        return {
            "type": "track",
            "name": entity.get("name") or entity.get("title") or "?",
            "artists": _embed_artists(entity),
            "uri": entity.get("uri"),
        }
    if etype == "album":
        tracks = []
        raw_tracks = entity.get("tracks") or entity.get("trackList") or []
        for t in raw_tracks:
            tracks.append(
                {
                    "name": t.get("name") or t.get("title") or "?",
                    "artists": _embed_artists(t),
                    "isrc": "",
                    "duration": (t.get("duration") or 0) / 1000,
                }
            )
        return {
            "type": "album",
            "name": entity.get("name") or entity.get("title") or "?",
            "artists": _embed_artists(entity),
            "tracks": tracks,
        }
    if etype == "playlist":
        tracks = []
        raw_tracks = entity.get("trackList") or entity.get("tracks") or []
        for t in raw_tracks:
            # playlist items may be {track: {...}} or directly {...}
            sub = t.get("track", t) if isinstance(t, dict) else {}
            if sub.get("name") or sub.get("title"):
                tracks.append(
                    {
                        "name": sub.get("name") or sub.get("title"),
                        "artists": _embed_artists(sub),
                        "isrc": "",
                        "duration": (sub.get("duration") or 0) / 1000,
                    }
                )
        return {
            "type": "playlist",
            "name": entity.get("name") or entity.get("title") or "?",
            "tracks": tracks,
        }
    if etype == "artist":
        return {
            "type": "artist",
            "name": entity.get("name") or entity.get("title") or "?",
        }
    return {"error": f"Unsupported entity type: {etype}"}


# ============================================================
# Deezer search & matching
# ============================================================
def deezer_search_api(query: str, limit: int = 5):
    try:
        encoded = urllib.parse.quote(query)
        url = f"https://api.deezer.com/search?q={encoded}&limit={limit}"
        req = urllib.request.Request(
            url, headers={"User-Agent": "streamrip-web/1.0"}
        )
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8")).get("data", [])
    except Exception:
        return []


def deezer_search_artists(query: str, limit: int = 3):
    try:
        encoded = urllib.parse.quote(query)
        url = f"https://api.deezer.com/search/artist?q={encoded}&limit={limit}"
        req = urllib.request.Request(
            url, headers={"User-Agent": "streamrip-web/1.0"}
        )
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8")).get("data", [])
    except Exception:
        return []


def deezer_search_albums(query: str, limit: int = 3):
    try:
        encoded = urllib.parse.quote(query)
        url = f"https://api.deezer.com/search/album?q={encoded}&limit={limit}"
        req = urllib.request.Request(
            url, headers={"User-Agent": "streamrip-web/1.0"}
        )
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8")).get("data", [])
    except Exception:
        return []


def deezer_search_track(artist: str, title: str, limit: int = 5):
    """Recherche un track precis sur Deezer."""
    candidates = []
    for q in (
        f'artist:"{artist}" track:"{title}"',
        f"{artist} {title}",
    ):
        candidates = deezer_search_api(q, limit=limit)
        if candidates:
            break
    return candidates


def deezer_get_album_tracks(album_id, limit=200):
    try:
        url = f"https://api.deezer.com/album/{album_id}/tracks?limit={limit}"
        req = urllib.request.Request(url, headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8")).get("data", [])
    except Exception:
        return []


_TITLE_MODIFIERS = re.compile(
    r'\s*(?:\([^)]*\)|-?\s*(?:slowed|sped\s*up|remix|instrumental|live|acoustic|reverb|bass\s*boosted|radio\s*edit|extended|explicit).*)$',
    re.IGNORECASE,
)


def _clean_title(title):
    title = _TITLE_MODIFIERS.sub('', title)
    title = re.sub(r'\s*feat\.?\s.*$', '', title, flags=re.IGNORECASE)
    return title.strip()


def score_match(candidate, wanted_artist: str, wanted_title: str) -> float:
    da = candidate.get("artist", {}).get("name", "")
    dt = candidate.get("title", "")
    dt_clean = _clean_title(dt)
    wanted_clean = _clean_title(wanted_title)
    s_title = SequenceMatcher(None, dt_clean.lower(), wanted_clean.lower()).ratio()
    if not wanted_artist:
        s_full = SequenceMatcher(
            None, f"{da} {dt_clean}".lower(), wanted_clean.lower()
        ).ratio()
        return 0.7 * s_title + 0.3 * s_full - _version_penalty(dt, wanted_title)
    s_full = SequenceMatcher(
        None, f"{da} {dt_clean}".lower(), f"{wanted_artist} {wanted_clean}".lower()
    ).ratio()
    s_artist = SequenceMatcher(None, da.lower(), wanted_artist.lower()).ratio()
    return 0.5 * s_full + 0.25 * s_artist + 0.25 * s_title - _version_penalty(dt, wanted_title)


def find_best_match(candidates, wanted_artist: str, wanted_title: str):
    best = None
    best_score = 0.0
    for c in candidates:
        score = score_match(c, wanted_artist, wanted_title)
        if score > best_score:
            best_score = score
            best = c
    return best, best_score


CURRENT_JOB = contextvars.ContextVar("CURRENT_JOB", default=None)


def _track_proc(proc):
    job = CURRENT_JOB.get()
    if job is None:
        return
    job.setdefault("_procs", set()).add(proc)
    if job.get("paused"):
        _signal_procs(job, signal.SIGSTOP)


def _signal_procs(job, sig):
    for proc in list(job.get("_procs", ())):
        if proc.returncode is not None:
            job["_procs"].discard(proc)
            continue
        try:
            os.kill(proc.pid, sig)
        except ProcessLookupError:
            job["_procs"].discard(proc)


# ============================================================
# streamrip subprocess runner (real-time output)
# ============================================================
async def run_rip_url(url: str, send, label: str = "", config_path: str = None):
    """Lance 'rip url' et streame l'output en temps reel."""
    cmd = [RIP_BIN]
    if config_path:
        cmd += ["--config-path", config_path]
    cmd += ["--no-db", "--no-progress", "url", url]
    proc = await asyncio.create_subprocess_exec(
        *cmd,
        cwd=MUSIC_DIR,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.STDOUT,
    )
    _track_proc(proc)
    while True:
        line = await proc.stdout.readline()
        if not line:
            break
        text = line.decode("utf-8", errors="replace").rstrip()
        if text.strip():
            await send("progress", text)
    await proc.wait()
    return proc.returncode


async def run_rip_file(urls, send, config_path: str = None):
    """Lance 'rip file' pour bulk download."""
    if not urls:
        return 0
    urls_file = Path(f"/tmp/streamrip_urls_{secrets.token_hex(6)}.txt")
    urls_file.write_text("\n".join(urls) + "\n", encoding="utf-8")
    cmd = [RIP_BIN]
    if config_path:
        cmd += ["--config-path", config_path]
    cmd += ["--no-db", "--no-progress", "file", str(urls_file)]
    proc = await asyncio.create_subprocess_exec(
        *cmd,
        cwd=MUSIC_DIR,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.STDOUT,
    )
    _track_proc(proc)
    while True:
        line = await proc.stdout.readline()
        if not line:
            break
        text = line.decode("utf-8", errors="replace").rstrip()
        if text.strip():
            await send("progress", text)
    await proc.wait()
    urls_file.unlink(missing_ok=True)
    return proc.returncode


# ============================================================
# Navidrome rescan trigger
# ============================================================
def navidrome_start_scan(session) -> str:
    """Ask Navidrome to scan now (Subsonic startScan) with the login of this session.
    Returns "" when it started, else why not (startScan needs a Navidrome admin)."""
    auth = (session or {}).get("nd_auth")
    if not auth:
        return "no Navidrome login in this session"
    try:
        r = requests.get(f"{session['navidrome_url']}/rest/startScan.view", params={
            "u": session["user"], "t": auth[1], "s": auth[0], "v": "1.16.1",
            "c": "streamrip-web", "f": "json"}, timeout=10)
        resp = r.json().get("subsonic-response", {})
        if resp.get("status") == "ok":
            return ""
        return resp.get("error", {}).get("message", "refused")
    except Exception as e:
        return str(e)


async def trigger_navidrome_rescan(ws, session=None):
    """Local folder: Navidrome's watcher sees the new files (touching the folder helps
    inotify). Drive: a mount has no file events, so ask Navidrome to scan."""
    try:
        subprocess.run(["touch", MUSIC_DIR], check=False)
    except Exception:
        pass
    if STORAGE != "drive":
        await send_msg(ws, "info", "Navidrome rescan triggered (auto via watcher).")
        return
    why = await asyncio.get_event_loop().run_in_executor(
        None, navidrome_start_scan, session)
    if why:
        await send_msg(ws, "info", f"New songs show up at Navidrome's next scheduled scan ({why}).")
    else:
        await send_msg(ws, "info", "Navidrome rescan started.")


async def make_playlists_public(ws, expected_name=None, timeout=60):
    """Attend que Navidrome ait importe la playlist (scan termine), puis
    passe TOUTES les playlists en public. Sans l'attente, l'UPDATE s'execute
    avant que Navidrome n'ait cree la ligne => la nouvelle playlist restait
    privee. On sonde la DB jusqu'a ce que `expected_name` apparaisse."""
    job = getattr(ws, "job", None)
    if job is not None and job.get("public") is False:
        await send_msg(ws, "info", "Playlist kept private (as asked).")
        return
    import sqlite3 as _sqlite3
    _db = NAVIDROME_DB
    if not _db or not os.path.isfile(_db):
        await send_msg(ws, "info", "Navidrome DB not configured: playlist visibility left as is.")
        return
    loop = asyncio.get_event_loop()
    if expected_name:
        await send_msg(ws, "info", f"Waiting for Navidrome to import '{expected_name}'...")
        deadline = loop.time() + timeout
        appeared = False
        while loop.time() < deadline:
            try:
                _c = _sqlite3.connect(_db, timeout=5)
                row = _c.execute("SELECT 1 FROM playlist WHERE name=? LIMIT 1", (expected_name,)).fetchone()
                _c.close()
                if row:
                    appeared = True
                    break
            except Exception:
                pass
            await asyncio.sleep(2)
        if appeared:
            await send_msg(ws, "info", f"Playlist '{expected_name}' detected in DB.")
        else:
            await send_msg(ws, "info", f"'{expected_name}' not seen after {timeout}s, marking existing playlists public anyway.")
    try:
        _c = _sqlite3.connect(_db, timeout=10)
        if expected_name:
            _c.execute("UPDATE playlist SET public = 1 WHERE name = ?", (expected_name,))
        else:
            _c.execute("UPDATE playlist SET public = 1")
        n = _c.execute("SELECT changes()").fetchone()[0]
        _c.commit()
        _c.close()
        await send_msg(ws, "success", f"{n} playlist(s) set to public.")
    except Exception as e:
        await send_msg(ws, "error", f"Failed to set playlists public: {e}")


# ============================================================
# WebSocket Q&A state machine
# ============================================================
async def send_msg(ws, msg_type: str, text: str):
    await ws.send_json({"type": msg_type, "text": text})


async def ask(ws, prompt: str, options=None):
    msg = {"type": "prompt", "text": prompt}
    if options:
        msg["options"] = options
    await ws.send_json(msg)
    while True:
        try:
            response = await ws.receive_json()
        except WebSocketDisconnect:
            raise
        if response.get("type") == "response":
            return (response.get("value") or "").strip()


URL_IN_TEXT = re.compile(r"https?://[^\s<>\"']+")
SHORT_LINK_HOSTS = ("spotify.link", "deezer.page.link", "link.deezer.com", "dzr.page.link",
                    "youtu.be", "on.soundcloud.com", "tidal.link", "music.apple.com/link",
                    "a.co", "amzn.to", "shz.am", "lnk.to")


def extract_url(text: str):
    m = URL_IN_TEXT.search(text or "")
    return m.group(0).rstrip(".,;)") if m else None


def resolve_short_link(url: str) -> str:
    """Les apps partagent souvent des liens courts (spotify.link, deezer.page.link...)."""
    host = urllib.parse.urlparse(url).netloc.lower()
    if not any(h.split("/")[0] == host or host.endswith("." + h.split("/")[0]) for h in SHORT_LINK_HOSTS):
        return url
    try:
        r = requests.get(url, headers={"User-Agent": SPOTIFY_HEADERS["User-Agent"]},
                         timeout=15, allow_redirects=True)
        return r.url or url
    except Exception:
        return url


PAGE_UA = {"User-Agent": "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
                         "(KHTML, like Gecko) Chrome/131 Mobile Safari/537.36",
           "Accept-Language": "en"}
YTDLP_FIRST = ("youtube.com", "youtu.be", "soundcloud.com", "bandcamp.com",
               "mixcloud.com", "audiomack.com", "vimeo.com", "tiktok.com")


def _names(v):
    if isinstance(v, dict):
        v = [v]
    return [x.get("name", "") for x in (v or []) if isinstance(x, dict) and x.get("name")]


def _itunes_lookup(ids, entity=None):
    out = []
    for i in range(0, len(ids), 150):
        params = {"id": ",".join(ids[i:i + 150]), "country": "FR"}
        if entity:
            params["entity"] = entity
        try:
            r = requests.get("https://itunes.apple.com/lookup", params=params, timeout=20)
            out += r.json().get("results", [])
        except Exception:
            pass
    return [x for x in out if x.get("wrapperType") == "track"]


def _itunes_track(x):
    return {"name": x.get("trackName", ""), "artists": [x.get("artistName", "")],
            "isrc": "", "duration": (x.get("trackTimeMillis") or 0) // 1000}


def page_metadata(url: str):
    """Lit ce que la page d'une plateforme dit d'elle-meme (iTunes pour Apple
    Music, schema.org ld+json, sinon og:title). Marche pour Apple Music, Tidal,
    Amazon, Qobuz, Napster... -> {kind, name, artist, tracks}."""
    if "music.apple.com" in url:
        q = urllib.parse.parse_qs(urllib.parse.urlparse(url).query)
        m = re.search(r"/album/[^/]+/(\d+)", url)
        if q.get("i") or "/song/" in url or "/music-video/" in url:
            sid = q.get("i", [None])[0] or url.rstrip("/").split("/")[-1].split("?")[0]
            t = _itunes_lookup([sid])
            if t:
                return {"kind": "track", "name": t[0]["trackName"], "artist": t[0]["artistName"],
                        "tracks": [_itunes_track(t[0])]}
        elif m:
            t = _itunes_lookup([m.group(1)], entity="song")
            if t:
                return {"kind": "album", "name": t[0].get("collectionName", "Album"),
                        "artist": t[0].get("artistName", ""), "tracks": [_itunes_track(x) for x in t]}
    try:
        r = requests.get(url, headers=PAGE_UA, timeout=20)
        html = r.content.decode("utf-8", "replace")
    except Exception:
        return None
    import html as _html
    for block in re.findall(r'<script[^>]*application/ld\+json[^>]*>(.*?)</script>', html, re.S):
        try:
            data = json.loads(block)
        except ValueError:
            continue
        for node in (data if isinstance(data, list) else data.get("@graph", [data])):
            if not isinstance(node, dict):
                continue
            typ = node.get("@type")
            name = _html.unescape(node.get("name") or "")
            if typ in ("MusicRecording", "MusicComposition") and name:
                return {"kind": "track", "name": name, "artist": ", ".join(_names(node.get("byArtist"))),
                        "tracks": [{"name": name, "artists": _names(node.get("byArtist")),
                                    "isrc": node.get("isrcCode", "") or ""}]}
            if typ in ("MusicAlbum", "MusicPlaylist") and name:
                raw = node.get("track") or []
                if isinstance(raw, dict):
                    raw = [e.get("item", e) for e in raw.get("itemListElement", [])]
                tracks = [{"name": _html.unescape(t.get("name", "")), "artists": _names(t.get("byArtist")),
                           "isrc": t.get("isrcCode", "") or "", "url": t.get("url", "")}
                          for t in raw if isinstance(t, dict) and t.get("name")]
                apple_ids = [re.search(r"/song/[^/]*/(\d+)", t["url"]).group(1)
                             for t in tracks if re.search(r"music\.apple\.com/.*/song/[^/]*/\d+", t["url"])]
                if apple_ids and not any(t["artists"] for t in tracks):
                    tracks = [_itunes_track(x) for x in _itunes_lookup(apple_ids)]
                return {"kind": "album" if typ == "MusicAlbum" else "playlist", "name": name,
                        "artist": ", ".join(_names(node.get("byArtist"))), "tracks": tracks}
    og = dict(re.findall(r'<meta[^>]+property="og:(title|type)"[^>]+content="([^"]*)"', html))
    title = _html.unescape(og.get("title", ""))
    title = re.sub(r"\s+(on|sur)\s+(Apple\s*Music|TIDAL|Amazon Music|Qobuz|Napster|YouTube Music)$",
                   "", title, flags=re.IGNORECASE).strip()
    if title and og.get("type", "").startswith("music.song"):
        m = re.match(r"(.+?)\s+(?:by|par|de)\s+(.+)$", title)
        tr = ({"name": m.group(1), "artists": [m.group(2)], "isrc": ""} if m
              else {"name": title, "artists": [], "isrc": ""})
        return {"kind": "track", "name": tr["name"], "artist": ", ".join(tr["artists"]), "tracks": [tr]}
    return None


async def rip_album_by_name(ws, session, name, artist, fallback_tracks):
    """Album d'une autre plateforme : on prend l'album Deezer entier
    quand on le retrouve, sinon titre par titre."""
    loop = asyncio.get_event_loop()
    cands = await loop.run_in_executor(None, deezer_search_albums, f"{artist} {name}", 5)
    want = _clean_title(name).lower()
    for al in cands:
        same_title = SequenceMatcher(None, _clean_title(al.get("title", "")).lower(), want).ratio() > 0.8
        same_artist = _norm(artist.split(",")[0]) in _norm(al.get("artist", {}).get("name", ""))
        if same_title and same_artist:
            await send_msg(ws, "info", f"Album: {al['artist']['name']} - {al['title']}")
            await handle_deezer_url(ws, session, f"https://www.deezer.com/album/{al['id']}")
            return
    if not fallback_tracks:
        await send_msg(ws, "error", f"Album '{name}' by {artist} not found on Deezer.")
        return
    await download_tracks_from_spotify(ws, session, fallback_tracks)


def ytdlp_info(url: str):
    """Liste titres d'une playlist / d'un son via yt-dlp (YouTube, YT Music,
    SoundCloud, Bandcamp, Mixcloud...) sans rien telecharger."""
    try:
        out = subprocess.run(
            _ytdlp_cmd("-J", "--flat-playlist", "--no-warnings", url),
            capture_output=True, text=True, timeout=180,
        )
        if out.returncode != 0 or not out.stdout:
            return None
        return json.loads(out.stdout)
    except Exception:
        return None


def _ytdlp_entry_to_track(e: dict):
    title = (e.get("track") or e.get("title") or "").strip()
    if not title and e.get("url"):
        # SoundCloud sets only list URLs: the slug is the title.
        slug = urllib.parse.urlparse(e["url"]).path.rstrip("/").split("/")[-1]
        title = re.sub(r"-\d+$", "", slug).replace("-", " ").strip()
        if not e.get("artist") and e.get("album_artist"):
            e = {**e, "artist": e["album_artist"]}
    artist = (e.get("artist") or "").strip()
    if not artist and " - " not in title:
        artist = (e.get("channel") or e.get("uploader") or "").strip()
        artist = re.sub(r"\s*-\s*Topic$|VEVO$", "", artist).strip()
    title = re.sub(r"\s*[\(\[](official|lyric|audio|music|video|clip|hd|4k)[^\)\]]*[\)\]]", "",
                   title, flags=re.IGNORECASE).strip()
    title = re.sub(r"\s+(official\s+)?(music\s+)?(video|audio|lyrics?|visualizer|clip officiel)$", "",
                   title, flags=re.IGNORECASE).strip()
    if artist and title.lower().startswith(artist.lower() + " "):
        title = title[len(artist):].strip(" -–:")
    title = title.strip("'\"‘’“” ")
    url = e.get("webpage_url") or e.get("url") or ""
    if url and not url.startswith("http") and e.get("id"):
        url = f"https://www.youtube.com/watch?v={e['id']}"
    return {"name": title, "artists": [artist] if artist else [], "isrc": "",
            "duration": e.get("duration") or 0, "url": url}


def _norm(s: str) -> str:
    import unicodedata
    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode()
    return re.sub(r"[^a-z0-9]+", "", s.lower().replace("&", "and"))


def deezer_album_by_upc(upc: str):
    """Code-barres (UPC/EAN) -> id d'album Deezer : correspondance exacte."""
    upc = (upc or "").strip()
    if not upc.isdigit():
        return None
    for cand in dict.fromkeys([upc, upc.lstrip("0"), upc.zfill(12), upc.zfill(13)]):
        try:
            r = requests.get(f"https://api.deezer.com/album/upc:{cand}", timeout=10).json()
            if r.get("id"):
                return r["id"]
        except Exception:
            pass
    return None


def spotify_album_info(sp_id: str):
    token = get_spotify_api_token()
    if not token:
        return None
    try:
        r = requests.get(f"https://api.spotify.com/v1/albums/{sp_id}",
                         headers={"Authorization": f"Bearer {token}"}, timeout=15)
        if r.status_code != 200:
            return None
        d = r.json()
        return {"name": d["name"], "artist": ", ".join(a["name"] for a in d.get("artists", [])),
                "upc": d.get("external_ids", {}).get("upc", ""),
                "tracks": [{"name": t["name"], "artists": [a["name"] for a in t.get("artists", [])], "isrc": ""}
                           for t in d.get("tracks", {}).get("items", [])]}
    except Exception:
        return None


# Tidal: token public du lecteur web (lecture seule, metadonnees uniquement).
TIDAL_TOKEN = "CzET4vdadNUFQ5JU"


def _tidal(path, **params):
    r = requests.get(f"https://api.tidal.com/v1/{path}", headers={"x-tidal-token": TIDAL_TOKEN},
                     params={"countryCode": "FR", **params}, timeout=20)
    r.raise_for_status()
    return r.json()


def _tidal_track(t):
    return {"name": t.get("title", "") + (f" ({t['version']})" if t.get("version") else ""),
            "artists": [a["name"] for a in t.get("artists", [])] or [t.get("artist", {}).get("name", "")],
            "isrc": t.get("isrc", "") or "", "duration": t.get("duration", 0)}


def _tidal_paged(path):
    items, offset = [], 0
    while True:
        d = _tidal(path, limit=100, offset=offset)
        items += [i.get("item", i) for i in d.get("items", [])]
        offset += 100
        if offset >= d.get("totalNumberOfItems", 0) or not d.get("items"):
            return items


async def handle_tidal(ws, session, url: str) -> bool:
    m = (re.search(r"tidal\.com/(?:browse/)?(?:album/\d+/)(track|video)/(\d+)", url)
         or re.search(r"tidal\.com/(?:browse/)?(track|video|album|playlist|artist|mix)/([\w-]+)", url))
    if not m:
        return False
    kind, tid = m.groups()
    loop = asyncio.get_event_loop()
    run = lambda f, *a: loop.run_in_executor(None, f, *a)
    try:
        if kind == "video":   # music video: get the song itself
            v = await run(_tidal, f"videos/{tid}")
            artist = (v.get("artist") or {}).get("name") or ", ".join(_names(v.get("artists")))
            await send_msg(ws, "info", f"Track: {v['title']} by {artist} (from the music video)")
            await download_tracks_from_spotify(ws, session, [{"name": v["title"], "artists": [artist] if artist else [],
                                                             "isrc": "", "duration": v.get("duration") or 0}])
        elif kind == "track":
            t = await run(_tidal, f"tracks/{tid}")
            await send_msg(ws, "info", f"Track: {t['title']} by {t['artist']['name']}")
            await download_tracks_from_spotify(ws, session, [_tidal_track(t)])
        elif kind == "album":
            a = await run(_tidal, f"albums/{tid}")
            await send_msg(ws, "info", f"Album: {a['title']} by {a['artist']['name']}")
            dz = await run(deezer_album_by_upc, a.get("upc", ""))
            if dz:
                await send_msg(ws, "info", f"Exact match on Deezer (UPC {a['upc']})")
                await handle_deezer_url(ws, session, f"https://www.deezer.com/album/{dz}")
            else:
                tracks = [_tidal_track(t) for t in await run(_tidal_paged, f"albums/{tid}/items")]
                await rip_album_by_name(ws, session, a["title"], a["artist"]["name"], tracks)
        elif kind == "playlist":
            p = await run(_tidal, f"playlists/{tid}")
            tracks = [_tidal_track(t) for t in await run(_tidal_paged, f"playlists/{tid}/items")
                      if t.get("title")]
            await send_msg(ws, "info", f"Playlist: {p['title']} ({len(tracks)} tracks)")
            await download_tracks_from_spotify(ws, session, tracks, playlist_name=p["title"])
        elif kind == "mix":
            tracks = [_tidal_track(t) for t in await run(_tidal_paged, f"mixes/{tid}/items") if t.get("title")]
            await send_msg(ws, "info", f"Playlist: TIDAL Mix ({len(tracks)} tracks)")
            await download_tracks_from_spotify(ws, session, tracks, playlist_name="TIDAL Mix")
        else:
            a = await run(_tidal, f"artists/{tid}")
            await send_msg(ws, "info", f"Artist: {a['name']}")
            await rip_artist_by_name(ws, session, a["name"])
        return True
    except requests.RequestException as e:
        await send_msg(ws, "info", f"TIDAL API unavailable ({e}), reading the page instead...")
        return False


def _og(url: str, ua: str = None):
    """Balises OpenGraph d'une page (ua bot : beaucoup de sites ne les servent qu'aux robots)."""
    import html as _html
    try:
        r = requests.get(url, headers={"User-Agent": ua or PAGE_UA["User-Agent"], "Accept-Language": "en"},
                         timeout=20, allow_redirects=True)
        t = r.content.decode("utf-8", "replace")
    except Exception:
        return {}
    tags = {}
    for tag in re.findall(r"<meta\b[^>]*>", t):
        k = re.search(r'(?:property|name)="([^"]+)"', tag)
        v = re.search(r'content="([^"]*)"', tag)
        if k and v:
            tags.setdefault(k.group(1), _html.unescape(v.group(1)))
    return tags


FB_UA = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"


async def handle_qobuz(ws, session, url: str) -> bool:
    m = re.search(r"qobuz\.com/(?:[a-z]{2}-[a-z]{2}/)?(album|track|artist|playlists?|interpreter)/(?:[^/]+/)*?([\w]+)/?(?:\?|$)", url)
    if not m:
        return False
    kind, qid = m.groups()
    kind = {"interpreter": "artist", "playlists": "playlist"}.get(kind, kind)
    loop = asyncio.get_event_loop()
    og = await loop.run_in_executor(None, _og, f"https://open.qobuz.com/{kind}/{qid}", FB_UA)
    title = re.sub(r"\s+is on Qobuz\.com$", "", og.get("og:title", "")).strip()
    if not title:
        return False
    by = re.match(r"(.+?)\s+by\s+(.+)$", title)
    if kind == "album" and by:
        await send_msg(ws, "info", f"Album: {by.group(1)} by {by.group(2)}")
        await rip_album_by_name(ws, session, by.group(1), by.group(2), [])
    elif kind == "track" and by:
        await send_msg(ws, "info", f"Track: {title}")
        await download_tracks_from_spotify(ws, session, [{"name": by.group(1), "artists": [by.group(2)], "isrc": ""}])
    elif kind == "artist":
        await send_msg(ws, "info", f"Artist: {title}")
        await rip_artist_by_name(ws, session, title)
    else:
        tracks = await qobuz_playlist_tracks(session, qid)
        if tracks is None:
            await send_msg(ws, "error", f"Qobuz playlist '{title}': Qobuz only shows playlist tracks to "
                                        "signed-in users. Connect Qobuz (Settings → Sources) and share it again.")
        else:
            await send_msg(ws, "info", f"Playlist: {title} ({len(tracks)} tracks)")
            await download_tracks_from_spotify(ws, session, tracks, playlist_name=title)
    return True


async def qobuz_playlist_tracks(session, pid: str):
    """Tracks of a Qobuz playlist, read with the user's Qobuz login (None if not connected)."""
    cfg = (session or {}).get("config_path")
    if not cfg or not session_sources(cfg).get("qobuz"):
        return None
    client = None
    try:
        client = await _sr_client("qobuz", cfg)
        meta = await client.get_metadata(pid, "playlist")
        items = (meta.get("tracks") or {}).get("items") or []
        return [{"name": t.get("title", "") + (f" ({t['version']})" if t.get("version") else ""),
                 "artists": [(t.get("performer") or {}).get("name", "")],
                 "isrc": t.get("isrc", "") or "", "duration": t.get("duration", 0)}
                for t in items if t.get("title")]
    except Exception:
        return None
    finally:
        if client is not None:
            try:
                await client.session.close()
            except Exception:
                pass


async def handle_shazam(ws, session, url: str) -> bool:
    """Shazam song (/song/<Apple Music id>, old /track/<id>) or artist page."""
    loop = asyncio.get_event_loop()
    m = re.search(r"shazam\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(song|track|artist)/(?:[^/?]+/)?(\d+)", url)
    if not m:
        return False
    kind, sid = m.groups()
    og = await loop.run_in_executor(None, _og, url, FB_UA)
    title = re.sub(r":\s*Song Lyrics.*$|\s*-\s*Shazam$", "", og.get("og:title", "")).strip()
    if kind == "artist":
        name = title
        if not name:
            r = await loop.run_in_executor(None, lambda: requests.get(
                "https://itunes.apple.com/lookup", params={"id": sid}, timeout=15).json())
            name = ((r.get("results") or [{}])[0]).get("artistName", "")
        if not name:
            return False
        await send_msg(ws, "info", f"Artist: {name}")
        await rip_artist_by_name(ws, session, name)
        return True
    apple = re.search(r"/song/(\d+)", og.get("og:url", "") or url)
    t = await loop.run_in_executor(None, _itunes_lookup, [apple.group(1)]) if apple else []
    if t:
        track = _itunes_track(t[0])
    elif " - " in title:
        name, artist = title.rsplit(" - ", 1)
        track = {"name": name, "artists": [artist], "isrc": ""}
    else:
        return False
    await send_msg(ws, "info", f"Track: {track['name']} by {', '.join(track['artists'])}")
    await download_tracks_from_spotify(ws, session, [track])
    return True


async def handle_lastfm(ws, session, url: str) -> bool:
    path = urllib.parse.unquote_plus(urllib.parse.urlparse(url).path)
    m = re.match(r"^/(?:[a-z]{2}/)?music/([^/]+)(?:/(_)/([^/]+)|/([^/+][^/]*))?/?$", path)
    if not m:
        return False
    artist, _, track, album = m.groups()
    if track:
        await send_msg(ws, "info", f"Track: {track} by {artist}")
        await download_tracks_from_spotify(ws, session, [{"name": track, "artists": [artist], "isrc": ""}])
    elif album:
        await send_msg(ws, "info", f"Album: {album} by {artist}")
        await rip_album_by_name(ws, session, album, artist, [])
    else:
        await send_msg(ws, "info", f"Artist: {artist}")
        await rip_artist_by_name(ws, session, artist)
    return True


async def handle_apple_artist(ws, session, url: str) -> bool:
    m = re.search(r"music\.apple\.com/.*/artist/(?:[^/]+/)?(\d+)", url)
    if not m:
        return False
    try:
        r = requests.get("https://itunes.apple.com/lookup", params={"id": m.group(1)}, timeout=15).json()
        name = r["results"][0]["artistName"]
    except Exception:
        return False
    await send_msg(ws, "info", f"Artist: {name}")
    await rip_artist_by_name(ws, session, name)
    return True


def _is_artist_page(url: str) -> bool:
    u = urllib.parse.urlparse(url)
    host, parts = u.netloc.lower(), [p for p in u.path.split("/") if p]
    if "youtube.com" in host:
        return bool(parts) and (parts[0].startswith("@") or parts[0] in ("channel", "c", "user")) \
            and not any(p in ("playlist", "watch") for p in parts)
    if "soundcloud.com" in host:
        return len(parts) == 1 or (len(parts) == 2 and parts[1] in ("tracks", "albums", "sets", "popular-tracks"))
    if host.endswith("bandcamp.com"):
        return not parts or parts[0] == "music"
    if "audiomack.com" in host:
        return len(parts) == 1 or (len(parts) == 2 and parts[1] in ("songs", "albums", "playlists"))
    return False


def _artist_page_name(url: str):
    u = urllib.parse.urlparse(url)
    if "soundcloud.com" in u.netloc or "audiomack.com" in u.netloc:   # /artist/popular-tracks → /artist
        url = f"https://{u.netloc}/{[p for p in u.path.split('/') if p][0]}"
    if "audiomack.com" in u.netloc:
        return re.sub(r"\s*-\s*Listen Free on Audiomack$", "", _og(url, FB_UA).get("og:title", ""), flags=re.I).strip()
    info = ytdlp_info_items(url, 1)
    name = ""
    if info:
        name = info.get("channel") or info.get("uploader") or info.get("title") or ""
    if not name:
        name = _og(url).get("og:title", "")
    name = re.sub(r"^Discography of\s+|\s*-\s*(Videos|Home|Topic)$|\s*\((All|Tracks)\)$", "", name).strip()
    return name


def ytdlp_info_items(url: str, n: int):
    try:
        out = subprocess.run(_ytdlp_cmd("-J", "--flat-playlist", "--no-warnings",
                                        "--playlist-items", f"1:{n}", url), capture_output=True, text=True, timeout=120)
        return json.loads(out.stdout) if out.returncode == 0 and out.stdout else None
    except Exception:
        return None


async def handle_artist_page(ws, session, url: str) -> bool:
    loop = asyncio.get_event_loop()
    name = await loop.run_in_executor(None, _artist_page_name, url)
    if not name:
        return False
    await send_msg(ws, "info", f"Artist: {name}")
    if await rip_artist_by_name(ws, session, name, quiet_miss=True):
        return True
    await send_msg(ws, "info", f"'{name}' isn't an artist on Deezer: ripping the tracks on this page instead.")
    return False


SHARE_TEXT_RE = re.compile(
    r"^(?:check out|listen to|i'?m listening to|now playing:?|écoute|ecoute)\s+(.+?)\s+(?:by|de|par)\s+(.+?)"
    r"(?:\s+on\s+[A-Z][\w ]+)?[.!:]*$", re.IGNORECASE)


MB_UA = {"User-Agent": "RipStream/1.0 ( https://github.com/VikouOff/rip-stream )"}


def _mb(path: str, **params):
    params["fmt"] = "json"
    for _ in range(5):   # MusicBrainz allows ~1 request/second
        r = requests.get(f"https://musicbrainz.org/ws/2/{path}", params=params, headers=MB_UA, timeout=20)
        if r.status_code != 503:
            break
        time.sleep(2)
    r.raise_for_status()
    return r.json()


def _mb_credit(x) -> str:
    return "".join(c.get("name", "") + c.get("joinphrase", "") for c in x.get("artist-credit") or [])


async def handle_musicbrainz(ws, session, url: str) -> bool:
    m = re.search(r"musicbrainz\.org/(recording|release|release-group|artist|track)/([0-9a-f-]{36})", url)
    if not m:
        return False
    kind, mbid = m.groups()
    loop = asyncio.get_event_loop()
    run = lambda f, *a, **k: loop.run_in_executor(None, lambda: f(*a, **k))
    try:
        if kind == "artist":
            a = await run(_mb, f"artist/{mbid}")
            await send_msg(ws, "info", f"Artist: {a['name']}")
            await rip_artist_by_name(ws, session, a["name"])
        elif kind in ("release", "release-group"):
            r = await run(_mb, f"{kind}/{mbid}", inc="artist-credits")
            await send_msg(ws, "info", f"Album: {r['title']} by {_mb_credit(r)}")
            await rip_album_by_name(ws, session, r["title"], _mb_credit(r), [])
        else:
            if kind == "track":   # a track inside a release → its recording
                r = await run(_mb, "recording", query=f"tid:{mbid}", limit=1)
                mbid = (r.get("recordings") or [{}])[0].get("id", "")
            r = await run(_mb, f"recording/{mbid}", inc="artist-credits+isrcs")
            await send_msg(ws, "info", f"Track: {r['title']} by {_mb_credit(r)}")
            await download_tracks_from_spotify(ws, session, [{
                "name": r["title"], "artists": [c["name"] for c in r.get("artist-credit") or []],
                "isrc": (r.get("isrcs") or [""])[0], "duration": (r.get("length") or 0) // 1000}])
        return True
    except (requests.RequestException, KeyError, IndexError):
        return False


async def handle_amazon_asin(ws, session, url: str) -> bool:
    """Bare Amazon Music link (no share text): Amazon's page says nothing without
    a login, so look the album up on MusicBrainz by its Amazon ID (ASIN)."""
    m = re.search(r"/albums/([A-Z0-9]{10})", url)
    if not m:
        return False
    try:
        r = await asyncio.get_event_loop().run_in_executor(
            None, lambda: _mb("release", query=f"asin:{m.group(1)}", limit=1))
        rel = (r.get("releases") or [None])[0]
    except requests.RequestException:
        rel = None
    if not rel:
        return False
    await send_msg(ws, "info", f"Album: {rel['title']} by {_mb_credit(rel)}")
    await rip_album_by_name(ws, session, rel["title"], _mb_credit(rel), [])
    return True


ODESLI_HOSTS = ("song.link", "album.link", "artist.link", "odesli.co", "pods.link", "playlist.link")


def resolve_odesli(url: str) -> str:
    """song.link / album.link pages list the same music on every service: take one we read best."""
    try:
        html = requests.get(url, headers=PAGE_UA, timeout=20).text
    except requests.RequestException:
        return ""
    for pat in (r"https://www\.deezer\.com/(?:track|album|artist|playlist)/\d+",
                r"https://open\.spotify\.com/(?:track|album|artist|playlist)/\w+",
                r"https://tidal\.com/(?:browse/)?(?:track|album|artist)/\d+",
                r"https://music\.apple\.com/[^\"'\s<>\\]+"):
        m = re.search(pat, html)
        if m:
            return m.group(0)
    return ""


PODCAST_RE = re.compile(r"open\.spotify\.com/(?:episode|show)/|deezer\.com/(?:[a-z]{2}/)?(?:episode|show)/|"
                        r"podcasts\.apple\.com|music\.amazon\.[a-z.]+/podcasts/|music\.youtube\.com/podcast")


async def handle_any_url_or_text(ws, session, url: str, text: str):
    """Lien d'une plateforme qu'on ne sait pas lire : on tente le texte partage
    autour ('Check out X by Y on Amazon Music https://...')."""
    rest = URL_IN_TEXT.sub("", text).strip(" \n-–:")
    if re.search(r"/artists?/", url):
        a = re.match(r"^(?:check out|listen to|écoute|ecoute)\s+(.+?)(?:\s+on\s+[A-Z][\w ]+)?[.!:]*$", rest, re.I)
        if a:
            await send_msg(ws, "info", f"Artist: {a.group(1)}")
            await rip_artist_by_name(ws, session, a.group(1).strip(" \"'“”"))
            return True
    m = SHARE_TEXT_RE.match(rest) or re.match(r"(.+?)\s+(?:by|par|de)\s+(.+)$", rest)
    if rest and m:
        name, artist = m.group(1).strip(" \"'“”"), m.group(2).strip(" \"'“”")
        if re.search(r"/albums?/|/album\b", url):
            await send_msg(ws, "info", f"Album: {name} by {artist}")
            await rip_album_by_name(ws, session, name, artist, [])
        elif re.search(r"/artists?/", url):
            await rip_artist_by_name(ws, session, artist or name)
        else:
            await send_msg(ws, "info", f"Track: {name} by {artist}")
            await download_tracks_from_spotify(ws, session, [{"name": name, "artists": [artist], "isrc": ""}])
        return True
    return False


def _media_ytdlp(url: str):
    """yt-dlp's metadata for a video post (no download). Only its track /
    artist / album fields are used, never the video title or its audio."""
    try:
        out = subprocess.run(_ytdlp_cmd("-J", "--no-warnings", "--skip-download", url),
                             capture_output=True, text=True, timeout=40)
        return json.loads(out.stdout) if out.returncode == 0 and out.stdout else None
    except Exception:
        return None


async def handle_media(ws, session, url: str):
    """Short-video link (TikTok, Reels, Shorts...): download the song the
    platform says is in the video. Never the video's own audio."""
    loop = asyncio.get_event_loop()
    platform = MEDIA.platform_of(url)
    site = MEDIA.SITES.get(platform, ("this site", ""))[0]
    job = CURRENT_JOB.get()
    if job is not None:
        job["site"] = site
    await send_msg(ws, "info", f"Reading the song from this {site} video...")
    info = await loop.run_in_executor(None, _media_ytdlp, url)
    res = await loop.run_in_executor(None, MEDIA.find_song, url, info)
    if not res["found"]:
        if job is not None:
            job["kind"], job["title"] = "video", f"{res['site']} {res['kind']}"
        await send_msg(ws, "success", f"DONE. {res['reason']}.")
        return
    await send_msg(ws, "info", MEDIA.describe(res))
    t = {"name": res["title"], "artists": [res["artist"]] if res["artist"] else [], "isrc": ""}
    if res.get("album"):
        t["album"] = res["album"]
    await download_tracks_from_spotify(ws, session, [t])


async def handle_any_url(ws, session, url: str):
    """Lien d'une autre plateforme que Spotify / Deezer."""
    loop = asyncio.get_event_loop()
    host = urllib.parse.urlparse(url).netloc.lower()
    if MEDIA.platform_of(url):
        await handle_media(ws, session, url)
        return
    if "tidal.com" in host and await handle_tidal(ws, session, url):
        return
    if "qobuz.com" in host and await handle_qobuz(ws, session, url):
        return
    if ("last.fm" in host or "lastfm." in host) and await handle_lastfm(ws, session, url):
        return
    if "musicbrainz.org" in host and await handle_musicbrainz(ws, session, url):
        return
    if "music.apple.com" in host and "/artist/" in url and await handle_apple_artist(ws, session, url):
        return
    if _is_artist_page(url) and await handle_artist_page(ws, session, url):
        return
    meta = None
    if not any(host == h or host.endswith("." + h) for h in YTDLP_FIRST):
        await send_msg(ws, "info", "Reading the page...")
        meta = await loop.run_in_executor(None, page_metadata, url)
    if meta and meta["tracks"]:
        kind, name, artist = meta["kind"], meta["name"], meta.get("artist", "")
        label = {"track": "Track", "album": "Album", "playlist": "Playlist"}[kind]
        extra = f" by {artist}" if artist and kind != "playlist" else ""
        await send_msg(ws, "info", f"{label}: {name}{extra} ({len(meta['tracks'])} tracks)")
        if kind == "album" and artist:
            await rip_album_by_name(ws, session, name, artist, meta["tracks"])
        else:
            await download_tracks_from_spotify(ws, session, meta["tracks"],
                                               playlist_name=name if kind == "playlist" else None)
        return

    await send_msg(ws, "info", "Reading the link with yt-dlp...")
    info = await loop.run_in_executor(None, ytdlp_info, url)
    if not info:
        if await handle_any_url_or_text(ws, session, url, getattr(ws, "_shared_text", "") or ""):
            return
        # Protected uploads (SoundCloud DRM, Go+…): the page still names the song.
        og = await loop.run_in_executor(None, _og, url)
        title = (og.get("og:title") or "").strip()
        if title and og.get("og:type", "").startswith("music.song"):
            artist = og.get("twitter:audio:artist_name") or ""
            if not artist and og.get("soundcloud:user"):
                artist = og["soundcloud:user"].rstrip("/").split("/")[-1].replace("-", " ")
            t = {"name": title, "artists": [artist] if artist and " - " not in title else [], "isrc": ""}
            await send_msg(ws, "info", f"Track: {title}" + (f" by {artist}" if t["artists"] else "")
                           + " (can't be downloaded from this page, matching it instead)")
            await download_tracks_from_spotify(ws, session, [t])
            return
        if "amazon." in host and await handle_amazon_asin(ws, session, url):
            return
        if "amazon." in host and "/playlists/" in url:
            await send_msg(ws, "error", "Amazon Music playlists can't be read without an Amazon login. "
                                        "Share the songs or an album instead, or rebuild the playlist on Spotify/Deezer.")
            return
        if "amazon." in host:
            await send_msg(ws, "error", "Amazon doesn't show what this link is without an Amazon login. "
                                        "Share it from the Amazon Music app (it adds the title), or type 'Artist - Title'.")
            return
        await send_msg(ws, "error", "Unsupported link: no music found at this address. "
                                    "Try sharing it with its title (e.g. 'Song by Artist').")
        return
    entries = [e for e in (info.get("entries") or []) if e]
    # A discography page lists albums, not tracks: open each album.
    if entries and all(re.search(r"/(album|sets)/", e.get("url") or "") for e in entries):
        nested = []
        for e in entries[:40]:
            sub = await loop.run_in_executor(None, ytdlp_info, e["url"])
            nested += [x for x in (sub or {}).get("entries") or [] if x]
        entries = nested
        info = {**info, "title": None}
    if entries:
        tracks = [_ytdlp_entry_to_track(e) for e in entries]
        tracks = [t for t in tracks if t["name"]]
        name = re.sub(r"^Album\s*-\s*", "", info.get("title") or "")
        album_artist = next((e.get("album_artist") for e in entries
                             if e.get("album_type") == "album" and e.get("album_artist")), None)
        if not album_artist and re.search(r"bandcamp\.com/album/", url):
            m = re.match(r"(.+),\s+by\s+(.+)$", _og(url).get("og:title", ""))
            if m:
                name, album_artist = m.group(1), m.group(2)
        if ("list=OLAK5uy" in url or album_artist) and tracks:
            artist = album_artist or (tracks[0]["artists"] or [""])[0]
            await send_msg(ws, "info", f"Album: {name} by {artist} ({len(tracks)} tracks)")
            await rip_album_by_name(ws, session, name, artist, tracks)
            return
        await send_msg(ws, "info", f"Playlist: {name or 'Playlist'} ({len(tracks)} tracks)")
        await download_tracks_from_spotify(ws, session, tracks, playlist_name=name or None)
    else:
        t = _ytdlp_entry_to_track(info)
        await send_msg(ws, "info", f"Track: {t['name']} by {', '.join(t['artists']) or '?'}")
        await download_tracks_from_spotify(ws, session, [t])


async def handle_text_track(ws, session, text: str):
    """Texte partage sans lien exploitable : 'Titre by Artiste' (Shazam...)
    ou 'Artiste - Titre'. On cherche UN son, jamais une discographie."""
    text = re.sub(r"^I used Shazam to discover\s+", "", text.strip(), flags=re.IGNORECASE)
    text = URL_IN_TEXT.sub("", text).strip(" .")
    text = re.sub(r"\s+[–—]\s+", " - ", text)
    q = lambda x: x.strip(" \"'“”«»‘’")
    m = re.match(r"(.+?)\s+by\s+(.+)$", text, re.IGNORECASE)
    if m:
        track = {"name": q(m.group(1)), "artists": [q(m.group(2))], "isrc": ""}
    elif " - " in text:
        a, t = text.split(" - ", 1)
        track = {"name": q(t), "artists": [q(a)], "isrc": ""}
    else:
        track = {"name": q(text), "artists": [], "isrc": ""}
    await send_msg(ws, "info", f"Track: {text}")
    await download_tracks_from_spotify(ws, session, [track])


async def handle_setting(ws, session, user_input: str) -> bool:
    """Web terminal: 'format mp3', 'fallback off', 'source qobuz', 'settings'.
    They last for this login. Returns False when the text isn't one of them."""
    m = re.fullmatch(r"\s*(format|fallback|source|settings)(?:\s+(\S+))?\s*", user_input, re.I)
    if not m:
        return False
    key, val = m.group(1).lower(), (m.group(2) or "").lower()
    if key == "format" and val:
        if val not in FORMATS:
            await send_msg(ws, "error", "Format: flac, mp3 or flac+mp3")
            return True
        session["format"] = val
    elif key == "fallback" and val:
        if val not in ("on", "off"):
            await send_msg(ws, "error", "Fallback: on or off")
            return True
        session["fallback"] = val == "on"
    elif key == "source" and val:
        if val not in SOURCES:
            await send_msg(ws, "error", "Source: " + ", ".join(SOURCES))
            return True
        if not session_sources(session["config_path"]).get(val):
            await send_msg(ws, "error", f"{SOURCES[val]['name']} isn't connected for this login.")
            return True
        session["source"] = val
    await send_msg(ws, "info", f"Source: {SOURCES[_job_source(session)]['name']}  |  "
                               f"Format: {_job_format(session)}  |  "
                               f"Other sources: {'on' if _job_fallback(session) else 'off'}")
    return True


async def handle_input(ws, session, user_input: str):
    if not getattr(ws, "noninteractive", False) and await handle_setting(ws, session, user_input):
        return
    m = re.search(r"spotify:(track|album|playlist|artist):([A-Za-z0-9]+)", user_input)
    if m and "http" not in user_input:
        user_input = f"https://open.spotify.com/{m.group(1)}/{m.group(2)}"
    try:
        ws._shared_text = user_input
    except AttributeError:
        pass
    url = extract_url(user_input)
    if url:
        loop = asyncio.get_event_loop()
        url = await loop.run_in_executor(None, resolve_short_link, url)
        if MEDIA.is_short_link(url):  # vm.tiktok.com, t.co, redd.it, instagram /share/...
            url = await loop.run_in_executor(None, MEDIA.expand, url)
        url = re.sub(r"spotify\.com/intl-[a-z]{2}/", "spotify.com/", url)
        url = re.sub(r"open\.spotify\.com/embed/", "open.spotify.com/", url)
        url = re.sub(r"^https?://(?:itunes|geo\.music)\.apple\.com/(\w\w/)?(album|artist|song|playlist)/([^/]+/)?id(\d+)",
                     r"https://music.apple.com/\1\2/\3\4", url)
        if any(urllib.parse.urlparse(url).netloc.lower().endswith(h) for h in ODESLI_HOSTS):
            real = await loop.run_in_executor(None, resolve_odesli, url)
            if not real:
                await send_msg(ws, "error", "Couldn't read that song.link page: share the song from the music app instead.")
                return
            await send_msg(ws, "info", f"song.link → {real}")
            url = real
        if PODCAST_RE.search(url):
            await send_msg(ws, "error", "That's a podcast, not music: Rip Stream only downloads songs.")
            return
    src = _job_source(session)
    if url and ((src == "qobuz" and "qobuz.com" in url) or (src == "tidal" and "tidal.com" in url)):
        # A link from the chosen source itself: streamrip downloads it directly.
        if not session_sources(session["config_path"]).get(src):
            await send_msg(ws, "error", f"{SOURCES[src]['name']} isn't connected (Settings → Sources).")
            return
        if src == "tidal":
            await asyncio.get_event_loop().run_in_executor(None, tidal_refresh_if_needed, session["config_path"])
        await send_msg(ws, "info", f"Downloading: {url}")
        cfg = _source_config(session, src)
        try:
            code = await run_rip_url(url, lambda t, m: send_msg(ws, t, m), config_path=cfg)
        finally:
            Path(cfg).unlink(missing_ok=True)
        await send_msg(ws, "success" if code == 0 else "error",
                       "DONE. Download complete." if code == 0 else f"Download failed (exit code {code})")
        if code == 0:
            await trigger_navidrome_rescan(ws, session)
    elif url and "spotify.com" in url:
        await handle_spotify(ws, session, url)
    elif url and "deezer.com" in url:
        await handle_deezer_url(ws, session, url)
    elif url and "shazam.com" in url:
        if not await handle_shazam(ws, session, url):
            await handle_text_track(ws, session, user_input)
    elif url:
        await handle_any_url(ws, session, url)
    elif user_input.lower() in ("help", "?", "h"):
        await show_help(ws)
    elif user_input.lower() in ("quit", "exit", "q"):
        await send_msg(ws, "info", "Bye.")
        await ws.close()
    elif getattr(ws, "noninteractive", False):
        # App / background job: a typed or shared text is one song, never a discography pick.
        await handle_text_track(ws, session, user_input)
    else:
        await handle_search(ws, session, user_input)


async def show_help(ws):
    await send_msg(ws, "info", "Commands:")
    await send_msg(ws, "info", "  <Spotify URL>  - download track/album/playlist")
    await send_msg(ws, "info", "  <Deezer URL>   - download directly")
    await send_msg(ws, "info", "  <search text>  - search Deezer & pick")
    await send_msg(ws, "info", "  format flac|mp3|flac+mp3   - which files to keep")
    await send_msg(ws, "info", "  fallback on|off            - try other sources for missing songs")
    await send_msg(ws, "info", "  source deezer|qobuz|tidal|youtube|soundcloud")
    await send_msg(ws, "info", "  settings                   - show the current choice")
    await send_msg(ws, "info", "  help, quit")


def deezer_get_playlist_info(playlist_id):
    try:
        api_url = f"https://api.deezer.com/playlist/{playlist_id}"
        req = urllib.request.Request(api_url, headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=15) as r:
            data = json.loads(r.read().decode("utf-8"))
        name = data.get("title", "Deezer Playlist")
        tracks_raw = data.get("tracks", {}).get("data", [])
        tracks = []
        for t in tracks_raw:
            tracks.append({
                "id": t["id"],
                "name": t.get("title", "?"),
                "artist": t.get("artist", {}).get("name", "?"),
                "duration": t.get("duration", 0),
            })
        if data.get("nb_tracks", 0) > len(tracks_raw):
            offset = len(tracks_raw)
            while offset < data.get("nb_tracks", 0):
                try:
                    purl = f"https://api.deezer.com/playlist/{playlist_id}/tracks?index={offset}&limit=100"
                    preq = urllib.request.Request(purl, headers={"User-Agent": "streamrip-web/1.0"})
                    with urllib.request.urlopen(preq, timeout=15) as pr:
                        pdata = json.loads(pr.read().decode("utf-8"))
                    for t in pdata.get("data", []):
                        tracks.append({
                            "id": t["id"],
                            "name": t.get("title", "?"),
                            "artist": t.get("artist", {}).get("name", "?"),
                            "duration": t.get("duration", 0),
                        })
                    offset += 100
                    if not pdata.get("data"):
                        break
                except Exception:
                    break
        return name, tracks
    except Exception as e:
        return None, []


async def handle_deezer_url(ws, session, url: str):
    clean = re.sub(r'deezer\.com/[a-z]{2}/', 'deezer.com/', url)
    if "/artist/" in clean and _job_source(session) == "deezer":
        # a whole discography: streamrip downloads it directly
        await send_msg(ws, "info", f"Downloading: {clean}")
        cfg = _source_config(session, "deezer")
        try:
            code = await run_rip_url(clean, lambda t, m: send_msg(ws, t, m), config_path=cfg)
        finally:
            Path(cfg).unlink(missing_ok=True)
        if code == 0:
            await send_msg(ws, "success", "Download complete.")
            await trigger_navidrome_rescan(ws, session)
        else:
            await send_msg(ws, "error", f"Download failed (exit code {code})")
        return
    # tracks, albums, playlists: song by song, so missing ones can come from another source
    return await deezer_url_tracks(ws, session, clean)


async def handle_spotify(ws, session, spotify_url: str):
    if "/album/" in spotify_url:
        loop = asyncio.get_event_loop()
        sp_id = spotify_url.split("/album/")[-1].split("?")[0].split("/")[0]
        album = await loop.run_in_executor(None, spotify_album_info, sp_id)
        if album:
            await send_msg(ws, "info", f"Album: {album['name']} by {album['artist']}")
            dz = await loop.run_in_executor(None, deezer_album_by_upc, album.get("upc", ""))
            if dz:
                await send_msg(ws, "info", f"Exact match on Deezer (UPC {album['upc']})")
                await handle_deezer_url(ws, session, f"https://www.deezer.com/album/{dz}")
                return
            await rip_album_by_name(ws, session, album["name"], album["artist"], album["tracks"])
            return
    await send_msg(ws, "info", "Fetching Spotify metadata...")
    meta = await get_spotify_metadata(spotify_url)
    if "error" in meta:
        await send_msg(ws, "error", f"Spotify error: {meta['error']}")
        return

    mtype = meta["type"]
    if mtype == "track":
        artist = ", ".join(meta["artists"])
        await send_msg(
            ws,
            "info",
            f"Track: {meta['name']} by {artist}",
        )
        ans = await ask(ws, "Download this track? (y/n)", ["y", "n"])
        if ans.lower().startswith("y"):
            await download_tracks_from_spotify(ws, session, [meta])
    elif mtype == "album":
        artist = ", ".join(meta.get("artists", [])) or "?"
        await send_msg(
            ws,
            "info",
            f"Album: {meta['name']} by {artist} ({len(meta['tracks'])} tracks)",
        )
        ans = await ask(ws, "Download all? (y/n)", ["y", "n"])
        if ans.lower().startswith("y"):
            await download_tracks_from_spotify(ws, session, meta["tracks"])
    elif mtype == "playlist":
        await send_msg(ws, "info", f"Playlist: {meta['name']} ({len(meta['tracks'])} tracks)")
        _free_gb = library_space()[0] / (1024**3)
        _total_sec = sum(t.get("duration", 0) for t in meta["tracks"])
        _est_gb = (_total_sec * FLAC_MB_PER_SEC) / 1024
        await send_msg(ws, "info", f"Estimated size: ~{_est_gb:.1f} GB | Free space: {_free_gb:.0f} GB")
        if _est_gb > _free_gb:
            await send_msg(ws, "error", f"Not enough space! Need ~{_est_gb:.1f} GB but only {_free_gb:.0f} GB free.")
            return
        ans = await ask(ws, "Download all? (y/n)", ["y", "n"])
        if ans.lower().startswith("y"):
            await download_tracks_from_spotify(ws, session, meta["tracks"], playlist_name=meta["name"])
    elif mtype == "artist":
        await handle_spotify_artist(ws, session, meta["name"])
    else:
        await send_msg(ws, "error", f"Unknown Spotify type: {mtype}")
async def handle_spotify_artist(ws, session, name: str):
    return await rip_artist_by_name(ws, session, name)


async def rip_artist_by_name(ws, session, name: str, quiet_miss: bool = False) -> bool:
    """Discographie Deezer d'un artiste vu sur une autre plateforme. Le nom
    doit correspondre exactement (accents/ponctuation ignores) : mieux vaut
    echouer que telecharger la discographie d'un homonyme."""
    loop = asyncio.get_event_loop()
    name = re.sub(r"\s*-\s*Topic$|VEVO$|\s+on\s+\w+$", "", (name or "").strip()).strip()
    if not name:
        return False
    found = await loop.run_in_executor(None, deezer_search_artists, name, 10)
    exact = [a for a in found if _norm(a.get("name", "")) == _norm(name)]
    if not exact:
        if not quiet_miss:
            await send_msg(ws, "error", f"Artist '{name}' not found on Deezer.")
        return False
    artist = max(exact, key=lambda a: a.get("nb_fan", 0))
    nb_albums = artist.get("nb_album", 0) or 0
    size_mb = nb_albums * AVG_ALBUM_TRACKS * AVG_TRACK_SEC * FLAC_MB_PER_SEC
    await send_msg(ws, "info",
        f"Artist: {artist['name']} on Deezer ({nb_albums} albums, {format_size(size_mb)})")
    ans = await ask(ws, "Download all? (y/n)", ["y", "n"])
    if not ans.lower().startswith("y"):
        await send_msg(ws, "info", "Cancelled.")
        return True
    if _job_source(session) != "deezer":
        await rip_artist_other_source(ws, session, artist)
        return True
    t = await _download_artist_bg(artist, _source_config(session, "deezer"),
                                  log=lambda k, m: send_msg(ws, k, m), temp_config=True)
    await send_msg(ws, "success" if t["failed"] == 0 else "info",
        f"DONE. {t['completed']} downloaded, {t['failed']} failed.")
    await trigger_navidrome_rescan(ws, session)
    return True


# ============================================================
# Download sources: Deezer (default), Qobuz, Tidal, YouTube, SoundCloud
# ============================================================
SOURCES = {
    "deezer":     {"name": "Deezer",     "quality": "FLAC 16/44.1 (Premium) · MP3 128 (free)",
                   "needs": "Deezer ARL (every account)"},
    "qobuz":      {"name": "Qobuz",      "quality": "FLAC up to 24-bit/192 kHz",
                   "needs": "Qobuz Studio/Sublime subscription (email + password)"},
    "tidal":      {"name": "Tidal",      "quality": "FLAC 16/44.1, up to 24-bit (HiFi Plus)",
                   "needs": "Tidal subscription (log in once: app Settings or `rip-stream --tidal-login`)"},
    "youtube":    {"name": "YouTube",    "quality": "lossy ~128-160 kbps, saved as MP3",
                   "needs": "nothing, free"},
    "soundcloud": {"name": "SoundCloud", "quality": "lossy 128 kbps, saved as MP3, Go+ tracks = 30 s preview",
                   "needs": "nothing, free"},
}
AUDIO_EXTS = (".flac", ".mp3", ".m4a", ".opus", ".ogg", ".webm")

# What ends up in the library: flac = lossless only (a lossy file is thrown away
# and the next source is tried) · mp3 = MP3 320 everywhere · flac+mp3 = FLAC when
# the source has it, else MP3 (YouTube / SoundCloud audio is converted to MP3).
FORMATS = {"flac": "FLAC only", "mp3": "MP3 only", "flac+mp3": "FLAC + MP3"}
DEFAULT_FORMAT = os.environ.get("DEFAULT_FORMAT", "flac+mp3").strip().lower()
# A song not found / not available / not downloaded on the chosen source is
# tried on the next one: your other services first, then YouTube, SoundCloud.
FALLBACK = os.environ.get("FALLBACK", "1").strip().lower() not in ("0", "false", "no", "off")
FALLBACK_ORDER = ("qobuz", "tidal", "deezer", "youtube", "soundcloud")
LOSSY_ONLY = ("youtube", "soundcloud")


def _toml_value(v):
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, (int, float)):
        return str(v)
    return json.dumps(str(v))


def _toml_set(content: str, section: str, key: str, value) -> str:
    """Set `key` inside `[section]` of a streamrip config (keeps everything else)."""
    pat = re.compile(rf'(?ms)^(\[{re.escape(section)}\][^\[]*?^{re.escape(key)}\s*=\s*)[^\n]*')
    return pat.sub(lambda m: m.group(1) + _toml_value(value), content, count=1)


def update_session_config(path: str, section: str, values: dict):
    content = Path(path).read_text(encoding="utf-8")
    for k, v in values.items():
        content = _toml_set(content, section, k, v)
    Path(path).write_text(content, encoding="utf-8")


def session_sources(config_path: str) -> dict:
    """Which sources this login can use."""
    try:
        content = Path(config_path).read_text(encoding="utf-8")
    except OSError:
        content = ""
    def val(section, key):
        m = re.search(rf'(?ms)^\[{section}\][^\[]*?^{key}\s*=\s*"([^"]*)"', content)
        return m.group(1) if m else ""
    return {
        "deezer": bool(val("deezer", "arl")),
        "qobuz": bool(val("qobuz", "email_or_userid") and val("qobuz", "password_or_token")),
        "tidal": bool(val("tidal", "access_token")),
        "youtube": True,
        "soundcloud": True,
    }


def _job_source(session) -> str:
    return (session or {}).get("source") or (DEFAULT_SOURCE if DEFAULT_SOURCE in SOURCES else "deezer")


def _job_format(session) -> str:
    f = ((session or {}).get("format") or DEFAULT_FORMAT).lower()
    return f if f in FORMATS else "flac+mp3"


def _job_fallback(session) -> bool:
    v = (session or {}).get("fallback")
    return FALLBACK if v is None else bool(v)


_ARL_CACHE = {}


def deezer_account(arl: str) -> dict:
    """{"ok": login works, "flac": the plan has FLAC, "plan": name}; ok=None when Deezer
    can't be reached (then nothing is skipped). Cached 10 min per ARL."""
    hit = _ARL_CACHE.get(arl)
    if hit and time.time() - hit[0] < 600:
        return hit[1]
    res = {"ok": None, "flac": None, "plan": ""}
    try:
        r = requests.post("https://www.deezer.com/ajax/gw-light.php",
                          params={"method": "deezer.getUserData", "input": "3", "api_version": "1.0", "api_token": ""},
                          cookies={"arl": arl}, timeout=10).json()["results"]
        user = r.get("USER") or {}
        res = {"ok": bool(user.get("USER_ID")), "plan": r.get("OFFER_NAME") or "",
               "flac": bool((user.get("OPTIONS") or {}).get("web_lossless"))}
        _ARL_CACHE[arl] = (time.time(), res)
    except Exception:
        pass
    return res


def source_chain(session) -> list:
    """Sources to try in order: the chosen one, then (fallback on) the others this
    login can use. FLAC only leaves out YouTube and SoundCloud (lossy)."""
    avail = session_sources(session["config_path"])
    primary = _job_source(session)
    order = [primary] + ([s for s in FALLBACK_ORDER if s != primary] if _job_fallback(session) else [])
    flac = _job_format(session) == "flac"
    return [s for s in order if avail.get(s) and not (flac and s in LOSSY_ONLY)]


def _toml_get(content: str, section: str, key: str) -> str:
    m = re.search(rf'(?ms)^\[{re.escape(section)}\][^\[]*?^{re.escape(key)}\s*=\s*"?([^"\n]*)"?', content)
    return m.group(1).strip() if m else ""


def _source_config(session, source: str) -> str:
    """A copy of the session's streamrip config for this job: files go to MUSIC_DIR
    (the folder checked afterwards), quality (and MP3 conversion for Tidal) per format."""
    fmt = _job_format(session)
    path = session["config_path"]
    content = _toml_set(Path(path).read_text(encoding="utf-8"), "downloads", "folder", MUSIC_DIR)
    def q(section, default):
        v = _toml_get(content, section, "quality")
        return int(v) if v.isdigit() else default
    if fmt == "flac+mp3":  # the session's own quality
        quality, convert = None, False
    elif fmt == "flac":   # deezer 2 = FLAC · qobuz 2-4 = FLAC · tidal 2-3 = FLAC
        quality = {"deezer": 2, "qobuz": max(q("qobuz", 3), 2), "tidal": max(q("tidal", 3), 2)}[source]
        convert = False
    else:               # deezer 1 / qobuz 1 = MP3 320 · Tidal has no MP3: FLAC converted to MP3 320
        quality = {"deezer": 1, "qobuz": 1, "tidal": 2}[source]
        convert = source == "tidal"
    if quality is not None:
        content = _toml_set(content, source, "quality", quality)
    content = _toml_set(content, "conversion", "enabled", convert)
    if convert:
        content = _toml_set(content, "conversion", "codec", "MP3")
        content = _toml_set(content, "conversion", "lossy_bitrate", 320)
    # one file per download: two downloads of the same login never share (or delete) one
    out = f"{path[:-5] if path.endswith('.toml') else path}.{source}-{fmt.replace('+', '')}-{uuid.uuid4().hex[:8]}.toml"
    Path(out).write_text(content, encoding="utf-8")
    os.chmod(out, 0o600)
    return out


async def _sr_client(source: str, config_path: str):
    """Logged-in streamrip client for Qobuz / Tidal using the session config."""
    from streamrip.config import Config
    from streamrip.client import QobuzClient, TidalClient
    if source == "tidal":
        tidal_refresh_if_needed(config_path)
    cfg = Config(config_path)
    client = QobuzClient(cfg) if source == "qobuz" else TidalClient(cfg)
    await client.login()
    if source == "tidal":  # keep a refreshed token for the next jobs
        c = cfg.session.tidal
        update_session_config(config_path, "tidal",
                              {"access_token": c.access_token, "token_expiry": str(c.token_expiry)})
    return client


async def qobuz_check_login(email: str, password_md5: str, config_path: str):
    """(ok, message). Validates Qobuz credentials (free accounts can't download)."""
    try:
        client = await _sr_client("qobuz", config_path)
        await client.session.close()
        return True, ""
    except Exception as e:
        name = e.__class__.__name__
        if name == "IneligibleError":
            return False, "Qobuz: free accounts can't download, a Studio/Sublime subscription is needed"
        if name in ("AuthenticationError", "MissingCredentialsError"):
            return False, "Qobuz: wrong email or password"
        return False, f"Qobuz: login failed ({name})"


def _sr_items(source: str, resp) -> list:
    """Normalise Qobuz/Tidal track search results to the Deezer-like shape score_match expects."""
    out = []
    if source == "qobuz":
        items = [it for page in (resp or []) for it in page.get("tracks", {}).get("items", [])]
        for t in items:
            title = t.get("title", "") + (f" ({t['version']})" if t.get("version") else "")
            out.append({"id": t.get("id"), "title": title, "isrc": t.get("isrc", ""),
                        "artist": {"name": (t.get("performer") or {}).get("name", "")},
                        "streamable": t.get("streamable", True)})
    else:
        for t in (resp or {}).get("items", []):
            title = t.get("title", "") + (f" ({t['version']})" if t.get("version") else "")
            out.append({"id": t.get("id"), "title": title, "isrc": t.get("isrc", ""),
                        "artist": {"name": ((t.get("artists") or [{}])[0]).get("name", "")},
                        "streamable": t.get("streamReady", True)})
    return [c for c in out if c["id"] and c.get("streamable", True)]


async def _sr_search(client, source: str, query: str) -> list:
    if source == "qobuz":
        return _sr_items(source, await client.search("track", query, limit=10))
    resp = await client._api_request("search/tracks", params={"query": query, "limit": 10})
    return _sr_items(source, resp)


def _sr_track_url(source: str, tid) -> str:
    return (f"https://open.qobuz.com/track/{tid}" if source == "qobuz"
            else f"https://tidal.com/browse/track/{tid}")


def _split_artist_title(t: dict):
    raw_artists = [a for a in t.get("artists", []) if a and a.strip()]
    artist = ", ".join(raw_artists) if raw_artists else ""
    title = t["name"]
    if not artist and " - " in title:
        parts = title.split(" - ", 1)
        if len(_clean_title(parts[1])) >= 3:
            artist, title = parts[0].strip(), parts[1].strip()
    if title.lower().endswith((".wav", ".mp3", ".flac", ".m4a")):
        title = title.rsplit(".", 1)[0]
    return artist, title


_VERSION_WORDS = re.compile(
    r"\b(remix|rmx|mix|edit|live|extended|acoustic|instrumental|karaoke|cover|sped\s*up|slowed|"
    r"nightcore|8d|reverb|bass\s*boosted|demo|session|version|ver\.|loop|1\s*hour|10\s*hours?)\b", re.I)


def _version_penalty(found: str, wanted: str) -> float:
    """Lower the score of a remix / live / sped-up... version nobody asked for."""
    extra = {w.lower() for w in _VERSION_WORDS.findall(found or "")} - \
            {w.lower() for w in _VERSION_WORDS.findall(wanted or "")}
    return 0.15 if extra else 0.0


def _yt_search(source: str, artist: str, title: str) -> list:
    """Ranked YouTube / SoundCloud results for a song: [(url, display, score), ...],
    only those above MIN_MATCH_SCORE. YouTube's "Artist - Topic" audio is preferred."""
    q = f"{artist} - {title}" if artist else title
    prefix = "ytsearch6:" if source == "youtube" else "scsearch8:"
    info = ytdlp_info(prefix + q)
    ranked = []
    for e in (info or {}).get("entries") or []:
        url = e.get("url") or e.get("webpage_url")
        if not url:
            continue
        if source == "youtube" and not url.startswith("http"):
            url = f"https://www.youtube.com/watch?v={e.get('id')}"
        if source == "soundcloud" and 0 < (e.get("duration") or 0) <= 31:
            continue  # SoundCloud Go+ tracks only give a 30 s preview
        tr = _ytdlp_entry_to_track(e)
        channel = (e.get("channel") or e.get("uploader") or "")
        # "joji - thom" → joji / thom, not the uploader; but "Beat (FREE DOWNLOAD - Royalty Free)"
        # is one title by the uploader: both readings are scored, the better one wins
        score, cand = -1.0, None
        for c_artist, c_title in {_split_artist_title(tr), (channel, tr["name"])}:
            c = {"id": url, "title": c_title, "artist": {"name": c_artist or channel}}
            sc = find_best_match([c], artist, title)[1]
            if sc > score:
                score, cand = sc, c
        if _version_penalty(cand["title"], title):
            continue
        if score >= MIN_MATCH_SCORE:
            bonus = 0.06 if channel.endswith("- Topic") else 0
            ranked.append((score + bonus, url, f"{cand['artist']['name']} - {cand['title']}", score))
    ranked.sort(key=lambda r: -r[0])
    return [(url, disp, score) for _, url, disp, score in ranked]


def glob_escape(s: str) -> str:
    import glob as _glob
    return _glob.escape(s)


def _safe_filename(s: str) -> str:
    return re.sub(r'[/\\:*?"<>|]', "", s).strip()[:150] or "track"


class YouTubeBlocked(Exception):
    """YouTube's bot check: every other YouTube download of this job would fail too."""


async def _yt_download(ws, url: str, artist: str, title: str, album: str = "", mp3: bool = False):
    """Download one song with yt-dlp into MUSIC_DIR and tag it. Returns the file name or None."""
    base = _safe_filename(f"{artist} - {title}" if artist else title)
    for ext in AUDIO_EXTS:
        if os.path.exists(os.path.join(MUSIC_DIR, base + ext)):
            await send_msg(ws, "info", "    already downloaded")
            return base + ext
    cmd = _ytdlp_cmd("-f", "bestaudio/best", "-x", "--no-playlist", "--no-progress",
                     *(["--audio-format", "mp3", "--audio-quality", "0"] if mp3 else []),
                     "--embed-metadata", "--print", "after_move:filepath",
                     "-o", os.path.join(MUSIC_DIR, base + ".%(ext)s"), url)
    proc = await asyncio.create_subprocess_exec(
        *cmd, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
    _track_proc(proc)
    try:  # a stuck download (throttling, a hung connection) must not block the whole job
        out, err = await asyncio.wait_for(proc.communicate(), YTDLP_TIMEOUT)
    except asyncio.TimeoutError:
        proc.kill()
        await proc.wait()
        out, err = b"", f"ERROR: took more than {YTDLP_TIMEOUT} s, stopped".encode()
    path = (out.decode(errors="replace").strip().splitlines() or [""])[-1]
    if proc.returncode != 0 or not path or not os.path.exists(path):
        for f in Path(MUSIC_DIR).glob(glob_escape(base) + ".*"):  # no half-done files
            f.unlink(missing_ok=True)
        lines = err.decode(errors="replace").strip().splitlines()
        msg = next((l for l in reversed(lines) if l.startswith("ERROR")), lines[-1] if lines else
                   "no audio file was produced (protected or preview-only upload)")
        msg = re.sub(r"^ERROR:\s*(\[\w+\]\s*[\w%:-]+:\s*)?", "", msg)
        if "DRM" in msg:
            msg = "DRM-protected upload (label release), skipped"
        if "not a bot" in msg or "Sign in to confirm" in msg:
            await send_msg(ws, "error", "    " + YT_BOT_CHECK)
            raise YouTubeBlocked()
        await send_msg(ws, "error", f"    can't download: {msg[:140]}")
        return None
    try:  # clean tags so Navidrome groups it properly
        import mutagen
        f = mutagen.File(path, easy=True)
        if f is not None:
            if artist:
                f["artist"] = artist
            f["title"] = title
            if album:
                f["album"] = album
            f.save()
    except Exception:
        pass
    return os.path.basename(path)


def _write_m3u(names, playlist_name):
    """Write MUSIC_DIR/<playlist>.m3u8 from "Artist - Title" names. Returns the safe name."""
    all_audio = set(f for f in os.listdir(MUSIC_DIR) if f.endswith(AUDIO_EXTS))
    entries = []
    for name in names:
        found = next((name + ext for ext in AUDIO_EXTS if name + ext in all_audio), None)
        if not found:
            prefix = name[:20].lower()
            found = next((f for f in sorted(all_audio) if f.lower().startswith(prefix)), None)
        entries.append(found or f"{name}.flac")
    safe_name = re.sub(r'\.(wav|mp3|flac|m4a|ogg)$', '', playlist_name, flags=re.IGNORECASE)
    safe_name = re.sub(r'[/\\:*?"<>|]', '-', safe_name).strip()[:80] or "playlist"
    with open(os.path.join(MUSIC_DIR, f"{safe_name}.m3u8"), "w", encoding="utf-8") as f:
        f.write("#EXTM3U\n")
        for pf in entries:
            f.write(f"#EXTINF:-1,{pf.rsplit('.', 1)[0]}\n{pf}\n")
    return safe_name, len(entries)


def _audio_files() -> set:
    try:
        return {f for f in os.listdir(MUSIC_DIR) if f.lower().endswith(AUDIO_EXTS)}
    except OSError:
        return set()


def _match_file(name: str, files) -> str:
    """The file written for "Artist - Title" (names get sanitized / truncated on disk)."""
    for ext in AUDIO_EXTS:
        if name + ext in files:
            return name + ext
    want = _norm(name)
    if len(want) < 3:
        return None
    near = None
    for f in sorted(files):
        stem = _norm(f.rsplit(".", 1)[0])
        if stem == want:
            return f
        if near is None and min(len(stem), len(want)) >= 12 and (stem.startswith(want[:40]) or want.startswith(stem)):
            near = f
    return near


async def _match_track(source: str, client, t: dict):
    """(track id, "Artist - Title" as it will be named, score) on Deezer / Qobuz / Tidal, or None."""
    loop = asyncio.get_event_loop()
    artist, title = _split_artist_title(t)
    isrc = (t.get("isrc") or "").upper()
    if source == "deezer":
        if t.get("dz_id"):
            return t["dz_id"], f"{artist} - {title}", 1.0
        if isrc:
            dz = await loop.run_in_executor(None, deezer_search_by_isrc, isrc)
            if dz:
                return dz["id"], f"{dz['artist']['name']} - {dz['title']}", 1.0
        if artist:
            cands = await loop.run_in_executor(None, deezer_search_track, artist, title)
        else:
            cands = (await loop.run_in_executor(None, deezer_search_api, f'track:"{title}"', 5)
                     or await loop.run_in_executor(None, deezer_search_api, title, 5))
    else:
        cands = []
        if isrc:
            exact = [c for c in await _sr_search(client, source, isrc) if (c.get("isrc") or "").upper() == isrc]
            if exact:
                c = exact[0]
                return c["id"], f"{c['artist']['name']} - {c['title']}", 1.0
        cands = await _sr_search(client, source, f"{artist} {title}".strip())
    if not cands:
        return None
    best, score = find_best_match(cands, artist, title)
    if score < MIN_MATCH_SCORE:
        return None
    return best["id"], f"{best['artist']['name']} - {best['title']}", score


def _deezer_readable(tid) -> bool:
    try:
        req = urllib.request.Request(f"https://api.deezer.com/track/{tid}", headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=8) as r:
            return json.loads(r.read().decode()).get("readable", True)
    except Exception:
        return True


async def _download_on(ws, session, source: str, items, first: bool, total: int, fmt: str) -> dict:
    """Match and download `items` [(index, track, display)] on one source.
    Returns {index: file name} for the songs now in MUSIC_DIR."""
    label = SOURCES[source]["name"]
    loop = asyncio.get_event_loop()
    got = {}

    def line(i, display):  # "[3/12] ..." drives the app's progress; later passes don't reset it
        return f"[{i + 1}/{total}] {display}" if first else f"{label}: {display}"

    if source in LOSSY_ONLY:  # YouTube / SoundCloud through yt-dlp, one song at a time
        host = "soundcloud.com" if source == "soundcloud" else "youtu"
        for i, t, display in items:
            await send_msg(ws, "info", line(i, display))
            artist, title = _split_artist_title(t)
            if host in (t.get("url") or ""):  # the shared link itself, whichever pass this is
                hits = [(t["url"], display, 1.0)]
            else:
                hits = await loop.run_in_executor(None, _yt_search, source, artist, title)
            if not hits:
                await send_msg(ws, "error", f"    not found on {label}")
                continue
            try:
                for url, disp, score in hits[:3]:  # next best if one is blocked (DRM, region...)
                    await send_msg(ws, "info", f"    match: {disp} ({score:.2f})")
                    fname = await _yt_download(ws, url, artist, title, t.get("album", ""), mp3=True)
                    if fname:
                        got[i] = fname
                        break
            except YouTubeBlocked:
                await send_msg(ws, "error", f"    skipping {label} for the other songs of this job")
                return got
        return got

    client = None
    if source != "deezer":
        try:
            client = await _sr_client(source, session["config_path"])
        except Exception as e:
            await send_msg(ws, "error", f"{label} login failed ({e.__class__.__name__}): reconnect it in Settings → Sources.")
            return got
    matched = []  # (index, url, name)
    try:
        for i, t, display in items:
            await send_msg(ws, "info", line(i, display))
            try:
                m = await _match_track(source, client, t)
            except Exception as e:
                m = None
                await send_msg(ws, "error", f"    {label} search failed ({e.__class__.__name__})")
            if not m:
                await send_msg(ws, "error", f"    not found on {label}")
                continue
            tid, name, score = m
            await send_msg(ws, "info", f"    match: {name} ({score:.2f})")
            url = f"https://www.deezer.com/track/{tid}" if source == "deezer" else _sr_track_url(source, tid)
            matched.append((i, url, name))
            await asyncio.sleep(0.2)
    finally:
        if client is not None:
            await client.session.close()

    if source == "deezer" and matched:
        import concurrent.futures
        with concurrent.futures.ThreadPoolExecutor(max_workers=16) as ex:
            ok = list(ex.map(_deezer_readable, [u.rsplit("/", 1)[-1] for _, u, _ in matched]))
        for (i, _, name), r in zip(matched, ok):
            if not r:
                await send_msg(ws, "error", f"    {name}: not available on Deezer")
        matched = [m for m, r in zip(matched, ok) if r]
    if not matched:
        return got

    before = _audio_files()
    cfg = await loop.run_in_executor(None, _source_config, session, source)
    await send_msg(ws, "info", f"Downloading {len(matched)} tracks from {label}...")
    try:
        await run_rip_file([u for _, u, _ in matched], lambda t, m: send_msg(ws, t, m), config_path=cfg)
    finally:
        Path(cfg).unlink(missing_ok=True)
    new = _audio_files() - before
    cut = {f for f in new if _looks_cut(os.path.join(MUSIC_DIR, f))}
    disk_full = _disk_free_mb() < 5
    if disk_full and new:  # the last file written is cut too, whatever it is
        cut.add(max(new, key=lambda f: os.path.getmtime(os.path.join(MUSIC_DIR, f))))
    for f in cut:
        Path(MUSIC_DIR, f).unlink(missing_ok=True)
        await send_msg(ws, "error", f"    {f}: file cut short, deleted")
    new -= cut
    if disk_full:
        await send_msg(ws, "error", "Disk full: the music folder has no space left. Free some space and try again.")
    for i, _, name in matched:
        f = _match_file(name, new) or _match_file(name, before)
        if f and fmt == "flac" and not f.lower().endswith(".flac"):
            if f in new:  # never touch what was already in the library
                Path(MUSIC_DIR, f).unlink(missing_ok=True)
            await send_msg(ws, "error", f"    {name}: {label} only gave {f.rsplit('.', 1)[-1].upper()} (FLAC only)")
            continue
        if f and f in cut:
            f = None
        if f:
            got[i] = f
        else:
            await send_msg(ws, "error", f"    {name}: download failed on {label}")
    if disk_full:
        raise DiskFull(got)
    return got


def _statvfs_free(path: str) -> float:
    """Free bytes where `path` lives (inf if it can't be read)."""
    try:
        st = os.statvfs(path)
        return st.f_bavail * st.f_frsize
    except OSError:
        return float("inf")


def _disk_free_mb() -> float:
    """Room left to write songs. On Drive that's the smaller of Drive's free space and
    the disk holding rclone's cache, where each file waits until it's uploaded."""
    free = _statvfs_free(MUSIC_DIR)
    if STORAGE == "drive" and DRIVE_CACHE_DIR:
        free = min(free, _statvfs_free(DRIVE_CACHE_DIR))
    return free / 1e6


def library_space() -> tuple:
    """(free, total) bytes of the library: this disk, or the Google Drive account."""
    import shutil as _sh
    du = _sh.disk_usage(MUSIC_DIR)
    return du.free, du.total


def _looks_cut(path: str) -> bool:
    """A FLAC cut short (disk full, killed download): its header still says the full
    length but the file holds far less audio than that (FLAC is never under ~250 kbps)."""
    if not path.lower().endswith(".flac"):
        return False
    try:
        import mutagen
        f = mutagen.File(path)
        length = f.info.length if f is not None else 0
        return length > 20 and os.path.getsize(path) * 8 / length < 200_000
    except Exception:
        return True  # unreadable


class DiskFull(Exception):
    pass


async def download_tracks(ws, session, tracks, playlist_name=None):
    """Every list of songs (playlist, album, track) goes through here: matched and
    downloaded on the chosen source, then the ones still missing on the next source."""
    fmt = _job_format(session)
    chain = source_chain(session)
    primary = _job_source(session)
    free = _disk_free_mb()
    if free < MIN_FREE_MB:
        await send_msg(ws, "error", f"Disk full: only {free:.0f} MB free in the music folder "
                                    f"(needs {MIN_FREE_MB} MB). Free some space and try again.")
        return
    if "deezer" in chain:
        try:
            arl = _toml_get(Path(session["config_path"]).read_text(encoding="utf-8"), "deezer", "arl")
        except OSError:
            arl = ""
        acc = await asyncio.get_event_loop().run_in_executor(None, deezer_account, arl)
        if acc["ok"] is False:
            chain.remove("deezer")
            await send_msg(ws, "error", "Deezer login expired (ARL no longer valid): get a new ARL "
                                        "(deezer.com → F12 → Cookies → arl) and log in again. Skipping Deezer.")
        elif acc["ok"] and fmt == "flac" and acc["flac"] is False:
            chain.remove("deezer")
            await send_msg(ws, "error", f"FLAC only: this Deezer plan ({acc['plan'] or 'free'}) has no FLAC. Skipping Deezer.")
    if not chain:
        if fmt == "flac":
            await send_msg(ws, "error", "FLAC only: connect Deezer, Qobuz or Tidal (Settings → Sources), "
                                        "YouTube and SoundCloud have no FLAC.")
        else:
            await send_msg(ws, "error", f"{SOURCES[primary]['name']} isn't connected (Settings → Sources).")
        return
    first = SOURCES[chain[0]]["name"]
    if chain[0] != primary:
        why = ("has no FLAC" if (fmt == "flac" and primary in LOSSY_ONLY)
               else "is skipped" if session_sources(session["config_path"]).get(primary) else "isn't connected")
        await send_msg(ws, "info", f"{SOURCES[primary]['name']} {why}: using {first}.")
    await send_msg(ws, "info", f"Source: {first} ({SOURCES[chain[0]]['quality']}) · {FORMATS[fmt]}"
                   + (f" · then {', '.join(SOURCES[s]['name'] for s in chain[1:])}" if len(chain) > 1 else ""))
    await send_msg(ws, "info", f"Matching {len(tracks)} tracks on {first}...")

    displays = []
    for t in tracks:
        artist, title = _split_artist_title(t)
        displays.append(f"{artist or '?'} - {title}")
    files = [None] * len(tracks)
    per_source = {}
    todo = list(range(len(tracks)))
    tried = []
    for n, source in enumerate(chain):
        if not todo:
            break
        if n:
            await send_msg(ws, "info", f"Trying {SOURCES[source]['name']} for {len(todo)} song(s) "
                                       f"missing on {', '.join(tried)}...")
        full = False
        try:
            got = await _download_on(ws, session, source, [(i, tracks[i], displays[i]) for i in todo],
                                     n == 0, len(tracks), fmt)
        except DiskFull as e:
            got, full = e.args[0], True
        for i, f in got.items():
            files[i] = f
        if got:
            per_source[SOURCES[source]["name"]] = len(got)
        tried.append(SOURCES[source]["name"])
        todo = [i for i in todo if files[i] is None]
        if full:  # no other source can write either
            break

    failed = [displays[i] for i in todo]
    downloaded = len(tracks) - len(todo)
    if not downloaded:
        await send_msg(ws, "error", "Nothing to download.")
    else:
        if len(per_source) > 1 or first not in per_source:
            await send_msg(ws, "info", "From " + " · ".join(f"{k}: {v}" for k, v in per_source.items()))
        await send_msg(ws, "success", f"DONE. {downloaded} downloaded, 0 unavailable, {len(failed)} no match.")
    if failed:
        await send_msg(ws, "info", "No match tracks:")
        for f in failed:
            await send_msg(ws, "info", f"  - {f}")
        avail = session_sources(session["config_path"])
        if fmt == "flac" and _job_fallback(session) and any(avail.get(s) for s in LOSSY_ONLY):
            await send_msg(ws, "info", "FLAC only: YouTube and SoundCloud were skipped (no FLAC). "
                                       "Choose FLAC + MP3 to get the rest from them.")
        elif not _job_fallback(session) and len([s for s in FALLBACK_ORDER if avail.get(s)]) > 1:
            await send_msg(ws, "info", "Other sources were not tried (fallback is off: app Settings → “Try other sources”, CLI without --no-fallback).")
    if not downloaded:
        return
    safe = None
    if playlist_name:
        safe, count = _write_m3u([f.rsplit(".", 1)[0] for f in files if f], playlist_name)
        await send_msg(ws, "success", f"Playlist created: {safe} ({count} tracks)")
    await trigger_navidrome_rescan(ws, session)
    if safe:
        await make_playlists_public(ws, expected_name=safe)


# every caller: one pipeline for all sources
download_tracks_from_spotify = download_tracks
download_tracks_alt = download_tracks


def deezer_api(path: str):
    try:
        req = urllib.request.Request(f"https://api.deezer.com/{path}", headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8"))
    except Exception:
        return {}


def _dz_track(t: dict, album: str = "") -> dict:
    return {"name": t.get("title", ""), "artists": [(t.get("artist") or {}).get("name", "")], "dz_id": t.get("id"),
            "isrc": t.get("isrc", ""), "duration": t.get("duration", 0),
            "album": album or (t.get("album") or {}).get("title", "")}


async def deezer_url_tracks(ws, session, url: str):
    """A Deezer track / album / playlist (or an artist, on another source) as a list of
    songs: Deezer ids are kept, so Deezer downloads them as they are."""
    loop = asyncio.get_event_loop()
    m = re.search(r"deezer\.com/(?:[a-z]{2}/)?(track|album|playlist|artist)/(\d+)", url)
    if not m:
        await send_msg(ws, "error", "Unsupported Deezer link.")
        return
    kind, did = m.groups()
    if kind == "track":
        t = await loop.run_in_executor(None, deezer_api, f"track/{did}")
        await send_msg(ws, "info", f"Track: {t.get('title')} by {(t.get('artist') or {}).get('name')}")
        await download_tracks_alt(ws, session, [_dz_track(t)])
    elif kind == "album":
        al = await loop.run_in_executor(None, deezer_api, f"album/{did}")
        tracks = [_dz_track(t, al.get("title", "")) for t in (al.get("tracks") or {}).get("data", [])]
        await send_msg(ws, "info", f"Album: {al.get('title')} by {(al.get('artist') or {}).get('name')} ({len(tracks)} tracks)")
        await download_tracks_alt(ws, session, tracks)
    elif kind == "playlist":
        name, pl = await loop.run_in_executor(None, deezer_get_playlist_info, did)
        if not pl:
            await send_msg(ws, "error", "Could not fetch playlist or no tracks found.")
            return
        tracks = [{"name": t["name"], "artists": [t["artist"]], "isrc": "", "duration": t["duration"],
                   "dz_id": t["id"]} for t in pl]
        await send_msg(ws, "info", f"Playlist: {name} ({len(tracks)} tracks)")
        free_gb = library_space()[0] / 1024 ** 3
        est_gb = sum(t["duration"] for t in tracks) * FLAC_MB_PER_SEC / 1024
        await send_msg(ws, "info", f"Estimated size: ~{est_gb:.1f} GB | Free space: {free_gb:.0f} GB")
        if est_gb > free_gb:
            await send_msg(ws, "error", f"Not enough space! Need ~{est_gb:.1f} GB but only {free_gb:.0f} GB free.")
            return
        await download_tracks_alt(ws, session, tracks, playlist_name=name)
    else:
        ar = await loop.run_in_executor(None, deezer_api, f"artist/{did}")
        await rip_artist_other_source(ws, session, ar)


async def rip_artist_other_source(ws, session, artist: dict):
    loop = asyncio.get_event_loop()
    albums = await loop.run_in_executor(None, deezer_get_artist_albums, artist["id"])
    tracks, seen = [], set()
    for al in albums:
        for t in await loop.run_in_executor(None, deezer_get_album_tracks, al["id"]):
            key = _norm(t.get("title", ""))
            if key not in seen:
                seen.add(key)
                tracks.append(_dz_track(t, al.get("title", "")))
    await send_msg(ws, "info", f"Artist: {artist.get('name')} ({len(albums)} releases, {len(tracks)} songs)")
    await download_tracks_alt(ws, session, tracks)


FLAC_MB_PER_SEC = 0.117
AVG_TRACK_SEC = 240
AVG_ALBUM_TRACKS = 12


def format_size(mb):
    if mb >= 1024:
        return f"~{mb / 1024:.1f} GB"
    if mb >= 1:
        return f"~{mb:.0f} MB"
    return f"~{mb * 1024:.0f} KB"


async def handle_search(ws, session, query: str):
    await send_msg(ws, "info", f"Searching Deezer for: {query}")
    loop = asyncio.get_event_loop()

    artists, albums, tracks = await asyncio.gather(
        loop.run_in_executor(None, deezer_search_artists, query, 5),
        loop.run_in_executor(None, deezer_search_albums, query, 3),
        loop.run_in_executor(None, deezer_search_api, query, 5),
    )

    if not (artists or albums or tracks):
        await send_msg(ws, "error", "No results.")
        return

    artists.sort(key=lambda a: a.get("nb_fan", 0), reverse=True)
    options = []
    for a in artists:
        nb_albums = a.get("nb_album", 0) or 0
        size_mb = nb_albums * AVG_ALBUM_TRACKS * AVG_TRACK_SEC * FLAC_MB_PER_SEC
        size_str = f"  {format_size(size_mb)}" if nb_albums else ""
        options.append({
            "kind": "artist",
            "data": a,
            "label": f"[ARTIST] {a['name']} - download all ({nb_albums} albums){size_str}",
        })
    for al in albums:
        artist = al.get("artist", {}).get("name", "?")
        nb_t = al.get("nb_tracks", 0) or 0
        size_mb = nb_t * AVG_TRACK_SEC * FLAC_MB_PER_SEC
        size_str = f"  {format_size(size_mb)}" if nb_t else ""
        options.append({
            "kind": "album",
            "data": al,
            "label": f"[ALBUM] {artist} - {al['title']} ({nb_t} tracks){size_str}",
        })
    for t in tracks:
        artist = t.get("artist", {}).get("name", "?")
        duration = t.get("duration", 0) or 0
        size_mb = duration * FLAC_MB_PER_SEC
        size_str = f"  {format_size(size_mb)}" if duration else ""
        album = t.get("album", {}).get("title")
        suffix = f"  [{album}]" if album else ""
        options.append({
            "kind": "track",
            "data": t,
            "label": f"[TRACK] {artist} - {t['title']}{suffix}{size_str}",
        })

    formatted = [f"{i+1}. {opt['label']}" for i, opt in enumerate(options)]
    choice = await ask(ws, "Pick (ex: 1 3 5 for multiple) or 'n':", formatted)

    if choice.lower().strip() in ("n", ""):
        await send_msg(ws, "info", "Cancelled.")
        return

    indices = []
    for part in choice.replace(",", " ").split():
        if part.isdigit():
            idx = int(part) - 1
            if 0 <= idx < len(options) and idx not in indices:
                indices.append(idx)

    if not indices:
        await send_msg(ws, "error", "Invalid selection.")
        return

    for idx in indices:
        selected = options[idx]
        kind = selected["kind"]
        data = selected["data"]

        if kind == "artist":
            asyncio.create_task(_download_artist_bg(data, _source_config(session, "deezer"), temp_config=True))
            await send_msg(ws, "success", f"Started: {data['name']} ({data.get('nb_album','?')} albums)")
        elif kind == "album":
            asyncio.create_task(_download_album_bg(data, _source_config(session, "deezer"), temp_config=True))
            await send_msg(ws, "success", f"Started: {data.get('artist',{}).get('name','?')} - {data.get('title','?')}")
        else:
            await download_track(ws, session, data)


def deezer_get_artist_albums(artist_id, limit=100):
    try:
        url = f"https://api.deezer.com/artist/{artist_id}/albums?limit={limit}"
        req = urllib.request.Request(url, headers={"User-Agent": "streamrip-web/1.0"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read().decode("utf-8")).get("data", [])
    except Exception:
        return []


async def broadcast(msg):
    dead = set()
    for ws in CONNECTED_CLIENTS:
        try:
            await ws.send_json(msg)
        except Exception:
            dead.add(ws)
    CONNECTED_CLIENTS.difference_update(dead)


async def progress_broadcaster():
    while True:
        await asyncio.sleep(1)
        active = [t for t in ACTIVE_TASKS.values() if t["status"] == "active"]
        if not active or not CONNECTED_CLIENTS:
            continue
        for task in active:
            await broadcast({
                "type": "download_progress",
                "task_id": task["task_id"],
                "name": task["name"],
                "kind": task["kind"],
                "completed": task["completed"],
                "total": task["total"],
                "failed": task["failed"],
                "current": task["current"],
            })


async def _download_artist_bg(artist, config_path=None, log=None, temp_config=False):
    try:
        return await _download_artist(artist, config_path, log)
    finally:
        if temp_config and config_path:
            Path(config_path).unlink(missing_ok=True)


async def _download_artist(artist, config_path=None, log=None):
    import uuid
    task_id = uuid.uuid4().hex[:8]
    albums = deezer_get_artist_albums(artist["id"])
    all_tracks = []
    for album in albums:
        tracks = deezer_get_album_tracks(album["id"])
        for tr in tracks:
            all_tracks.append({
                "url": f"https://www.deezer.com/track/{tr['id']}",
                "label": f"{tr.get('artist',{}).get('name','?')} - {tr.get('title','?')}",
            })
    total = len(all_tracks)
    ACTIVE_TASKS[task_id] = {
        "task_id": task_id, "name": artist["name"], "kind": "artist",
        "total": total, "completed": 0, "failed": 0,
        "current": "Starting...", "status": "active",
    }
    await broadcast({"type": "download_start", "task_id": task_id,
                     "name": artist["name"], "kind": "artist", "total": total})
    for i, tr in enumerate(all_tracks, 1):
        ACTIVE_TASKS[task_id]["current"] = tr["label"]
        if log:
            await log("info", f"[{i}/{total}] {tr['label']}")
        code = await run_rip_url(tr["url"], lambda t, m: None,
                                 config_path=config_path)
        if code == 0:
            ACTIVE_TASKS[task_id]["completed"] += 1
        else:
            ACTIVE_TASKS[task_id]["failed"] += 1
    ACTIVE_TASKS[task_id]["status"] = "completed"
    ACTIVE_TASKS[task_id]["current"] = ""
    subprocess.run(["touch", MUSIC_DIR], check=False)
    t = ACTIVE_TASKS[task_id]
    await broadcast({"type": "download_complete", "task_id": task_id,
                     "name": artist["name"], "completed": t["completed"],
                     "failed": t["failed"], "total": total})
    asyncio.get_running_loop().call_later(120, ACTIVE_TASKS.pop, task_id, None)
    return t


async def _download_album_bg(album, config_path=None, temp_config=False):
    try:
        return await _download_album(album, config_path)
    finally:
        if temp_config and config_path:
            Path(config_path).unlink(missing_ok=True)


async def _download_album(album, config_path=None):
    import uuid
    task_id = uuid.uuid4().hex[:8]
    title = album.get("title", "?")
    artist_name = album.get("artist", {}).get("name", "?")
    label = f"{artist_name} - {title}"
    tracks = deezer_get_album_tracks(album["id"])
    total = len(tracks)
    ACTIVE_TASKS[task_id] = {
        "task_id": task_id, "name": label, "kind": "album",
        "total": total, "completed": 0, "failed": 0,
        "current": "Starting...", "status": "active",
    }
    await broadcast({"type": "download_start", "task_id": task_id,
                     "name": label, "kind": "album", "total": total})
    for tr in tracks:
        tr_label = f"{tr.get('artist',{}).get('name','?')} - {tr.get('title','?')}"
        ACTIVE_TASKS[task_id]["current"] = tr_label
        url = f"https://www.deezer.com/track/{tr['id']}"
        code = await run_rip_url(url, lambda t, m: None,
                                 config_path=config_path)
        if code == 0:
            ACTIVE_TASKS[task_id]["completed"] += 1
        else:
            ACTIVE_TASKS[task_id]["failed"] += 1
    ACTIVE_TASKS[task_id]["status"] = "completed"
    ACTIVE_TASKS[task_id]["current"] = ""
    subprocess.run(["touch", MUSIC_DIR], check=False)
    t = ACTIVE_TASKS[task_id]
    await broadcast({"type": "download_complete", "task_id": task_id,
                     "name": label, "completed": t["completed"],
                     "failed": t["failed"], "total": total})
    asyncio.get_running_loop().call_later(120, ACTIVE_TASKS.pop, task_id, None)
    return t


async def download_track(ws, session, track):
    tid = track["id"]
    title = track.get("title", "?")
    artist = track.get("artist", {}).get("name", "?")
    url = f"https://www.deezer.com/track/{tid}"
    await send_msg(ws, "info", f"Downloading: {artist} - {title}")
    cfg = _source_config(session, "deezer")
    try:
        code = await run_rip_url(url, lambda t, m: send_msg(ws, t, m), config_path=cfg)
    finally:
        Path(cfg).unlink(missing_ok=True)
    if code == 0:
        await send_msg(ws, "success", "Download complete.")
        await trigger_navidrome_rescan(ws, session)
    else:
        await send_msg(ws, "error", f"Download failed (exit code {code})")


async def send_welcome(ws, session):
    logo = [
        "  ==============================================================",
        "     _____ __                  ___    __                       ",
        "    / ___// /_  ____ _____    /   |  / /____  _________  ___   ",
        "    \\__ \\/ __ \\/ __ `/ ___/  / /| | / / ___/ / / / ___/ / _ \\  ",
        "   ___/ / / / / /_/ (__  )  / ___ |/ / /__/ /_/ (__  ) /  __/  ",
        "  /____/_/_/ /_/\\__,_/____/  /_/  |_/_/\\___/\\__,_/____/  \\___/  ",
        "  ==============================================================",
    ]
    for line in logo:
        await send_msg(ws, "logo", line)
    await send_msg(ws, "logo", "")
    await send_msg(ws, "info", f"  Logged in as {session['user']} (via {session['navidrome_host']})")
    await send_msg(ws, "info", "   > spotify    > deezer    > search    ->    flac")
    await send_msg(ws, "info", "")
    await send_msg(
        ws,
        "info",
        "  streamrip-web ready - paste a Spotify/Deezer URL or type a search.",
    )
    await send_msg(ws, "info", "  Type 'help' for commands, 'quit' to exit.")
    await send_msg(ws, "info", "")


# ============================================================
# WebSocket endpoint
# ============================================================
_broadcaster_started = False


@app.websocket("/ws")
async def ws_endpoint(ws: WebSocket):
    global _broadcaster_started
    purge_expired_sessions()
    token = ws.query_params.get("token", "")
    session = SESSIONS.get(token)
    await ws.accept()
    if not session:
        # accept puis close(4001) : le navigateur recoit un vrai code de
        # fermeture WS (un handshake rejete en HTTP 403 donne 1006 cote
        # client, et le front ne peut pas distinguer).
        await ws.close(code=4001)
        return
    session["ts"] = time.time()
    CONNECTED_CLIENTS.add(ws)
    if not _broadcaster_started:
        asyncio.create_task(progress_broadcaster())
        _broadcaster_started = True
    try:
        await send_welcome(ws, session)
        for task in ACTIVE_TASKS.values():
            await ws.send_json({
                "type": "download_progress",
                "task_id": task["task_id"],
                "name": task["name"],
                "kind": task["kind"],
                "completed": task["completed"],
                "total": task["total"],
                "failed": task["failed"],
                "current": task["current"],
            })
        while True:
            user_input = await ask(ws, f"{session['user']}@streamrip> ")
            if not user_input:
                continue
            session["ts"] = time.time()
            try:
                await handle_input(ws, session, user_input)
            except Exception as e:
                await send_msg(ws, "error", f"Internal error: {e}")
            await send_msg(ws, "info", "")
    except WebSocketDisconnect:
        pass
    finally:
        CONNECTED_CLIENTS.discard(ws)


# ============================================================
# Background jobs (Android app): the server runs the rip on its own,
# the phone only polls. A phone going to sleep never aborts a download.
# ============================================================
JOBS = {}
JOB_QUEUE = None
JOBS_FILE = os.environ.get("JOBS_FILE", "/var/lib/streamrip-web/jobs.json")
_PROGRESS_RE = re.compile(r"^\[(\d+)/(\d+)\]\s*(.*)$")


def _save_jobs():
    try:
        os.makedirs(os.path.dirname(JOBS_FILE), exist_ok=True)
        keep = sorted(JOBS.values(), key=lambda j: j["created"])[-200:]
        tmp = JOBS_FILE + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump([_public_job(j) for j in keep], f)
        os.replace(tmp, JOBS_FILE)
    except OSError:
        pass


def _load_jobs():
    try:
        for j in json.load(open(JOBS_FILE, encoding="utf-8")):
            j["paused"] = False
            if j["status"] in ("queued", "running"):
                j["status"] = "failed"
                j["error"] = "server restarted"
            JOBS[j["id"]] = j
    except (OSError, ValueError, KeyError):
        pass


class JobSink:
    """Stands in for the WebSocket: records output, answers prompts itself."""
    noninteractive = True

    def __init__(self, job):
        self.job = job

    async def send_json(self, msg):
        job = self.job
        while job.get("paused") and job["status"] == "running":
            await asyncio.sleep(1)
        mtype, text = msg.get("type", ""), (msg.get("text") or "").strip()
        if mtype == "prompt":
            job["_answer"] = "1" if text.startswith("Pick") else "y"
            return
        if not text or mtype == "download_progress":
            return
        job["log"].append({"t": mtype, "m": text})
        del job["log"][:-150]
        m = _PROGRESS_RE.match(text)
        if m:
            job["done"], job["total"] = int(m.group(1)) - 1, int(m.group(2))
            job["current"] = m.group(3)
        for prefix, kind in (("Playlist: ", "playlist"), ("Album: ", "album"),
                             ("Track: ", "track"), ("Artist: ", "artist")):
            if text.startswith(prefix) and not job.get("title"):
                job["kind"] = kind
                job["title"] = re.sub(r"\s*\(\d+ tracks\)$", "", text[len(prefix):])
        m = re.match(r"Song from (.+?) (post|reel|video|Short|Spotlight|clip): (.+)$", text)
        if m and not job.get("title"):
            job["kind"], job["site"], job["title"] = "track", m.group(1), m.group(3)
        if text.startswith("Downloading: ") and not job.get("title"):
            job["title"] = text[len("Downloading: "):]
        if text.startswith("Playlist created: "):
            job["playlist"] = re.sub(r"\s*\(\d+ tracks\)$", "", text[len("Playlist created: "):])
        if text.startswith("DONE."):
            job["summary"] = text[len("DONE."):].strip()
            if job["total"]:
                job["done"] = job["total"]
        if mtype == "error":
            job["errors"] += 1
        job["updated"] = time.time()

    async def receive_json(self):
        return {"type": "response", "value": self.job.pop("_answer", "y")}

    async def close(self, code=1000):
        pass


async def _job_worker():
    while True:
        job_id = await JOB_QUEUE.get()
        job = JOBS.get(job_id)
        if not job or job["status"] != "queued":
            continue
        job["status"] = "running"
        job["started"] = time.time()
        sink = JobSink(job)
        CURRENT_JOB.set(job)
        task = asyncio.create_task(handle_input(
            sink, {"config_path": job["config_path"], "user": job["user"],
                   "source": job.get("source", "deezer"), "format": job.get("format"),
                   "fallback": job.get("fallback"), **job.get("_nd", {})}, job["input"]))
        job["_task"] = task
        try:
            await task
            failed_all = job["errors"] and not job.get("summary") and not any(
                e["t"] == "success" for e in job["log"])
            job["status"] = "failed" if failed_all else "done"
            if failed_all:
                job["error"] = next((e["m"] for e in reversed(job["log"]) if e["t"] == "error"), "failed")
        except asyncio.CancelledError:
            job["status"] = "cancelled"
            touch_music_dir()
        except Exception as e:
            job["status"] = "failed"
            job["error"] = str(e)
        CURRENT_JOB.set(None)
        job.pop("_task", None)
        job.pop("_procs", None)
        job["paused"] = False
        job["finished"] = time.time()
        job["current"] = ""
        _save_jobs()


def touch_music_dir():
    subprocess.run(["touch", MUSIC_DIR], check=False)


def _public_job(j):
    return {k: v for k, v in j.items() if k != "config_path" and not k.startswith("_")}


def _session_from_request(request: Request):
    purge_expired_sessions()
    auth = request.headers.get("authorization", "")
    token = auth[7:] if auth.lower().startswith("bearer ") else ""
    sess = SESSIONS.get(token)
    if not sess:
        raise HTTPException(401, detail="session expirée")
    sess["ts"] = time.time()
    return sess


class JobRequest(BaseModel):
    input: str
    public: bool = True
    source: str = ""   # empty = DEFAULT_SOURCE
    format: str = ""   # flac | mp3 | flac+mp3, empty = DEFAULT_FORMAT
    fallback: Optional[bool] = None   # try other sources for missing songs, None = FALLBACK


@app.post("/api/jobs")
async def create_job(req: JobRequest, request: Request):
    global JOB_QUEUE
    sess = _session_from_request(request)
    text = (req.input or "").strip()
    if not text or len(text) > 2000:
        raise HTTPException(400, detail="empty link or text")
    avail = session_sources(sess["config_path"])
    source = (req.source or "").lower()
    if not source:  # not chosen: the server's default, else the first one this login can use
        source = DEFAULT_SOURCE if avail.get(DEFAULT_SOURCE) else next(k for k in SOURCES if avail.get(k))
    if source not in SOURCES:
        raise HTTPException(400, detail=f"unknown source {source} ({', '.join(SOURCES)})")
    if not session_sources(sess["config_path"]).get(source):
        raise HTTPException(400, detail=f"{SOURCES[source]['name']} isn't connected (Settings → Sources)")
    fmt = (req.format or DEFAULT_FORMAT).lower().replace(" ", "")
    if fmt not in FORMATS:
        raise HTTPException(400, detail=f"unknown format {req.format} ({', '.join(FORMATS)})")
    if JOB_QUEUE is None:
        JOB_QUEUE = asyncio.Queue()
        asyncio.create_task(_job_worker())
    job = {
        "id": secrets.token_hex(6), "input": text, "user": sess["user"],
        "config_path": sess["config_path"], "status": "queued",
        "kind": "", "title": "", "total": 0, "done": 0, "current": "",
        "errors": 0, "summary": "", "playlist": "", "error": "", "site": "",
        "log": [], "created": time.time(), "updated": time.time(),
        "started": None, "finished": None,
        "public": req.public, "paused": False, "source": source,
        "format": fmt, "fallback": FALLBACK if req.fallback is None else req.fallback,
        # Navidrome login for the scan after the job (kept in memory, never saved)
        "_nd": {k: sess[k] for k in ("navidrome_url", "nd_auth") if k in sess},
    }
    JOBS[job["id"]] = job
    await JOB_QUEUE.put(job["id"])
    _save_jobs()
    return _public_job(job)


@app.get("/api/jobs")
def list_jobs(request: Request, limit: int = 50):
    sess = _session_from_request(request)
    mine = [j for j in JOBS.values() if j["user"] == sess["user"]]
    mine.sort(key=lambda j: j["created"], reverse=True)
    return [{**_public_job(j), "log": j["log"][-3:]} for j in mine[:limit]]


@app.get("/api/jobs/{job_id}")
def get_job(job_id: str, request: Request):
    sess = _session_from_request(request)
    j = JOBS.get(job_id)
    if not j or j["user"] != sess["user"]:
        raise HTTPException(404)
    return _public_job(j)


def _own_job(job_id, request):
    sess = _session_from_request(request)
    j = JOBS.get(job_id)
    if not j or j["user"] != sess["user"]:
        raise HTTPException(404)
    return j


@app.post("/api/jobs/{job_id}/cancel")
def cancel_job(job_id: str, request: Request):
    j = _own_job(job_id, request)
    if j["status"] == "queued":
        j["status"] = "cancelled"
        j["finished"] = time.time()
        _save_jobs()
    elif j["status"] == "running":
        _signal_procs(j, signal.SIGCONT)
        _signal_procs(j, signal.SIGTERM)
        if j.get("_task"):
            j["_task"].cancel()
    return _public_job(j)


@app.post("/api/jobs/{job_id}/pause")
def pause_job(job_id: str, request: Request):
    j = _own_job(job_id, request)
    if j["status"] == "running":
        j["paused"] = True
        _signal_procs(j, signal.SIGSTOP)
    return _public_job(j)


@app.post("/api/jobs/{job_id}/resume")
def resume_job(job_id: str, request: Request):
    j = _own_job(job_id, request)
    j["paused"] = False
    _signal_procs(j, signal.SIGCONT)
    return _public_job(j)


@app.get("/api/storage")
def storage(request: Request):
    _session_from_request(request)
    free, total = library_space()
    out = {"free": free, "total": total, "storage": STORAGE}
    if STORAGE == "drive" and DRIVE_CACHE_DIR:
        out["cache_free"] = int(min(_statvfs_free(DRIVE_CACHE_DIR), 2 ** 62))
    return out


# ============================================================
# HTTP routes (login Navidrome + ARL Deezer par utilisateur)
# ============================================================
class LoginRequest(BaseModel):
    navidrome_url: str = ""
    username: str
    password: str
    arl: str = ""          # optional: without it Deezer isn't available as a source
    # optional other sources, see /api/sources
    qobuz_email: str = ""
    qobuz_password: str = ""
    tidal: dict = {}


class VerifyRequest(BaseModel):
    token: str


@app.post("/api/login")
def api_login(req: LoginRequest):
    purge_expired_sessions()

    # Empty = the server's own NAVIDROME_URL (the app sends "" unless overridden).
    navidrome_url = (req.navidrome_url or "").strip() or NAVIDROME_URL
    ok, err = validate_navidrome(navidrome_url, req.username, req.password)
    if not ok:
        raise HTTPException(401, detail=err)

    if req.arl.strip() and not validate_deezer_arl(req.arl):
        raise HTTPException(
            401,
            detail="Deezer ARL invalid or expired "
                   "(deezer.com → F12 → Application → Cookies → arl)",
        )

    token = secrets.token_urlsafe(32)
    server = ACCOUNTS.load() if ACCOUNTS else {}
    # The user's own accounts win; the server's (setup.sh --accounts) fill the gaps.
    config_path = write_session_config(token, req.arl.strip() or server.get("deezer", {}).get("arl", ""))
    warnings = []
    shared = set()  # sources this login gets from the server's accounts
    if not req.arl.strip() and server.get("deezer", {}).get("arl"):
        shared.add("deezer")
    if req.qobuz_email.strip() and req.qobuz_password:
        ok_q, msg = _set_qobuz(config_path, req.qobuz_email.strip(), req.qobuz_password)
        if not ok_q:
            warnings.append(msg)
    elif server.get("qobuz", {}).get("email"):
        shared.add("qobuz")
        update_session_config(config_path, "qobuz", {
            "email_or_userid": server["qobuz"]["email"],
            "password_or_token": server["qobuz"]["password_md5"], "use_auth_token": False})
    if req.tidal.get("access_token"):
        _set_tidal(config_path, req.tidal)
        try:
            tidal_refresh_if_needed(config_path)
        except Exception:
            pass
    elif server.get("tidal", {}).get("refresh_token"):
        try:
            _set_tidal(config_path, ACCOUNTS.tidal_fresh())
            shared.add("tidal")
        except Exception as e:
            warnings.append(f"Server Tidal login: {e}")
    base = navidrome_url.rstrip("/")
    if not base.startswith(("http://", "https://")):
        base = "https://" + base
    nd_salt = secrets.token_hex(8)
    SESSIONS[token] = {
        "user": req.username,
        "navidrome_url": base,
        # Subsonic salt + token (not the password), to start a Navidrome scan after a
        # job when the library is on Drive.
        "nd_auth": (nd_salt, hashlib.md5((req.password + nd_salt).encode()).hexdigest()),
        "navidrome_host": urllib.parse.urlparse(base).hostname or base,
        "config_path": config_path,
        "ts": time.time(),
        "shared": shared,
    }
    return {"token": token, "user": req.username,
            "sources": session_sources(config_path), "warnings": warnings}


@app.post("/api/verify")
def api_verify(req: VerifyRequest):
    purge_expired_sessions()
    sess = SESSIONS.get(req.token)
    if not sess:
        raise HTTPException(401, detail="session expirée")
    sess["ts"] = time.time()
    return {"user": sess["user"]}


# ---------------- download sources (Qobuz / Tidal accounts) ----------------
TIDAL_KEYS = ("user_id", "country_code", "access_token", "refresh_token", "token_expiry")


def _set_qobuz(config_path: str, email: str, password: str):
    """Store Qobuz credentials in the session config if they work. (ok, message)"""
    pw_md5 = hashlib.md5(password.encode()).hexdigest()
    backup = Path(config_path).read_text(encoding="utf-8")
    update_session_config(config_path, "qobuz",
                          {"email_or_userid": email, "password_or_token": pw_md5, "use_auth_token": False})
    ok, msg = asyncio.run(qobuz_check_login(email, pw_md5, config_path))
    if not ok:
        Path(config_path).write_text(backup, encoding="utf-8")
    return ok, msg


def _set_tidal(config_path: str, tokens: dict):
    update_session_config(config_path, "tidal",
                          {k: str(tokens.get(k, "")) for k in TIDAL_KEYS})


class QobuzRequest(BaseModel):
    email: str = ""
    password: str = ""


class TidalPollRequest(BaseModel):
    device_code: str


@app.get("/api/sources")
def list_sources(request: Request):
    sess = _session_from_request(request)
    avail = session_sources(sess["config_path"])
    shared = sess.get("shared", set())
    return [{"id": k, **v, "available": avail.get(k, False), "default": k == DEFAULT_SOURCE,
             "shared": k in shared and avail.get(k, False)}
            for k, v in SOURCES.items()]


@app.post("/api/sources/qobuz")
def connect_qobuz(req: QobuzRequest, request: Request):
    """Connect (email + password) or disconnect (empty email) Qobuz for this login."""
    sess = _session_from_request(request)
    if not req.email.strip():
        update_session_config(sess["config_path"], "qobuz", {"email_or_userid": "", "password_or_token": ""})
        _apply_server_account(sess, "qobuz")
        return {"sources": session_sources(sess["config_path"])}
    ok, msg = _set_qobuz(sess["config_path"], req.email.strip(), req.password)
    if not ok:
        raise HTTPException(400, detail=msg)
    sess.get("shared", set()).discard("qobuz")
    return {"sources": session_sources(sess["config_path"])}


def _tidal_auth(data: dict) -> dict:
    """POST to Tidal's OAuth token endpoint (client secret in the body: Tidal's
    CDN blocks streamrip's HTTP Basic auth)."""
    return ACCOUNTS.tidal_auth(data)


def tidal_refresh_if_needed(config_path: str):
    """Refresh the Tidal token ourselves when it expires within a day, so the
    `rip` process never tries streamrip's (blocked) refresh."""
    content = Path(config_path).read_text(encoding="utf-8")
    def val(key):
        m = re.search(rf'(?ms)^\[tidal\][^\[]*?^{key}\s*=\s*"?([^"\n]*)', content)
        return m.group(1) if m else ""
    refresh, expiry = val("refresh_token"), val("token_expiry")
    if not refresh:
        return
    try:
        if float(expiry or 0) - time.time() > 86400:
            return
    except ValueError:
        pass
    resp = _tidal_auth({"grant_type": "refresh_token", "refresh_token": refresh})
    if resp.get("access_token"):
        update_session_config(config_path, "tidal", {
            "access_token": resp["access_token"],
            "token_expiry": str(resp.get("expires_in", 604800) + time.time())})


@app.post("/api/sources/tidal/start")
def tidal_start(request: Request):
    """Start Tidal's device login: open `url` in a browser, then poll."""
    _session_from_request(request)
    from streamrip.client import tidal as _T
    r = requests.post(f"{_T.AUTH_URL}/device_authorization",
                      data={"client_id": _T.CLIENT_ID, "scope": "r_usr w_usr w_sub"}, timeout=20)
    d = r.json()
    url = d.get("verificationUriComplete", "")
    if not url:
        raise HTTPException(502, detail="Tidal didn't return a login link")
    if not url.startswith("http"):
        url = "https://" + url
    return {"device_code": d["deviceCode"], "url": url, "interval": d.get("interval", 2)}


@app.post("/api/sources/tidal/poll")
def tidal_poll(req: TidalPollRequest, request: Request):
    """pending | ok (tokens saved for this login and returned for the app to keep) | error"""
    sess = _session_from_request(request)
    resp = _tidal_auth({"device_code": req.device_code,
                        "grant_type": "urn:ietf:params:oauth:grant-type:device_code"})
    if resp.get("access_token"):
        info = {"user_id": resp["user"]["userId"], "country_code": resp["user"]["countryCode"],
                "access_token": resp["access_token"], "refresh_token": resp["refresh_token"],
                "token_expiry": resp["expires_in"] + time.time()}
        _set_tidal(sess["config_path"], info)
        sess.get("shared", set()).discard("tidal")
        return {"status": "ok", "tokens": {k: str(info[k]) for k in TIDAL_KEYS},
                "sources": session_sources(sess["config_path"])}
    if resp.get("error") in ("authorization_pending", "slow_down"):
        return {"status": "pending"}
    return {"status": "error", "detail": "Tidal login expired or refused, start again"}


@app.post("/api/sources/tidal/disconnect")
def tidal_disconnect(request: Request):
    sess = _session_from_request(request)
    _set_tidal(sess["config_path"], {})
    _apply_server_account(sess, "tidal")
    return {"sources": session_sources(sess["config_path"])}


def _apply_server_account(sess, service: str):
    """After a user disconnects their own account, fall back to the server's one."""
    server = ACCOUNTS.load() if ACCOUNTS else {}
    if service == "qobuz" and server.get("qobuz", {}).get("email"):
        update_session_config(sess["config_path"], "qobuz", {
            "email_or_userid": server["qobuz"]["email"],
            "password_or_token": server["qobuz"]["password_md5"], "use_auth_token": False})
        sess.setdefault("shared", set()).add("qobuz")
    elif service == "tidal" and server.get("tidal", {}).get("refresh_token"):
        try:
            _set_tidal(sess["config_path"], ACCOUNTS.tidal_fresh())
            sess.setdefault("shared", set()).add("tidal")
        except Exception:
            pass


@app.get("/", response_class=HTMLResponse)
async def index():
    return FileResponse(
        str(STATIC_DIR / "index.html"),
        headers={"Cache-Control": "no-cache, must-revalidate"},
    )


@app.get("/static/{file_path:path}")
async def static_files(file_path: str):
    full = (STATIC_DIR / file_path).resolve()
    if not full.is_relative_to(STATIC_DIR) or not full.is_file():
        raise HTTPException(404)
    return FileResponse(str(full), headers={"Cache-Control": "no-cache, must-revalidate"})


@app.on_event("startup")
def _restore_jobs():
    _load_jobs()


@app.on_event("startup")
def _cleanup_orphan_session_configs():
    """Les sessions vivent en memoire : apres un redemarrage, les configs
    restees dans SESSION_CONFIG_DIR (qui contiennent des ARL) sont orphelines."""
    for f in Path(SESSION_CONFIG_DIR).glob("*.toml"):
        f.unlink(missing_ok=True)
    for f in Path("/tmp").glob("streamrip_urls_*.txt"):
        f.unlink(missing_ok=True)


@app.get("/download/rip-stream.apk")
async def download_apk():
    """Serves the Android APK built by scripts/build-apk.sh."""
    apk = Path(APK_PATH)
    if not apk.is_file():
        raise HTTPException(404)
    return FileResponse(str(apk), media_type="application/vnd.android.package-archive",
                        filename="rip-stream.apk", headers={"Cache-Control": "no-cache"})


@app.get("/health")
async def health():
    return {"status": "ok"}
