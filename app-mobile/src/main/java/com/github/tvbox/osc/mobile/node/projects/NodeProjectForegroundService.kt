package com.github.tvbox.osc.mobile.node.projects

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.github.tvbox.osc.mobile.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the owner of project subprocesses alive while the UI is in the background. */
class NodeProjectForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Node.js 项目任务", NotificationManager.IMPORTANCE_LOW),
        )
        startForeground(NOTIFICATION, notification())
        scope.launch {
            while (true) {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
                delay(2_000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) scope.launch {
            EmbeddedProjectRuntime.stopAll()
            EmbeddedProjectRuntime.stopForegroundIfIdle(applicationContext)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_notify_sync)
        .setContentTitle("Node.js 项目管理器")
        .setContentText("${EmbeddedProjectRuntime.runningTasks().size} 个项目任务正在执行")
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .addAction(android.R.drawable.ic_media_pause, "全部停止", PendingIntent.getService(this, 1,
            Intent(this, NodeProjectForegroundService::class.java).setAction(STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    private companion object {
        const val CHANNEL = "node_project_tasks"
        const val NOTIFICATION = 44121
        const val STOP = "com.koreplay.nodeprojects.STOP_ALL"
    }
}
