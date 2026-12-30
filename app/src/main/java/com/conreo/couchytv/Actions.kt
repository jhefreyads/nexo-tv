package com.conreo.couchytv

import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.app.SearchManager
import android.provider.Settings
import android.widget.Toast
import com.conreo.couchytv.data.AppEntry
import com.conreo.couchytv.data.GameCatalog

object Actions {

    fun toast(context: Context, msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    fun launchApp(context: Context, pkg: String) {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg)
            ?: pm.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            runCatching { context.startActivity(intent) }
                .onFailure { toast(context, context.getString(R.string.toast_cannot_open)) }
        } else toast(context, context.getString(R.string.toast_no_launchable))
    }

    /** Opens the installed Moonlight client, which exposes the Sunshine game library on TV. */
    fun launchMoonlight(context: Context) = launchApp(context, "com.limelight.lav")

    /** Starts a specific Sunshine app through Moonlight's exported shortcut trampoline. */
    fun launchMoonlightGame(context: Context, app: AppEntry, pcName: String) {
        val encoded = app.pkg.removePrefix(GameCatalog.PREFIX)
        val appId = encoded.substringBefore("::").toIntOrNull()
        if (pcName.isBlank()) {
            launchMoonlight(context)
            return
        }
        val intent = Intent().apply {
            component = ComponentName("com.limelight.lav", "com.limelight.ShortcutTrampoline")
            putExtra("Name", pcName)
            putExtra("AppName", app.label)
            if (appId != null && appId >= 0) putExtra("AppId", appId.toString())
        }
        runCatching { context.startActivity(intent) }
            .onFailure { launchMoonlight(context) }
    }

    fun openAppInfo(context: Context, pkg: String) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$pkg")
                )
            )
        }
    }

    fun uninstall(context: Context, pkg: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        }
    }

    /** Best-effort: clears the app from cached memory. True force-stop is in App info. */
    fun close(context: Context, pkg: String) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        runCatching { am.killBackgroundProcesses(pkg) }
    }

    fun openSystemSettings(context: Context) {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    fun openLink(context: Context, url: String) {
        runCatching {
            val uri = Uri.parse(url)
            val intent = Intent(Intent.ACTION_VIEW, uri)
            val host = uri.host.orEmpty().lowercase()
            val packageName = when {
                "netflix.com" in host -> "com.netflix.ninja"
                "primevideo.com" in host -> "com.amazon.amazonvideo.livingroom"
                "hbomax.com" in host || "max.com" in host -> "com.wbd.stream"
                "disneyplus.com" in host -> "com.disney.disneyplus"
                "tv.apple.com" in host -> "com.apple.atve.androidtv.appletv"
                "pluto.tv" in host -> "tv.pluto.android"
                "youtube.com" in host || "youtu.be" in host -> "com.google.android.youtube.tv"
                else -> null
            }
            if (packageName != null && isInstalled(context, packageName)) {
                intent.setPackage(packageName)
            }
            context.startActivity(intent)
        }
            .onFailure { toast(context, context.getString(R.string.toast_cannot_open)) }
    }

    /** Opens the selected app's search screen with the title prefilled when supported. */
    fun openSearch(context: Context, pkg: String, query: String): Boolean {
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage(pkg)
            putExtra(SearchManager.QUERY, query)
        }
        if (context.packageManager.resolveActivity(intent, 0) == null) return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openNetworkSettings(context: Context) {
        runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            .onFailure { openSystemSettings(context) }
    }

    /** Opens TCL's native source/input chooser (HDMI, TV tuner, AV, etc.). */
    fun openTvInputs(context: Context) {
        val candidates = listOf(
            Intent("com.android.tv.action.VIEW_INPUTS").setPackage("com.tcl.tv"),
            Intent("android.media.tv.action.SETUP_INPUTS"),
            Intent("android.settings.TV_INPUT_SETTINGS"),
        )
        for (intent in candidates) {
            if (context.packageManager.resolveActivity(intent, 0) != null) {
                runCatching { context.startActivity(intent) }.onSuccess { return }
            }
        }
        openSystemSettings(context)
    }

    fun openVpnSettings(context: Context) {
        runCatching { context.startActivity(Intent("android.settings.VPN_SETTINGS")) }
            .onFailure { openSystemSettings(context) }
    }

    /** AerialViews screensaver (github.com/theothernt/AerialViews) */
    const val AERIAL_PKG = "com.neilturner.aerialviews"

    fun isInstalled(context: Context, pkg: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    fun openAppStore(context: Context, pkg: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        }.onFailure {
            toast(context, context.getString(R.string.toast_no_store))
        }
    }

}
