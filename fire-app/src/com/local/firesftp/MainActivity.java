package com.local.firesftp;

import android.app.Activity;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        startService(new Intent(this, ServerService.class));
        WifiManager wm = (WifiManager) getSystemService(WIFI_SERVICE);
        int ip = wm.getConnectionInfo().getIpAddress();
        String addr = (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
        TextView t = new TextView(this);
        t.setPadding(40, 40, 40, 40);
        t.setTextSize(20);
        t.setText("Fire SFTP is running in the background and starts at boot.\n\n"
                + "Browser: http://" + addr + ":8080/web/client\n"
                + "SFTP: " + addr + " port 2022\n"
                + "User: fire\n\n"
                + "Files are stored on the SD card.\n"
                + "Passwords: see fire-server-credentials.txt on your Mac.");
        setContentView(t);
    }
}
