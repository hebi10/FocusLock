package com.haebi.focuslock.ui

import com.haebi.focuslock.update.PlayUpdateDialog

import android.os.SystemClock
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haebi.focuslock.data.AppUsage
import com.haebi.focuslock.data.UsageRepository
import com.haebi.focuslock.data.UsageLoadState
import com.haebi.focuslock.data.UsageSnapshot
import com.haebi.focuslock.data.FocusCompletionAlarm
import com.haebi.focuslock.data.FocusFinish
import com.haebi.focuslock.data.FocusSessionEntity
import com.haebi.focuslock.data.FocusSessionStatus
import com.haebi.focuslock.data.FocusSessionStore
import com.haebi.focuslock.data.FocusTiming
import com.haebi.focuslock.data.FocusSummary
import com.haebi.focuslock.data.GoalAlerts
import com.haebi.focuslock.data.GoalDayPolicy
import com.haebi.focuslock.data.GoalConfig
import com.haebi.focuslock.data.GoalHistoryStore
import com.haebi.focuslock.data.GoalHistoryPolicy
import com.haebi.focuslock.data.LocalDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.time.ZoneId
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class MainTab(val label: String) {
    HOME("홈"), ANALYSIS("사용 분석"), REPORT("리포트"), FOCUS("집중"), SETTINGS("설정")
}

internal fun restoredMainTab(value: String): MainTab = when (value) {
    "GARDEN" -> MainTab.FOCUS
    else -> MainTab.entries.firstOrNull { it.name == value } ?: MainTab.HOME
}

