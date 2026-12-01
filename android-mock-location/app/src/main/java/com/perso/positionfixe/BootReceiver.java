package com.perso.positionfixe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Relance la position fictive après un redémarrage / une mise à jour si elle était active. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Prefs.isActive(context) && Prefs.hasCoords(context)) {
            MockLocationService.start(context, Prefs.lat(context), Prefs.lon(context));
        }
    }
}
