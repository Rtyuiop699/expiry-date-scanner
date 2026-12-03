package com.saber.myapp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * أدوات التنبيه بقرب انتهاء صلاحية المنتجات.
 */
object ExpiryNotificationHelper {

    /** الحد: أقل من 10 أيام يعتبر قريباً من الانتهاء */
    const val THRESHOLD_DAYS = 10L

    private const val CHANNEL_ID = "expiry_alerts"
    private const val NOTIFICATION_ID = 1001

    /** عدد الأيام المتبقية أو null إذا كان التاريخ غير صالح */
    fun daysRemaining(expiryDate: String): Long? {
        return try {
            ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(expiryDate))
        } catch (e: Exception) {
            null
        }
    }

    /** هل المنتج قريب من الانتهاء (أقل من 10 أيام، ويشمل المنتهي) */
    fun isNearExpiry(days: Long?): Boolean {
        return days != null && days < THRESHOLD_DAYS
    }

    /** هل يوجد تصريح لعرض التنبيهات */
    fun hasPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
    }

    /** عدد المنتجات القريبة من الانتهاء */
    fun countNearExpiry(products: List<Product>): Int {
        return products.count { isNearExpiry(daysRemaining(it.expiryDate)) }
    }

    /** يعرض تنبيهاً واحداً في شريط التنبيهات إذا وُجدت منتجات قريبة الانتهاء */
    fun showIfNeeded(context: Context, products: List<Product>) {

        val count = countNearExpiry(products)
        if (count == 0) return
        if (!hasPermission(context)) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.expiry_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.expiry_channel_description)
            }
            manager.createNotificationChannel(channel)
        }

        val message = if (count == 1) {
            context.getString(R.string.expiry_notification_one)
        } else {
            context.getString(R.string.expiry_notification_many, count)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.expiry_notification_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setColor(android.graphics.Color.RED)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            // معرّف ثابت: لا تتراكم التنبيهات، يظهر تنبيه واحد فقط
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            android.util.Log.e("ExpiryNotification", "Notification permission missing", e)
        }
    }
}
