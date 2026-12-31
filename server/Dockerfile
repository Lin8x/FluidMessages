FROM python:3.15-slim
WORKDIR /app
# rclone serves cloud backups; openssl makes the certificate phones pair with (companion_tls.py); slixmpp runs native XMPP; matrix-nio with vodozemac handles Matrix encryption;
# omemo, doubleratchet, x3dh, and xeddsa (all MIT) lock XMPP chats with OMEMO; telethon (MIT) signs in to Telegram.
RUN apt-get update && apt-get install -y --no-install-recommends rclone ca-certificates openssl \
    && rm -rf /var/lib/apt/lists/* \
    && pip install --no-cache-dir "slixmpp==1.17.0" "aiohttp>=3.10" "cryptography>=44" "matrix-nio[e2e]==0.26.0" \
       "omemo==2.1.0" "doubleratchet==1.3.0" "x3dh==1.3.0" "xeddsa==1.2.0" "telethon==1.46.0" \
    && groupadd --system fluid && useradd --system --gid fluid fluid && mkdir /data && chown fluid:fluid /data
# Every file the web app serves (main.py's FILES), copied by pattern so a new script or icon can't be left out.
COPY *.py *.html *.js *.css *.webp *.webmanifest version.txt ./
COPY shared/ ./shared/
COPY icons/ ./icons/
COPY samples/ ./samples/
COPY vendor/ ./vendor/
COPY fonts/ ./fonts/
USER fluid
ENV FLUID_BIND=0.0.0.0 FLUID_DB=/data/fluid.sqlite
# 8080 is the web app; 8081 is HTTPS for phones, with the certificate made on first start (FLUID_TLS_PORT).
EXPOSE 8080 8081
# Docker, Portainer, Unraid and TrueNAS show it as healthy once it answers /readyz (it can read its database).
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8080/readyz', timeout=4)"]
CMD ["python", "main.py"]
