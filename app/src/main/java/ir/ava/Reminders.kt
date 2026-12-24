package ir.ava

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Reminders {
    fun schedule(context: Context, at: Long, message: String) {
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val intent = Intent(context, ReminderReceiver::class.java).putExtra("message", message)
        val pending = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        context.getSystemService(AlarmManager::class.java)
            .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }
}

/** وقت یادآور: اعلان با صدا، و اگر آوا روشن باشد متن را می‌خواند. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.getStringExtra("message") ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("reminder", "یادآورها", NotificationManager.IMPORTANCE_HIGH)
        )
        manager.notify(
            message.hashCode(),
            Notification.Builder(context, "reminder")
                .setContentTitle("یادآور آوا")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setAutoCancel(true)
                .build()
        )
        AvaService.instance?.announce("یادآوری: $message")
    }
}
