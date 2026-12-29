package com.example.remotetarget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class RemoteReceiverService extends Service {

    public static final int PORT = 5555;
    static final String PREFS = "remote";
    static final String KEY_ALLOWED_IP = "allowed_ip";

    private static final String TAG = "RemoteReceiver";
    private static final String CHANNEL_ID = "receiver";
    private static final String ACTION_STOP = "com.example.remotetarget.STOP";
    private static final int NOTIFICATION_ID = 1;

    private static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private DatagramSocket socket;
    private AudioManager audio;
    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;

    static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        // 画面消灯中も受信できるようにする
        wifiLock = getApplicationContext().getSystemService(WifiManager.class)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, TAG);
        wakeLock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "remotetarget:receiver");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        // 言語を切り替えた後も反映されるように、毎回作り直す
        Context text = Language.wrap(this);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL_ID, text.getString(R.string.channel_name),
                        NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTIFICATION_ID,
                notification(text.getString(R.string.listening, PORT)));
        if (socket == null) {
            startReceiver();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (socket != null) {
            socket.close();
            socket = null;
        }
        if (wifiLock.isHeld()) {
            wifiLock.release();
        }
        if (wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, RemoteReceiverService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_send)
                .setContentTitle(Language.wrap(this).getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null,
                        Language.wrap(this).getString(R.string.notification_stop), stop).build())
                .build();
    }

    private void startReceiver() {
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(PORT));
        } catch (IOException e) {
            Log.e(TAG, "bind failed", e);
            if (socket != null) {
                socket.close();
                socket = null;
            }
            getSystemService(NotificationManager.class)
                    .notify(NOTIFICATION_ID, notification(
                            Language.wrap(this).getString(R.string.port_error, e.getMessage())));
            return;
        }
        running = true;
        wifiLock.acquire();
        wakeLock.acquire();
        final DatagramSocket current = socket;
        new Thread(() -> receiveLoop(current), "udp-receiver").start();
    }

    private void receiveLoop(DatagramSocket current) {
        byte[] buffer = new byte[8192];
        while (!current.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                current.receive(packet);
                if (!isAllowed(packet.getAddress())) {
                    continue;
                }
                String command = new String(packet.getData(), 0, packet.getLength(),
                        StandardCharsets.UTF_8);
                if ("PING".equals(command)) {
                    byte[] pong = "PONG".getBytes(StandardCharsets.UTF_8);
                    current.send(new DatagramPacket(pong, pong.length, packet.getSocketAddress()));
                } else {
                    main.post(() -> handle(command));
                }
            } catch (IOException e) {
                if (!current.isClosed()) {
                    Log.w(TAG, "receive failed", e);
                    SystemClock.sleep(500);
                }
            }
        }
    }

    /** LAN 内の送信元だけを受け付ける。IP 指定があればその端末のみ。 */
    private boolean isAllowed(InetAddress from) {
        if (!(from.isSiteLocalAddress() || from.isLinkLocalAddress() || from.isLoopbackAddress())) {
            return false;
        }
        String allowed = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_ALLOWED_IP, "");
        return allowed.isEmpty() || allowed.equals(from.getHostAddress());
    }

    private void handle(String command) {
        if (command.startsWith("VOL:")) {
            handleVolume(command);
        } else if (command.startsWith("MEDIA:")) {
            handleMedia(command);
        } else if (command.startsWith("NAV:") || command.startsWith("DPAD:")
                || command.startsWith("TEXT:")) {
            RemoteAccessibilityService service = RemoteAccessibilityService.get();
            if (service != null) {
                service.execute(command);
            } else if (command.startsWith("TEXT:")) {
                RemoteAccessibilityService.copyToClipboard(this, command.substring(5));
            } else {
                Toast.makeText(this,
                        Language.wrap(this).getString(R.string.enable_accessibility),
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void handleVolume(String command) {
        int direction;
        switch (command) {
            case "VOL:UP":
                direction = AudioManager.ADJUST_RAISE;
                break;
            case "VOL:DOWN":
                direction = AudioManager.ADJUST_LOWER;
                break;
            case "VOL:MUTE":
                direction = AudioManager.ADJUST_TOGGLE_MUTE;
                break;
            default:
                return;
        }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
    }

    private void handleMedia(String command) {
        int key;
        switch (command) {
            case "MEDIA:PLAY_PAUSE":
                key = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
                break;
            case "MEDIA:NEXT":
                key = KeyEvent.KEYCODE_MEDIA_NEXT;
                break;
            case "MEDIA:PREV":
                key = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                break;
            default:
                return;
        }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }
}
