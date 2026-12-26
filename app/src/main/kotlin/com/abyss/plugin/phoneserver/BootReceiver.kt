package com.abyss.plugin.phoneserver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机自启：用户在设置里开启后，开机时自动拉起标记为「自动启动」的服务。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!ServerController.autoBoot) return
        val app = context.applicationContext
        ServerController.init(app)
        if (ServerController.specs.none { it.autoStart }) return
        ServerService.start(app)
        ServerController.startAutoStart()
    }
}
