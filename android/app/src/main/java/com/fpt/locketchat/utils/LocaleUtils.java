package com.fpt.locketchat.utils;

import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

public final class LocaleUtils {
    private LocaleUtils() {}

    public static Context apply(Context context) {
        String language = context.getSharedPreferences("locket_prefs", Context.MODE_PRIVATE)
                .getString("app_lang", "vi");
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(locale);
        return context.createConfigurationContext(configuration);
    }
}
