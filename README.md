# Home-Storage

A small home photo gallery backed by an FTP/SFTP server running on an Android device (Fire tablet).

## Contents

- `server.py` – stdlib-only Python web server that browses images under an FTP folder and serves them to `index.html`.
- `index.html` – the gallery front end.
- `run.sh` – loads `.env` and starts the gallery.
- `fire-app/` – Android app (sources, manifest, `build.sh`, prebuilt APK) that runs a bundled SFTPGo server on the tablet.

## Running the gallery

Create a `.env` file (git-ignored) with:

```
FTP_HOST=<server address>
FTP_PORT=<port>
FTP_USER=<username>
FTP_PASS=<password>
```

Then run:

```
./run.sh
```

and open http://127.0.0.1:8000.

Optional env vars: `FTP_ROOT` (default `/Pictures`; the gallery never leaves this folder) and `PORT` (default `8000`).

## Building the Fire app

See `fire-app/build.sh`.
