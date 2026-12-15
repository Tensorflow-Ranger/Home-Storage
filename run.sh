#!/usr/bin/env bash
# Loads FTP_USER / FTP_PASS from .env, then starts the gallery.
cd "$(dirname "$0")"
set -a; source .env; set +a
exec python3 server.py
