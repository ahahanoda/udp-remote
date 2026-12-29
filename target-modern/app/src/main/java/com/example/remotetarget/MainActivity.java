package com.example.remotetarget;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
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
import java.util.Arrays;
import java.util.Collections;

public class MainActivity extends Activity {

    private TextView info;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Language.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.app_name);
        setContentView(R.layout.activity_main);
        findViewById(R.id.language).setOnClickListener(v -> chooseLanguage());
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

    private void chooseLanguage() {
        int current = Arrays.asList(Language.CODES).indexOf(Language.get(this));
        new AlertDialog.Builder(this)
                .setTitle(R.string.language_title)
                .setSingleChoiceItems(Language.NAMES, current, (dialog, which) -> {
                    dialog.dismiss();
                    if (which == current) {
                        return;
                    }
                    Language.set(this, Language.CODES[which]);
                    // 動作中なら通知の文言も作り直す
                    if (RemoteReceiverService.isRunning()) {
                        startForegroundService(new Intent(this, RemoteReceiverService.class));
                    }
                    recreate();
                })
                .show();
    }

    private void refresh() {
        info.setText(getString(R.string.info,
                localAddresses(),
                RemoteReceiverService.PORT,
                getString(RemoteReceiverService.isRunning() ? R.string.running : R.string.stopped),
                getString(RemoteAccessibilityService.get() != null
                        ? R.string.enabled : R.string.disabled)));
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
            return getString(R.string.ip_unavailable) + "\n";
        }
        return result.length() == 0 ? getString(R.string.no_wifi) + "\n" : result.toString();
    }
}
