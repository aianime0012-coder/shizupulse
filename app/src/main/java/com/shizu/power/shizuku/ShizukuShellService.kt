package com.shizu.power.shizuku

import android.content.Context
import android.os.Bundle
import android.os.Process
import androidx.annotation.Keep
import com.shizu.power.IShizuShellService
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService executing Android shell commands under Shizuku's UID
 * (typically UID 2000 ADB shell or UID 0 root when started as root).
 */
class ShizukuShellService : IShizuShellService.Stub {

    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun runCommand(command: String?): Bundle {
        val cmd = command.orEmpty()
        val startedAt = System.nanoTime()
        val bundle = Bundle()
        if (cmd.isBlank()) {
            bundle.putInt(KEY_EXIT_CODE, -1)
            bundle.putString(KEY_STDOUT, "")
            bundle.putString(KEY_STDERR, "Empty command")
            bundle.putInt(KEY_UID, Process.myUid())
            bundle.putLong(KEY_DURATION_MS, 0L)
            return bundle
        }

        var process: java.lang.Process? = null
        return try {
            val started = ProcessBuilder("sh", "-c", cmd).start()
            process = started
            runCatching { started.outputStream.close() }

            val stdoutBuffer = StringBuffer()
            val stderrBuffer = StringBuffer()
            val outThread = Thread {
                readBoundedStream(started.inputStream, stdoutBuffer, MAX_OUTPUT_CHARS)
            }
            val errThread = Thread {
                readBoundedStream(started.errorStream, stderrBuffer, MAX_OUTPUT_CHARS)
            }
            outThread.start()
            errThread.start()

            val finished = started.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                started.destroyForcibly()
            }
            outThread.join(1_000)
            errThread.join(1_000)
            runCatching { started.inputStream.close() }
            runCatching { started.errorStream.close() }

            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            bundle.putInt(KEY_EXIT_CODE, if (finished) started.exitValue() else -2)
            bundle.putString(KEY_STDOUT, stdoutBuffer.toString().trimEnd())
            bundle.putString(
                KEY_STDERR,
                if (finished) stderrBuffer.toString().trimEnd()
                else "Command timed out after ${COMMAND_TIMEOUT_SECONDS}s"
            )
            bundle.putInt(KEY_UID, Process.myUid())
            bundle.putLong(KEY_DURATION_MS, durationMs)
            bundle
        } catch (t: Throwable) {
            runCatching { process?.destroyForcibly() }
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            bundle.putInt(KEY_EXIT_CODE, -1)
            bundle.putString(KEY_STDOUT, "")
            bundle.putString(KEY_STDERR, t.message ?: t.javaClass.simpleName)
            bundle.putInt(KEY_UID, Process.myUid())
            bundle.putLong(KEY_DURATION_MS, durationMs)
            bundle
        }
    }

    private fun readBoundedStream(stream: InputStream, target: StringBuffer, maxChars: Int) {
        runCatching {
            stream.bufferedReader().use { reader ->
                val buf = CharArray(4096)
                var truncated = false
                while (true) {
                    val count = reader.read(buf)
                    if (count < 0) break
                    if (!truncated) {
                        val remaining = maxChars - target.length
                        if (remaining > 0) {
                            target.append(buf, 0, minOf(count, remaining))
                        }
                        if (target.length >= maxChars) {
                            truncated = true
                            target.append("\n...[truncated]")
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val KEY_EXIT_CODE = "exitCode"
        const val KEY_STDOUT = "stdout"
        const val KEY_STDERR = "stderr"
        const val KEY_UID = "uid"
        const val KEY_DURATION_MS = "durationMs"
        private const val COMMAND_TIMEOUT_SECONDS = 12L
        private const val MAX_OUTPUT_CHARS = 128_000
    }
}
