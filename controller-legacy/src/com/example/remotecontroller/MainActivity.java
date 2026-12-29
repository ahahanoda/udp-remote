package com.example.remotecontroller;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;

public class MainActivity extends Activity implements View.OnClickListener {

    private static final String PREFS = "remote";
    private static final int DEFAULT_PORT = 5555;
    private static final String KEY_LANGUAGE = "language";
    private static final int GROUP_LANGUAGE = 1;
    private static final int ITEM_ENGLISH = 1;
    private static final int ITEM_JAPANESE = 2;
    private static final int MAX_TEXT = 1000;
    private static final float TRACKBALL_STEP = 0.6f;
    private static final long TRACKBALL_INTERVAL_MS = 150;

    private EditText ipEdit;
    private EditText portEdit;
    private EditText textEdit;
    private TextView statusView;
    private View root;

    /** 物理キーボードで打った文字。受信側は欄全体を置き換えるので毎回まとめて送る。 */
    private final StringBuilder typed = new StringBuilder();

    private final LinkedBlockingQueue<Request> queue = new LinkedBlockingQueue<Request>();
    private Thread sender;

    private float trackX;
    private float trackY;
    private long lastTrackMove;

    private static final class Request {
        final String host;
        final int port;
        final String command;

        Request(String host, int port, String command) {
            this.host = host;
            this.port = port;
            this.command = command;
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyLanguage();
        setContentView(R.layout.main);

        root = findViewById(R.id.root);
        ipEdit = (EditText) findViewById(R.id.ip);
        portEdit = (EditText) findViewById(R.id.port);
        textEdit = (EditText) findViewById(R.id.text);
        statusView = (TextView) findViewById(R.id.status);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        ipEdit.setText(prefs.getString("ip", ""));
        portEdit.setText(prefs.getString("port", String.valueOf(DEFAULT_PORT)));

        TextWatcher saver = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            public void afterTextChanged(Editable s) {
                saveSettings();
            }
        };
        ipEdit.addTextChangedListener(saver);
        portEdit.addTextChangedListener(saver);

        if (savedInstanceState != null) {
            typed.append(savedInstanceState.getString("typed"));
        }

        bindButtons((ViewGroup) root);
        root.requestFocus();
        startSender();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("typed", typed.toString());
    }

    @Override
    protected void onDestroy() {
        if (sender != null) {
            sender.interrupt();
        }
        super.onDestroy();
    }

    // ---- 言語 ----

