"""Offline tests of server/media_sources.py on saved platform data.
The Kotlin twin (MediaSourcesTest) reads the same files in tests/media-fixtures.

usage: python tests/test_media_sources.py   (no network)
"""
import json, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "server"))
import media_sources as M  # noqa: E402

FIX = os.path.join(ROOT, "tests", "media-fixtures")
fails = 0


def check(cond, what):
    global fails
    print(("ok   " if cond else "FAIL ") + what)
    fails += not cond


def rows(name):
    for line in open(os.path.join(FIX, name), encoding="utf-8"):
        if line.strip() and not line.startswith("#"):
            yield line.rstrip("\n").split("\t")


for kind, name in rows("original-titles.tsv"):
    check(M.is_original(name) == (kind == "original"), f"is_original({name!r}) == {kind == 'original'}")

for fixture, parser, vid, expect in rows("expected.tsv"):
    raw = open(os.path.join(FIX, fixture), encoding="utf-8").read()
    r = {"tiktok": lambda: M.parse_tiktok(raw), "youtube": lambda: M.parse_youtube(raw),
         "instagram": lambda: M.parse_instagram(json.loads(raw)),
         "facebook": lambda: M.parse_facebook(raw, vid or None)}[parser]()
    if expect.startswith("song:"):
        ok = r is not None and r["found"] and f"{r['artist']} - {r['title']}" == expect[5:]
    elif expect.startswith("original:"):
        ok = r is not None and not r["found"] and r["is_original"] and expect[9:] in r["title"]
    else:
        ok = r is not None and not r["found"] and not r["is_original"]
    check(ok, f"{fixture}: {expect}  (got {r and (r['artist'], r['title'], r['found'], r['is_original'])})")

for url, platform in [
    ("https://www.tiktok.com/@a/video/123", "tiktok"), ("https://vm.tiktok.com/ZMabc/", "tiktok"),
    ("https://www.youtube.com/shorts/pwabL95B1Do", "youtube"), ("https://www.youtube.com/watch?v=pwabL95B1Do", None),
    ("https://www.instagram.com/reel/Ddx35bfJUz1/", "instagram"), ("https://www.instagram.com/someartist/", None),
    ("https://www.facebook.com/reel/1161564823070427", "facebook"), ("https://www.facebook.com/SabrinaCarpenter", None),
    ("https://www.facebook.com/share/r/1EbYfYfqfc/", "facebook"), ("https://fb.watch/abc/", "facebook"),
    ("https://x.com/user/status/1", "x"), ("https://x.com/user", None), ("https://t.co/abc", "x"),
    ("https://www.reddit.com/r/music/comments/abc/x/", "reddit"), ("https://redd.it/abc", "reddit"),
    ("https://clips.twitch.tv/Abc", "twitch"), ("https://www.twitch.tv/someone", None),
    ("https://www.snapchat.com/@a/spotlight/W7", "snapchat"), ("https://open.spotify.com/track/1", None),
]:
    check(M.platform_of(url) == platform, f"platform_of({url}) == {platform}")

# "original sound" with TikTok's song card: ids of the real song on Apple Music / Spotify
raw = open(os.path.join(FIX, "tiktok-songcard.html"), encoding="utf-8").read()
check(M.parse_tiktok(raw).get("card") == {"apple": "1562168036", "spotify": "7G3RTfztBkLI3BPq3PZsty"},
      "tiktok-songcard.html: song card ids")
check(not M.parse_tiktok(open(os.path.join(FIX, "tiktok-original.html"), encoding="utf-8").read()).get("card"),
      "tiktok-original.html: no song card")
check(M.parse_itunes(json.load(open(os.path.join(FIX, "itunes-lookup.json"), encoding="utf-8")))
      == ("La Plaie", "Josman", "J.O.$"), "itunes-lookup.json: Josman - La Plaie")
check(M.parse_spotify_embed(open(os.path.join(FIX, "spotify-embed.html"), encoding="utf-8").read())
      == ("La Plaie", "Josman", ""), "spotify-embed.html: Josman - La Plaie")

check(M.instagram_pk("Ddx35bfJUz1") == 3995220183536192757, "instagram_pk(Ddx35bfJUz1)")
print(f"\n{'all passed' if not fails else f'{fails} failed'}")
sys.exit(1 if fails else 0)
