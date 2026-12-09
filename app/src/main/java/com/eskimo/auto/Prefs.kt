package com.eskimo.auto

import android.content.Context
import android.content.SharedPreferences

/**
 * All user-entered settings live here, in SharedPreferences only.
 * Nothing is ever hardcoded: the main account's referral code is typed
 * in by John himself in the app's Settings, as is how many accounts one
 * run should create. The target app and the data-clear app are also
 * typed in by him (package names, e.g. travel.eskimo.esim) — the loop
 * runs on whatever package he enters, and clears the data of whatever
 * package he enters.
 *
 * There is no API key anywhere in this app: every temp-mail provider
 * is keyless (see TempMailProviders). The old tempmail.lol API-key
 * setting was removed in v1.1.0.
 */
object Prefs {
    private const val FILE = "eskimo_auto"
    private const val KEY_REFERRAL_CODE = "referral_code"
    private const val KEY_TARGET_PACKAGE = "target_package"
    private const val KEY_CLEAR_PACKAGE = "clear_package"
    private const val KEY_LOOPS_DONE = "loops_done"
    private const val KEY_LOOP_WANTED = "loop_wanted"
    private const val KEY_PROVIDER_ID = "provider_id"
    private const val KEY_ACCOUNT_COUNT = "account_count"

    /** The package the loop ran on before these boxes existed. */
    const val DEFAULT_TARGET_PACKAGE = "travel.eskimo.esim"

    /** Accounts one run creates before stopping on its own. */
    const val DEFAULT_ACCOUNT_COUNT = 5

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getReferralCode(context: Context): String =
        prefs(context).getString(KEY_REFERRAL_CODE, "") ?: ""

    fun setReferralCode(context: Context, value: String) {
        prefs(context).edit().putString(KEY_REFERRAL_CODE, value.trim()).apply()
    }

    /** Temp-mail provider the loop tries first (falls back automatically). */
    fun getProviderId(context: Context): String =
        prefs(context).getString(KEY_PROVIDER_ID, TempMailProviders.DEFAULT_ID)
            ?.trim()?.takeIf { it.isNotBlank() } ?: TempMailProviders.DEFAULT_ID

    fun setProviderId(context: Context, value: String) {
        val v = value.trim().ifBlank { TempMailProviders.DEFAULT_ID }
        prefs(context).edit().putString(KEY_PROVIDER_ID, v).apply()
    }

    /**
     * How many accounts one run creates before stopping by itself.
     * 0 (or less) means no limit — loop until Stop is pressed.
     */
    fun getAccountCount(context: Context): Int =
        prefs(context).getInt(KEY_ACCOUNT_COUNT, DEFAULT_ACCOUNT_COUNT)

    fun setAccountCount(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_ACCOUNT_COUNT, value.coerceAtLeast(0)).apply()
    }

    /** Package name of the app the loop runs on (opens + automates). */
    fun getTargetPackage(context: Context): String =
        prefs(context).getString(KEY_TARGET_PACKAGE, DEFAULT_TARGET_PACKAGE)?.trim()
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_TARGET_PACKAGE

    fun setTargetPackage(context: Context, value: String) {
        val v = value.trim().ifBlank { DEFAULT_TARGET_PACKAGE }
        prefs(context).edit().putString(KEY_TARGET_PACKAGE, v).apply()
    }

    /** Package name of the app whose data is cleared between loops. */
    fun getClearPackage(context: Context): String =
        prefs(context).getString(KEY_CLEAR_PACKAGE, DEFAULT_TARGET_PACKAGE)?.trim()
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_TARGET_PACKAGE

    fun setClearPackage(context: Context, value: String) {
        val v = value.trim().ifBlank { DEFAULT_TARGET_PACKAGE }
        prefs(context).edit().putString(KEY_CLEAR_PACKAGE, v).apply()
    }

    fun getLoopsDone(context: Context): Int =
        prefs(context).getInt(KEY_LOOPS_DONE, 0)

    fun setLoopsDone(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_LOOPS_DONE, value).apply()
    }

    /** True while the user wants the loop running (set by Start, cleared by Stop). */
    fun isLoopWanted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOOP_WANTED, false)

    fun setLoopWanted(context: Context, wanted: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOOP_WANTED, wanted).apply()
    }
}