@Composable
fun FocusLockApp(goalAlertTarget: String? = null, onGoalAlertHandled: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("focuslock_ui_prototype", 0) }
    val repository = remember(context) { UsageRepository(context.applicationContext) }
    val focusStore = remember(context) { FocusSessionStore.onDevice(context.applicationContext) }
    val localDataStore = remember(prefs, focusStore) { LocalDataStore(prefs, focusStore) }
    val scope = rememberCoroutineScope()
    var dataBusy by remember { mutableStateOf(false) }
    var dataMessage by rememberSaveable { mutableStateOf("") }
    var goalSettingsVersion by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var reloadToken by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    var goalPermissionPending by rememberSaveable { mutableStateOf(false) }

    fun showGoalSaved(alerts: Boolean) {
        val usageAllowed = hasUsageAccess(context)
        var availability = goalNotificationAvailability(context)
        if (alerts && usageAllowed && availability == GoalNotificationAvailability.CHANNEL_MISSING) {
            GoalAlerts.ensureChannel(context)
            availability = goalNotificationAvailability(context)
        }
        val action: (() -> Unit)? = when {
            !alerts -> null
            !usageAllowed -> { { openUsageSettings(context) } }
            availability == GoalNotificationAvailability.CHANNEL_BLOCKED -> { { openGoalChannelSettings(context) } }
            availability != GoalNotificationAvailability.READY -> { { openNotificationSettings(context) } }
            else -> null
        }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(
                goalSavedMessage(alerts, usageAllowed, availability),
                actionLabel = if (action == null) null else "설정 열기",
                duration = SnackbarDuration.Long
            ) == SnackbarResult.ActionPerformed) action?.invoke()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        goalSettingsVersion++
        reloadToken++
        if (goalPermissionPending) {
            goalPermissionPending = false
            showGoalSaved(alerts = true)
        }
    }

    fun confirmGoalSaved(alerts: Boolean) {
        if (alerts && hasUsageAccess(context) && Build.VERSION.SDK_INT >= 33 && !hasNotificationAccess(context)) {
            goalPermissionPending = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            showGoalSaved(alerts)
        }
    }
    var usageAccessGranted by remember { mutableStateOf(hasUsageAccess(context)) }
    var usageState by remember { mutableStateOf<UsageLoadState>(if (usageAccessGranted) UsageLoadState.Loading else UsageLoadState.PermissionRequired) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageAccessGranted = hasUsageAccess(context)
                usageState = if (usageAccessGranted) UsageLoadState.Loading else UsageLoadState.PermissionRequired
                reloadToken++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var date = LocalDate.now()
            var zone = ZoneId.systemDefault()
            while (true) {
                delay(5_000L)
                val granted = hasUsageAccess(context)
                if (granted != usageAccessGranted) {
                    usageAccessGranted = granted
                    usageState = if (granted) UsageLoadState.Loading else UsageLoadState.PermissionRequired
                    reloadToken++
                }
                val currentDate = LocalDate.now()
                val currentZone = ZoneId.systemDefault()
                if (date != currentDate || zone != currentZone) {
                    date = currentDate
                    zone = currentZone
                    reloadToken++
                }
            }
        }
    }
    LaunchedEffect(reloadToken) {
        usageAccessGranted = hasUsageAccess(context)
        if (!usageAccessGranted) {
            usageState = UsageLoadState.PermissionRequired
            return@LaunchedEffect
        }
        usageState = UsageLoadState.Loading
        val loaded = withContext(Dispatchers.IO) { repository.load() }
        usageAccessGranted = hasUsageAccess(context)
        usageState = if (usageAccessGranted) loaded else UsageLoadState.PermissionRequired
    }
    val usageSnapshot = if (usageAccessGranted) (usageState as? UsageLoadState.Ready)?.snapshot else null
    var onboarding by rememberSaveable { mutableIntStateOf(if (prefs.getBoolean("onboarding_completed", false)) -1 else 0) }
    var theme by rememberSaveable { mutableStateOf(prefs.getString("theme", "시스템") ?: "시스템") }
    var tab by rememberSaveable { mutableStateOf(MainTab.HOME.name) }
    var focusGardenOpen by rememberSaveable { mutableStateOf(tab == "GARDEN") }
    LaunchedEffect(tab) {
        if (tab == "GARDEN") {
            focusGardenOpen = true
            tab = MainTab.FOCUS.name
        }
    }
    var detail by rememberSaveable { mutableStateOf("") }
    var selectedAppId by rememberSaveable { mutableStateOf("") }
    var selectedAppPeriod by rememberSaveable { mutableStateOf("오늘") }
    var selectedAppRecord by remember { mutableStateOf<AppUsage?>(null) }
    val tabStateHolder = rememberSaveableStateHolder()
    val displayedAppRecord = usageSnapshot?.let { snapshot ->
        listOf(snapshot.today, snapshot.last7, snapshot.last30).asSequence()
            .flatMap { it.apps.asSequence() }.firstOrNull { it.id == selectedAppId }
            ?: selectedAppRecord?.takeIf { it.id == selectedAppId }
    }
    var goalSheetId by rememberSaveable { mutableStateOf("") }
    var selectedGardenItemId by rememberSaveable { mutableStateOf("") }
    var placedGardenItemId by rememberSaveable {
        mutableStateOf(
            GardenCatalog.fromSaved(
                prefs.getString("placed_garden_item_id", null)
                    ?: prefs.getString("placed_garden_item", null)
            ).id
        )
    }
    var showInfo by rememberSaveable { mutableStateOf(false) }

    val goals = remember(prefs) {
        mutableStateMapOf<String, Int>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("goal.") && value is Int) map[key.removePrefix("goal.")] = value }
        }
    }
    var globalGoal by remember(prefs) { mutableIntStateOf(prefs.getInt(GoalHistoryStore.TOTAL_KEY, 0)) }
    var globalAlerts by remember(prefs) { mutableStateOf(prefs.getBoolean(GoalHistoryStore.TOTAL_ALERT_KEY, false)) }
    val goalHistory = remember(goalSettingsVersion, reloadToken) { GoalHistoryStore.read(prefs) }
    LaunchedEffect(reloadToken) {
        if (GoalHistoryStore.seedCurrentGoals(prefs)) goalSettingsVersion++
    }
    val distraction = remember(prefs) {
        mutableStateMapOf<String, Boolean>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("distraction.") && value is Boolean) map[key.removePrefix("distraction.")] = value }
        }
    }
    val excluded = remember(prefs) {
        mutableStateMapOf<String, Boolean>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("excluded.") && value is Boolean) map[key.removePrefix("excluded.")] = value }
        }
    }
    val warningAt80 = remember(prefs) {
        mutableStateMapOf<String, Boolean>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("warn80.") && value is Boolean) map[key.removePrefix("warn80.")] = value }
        }
    }
    val warningAt100 = remember(prefs) {
        mutableStateMapOf<String, Boolean>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("warn100.") && value is Boolean) map[key.removePrefix("warn100.")] = value }
        }
    }
    val everydayGoal = remember(prefs) {
        mutableStateMapOf<String, Boolean>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("everyday.") && value is Boolean) map[key.removePrefix("everyday.")] = value }
        }
    }
    val goalDays = remember(prefs) {
        mutableStateMapOf<String, Int>().also { map ->
            prefs.all.forEach { (key, value) -> if (key.startsWith("goalDays.") && value is Int) map[key.removePrefix("goalDays.")] = GoalDayPolicy.normalize(value) }
        }
    }

    var focusPhase by rememberSaveable { mutableStateOf("setup") }
    var focusDuration by rememberSaveable { mutableIntStateOf(25) }
    var elapsedSeconds by rememberSaveable { mutableIntStateOf(0) }
    var remainingSeconds by rememberSaveable { mutableIntStateOf(25 * 60) }
    var startElapsed by rememberSaveable { mutableLongStateOf(0L) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var completed by rememberSaveable { mutableStateOf(false) }
    var experience by rememberSaveable { mutableIntStateOf(0) }
    var growthPoints by remember { mutableIntStateOf(0) }
    var resultExperience by rememberSaveable { mutableIntStateOf(0) }
    var resultPoints by rememberSaveable { mutableIntStateOf(0) }
    var startInProgress by remember { mutableStateOf(false) }
    var finishInProgress by remember { mutableStateOf(false) }
    var pauseInProgress by remember { mutableStateOf(false) }
    var todayExperience by remember { mutableIntStateOf(0) }
    var stopConfirm by rememberSaveable { mutableStateOf(false) }
    var focusSessionId by remember { mutableStateOf<String?>(null) }
    var focusRestoreMessage by remember { mutableStateOf(false) }
    var focusReport by remember { mutableStateOf(FocusSummary()) }
    var focusRestored by remember { mutableStateOf(false) }

    fun applySession(session: FocusSessionEntity) {
        focusSessionId = session.id
        focusDuration = session.durationMinutes
        startElapsed = session.checkpointElapsedRealtime - session.elapsedSeconds * 1000L
        paused = session.status == FocusSessionStatus.PAUSED
        val millis = if (paused) session.elapsedSeconds.toLong() * 1000L else
            FocusTiming.elapsedMillis(0, startElapsed, SystemClock.elapsedRealtime(), session.durationMinutes)
        elapsedSeconds = FocusTiming.seconds(millis)
        remainingSeconds = FocusTiming.remainingSeconds(session.durationMinutes, millis)
        focusPhase = "running"
    }

    suspend fun refreshFocusMetrics() {
        val metrics = withContext(Dispatchers.IO) { focusStore.metrics() }
        experience = metrics.experience
        growthPoints = metrics.points
        todayExperience = metrics.todayExperience
        focusReport = metrics.report
    }

    LaunchedEffect(reloadToken) {
        if (focusRestored && !dataBusy) refreshFocusMetrics()
    }

    LaunchedEffect(Unit) {
        val recovered = withContext(Dispatchers.IO) { focusStore.restore() }
        refreshFocusMetrics()
        recovered.session?.let {
            FocusCompletionAlarm.schedule(context, it)
            applySession(it)
            focusRestoreMessage = recovered.pausedByRestart
        } ?: run {
            if (focusPhase == "running" && focusSessionId == null) {
                focusPhase = "setup"
                stopConfirm = false
            }
        }
        focusRestored = true
    }
    LaunchedEffect(goalAlertTarget, onboarding, focusPhase, focusRestored, usageState, dataBusy) {
        val target = goalAlertTarget ?: return@LaunchedEffect
        // Keep an existing focus session or unfinished onboarding intact.
        if (!focusRestored || dataBusy || onboarding >= 0 || focusPhase != "setup" || usageState == UsageLoadState.Loading) return@LaunchedEffect
        val record = if (target == GoalHistoryPolicy.TOTAL || (goals[target] ?: 0) <= 0) null
            else listOfNotNull(usageSnapshot?.today, usageSnapshot?.last7, usageSnapshot?.last30)
                .asSequence().flatMap { it.apps.asSequence() }.firstOrNull { it.id == target }
        goalSheetId = ""
        selectedGardenItemId = ""
        showInfo = false
        focusGardenOpen = false
        if (record != null && usageAccessGranted) {
            tab = MainTab.ANALYSIS.name
            selectedAppId = record.id
            selectedAppRecord = record
            selectedAppPeriod = "오늘"
            detail = "app"
        } else {
            tab = MainTab.HOME.name
            selectedAppRecord = null
            detail = "goals"
        }
        onGoalAlertHandled()
    }
    LaunchedEffect(goalSettingsVersion) { GoalAlerts.schedule(context.applicationContext) }
    LaunchedEffect(reloadToken, goalSettingsVersion, usageState) {
        val snapshot = usageSnapshot
        if (snapshot != null)
            withContext(Dispatchers.IO) { GoalAlerts.checkNow(context.applicationContext, snapshot) }
    }
     DisposableEffect(lifecycleOwner, focusSessionId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val id = focusSessionId
                if (id != null) scope.launch {
                    withContext(Dispatchers.IO) { focusStore.checkpoint(id) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun setAppHidden(id: String, hidden: Boolean) {
        excluded[id] = hidden
        prefs.edit().putBoolean("excluded.$id", hidden).apply()
    }

    fun goMain(destination: MainTab) {
        if (dataBusy) return
        detail = ""
        focusGardenOpen = false
        tab = destination.name
    }
    fun openGarden() {
        detail = ""
        focusGardenOpen = true
        tab = MainTab.FOCUS.name
    }
    fun endOnboarding() {
        prefs.edit().putBoolean("onboarding_completed", true).apply()
        onboarding = -1
    }
    fun startFocus(minutes: Int) {
        if (dataBusy || !focusRestored || startInProgress || focusSessionId != null) return
        startInProgress = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { focusStore.start(minutes) }
                FocusCompletionAlarm.schedule(context, saved)
                applySession(saved)
                completed = false
                resultExperience = 0
                resultPoints = 0
                focusRestoreMessage = false
                stopConfirm = false
                detail = ""
                focusGardenOpen = false
                tab = MainTab.FOCUS.name
            } finally {
                startInProgress = false
            }
        }
    }

    suspend fun applyFocusFinish(result: FocusFinish) {
        FocusCompletionAlarm.cancel(context, result.session.id)
        completed = result.reward != null
        resultExperience = result.reward?.experience ?: 0
        resultPoints = result.reward?.points ?: 0
        elapsedSeconds = result.session.elapsedSeconds
        focusSessionId = null
        focusPhase = "result"
        stopConfirm = false
        refreshFocusMetrics()
    }

    fun finishFocus(onlyIfDue: Boolean = false) {
        val id = focusSessionId ?: return
        if (finishInProgress || pauseInProgress) return
        finishInProgress = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { focusStore.finish(id, onlyIfDue) } ?: return@launch
                applyFocusFinish(result)
            } finally {
                finishInProgress = false
            }
        }
    }

    LaunchedEffect(focusPhase, paused, focusSessionId, lifecycleOwner) {
        var lastCheckpointBucket = elapsedSeconds / 10
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (focusPhase == "running" && !paused && focusSessionId != null) {
                val millis = FocusTiming.elapsedMillis(0, startElapsed, SystemClock.elapsedRealtime(), focusDuration)
                elapsedSeconds = FocusTiming.seconds(millis)
                remainingSeconds = FocusTiming.remainingSeconds(focusDuration, millis)
                if (focusDuration > 0 && remainingSeconds == 0) {
                    finishFocus(onlyIfDue = true)
                    delay(250L)
                    continue
                }
                val bucket = elapsedSeconds / 10
                if (bucket > lastCheckpointBucket && !finishInProgress && !pauseInProgress) {
                    lastCheckpointBucket = bucket
                    val id = focusSessionId ?: break
                    val saved = withContext(Dispatchers.IO) { focusStore.checkpoint(id) }
                    if (saved?.status == FocusSessionStatus.PAUSED && !pauseInProgress) {
                        applySession(saved)
                        focusRestoreMessage = true
                    }
                }
                delay(FocusTiming.nextTickDelay(millis))
            }
        }
    }

    BackHandler(enabled = dataBusy || onboarding > 0 || detail.isNotEmpty() || focusPhase != "setup" || focusGardenOpen) {
        when {
            dataBusy -> Unit
            onboarding > 0 -> onboarding--
            focusPhase == "running" -> stopConfirm = true
            focusPhase == "result" -> { focusPhase = "setup"; goMain(MainTab.HOME) }
            detail.isNotEmpty() -> detail = ""
            focusGardenOpen -> focusGardenOpen = false
        }
    }

    val nightFocus = onboarding < 0 && (focusPhase == "running" ||
        (focusPhase == "setup" && restoredMainTab(tab) == MainTab.FOCUS && !focusGardenOpen && detail.isEmpty()))
    FocusLockTheme(theme, nightFocus = nightFocus) {
        PlayUpdateDialog {
            onboarding < 0 && focusRestored && goalAlertTarget == null &&
                restoredMainTab(tab) == MainTab.HOME && detail.isEmpty() && !focusGardenOpen &&
                goalSheetId.isEmpty() && selectedGardenItemId.isEmpty() && !showInfo && !stopConfirm &&
                focusPhase == "setup" && focusSessionId == null && !dataBusy &&
                !startInProgress && !pauseInProgress && !finishInProgress &&
                usageState != UsageLoadState.Loading
        }
        val immersive = onboarding >= 0 || focusPhase == "running" || focusPhase == "result"
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!immersive) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        MainTab.entries.forEach { item ->
                            val icon = when(item) {
                                MainTab.HOME -> Icons.Outlined.Home
                                MainTab.ANALYSIS -> Icons.Outlined.Assessment
                                MainTab.REPORT -> Icons.Outlined.DateRange
                                MainTab.FOCUS -> Icons.Outlined.TrackChanges
                                MainTab.SETTINGS -> Icons.Outlined.Settings
                            }
                            NavigationBarItem(
                                modifier = Modifier.testTag("nav-${item.name}"),
                                selected = restoredMainTab(tab) == item,
                                onClick = { goMain(item) },
                                enabled = !dataBusy,
                                icon = { Icon(icon, contentDescription = item.label, modifier = Modifier.size(FocusSpacing.icon)) },
                                label = {
                                    val navigationLabel = if (LocalDensity.current.fontScale >= 1.4f && item == MainTab.ANALYSIS) "분석" else item.label
                                    Text(
                                        navigationLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            )
                        }
                    }
                }
            }
        ) { inset ->
            Box(Modifier.padding(inset).fillMaxSize().semantics { testTagsAsResourceId = true }) {
                when {
                    onboarding == 0 -> OnboardingIntro(
                        onNext = { onboarding = 1 }, onExplore = ::endOnboarding
                    )
                    onboarding == 1 -> OnboardingPermission(
                        permissionGranted = usageAccessGranted,
                        onOpenSettings = { openUsageSettings(context) },
                        onNext = { onboarding = 2 },
                        onSkip = { endOnboarding(); goMain(MainTab.HOME) }
                    )
                    onboarding == 2 -> OnboardingGoal(
                        apps = usageSnapshot?.today?.apps?.takeIf { it.isNotEmpty() }
                            ?: usageSnapshot?.last7?.apps.orEmpty(),
                        searchApps = usageSnapshot?.last7?.apps.orEmpty(),
                        goals = goals,
                        usageState = usageState,
                        sourceLabel = if (usageSnapshot?.today?.apps.isNullOrEmpty()) "최근 7일 사용한 앱" else "오늘 사용한 앱",
                        onSetGoal = { goalSheetId = it.id },
                        onOpenSettings = { openUsageSettings(context) },
                        onRefresh = { reloadToken++ },
                        onFinish = ::endOnboarding
                    )
                    focusPhase == "running" -> FocusRunningScreen(
                        minutes = focusDuration,
                        seconds = if(focusDuration == 0) elapsedSeconds else remainingSeconds,
                        paused = paused,
                        restoredAfterReboot = focusRestoreMessage,
                        onPauseToggle = {
                            val id = focusSessionId
                            if (id != null && !pauseInProgress && !finishInProgress) {
                                pauseInProgress = true
                                scope.launch {
                                    try {
                                        val changed = withContext(Dispatchers.IO) { focusStore.togglePause(id) }
                                        if (changed != null && focusSessionId == id) {
                                            when (changed.status) {
                                                FocusSessionStatus.RUNNING, FocusSessionStatus.PAUSED -> {
                                                    FocusCompletionAlarm.schedule(context, changed)
                                                    applySession(changed)
                                                    focusRestoreMessage = false
                                                }
                                                else -> {
                                                    val result = withContext(Dispatchers.IO) { focusStore.finish(id) }
                                                    if (result != null) applyFocusFinish(result)
                                                }
                                            }
                                        }
                                    } finally {
                                        pauseInProgress = false
                                    }
                                }
                            }
                        },
                        onFinish = { stopConfirm = true }
                    )
                    focusPhase == "result" -> FocusResultScreen(
                        completed = completed,
                        elapsedSeconds = elapsedSeconds,
                        rewardExperience = resultExperience,
                        rewardPoints = resultPoints,
                        onHome = { focusPhase = "setup"; goMain(MainTab.HOME) },
                        onGarden = { focusPhase = "setup"; openGarden() }
                    )
                    detail == "app" && usageSnapshot != null && displayedAppRecord != null -> AppDetailScreen(
                        app = displayedAppRecord,
                        snapshot = usageSnapshot,
                        period = selectedAppPeriod,
                        onPeriod = { selectedAppPeriod = it },
                        goalMinutes = goals[selectedAppId],
                        goalDaysMask = goalDays[selectedAppId]
                            ?: GoalDayPolicy.fromLegacyEveryday(everydayGoal[selectedAppId] ?: true),
                        warn80 = warningAt80[selectedAppId] ?: true,
                        warn100 = warningAt100[selectedAppId] ?: true,
                        isDistraction = distraction[selectedAppId] ?: false,
                        isExcluded = excluded[selectedAppId] ?: false,
                        onBack = { detail = "" },
                        onGoal = { goalSheetId = selectedAppId },
                        onSystemSettings = {
                            openInstalledAppInfo(context, displayedAppRecord.packageName)
                        },
                        onDistraction = { distraction[selectedAppId] = it; prefs.edit().putBoolean("distraction.$selectedAppId", it).apply() },
                        onExcluded = { setAppHidden(selectedAppId, it) }
                    )
                    detail == "app" -> when (usageState) {
                        UsageLoadState.PermissionRequired -> InfoState("사용 정보 접근 필요", "권한이 없으므로 이전 사용 기록도 표시하지 않습니다.", "권한 설정 열기", { openUsageSettings(context) })
                        UsageLoadState.Loading -> InfoState("기록 확인 중", "선택한 앱의 사용 기록을 확인합니다.")
                        else -> InfoState("사용 기록 미확인", "선택한 앱의 사용 기록을 다시 확인해 주세요.", "사용 분석으로", { detail = "" })
                    }
                    detail == "report" -> ReportScreen(
                        state = usageState,
                        excluded = excluded,
                        focusSummary = focusReport,
                        goalHistory = goalHistory, onGoals = { detail = "goals" },
                        onBack = {detail = ""}, onApp = { app, period -> selectedAppId=app.id; selectedAppRecord=app; selectedAppPeriod=period; detail="app" },
                        onUsageSettings = {openUsageSettings(context)}, onRefresh = {reloadToken++}
                    )
                    detail == "goals" -> GoalManagerScreen(
                        state = usageState,
                        globalGoal = globalGoal,
                        globalAlerts = globalAlerts,
                        goals = goals,
                        history = goalHistory,
                        labelFor = { id -> prefs.getString("goal_label.$id", id) ?: id },
                        onBack = { detail = "" },
                        onGlobalSave = { minutes, alerts ->
                            val enabled = minutes > 0 && alerts
                            val editor = prefs.edit().putInt(GoalHistoryStore.TOTAL_KEY, minutes)
                                .putBoolean(GoalHistoryStore.TOTAL_ALERT_KEY, enabled)
                            GoalHistoryStore.record(prefs, editor, GoalHistoryPolicy.TOTAL,
                                GoalConfig(minutes, warn80 = enabled, warn100 = enabled))
                            editor.apply()
                            globalGoal = minutes
                            globalAlerts = enabled
                            goalSettingsVersion++
                            if (minutes > 0) confirmGoalSaved(enabled)
                        },
                        onEditApp = { goalSheetId = it },
                        onAnalysis = { goMain(MainTab.ANALYSIS) }
                    )
                    detail == "local-data" -> LocalDataScreen(
                        busy = dataBusy || !focusRestored,
                        message = dataMessage,
                        onBack = { if (!dataBusy) detail = "" },
                        onExport = { uri ->
                            if (!dataBusy && focusRestored) {
                                dataBusy = true
                                dataMessage = ""
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            val json = localDataStore.exportJson()
                                            val stream = requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                                            stream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                                        }
                                        dataMessage = "JSON 파일을 저장했습니다."
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) {
                                        dataMessage = "파일 저장을 확인하지 못했습니다. 선택한 파일을 확인한 뒤 다시 시도해 주세요."
                                    } finally { dataBusy = false }
                                }
                            }
                        },
                        onClearGoalHistory = {
                            if (!dataBusy && focusRestored) {
                                dataBusy = true
                                dataMessage = ""
                                scope.launch {
                                    try {
                                        val saved = withContext(Dispatchers.IO) { localDataStore.clearGoalHistory() }
                                        dataMessage = if (saved) "과거 목표 이력을 삭제했습니다. 현재 목표는 유지됩니다."
                                            else "목표 이력 변경의 저장을 확인하지 못했습니다."
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { dataMessage = "목표 이력 삭제를 확인하지 못했습니다." }
                                    finally { goalSettingsVersion++; dataBusy = false }
                                }
                            }
                        },
                        onClearFocusHistory = {
                            if (!dataBusy && focusRestored && focusSessionId == null &&
                                !startInProgress && !finishInProgress && !pauseInProgress) {
                                dataBusy = true
                                dataMessage = ""
                                scope.launch {
                                    try {
                                        val removed = withContext(Dispatchers.IO) { localDataStore.clearFocusHistory() }
                                        if (removed == null) dataMessage = "진행 중인 집중 세션이 있어 삭제하지 않았습니다."
                                        else {
                                            refreshFocusMetrics()
                                            resultExperience = 0
                                            resultPoints = 0
                                            val validItem = GardenCatalog.placed(placedGardenItemId, experience).id
                                            placedGardenItemId = validItem
                                            prefs.edit().putString("placed_garden_item_id", validItem).apply()
                                            dataMessage = "집중 기록 ${removed}개와 연결된 보상을 삭제했습니다."
                                        }
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) {
                                        dataMessage = "집중 기록 삭제 결과를 확인하지 못했습니다. 기록을 다시 확인해 주세요."
                                    } finally { dataBusy = false }
                                }
                            }
                        }
                    )
                    detail == "hidden-apps" -> HiddenAppsScreen(
                        ids = excluded.filterValues { it }.keys.sorted(),
                        savedLabelFor = { id -> prefs.getString("goal_label.$id", null) },
                        onBack = { detail = "" },
                        onRestore = { id -> setAppHidden(id, false) }
                    )
                    detail == "permissions" -> key(reloadToken) { PermissionManagementScreen(
                        onBack = {detail = ""},
                        onUsageSettings = {openUsageSettings(context)},
                        onNotificationSettings = {openNotificationSettings(context)}
                    ) }
                    else -> when(restoredMainTab(tab)) {
                        MainTab.HOME -> HomeScreen(
                            state = usageState,
                            goals = goals,
                            excluded = excluded,
                            todayExperience = todayExperience,
                            totalExperience = experience,
                            globalGoal = globalGoal,
                            onGoals = { detail = "goals" },
                            onSetGoal = { goalSheetId = it.id },
                            onFocus = {goMain(MainTab.FOCUS)},
                            onAnalysis = {goMain(MainTab.ANALYSIS)},
                            onApp = { selectedAppId=it.id;selectedAppRecord=it;selectedAppPeriod="오늘";detail="app" },
                            onGarden = ::openGarden,
                            onReport = {goMain(MainTab.REPORT)},
                            onSettings = {goMain(MainTab.SETTINGS)},
                            onUsageSettings = {openUsageSettings(context)}, onRefresh = {reloadToken++}
                        )
                        MainTab.ANALYSIS -> tabStateHolder.SaveableStateProvider("analysis-tab") {
                            AnalysisScreen(
                                state = usageState,
                                excluded = excluded,
                                onApp = { app, period -> selectedAppId=app.id; selectedAppRecord=app; selectedAppPeriod=period;detail="app" }, onReport = {goMain(MainTab.REPORT)},
                                onUsageSettings = {openUsageSettings(context)}, onRefresh = {reloadToken++}
                            )
                        }
                        MainTab.REPORT -> tabStateHolder.SaveableStateProvider("report-tab") {
                            ReportScreen(
                            state = usageState,
                            excluded = excluded,
                            focusSummary = focusReport,
                            goalHistory = goalHistory, onGoals = { detail = "goals" },
                            onBack = null,
                            onApp = { app, period ->
                                selectedAppId = app.id
                                selectedAppRecord = app
                                selectedAppPeriod = period
                                detail = "app"
                            },
                            onUsageSettings = { openUsageSettings(context) },
                            onRefresh = { reloadToken++ }
                            )
                        }
                        MainTab.FOCUS -> {
                            if (focusGardenOpen) {
                                GardenScreen(
                                    experience = experience,
                                    points = growthPoints,
                                    placedItem = placedGardenItemId,
                                    onItem = { selectedGardenItemId = it.id },
                                    onFocus = { goMain(MainTab.FOCUS) }
                                )
                            } else {
                                FocusSetupScreen(
                                    onStart = ::startFocus,
                                    onGarden = ::openGarden,
                                    selectedDistractions = distraction.values.count { it },
                                    availableApps = (usageSnapshot?.last7?.apps.orEmpty() +
                                        usageSnapshot?.today?.apps.orEmpty()).distinctBy { it.id },
                                    selectedDistractionIds = distraction.filterValues { it }.keys,
                                    onDistractionChange = { id, selected ->
                                        distraction[id] = selected
                                        prefs.edit().putBoolean("distraction.$id", selected).apply()
                                    },
                                    usageAccessGranted = usageAccessGranted,
                                    completionNotificationsAllowed = remember(reloadToken) {
                                        FocusCompletionAlarm.notificationsAllowed(context)
                                    },
                                    onCompletionNotificationSettings = { openFocusCompletionSettings(context) }
                                )
                            }
                        }
                        MainTab.SETTINGS -> SettingsScreen(
                            theme = theme,
                            onTheme = { theme=it;prefs.edit().putString("theme",it).apply() },
                            onPermissions = {detail="permissions"},
                            onInfo = {showInfo=true},
                            onGoals = {detail="goals"},
                            onLocalData = { dataMessage = ""; detail = "local-data" },
                            onHiddenApps = { detail = "hidden-apps" }
                        )
                    }
                }
            }
        }
        if(goalSheetId.isNotEmpty()) {
            val app = listOfNotNull(usageSnapshot?.today, usageSnapshot?.last7, usageSnapshot?.last30)
                .flatMap { it.apps }.firstOrNull { it.id == goalSheetId }
                ?: if ((goals[goalSheetId] ?: 0) > 0) {
                    val label = prefs.getString("goal_label.$goalSheetId", goalSheetId) ?: goalSheetId
                    // Metadata-only fallback for editing an existing goal without usage access.
                    AppUsage(goalSheetId, label, "기타", 0, -1, "확인 불가",
                        label.take(1), 0xFF666666, goalSheetId)
                } else null
            if (app != null) GoalSheet(
                app=app,
                current=goals[app.id] ?: 60,
                initialWarn80 = warningAt80[app.id] ?: ((goals[app.id] ?: 0) > 0),
                initialWarn100 = warningAt100[app.id] ?: ((goals[app.id] ?: 0) > 0),
                initialDays=goalDays[app.id]
                    ?: GoalDayPolicy.fromLegacyEveryday(everydayGoal[app.id] ?: true),
                onSave = { minutes, warn80, warn100, days ->
                    val normalizedDays = GoalDayPolicy.normalize(days)
                    goals[app.id] = minutes
                    warningAt80[app.id] = warn80
                    warningAt100[app.id] = warn100
                    goalDays[app.id] = normalizedDays
                    everydayGoal[app.id] = normalizedDays != GoalDayPolicy.NONE
                    prefs.edit()
                        .putInt("goal.${app.id}", minutes)
                        .putBoolean("warn80.${app.id}", warn80)
                        .putBoolean("warn100.${app.id}", warn100)
                        .putInt("goalDays.${app.id}", normalizedDays)
                        .putBoolean("everyday.${app.id}", normalizedDays != GoalDayPolicy.NONE)
                        .putString("goal_label.${app.id}", app.name)
                        .also { editor -> GoalHistoryStore.record(prefs, editor, app.id,
                            GoalConfig(minutes, normalizedDays, warn80, warn100)) }
                        .apply()
                    goalSettingsVersion++
                    goalSheetId = ""
                    confirmGoalSaved(normalizedDays != GoalDayPolicy.NONE && (warn80 || warn100))
                },
                onClear = {
                    goals.remove(app.id)
                    warningAt80.remove(app.id)
                    warningAt100.remove(app.id)
                    everydayGoal.remove(app.id)
                    goalDays.remove(app.id)
                    prefs.edit().remove("goal.${app.id}").remove("warn80.${app.id}")
                        .remove("warn100.${app.id}").remove("everyday.${app.id}")
                        .remove("goalDays.${app.id}")
                        .also { editor -> GoalHistoryStore.record(prefs, editor, app.id, GoalConfig(0)) }
                        .apply()
                    goalSettingsVersion++
                    goalSheetId = ""
                },
                onDismiss = {goalSheetId=""}
            )
        }
        if (selectedGardenItemId.isNotEmpty()) {
            val item = GardenCatalog.items.firstOrNull { it.id == selectedGardenItemId }
            if (item != null) GardenItemSheet(
                item = item,
                experience = experience,
                placedItemId = GardenCatalog.placed(placedGardenItemId, experience).id,
                onDismiss = { selectedGardenItemId = "" },
                onSelect = {
                    if (GardenCatalog.canPlace(item.id, experience)) {
                        placedGardenItemId = item.id
                        prefs.edit().putString("placed_garden_item_id", item.id).apply()
                    }
                    selectedGardenItemId = ""
                }
            )
        }
        if(stopConfirm) AlertDialog(
            onDismissRequest = { stopConfirm = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title={Text("집중을 종료할까요?")},
            text = {
                Text(
                    if (com.haebi.focuslock.data.FocusRewardRules.qualifies(focusDuration, elapsedSeconds))
                        "보상 조건을 달성했습니다. 종료하면 기록과 보상이 저장됩니다."
                    else "현재 ${elapsedSeconds / 60}분 ${(elapsedSeconds % 60).toString().padStart(2, '0')}초 진행했습니다. " +
                        "지금 종료하면 보상 없이 기록됩니다."
                )
            },
            confirmButton={TextButton(onClick={finishFocus()}, enabled=!finishInProgress && !pauseInProgress){Text("종료")}},
            dismissButton={TextButton(onClick={stopConfirm=false}){Text("계속 집중")}}
        )
        if(showInfo) AlertDialog(
            onDismissRequest={showInfo=false},
            title={Text("FocusLock 구현 상태")},
            text={Text("Android 사용 통계와 앱별 권한 조회, 주기적 목표 경고, Room 집중 기록·보상 저장이 연결되었습니다. 다른 앱 강제 차단은 지원하지 않습니다.")},
            confirmButton={TextButton(onClick={showInfo=false}){Text("확인")}}
        )
    }
}
