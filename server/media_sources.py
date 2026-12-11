"""Share any video, get the song.

Reads the song a video platform itself attaches to a post (TikTok sound,
YouTube Shorts "Music" section, Instagram / Facebook reel audio). No audio
recognition, no logins, no cookies: only what the public page or API says.

`find_song(url, ytdlp_info=None)` returns a dict:
    platform  short key ("tiktok", "instagram", ...)
    site      display name ("TikTok", "Instagram", ...)
    kind      what the post is called on that site ("post", "reel", "Short", ...)
    found     True when a real song was found
    artist, title, album
    is_original  True when the post uses its own sound (no song to download)
    reason    message for the user when found is False
    via       where the data came from ("yt-dlp", "TikTok page", ...)

Every network call has a timeout and every extractor fails softly: the worst
case is found=False with a clear reason, never an exception.
"""
from __future__ import annotations

import base64
import html
import json
import re
import urllib.parse

import requests

BROWSER_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
              "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
# What a desktop browser sends when it opens a page. Facebook and Instagram
# answer a bare User-Agent with an error page, but serve these normally.
HEADERS = {"User-Agent": BROWSER_UA,
           "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
           "Accept-Language": "en-US,en;q=0.9", "Upgrade-Insecure-Requests": "1",
           "Sec-Fetch-Mode": "navigate", "Sec-Fetch-Site": "none", "Sec-Fetch-Dest": "document", "Sec-Fetch-User": "?1"}
TIMEOUT = 20

# host suffix -> platform key
_HOSTS = {
    "tiktok.com": "tiktok",
    "instagram.com": "instagram", "instagr.am": "instagram",
    "facebook.com": "facebook", "fb.watch": "facebook", "fb.com": "facebook",
    "snapchat.com": "snapchat",
    "x.com": "x", "twitter.com": "x", "t.co": "x", "fxtwitter.com": "x", "vxtwitter.com": "x",
    "reddit.com": "reddit", "redd.it": "reddit",
    "twitch.tv": "twitch",
}
SITES = {
    "tiktok": ("TikTok", "post"), "instagram": ("Instagram", "post"),
    "youtube": ("YouTube", "Short"), "facebook": ("Facebook", "reel"),
    "snapchat": ("Snapchat", "Spotlight"), "x": ("X", "post"),
    "reddit": ("Reddit", "post"), "twitch": ("Twitch", "clip"),
}
# Platforms that never attach a song to a video in their public data.
NO_SONG_DATA = {"snapchat", "x", "reddit", "twitch"}

SHORT_HOSTS = ("vm.tiktok.com", "vt.tiktok.com", "t.co", "redd.it", "fb.watch",
               "t.snapchat.com", "instagr.am")
_SHORT_PATHS = (("tiktok.com", "/t/"), ("instagram.com", "/share/"),
                ("facebook.com", "/share/"), ("reddit.com", "/s/"), ("snapchat.com", "/t/"))

# "original sound - user" and its translations: the post uses its own audio.
ORIGINAL_RE = re.compile(
    r"^\s*(?:"
    r"original\s+(?:sound|audio)|son\s+original|sonido\s+original|audio\s+original|"
    r"som\s+original|[aá]udio\s+original|suono\s+originale|audio\s+originale|"
    r"originalton|originalsound|original-?ton|оригинальный\s+звук|оригінальний\s+звук|"
    r"原聲|原声|オリジナル楽曲|オリジナル音源|오리지널\s*사운드|orijinal\s+ses|"
    r"d[źz]wi[ęe]k\s+oryginalny|origineel\s+geluid|suara\s+asli|bunyi\s+asal|"
    r"âm\s+thanh\s+gốc|الصوت\s+الأصلي|เสียงต้นฉบับ|πρωτότυπος\s+ήχος|"
    r"originální\s+zvuk|eredeti\s+hang|sunet\s+original|alkuperäinen\s+ääni|"
    r"originalljud|original\s+lyd|originalni\s+zvuk|मूल\s+ध्वनि|"
    r"son\s+d['’]origine|son\s+originel)\b",
    re.IGNORECASE)
_ORIGINAL_ANYWHERE = re.compile(r"[·•\-–]\s*original\s+(?:audio|sound)\s*$", re.IGNORECASE)


