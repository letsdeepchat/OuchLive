package com.example.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Draws a WebRTC video track into a TextureView.
 *
 * The call screen used SurfaceViewRenderer for both videos. Two SurfaceViews in one window are
 * composited as separate layers outside the view hierarchy: their stacking depends on z-order flags
 * and on which surface was (re)created last, and they ignore Compose clipping. When the partner
 * flipped their camera, the remote stream changed resolution, the remote surface was resized and
 * re-layered, and it could cover my own picture-in-picture preview. A TextureView is an ordinary
 * view: it stacks exactly where Compose puts it, clips to rounded corners, and one video can never
 * hide the other.
 */
class TextureVideoRenderer(context: Context, name: String) : TextureView(context), VideoSink, TextureView.SurfaceTextureListener {
    constructor(context: Context) : this(context, "video")

    private val eglRenderer = EglRenderer(name)
    @Volatile private var released = false

    fun init(sharedContext: EglBase.Context) {
        eglRenderer.init(sharedContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
        surfaceTextureListener = this
        if (isAvailable) surfaceTexture?.let { onSurfaceTextureAvailable(it, width, height) }
    }

    /** Front-camera self view only. See [com.example.live.CallMedia.mirrorLocal]. */
    fun setMirror(mirror: Boolean) = eglRenderer.setMirror(mirror)

    override fun onFrame(frame: VideoFrame) {
        if (!released) eglRenderer.onFrame(frame)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (released) return
        // Crop to fill the view (like SCALE_ASPECT_FILL).
        if (width > 0 && height > 0) eglRenderer.setLayoutAspectRatio(width.toFloat() / height)
        eglRenderer.createEglSurface(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        if (width > 0 && height > 0) eglRenderer.setLayoutAspectRatio(width.toFloat() / height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // The texture must not be freed while the render thread still draws into it.
        val done = CountDownLatch(1)
        eglRenderer.releaseEglSurface { done.countDown() }
        done.await(500, TimeUnit.MILLISECONDS)
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun release() {
        if (released) return
        released = true
        eglRenderer.release()
    }
}
