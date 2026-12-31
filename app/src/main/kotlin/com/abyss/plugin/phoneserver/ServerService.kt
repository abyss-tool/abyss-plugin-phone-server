package com.abyss.plugin.phoneserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.abyss.plugin.phoneserver.ui.MainActivity

/**
 * 托管服务器的前台服务：只要有服务器在运行就保持一条常驻通知（显示运行数量与
 * 「全部停止」动作），让系统尽量不回收本进程 —— 服务进程本身运行在 Linux 插件里，
 * 本进程负责会话心跳与监控。
 */
class ServerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 先进前台再处理动作：经 startForegroundService 拉起后 5 秒内必须 startForeground，
        // 否则系统直接 ANR / 崩溃（此前「全部停止」分支直接 return，跳过了这一步）。
        runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }
        if (intent?.action == ACTION_STOP_ALL) {
            ServerController.stopAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ServerController.shutdown()
        super.onDestroy()
    }

    /** 服务器数量变化后刷新常驻通知标题。 */
    fun refreshNotification(context: Context?) {
        context ?: return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "手机变服务器", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ServerService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val running = ServerController.running.values.count { it.status == ServerController.Status.RUNNING }
        val title = if (running == 0) "手机变服务器：正在启动服务" else "手机变服务器：$running 个服务运行中"
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText("服务进程由 Linux 运行环境托管；点击查看地址与日志")
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "全部停止", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val ACTION_STOP_ALL = "com.abyss.plugin.phoneserver.action.STOP_ALL"
        private const val CHANNEL_ID = "phone_server"
        private const val NOTIFICATION_ID = 7401

        fun start(context: Context?) {
            context ?: return
            // Android 8+ 后台启动服务会被拒并抛 IllegalStateException；前台服务不受此限。
            runCatching { context.startForegroundService(Intent(context, ServerService::class.java)) }
        }

        fun stop(context: Context?) {
            context ?: return
            runCatching { context.stopService(Intent(context, ServerService::class.java)) }
        }
    }
}
