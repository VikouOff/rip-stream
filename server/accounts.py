#!/usr/bin/env python3
"""Server-wide music service logins for Rip Stream.

The server admin logs in once (scripts/setup.sh --accounts runs this file);
every Rip Stream user and the CLI then get these accounts, unless they connect
their own in the app. Stored in ACCOUNTS_FILE (JSON, mode 600).

  python accounts.py status
  python accounts.py deezer       [ARL]      cookie "arl" from deezer.com
  python accounts.py qobuz        [EMAIL]    email + password (asked, hidden)
  python accounts.py tidal                   prints a login link, waits for you
  python accounts.py spotify                 prints a login link, you paste back the URL
  python accounts.py remove       SERVICE
"""
import getpass
import hashlib
import json
import os
import re
import secrets
import sys
import tempfile
import time
import urllib.parse

import requests

ACCOUNTS_FILE = os.environ.get("ACCOUNTS_FILE", "/etc/ripstream/accounts.json")
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131 Safari/537.36"
SERVICES = ("deezer", "qobuz", "tidal", "spotify")
TIDAL_KEYS = ("user_id", "country_code", "access_token", "refresh_token", "token_expiry")
SPOTIFY_REDIRECT = os.environ.get("SPOTIFY_REDIRECT_URI", "http://127.0.0.1:8888/callback")
SPOTIFY_SCOPES = "playlist-read-private playlist-read-collaborative user-library-read"


# ------------------------------------------------------------------ storage
def load() -> dict:
    try:
        with open(ACCOUNTS_FILE, encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save(data: dict):
    d = os.path.dirname(ACCOUNTS_FILE) or "."
    os.makedirs(d, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=d, prefix=".accounts-")
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2)
    os.chmod(tmp, 0o600)
    os.replace(tmp, ACCOUNTS_FILE)


def get(service: str) -> dict:
    return load().get(service) or {}


def put(service: str, values: dict):
    data = load()
    data[service] = values
    save(data)


# ------------------------------------------------------------------ checks
def deezer_user(arl: str) -> str:
    """Deezer user name for this ARL, '' if invalid."""
    arl = (arl or "").strip()
    if len(arl) < 100 or not re.fullmatch(r"[a-f0-9]+", arl):
        return ""
    try:
        r = requests.post("https://www.deezer.com/ajax/gw-light.php",
                          params={"method": "deezer.getUserData", "input": 3,
                                  "api_version": "1.0", "api_token": ""},
                          headers={"Cookie": f"arl={arl}", "User-Agent": UA}, json={}, timeout=15)
        u = r.json().get("results", {}).get("USER", {})
        if str(u.get("USER_ID", 0)) in ("", "0", "None"):
            return ""
        opts = u.get("OPTIONS") or {}
        flac = opts.get("web_lossless") or opts.get("mobile_lossless")
        return f"{u.get('BLOG_NAME') or u.get('USER_ID')}" + (", FLAC" if flac else ", no FLAC (free plan?)")
    except Exception:
        return ""


def qobuz_check(email: str, password_md5: str) -> str:
    """'' if the account can download, else the reason."""
    import asyncio
    base = os.environ.get("STREAMRIP_CONFIG", "")
    if not os.path.exists(base):
        return f"streamrip config not found ({base}), can't check the Qobuz login"
    from streamrip.config import Config
    from streamrip.client import QobuzClient
    tmp = tempfile.NamedTemporaryFile("w", suffix=".toml", delete=False)
    tmp.write(open(base, encoding="utf-8").read())
    tmp.close()
    os.chmod(tmp.name, 0o600)
    try:
        cfg = Config(tmp.name)
        cfg.session.qobuz.email_or_userid = email
        cfg.session.qobuz.password_or_token = password_md5
        cfg.session.qobuz.use_auth_token = False

        async def go():
            c = QobuzClient(cfg)
            try:
                await c.login()
            finally:
                await c.session.close()
        asyncio.run(go())
        return ""
    except Exception as e:
        n = e.__class__.__name__
        if n == "IneligibleError":
            return "free Qobuz accounts can't download: a Studio or Sublime subscription is needed"
        if n in ("AuthenticationError", "MissingCredentialsError"):
            return "wrong email or password"
        return f"login failed ({n}: {e})"
    finally:
        os.unlink(tmp.name)


