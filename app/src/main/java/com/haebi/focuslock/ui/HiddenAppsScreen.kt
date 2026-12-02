package com.haebi.focuslock.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HiddenAppsScreen(
    ids: List<String>,
    savedLabelFor: (String) -> String?,
    onBack: () -> Unit,
    onRestore: (String) -> Unit
) {
    val packages = LocalContext.current.packageManager
    val installedLabels by produceState(emptyMap<String, String>(), packages, ids) {
        value = withContext(Dispatchers.IO) {
            ids.mapNotNull { id -> packages.hiddenAppLabel(id)?.let { id to it } }.toMap()
        }
    }

    AdaptiveScrollColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "뒤로") }
            Text("숨긴 앱 관리", style = MaterialTheme.typography.headlineMedium)
        }
        Text(
            "홈·사용 분석·리포트 목록에서 숨긴 앱을 다시 표시할 수 있습니다. 숨긴 앱의 사용 시간도 전체 사용 시간에 포함됩니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (ids.isEmpty()) {
            InfoState("숨긴 앱이 없습니다", "앱 상세 화면에서 숨긴 앱은 여기에 표시됩니다.")
        } else {
            FocusCard {
                ids.forEachIndexed { index, id ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val label = installedLabels[id] ?: savedLabelFor(id)?.takeIf { it.isNotBlank() } ?: id
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = FocusSpacing.minTouchTarget),
                        horizontalArrangement = Arrangement.spacedBy(FocusSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            if (label != id) {
                                Text(id, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        TextButton(
                            onClick = { onRestore(id) },
                            modifier = Modifier.heightIn(min = FocusSpacing.minTouchTarget)
                                .testTag("hidden-app-restore-$id")
                                .semantics { contentDescription = "$label 다시 표시" }
                        ) { Text("다시 표시") }
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun PackageManager.hiddenAppLabel(id: String): String? = try {
    val info = if (Build.VERSION.SDK_INT >= 33) {
        getApplicationInfo(id, PackageManager.ApplicationInfoFlags.of(0))
    } else {
        getApplicationInfo(id, 0)
    }
    getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: SecurityException) {
    null
}
