// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

package com.boomlistener.core.common

import android.content.Context
import android.os.Debug
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * TEMPORÁRIO (24/11/2026): nunca sai em release pública; removido por inteiro antes de mexer em versão.
 *
 * Registro de diagnóstico (Ajustes → Sistema; desligado por padrão): guarda no
 * aparelho, em texto, o que o app faz num momento difícil de reproduzir (hoje, o gesto de voltar
 * do sistema nos Ajustes), para a pessoa mandar ao mantenedor. Nada é enviado
 * sozinho; só entram nomes de telas, contagens e estados, nunca título, artista ou
 * endereço de música.
 */
object DiagnosticLog {
    private const val PREFS = "diagnostic_log"
    private const val KEY = "enabled"
    private const val FILE = "diagnostic.log"
    internal const val MAX_CHARS = 40_000

    private val state = MutableStateFlow(false)
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    @Volatile
    private var file: File? = null

    @Volatile
    private var dumpDir: File? = null

    /** Lê a escolha guardada (chamado ao abrir o app). */
    fun init(context: Context) {
        if (file != null) return
        file = File(context.noBackupFilesDir, FILE)
        dumpDir = context.getExternalFilesDir(null) ?: context.noBackupFilesDir
        state.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    val enabled: StateFlow<Boolean>
        get() = state.asStateFlow()

    fun set(context: Context, on: Boolean) {
        init(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        state.value = on
        if (on) log("registro", "ligado")
    }

    /** Anota uma linha ("hora tipo: mensagem"); sem efeito com o registro desligado. */
    fun log(tag: String, message: String) {
        if (!state.value) return
        val target = file ?: return
        synchronized(this) {
            runCatching {
                val line = formatLogLine(LocalTime.now().format(time), tag, message)
                target.appendText(line)
                if (target.length() > MAX_CHARS) target.writeText(trimLog(target.readText(), MAX_CHARS / 2))
            }
        }
    }

    /**
     * TEMPORÁRIO (25/12/2026, crash ao entrar na party): quando o app cai por uma exceção,
     * grava o tipo, a mensagem e os trechos da pilha no registro (mesmo com o registro desligado)
     * e deixa o sistema seguir como antes. Crash nativo (código C/C++) não passa por aqui.
     */
    fun installCrashReport() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val target = file
            if (target != null) {
                synchronized(this) {
                    runCatching {
                        target.appendText(formatLogLine(LocalTime.now().format(time), "crash", formatCrash(thread.name, error)))
                    }
                }
            }
            // TEMPORÁRIO (28/12/2026, OutOfMemory com Mix grande no Moto G20): com o registro ligado, grava o despejo da
            // memória (todos os objetos vivos) para ver quem a ocupa. Fica na pasta do app (Android/data/…/files/oom.hprof),
            // só no aparelho; nada é enviado. Contém títulos e capas das músicas: a pessoa decide se manda.
            if (state.value && generateSequence<Throwable>(error) { it.cause }.take(6).any { it is OutOfMemoryError }) {
                runCatching {
                    val out = File(dumpDir ?: return@runCatching, "oom.hprof")
                    Debug.dumpHprofData(out.absolutePath)
                    target?.appendText(formatLogLine(LocalTime.now().format(time), "crash", "despejo de memória gravado: ${out.length() / 1_048_576} MB em ${out.absolutePath}"))
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /**
     * TEMPORÁRIO (28/12/2026): a memória do app por categoria (Java, nativa, gráficos, código, pilhas e outros), em MB, como
     * o sistema a conta. Mostra se um pico é do Java (o que o despejo explica) ou de outro lado.
     */
    fun memorySummary(): String = runCatching {
        val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        val stats = info.memoryStats
        fun mb(key: String) = (stats[key]?.toLongOrNull() ?: 0L) / 1024
        "java=${mb("summary.java-heap")}MB nativa=${mb("summary.native-heap")}MB gráficos=${mb("summary.graphics")}MB código=${mb("summary.code")}MB pilhas=${mb("summary.stack")}MB outros=${mb("summary.private-other")}MB total=${info.totalPss / 1024}MB"
    }.getOrDefault("indisponível")

    /** O registro todo, para compartilhar. */
    fun read(): String = synchronized(this) { runCatching { file?.takeIf { it.exists() }?.readText() }.getOrNull().orEmpty() }

    fun clear() {
        synchronized(this) { runCatching { file?.delete() } }
    }
}

/** Tipo, mensagem curta e início da pilha (e das causas), sem dados da pessoa. */
internal fun formatCrash(threadName: String, error: Throwable): String = buildString {
    append("thread ").append(threadName).append('\n')
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 4) {
        append(if (depth == 0) "  " else "  causa: ").append(current.javaClass.name)
        current.message?.let { append(": ").append(it.take(200).replace('\n', ' ')) }
        append('\n')
        current.stackTrace.take(if (depth == 0) 25 else 8).forEach { append("    em ").append(it).append('\n') }
        current = current.cause?.takeIf { it !== current }
        depth++
    }
}

internal fun formatLogLine(time: String, tag: String, message: String): String = "$time $tag: $message\n"

/** Fica com o fim do texto (o mais recente), começando numa linha inteira. */
internal fun trimLog(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    val tail = text.takeLast(maxChars)
    val firstBreak = tail.indexOf('\n')
    return if (firstBreak >= 0) tail.substring(firstBreak + 1) else tail
}
