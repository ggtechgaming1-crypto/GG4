package com.ggtech.pgps4
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.AnimatedVisibility

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.Surface
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

object OrbisTouchMasks {
    const val SHARE = 0x0001
    const val OPTIONS = 0x0008
    const val D_UP = 0x0010
    const val D_RIGHT = 0x0020
    const val D_DOWN = 0x0040
    const val D_LEFT = 0x0080
    const val L2 = 0x0100
    const val R2 = 0x0200
    const val L1 = 0x0400
    const val R1 = 0x0800
    const val TRIANGLE = 0x1000
    const val CIRCLE = 0x2000
    const val CROSS = 0x4000
    const val SQUARE = 0x8000
}

@Composable
fun GamePlayScreen(
    gameTitle: String,
    sessionStatus: String,
    fexBridgeNote: String,
    sessionLog: String,
    onSurfaceReady: (Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    onTouchMaskChange: (Int, Boolean) -> Unit,
    onExitClick: () -> Unit,
    phoneMotionEnabled: Boolean = false,
    onPhoneMotionChange: (Boolean) -> Unit = {},
    titleId: String = "global"
) {
    val screenCtx = LocalContext.current
    var showControls by remember { mutableStateOf(true) }
    var isEditMode by remember { mutableStateOf(false) }
    var isDrawerOpen by remember { mutableStateOf(false) }
    var padOpacity by remember { mutableStateOf(0.75f) }
    var showFpsPill by remember { mutableStateOf(GameConfigManager.isFpsOverlayEnabled(screenCtx)) }
    var hudMetrics by remember { mutableStateOf(RenderHudSettings.visible(screenCtx)) }
    var captureFps by remember { mutableStateOf(RenderHudSettings.recordDiagnostics(screenCtx)) }
    val vblankFreq = remember { GameConfigManager.getEffectiveVblankFrequency(screenCtx, titleId) }
    var fgMode by remember { mutableStateOf(GameConfigManager.getEffectiveFrameGenMode(screenCtx, titleId)) }
    val output = remember(titleId) { GameConfigManager.loadConfig(screenCtx, titleId) }
    val bootCompat = remember(titleId) { GameConfigManager.useTitleCompat(screenCtx, titleId) }
    var nextCompat by remember(titleId) { mutableStateOf(bootCompat) }
    val cap = remember(titleId) { if (bootCompat) 0 else GameConfigManager.renderFpsTarget(screenCtx) }
    var surfaceSize by remember(titleId) { mutableStateOf("pending") }
    val bootFgMode = remember { GameConfigManager.getEffectiveFrameGenMode(screenCtx, titleId) }
    var gpuLogEnabled by remember { mutableStateOf(GameConfigManager.isGpuDriverLogEnabled(screenCtx)) }
    var showLogPanel by remember { mutableStateOf(false) }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Edge-to-edge live Vulkan VideoOut Surface
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    // Set the backing buffer before attachment, keeping the controls full size.
                    holder.setFixedSize(output.windowWidth, output.windowHeight)
                    var launchedW = 0
                    var launchedH = 0
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            if (width > 0 && height > 0 && (width != launchedW || height != launchedH)) {
                                surfaceSize = "${width}x$height"
                                android.util.Log.i("GG4-Display", "Android surface $surfaceSize")
                                launchedW = width
                                launchedH = height
                                GameBootManager.setRenderSurfaceSize(surfaceSize)
                                onSurfaceReady(holder.surface)
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            launchedW = 0
                            launchedH = 0
                            GameBootManager.setRenderSurfaceSize("pending")
                            onSurfaceDestroyed()
                        }
                    })
                }
            }
        )

        // Safe-inset container keeps HUD & touch controls clear of status bar, cutout, and nav bar
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. On-Screen Controller (full screen, zero top-bar overlap)
            if (showControls) {
                BachataOnScreenController(
                    config = ControllerConfig(opacity = padOpacity),
                    isEditMode = isEditMode,
                    onExitEditMode = { isEditMode = false },
                    onLeftStick = BachataControlServer::onTouchLeftStick,
                    onKeyChange = { key, pressed ->
                        BachataControlServer.onKeyChange(key, pressed)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 2. Real-Time Native Vulkan FPS HUD (isolated scope: zero full-screen recomposition)
            if (showFpsPill && hudMetrics.isNotEmpty() && !isDrawerOpen && !isEditMode) {
                IsolatedFpsHudPill(
                    vblankFreq = vblankFreq,
                    bootFgMode = bootFgMode,
                    surfaceSize = surfaceSize,
                    metrics = hudMetrics,
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }

            // 3. Left-Edge Swipe Zone + Subtle Pull Handle to open Slide Bar
            if (!isDrawerOpen && !isEditMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(26.dp)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { _, dragAmount ->
                                if (dragAmount > 12f) isDrawerOpen = true
                            }
                        }
                        .clickable { isDrawerOpen = true },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .height(54.dp)
                            .background(Color(0x997C4DFF), RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                    )
                }
            }

            // 4. Scrim behind open Left Slide Bar (tap outside to close)
            if (isDrawerOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x88000000))
                        .clickable { isDrawerOpen = false }
                )
            }

            // 5. Left Slide Bar (All Settings, Pad Customisation, Logs & Exit)
            AnimatedVisibility(
                visible = isDrawerOpen,
                enter = slideInHorizontally(initialOffsetX = { -it }),
                exit = slideOutHorizontally(targetOffsetX = { -it }),
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Column(
                    modifier = Modifier
                        .width(280.dp)
                        .fillMaxHeight()
                        .background(Color(0xF212131A))
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { _, dragAmount ->
                                if (dragAmount < -18f) isDrawerOpen = false
                            }
                        }
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("GG4 Menu", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(gameTitle, color = Color(0xFF9EA7B8), fontSize = 11.sp, maxLines = 1)
                        }
                        Button(
                            onClick = { isDrawerOpen = false },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) { Text("Close", fontSize = 11.sp) }
                    }

                    HorizontalDivider(color = Color(0x33FFFFFF))

                    // Section: Controls & Customisation
                    Text("CONTROLS & CUSTOMISATION", color = Color(0xFF9E7BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("On-Screen Controller", color = Color.White, fontSize = 13.sp)
                        Switch(checked = showControls, onCheckedChange = { showControls = it })
                    }

                    Button(
                        onClick = {
                            showControls = true
                            isDrawerOpen = false
                            isEditMode = true
                        },
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Text("Edit Pad Layout & Combos", fontSize = 12.sp)
                    }

                    Column {
                        Text("Pad Opacity: ${(padOpacity * 100).toInt()}%", color = Color(0xFFCCCCCC), fontSize = 12.sp)
                        Slider(
                            value = padOpacity,
                            onValueChange = { padOpacity = it },
                            valueRange = 0.2f..1.0f
                        )
                    }

                    HorizontalDivider(color = Color(0x33FFFFFF))

                    val cbMode = GameConfigManager.captainMode(screenCtx, titleId)
                    if (cbMode != "Off") {
                        Text("Captain Blood • Test $cbMode", color = Color.White)
                        Button(onClick = {
                            val report = screenCtx.getSharedPreferences("cb_diagnostics", Context.MODE_PRIVATE)
                                .getString("report", "Waiting for runtime")
                            val cm = screenCtx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Captain Blood", report))
                            Toast.makeText(screenCtx, "Report copied", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy test report") }
                    } else if (titleId != "global" && titleId != "CUSA00000") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Compatibility • This game", color = Color.White,
                                fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(checked = nextCompat, onCheckedChange = { enabled ->
                                GameConfigManager.setTitleCompat(screenCtx, titleId, enabled)
                                nextCompat = enabled
                            })
                        }
                        Text(if (nextCompat != bootCompat) "Restart game to apply" else
                            "Accurate readbacks, buffer copies, 60 Hz VBlank, no FPS hook. May reduce FPS.",
                            color = Color.LightGray, fontSize = 11.sp)
                    }
                    // Section: Display, FPS & Logs
                    Text("DISPLAY, FPS & LOGS", color = Color(0xFF9E7BFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Real-Time FPS Counter", color = Color.White, fontSize = 13.sp)
                        Switch(
                            checked = showFpsPill,
                            onCheckedChange = { enabled ->
                                showFpsPill = enabled
                                GameConfigManager.setFpsOverlayEnabled(screenCtx, enabled)
                            }
                        )
                    }


                    if (showFpsPill) RenderHudMetric.entries.forEach { metric ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(metric.label, color = Color.White, fontSize = 13.sp)
                            Switch(checked = metric in hudMetrics, onCheckedChange = { enabled ->
                                RenderHudSettings.setVisible(screenCtx, metric, enabled)
                                hudMetrics = RenderHudSettings.visible(screenCtx)
                            })
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Record FPS diagnostics (relaunch game)", color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.weight(1f))
                        Switch(checked = captureFps, onCheckedChange = {
                            captureFps = it
                            RenderHudSettings.setRecordDiagnostics(screenCtx, it)
                        })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Phone Motion (Gyro + Tilt)", color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.weight(1f))
                        Switch(checked = phoneMotionEnabled, onCheckedChange = onPhoneMotionChange)
                    }
                    Text(
                        "ZeroFG Frame Gen: ${GameConfigManager.frameGenLabel(fgMode)}",
                        color = Color(0xFFCCCCCC),
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf("off" to "OFF", "2x" to "2x Fast", "2x_hq" to "2x HQ").forEach { (modeVal, label) ->
                            val selected = fgMode == modeVal
                            Button(
                                enabled = !bootCompat && cap == 0 && GameConfigManager.getThermalProfile(screenCtx) != "compat",
                                onClick = {
                                    fgMode = modeVal
                                    GameConfigManager.setFrameGenMode(screenCtx, titleId, modeVal)
                                    Toast.makeText(
                                        screenCtx,
                                        "ZeroFG -> $label (Relaunch game to apply)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (selected) Color(0xFF00BFA5) else Color(0xFF282B38)
                                ),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) {
                                Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("GPU & Driver Log", color = Color.White, fontSize = 13.sp)
                            Text(
                                if (gpuLogEnabled) "Vulkan / Turnip / Glitch filter ON" else "OFF (0% CPU load)",
                                color = if (gpuLogEnabled) Color(0xFF69F0AE) else Color(0xFF9E9E9E),
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = gpuLogEnabled,
                            onCheckedChange = { enabled ->
                                gpuLogEnabled = enabled
                                GameConfigManager.setGpuDriverLogEnabled(screenCtx, enabled)
                                Toast.makeText(
                                    screenCtx,
                                    if (enabled) "GPU/Driver Log ON (Glitch/Stutter filter)" else "GPU/Driver Log OFF (0% CPU load)",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }

                    Button(
                        onClick = {
                            isDrawerOpen = false
                            showLogPanel = !showLogPanel
                        },
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Text(if (showLogPanel) "Hide GPU / Driver Log" else "Open GPU / Driver Log", fontSize = 12.sp)
                    }

                    HorizontalDivider(color = Color(0x33FFFFFF))

                    // Section: Session
                    Button(
                        onClick = {
                            isDrawerOpen = false
                            onExitClick()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) {
                        Text("Exit Game", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Toggleable Live GPU / Driver / Glitch Log Drawer (strict graphics filter)
            if (showLogPanel) {
                var panelText by remember { mutableStateOf(sessionLog) }
                LaunchedEffect(Unit) {
                    var seen = -1L
                    while (true) {
                        val version = GameBootManager.getGpuLogVersion()
                        if (version != seen) {
                            panelText = GameBootManager.getGpuDriverLogText()
                            seen = version
                        }
                        delay(400L)
                    }
                }
                val ctx = LocalContext.current
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.92f)
                        .height(235.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xF20B1220))
                        .border(1.dp, if (gpuLogEnabled) Color(0xFF00BFA5) else Color(0xFF546E7A), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (gpuLogEnabled) "GPU / Driver / Glitch Log (ON)" else "GPU / Driver Log (OFF)",
                            color = if (gpuLogEnabled) Color(0xFF69F0AE) else Color(0xFFB0BEC5),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Button(
                                onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("GG4 GPU Log", panelText))
                                    Toast.makeText(ctx, "GPU/Driver log copied!", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.height(28.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) { Text("Copy", fontSize = 11.sp) }
                            Button(
                                onClick = {
                                    GameBootManager.clearGpuDriverLogs()
                                    Toast.makeText(ctx, "GPU log cleared", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F)),
                                modifier = Modifier.height(28.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) { Text("Clear", fontSize = 11.sp) }
                            Button(
                                onClick = { showLogPanel = false },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                                modifier = Modifier.height(28.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) { Text("X", fontSize = 11.sp) }
                        }
                    }
                    Text(
                        text = panelText,
                        color = Color(0xFFD9ECFF),
                        fontSize = 11.sp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}

@Composable
private fun Ds4TouchButton(
    label: String,
    width: Dp = 50.dp,
    height: Dp = 44.dp,
    circle: Boolean = false,
    accent: Color = Color(0xFF3A7AFE),
    onHoldChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = if (circle) CircleShape else RoundedCornerShape(10.dp)
    val bg = if (pressed) accent.copy(alpha = 0.80f) else Color(0x88121826)
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(bg)
            .border(1.5.dp, accent.copy(alpha = 0.85f), shape)
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onHoldChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onHoldChange(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun IsolatedFpsHudPill(
    vblankFreq: Int,
    bootFgMode: String,
    surfaceSize: String,
    metrics: Set<RenderHudMetric>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var sample by remember { mutableStateOf<GameBootManager.RenderSample?>(null) }
    var temperature by remember { mutableStateOf<Float?>(null) }
    var frameGenState by remember { mutableStateOf("") }
    LaunchedEffect(metrics) {
        var nextTemperature = 0L
        while (true) {
            sample = GameBootManager.getRenderSample()
            frameGenState = GameBootManager.getLiveFrameGenState()
            val now = android.os.SystemClock.elapsedRealtime()
            if (RenderHudMetric.BATTERY in metrics && now >= nextTemperature) {
                temperature = RenderHudSettings.batteryCelsius(context)
                nextTemperature = now + 5000L
            }
            delay(500L)
        }
    }
    val fps = sample?.fps ?: 0f
    val frameMs = sample?.frameMs ?: 0f
    val fpsColor = when {
        fps <= 0.1f -> Color(0xFFB0BEC5)
        fps >= 29f -> Color(0xFF69F0AE)
        fps >= 25f -> Color(0xFFFFD54F)
        else -> Color(0xFFFF5252)
    }
    val fpsText = buildList {
        if (RenderHudMetric.FPS in metrics) add(if (fps > 0.1f) formatRender("%.0f Render FPS", fps) else "-- Render FPS")
        if (RenderHudMetric.FRAME_TIME in metrics) add(if (frameMs > 0.1f) formatRender("%.1f ms", frameMs) else "-- ms")
        if (RenderHudMetric.VBLANK in metrics) add("VBlank target: $vblankFreq")
        if (RenderHudMetric.SURFACE in metrics) add("Surface $surfaceSize")
        if (RenderHudMetric.FRAME_GEN in metrics) {
            add(if (bootFgMode == "off") "FG off"
                else "FG ${GameConfigManager.frameGenLabel(bootFgMode)}${if (frameGenState.isBlank()) "" else " $frameGenState"}")
        }
        if (RenderHudMetric.BATTERY in metrics) add(temperature?.let { formatRender("Battery %.1f °C", it) } ?: "Battery -- °C")
    }.joinToString(" | ")
    Box(
        modifier = modifier
            .safeDrawingPadding()
            .padding(start = 10.dp, top = 6.dp)
            .background(Color(0xB80B0D14), RoundedCornerShape(8.dp))
            .border(1.dp, fpsColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        Text(
            text = fpsText,
            color = fpsColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

private fun formatRender(format: String, number: Float): String =
    String.format(java.util.Locale.US, format, number)
