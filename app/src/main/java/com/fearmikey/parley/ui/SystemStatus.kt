package com.fearmikey.parley.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

/** Reads (and opens the settings for) everything Parley needs from the system. */
object SystemStatus {
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** Android 17 gates LAN traffic behind a runtime permission. */
    val needsLanPermission: Boolean get() = Build.VERSION.SDK_INT >= 37

    fun hasMic(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasLan(ctx: Context) = !needsLanPermission ||
        ctx.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    fun isDefaultTts(ctx: Context): Boolean = runCatching {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH) == ctx.packageName
    }.getOrDefault(false)

    fun isImeEnabled(ctx: Context): Boolean =
        ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == ctx.packageName }

    /** Parley voice typing is the keyboard that opens in text fields right now. */
    fun isImeCurrent(ctx: Context): Boolean = runCatching {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(ctx.packageName + "/") == true
    }.getOrDefault(false)

    /** Android's own list of the keyboards that are turned on. */
    fun showKeyboardPicker(ctx: Context) = ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    /** Hidden setting; null when this Android version doesn't let apps read it. */
    fun isDefaultRecognizer(ctx: Context): Boolean? = runCatching {
        Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service")?.startsWith(ctx.packageName + "/")
    }.getOrNull()

    /** Steps on the "use Parley everywhere" list that are still off (voice input is optional). */
    fun missingSteps(ctx: Context): Int =
        listOf(hasMic(ctx), hasLan(ctx), isDefaultTts(ctx), isImeEnabled(ctx)).count { !it }

    fun openTtsSettings(ctx: Context) = open(ctx, Intent("com.android.settings.TTS_SETTINGS"))
    fun openKeyboardSettings(ctx: Context) = open(ctx, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    /** This app's page in Android's settings: the only way to a permission Android no longer asks for. */
    fun openAppSettings(ctx: Context) =
        open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
    /** One-time command that makes Parley the system speech recognizer (no settings screen for it). */
    fun recognizerAdbCommand(ctx: Context): String =
        "adb shell settings put secure voice_recognition_service " +
            ctx.packageName + "/" + com.fearmikey.parley.stt.ParleyRecognitionService::class.java.name

    private fun open(ctx: Context, vararg intents: Intent) {
        for (i in intents) {
            try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) {}
        }
        runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
