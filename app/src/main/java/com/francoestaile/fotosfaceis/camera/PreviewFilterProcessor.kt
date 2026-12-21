package com.francoestaile.fotosfaceis.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.camera.core.ProcessingException
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import com.francoestaile.fotosfaceis.filter.FilterQuality
import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.FilterRenderer
import com.francoestaile.fotosfaceis.filter.InputKind
import com.francoestaile.fotosfaceis.filter.RenderResult
import com.francoestaile.fotosfaceis.lut.LutAtlas
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `SurfaceProcessor` do preview com filtro ao vivo (CameraEffect com alvo apenas PREVIEW).
 *
 * Fluxo: câmera → [SurfaceRequest] (recebe frames via [SurfaceTexture] / `samplerExternalOES`)
 * → [FilterRenderer] (`INPUT_OES`, `QUALITY_LIGHT`) → [SurfaceOutput] (Surface do Preview).
 *
 * Tudo o que toca GL/EGL roda em uma única [HandlerThread] dedicada ("PreviewGl"), com
 * contexto EGL ES2 próprio (pbuffer 1×1 + window surface por SurfaceOutput). Nenhum callback
 * lança para fora; erros viram aviso via [onWarning]. [release] libera tudo (superfícies,
 * texturas, shader, EGL, thread).
 */
