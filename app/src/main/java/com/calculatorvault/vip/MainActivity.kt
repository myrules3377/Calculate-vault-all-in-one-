package com.calculatorvault.vip

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Void = Color(0xFF000000)
private val Card = Color(0xFF0D0D12)
private val Raised = Color(0xFF171720)
private val Gold = Color(0xFFFFD700)
private val Cyan = Color(0xFF00E5FF)
private val Muted = Color(0xFF9A9AA8)
private val Hairline = Color(0x22FFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { VaultApp() }
    }
}

internal enum class Page(val heading: String) {
    CALCULATOR("Calculator"), PIN("Private Access"), HOME("Vault Dashboard"),
    PHOTOS("Photo Vault"), VIDEOS("Video Vault"), APPS("Apps Lock"),
    FILES("Documents"), SECURITY("Security Center"), RECOVERY("Recovery"), SETTINGS("Settings")
}

private data class Feature(val name: String, val caption: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val page: Page)

@Composable
private fun VaultApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialStore = remember { PinCredentialStore(context) }
    var page by rememberSaveable { mutableStateOf(Page.CALCULATOR) }
    var pickerInProgress by rememberSaveable { mutableStateOf(false) }
    val navigation = rememberSaveable(saver = listSaver<VaultNavigationHistory, String>(
        save = { history -> history.snapshot().map { it.name } },
        restore = { saved -> VaultNavigationHistory(saved.mapNotNull { runCatching { Page.valueOf(it) }.getOrNull() }) }
    )) { VaultNavigationHistory() }
    val hostActivity = remember(context) { findHostActivity(context) }
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var pinStage by remember { mutableStateOf(if (credentialStore.isConfigured()) PinStage.UNLOCK else PinStage.CREATE) }
    var pinMessage by remember { mutableStateOf("") }
    var expression by remember { mutableStateOf("0") }
    var output by remember { mutableStateOf("0") }
    val history = remember { mutableStateListOf<String>() }

    LaunchedEffect(Unit) { VaultEncryption(context).clearPreviewCache() }

    fun resetToCalculator() {
        VaultEncryption(context).clearPreviewCache()
        page = navigation.reset()
        pin = ""
        firstPin = ""
        pinMessage = ""
    }

    fun navigateTo(destination: Page) {
        page = navigation.navigate(destination)
    }

    fun goBack() {
        page = if (page == Page.PIN) navigation.reset() else navigation.back()
        if (page == Page.CALCULATOR) {
            VaultEncryption(context).clearPreviewCache()
            pin = ""
            firstPin = ""
            pinMessage = ""
        }
    }

    val latestPage by rememberUpdatedState(page)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pickerInProgress) pickerInProgress = false
            // A configuration change (especially device rotation) must not be treated
            // as leaving the private area. Keep the current vault route and its media
            // viewer alive; auto-lock only when the Activity is actually backgrounded.
            if (event == Lifecycle.Event.ON_STOP && hostActivity?.isChangingConfigurations != true &&
                latestPage != Page.CALCULATOR && !pickerInProgress) {
                VaultEncryption(context).clearPreviewCache()
                if (VaultSettings(context).autoLockEnabled) resetToCalculator()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = page != Page.CALCULATOR) { goBack() }

    fun openPrivateAccess() {
        pin = ""
        firstPin = ""
        pinMessage = ""
        pinStage = if (credentialStore.isConfigured()) PinStage.UNLOCK else PinStage.CREATE
        page = Page.PIN
    }

    fun submitPin() {
        when (pinStage) {
            PinStage.CREATE -> {
                if (pin.length !in 4..6) {
                    pinMessage = "PIN 4 se 6 digits ka hona chahiye."
                } else {
                    firstPin = pin
                    pin = ""
                    pinStage = PinStage.CONFIRM
                    pinMessage = "Wohi PIN dobara enter karein."
                }
            }
            PinStage.CONFIRM -> {
                if (pin != firstPin) {
                    firstPin = ""
                    pin = ""
                    pinStage = PinStage.CREATE
                    pinMessage = "PIN match nahi hua. Dobara set karein."
                } else if (credentialStore.savePin(pin)) {
                    pin = ""
                    firstPin = ""
                    pinMessage = ""
                    navigateTo(Page.HOME)
                } else {
                    pin = ""
                    pinMessage = "PIN save nahi ho saka. Dobara koshish karein."
                }
            }
            PinStage.UNLOCK -> {
                when (val result = credentialStore.verifyPin(pin)) {
                    PinCheckResult.Success -> {
                        pin = ""
                        pinMessage = ""
                        navigateTo(Page.HOME)
                    }
                    PinCheckResult.Invalid -> {
                        pin = ""
                        pinMessage = "PIN ghalat hai. Dobara koshish karein."
                    }
                    PinCheckResult.NotConfigured -> {
                        pin = ""
                        pinStage = PinStage.CREATE
                        pinMessage = "PIN setup dobara shuru karein."
                    }
                    is PinCheckResult.Locked -> {
                        pin = ""
                        val waitSeconds = (result.remainingMillis + 999) / 1000
                        pinMessage = "5 ghalat attempts ho chuki hain. $waitSeconds seconds baad try karein."
                    }
                }
            }
        }
    }

    fun key(value: String) {
        val operators = listOf("+", "−", "×", "÷")
        when (value) {
            "AC" -> { expression = "0"; output = "0" }
            "DEL" -> {
                expression = expression.dropLast(1).ifEmpty { "0" }
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
            "=" -> {
                val answer = calculate(expression)
                if (answer != null) {
                    output = answer
                    history.add(0, "$expression = $answer")
                    if (history.size > 8) history.removeAt(history.lastIndex)
                    expression = answer
                } else output = "Error"
            }
            "%" -> {
                if (expression.lastOrNull()?.isDigit() == true || expression.endsWith(".")) expression += "%"
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
            "±" -> {
                val start = expression.indexOfLast { it in "+−×÷" } + 1
                val hasUnaryMinus = start > 0 && expression[start - 1] == '−' &&
                    (start == 1 || expression[start - 2] in "+−×÷")
                expression = if (hasUnaryMinus) {
                    expression.removeRange(start - 1, start)
                } else {
                    expression.substring(0, start) + "−" + expression.substring(start)
                }
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
            "." -> {
                val start = expression.indexOfLast { it in "+−×÷" } + 1
                if (!expression.substring(start).contains(".")) {
                    expression = if (expression.lastOrNull()?.isDigit() == true) expression + "." else expression + "0."
                }
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
            in operators -> {
                expression = if (expression.lastOrNull()?.toString() in operators) {
                    expression.dropLast(1) + value
                } else expression + value
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
            else -> {
                expression = if (expression == "0" || output == "Error") value else expression + value
                output = calculate(expression)?.takeIf { it != expression } ?: ""
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Void, surface = Card, primary = Gold, secondary = Cyan)) {
        Surface(Modifier.fillMaxSize().background(Void).windowInsetsPadding(WindowInsets.safeDrawing), color = Void) {
            AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "page") { target ->
                when (target) {
                    Page.CALCULATOR -> CalculatorPage(expression, output, history.firstOrNull(), ::key, ::openPrivateAccess)
                    Page.PIN -> PinPage(
                        pin = pin,
                        stage = pinStage,
                        message = pinMessage,
                        add = { if (pin.length < 6) pin += it },
                        delete = { pin = pin.dropLast(1) },
                        back = ::goBack,
                        submit = ::submitPin
                    )
                    else -> VaultPage(target, ::navigateTo, ::goBack) { pickerInProgress = it }
                }
            }
        }
    }
}

private enum class PinStage { CREATE, CONFIRM, UNLOCK }

@Composable
private fun CalculatorPage(expression: String, output: String, last: String?, onKey: (String) -> Unit, onVault: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Void).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("CALCULATOR", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Simple. Clear. Everyday.", color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = onVault, modifier = Modifier.size(48.dp).clip(CircleShape).background(Card).border(1.dp, Gold.copy(.35f), CircleShape)) {
                Icon(Icons.Rounded.Lock, "Open private access", tint = Gold)
            }
        }
        Spacer(Modifier.height(30.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Text(expression, color = Muted, fontSize = 27.sp, textAlign = TextAlign.End)
            Text(output, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Light, maxLines = 1)
            if (last != null) Text("LAST  •  $last", color = Muted, fontSize = 10.sp, maxLines = 1)
        }
        Spacer(Modifier.height(24.dp))
        val keys = listOf(
            listOf("AC", "DEL", "%", "÷"), listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "−"), listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", "=")
        )
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            keys.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    row.forEach { label ->
                        val operator = label in listOf("÷", "×", "−", "+")
                        val utility = label in listOf("AC", "DEL", "%", "±")
                        val fill = when { label == "=" -> Gold; operator -> Color(0xFF30280B); utility -> Raised; else -> Card }
                        val ink = when { label == "=" -> Void; operator -> Gold; utility -> Cyan; else -> Color.White }
                        Box(Modifier.weight(1f).aspectRatio(1.13f).clip(RoundedCornerShape(21.dp)).background(fill)
                            .border(1.dp, if (operator || label == "=") Gold.copy(.28f) else Hairline, RoundedCornerShape(21.dp))
                            .clickable { onKey(label) }, contentAlignment = Alignment.Center) {
                            Text(label, color = ink, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("PRIVATE ACCESS  •  TAP THE LOCK", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun PinPage(
    pin: String,
    stage: PinStage,
    message: String,
    add: (String) -> Unit,
    delete: () -> Unit,
    back: () -> Unit,
    submit: () -> Unit
) {
    val title = when (stage) {
        PinStage.CREATE -> "Create your private PIN"
        PinStage.CONFIRM -> "Confirm your private PIN"
        PinStage.UNLOCK -> "Enter your private PIN"
    }
    val subtitle = when (stage) {
        PinStage.CREATE -> "Apna 4–6 digit PIN banayein."
        PinStage.CONFIRM -> "PIN ko confirm karne ke liye dobara enter karein."
        PinStage.UNLOCK -> "Private dashboard kholne ke liye PIN enter karein."
    }
    Column(
        Modifier.fillMaxSize().background(Void).padding(26.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier.size(74.dp).clip(RoundedCornerShape(24.dp)).background(Card)
                .border(1.dp, Gold.copy(.4f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Lock, null, tint = Gold, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(
            if (stage == PinStage.UNLOCK) "PRIVATE ACCESS" else "PIN SECURITY SETUP",
            color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(subtitle, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            repeat(6) { i ->
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (i < pin.length) Gold else Raised))
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(message, color = Cyan, fontSize = 11.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(22.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp), modifier = Modifier.padding(bottom = 11.dp)) {
                row.forEach { digit ->
                    Box(
                        Modifier.size(78.dp).clip(RoundedCornerShape(20.dp)).background(Card)
                            .border(1.dp, Hairline, RoundedCornerShape(20.dp))
                            .clickable { when (digit) { "⌫" -> delete(); "✓" -> submit(); else -> add(digit) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(digit, color = if (digit == "✓") Gold else Color.White, fontSize = 22.sp)
                    }
                }
            }
        }
        TextButton(onClick = back) { Text("Back to calculator", color = Cyan) }
        Text(
            "PIN HASH DEVICE PAR SAVE HOTA HAI • ORIGINAL PIN SAVE NAHI HOTA",
            color = Muted, fontSize = 8.sp, textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun VaultPage(page: Page, navigate: (Page) -> Unit, back: () -> Unit, setPickerInProgress: (Boolean) -> Unit) {
    val features = listOf(
        Feature("Photos", "Private image library", Icons.Rounded.PhotoLibrary, Page.PHOTOS),
        Feature("Videos", "Private video library", Icons.Rounded.VideoLibrary, Page.VIDEOS),
        Feature("Apps Lock", "Supported app protection", Icons.Rounded.Apps, Page.APPS),
        Feature("Documents", "Private file collection", Icons.Rounded.Folder, Page.FILES),
        Feature("Security", "Protection controls", Icons.Rounded.Security, Page.SECURITY),
        Feature("Recovery", "Recovery preferences", Icons.Rounded.Restore, Page.RECOVERY),
        Feature("Settings", "Personalize your vault", Icons.Rounded.Settings, Page.SETTINGS)
    )
    Column(Modifier.fillMaxSize().background(Void).padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.Rounded.ArrowBack, "Go back", tint = Gold) }
            Column(Modifier.weight(1f)) {
                Text(if (page == Page.HOME) "YOUR PRIVATE SPACE" else "CALCULATOR VAULT VIP", color = Muted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                Text(page.heading, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.Rounded.VerifiedUser, "Private area", tint = Cyan, modifier = Modifier.size(24.dp))
        }
        if (page == Page.HOME) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF30250A), Card, Color(0xFF06262B))))
                    .border(1.dp, Gold.copy(.25f), RoundedCornerShape(25.dp)).padding(20.dp)
            ) {
                Column {
                    Text("WELCOME TO YOUR VAULT", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Your privacy.\nYour space.", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, lineHeight = 31.sp)
                    Text("A considered home for the things you keep personal.", color = Muted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("EXPLORE YOUR VAULT", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 145.dp),
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(11.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(features) { feature -> FeatureCard(feature) { navigate(feature.page) } }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (page) { Page.PHOTOS -> PhotoVaultContent(setPickerInProgress); Page.VIDEOS -> VideoVaultContent(setPickerInProgress); Page.APPS -> AppsLockContent(); Page.FILES -> DocumentsVaultContent(setPickerInProgress); else -> DetailContent(page, setPickerInProgress) }
            }
        }
        VaultBottomNavigation(current = page, navigate = navigate)
    }
}

@Composable
private fun VaultBottomNavigation(current: Page, navigate: (Page) -> Unit) {
    val destinations = listOf(
        Triple(Page.HOME, "Home", Icons.Rounded.Home),
        Triple(Page.SECURITY, "Security", Icons.Rounded.Security),
        Triple(Page.SETTINGS, "Settings", Icons.Rounded.Settings)
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 9.dp)
            .clip(RoundedCornerShape(20.dp)).background(Card)
            .border(1.dp, Hairline, RoundedCornerShape(20.dp)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        destinations.forEach { (destination, label, icon) ->
            val selected = when (current) {
                Page.HOME -> destination == Page.HOME
                Page.SECURITY -> destination == Page.SECURITY
                Page.SETTINGS -> destination == Page.SETTINGS
                else -> false
            }
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                    .background(if (selected) Color(0xFF29220B) else Color.Transparent)
                    .clickable { navigate(destination) }.padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, contentDescription = label, tint = if (selected) Gold else Muted, modifier = Modifier.size(19.dp))
                Spacer(Modifier.height(3.dp))
                Text(label, color = if (selected) Gold else Muted, fontSize = 9.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun FeatureCard(feature: Feature, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp)).background(Card).border(1.dp, Hairline, RoundedCornerShape(21.dp)).clickable { onClick() }.padding(15.dp)) {
        Box(Modifier.size(43.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF29220B)), contentAlignment = Alignment.Center) {
            Icon(feature.icon, null, tint = if (feature.page == Page.SECURITY) Cyan else Gold, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(13.dp))
        Text(feature.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(feature.caption, color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
        Spacer(Modifier.height(8.dp))
        Text("EXPLORE  →", color = Cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

@Composable
private fun DetailContent(page: Page, setPickerInProgress: (Boolean) -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { VaultSettings(context) }
    var autoLock by remember { mutableStateOf(settings.autoLockEnabled) }
    var backupReminder by remember { mutableStateOf(settings.backupReminderEnabled) }
    var backupPassword by remember { mutableStateOf("") }
    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf("Backup your vault before changing or resetting your phone.") }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restoreFolders by remember { mutableStateOf(emptyList<java.io.File>()) }
    val backupManager = remember(context) { VaultBackupManager(context) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(page) {
        if (page == Page.RECOVERY) restoreFolders = backupManager.listRestoreFolders()
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        setPickerInProgress(false)
        if (uri != null) scope.launch {
            backupBusy = true
            val secret = backupPassword.toCharArray()
            val result = try { backupManager.exportBackup(uri, secret) } finally { secret.fill('\u0000') }
            backupMessage = result.fold(
                { count -> settings.lastBackupAt = System.currentTimeMillis(); "Encrypted backup created. $count vault item(s) included. Keep your password safe." },
                { "Backup failed: ${it.message ?: "unknown error"}" }
            )
            backupPassword = ""
            backupBusy = false
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        setPickerInProgress(false)
        if (uri != null) {
            pendingRestoreUri = uri
            backupMessage = "Backup selected. Enter its password, then tap SAVE TO YOUR APP."
        }
    }

    fun saveRestoreToApp() {
        val source = pendingRestoreUri ?: return
        scope.launch {
            backupBusy = true
            val secret = backupPassword.toCharArray()
            val result = try { backupManager.restoreBackup(source, secret) } finally { secret.fill('\u0000') }
            backupMessage = result.fold(
                { count ->
                    settings.lastRestoreAt = System.currentTimeMillis()
                    restoreFolders = backupManager.listRestoreFolders()
                    pendingRestoreUri = null
                    "Restore saved inside this app. $count file(s) added to a dated folder."
                },
                { "Restore failed: ${it.message ?: "wrong password or damaged backup"}" }
            )
            backupPassword = ""
            backupBusy = false
        }
    }
    val heading = when (page) {
        Page.SECURITY -> "Protection overview"
        Page.RECOVERY -> "Plan a safe recovery path"
        else -> "Make your vault yours"
    }
    val description = when (page) {
        Page.SECURITY -> "Your vault uses a PIN lock. Media files are stored without individual file encryption for faster access."
        Page.RECOVERY -> "Create a password-protected backup before changing or resetting your phone."
        else -> "Control how your private space behaves."
    }
    Spacer(Modifier.height(20.dp))
    Text(heading, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(description, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
    Spacer(Modifier.height(22.dp))
    when (page) {
        Page.SECURITY -> {
            listOf(
                "PIN protection" to "Salted PBKDF2-HMAC-SHA256",
                "Vault file encryption" to "Disabled — files are stored as-is",
                "Storage boundary" to "Android app-private storage sandbox",
                "Automatic cloud backup" to "Disabled to protect private files"
            ).forEach { (title, detail) ->
                Column(Modifier.fillMaxWidth().padding(bottom = 9.dp).clip(RoundedCornerShape(17.dp))
                    .background(Card).border(1.dp, Hairline, RoundedCornerShape(17.dp)).padding(16.dp)) {
                    Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(detail, color = Cyan, fontSize = 11.sp)
                }
            }
            SettingToggleCard(
                title = "Auto-lock when app leaves foreground",
                detail = "Return to calculator when the app goes to background.",
                checked = autoLock,
                onCheckedChange = {
                    autoLock = it
                    settings.autoLockEnabled = it
                }
            )
        }
        Page.RECOVERY -> {
            Text("RECYCLE BIN — DELETED VAULT FILES", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            RecycleBinContent()
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card)
                .border(1.dp, Hairline, RoundedCornerShape(20.dp)).padding(17.dp)) {
                Text("UNENCRYPTED STORAGE NOTICE", color = Gold, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Spacer(Modifier.height(7.dp))
                Text("Vault media files are not individually encrypted. Protect your phone with a screen lock, keep your app PIN private, and use a password-protected backup when moving files.",
                    color = Color.White, fontSize = 12.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                Text("Never uninstall the app or reset the phone until a backup has been created and checked. Your PIN is not included in a portable backup.",
                    color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.height(12.dp))
            SettingToggleCard(
                title = "Backup reminder",
                detail = "Keep a reminder visible to back up your vault regularly.",
                checked = backupReminder,
                onCheckedChange = {
                    backupReminder = it
                    settings.backupReminderEnabled = it
                }
            )
            Spacer(Modifier.height(12.dp))
            Text("ENCRYPTED BACKUP & RESTORE", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = backupPassword,
                onValueChange = { backupPassword = it },
                label = { Text("Backup password (10+ characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !backupBusy,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Gold, unfocusedBorderColor = Hairline,
                    focusedLabelColor = Gold, cursorColor = Gold
                )
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { setPickerInProgress(true); exportPicker.launch("calculator-vault-backup.cvb") },
                enabled = !backupBusy && backupPassword.length >= 10,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Void)
            ) { Text(if (backupBusy) "PLEASE WAIT..." else "CREATE ENCRYPTED BACKUP") }
            OutlinedButton(
                onClick = { setPickerInProgress(true); restorePicker.launch(arrayOf("application/octet-stream", "*/*")) },
                enabled = !backupBusy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (pendingRestoreUri == null) "SELECT BACKUP FILE" else "CHANGE BACKUP FILE", color = Cyan) }
            Button(
                onClick = { saveRestoreToApp() },
                enabled = !backupBusy && backupPassword.length >= 10 && pendingRestoreUri != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Void)
            ) { Text(if (backupBusy) "SAVING..." else "SAVE TO YOUR APP") }
            if (pendingRestoreUri != null) {
                Text("Backup file selected. Password required to save it into this app.",
                    color = Cyan, fontSize = 10.sp)
            }
            Text(backupMessage, color = Cyan, fontSize = 11.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(12.dp))
            Text("RESTORE FOLDERS IN THIS APP", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            if (restoreFolders.isEmpty()) {
                Text("No restore folders yet. Restored files will appear here by date and time.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            } else {
                restoreFolders.forEach { folder ->
                    val categories = folder.listFiles()?.filter { it.isDirectory }
                        ?.map { category ->
                            val count = category.listFiles()?.count { it.isFile } ?: 0
                            "${category.name} ($count)"
                        }?.joinToString(" • ").orEmpty()
                    Column(Modifier.fillMaxWidth().padding(top = 7.dp).clip(RoundedCornerShape(14.dp))
                        .background(Card).border(1.dp, Hairline, RoundedCornerShape(14.dp)).padding(12.dp)) {
                        Text(folder.name.replace('_', ' '), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (categories.isBlank()) "Empty restore folder" else categories,
                            color = Cyan, fontSize = 9.sp)
                    }
                }
            }
            Text(
                if (settings.lastBackupAt > 0L) "Last successful backup: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(settings.lastBackupAt))}"
                else "No successful backup has been created on this device yet.",
                color = Muted, fontSize = 10.sp
            )
            if (backupReminder) {
                Text("REMINDER: Keep a recent password-protected backup in a safe location before resetting or replacing this phone.",
                    color = Gold, fontSize = 10.sp, lineHeight = 15.sp)
            }
            Text("The backup archive is password-encrypted. Restored media is stored without individual file encryption in this app's private storage. Your PIN is not included.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
        }
        Page.SETTINGS -> {
            SettingToggleCard(
                title = "Auto-lock when app leaves foreground",
                detail = "Recommended on shared devices.",
                checked = autoLock,
                onCheckedChange = {
                    autoLock = it
                    settings.autoLockEnabled = it
                }
            )
            Spacer(Modifier.height(10.dp))
            SettingToggleCard(
                title = "Backup reminder",
                detail = "Show a reminder in Recovery settings.",
                checked = backupReminder,
                onCheckedChange = {
                    backupReminder = it
                    settings.backupReminderEnabled = it
                }
            )
            Spacer(Modifier.height(16.dp))
            Text("ABOUT CALCULATOR VAULT VIP", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("Offline-first private storage. Vault media files are not individually encrypted. Automatic Android cloud backup remains disabled; protect your phone and keep a password-protected backup.",
                color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
        }
        else -> Unit
    }
    Spacer(Modifier.height(18.dp))
    Text("SETTINGS ARE SAVED ON THIS DEVICE", color = Muted, fontSize = 8.sp, letterSpacing = .7.sp)
}

@Composable
private fun SettingToggleCard(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(Card)
            .border(1.dp, Hairline, RoundedCornerShape(17.dp)).padding(start = 15.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(detail, color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal fun calculate(raw: String): String? {
    return try {
        val normalized = raw.replace("×", "*").replace("÷", "/").replace("−", "-")
        val result = CalculatorExpressionParser(normalized).parse()
        result.stripTrailingZeros().toPlainString()
    } catch (_: Exception) {
        null
    }
}

private class CalculatorExpressionParser(private val source: String) {
    private var index = 0
    private val mathContext = java.math.MathContext.DECIMAL128

    fun parse(): java.math.BigDecimal {
        require(source.isNotBlank() && source.length <= 128) { "Invalid expression length" }
        val value = expression()
        require(index == source.length) { "Unexpected input" }
        return value
    }

    private fun expression(): java.math.BigDecimal {
        var value = term()
        while (index < source.length) {
            value = when (source[index]) {
                '+' -> { index++; value.add(term(), mathContext) }
                '-' -> { index++; value.subtract(term(), mathContext) }
                else -> return value
            }
        }
        return value
    }

    private fun term(): java.math.BigDecimal {
        var value = factor()
        while (index < source.length) {
            value = when (source[index]) {
                '*' -> { index++; value.multiply(factor(), mathContext) }
                '/' -> {
                    index++
                    val divisor = factor()
                    require(divisor.compareTo(java.math.BigDecimal.ZERO) != 0) { "Division by zero" }
                    value.divide(divisor, mathContext)
                }
                else -> return value
            }
        }
        return value
    }

    private fun factor(): java.math.BigDecimal {
        require(index < source.length) { "Missing number" }
        if (source[index] == '+') { index++; return factor() }
        if (source[index] == '-') { index++; return factor().negate(mathContext) }

        val start = index
        var decimalSeen = false
        while (index < source.length) {
            val ch = source[index]
            when {
                ch.isDigit() -> index++
                ch == '.' && !decimalSeen -> { decimalSeen = true; index++ }
                else -> break
            }
        }
        require(start != index) { "Invalid number" }
        val numberText = source.substring(start, index)
        require(numberText != ".") { "Invalid decimal" }
        var number = java.math.BigDecimal(numberText)
        if (index < source.length && source[index] == '%') {
            index++
            number = number.divide(java.math.BigDecimal("100"), mathContext)
        }
        return number
    }
}


private fun findHostActivity(context: android.content.Context): android.app.Activity? {
    var current = context
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return current as? android.app.Activity
}
