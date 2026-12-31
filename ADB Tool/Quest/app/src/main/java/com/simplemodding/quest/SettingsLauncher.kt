package com.simplemodding.quest

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Opens Android Settings on a Quest.
 *
 * The Quest system hides the normal Android Settings entry, so launching it the usual way does nothing.
 * Lightning Launcher gets around that, and so do we:
 *  1. Check whether anything in the Settings app answers a plain launch.
 *  2. If it does, launch it normally.
 *  3. If it does not, open the Settings app's "App info" page instead. That page is allowed to open, and it has
 *     an "Open" button which starts the real Android Settings.
 */
object SettingsLauncher {
    private const val SETTINGS_PACKAGE = "com.android.settings"

    /** Same test Lightning Launcher uses: does the Settings app have an activity that answers a plain launch? */
    private fun canLaunchDirectly(context: Context): Boolean {
        val probe = Intent(Intent.ACTION_VIEW).setPackage(SETTINGS_PACKAGE)
        return probe.resolveActivity(context.packageManager) != null
    }

    /** The main button. Returns a sentence to show the person. */
    fun openAndroidSettings(context: Context): String {
        if (canLaunchDirectly(context)) {
            val intent = context.packageManager.getLaunchIntentForPackage(SETTINGS_PACKAGE)
                ?: Intent(Settings.ACTION_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (start(context, intent)) return "Opening Android Settings..."
        }
        return openViaAppInfo(context)
    }

    /** The workaround on its own: the App info page for the Settings app. */
    fun openViaAppInfo(context: Context): String {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$SETTINGS_PACKAGE"))
            .setPackage(SETTINGS_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return if (start(context, intent)) {
            "The info page for Settings is open. Click \"Open\" there to enter Android Settings."
        } else {
            "This headset would not open the Settings info page either."
        }
    }

    /** Tries Developer options directly. Not every headset allows it. */
    fun openDeveloperOptions(context: Context): String {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (start(context, intent)) {
            "Opening Developer options..."
        } else {
            "This headset does not open Developer options directly. Use Open Android Settings and look there."
        }
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
