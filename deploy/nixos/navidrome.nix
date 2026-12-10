# Navidrome in Docker + an nginx "router" that also exposes the Rip Stream API
# under /rip on the same domain. Import from configuration.nix.
#
#   Navidrome container   127.0.0.1:4535
#   nginx router          127.0.0.1:4534  (point your Cloudflare tunnel / proxy here)
#     /                -> Navidrome
#     /rip/api/*       -> Rip Stream (127.0.0.1:5050)
#     Host ripDomain   -> Rip Stream (whole server)
{ config, pkgs, ... }:

let
  # ---- edit me ----
  musicRoot  = "/var/lib/navidrome/music";
  dataDir    = "/var/lib/navidrome/data";
  ripDomain  = "rip.example.com";   # Cloudflare public hostname -> http://localhost:4534
  # -----------------
in
{
  virtualisation.oci-containers.backend = "docker";
  virtualisation.oci-containers.containers.navidrome = {
    image = "deluan/navidrome:latest";
    autoStart = true;
    # Localhost only: a "4533:4533" publish would bypass the NixOS firewall.
    ports = [ "127.0.0.1:4535:4533" ];
    environment = { ND_LOGLEVEL = "info"; ND_SCANSCHEDULE = "@every 5m"; };
    volumes = [ "${dataDir}:/data" "${musicRoot}:/music:ro" ];
    extraOptions = [ "--user=1000:100" ];
  };

  systemd.tmpfiles.rules = [
    "d ${musicRoot} 0755 1000 100 -"
    "d ${musicRoot}/FLAC 0755 1000 100 -"
    "d ${dataDir} 0755 1000 100 -"
  ];

  services.nginx.enable = true;
  services.nginx.recommendedProxySettings = true;
  services.nginx.appendHttpConfig = ''
    limit_req_zone $binary_remote_addr zone=riplogin:1m rate=10r/m;
  '';

  # Host / X-Real-IP / X-Forwarded-* come from recommendedProxySettings:
  # do NOT set them again, duplicate Host headers make Navidrome answer 400.
  services.nginx.virtualHosts."music-router" = {
    listen = [ { addr = "127.0.0.1"; port = 4534; } ];
    default = true;
    locations."/" = {
      proxyPass = "http://127.0.0.1:4535";
      proxyWebsockets = true;
      extraConfig = "proxy_buffering off; client_max_body_size 50m;";
    };
    locations."= /rip/api/login" = {
      proxyPass = "http://127.0.0.1:5050/api/login";
      extraConfig = "limit_req zone=riplogin burst=5 nodelay; proxy_read_timeout 60s;";
    };
    locations."/rip/api/" = {
      proxyPass = "http://127.0.0.1:5050/api/";
      extraConfig = "proxy_read_timeout 60s;";
    };
    locations."= /rip/download/rip-stream.apk".proxyPass =
      "http://127.0.0.1:5050/download/rip-stream.apk";
  };

  services.nginx.virtualHosts.${ripDomain} = {
    listen = [ { addr = "127.0.0.1"; port = 4534; } ];
    locations."/" = {
      proxyPass = "http://127.0.0.1:5050";
      proxyWebsockets = true;
      extraConfig = "proxy_read_timeout 3600s; proxy_buffering off;";
    };
    locations."= /api/login" = {
      proxyPass = "http://127.0.0.1:5050/api/login";
      extraConfig = "limit_req zone=riplogin burst=5 nodelay; proxy_read_timeout 60s;";
    };
  };
}
