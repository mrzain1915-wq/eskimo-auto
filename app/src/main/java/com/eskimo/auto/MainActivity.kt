package com.eskimo.auto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Eskimo Auto — main screen.
 *
 * Big Start/Stop button, setup checklist, Settings (TempMail API key +
 * main account referral code, typed in by the user), a "Test TempMail"
 * button, and the live scrolling log.
 *
 * The loop itself runs in EskimoAutoService (Accessibility). This screen
 * only starts/stops it (via broadcast) and shows what it is doing.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the screen on while the user watches the loop run.
        // (android:keepScreenOn is a View attribute, not valid on <activity>.)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        AppLog.init(applicationContext)
        setContent {
            MaterialTheme {
                EskimoAutoScreen()
            }
        }
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getInt(
        context.contentResolver,
        Settings.Secure.ACCESSIBILITY_ENABLED,
        0,
    ) == 1
    if (!enabled) return false
    val services = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false
    val serviceId = "${context.packageName}/${EskimoAutoService::class.java.name}"
    return services.split(":").any { it == serviceId }
}

private fun isPackageInstalled(context: Context, packageName: String): Boolean =
    context.packageManager.getLaunchIntentForPackage(packageName) != null

private fun sendLoopCommand(context: Context, action: String) {
    context.sendBroadcast(Intent(action).setPackage(context.packageName))
}

