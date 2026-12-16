package app.merona.photo.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/** What this device will actually let a third-party app do. */
data class CameraCapabilities(
    val cameraId: String,
    val lenses: List<LensInfo>,
    val hardwareLevel: String,
    val manualSensor: Boolean,
    val manualPostProcessing: Boolean,
    val raw: Boolean,
    val exposureRangeNs: String,
    val isoRange: String,
    val focusRange: String,
    val outputSizes: String,
)

data class LensInfo(val id: String, val facing: String, val focalLengths: String)

/**
 * Camera2 controller with serialized background thread operations, generation
 * guards against stale disconnect callbacks, persistent JPEG ImageReader for
 * instant full-resolution stills, and dual-surface video recording.
 */
class CameraController(private val context: Context) {

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var jpegReader: ImageReader? = null
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private val openGen = AtomicInteger(0)

    @Volatile
    private var pendingCaptureCallback: ((String?) -> Unit)? = null
    @Volatile
    private var pendingCaptureFile: File? = null

    /** When false (Photo/Video mode), manual Pro overrides are ignored so Photo stays full Auto. */
    var manualEnabled: Boolean = false
    /** Manual overrides (Pro mode only); null means "let the camera decide". */
    var exposureNs: Long? = null
    var iso: Int? = null
    var focusDiopters: Float? = null
    var evCompensation: Int = 0
    /** 0 = off, 1 = auto (flash on the shot only), 2 = torch on. */
    var flashState: Int = 0
    /** White-balance shift in -1..+1, applied as red/blue channel gains (Pro mode only). */
    var tint: Float? = null
    /** Hardware zoom ratio (supports ultrawide < 1.0x and telephoto/digital > 1.0x on API 30+). */
    var zoomRatio: Float = 1f

    var cameraId: String = defaultCameraId()
        private set

    private var afPoint: PointF? = null
    private var aeLock = false

    private fun defaultCameraId(): String {
        val ids = listCameras()
        return ids.firstOrNull { id ->
            runCatching {
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            }.getOrDefault(false)
        } ?: ids.firstOrNull() ?: "0"
    }

    @Synchronized
    private fun ensureThread(): Handler {
        val existing = bgHandler
        if (existing != null && bgThread?.isAlive == true) return existing
        val thread = HandlerThread("merona-camera").apply { start() }
        bgThread = thread
        return Handler(thread.looper).also { bgHandler = it }
    }

    private fun postMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun listCameras(): List<String> = try {
        manager.cameraIdList.toList()
    } catch (_: Throwable) {
        emptyList()
    }

    fun sensorOrientation(id: String = cameraId): Int = runCatching {
        manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
    }.getOrDefault(90)

    fun isFrontFacing(id: String = cameraId): Boolean = runCatching {
        manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
            CameraCharacteristics.LENS_FACING_FRONT
    }.getOrDefault(false)

    /** JPEG / MediaRecorder orientation hint in degrees for the current display rotation. */
    fun captureOrientation(displayRotation: Int, id: String = cameraId): Int {
        val sensor = sensorOrientation(id)
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (isFrontFacing(id)) {
            (sensor + deviceDegrees) % 360
        } else {
            (sensor - deviceDegrees + 360) % 360
        }
    }

    /**
     * Native 4:3 sensor preview size so aspect ratio changes (9:16, 1:1, 2:3)
     * cleanly center-crop the full sensor stream instead of stretching it.
     */
    fun nativePreviewSize(id: String = cameraId): Size? {
        val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return null
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val sizes = map.getOutputSizes(SurfaceTexture::class.java)
            ?.filter { it.width <= 1920 && it.height <= 1920 && it.width >= 640 && it.height >= 480 }
            ?: return null
        return sizes
            .filter { abs(it.width.toFloat() / it.height - 4f / 3f) < 0.08f }
            .maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { abs(it.width.toFloat() / it.height - 4f / 3f) }
    }

    /** Supported zoom ratio range for [id] (e.g. 0.5x..10x on multi-lens logical cameras). */
    fun zoomRange(id: String = cameraId): ClosedFloatingPointRange<Float> {
        val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: return 1f..4f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val range = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (range != null && range.upper > range.lower) {
                return range.lower..range.upper.coerceAtMost(10f)
            }
        }
        val maxDigital = (ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
            .coerceIn(1f, 8f)
        return 1f..maxDigital
    }

