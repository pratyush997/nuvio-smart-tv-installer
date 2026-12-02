// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.app

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps the app running while the user signs in to Samsung in the browser. The browser hands the
 * sign-in back to this app on the phone itself (see SamsungLoginServer); without this, Android
 * may pause the app in the background and the browser's last step gets no answer.
 */
class SignInService : Service() {
    companion object {
        private const val NOTIFICATION_ID = 40
        @Volatile private var wanted = false
        @Volatile private var running: SignInService? = null

        /** Call while the app is on screen: Android refuses it from the background. */
        fun start(context: Context): Result<Unit> {
            wanted = true
            return runCatching { context.startForegroundService(Intent(context, SignInService::class.java)) }.map { }
        }

        /** Before [onStartCommand] ran there is nothing to stop yet; it then stops by itself. */
        fun stop() {
            wanted = false
            running?.stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, UpdateCheck.signInChannel(this))
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle("Waiting for Samsung sign-in")
            .setContentText("Finish signing in, in your browser.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        running = this
        if (!wanted) stopSelf()
        return START_NOT_STICKY
    }

    /** Android 15 ends data sync services that run for hours; a sign-in never does. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        running = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
