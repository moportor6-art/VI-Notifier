package com.moportor.portwatch;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.util.List;

public final class Notifier {
    private Notifier() {}

    public static void createChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("estable", "¡Versión estable!", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel("github", "Proyectos nuevos en GitHub", NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(new NotificationChannel("lider", "Nuevo líder", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel("hitos", "Hitos alcanzados", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel("progreso", "Cambios de porcentaje", NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(new NotificationChannel("noticias", "Noticias, ejecutable y DMCA", NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(new NotificationChannel("registro", "Registro detallado", NotificationManager.IMPORTANCE_LOW));
    }

    public static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return false;
        return NotificationManagerCompat.from(c).areNotificationsEnabled();
    }

    /** Burbuja flotante (si está activada y hay permiso) y/o notificación en la barra. */
    public static void post(Context c, List<Tracker.Alert> alerts) {
        if (alerts.isEmpty()) return;
        boolean bubble = Tracker.on(c, Tracker.P_BUBBLE) && BubbleManager.canShow(c);
        if (bubble) BubbleManager.get(c).show(alerts);
        // Sin burbuja, la barra siempre avisa para no perder nada.
        if (!bubble || Tracker.on(c, Tracker.P_BAR)) postBar(c, alerts);
    }

    @SuppressWarnings("MissingPermission")
    static void postBar(Context c, List<Tracker.Alert> alerts) {
        if (alerts.isEmpty() || !allowed(c)) return;
        createChannels(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationManagerCompat nm = NotificationManagerCompat.from(c);
        // Si llegan muchas a la vez, se agrupan en una sola para no inundar el teléfono.
        if (alerts.size() > 4) {
            NotificationCompat.InboxStyle inbox = new NotificationCompat.InboxStyle();
            for (Tracker.Alert a : alerts) inbox.addLine(a.title);
            nm.notify(1000, new NotificationCompat.Builder(c, alerts.get(0).channel)
                    .setSmallIcon(R.drawable.ic_notif)
                    .setColor(0xFFFF4F8B)
                    .setContentTitle("PortWatch VI: " + alerts.size() + " novedades")
                    .setContentText(alerts.get(0).title)
                    .setStyle(inbox)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build());
            return;
        }
        int base = (int) (System.currentTimeMillis() / 1000 % 100000);
        for (int i = 0; i < alerts.size(); i++) {
            Tracker.Alert a = alerts.get(i);
            nm.notify(base + i, new NotificationCompat.Builder(c, a.channel)
                    .setSmallIcon(R.drawable.ic_notif)
                    .setColor(0xFFFF4F8B)
                    .setContentTitle(a.title)
                    .setContentText(a.text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(a.text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build());
        }
    }
}
