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
    val isXiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    /** The user lets the app work in the background without limits. */
    fun isUnrestricted(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /**
     * Opens the place where the user lifts the battery restriction. HyperOS answers Android's standard request with
     * its own battery page, where "no restrictions" has to be chosen.
     */
    @SuppressLint("BatteryLife")
    fun openBattery(context: Context): Boolean {
        // Once granted, the standard request does nothing any more; the app's page leads to the same setting.
        if (isUnrestricted(context)) return openAppInfo(context)
        return open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, appUri(context))) || openAppInfo(context)
    }

    /** Xiaomi has no public API for this page, so the known addresses are tried in order. */
    fun openAutoStart(context: Context): Boolean {
        val page = ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        return open(context, Intent().setComponent(page)) || open(context, Intent("miui.intent.action.OP_AUTO_START")) || openAppInfo(context)
    }

    private fun openAppInfo(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri(context)))

    private fun appUri(context: Context) = Uri.parse("package:${context.packageName}")

    private fun open(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent) }.onFailure { AppLog.add("$intent did not open: $it") }.isSuccess
}
