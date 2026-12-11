package com.alba.assistant.termux

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.alba.gateway.ToolResult
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Runs explicitly approved commands in Termux's background shell.
 *
 * Termux remains the execution environment. Results return through a
 * one-shot PendingIntent. Every invocation must pass ALBA's SENSITIVE
 * task approval gate before reaching this class.
 */
object TermuxCommandRunner {
    private const val TERMUX_PACKAGE = "com.termux"
    private const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"

    internal const val EXTRA_EXECUTION_ID = "com.alba.assistant.termux.EXECUTION_ID"
    internal const val EXTRA_RESULT_BUNDLE = "result"
    private const val MAX_COMMAND_LENGTH = 8_000
    private const val MAX_WORKDIR_LENGTH = 512
    private const val COMMAND_TIMEOUT_MS = 100_000L
    private const val OUTPUT_LIMIT = 12_000
    private const val PREFIX_PLACEHOLDER = "\$PREFIX"

    internal data class ExecutionResult(
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
        val internalError: Int,
        val errorMessage: String,
        val stdoutOriginalLength: Int,
        val stderrOriginalLength: Int,
    )

    private val nextId = AtomicInteger(10_000)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<ExecutionResult>>()

    internal fun deliver(executionId: Int, result: ExecutionResult) {
        pending.remove(executionId)?.complete(result)
    }

    /**
     * The command is a separate argv value, not part of the executable path.
     * A timeout wrapper bounds ordinary commands to 90 seconds.
     */
    suspend fun run(
        context: Context,
        rawCommand: String,
        rawWorkdir: String = "~/",
    ): ToolResult {
        val command = rawCommand.trim()
        val workdir = rawWorkdir.trim().ifBlank { "~/" }
        if (command.isEmpty()) return ToolResult.Failure("the Termux command is empty")
        if (command.length > MAX_COMMAND_LENGTH) {
            return ToolResult.Failure("the command exceeds the 8,000-character safety limit")
        }
        if (workdir.length > MAX_WORKDIR_LENGTH || workdir.contains('\u0000')) {
            return ToolResult.Failure("the Termux working directory is invalid")
        }

        val installed = try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (!installed) {
            return ToolResult.Failure(
                "Termux is not installed. Install the official Termux app before using terminal execution.",
            )
        }

        if (context.checkSelfPermission("com.termux.permission.RUN_COMMAND") !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return ToolResult.Failure(
                "ALBA does not have Termux command permission. Open Android Settings → Apps → ALBA → Permissions → Additional permissions, then allow “Run commands in Termux environment”.",
            )
        }

        val executionId = nextId.getAndIncrement()
        val completion = CompletableDeferred<ExecutionResult>()
        pending[executionId] = completion

        val callbackIntent = Intent(context, TermuxResultReceiver::class.java)
            .putExtra(EXTRA_EXECUTION_ID, executionId)
        val mutabilityFlag =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingFlags = PendingIntent.FLAG_ONE_SHOT or mutabilityFlag
        val callback = PendingIntent.getBroadcast(
            context,
            executionId,
            callbackIntent,
            pendingFlags,
        )

        val request = Intent().apply {
            setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            action = RUN_COMMAND_ACTION
            putExtra(EXTRA_COMMAND_PATH, "$PREFIX_PLACEHOLDER/bin/timeout")
            putExtra(
                EXTRA_ARGUMENTS,
                arrayOf(
                    "-k", "5s", "90s",
                    "$PREFIX_PLACEHOLDER/bin/bash", "-lc", command,
                ),
            )
            putExtra(EXTRA_WORKDIR, workdir)
            putExtra(EXTRA_BACKGROUND, true)
            putExtra(EXTRA_COMMAND_LABEL, "ALBA approved command")
            putExtra(
                EXTRA_COMMAND_DESCRIPTION,
                "A command explicitly approved by the user in ALBA. Runs in Termux background mode.",
            )
            putExtra(EXTRA_PENDING_INTENT, callback)
        }

        try {
            withContext(Dispatchers.IO) { context.startService(request) }
            val result = withTimeout(COMMAND_TIMEOUT_MS) { completion.await() }
            if (result.internalError != Activity.RESULT_OK) {
                return ToolResult.Failure(
                    result.errorMessage.ifBlank { "Termux could not start or finish the command" },
                )
            }

            val stdout = result.stdout.take(OUTPUT_LIMIT)
            val stderr = result.stderr.take(OUTPUT_LIMIT)
            val output = buildString {
                if (stdout.isNotBlank()) append("STDOUT:\n").append(stdout)
                if (result.stdoutOriginalLength > stdout.length) {
                    append("\n[stdout truncated: Termux reported ")
                        .append(result.stdoutOriginalLength)
                        .append(" original units]")
                }
                if (stderr.isNotBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append("STDERR:\n").append(stderr)
                }
                if (result.stderrOriginalLength > stderr.length) {
                    append("\n[stderr truncated: Termux reported ")
                        .append(result.stderrOriginalLength)
                        .append(" original units]")
                }
                if (isEmpty()) append("(no output)")
                append("\n\nExit code: ").append(result.exitCode)
            }
            // Keep stdout/stderr out of the conversation transcript.
            // The transcript receives only a stable sandbox reference;
            // the complete bounded output is stored in app-private files.
            val sandboxReference = withContext(Dispatchers.IO) {
                TermuxSandboxStore.save(context, output)
            }
            return if (result.exitCode == 0) {
                ToolResult.Success(sandboxReference)
            } else {
                ToolResult.Failure(sandboxReference)
            }
        } catch (_: TimeoutCancellationException) {
            return ToolResult.Failure(
                "Termux did not return a result within 100 seconds. The shell wrapper stops the command after 90 seconds.",
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: SecurityException) {
            return ToolResult.Failure(
                "Android blocked the Termux request. Confirm ALBA's Run commands in Termux permission and Termux's external-app policy.",
            )
        } catch (e: Exception) {
            return ToolResult.Failure(
                "Could not start a background Termux command: ${e.message ?: e.javaClass.simpleName}",
            )
        } finally {
            pending.remove(executionId)
            callback.cancel()
        }
    }
}

/** Receives Termux's one-shot result callback for a background command. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val executionId = intent.getIntExtra(TermuxCommandRunner.EXTRA_EXECUTION_ID, -1)
        if (executionId < 0) return
        val bundle: Bundle? = intent.getBundleExtra(TermuxCommandRunner.EXTRA_RESULT_BUNDLE)
        if (bundle == null) {
            TermuxCommandRunner.deliver(
                executionId,
                TermuxCommandRunner.ExecutionResult(
                    stdout = "",
                    stderr = "",
                    exitCode = -1,
                    internalError = Activity.RESULT_CANCELED,
                    errorMessage = "Termux returned no result bundle. Update Termux to version 0.109 or newer.",
                    stdoutOriginalLength = 0,
                    stderrOriginalLength = 0,
                ),
            )
            return
        }
        TermuxCommandRunner.deliver(
            executionId,
            TermuxCommandRunner.ExecutionResult(
                stdout = bundle.getString("stdout").orEmpty(),
                stderr = bundle.getString("stderr").orEmpty(),
                exitCode = bundle.getInt("exitCode", -1),
                internalError = bundle.getInt("err", Activity.RESULT_CANCELED),
                errorMessage = bundle.getString("errmsg").orEmpty(),
                stdoutOriginalLength = bundle.getInt("stdout_original_length", bundle.getString("stdout").orEmpty().length),
                stderrOriginalLength = bundle.getInt("stderr_original_length", bundle.getString("stderr").orEmpty().length),
            ),
        )
    }
}
