package tv.cleanyour.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

// Bloatless 1.1.0 (self-mode): while this phone shows Settings' "Pair device with pairing code", the
// 6 digits are typed into this notification's reply field, so the person never leaves Settings. The
// reply comes back to a receiver registered only while the Connect screen is up (not exported).
object PairingCodeNotification {
    private const val CHANNEL = "pairing"
    private const val ID = 4711
    private const val ACTION = "tv.cleanyour.app.PAIRING_CODE"
    private const val KEY = "code"

    @Composable
    fun Effect(context: Context, onCode: (String) -> Unit, show: Boolean) {
        DisposableEffect(show) {
            if (!show) return@DisposableEffect onDispose {}
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val code = android.app.RemoteInput.getResultsFromIntent(i)?.getCharSequence(KEY)?.toString()?.filter { it.isDigit() }.orEmpty()
                    if (code.length == 6) { onCode(code); cancel(c) }
                }
            }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, IntentFilter(ACTION))
            post(context)
            onDispose { runCatching { context.unregisterReceiver(receiver) }; cancel(context) }
        }
    }

    private fun post(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Pairing code", NotificationManager.IMPORTANCE_HIGH))
        val input = android.app.RemoteInput.Builder(KEY).setLabel("6-digit code").build()
        val pi = PendingIntent.getBroadcast(c, 0, Intent(ACTION).setPackage(c.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val action = android.app.Notification.Action.Builder(null, "Enter code", pi).addRemoteInput(input).build()
        val n = android.app.Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Bloatless: pairing code").setContentText("Type the 6 digits Settings shows")
            .addAction(action).setOngoing(true).build()
        runCatching { nm.notify(ID, n) }
    }

    private fun cancel(c: Context) { c.getSystemService(NotificationManager::class.java)?.cancel(ID) }
}
