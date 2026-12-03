package com.example.llama

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arm.aichat.harness.models.DownloadsModelWatcher
import com.arm.aichat.harness.models.DroppedModelCandidate
import com.arm.aichat.harness.models.HotSwapTelemetry
import com.arm.aichat.harness.models.InstalledModelMetadata
import com.arm.aichat.harness.models.ModelHotSwapper
import com.arm.aichat.harness.models.ModelRegistry
import com.arm.aichat.harness.models.ModelStorageManager
import com.arm.aichat.harness.models.RamPreflightReport
import com.arm.aichat.harness.video.AndroidMemoryProfiler
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModelManagerScreen(
    incomingUri: Uri? = null,
    onConsumeIncomingUri: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val storage = remember { ModelStorageManager(File(context.filesDir, "models")) }
    val hotSwapper = remember { ModelHotSwapper(storage) }

    var installedModels by remember { mutableStateOf<List<InstalledModelMetadata>>(emptyList()) }
    var droppedCandidates by remember { mutableStateOf<List<DroppedModelCandidate>>(emptyList()) }
    var isDropHovered by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var stageLabel by remember { mutableStateOf("Drop a quantized model (.gguf, .litertlm, .mlx, .bin)") }
    var copyProgress by remember { mutableFloatStateOf(0f) }
    var preflightReport by remember { mutableStateOf<RamPreflightReport?>(null) }
    var telemetry by remember { mutableStateOf<HotSwapTelemetry?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun refreshLists() {
        installedModels = storage.listInstalled()
        droppedCandidates = DownloadsModelWatcher.scanDroppedModels(context)
    }

    fun availableRamBytes(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        return if (info.availMem > 0L) info.availMem else 2L * 1024L * 1024L * 1024L
    }

    fun resolveUriNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "dropped-model.gguf"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to maxOf(1L, size)
    }

    fun ingestUri(uri: Uri) {
        if (isProcessing) return
        isProcessing = true
        errorMessage = null
        copyProgress = 0f

        scope.launch {
            runCatching {
                val (filename, sizeBytes) = resolveUriNameAndSize(uri)
                val outcome = hotSwapper.installAndActivateStream(
                    inputStreamProvider = {
                        context.contentResolver.openInputStream(uri)
                            ?: error("Unable to open dropped URI: $uri")
                    },
                    filename = filename,
                    fileSizeBytes = sizeBytes,
                    availableRamBytes = availableRamBytes(),
                    onStage = { stage -> stageLabel = stage.label },
                    onCopyProgress = { p -> copyProgress = p }
                )
                preflightReport = outcome.second
                telemetry = outcome.third
                stageLabel = "Active: ${outcome.first.displayName}"
                refreshLists()
            }.onFailure { err ->
                errorMessage = err.message ?: "Model import failed."
                stageLabel = "Import blocked"
            }
            isProcessing = false
        }
    }

    fun ingestFile(file: File) {
        if (isProcessing) return
        isProcessing = true
        errorMessage = null
        copyProgress = 0f

        scope.launch {
            runCatching {
                val outcome = hotSwapper.installAndActivate(
                    sourceFile = file,
                    availableRamBytes = availableRamBytes(),
                    onStage = { stage -> stageLabel = stage.label },
                    onCopyProgress = { p -> copyProgress = p }
                )
                preflightReport = outcome.second
                telemetry = outcome.third
                stageLabel = "Active: ${outcome.first.displayName}"
                refreshLists()
            }.onFailure { err ->
                errorMessage = err.message ?: "Model import failed."
                stageLabel = "Import blocked"
            }
            isProcessing = false
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { ingestUri(it) }
    }

    DisposableEffect(Unit) {
        refreshLists()
        val observer = runCatching {
            DownloadsModelWatcher.registerMediaStoreObserver(context) {
                refreshLists()
            }
        }.getOrNull()
        onDispose {
            observer?.let { context.contentResolver.unregisterContentObserver(it) }
        }
    }

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            ingestUri(incomingUri)
            onConsumeIncomingUri()
        }
    }

    val dragTarget = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                isDropHovered = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDropHovered = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                isDropHovered = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDropHovered = false
                val dragEvent = event.toAndroidDragEvent()
                val clip = dragEvent.clipData ?: return false
                val item = (0 until clip.itemCount).firstNotNullOfOrNull { idx -> clip.getItemAt(idx)?.uri }
                    ?: return false
                val perm = activity?.requestDragAndDropPermissions(dragEvent)
                ingestUri(item)
                perm?.release()
                return true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Telemetry HUD Pill
        Surface(
            shape = CircleShape,
            color = Color(0xFF0F172A),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0x40FFFFFF), CircleShape)
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Active: ${telemetry?.activeModelName ?: "None"}",
                    color = Color(0xFF93C5FD),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = String.format("RAM: %.1f MB", telemetry?.ramUsedMb ?: AndroidMemoryProfiler.currentUsedRamMb()),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = String.format("%.1f t/s", telemetry?.tokensPerSecond ?: 0.0),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text("Ctx: ${telemetry?.contextCap ?: 2048}", color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text("Offline Mode: ON", color = Color(0xFF34D399), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Prominent Drag-and-Drop Zone Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = if (isDropHovered) Color(0x2810B981) else Color(0x1E3B82F6),
                    shape = RoundedCornerShape(16.dp)
                )
                .border(
                    width = if (isDropHovered) 2.dp else 1.dp,
                    color = if (isDropHovered) Color(0xFF34D399) else Color(0xFF60A5FA),
                    shape = RoundedCornerShape(16.dp)
                )
                .dragAndDropTarget(
                    shouldStartDragAndDrop = { event ->
                        val desc = event.toAndroidDragEvent().clipDescription
                        desc == null || desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) || desc.mimeTypeCount > 0
                    },
                    target = dragTarget
                )
                .padding(18.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Drop Model Here (.gguf, .litertlm, .mlx, .bin)",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    text = "Drag from Android Files split-screen or drop onto the Android Emulator window (/sdcard/Download/).",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { openDocumentLauncher.launch(arrayOf("*/*")) }) {
                        Text("Pick Model File")
                    }
                    OutlinedButton(onClick = { refreshLists() }) {
                        Text("Scan Downloads")
                    }
                }
            }
        }

        // 4-Step Safety & Hot-Swap Status
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stageLabel, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (isProcessing) {
                    LinearProgressIndicator(progress = { copyProgress }, modifier = Modifier.fillMaxWidth())
                }
                preflightReport?.let { rep ->
                    Text(
                        text = rep.message,
                        color = if (rep.status.name == "REJECTED") Color(0xFFFCA5A5) else Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                }
                errorMessage?.let { err ->
                    Text(err, color = Color(0xFFFCA5A5), fontSize = 12.sp)
                }
            }
        }

        // Emulator / Downloads Detected Drops
        if (droppedCandidates.isNotEmpty()) {
            Text("Detected in Downloads / Emulator Drops", color = Color.White, fontWeight = FontWeight.Bold)
            droppedCandidates.forEach { candidate ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(candidate.file.name, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            Text(candidate.sourceLabel, color = Color(0xFF94A3B8), fontSize = 11.sp)
                        }
                        Button(onClick = { ingestFile(candidate.file) }) {
                            Text("Import")
                        }
                    }
                }
            }
        }

        // Installed Models
        Text("Installed App-Private Models", color = Color.White, fontWeight = FontWeight.Bold)
        if (installedModels.isEmpty()) {
            Text("No models installed yet.", color = Color(0xFF94A3B8), fontSize = 12.sp)
        } else {
            installedModels.forEach { model ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(model.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                text = "${model.format.displayName} • ${model.quantization} • Ctx ${model.contextCap} • SHA256 ${model.sha256.take(10)}",
                                color = Color(0xFF94A3B8),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    runCatching {
                                        telemetry = hotSwapper.activateInstalledModel(model) { stageLabel = it.label }
                                        stageLabel = "Active: ${model.displayName}"
                                    }.onFailure { errorMessage = it.message }
                                }
                            }) {
                                Text("Swap")
                            }
                            OutlinedButton(onClick = {
                                storage.deleteModel(model.modelId)
                                refreshLists()
                            }) {
                                Text("Del")
                            }
                        }
                    }
                }
            }
        }

        // Mid-Range Device Registry
        Text("Built-In Mid-Range SLM Registry (<= 4 GB RAM)", color = Color.White, fontWeight = FontWeight.Bold)
        ModelRegistry.midRangeProfiles.forEach { profile ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(profile.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("~${profile.approxSizeGb} GB", color = Color(0xFF60A5FA), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${profile.recommendedQuant} • Ctx ${profile.recommendedContextCap} • Min ${profile.minDeviceRamGb} GB RAM • ${profile.notes}",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
