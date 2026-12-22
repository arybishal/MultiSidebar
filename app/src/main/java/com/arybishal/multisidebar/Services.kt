package com.arybishal.multisidebar

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Honest keep-alive: a foreground status notification listing account
 *  spaces. It does NOT read muse.ai pages or detect new messages —
 *  the web version has no official push, so no fake detection. */
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val names = Store.accounts(this).joinToString(", ") { it.name }
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Multi Sidebar is running")
            .setContentText("Watching account spaces: $names")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Account spaces kept ready: $names\n" +
                "Message watch status is on. New-message alerts need official " +
                "Muse push, which the web version does not provide."))
            .setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(41, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(41, n)
        } catch (e: Exception) {
            // FGS refused by OS/MIUI policy: stop quietly, never crash.
            stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }
    companion object {
        const val CHANNEL = "keepalive"
        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                "Account watch", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("reminders",
                "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
        fun sync(ctx: Context) {
            try {
                ensureChannel(ctx)
                val i = Intent(ctx, KeepAliveService::class.java)
                if (Store.flag(ctx, "bgWatch")) {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i)
                    else ctx.startService(i)
                } else ctx.stopService(i)
            } catch (e: Exception) { /* keep-alive is best-effort */ }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        KeepAliveService.ensureChannel(ctx)
        val name = intent.getStringExtra("name") ?: "your account"
        val open = PendingIntent.getActivity(ctx, 7,
            Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, "reminders")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Check $name")
            .setContentText("Reminder: open $name in Multi Sidebar.")
            .setContentIntent(open).setAutoCancel(true).build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(100 + name.hashCode() % 50, n) }
        catch (e: SecurityException) { }
    }
}
