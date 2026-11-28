package com.shizu.power.shizuku

data class ShellResult(
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val uid: Int = -1,
    val durationMs: Long = 0L,
) {
    val isSuccess: Boolean get() = exitCode == 0
}

data class CommandLogEntry(
    val id: Long,
    val timestampMs: Long,
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val uid: Int,
    val durationMs: Long,
) {
    val isSuccess: Boolean get() = exitCode == 0
}

fun interface ShellExecutor {
    suspend fun run(command: String): ShellResult

    /** Executes a background/polling command without cluttering the user's shell console log. */
    suspend fun runQuiet(command: String): ShellResult = run(command)
}
