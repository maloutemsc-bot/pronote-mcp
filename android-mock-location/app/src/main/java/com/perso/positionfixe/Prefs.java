package com.perso.positionfixe;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private static final String NAME = "state";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        // Stockage "device protected" pour être lisible dès le démarrage (avant déverrouillage).
        Context dc = android.os.Build.VERSION.SDK_INT >= 24 ? c.createDeviceProtectedStorageContext() : c;
        return dc.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean isActive(Context c) { return sp(c).getBoolean("active", false); }

    static boolean hasCoords(Context c) { return sp(c).contains("lat"); }

    static double lat(Context c) { return Double.longBitsToDouble(sp(c).getLong("lat", 0)); }

    static double lon(Context c) { return Double.longBitsToDouble(sp(c).getLong("lon", 0)); }

    static void save(Context c, double lat, double lon, boolean active) {
        sp(c).edit()
                .putLong("lat", Double.doubleToRawLongBits(lat))
                .putLong("lon", Double.doubleToRawLongBits(lon))
                .putBoolean("active", active)
                .commit();
    }

    static void setActive(Context c, boolean active) {
        sp(c).edit().putBoolean("active", active).commit();
    }
}