def tidal_auth(data: dict) -> dict:
    """POST to Tidal's token endpoint with the client secret in the body
    (Tidal's CDN blocks streamrip's HTTP Basic auth)."""
    from streamrip.client import tidal as T
    body = {"client_id": T.CLIENT_ID, "client_secret": T.AUTH.password,
            "scope": "r_usr w_usr w_sub", **data}
    r = requests.post(f"{T.AUTH_URL}/token", data=body, timeout=20)
    try:
        return r.json()
    except ValueError:
        return {"status": r.status_code, "error": "blocked"}


def tidal_tokens(resp: dict) -> dict:
    user = resp.get("user") or {}
    return {"user_id": str(user.get("userId") or resp.get("user_id") or ""),
            "country_code": user.get("countryCode") or "US",
            "access_token": resp["access_token"], "refresh_token": resp.get("refresh_token", ""),
            "token_expiry": str(time.time() + int(resp.get("expires_in", 604800)))}


def tidal_fresh() -> dict:
    """The server Tidal tokens, refreshed if they expire within a day ({} if none)."""
    t = get("tidal")
    if not t.get("refresh_token"):
        return t
    try:
        if float(t.get("token_expiry") or 0) - time.time() > 86400:
            return t
    except ValueError:
        pass
    resp = tidal_auth({"grant_type": "refresh_token", "refresh_token": t["refresh_token"]})
    if resp.get("access_token"):
        t = {**t, "access_token": resp["access_token"],
             "token_expiry": str(time.time() + int(resp.get("expires_in", 604800)))}
        put("tidal", t)
    return t


def spotify_user_token() -> str:
    """Access token of the server's Spotify login (reads private playlists), '' if none."""
    s = get("spotify")
    if not s.get("refresh_token"):
        return ""
    if s.get("access_token") and float(s.get("expires", 0)) - time.time() > 60:
        return s["access_token"]
    cid, sec = os.environ.get("SPOTIFY_CLIENT_ID", ""), os.environ.get("SPOTIFY_CLIENT_SECRET", "")
    if not cid or not sec:
        return ""
    try:
        r = requests.post("https://accounts.spotify.com/api/token", auth=(cid, sec), timeout=15,
                          data={"grant_type": "refresh_token", "refresh_token": s["refresh_token"]})
        d = r.json()
    except Exception:
        return ""
    if not d.get("access_token"):
        return ""
    s = {**s, "access_token": d["access_token"], "expires": time.time() + int(d.get("expires_in", 3600))}
    if d.get("refresh_token"):
        s["refresh_token"] = d["refresh_token"]
    put("spotify", s)
    return s["access_token"]


def status() -> dict:
    """{service: short description} for each configured account (no secrets)."""
    a, out = load(), {}
    if a.get("deezer", {}).get("arl"):
        out["deezer"] = a["deezer"].get("user") or "ARL set"
    if a.get("qobuz", {}).get("email"):
        out["qobuz"] = a["qobuz"]["email"]
    if a.get("tidal", {}).get("refresh_token"):
        out["tidal"] = f"user {a['tidal'].get('user_id') or '?'} ({a['tidal'].get('country_code', '')})"
    if a.get("spotify", {}).get("refresh_token"):
        out["spotify"] = a["spotify"].get("user") or "logged in"
    return out


# ------------------------------------------------------------------ CLI
def _ask(prompt: str, secret: bool = False) -> str:
    try:
        return (getpass.getpass(prompt) if secret else input(prompt)).strip()
    except (EOFError, KeyboardInterrupt):
        print()
        sys.exit(1)


def cmd_deezer(arl=""):
    print("Deezer ARL: on a computer, log in to deezer.com, press F12 → Application (Chrome)")
    print("or Storage (Firefox) → Cookies → https://www.deezer.com → copy the value of 'arl'.")
    arl = arl or _ask("ARL (hidden): ", secret=True)
    who = deezer_user(arl)
    if not who:
        sys.exit("✗ Deezer refused this ARL (expired, or not copied completely: it's 192 characters)")
    put("deezer", {"arl": arl, "user": who})
    print(f"✓ Deezer: {who}")


def cmd_qobuz(email=""):
    print("Qobuz: needs a Studio or Sublime subscription (free accounts can't download).")
    print("Signed up with Google/Apple/Facebook? Set a Qobuz password first on qobuz.com.")
    email = email or _ask("Qobuz email: ")
    pw = _ask("Qobuz password (hidden): ", secret=True)
    md5 = hashlib.md5(pw.encode()).hexdigest()
    err = qobuz_check(email, md5)
    if err:
        sys.exit(f"✗ Qobuz: {err}")
    put("qobuz", {"email": email, "password_md5": md5})
    print(f"✓ Qobuz: {email}")


