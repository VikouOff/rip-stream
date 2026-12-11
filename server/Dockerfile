FROM python:3.12-slim
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY app.py accounts.py media_sources.py docker-entrypoint.sh ./
COPY static ./static
COPY config ./config
ENV RIPSTREAM_VENV_BIN=/usr/local/bin \
    MUSIC_DIR=/music/FLAC \
    NAVIDROME_DB=/navidrome/navidrome.db \
    STREAMRIP_CONFIG=/data/streamrip.toml \
    JOBS_FILE=/data/jobs.json \
    ACCOUNTS_FILE=/data/accounts.json \
    SESSION_CONFIG_DIR=/tmp/sessions \
    APK_PATH=/data/rip-stream.apk
EXPOSE 5050
ENTRYPOINT ["/app/docker-entrypoint.sh"]