def is_original(title: str) -> bool:
    t = (title or "").strip()
    return bool(t) and bool(ORIGINAL_RE.search(t) or _ORIGINAL_ANYWHERE.search(t))


def platform_of(url: str):
    """Platform key for a video link, or None if it isn't one we read."""
    try:
        p = urllib.parse.urlparse(url)
    except Exception:
        return None
    host = (p.netloc or "").lower().split(":")[0]
    path = p.path or "/"
    if host.endswith("youtube.com") and path.startswith("/shorts/"):
        return "youtube"
    for h, key in _HOSTS.items():
        if host == h or host.endswith("." + h):
            if key == "facebook" and not re.search(
                    r"/(reels?|share|watch|videos?|story\.php|groups/[^/]+/permalink)\b|^/[^/]+/videos/",
                    path + ("?" + p.query if p.query else "")) and host != "fb.watch":
                return None
            if key == "x" and host != "t.co" and "/status/" not in path:
                return None
            if key == "reddit" and host != "redd.it" and not re.search(r"/comments/|/s/", path) \
                    and not host.startswith("v."):
                return None
            if key == "twitch" and not (host.startswith("clips.") or "/clip/" in path or "/videos/" in path):
                return None
            if key == "instagram" and not re.search(r"/(reels?|p|tv|share)/", path) \
                    and host != "instagr.am":
                return None
            return key
    return None


def is_short_link(url: str) -> bool:
    p = urllib.parse.urlparse(url)
    host = p.netloc.lower()
    if any(host == h for h in SHORT_HOSTS):
        return True
    return any((host == h or host.endswith("." + h)) and p.path.startswith(pre)
               for h, pre in _SHORT_PATHS)


def _get(url, session=None, **kw):
    """GET as a browser would. Returns a response or None."""
    try:
        h = dict(HEADERS)
        h.update(kw.pop("headers", {}) or {})
        return (session or requests).get(url, headers=h, timeout=TIMEOUT, **kw)
    except Exception:
        return None


def expand(url: str) -> str:
    """Follows share / short links to the real post URL."""
    if not is_short_link(url):
        return url
    r = _get(url, allow_redirects=True)
    if r is None:
        return url
    final = str(r.url or url)
    if final == url or final.rstrip("/") == url.rstrip("/"):
        # Some share pages only redirect in HTML (canonical / og:url / refresh).
        m = re.search(r'http-equiv="refresh"[^>]+URL=([^"]+)"', r.text or "", re.I) or \
            re.search(r'<link[^>]+rel="canonical"[^>]+href="([^"]+)"', r.text or "") or \
            re.search(r'<meta[^>]+property="og:url"[^>]+content="([^"]+)"', r.text or "")
        if m:
            final = html.unescape(m.group(1))
    return final


def _result(platform, **kw):
    site, kind = SITES.get(platform, ("This site", "post"))
    out = {"platform": platform, "site": site, "kind": kind, "found": False,
           "artist": "", "title": "", "album": "", "is_original": False,
           "reason": "", "via": ""}
    out.update(kw)
    return out


def _song(platform, title, artist, album="", via=""):
    title, artist = (title or "").strip(), (artist or "").strip()
    if not title:
        return None
    if is_original(title) or (artist and is_original(artist)):
        return _result(platform, is_original=True, title=title, artist=artist, via=via)
    return _result(platform, found=True, title=title, artist=artist,
                   album=(album or "").strip(), via=via)


# ------------------------------------------------------------------ yt-dlp
def from_ytdlp(platform: str, info) -> dict | None:
    """Uses yt-dlp's own track / artist fields (never the video title)."""
    if not isinstance(info, dict):
        return None
    track = (info.get("track") or "").strip()
    artist = (info.get("artist") or ", ".join(info.get("artists") or []) or "").strip()
    if not track:
        return None
    if is_original(track):
        return _result(platform, is_original=True, title=track, artist=artist, via="yt-dlp")
    if not artist:
        return None
    return _song(platform, track, artist, info.get("album") or "", via="yt-dlp")


