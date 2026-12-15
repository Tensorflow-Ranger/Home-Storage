# Home-Storage

Turn an old Amazon Fire tablet into a private home file server, with a photo gallery on top.

```
 ┌──────────────┐   SFTP :2022    ┌─────────────────────────┐
 │ Laptop/phone │ ──────────────▶ │  Fire tablet            │
 │              │   Web  :8080    │  Fire SFTP app          │
 │  browser     │ ──────────────▶ │  (SFTPGo, SD card)      │
 └──────────────┘                 └─────────────────────────┘
        ▲                                     ▲
        │ http://127.0.0.1:8000               │ FTP
 ┌──────┴────────┐                            │
 │ gallery       │ ───────────────────────────┘
 │ (server.py)   │
 └───────────────┘
```

## What's in the box

| Path | What it is |
|------|------------|
| `fire-app/` | Android app that runs a bundled [SFTPGo](https://github.com/drakkan/sftpgo) server on the tablet, starts at boot, and stores files on the SD card |
| `fire-app/fire-sftp.apk` | Prebuilt, signed APK |
| `server.py`, `index.html` | Stdlib-only Python photo gallery that reads images from the server over FTP |
| `run.sh` | Loads `.env` and starts the gallery |

## Fire SFTP app

- **Web file manager:** `http://<tablet-ip>:8080/web/client`
- **SFTP:** `sftp -P 2022 <user>@<tablet-ip>`
- **Web admin:** `http://<tablet-ip>:8080/web/admin`
- Runs as a foreground service with wake and Wi-Fi locks, and restarts after reboot.
- Files live on the SD card under `Android/data/com.local.firesftp/files`.
- **Image previews:** the file manager shows thumbnails for photos, and a **Grid view** button gives a phone-gallery layout. Click a photo to open the full-screen viewer.

### Install

```sh
adb install -r fire-app/fire-sftp.apk
```

Open the app once so the server starts. Use `-r` to upgrade; **don't uninstall**, as that deletes the app's accounts and the files on the SD card.

### Passwords

Initial accounts are seeded from `fire-server-credentials.txt` at build time (git-ignored, one line per account):

```
user fire password: <password>
Web admin: ... (user: admin) password: <password>
```

The seed runs with `--loaddata-mode 1` (add only), so changing a password in the web UI sticks, and editing the file and rebuilding does **not** reset an existing account. To change one, use the web admin or client profile page. If you've forgotten it, run `adb shell pm clear com.local.firesftp` (back up the SD card files first) and the app re-seeds from the credentials file.

### Build

Requires a JDK, Android build-tools 34 and platform 34 (paths are set at the top of `fire-app/build.sh`), plus the static armv7 SFTPGo binary:

```sh
cd fire-app
SFTPGO_BIN=$PWD/sftpgo-armv7-static ./build.sh
```

The web templates in `fire-app/web-assets/` are unpacked once on the device. If you change them, bump the marker file name (`.v2`) in `ServerService.java` so upgraded installs pick them up.

## Photo gallery

Create a git-ignored `.env`:

```sh
FTP_HOST=<tablet-ip>
FTP_PORT=<ftp-port>
FTP_USER=<username>
FTP_PASS=<password>
```

Then:

```sh
./run.sh
```

and open <http://127.0.0.1:8000>.

Optional: `FTP_ROOT` (default `/Pictures`; the gallery never leaves this folder) and `PORT` (default `8000`).

## Notes

- Everything is meant for a trusted home network. Don't expose ports 2022 or 8080 to the internet.
- Thumbnails are the original photos scaled by the browser (SFTPGo can't resize), so folders of large photos load slowly on the tablet.
