package com.kersorus.reminder;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

final class AppLanguage {
    static final String[] CHOICES = {"", "ru", "en"};
    private static final String PREFERENCE = "language";

    static String selected(Context context) {
        SharedPreferences prefs = ReminderOptions.prefs(context);
        if (Build.VERSION.SDK_INT < 33) return prefs.getString(PREFERENCE, "");
        LocaleManager manager = context.getSystemService(LocaleManager.class);
        LocaleList chosen = manager.getApplicationLocales();
        // Hand off a saved choice once when a phone upgrades from Android 12 or earlier.
        if (prefs.contains(PREFERENCE)) {
            String legacy = prefs.getString(PREFERENCE, "");
            if (chosen.isEmpty() && !legacy.isEmpty()) {
                chosen = LocaleList.forLanguageTags(legacy);
                manager.setApplicationLocales(chosen);
            }
            prefs.edit().remove(PREFERENCE).apply();
        }
        return chosen.isEmpty() ? "" : chosen.get(0).getLanguage();
    }

    static void select(Context context, String tag) {
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager.class).setApplicationLocales(LocaleList.forLanguageTags(tag));
        } else {
            ReminderOptions.prefs(context).edit().putString(PREFERENCE, tag).apply();
        }
    }

    static Locale effective(Context context) {
        String tag = selected(context);
        LocaleList system = Build.VERSION.SDK_INT >= 33
                ? context.getSystemService(LocaleManager.class).getSystemLocales()
                : Resources.getSystem().getConfiguration().getLocales();
        for (int i = 0; i < system.size(); i++) {
            Locale locale = system.get(i);
            String language = locale.getLanguage();
            if (tag.isEmpty() ? language.equals("ru") || language.equals("en") : tag.equals(language))
                return locale;
        }
        return tag.equals("ru") ? Locale.forLanguageTag("ru") : Locale.ENGLISH;
    }

    static Configuration override(Context context) {
        Locale locale = effective(context);
        if (context.getResources().getConfiguration().getLocales().get(0).equals(locale)) return null;
        Configuration config = new Configuration();
        config.setLocale(locale);
        return config;
    }

    static Context localized(Context context) {
        Configuration config = override(context);
        return config == null ? context : context.createConfigurationContext(config);
    }
}