# ------------------------------------------------------------------ TikTok
def parse_tiktok(page: str):
    m = re.search(r'<script id="__UNIVERSAL_DATA_FOR_REHYDRATION__"[^>]*>(.*?)</script>', page or "", re.S)
    if not m:
        return None
    try:
        data = json.loads(m.group(1))
        item = data["__DEFAULT_SCOPE__"]["webapp.video-detail"]["itemInfo"]["itemStruct"]
    except Exception:
        return None
    music = item.get("music") or {}
    title = (music.get("title") or "").strip()
    if not title:
        return _result("tiktok", via="TikTok page")
    artist = (music.get("authorName") or "").strip()
    if music.get("original") or is_original(title):
        return _result("tiktok", is_original=True, title=title, artist=artist, via="TikTok page",
                       card=song_card(music))
    return _song("tiktok", title, artist, music.get("album") or "", via="TikTok page")


def song_card(music: dict) -> dict:
    """The song card TikTok shows under a post whose sound is an "original sound" that
    is really a released song (music.tt2dsp: the song's ids on Apple Music and Spotify).
    Platform 1 = Apple Music, 3 = Spotify."""
    out = {}
    infos = ((music or {}).get("tt2dsp") or {}).get("tt_to_dsp_song_infos") or []
    for i in infos if isinstance(infos, list) else []:
        sid = str((i or {}).get("SongId") or "").strip()
        key = {1: "apple", 3: "spotify"}.get((i or {}).get("Platform"))
        if sid and key and key not in out:
            out[key] = sid
    return out


def parse_itunes(data) -> tuple | None:
    """iTunes lookup (public, no key): {"results": [{"trackName", "artistName", …}]}."""
    for r in (data or {}).get("results") or []:
        if r.get("trackName") and r.get("artistName"):
            return r["trackName"], r["artistName"], r.get("collectionName") or ""
    return None


