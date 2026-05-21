package com.example

import android.content.Context
import android.content.SharedPreferences
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

class VideoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine {
        return VideoEngine()
    }

    inner class VideoEngine : Engine(), SurfaceTexture.OnFrameAvailableListener {
        private val tag = "VideoWallpaperEngine"

        private var renderThread: HandlerThread? = null
        private var renderHandler: Handler? = null

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        private var glProgram: Int = 0
        private var textureId: Int = -1
        private var surfaceTexture: SurfaceTexture? = null
        private var mediaPlayer: MediaPlayer? = null
        private var playerSurface: Surface? = null

        private var vertexBuffer: FloatBuffer? = null
        private var texCoordBuffer: FloatBuffer? = null

        // Uniform and Attribute locations
        private var aPositionLoc: Int = -1
        private var aTextureCoordLoc: Int = -1
        private var uScaleXLoc: Int = -1
        private var uScaleYLoc: Int = -1
        private var uOffsetXLoc: Int = -1
        private var uOffsetYLoc: Int = -1

        private var surfaceWidth = 0
        private var surfaceHeight = 0

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            // Initialize render thread
            renderThread = HandlerThread("VideoWallpaperRenderThread").apply { start() }
            renderHandler = Handler(renderThread!!.looper)
        }

        override fun onDestroy() {
            super.onDestroy()
            val latch = CountDownLatch(1)
            renderHandler?.post {
                try {
                    releaseMediaPlayer()
                    releaseGL()
                } catch (e: Exception) {
                    Log.e(tag, "Error in onDestroy cleanup", e)
                } finally {
                    latch.countDown()
                }
            }
            try {
                latch.await(1000, TimeUnit.MILLISECONDS)
            } catch (e: Exception) {
                Log.e(tag, "Timeout waiting for onDestroy cleanup", e)
            }
            renderThread?.quitSafely()
            renderThread = null
            renderHandler = null
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            renderHandler?.post {
                try {
                    if (visible) {
                        mediaPlayer?.start()
                    } else {
                        mediaPlayer?.pause()
                    }
                } catch (e: Exception) {
                    Log.e(tag, "Error changing visibility playback state", e)
                }
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            renderHandler?.post {
                try {
                    initGL(holder)
                    setupMediaPlayer()
                } catch (e: Exception) {
                    Log.e(tag, "Failed to initialize GLES or MediaPlayer on surface creation", e)
                }
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            renderHandler?.post {
                surfaceWidth = width
                surfaceHeight = height
                GLES20.glViewport(0, 0, width, height)
                updateScaling()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            val latch = CountDownLatch(1)
            renderHandler?.post {
                try {
                    releaseMediaPlayer()
                    releaseGL()
                } catch (e: Exception) {
                    Log.e(tag, "Error in onSurfaceDestroyed cleanup", e)
                } finally {
                    latch.countDown()
                }
            }
            try {
                latch.await(1000, TimeUnit.MILLISECONDS)
            } catch (e: Exception) {
                Log.e(tag, "Timeout waiting for onSurfaceDestroyed cleanup", e)
            }
        }

        override fun onFrameAvailable(st: SurfaceTexture?) {
            renderHandler?.post {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
                    drawFrame()
                }
            }
        }

        private fun initGL(holder: SurfaceHolder) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0)
            val config = configs[0] ?: throw RuntimeException("No suitable EGL config found")

            val ctxAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE
            )
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)

            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, holder.surface, surfaceAttribs, 0)

            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

            setupShaders()
            setupGeometry()
        }

        private fun setupShaders() {
            val vertexShaderCode = """
                attribute vec4 aPosition;
                attribute vec2 aTextureCoord;
                varying vec2 vTextureCoord;
                void main() {
                    gl_Position = aPosition;
                    vTextureCoord = aTextureCoord;
                }
            """.trimIndent()

            val fragmentShaderCode = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                varying vec2 vTextureCoord;
                uniform samplerExternalOES sTexture;
                uniform float uScaleY;
                uniform float uScaleX;
                uniform float uOffsetX;
                uniform float uOffsetY;
                void main() {
                    vec2 coord = vTextureCoord - vec2(0.5, 0.5);
                    coord.x = coord.x * uScaleX;
                    coord.y = coord.y * uScaleY;
                    coord = coord + vec2(0.5, 0.5) + vec2(uOffsetX, uOffsetY);
                    if (coord.x < 0.0 || coord.x > 1.0 || coord.y < 0.0 || coord.y > 1.0) {
                        gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    } else {
                        gl_FragColor = texture2D(sTexture, coord);
                    }
                }
            """.trimIndent()

            val vs = loadShader(GLES20.GL_VERTEX_SHADER, vertexShaderCode)
            val fs = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentShaderCode)

            glProgram = GLES20.glCreateProgram()
            GLES20.glAttachShader(glProgram, vs)
            GLES20.glAttachShader(glProgram, fs)
            GLES20.glLinkProgram(glProgram)

            aPositionLoc = GLES20.glGetAttribLocation(glProgram, "aPosition")
            aTextureCoordLoc = GLES20.glGetAttribLocation(glProgram, "aTextureCoord")

            uScaleXLoc = GLES20.glGetUniformLocation(glProgram, "uScaleX")
            uScaleYLoc = GLES20.glGetUniformLocation(glProgram, "uScaleY")
            uOffsetXLoc = GLES20.glGetUniformLocation(glProgram, "uOffsetX")
            uOffsetYLoc = GLES20.glGetUniformLocation(glProgram, "uOffsetY")
        }

        private fun loadShader(type: Int, code: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, code)
            GLES20.glCompileShader(shader)
            val compileStatus = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
            if (compileStatus[0] == 0) {
                Log.e(tag, "Error compiling shader: " + GLES20.glGetShaderInfoLog(shader))
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        private fun setupGeometry() {
            val quadVertices = floatArrayOf(
                -1.0f, -1.0f,
                 1.0f, -1.0f,
                -1.0f,  1.0f,
                 1.0f,  1.0f
            )
            val quadTexCoords = floatArrayOf(
                0.0f, 1.0f,
                1.0f, 1.0f,
                0.0f, 0.0f,
                1.0f, 0.0f
            )

            vertexBuffer = ByteBuffer.allocateDirect(quadVertices.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(quadVertices); position(0) }
            texCoordBuffer = ByteBuffer.allocateDirect(quadTexCoords.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(quadTexCoords); position(0) }

            // Generate external texture
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            textureId = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            surfaceTexture = SurfaceTexture(textureId).apply {
                setOnFrameAvailableListener(this@VideoEngine)
            }
        }

        private var scaleXVal = 1.0f
        private var scaleYVal = 1.0f
        private var offsetXVal = 0.0f
        private var offsetYVal = 0.0f

        private fun updateScaling() {
            if (surfaceWidth == 0 || surfaceHeight == 0) return

            val prefs = getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
            val videoWidth = prefs.getInt("video_width", 1080).toFloat()
            val videoHeight = prefs.getInt("video_height", 1920).toFloat()
            val zoom = prefs.getFloat("user_zoom", 1.0f)
            val userOffsetX = prefs.getFloat("offset_x", 0.0f)
            val userOffsetY = prefs.getFloat("offset_y", 0.0f)

            val screenRatio = surfaceWidth.toFloat() / surfaceHeight
            val videoRatio = videoWidth / videoHeight

            var baseScaleX = 1f
            var baseScaleY = 1f

            if (videoRatio > screenRatio) {
                // Video is wider than screen. Crop width.
                baseScaleX = screenRatio / videoRatio
            } else {
                // Video is taller than screen. Crop height.
                baseScaleY = videoRatio / screenRatio
            }

            scaleXVal = baseScaleX / zoom
            scaleYVal = baseScaleY / zoom

            // Offsets map direct relative shift.
            offsetXVal = -userOffsetX
            offsetYVal = userOffsetY
        }

        private fun setupMediaPlayer() {
            releaseMediaPlayer()

            val prefs = getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
            val videoPath = prefs.getString("video_path", null)
            val loopSeamless = prefs.getBoolean("loop_seamless", true)

            if (videoPath == null) {
                Log.w(tag, "No wallpaper video path configured.")
                return
            }

            val file = File(videoPath)
            if (!file.exists()) {
                Log.w(tag, "Configured video file does not exist: $videoPath")
                return
            }

            try {
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(file.absolutePath)
                    playerSurface = Surface(surfaceTexture)
                    setSurface(playerSurface)
                    isLooping = loopSeamless
                    setOnCompletionListener {
                        if (isLooping) {
                            try {
                                seekTo(0)
                                start()
                            } catch (e: Exception) {
                                Log.e(tag, "Failed to loop wallpaper", e)
                            }
                        }
                    }
                    prepare()
                    if (isVisible) {
                        start()
                    }
                }
            } catch (e: Exception) {
                Log.e(tag, "Failed to initialize MediaPlayer", e)
            }
        }

        private fun drawFrame() {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) {
                return
            }
            try {
                GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                try {
                    surfaceTexture?.updateTexImage()
                } catch (e: Exception) {
                    Log.e(tag, "Failed to update texture image", e)
                    return
                }

                if (glProgram != 0) {
                    GLES20.glUseProgram(glProgram)
                } else {
                    return
                }

                // Bind external texture
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

                vertexBuffer?.let {
                    GLES20.glEnableVertexAttribArray(aPositionLoc)
                    GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, it)
                }

                texCoordBuffer?.let {
                    GLES20.glEnableVertexAttribArray(aTextureCoordLoc)
                    GLES20.glVertexAttribPointer(aTextureCoordLoc, 2, GLES20.GL_FLOAT, false, 0, it)
                }

                // Fresh preferences update
                updateScaling()

                if (uScaleXLoc != -1) GLES20.glUniform1f(uScaleXLoc, scaleXVal)
                if (uScaleYLoc != -1) GLES20.glUniform1f(uScaleYLoc, scaleYVal)
                if (uOffsetXLoc != -1) GLES20.glUniform1f(uOffsetXLoc, offsetXVal)
                if (uOffsetYLoc != -1) GLES20.glUniform1f(uOffsetYLoc, offsetYVal)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            } catch (e: Exception) {
                Log.e(tag, "Exception during drawFrame", e)
            }
        }

        private fun releaseMediaPlayer() {
            mediaPlayer?.let {
                try {
                    it.setOnCompletionListener(null)
                    it.setOnErrorListener(null)
                } catch (e: Exception) {}
                try {
                    if (it.isPlaying) {
                        it.stop()
                    }
                } catch (e: Exception) {}
                try {
                    it.release()
                } catch (e: Exception) {}
            }
            mediaPlayer = null
            try {
                playerSurface?.release()
            } catch (e: Exception) {}
            playerSurface = null
        }

        private fun releaseGL() {
            try {
                if (glProgram != 0) {
                    GLES20.glDeleteProgram(glProgram)
                    glProgram = 0
                }
            } catch (e: Exception) {}
            try {
                if (textureId != -1) {
                    val textures = intArrayOf(textureId)
                    GLES20.glDeleteTextures(1, textures, 0)
                    textureId = -1
                }
            } catch (e: Exception) {}
            try {
                surfaceTexture?.release()
            } catch (e: Exception) {}
            surfaceTexture = null

            try {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                        eglSurface = EGL14.EGL_NO_SURFACE
                    }
                    if (eglContext != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                        eglContext = EGL14.EGL_NO_CONTEXT
                    }
                    EGL14.eglTerminate(eglDisplay)
                    eglDisplay = EGL14.EGL_NO_DISPLAY
                }
            } catch (e: Exception) {
                Log.e(tag, "Error releasing EGL context/surface", e)
            }
        }
    }
}
