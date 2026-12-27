package com.homelab.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.homelab.app.R

object NotificationHelper {
    const val CHANNEL_CRITICAL_ALERTS = "critical_alerts"
    const val CHANNEL_GENERAL_INFO = "general_info"
    
    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val criticalChannel = NotificationChannel(
                CHANNEL_CRITICAL_ALERTS, 
                context.localizedString(R.string.notif_channel_critical), 
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.localizedString(R.string.notif_channel_critical_desc)
            }
            
            val generalChannel = NotificationChannel(
                CHANNEL_GENERAL_INFO, 
                context.localizedString(R.string.notif_channel_info), 
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.localizedString(R.string.notif_channel_info_desc)
            }
            
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(criticalChannel)
            notificationManager.createNotificationChannel(generalChannel)
        }
    }
}
