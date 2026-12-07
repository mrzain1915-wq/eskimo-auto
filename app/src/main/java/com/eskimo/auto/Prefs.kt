package com.eskimo.auto

import android.content.Context
import android.content.SharedPreferences

/**
 * All user-entered settings live here, in SharedPreferences only.
 * Nothing is ever hardcoded: the TempMail API key and the main account's
 * referral code are typed in by John himself in the app's Settings.
 */
object Prefs {
    private const val FILE = "eskimo_auto"
    private const val KEY_API_KEY = "tempmail_api_key"
    private const val KEY_REFERRAL_CODE = "referral_code"
    private const val KEY_LOOPS_DONE = "loops_done"
    private const val KEY_LOOP_WANTED = "loop_wanted"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getApiKey(context: Context): String =
        prefs(context).getString(KEY_API_KEY, "") ?: ""

    fun setApiKey(context: Context, value: String) {
        prefs(context).edit().putString(KEY_API_KEY, value.trim()).apply()
    }

    fun getReferralCode(context: Context): String =
        prefs(context).getString(KEY_REFERRAL_CODE, "") ?: ""

    fun setReferralCode(context: Context, value: String) {
        prefs(context).edit().putString(KEY_REFERRAL_CODE, value.trim()).apply()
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
