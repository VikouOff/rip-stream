# Reaching the server from your phone

The server listens on `127.0.0.1:5050` (only the machine itself). Pick one of
these ways to reach it from the phone. They can be combined.

| | Internet exposure | HTTPS | Needs |
|---|---|---|---|
| [Tailscale](#tailscale) | none | not needed (WireGuard) | Tailscale app on the phone |
| [Cloudflare Tunnel](#cloudflare-tunnel) | public, through Cloudflare | yes, automatic | a domain on Cloudflare |
| [nginx + Let's Encrypt](#nginx--lets-encrypt) | public | yes (certbot) | a public IP with ports 80/443 open |

What a public setup exposes: the login (needs a valid Navidrome password **and**
a valid Deezer ARL, rate-limited to 10 tries/minute in the provided nginx
configs) and the job API (needs the session token from that login).

---

## Tailscale

Private: only your devices can reach the server.

1. Install Tailscale on the server (<https://tailscale.com/download/linux>) and
   run `sudo tailscale up`.
2. Make the server listen on its Tailscale IP. Either:
   - re-run `sudo ./scripts/setup.sh --host 0.0.0.0` and allow port 5050 **only
     on the tailscale interface**:

     ```sh
     # ufw
     sudo ufw allow in on tailscale0 to any port 5050
     # firewalld
     sudo firewall-cmd --zone=trusted --add-interface=tailscale0 --permanent && sudo firewall-cmd --reload
     # NixOS
     networking.firewall.interfaces.tailscale0.allowedTCPPorts = [ 5050 ];
     ```
   - or keep `127.0.0.1` and use Tailscale Serve (adds HTTPS):
     `sudo tailscale serve --bg --https=443 http://127.0.0.1:5050`
     → `https://<machine>.<tailnet>.ts.net`
3. Install Tailscale on the phone and log in to the same account.
4. In the app, **Server** = `http://100.x.y.z:5050` (from `tailscale ip -4`) or
   the `ts.net` address.

## Cloudflare Tunnel

Public HTTPS address without opening any port on your router.

1. Put your domain on Cloudflare (free plan).
2. Cloudflare dashboard → **Zero Trust** → **Networks** → **Tunnels** →
   **Create a tunnel** → *Cloudflared* → name it → copy the install command
   shown for your OS and run it on the server. It installs `cloudflared` as a
   service with its token.
3. In the tunnel → **Public Hostname** → **Add a public hostname**:

   | Field | Value |
   |---|---|
   | Subdomain | `rip` |
   | Domain | `example.com` |
   | Type | `HTTP` |
   | URL | `localhost:5050` (or `localhost:4534` with the NixOS router, see below) |

4. In the app, **Server** = `https://rip.example.com`.

Navidrome can go through the same tunnel: add `music` → `HTTP` →
`localhost:4533`. Then any Subsonic app works with `https://music.example.com`.

**Rate-limit the login (recommended).** Cloudflare sends traffic straight to the
server; to get the 10/minute login limit, point the hostname at nginx instead of
5050: use `deploy/nginx/ripstream.conf` (layout A, listen on `127.0.0.1:8080`)
or the NixOS router (`localhost:4534`), or add a Cloudflare rate-limiting rule
on `/api/login`.

### One domain for both (`/rip`)

If `music.example.com` already points to Navidrome, you can serve Rip Stream
under it instead of a new subdomain: route `music.example.com` through nginx
(layout B in `deploy/nginx/ripstream.conf`, or `deploy/nixos/navidrome.nix`),
which sends `/rip/api/*` to Rip Stream and everything else to Navidrome.

In the app, **Server** = `https://music.example.com/rip`.

## nginx + Let's Encrypt

For a server with a public IP and ports 80/443 forwarded to it.

1. DNS: an `A` record `rip.example.com` → your public IP.
2. Install nginx and certbot:
   `sudo apt install nginx certbot python3-certbot-nginx`
3. Copy the example and edit the domain names:

   ```sh
   sudo cp deploy/nginx/ripstream.conf /etc/nginx/conf.d/ripstream.conf
   sudo nano /etc/nginx/conf.d/ripstream.conf    # rip.example.com, music.example.com
   sudo nginx -t && sudo systemctl reload nginx
   ```

   Keep only the layout you use (A = own subdomain, B = `/rip` under the
   Navidrome domain).
4. HTTPS: `sudo certbot --nginx -d rip.example.com`
5. In the app, **Server** = `https://rip.example.com`.

## Checking it

From any computer:

```sh
curl https://rip.example.com/health          # {"status":"ok"}
curl https://music.example.com/rip/api/storage   # 401 = reached Rip Stream (needs login)
```
