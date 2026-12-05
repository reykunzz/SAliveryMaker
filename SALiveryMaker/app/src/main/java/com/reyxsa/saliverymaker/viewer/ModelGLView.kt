package com.reyxsa.saliverymaker.viewer

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.reyxsa.saliverymaker.formats.DffModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 3D viewer for a parsed DFF model. Drag with one finger to rotate, pinch to zoom.
 * Textures are matched by name (lowercase) against the materials of the model.
 */
class ModelGLView(context: Context) : GLSurfaceView(context) {

    private val renderer = ModelRenderer()
    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                renderer.zoomBy(detector.scaleFactor)
                requestRender()
                return true
            }
        }
    )
    private var lastX = 0f
    private var lastY = 0f

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        onResume()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestRender()
    }

    fun setModel(model: DffModel?) {
        renderer.setModel(model)
        requestRender()
    }

    /** Keys must be lowercase texture names without extension. */
    fun setTextures(textures: Map<String, Bitmap>) {
        renderer.setTextures(textures)
        requestRender()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && e.pointerCount == 1) {
                    renderer.rotateBy((e.x - lastX) * 0.4f, (e.y - lastY) * 0.4f)
                    requestRender()
                }
            }
        }
        lastX = e.x
        lastY = e.y
        return true
    }

    private class GroupGpu(val vbo: Int, val count: Int, val textureKey: String?, val color: FloatArray)

    private class ModelRenderer : GLSurfaceView.Renderer {

        @Volatile private var yaw = 25f
        @Volatile private var pitch = -12f
        @Volatile private var dist = 3.2f

        @Volatile private var pendingModel: DffModel? = null
        @Volatile private var modelDirty = false
        @Volatile private var pendingTextures: Map<String, Bitmap>? = null
        @Volatile private var texturesDirty = false
        @Volatile private var lastTextures: Map<String, Bitmap> = emptyMap()

        private var program = 0
        private var aPos = 0
        private var aNrm = 0
        private var aUv = 0
        private var uMvp = 0
        private var uModel = 0
        private var uTex = 0
        private var uUseTex = 0
        private var uColor = 0

        private var gpuGroups: List<GroupGpu> = emptyList()
        private var currentModel: DffModel? = null
        private val texIds = HashMap<String, Int>()

        private val proj = FloatArray(16)
        private val view = FloatArray(16)
        private val modelM = FloatArray(16)
        private val tmp = FloatArray(16)
        private val mvp = FloatArray(16)

        fun setModel(m: DffModel?) { pendingModel = m; modelDirty = true }
        fun setTextures(t: Map<String, Bitmap>) { lastTextures = t; pendingTextures = t; texturesDirty = true }
        fun rotateBy(dx: Float, dy: Float) {
            yaw += dx
            pitch = (pitch + dy).coerceIn(-89f, 89f)
        }
        fun zoomBy(factor: Float) { dist = (dist / factor).coerceIn(1.2f, 12f) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.07f, 0.09f, 0.08f, 1f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            program = linkProgram(VERTEX_SRC, FRAGMENT_SRC)
            aPos = GLES20.glGetAttribLocation(program, "aPos")
            aNrm = GLES20.glGetAttribLocation(program, "aNrm")
            aUv = GLES20.glGetAttribLocation(program, "aUv")
            uMvp = GLES20.glGetUniformLocation(program, "uMvp")
            uModel = GLES20.glGetUniformLocation(program, "uModel")
            uTex = GLES20.glGetUniformLocation(program, "uTex")
            uUseTex = GLES20.glGetUniformLocation(program, "uUseTex")
            uColor = GLES20.glGetUniformLocation(program, "uColor")
            // Models are drawn with both sides visible, since DFF winding is not consistent.
            GLES20.glDisable(GLES20.GL_CULL_FACE)

            // A new GL context (after the view was detached, e.g. switching to DESAIN) makes old
            // buffer and texture names invalid. Forget them and rebuild from the kept model and textures.
            gpuGroups = emptyList()
            texIds.clear()
            uploadedRefs.clear()
            currentModel?.let { pendingModel = it; modelDirty = true }
            pendingTextures = lastTextures
            texturesDirty = true
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            val aspect = width.toFloat() / height.coerceAtLeast(1)
            Matrix.perspectiveM(proj, 0, 40f, aspect, 0.05f, 50f)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (modelDirty) {
                modelDirty = false
                uploadModel(pendingModel)
            }
            if (texturesDirty) {
                texturesDirty = false
                uploadTextures(pendingTextures ?: emptyMap())
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val model = currentModel ?: return
            if (gpuGroups.isEmpty()) return

            // model = Rx * Ry * S * T(-center): centre the model, scale it to unit radius, then rotate.
            Matrix.setIdentityM(modelM, 0)
            Matrix.rotateM(modelM, 0, pitch, 1f, 0f, 0f)
            Matrix.rotateM(modelM, 0, yaw, 0f, 1f, 0f)
            Matrix.rotateM(modelM, 0, -90f, 1f, 0f, 0f) // DFF is Z-up, the viewer is Y-up
            val s = 1f / model.radius
            Matrix.scaleM(modelM, 0, s, s, s)
            Matrix.translateM(modelM, 0, -model.centerX, -model.centerY, -model.centerZ)

            Matrix.setIdentityM(view, 0)
            Matrix.translateM(view, 0, 0f, 0f, -dist)
            Matrix.multiplyMM(tmp, 0, view, 0, modelM, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)

            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, modelM, 0)
            GLES20.glUniform1i(uTex, 0)

            for (g in gpuGroups) {
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, g.vbo)
                GLES20.glEnableVertexAttribArray(aPos)
                GLES20.glEnableVertexAttribArray(aNrm)
                GLES20.glEnableVertexAttribArray(aUv)
                GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, STRIDE, 0)
                GLES20.glVertexAttribPointer(aNrm, 3, GLES20.GL_FLOAT, false, STRIDE, 12)
                GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, STRIDE, 24)

                val tex = g.textureKey?.let { texIds[it] }
                if (tex != null) {
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
                    GLES20.glUniform1i(uUseTex, 1)
                } else {
                    GLES20.glUniform1i(uUseTex, 0)
                    GLES20.glUniform4f(uColor, g.color[0], g.color[1], g.color[2], 1f)
                }
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, g.count)
            }

            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aNrm)
            GLES20.glDisableVertexAttribArray(aUv)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        private fun uploadModel(m: DffModel?) {
            for (g in gpuGroups) GLES20.glDeleteBuffers(1, intArrayOf(g.vbo), 0)
            currentModel = m
            if (m == null) { gpuGroups = emptyList(); return }
            gpuGroups = m.groups.map { grp ->
                val ids = IntArray(1)
                GLES20.glGenBuffers(1, ids, 0)
                val fb = ByteBuffer.allocateDirect(grp.vertexData.size * 4)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer()
                fb.put(grp.vertexData)
                fb.position(0)
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, grp.vertexData.size * 4, fb, GLES20.GL_STATIC_DRAW)
                val color = floatArrayOf(
                    ((grp.color shr 16) and 0xFF) / 255f,
                    ((grp.color shr 8) and 0xFF) / 255f,
                    (grp.color and 0xFF) / 255f
                )
                GroupGpu(ids[0], grp.vertexCount, grp.textureName?.lowercase(), color)
            }
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }

        private val uploadedRefs = HashMap<String, Bitmap>()

        private fun uploadTextures(textures: Map<String, Bitmap>) {
            // Drop textures that were removed or replaced by a new bitmap instance.
            for (key in texIds.keys.toList()) {
                if (textures[key] !== uploadedRefs[key]) {
                    texIds.remove(key)?.let { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
                    uploadedRefs.remove(key)
                }
            }
            for ((key, bmp) in textures) {
                if (bmp.isRecycled || texIds.containsKey(key)) continue
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                texIds[key] = ids[0]
                uploadedRefs[key] = bmp
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        private fun linkProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "Link shader gagal: " + GLES20.glGetProgramInfoLog(p) }
            return p
        }

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val status = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "Compile shader gagal: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }
    }

    companion object {
        private const val STRIDE = 32 // 8 floats per vertex

        private const val VERTEX_SRC = """
            attribute vec3 aPos;
            attribute vec3 aNrm;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            varying vec3 vNrm;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNrm = mat3(uModel) * aNrm;
                vUv = aUv;
            }
        """

        private const val FRAGMENT_SRC = """
            precision mediump float;
            varying vec3 vNrm;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform int uUseTex;
            uniform vec4 uColor;
            void main() {
                vec4 base = (uUseTex == 1) ? texture2D(uTex, fract(vUv)) : uColor;
                if (base.a < 0.5) discard;
                vec3 n = normalize(vNrm);
                float diff = max(dot(n, normalize(vec3(0.35, 0.8, 0.5))), 0.0);
                float shade = 0.42 + 0.58 * diff;
                gl_FragColor = vec4(base.rgb * shade, 1.0);
            }
        """
    }
}
