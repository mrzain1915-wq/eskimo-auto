package com.eskimo.auto

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Accessibility automation for the signup loop.
 *
 * The app it automates is NOT hardcoded: the target package name comes
 * from Settings (default travel.eskimo.esim). The user enables the
 * service once in Settings > Accessibility > Eskimo Auto.
 *
 * What one loop does:
 *   1. Create a fresh temp-mail inbox (keyless provider — Guerrilla Mail
 *      by default; see TempMailProviders — with automatic fallback to
 *      the next provider when creation fails).
 *   2. Open the target app, type the temp address into the email field.
 *   3. Type the main account's referral code into the referral field,
 *      so the referral counts to the main account.
 *   4. Submit, wait for the verification-code screen.
 *   5. Read the code from the temp inbox and type it in.
 *   6. Wait for the success screen (account created, trial + eSIM).
 *   7. Wipe the clear-data app's data via root (`pm clear`) and repeat,
 *      until the account-count target is reached (default 5 per run).
 *
 * IMPORTANT: the loop NEVER deletes the account. Eskimo
 * permanently bars a phone from signing up again with a referral/gift
 * code after its account is deleted — deleting would kill the loop.
 * The only reset between loops is root `pm clear`. There is no masker
 * step: no device identifier is read, compared or changed, and no other
 * app is launched for masking.
 *
 * The exact signup screens are NOT known yet (no screenshots
 * were available when this was built). All matching is by visible text
 * (case-insensitive "contains"), with generous waits and retries.
 * If a screen does not match, the loop STOPS safely, logs the visible
 * texts of that screen, and waits for the user — it never taps blindly.
 */
class EskimoAutoService : AccessibilityService() {

    companion object {
        /** Fallback if Settings has no target package saved yet. */
        const val DEFAULT_PACKAGE = "travel.eskimo.esim"

        private const val STEP_TIMEOUT_EMAIL_SCREEN_MS = 60_000L
        private const val STEP_TIMEOUT_CODE_SCREEN_MS = 60_000L
        private const val STEP_TIMEOUT_SUCCESS_MS = 60_000L
        private const val CODE_WAIT_MS = 120_000L
        private const val POLL_INTERVAL_MS = 500L
        private const val ACTION_DELAY_MS = 1_000L
    }

    /** Package name of the app the loop opens and automates (from Settings). */
    private fun targetPackage(): String = Prefs.getTargetPackage(applicationContext)

    /** Package name of the app whose data is cleared between loops (from Settings). */
    private fun clearPackage(): String = Prefs.getClearPackage(applicationContext)

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loopJob: kotlinx.coroutines.Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** Multi-provider temp mail with automatic fallback (see TempMailRouter). */
    private val tempMailRouter = TempMailRouter()

    /** Provider the next loop tries first; rotates on OTP timeout. */
    private var preferredProviderId: String = TempMailProviders.DEFAULT_ID

    /** Outcome of one loop iteration. */
    private sealed interface LoopResult {
        /** Account created — count it and continue. */
        object Done : LoopResult

        /** Stop the whole run. */
        object Stop : LoopResult

