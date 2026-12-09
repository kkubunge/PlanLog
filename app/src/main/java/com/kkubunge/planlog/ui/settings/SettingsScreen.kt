package com.kkubunge.planlog.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.kkubunge.planlog.BuildConfig
import com.kkubunge.planlog.data.PlanLogRepository
import com.kkubunge.planlog.model.AppSettings
import com.kkubunge.planlog.model.BackupImportResult
import com.kkubunge.planlog.model.SetupPayload
import com.kkubunge.planlog.model.SyncStatus
import com.kkubunge.planlog.ui.components.UpdateCenterCard
import com.kkubunge.planlog.update.RemoteVersionInfo
import com.kkubunge.planlog.update.UpdateUiState
import com.kkubunge.planlog.util.SetupCodeCodec
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    syncStatus: SyncStatus,
    repository: PlanLogRepository,
    updateState: UpdateUiState,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onStartUpdate: (RemoteVersionInfo) -> Unit,
    onRetryInstall: (RemoteVersionInfo, String) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onExportJson: () -> String,
    onImportJson: (String) -> Result<BackupImportResult>,
    onResetData: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var syncRepoInput by remember(settings.syncRepo) { mutableStateOf(settings.syncRepo) }
    var syncBranchInput by remember(settings.syncBranch) { mutableStateOf(settings.syncBranch) }
    var syncTokenInput by remember(settings.syncToken) { mutableStateOf(settings.syncToken) }
    var deviceNameInput by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var showToken by remember { mutableStateOf(false) }
    var isTestingSync by remember { mutableStateOf(false) }
    var syncFeedback by remember { mutableStateOf<String?>(null) }

    var tourKeyInput by remember(settings.customTourApiKey) { mutableStateOf(settings.customTourApiKey) }
    var geminiKeyInput by remember(settings.customGeminiApiKey) { mutableStateOf(settings.customGeminiApiKey) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                title = { Text("설정 및 업데이트", fontWeight = FontWeight.Bold) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "PC ↔ 폰 실시간 동기화 (GitHub 비공개 저장소)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "여행 일정은 본인의 비공개 저장소(예: kkubunge/PlanLog-Data)에 안전하게 저장되며, PC 웹(${BuildConfig.WEB_APP_URL})과 양방향 동기화됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OutlinedTextField(
                            value = syncRepoInput,
                            onValueChange = { syncRepoInput = it },
                            label = { Text("데이터 저장소 (owner/repo)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = syncBranchInput,
                                onValueChange = { syncBranchInput = it },
                                label = { Text("브랜치") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = deviceNameInput,
                                onValueChange = { deviceNameInput = it },
                                label = { Text("기기 이름") },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f),
                            )
                        }

                        OutlinedTextField(
                            value = syncTokenInput,
                            onValueChange = { syncTokenInput = it },
                            label = { Text("GitHub Personal Access Token") },
                            singleLine = true,
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "토큰 보기",
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        val displaySyncMsg = syncFeedback ?: when (syncStatus) {
                            is SyncStatus.Success -> "연결됨 · 총 ${syncStatus.tripCount}개 여행 동기화 완료"
                            is SyncStatus.Error -> syncStatus.message
                            is SyncStatus.Syncing -> syncStatus.message
                            is SyncStatus.NeedsConfig -> "PC 웹에서 연결 코드를 복사해 붙여넣거나 토큰을 입력해 주세요."
                            is SyncStatus.Idle -> "동기화 대기 중"
                        }
                        Text(
                            text = displaySyncMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (syncStatus is SyncStatus.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )

                        Button(
                            enabled = !isTestingSync,
                            onClick = {
                                if (syncTokenInput.isBlank()) {
                                    Toast.makeText(context, "GitHub 토큰을 입력해 주세요.", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                scope.launch {
                                    isTestingSync = true
                                    syncFeedback = null
                                    repository.testSyncConnection(syncRepoInput, syncTokenInput).fold(
                                        onSuccess = { info ->
                                            repository.updateSettings { s ->
                                                s.copy(
                                                    syncRepo = info.fullName,
                                                    syncBranch = syncBranchInput.ifBlank { info.defaultBranch },
                                                    syncToken = syncTokenInput.trim(),
                                                    deviceName = deviceNameInput.trim(),
                                                )
                                            }
                                            val res = repository.syncNow()
                                            isTestingSync = false
                                            syncFeedback = res.fold(
                                                onSuccess = { cnt -> "연결 및 동기화 완료 (${cnt}개 여행)" },
                                                onFailure = { e -> "연결 성공 · 동기화 참고: ${e.message}" },
                                            )
                                        },
                                        onFailure = { err ->
                                            isTestingSync = false
                                            syncFeedback = err.message ?: "연결 테스트 실패"
                                        },
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isTestingSync) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("연결 테스트 및 저장 · 즉시 동기화")
                        }

                        OutlinedButton(
                            enabled = !isTestingSync,
                            onClick = {
                                if (syncTokenInput.isBlank()) {
                                    Toast.makeText(context, "먼저 GitHub 토큰을 입력해 주세요.", Toast.LENGTH_SHORT).show()
                                    return@OutlinedButton
                                }
                                scope.launch {
                                    isTestingSync = true
                                    repository.createPrivateSyncRepo(syncRepoInput, syncTokenInput).fold(
                                        onSuccess = { info ->
                                            syncRepoInput = info.fullName
                                            syncBranchInput = info.defaultBranch
                                            repository.updateSettings { s ->
                                                s.copy(
                                                    syncRepo = info.fullName,
                                                    syncBranch = info.defaultBranch,
                                                    syncToken = syncTokenInput.trim(),
                                                    deviceName = deviceNameInput.trim(),
                                                )
                                            }
                                            repository.syncNow()
                                            isTestingSync = false
                                            syncFeedback = "비공개 저장소 생성 및 연결 완료 (${info.fullName})"
                                        },
                                        onFailure = { err ->
                                            isTestingSync = false
                                            syncFeedback = err.message ?: "저장소 생성 실패"
                                        },
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("비공개 저장소 자동 생성")
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                                    val payload = SetupCodeCodec.decode(clipText)
                                    if (payload == null) {
                                        Toast.makeText(context, "클립보드에 유효한 PlanLog 연결 코드가 없습니다.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        syncRepoInput = payload.repo
                                        syncBranchInput = payload.branch
                                        syncTokenInput = payload.token
                                        repository.applySetupPayload(payload)
                                        scope.launch {
                                            val res = repository.syncNow()
                                            syncFeedback = res.fold(
                                                onSuccess = { cnt -> "빠른 연결 및 동기화 완료 (${cnt}건)" },
                                                onFailure = { e -> "설정 적용됨 · ${e.message}" },
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("코드 붙여넣기")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (syncTokenInput.isBlank()) {
                                        Toast.makeText(context, "먼저 토큰을 입력해 주세요.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val link = SetupCodeCodec.encodeToDeepLink(
                                            SetupPayload(
                                                repo = syncRepoInput.ifBlank { BuildConfig.DEFAULT_DATA_REPO },
                                                branch = syncBranchInput.ifBlank { BuildConfig.DEFAULT_DATA_BRANCH },
                                                token = syncTokenInput.trim(),
                                            ),
                                        )
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("PlanLog Setup", link))
                                        Toast.makeText(context, "연결 코드를 클립보드에 복사했습니다.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("내 코드 복사")
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("앱 복귀 시 자동 동기화", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "앱을 열거나 전환할 때 PC에서 수정한 일정을 자동으로 가져옵니다.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.autoSyncOnResume,
                                onCheckedChange = { enabled ->
                                    onUpdateSettings { it.copy(autoSyncOnResume = enabled) }
                                },
                            )
                        }
                    }
                }
            }

            item {
                UpdateCenterCard(
                    updateState = updateState,
                    autoCheckOnLaunch = settings.autoCheckUpdates,
                    onCheckUpdate = onCheckUpdate,
                    onStartUpdate = onStartUpdate,
                    onRetryInstall = onRetryInstall,
                    onOpenPermissionSettings = onOpenPermissionSettings,
                    onToggleAutoCheck = { enabled ->
                        onUpdateSettings { it.copy(autoCheckUpdates = enabled) }
                    },
                )
            }

            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("장소 검색 & AI API 키", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = buildString {
                                append("• 한국관광공사 키: ")
                                append(if (BuildConfig.DEFAULT_TOUR_API_KEY.isNotBlank()) "기본 키 내장됨" else "미설정")
                                append("\n• Gemini AI 키: ")
                                append(if (BuildConfig.DEFAULT_GEMINI_API_KEY.isNotBlank()) "기본 키 내장됨" else "미설정")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = tourKeyInput,
                            onValueChange = { tourKeyInput = it },
                            label = { Text("커스텀 한국관광공사 API 키 (선택)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = geminiKeyInput,
                            onValueChange = { geminiKeyInput = it },
                            label = { Text("커스텀 Gemini API 키 (선택)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        customTourApiKey = tourKeyInput.trim(),
                                        customGeminiApiKey = geminiKeyInput.trim(),
                                    )
                                }
                                statusMessage = "API 키 설정을 저장했습니다."
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("API 키 저장")
                        }
                    }
                }
            }

            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("기본 이동 수단", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "새 장소 추가 및 PDF 일정표 출력 시 기본으로 사용할 이동 수단을 선택합니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val modeOptions = listOf(
                            "transit" to "대중교통",
                            "driving" to "차량",
                            "walking" to "도보",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            modeOptions.forEach { (mode, label) ->
                                FilterChip(
                                    selected = settings.defaultTravelMode == mode,
                                    onClick = {
                                        onUpdateSettings { it.copy(defaultTravelMode = mode) }
                                        statusMessage = "기본 이동 수단을 '${label}'으로 변경했습니다."
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("여행 데이터 백업 및 관리", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val jsonStr = onExportJson()
                                        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                        val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                        val backupFile = File(exportsDir, "PlanLog_backup_$ts.json")
                                        backupFile.writeText(jsonStr, Charsets.UTF_8)
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            backupFile,
                                        )
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(Intent.EXTRA_SUBJECT, "PlanLog 여행 데이터 백업 ($ts)")
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "PlanLog 백업 파일 공유"))
                                    }.onFailure { err ->
                                        statusMessage = "백업 파일 생성 실패: ${err.message}"
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("백업 파일 공유")
                            }
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("JSON 가져오기")
                            }
                        }
                        TextButton(
                            onClick = { showResetConfirm = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("샘플 일정으로 초기화")
                        }
                        if (!statusMessage.isNullOrBlank()) {
                            Text(
                                text = statusMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var jsonInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("백업 JSON 가져오기") },
            text = {
                OutlinedTextField(
                    value = jsonInput,
                    onValueChange = { jsonInput = it },
                    label = { Text("백업 JSON 붙여넣기") },
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportJson(jsonInput).fold(
                            onSuccess = { res ->
                                statusMessage = "여행 ${res.importedTrips}건 · 북마크 ${res.importedBookmarks}건을 불러왔습니다."
                            },
                            onFailure = { err -> statusMessage = "가져오기 실패: ${err.message}" },
                        )
                        showImportDialog = false
                    },
                ) { Text("불러오기") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("취소") }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("데이터 초기화") },
            text = { Text("모든 여행 일정과 북마크를 초기 샘플 상태로 되돌릴까요? (GitHub 동기화 저장소에도 반영됩니다)") },
            confirmButton = {
                Button(
                    onClick = {
                        onResetData()
                        statusMessage = "기본 샘플 일정으로 초기화했습니다."
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("초기화") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("취소") }
            },
        )
    }
}
