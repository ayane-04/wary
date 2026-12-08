package app.wary.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.wary.MainActivity
import app.wary.R

object Notifications {
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_DANGER = "danger"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Price alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Price moves on tokens you watch"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DANGER, "Rug alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Liquidity pulled, verdict turned dangerous, or a crash on a token you watch"
            },
        )
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun tokenUri(mint: String, sell: Boolean = false): Uri =
        Uri.parse("wary://token/$mint" + if (sell) "?swap=sell" else "")

    fun post(
        context: Context,
        id: Int,
        mint: String,
        title: String,
        body: String,
        danger: Boolean,
    ) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(Intent.ACTION_VIEW, tokenUri(mint), context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val swap = PendingIntent.getActivity(
            context,
            id + 1,
            Intent(Intent.ACTION_VIEW, tokenUri(mint, sell = true), context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, if (danger) CHANNEL_DANGER else CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_wary)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\nData by Coingecko API"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(if (danger) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (danger) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .addAction(0, "View report", open)
            .addAction(0, "Swap out", swap)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun postTest(context: Context, mint: String, symbol: String) = post(
        context,
        TEST_ID,
        mint,
        title = "Test alert from Wary",
        body = "Alerts for tokens you watch arrive like this. View report opens $symbol, and Swap out opens a sell quote.",
        danger = true,
    )

    // AlertWorker's ids have their low four bits clear and use id + 1 for the second action, so this never
    // replaces a real alert.
    private const val TEST_ID = 7
}
