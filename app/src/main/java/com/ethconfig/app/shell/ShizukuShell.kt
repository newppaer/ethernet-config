```kotlin
package com.ethconfig.app.shell

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.util.concurrent.Executors

object ShizukuShell {

    private const val TAG = "ShizukuShell"

    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (e: Exception) {
        false
    }

    fun hasPermission(): Boolean = try {
        isAvailable() && Shizuku.checkSelfPermission() == 0
    } catch (e: Exception) {
        false
    }

    fun requestPermission(requestCode: Int) {
        try {
            if (isAvailable() && !hasPermission()) {
                Shizuku.requestPermission(requestCode)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to request permission", e)
        }
    }

    suspend fun exec(command: String): ShellResult =
        withContext(Dispatchers.IO) {

            if (!isAvailable()) {
                return@withContext ShellResult(
                    false, "", "Shizuku is not running"
                )
            }

            if (!hasPermission()) {
                return@withContext ShellResult(
                    false, "", "Shizuku permission not granted"
                )
            }

            try {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )

                method.isAccessible = true

                val process = method.invoke(
                    null,
                    arrayOf("sh", "-c", command),
                    null,
                    null
                ) as ShizukuRemoteProcess

                val executor = Executors.newFixedThreadPool(2)

                try {
                    val stdoutFuture = executor.submit<String> {
                        process.inputStream.bufferedReader().use {
                            it.readText()
                        }
                    }

                    val stderrFuture = executor.submit<String> {
                        process.errorStream.bufferedReader().use {
                            it.readText()
                        }
                    }

                    val exitCode = process.waitFor()
                    val stdout = stdoutFuture.get().trim()
                    val stderr = stderrFuture.get().trim()

                    Log.d(TAG, "Exit code: $exitCode")

                    ShellResult(
                        success = exitCode == 0,
                        stdout = stdout,
                        stderr = if (exitCode == 0) "" else {
                            stderr.ifEmpty { "Exit code: $exitCode" }
                        }
                    )
                } finally {
                    executor.shutdownNow()
                }

            } catch (e: Exception) {
                Log.e(TAG, "Command execution failed", e)

                ShellResult(
                    false,
                    "",
                    e.message ?: "Unknown execution error"
                )
            }
        }

    data class ShellResult(
        val success: Boolean,
        val stdout: String,
        val stderr: String
    )
}
```