    private String language() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LANGUAGE, "en");
    }

    /** 端末の言語設定に関係なく、このアプリで選んだ言語を使う。 */
    private void applyLanguage() {
        Resources res = getResources();
        Configuration config = new Configuration(res.getConfiguration());
        config.locale = new Locale(language());
        res.updateConfiguration(config, res.getDisplayMetrics());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        SubMenu sub = menu.addSubMenu(R.string.menu_language);
        // 言語名はどちらの表示でも読めるように固定
        sub.add(GROUP_LANGUAGE, ITEM_ENGLISH, 0, "English");
        sub.add(GROUP_LANGUAGE, ITEM_JAPANESE, 1, "日本語");
        sub.setGroupCheckable(GROUP_LANGUAGE, true, true);
        sub.findItem("ja".equals(language()) ? ITEM_JAPANESE : ITEM_ENGLISH).setChecked(true);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getGroupId() != GROUP_LANGUAGE) {
            return super.onOptionsItemSelected(item);
        }
        String selected = item.getItemId() == ITEM_JAPANESE ? "ja" : "en";
        if (!selected.equals(language())) {
            SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
            editor.putString(KEY_LANGUAGE, selected);
            editor.commit();
            // 画面を作り直して反映する (recreate() は API 11 以降)
            finish();
            startActivity(getIntent());
        }
        return true;
    }

    private void saveSettings() {
        SharedPreferences.Editor editor = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        editor.putString("ip", ipEdit.getText().toString().trim());
        editor.putString("port", portEdit.getText().toString().trim());
        editor.commit();
    }

    /** android:tag を持つボタンすべてにリスナーを付ける。 */
    private void bindButtons(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof Button && child.getTag() != null) {
                child.setOnClickListener(this);
            } else if (child instanceof ViewGroup) {
                bindButtons((ViewGroup) child);
            }
        }
    }

    public void onClick(View v) {
        String tag = (String) v.getTag();
        root.requestFocus();
        if ("SEND_TEXT".equals(tag)) {
            typed.setLength(0);
            send("TEXT:" + textEdit.getText().toString());
        } else {
            sendControl(tag);
        }
    }

    /** 画面や入力先が変わる操作のときは、打ちかけの文字を捨てる。 */
    private void sendControl(String command) {
        if (command.startsWith("NAV:") || command.startsWith("DPAD:")) {
            typed.setLength(0);
        }
        send(command);
    }

    // ---- 物理キー ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // フォーカス移動やボタンに取られる前に onKeyDown へ回す
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && !(getCurrentFocus() instanceof EditText)
                && onKeyDown(event.getKeyCode(), event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean first = event.getRepeatCount() == 0;

        // 音量とメディアキーは入力欄にフォーカスがあっても転送する
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
                send("VOL:UP");
                return true;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                send("VOL:DOWN");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (first) {
                    send("MEDIA:PLAY_PAUSE");
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (first) {
                    send("MEDIA:NEXT");
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (first) {
                    send("MEDIA:PREV");
                }
                return true;
            default:
                break;
        }

        if (getCurrentFocus() instanceof EditText) {
            return super.onKeyDown(keyCode, event);
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                sendControl("DPAD:UP");
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                sendControl("DPAD:DOWN");
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                sendControl("DPAD:LEFT");
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                sendControl("DPAD:RIGHT");
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (first) {
                    sendControl("DPAD:CENTER");
                }
                return true;
            case KeyEvent.KEYCODE_DEL:
                if (typed.length() > 0) {
                    typed.deleteCharAt(typed.length() - 1);
                }
                send("TEXT:" + typed.toString());
                return true;
            case KeyEvent.KEYCODE_BACK:
                // 戻るキーはこのアプリを閉じるために残す
                return super.onKeyDown(keyCode, event);
            default:
                break;
        }

        int c = event.getUnicodeChar();
        if (c != 0 && (c & KeyCharacterMap.COMBINING_ACCENT) == 0
                && !Character.isISOControl((char) c) && typed.length() < MAX_TEXT) {
            typed.append((char) c);
            send("TEXT:" + typed.toString());
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    // ---- トラックボール ----

    @Override
    public boolean onTrackballEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            sendControl("DPAD:CENTER");
            return true;
        }
        if (event.getAction() != MotionEvent.ACTION_MOVE) {
            return true;
        }
        trackX += event.getX();
        trackY += event.getY();
        if (Math.abs(trackX) < TRACKBALL_STEP && Math.abs(trackY) < TRACKBALL_STEP) {
            return true;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastTrackMove >= TRACKBALL_INTERVAL_MS) {
            if (Math.abs(trackX) > Math.abs(trackY)) {
                sendControl(trackX > 0 ? "DPAD:RIGHT" : "DPAD:LEFT");
            } else {
                sendControl(trackY > 0 ? "DPAD:DOWN" : "DPAD:UP");
            }
            lastTrackMove = now;
        }
        trackX = 0;
        trackY = 0;
        return true;
    }

    // ---- 通信 ----

    private void send(String command) {
        String host = ipEdit.getText().toString().trim();
        if (host.length() == 0) {
            statusView.setText(R.string.enter_ip);
            return;
        }
        int port = DEFAULT_PORT;
        try {
            port = Integer.parseInt(portEdit.getText().toString().trim());
        } catch (NumberFormatException e) {
            // 空欄などは既定値
        }
        if (port < 1 || port > 65535) {
            statusView.setText(R.string.bad_port);
            return;
        }
        if (command.length() > MAX_TEXT + 5) {
            command = command.substring(0, MAX_TEXT + 5);
        }
        statusView.setText(getString(R.string.sent) + command);
        queue.offer(new Request(host, port, command));
    }

    private void startSender() {
        sender = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        transmit(queue.take());
                    }
                } catch (InterruptedException e) {
                    // Activity 終了
                }
            }
        });
        sender.start();
    }

    /** 送信スレッドで実行する。 */
    private void transmit(Request request) {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            byte[] data = request.command.getBytes("UTF-8");
            InetAddress address = InetAddress.getByName(request.host);
            socket.send(new DatagramPacket(data, data.length, address, request.port));

            if ("PING".equals(request.command)) {
                socket.setSoTimeout(2000);
                byte[] buffer = new byte[64];
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                socket.receive(reply);
                String answer = new String(buffer, 0, reply.getLength(), "UTF-8");
                showStatus("PONG".equals(answer) ? getString(R.string.ping_ok)
                        : getString(R.string.unknown_reply) + answer);
            }
        } catch (SocketTimeoutException e) {
            showStatus(getString(R.string.no_reply));
        } catch (Exception e) {
            showStatus(getString(R.string.error) + e.getMessage());
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
    }

    private void showStatus(final String message) {
        runOnUiThread(new Runnable() {
            public void run() {
                statusView.setText(message);
            }
        });
    }
}