        /** No code from this provider — clear data and retry with the next provider. */
        object RetryNextProvider : LoopResult
    }

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                LoopState.ACTION_START_LOOP -> startLoop()
                LoopState.ACTION_STOP_LOOP -> stopLoop("Stopped by user.")
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppLog.init(applicationContext)
        LoopState.setServiceConnected(true)
        ContextCompat.registerReceiver(
            this,
            commandReceiver,
            IntentFilter().apply {
                addAction(LoopState.ACTION_START_LOOP)
                addAction(LoopState.ACTION_STOP_LOOP)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        AppLog.i("Eskimo Auto service connected. Accessibility is ON.")
        if (Prefs.isLoopWanted(applicationContext)) {
            AppLog.i("Loop was wanted — resuming.")
            startLoop()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // The loop polls rootInActiveWindow directly; events are only used
        // to know the target app is alive and in the foreground. Nothing to do here.
    }

    override fun onInterrupt() {
        AppLog.e("Accessibility service interrupted.")
        stopLoop("Service interrupted.")
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(commandReceiver)
        } catch (_: Exception) {
        }
        loopJob?.cancel()
        releaseWakeLock()
        LoopState.setServiceConnected(false)
        LoopState.setRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Loop control
    // ------------------------------------------------------------------

    private fun startLoop() {
        if (loopJob?.isActive == true) {
            AppLog.i("Loop is already running.")
            return
        }
        Prefs.setLoopWanted(applicationContext, true)
        loopJob = serviceScope.launch {
            LoopState.setRunning(true)
            acquireWakeLock()
            try {
                if (!preflight()) {
                    Prefs.setLoopWanted(applicationContext, false)
                    return@launch
                }
                val target = Prefs.getAccountCount(applicationContext)
                preferredProviderId = Prefs.getProviderId(applicationContext)
                LoopState.resetRun(target)
                AppLog.i(
                    if (target > 0) "Run target: $target accounts. Starting with ${TempMailProviders.byId(preferredProviderId).displayName}."
                    else "Run target: unlimited — looping until Stop is pressed.",
                )
                AppLog.i("Loop started. Leave the phone alone — it runs by itself.")
                while (isActive && Prefs.isLoopWanted(applicationContext)) {
                    if (target > 0 && LoopState.status.value.runAccounts >= target) {
                        AppLog.i("Target reached: $target accounts created. Stopping.")
                        Prefs.setLoopWanted(applicationContext, false)
                        break
                    }
                    when (runOneLoop()) {
                        LoopResult.Done -> {
                            val done = Prefs.getLoopsDone(applicationContext) + 1
                            Prefs.setLoopsDone(applicationContext, done)
                            LoopState.incrementLoops()
                            LoopState.incrementRunAccounts()
                            LoopState.setStep("Loop $done done — resting 2s")
                            AppLog.i("Loop $done done. Referral counted, account created.")
                            delay(2_000L)
                        }
                        LoopResult.RetryNextProvider -> {
                            // The signup never got its code, so nothing was
                            // verified: wipe and retry the loop with the
                            // next provider instead of stopping the run.
                            if (!finishLoop()) {
                                AppLog.e("Loop stopped: could not clear data before retrying.")
                                Prefs.setLoopWanted(applicationContext, false)
                                break
                            }
                            delay(2_000L)
                        }
                        LoopResult.Stop -> {
                            AppLog.e("Loop stopped: a step failed. See the log above.")
                            Prefs.setLoopWanted(applicationContext, false)
                            break
                        }
                    }
                }
            } finally {
                releaseWakeLock()
                LoopState.setRunning(false)
                LoopState.setStep("Idle")
            }
        }
    }

    private fun stopLoop(reason: String) {
        Prefs.setLoopWanted(applicationContext, false)
        loopJob?.cancel()
        loopJob = null
        LoopState.setRunning(false)
        LoopState.setStep("Idle")
        AppLog.i(reason)
    }

    private suspend fun preflight(): Boolean {
        LoopState.setStep("Checking root, settings, target app…")
        if (!RootHelper.hasRoot()) {
            AppLog.e("No root access (su failed). The loop needs root to clear app data between loops. Stopped.")
            return false
        }
        AppLog.i("Root OK.")
        if (Prefs.getReferralCode(applicationContext).isBlank()) {
            AppLog.e("Referral code is empty. Enter your main account's referral code in Settings first. Stopped.")
            return false
        }
        val launch = packageManager.getLaunchIntentForPackage(targetPackage())
        if (launch == null) {
            AppLog.e("Target app (${targetPackage()}) is not installed. Install it first, or fix the package name in Settings. Stopped.")
            return false
        }
        return true
    }

    // ------------------------------------------------------------------
    // One loop iteration
    // ------------------------------------------------------------------

    /** Runs one loop iteration. */
    private suspend fun runOneLoop(): LoopResult {
        // 1. Fresh temp inbox (automatic provider fallback).
        LoopState.setStep("Creating temp inbox…")
        val activeInbox = try {
            withContext(Dispatchers.IO) {
                tempMailRouter.createInbox(preferredProviderId)
            }
        } catch (e: Exception) {
            AppLog.e("Could not create a temp inbox with any provider: ${e.message}")
            return LoopResult.Stop
        }
        val provider = activeInbox.provider
        val inbox = activeInbox.inbox
        LoopState.setCurrentProvider(provider.displayName)

        // 2. Open the target app.
        LoopState.setStep("Opening ${targetPackage()}…")
        val launch = packageManager.getLaunchIntentForPackage(targetPackage())
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launch == null) {
            AppLog.e("Target app is no longer installed. Stopped.")
            return LoopResult.Stop
        }
        startActivity(launch)
        delay(2_000L)

        // 3. Wait for the email screen, then type the address.
        LoopState.setStep("Waiting for email screen…")
        val emailNode = waitForNode(STEP_TIMEOUT_EMAIL_SCREEN_MS) { root ->
            findEditable(root, listOf("email", "e-mail"))
        }
        if (emailNode == null) {
            logScreenDump("email screen")
            return LoopResult.Stop
        }
        LoopState.setStep("Entering email…")
        if (!setText(emailNode, inbox.address)) {
            AppLog.e("Could not type the email address. Stopped.")
            return LoopResult.Stop
        }
        delay(ACTION_DELAY_MS)

        // 4. Referral field (may be on this screen or a later one).
        fillReferralIfPresent()

        // 5. Submit.
        LoopState.setStep("Submitting…")
        val submit = findClickableNow(
            listOf("continue", "next", "sign up", "signup", "get started", "create account", "let's go", "lets go"),
        )
        if (submit == null) {
            AppLog.e("No Continue/Next button found after the email field.")
            logScreenDump("submit step")
            return LoopResult.Stop
        }
        click(submit)
        delay(1_500L)
        fillReferralIfPresent()

        // 6. Wait for the verification-code screen (or an early success).
        LoopState.setStep("Waiting for verification screen…")
        val codeScreen = waitFor(STEP_TIMEOUT_CODE_SCREEN_MS) { texts ->
            isCodeScreen(texts) || isSuccessScreen(texts)
        }
        if (!codeScreen) {
            logScreenDump("verification screen")
            return LoopResult.Stop
        }
        if (isSuccessScreen(dumpTexts())) {
            AppLog.i("Reached a success screen without a code step.")
            return if (finishLoop()) LoopResult.Done else LoopResult.Stop
        }

        // 7. Read the code from the temp inbox.
        LoopState.setStep("Waiting for the code email…")
        val code = withContext(Dispatchers.IO) {
            provider.waitForCode(inbox.token, CODE_WAIT_MS)
        }
        if (code.isNullOrBlank()) {
            AppLog.e(
                "No verification code arrived within ${CODE_WAIT_MS / 1000}s " +
                    "from ${provider.displayName}.",
            )
            // The code never arrived, so nothing was verified: switch to
            // the next provider and retry the loop instead of stopping.
            val nextId = TempMailProviders.nextIdAfter(provider.id)
            if (nextId != null) {
                preferredProviderId = nextId
                AppLog.i(
                    "Switching to ${TempMailProviders.byId(nextId).displayName} " +
                        "for the next loop.",
                )
                return LoopResult.RetryNextProvider
            }
            AppLog.e("No other temp-mail provider to try. Stopped.")
            return LoopResult.Stop
        }
        AppLog.i("Code received, entering it…")

        // 8. Type the code and submit.
        LoopState.setStep("Entering code…")
        val codeNode = findEditableNow(listOf("code", "verification", "otp", "confirm"))
            ?: findEditableNow(emptyList())
        if (codeNode == null) {
            AppLog.e("No code field found on the verification screen.")
            logScreenDump("code entry")
            return LoopResult.Stop
        }
        if (!setText(codeNode, code)) {
            AppLog.e("Could not type the verification code. Stopped.")
            return LoopResult.Stop
        }
        delay(ACTION_DELAY_MS)
        val verify = findClickableNow(
            listOf("verify", "confirm", "continue", "next", "submit", "done"),
        )
        if (verify != null) click(verify)
        delay(1_500L)

        // 9. Wait for success.
        LoopState.setStep("Waiting for success…")
        val success = waitFor(STEP_TIMEOUT_SUCCESS_MS) { texts -> isSuccessScreen(texts) }
        if (!success) {
            AppLog.e("Could not confirm the account was created. Check Eskimo manually — the account may still exist. Stopped to stay safe.")
            logScreenDump("success check")
            return LoopResult.Stop
        }
        AppLog.i("Success screen reached — account created.")
        return if (finishLoop()) LoopResult.Done else LoopResult.Stop
    }

    /** Wipes the clear-data app's data so the next loop starts fresh. Never deletes the account. */
    private suspend fun finishLoop(): Boolean {
        LoopState.setStep("Clearing ${clearPackage()} data for the next loop…")
        val cleared = RootHelper.clearAppData(clearPackage())
        if (!cleared) {
            AppLog.e("Could not clear ${clearPackage()} data (pm clear failed). Stopping so the next loop does not run on a dirty state.")
            return false
        }
        AppLog.i("${clearPackage()} data cleared. Next loop will start fresh.")
        return true
    }

    private fun fillReferralIfPresent() {
        val node = findEditableNow(listOf("referral", "refer", "invite code", "promo code", "referral code"))
        if (node != null) {
            val code = Prefs.getReferralCode(applicationContext)
            if (setText(node, code)) {
                AppLog.i("Referral code entered.")
            } else {
                AppLog.e("Found the referral field but could not type into it.")
            }
        }
    }

    // ------------------------------------------------------------------
    // Screen matching helpers (visible text only — no view IDs guessed)
    // ------------------------------------------------------------------

    private fun dumpTexts(): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = ArrayList<String>()
        collectTexts(root, out)
        return out
    }

