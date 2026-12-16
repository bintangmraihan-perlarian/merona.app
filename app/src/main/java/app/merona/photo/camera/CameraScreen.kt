package app.merona.photo.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.provider.MediaStore
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.merona.photo.ai.AiEdits
import app.merona.photo.ai.AiEffects
import app.merona.photo.ai.AiPackRepository
import app.merona.photo.ai.AiStore
import app.merona.photo.ai.CleanDetailState
import app.merona.photo.ui.BitmapLoader
import app.merona.photo.ui.MeronaColors
import app.merona.photo.ui.MeronaType
import app.merona.photo.ui.DarkroomSurface
import app.merona.photo.ui.GalleryPhoto
import app.merona.photo.ui.GlassIconButton
import app.merona.photo.ui.GlassToast
import app.merona.photo.ui.LiquidGlass
import app.merona.photo.ui.Preset
import app.merona.photo.ui.RulerSlider
import app.merona.photo.ui.neutralParams
import app.merona.photo.ui.saveEditedThumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.merona_core.EditParams
import uniffi.merona_core.EditSnapshot
import uniffi.merona_core.editSaveJson
import uniffi.merona_core.imageCropAspect
import uniffi.merona_core.imageOpen
import uniffi.merona_core.imageRender
import uniffi.merona_core.presetBakeLut
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Mode(val label: String) { PHOTO("Photo"), VIDEO("Video"), PRO("Pro") }
private enum class FlashMode(val label: String) { OFF("Off"), AUTO("Auto"), ON("On") }
private enum class GridMode(val label: String) {
    OFF("Off"), THIRDS("3×3"), QUARTERS("4×4"), GOLDEN("Golden")
}
private enum class TimerMode(val label: String, val seconds: Int) {
    OFF("Off", 0), THREE("3s", 3), TEN("10s", 10)
}

private val RATIOS = listOf("3:4" to 3f / 4f, "9:16" to 9f / 16f, "1:1" to 1f, "2:3" to 2f / 3f)
private val LOCK_YELLOW = Color(0xFFFFD60A)
private const val LIVE_LUT_SIZE = 17

@Composable
fun CameraScreen(
    presets: List<Preset>,
    onBack: () -> Unit,
    onCaptured: (GalleryPhoto) -> Unit = {},
) {
    DarkroomSurface {
        CameraScreenContent(presets, onBack, onCaptured)
    }
}