@Composable
fun EskimoAutoScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by LoopState.status.collectAsState()
    val logLines by AppLog.lines.collectAsState()

    var apiKey by remember { mutableStateOf(Prefs.getApiKey(context)) }
    var referralCode by remember { mutableStateOf(Prefs.getReferralCode(context)) }
    var targetPackage by remember { mutableStateOf(Prefs.getTargetPackage(context)) }
    var clearPackage by remember { mutableStateOf(Prefs.getClearPackage(context)) }
    var accessibilityOn by remember { mutableStateOf(false) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var targetInstalled by remember { mutableStateOf(false) }
    var testingMail by remember { mutableStateOf(false) }

    fun refreshChecks() {
        accessibilityOn = isAccessibilityEnabled(context)
        targetInstalled = isPackageInstalled(context, targetPackage.trim().ifBlank { Prefs.DEFAULT_TARGET_PACKAGE })
        scope.launch {
            rootOk = withContext(Dispatchers.IO) { RootHelper.hasRoot() }
        }
    }

    LaunchedEffect(Unit) { refreshChecks() }

    val listState = rememberLazyListState()
    LaunchedEffect(logLines.size) {
        if (logLines.isNotEmpty()) {
            listState.animateScrollToItem(logLines.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Eskimo Auto",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Starts the Eskimo signup loop and leaves it running: " +
                "new temp-mail account + your referral code each round. " +
                "You only press Start.",
            fontSize = 14.sp,
            color = Color.DarkGray,
        )

        // Status card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (status.running) Color(0xFFE8F5E9) else Color(0xFFF5F5F5),
            ),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = if (status.running) "● RUNNING" else "○ STOPPED",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Text(text = "Step: ${status.currentStep}")
                Text(text = "Loops completed: ${status.loopsDone}")
                Text(
                    text = if (status.serviceConnected) "Accessibility service: connected"
                    else "Accessibility service: NOT connected",
                )
            }
        }

        // Start / Stop
        Button(
            onClick = {
                if (status.running) {
                    sendLoopCommand(context, LoopState.ACTION_STOP_LOOP)
                } else {
                    refreshChecks()
                    if (!isAccessibilityEnabled(context)) {
                        AppLog.e("Turn ON the Accessibility service first (checklist below).")
                    } else {
                        sendLoopCommand(context, LoopState.ACTION_START_LOOP)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (status.running) Color(0xFFE53935) else Color(0xFF2E9E5B),
            ),
        ) {
            Text(
                text = if (status.running) "STOP LOOP" else "START LOOP",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Checklist
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(text = "Setup checklist", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                CheckRow(
                    label = "Accessibility service ON",
                    ok = accessibilityOn,
                    actionLabel = "Open settings",
                    onAction = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                )
                CheckRow(
                    label = "Root available (su works)",
                    ok = rootOk == true,
                    actionLabel = "Re-check",
                    onAction = { refreshChecks() },
                )
                CheckRow(
                    label = "TempMail API key saved",
                    ok = apiKey.isNotBlank(),
                    actionLabel = null,
                    onAction = {},
                )
                CheckRow(
                    label = "Referral code saved",
                    ok = referralCode.isNotBlank(),
                    actionLabel = null,
                    onAction = {},
                )
                CheckRow(
                    label = "Target app installed ($targetPackage)",
                    ok = targetInstalled,
                    actionLabel = null,
                    onAction = {},
                )
                if (rootOk == false) {
                    Text(
                        text = "Root check failed — the loop needs root to clear app data between loops.",
                        color = Color(0xFFE53935),
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // Settings
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(text = "Settings", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("TempMail.lol API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = referralCode,
                    onValueChange = { referralCode = it },
                    label = { Text("Your main account referral code") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = targetPackage,
                    onValueChange = { targetPackage = it },
                    label = { Text("App package to run (target)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = clearPackage,
                    onValueChange = { clearPackage = it },
                    label = { Text("App package whose data is cleared each loop") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        Prefs.setApiKey(context, apiKey)
                        Prefs.setReferralCode(context, referralCode)
                        Prefs.setTargetPackage(context, targetPackage)
                        Prefs.setClearPackage(context, clearPackage)
                        refreshChecks()
                        AppLog.i("Settings saved.")
                    }) {
                        Text("Save settings")
                    }
                    OutlinedButton(
                        onClick = {
                            val pkg = targetPackage.trim().ifBlank { Prefs.DEFAULT_TARGET_PACKAGE }
                            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                            if (launch != null) {
                                context.startActivity(launch)
                                AppLog.i("Opened $pkg.")
                            } else {
                                AppLog.e("$pkg is not installed.")
                            }
                        },
                    ) {
                        Text("Open target app")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            testingMail = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        TempMailClient().createInbox(apiKey.trim())
                                    }
                                }
                                testingMail = false
                                result.onSuccess { inbox ->
                                    AppLog.i("TempMail test OK — inbox created: ${inbox.address}")
                                }.onFailure { e ->
                                    AppLog.e("TempMail test failed: ${e.message}")
                                }
                            }
                        },
                        enabled = !testingMail && apiKey.isNotBlank(),
                    ) {
                        Text(if (testingMail) "Testing…" else "Test TempMail")
                    }
                }
                Text(
                    text = "The API key is stored only on this phone, in the app's own settings. It is never sent anywhere except to api.tempmail.lol.",
                    fontSize = 12.sp,
                    color = Color.DarkGray,
                )
            }
        }

        // Warning
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
        ) {
            Text(
                text = "Note: the loop only clears the clear-data app's data between rounds. " +
                    "It never deletes the account — deleting an Eskimo account " +
                    "permanently bars that phone from signing up again with a " +
                    "referral code. If the target app changes its signup screens, the " +
                    "loop stops safely and the log shows what it saw.",
                fontSize = 13.sp,
                modifier = Modifier.padding(12.dp),
            )
        }

        // Log
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = "Log", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText("eskimo-auto-log", logLines.joinToString("\n")),
                    )
                    AppLog.i("Log copied to clipboard.")
                }) {
                    Text("Copy")
                }
                OutlinedButton(onClick = { AppLog.clear() }) {
                    Text("Clear")
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.height(320.dp)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                ) {
                    items(logLines) { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
        Text(
            text = "Log file: ${AppLog.logFilePath() ?: "not ready yet"}",
            fontSize = 11.sp,
            color = Color.DarkGray,
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun CheckRow(
    label: String,
    ok: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = (if (ok) "✓ " else "✗ ") + label)
        if (actionLabel != null) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
