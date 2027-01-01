package com.waqt.tracker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.content.ContextCompat;

/** Fires when a scheduled timer ends, and asks the service to ring. */
public class AlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Intent svc = new Intent(context, TimerService.class)
                .setAction(TimerService.ACTION_RING)
                .putExtra(TimerService.EXTRA_LABEL, intent.getStringExtra(TimerService.EXTRA_LABEL));
        ContextCompat.startForegroundService(context, svc);
    }
}
