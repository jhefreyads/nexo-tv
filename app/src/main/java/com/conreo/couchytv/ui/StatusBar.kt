package com.conreo.couchytv.ui

import android.app.ActivityManager
import android.os.Build
import android.view.InputDevice
import android.net.TrafficStats
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.conreo.couchytv.R
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.conreo.couchytv.data.NetStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun StatusBar(
    net: NetStatus,
    time: String,
    date: String,
    showVpn: Boolean,
    glass: Boolean,
    onVpnClick: () -> Unit,
    onNetworkClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onSearchClick: () -> Unit,
) {
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val deviceStats by androidx.compose.runtime.produceState(DeviceStats()) {
        var previous = withContext(Dispatchers.IO) { readDeviceSample(appContext) }
        while (true) {
            delay(1_500L)
            val current = withContext(Dispatchers.IO) { readDeviceSample(appContext) }
            val cpu = if (current.cpuTotal > previous.cpuTotal) {
                (1f - (current.cpuIdle - previous.cpuIdle).toFloat() /
                    (current.cpuTotal - previous.cpuTotal).toFloat()).coerceIn(0f, 1f) * 100f
            } else 0f
            val rxDelta = (current.rxBytes - previous.rxBytes).coerceAtLeast(0L)
            val downloadKbps = rxDelta * 8f / 1_500f
            val memory = current.memoryUsed
            val next = DeviceStats(
                cpuPercent = cpu,
                memoryPercent = memory,
                downloadKbps = downloadKbps,
            )
            value = next
            previous = current
        }
    }
    val gamepads by androidx.compose.runtime.produceState(emptyList<GamepadStatus>()) {
        while (true) {
            value = withContext(Dispatchers.IO) { readGamepads() }
            delay(1_500L)
        }
    }
    // Optional glass panel behind the icon cluster — same look as the dock
    // panel, corners follow the roundness setting.
    val cluster = if (glass) {
        Modifier
            .clip(SmoothCornerShape(LocalCornerRadius.current))
            .background(Color(0xB3121418))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    } else Modifier
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      StatusIcon(
          icon = AppIcons.Search,
          active = true,
          contentDescription = "Pesquisar",
          onClick = onSearchClick,
      )
      Row(
        modifier = cluster,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Order: VPN · network · settings · date · clock (clock far right)
        MiniMetric("CPU", deviceStats.cpuPercent)
        MiniMetric("RAM", deviceStats.memoryPercent * 100f)
        MiniMetric("Download", deviceStats.downloadKbps, isSpeed = true)
        gamepads.forEach { gamepad ->
            GamepadMetric(gamepad)
        }
        if (showVpn) {
            StatusIcon(
                icon = AppIcons.Vpn,
                active = net.vpn,
                contentDescription = stringResource(R.string.cd_vpn),
                onClick = onVpnClick,
            )
        }
        StatusIcon(
            icon = when {
                net.ethernet -> AppIcons.Ethernet
                net.wifi -> AppIcons.Wifi
                else -> AppIcons.WifiOff
            },
            active = net.connected,
            contentDescription = stringResource(R.string.cd_network),
            onClick = onNetworkClick,
        )
        StatusIcon(
            icon = AppIcons.Gear,
            active = true,
            contentDescription = stringResource(R.string.cd_settings),
            onClick = onSettingsClick,
        )
        if (date.isNotEmpty()) {
            Text(
                text = date,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Text(
            // Tabular figures: digits keep a fixed width so the clock never jitters.
            text = time,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = Color.White,
            modifier = Modifier.padding(start = 10.dp),
        )
      }
    }
}

private data class DeviceStats(
    val cpuPercent: Float = 0f,
    val memoryPercent: Float = 0f,
    val downloadKbps: Float = 0f,
)

private data class GamepadStatus(
    val id: Int,
    val batteryPercent: Int?,
    val lightColor: Color,
)

private data class DeviceSample(
    val cpuTotal: Long,
    val cpuIdle: Long,
    val rxBytes: Long,
    val memoryUsed: Float,
)

private fun readDeviceSample(context: android.content.Context?): DeviceSample {
    val cpu = runCatching {
        File("/proc/stat").useLines { lines ->
            val parts = lines.first().trim().split(Regex("\\s+"))
            val values = parts.drop(1).map { it.toLongOrNull() ?: 0L }
            val idle = (values.getOrNull(3) ?: 0L) + (values.getOrNull(4) ?: 0L)
            values.sum() to idle
        }
    }.getOrDefault(0L to 0L)
    val memory = runCatching {
        val manager = context?.getSystemService(ActivityManager::class.java)
        ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
            .let { info ->
                if (info.totalMem > 0L) 1f - info.availMem.toFloat() / info.totalMem else 0f
            }
    }.getOrDefault(0f)
    return DeviceSample(cpu.first, cpu.second, TrafficStats.getTotalRxBytes().coerceAtLeast(0L), memory.coerceIn(0f, 1f))
}

private fun readGamepads(): List<GamepadStatus> {
    return InputDevice.getDeviceIds().toList().mapNotNull { id ->
        val device = InputDevice.getDevice(id) ?: return@mapNotNull null
        val sources = device.sources
        if (device.isVirtual ||
            device.controllerNumber <= 0 ||
            (sources and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) == 0
        ) return@mapNotNull null

        val battery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            device.batteryState.capacity
                .takeIf { it.isFinite() && it >= 0f }
                ?.times(100f)
                ?.roundToInt()
                ?.coerceIn(0, 100)
        } else null
        val color = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@runCatching Color.White
            val lights = device.lightsManager
            val light = lights.getLights().firstOrNull() ?: return@runCatching Color.White
            Color(lights.getLightState(light).color)
        }.getOrDefault(Color.White)
        GamepadStatus(id, battery, color)
    }
}

@Composable
private fun MiniMetric(
    label: String,
    value: Float,
    isSpeed: Boolean = false,
) {
    val text = if (isSpeed) {
        if (value >= 1_000f) String.format(Locale.US, "%.1fM", value / 1_000f) else "${value.toInt()}K"
    } else "${value.toInt()}%"
    Text(
        "$label $text",
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.82f),
        modifier = Modifier.padding(horizontal = 3.dp),
    )
}

@Composable
private fun GamepadMetric(gamepad: GamepadStatus) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(horizontal = 3.dp),
    ) {
        Icon(
            imageVector = AppIcons.Gamepad,
            contentDescription = "Controle ${gamepad.id}",
            tint = gamepad.lightColor,
            modifier = Modifier.size(18.dp),
        )
        gamepad.batteryPercent?.let { percent ->
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.82f),
            )
        }
    }
}

@Composable
private fun StatusIcon(
    icon: ImageVector,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.White.copy(alpha = 0.22f),
            contentColor = Color.White,
            focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.18f),
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = if (active) 0.95f else 0.35f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

