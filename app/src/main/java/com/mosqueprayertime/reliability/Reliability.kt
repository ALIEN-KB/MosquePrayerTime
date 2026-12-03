package com.mosqueprayertime.reliability

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.mosqueprayertime.alarm.AlarmCoordinator
import com.mosqueprayertime.container
import com.mosqueprayertime.core.FireLogAnalyzer
import com.mosqueprayertime.core.FireRecord
import com.mosqueprayertime.core.ReliabilityReport

enum class CheckId { NOTIFICATIONS, EXACT_ALARMS, BATTERY, FULL_SCREEN }

data class Check(val id: CheckId, val title: String, val why: String, val ok: Boolean)

data class ReliabilityState(
    val checks: List<Check>,
    val report: ReliabilityReport,
    val brand: BrandGuide?,
) {
    /** Everything the app can verify is fine, and no alarm was late or missed recently. */
    val healthy get() = checks.all { it.ok } && report.healthy
}

/**
 * Checks the settings that decide whether alarms can ring, and reviews the fire log for
 * alarms the phone delayed or blocked.
 */
object ReliabilityChecker {

    fun checks(context: Context): List<Check> {
        val pm = context.getSystemService(PowerManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        return listOfNotNull(
            Check(
                CheckId.NOTIFICATIONS, "Notifications allowed", "Alarms are shown as notifications.",
                NotificationManagerCompat.from(context).areNotificationsEnabled(),
            ),
            Check(
                CheckId.EXACT_ALARMS, "Alarms & reminders allowed", "Lets alarms ring at the exact minute.",
                AlarmCoordinator.canScheduleExact(context),
            ),
            Check(
                CheckId.BATTERY, "Battery optimization off", "Stops the phone from blocking alarms to save battery.",
                pm.isIgnoringBatteryOptimizations(context.packageName),
            ),
            if (Build.VERSION.SDK_INT >= 34) {
                Check(
                    CheckId.FULL_SCREEN, "Full-screen alarm allowed", "Shows the alarm over the lock screen.",
                    nm.canUseFullScreenIntent(),
                )
            } else null,
        )
    }

    suspend fun evaluate(context: Context): ReliabilityState {
        val now = System.currentTimeMillis()
        val rows = context.container.db.fireLog().since(now - 14 * 86_400_000L)
        val bootTime = now - SystemClock.elapsedRealtime()
        val report = FireLogAnalyzer.report(
            rows.map { FireRecord(it.eventKey, it.scheduledAtMillis, it.firedAtMillis) }, now, bootTime,
        )
        return ReliabilityState(checks(context), report, BrandGuides.forThisPhone())
    }

    /** Opens the system screen that fixes [id]. Returns false if no screen could be opened. */
    @SuppressLint("BatteryLife") // Alarm clocks are an accepted use of this exemption.
    fun fix(context: Context, id: CheckId): Boolean {
        val pkg = Uri.parse("package:${context.packageName}")
        val intents = when (id) {
            CheckId.NOTIFICATIONS -> listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
            CheckId.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) listOf(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)) else emptyList()
            CheckId.BATTERY -> listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            )
            CheckId.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= 34) listOf(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)) else emptyList()
        }
        return startFirst(context, intents + appDetails(context))
    }

    fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun startFirst(context: Context, intents: List<Intent>): Boolean {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}

/** Brand-specific battery/autostart settings that can silently block alarms. */
data class BrandGuide(
    val brand: String,
    val steps: List<String>,
    /** Known settings screens, tried in order (they differ between OS versions). */
    val screens: List<ComponentName>,
) {
    fun open(context: Context): Boolean = ReliabilityChecker.startFirst(
        context,
        screens.map { Intent().setComponent(it) } + ReliabilityChecker.appDetails(context),
    )
}

object BrandGuides {
    private fun c(pkg: String, cls: String) = ComponentName(pkg, cls)

    fun forThisPhone(): BrandGuide? = forManufacturer(Build.MANUFACTURER, Build.BRAND)

    fun forManufacturer(manufacturer: String, brand: String = ""): BrandGuide? {
        val m = "$manufacturer $brand".lowercase()
        return when {
            listOf("xiaomi", "redmi", "poco").any { it in m } -> BrandGuide(
                "Xiaomi / Redmi / POCO",
                listOf(
                    "Open Autostart and turn it ON for Jamaat Alarm.",
                    "Settings › Apps › Jamaat Alarm › Battery saver › choose \"No restrictions\".",
                    "Open recent apps, long-press Jamaat Alarm and tap the lock icon.",
                ),
                listOf(
                    c("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                    c("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
                ),
            )
            listOf("oppo", "realme", "oneplus").any { it in m } -> BrandGuide(
                "Oppo / Realme / OnePlus",
                listOf(
                    "Allow Auto launch (Auto startup) for Jamaat Alarm.",
                    "Settings › Battery › More settings › Optimize battery use › Jamaat Alarm › Don't optimize.",
                    "Settings › Apps › Jamaat Alarm › Battery usage › allow background activity.",
                ),
                listOf(
                    c("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                    c("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                    c("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
                ),
            )
            listOf("vivo", "iqoo").any { it in m } -> BrandGuide(
                "Vivo / iQOO",
                listOf(
                    "Allow Background startup (Autostart) for Jamaat Alarm.",
                    "Settings › Battery › Background power consumption › Jamaat Alarm › allow.",
                    "Lock Jamaat Alarm in recent apps.",
                ),
                listOf(
                    c("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                    c("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                    c("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                ),
            )
            listOf("huawei", "honor").any { it in m } -> BrandGuide(
                "Huawei / Honor",
                listOf(
                    "Settings › Battery › App launch › Jamaat Alarm › turn OFF \"Manage automatically\".",
                    "In the popup, turn ON Auto-launch, Secondary launch and Run in background.",
                ),
                listOf(
                    c("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                    c("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                ),
            )
            listOf("infinix", "tecno", "itel", "transsion").any { it in m } -> BrandGuide(
                "Infinix / Tecno / itel",
                listOf(
                    "Phone Master › App management › Auto-start › turn ON Jamaat Alarm.",
                    "Settings › Battery › App power saving › Jamaat Alarm › choose \"Don't restrict\".",
                ),
                listOf(c("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")),
            )
            "samsung" in m -> BrandGuide(
                "Samsung",
                listOf(
                    "Settings › Battery › Background usage limits › Never sleeping apps › add Jamaat Alarm.",
                    "Make sure Jamaat Alarm is not in \"Sleeping apps\" or \"Deep sleeping apps\".",
                ),
                listOf(c("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")),
            )
            else -> null
        }
    }
}
