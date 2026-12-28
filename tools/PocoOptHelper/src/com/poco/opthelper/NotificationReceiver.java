package com.poco.opthelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class NotificationReceiver extends BroadcastReceiver {
    public static final String ACTION_NOTIFY = "com.poco.opthelper.NOTIFY";
    public static final String CHANNEL_ID = "doc_optimizer_channel";
    public static final String CHANNEL_NAME = "Doc Optimizer Status";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_NOTIFY.equals(intent.getAction())) {
            return;
        }

        String title = intent.getStringExtra("title");
        String msg = intent.getStringExtra("msg");

        if (title == null || title.isEmpty()) {
            title = "Doc Optimizer";
        }
        if (msg == null) {
            msg = "";
        }

        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notifications from Doc Optimizer modules and background services");
            channel.enableVibration(true);
            manager.createNotificationChannel(channel);
        }

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }

        builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(msg)
                .setStyle(new Notification.BigTextStyle().bigText(msg))
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH);

        int notifId = (int) (System.currentTimeMillis() & 0xfffffff);
        manager.notify(notifId, builder.build());
    }
}