def cmd_tidal():
    from streamrip.client import tidal as T
    d = requests.post(f"{T.AUTH_URL}/device_authorization",
                      data={"client_id": T.CLIENT_ID, "scope": "r_usr w_usr w_sub"}, timeout=20).json()
    url = d.get("verificationUriComplete", "")
    if not url:
        sys.exit(f"✗ Tidal didn't return a login link: {d}")
    url = url if url.startswith("http") else "https://" + url
    print("Open this link on any device, log in to Tidal and approve:\n")
    print(f"    {url}\n")
    print("Waiting (5 minutes max)...", flush=True)
    deadline = time.time() + int(d.get("expiresIn", 300))
    while time.time() < deadline:
        time.sleep(max(2, int(d.get("interval", 2))))
        resp = tidal_auth({"device_code": d["deviceCode"],
                           "grant_type": "urn:ietf:params:oauth:grant-type:device_code"})
        if resp.get("access_token"):
            t = tidal_tokens(resp)
            put("tidal", t)
            print(f"✓ Tidal: user {t['user_id']} ({t['country_code']})")
            return
        if resp.get("error") not in ("authorization_pending", "slow_down"):
            sys.exit(f"✗ Tidal login failed: {resp.get('error_description') or resp.get('error') or resp}")
    sys.exit("✗ Tidal login timed out, run it again")


def cmd_spotify():
    cid, sec = os.environ.get("SPOTIFY_CLIENT_ID", ""), os.environ.get("SPOTIFY_CLIENT_SECRET", "")
    if not cid or not sec:
        sys.exit("✗ Spotify API keys are needed first (setup.sh settings → Spotify, docs/SETUP.md step 4)")
    print("Spotify login (lets the server read your private and collaborative playlists).")
    print(f"1. In your app on https://developer.spotify.com/dashboard → Settings → Redirect URIs,")
    print(f"   add exactly:  {SPOTIFY_REDIRECT}   and save.")
    state = secrets.token_urlsafe(12)
    url = "https://accounts.spotify.com/authorize?" + urllib.parse.urlencode({
        "client_id": cid, "response_type": "code", "redirect_uri": SPOTIFY_REDIRECT,
        "scope": SPOTIFY_SCOPES, "state": state})
    print("2. Open this link on any device and accept:\n")
    print(f"    {url}\n")
    print("3. Your browser then goes to a page that doesn't load (127.0.0.1): that's expected.")
    print("   Copy the whole address from the address bar and paste it here.")
    back = _ask("Address: ")
    q = urllib.parse.parse_qs(urllib.parse.urlparse(back).query)
    if q.get("error"):
        sys.exit(f"✗ Spotify: {q['error'][0]}")
    if q.get("state", [""])[0] != state or not q.get("code"):
        sys.exit("✗ That isn't the address Spotify sent you to (no code, or from an older link)")
    r = requests.post("https://accounts.spotify.com/api/token", auth=(cid, sec), timeout=15,
                      data={"grant_type": "authorization_code", "code": q["code"][0],
                            "redirect_uri": SPOTIFY_REDIRECT})
    d = r.json()
    if not d.get("refresh_token"):
        sys.exit(f"✗ Spotify refused the code: {d.get('error_description') or d}")
    me = requests.get("https://api.spotify.com/v1/me",
                      headers={"Authorization": f"Bearer {d['access_token']}"}, timeout=15).json()
    user = me.get("display_name") or me.get("id") or "?"
    put("spotify", {"refresh_token": d["refresh_token"], "access_token": d["access_token"],
                    "expires": time.time() + int(d.get("expires_in", 3600)), "user": user})
    print(f"✓ Spotify: {user}")


def main(argv):
    if not argv or argv[0] in ("-h", "--help", "help"):
        print(__doc__)
        return
    cmd, rest = argv[0], argv[1:]
    if cmd == "status":
        st = status()
        for s in SERVICES:
            print(f"{s:<11} {st.get(s, '-')}")
        return
    if cmd == "status-json":
        print(json.dumps(status()))
        return
    if cmd == "remove":
        if not rest or rest[0] not in SERVICES:
            sys.exit(f"usage: remove {'|'.join(SERVICES)}")
        data = load()
        data.pop(rest[0], None)
        save(data)
        print(f"✓ {rest[0]} removed")
        return
    fn = {"deezer": cmd_deezer, "qobuz": cmd_qobuz, "tidal": cmd_tidal, "spotify": cmd_spotify}.get(cmd)
    if not fn:
        sys.exit(f"unknown command '{cmd}' (see --help)")
    fn(*rest[:1])


if __name__ == "__main__":
    main(sys.argv[1:])
