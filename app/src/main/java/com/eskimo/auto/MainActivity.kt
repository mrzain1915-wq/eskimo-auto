package com.eskimo.auto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Eskimo Auto — main screen (v1.1.0).
 *
 * Easy by design: one screen, one big Start/Stop button, sensible
 * defaults (Guerrilla Mail, travel.eskimo.esim, 5 accounts per run).
 * The referral code is the one thing John enters once, in Settings —
 * everything else is tucked away there too.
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
            MaterialTheme(colorScheme = EskimoAutoColors) {
                EskimoAutoScreen()
            }
        }
    }
}

/** John's Telegram channel — shown as a Join card on the main screen. */
private const val TELEGRAM_CHANNEL_URL = "https://t.me/wolfesim"

/** Dark professional theme: near-black background, dark cards, green accent. */
private val EskimoAutoColors = darkColorScheme(
    primary = Color(0xFF3FB950),
    secondary = Color(0xFF58A6FF),
    background = Color(0xFF0D1117),
    surface = Color(0xFF161B22),
    surfaceVariant = Color(0xFF21262D),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3),
    onPrimary = Color(0xFF0D1117),
    error = Color(0xFFF85149),
    outline = Color(0xFF30363D),
)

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EskimoAutoScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by LoopState.status.collectAsState()
    val logLines by AppLog.lines.collectAsState()

    var referralCode by remember { mutableStateOf(Prefs.getReferralCode(context)) }
    var targetPackage by remember { mutableStateOf(Prefs.getTargetPackage(context)) }
    var clearPackage by remember { mutableStateOf(Prefs.getClearPackage(context)) }
    var providerId by remember { mutableStateOf(Prefs.getProviderId(context)) }
    var accountCount by remember {
        mutableStateOf(Prefs.getAccountCount(context).toString())
    }
    var settingsOpen by remember { mutableStateOf(false) }
    var providerMenuOpen by remember { mutableStateOf(false) }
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

    val target = status.targetAccounts
    val counterText = if (target > 0) {
        "${status.runAccounts} / $target"
    } else {
        "${status.runAccounts}"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Eskimo Auto",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "v1.1.0",
                fontSize = 13.sp,
                color = Color(0xFF8B949E),
            )
        }
        Text(
            text = "Creates Eskimo accounts with your referral code — " +
                "fresh temp-mail each round. You only press Start.",
            fontSize = 14.sp,
            color = Color(0xFF8B949E),
        )

        // Telegram channel — John's own channel (replaces AutoTask's popup).
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1F6FEB)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Join our Telegram channel",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White,
                    )
                    Text(
                        text = "Updates, tips and new versions — t.me/wolfesim",
                        fontSize = 13.sp,
                        color = Color(0xFFD6E4FF),
                    )
                }
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_CHANNEL_URL)),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF1F6FEB),
                    ),
                ) {
                    Text("Join", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Status card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF161B22)),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (status.running) "●" else "○",
                        color = if (status.running) Color(0xFF3FB950) else Color(0xFF8B949E),
                        fontSize = 18.sp,
                    )
                    Text(
                        text = if (status.running) "  RUNNING" else "  IDLE",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Accounts created",
                    fontSize = 13.sp,
                    color = Color(0xFF8B949E),
                )
                Text(
                    text = counterText,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "Step: ${status.currentStep}", fontSize = 14.sp)
                Text(
                    text = "Temp mail: ${status.currentProvider.ifBlank { "—" }}",
                    fontSize = 14.sp,
                    color = Color(0xFF8B949E),
                )
                Text(
                    text = "Referral: ${referralCode.ifBlank { "not set — add it in Settings" }}",
                    fontSize = 14.sp,
                    color = Color(0xFF8B949E),
                )
                Text(
                    text = if (status.serviceConnected) "Accessibility service: connected"
                    else "Accessibility service: NOT connected",
                    fontSize = 14.sp,
                    color = if (status.serviceConnected) Color(0xFF3FB950) else Color(0xFFF85149),
                )
            }
        }

        // Start / Stop — the one big button.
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
                .height(64.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (status.running) Color(0xFFDA3633) else Color(0xFF2E9E5B),
                contentColor = Color.White,
            ),
        ) {
            Text(
                text = if (status.running) "STOP" else "START",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Checklist
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(text = "Ready to run", fontWeight = FontWeight.Bold, fontSize = 16.sp)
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
                    label = "Referral code saved",
                    ok = referralCode.isNotBlank(),
                    actionLabel = null,
                    onAction = {},
                )
                CheckRow(
                    label = "Eskimo installed",
                    ok = targetInstalled,
                    actionLabel = null,
                    onAction = {},
                )
                if (rootOk == false) {
                    Text(
                        text = "Root check failed — the loop needs root to clear app data between loops.",
                        color = Color(0xFFF85149),
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // Settings — tucked away behind one tap.
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "Settings", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    OutlinedButton(onClick = { settingsOpen = !settingsOpen }) {
                        Text(if (settingsOpen) "Hide" else "Show")
                    }
                }
                if (settingsOpen) {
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
                        value = accountCount,
                        onValueChange = { accountCount = it.filter { c -> c.isDigit() } },
                        label = { Text("Accounts per run (0 = unlimited)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ExposedDropdownMenuBox(
                        expanded = providerMenuOpen,
                        onExpandedChange = { providerMenuOpen = it },
                    ) {
                        TextField(
                            value = TempMailProviders.byId(providerId).displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Temp-mail provider") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuOpen)
                            },
                            colors = ExposedDropdownMenuDefaults.textFieldColors(),
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = providerMenuOpen,
                            onDismissRequest = { providerMenuOpen = false },
                        ) {
                            // A plain for loop (not forEach): the content lambda of
                            // ExposedDropdownMenu is @Composable, but a forEach
                            // lambda is not — calling DropdownMenuItem inside it
                            // fails with "@Composable invocations can only happen
                            // from the context of a @Composable function".
                            for (provider in TempMailProviders.all) {
                                DropdownMenuItem(
                                    text = { Text(provider.displayName) },
                                    onClick = {
                                        providerId = provider.id
                                        providerMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        text = "Guerrilla Mail is the provider for now — other temp-mail " +
                            "services were checked and none offers a keyless API yet. " +
                            "If one fails, the loop automatically tries the next.",
                        fontSize = 12.sp,
                        color = Color(0xFF8B949E),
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
                            Prefs.setReferralCode(context, referralCode)
                            Prefs.setTargetPackage(context, targetPackage)
                            Prefs.setClearPackage(context, clearPackage)
                            Prefs.setProviderId(context, providerId)
                            Prefs.setAccountCount(
                                context,
                                accountCount.toIntOrNull() ?: Prefs.DEFAULT_ACCOUNT_COUNT,
                            )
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
                                            TempMailRouter().createInbox(providerId)
                                        }
                                    }
                                    testingMail = false
                                    result.onSuccess { active ->
                                        AppLog.i(
                                            "TempMail test OK — ${active.provider.displayName}: " +
                                                active.inbox.address,
                                        )
                                    }.onFailure { e ->
                                        AppLog.e("TempMail test failed: ${e.message}")
                                    }
                                }
                            },
                            enabled = !testingMail,
                        ) {
                            Text(if (testingMail) "Testing…" else "Test TempMail")
                        }
                    }
                }
            }
        }

        // Warning
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF2D1F0E)),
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
            verticalAlignment = Alignment.CenterVertically,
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
            color = Color(0xFF8B949E),
        )
        Text(
            text = "Eskimo Auto v1.1.0 — no account, no key, no masking. " +
                "Only clears app data between loops.",
            fontSize = 11.sp,
            color = Color(0xFF8B949E),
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
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = (if (ok) "✓ " else "✗ ") + label)
        if (actionLabel != null) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
