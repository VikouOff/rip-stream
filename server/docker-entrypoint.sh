#!/bin/sh
# Renders the streamrip base config on first start, then runs the server.
set -e
mkdir -p "$(dirname "$STREAMRIP_CONFIG")" "$(dirname "$JOBS_FILE")" "$MUSIC_DIR" "$SESSION_CONFIG_DIR"
if [ ! -f "$STREAMRIP_CONFIG" ]; then
  sed -e "s#^folder = .*#folder = \"$MUSIC_DIR\"#" \
      -e "s#^downloads_path = .*#downloads_path = \"/data/downloads.db\"#" \
      -e "s#^failed_downloads_path = .*#failed_downloads_path = \"/data/failed_downloads.db\"#" \
      -e "s#^video_downloads_folder = .*#video_downloads_folder = \"/data/videos\"#" \
      /app/config/streamrip.example.toml > "$STREAMRIP_CONFIG"
  echo "Wrote $STREAMRIP_CONFIG"
fi
exec uvicorn app:app --host 0.0.0.0 --port 5050 --proxy-headers