def parse_spotify_embed(page: str) -> tuple | None:
    """open.spotify.com/embed/track/<id>: the page data has the title and the artists."""
    m = re.search(r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', page or "", re.S)
    if not m:
        return None
    try:
        ent = json.loads(m.group(1))["props"]["pageProps"]["state"]["data"]["entity"]
    except Exception:
        return None
    title = (ent.get("name") or ent.get("title") or "").strip()
    artists = ", ".join(a.get("name", "") for a in ent.get("artists") or [] if a.get("name"))
    return (title, artists, "") if title and artists else None


def from_song_card(card: dict):
    """Title and artist for a song card: Apple's iTunes lookup, then Spotify's embed page."""
    if card.get("apple"):
        r = _get(f"https://itunes.apple.com/lookup?id={card['apple']}&entity=song")
        try:
            got = parse_itunes(r.json()) if r is not None and r.status_code == 200 else None
        except Exception:
            got = None
        if got:
            return _song("tiktok", *got, via="TikTok song card")
    if card.get("spotify"):
        r = _get(f"https://open.spotify.com/embed/track/{card['spotify']}")
        got = parse_spotify_embed(r.text) if r is not None and r.status_code == 200 else None
        if got:
            return _song("tiktok", *got, via="TikTok song card")
    return None


def tiktok(url: str):
    for _ in range(2):  # TikTok now and then serves a page without the post data
        r = _get(url, allow_redirects=True)
        res = parse_tiktok(r.text) if r is not None and r.status_code == 200 else None
        if res is not None:
            # "original sound" that TikTok itself recognised as a released song
            if not res["found"] and res.get("card"):
                return from_song_card(res["card"]) or res
            return res
    return None


# ------------------------------------------------------------------ YouTube Shorts
def _yt_initial_data(page: str):
    m = re.search(r"var ytInitialData\s*=\s*(\{.*?\});\s*</script>", page or "", re.S)
    if not m:
        return None
    try:
        return json.loads(m.group(1))
    except Exception:
        return None


def _walk(o, key):
    if isinstance(o, dict):
        for k, v in o.items():
            if k == key:
                yield v
            yield from _walk(v, key)
    elif isinstance(o, list):
        for v in o:
            yield from _walk(v, key)


def _text(v):
    if isinstance(v, dict):
        return v.get("content") or v.get("simpleText") or "".join(
            r.get("text", "") for r in v.get("runs") or [])
    return v or ""


def parse_youtube(page: str):
    data = _yt_initial_data(page)
    if data is None:
        return None
    for vm in _walk(data, "videoAttributeViewModel"):
        if not isinstance(vm, dict):
            continue
        title, artist = _text(vm.get("title")), _text(vm.get("subtitle"))
        album = _text(vm.get("secondarySubtitle"))
        r = _song("youtube", title, artist, album, via="YouTube page")
        if r:
            return r
    # Older layout: "Music" rows in the description.
    for row in _walk(data, "videoDescriptionMusicSectionRenderer"):
        for card in _walk(row, "videoAttributeViewModel"):
            r = _song("youtube", _text(card.get("title")), _text(card.get("subtitle")),
                      _text(card.get("secondarySubtitle")), via="YouTube page")
            if r:
                return r
    return _result("youtube", via="YouTube page")


def youtube(url: str):
    vid = re.search(r"/shorts/([\w-]{6,})", url)
    target = f"https://www.youtube.com/watch?v={vid.group(1)}" if vid else url
    for _ in range(2):  # one retry: YouTube now and then answers without the page data
        r = _get(target, headers={"Cookie": "CONSENT=YES+1; SOCS=CAI"})
        res = parse_youtube(r.text) if r is not None and r.status_code == 200 else None
        if res is not None:
            return res
    return None


# ------------------------------------------------------------------ Instagram
_IG_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
IG_APP_ID = "936619743392459"
IG_DOC_ID = "27130156389949648"
IG_QUERY = "PolarisLoggedOutDesktopWWWPostRootContentQuery"


def instagram_pk(shortcode: str) -> int:
    n = 0
    for c in shortcode[:11]:
        n = n * 64 + _IG_ALPHABET.index(c)
    return n


def parse_instagram(data):
    try:
        media = data["data"]["xig_polaris_media"]
    except Exception:
        return None
    if not media:
        return None
    # The song sits in clips_metadata (or a sibling block, depending on the
    # post type): look for the first music / original-sound block anywhere.
    for m in _walk(media, "music_asset_info"):
        if isinstance(m, dict) and m.get("title"):
            return _song("instagram", m["title"], m.get("display_artist") or "", via="Instagram")
    for orig in _walk(media, "original_sound_info"):
        if isinstance(orig, dict) and orig:
            owner = ((orig.get("ig_artist") or {}).get("username") or "")
            return _result("instagram", is_original=True,
                           title=orig.get("original_audio_title") or "Original audio",
                           artist=owner, via="Instagram")
    return _result("instagram", via="Instagram")


def instagram(url: str):
    m = re.search(r"instagram\.com/(?:[\w.]+/)?(?:reels?|p|tv)/([\w-]+)", url)
    if not m:
        return None
    pk = instagram_pk(m.group(1))
    try:
        s = requests.Session()
        home = _get("https://www.instagram.com/", session=s)
        lsd = re.search(r'\["LSD",\[\],\{"token":"([^"]+)"', home.text if home is not None else "")
        if not lsd:
            return None
        r = s.post("https://www.instagram.com/api/graphql", timeout=TIMEOUT, headers={
            "User-Agent": BROWSER_UA, "Accept": "*/*", "Accept-Language": HEADERS["Accept-Language"],
            "X-IG-App-ID": IG_APP_ID, "X-FB-LSD": lsd.group(1), "X-FB-Friendly-Name": IG_QUERY,
            "X-CSRFToken": s.cookies.get("csrftoken") or "", "X-Requested-With": "XMLHttpRequest",
            "Referer": url, "Origin": "https://www.instagram.com",
            "Sec-Fetch-Mode": "cors", "Sec-Fetch-Site": "same-origin", "Sec-Fetch-Dest": "empty"}, data={
            "lsd": lsd.group(1), "fb_api_caller_class": "RelayModern",
            "fb_api_req_friendly_name": IG_QUERY, "server_timestamps": "true",
            "variables": json.dumps({"media_id": str(pk)}), "doc_id": IG_DOC_ID})
        return parse_instagram(r.json())
    except Exception:
        return None


# ------------------------------------------------------------------ Facebook
_FB_TRACK = re.compile(
    r'"soundtrack_info":(null|\{[^{}]*\}),"track_title":(null|"(?:[^"\\]|\\.)*")'
    r'.{0,2500}?"id":"([A-Za-z0-9+/=]{16,})"', re.S)


def _fb_video_id(url: str):
    m = re.search(r"/(?:reels?|videos)/(?:[^/?]+/)?(\d{6,})", url) or \
        re.search(r"[?&](?:v|story_fbid)=(\d{6,})", url)
    return m.group(1) if m else None


def parse_facebook(page: str, video_id: str = None):
    first = None
    for m in _FB_TRACK.finditer(page or ""):
        try:
            owner = base64.b64decode(m.group(3) + "==").decode("utf-8", "ignore")
        except Exception:
            owner = ""
        hit = (m.group(1), m.group(2))
        if first is None:
            first = hit
        if video_id and owner.endswith(video_id):
            first = hit
            break
    if first is None:
        return None
    info_raw, track_raw = first
    info = json.loads(info_raw) if info_raw != "null" else None
    track = json.loads(track_raw) if track_raw != "null" else ""
    if not info or not track:
        return _result("facebook", via="Facebook page")
    if " · " in track:
        artist, title = track.split(" · ", 1)
    else:
        artist, title = "", track
    if info.get("type") != "LIBRARY_MUSIC" or is_original(title) or is_original(track):
        return _result("facebook", is_original=True, title=title, artist=artist, via="Facebook page")
    return _song("facebook", title, artist, via="Facebook page")


def facebook(url: str):
    r = _get(url, allow_redirects=True)
    if r is None or r.status_code != 200:
        return None
    final = str(r.url or url)
    vid = _fb_video_id(final) or _fb_video_id(url)
    res = parse_facebook(r.text, vid)
    if res is None and vid and "/reel/" not in final:
        # Plain /videos/ pages leave the soundtrack out; the reel view of the
        # same video has it.
        r2 = _get(f"https://www.facebook.com/reel/{vid}", allow_redirects=True)
        if r2 is not None and r2.status_code == 200:
            res = parse_facebook(r2.text, vid)
    if res is None and vid:
        # The video page loaded but carries no soundtrack block at all.
        res = _result("facebook", via="Facebook page")
    return res


EXTRACTORS = {"tiktok": tiktok, "youtube": youtube, "instagram": instagram, "facebook": facebook}


def no_song_reason(res: dict) -> str:
    site, kind = res.get("site") or "This site", res.get("kind") or "post"
    if res.get("is_original"):
        title, artist = res.get("title") or "", res.get("artist") or ""
        name = title if (not artist or artist.lower() in title.lower()) else f"{title} - {artist}"
        what = "original audio" if res.get("platform") in ("instagram", "facebook") else "an original sound"
        return f"This {site} {kind} uses {what}, no song to download" + (f" ({name})" if name else "")
    if res.get("platform") in NO_SONG_DATA:
        return f"{site} doesn't say which song is in this video, so there's no song to download"
    if res.get("via"):  # the platform answered but attached no song
        return f"This {site} {kind} doesn't say which song it uses"
    return (f"Couldn't read the song from this {site} {kind}: it may be private or deleted, "
            f"or {site} didn't answer. Try again later")


def find_song(url: str, ytdlp_info=None) -> dict:
    """Main entry. `ytdlp_info` is yt-dlp's -J output for the URL when the
    caller already has it (or None)."""
    platform = platform_of(url) or "other"
    try:
        url = expand(url)
        platform = platform_of(url) or platform
        res = from_ytdlp(platform, ytdlp_info)
        if res is None and platform in NO_SONG_DATA:
            res = _result(platform)
        else:
            # TikTok marks custom-named original sounds only in its own data,
            # so a yt-dlp "song" is double-checked there.
            if (res is None or not res["found"] or platform == "tiktok") and platform in EXTRACTORS:
                own = EXTRACTORS[platform](url)
                if own is not None and (res is None or own["found"] or own["is_original"]):
                    res = own
            if res is None:
                res = _result(platform)
    except Exception:
        res = _result(platform)
    res["url"] = url
    if platform in ("instagram", "facebook"):
        res["kind"] = "reel" if re.search(r"/reels?/|/share/r/", url) else ("video" if platform == "facebook" else "post")
    if not res["found"]:
        res["reason"] = no_song_reason(res)
    return res


def describe(res: dict) -> str:
    """'Song from TikTok post: Artist - Title'."""
    who = f"{res['artist']} - {res['title']}" if res.get("artist") else res.get("title", "")
    return f"Song from {res['site']} {res['kind']}: {who}"
