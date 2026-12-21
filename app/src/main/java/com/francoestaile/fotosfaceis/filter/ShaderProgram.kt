package com.francoestaile.fotosfaceis.filter

import android.opengl.GLES20
import android.util.Log

/**
 * Programa GLSL compilado/ligado, com cache de localização de atributos e uniforms.
 * [compile] nunca lança: em erro registra o info log e devolve null.
 */
class ShaderProgram private constructor(
    val id: Int,
    private val vertexShaderId: Int,
    private val fragmentShaderId: Int,
) {
    private val attribLocations = HashMap<String, Int>()
    private val uniformLocations = HashMap<String, Int>()

    fun attrib(name: String): Int = attribLocations.getOrPut(name) { GLES20.glGetAttribLocation(id, name) }

    fun uniform(name: String): Int = uniformLocations.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

    /** Libera o programa e os shaders. Deve ser chamado no thread com o contexto GL atual. */
    fun release() {
        runCatching { GLES20.glDeleteProgram(id) }
        runCatching { GLES20.glDeleteShader(vertexShaderId) }
        runCatching { GLES20.glDeleteShader(fragmentShaderId) }
    }

    companion object {
        private const val TAG = "ShaderProgram"

        fun compile(vertexSource: String, fragmentSource: String, label: String): ShaderProgram? {
            val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource, "$label:vertex")
            if (vertex == 0) return null
            val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource, "$label:fragment")
            if (fragment == 0) {
                runCatching { GLES20.glDeleteShader(vertex) }
                return null
            }
            val program = GLES20.glCreateProgram()
            if (program == 0) {
                Log.e(TAG, "[$label] glCreateProgram falhou")
                runCatching { GLES20.glDeleteShader(vertex) }
                runCatching { GLES20.glDeleteShader(fragment) }
                return null
            }
            GLES20.glAttachShader(program, vertex)
            GLES20.glAttachShader(program, fragment)
            GLES20.glLinkProgram(program)
            val status = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = runCatching { GLES20.glGetProgramInfoLog(program) }.getOrNull()
                Log.e(TAG, "[$label] link falhou: $log")
                runCatching { GLES20.glDeleteProgram(program) }
                runCatching { GLES20.glDeleteShader(vertex) }
                runCatching { GLES20.glDeleteShader(fragment) }
                return null
            }
            return ShaderProgram(program, vertex, fragment)
        }

        private fun compileShader(type: Int, source: String, label: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) {
                Log.e(TAG, "[$label] glCreateShader falhou")
                return 0
            }
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = runCatching { GLES20.glGetShaderInfoLog(shader) }.getOrNull()
                Log.e(TAG, "[$label] compilação falhou: $log")
                runCatching { GLES20.glDeleteShader(shader) }
                return 0
            }
            return shader
        }
    }
}
