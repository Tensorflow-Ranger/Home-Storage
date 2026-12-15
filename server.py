#!/usr/bin/env python3
"""Photo gallery backed by an FTP server. Stdlib only.

Run:  python3 server.py   ->  http://127.0.0.1:8000
Config via env: FTP_HOST FTP_PORT FTP_USER FTP_PASS FTP_ROOT PORT
"""
import json, mimetypes, os, posixpath, re
from ftplib import FTP, error_perm
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, quote

try:
    HOST = os.environ["FTP_HOST"]
    FTP_PORT = int(os.environ["FTP_PORT"])
    USER = os.environ["FTP_USER"]
    PASSWD = os.environ["FTP_PASS"]
except KeyError as e:
    raise SystemExit(f"Missing env var {e}. Set FTP_HOST, FTP_PORT, FTP_USER and FTP_PASS (see run.sh / .env).")
ROOT = os.environ.get("FTP_ROOT", "/Pictures")  # gallery never leaves this folder
PORT = int(os.environ.get("PORT", "8000"))
IMG_EXT = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic"}
HERE = os.path.dirname(os.path.abspath(__file__))


def connect():
    ftp = FTP()
    ftp.connect(HOST, FTP_PORT, timeout=20)
    ftp.login(USER, PASSWD)
    return ftp


def safe_path(rel):
    """Map a user-supplied relative path onto ROOT, refusing escapes."""
    full = posixpath.normpath(posixpath.join(ROOT, (rel or "").lstrip("/")))
    if full != ROOT and not full.startswith(ROOT.rstrip("/") + "/"):
        raise ValueError("path outside root")
    return full


def safe_name(name):
    name = posixpath.basename((name or "").replace("\\", "/"))
    name = re.sub(r"[^\w.\- ()]", "_", name).strip(". ")
    if not name:
        raise ValueError("bad filename")
    return name


def list_dir(ftp, path):
    entries = []
    try:
        for name, facts in ftp.mlsd(path, facts=["type", "size", "modify"]):
            if name in (".", "..") or facts.get("type") in ("cdir", "pdir"):
                continue
            entries.append((name, facts.get("type") == "dir", int(facts.get("size", 0) or 0),
                            facts.get("modify", "")))
        return entries
    except error_perm:
        pass  # server lacks MLSD; fall back to LIST
    lines = []
    ftp.retrlines("LIST " + path, lines.append)
    for ln in lines:
        parts = ln.split(None, 8)
        if len(parts) < 9 or parts[8] in (".", ".."):
            continue
        entries.append((parts[8], ln.startswith("d"), int(parts[4]) if parts[4].isdigit() else 0, ""))
    return entries


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *a):
        print("%s %s" % (self.command, self.path))

    def send_json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path)
        q = parse_qs(u.query)
        try:
            if u.path == "/":
                with open(os.path.join(HERE, "index.html"), "rb") as f:
                    body = f.read()
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            elif u.path == "/api/list":
                rel = q.get("path", [""])[0]
                path = safe_path(rel)
                ftp = connect()
                try:
                    items = list_dir(ftp, path)
                finally:
                    ftp.close()
                dirs = sorted(n for n, d, _, _ in items if d)
                files = sorted(({"name": n, "size": s, "modified": m}
                                for n, d, s, m in items
                                if not d and os.path.splitext(n)[1].lower() in IMG_EXT),
                               key=lambda f: f["modified"], reverse=True)
                self.send_json({"dirs": dirs, "files": files})
            elif u.path == "/api/file":
                path = safe_path(q.get("path", [""])[0])
                download = q.get("download", ["0"])[0] == "1"
                ftp = connect()
                try:
                    size = ftp.size(path)
                    ctype = mimetypes.guess_type(path)[0] or "application/octet-stream"
                    self.send_response(200)
                    self.send_header("Content-Type", ctype)
                    if size is not None:
                        self.send_header("Content-Length", str(size))
                    if download:
                        self.send_header("Content-Disposition",
                                         "attachment; filename*=UTF-8''" + quote(posixpath.basename(path)))
                    else:
                        self.send_header("Cache-Control", "max-age=300")
                    self.end_headers()
                    ftp.retrbinary("RETR " + path, self.wfile.write, blocksize=64 * 1024)
                finally:
                    try:
                        ftp.close()
                    except Exception:
                        pass
            else:
                self.send_error(404)
        except ValueError as e:
            self.send_json({"error": str(e)}, 400)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as e:
            try:
                self.send_json({"error": str(e)}, 502)
            except Exception:
                pass

    def do_POST(self):
        u = urlparse(self.path)
        q = parse_qs(u.query)
        try:
            if u.path != "/api/upload":
                return self.send_error(404)
            folder = safe_path(q.get("path", [""])[0])
            name = safe_name(q.get("name", [""])[0])
            if os.path.splitext(name)[1].lower() not in IMG_EXT:
                return self.send_json({"error": "only image files are allowed"}, 400)
            length = int(self.headers.get("Content-Length", 0))
            ftp = connect()
            try:
                # create the target folder (and parents) if the server lacks it
                built = ""
                for part in [p for p in folder.split("/") if p]:
                    built += "/" + part
                    try:
                        ftp.cwd(built)
                    except error_perm:
                        ftp.mkd(built)
                ftp.cwd("/")
                # storbinary reads until EOF, so cap the body at Content-Length
                class Body:
                    def __init__(s, n): s.left = n
                    def read(s, k):
                        data = self.rfile.read(min(k, s.left))
                        s.left -= len(data)
                        return data
                ftp.storbinary("STOR " + posixpath.join(folder, name), Body(length), blocksize=64 * 1024)
            finally:
                ftp.close()
            self.send_json({"ok": True, "name": name})
        except ValueError as e:
            self.send_json({"error": str(e)}, 400)
        except Exception as e:
            self.send_json({"error": str(e)}, 502)


if __name__ == "__main__":
    print(f"Gallery for ftp://{HOST}:{FTP_PORT}{ROOT} -> http://127.0.0.1:{PORT}")
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
