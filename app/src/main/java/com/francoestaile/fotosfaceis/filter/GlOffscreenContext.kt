package com.francoestaile.fotosfaceis.filter

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.Log
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

data class GlInfo(
    val glVersion: String,
    val renderer: String,
    val vendor: String,
    val maxTextureSize: Int,
    val hasOesExternal: Boolean,
)

/**
 * Contexto OpenGL ES 2.0 offscreen (EGL pbuffer) em thread dedicada, reutilizado entre
 * chamadas. Deve ser liberado com [release] (destrói surface/context/display e encerra a
 * thread). Usado pela triagem (miniaturas com filtro) e pela exportação de fotos.
 */
class GlOffscreenContext(private val threadName: String = "GlOffscreen") {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, threadName).apply { isDaemon = true }
    }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var released = false
    private var currentThread: Thread? = null

    @Volatile
    var info: GlInfo? = null
        private set

    val isReleased: Boolean get() = released

    /**
     * Executa [block] no thread dedicado com o contexto EGL atual. Reentrante no próprio
     * thread do GL. Lança [IllegalStateException] se o EGL não puder ser inicializado.
     */
    fun <T> run(block: () -> T): T {
        if (Thread.currentThread() === currentThread) {
            ensureCurrent()
            return block()
        }
        if (released) throw IllegalStateException("Contexto GL já foi liberado")
        val future = executor.submit(Callable {
            if (released) throw IllegalStateException("Contexto GL já foi liberado")
            ensureCurrent()
            block()
        })
        return try {
            future.get()
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrompido aguardando o thread GL", e)
        }
    }

    /** Como [run], mas devolve null em qualquer falha (nunca propaga exceção). */
    fun <T> runOrNull(block: () -> T): T? {
        return try {
            run(block)
        } catch (t: Throwable) {
            Log.w(TAG, "falha no thread GL: ${t.message}")
            null
        }
    }

    private fun ensureCurrent() {
        currentThread = Thread.currentThread()
        if (context == EGL14.EGL_NO_CONTEXT) {
            createContext()
        }
        if (EGL14.eglGetCurrentContext() != context ||
            EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) != surface
        ) {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw IllegalStateException("eglMakeCurrent falhou (0x${Integer.toHexString(EGL14.eglGetError())})")
            }
        }
    }

    private fun createContext() {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) {
                throw IllegalStateException("EGL sem display padrão")
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                throw IllegalStateException("eglInitialize falhou (0x${Integer.toHexString(EGL14.eglGetError())})")
            }
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] < 1) {
                throw IllegalStateException("Nenhum EGLConfig OpenGL ES 2.0/PBUFFER disponível")
            }
            val config = configs[0] ?: throw IllegalStateException("EGLConfig nulo")
            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL14.EGL_NONE,
            )
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) {
                throw IllegalStateException("eglCreateContext falhou (0x${Integer.toHexString(EGL14.eglGetError())})")
            }
            val pbufferAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 16,
                EGL14.EGL_HEIGHT, 16,
                EGL14.EGL_NONE,
            )
            surface = EGL14.eglCreatePbufferSurface(display, config, pbufferAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) {
                throw IllegalStateException("eglCreatePbufferSurface falhou (0x${Integer.toHexString(EGL14.eglGetError())})")
            }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw IllegalStateException("eglMakeCurrent inicial falhou (0x${Integer.toHexString(EGL14.eglGetError())})")
            }
            val maxTex = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
            val extensions = runCatching { GLES20.glGetString(GLES20.GL_EXTENSIONS) }.getOrNull().orEmpty()
            info = GlInfo(
                glVersion = runCatching { GLES20.glGetString(GLES20.GL_VERSION) }.getOrNull().orEmpty(),
                renderer = runCatching { GLES20.glGetString(GLES20.GL_RENDERER) }.getOrNull().orEmpty(),
                vendor = runCatching { GLES20.glGetString(GLES20.GL_VENDOR) }.getOrNull().orEmpty(),
                maxTextureSize = maxTex[0],
                hasOesExternal = extensions.contains("GL_OES_EGL_image_external"),
            )
        } catch (t: Throwable) {
            destroyEgl()
            throw IllegalStateException("Não foi possível iniciar o OpenGL ES offscreen: ${t.message}", t)
        }
    }

    private fun destroyEgl() {
        runCatching {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(display, surface)
                }
                if (context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(display, context)
                }
                EGL14.eglTerminate(display)
            }
        }
        surface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    /** Libera EGL (surface, contexto, display/terminate) e encerra a thread dedicada. */
    fun release() {
        if (released) return
        released = true
        try {
            val future = executor.submit {
                try {
                    destroyEgl()
                } catch (_: Throwable) {
                    // já logado/ignorado na destruição
                } finally {
                    runCatching { EGL14.eglReleaseThread() }
                }
            }
            try {
                future.get(3, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                Log.w(TAG, "timeout ao liberar EGL")
            } catch (_: Throwable) {
                // thread já encerrada ou interrompida
            }
        } catch (_: Throwable) {
            // executor já desligado
        } finally {
            executor.shutdownNow()
            currentThread = null
        }
    }

    companion object {
        private const val TAG = "GlOffscreenContext"
    }
}
