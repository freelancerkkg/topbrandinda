package com.topbrand.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Brings the player back after a power cut or reboot. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!new Prefs(context).startOnBoot()) return;
        Intent launch = new Intent(context, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(launch);
        } catch (RuntimeException ignored) {
            // Some Android 10+ TVs block background starts unless "display over other apps" is allowed.
        }
    }
}
