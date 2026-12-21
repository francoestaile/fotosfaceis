package com.francoestaile.fotosfaceis.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.francoestaile.fotosfaceis.MainActivity
import com.francoestaile.fotosfaceis.R

/**
 * Serviço em primeiro plano que mantém a exportação de vídeo viva enquanto o app está em uso
 * (notificação discreta "Exportando vídeo com filtro…"). O trabalho em si roda em
 * [VideoExportManager]; este serviço só promove o processo e se encerra ao terminar.
 * Se o sistema não permitir o primeiro plano, a exportação continua sem ele.
 */
class ExportService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!VideoExportManager.isRunning()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val started = runCatching { enterForeground() }.isSuccess
        if (!started) stopSelf()
        return START_NOT_STICKY
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun enterForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.export_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.export_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.export_notification_title))
            .setContentText(getString(R.string.export_notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val CHANNEL_ID = "export_video"
        private const val NOTIFICATION_ID = 4202

        /** Pede ao sistema para iniciar o serviço em primeiro plano. Nunca lança. */
        fun start(context: Context) {
            val app = context.applicationContext
            runCatching {
                val intent = Intent(app, ExportService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(intent)
                } else {
                    app.startService(intent)
                }
            }
        }
    }
}
