package com.burock.doco.engine

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

object PowerSettings {
    @SuppressLint("BatteryLife")
    fun askBatteryExemption(context: Context) {
        if (context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
            AppLog.add("Pil: uygulama zaten muaf")
            return
        }
        // HyperOS answers this standard request with its own battery page instead of a yes/no window.
        if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) AppLog.add("Açılan sayfada \"Kısıtlama yok\" seç")
        open(context, "Pil izni penceresi", Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, appUri(context)))
    }

    /** Xiaomi has no public API for this page, so the known addresses are tried in order. */
    fun openAutoStart(context: Context) {
        AppLog.add("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        val page = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        val opened = open(context, "Otomatik başlatma (doğrudan)", Intent().setComponent(page)) ||
            open(context, "Otomatik başlatma (miui eylemi)", Intent("miui.intent.action.OP_AUTO_START"))
        if (!opened) open(context, "Uygulama bilgisi (yedek)", Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri(context)))
    }

    private fun appUri(context: Context) = Uri.parse("package:${context.packageName}")

    private fun open(context: Context, name: String, intent: Intent): Boolean =
        runCatching { context.startActivity(intent) }
            .onSuccess { AppLog.add("$name açıldı") }
            .onFailure { AppLog.add("$name açılmadı: ${it.javaClass.simpleName}") }
            .isSuccess
}
