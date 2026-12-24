package com.mycompany.iduo

import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.activity.ComponentActivity

/**
 * Debug-only probe for MIUI "应用分身" (AOSP clone profile) visibility and launch behaviour.
 *
 * Every step is triggered separately so the operator can inspect `dumpsys activity activities`
 * between steps and attribute the resumed activity to a specific call.
 */
class CloneProfileProbe : ComponentActivity() {
    private val launcherApps: LauncherApps get() = getSystemService(LauncherApps::class.java)
    private val userManager: UserManager get() = getSystemService(UserManager::class.java)

    private val personal: UserHandle get() = android.os.Process.myUserHandle()
    private val personalSerial: Long get() = serialOf(personal)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val step = intent?.getStringExtra("step") ?: "info"
        val pkg = intent?.getStringExtra("pkg") ?: DEFAULT_PKG
        log("event=probeStart step=$step pkg=$pkg")
        when (step) {
            "info" -> probeInfo()
            "list999" -> probeActivityList(pkg, null)
            "listPkg999" -> probeActivityList(pkg, pkg)
            "appInfo999" -> probeAppInfo(pkg)
            "startMain0" -> probeStartMain(pkg, personal)
            "startMain999" -> probeStartMain(pkg, cloneUser())
            "startIntent0" -> probeStartIntent(pkg)
            "startBare" -> probeStartBare(pkg)
            "startMainNoCat" -> probeStartMainNoCat(pkg)
            "startNoNewTask" -> probeStartNoNewTask(pkg)
            "profileType" -> probeProfileType()
            "icon999" -> probeIcon(pkg)
            else -> log("event=unknownStep step=$step")
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun serialOf(handle: UserHandle): Long = userManager.getSerialNumberForUser(handle)

    /** UserHandle.hashCode() is the numeric user id; AOSP clone profiles use 999. */
    private fun numericId(handle: UserHandle): Int = handle.hashCode()

    private fun isClone(handle: UserHandle): Boolean = numericId(handle) == CLONE_USER_ID

    private fun cloneUser(): UserHandle? {
        val launcherProfiles = runCatching { launcherApps.profiles }.getOrDefault(emptyList())
        val userProfiles = runCatching { userManager.userProfiles }.getOrDefault(emptyList())
        return (launcherProfiles + userProfiles)
            .distinctBy { serialOf(it) }
            .firstOrNull { handle -> serialOf(handle) != personalSerial && isClone(handle) }
    }

    private fun log(message: String) {
        Log.i(TAG, message)
    }

    private fun describe(list: List<LauncherActivityInfo>): String =
        list.take(12).joinToString("|") { info -> info.componentName.flattenToString() }

    private fun probeInfo() {
        log("event=info personalSerial=$personalSerial")
        val launcherProfiles = runCatching { launcherApps.profiles }.getOrElse { error ->
            log("event=infoError source=LauncherApps.getProfiles error=" + error.javaClass.name)
            emptyList()
        }
        val launcherDesc = launcherProfiles.joinToString(",") { handle ->
            val uid = numericId(handle)
            "$uid/" + serialOf(handle) + "(clone=" + isClone(handle) + ")"
        }
        log("event=profiles source=LauncherApps.getProfiles count=" + launcherProfiles.size + " " + launcherDesc)

        val userProfiles = runCatching { userManager.userProfiles }.getOrElse { error ->
            log("event=infoError source=UserManager.getUserProfiles error=" + error.javaClass.name)
            emptyList()
        }
        val userDesc = userProfiles.joinToString(",") { handle ->
            val uid = numericId(handle)
            "$uid/" + serialOf(handle) + "(clone=" + isClone(handle) + ")"
        }
        log("event=profiles source=UserManager.getUserProfiles count=" + userProfiles.size + " " + userDesc)

        val clone = cloneUser()
        log("event=cloneUser serial=" + (clone?.let { serialOf(it) } ?: -1L) + " found=" + (clone != null))
        log("event=perm INTERACT_ACROSS_PROFILES=" + checkSelfPermission("android.permission.INTERACT_ACROSS_PROFILES") +
            " INTERACT_ACROSS_USERS=" + checkSelfPermission("android.permission.INTERACT_ACROSS_USERS") +
            " QUERY_ALL=" + checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") +
            " READ_PHONE=" + checkSelfPermission("android.permission.READ_PHONE_STATE"))
    }

    private fun probeActivityList(pkg: String, filter: String?) {
        val clone = cloneUser()
        if (clone == null) {
            log("event=listError reason=noCloneProfile")
            return
        }
        runCatching { launcherApps.getActivityList(filter, clone) }
            .onSuccess { list ->
                log("event=list source=clone serial=" + serialOf(clone) + " filter=" + filter +
                    " count=" + list.size + " " + describe(list))
            }
            .onFailure { error ->
                log("event=listError source=clone serial=" + serialOf(clone) + " filter=" + filter +
                    " error=" + error.javaClass.name + " message=" + error.message)
            }
        runCatching { launcherApps.getActivityList(filter, personal) }
            .onSuccess { list ->
                log("event=list source=personal serial=" + personalSerial + " filter=" + filter +
                    " count=" + list.size + " " + describe(list))
            }
            .onFailure { error ->
                log("event=listError source=personal error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeAppInfo(pkg: String) {
        val clone = cloneUser()
        if (clone == null) {
            log("event=appInfoError reason=noCloneProfile")
            return
        }
        runCatching { launcherApps.getApplicationInfo(pkg, 0, clone) }
            .onSuccess { info ->
                log("event=appInfo pkg=" + pkg + " serial=" + serialOf(clone) +
                    " label=" + info.loadLabel(packageManager) + " enabled=" + info.enabled)
            }
            .onFailure { error ->
                log("event=appInfoError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeStartMain(pkg: String, user: UserHandle?) {
        if (user == null) {
            log("event=startMainError reason=noTargetUser")
            return
        }
        val component = ComponentName(pkg, guessMain(pkg))
        runCatching { launcherApps.startMainActivity(component, user, null, null) }
            .onSuccess {
                log("event=startMainOk pkg=" + pkg + " component=" + component.flattenToString() +
                    " targetSerial=" + serialOf(user))
            }
            .onFailure { error ->
                log("event=startMainError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeStartIntent(pkg: String) {
        val component = ComponentName(pkg, guessMain(pkg))
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onSuccess { log("event=startIntentOk pkg=" + pkg + " component=" + component.flattenToString()) }
            .onFailure { error ->
                log("event=startIntentError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeStartBare(pkg: String) {
        val component = ComponentName(pkg, guessMain(pkg))
        val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onSuccess { log("event=startBareOk pkg=" + pkg + " component=" + component.flattenToString()) }
            .onFailure { error ->
                log("event=startBareError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeStartMainNoCat(pkg: String) {
        val component = ComponentName(pkg, guessMain(pkg))
        val intent = Intent(Intent.ACTION_MAIN).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onSuccess { log("event=startMainNoCatOk pkg=" + pkg + " component=" + component.flattenToString()) }
            .onFailure { error ->
                log("event=startMainNoCatError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeStartNoNewTask(pkg: String) {
        val component = ComponentName(pkg, guessMain(pkg))
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
        runCatching { startActivity(intent) }
            .onSuccess { log("event=startNoNewTaskOk pkg=" + pkg + " component=" + component.flattenToString()) }
            .onFailure { error ->
                log("event=startNoNewTaskError pkg=" + pkg + " error=" + error.javaClass.name + " message=" + error.message)
            }
    }

    private fun probeProfileType() {
        val handles = (runCatching { launcherApps.profiles }.getOrDefault(emptyList()) +
            runCatching { userManager.userProfiles }.getOrDefault(emptyList())).distinctBy { serialOf(it) }
        handles.forEach { handle ->
            val userType = if (android.os.Build.VERSION.SDK_INT >= 35) {
                runCatching { launcherApps.getLauncherUserInfo(handle)?.userType }.getOrNull()
            } else null
            log("event=profileType serial=" + serialOf(handle) + " uid=" + numericId(handle) +
                " userType=" + (userType ?: "<null>") +
                " apiLevel=" + android.os.Build.VERSION.SDK_INT)
        }
    }

    private fun probeIcon(pkg: String) {
        val clone = cloneUser()
        if (clone == null) {
            log("event=iconError reason=noCloneProfile")
            return
        }
        val list = runCatching { launcherApps.getActivityList(pkg, clone) }.getOrDefault(emptyList())
        val info = list.firstOrNull()
        if (info == null) {
            log("event=iconError reason=noActivity pkg=" + pkg)
            return
        }
        val icon = runCatching { info.getBadgedIcon(0) }.getOrNull()
        log("event=icon pkg=" + pkg + " component=" + info.componentName.flattenToString() +
            " icon=" + (icon?.intrinsicWidth ?: -1) + "x" + (icon?.intrinsicHeight ?: -1))
    }

    private fun guessMain(pkg: String): String {
        val fromIntent = runCatching {
            packageManager.getLaunchIntentForPackage(pkg)?.component?.className
        }.getOrNull()
        if (fromIntent != null) return fromIntent
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        val resolved = runCatching {
            packageManager.queryIntentActivities(query, 0).firstOrNull()?.activityInfo?.name
        }.getOrNull()
        return resolved ?: pkg
    }

    companion object {
        private const val TAG = "DuoCloneProfile"
        private const val DEFAULT_PKG = "cn.pospal.myshopv3"
        private const val CLONE_USER_ID = 999
    }
}
