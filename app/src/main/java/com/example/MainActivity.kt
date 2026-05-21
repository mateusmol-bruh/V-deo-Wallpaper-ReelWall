package com.example

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0C0D14) // Clean Obsidian depth
                ) {
                    VideoWallpaperApp()
                }
            }
        }
    }
}

@Composable
fun VideoWallpaperApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val prefs = remember { context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE) }

    // State holders
    var videoPath by remember { mutableStateOf(prefs.getString("video_path", null)) }
    var videoWidth by remember { mutableStateOf(prefs.getInt("video_width", 1080)) }
    var videoHeight by remember { mutableStateOf(prefs.getInt("video_height", 1920)) }

    var zoom by remember { mutableStateOf(prefs.getFloat("user_zoom", 1.0f)) }
    var offsetX by remember { mutableStateOf(prefs.getFloat("offset_x", 0.0f)) }
    var offsetY by remember { mutableStateOf(prefs.getFloat("offset_y", 0.0f)) }
    var loopSeamless by remember { mutableStateOf(prefs.getBoolean("loop_seamless", true)) }

    // Navigation and Visual Settings
    var previewMode by remember { mutableStateOf("lock") } // "lock" or "home"
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Video Launcher Activity Contract
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            isLoading = true
            errorMessage = null
            coroutineScope.launch {
                val result = processSelectedVideo(context, uri, prefs)
                isLoading = false
                if (result.success) {
                    videoPath = result.path
                    videoWidth = result.width
                    videoHeight = result.height
                    // Reset multipliers
                    zoom = 1.0f
                    offsetX = 0.0f
                    offsetY = 0.0f
                    savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                } else {
                    errorMessage = result.error
                }
            }
        }
    }

    // Colors mapping
    val gradientBackground = Brush.verticalGradient(
        colors = listOf(Color(0xFF0F101A), Color(0xFF06070B))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(gradientBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header Title
            Text(
                text = "Video Live Wallpaper",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = "TikTok & Reels como Papel de Parede",
                fontSize = 14.sp,
                color = Color(0xFF8A8F9E),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
            )

            // Dynamic Error Card
            errorMessage?.let { error ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF4A1521)),
                    border = BorderStroke(1.dp, Color(0xFFE53935)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Aviso!",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFF8A80),
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = error,
                            color = Color(0xFFFFCDD2),
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (videoPath == null) {
                // empty state
                EmptyStateView(
                    onSelectClicked = { launcher.launch("video/*") }
                )
            } else {
                // Interactive preview & editing state
                InteractivePreviewContainer(
                    videoPath = videoPath!!,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    zoom = zoom,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    previewMode = previewMode,
                    loopSeamless = loopSeamless,
                    onPreviewModeChanged = { previewMode = it }
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Control panel (framing adjustments, dividers, looping toggle)
                ControlPanel(
                    zoom = zoom,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    loopSeamless = loopSeamless,
                    onZoomChanged = {
                        zoom = it
                        savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                    },
                    onOffsetXChanged = {
                        offsetX = it
                        savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                    },
                    onOffsetYChanged = {
                        offsetY = it
                        savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                    },
                    onLoopChanged = {
                        loopSeamless = it
                        savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                    },
                    onResetClicked = {
                        zoom = 1.0f
                        offsetX = 0.0f
                        offsetY = 0.0f
                        savePreferences(prefs, zoom, offsetX, offsetY, loopSeamless)
                    }
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Primary Bottom Actions
                Button(
                    onClick = { applyLiveWallpaper(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("apply_wallpaper_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF4D86FF) // Electric blue
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Definir como Live Wallpaper",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { launcher.launch("video/*") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("select_another_button"),
                    border = BorderStroke(1.5.dp, Color(0xFF343B4E)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8A8F9E)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Escolher Outro Vídeo",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Processing / loading spinner
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD90C0D14))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1D1F2B)),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = Color(0xFF00F2FE))
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Processando vídeo...",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Analisando resolução do TikTok/Reels e copiando arquivos de mídia.",
                            fontSize = 12.sp,
                            color = Color(0xFF8A8F9E),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateView(onSelectClicked: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141622)),
        border = BorderStroke(1.dp, Color(0xFF222533)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Elegant placeholder icon illustration
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .background(Color(0xFF202336), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                // Draw a simple vector layout instead of raw icons to avoid extended dependency failures
                Column(
                    modifier = Modifier.fillMaxSize().padding(18.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .border(2.dp, Color(0xFF00F2FE), RoundedCornerShape(6.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(12.dp)
                                .background(Color(0xFF00F2FE), CircleShape)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Nenhum Vídeo Selecionado",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Color.White
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Selecione vídeos com proporção vertical (como os do Instagram Reels, TikTok e shorts) para configurá-los como papéis de parede.",
                fontSize = 13.sp,
                color = Color(0xFF8A8F9E),
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onSelectClicked,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("select_video_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF4D86FF)
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "Selecionar Vídeo",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
fun InteractivePreviewContainer(
    videoPath: String,
    videoWidth: Int,
    videoHeight: Int,
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
    previewMode: String,
    loopSeamless: Boolean,
    onPreviewModeChanged: (String) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Toggle view selection tabs
        Row(
            modifier = Modifier
                .background(Color(0xFF141622), RoundedCornerShape(12.dp))
                .padding(4.dp)
                .width(280.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (previewMode == "lock") Color(0xFF202336) else Color.Transparent)
                    .clickable { onPreviewModeChanged("lock") }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Bloqueio",
                    color = if (previewMode == "lock") Color.White else Color(0xFF8A8F9E),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (previewMode == "home") Color(0xFF202336) else Color.Transparent)
                    .clickable { onPreviewModeChanged("home") }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tela Inicial",
                    color = if (previewMode == "home") Color.White else Color(0xFF8A8F9E),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Smartphone container mock
        Box(
            modifier = Modifier
                .width(220.dp)
                .height(440.dp)
                .border(6.dp, Color(0xFF202336), RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            // Live rendering video player
            VideoPlayerPreview(
                videoPath = videoPath,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                zoom = zoom,
                offsetX = offsetX,
                offsetY = offsetY,
                loopSeamless = loopSeamless
            )

            // Notch / camera island
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
                    .width(60.dp)
                    .height(16.dp)
                    .background(Color(0xFF202336), RoundedCornerShape(8.dp))
            )

            // System UI Simulated Overlays
            if (previewMode == "lock") {
                // Lock screen mockup: clock + slider info
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 50.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "09:41",
                            fontSize = 38.sp,
                            fontWeight = FontWeight.Light,
                            color = Color.White
                        )
                        Text(
                            text = "Quinta-feira, 21 de Maio",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.8f),
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Unlock bar
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(120.dp)
                                .height(4.dp)
                                .background(Color.White.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Deslize para cima",
                            fontSize = 9.sp,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                }
            } else {
                // Home screen mockup: apps grid
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 80.dp, bottom = 20.dp, start = 16.dp, end = 16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // App icon grid
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceSpaceX(12.dp)
                        ) {
                            repeat(4) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(20.dp)
                                            .height(4.dp)
                                            .background(Color.White.copy(alpha = 0.4f), RoundedCornerShape(1.dp))
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceSpaceX(12.dp)
                        ) {
                            repeat(4) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(20.dp)
                                            .height(4.dp)
                                            .background(Color.White.copy(alpha = 0.4f), RoundedCornerShape(1.dp))
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Dock apps bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(4) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .weight(1f)
                                    .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

// Arrangement extensions to avoid Kotlin compile errors with Material compose rows
private fun Arrangement.SpaceSpaceX(spacing: androidx.compose.ui.unit.Dp): Arrangement.HorizontalOrVertical {
    return Arrangement.spacedBy(spacing)
}

class PreviewPlayerController(private val context: Context) : RememberObserver {
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var videoPath: String? = null
    private var loopSeamless: Boolean = true

    fun updateController(path: String, loop: Boolean, texture: SurfaceTexture?) {
        val pathChanged = (videoPath != path)
        val loopChanged = (loopSeamless != loop)
        val textureChanged = (surfaceTexture != texture)

        videoPath = path
        loopSeamless = loop
        surfaceTexture = texture

        if (textureChanged) {
            try {
                surface?.release()
            } catch (e: Exception) {
                Log.e("PreviewPlayerController", "Error releasing old surface", e)
            }
            surface = if (texture != null) Surface(texture) else null
        }

        if (pathChanged || loopChanged || textureChanged) {
            recreatePlayer()
        }
    }

    private fun recreatePlayer() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.stop()
                }
                it.release()
            }
        } catch (e: Exception) {
            Log.e("PreviewPlayerController", "Error releasing old media player", e)
        }
        mediaPlayer = null

        val path = videoPath
        val activeSurface = surface
        if (path == null || activeSurface == null) return

        try {
            val file = File(path)
            if (!file.exists() || !file.canRead()) {
                Log.e("PreviewPlayerController", "Video file not readable or does not exist: $path")
                return
            }

            mediaPlayer = MediaPlayer().apply {
                setDataSource(path)
                setSurface(activeSurface)
                isLooping = loopSeamless
                setVolume(0f, 0f) // Keep preview muted
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.e("PreviewPlayerController", "Failed to prepare/play media player in preview", e)
        }
    }

    override fun onRemembered() {}

    override fun onAbandoned() {
        release()
    }

    override fun onForgotten() {
        release()
    }

    fun release() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.stop()
                }
                it.release()
            }
        } catch (e: Exception) {
            Log.e("PreviewPlayerController", "Failed to release media player", e)
        } finally {
            mediaPlayer = null
        }
        
        try {
            surface?.release()
        } catch (e: Exception) {
            Log.e("PreviewPlayerController", "Failed to release surface", e)
        } finally {
            surface = null
        }
        surfaceTexture = null
    }
}

@Composable
fun VideoPlayerPreview(
    videoPath: String,
    videoWidth: Int,
    videoHeight: Int,
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
    loopSeamless: Boolean
) {
    val context = LocalContext.current
    val controller = remember { PreviewPlayerController(context) }
    var currentTexture by remember { mutableStateOf<SurfaceTexture?>(null) }

    LaunchedEffect(videoPath, loopSeamless, currentTexture) {
        controller.updateController(videoPath, loopSeamless, currentTexture)
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        currentTexture = st
                        applyTextureViewTransform(this@apply, videoWidth, videoHeight, w, h, zoom, offsetX, offsetY)
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        applyTextureViewTransform(this@apply, videoWidth, videoHeight, w, h, zoom, offsetX, offsetY)
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        currentTexture = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        update = { textureView ->
            applyTextureViewTransform(
                textureView,
                videoWidth,
                videoHeight,
                textureView.width,
                textureView.height,
                zoom,
                offsetX,
                offsetY
            )
        }
    )
}

// Transform computations
fun applyTextureViewTransform(
    textureView: TextureView,
    videoWidth: Int,
    videoHeight: Int,
    viewWidth: Int,
    viewHeight: Int,
    zoom: Float,
    offsetX: Float,
    offsetY: Float
) {
    if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return

    val matrix = android.graphics.Matrix()

    val viewRatio = viewWidth.toFloat() / viewHeight
    val videoRatio = videoWidth.toFloat() / videoHeight

    var scaleX = 1f
    var scaleY = 1f

    if (videoRatio > viewRatio) {
        // Video is wider than preview - crop width (scale X to scale height)
        scaleX = videoRatio / viewRatio
    } else {
        // Video is taller than preview - crop height (scale Y to scale width)
        scaleY = viewRatio / videoRatio
    }

    // Combine calculations with custom user zoom
    val finalScaleX = scaleX * zoom
    val finalScaleY = scaleY * zoom

    matrix.setScale(finalScaleX, finalScaleY, viewWidth / 2f, viewHeight / 2f)

    // Compute pixel mappings
    val tx = offsetX * viewWidth
    val ty = offsetY * viewHeight
    matrix.postTranslate(tx, ty)

    textureView.setTransform(matrix)
}

@Composable
fun ControlPanel(
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
    loopSeamless: Boolean,
    onZoomChanged: (Float) -> Unit,
    onOffsetXChanged: (Float) -> Unit,
    onOffsetYChanged: (Float) -> Unit,
    onLoopChanged: (Boolean) -> Unit,
    onResetClicked: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF141622)),
        border = BorderStroke(1.dp, Color(0xFF222533)),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ajustes de Enquadramento",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = Color.White
                )

                // Quick reset button
                IconButton(
                    onClick = onResetClicked,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Resetar",
                        tint = Color(0xFF00F2FE),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Zoom slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Zoom / Escala", fontSize = 12.sp, color = Color(0xFF8A8F9E))
                    Text(text = String.format("%.1fx", zoom), fontSize = 12.sp, color = Color(0xFF00F2FE), fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = zoom,
                    onValueChange = onZoomChanged,
                    valueRange = 1.0f..3.0f,
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color(0xFF4D86FF),
                        inactiveTrackColor = Color(0xFF202336),
                        thumbColor = Color(0xFF00F2FE)
                    ),
                    modifier = Modifier.testTag("zoom_slider")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Horiz offset slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Deslocamento Horizontal (X)", fontSize = 12.sp, color = Color(0xFF8A8F9E))
                    Text(text = String.format("%.0f%%", offsetX * 100), fontSize = 12.sp, color = Color(0xFF00F2FE), fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = offsetX,
                    onValueChange = onOffsetXChanged,
                    valueRange = -0.5f..0.5f,
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color(0xFF4D86FF),
                        inactiveTrackColor = Color(0xFF202336),
                        thumbColor = Color(0xFF00F2FE)
                    ),
                    modifier = Modifier.testTag("offset_x_slider")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Vert offset slider
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Deslocamento Vertical (Y)", fontSize = 12.sp, color = Color(0xFF8A8F9E))
                    Text(text = String.format("%.0f%%", offsetY * 100), fontSize = 12.sp, color = Color(0xFF00F2FE), fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = offsetY,
                    onValueChange = onOffsetYChanged,
                    valueRange = -0.5f..0.5f,
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color(0xFF4D86FF),
                        inactiveTrackColor = Color(0xFF202336),
                        thumbColor = Color(0xFF00F2FE)
                    ),
                    modifier = Modifier.testTag("offset_y_slider")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Divider(color = Color(0xFF222533))
            Spacer(modifier = Modifier.height(16.dp))

            // Seamless Looping card switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Loop Contínuo (Sem Fim)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                    Text(
                        text = "Reinicia o vídeo automaticamente e de forma transparente.",
                        fontSize = 11.sp,
                        color = Color(0xFF8A8F9E)
                    )
                }
                Switch(
                    checked = loopSeamless,
                    onCheckedChange = onLoopChanged,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF00F2FE),
                        checkedTrackColor = Color(0xFF4D86FF),
                        uncheckedThumbColor = Color(0xFF8A8F9E),
                        uncheckedTrackColor = Color(0xFF202336)
                    ),
                    modifier = Modifier.testTag("loop_switch")
                )
            }
        }
    }
}

// Model Result helper
data class VideoResult(
    val success: Boolean,
    val path: String?,
    val width: Int,
    val height: Int,
    val error: String?
)

suspend fun processSelectedVideo(context: Context, uri: Uri, prefs: SharedPreferences): VideoResult {
    return withContext(Dispatchers.IO) {
        try {
            // Read dimensions
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val widthStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val heightStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            retriever.release()

            val origWidth = widthStr?.toIntOrNull() ?: 1080
            val origHeight = heightStr?.toIntOrNull() ?: 1920
            val rotation = rotationStr?.toIntOrNull() ?: 0

            // Rotated resolution mapping
            val (width, height) = if (rotation == 90 || rotation == 270) {
                Pair(origHeight, origWidth)
            } else {
                Pair(origWidth, origHeight)
            }

            // Orientation aspect verification
            if (height <= width) {
                return@withContext VideoResult(
                    success = false,
                    path = null,
                    width = 0,
                    height = 0,
                    error = "Apenas vídeos verticais (formato TikTok, Reels ou Shorts) são suportados. Selecione um vídeo que tenha a altura maior que a largura."
                )
            }

            // Copy file securely
            val destFile = File(context.filesDir, "active_wallpaper_video.mp4")
            context.contentResolver.openInputStream(uri).use { inputStream ->
                if (inputStream == null) {
                    return@withContext VideoResult(
                        success = false,
                        path = null,
                        width = 0,
                        height = 0,
                        error = "Erro ao acessar o arquivo de vídeo."
                    )
                }
                destFile.outputStream().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            // Update preferences
            prefs.edit().apply {
                putString("video_path", destFile.absolutePath)
                putInt("video_width", width)
                putInt("video_height", height)
                apply()
            }

            VideoResult(
                success = true,
                path = destFile.absolutePath,
                width = width,
                height = height,
                error = null
            )
        } catch (e: Exception) {
            e.printStackTrace()
            VideoResult(
                success = false,
                path = null,
                width = 0,
                height = 0,
                error = "Erro no processamento do vídeo: ${e.localizedMessage}"
            )
        }
    }
}

fun savePreferences(
    prefs: SharedPreferences,
    zoom: Float,
    offsetX: Float,
    offsetY: Float,
    loopSeamless: Boolean
) {
    prefs.edit().apply {
        putFloat("user_zoom", zoom)
        putFloat("offset_x", offsetX)
        putFloat("offset_y", offsetY)
        putBoolean("loop_seamless", loopSeamless)
        apply()
    }
}

fun applyLiveWallpaper(context: Context) {
    try {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, VideoWallpaperService::class.java)
            )
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "Não foi possível abrir o seletor de papéis de parede. Por favor, ajuste nas configurações do sistema.",
            Toast.LENGTH_LONG
        ).show()
    }
}