@Composable
private fun CameraScreenContent(
    presets: List<Preset>,
    onBack: () -> Unit,
    onCaptured: (GalleryPhoto) -> Unit,
) {
    val palette = MeronaColors
    val context = LocalContext.current
    val density = LocalDensity.current
    val controller = remember { CameraController(context) }
    val scope = rememberCoroutineScope()
    val camPrefs = remember { context.getSharedPreferences("merona_camera", Context.MODE_PRIVATE) }

    var granted by remember { mutableStateOf(controller.hasPermission()) }
    var mode by remember {
        mutableStateOf(
            Mode.entries.firstOrNull { it.name == camPrefs.getString("mode", null) } ?: Mode.PHOTO,
        )
    }
    var flash by remember {
        mutableStateOf(
            FlashMode.entries.firstOrNull { it.name == camPrefs.getString("flash", null) } ?: FlashMode.OFF,
        )
    }
    var grid by remember {
        mutableStateOf(
            GridMode.entries.firstOrNull { it.name == camPrefs.getString("grid", null) } ?: GridMode.OFF,
        )
    }
    var timer by remember {
        mutableStateOf(
            TimerMode.entries.firstOrNull { it.name == camPrefs.getString("timer", null) } ?: TimerMode.OFF,
        )
    }
    var ratioIndex by remember {
        mutableIntStateOf(camPrefs.getInt("ratioIndex", 0).coerceIn(0, RATIOS.lastIndex))
    }
    var filterIndex by remember {
        val savedName = camPrefs.getString("filterName", null)
        val idx = if (savedName.isNullOrEmpty()) -1 else presets.indexOfFirst { it.name == savedName }
        mutableIntStateOf(idx)
    }
    var lowLightAi by remember { mutableStateOf(camPrefs.getBoolean("lowLightAi", false)) }
    LaunchedEffect(Unit) { AiPackRepository.init(context) }

    // Multi-lens / hardware zoom state.
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var zoomRange by remember { mutableStateOf(controller.zoomRange()) }

    // Horizon level roll angle in degrees (active only when Grid is enabled).
    var horizonRollDeg by remember { mutableFloatStateOf(0f) }
    DisposableEffect(context, grid) {
        if (grid == GridMode.OFF) {
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            var smoothX = 0f
            var smoothY = 9.8f
            val sensorListener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    smoothX = smoothX * 0.82f + event.values[0] * 0.18f
                    smoothY = smoothY * 0.82f + event.values[1] * 0.18f
                    val rawDeg = Math.toDegrees(kotlin.math.atan2(smoothX.toDouble(), smoothY.toDouble())).toFloat()
                    // Wrap relative to the nearest 90° upright axis so it works in portrait & landscape!
                    var rel = ((rawDeg + 45f).mod(90f)) - 45f
                    if (rel > 45f) rel -= 90f
                    horizonRollDeg = rel
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (sm != null && accel != null) {
                sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_UI)
            }
            onDispose {
                sm?.unregisterListener(sensorListener)
            }
        }
    }

    // Physical device orientation listener -> smoothly rotates all camera icons upright.
    var targetDeviceDeg by remember { mutableFloatStateOf(0f) }
    var physicalSurfaceRotation by remember { mutableIntStateOf(Surface.ROTATION_0) }
    val iconRotation by animateFloatAsState(
        targetValue = targetDeviceDeg,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 400f),
        label = "cameraIconRotation",
    )

    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val snapped = when {
                    orientation >= 325 || orientation < 35 -> 0
                    orientation in 55..125 -> 90
                    orientation in 145..215 -> 180
                    orientation in 235..305 -> 270
                    else -> return
                }
                physicalSurfaceRotation = when (snapped) {
                    90 -> Surface.ROTATION_270
                    180 -> Surface.ROTATION_180
                    270 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                // Rotate UI counter-clockwise to the device's physical tilt so icons stay upright.
                val desired = when (snapped) {
                    90 -> -90f
                    180 -> 180f
                    270 -> 90f
                    else -> 0f
                }
                targetDeviceDeg = desired
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }

    // Persist camera settings whenever the user changes them.
    LaunchedEffect(mode, flash, grid, timer, ratioIndex, filterIndex, lowLightAi, presets) {
        val filterName = if (filterIndex >= 0) presets.getOrNull(filterIndex)?.name ?: "" else ""
        camPrefs.edit()
            .putString("mode", mode.name)
            .putString("flash", flash.name)
            .putString("grid", grid.name)
            .putString("timer", timer.name)
            .putInt("ratioIndex", ratioIndex)
            .putString("filterName", filterName)
            .putBoolean("lowLightAi", lowLightAi)
            .apply()
    }

    var showFilters by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var toastIsError by remember { mutableStateOf(false) }

    // Tap-to-focus + vertical EV dial + yellow AE/AF lock (Photo / Video mode).
    var focusMarker by remember { mutableStateOf<Offset?>(null) }
    var evLocked by remember { mutableStateOf(false) }
    var photoEv by remember { mutableFloatStateOf(0f) }
    var evInteractionTick by remember { mutableIntStateOf(0) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }

    // Isolated Pro mode state (switching back to Photo/Video resets camera to full Auto!).
    var proSelected by remember { mutableStateOf<Int?>(null) }
    var proEv by remember { mutableFloatStateOf(0f) }
    var proShutter by remember { mutableFloatStateOf(0f) }
    var proIso by remember { mutableFloatStateOf(0f) }
    var proWb by remember { mutableFloatStateOf(0f) }
    var proFocus by remember { mutableFloatStateOf(0f) }

    var recording by remember { mutableStateOf(false) }
    var recordingSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var capturing by remember { mutableStateOf(false) }

    var glView by remember { mutableStateOf<CameraGlView?>(null) }
    var cameraSurfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var cameraSurface by remember { mutableStateOf<Surface?>(null) }

    fun notify(msg: String, error: Boolean = false) {
        toastIsError = error
        toast = msg
    }

    // Enforce strict Pro vs Photo/Video mode isolation on CameraController.
    LaunchedEffect(mode) {
        val isPro = mode == Mode.PRO
        controller.manualEnabled = isPro
        if (isPro) {
            controller.exposureNs = if (proShutter < 1f) null else (1e9 / proShutter).toLong()
            controller.iso = if (proIso < 1f) null else proIso.toInt()
            controller.tint = if (abs(proWb) < 0.05f) null else proWb
            controller.focusDiopters = if (proFocus <= 0.05f) null else proFocus
            controller.setEvStops(proEv)
        } else {
            controller.setEvStops(photoEv)
        }
        controller.applyManualLive()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        granted = results[Manifest.permission.CAMERA] == true || controller.hasPermission()
    }

    LaunchedEffect(Unit) {
        if (!granted) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.close()
            glView?.releaseResources()
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2400)
            toast = ""
            toastIsError = false
        }
    }

    LaunchedEffect(focusMarker, evLocked, evInteractionTick) {
        if (focusMarker != null && !evLocked) {
            delay(3500)
            focusMarker = null
        }
    }

    LaunchedEffect(recording) {
        if (recording) {
            recordingSec = 0
            while (true) {
                delay(1000)
                recordingSec++
            }
        }
    }

    val aspect = RATIOS[ratioIndex].second
    val useFilter = filterIndex >= 0
    val noCamera = remember { controller.listCameras().isEmpty() }

    // Bake exact 17×17×17 3D LUT via merona-core WGSL shader and upload directly to GLES 3.0 CameraGlView!
    // Guarantees 60/120 FPS, full native sharpness, and exact viewfinder-to-capture parity on every phone.
    LaunchedEffect(glView, useFilter, filterIndex, presets) {
        val view = glView ?: return@LaunchedEffect
        val preset = if (useFilter) presets.getOrNull(filterIndex) else null
        if (preset == null || preset.summary == null) {
            view.setLut(null, 0)
            return@LaunchedEffect
        }
        val lutBytes = withContext(Dispatchers.Default) {
            runCatching { presetBakeLut(preset.toParams(), LIVE_LUT_SIZE.toUInt()) }.getOrNull()
        }
        view.setLut(lutBytes, LIVE_LUT_SIZE)
    }

    val curEv by rememberUpdatedState(photoEv)
    val curEvLocked by rememberUpdatedState(evLocked)
    val curFocusMarker by rememberUpdatedState(focusMarker)
    val curZoom by rememberUpdatedState(zoomRatio)
    val curZoomRange by rememberUpdatedState(zoomRange)
    val rotModifier = Modifier.graphicsLayer { rotationZ = iconRotation }

    Box(Modifier.fillMaxSize().background(palette.canvas)) {
        // The preview lives in the space left between the top bar and bottom camera controls.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = with(density) { topBarHeightPx.toDp() },
                    bottom = with(density) { bottomBarHeightPx.toDp() },
                ),
            contentAlignment = Alignment.Center,
        ) {
          BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val availW = maxWidth
            val availH = maxHeight
            val previewW = if (availW / availH.coerceAtLeast(1.dp) > aspect) availH * aspect else availW
            val previewH = previewW / aspect
            // Viewfinder frame: GLES 3.0 3D-LUT preview cropping the native 4:3 stream cleanly.
            Box(
            modifier = Modifier
                .size(previewW, previewH)
                .clipToBounds()
                .onSizeChanged { viewfinderSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, gestureZoom, _ ->
                        if (abs(gestureZoom - 1f) > 0.004f) {
                            val next = (curZoom * gestureZoom).coerceIn(curZoomRange.start, curZoomRange.endInclusive)
                            zoomRatio = next
                            controller.setZoom(next)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            if (curEvLocked) {
                                evLocked = false
                                photoEv = 0f
                                controller.clearFocusAndUnlock()
                                focusMarker = null
                                notify("AE/AF Unlocked")
                            } else {
                                val nx = (offset.x / w).coerceIn(0f, 1f)
                                val ny = (offset.y / h).coerceIn(0f, 1f)
                                photoEv = 0f
                                controller.setEvStops(0f)
                                controller.focusAndMeterAt(nx, ny)
                                focusMarker = offset
                                evInteractionTick++
                            }
                        },
                        onLongPress = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = (offset.x / w).coerceIn(0f, 1f)
                            val ny = (offset.y / h).coerceIn(0f, 1f)
                            evLocked = true
                            controller.focusAndMeterAt(nx, ny)
                            controller.setAeLock(true)
                            focusMarker = offset
                            evInteractionTick++
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                        if (curFocusMarker == null) return@detectVerticalDragGestures
                        change.consume()
                        val next = (curEv - dragAmount / 120f).coerceIn(-3f, 3f)
                        photoEv = next
                        controller.setEvStops(next)
                        evInteractionTick++
                    }
                },
        ) {
            if (granted && noCamera) {
                Text(
                    text = "No camera available on this device",
                    color = palette.muted,
                    style = MeronaType.body,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            if (granted && !noCamera) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        CameraGlView(ctx) { st, surf ->
                            cameraSurfaceTexture = st
                            cameraSurface = surf
                            val id = controller.cameraId
                            val nativeSize = controller.nativePreviewSize(id)
                            if (nativeSize != null) {
                                st.setDefaultBufferSize(nativeSize.width, nativeSize.height)
                                val swapped = controller.sensorOrientation(id) % 180 != 0
                                val uprightAspect = if (swapped) {
                                    nativeSize.height.toFloat() / nativeSize.width.toFloat()
                                } else {
                                    nativeSize.width.toFloat() / nativeSize.height.toFloat()
                                }
                                glView?.setBufferAspect(uprightAspect)
                            }
                            controller.flashState = when (flash) {
                                FlashMode.OFF -> 0; FlashMode.AUTO -> 1; FlashMode.ON -> 2
                            }
                            controller.manualEnabled = (mode == Mode.PRO)
                            controller.open(id, surf) { err ->
                                if (err != null) notify(err, error = true)
                            }
                        }.also { glView = it }
                    },
                )
            }

            // Composition grid + Horizon level indicator (snaps amber when level within 1.5°).
            if (grid != GridMode.OFF) {
                val isLevel = abs(horizonRollDeg) < 1.5f
                val levelColor = if (isLevel) palette.accent else Color(0xCCFFFFFF)
                Canvas(Modifier.fillMaxSize()) {
                    val lines = when (grid) {
                        GridMode.THIRDS -> listOf(1f / 3f, 2f / 3f)
                        GridMode.QUARTERS -> listOf(0.25f, 0.5f, 0.75f)
                        GridMode.GOLDEN -> listOf(0.382f, 0.618f)
                        GridMode.OFF -> emptyList()
                    }
                    lines.forEach { f ->
                        drawLine(Color(0x55FFFFFF), Offset(size.width * f, 0f), Offset(size.width * f, size.height), 1.dp.toPx())
                        drawLine(Color(0x55FFFFFF), Offset(0f, size.height * f), Offset(size.width, size.height * f), 1.dp.toPx())
                    }
                    // Center horizon level: two fixed reference ticks + tilting inner bar.
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val halfBar = 34.dp.toPx()
                    val gap = 10.dp.toPx()
                    val refLen = 14.dp.toPx()
                    val stroke = 1.75.dp.toPx()
                    drawLine(levelColor.copy(alpha = 0.75f), Offset(cx - halfBar - gap - refLen, cy), Offset(cx - halfBar - gap, cy), stroke, cap = StrokeCap.Round)
                    drawLine(levelColor.copy(alpha = 0.75f), Offset(cx + halfBar + gap, cy), Offset(cx + halfBar + gap + refLen, cy), stroke, cap = StrokeCap.Round)
                    val rad = Math.toRadians(if (isLevel) 0.0 else (-horizonRollDeg).toDouble())
                    val dx = (kotlin.math.cos(rad) * halfBar).toFloat()
                    val dy = (kotlin.math.sin(rad) * halfBar).toFloat()
                    drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), stroke, cap = StrokeCap.Round)
                }
            }

            // Focus reticle + Vertical EV dial right beside it.
            focusMarker?.let { point ->
                val reticleColor = if (evLocked) LOCK_YELLOW else Color.White
                val rectHalfPx = with(density) { 30.dp.toPx() }
                val dialGapPx = with(density) { 44.dp.toPx() }
                val dialW = with(density) { 26.dp.toPx() }
                val dialH = with(density) { 108.dp.toPx() }

                val clampedX = point.x.coerceIn(rectHalfPx + 8f, (viewfinderSize.width - rectHalfPx - 8f).coerceAtLeast(rectHalfPx + 8f))
                val clampedY = point.y.coerceIn(rectHalfPx + 8f, (viewfinderSize.height - rectHalfPx - 8f).coerceAtLeast(rectHalfPx + 8f))

                Canvas(Modifier.fillMaxSize()) {
                    val r = rectHalfPx
                    val arm = 12.dp.toPx()
                    val stroke = 1.75.dp.toPx()
                    drawLine(reticleColor, Offset(clampedX - r, clampedY - r), Offset(clampedX - r + arm, clampedY - r), stroke)
                    drawLine(reticleColor, Offset(clampedX - r, clampedY - r), Offset(clampedX - r, clampedY - r + arm), stroke)
                    drawLine(reticleColor, Offset(clampedX + r, clampedY - r), Offset(clampedX + r - arm, clampedY - r), stroke)
                    drawLine(reticleColor, Offset(clampedX + r, clampedY - r), Offset(clampedX + r, clampedY - r + arm), stroke)
                    drawLine(reticleColor, Offset(clampedX - r, clampedY + r), Offset(clampedX - r + arm, clampedY + r), stroke)
                    drawLine(reticleColor, Offset(clampedX - r, clampedY + r), Offset(clampedX - r, clampedY + r - arm), stroke)
                    drawLine(reticleColor, Offset(clampedX + r, clampedY + r), Offset(clampedX + r - arm, clampedY + r), stroke)
                    drawLine(reticleColor, Offset(clampedX + r, clampedY + r), Offset(clampedX + r, clampedY + r - arm), stroke)
                }

                val showOnLeft = clampedX + dialGapPx + dialW > viewfinderSize.width - 12f
                val dialX = if (showOnLeft) (clampedX - dialGapPx - dialW) else (clampedX + dialGapPx)
                val dialY = (clampedY - dialH / 2f).coerceIn(12f, (viewfinderSize.height - dialH - 12f).coerceAtLeast(12f))

                VerticalEvDial(
                    ev = photoEv,
                    tint = reticleColor,
                    modifier = Modifier
                        .offset { IntOffset(dialX.roundToInt(), dialY.roundToInt()) }
                        .size(width = 26.dp, height = 108.dp),
                )

                if (evLocked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .then(rotModifier)
                            .clip(CircleShape)
                            .background(LOCK_YELLOW)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "AE/AF LOCK",
                            color = Color.Black,
                            style = MeronaType.numericSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (countdown > 0) {
                Text(
                    text = countdown.toString(),
                    color = Color.White,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).then(rotModifier),
                )
            }
            }
          }
        }

        // Top controls bar (all icons smoothly rotate with physical phone orientation!).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { topBarHeightPx = it.height }
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", modifier = rotModifier) { onBack() }

            if (recording) {
                LiquidGlass(corner = 18.dp, shape = CircleShape, tint = Color(0xCC16161A), modifier = rotModifier) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(palette.danger))
                        Text(
                            text = "%02d:%02d".format(recordingSec / 60, recordingSec % 60),
                            color = Color.White,
                            style = MeronaType.numeric,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassIconButton(flashIcon(flash), "Flash", active = flash != FlashMode.OFF, modifier = rotModifier) {
                    flash = when (flash) {
                        FlashMode.OFF -> FlashMode.AUTO
                        FlashMode.AUTO -> FlashMode.ON
                        FlashMode.ON -> FlashMode.OFF
                    }
                    controller.flashState = when (flash) {
                        FlashMode.OFF -> 0; FlashMode.AUTO -> 1; FlashMode.ON -> 2
                    }
                    controller.applyManualLive()
                    notify("Flash ${flash.label}")
                }
                GlassIconButton(Icons.Rounded.AspectRatio, "Aspect ratio", modifier = rotModifier) {
                    ratioIndex = (ratioIndex + 1) % RATIOS.size
                    notify("Ratio ${RATIOS[ratioIndex].first}")
                }
                GlassIconButton(Icons.Rounded.GridOn, "Grid", active = grid != GridMode.OFF, modifier = rotModifier) {
                    grid = when (grid) {
                        GridMode.OFF -> GridMode.THIRDS
                        GridMode.THIRDS -> GridMode.QUARTERS
                        GridMode.QUARTERS -> GridMode.GOLDEN
                        GridMode.GOLDEN -> GridMode.OFF
                    }
                    notify("Grid ${grid.label}")
                }
                GlassIconButton(Icons.Rounded.Timer, "Timer", active = timer != TimerMode.OFF, modifier = rotModifier) {
                    timer = when (timer) {
                        TimerMode.OFF -> TimerMode.THREE
                        TimerMode.THREE -> TimerMode.TEN
                        TimerMode.TEN -> TimerMode.OFF
                    }
                    notify("Timer ${timer.label}")
                }
                GlassIconButton(
                    Icons.Rounded.LightMode,
                    "Low-light AI",
                    active = lowLightAi,
                    modifier = rotModifier,
                ) {
                    lowLightAi = !lowLightAi
                    if (lowLightAi && !AiEffects.cleanDetailPackReady()) {
                        notify("Download Clean Detail pack to use on capture", error = true)
                    } else {
                        notify(if (lowLightAi) "Low-light AI applies on capture" else "Low-light AI off")
                    }
                }
            }
        }

        // Bottom camera controls stack.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomBarHeightPx = it.height }
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(visible = toast.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                GlassToast(text = toast, isError = toastIsError)
            }

            if (showFilters) {
                FilterStrip(presets, filterIndex) { picked ->
                    filterIndex = picked
                    showFilters = false
                    notify(if (picked < 0) "Filter off" else presets.getOrNull(picked)?.name ?: "Filter")
                }
            }

            // Multi-lens / Zoom switcher pill (0.5x / 1x / 2x / 3x based on device hardware).
            val lensStops = remember(zoomRange) {
                buildList {
                    if (zoomRange.start <= 0.65f) add(zoomRange.start.coerceAtLeast(0.5f))
                    add(1f)
                    if (zoomRange.endInclusive >= 2f) add(2f)
                    if (zoomRange.endInclusive >= 3f) add(3f)
                }
            }
            if (lensStops.size > 1 && !showFilters && proSelected == null) {
                LiquidGlass(corner = 20.dp, shape = CircleShape, tint = Color(0x99121216)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        lensStops.forEach { stop ->
                            val isClosest = abs(zoomRatio - stop) < 0.15f ||
                                (stop == lensStops.minByOrNull { abs(it - zoomRatio) } && abs(zoomRatio - stop) < 0.25f)
                            val label = if (isClosest && abs(zoomRatio - stop) >= 0.08f) {
                                "%.1f×".format(zoomRatio)
                            } else if (stop < 1f) {
                                "%.1f×".format(stop)
                            } else {
                                "${stop.roundToInt()}×"
                            }
                            Box(
                                modifier = Modifier
                                    .then(rotModifier)
                                    .defaultMinSize(minWidth = 34.dp, minHeight = 30.dp)
                                    .clip(CircleShape)
                                    .background(if (isClosest) palette.glassActivePill else Color.Transparent)
                                    .clickable {
                                        zoomRatio = stop
                                        controller.setZoom(stop)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    color = if (isClosest) palette.accent else palette.text,
                                    style = MeronaType.numericSmall,
                                )
                            }
                        }
                    }
                }
            }

            // Pro Mode: floating horizontal dial picker ABOVE the 5-option LiquidGlass bar,
            // complete with a 1-tap "Auto" reset button!
            if (mode == Mode.PRO) {
                val activePro = proSelected
                AnimatedVisibility(visible = activePro != null, enter = fadeIn(), exit = fadeOut()) {
                    if (activePro != null) {
                        ProDialPicker(
                            selectedIndex = activePro,
                            ev = proEv,
                            shutter = proShutter,
                            iso = proIso,
                            wb = proWb,
                            focus = proFocus,
                            onResetAuto = {
                                when (activePro) {
                                    0 -> { proEv = 0f; controller.setEvStops(0f) }
                                    1 -> { proShutter = 0f; controller.exposureNs = null; controller.applyManualLive() }
                                    2 -> { proIso = 0f; controller.iso = null; controller.applyManualLive() }
                                    3 -> { proWb = 0f; controller.tint = null; controller.applyManualLive() }
                                    4 -> { proFocus = 0f; controller.focusDiopters = null; controller.applyManualLive() }
                                }
                            },
                            onChange = { v ->
                                when (activePro) {
                                    0 -> { proEv = v; controller.setEvStops(v) }
                                    1 -> { proShutter = v; controller.exposureNs = if (v < 1f) null else (1e9 / v).toLong(); controller.applyManualLive() }
                                    2 -> { proIso = v; controller.iso = if (v < 1f) null else v.toInt(); controller.applyManualLive() }
                                    3 -> { proWb = v; controller.tint = if (abs(v) < 0.05f) null else v; controller.applyManualLive() }
                                    4 -> { proFocus = v; controller.focusDiopters = if (v <= 0.05f) null else v; controller.applyManualLive() }
                                }
                            },
                        )
                    }
                }

                ProOptionBar(
                    selected = proSelected,
                    ev = proEv,
                    shutter = proShutter,
                    iso = proIso,
                    wb = proWb,
                    focus = proFocus,
                    iconRotation = iconRotation,
                    onToggle = { idx -> proSelected = if (proSelected == idx) null else idx },
                )
            }

            // Shutter row.
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = "Filters",
                    active = showFilters || useFilter,
                    size = 48.dp,
                    modifier = rotModifier,
                ) {
                    showFilters = !showFilters
                }

                ShutterButton(
                    video = mode == Mode.VIDEO,
                    recording = recording,
                    enabled = !capturing && countdown == 0,
                ) {
                    val captureRot = physicalSurfaceRotation
                    when (mode) {
                        Mode.VIDEO -> {
                            if (!recording) {
                                if (!controller.hasAudioPermission()) {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                }
                                val temp = File(context.cacheDir, "rec-${System.currentTimeMillis()}.mp4")
                                controller.startRecording(temp, captureRot) { err ->
                                    if (err == null) {
                                        recording = true
                                    } else {
                                        notify(err, error = true)
                                    }
                                }
                            } else {
                                recording = false
                                controller.stopRecording { savedName, savedUri, err ->
                                    if (err != null) {
                                        notify(err, error = true)
                                    } else if (savedName != null && savedUri != null) {
                                        onCaptured(
                                            GalleryPhoto(
                                                uri = savedUri,
                                                name = savedName,
                                                dateAdded = System.currentTimeMillis() / 1000,
                                                width = 0,
                                                height = 0,
                                            ),
                                        )
                                        notify("Saved $savedName")
                                    }
                                }
                            }
                        }
                        Mode.PHOTO, Mode.PRO -> {
                            scope.launch {
                                capturing = true
                                if (timer.seconds > 0) {
                                    for (s in timer.seconds downTo 1) {
                                        countdown = s
                                        delay(1000)
                                    }
                                    countdown = 0
                                }
                                notify("Capturing…")
                                val filterPreset = presets.getOrNull(filterIndex)?.takeIf { useFilter }
                                val filterParams = filterPreset?.toParams()
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        captureStill(
                                            context,
                                            controller,
                                            captureRot,
                                            aspect,
                                            filterParams,
                                            filterPreset?.name,
                                            lowLightAi,
                                        )
                                    }
                                }
                                result.onSuccess { photo ->
                                    onCaptured(photo)
                                    notify("Saved ${photo.name}")
                                }.onFailure { notify(it.message ?: "Capture failed", error = true) }
                                capturing = false
                            }
                        }
                    }
                }

                GlassIconButton(
                    icon = Icons.Rounded.Cameraswitch,
                    contentDescription = "Switch camera",
                    enabled = !recording,
                    size = 48.dp,
                    modifier = rotModifier,
                ) {
                    val st = cameraSurfaceTexture
                    val surf = cameraSurface
                    if (st == null || surf == null || !surf.isValid) {
                        notify("Preview not ready", error = true)
                        return@GlassIconButton
                    }
                    val nextId = controller.nextCameraId()
                    if (nextId == null) {
                        notify("Only one camera available")
                        return@GlassIconButton
                    }
                    zoomRatio = 1f
                    zoomRange = controller.zoomRange(nextId)
                    controller.zoomRatio = 1f
                    val nextSize = controller.nativePreviewSize(nextId)
                    if (nextSize != null) {
                        st.setDefaultBufferSize(nextSize.width, nextSize.height)
                        val swapped = controller.sensorOrientation(nextId) % 180 != 0
                        val uprightAspect = if (swapped) {
                            nextSize.height.toFloat() / nextSize.width.toFloat()
                        } else {
                            nextSize.width.toFloat() / nextSize.height.toFloat()
                        }
                        glView?.setBufferAspect(uprightAspect)
                    }
                    controller.switchCamera(surf) { openedId, err ->
                        evLocked = false
                        focusMarker = null
                        if (err != null) {
                            notify(err, error = true)
                        } else {
                            notify(if (controller.isFrontFacing(openedId)) "Front camera" else "Back camera")
                        }
                    }
                }
            }

            // Mode selector pill.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Mode.entries.forEach { entry ->
                    val active = entry == mode
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(CircleShape)
                            .background(if (active) palette.glassActivePill else Color.Transparent)
                            .clickable(enabled = !recording) {
                                mode = entry
                                if (entry != Mode.PRO) proSelected = null
                            }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = entry.label,
                            color = if (active) palette.accent else palette.muted,
                            style = MeronaType.label,
                        )
                    }
                }
            }
        }
    }
}

