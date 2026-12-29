package com.example.remotetarget;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

public class MainActivity extends Activity {

    private TextView info;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        info = findViewById(R.id.info);

        final SharedPreferences prefs =
                getSharedPreferences(RemoteReceiverService.PREFS, MODE_PRIVATE);
        EditText allowed = findViewById(R.id.allowed_ip);
        allowed.setText(prefs.getString(RemoteReceiverService.KEY_ALLOWED_IP, ""));
        allowed.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(RemoteReceiverService.KEY_ALLOWED_IP,
                        s.toString().trim()).apply();
            }
        });

        findViewById(R.id.start).setOnClickListener(v -> {
            startForegroundService(new Intent(this, RemoteReceiverService.class));
            v.postDelayed(this::refresh, 500);
        });
        findViewById(R.id.stop).setOnClickListener(v -> {
            stopService(new Intent(this, RemoteReceiverService.class));
            v.postDelayed(this::refresh, 500);
        });
        findViewById(R.id.accessibility).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        info.setText("この端末のIPアドレス:\n" + localAddresses()
                + "\nUDPポート: " + RemoteReceiverService.PORT
                + "\n受信サービス: " + (RemoteReceiverService.isRunning() ? "動作中" : "停止中")
                + "\nユーザー補助: " + (RemoteAccessibilityService.get() != null ? "有効" : "無効"));
    }

    private String localAddresses() {
        StringBuilder result = new StringBuilder();
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        result.append(address.getHostAddress())
                                .append(" (").append(nic.getName()).append(")\n");
                    }
                }
            }
        } catch (SocketException e) {
            return "取得できません\n";
        }
        return result.length() == 0 ? "Wi-Fiに接続されていません\n" : result.toString();
    }
}
