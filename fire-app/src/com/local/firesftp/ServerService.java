package com.local.firesftp;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.*;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class ServerService extends Service implements Runnable {
    static final String TAG = "FireSftp";
    private Thread runner;
    private volatile boolean stopping;
    private volatile Process proc;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Fire SFTP server")
                .setContentText("SFTP :2022  Web :8080")
                .setOngoing(true).build();
        startForeground(1, n);
        if (runner == null || !runner.isAlive()) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "firesftp");
            wake.acquire();
            WifiManager wm = (WifiManager) getSystemService(Context.WIFI_SERVICE);
            wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "firesftp");
            wifi.acquire();
            stopping = false;
            runner = new Thread(this, "sftpgo-runner");
            runner.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        Process p = proc;
        if (p != null) p.destroy();
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }

    /** The removable SD card's app folder, or null if the card is not mounted. */
    private File sdShareDir() {
        File[] dirs = getExternalFilesDirs(null);
        if (dirs == null) return null;
        for (File d : dirs) {
            if (d == null) continue;
            if (Environment.isExternalStorageRemovable(d)
                    && Environment.getStorageState(d).equals(Environment.MEDIA_MOUNTED)) {
                d.mkdirs();
                return d.isDirectory() ? d : null;
            }
        }
        return null;
    }

    @Override
    public void run() { loop(); }

    private void loop() {
        try {
            File base = new File(getFilesDir(), "sftpgo");
            base.mkdirs();
            unpackWebIfNeeded(base);
            Properties creds = new Properties();
            InputStream ci = getAssets().open("creds.properties");
            creds.load(ci);
            ci.close();
            while (!stopping) {
                File share = sdShareDir();
                if (share == null) {
                    Log.w(TAG, "SD card not available; retrying in 15s");
                    Thread.sleep(15000);
                    continue;
                }
                writeInitialData(base, share, creds);
                runOnce(base, share.getParentFile());
                if (!stopping) Thread.sleep(5000);
            }
        } catch (Exception e) {
            Log.e(TAG, "runner failed", e);
        }
    }

    private void runOnce(File base, File logDir) throws Exception {
        String bin = getApplicationInfo().nativeLibraryDir + "/libsftpgo.so";
        File web = new File(base, "web");
        File cfg = web;
        cfg.mkdirs();
        File tmp = new File(base, "tmp");
        tmp.mkdirs();
        String cmd = "exec " + bin + " serve -c " + cfg.getAbsolutePath()
                + " --loaddata-from " + new File(base, "initial.json").getAbsolutePath()
                + " --loaddata-mode 1 --log-level warn >> " + new File(logDir, "sftpgo.log").getAbsolutePath() + " 2>&1";
        ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
        pb.directory(base);
        java.util.Map<String, String> env = pb.environment();
        env.put("HOME", base.getAbsolutePath());
        env.put("TMPDIR", tmp.getAbsolutePath());
        env.put("SFTPGO_DATA_PROVIDER__DRIVER", "bolt");
        env.put("SFTPGO_DATA_PROVIDER__NAME", new File(base, "sftpgo.db").getAbsolutePath());
        env.put("SFTPGO_SFTPD__BINDINGS__0__PORT", "2022");
        env.put("SFTPGO_HTTPD__BINDINGS__0__PORT", "8080");
        env.put("SFTPGO_HTTPD__BINDINGS__0__ENABLE_WEB_ADMIN", "1");
        env.put("SFTPGO_HTTPD__BINDINGS__0__ENABLE_WEB_CLIENT", "1");
        env.put("SFTPGO_HTTPD__TEMPLATES_PATH", new File(web, "templates").getAbsolutePath());
        env.put("SFTPGO_HTTPD__STATIC_FILES_PATH", new File(web, "static").getAbsolutePath());
        env.put("SFTPGO_HTTPD__OPENAPI_PATH", "");
        proc = pb.start();
        Log.i(TAG, "sftpgo started");
        int rc = proc.waitFor();
        Log.w(TAG, "sftpgo exited rc=" + rc);
    }

    private void writeInitialData(File base, File share, Properties c) throws IOException {
        String json = "{\"users\":[{\"status\":1,\"username\":\"fire\",\"password\":\""
                + c.getProperty("userpw") + "\",\"home_dir\":\"" + share.getAbsolutePath()
                + "\",\"permissions\":{\"/\":[\"*\"]}}],"
                + "\"admins\":[{\"status\":1,\"username\":\"admin\",\"password\":\""
                + c.getProperty("adminpw") + "\",\"permissions\":[\"*\"]}]}";
        FileOutputStream o = new FileOutputStream(new File(base, "initial.json"));
        o.write(json.getBytes("UTF-8"));
        o.close();
    }

    private void unpackWebIfNeeded(File base) throws IOException {
        File web = new File(base, "web");
        File marker = new File(web, ".v2");
        if (marker.exists()) return;
        ZipInputStream z = new ZipInputStream(getAssets().open("web.zip"));
        ZipEntry e;
        byte[] buf = new byte[65536];
        String root = web.getCanonicalPath() + File.separator;
        while ((e = z.getNextEntry()) != null) {
            File f = new File(web, e.getName());
            if (!f.getCanonicalPath().startsWith(root)) continue;
            if (e.isDirectory()) { f.mkdirs(); continue; }
            f.getParentFile().mkdirs();
            FileOutputStream o = new FileOutputStream(f);
            int n;
            while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
            o.close();
        }
        z.close();
        new FileOutputStream(marker).close();
    }
}
