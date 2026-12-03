package com.example.ui.viewmodel

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.ai.AiContentTone
import com.example.data.ai.AiGenerationState
import com.example.data.ai.AiService
import com.example.data.db.DownloadItem
import com.example.data.download.DownloadControlHandle
import com.example.data.download.DownloadPausedException
import com.example.data.engine.DeviceHardwareCapabilities
import com.example.data.engine.EffectiveRenderTier
import com.example.data.engine.PerformanceMode
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.ActiveDownload
import com.example.data.model.DownloadQuality
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionState
import com.example.data.model.VideoMetadata
import com.example.data.repository.DeleteOutcome
import com.example.data.repository.DownloadRepository
import com.example.data.update.AppUpdateInfo
import com.example.data.update.UpdateManager
import com.example.ui.util.FormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

enum class AppTab {
    DOWNLOADER,
    AI_STUDIO,
    LIBRARY,
    SETTINGS
}

data class BatchDownloadState(
    val isRunning: Boolean = false,
    val totalCount: Int = 0,
    val currentIndex: Int = 0,
    val currentStatus: String = "",
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val isFinished: Boolean = false
) {
    val progressFraction: Float
        get() = if (totalCount <= 0) 0f else ((completedCount + failedCount).toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
}

data class RecentLinkEntry(
    val url: String,
    val title: String,
    val author: String,
    val resolutionBadge: String,
    val timestampMs: Long
)

private data class PendingDownloadTask(
    val metadata: VideoMetadata,
    val quality: DownloadQuality,
    val filename: String,
    val downloadUrl: String,
    val separateAudioUrl: String,
    val specLabel: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("tiksave_prefs", Context.MODE_PRIVATE)
    private val repository = DownloadRepository(application)
    val updateManager = UpdateManager(application)

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _clipboardDetectedUrl = MutableStateFlow<String?>(null)
    val clipboardDetectedUrl: StateFlow<String?> = _clipboardDetectedUrl.asStateFlow()

    private val _extractionState = MutableStateFlow<ExtractionState>(ExtractionState.Idle)
    val extractionState: StateFlow<ExtractionState> = _extractionState.asStateFlow()

    private val _activeDownload = MutableStateFlow<ActiveDownload?>(null)
    val activeDownload: StateFlow<ActiveDownload?> = _activeDownload.asStateFlow()

    private val _isDownloadModalVisible = MutableStateFlow(false)
    val isDownloadModalVisible: StateFlow<Boolean> = _isDownloadModalVisible.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    private val _selectedQuality = MutableStateFlow(DownloadQuality.HD_STANDARD)
    val selectedQuality: StateFlow<DownloadQuality> = _selectedQuality.asStateFlow()

    private val _currentTab = MutableStateFlow(AppTab.DOWNLOADER)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _previewingMedia = MutableStateFlow<Pair<String, String>?>(null)
    val previewingMedia: StateFlow<Pair<String, String>?> = _previewingMedia.asStateFlow()

    private val _previewAdaptationNote = MutableStateFlow(Pair(false, ""))
    val previewAdaptationNote: StateFlow<Pair<Boolean, String>> = _previewAdaptationNote.asStateFlow()

    private val _updateInfo = MutableStateFlow<AppUpdateInfo?>(null)
    val updateInfo: StateFlow<AppUpdateInfo?> = _updateInfo.asStateFlow()

    private val _isCheckingForUpdates = MutableStateFlow(false)
    val isCheckingForUpdates: StateFlow<Boolean> = _isCheckingForUpdates.asStateFlow()

    private val _isDownloadingUpdate = MutableStateFlow(false)
    val isDownloadingUpdate: StateFlow<Boolean> = _isDownloadingUpdate.asStateFlow()

    private val _isInstallingUpdate = MutableStateFlow(false)
    val isInstallingUpdate: StateFlow<Boolean> = _isInstallingUpdate.asStateFlow()

    private val _updateDownloadProgress = MutableStateFlow(0f)
    val updateDownloadProgress: StateFlow<Float> = _updateDownloadProgress.asStateFlow()

    private val _deviceCapabilities = MutableStateFlow(
        DeviceHardwareCapabilities(
            supportsHevcHw = true,
            supportsAv1Hw = false,
            supportsH264Hw = true,
            supports8kHwDecode = false,
            supports4kHwDecode = false,
            supportsHdr10 = false,
            recommendedParallelConnections = 2,
            maxCodecSummary = "Probing GPU/RAM..."
        )
    )
    val deviceCapabilities: StateFlow<DeviceHardwareCapabilities> = _deviceCapabilities.asStateFlow()

    private val _performanceMode = MutableStateFlow(
        runCatching {
            PerformanceMode.valueOf(prefs.getString("performance_mode", PerformanceMode.AUTO.name) ?: PerformanceMode.AUTO.name)
        }.getOrDefault(PerformanceMode.AUTO)
    )
    val performanceMode: StateFlow<PerformanceMode> = _performanceMode.asStateFlow()

    val effectiveTier: StateFlow<EffectiveRenderTier> = combine(_performanceMode, _deviceCapabilities) { mode, caps ->
        UltraVideoEngine.resolveEffectiveTier(mode, caps)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UltraVideoEngine.resolveEffectiveTier(_performanceMode.value, _deviceCapabilities.value)
    )

    val isLiteMode: StateFlow<Boolean> = effectiveTier
        .map { it == EffectiveRenderTier.LITE }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = effectiveTier.value == EffectiveRenderTier.LITE
        )

    private val _recentLinks = MutableStateFlow<List<RecentLinkEntry>>(loadRecentLinks())
    val recentLinks: StateFlow<List<RecentLinkEntry>> = _recentLinks.asStateFlow()

    private var lastClipboardCheckMs = 0L

    private val _pendingDeleteIntentSender = MutableStateFlow<Pair<IntentSender, DownloadItem>?>(null)
    val pendingDeleteIntentSender: StateFlow<Pair<IntentSender, DownloadItem>?> = _pendingDeleteIntentSender.asStateFlow()

    // Persisted Preferences
    private val _ultra8k120FpsEnabled = MutableStateFlow(prefs.getBoolean("ultra_8k", true))
    val ultra8k120FpsEnabled: StateFlow<Boolean> = _ultra8k120FpsEnabled.asStateFlow()

    private val _hdrBoostEnabled = MutableStateFlow(prefs.getBoolean("hdr_boost", true))
    val hdrBoostEnabled: StateFlow<Boolean> = _hdrBoostEnabled.asStateFlow()

    private val _turboSpeedEnabled = MutableStateFlow(prefs.getBoolean("turbo_speed", true))
    val turboSpeedEnabled: StateFlow<Boolean> = _turboSpeedEnabled.asStateFlow()

    private val _autoClipboardEnabled = MutableStateFlow(prefs.getBoolean("auto_clipboard", true))
    val autoClipboardEnabled: StateFlow<Boolean> = _autoClipboardEnabled.asStateFlow()

    private val _wifiOnlyEnabled = MutableStateFlow(prefs.getBoolean("wifi_only", false))
    val wifiOnlyEnabled: StateFlow<Boolean> = _wifiOnlyEnabled.asStateFlow()

    private val _loudSoundEnabled = MutableStateFlow(prefs.getBoolean("loud_sound_boost", true))
    val loudSoundEnabled: StateFlow<Boolean> = _loudSoundEnabled.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>()
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    // Download history & favorites
    val allDownloads: StateFlow<List<DownloadItem>> = repository.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteDownloads: StateFlow<List<DownloadItem>> = repository.favoriteDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // AI Creator Studio state
    private val aiService = AiService()

    private val _aiInputText = MutableStateFlow("")
    val aiInputText: StateFlow<String> = _aiInputText.asStateFlow()

    private val _aiSelectedTone = MutableStateFlow(AiContentTone.VIRAL_TREND)
    val aiSelectedTone: StateFlow<AiContentTone> = _aiSelectedTone.asStateFlow()

    private val _aiGenerationState = MutableStateFlow<AiGenerationState>(AiGenerationState.Idle)
    val aiGenerationState: StateFlow<AiGenerationState> = _aiGenerationState.asStateFlow()

    private var currentDownloadJob: Job? = null
    private var batchDownloadJob: Job? = null
    private var currentControlHandle: DownloadControlHandle? = null
    private var pendingTask: PendingDownloadTask? = null

    // Batch Queue Saver + Spotlight
    private val _batchInputText = MutableStateFlow("")
    val batchInputText: StateFlow<String> = _batchInputText.asStateFlow()

    private val _batchSelectedQuality = MutableStateFlow(DownloadQuality.HD_STANDARD)
    val batchSelectedQuality: StateFlow<DownloadQuality> = _batchSelectedQuality.asStateFlow()

    private val _batchState = MutableStateFlow<BatchDownloadState?>(null)
    val batchState: StateFlow<BatchDownloadState?> = _batchState.asStateFlow()

    private val _isBatchFeatureHighlighted = MutableStateFlow(true)
    val isBatchFeatureHighlighted: StateFlow<Boolean> = _isBatchFeatureHighlighted.asStateFlow()

    private val _highlightRemainingLabel = MutableStateFlow("NEW ✨ • 48H SPOTLIGHT")
    val highlightRemainingLabel: StateFlow<String> = _highlightRemainingLabel.asStateFlow()

    init {
        initFeatureHighlightWindow()
        probeHardwareEngine()
        // Defer clipboard binder IPC slightly so cold start composes immediately without freezing on MIUI
        viewModelScope.launch {
            delay(320L)
            checkClipboardForTikTokLink()
        }
        checkForAppUpdates(silent = true)
    }

    private fun probeHardwareEngine() {
        viewModelScope.launch(Dispatchers.IO) {
            _deviceCapabilities.value = UltraVideoEngine.probeDeviceCapabilities(getApplication())
            UltraVideoEngine.optimizeStorage(getApplication())
        }
    }

    private fun initFeatureHighlightWindow() {
        val key = "v102_alldevice_spotlight_start_ms"
        val now = System.currentTimeMillis()
        var firstSeen = prefs.getLong(key, 0L)
        if (firstSeen == 0L) {
            firstSeen = now
            prefs.edit().putLong(key, firstSeen).apply()
        }
        val highlightDurationMs = 48L * 60L * 60L * 1000L
        val remainingMs = (firstSeen + highlightDurationMs) - now
        if (remainingMs > 0L) {
            val hoursLeft = ((remainingMs / (60L * 60L * 1000L)) + 1L).coerceAtMost(48L)
            _isBatchFeatureHighlighted.value = true
            _highlightRemainingLabel.value = "NEW ✨ • ${hoursLeft}H SPOTLIGHT"
        } else {
            _isBatchFeatureHighlighted.value = false
            _highlightRemainingLabel.value = "v1.0.2 ENGINE"
        }
    }

    fun setPerformanceMode(mode: PerformanceMode) {
        _performanceMode.value = mode
        prefs.edit().putString("performance_mode", mode.name).apply()
        val resolved = UltraVideoEngine.resolveEffectiveTier(mode, _deviceCapabilities.value)
        val tierMsg = when (resolved) {
            EffectiveRenderTier.LITE -> "Lite Safe Mode active (Anti-Freeze for all devices)"
            EffectiveRenderTier.BALANCED -> "Balanced Mode active (3x Parallel • Smooth UI)"
            EffectiveRenderTier.ULTRA -> "Ultra Mode active (4x Parallel • Full FX)"
        }
        showToast(tierMsg)
    }

    private fun loadRecentLinks(): List<RecentLinkEntry> {
        val raw = prefs.getString("recent_links_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "")
                    if (url.isNotBlank()) {
                        add(
                            RecentLinkEntry(
                                url = url,
                                title = obj.optString("title", "TikTok Video"),
                                author = obj.optString("author", "@creator"),
                                resolutionBadge = obj.optString("resolutionBadge", "Original"),
                                timestampMs = obj.optLong("timestampMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecentLinks(list: List<RecentLinkEntry>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("url", item.url)
                        put("title", item.title)
                        put("author", item.author)
                        put("resolutionBadge", item.resolutionBadge)
                        put("timestampMs", item.timestampMs)
                    }
                )
            }
            prefs.edit().putString("recent_links_json", arr.toString()).apply()
        }
    }

    fun recordRecentLink(metadata: VideoMetadata, rawUrl: String) {
        val canonicalUrl = metadata.originalTikTokUrl.ifBlank { rawUrl.trim() }
        if (canonicalUrl.isBlank()) return
        val badge = if (metadata.isPhotoSlide) {
            "${metadata.images.size} Photos"
        } else {
            metadata.maxDetectedResolution.ifBlank { "HD" }
        }
        val entry = RecentLinkEntry(
            url = canonicalUrl,
            title = metadata.title.ifBlank { "TikTok Clip" },
            author = metadata.authorUsername.ifBlank { metadata.authorNickname.ifBlank { "@tiktok" } },
            resolutionBadge = badge,
            timestampMs = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + _recentLinks.value.filterNot { it.url == canonicalUrl }).take(8)
        _recentLinks.value = updated
        saveRecentLinks(updated)
    }

    fun selectRecentLink(entry: RecentLinkEntry) {
        _urlInput.value = entry.url
        startExtraction()
    }

    fun clearRecentLinks() {
        _recentLinks.value = emptyList()
        prefs.edit().remove("recent_links_json").apply()
        showToast("Cleared Recent Links history")
    }

    fun setTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun setUltra8k120FpsEnabled(enabled: Boolean) {
        _ultra8k120FpsEnabled.value = enabled
        prefs.edit().putBoolean("ultra_8k", enabled).apply()
    }

    fun setHdrBoostEnabled(enabled: Boolean) {
        _hdrBoostEnabled.value = enabled
        prefs.edit().putBoolean("hdr_boost", enabled).apply()
    }

    fun setTurboSpeedEnabled(enabled: Boolean) {
        _turboSpeedEnabled.value = enabled
        prefs.edit().putBoolean("turbo_speed", enabled).apply()
    }

    fun setAutoClipboardEnabled(enabled: Boolean) {
        _autoClipboardEnabled.value = enabled
        prefs.edit().putBoolean("auto_clipboard", enabled).apply()
        if (!enabled) _clipboardDetectedUrl.value = null
    }

    fun setWifiOnlyEnabled(enabled: Boolean) {
        _wifiOnlyEnabled.value = enabled
        prefs.edit().putBoolean("wifi_only", enabled).apply()
    }

    fun setLoudSoundEnabled(enabled: Boolean) {
        _loudSoundEnabled.value = enabled
        prefs.edit().putBoolean("loud_sound_boost", enabled).apply()
    }

    fun onUrlChange(newUrl: String) {
        _urlInput.value = newUrl
        if (_extractionState.value is ExtractionState.Error) {
            _extractionState.value = ExtractionState.Idle
        }
    }

    fun showToast(message: String) {
        viewModelScope.launch {
            _toastEvents.emit(message)
        }
    }

    fun clearInput() {
        _urlInput.value = ""
        _extractionState.value = ExtractionState.Idle
    }

    fun checkClipboardForTikTokLink() {
        if (!_autoClipboardEnabled.value) return
        val now = System.currentTimeMillis()
        if (now - lastClipboardCheckMs < 3000L) return
        lastClipboardCheckMs = now
        try {
            val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0)?.text?.toString() ?: ""
                val extracted = DownloadRepository.extractTikTokUrl(text)
                if (extracted != null && extracted != _urlInput.value) {
                    _clipboardDetectedUrl.value = extracted
                }
            }
        } catch (_: Exception) {
        }
    }

    fun useClipboardUrl() {
        _clipboardDetectedUrl.value?.let { link ->
            _urlInput.value = link
            _clipboardDetectedUrl.value = null
            startExtraction()
        }
    }

    fun dismissClipboardPrompt() {
        _clipboardDetectedUrl.value = null
    }

    fun pasteFromClipboard() {
        try {
            val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0)?.text?.toString() ?: ""
                val extracted = DownloadRepository.extractTikTokUrl(text) ?: text.trim()
                _urlInput.value = extracted
                startExtraction()
            } else {
                viewModelScope.launch { _toastEvents.emit("Clipboard is empty") }
            }
        } catch (_: Exception) {
            viewModelScope.launch { _toastEvents.emit("Could not access clipboard") }
        }
    }

    fun selectSample(sample: DownloadRepository.SampleItem) {
        _urlInput.value = sample.url
        startExtraction()
    }

    fun setSelectedQuality(quality: DownloadQuality) {
        _selectedQuality.value = quality
    }

    fun startExtraction() {
        val input = _urlInput.value.trim()
        if (input.isBlank()) {
            viewModelScope.launch { _toastEvents.emit("Please paste a TikTok video or photo link first") }
            return
        }

        viewModelScope.launch {
            _extractionState.value = ExtractionState.Analyzing("Connecting to 8K Ultra Engine & CDN mirrors...", 0.15f)
            val result = repository.resolveTikTokVideo(
                rawInput = input,
                hdPriority = _hdrBoostEnabled.value
            ) { step, progress ->
                _extractionState.value = ExtractionState.Analyzing(step, progress)
            }
            _extractionState.value = result
            if (result is ExtractionState.Success) {
                val meta = result.metadata
                recordRecentLink(meta, input)
                if (meta.isPhotoSlide) {
                    _selectedQuality.value = DownloadQuality.PHOTO_SLIDE_ULTRA
                    _toastEvents.emit("📸 Photo Carousel detected (${meta.images.size} original slides)!")
                } else {
                    val bestGenuine = if (_ultra8k120FpsEnabled.value) {
                        meta.bestStreamOption?.quality ?: meta.availableQualities.firstOrNull() ?: DownloadQuality.HD_STANDARD
                    } else {
                        meta.availableQualities.firstOrNull { it != DownloadQuality.ULTRA_8K_120FPS }
                            ?: meta.availableQualities.firstOrNull()
                            ?: DownloadQuality.HD_STANDARD
                    }
                    _selectedQuality.value = bestGenuine
                    val specTag = meta.maxDetectedResolution.ifBlank { bestGenuine.badge }
                    _toastEvents.emit("🎬 Stream detected ($specTag • No Watermark)")
                }
            }
        }
    }

    fun startDownload(metadata: VideoMetadata, quality: DownloadQuality) {
        if (metadata.isPhotoSlide && quality == DownloadQuality.PHOTO_SLIDE_ULTRA && metadata.images.size > 1) {
            downloadAllPhotoSlides(metadata)
            return
        }

        if (_isDownloading.value) {
            viewModelScope.launch { _toastEvents.emit("Download is already running in background") }
            _isDownloadModalVisible.value = true
            return
        }

        val resolvedOpt = metadata.resolveOption(quality)
        val isAudio = quality == DownloadQuality.AUDIO_ONLY ||
            quality == DownloadQuality.AUDIO_HIGH_SOUND ||
            quality == DownloadQuality.AUDIO_VFX_SOUND

        val downloadUrl = resolvedOpt?.videoUrl ?: when (quality) {
            DownloadQuality.ULTRA_8K_120FPS -> metadata.ultra8kUrl.ifBlank { metadata.bestVideoUrl }
            DownloadQuality.HDR_ULTRA -> metadata.ultraHdrUrl.ifBlank { metadata.bestVideoUrl }
            DownloadQuality.QHD_2K -> metadata.qhd2kUrl.ifBlank { metadata.bestVideoUrl }
            DownloadQuality.HD_STANDARD -> if (metadata.isPhotoSlide && metadata.standardHdUrl.isBlank()) (metadata.images.firstOrNull() ?: metadata.coverUrl) else metadata.standardHdUrl.ifBlank { metadata.bestVideoUrl }
            DownloadQuality.NORMAL_720P -> metadata.normal720pUrl.ifEmpty { metadata.standardHdUrl }
            DownloadQuality.LOW_480P -> metadata.low480pUrl.ifEmpty { metadata.standardHdUrl }
            DownloadQuality.AUDIO_ONLY, DownloadQuality.AUDIO_HIGH_SOUND, DownloadQuality.AUDIO_VFX_SOUND -> metadata.audioUrl
            DownloadQuality.COVER_IMAGE -> metadata.coverUrl
            DownloadQuality.PHOTO_SLIDE_ULTRA -> metadata.images.firstOrNull() ?: metadata.standardHdUrl.ifBlank { metadata.coverUrl }
        }

        if (downloadUrl.isBlank()) {
            viewModelScope.launch { _toastEvents.emit("Selected stream is unavailable for this post") }
            return
        }

        val ext = when {
            isAudio -> "mp3"
            quality == DownloadQuality.COVER_IMAGE || quality == DownloadQuality.PHOTO_SLIDE_ULTRA -> "jpg"
            else -> "mp4"
        }

        val audioProfileSuffix = when (quality) {
            DownloadQuality.AUDIO_HIGH_SOUND -> "_HighSound"
            DownloadQuality.AUDIO_VFX_SOUND -> "_VFXSound"
            DownloadQuality.AUDIO_ONLY -> "_Audio"
            else -> ""
        }

        val cleanTitle = metadata.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)
        val filename = "TikSave_${cleanTitle}_${quality.name}${audioProfileSuffix}_${System.currentTimeMillis()}.$ext"
        val specLabel = resolvedOpt?.techSpecSummary?.ifBlank { quality.badge } ?: quality.badge
        val separateAudio = if (!isAudio && quality != DownloadQuality.COVER_IMAGE && quality != DownloadQuality.PHOTO_SLIDE_ULTRA) {
            resolvedOpt?.separateAudioUrl?.ifBlank { metadata.audioUrl } ?: ""
        } else ""

        val task = PendingDownloadTask(
            metadata = metadata,
            quality = quality,
            filename = filename,
            downloadUrl = downloadUrl,
            separateAudioUrl = separateAudio,
            specLabel = specLabel
        )
        pendingTask = task

        val expectedSize = resolvedOpt?.sizeBytes?.takeIf { it > 0L } ?: when (quality) {
            DownloadQuality.ULTRA_8K_120FPS -> metadata.ultra8kSize
            DownloadQuality.HDR_ULTRA -> metadata.ultraHdrSize
            DownloadQuality.QHD_2K -> metadata.qhd2kSize
            DownloadQuality.HD_STANDARD -> metadata.standardHdSize
            DownloadQuality.NORMAL_720P -> metadata.normal720pSize
            DownloadQuality.LOW_480P -> metadata.low480pSize
            DownloadQuality.AUDIO_ONLY, DownloadQuality.AUDIO_HIGH_SOUND, DownloadQuality.AUDIO_VFX_SOUND -> 4_500_000L
            DownloadQuality.COVER_IMAGE, DownloadQuality.PHOTO_SLIDE_ULTRA -> 2_500_000L
        }

        val resolvedFps = resolvedOpt?.fps?.takeIf { it > 0 } ?: metadata.sourceFps
        val resolvedCodec = resolvedOpt?.codec?.ifBlank { metadata.sourceCodec } ?: metadata.sourceCodec

        val activeConnections = UltraVideoEngine.recommendedConnectionsFor(effectiveTier.value, _turboSpeedEnabled.value)
        val ioBufferSize = if (effectiveTier.value == EffectiveRenderTier.LITE) 32 * 1024 else 64 * 1024

        _activeDownload.value = ActiveDownload(
            videoId = metadata.id,
            title = metadata.title,
            quality = quality,
            progress = 0f,
            bytesDownloaded = 0L,
            totalBytes = expectedSize,
            speedBytesPerSec = 0L,
            etaSeconds = 0,
            status = DownloadStatus.CONNECTING,
            activeConnections = activeConnections,
            statusMessage = "Initializing All-Device Engine...",
            qualitySpecLabel = specLabel,
            fps = resolvedFps,
            codecLabel = resolvedCodec,
            loudSoundApplied = _loudSoundEnabled.value || quality == DownloadQuality.AUDIO_HIGH_SOUND
        )
        _isDownloadModalVisible.value = true

        launchDownloadExecution(task)
    }

    private fun launchDownloadExecution(task: PendingDownloadTask) {
        currentDownloadJob?.cancel()
        val handle = DownloadControlHandle()
        currentControlHandle = handle
        _isDownloading.value = true

        val isAudio = task.quality == DownloadQuality.AUDIO_ONLY ||
            task.quality == DownloadQuality.AUDIO_HIGH_SOUND ||
            task.quality == DownloadQuality.AUDIO_VFX_SOUND
        val useLoudBoost = _loudSoundEnabled.value || task.quality == DownloadQuality.AUDIO_HIGH_SOUND
        val tier = effectiveTier.value
        val maxConn = UltraVideoEngine.recommendedConnectionsFor(tier, _turboSpeedEnabled.value)
        val ioBuffer = if (tier == EffectiveRenderTier.LITE) 32 * 1024 else 64 * 1024

        currentDownloadJob = viewModelScope.launch {
            try {
                val result = repository.downloadManager.download(
                    url = task.downloadUrl,
                    targetFilename = task.filename,
                    quality = task.quality,
                    separateAudioUrl = task.separateAudioUrl,
                    enableParallel = _turboSpeedEnabled.value,
                    loudSoundBoost = useLoudBoost,
                    maxConnections = maxConn,
                    ioBufferSizeBytes = ioBuffer,
                    controlHandle = handle
                ) { status, prog, downloaded, total, speed, eta, connections, retries, msg ->
                    _activeDownload.value = _activeDownload.value?.copy(
                        status = status,
                        progress = prog,
                        bytesDownloaded = downloaded,
                        totalBytes = total.coerceAtLeast(downloaded),
                        speedBytesPerSec = speed,
                        etaSeconds = eta,
                        activeConnections = connections,
                        retryCount = retries,
                        statusMessage = msg,
                        errorMessage = null
                    )
                }

                result.onSuccess { downloadResult ->
                    val savedPath = downloadResult.finalPathOrUri.ifBlank {
                        downloadResult.file?.absolutePath.orEmpty()
                    }
                    _activeDownload.value = _activeDownload.value?.copy(
                        progress = 1.0f,
                        isCompleted = true,
                        status = DownloadStatus.COMPLETED,
                        localFilePath = savedPath,
                        mediaStoreUri = downloadResult.contentUri?.toString(),
                        bytesDownloaded = downloadResult.fileSizeBytes,
                        totalBytes = downloadResult.fileSizeBytes,
                        speedBytesPerSec = 0L,
                        statusMessage = downloadResult.storageLocationText.ifBlank { "Saved to Device Gallery" },
                        errorMessage = null
                    )

                    repository.saveDownloadRecord(
                        metadata = task.metadata,
                        quality = task.quality,
                        fileSizeBytes = downloadResult.fileSizeBytes,
                        localPathOrUri = savedPath,
                        mediaStoreUri = downloadResult.contentUri?.toString().orEmpty()
                    )

                    val destinationLabel = when {
                        isAudio -> "Music/TikSave (Music Player ready)"
                        task.quality == DownloadQuality.COVER_IMAGE || task.quality == DownloadQuality.PHOTO_SLIDE_ULTRA -> "Pictures/TikSave (Gallery ready)"
                        else -> "Movies/TikSave (Gallery ready)"
                    }
                    _toastEvents.emit("✅ Download complete! Saved to $destinationLabel")
                }.onFailure { err ->
                    if (err is DownloadPausedException || handle.isPaused.get()) {
                        _activeDownload.value = _activeDownload.value?.copy(
                            status = DownloadStatus.PAUSED,
                            speedBytesPerSec = 0L,
                            statusMessage = "Paused • Resume anytime from exact byte offset",
                            errorMessage = null
                        )
                    } else if (err !is CancellationException) {
                        _activeDownload.value = _activeDownload.value?.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            errorMessage = err.localizedMessage ?: "Download failed",
                            statusMessage = err.localizedMessage ?: "Download interrupted"
                        )
                        _toastEvents.emit("Download failed: ${err.localizedMessage}")
                    }
                }
            } finally {
                _isDownloading.value = false
            }
        }
    }

    fun pauseActiveDownload() {
        val current = _activeDownload.value ?: return
        if (current.isCompleted || current.status == DownloadStatus.PAUSED) return
        currentControlHandle?.pause()
        _isDownloading.value = false
        _activeDownload.value = current.copy(
            status = DownloadStatus.PAUSED,
            speedBytesPerSec = 0L,
            statusMessage = "Paused • Resumable byte chunks preserved on disk"
        )
        showToast("⏸ Download paused")
    }

    fun resumeActiveDownload() {
        val task = pendingTask ?: return
        if (_isDownloading.value) return
        _activeDownload.value = _activeDownload.value?.copy(
            status = DownloadStatus.CONNECTING,
            errorMessage = null,
            statusMessage = "Resuming from saved byte offset..."
        )
        launchDownloadExecution(task)
    }

    fun retryActiveDownload() {
        val task = pendingTask ?: return
        if (_isDownloading.value) return
        _activeDownload.value = _activeDownload.value?.copy(
            status = DownloadStatus.CONNECTING,
            errorMessage = null,
            statusMessage = "Retrying stream transfer..."
        )
        launchDownloadExecution(task)
    }

    fun cancelActiveDownload() {
        currentControlHandle?.cancel()
        currentDownloadJob?.cancel()
        pendingTask = null
        _isDownloading.value = false
        _activeDownload.value = null
        _isDownloadModalVisible.value = false
        viewModelScope.launch {
            _toastEvents.emit("Download cancelled")
        }
    }

    fun hideDownloadModal() {
        _isDownloadModalVisible.value = false
    }

    fun dismissActiveDownload() {
        _activeDownload.value = null
        _isDownloadModalVisible.value = false
    }

    fun previewMedia(
        urlOrPath: String,
        title: String,
        isDeviceAdapted: Boolean = false,
        sourceQualityNote: String = ""
    ) {
        _previewAdaptationNote.value = Pair(isDeviceAdapted, sourceQualityNote)
        _previewingMedia.value = Pair(urlOrPath, title)
    }

    fun dismissPreview() {
        _previewingMedia.value = null
        _previewAdaptationNote.value = Pair(false, "")
    }

    fun deleteItem(item: DownloadItem) {
        viewModelScope.launch {
            when (val outcome = repository.deleteDownload(item)) {
                is DeleteOutcome.Deleted ->
                    _toastEvents.emit("Deleted from Library & Device Gallery")
                is DeleteOutcome.PartialOrMissing ->
                    _toastEvents.emit("Removed from Library")
                is DeleteOutcome.NeedsPermission -> {
                    _pendingDeleteIntentSender.value = Pair(outcome.intentSender, outcome.item)
                }
            }
        }
    }

    fun onDeletePermissionResult(granted: Boolean) {
        val pending = _pendingDeleteIntentSender.value ?: return
        _pendingDeleteIntentSender.value = null
        viewModelScope.launch {
            if (granted) {
                repository.completePendingDelete(pending.second)
                _toastEvents.emit("Deleted from Library & Device Gallery")
            } else {
                _toastEvents.emit("Gallery file permission denied — kept item in Library")
            }
        }
    }

    fun toggleFavorite(id: Long) {
        viewModelScope.launch {
            repository.toggleFavorite(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            val count = repository.clearHistory()
            _toastEvents.emit("Cleared $count item(s) from Library & Device Storage")
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val freedBytes = withContext(Dispatchers.IO) {
                UltraVideoEngine.optimizeStorage(getApplication())
            }
            val msg = if (freedBytes > 0) {
                "Optimized storage: freed ${FormatUtils.formatBytes(freedBytes)} without losing saved video quality"
            } else {
                "Storage & temp stream cache already optimized"
            }
            _toastEvents.emit(msg)
        }
    }

    // AI Studio methods
    fun setAiInputText(text: String) {
        _aiInputText.value = text
    }

    fun setAiSelectedTone(tone: AiContentTone) {
        _aiSelectedTone.value = tone
    }

    fun generateAiViralPack() {
        val input = _aiInputText.value.trim().ifEmpty {
            when (_aiSelectedTone.value) {
                AiContentTone.NEPAL_POLITICS -> "Nepal Politics & Current Affairs"
                AiContentTone.COMEDY_FUNNY -> "Funny Nepali Comedy Moments"
                AiContentTone.AESTHETIC_VIBE -> "Aesthetic Calm Nature & Travel"
                AiContentTone.MOTIVATION -> "Daily Nepali Success & Motivation"
                AiContentTone.VIRAL_TREND -> "Viral TikTok FYP Content"
            }
        }
        viewModelScope.launch {
            _aiGenerationState.value = AiGenerationState.Generating("Analyzing TikTok content context & tone...", 0.2f)
            try {
                val result = aiService.generateViralPack(
                    input = input,
                    tone = _aiSelectedTone.value,
                    forceRandomSeed = Random.nextInt(1000, 999999),
                    onProgress = { step, prog ->
                        _aiGenerationState.value = AiGenerationState.Generating(step, prog)
                    }
                )
                _aiGenerationState.value = AiGenerationState.Success(result)
            } catch (e: Exception) {
                _aiGenerationState.value = AiGenerationState.Error(e.localizedMessage ?: "Failed to generate AI package")
            }
        }
    }

    fun regenerateAiViralPack() {
        val currentTitle = (_aiGenerationState.value as? AiGenerationState.Success)?.result?.title
            ?: _aiInputText.value.trim().ifEmpty { "Viral TikTok Content" }
        viewModelScope.launch {
            _aiGenerationState.value = AiGenerationState.Generating("Randomizing fresh TikTok captions & hashtags...", 0.25f)
            try {
                val newSeed = Random.nextInt(1000, 999999)
                val result = aiService.generateViralPack(
                    input = currentTitle,
                    tone = _aiSelectedTone.value,
                    forceRandomSeed = newSeed,
                    onProgress = { step, prog ->
                        _aiGenerationState.value = AiGenerationState.Generating(step, prog)
                    }
                )
                _aiGenerationState.value = AiGenerationState.Success(result)
                _toastEvents.emit("🎲 Fresh Variation #${result.generationId} Generated!")
            } catch (e: Exception) {
                _aiGenerationState.value = AiGenerationState.Error(e.localizedMessage ?: "Failed to regenerate pack")
            }
        }
    }

    fun launchAiWithVideo(metadata: VideoMetadata) {
        _aiInputText.value = metadata.title
        _aiSelectedTone.value = AiContentTone.VIRAL_TREND
        _currentTab.value = AppTab.AI_STUDIO
        viewModelScope.launch {
            _aiGenerationState.value = AiGenerationState.Generating("Analyzing TikTok video & crafting viral hooks...", 0.25f)
            try {
                val result = aiService.generateViralPack(
                    input = metadata.title,
                    tone = _aiSelectedTone.value,
                    author = metadata.authorNickname,
                    isPhotoSlide = metadata.isPhotoSlide,
                    slideCount = metadata.images.size,
                    forceRandomSeed = Random.nextInt(1000, 999999),
                    onProgress = { step, prog ->
                        _aiGenerationState.value = AiGenerationState.Generating(step, prog)
                    }
                )
                _aiGenerationState.value = AiGenerationState.Success(result)
            } catch (e: Exception) {
                _aiGenerationState.value = AiGenerationState.Error(e.localizedMessage ?: "Failed to generate AI pack")
            }
        }
    }

    fun downloadAllPhotoSlides(metadata: VideoMetadata) {
        if (metadata.images.isEmpty()) {
            startDownload(metadata, DownloadQuality.PHOTO_SLIDE_ULTRA)
            return
        }

        if (_isDownloading.value) {
            viewModelScope.launch { _toastEvents.emit("Download is already running in background") }
            _isDownloadModalVisible.value = true
            return
        }

        currentDownloadJob?.cancel()
        val handle = DownloadControlHandle()
        currentControlHandle = handle
        _isDownloading.value = true
        _isDownloadModalVisible.value = true

        val totalImages = metadata.images.size
        _activeDownload.value = ActiveDownload(
            videoId = metadata.id,
            title = "${metadata.title} (All $totalImages Photos)",
            quality = DownloadQuality.PHOTO_SLIDE_ULTRA,
            progress = 0f,
            bytesDownloaded = 0L,
            totalBytes = (totalImages * 2_500_000L),
            speedBytesPerSec = 0L,
            etaSeconds = 0,
            status = DownloadStatus.DOWNLOADING,
            statusMessage = "Downloading $totalImages original photo slides..."
        )

        currentDownloadJob = viewModelScope.launch {
            try {
                var successfulCount = 0
                val cleanTitle = metadata.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20)
                var lastSavedPath = ""

                for ((index, imgUrl) in metadata.images.withIndex()) {
                    val slideNumber = index + 1
                    val filename = "TikSave_${cleanTitle}_slide_${slideNumber}_${System.currentTimeMillis()}.jpg"

                    val slideMeta = metadata.copy(
                        id = "${metadata.id}_slide_$slideNumber",
                        title = "${metadata.title} - Slide #$slideNumber",
                        standardHdUrl = imgUrl,
                        images = listOf(imgUrl)
                    )

                    val result = repository.downloadManager.download(
                        url = imgUrl,
                        targetFilename = filename,
                        quality = DownloadQuality.PHOTO_SLIDE_ULTRA,
                        enableParallel = false,
                        controlHandle = handle
                    ) { status, prog, downloaded, _, speed, eta, conns, retries, _ ->
                        val overallProgress = (index.toFloat() + prog) / totalImages.toFloat()
                        _activeDownload.value = _activeDownload.value?.copy(
                            status = status,
                            progress = overallProgress.coerceIn(0f, 1f),
                            bytesDownloaded = (index * 2_500_000L) + downloaded,
                            speedBytesPerSec = speed,
                            etaSeconds = eta,
                            activeConnections = conns,
                            retryCount = retries,
                            statusMessage = "Saving slide $slideNumber of $totalImages..."
                        )
                    }

                    result.onSuccess { res ->
                        successfulCount++
                        val path = res.finalPathOrUri.ifBlank { res.file?.absolutePath.orEmpty() }
                        lastSavedPath = path
                        repository.saveDownloadRecord(
                            metadata = slideMeta,
                            quality = DownloadQuality.PHOTO_SLIDE_ULTRA,
                            fileSizeBytes = res.fileSizeBytes,
                            localPathOrUri = path,
                            mediaStoreUri = res.contentUri?.toString().orEmpty()
                        )
                    }
                }

                _activeDownload.value = _activeDownload.value?.copy(
                    progress = 1.0f,
                    isCompleted = true,
                    status = DownloadStatus.COMPLETED,
                    localFilePath = lastSavedPath.ifBlank { null },
                    speedBytesPerSec = 0L,
                    statusMessage = "Saved $successfulCount photos to Pictures/TikSave"
                )
                _toastEvents.emit("✅ Saved all $successfulCount photos to Gallery (Pictures/TikSave)!")
            } catch (e: Exception) {
                _toastEvents.emit("Download error: ${e.localizedMessage}")
            } finally {
                _isDownloading.value = false
            }
        }
    }

    fun downloadPhotoSlide(metadata: VideoMetadata, slideUrl: String, slideNumber: Int) {
        val slideMeta = metadata.copy(
            id = "${metadata.id}_slide_$slideNumber",
            title = "${metadata.title} - Slide #$slideNumber",
            standardHdUrl = slideUrl,
            images = listOf(slideUrl)
        )
        startDownload(slideMeta, DownloadQuality.PHOTO_SLIDE_ULTRA)
        viewModelScope.launch {
            _toastEvents.emit("📸 Saving Slide #$slideNumber in original resolution...")
        }
    }

    fun renameDownloadItem(id: Long, newTitle: String) {
        viewModelScope.launch {
            try {
                repository.renameDownload(id, newTitle)
                _toastEvents.emit("Item renamed successfully")
            } catch (e: Exception) {
                _toastEvents.emit("Failed to rename: ${e.localizedMessage}")
            }
        }
    }

    // App Self Update Logic
    fun checkForAppUpdates(silent: Boolean = false) {
        if (_isCheckingForUpdates.value || _isDownloadingUpdate.value) return

        viewModelScope.launch {
            _isCheckingForUpdates.value = true
            try {
                val result = updateManager.checkForUpdates()
                result.onSuccess { update ->
                    if (update.isUpdateAvailable) {
                        _updateInfo.value = update
                    } else if (!silent) {
                        _toastEvents.emit("TikSave is up to date! (v${BuildConfig.VERSION_NAME})")
                    }
                }.onFailure { e ->
                    if (!silent) {
                        _toastEvents.emit("Could not check for updates: ${e.localizedMessage}")
                    }
                }
            } catch (e: Exception) {
                if (!silent) {
                    _toastEvents.emit("Could not check for updates: ${e.localizedMessage}")
                }
            } finally {
                _isCheckingForUpdates.value = false
            }
        }
    }

    fun installAppUpdate() {
        val apkUrl = _updateInfo.value?.apkDownloadUrl ?: return
        if (_isDownloadingUpdate.value) return

        viewModelScope.launch {
            _isDownloadingUpdate.value = true
            _updateDownloadProgress.value = 0f
            try {
                val result = updateManager.downloadAndInstallApk(apkUrl) { progress ->
                    _updateDownloadProgress.value = progress
                }
                _isDownloadingUpdate.value = false
                result.onSuccess {
                    _isInstallingUpdate.value = true
                    _toastEvents.emit("Launching package installer...")
                }.onFailure { err ->
                    _isInstallingUpdate.value = false
                    _toastEvents.emit("Update install failed: ${err.localizedMessage}")
                }
            } catch (e: Exception) {
                _isDownloadingUpdate.value = false
                _isInstallingUpdate.value = false
                _toastEvents.emit("Update install failed: ${e.localizedMessage}")
            }
        }
    }

    fun dismissUpdateDialog() {
        _updateInfo.value = null
        _isCheckingForUpdates.value = false
        _isDownloadingUpdate.value = false
        _isInstallingUpdate.value = false
    }

    // ==================== Multi-Link Batch Queue Saver ====================

    fun onBatchInputChange(text: String) {
        _batchInputText.value = text
    }

    fun setBatchQuality(quality: DownloadQuality) {
        _batchSelectedQuality.value = quality
    }

    fun pasteBatchFromClipboard() {
        try {
            val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0)?.text?.toString() ?: ""
                val links = DownloadRepository.extractAllTikTokUrls(text)
                if (links.isNotEmpty()) {
                    val existing = _batchInputText.value.trim()
                    val merged = if (existing.isEmpty()) {
                        links.joinToString("\n")
                    } else {
                        (DownloadRepository.extractAllTikTokUrls(existing) + links).distinct().joinToString("\n")
                    }
                    _batchInputText.value = merged
                    showToast("Added ${links.size} TikTok link(s) to Batch Queue")
                } else {
                    showToast("No valid TikTok links found in clipboard")
                }
            } else {
                showToast("Clipboard is empty")
            }
        } catch (_: Exception) {
            showToast("Could not access clipboard")
        }
    }

    fun startBatchDownload() {
        val urls = DownloadRepository.extractAllTikTokUrls(_batchInputText.value)
        if (urls.isEmpty()) {
            showToast("Paste at least 1 TikTok link in the Batch Queue first")
            return
        }
        if (_batchState.value?.isRunning == true) {
            showToast("Batch Queue is already running")
            return
        }

        val targetQuality = _batchSelectedQuality.value
        batchDownloadJob?.cancel()
        batchDownloadJob = viewModelScope.launch {
            var completed = 0
            var failed = 0
            _batchState.value = BatchDownloadState(
                isRunning = true,
                totalCount = urls.size,
                currentIndex = 1,
                currentStatus = "Resolving link 1 of ${urls.size}...",
                completedCount = 0,
                failedCount = 0
            )

            try {
                urls.forEachIndexed { index, rawUrl ->
                    val itemNumber = index + 1
                    _batchState.value = _batchState.value?.copy(
                        currentIndex = itemNumber,
                        currentStatus = "Resolving #$itemNumber/${urls.size}..."
                    )

                    val extraction = repository.resolveTikTokVideo(
                        rawInput = rawUrl,
                        hdPriority = _hdrBoostEnabled.value
                    ) { _, _ -> }

                    if (extraction is ExtractionState.Success) {
                        val meta = extraction.metadata
                        val isAudio = targetQuality == DownloadQuality.AUDIO_ONLY ||
                            targetQuality == DownloadQuality.AUDIO_HIGH_SOUND ||
                            targetQuality == DownloadQuality.AUDIO_VFX_SOUND

                        val effectiveQuality = when {
                            meta.isPhotoSlide && !isAudio -> DownloadQuality.PHOTO_SLIDE_ULTRA
                            isAudio -> targetQuality
                            targetQuality == DownloadQuality.ULTRA_8K_120FPS && !meta.hasGenuine8k ->
                                meta.bestStreamOption?.quality ?: DownloadQuality.HD_STANDARD
                            else -> targetQuality
                        }

                        val downloadUrl = when {
                            meta.isPhotoSlide && !isAudio -> meta.images.firstOrNull() ?: meta.coverUrl
                            isAudio -> meta.audioUrl.ifBlank { meta.bestVideoUrl }
                            else -> meta.resolveOption(effectiveQuality)?.videoUrl ?: meta.bestVideoUrl
                        }

                        if (downloadUrl.isNotBlank()) {
                            val ext = when {
                                isAudio -> "mp3"
                                meta.isPhotoSlide -> "jpg"
                                else -> "mp4"
                            }
                            val cleanTitle = meta.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20)
                            val filename = "TikSave_Batch_${itemNumber}_${cleanTitle}_${System.currentTimeMillis()}.$ext"

                            _batchState.value = _batchState.value?.copy(
                                currentStatus = "Downloading #$itemNumber: ${meta.title.take(28)}..."
                            )

                            val batchTier = effectiveTier.value
                            val dlRes = repository.downloadManager.download(
                                url = downloadUrl,
                                targetFilename = filename,
                                quality = effectiveQuality,
                                enableParallel = _turboSpeedEnabled.value,
                                loudSoundBoost = _loudSoundEnabled.value,
                                maxConnections = UltraVideoEngine.recommendedConnectionsFor(batchTier, _turboSpeedEnabled.value),
                                ioBufferSizeBytes = if (batchTier == EffectiveRenderTier.LITE) 32 * 1024 else 64 * 1024
                            ) { _, _, _, _, _, _, _, _, _ -> }

                            if (dlRes.isSuccess) {
                                val res = dlRes.getOrNull()
                                if (res != null) {
                                    val savedPath = res.finalPathOrUri.ifBlank { res.file?.absolutePath.orEmpty() }
                                    repository.saveDownloadRecord(
                                        metadata = meta,
                                        quality = effectiveQuality,
                                        fileSizeBytes = res.fileSizeBytes,
                                        localPathOrUri = savedPath,
                                        mediaStoreUri = res.contentUri?.toString().orEmpty()
                                    )
                                }
                                completed++
                            } else {
                                failed++
                            }
                        } else {
                            failed++
                        }
                    } else {
                        failed++
                    }

                    _batchState.value = _batchState.value?.copy(
                        completedCount = completed,
                        failedCount = failed
                    )
                }

                _batchState.value = BatchDownloadState(
                    isRunning = false,
                    totalCount = urls.size,
                    currentIndex = urls.size,
                    currentStatus = "Completed: $completed saved" + if (failed > 0) " ($failed failed)" else "!",
                    completedCount = completed,
                    failedCount = failed,
                    isFinished = true
                )
                showToast("✅ Batch Queue finished: $completed of ${urls.size} saved to Library & Gallery!")
            } catch (_: CancellationException) {
                _batchState.value = null
            }
        }
    }

    fun cancelBatchDownload() {
        batchDownloadJob?.cancel()
        _batchState.value = null
        showToast("Batch Queue cancelled")
    }

    fun dismissBatchState() {
        _batchState.value = null
    }
}
