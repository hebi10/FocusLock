package com.haebi.focuslock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import com.haebi.focuslock.R
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.haebi.focuslock.data.AppUsage
import com.haebi.focuslock.data.UsageFormat
import com.haebi.focuslock.data.UsageLoadState
import com.haebi.focuslock.data.FocusSummary
import com.haebi.focuslock.data.GoalHistoryEvent
import com.haebi.focuslock.data.GoalHistoryPolicy

@Composable
internal fun ReportScreen(state: UsageLoadState, excluded: Map<String, Boolean>, focusSummary: FocusSummary, onBack: (() -> Unit)?, onApp: (AppUsage, String) -> Unit, onUsageSettings: () -> Unit, onRefresh: () -> Unit, goalHistory: List<GoalHistoryEvent> = emptyList(), onGoals: () -> Unit = {}) {
    var period by rememberSaveable { mutableStateOf("7일") }
    AdaptiveScrollColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "뒤로") }
            }
            Text("사용 리포트", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        PeriodSelector(listOf("7일", "30일"), period) { period = it }
        val snapshot = (state as? UsageLoadState.Ready)?.snapshot
        if (snapshot == null) {
            when (state) {
                UsageLoadState.PermissionRequired -> InfoState("사용 정보 접근 필요", "리포트를 보려면 Android 사용 정보 접근이 필요합니다.", "권한 설정 열기", onUsageSettings)
                UsageLoadState.Loading -> InfoState("기록 확인 중", "사용 정보를 불러오고 있습니다.")
                is UsageLoadState.Unavailable -> InfoState("사용 기록 확인 실패", state.reason, "다시 시도", onRefresh)
                else -> Unit
            }
        } else {
            val selected = snapshot.window(period)
            val visibleApps = selected.apps.filter { excluded[it.id] != true }
            FocusCard(contentPadding = 12.dp, contentSpacing = 6.dp) {
                Metric(
                    if (selected.apps.isEmpty()) "기록 미확인" else
                        UsageFormat.usageTimeLabel(selected.totalMinutes, selected.totalForegroundMillis),
                    "최근 ${period} 총 사용 시간"
                )
                snapshot.coverage?.let { coverage ->
                    Text(
                        coverage.description(selected.startDate, selected.endDate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ReferenceMeasurementNote(UsageComparisonPolicy.summary(snapshot, period),
                    UsageComparisonPolicy.partialTodayNotice + "\n" + UsageComparisonPolicy.foregroundNotice,
                    "reference-report-note")
            }
            FocusCard(contentPadding = 12.dp, contentSpacing = 6.dp) {
                SectionTitle("전체 사용 목표 리포트", "목표 관리", onGoals)
                GoalHistorySummary(goalHistory, GoalHistoryPolicy.TOTAL, snapshot, if (period == "30일") 30 else 7, showRing = true)
            }
            FocusCard(contentPadding = 12.dp, contentSpacing = 6.dp) {
                SectionTitle("사용 시간 추이")
                val recorded = snapshot.observedChart(period).orEmpty()
                val values = recorded.map { it ?: 0 }
                if (recorded.any { it != null }) {
                    val labels = if (period == "7일") listOf("6일 전", "5일 전", "4일 전", "3일 전", "2일 전", "어제", "오늘") else thirtyDayAxisLabels(values.size)
                    var savedIndex by rememberSaveable(period, selected.startDate.toString(), recorded.size) {
                        mutableIntStateOf(recorded.lastIndex)
                    }
                    val index = ChartSelectionPolicy.index(recorded.size, savedIndex)
                    if (period == "7일") {
                        ReferenceObservedLine(recorded, index, "reference-report-week-line")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("6일 전", "3일 전", "오늘").forEach { tick ->
                                Text(tick, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else BarChart(values, labels, (values.maxOrNull() ?: 1).coerceAtLeast(1), index, observed = recorded.map { it != null })
                    val day = selected.startDate.plusDays(index.toLong())
                    val dateLabel = day.format(DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN))
                    val valueLabel = recorded[index]?.let {
                        UsageFormat.usageTimeLabel(it, snapshot.dailyForegroundMillis[day] ?: 0L)
                    } ?: "기록 미확인"
                    Text("$dateLabel · $valueLabel", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("report-chart-selected"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FocusSpacing.xs)) {
                        OutlinedButton(onClick = { savedIndex = ChartSelectionPolicy.step(recorded.size, index, -1) },
                            enabled = index > 0,
                            modifier = Modifier.weight(1f).heightIn(min = FocusSpacing.minTouchTarget)
                                .testTag("report-chart-prev")) { Text("이전 날짜") }
                        OutlinedButton(onClick = { savedIndex = ChartSelectionPolicy.step(recorded.size, index, 1) },
                            enabled = index < recorded.lastIndex,
                            modifier = Modifier.weight(1f).heightIn(min = FocusSpacing.minTouchTarget)
                                .testTag("report-chart-next")) { Text("다음 날짜") }
                    }
                    Text("회색 짧은 선은 기록 미확인 날짜입니다. 0분으로 집계하지 않습니다.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (period == "30일") {
                        Text("가로축 숫자는 오늘 기준 며칠 전인지를 표시합니다. (0 = 오늘)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else Text("선택 기간의 일별 사용 기록이 없습니다.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FocusCard {
                SectionTitle("앱별 사용 변화")
                val changes = ReportChangePolicy.appChanges(snapshot, period, excluded)
                if (changes.isEmpty()) {
                    Text(
                        "동일 앱의 양 기간 기록이 충분하지 않아 증감 순위를 표시하지 않습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    changes.forEach { change ->
                        Text(
                            ReportChangePolicy.appChangeLabel(change),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = { onApp(change.app, period) }) {
                            Text(change.app.name + " 상세 보기")
                        }
                    }
                }
                Text(
                    ReportChangePolicy.sourceNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
             }
            FocusCard {
                SectionTitle("사용량 상위 앱")
                if (visibleApps.isEmpty()) Text(if (selected.apps.isEmpty()) "선택 기간의 앱 사용 기록이 없습니다." else "분석 제외 설정으로 표시할 앱이 없습니다.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                visibleApps.take(5).forEachIndexed { index, app ->
                    AppUsageRow(app, selected.totalForegroundMillis) { onApp(app, period) }
                    if(index < minOf(5, visibleApps.size) - 1) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        if (snapshot == null) {
            FocusCard {
                SectionTitle("전체 사용 목표 리포트", "목표 관리", onGoals)
                GoalHistorySummary(goalHistory, GoalHistoryPolicy.TOTAL, snapshot, if (period == "30일") 30 else 7)
            }
        }
        FocusCard {
            SectionTitle("집중 성과 · ${period}")
            val focus = focusSummary.forPeriod(period)
            if (focus.completedCount == 0) {
                Text("선택 기간에 완료된 집중 세션이 없습니다.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                InfoPairReport("완료 세션", "${focus.completedCount}회")
                InfoPairReport("완료 집중 시간", UsageFormat.minutesLabel(focus.minutes))
                InfoPairReport("획득 경험치", "${focus.experience} XP")
                Text("선택한 기간의 완료 기록만 집계합니다. 중단된 세션은 완료 횟수와 경험치에 포함하지 않습니다.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun InfoPairReport(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SettingsScreen(
    theme: String,
    onTheme: (String) -> Unit,
    onPermissions: () -> Unit,
    onInfo: () -> Unit,
    onGoals: () -> Unit = {},
    onLocalData: () -> Unit = {},
    onHiddenApps: () -> Unit
) {
    AdaptiveScrollColumn {
        PageTitle("설정")
        FocusCard(contentPadding = 12.dp, containerColor = MaterialTheme.colorScheme.primaryContainer, contentSpacing = 6.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(54.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    Text("FocusLock", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("FocusLock 0.3.0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Text(SettingsDisclosurePolicy.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        FocusCard(contentPadding = 12.dp, contentSpacing = 4.dp) {
            SettingRow("목표 관리", "전체 앱 사용 목표와 앱별 목표·이력", icon = Icons.Outlined.TrackChanges, onClick = onGoals)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingRow("알림 설정", "Android 앱 알림 및 목표 알림 채널", icon = Icons.Outlined.NotificationsNone, onClick = onPermissions)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingRow("사용 정보·알림 권한 관리", SettingsDisclosurePolicy.permissionSubtitle, icon = Icons.Outlined.LockOpen, onClick = onPermissions)
        }
        FocusCard(contentPadding = 12.dp, contentSpacing = 4.dp) {
            SectionTitle("화면")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Settings, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text("테마", style = MaterialTheme.typography.bodyMedium)
            }
            PeriodSelector(listOf("시스템", "라이트", "다크"), theme, onTheme)
        }
        FocusCard(contentPadding = 12.dp, contentSpacing = 4.dp) {
            SettingRow("데이터 관리", "로컬 기록 JSON 내보내기 및 종류별 삭제", icon = Icons.Outlined.Storage, onClick = onLocalData)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingRow("숨긴 앱 관리", "목록에서 숨긴 앱을 다시 표시합니다.", onClick = onHiddenApps)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingRow("현재 구현 범위", "사용 통계·목표 알림·집중 기록·정원 관리", icon = Icons.Outlined.Info, onClick = onInfo)
        }
        FocusCard {
            SectionTitle("알림")
            Text(SettingsDisclosurePolicy.alertNotice, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FocusCard {
            SectionTitle("데이터")
            Text(SettingsDisclosurePolicy.localDataNotice, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(SettingsDisclosurePolicy.deleteNotice, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FocusCard {
            SectionTitle("기능 범위")
            Text(SettingsDisclosurePolicy.limitsNotice, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun PermissionManagementScreen(onBack: () -> Unit, onUsageSettings: () -> Unit, onNotificationSettings: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val usageGranted = remember(refresh) { hasUsageAccess(context) }
    val notificationState = remember(refresh) { goalNotificationAvailability(context) }
    val notificationGranted = notificationState == GoalNotificationAvailability.READY
    AdaptiveScrollColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "뒤로") }
            Text("권한 관리", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { refresh++ }) { Icon(Icons.Outlined.Refresh, "권한 새로고침") }
        }
        InfoState("개인정보 보호", SettingsDisclosurePolicy.privacyNotice)
        FocusCard {
            SectionTitle("사용 정보 접근")
            Text(if(usageGranted) "현재 상태: 허용" else "현재 상태: 미허용", color = if(usageGranted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text("앱별 사용 통계를 조회하려면 Android 특수 앱 접근 권한이 필요합니다.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ActionButton("Android 사용 정보 접근 설정", onUsageSettings)
        }
        FocusCard {
            SectionTitle("알림")
            Text("현재 상태: " + notificationState.label, color = if(notificationGranted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Android 앱 알림과 목표 알림 채널이 모두 허용되어야 합니다.", style = MaterialTheme.typography.bodySmall)
            Text("앱별 목표 도달 알림을 받으려면 허용이 필요합니다. Android 백그라운드 제한으로 알림이 지연될 수 있습니다.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onNotificationSettings, modifier = Modifier.fillMaxWidth()) { Text("Android 알림 설정") }
            OutlinedButton(onClick = {
                runCatching { com.haebi.focuslock.data.GoalAlerts.ensureChannel(context) }
                openGoalChannelSettings(context)
            }, modifier = Modifier.fillMaxWidth()) { Text("목표 알림 채널 설정") }
            Text("제조사 절전 정책에 따라 15분 주기 확인보다 늦게 알림이 도착할 수 있습니다. 필요하면 Android 앱 배터리 설정을 확인해 주세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("Android 설정에서 돌아오면 권한 상태를 다시 확인합니다. 표시가 갱신되지 않으면 상단 새로고침을 눌러주세요.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun thirtyDayAxisLabels(count: Int): List<String> =
    List(count) { index ->
        if (index % 5 == 0 || index == count - 1) (count - index - 1).toString() else ""
    }
