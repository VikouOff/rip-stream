# Music library on Google Drive for NixOS (docs/STORAGE.md). Import it next to
# ripstream.nix and navidrome.nix, then nixos-rebuild switch.
#
# Before: create the rclone remote once as root (rclone config → new remote "gdrive",
# storage "drive"), and upload music you already have:
#   rclone copy /var/lib/navidrome/music gdrive:music -P
# The mount hides whatever is in the folder underneath it.
#
# Set STORAGE=drive and DRIVE_CACHE_DIR=/var/cache/ripstream-drive in
# /etc/ripstream/ripstream.env so Rip Stream checks the right disk and asks
# Navidrome to rescan after each job. In navidrome.nix, ND_SCANSCHEDULE = "@every 1h"
# is enough then (a full walk of a Drive library costs more than on a local disk).
{ pkgs, ... }:
let
  remote = "gdrive:music";                 # rclone remote:folder
  mnt = "/var/lib/navidrome/music";        # the music folder Navidrome and Rip Stream use
  cache = "/var/cache/ripstream-drive";    # songs played + new downloads waiting to upload
  cacheSize = "10G";
in {
  environment.systemPackages = [ pkgs.rclone pkgs.fuse3 ];

  systemd.services.ripstream-music = {
    description = "Rip Stream music library on Google Drive (rclone mount)";
    wantedBy = [ "multi-user.target" ];
    wants = [ "network-online.target" ];
    after = [ "network-online.target" ];
    before = [ "ripstream.service" "docker-navidrome.service" ];
    path = [ "/run/wrappers" pkgs.fuse3 ];
    serviceConfig = {
      Type = "notify";
      ExecStartPre = "${pkgs.coreutils}/bin/mkdir -p ${mnt} ${cache}";
      ExecStart = builtins.concatStringsSep " " [
        "${pkgs.rclone}/bin/rclone mount ${remote} ${mnt}"
        "--config /root/.config/rclone/rclone.conf"
        "--cache-dir ${cache}"
        "--vfs-cache-mode full --vfs-cache-max-size ${cacheSize}"
        "--vfs-cache-max-age 720h --vfs-cache-min-free-space 2G"
        "--vfs-read-ahead 64M --buffer-size 32M"
        "--dir-cache-time 1000h --poll-interval 1m"
        "--allow-other --uid 1000 --gid 100 --umask 002"   # navidrome.nix runs as 1000:100
      ];
      ExecStop = "/run/wrappers/bin/fusermount3 -uz ${mnt}";
      Restart = "on-failure";
      RestartSec = "15s";
    };
  };

  # Start Navidrome and Rip Stream only once Drive is mounted.
  systemd.services.ripstream = {
    wants = [ "ripstream-music.service" ];
    after = [ "ripstream-music.service" ];
  };
  systemd.services.docker-navidrome = {
    requires = [ "ripstream-music.service" ];
    after = [ "ripstream-music.service" ];
  };
}
