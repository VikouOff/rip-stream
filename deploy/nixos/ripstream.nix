# Rip Stream server as a NixOS service. Run scripts/setup.sh --no-service once
# (creates /opt/ripstream/venv, /etc/ripstream/*), then import this file.
{ config, pkgs, ... }:

{
  systemd.services.ripstream = {
    description = "Rip Stream server (streamrip-web)";
    after = [ "network-online.target" "docker-navidrome.service" ];
    wants = [ "network-online.target" ];
    wantedBy = [ "multi-user.target" ];
    path = [ pkgs.ffmpeg ];
    serviceConfig = {
      Type = "simple";
      User = "root";
      WorkingDirectory = "/opt/ripstream/server";
      # Secrets stay out of the world-readable Nix store.
      EnvironmentFile = "/etc/ripstream/ripstream.env";
      RuntimeDirectory = "ripstream";
      ExecStart = "/opt/ripstream/venv/bin/uvicorn app:app --host 127.0.0.1 --port 5050 --proxy-headers";
      Restart = "always";
      RestartSec = "5s";
    };
  };

  # Optional: reach it directly over Tailscale (then use --host 0.0.0.0 above).
  # networking.firewall.interfaces.tailscale0.allowedTCPPorts = [ 5050 ];
}
