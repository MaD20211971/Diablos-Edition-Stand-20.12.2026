package com.example.iptv.ui.components

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.iptv.data.model.PlaylistType
import com.example.iptv.data.parser.ImportedPlaylistCandidate
import com.example.iptv.data.parser.PlaylistExpiryStatus
import com.example.iptv.data.parser.PlaylistImportExtractor
import com.example.iptv.data.parser.PlaylistMetadataParser
import com.example.iptv.data.parser.PlaylistPhotoOcrEngine
import com.example.iptv.data.parser.VpnRequirementHelper
import com.example.iptv.ui.theme.AccentAmber
import com.example.iptv.ui.theme.AccentCyan
import com.example.iptv.ui.theme.AccentEmerald
import com.example.iptv.ui.theme.AccentRose
import com.example.iptv.ui.theme.BorderGlow
import com.example.iptv.ui.theme.DarkNavyCard
import com.example.iptv.ui.theme.DarkSurface
import com.example.iptv.ui.theme.DarkSurfaceElevated
import com.example.iptv.ui.theme.GoldDark
import com.example.iptv.ui.theme.GoldLight
import com.example.iptv.ui.theme.GoldPrimary
import com.example.iptv.ui.theme.ObsidianBlack
import com.example.iptv.ui.theme.TextMuted
import com.example.iptv.ui.theme.TextPrimary
import com.example.iptv.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PlaylistImportAssistantDialog(
    onDismiss: () -> Unit,
    onImportConfirmed: (candidates: List<ImportedPlaylistCandidate>, rawM3uText: String?, fileUri: Uri?) -> Unit,
    isEnglish: Boolean = false,
    initialTab: Int = 0
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) } // 0: Datei, 1: Copy & Paste, 2: Foto / Kamera
    var rawInputText by remember { mutableStateOf("") }
    var loadedFileName by remember { mutableStateOf<String?>(null) }
    var rawM3uContentHolder by remember { mutableStateOf<String?>(null) }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }

    // Photo / Camera OCR & QR states
    val hasCameraHardware = remember(context) { PlaylistPhotoOcrEngine.hasCameraHardware(context) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var cameraPermissionDenied by remember { mutableStateOf(false) }
    var ocrPreviewText by remember { mutableStateOf("") }
    var photoScanSummary by remember { mutableStateOf<String?>(null) }
    var photoScanError by remember { mutableStateOf<String?>(null) }

    val candidates = remember { mutableStateListOf<ImportedPlaylistCandidate>() }
    var candidatesVersion by remember { mutableIntStateOf(0) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var hasAnalyzed by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var hideExpired by remember { mutableStateOf(false) }

    fun processTextInBackground(text: String, fileName: String? = null, isDirectM3uContent: Boolean = false) {
        selectedFileUri = null
        if (text.isBlank()) {
            candidates.clear()
            candidatesVersion++
            hasAnalyzed = false
            rawM3uContentHolder = null
            return
        }

        isAnalyzing = true
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val defaultPrefix = fileName?.substringBeforeLast(".") ?: "Import"
                val extracted = PlaylistImportExtractor.extractFromText(
                    rawText = text,
                    defaultNamePrefix = defaultPrefix
                )
                withContext(Dispatchers.Main) {
                    candidates.clear()
                    candidates.addAll(extracted)
                    candidatesVersion++
                    hasAnalyzed = true
                    if (isDirectM3uContent || text.contains("#EXTM3U", ignoreCase = true)) {
                        rawM3uContentHolder = text
                    } else {
                        rawM3uContentHolder = null
                    }
                    isAnalyzing = false
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    isAnalyzing = false
                    hasAnalyzed = true
                }
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            isAnalyzing = true
            val fileName = uri.lastPathSegment ?: "playlist.txt"
            loadedFileName = fileName
            selectedFileUri = uri
            rawM3uContentHolder = null
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val defaultPrefix = fileName.substringBeforeLast(".")
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val extracted = if (inputStream != null) {
                        inputStream.use { stream ->
                            PlaylistImportExtractor.extractFromStream(
                                inputStream = stream,
                                defaultNamePrefix = defaultPrefix
                            )
                        }
                    } else emptyList()

                    withContext(Dispatchers.Main) {
                        candidates.clear()
                        candidates.addAll(extracted)
                        candidatesVersion++
                        hasAnalyzed = true
                        isAnalyzing = false
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        isAnalyzing = false
                        hasAnalyzed = true
                    }
                }
            }
        }
    }

    fun scanImagesWithOcr(uris: List<Uri>, sourceLabel: String) {
        if (uris.isEmpty()) return
        selectedTab = 2
        selectedFileUri = null
        photoScanError = null
        isAnalyzing = true
        photoScanSummary = if (isEnglish) {
            "Scanning ${uris.size} image(s) locally (OCR + QR)..."
        } else {
            "Analysiere ${uris.size} Bild(er) lokal (OCR + QR)..."
        }

        coroutineScope.launch(Dispatchers.Default) {
            try {
                val result = PlaylistPhotoOcrEngine.scanImageUris(context, uris)
                val extracted = if (result.normalizedText.isNotBlank()) {
                    PlaylistImportExtractor.extractFromText(
                        rawText = result.normalizedText,
                        defaultNamePrefix = sourceLabel
                    )
                } else {
                    emptyList()
                }
                PlaylistPhotoOcrEngine.cleanupTempCameraFiles(context)

                withContext(Dispatchers.Main) {
                    ocrPreviewText = result.normalizedText
                    candidates.clear()
                    candidates.addAll(extracted)
                    candidatesVersion++
                    rawM3uContentHolder = if (result.normalizedText.contains("#EXTM3U", ignoreCase = true)) {
                        result.normalizedText
                    } else {
                        null
                    }
                    hasAnalyzed = true
                    isAnalyzing = false
                    val qrSuffix = if (result.qrPayloads.isNotEmpty()) {
                        if (isEnglish) " • ${result.qrPayloads.size} QR code(s)" else " • ${result.qrPayloads.size} QR-Code(s)"
                    } else {
                        ""
                    }
                    photoScanSummary = if (isEnglish) {
                        "${result.processedImagesCount} image(s) scanned$qrSuffix • ${extracted.size} playlist(s) detected"
                    } else {
                        "${result.processedImagesCount} Bild(er) ausgewertet$qrSuffix • ${extracted.size} Playliste(n) erkannt"
                    }
                    if (result.normalizedText.isBlank()) {
                        photoScanError = if (isEnglish) {
                            "No readable text or QR code detected. Try a sharper photo or screenshot."
                        } else {
                            "Kein lesbarer Text oder QR-Code erkannt. Bitte schärferes Foto oder Screenshot verwenden."
                        }
                    }
                }
            } catch (e: Exception) {
                PlaylistPhotoOcrEngine.cleanupTempCameraFiles(context)
                withContext(Dispatchers.Main) {
                    isAnalyzing = false
                    hasAnalyzed = true
                    photoScanError = if (isEnglish) {
                        "Image scan failed: ${e.message ?: "Unknown error"}"
                    } else {
                        "Bildanalyse fehlgeschlagen: ${e.message ?: "Unbekannter Fehler"}"
                    }
                }
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val capturedUri = pendingCameraUri
        pendingCameraUri = null
        if (success && capturedUri != null) {
            scanImagesWithOcr(listOf(capturedUri), "Kamera")
        } else {
            PlaylistPhotoOcrEngine.cleanupTempCameraFiles(context)
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val (_, uri) = PlaylistPhotoOcrEngine.createTempCameraImageUri(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }.onFailure { err ->
            pendingCameraUri = null
            photoScanError = if (isEnglish) {
                "Could not open camera: ${err.message}"
            } else {
                "Kamera konnte nicht gestartet werden: ${err.message}"
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        if (granted) {
            cameraPermissionDenied = false
            launchCameraCapture()
        } else {
            cameraPermissionDenied = true
        }
    }

    val fallbackGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scanImagesWithOcr(uris.take(10), "Foto")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scanImagesWithOcr(uris, "Foto")
        }
    }

    fun triggerCameraScan() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            cameraPermissionDenied = false
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun triggerGalleryPhotoPick() {
        runCatching {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }.onFailure {
            runCatching {
                fallbackGalleryLauncher.launch("image/*")
            }.onFailure { err ->
                photoScanError = if (isEnglish) {
                    "Could not open photo gallery: ${err.message}"
                } else {
                    "Fotogalerie konnte nicht geöffnet werden: ${err.message}"
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .border(1.5.dp, GoldPrimary, RoundedCornerShape(20.dp))
                .testTag("playlist_import_assistant_dialog"),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // 1. Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(GoldLight, GoldDark)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("🪄", fontSize = 20.sp)
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isEnglish) "Batch Playlist Import" else "Massen-Playlist Import",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = GoldPrimary
                            )
                            Text(
                                text = if (isEnglish) "Registers MAC Portals (00:1A:79), Xtream & M3U without sync" else "Trägt MAC Portale, Xtream Konten & M3U Listen ohne Synchronisation ein",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Schließen",
                            tint = TextMuted
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 2. Tab Selection (Datei vs Copy & Paste vs Foto / Kamera)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurface)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tab1 = if (isEnglish) "📁 File (.txt/.m3u)" else "📁 Datei (.txt/.m3u)"
                    val tab2 = if (isEnglish) "📋 Copy & Paste" else "📋 Copy & Paste"
                    val tab3 = if (isEnglish) "📷 Photo / Camera" else "📷 Foto / Kamera"

                    listOf(tab1, tab2, tab3).forEachIndexed { index, label ->
                        val isSelected = selectedTab == index
                        val tabTag = when (index) {
                            0 -> "import_tab_file"
                            1 -> "import_tab_paste"
                            else -> "import_tab_photo"
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) GoldPrimary else Color.Transparent)
                                .clickable { selectedTab = index }
                                .padding(horizontal = 6.dp, vertical = 10.dp)
                                .testTag(tabTag),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) ObsidianBlack else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. Tab Content
                when (selectedTab) {
                    0 -> {
                        // File picker view
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, BorderGlow, RoundedCornerShape(12.dp))
                                .clickable { filePickerLauncher.launch("*/*") },
                            colors = CardDefaults.cardColors(containerColor = DarkSurfaceElevated)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(GoldPrimary.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FolderOpen,
                                        contentDescription = "File Picker",
                                        tint = GoldPrimary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = loadedFileName ?: if (isEnglish) "Tap to choose file (.txt, .m3u, .m3u8, .cfg)" else "Textdatei auf dem Gerät auswählen (.txt, .m3u, .cfg)",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (loadedFileName != null) AccentCyan else TextPrimary
                                    )
                                    Text(
                                        text = if (isAnalyzing) "Analysiere Datei im Hintergrund..." else if (loadedFileName != null) "Datei geladen – ${candidates.size} Playlisten extrahiert" else "Liest auch riesige Listen mit hunderten Accounts oder M3U Playlisten",
                                        fontSize = 11.sp,
                                        color = TextMuted
                                    )
                                }
                                Button(
                                    onClick = { filePickerLauncher.launch("*/*") },
                                    colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary)
                                ) {
                                    Text(
                                        text = if (loadedFileName != null) "Datei wechseln" else "Durchsuchen",
                                        color = ObsidianBlack,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        // Copy & Paste View
                        Column(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = rawInputText,
                                onValueChange = {
                                    rawInputText = it
                                    processTextInBackground(it)
                                },
                                label = { Text(if (isEnglish) "Paste MAC Portals, Xtream accounts or M3U links..." else "MAC Portale (URL + 00:1A:79:...), Xtream oder M3U hier einfügen...") },
                                placeholder = {
                                    Text(
                                        "Portal: http://server.com:8080/c/\nMAC: 00:1A:79:12:34:56\n\noder Xtream Host / User / Pass / M3U Link...",
                                        fontSize = 11.sp,
                                        color = TextMuted
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(115.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = GoldPrimary,
                                    unfocusedBorderColor = BorderGlow,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    focusedLabelColor = GoldLight,
                                    unfocusedLabelColor = TextMuted,
                                    focusedContainerColor = DarkSurface,
                                    unfocusedContainerColor = DarkSurface
                                ),
                                shape = RoundedCornerShape(10.dp)
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                if (clipboard != null && clipboard.hasPrimaryClip() && (clipboard.primaryClip?.itemCount ?: 0) > 0) {
                                                    val item = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                                                    if (!item.isNullOrBlank()) {
                                                        rawInputText = item
                                                        processTextInBackground(item)
                                                    }
                                                }
                                            } catch (e: Throwable) {
                                                e.printStackTrace()
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste", modifier = Modifier.size(14.dp), tint = GoldLight)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Zwischenablage einfügen", fontSize = 11.sp, color = TextPrimary)
                                    }

                                    if (rawInputText.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                rawInputText = ""
                                                candidates.clear()
                                                candidatesVersion++
                                                hasAnalyzed = false
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", tint = TextMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        // Photo / Camera Assistant (On-Device OCR + QR Code)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, BorderGlow, RoundedCornerShape(12.dp)),
                                colors = CardDefaults.cardColors(containerColor = DarkSurfaceElevated)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCodeScanner,
                                            contentDescription = null,
                                            tint = GoldPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (isEnglish) {
                                                "Photo & Screenshot Assistant (On-Device OCR + QR)"
                                            } else {
                                                "Foto- & Screenshot-Assistent (Lokal: OCR + QR)"
                                            },
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Text(
                                        text = if (isEnglish) {
                                            "Reads M3U links, Xtream logins, MAC Stalker portals (00:1A:79) & QR codes directly on your device."
                                        } else {
                                            "Liest M3U-Links, Xtream-Konten, MAC-Stalker-Portale (00:1A:79) & QR-Codes 100 % lokal auf dem Gerät aus."
                                        },
                                        fontSize = 11.sp,
                                        color = TextSecondary
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (hasCameraHardware) {
                                            Button(
                                                onClick = { triggerCameraScan() },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("photo_import_camera_button"),
                                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.CameraAlt,
                                                    contentDescription = if (isEnglish) "Camera photo" else "Kamera-Foto",
                                                    tint = ObsidianBlack,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (isEnglish) "Camera" else "Kamera",
                                                    color = ObsidianBlack,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Button(
                                            onClick = { triggerGalleryPhotoPick() },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("photo_import_gallery_button"),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (hasCameraHardware) AccentCyan else GoldPrimary
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PhotoLibrary,
                                                contentDescription = if (isEnglish) "Gallery / Screenshots" else "Galerie / Screenshots",
                                                tint = ObsidianBlack,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (isEnglish) "Gallery / Shots (1–10)" else "Galerie / Fotos (1–10)",
                                                color = ObsidianBlack,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    if (cameraPermissionDenied) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(DarkSurface)
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isEnglish) {
                                                    "Camera permission is required while using the app."
                                                } else {
                                                    "Kamera-Berechtigung („Bei Nutzung der App“) erforderlich."
                                                },
                                                fontSize = 11.sp,
                                                color = GoldLight,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching {
                                                        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                            data = Uri.parse("package:${context.packageName}")
                                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                        }
                                                        context.startActivity(settingsIntent)
                                                    }
                                                },
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Settings,
                                                    contentDescription = null,
                                                    tint = GoldLight,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = if (isEnglish) "Settings" else "Erlauben",
                                                    fontSize = 11.sp,
                                                    color = TextPrimary
                                                )
                                            }
                                        }
                                    }

                                    if (!photoScanSummary.isNullOrBlank()) {
                                        Text(
                                            text = photoScanSummary!!,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AccentEmerald
                                        )
                                    }
                                    if (!photoScanError.isNullOrBlank()) {
                                        Text(
                                            text = photoScanError!!,
                                            fontSize = 11.sp,
                                            color = GoldLight
                                        )
                                    }
                                }
                            }

                            if (ocrPreviewText.isNotBlank()) {
                                OutlinedTextField(
                                    value = ocrPreviewText,
                                    onValueChange = { updated ->
                                        ocrPreviewText = updated
                                        processTextInBackground(updated, fileName = "Foto-Scan")
                                    },
                                    label = {
                                        Text(
                                            if (isEnglish) {
                                                "Recognized OCR / QR text (editable for quick fixes)"
                                            } else {
                                                "Erkannter OCR- / QR-Text (hier bei Bedarf direkt korrigierbar)"
                                            },
                                            fontSize = 11.sp
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                        .testTag("photo_import_ocr_text_field"),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = GoldPrimary,
                                        unfocusedBorderColor = BorderGlow,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                        focusedLabelColor = GoldLight,
                                        unfocusedLabelColor = TextMuted,
                                        focusedContainerColor = DarkSurface,
                                        unfocusedContainerColor = DarkSurface
                                    ),
                                    shape = RoundedCornerShape(10.dp)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val cleaned = PlaylistPhotoOcrEngine.normalizeIptvOcrText(ocrPreviewText)
                                            ocrPreviewText = cleaned
                                            processTextInBackground(cleaned, fileName = "Foto-Scan")
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            tint = AccentCyan,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isEnglish) "Re-analyze" else "Neu analysieren",
                                            fontSize = 11.sp,
                                            color = TextPrimary
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            ocrPreviewText = ""
                                            photoScanSummary = null
                                            photoScanError = null
                                            candidates.clear()
                                            candidatesVersion++
                                            hasAnalyzed = false
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteSweep,
                                            contentDescription = if (isEnglish) "Clear" else "Leeren",
                                            tint = TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 4. Extraction Results Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (isAnalyzing) "🔍 Analysiere Playlisten..." else if (candidates.isNotEmpty()) "Erkannte Playlisten (${candidates.size})" else if (hasAnalyzed) "Keine gültigen Playlisten gefunden" else "Warte auf Datei, Text oder Foto...",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (candidates.isNotEmpty()) GoldPrimary else TextSecondary
                        )
                        if (isAnalyzing) {
                            Spacer(modifier = Modifier.width(8.dp))
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = GoldPrimary, strokeWidth = 2.dp)
                        }
                    }

                    if (candidates.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val allSelected = candidates.all { it.isSelected }
                            Text(
                                text = if (allSelected) "Alle abwählen" else "Alle auswählen",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentCyan,
                                modifier = Modifier
                                    .clickable {
                                        val newState = !allSelected
                                        candidates.forEachIndexed { i, c ->
                                            candidates[i] = c.copy(isSelected = newState)
                                        }
                                        candidatesVersion++
                                    }
                                    .padding(2.dp)
                            )
                        }
                    }
                }

                // 4b. Expiry Status Summary & Quick Actions
                if (candidates.isNotEmpty()) {
                    val nowMs = remember(candidatesVersion, hasAnalyzed) { System.currentTimeMillis() }
                    val expiryCounts = remember(candidatesVersion, nowMs) {
                        var valid = 0
                        var expiringSoon = 0
                        var expired = 0
                        candidates.forEach { c ->
                            when (c.resolveExpiryStatus(nowMs)) {
                                PlaylistExpiryStatus.VALID, PlaylistExpiryStatus.UNLIMITED -> valid++
                                PlaylistExpiryStatus.EXPIRING_SOON -> expiringSoon++
                                PlaylistExpiryStatus.EXPIRED -> expired++
                                PlaylistExpiryStatus.UNKNOWN -> Unit
                            }
                        }
                        Triple(valid, expiringSoon, expired)
                    }
                    val (validCount, soonCount, expiredCount) = expiryCounts
                    val hasAnyExpiryInfo = validCount > 0 || soonCount > 0 || expiredCount > 0

                    if (hasAnyExpiryInfo) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurfaceElevated)
                                .border(
                                    width = 1.dp,
                                    color = if (expiredCount > 0) AccentRose.copy(alpha = 0.6f)
                                    else if (soonCount > 0) AccentAmber.copy(alpha = 0.6f)
                                    else AccentEmerald.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isEnglish) "$validCount valid" else "$validCount gültig",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentEmerald
                                )
                                Text("•", fontSize = 11.sp, color = TextMuted)
                                Text(
                                    text = if (isEnglish) "$soonCount expiring soon" else "$soonCount bald fällig",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (soonCount > 0) AccentAmber else TextMuted
                                )
                                Text("•", fontSize = 11.sp, color = TextMuted)
                                Text(
                                    text = if (isEnglish) "$expiredCount expired" else "$expiredCount abgelaufen",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (expiredCount > 0) AccentRose else TextMuted
                                )
                            }

                            if (expiredCount > 0) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(AccentRose.copy(alpha = 0.16f))
                                            .border(1.dp, AccentRose.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                            .clickable {
                                                candidates.forEachIndexed { i, c ->
                                                    if (c.resolveExpiryStatus(nowMs) == PlaylistExpiryStatus.EXPIRED && c.isSelected) {
                                                        candidates[i] = c.copy(isSelected = false)
                                                    }
                                                }
                                                candidatesVersion++
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                            .testTag("deselect_expired_button")
                                    ) {
                                        Text(
                                            text = if (isEnglish) "Deselect expired" else "Abgelaufene abwählen",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentRose
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (hideExpired) GoldPrimary else DarkSurface)
                                            .border(
                                                1.dp,
                                                if (hideExpired) GoldLight else BorderGlow.copy(alpha = 0.45f),
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { hideExpired = !hideExpired }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                            .testTag("toggle_hide_expired_button")
                                    ) {
                                        Text(
                                            text = if (hideExpired) {
                                                if (isEnglish) "Show expired ($expiredCount)" else "Abgelaufene zeigen ($expiredCount)"
                                            } else {
                                                if (isEnglish) "Hide expired" else "Abgelaufene ausblenden"
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (hideExpired) ObsidianBlack else TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // 5. Candidates List (O(1) Index-Map für 1.000+ Playlisten ohne Scroll-Ruckler)
                val candidateIndexMap = remember(candidatesVersion) {
                    val map = HashMap<String, Int>(candidates.size * 2)
                    for (i in 0 until candidates.size) {
                        map[candidates[i].id] = i
                    }
                    map
                }
                val displayedCandidates = remember(candidatesVersion, searchQuery, hideExpired) {
                    val nowMs = System.currentTimeMillis()
                    candidates.filter { item ->
                        val matchesQuery = searchQuery.isBlank() ||
                            item.name.contains(searchQuery, ignoreCase = true) ||
                            item.url.contains(searchQuery, ignoreCase = true) ||
                            item.details.contains(searchQuery, ignoreCase = true) ||
                            item.accountStatus.contains(searchQuery, ignoreCase = true)
                        val matchesExpiry = !hideExpired || item.resolveExpiryStatus(nowMs) != PlaylistExpiryStatus.EXPIRED
                        matchesQuery && matchesExpiry
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DarkSurface)
                        .border(1.dp, BorderGlow.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(8.dp)
                ) {
                    if (displayedCandidates.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(
                                    imageVector = if (isAnalyzing) Icons.Default.Search else Icons.Default.Info,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = when {
                                        isAnalyzing -> if (isEnglish) "Scanning input..." else "Datei wird durchsucht..."
                                        candidates.isNotEmpty() && hideExpired && searchQuery.isBlank() ->
                                            if (isEnglish) "All entries are expired and currently hidden." else "Alle erkannten Einträge sind abgelaufen und ausgeblendet."
                                        candidates.isNotEmpty() ->
                                            if (isEnglish) "No entries match your filter." else "Keine Einträge entsprechen dem aktuellen Filter."
                                        hasAnalyzed ->
                                            if (isEnglish) "No MAC Portal, Xtream, or M3U credentials detected." else "Im Text wurden keine MAC Portal-, Xtream- oder M3U-Zugangsdaten erkannt."
                                        else ->
                                            if (isEnglish) "Choose a text file (.txt/.m3u) or paste MAC Portal / Xtream credentials." else "Wähle eine Textdatei (.txt/.m3u) oder füge MAC Portal / Xtream Zugangsdaten ein."
                                    },
                                    fontSize = 12.sp,
                                    color = TextMuted,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                if (candidates.isNotEmpty() && hideExpired) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = if (isEnglish) "Show expired entries" else "Abgelaufene wieder anzeigen",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = GoldPrimary,
                                        modifier = Modifier
                                            .clickable { hideExpired = false }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(
                                items = displayedCandidates,
                                key = { _, item -> item.id },
                                contentType = { _, _ -> "candidate_card" }
                            ) { index, candidate ->
                                val origIndex = candidateIndexMap[candidate.id] ?: index
                                CandidateItemCard(
                                    index = index,
                                    candidate = candidate,
                                    isEnglish = isEnglish,
                                    onSelectionChanged = { isSel ->
                                        if (origIndex in 0 until candidates.size) {
                                            candidates[origIndex] = candidate.copy(isSelected = isSel)
                                            candidatesVersion++
                                        }
                                    },
                                    onNameChanged = { newName ->
                                        if (origIndex in 0 until candidates.size) {
                                            candidate.name = newName
                                            candidates[origIndex] = candidate.copy(name = newName)
                                            candidatesVersion++
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 6. Action Footer (Import into database)
                val selectedCount = candidates.count { it.isSelected }
                Button(
                    onClick = {
                        if (selectedCount > 0) {
                            onImportConfirmed(candidates.toList(), rawM3uContentHolder, selectedFileUri)
                            onDismiss()
                        }
                    },
                    enabled = selectedCount > 0 && !isAnalyzing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("confirm_import_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        disabledContainerColor = DarkSurfaceElevated
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (selectedCount > 0) ObsidianBlack else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (selectedCount > 0) "✅ $selectedCount Playliste(n) / Portale eintragen (ohne Sync)" else "Mindestens 1 Playliste auswählen",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selectedCount > 0) ObsidianBlack else TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateItemCard(
    index: Int,
    candidate: ImportedPlaylistCandidate,
    isEnglish: Boolean = false,
    onSelectionChanged: (Boolean) -> Unit,
    onNameChanged: (String) -> Unit
) {
    val (typeColor, typeLabel) = when (candidate.type) {
        PlaylistType.XTREAM_CODES -> Pair(AccentEmerald, "XTREAM CODES")
        PlaylistType.MAC_PORTAL -> Pair(GoldPrimary, "MAC PORTAL")
        PlaylistType.M3U_URL -> Pair(AccentCyan, "M3U WEB-URL")
        PlaylistType.M3U_FILE -> Pair(Color(0xFFFF5A36), "M3U DATEI")
    }

    val expiryStatus = remember(
        candidate.expiresAtMs,
        candidate.isUnlimitedExpiry,
        candidate.accountStatus
    ) {
        candidate.resolveExpiryStatus()
    }
    val expiryBadgeText = remember(
        candidate.expiresAtMs,
        candidate.isUnlimitedExpiry,
        candidate.accountStatus,
        isEnglish
    ) {
        PlaylistMetadataParser.formatExpiryBadge(
            expiresAtMs = candidate.expiresAtMs,
            isUnlimitedExpiry = candidate.isUnlimitedExpiry,
            accountStatus = if (candidate.isExpired && candidate.accountStatus.isBlank()) "Expired" else candidate.accountStatus,
            isEnglish = isEnglish
        )
    }
    val connectionsText = remember(candidate.activeConnections, candidate.maxConnections) {
        when {
            candidate.maxConnections > 0 && candidate.activeConnections > 0 ->
                "Cons: ${candidate.activeConnections}/${candidate.maxConnections}"
            candidate.maxConnections > 0 ->
                "Max Cons: ${candidate.maxConnections}"
            else -> null
        }
    }

    val borderColor = when (expiryStatus) {
        PlaylistExpiryStatus.EXPIRED -> AccentRose.copy(alpha = 0.85f)
        PlaylistExpiryStatus.EXPIRING_SOON -> AccentAmber.copy(alpha = 0.85f)
        else -> if (candidate.isSelected) typeColor.copy(alpha = 0.7f) else BorderGlow.copy(alpha = 0.3f)
    }
    val containerColor = when (expiryStatus) {
        PlaylistExpiryStatus.EXPIRED -> AccentRose.copy(alpha = 0.12f)
        PlaylistExpiryStatus.EXPIRING_SOON -> AccentAmber.copy(alpha = 0.08f)
        else -> if (candidate.isSelected) DarkNavyCard else DarkSurfaceElevated
    }
    val expiryBadgeColor = when (expiryStatus) {
        PlaylistExpiryStatus.EXPIRED -> AccentRose
        PlaylistExpiryStatus.EXPIRING_SOON -> AccentAmber
        PlaylistExpiryStatus.VALID, PlaylistExpiryStatus.UNLIMITED -> AccentEmerald
        PlaylistExpiryStatus.UNKNOWN -> TextMuted
    }

    val formattedName = remember(candidate.name, candidate.type) {
        com.example.iptv.data.model.formatPlaylistDisplayName(candidate.name, candidate.type)
    }
    val vpnBadgeCode = remember(candidate.url, candidate.name, candidate.requiresVpn, candidate.vpnCountry) {
        val (isVpn, detectedCountry) = VpnRequirementHelper.detectVpnRequirement(candidate.url, candidate.name)
        if (candidate.requiresVpn || isVpn) {
            VpnRequirementHelper.extractCountryCode(candidate.name)
                ?: if (candidate.vpnCountry.isNotBlank()) candidate.vpnCountry else detectedCountry
        } else null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(
                width = if (expiryStatus == PlaylistExpiryStatus.EXPIRED || expiryStatus == PlaylistExpiryStatus.EXPIRING_SOON) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp)
            ),
        colors = CardDefaults.cardColors(
            containerColor = containerColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = candidate.isSelected,
                onCheckedChange = { onSelectionChanged(it) },
                colors = CheckboxDefaults.colors(
                    checkedColor = if (expiryStatus == PlaylistExpiryStatus.EXPIRED) AccentRose else GoldPrimary,
                    checkmarkColor = ObsidianBlack,
                    uncheckedColor = if (expiryStatus == PlaylistExpiryStatus.EXPIRED) AccentRose.copy(alpha = 0.8f) else TextMuted
                )
            )

            Spacer(modifier = Modifier.width(4.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(GoldPrimary.copy(alpha = 0.2f))
                            .border(0.5.dp, GoldPrimary, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "#${index + 1}",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = GoldPrimary
                        )
                    }

                    if (vpnBadgeCode != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(GoldPrimary)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "🔒 $vpnBadgeCode",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ObsidianBlack
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Text(
                        text = formattedName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (expiryStatus == PlaylistExpiryStatus.EXPIRED) TextPrimary.copy(alpha = 0.85f) else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(typeColor.copy(alpha = 0.2f))
                            .border(0.5.dp, typeColor, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = typeLabel,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = typeColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                // Standardized 1-line detail info with clean shortened URL
                val cleanUrl = com.example.iptv.data.model.formatShortDisplayUrl(candidate.url, 26)
                val detailText = when (candidate.type) {
                    PlaylistType.XTREAM_CODES -> "Server: $cleanUrl | User: ${candidate.username}"
                    PlaylistType.MAC_PORTAL -> "Portal: $cleanUrl | MAC: ${candidate.macAddress}"
                    PlaylistType.M3U_URL -> cleanUrl
                    PlaylistType.M3U_FILE -> candidate.details
                }
                Text(
                    text = detailText,
                    fontSize = 11.sp,
                    color = if (candidate.type == PlaylistType.MAC_PORTAL) AccentCyan else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val statusMeta = candidate.accountStatus.takeIf { it.isNotBlank() }
                if (expiryBadgeText != null || statusMeta != null || connectionsText != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (expiryBadgeText != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(expiryBadgeColor.copy(alpha = 0.18f))
                                    .border(0.8.dp, expiryBadgeColor.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = expiryBadgeText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = expiryBadgeColor
                                )
                            }
                        }
                        if (statusMeta != null) {
                            Text(
                                text = "Status: $statusMeta",
                                fontSize = 10.sp,
                                color = if (expiryStatus == PlaylistExpiryStatus.EXPIRED) AccentRose else TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (connectionsText != null) {
                            Text(
                                text = connectionsText,
                                fontSize = 10.sp,
                                color = TextMuted,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