class PreviewFilterProcessor(
    threadName: String = "PreviewGl",
) : SurfaceProcessor, SurfaceTexture.OnFrameAvailableListener {

    private val thread = HandlerThread(threadName).apply { start() }
    private val handler = Handler(thread.looper)

    /** Executor de callbacks do CameraX: sempre entrega no thread GL dedicado. */
    val callbackExecutor: Executor = Executor { command -> handler.post(command) }

    @Volatile
    var onWarning: ((String?) -> Unit)? = null

    @Volatile
    var onSimplifiedChanged: ((Boolean) -> Unit)? = null

    @Volatile
    private var recipe: FilterRecipe = FilterRecipe()

    // ---- Estado acessado somente no thread GL ----
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglPbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var eglConfig: EGLConfig? = null
    private var renderer: FilterRenderer? = null
    private var glInitFailed = false

    private var pendingLutId: String? = null
    private var pendingLutAtlas: LutAtlas? = null

    private class InputState(
        val request: SurfaceRequest,
        val textureId: Int,
        val surfaceTexture: SurfaceTexture,
        val surface: Surface,
        val width: Int,
        val height: Int,
    ) {
        var released = false
    }

    private class OutputState(
        val output: SurfaceOutput,
        val windowSurface: Surface,
        val eglSurface: EGLSurface,
        val width: Int,
        val height: Int,
    ) {
        var released = false
    }

    private var currentInput: InputState? = null
    private var currentOutput: OutputState? = null
    private val released = AtomicBoolean(false)
    val isReleased: Boolean get() = released.get()
    private val firstFrame = AtomicBoolean(false)
    val hasFirstFrame: Boolean get() = firstFrame.get()

    // Adaptação do preview: tempo médio de desenho (EMA) x orçamento de 30 fps.
    private var drawTimeEmaMs = 0.0
    private var slowSinceMs = 0L
    private var simplified = false
    private var beautySuppressed = false
    private var frameCounter = 0
    private val transform = FloatArray(16)
    private val updatedTransform = FloatArray(16)
    private var lastReportedWarning: String? = null

    fun resetWatchdog() {
        firstFrame.set(false)
    }

    /** Receita atual (thread-safe: lida no thread GL a cada quadro). */
    fun setRecipe(newRecipe: FilterRecipe) {
        recipe = newRecipe
    }

    /** Define (ou remove, com null) a LUT já convertida em atlas 2D (fora do thread GL). */
    fun setLut(lutId: String?, atlas: LutAtlas?) {
        if (released.get()) return
        handler.post {
            if (released.get()) return@post
            pendingLutId = lutId
            pendingLutAtlas = atlas
            ensureGl()
            val r = renderer ?: return@post
            if (lutId == null || atlas == null) {
                r.unbindLut()
                lastReportedWarning = null
                return@post
            }
            val ok = r.bindLut(lutId, atlas)
            if (!ok) {
                val msg = r.lastWarning
                lastReportedWarning = msg
                onWarning?.invoke(msg)
            } else if (lastReportedWarning != null) {
                lastReportedWarning = null
                onWarning?.invoke(null)
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        // Chamado no executor do efeito (thread GL).
        if (released.get()) {
            runCatching { surfaceOutput.close() }
            return
        }
        try {
            ensureGl()
            releaseOutput(closeOutput = true)
            if (renderer == null) {
                runCatching { surfaceOutput.close() }
                return
            }
            val size = surfaceOutput.size
            val outSurface = surfaceOutput.getSurface(callbackExecutor) { event ->
                if (event.eventCode == SurfaceOutput.Event.EVENT_REQUEST_CLOSE) {
                    val out = currentOutput
                    if (out != null && out.output === event.surfaceOutput) {
                        releaseOutput(closeOutput = true)
                    } else {
                        runCatching { event.surfaceOutput.close() }
                    }
                }
            }
            ensureEglCurrentToPbuffer()
            val attribs = intArrayOf(EGL14.EGL_NONE)
            val eglWindow = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, outSurface, attribs, 0)
            if (eglWindow == null || eglWindow == EGL14.EGL_NO_SURFACE) {
                warn("Não foi possível preparar a saída do preview com filtro (EGL 0x${Integer.toHexString(EGL14.eglGetError())}).")
                runCatching { surfaceOutput.close() }
                return
            }
            currentOutput = OutputState(surfaceOutput, outSurface, eglWindow, size.width, size.height)
            if (!EGL14.eglMakeCurrent(eglDisplay, eglWindow, eglWindow, eglContext)) {
                warn("Não foi possível ativar a saída do preview com filtro.")
                releaseOutput(closeOutput = true)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "onOutputSurface falhou: ${t.message}")
            warn("Falha ao preparar o preview com filtro.")
            runCatching { surfaceOutput.close() }
        }
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (released.get()) return
        try {
            ensureGl()
            val r = renderer
            if (r == null) {
                warn("OpenGL ES indisponível para o preview com filtro.")
                throw ProcessingException()
            }
            // Desativa a entrada anterior (se ainda houver); ela será liberada no callback do CameraX.
            currentInput?.let { old ->
                if (!old.released) {
                    runCatching { old.surfaceTexture.setOnFrameAvailableListener(null) }
                }
            }
            val width = request.resolution.width.coerceAtLeast(1)
            val height = request.resolution.height.coerceAtLeast(1)
            val textureId = createOesTexture()
            if (textureId == 0) {
                warn("Não foi possível criar a textura do preview.")
                throw ProcessingException()
            }
            val surfaceTexture = SurfaceTexture(textureId)
            surfaceTexture.setDefaultBufferSize(width, height)
            val surface = Surface(surfaceTexture)
            val state = InputState(request, textureId, surfaceTexture, surface, width, height)
            currentInput = state
            surfaceTexture.setOnFrameAvailableListener(this, handler)
            request.provideSurface(surface, callbackExecutor) { _ ->
                releaseInput(state)
            }
        } catch (e: ProcessingException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "onInputSurface falhou: ${t.message}")
            warn("Falha ao preparar a entrada do preview com filtro.")
            throw ProcessingException()
        }
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        val input = currentInput ?: return
        if (input.released || input.surfaceTexture !== surfaceTexture) return
        drawFrame(input)
    }

    private fun drawFrame(input: InputState) {
        val output = currentOutput ?: return
        val r = renderer ?: return
        if (output.released) return
        try {
            if (EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) != output.eglSurface ||
                EGL14.eglGetCurrentContext() != eglContext
            ) {
                if (!EGL14.eglMakeCurrent(eglDisplay, output.eglSurface, output.eglSurface, eglContext)) return
            }
            input.surfaceTexture.updateTexImage()
            firstFrame.set(true)
            input.surfaceTexture.getTransformMatrix(transform)
            output.output.updateTransformMatrix(updatedTransform, transform)

            val effective = effectiveRecipe()
            val startNs = SystemClock.elapsedRealtimeNanos()
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            val result = r.render(
                inputTexture = input.textureId,
                inputKind = InputKind.OES,
                recipe = effective,
                quality = FilterQuality.LIGHT,
                viewportWidth = output.width,
                viewportHeight = output.height,
                inputWidth = input.width,
                inputHeight = input.height,
                texMatrix = updatedTransform,
                flipHorizontal = false,
                seed = 0f,
            )
            if (result is RenderResult.Rendered) {
                EGL14.eglSwapBuffers(eglDisplay, output.eglSurface)
                frameCounter++
                trackFrameTime((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000.0)
                if (result.warning != lastReportedWarning) {
                    lastReportedWarning = result.warning
                    onWarning?.invoke(result.warning)
                }
            } else if (result is RenderResult.Failed && result.message != lastReportedWarning) {
                lastReportedWarning = result.message
                onWarning?.invoke(result.message)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "erro ao desenhar preview: ${t.message}")
        }
    }

    /** Receita efetiva considerando a adaptação do preview (simplificado / sem suavização). */
    private fun effectiveRecipe(): FilterRecipe {
        val base = recipe
        if (!simplified) return base
        val factor = if (beautySuppressed) 0f else 0.35f
        return base.copy(adjustments = base.adjustments.copy(beauty = base.adjustments.beauty * factor))
    }

    /**
     * Se o tempo médio de desenho passar de ~1,5× o orçamento de 30 fps por ~1,5 s,
     * reduz a suavização de pele no preview; se persistir por mais ~3 s, desliga.
     * Volta ao normal quando o tempo fica abaixo do orçamento por ~2 s.
     */
    private fun trackFrameTime(drawMs: Double) {
        if (!drawMs.isFinite()) return
        drawTimeEmaMs = if (drawTimeEmaMs <= 0.0) drawMs else drawTimeEmaMs * 0.92 + drawMs * 0.08
        if (drawTimeEmaMs < 1.0) drawTimeEmaMs = 1.0
        val now = SystemClock.elapsedRealtime()
        val budgetMs = 1_000.0 / 30.0
        val over = drawTimeEmaMs > budgetMs * 1.5
        if (over) {
            if (slowSinceMs == 0L) {
                slowSinceMs = now
            } else if (!simplified && now - slowSinceMs > 1_500) {
                simplified = true
                onSimplifiedChanged?.invoke(true)
            } else if (simplified && !beautySuppressed && now - slowSinceMs > 4_500) {
                beautySuppressed = true
            }
        } else {
            if (drawTimeEmaMs < budgetMs * 1.1) {
                slowSinceMs = 0L
                if (simplified) {
                    simplified = false
                    beautySuppressed = false
                    onSimplifiedChanged?.invoke(false)
                }
            }
        }
    }

    // ---------------- EGL / GL (somente thread GL) ----------------

    private fun ensureGl() {
        if (renderer != null || glInitFailed) return
        try {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("EGL sem display")
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                throw IllegalStateException("eglInitialize falhou")
            }
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            var ok = EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
            if (!ok) {
                // Alguns aparelhos não expõem configs com WINDOW+PBUFFER juntos: tenta só WINDOW.
                val windowOnly = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE,
                )
                ok = EGL14.eglChooseConfig(eglDisplay, windowOnly, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
            }
            if (!ok) throw IllegalStateException("Nenhum EGLConfig ES2 disponível")
            val config = configs[0] ?: throw IllegalStateException("EGLConfig nulo")
            eglConfig = config
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("eglCreateContext falhou")
            val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            eglPbuffer = EGL14.eglCreatePbufferSurface(eglDisplay, config, pbufferAttribs, 0)
            if (eglPbuffer == EGL14.EGL_NO_SURFACE) throw IllegalStateException("eglCreatePbufferSurface falhou")
            if (!EGL14.eglMakeCurrent(eglDisplay, eglPbuffer, eglPbuffer, eglContext)) {
                throw IllegalStateException("eglMakeCurrent (pbuffer) falhou")
            }
            renderer = FilterRenderer()
            // Aplica LUT pendente (se a UI já pediu antes de o GL subir).
            pendingLutId?.let { id -> pendingLutAtlas?.let { atlas -> renderer?.bindLut(id, atlas) } }
        } catch (t: Throwable) {
            Log.w(TAG, "falha ao iniciar EGL do preview: ${t.message}")
            glInitFailed = true
            renderer = null
            destroyEgl()
            warn("OpenGL ES não pôde ser iniciado para o preview com filtro.")
        }
    }

    private fun ensureEglCurrentToPbuffer() {
        if (eglPbuffer != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, eglPbuffer, eglPbuffer, eglContext)
        }
    }

    private fun createOesTexture(): Int {
        if (eglContext == EGL14.EGL_NO_CONTEXT) return 0
        ensureEglCurrentToPbuffer()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        if (id == 0) return 0
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        return id
    }

    private fun releaseInput(state: InputState) {
        if (state.released) return
        state.released = true
        if (currentInput === state) currentInput = null
        runCatching { state.surfaceTexture.setOnFrameAvailableListener(null) }
        runCatching { state.surfaceTexture.release() }
        runCatching { state.surface.release() }
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
            ensureEglCurrentToPbuffer()
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(state.textureId), 0) }
        }
    }

    private fun releaseOutput(closeOutput: Boolean) {
        val out = currentOutput ?: return
        if (out.released) return
        out.released = true
        currentOutput = null
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            ensureEglCurrentToPbuffer()
            runCatching { EGL14.eglDestroySurface(eglDisplay, out.eglSurface) }
        }
        if (closeOutput) runCatching { out.output.close() }
        runCatching { out.windowSurface.release() }
    }

    private fun destroyEgl() {
        runCatching {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglPbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglPbuffer)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
        }
        eglPbuffer = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglConfig = null
    }

    private fun warn(message: String?) {
        if (message == lastReportedWarning) return
        lastReportedWarning = message
        onWarning?.invoke(message)
    }

    /**
     * Encerra o pipeline GL: libera entrada/saída, shader, texturas de LUT, EGL e a thread.
     * Seguro chamar mais de uma vez e de qualquer thread.
     */
    fun releaseAndWait(timeoutMs: Long = 500L): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        release()
        runCatching {
            handler.post { latch.countDown() }
        }
        return runCatching { latch.await(timeoutMs.coerceAtMost(1500L), java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        val posted = handler.post {
            try {
                currentInput?.let { releaseInput(it) }
                currentInput = null
                releaseOutput(closeOutput = true)
                runCatching { renderer?.release() }
                renderer = null
                destroyEgl()
            } catch (t: Throwable) {
                Log.w(TAG, "erro ao liberar preview GL: ${t.message}")
            } finally {
                runCatching { EGL14.eglReleaseThread() }
                thread.quitSafely()
            }
        }
        if (!posted) thread.quitSafely()
    }

    /** Listener opcional no formato do CameraX (usado no efeito). */
    fun errorConsumer(onError: (Throwable?) -> Unit): Consumer<Throwable> = Consumer { t -> onError(t) }

    companion object {
        private const val TAG = "PreviewFilterProcessor"
    }
}
