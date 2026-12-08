package com.alba.gateway.tools

import com.alba.gateway.ToolDescriptor
import com.alba.gateway.ToolResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The current date and time, from the device clock — the
 * simplest tool that must always tell the truth. Optional
 * argument: "zone" (an IANA zone id); defaults to the
 * device's zone. Clock and zone are injectable for tests.
 */
class TimeTool(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val defaultZone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val descriptor = ToolDescriptor(id = "device.time", displayName = "Date and time")

    fun run(arguments: Map<String, String>): ToolResult {
        val zone = arguments["zone"]?.takeIf { it.isNotBlank() }?.let { name ->
            try {
                ZoneId.of(name)
            } catch (e: Exception) {
                return ToolResult.Failure("unknown time zone: $name")
            }
        } ?: defaultZone()
        val formatter = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm", Locale.ENGLISH)
        val formatted = formatter.format(Instant.ofEpochMilli(clock()).atZone(zone))
        return ToolResult.Success("$formatted (${zone.id})")
    }
}
