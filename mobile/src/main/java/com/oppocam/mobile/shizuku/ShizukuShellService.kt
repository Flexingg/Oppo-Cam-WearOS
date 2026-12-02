package com.oppocam.mobile.shizuku

import java.io.ByteArrayOutputStream
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku privileged process (shell UID 2000 / root).
 * Provides reliable camera launch, keyevent shutter, appops grants, and
 * zero-prompt screencap frames for Stock Oppo Camera live viewfinder.
 */
class ShizukuShellService : IShizukuShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun exec(command: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            process.waitFor()
            if (err.isNotBlank() && out.isBlank()) err else out
        } catch (t: Throwable) {
            "ERROR: ${t.message}"
        }
    }

    override fun captureScreenPng(): ByteArray {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("screencap", "-p"))
            val buffer = ByteArrayOutputStream(128 * 1024)
            process.inputStream.use { input ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    buffer.write(chunk, 0, read)
                }
            }
            process.waitFor()
            buffer.toByteArray()
        } catch (_: Throwable) {
            ByteArray(0)
        }
    }
}