    fun setZoom(ratio: Float) {
        val r = zoomRange(cameraId)
        zoomRatio = ratio.coerceIn(r.start, r.endInclusive)
        applyManualLive()
    }


    /**
     * Optical zoom stops in multiples of the main lens. Physical camera IDs are read
     * from Camera2 characteristics and their 35mm-equivalent focal lengths are compared
     * with the main lens. The logical camera's zoom ratio switches between sensors, so
     * a phone with 0.6x ultrawide, 1x main, and 5x telephoto exposes 0.6, 1, 2 and 5
     * instead of an invented 3x stop.
     */
    fun lensChoices(id: String = cameraId): List<Float> {
        val front = isFrontFacing(id)
        val zr = zoomRange(id)
        if (front) {
            val out = mutableListOf(1f)
            if (zr.endInclusive >= 2f) out.add(2f)
            return out
        }
        val backIds = listCameras().filter { backFacing(it) }
        val focalById = LinkedHashMap<String, Float>()
        if (backIds.isNotEmpty()) {
            val logicalIds = mutableSetOf<String>()
            for (logical in backIds) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        val ch = manager.getCameraCharacteristics(logical)
                        if (ch.physicalCameraIds.isNotEmpty()) logicalIds.add(logical)
                    }
                }
            }
            val candidateIds = LinkedHashSet<String>()
            candidateIds.addAll(backIds)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                for (logical in backIds) {
                    runCatching {
                        candidateIds.addAll(manager.getCameraCharacteristics(logical).physicalCameraIds)
                    }
                }
            }
            for (cid in candidateIds) {
                runCatching {
                    if (!backFacing(cid)) return@runCatching
                    val ch = manager.getCameraCharacteristics(cid)
                    // Logical cameras list multiple focal lengths. Only physical sensors
                    // describe one real lens, unless the device is an older single-lens camera.
                    val focalList = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS) ?: return@runCatching
                    if (logicalIds.contains(cid) || focalList.size > 1) return@runCatching
                    val sensor = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return@runCatching
                    val diagonal = kotlin.math.hypot(sensor.width.toDouble(), sensor.height.toDouble()).toFloat()
                    if (diagonal <= 0.01f) return@runCatching
                    val equiv = focalList.first() * 43.27f / diagonal
                    if (equiv in 8f..300f) focalById[cid] = equiv
                }
            }
        }
        if (focalById.isEmpty()) {
            val out = mutableListOf(1f)
            if (zr.start <= 0.65f) out.add(0, zr.start.coerceAtLeast(0.4f))
            if (zr.endInclusive >= 2f) out.add(2f)
            if (zr.endInclusive >= 5f) out.add(5f)
            return out.distinct().sorted()
        }
        val all = focalById.values.toList()
        val mainEquiv = all.filter { it in 18f..32f }.minByOrNull { abs(it - 24f) } ?: all.minByOrNull { abs(it - 24f) } ?: 24f
        val ratios = mutableListOf<Float>()
        for (equiv in all) {
            val r = equiv / mainEquiv
            if (r in 0.35f..15f) {
                if (ratios.none { abs(it - r) / r < 0.12f }) ratios.add(r)
            }
        }
        if (ratios.none { abs(it - 1f) < 0.12f }) ratios.add(1f)
        // 2x is a useful main-sensor crop and is kept only when no optical lens is near it.
        if (ratios.none { it in 1.6f..2.4f } && zr.endInclusive >= 2f) ratios.add(2f)
        return ratios.sorted()
    }

    private fun backFacing(id: String): Boolean = runCatching {
        manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
            CameraCharacteristics.LENS_FACING_BACK
    }.getOrDefault(false)

    /** Convert EV stops (-3..+3) into this camera's hardware AE compensation steps. */
    fun setEvStops(stops: Float) {
        val ch = runCatching { manager.getCameraCharacteristics(cameraId) }.getOrNull()
        val step = ch?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: (1f / 3f)
        val range = ch?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val rawSteps = (stops / step.coerceAtLeast(0.01f)).toInt()
        evCompensation = if (range != null) rawSteps.coerceIn(range.lower, range.upper) else rawSteps
        applyManualLive()
    }

    fun bestJpegSize(id: String = cameraId): Size {
        val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
        val map = ch?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.JPEG)
        // Prefer full resolution up to 16MP so capture is sharp without OOMing bitmap decode.
        val preferred = sizes?.filter { it.width <= 4656 && it.height <= 4656 }
            ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
        return preferred
            ?: sizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: Size(1920, 1080)
    }

    private fun bestVideoSize(id: String = cameraId): Size {
        val ch = runCatching { manager.getCameraCharacteristics(id) }.getOrNull()
        val map = ch?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(MediaRecorder::class.java)
            ?.filter { it.width <= 1920 && it.height <= 1080 && it.width >= 640 }
        // Prefer 1080p or 720p 16:9.
        return sizes?.firstOrNull { it.width == 1920 && it.height == 1080 }
            ?: sizes?.firstOrNull { it.width == 1280 && it.height == 720 }
            ?: sizes?.maxByOrNull { it.width * it.height }
            ?: Size(1280, 720)
    }

    fun open(id: String, surface: Surface, onReady: (String?) -> Unit) {
        if (!hasPermission()) {
            postMain { onReady("Camera permission not granted") }
            return
        }
        val gen = openGen.incrementAndGet()
        val handler = ensureThread()
        handler.post {
            closeInternal()
            cameraId = id
            previewSurface = surface
            if (!surface.isValid) {
                postMain { onReady("Preview surface is not ready") }
                return@post
            }
            try {
                manager.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(dev: CameraDevice) {
                        if (gen != openGen.get()) {
                            runCatching { dev.close() }
                            return
                        }
                        device = dev
                        startPreviewInternal(gen, onReady)
                    }

                    override fun onDisconnected(dev: CameraDevice) {
                        runCatching { dev.close() }
                        if (device === dev) device = null
                        if (gen == openGen.get()) {
                            postMain { onReady("Camera disconnected") }
                        }
                    }

                    override fun onError(dev: CameraDevice, error: Int) {
                        runCatching { dev.close() }
                        if (device === dev) device = null
                        if (gen == openGen.get()) {
                            postMain { onReady("Camera error ($error)") }
                        }
                    }
                }, handler)
            } catch (e: SecurityException) {
                postMain { onReady("Camera permission denied") }
            } catch (e: CameraAccessException) {
                postMain { onReady("Cannot open camera: ${e.message}") }
            } catch (e: Exception) {
                postMain { onReady("Camera open failed: ${e.message}") }
            }
        }
    }

    private fun startPreviewInternal(gen: Int, onReady: (String?) -> Unit) {
        val dev = device ?: return
        val surf = previewSurface ?: return
        if (!surf.isValid || gen != openGen.get()) return
        val handler = ensureThread()

        runCatching { session?.close() }
        session = null
        runCatching { jpegReader?.close() }

        val jpegSize = bestJpegSize(cameraId)
        val reader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2)
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val targetFile = pendingCaptureFile
            val callback = pendingCaptureCallback
            pendingCaptureFile = null
            pendingCaptureCallback = null
            try {
                if (targetFile != null) {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    targetFile.writeBytes(bytes)
                    postMain { callback?.invoke(null) }
                }
            } catch (e: Exception) {
                postMain { callback?.invoke("Could not write photo: ${e.message}") }
            } finally {
                image.close()
            }
        }, handler)
        jpegReader = reader

        try {
            @Suppress("DEPRECATION")
            dev.createCaptureSession(
                listOf(surf, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (gen != openGen.get() || device !== dev) {
                            runCatching { s.close() }
                            return
                        }
                        session = s
                        try {
                            val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surf)
                                applyManual(this)
                            }.build()
                            s.setRepeatingRequest(req, null, handler)
                            postMain { onReady(null) }
                        } catch (e: Exception) {
                            postMain { onReady("Preview failed: ${e.message}") }
                        }
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        if (gen == openGen.get()) {
                            postMain { onReady("Camera session configuration failed") }
                        }
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            postMain { onReady("Preview setup failed: ${e.message}") }
        }
    }

    /** Push manual values into the live session without reopening the camera. */
    fun applyManualLive(): String? {
        val handler = bgHandler ?: return null
        handler.post {
            val dev = device ?: return@post
            val s = session ?: return@post
            val surf = previewSurface ?: return@post
            if (!surf.isValid) return@post
            runCatching {
                val recSurf = recorder?.surface
                val template = if (recSurf != null) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
                val req = dev.createCaptureRequest(template).apply {
                    addTarget(surf)
                    if (recSurf != null && recSurf.isValid) addTarget(recSurf)
                    applyManual(this)
                }.build()
                s.setRepeatingRequest(req, null, handler)
            }
        }
        return null
    }

    private fun applyManual(builder: CaptureRequest.Builder, isStill: Boolean = false) {
        val ch = runCatching { manager.getCameraCharacteristics(cameraId) }.getOrNull()

        // Clamp EV compensation to the camera's supported range.
        val evRange = ch?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val clampedEv = if (evRange != null) evCompensation.coerceIn(evRange.lower, evRange.upper) else evCompensation
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)

        // Apply zoom ratio (API 30+ logical multi-camera) or crop region fallback (API 29).
        val zRange = zoomRange(cameraId)
        val z = zoomRatio.coerceIn(zRange.start, zRange.endInclusive)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, z)
        } else if (z > 1.01f) {
            val active = ch?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (active != null) {
                val cropW = (active.width() / z).toInt().coerceAtLeast(1)
                val cropH = (active.height() / z).toInt().coerceAtLeast(1)
                val left = (active.width() - cropW) / 2
                val top = (active.height() - cropH) / 2
                builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
            }
        }

        val exposure = if (manualEnabled) exposureNs else null
        val sensitivity = if (manualEnabled) iso else null
        if (exposure != null || sensitivity != null) {
            builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_OFF)
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            exposure?.let { ns ->
                val range = ch?.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                val clamped = if (range != null) ns.coerceIn(range.lower, range.upper) else ns
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, clamped)
            }
            sensitivity?.let { isoVal ->
                val range = ch?.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val clamped = if (range != null) isoVal.coerceIn(range.lower, range.upper) else isoVal
                builder.set(CaptureRequest.SENSOR_SENSITIVITY, clamped)
            }
        } else {
            builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            val aeMode = when {
                flashState == 1 -> CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                flashState == 2 && isStill -> CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                else -> CaptureRequest.CONTROL_AE_MODE_ON
            }
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
        }

        builder.set(
            CaptureRequest.FLASH_MODE,
            if (flashState == 2 && !isStill) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
        )

        val wbShift = if (manualEnabled) tint else null
        if (wbShift != null) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                RggbChannelVector(
                    (1.0f + wbShift * 0.4f).coerceIn(0.5f, 2.0f),
                    1.0f,
                    1.0f,
                    (1.0f - wbShift * 0.4f).coerceIn(0.5f, 2.0f),
                ),
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        afPoint?.let { p ->
            val region = buildMeteringRegion(ch, p.x, p.y)
            if (region != null) {
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, region)
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, region)
            }
        }

        if (aeLock) {
            builder.set(CaptureRequest.CONTROL_AE_LOCK, true)
        } else {
            builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
        }

        val focus = if (manualEnabled) focusDiopters else null
        if (focus != null) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val minFocus = ch?.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 10f
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, minFocus))
        } else if (afPoint != null) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
        } else {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            )
        }
    }

    /** Map normalized portrait viewfinder coordinates (0..1, 0..1) into sensor active array. */
    private fun buildMeteringRegion(
        ch: CameraCharacteristics?,
        nx: Float,
        ny: Float,
    ): Array<MeteringRectangle>? {
        val sensorRect = ch?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
        val sensorOrient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val front = ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        val vx = if (front) 1f - nx else nx
        val vy = ny
        val (sx, sy) = when (sensorOrient) {
            90 -> vy to (1f - vx)
            270 -> (1f - vy) to vx
            180 -> (1f - vx) to (1f - vy)
            else -> vx to vy
        }
        val cx = (sx.coerceIn(0f, 1f) * sensorRect.width()).toInt()
        val cy = (sy.coerceIn(0f, 1f) * sensorRect.height()).toInt()
        val half = (minOf(sensorRect.width(), sensorRect.height()) * 0.08f).toInt().coerceAtLeast(48)
        val rect = Rect(
            (cx - half).coerceIn(0, sensorRect.width() - 1),
            (cy - half).coerceIn(0, sensorRect.height() - 1),
            (cx + half).coerceIn(1, sensorRect.width()),
            (cy + half).coerceIn(1, sensorRect.height()),
        )
        if (rect.width() <= 0 || rect.height() <= 0) return null
        return arrayOf(MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 1))
    }

    /**
     * Trigger real Camera2 AF + AE spot metering at normalized viewfinder point (0..1, 0..1).
     * Sends an active AF_TRIGGER_START + AE_PRECAPTURE_TRIGGER_START capture before updating
     * the repeating request so the lens actually refocuses and exposure re-meters to the spot.
     */
    fun focusAndMeterAt(nx: Float, ny: Float) {
        afPoint = PointF(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
        val handler = bgHandler ?: return
        handler.post {
            val dev = device ?: return@post
            val s = session ?: return@post
            val surf = previewSurface ?: return@post
            if (!surf.isValid) return@post
            runCatching {
                val triggerReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surf)
                    applyManual(this)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                    set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START)
                }.build()
                s.capture(triggerReq, null, handler)

                val repeatReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surf)
                    applyManual(this)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                }.build()
                s.setRepeatingRequest(repeatReq, null, handler)
            }
        }
    }

    fun clearFocusAndUnlock() {
        afPoint = null
        aeLock = false
        evCompensation = 0
        val handler = bgHandler ?: return
        handler.post {
            val dev = device ?: return@post
            val s = session ?: return@post
            val surf = previewSurface ?: return@post
            if (!surf.isValid) return@post
            runCatching {
                val cancelReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surf)
                    applyManual(this)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
                }.build()
                s.capture(cancelReq, null, handler)

                val repeatReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surf)
                    applyManual(this)
                }.build()
                s.setRepeatingRequest(repeatReq, null, handler)
            }
        }
    }

    fun setAeLock(locked: Boolean) {
        aeLock = locked
        applyManualLive()
    }

    /** Capture one full-resolution still to [file] using the active session's JPEG reader. */
    fun captureTo(file: File, displayRotation: Int, onDone: (String?) -> Unit) {
        val handler = ensureThread()
        handler.post {
            val dev = device
            val s = session
            val reader = jpegReader
            if (dev == null || s == null || reader == null) {
                postMain { onDone("Camera is not ready") }
                return@post
            }
            pendingCaptureFile = file
            pendingCaptureCallback = onDone
            try {
                val request = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.JPEG_ORIENTATION, captureOrientation(displayRotation, cameraId))
                    set(CaptureRequest.JPEG_QUALITY, 98.toByte())
                    applyManual(this, isStill = true)
                }.build()
                s.capture(request, null, handler)
            } catch (e: Exception) {
                pendingCaptureFile = null
                pendingCaptureCallback = null
                postMain { onDone("Capture failed: ${e.message}") }
            }
        }
    }

    /** Start recording video to [file] while keeping the preview live. */
    fun startRecording(file: File, displayRotation: Int, onResult: (String?) -> Unit) {
        val handler = ensureThread()
        val gen = openGen.get()
        handler.post {
            val dev = device
            val surf = previewSurface
            if (dev == null || surf == null || !surf.isValid) {
                postMain { onResult("Camera is not ready") }
                return@post
            }
            val withAudio = hasAudioPermission()
            val videoSize = bestVideoSize(cameraId)
            val rec = try {
                val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                if (withAudio) {
                    r.setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setOutputFile(file.absolutePath)
                r.setVideoEncodingBitRate(12_000_000)
                r.setVideoFrameRate(30)
                r.setVideoSize(videoSize.width, videoSize.height)
                r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (withAudio) {
                    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    r.setAudioEncodingBitRate(128_000)
                    r.setAudioSamplingRate(44_100)
                }
                r.setOrientationHint(captureOrientation(displayRotation, cameraId))
                r.prepare()
                r
            } catch (e: Exception) {
                postMain { onResult("Recorder setup failed: ${e.message}") }
                return@post
            }

            val recSurface = rec.surface
            recordingFile = file
            runCatching { session?.close() }
            session = null

            try {
                @Suppress("DEPRECATION")
                dev.createCaptureSession(
                    listOf(surf, recSurface),
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            if (gen != openGen.get() || device !== dev) {
                                runCatching { s.close() }
                                runCatching { rec.release() }
                                return
                            }
                            session = s
                            try {
                                val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                    addTarget(surf)
                                    addTarget(recSurface)
                                    applyManual(this)
                                }.build()
                                s.setRepeatingRequest(req, null, handler)
                                rec.start()
                                recorder = rec
                                postMain { onResult(null) }
                            } catch (e: Exception) {
                                runCatching { rec.release() }
                                recorder = null
                                startPreviewInternal(gen) {}
                                postMain { onResult("Recording failed: ${e.message}") }
                            }
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            runCatching { rec.release() }
                            recorder = null
                            startPreviewInternal(gen) {}
                            postMain { onResult("Recording session failed") }
                        }
                    },
                    handler,
                )
            } catch (e: Exception) {
                runCatching { rec.release() }
                recorder = null
                startPreviewInternal(gen) {}
                postMain { onResult("Recording failed: ${e.message}") }
            }
        }
    }

    /** Stop recording, export the clip to MediaStore Videos/Merona, and restore preview. */
    fun stopRecording(onSaved: (String?, android.net.Uri?, String?) -> Unit) {
        val handler = ensureThread()
        val gen = openGen.get()
        handler.post {
            val rec = recorder
            val file = recordingFile
            recorder = null
            recordingFile = null
            var stopErr: String? = null
            if (rec != null) {
                try {
                    session?.stopRepeating()
                    session?.abortCaptures()
                } catch (_: Throwable) {}
                try {
                    rec.stop()
                } catch (e: Exception) {
                    stopErr = "Clip too short or failed to finalize"
                } finally {
                    runCatching { rec.release() }
                }
            }
            startPreviewInternal(gen) {}

            if (stopErr != null || file == null || !file.exists() || file.length() == 0L) {
                file?.delete()
                postMain { onSaved(null, null, stopErr ?: "No video recorded") }
                return@post
            }

            val saved = runCatching { saveVideoToMediaStore(file) }
            file.delete()
            saved.fold(
                onSuccess = { (name, uri) -> postMain { onSaved(name, uri, null) } },
                onFailure = { err -> postMain { onSaved(null, null, "Could not save video: ${err.message}") } },
            )
        }
    }

    private fun saveVideoToMediaStore(source: File): Pair<String, android.net.Uri> {
        val name = "merona-vid-${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Merona")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore refused video insert")
        resolver.openOutputStream(uri)?.use { out ->
            source.inputStream().use { it.copyTo(out) }
        } ?: error("Could not open video output stream")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return name to uri
    }

    /** Pick the opposite-facing camera without tearing down the TextureView. */
    fun nextCameraId(): String? {
        val ids = listCameras()
        if (ids.size < 2) return null
        val wantFacing = if (isFrontFacing(cameraId)) {
            CameraCharacteristics.LENS_FACING_BACK
        } else {
            CameraCharacteristics.LENS_FACING_FRONT
        }
        return ids.firstOrNull { id ->
            id != cameraId && runCatching {
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == wantFacing
            }.getOrDefault(false)
        } ?: ids.firstOrNull { it != cameraId }
    }

    fun switchCamera(surface: Surface, onDone: (String, String?) -> Unit) {
        val next = nextCameraId()
        if (next == null) {
            postMain { onDone(cameraId, "Only one camera available") }
            return
        }
        open(next, surface) { err ->
            onDone(next, err)
        }
    }

    private fun closeInternal() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recordingFile?.delete()
        recordingFile = null
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        pendingCaptureFile = null
        pendingCaptureCallback = null
    }

    fun close() {
        openGen.incrementAndGet()
        val handler = bgHandler
        if (handler != null) {
            handler.post {
                closeInternal()
                bgThread?.quitSafely()
                bgThread = null
                bgHandler = null
            }
        } else {
            closeInternal()
        }
    }
}
