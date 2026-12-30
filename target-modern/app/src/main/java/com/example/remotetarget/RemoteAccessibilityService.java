package com.example.remotetarget;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

public class RemoteAccessibilityService extends AccessibilityService {

    private static volatile RemoteAccessibilityService instance;

    static RemoteAccessibilityService get() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // イベントは使わない
    }

    @Override
    public void onInterrupt() {
    }

    /** メインスレッドから呼ぶ。 */
    void execute(String command) {
        if (command.startsWith("TEXT:")) {
            inputText(command.substring(5));
            return;
        }
        switch (command) {
            case "NAV:HOME":
                performGlobalAction(GLOBAL_ACTION_HOME);
                break;
            case "NAV:BACK":
                performGlobalAction(GLOBAL_ACTION_BACK);
                break;
            case "NAV:RECENTS":
                performGlobalAction(GLOBAL_ACTION_RECENTS);
                break;
            // DOWN は「下を見る」なので指は上へ動かす (他の方向も同様)
            case "DPAD:UP":
                swipe(0, 1);
                break;
            case "DPAD:DOWN":
                swipe(0, -1);
                break;
            case "DPAD:LEFT":
                swipe(1, 0);
                break;
            case "DPAD:RIGHT":
                swipe(-1, 0);
                break;
            case "DPAD:CENTER":
                tap();
                break;
            default:
                break;
        }
    }

    private Rect screen() {
        WindowManager windows = getSystemService(WindowManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return windows.getMaximumWindowMetrics().getBounds();
        }
        // Android 9〜10
        DisplayMetrics metrics = new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(metrics);
        return new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
    }

    private void swipe(int dx, int dy) {
        Rect r = screen();
        float halfX = dx * r.width() * 0.25f;
        float halfY = dy * r.height() * 0.2f;
        Path path = new Path();
        path.moveTo(r.exactCenterX() - halfX, r.exactCenterY() - halfY);
        path.lineTo(r.exactCenterX() + halfX, r.exactCenterY() + halfY);
        gesture(path, 300);
    }

    private void tap() {
        Rect r = screen();
        Path path = new Path();
        path.moveTo(r.exactCenterX(), r.exactCenterY());
        gesture(path, 60);
    }

    private void gesture(Path path, long durationMs) {
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build(), null, null);
    }

    private void inputText(String text) {
        AccessibilityNodeInfo node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            }
        }
        if (node != null && node.isEditable()) {
            Bundle args = new Bundle();
            args.putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return;
            }
        }
        copyToClipboard(this, text);
    }

    static void copyToClipboard(Context context, String text) {
        context.getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("remote", text));
        Toast.makeText(context, Language.wrap(context).getString(R.string.copied),
                Toast.LENGTH_SHORT).show();
    }
}
