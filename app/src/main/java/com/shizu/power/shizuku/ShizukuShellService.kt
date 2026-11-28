package com.shizu.power.shizuku

import android.content.Context
import android.os.Bundle
import android.os.Process
import androidx.annotation.Keep
import com.shizu.power.IShizuShellService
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

        return try {
            val process = ProcessBuilder("sh", "-c", cmd).start()
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()

            val outThread = Thread {
                process.inputStream.bufferedReader().use { reader ->
                    reader.forEachLine { line -> stdoutBuilder.appendLine(line) }
                }
            }
            val errThread = Thread {
                process.errorStream.bufferedReader().use { reader ->
                    reader.forEachLine { line -> stderrBuilder.appendLine(line) }
                }
            }
            outThread.start()
            errThread.start()

            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            outThread.join(1000)
            errThread.join(1000)

            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            bundle.putInt(KEY_EXIT_CODE, if (finished) process.exitValue() else -2)
            bundle.putString(KEY_STDOUT, stdoutBuilder.toString().trimEnd())
            bundle.putString(
                KEY_STDERR,
                if (finished) stderrBuilder.toString().trimEnd()
                else "Command timed out after ${COMMAND_TIMEOUT_SECONDS}s"
            )
            bundle.putInt(KEY_UID, Process.myUid())
            bundle.putLong(KEY_DURATION_MS, durationMs)
            bundle
        } catch (t: Throwable) {
            val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            bundle.putInt(KEY_EXIT_CODE, -1)
            bundle.putString(KEY_STDOUT, "")
            bundle.putString(KEY_STDERR, t.message ?: t.javaClass.simpleName)
            bundle.putInt(KEY_UID, Process.myUid())
            bundle.putLong(KEY_DURATION_MS, durationMs)
            bundle
        }
    }

    companion object {
        const val KEY_EXIT_CODE = "exitCode"
        const val KEY_STDOUT = "stdout"
        const val KEY_STDERR = "stderr"
        const val KEY_UID = "uid"
        const val KEY_DURATION_MS = "durationMs"
        private const val COMMAND_TIMEOUT_SECONDS = 12L
    }
}