/** Vertical EV dial picker shown beside the tap-to-focus rectangle. */
@Composable
private fun VerticalEvDial(
    ev: Float,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(
            imageVector = Icons.Rounded.LightMode,
            contentDescription = "Exposure",
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp)) {
            val cx = size.width / 2f
            val h = size.height
            val norm = ((ev + 3f) / 6f).coerceIn(0f, 1f)
            val thumbY = h * (1f - norm)

            drawLine(tint.copy(alpha = 0.35f), Offset(cx, 0f), Offset(cx, h), 1.25.dp.toPx(), StrokeCap.Round)
            val ticks = 9
            for (i in 0..ticks) {
                val ty = h * i / ticks.toFloat()
                val halfW = if (i == ticks / 2) 5.dp.toPx() else 2.5.dp.toPx()
                drawLine(tint.copy(alpha = 0.5f), Offset(cx - halfW, ty), Offset(cx + halfW, ty), 1.dp.toPx(), StrokeCap.Round)
            }
            drawLine(tint, Offset(cx, h / 2f), Offset(cx, thumbY), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(tint, radius = 4.5.dp.toPx(), center = Offset(cx, thumbY))
        }
        Text(
            text = if (abs(ev) < 0.05f) "0" else "%+.1f".format(ev),
            color = tint,
            style = MeronaType.numericSmall,
            fontSize = 9.sp,
        )
    }
}

