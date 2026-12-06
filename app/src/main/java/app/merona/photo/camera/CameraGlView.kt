package app.merona.photo.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware-accelerated OpenGL ES 3.0 camera preview with real-time 3D LUT grading.
 *
 * Samples Camera2's external OES SurfaceTexture at full native resolution (60/120 fps)
 * and applies the exact 17×17×17 3D LUT baked by merona-core's WGSL pipeline via hardware
 * trilinear `sampler3D` lookup — guaranteeing true viewfinder-to-capture parity on every
 * Android OEM (Android OEMs, API 29–36).
 */
class CameraGlView(
    context: Context,
    private val onSurfaceReady: (SurfaceTexture, Surface) -> Unit,
) : GLSurfaceView(context) {

    private val renderer = LutCameraRenderer(
        onFrame = { requestRender() },
        onReady = { st, surf ->
            Handler(Looper.getMainLooper()).post { onSurfaceReady(st, surf) }
        },
    )

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun setLut(rgbBytes: ByteArray?, size: Int) {
        renderer.setPendingLut(rgbBytes, size)
        requestRender()
    }

    fun setBufferAspect(uprightBufferAspect: Float) {
        renderer.setBufferAspect(uprightBufferAspect)
        requestRender()
    }

    fun releaseResources() {
        renderer.release()
    }
}

private class LutCameraRenderer(
    private val onFrame: () -> Unit,
    private val onReady: (SurfaceTexture, Surface) -> Unit,
) : GLSurfaceView.Renderer {

    private var program = 0
    private var oesTexId = 0
    private var lutTexId = 0
    private var uTexMatrixLoc = -1
    private var uCropScaleLoc = -1
    private var uCameraLoc = -1
    private var uLutLoc = -1
    private var uUseLutLoc = -1
    private var uLutSizeLoc = -1

    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private val texMatrix = FloatArray(16)

    @Volatile private var frameAvailable = false
    @Volatile private var pendingLutBytes: ByteArray? = null
    @Volatile private var pendingLutSize: Int = 0
    @Volatile private var lutDirty = false
    private var useLut = false
    private var activeLutSize = 17f

    @Volatile private var viewW = 1
    @Volatile private var viewH = 1
    @Volatile private var bufferAspect = 3f / 4f

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(QUAD_VERTICES); position(0) }

    fun setPendingLut(bytes: ByteArray?, size: Int) {
        pendingLutBytes = bytes
        pendingLutSize = size
        lutDirty = true
    }

    fun setBufferAspect(aspect: Float) {
        if (aspect > 0.05f) bufferAspect = aspect
    }

    fun release() {
        runCatching { surface?.release() }
        runCatching { surfaceTexture?.release() }
        surface = null
        surfaceTexture = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.04f, 0.04f, 0.045f, 1f)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uTexMatrixLoc = GLES30.glGetUniformLocation(program, "uTexMatrix")
        uCropScaleLoc = GLES30.glGetUniformLocation(program, "uCropScale")
        uCameraLoc = GLES30.glGetUniformLocation(program, "uCamera")
        uLutLoc = GLES30.glGetUniformLocation(program, "uLut3D")
        uUseLutLoc = GLES30.glGetUniformLocation(program, "uUseLut")
        uLutSizeLoc = GLES30.glGetUniformLocation(program, "uLutSize")

        val texIds = IntArray(2)
        GLES30.glGenTextures(2, texIds, 0)
        oesTexId = texIds[0]
        lutTexId = texIds[1]

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

        val st = SurfaceTexture(oesTexId)
        st.setOnFrameAvailableListener {
            frameAvailable = true
            onFrame()
        }
        val surf = Surface(st)
        surfaceTexture = st
        surface = surf
        onReady(st, surf)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width.coerceAtLeast(1)
        viewH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewW, viewH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        if (frameAvailable) {
            frameAvailable = false
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
            }
        }

        if (lutDirty) {
            lutDirty = false
            val bytes = pendingLutBytes
            val n = pendingLutSize
            if (bytes != null && n >= 2 && bytes.size == n * n * n * 3) {
                val buf = ByteBuffer.allocateDirect(bytes.size).apply {
                    put(bytes)
                    position(0)
                }
                GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
                GLES30.glTexImage3D(
                    GLES30.GL_TEXTURE_3D,
                    0,
                    GLES30.GL_RGB8,
                    n, n, n,
                    0,
                    GLES30.GL_RGB,
                    GLES30.GL_UNSIGNED_BYTE,
                    buf,
                )
                activeLutSize = n.toFloat()
                useLut = true
            } else {
                useLut = false
            }
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glUseProgram(program)

        val viewAspect = viewW.toFloat() / viewH.toFloat()
        var cropX = 1f
        var cropY = 1f
        if (viewAspect > bufferAspect) {
            cropY = viewAspect / bufferAspect
        } else {
            cropX = bufferAspect / viewAspect
        }

        GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
        GLES30.glUniform2f(uCropScaleLoc, cropX, cropY)
        GLES30.glUniform1i(uUseLutLoc, if (useLut) 1 else 0)
        GLES30.glUniform1f(uLutSizeLoc, activeLutSize)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(uCameraLoc, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexId)
        GLES30.glUniform1i(uLutLoc, 1)

        quadBuffer.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)
        quadBuffer.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        return GLES30.glCreateProgram().also { prog ->
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES30.glCreateShader(type).also { shader ->
            GLES30.glShaderSource(shader, src)
            GLES30.glCompileShader(shader)
        }
    }

    companion object {
        // Fullscreen quad: (posX, posY, texU, texV)
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f,
        )

        private const val VERTEX_SHADER = """#version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            uniform vec2 uCropScale;
            out vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vec2 cropped = (aTexCoord - 0.5) / uCropScale + 0.5;
                vTexCoord = (uTexMatrix * vec4(cropped, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision mediump float;
            precision mediump sampler3D;
            in vec2 vTexCoord;
            uniform samplerExternalOES uCamera;
            uniform sampler3D uLut3D;
            uniform int uUseLut;
            uniform float uLutSize;
            out vec4 fragColor;
            void main() {
                vec3 rgb = texture(uCamera, vTexCoord).rgb;
                if (uUseLut == 1) {
                    vec3 coord = (clamp(rgb, 0.0, 1.0) * (uLutSize - 1.0) + 0.5) / uLutSize;
                    rgb = texture(uLut3D, coord).rgb;
                }
                fragColor = vec4(rgb, 1.0);
            }
        """
    }
}
