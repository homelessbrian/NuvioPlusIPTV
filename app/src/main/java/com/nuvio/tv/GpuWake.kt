package com.nuvio.tv

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Process

/** Says when a press comes after a rest long enough for the graphics chip to have been switched off. */
internal class RestDetector(private val restMs: Long) {
    private var last = Long.MIN_VALUE / 2

    fun press(time: Long): Boolean = (time - last >= restMs).also { last = time }
}

/**
 * Wakes the graphics chip the moment a button is pressed. TV boxes switch it off about half a second after the
 * last frame, and on a Shield switching it on again took 9 ms out of the first frame after a rest, enough to make
 * that frame late on its own. A one-pixel job from another thread spends those milliseconds while the app is
 * still working out what the press changes. Main thread only, apart from the job itself.
 */
internal object GpuWake {
    /** Less than the half second it takes to fall asleep, so a press just before that is covered too. */
    private const val REST_MS = 350L

    private val rest = RestDetector(REST_MS)
    private var worker: Handler? = null
    @Volatile private var unavailable = false

    fun onPress(now: Long) {
        if (!rest.press(now) || unavailable) return
        val handler = worker ?: HandlerThread("GpuWake", Process.THREAD_PRIORITY_DISPLAY)
            .run { start(); Handler(looper) }.also { worker = it }
        handler.post(job)
    }

    private val job = object : Runnable {
        private var ready = false

        override fun run() {
            if (unavailable) return
            if (!ready) ready = open()
            if (!ready) {
                unavailable = true
                return
            }
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glFinish()
        }

        /** A context of its own with a one-pixel picture nobody sees; kept for as long as the app runs. */
        private fun open(): Boolean {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) return false
            val configs = arrayOfNulls<EGLConfig>(1)
            val found = IntArray(1)
            val wanted = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            if (!EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) || found[0] == 0) return false
            val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            if (context == null || context == EGL14.EGL_NO_CONTEXT) return false
            val pixel = EGL14.eglCreatePbufferSurface(display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (pixel != null && pixel != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, pixel, pixel, context)) return true
            if (pixel != null && pixel != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pixel)
            EGL14.eglDestroyContext(display, context)
            return false
        }
    }
}