/** Clean 5-option Pro bar inside LiquidGlass (no embedded slider). */
@Composable
private fun ProOptionBar(
    selected: Int?,
    ev: Float,
    shutter: Float,
    iso: Float,
    wb: Float,
    focus: Float,
    iconRotation: Float,
    onToggle: (Int) -> Unit,
) {
    val palette = MeronaColors
    val labels = listOf("EV", "Shutter", "ISO", "WB", "Focus")
    val formatted = listOf(
        if (abs(ev) < 0.05f) "0.0" else "%+.1f".format(ev),
        if (shutter < 1f) "Auto" else "1/%.0f".format(shutter),
        if (iso < 1f) "Auto" else "%.0f".format(iso),
        if (abs(wb) < 0.05f) "Auto" else "%+.1f".format(wb),
        if (focus <= 0.05f) "Auto" else "%.1f".format(focus),
    )

    LiquidGlass(Modifier.fillMaxWidth(), corner = 24.dp, shape = CircleShape) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { i, label ->
                val active = i == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 54.dp, minHeight = 44.dp)
                        .graphicsLayer { rotationZ = iconRotation }
                        .clip(CircleShape)
                        .background(if (active) palette.glassActivePill else Color.Transparent)
                        .clickable { onToggle(i) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = formatted[i],
                        color = if (active) palette.accent else palette.text,
                        style = MeronaType.numericSmall,
                    )
                    Text(
                        text = label,
                        color = if (active) palette.accent else palette.muted,
                        style = MeronaType.labelSmall,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }
    }
}

