package com.polyform.studio.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlin.math.hypot

/** Touch callbacks delivered on the UI thread. */
interface ViewportInput {
    fun onTap(x: Float, y: Float)
    fun onDragStart(x: Float, y: Float): Boolean // true = gesture handled by a tool, not the camera
    fun onDrag(x: Float, y: Float, dx: Float, dy: Float)
    fun onDragEnd()
    fun onOrbit(dx: Float, dy: Float)
    fun onPanZoom(dx: Float, dy: Float, scale: Float)
    fun onDoubleTap(x: Float, y: Float)
}

@SuppressLint("ViewConstructor")
class StudioGLView(context: Context, val renderer: StudioRenderer, private val input: ViewportInput) : GLSurfaceView(context) {

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(MsaaConfigChooser())
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        // Draw only when something changes: saves battery and keeps the phone cool.
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /** Safety net for on-demand rendering: redraw if the scene or view changed since the last frame. */
    var currentSnapshot: (() -> RenderSnapshot)? = null
    var camera: OrbitCamera? = null
    private val watchdog = object : Runnable {
        override fun run() {
            val snap = currentSnapshot?.invoke()
            val cam = camera
            if ((snap != null && snap !== renderer.drawnSnapshot) || (cam != null && cam.stateKey() != renderer.drawnCameraKey)) requestRender()
            postDelayed(this, 250)
        }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(watchdog) }
    override fun onDetachedFromWindow() { removeCallbacks(watchdog); super.onDetachedFromWindow() }

    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
    private var downTime = 0L; private var lastTapTime = 0L; private var lastTapX = 0f; private var lastTapY = 0f
    private var moved = false; private var toolDrag = false; private var multi = false
    private var lastSpan = 0f; private var lastCx = 0f; private var lastCy = 0f
    private val slop = 12f * resources.displayMetrics.density

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        handleTouch(e)
        requestRender()
        return true
    }

    private fun handleTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; downTime = e.eventTime
                moved = false; toolDrag = false; multi = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (toolDrag) { input.onDragEnd(); toolDrag = false }
                multi = true; moved = true
                lastSpan = span(e); lastCx = cx(e); lastCy = cy(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (multi && e.pointerCount >= 2) {
                    val s = span(e); val x = cx(e); val y = cy(e)
                    val scale = if (lastSpan > 1f) s / lastSpan else 1f
                    input.onPanZoom(x - lastCx, y - lastCy, scale)
                    lastSpan = s; lastCx = x; lastCy = y
                } else if (!multi) {
                    if (!moved && hypot(e.x - downX, e.y - downY) > slop) {
                        moved = true
                        toolDrag = input.onDragStart(downX, downY)
                        lastX = downX; lastY = downY
                    }
                    if (moved) {
                        val dx = e.x - lastX; val dy = e.y - lastY
                        if (toolDrag) input.onDrag(e.x, e.y, dx, dy) else input.onOrbit(dx, dy)
                        lastX = e.x; lastY = e.y
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Continue with remaining finger as a fresh pan/zoom baseline.
                val remaining = (0 until e.pointerCount).filter { it != e.actionIndex }
                if (remaining.size >= 2) { lastSpan = span(e, e.actionIndex); lastCx = cx(e, e.actionIndex); lastCy = cy(e, e.actionIndex) }
            }
            MotionEvent.ACTION_UP -> {
                if (toolDrag) input.onDragEnd()
                else if (!moved && !multi && e.eventTime - downTime < 400) {
                    if (e.eventTime - lastTapTime < 300 && hypot(e.x - lastTapX, e.y - lastTapY) < slop * 2) {
                        input.onDoubleTap(e.x, e.y); lastTapTime = 0L
                    } else {
                        input.onTap(e.x, e.y); lastTapTime = e.eventTime; lastTapX = e.x; lastTapY = e.y
                    }
                }
                toolDrag = false; multi = false
            }
            MotionEvent.ACTION_CANCEL -> { if (toolDrag) input.onDragEnd(); toolDrag = false; multi = false }
        }
    }

    private fun pts(e: MotionEvent, skip: Int) = (0 until e.pointerCount).filter { it != skip }.take(2)
    private fun span(e: MotionEvent, skip: Int = -1): Float { val p = pts(e, skip); return if (p.size < 2) 0f else hypot(e.getX(p[0]) - e.getX(p[1]), e.getY(p[0]) - e.getY(p[1])) }
    private fun cx(e: MotionEvent, skip: Int = -1): Float { val p = pts(e, skip); return p.map { e.getX(it) }.average().toFloat() }
    private fun cy(e: MotionEvent, skip: Int = -1): Float { val p = pts(e, skip); return p.map { e.getY(it) }.average().toFloat() }
}

/** Prefers 4x MSAA, falls back to a plain RGBA8888/depth24 config. */
private class MsaaConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        val EGL_OPENGL_ES3_BIT = 0x40
        fun attempt(samples: Int): EGLConfig? {
            val attrs = mutableListOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            )
            if (samples > 0) attrs += listOf(EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, samples)
            attrs += EGL10.EGL_NONE
            val num = IntArray(1); val configs = arrayOfNulls<EGLConfig>(1)
            return if (egl.eglChooseConfig(display, attrs.toIntArray(), configs, 1, num) && num[0] > 0) configs[0] else null
        }
        return attempt(4) ?: attempt(0) ?: run {
            val num = IntArray(1); val configs = arrayOfNulls<EGLConfig>(1)
            egl.eglChooseConfig(display, intArrayOf(EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_NONE), configs, 1, num)
            configs[0]!!
        }
    }
}