    private fun collectTexts(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it.trim()) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it.trim()) }
        @Suppress("DEPRECATION")
        try {
            node.hintText?.toString()?.takeIf { it.isNotBlank() }?.let { out.add("hint: ${it.trim()}") }
        } catch (_: Exception) {
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectTexts(it, out) }
        }
    }

    private fun logScreenDump(what: String) {
        val texts = dumpTexts().take(40)
        AppLog.e("Timed out waiting for the $what. Visible texts on screen:")
        if (texts.isEmpty()) {
            AppLog.e("  (no text found — the screen may still be loading, or Eskimo is not in the foreground)")
        } else {
            texts.forEach { AppLog.e("  • $it") }
        }
        AppLog.e("If this keeps happening, send this log — the signup screens need to be matched to it.")
    }

    private fun isCodeScreen(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return joined.contains("verif") || joined.contains("otp") ||
            (joined.contains("code") && joined.contains("enter"))
    }

    private fun isSuccessScreen(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return listOf(
            "welcome", "dashboard", "your esim", "esim activated",
            "trial activated", "congratulations", "500 mb", "you're in",
            "account created",
        ).any { joined.contains(it) }
    }

    /** Waits until [predicate] is true for the live screen texts, or times out. */
    private suspend fun waitFor(timeoutMs: Long, predicate: (List<String>) -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate(dumpTexts())) return true
            delay(POLL_INTERVAL_MS)
        }
        return false
    }

    /** Waits until [finder] returns a node from the live screen, or times out. */
    private suspend fun waitForNode(
        timeoutMs: Long,
        finder: (AccessibilityNodeInfo) -> AccessibilityNodeInfo?,
    ): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val root = rootInActiveWindow
            if (root != null) {
                val found = finder(root)
                if (found != null) return found
            }
            delay(POLL_INTERVAL_MS)
        }
        return null
    }

    private fun findEditableNow(keywords: List<String>): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return findEditable(root, keywords)
    }

    private fun findClickableNow(keywords: List<String>): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return findClickable(root, keywords)
    }

    /** Best editable field whose hint/label matches one of [keywords] (or any editable if empty). */
    private fun findEditable(root: AccessibilityNodeInfo, keywords: List<String>): AccessibilityNodeInfo? {
        val editables = ArrayList<AccessibilityNodeInfo>()
        collectEditables(root, editables)
        if (editables.isEmpty()) return null
        if (keywords.isEmpty()) return editables.firstOrNull()
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        for (node in editables) {
            var score = 0
            val hint = node.hintText?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val context = contextText(node).lowercase()
            for (keyword in keywords) {
                val kw = keyword.lowercase()
                if (hint.contains(kw)) score += 3
                if (text.contains(kw)) score += 2
                if (context.contains(kw)) score += 1
            }
            if (score > bestScore) {
                bestScore = score
                best = node
            }
        }
        return best
    }

    /** Text of the node's parent and siblings — labels usually live next to the field. */
    private fun contextText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        val parent = node.parent ?: return ""
        for (i in 0 until parent.childCount) {
            val sibling = parent.getChild(i) ?: continue
            sibling.text?.toString()?.let { sb.append(it).append(' ') }
            sibling.contentDescription?.toString()?.let { sb.append(it).append(' ') }
        }
        parent.text?.toString()?.let { sb.append(it).append(' ') }
        return sb.toString()
    }

    private fun collectEditables(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectEditables(it, out) }
        }
    }

    /** Clickable node whose text/content-description contains one of [keywords]. */
    private fun findClickable(root: AccessibilityNodeInfo, keywords: List<String>): AccessibilityNodeInfo? {
        val clickables = ArrayList<AccessibilityNodeInfo>()
        collectClickables(root, clickables)
        for (node in clickables) {
            val label = (node.text?.toString().orEmpty() + " " +
                node.contentDescription?.toString().orEmpty()).lowercase()
            if (keywords.any { label.contains(it.lowercase()) }) return node
        }
        return null
    }

    private fun collectClickables(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isClickable) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectClickables(it, out) }
        }
    }

    private fun setText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                value,
            )
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        // Fallback: focus + paste from the clipboard.
        return try {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("eskimo-auto", value))
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        }
    }

    private fun click(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }
        return false
    }

    // ------------------------------------------------------------------
    // Wake lock
    // ------------------------------------------------------------------

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EskimoAuto::loop").apply {
                // 30-minute cap per acquire; re-acquired each loop start.
                acquire(30L * 60L * 1000L)
            }
        } catch (e: Exception) {
            AppLog.e("Could not acquire wake lock: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }
}
