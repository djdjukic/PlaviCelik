package com.mmcentar.plavicelik;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

public class LocaleHelper {
    private static final String PREF_NAME = "app_preferences";
    private static final String KEY_LANGUAGE = "language";
    public static final String LANGUAGE_SYSTEM = "system";
    public static final String LANGUAGE_ENGLISH = "en";
    public static final String LANGUAGE_SERBIAN = "sr";

    /**
     * Set and persist language preference.
     * Must use commit() (synchronous) since this is called from a background thread -
     * apply() would silently discard the write if the process dies before the async flush completes.
     * commit() also lets the caller verify the write succeeded before triggering recreate().
     *
     * @return true if successfully saved, false otherwise
     */
    public static boolean setLanguage(Context context, String languageCode) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.edit().putString(KEY_LANGUAGE, languageCode).commit();
    }

    /**
     * Get current language preference
     */
    public static String getLanguage(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_LANGUAGE, LANGUAGE_SYSTEM);
    }

    /**
     * Apply language to context
     */
    public static Context applyLanguage(Context context) {
        String languageCode = getLanguage(context);

        if (LANGUAGE_SYSTEM.equals(languageCode)) {
            // Use system default - check if it's Serbian or Croatian
            Locale systemLocale = getSystemLocale();
            String systemLang = systemLocale.getLanguage();

            // If system is Serbian (sr) or Croatian (hr), use Serbian
            if ("sr".equals(systemLang) || "hr".equals(systemLang)) {
                return setLocale(context, LANGUAGE_SERBIAN);
            } else {
                // Otherwise use English
                return setLocale(context, LANGUAGE_ENGLISH);
            }
        } else {
            return setLocale(context, languageCode);
        }
    }

    /**
     * Set locale for context
     */
    private static Context setLocale(Context context, String languageCode) {
        Locale locale = new Locale(languageCode);
        Locale.setDefault(locale);

        Resources resources = context.getResources();
        Configuration configuration = new Configuration(resources.getConfiguration());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            configuration.setLocale(locale);
            configuration.setLocales(new LocaleList(locale));
        } else {
            configuration.locale = locale;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            return context.createConfigurationContext(configuration);
        } else {
            resources.updateConfiguration(configuration, resources.getDisplayMetrics());
            return context;
        }
    }

    /**
     * Get system default locale
     */
    private static Locale getSystemLocale() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return Resources.getSystem().getConfiguration().getLocales().get(0);
        } else {
            return Resources.getSystem().getConfiguration().locale;
        }
    }

    /**
     * Get display name for language code
     */
    public static String getLanguageDisplayName(Context context, String languageCode) {
        return switch (languageCode) {
            case LANGUAGE_SYSTEM -> context.getString(R.string.language_system);
            case LANGUAGE_ENGLISH -> context.getString(R.string.language_english);
            case LANGUAGE_SERBIAN -> context.getString(R.string.language_serbian);
            default -> languageCode;
        };
    }
}