/** Floating horizontal ruler dial picker above the Pro bar with a 1-tap "Auto" reset pill. */
@Composable
private fun ProDialPicker(
    selectedIndex: Int,
    ev: Float,
    shutter: Float,
    iso: Float,
    wb: Float,
    focus: Float,
    onResetAuto: () -> Unit,
    onChange: (Float) -> Unit,
) {
    val palette = MeronaColors
    val (label, value, range, display) = when (selectedIndex) {
        0 -> Quad("EV", ev, -3f..3f) { v: Float -> if (abs(v) < 0.05f) "0.0" else "%+.1f".format(v) }
        1 -> Quad("Shutter", shutter, 0f..1000f) { v: Float -> if (v < 1f) "Auto" else "1/%.0f".format(v) }
        2 -> Quad("ISO", iso, 0f..3200f) { v: Float -> if (v < 1f) "Auto" else "%.0f".format(v) }
        3 -> Quad("White Balance", wb, -1f..1f) { v: Float -> if (abs(v) < 0.05f) "Auto" else "%+.1f".format(v) }
        else -> Quad("Focus", focus, 0f..10f) { v: Float -> if (v <= 0.05f) "Auto" else "%.1f".format(v) }
    }
    val isManual = when (selectedIndex) {
        0 -> abs(ev) >= 0.05f
        1 -> shutter >= 1f
        2 -> iso >= 1f
        3 -> abs(wb) >= 0.05f
        else -> focus > 0.05f
    }

    LiquidGlass(
        modifier = Modifier.fillMaxWidth(),
        corner = 22.dp,
        tint = Color(0xCC121216),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (!isManual) palette.accent.copy(alpha = 0.22f) else palette.surfaceRaised)
                        .clickable { onResetAuto() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (selectedIndex == 0) "Reset 0" else "Auto",
                        color = if (!isManual) palette.accent else palette.text,
                        style = MeronaType.labelSmall,
                    )
                }
            }
            RulerSlider(
                label = label,
                value = value,
                range = range,
                defaultValue = 0f,
                display = display,
                onChange = onChange,
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

private fun flashIcon(mode: FlashMode): ImageVector = when (mode) {
    FlashMode.OFF -> Icons.Rounded.FlashOff
    FlashMode.AUTO -> Icons.Rounded.FlashAuto
    FlashMode.ON -> Icons.Rounded.FlashOn
}

@Composable
private fun ShutterButton(
    video: Boolean,
    recording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = MeronaColors
    val innerSize by animateDpAsState(
        targetValue = when {
            recording -> 30.dp
            video -> 58.dp
            else -> 62.dp
        },
        animationSpec = tween(160),
        label = "shutterSize",
    )
    val innerCorner by animateDpAsState(
        targetValue = if (recording) 8.dp else 32.dp,
        animationSpec = tween(160),
        label = "shutterCorner",
    )
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(3.dp, Color.White, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(if (video) palette.danger else Color.White),
        )
    }
}

