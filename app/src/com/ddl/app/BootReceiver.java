package com.ddl.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            Jobs.ensure(context);
            NoteWidget.refresh(context);
        } catch (Throwable ignored) {
        }
    }
}
