package com.example.remotetarget;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/** 端末の設定に関係なく、アプリで選んだ言語を使う。初期値は英語。 */
final class Language {

    static final String[] CODES = {"en", "ja"};
    static final String[] NAMES = {"English", "日本語"};
    private static final String KEY = "language";

    private Language() {
    }

    static String get(Context context) {
        return context.getSharedPreferences(RemoteReceiverService.PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "en");
    }

    static void set(Context context, String code) {
        context.getSharedPreferences(RemoteReceiverService.PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, code).apply();
    }

    static Context wrap(Context context) {
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(new Locale(get(context)));
        return context.createConfigurationContext(config);
    }
}