@Composable
private fun FilterStrip(presets: List<Preset>, selected: Int, onPick: (Int) -> Unit) {
    val palette = MeronaColors
    LiquidGlass(Modifier.fillMaxWidth(), corner = 22.dp) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                val active = selected < 0
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(CircleShape)
                        .background(if (active) palette.glassActivePill else Color.Transparent)
                        .clickable { onPick(-1) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("None", color = if (active) palette.accent else palette.text, style = MeronaType.label)
                }
            }
            itemsIndexed(presets) { index, preset ->
                val active = index == selected
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(CircleShape)
                        .background(if (active) palette.glassActivePill else Color.Transparent)
                        .clickable { onPick(index) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = preset.name,
                        color = if (active) palette.accent else palette.text,
                        style = MeronaType.label,
                    )
                }
            }
        }
    }
}

/**
 * Captures a full-resolution still. The device gallery gets the filtered, aspect-cropped JPEG while
 * Merona's Home library keeps the untouched full frame plus a sidecar with the filter and crop.
 */
private fun captureStill(
    context: Context,
    controller: CameraController,
    displayRotation: Int,
    targetAspect: Float,
    params: EditParams?,
    presetName: String?,
    lowLightAi: Boolean,
): GalleryPhoto {
    val temp = File(context.cacheDir, "shot-${System.currentTimeMillis()}.jpg")
    val latch = CountDownLatch(1)
    var error: String? = null
    controller.captureTo(temp, displayRotation) { err ->
        error = err
        latch.countDown()
    }
    if (!latch.await(10, TimeUnit.SECONDS)) error = "Capture timed out"
    error?.let {
        temp.delete()
        throw IllegalStateException(it)
    }

    val name = "merona-cam-${System.currentTimeMillis()}.jpg"
    val localDir = File(context.filesDir, "photos").apply { mkdirs() }
    val localFile = File(localDir, name)

    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Merona")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IllegalStateException("MediaStore refused insert")

    try {
        val source = BitmapLoader.decodeFile(temp, maxEdge = 4096)
        val srcAspect = source.width.toFloat() / source.height.toFloat().coerceAtLeast(1f)
        val needsCrop = abs(srcAspect - targetAspect) > 0.03f
        val filtered = params != null
        val lowLight = lowLightAi && AiEffects.cleanDetailPackReady()

        // Home keeps the original capture; MediaStore gets the finished look below.
        temp.copyTo(localFile, overwrite = true)

        if (!filtered && !needsCrop && !lowLight) {
            resolver.openOutputStream(uri)?.use { out ->
                temp.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("Could not open output stream")
        } else {
            val buffer = ByteBuffer.allocate(source.byteCount)
            source.copyPixelsToBuffer(buffer)
            var image = imageOpen(
                buffer.array(), source.width.toUInt(), source.height.toUInt(), 4096u,
            )
            if (needsCrop) {
                image = imageCropAspect(image, targetAspect)
            }
            var finalBmp = if (params != null) {
                val out = imageRender(image, params)
                Bitmap.createBitmap(image.width().toInt(), image.height().toInt(), Bitmap.Config.ARGB_8888).apply {
                    copyPixelsFromBuffer(ByteBuffer.wrap(out))
                }
            } else {
                val out = image.previewRgba()
                Bitmap.createBitmap(image.width().toInt(), image.height().toInt(), Bitmap.Config.ARGB_8888).apply {
                    copyPixelsFromBuffer(ByteBuffer.wrap(out))
                }
            }
            if (lowLight) {
                finalBmp = AiEffects.apply(
                    context,
                    name,
                    finalBmp,
                    AiEdits(cleanDetail = CleanDetailState(enabled = true, strength = 0.6f)),
                    forExport = true,
                )
                AiStore.saveEdits(
                    context,
                    name,
                    AiEdits(cleanDetail = CleanDetailState(enabled = true, strength = 0.6f)),
                )
            }
            resolver.openOutputStream(uri)?.use {
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 98, it)
            } ?: throw IllegalStateException("Could not open output stream")
            saveEditedThumbnail(context, name, finalBmp)

            val crop = if (needsCrop) {
                if (srcAspect > targetAspect) {
                    val w = targetAspect / srcAspect
                    floatArrayOf((1f - w) / 2f, 0f, w, 1f)
                } else {
                    val h = srcAspect / targetAspect
                    floatArrayOf(0f, (1f - h) / 2f, 1f, h)
                }
            } else {
                floatArrayOf(0f, 0f, 1f, 1f)
            }
            val snap = EditSnapshot(
                presetName = presetName ?: "Original",
                params = params ?: neutralParams(),
                cropX = crop[0],
                cropY = crop[1],
                cropWidth = crop[2],
                cropHeight = crop[3],
                cropAngle = 0f,
                cropFlipH = false,
                cropFlipV = false,
            )
            val editsDir = File(context.filesDir, "edits").apply { mkdirs() }
            File(editsDir, "$name.json").writeText(editSaveJson(snap))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    } finally {
        temp.delete()
    }
    return GalleryPhoto(
        uri = android.net.Uri.fromFile(localFile),
        name = name,
        dateAdded = System.currentTimeMillis() / 1000,
        width = 0,
        height = 0,
    )
}
