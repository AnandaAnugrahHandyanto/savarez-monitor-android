package me.anandaanugrah.monitor

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

private const val MAX_HISTORY_POINTS = 30

data class DiskInfo(
    val mounted: Boolean = false,
    val percent: Double = 0.0,
    val usedGb: Double = 0.0,
    val totalGb: Double = 0.0,
    val tempC: Double? = null
)

data class BatteryInfo(
    val capacityPercent: Int? = null,
    val powerWatts: Double? = null
)

data class DiskIoInfo(
    val readKb: Double = 0.0,
    val writeKb: Double = 0.0
)

data class ContainerStat(
    val name: String,
    val cpuPercent: Double,
    val memMb: Double
)

data class AdGuardStats(
    val dnsQueries: Long = 0L,
    val blockedFiltering: Long = 0L
)

data class ServerMetrics(
    val activeHost: String = "",
    val connectionMode: String = "Offline",
    val hostname: String = "savarez-server",
    val cpuPercent: Double = 0.0,
    val ramPercent: Double = 0.0,
    val ramAvailGb: Double = 0.0,
    val ramTotalGb: Double = 0.0,
    val cpuTempC: Double? = null,
    val fanRpm: Int? = null,
    val netDownKbps: Double = 0.0,
    val netUpKbps: Double = 0.0,
    val diskRoot: DiskInfo = DiskInfo(),
    val diskBackup: DiskInfo = DiskInfo(),
    val ioRoot: DiskIoInfo = DiskIoInfo(),
    val ioBackup: DiskIoInfo = DiskIoInfo(),
    val battery: BatteryInfo = BatteryInfo(),
    val load1: Double = 0.0,
    val load5: Double = 0.0,
    val load15: Double = 0.0,
    val uptimeSec: Long = 0L,
    val osInfo: String = "-",
    val lastUpdated: String = "-",
    val adguardStats: AdGuardStats? = null,
    val error: String? = null
)

data class ServiceStatus(
    val name: String,
    val url: String,
    val up: Boolean,
    val latencyMs: Long,
    val uptime24hPercent: Double? = null,
    val heartbeats: List<Int> = emptyList()
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                dynamicDarkColorScheme(context)
            } else {
                darkColorScheme(
                    primary = Color(0xFF10B981),
                    secondary = Color(0xFF34D399)
                )
            }
            MaterialTheme(colorScheme = colorScheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SavarezMonitorApp()
                }
            }
        }
    }
}

private fun httpGet(urlStr: String, timeoutMs: Int = 1800): Pair<Int, String> {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        requestMethod = "GET"
    }
    return try {
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        code to body
    } finally {
        conn.disconnect()
    }
}

private fun fetchSingleValue(baseUrl: String, chart: String): Double? {
    return try {
        val (c, b) = httpGet("$baseUrl/api/v1/data?chart=$chart&after=-5&points=1&format=json")
        if (c != 200) return null
        val data = JSONObject(b).optJSONArray("data") ?: return null
        if (data.length() == 0) return null
        val row = data.getJSONArray(0)
        if (row.length() < 2) null else row.optDouble(1, Double.NaN).takeIf { !it.isNaN() }
    } catch (_: Exception) {
        null
    }
}

private fun fetchPairValues(baseUrl: String, chart: String): Pair<Double, Double> {
    return try {
        val (c, b) = httpGet("$baseUrl/api/v1/data?chart=$chart&after=-5&points=1&format=json")
        if (c != 200) return 0.0 to 0.0
        val data = JSONObject(b).optJSONArray("data") ?: return 0.0 to 0.0
        if (data.length() == 0) return 0.0 to 0.0
        val row = data.getJSONArray(0)
        val a = if (row.length() > 1) abs(row.optDouble(1, 0.0)) else 0.0
        val d = if (row.length() > 2) abs(row.optDouble(2, 0.0)) else 0.0
        a to d
    } catch (_: Exception) {
        0.0 to 0.0
    }
}

private fun fetchDiskInfo(baseUrl: String, chart: String): DiskInfo {
    return try {
        val (c, b) = httpGet("$baseUrl/api/v1/data?chart=$chart&after=-5&points=1&format=json")
        if (c != 200) return DiskInfo(mounted = false)
        val root = JSONObject(b)
        val labels = root.optJSONArray("labels") ?: return DiskInfo(mounted = false)
        val data = root.optJSONArray("data") ?: return DiskInfo(mounted = false)
        if (data.length() == 0) return DiskInfo(mounted = false)
        val row = data.getJSONArray(0)
        var avail = 0.0
        var used = 0.0
        for (i in 1 until labels.length()) {
            val v = row.optDouble(i, 0.0)
            when (labels.getString(i)) {
                "avail" -> avail = v
                "used" -> used = v
            }
        }
        val total = avail + used
        if (total <= 0.0) DiskInfo(mounted = false)
        else DiskInfo(
            mounted = true,
            percent = (used / total * 100.0).coerceIn(0.0, 100.0),
            usedGb = used,
            totalGb = total
        )
    } catch (_: Exception) {
        DiskInfo(mounted = false)
    }
}

internal suspend fun resolveHost(lanIp: String, tailscaleIp: String): Triple<String, String, JSONObject>? =
    withContext(Dispatchers.IO) {
        val candidates = listOf(lanIp to "LAN", tailscaleIp to "Tailscale")
        for ((ip, label) in candidates) {
            if (ip.isBlank()) continue
            try {
                val (code, body) = httpGet("http://$ip:19999/api/v1/info", timeoutMs = 1500)
                if (code == 200 && body.isNotBlank()) {
                    val info = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                    return@withContext Triple(ip, label, info)
                }
            } catch (_: Exception) {
                // try next candidate
            }
        }
        null
    }

private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

internal suspend fun fetchMetricsOnly(
    activeIp: String,
    mode: String,
    hostname: String,
    osName: String,
    prev: ServerMetrics
): ServerMetrics = withContext(Dispatchers.IO) {
    val base = "http://$activeIp:19999"

    var cpuPct = prev.cpuPercent
    try {
        val (c, b) = httpGet("$base/api/v1/data?chart=system.cpu&after=-5&points=1&format=json")
        if (c == 200) {
            val data = JSONObject(b).optJSONArray("data")
            if (data != null && data.length() > 0) {
                val row = data.getJSONArray(0)
                var sum = 0.0
                for (i in 1 until row.length()) {
                    sum += row.optDouble(i, 0.0)
                }
                if (sum > 0.0 || prev.cpuPercent == 0.0) {
                    cpuPct = sum.coerceIn(0.0, 100.0)
                }
            }
        }
    } catch (_: Exception) {}

    var ramPct = prev.ramPercent
    var ramAvailGb = prev.ramAvailGb
    var ramTotalGb = prev.ramTotalGb
    try {
        val (c, b) = httpGet("$base/api/v1/data?chart=system.ram&after=-5&points=1&format=json")
        if (c == 200) {
            val root = JSONObject(b)
            val labels = root.optJSONArray("labels")
            val data = root.optJSONArray("data")
            if (labels != null && data != null && data.length() > 0) {
                val row = data.getJSONArray(0)
                var free = 0.0
                var used = 0.0
                var cached = 0.0
                var buffers = 0.0
                for (i in 1 until labels.length()) {
                    val v = row.optDouble(i, 0.0)
                    when (labels.getString(i)) {
                        "free" -> free = v
                        "used" -> used = v
                        "cached" -> cached = v
                        "buffers" -> buffers = v
                    }
                }
                val total = free + used + cached + buffers
                if (total > 0) {
                    ramPct = (used / total * 100.0).coerceIn(0.0, 100.0)
                    ramAvailGb = (free + cached + buffers) / 1024.0
                    ramTotalGb = total / 1024.0
                }
            }
        }
    } catch (_: Exception) {}

    val cpuTemp = fetchSingleValue(base, "sensors.temperature_coretemp-isa-0000_temp1_Package_id_0_input")
        ?: fetchSingleValue(base, "sensors.temperature_thinkpad-isa-0000_temp1_CPU_input")
    val fanRpm = fetchSingleValue(base, "sensors.fan_thinkpad-isa-0000_fan1_input")?.toInt()
    val (netDown, netUp) = fetchPairValues(base, "net.enp0s25")
    val (sdaRead, sdaWrite) = fetchPairValues(base, "disk.sda")
    val (sdbRead, sdbWrite) = fetchPairValues(base, "disk.sdb")
    val sdaTemp = fetchSingleValue(base, "smartctl.device_sda_type_sat_temperature")
    val sdbTemp = fetchSingleValue(base, "smartctl.device_sdb_type_sat_temperature")
    val diskRoot = fetchDiskInfo(base, "disk_space./").copy(tempC = sdaTemp)
    val diskBackup = fetchDiskInfo(base, "disk_space./mnt/backup").copy(tempC = sdbTemp)
    val batCap = fetchSingleValue(base, "powersupply_capacity.BAT1")?.toInt()
    val batPower = fetchSingleValue(base, "powersupply_power.BAT1")
    val uptimeSec = fetchSingleValue(base, "system.uptime")?.toLong() ?: 0L

    var l1 = 0.0
    var l5 = 0.0
    var l15 = 0.0
    try {
        val (c, b) = httpGet("$base/api/v1/data?chart=system.load&after=-5&points=1&format=json")
        if (c == 200) {
            val data = JSONObject(b).optJSONArray("data")
            if (data != null && data.length() > 0) {
                val row = data.getJSONArray(0)
                l1 = row.optDouble(1, 0.0)
                l5 = row.optDouble(2, 0.0)
                l15 = row.optDouble(3, 0.0)
            }
        }
    } catch (_: Exception) {}

    var adguardStats: AdGuardStats? = prev.adguardStats
    try {
        val (c, b) = httpGet("http://$activeIp:80/control/stats", timeoutMs = 1500)
        if (c == 200) {
            val obj = JSONObject(b)
            adguardStats = AdGuardStats(
                dnsQueries = obj.optLong("num_dns_queries", 0L),
                blockedFiltering = obj.optLong("num_blocked_filtering", 0L)
            )
        }
    } catch (_: Exception) {}

    val timeText = TIME_FORMAT.format(Date())

    ServerMetrics(
        activeHost = activeIp,
        connectionMode = mode,
        hostname = hostname,
        cpuPercent = cpuPct,
        ramPercent = ramPct,
        ramAvailGb = ramAvailGb,
        ramTotalGb = ramTotalGb,
        cpuTempC = cpuTemp,
        fanRpm = fanRpm,
        netDownKbps = netDown,
        netUpKbps = netUp,
        diskRoot = diskRoot,
        diskBackup = diskBackup,
        ioRoot = DiskIoInfo(sdaRead, sdaWrite),
        ioBackup = DiskIoInfo(sdbRead, sdbWrite),
        battery = BatteryInfo(capacityPercent = batCap, powerWatts = batPower),
        load1 = l1,
        load5 = l5,
        load15 = l15,
        uptimeSec = uptimeSec,
        osInfo = osName,
        lastUpdated = timeText,
        adguardStats = adguardStats
    )
}

private suspend fun fetchContainersOnly(activeIp: String): List<ContainerStat> =
    withContext(Dispatchers.IO) {
        val base = "http://$activeIp:19999"
        val names = mutableListOf<String>()
        try {
            val (c, b) = httpGet("$base/api/v1/charts", timeoutMs = 2500)
            if (c == 200) {
                val charts = JSONObject(b).optJSONObject("charts") ?: return@withContext emptyList()
                val keys = charts.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.startsWith("cgroup_") && k.endsWith(".cpu") &&
                        !k.contains("system_slice") && !k.contains("user_slice")
                    ) {
                        names.add(k.removePrefix("cgroup_").removeSuffix(".cpu"))
                    }
                }
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        }

        names.sorted().map { name ->
            var cpu = 0.0
            try {
                val (c, b) = httpGet("$base/api/v1/data?chart=cgroup_$name.cpu&after=-5&points=1&format=json")
                if (c == 200) {
                    val data = JSONObject(b).optJSONArray("data")
                    if (data != null && data.length() > 0) {
                        val row = data.getJSONArray(0)
                        for (i in 1 until row.length()) cpu += row.optDouble(i, 0.0)
                    }
                }
            } catch (_: Exception) {}

            val memMb = fetchSingleValue(base, "cgroup_$name.mem_usage") ?: 0.0
            ContainerStat(name = name, cpuPercent = cpu.coerceAtLeast(0.0), memMb = memMb.coerceAtLeast(0.0))
        }.sortedByDescending { it.cpuPercent }
    }

private suspend fun pingSingleService(name: String, url: String): ServiceStatus =
    withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val ok = try {
            val (code, _) = httpGet(url, timeoutMs = 2500)
            code in 200..399
        } catch (_: Exception) {
            false
        }
        ServiceStatus(name, url, ok, System.currentTimeMillis() - start)
    }

private const val KUMA_STATUS_SLUG = "savarez-kuma"

private suspend fun fetchServicesOnly(activeIp: String): List<ServiceStatus> =
    withContext(Dispatchers.IO) {
        val kumaBase = "http://$activeIp:3005"
        try {
            val (c1, b1) = httpGet("$kumaBase/api/status-page/$KUMA_STATUS_SLUG", timeoutMs = 2500)
            val (c2, b2) = httpGet("$kumaBase/api/status-page/heartbeat/$KUMA_STATUS_SLUG", timeoutMs = 2500)
            if (c1 == 200 && c2 == 200) {
                val page = JSONObject(b1)
                val hb = JSONObject(b2)
                val groups = page.optJSONArray("publicGroupList")
                val heartbeatList = hb.optJSONObject("heartbeatList")
                val uptimeList = hb.optJSONObject("uptimeList")
                val result = mutableListOf<ServiceStatus>()
                if (groups != null) {
                    for (g in 0 until groups.length()) {
                        val monitors = groups.getJSONObject(g).optJSONArray("monitorList") ?: continue
                        for (m in 0 until monitors.length()) {
                            val mon = monitors.getJSONObject(m)
                            val id = mon.optInt("id", -1).toString()
                            val name = mon.optString("name", "Service $id")
                            val url = mon.optString("url", "")
                            val beats = heartbeatList?.optJSONArray(id)
                            var up = false
                            var pingMs = 0L
                            val recentStatuses = mutableListOf<Int>()
                            if (beats != null && beats.length() > 0) {
                                val startIdx = (beats.length() - 8).coerceAtLeast(0)
                                for (bi in startIdx until beats.length()) {
                                    recentStatuses.add(beats.getJSONObject(bi).optInt("status", 0))
                                }
                                val last = beats.getJSONObject(beats.length() - 1)
                                up = last.optInt("status", 0) == 1
                                pingMs = last.optLong("ping", 0L)
                            }
                            val uptime24 = uptimeList?.optDouble("${id}_24", Double.NaN)
                                ?.takeIf { !it.isNaN() }?.times(100.0)
                            result.add(
                                ServiceStatus(
                                    name = name,
                                    url = url,
                                    up = up,
                                    latencyMs = pingMs,
                                    uptime24hPercent = uptime24,
                                    heartbeats = recentStatuses
                                )
                            )
                        }
                    }
                }
                if (result.isNotEmpty()) return@withContext result
            }
        } catch (_: Exception) {
            // fallback to direct ping below
        }

        val checks = listOf(
            "Immich" to "http://$activeIp:2283/api/server/ping",
            "Nextcloud" to "https://cloud.anandaanugrah.me/status.php",
            "Vaultwarden" to "https://vault.anandaanugrah.me",
            "Gitea" to "https://git.anandaanugrah.me",
            "Uptime Kuma" to "http://$activeIp:3005",
            "AdGuard Home" to "http://$activeIp:80"
        )
        checks.map { (name, url) -> pingSingleService(name, url) }
    }

private fun appendHistory(current: List<Float>, next: Float): List<Float> {
    val updated = current + next
    return if (updated.size > MAX_HISTORY_POINTS) updated.takeLast(MAX_HISTORY_POINTS) else updated
}

private fun formatUptime(sec: Long): String {
    if (sec <= 0L) return "-"
    val days = sec / 86400
    val hours = (sec % 86400) / 3600
    val mins = (sec % 3600) / 60
    return if (days > 0) "${days}d ${hours}h ${mins}m" else "${hours}h ${mins}m"
}

private fun formatNetRate(kbps: Double): String {
    return if (kbps >= 1000.0) "${"%.2f".format(kbps / 1000.0)} Mbps"
    else "${"%.0f".format(kbps)} kbps"
}

private fun formatDiskRate(kb: Double): String {
    return if (kb >= 1024.0) "${"%.2f".format(kb / 1024.0)} MB/s"
    else "${"%.0f".format(kb)} KB/s"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavarezMonitorApp() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("savarez_monitor", Context.MODE_PRIVATE) }

    var lanIp by remember { mutableStateOf(prefs.getString("lan_ip", "192.168.1.5") ?: "192.168.1.5") }
    var tailscaleIp by remember { mutableStateOf(prefs.getString("ts_ip", "100.120.215.46") ?: "100.120.215.46") }
    var pollIntervalMs by remember { mutableLongStateOf(prefs.getLong("poll_interval_ms", 2500L)) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showAlertHistory by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var selectedContainer by remember { mutableStateOf<ContainerStat?>(null) }
    var updateInfoText by remember { mutableStateOf("Memeriksa versi terbaru...") }
    var updateDownloadUrl by remember { mutableStateOf<String?>(null) }
    var alertLog by remember { mutableStateOf<List<String>>(emptyList()) }
    var lastAlertKey by remember { mutableStateOf("") }
    var containerQuery by remember { mutableStateOf("") }
    var sortByRam by remember { mutableStateOf(false) }
    var serviceFilter by remember { mutableIntStateOf(0) } // 0=All, 1=UP, 2=DOWN

    var metrics by remember { mutableStateOf(ServerMetrics()) }
    var services by remember { mutableStateOf<List<ServiceStatus>>(emptyList()) }
    var containers by remember { mutableStateOf<List<ContainerStat>>(emptyList()) }

    var cpuHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var ramHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var tempHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var fanHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var netDownHistory by remember { mutableStateOf<List<Float>>(emptyList()) }

    var isInitialLoading by remember { mutableStateOf(true) }
    var isManualRefreshing by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    // Real-time metrics loop (silent updates every 1.5s)
    LaunchedEffect(lanIp, tailscaleIp, refreshTrigger) {
        if (metrics.activeHost.isEmpty()) isInitialLoading = true
        var activeIp = ""
        var mode = "Offline"
        var hostname = "savarez-server"
        var osName = "Ubuntu"

        while (true) {
            if (activeIp.isEmpty()) {
                val resolved = resolveHost(lanIp, tailscaleIp)
                if (resolved == null) {
                    metrics = metrics.copy(
                        connectionMode = "Offline",
                        error = "Tidak bisa menjangkau server lewat LAN ($lanIp) maupun Tailscale ($tailscaleIp)."
                    )
                    isInitialLoading = false
                    delay(4000)
                    continue
                }
                activeIp = resolved.first
                mode = resolved.second
                hostname = resolved.third.optString("hostname", "savarez-server")
                osName = resolved.third.optString("os_name", "Ubuntu")
            }

            try {
                val next = fetchMetricsOnly(activeIp, mode, hostname, osName, metrics)
                metrics = next
                cpuHistory = appendHistory(cpuHistory, next.cpuPercent.toFloat())
                ramHistory = appendHistory(ramHistory, next.ramPercent.toFloat())
                next.cpuTempC?.let { tempHistory = appendHistory(tempHistory, it.toFloat()) }
                next.fanRpm?.let { fanHistory = appendHistory(fanHistory, it.toFloat()) }
                netDownHistory = appendHistory(netDownHistory, next.netDownKbps.toFloat())
                isInitialLoading = false
            } catch (_: Exception) {
                activeIp = ""
            }
            delay(pollIntervalMs)
        }
    }

    // Separate slower loop for Docker containers (every 5s)
    LaunchedEffect(metrics.activeHost, refreshTrigger) {
        val host = metrics.activeHost
        if (host.isBlank()) return@LaunchedEffect
        while (true) {
            containers = fetchContainersOnly(host)
            delay(5000)
        }
    }

    // Separate slower loop for external/service health checks (every 15s)
    LaunchedEffect(metrics.activeHost, refreshTrigger) {
        val host = metrics.activeHost
        if (host.isBlank()) return@LaunchedEffect
        while (true) {
            services = fetchServicesOnly(host)
            delay(15000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Savarez Monitor", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (metrics.connectionMode == "Offline") "Offline" else "${metrics.connectionMode} · ${metrics.activeHost} · LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = when (metrics.connectionMode) {
                                "LAN" -> Color(0xFF10B981)
                                "Tailscale" -> Color(0xFF38BDF8)
                                else -> MaterialTheme.colorScheme.error
                            }
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isInitialLoading = true
                        refreshTrigger++
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showSettings = true
                    }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(12.dp, RoundedCornerShape(28.dp))
                        .clip(RoundedCornerShape(28.dp))
                ) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = {
                            if (selectedTab != 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedTab = 0
                        },
                        icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                        label = { Text("Overview") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            if (selectedTab != 1) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedTab = 1
                        },
                        icon = { Icon(Icons.Default.ViewInAr, contentDescription = null) },
                        label = { Text("Containers") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = {
                            if (selectedTab != 2) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedTab = 2
                        },
                        icon = { Icon(Icons.Default.Dns, contentDescription = null) },
                        label = { Text("Services") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (isInitialLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }

            if (metrics.error != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CloudOff, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text(metrics.error ?: "", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            val warnings = remember(metrics, services) {
                buildList {
                    metrics.cpuTempC?.let { if (it > 75.0) add("Suhu CPU tinggi (${"%.0f".format(it)}°C)") }
                    if (metrics.diskRoot.mounted && metrics.diskRoot.percent > 85.0) {
                        add("OS Disk (/) hampir penuh (${"%.1f".format(metrics.diskRoot.percent)}%)")
                    }
                    if (metrics.diskBackup.mounted && metrics.diskBackup.percent > 85.0) {
                        add("Backup Disk hampir penuh (${"%.1f".format(metrics.diskBackup.percent)}%)")
                    }
                    metrics.diskRoot.tempC?.let { if (it > 55.0) add("Suhu OS SSD tinggi (${"%.0f".format(it)}°C)") }
                    metrics.diskBackup.tempC?.let { if (it > 55.0) add("Suhu Backup SSD tinggi (${"%.0f".format(it)}°C)") }
                    metrics.battery.capacityPercent?.let { cap ->
                        val pwr = metrics.battery.powerWatts ?: 0.0
                        if (cap < 25 && pwr > 0.5) add("Baterai server rendah ($cap%)")
                    }
                    val downCount = services.count { !it.up }
                    if (downCount > 0) add("$downCount service sedang DOWN")
                }
            }
            if (warnings.isNotEmpty()) {
                val alertKey = warnings.joinToString(" · ")
                LaunchedEffect(alertKey) {
                    if (alertKey != lastAlertKey) {
                        lastAlertKey = alertKey
                        val entry = "[${TIME_FORMAT.format(Date())}] $alertKey"
                        alertLog = (listOf(entry) + alertLog).take(30)
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.18f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showAlertHistory = true
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(warnings.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Color(0xFFFDE68A))
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = isManualRefreshing,
                onRefresh = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    isManualRefreshing = true
                    refreshTrigger++
                    scope.launch {
                        delay(700)
                        isManualRefreshing = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
            when (selectedTab) {
                0 -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CompactSensorCard(
                                modifier = Modifier.weight(1f),
                                title = "CPU",
                                valueText = "${"%.1f".format(metrics.cpuPercent)}%",
                                subtitleText = "Load ${"%.2f".format(metrics.load1)}",
                                icon = Icons.Default.Memory,
                                history = cpuHistory,
                                minVal = 0f,
                                maxVal = 100f,
                                accentColor = MaterialTheme.colorScheme.primary
                            )
                            CompactSensorCard(
                                modifier = Modifier.weight(1f),
                                title = "RAM",
                                valueText = "${"%.1f".format(metrics.ramPercent)}%",
                                subtitleText = if (metrics.ramTotalGb > 0) "${"%.1f".format(metrics.ramAvailGb)} GB free" else null,
                                icon = Icons.Default.Memory,
                                history = ramHistory,
                                minVal = 0f,
                                maxVal = 100f,
                                accentColor = Color(0xFF38BDF8)
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val tempColor = when {
                                (metrics.cpuTempC ?: 0.0) >= 80.0 -> Color(0xFFEF4444)
                                (metrics.cpuTempC ?: 0.0) >= 65.0 -> Color(0xFFF59E0B)
                                else -> Color(0xFF10B981)
                            }
                            CompactSensorCard(
                                modifier = Modifier.weight(1f),
                                title = "CPU Temp",
                                valueText = metrics.cpuTempC?.let { "${"%.0f".format(it)}°C" } ?: "-",
                                icon = Icons.Default.Thermostat,
                                history = tempHistory,
                                minVal = 30f,
                                maxVal = 100f,
                                accentColor = tempColor
                            )
                            CompactSensorCard(
                                modifier = Modifier.weight(1f),
                                title = "Fan Speed",
                                valueText = metrics.fanRpm?.let { "$it RPM" } ?: "-",
                                icon = Icons.Default.Air,
                                history = fanHistory,
                                minVal = 0f,
                                maxVal = 6500f,
                                accentColor = Color(0xFFA78BFA)
                            )
                        }
                    }
                    item {
                        val maxNet = (netDownHistory.maxOrNull() ?: 1000f).coerceAtLeast(1000f)
                        SparklineMetricCard(
                            title = "Network (enp0s25)",
                            valueText = "↓ ${formatNetRate(metrics.netDownKbps)}  ↑ ${formatNetRate(metrics.netUpKbps)}",
                            icon = Icons.Default.SwapVert,
                            history = netDownHistory,
                            minVal = 0f,
                            maxVal = maxNet,
                            accentColor = Color(0xFF22D3EE)
                        )
                    }
                    metrics.battery.capacityPercent?.let { batPct ->
                        item {
                            val pwr = metrics.battery.powerWatts ?: 0.0
                            val statusText = when {
                                batPct >= 99 && pwr < 0.5 -> "Full · AC"
                                pwr < 0.5 -> "AC Connected"
                                else -> "Discharging · ${"%.1f".format(pwr)} W"
                            }
                            val batColor = when {
                                batPct < 25 -> Color(0xFFEF4444)
                                batPct < 50 -> Color(0xFFF59E0B)
                                else -> Color(0xFF10B981)
                            }
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                if (pwr < 0.5) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                                contentDescription = null,
                                                tint = batColor
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text("Baterai Server (BAT1)", fontWeight = FontWeight.SemiBold)
                                                Text(statusText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        Text(
                                            "$batPct%",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = batColor
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (batPct / 100f).coerceIn(0f, 1f) },
                                        color = batColor,
                                        modifier = Modifier.fillMaxWidth().height(6.dp)
                                    )
                                }
                            }
                        }
                    }
                    metrics.adguardStats?.let { ag ->
                        item {
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Security, contentDescription = null, tint = Color(0xFF10B981))
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text("AdGuard Home", fontWeight = FontWeight.SemiBold)
                                            Text("DNS Filtering Stats", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("${ag.dnsQueries} queries", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                        Text("${ag.blockedFiltering} blocked", style = MaterialTheme.typography.labelSmall, color = Color(0xFFEF4444))
                                    }
                                }
                            }
                        }
                    }
                    item {
                        DiskCard(
                            title = "OS Disk (/)",
                            disk = metrics.diskRoot,
                            io = metrics.ioRoot
                        )
                    }
                    item {
                        DiskCard(
                            title = "Backup Disk (/mnt/backup)",
                            disk = metrics.diskBackup,
                            io = metrics.ioBackup
                        )
                    }
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Host: ${metrics.hostname}", fontWeight = FontWeight.SemiBold)
                                    if (metrics.activeHost.isNotBlank()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    cm.setPrimaryClip(ClipData.newPlainText("host_ip", metrics.activeHost))
                                                    Toast.makeText(context, "IP tersalin: ${metrics.activeHost}", Toast.LENGTH_SHORT).show()
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text("Salin IP", style = MaterialTheme.typography.labelMedium)
                                            }
                                            FilledTonalButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                try {
                                                    val launchIntent = context.packageManager.getLaunchIntentForPackage("com.server.auditor.ssh.client")
                                                    if (launchIntent != null) {
                                                        context.startActivity(launchIntent)
                                                    } else {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse("ssh://savarez@${metrics.activeHost}"))
                                                        )
                                                    }
                                                } catch (_: Exception) {}
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("SSH", style = MaterialTheme.typography.labelMedium)
                                        }
                                        }
                                    }
                                }
                                Text("Uptime: ${formatUptime(metrics.uptimeSec)}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "Load Avg: ${"%.2f".format(metrics.load1)} · ${"%.2f".format(metrics.load5)} · ${"%.2f".format(metrics.load15)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text("OS: ${metrics.osInfo}", style = MaterialTheme.typography.bodySmall)
                                Text("Update terakhir: ${metrics.lastUpdated}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                1 -> {
                    val containerList = remember(containers, containerQuery, sortByRam) {
                        containers
                            .filter { it.name.contains(containerQuery.trim(), ignoreCase = true) }
                            .let { list -> if (sortByRam) list.sortedByDescending { it.memMb } else list.sortedByDescending { it.cpuPercent } }
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                    if (containers.isEmpty()) {
                        item {
                            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Memuat daftar container Docker dari Netdata...",
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    } else {
                        item {
                            val totalCpu = containers.sumOf { it.cpuPercent }
                            val totalMemMb = containers.sumOf { it.memMb }
                            Card(
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("${containers.size} Container Aktif", fontWeight = FontWeight.Bold)
                                        Text(
                                            "Docker via Netdata",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "CPU ${"%.1f".format(totalCpu)}%",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "RAM ${"%.0f".format(totalMemMb)} MB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = containerQuery,
                                    onValueChange = { containerQuery = it },
                                    placeholder = { Text("Cari container...", style = MaterialTheme.typography.labelMedium) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = !sortByRam,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        sortByRam = false
                                    },
                                    label = { Text("CPU") }
                                )
                                FilterChip(
                                    selected = sortByRam,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        sortByRam = true
                                    },
                                    label = { Text("RAM") }
                                )
                            }
                        }
                        items(containerList, key = { it.name }) { ct ->
                            val cpuColor = when {
                                ct.cpuPercent >= 50.0 -> Color(0xFFF59E0B)
                                ct.cpuPercent >= 15.0 -> MaterialTheme.colorScheme.primary
                                else -> Color(0xFF10B981)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedContainer = ct
                                    }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Canvas(modifier = Modifier.size(8.dp)) {
                                        drawCircle(color = cpuColor)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            ct.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                        Text(
                                            "RAM ${"%.0f".format(ct.memMb)} MB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    "${"%.1f".format(ct.cpuPercent)}%",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = cpuColor
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                }
                }

                2 -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = serviceFilter == 0,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    serviceFilter = 0
                                },
                                label = { Text("Semua (${services.size})") }
                            )
                            FilterChip(
                                selected = serviceFilter == 1,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    serviceFilter = 1
                                },
                                label = { Text("UP (${services.count { it.up }})") }
                            )
                            FilterChip(
                                selected = serviceFilter == 2,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    serviceFilter = 2
                                },
                                label = { Text("DOWN (${services.count { !it.up }})") }
                            )
                        }
                    }
                    val filteredServices = when (serviceFilter) {
                        1 -> services.filter { it.up }
                        2 -> services.filter { !it.up }
                        else -> services
                    }
                    val serviceRows = filteredServices.chunked(2)
                    items(serviceRows, key = { row -> row.joinToString(",") { it.name } }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { svc ->
                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val openUrl = if (svc.url.endsWith("/api/server/ping")) {
                                                svc.url.removeSuffix("/api/server/ping")
                                            } else svc.url
                                            if (openUrl.startsWith("http://") || openUrl.startsWith("https://")) {
                                                try {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(openUrl)))
                                                } catch (_: Exception) {}
                                            }
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (svc.up) Color(0xFF10B981).copy(alpha = 0.16f) else MaterialTheme.colorScheme.errorContainer
                                            ) {
                                                Text(
                                                    if (svc.up) "UP" else "DOWN",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (svc.up) Color(0xFF10B981) else MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    scope.launch {
                                                        val updated = pingSingleService(svc.name, svc.url)
                                                        services = services.map {
                                                            if (it.name == svc.name) updated.copy(
                                                                uptime24hPercent = it.uptime24hPercent,
                                                                heartbeats = it.heartbeats
                                                            ) else it
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Refresh,
                                                    contentDescription = "Ping ulang",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            svc.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                        val uptimeText = svc.uptime24hPercent?.let { " · ${"%.1f".format(it)}%" } ?: ""
                                        Text(
                                            "${svc.latencyMs} ms$uptimeText",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                        if (svc.heartbeats.isNotEmpty()) {
                                            HeartbeatBar(
                                                heartbeats = svc.heartbeats,
                                                modifier = Modifier.fillMaxWidth().height(5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (row.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            }
        }
    }

    selectedContainer?.let { ct ->
        val loadLabel = when {
            ct.cpuPercent >= 50.0 -> "Tinggi"
            ct.cpuPercent >= 15.0 -> "Sedang"
            else -> "Ringan"
        }
        AlertDialog(
            onDismissRequest = { selectedContainer = null },
            title = { Text(ct.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("CPU Usage: ${"%.1f".format(ct.cpuPercent)}% ($loadLabel)", style = MaterialTheme.typography.bodyMedium)
                    Text("Memory: ${"%.0f".format(ct.memMb)} MB", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("container", ct.name))
                    Toast.makeText(context, "Disalin: ${ct.name}", Toast.LENGTH_SHORT).show()
                    selectedContainer = null
                }) {
                    Text("Salin Nama")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedContainer = null }) { Text("Tutup") }
            }
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text("Update Savarez Monitor") },
            text = {
                Text(
                    renderSimpleMarkdown(updateInfoText),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                val dl = updateDownloadUrl
                if (dl != null) {
                    TextButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        try {
                            val req = DownloadManager.Request(Uri.parse(dl))
                                .setTitle("Savarez Monitor APK")
                                .setDescription("Mengunduh versi terbaru...")
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "savarez-monitor-latest.apk")
                            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                            dm.enqueue(req)
                        } catch (_: Exception) {}
                        showUpdateDialog = false
                    }) {
                        Text("Download APK")
                    }
                } else {
                    TextButton(onClick = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/AnandaAnugrahHandyanto/savarez-monitor-android/releases"))
                            )
                        } catch (_: Exception) {}
                        showUpdateDialog = false
                    }) {
                        Text("Buka Releases")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) { Text("Tutup") }
            }
        )
    }

    if (showAlertHistory) {
        AlertDialog(
            onDismissRequest = { showAlertHistory = false },
            title = { Text("Riwayat Alert") },
            text = {
                if (alertLog.isEmpty()) {
                    Text("Belum ada alert tercatat.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        alertLog.take(10).forEach { entry ->
                            Text(entry, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAlertHistory = false }) { Text("Tutup") }
            },
            dismissButton = {
                if (alertLog.isNotEmpty()) {
                    TextButton(onClick = { alertLog = emptyList() }) { Text("Hapus") }
                }
            }
        )
    }

    if (showSettings) {
        var tempLan by remember { mutableStateOf(lanIp) }
        var tempTs by remember { mutableStateOf(tailscaleIp) }
        var tempInterval by remember { mutableLongStateOf(pollIntervalMs) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Pengaturan Server") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = tempLan,
                        onValueChange = { tempLan = it },
                        label = { Text("IP LAN") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = tempTs,
                        onValueChange = { tempTs = it },
                        label = { Text("IP Tailscale") },
                        singleLine = true
                    )
                    Text("Interval Refresh", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1500L to "1.5s", 2500L to "2.5s", 5000L to "5s", 10000L to "10s").forEach { (ms, label) ->
                            FilterChip(
                                selected = tempInterval == ms,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    tempInterval = ms
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Savarez Monitor v3.5.0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showUpdateDialog = true
                            updateInfoText = "Memeriksa versi terbaru..."
                            updateDownloadUrl = null
                            scope.launch {
                                val (info, dlUrl) = withContext(Dispatchers.IO) {
                                    try {
                                        val (code, body) = httpGet("https://api.github.com/repos/AnandaAnugrahHandyanto/savarez-monitor-android/releases/latest", timeoutMs = 4000)
                                        if (code == 200) {
                                            val obj = JSONObject(body)
                                            val tag = obj.optString("tag_name", "latest")
                                            val notes = obj.optString("body", "Tidak ada changelog.").take(1200)
                                            val assets = obj.optJSONArray("assets")
                                            var apkUrl: String? = null
                                            if (assets != null && assets.length() > 0) {
                                                apkUrl = assets.getJSONObject(0).optString("browser_download_url", null)
                                            }
                                            "Versi terbaru: $tag\n\n$notes" to apkUrl
                                        } else {
                                            "Gagal membaca rilis otomatis (HTTP $code — repo mungkin private). Kamu bisa buka halaman rilis secara manual." to null
                                        }
                                    } catch (e: Exception) {
                                        "Gagal memeriksa update: ${e.message ?: "error jaringan"}" to null
                                    }
                                }
                                updateInfoText = info
                                updateDownloadUrl = dlUrl
                            }
                        }) {
                            Text("Cek Update APK", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lanIp = tempLan.trim()
                    tailscaleIp = tempTs.trim()
                    pollIntervalMs = tempInterval
                    prefs.edit()
                        .putString("lan_ip", lanIp)
                        .putString("ts_ip", tailscaleIp)
                        .putLong("poll_interval_ms", pollIntervalMs)
                        .apply()
                    showSettings = false
                    isInitialLoading = true
                    refreshTrigger++
                }) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun SparklineMetricCard(
    title: String,
    valueText: String,
    icon: ImageVector,
    history: List<Float>,
    minVal: Float,
    maxVal: Float,
    accentColor: Color
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = accentColor)
                    Spacer(Modifier.width(8.dp))
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    valueText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }
            SparklineChart(
                values = history,
                minVal = minVal,
                maxVal = maxVal,
                color = accentColor,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            )
            if (history.isNotEmpty()) {
                val minH = history.minOrNull() ?: 0f
                val maxH = history.maxOrNull() ?: 0f
                val avgH = history.average().toFloat()
                Text(
                    text = "Min ${"%.1f".format(minH)} · Avg ${"%.1f".format(avgH)} · Max ${"%.1f".format(maxH)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CompactSensorCard(
    modifier: Modifier = Modifier,
    title: String,
    valueText: String,
    icon: ImageVector,
    history: List<Float>,
    minVal: Float,
    maxVal: Float,
    accentColor: Color,
    subtitleText: String? = null
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            Text(
                valueText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
            if (subtitleText != null) {
                Text(
                    subtitleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SparklineChart(
                values = history,
                minVal = minVal,
                maxVal = maxVal,
                color = accentColor,
                modifier = Modifier.fillMaxWidth().height(34.dp)
            )
        }
    }
}

@Composable
private fun DiskCard(
    title: String,
    disk: DiskInfo,
    io: DiskIoInfo
) {
    val animatedProgress by animateFloatAsState(
        targetValue = if (disk.mounted) (disk.percent / 100.0).toFloat().coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 600),
        label = "diskProgress"
    )
    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Storage,
                        contentDescription = null,
                        tint = if (disk.mounted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    disk.tempC?.let { t ->
                        val tempColor = when {
                            t > 55.0 -> Color(0xFFEF4444)
                            t >= 45.0 -> Color(0xFFF59E0B)
                            else -> Color(0xFF10B981)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = tempColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                "${"%.0f".format(t)}°C",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = tempColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        if (disk.mounted) "${"%.1f".format(disk.percent)}%" else "Unmounted",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (disk.mounted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
            }
            WavyProgressBar(
                progress = animatedProgress,
                isActive = io.readKb > 1.0 || io.writeKb > 1.0,
                color = if (disk.mounted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().height(12.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (disk.mounted) {
                        "${"%.1f".format(disk.usedGb)} GB / ${"%.1f".format(disk.totalGb)} GB"
                    } else {
                        "Disk tidak terpasang"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val isReading = io.readKb > 1.0
                val isWriting = io.writeKb > 1.0
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isReading || isWriting) {
                        Canvas(modifier = Modifier.size(6.dp)) {
                            drawCircle(color = if (isWriting) Color(0xFFF59E0B) else Color(0xFF10B981))
                        }
                    }
                    Text(
                        text = "R: ${formatDiskRate(io.readKb)} · W: ${formatDiskRate(io.writeKb)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isWriting -> Color(0xFFF59E0B)
                            isReading -> Color(0xFF10B981)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun WavyProgressBar(
    progress: Float,
    isActive: Boolean,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val phase = if (isActive) {
        val infiniteTransition = rememberInfiniteTransition(label = "waveTransition")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wavePhase"
        )
        animated
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val centerY = size.height / 2f
        val strokeWidth = 4.dp.toPx()
        val endX = size.width * progress.coerceIn(0f, 1f)

        // Straight background track
        drawLine(
            color = trackColor,
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        // Animated flowing wavy active progress line
        if (endX > 1f) {
            val amplitude = (size.height * 0.28f).coerceAtLeast(2f)
            val wavelength = 24.dp.toPx()
            val path = Path()
            val step = 3f
            var x = 0f
            val firstY = centerY + sin(-phase) * amplitude
            path.moveTo(0f, firstY)
            while (x <= endX) {
                val y = centerY + sin((x / wavelength) * (2.0 * Math.PI) - phase).toFloat() * amplitude
                path.lineTo(x, y)
                x += step
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun HeartbeatBar(
    heartbeats: List<Int>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = heartbeats.size
        if (count == 0) return@Canvas
        val gap = 3.dp.toPx()
        val totalGap = gap * (count - 1)
        val barWidth = ((size.width - totalGap) / count).coerceAtLeast(1f)
        val radius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx())
        heartbeats.forEachIndexed { index, st ->
            val color = when (st) {
                1 -> Color(0xFF10B981)
                2 -> Color(0xFFF59E0B)
                else -> Color(0xFFEF4444)
            }
            val left = index * (barWidth + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(left, 0f),
                size = androidx.compose.ui.geometry.Size(barWidth, size.height),
                cornerRadius = radius
            )
        }
    }
}

private fun renderSimpleMarkdown(raw: String): AnnotatedString {
    return buildAnnotatedString {
        val lines = raw.split("\n")
        lines.forEachIndexed { idx, line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("## ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color(0xFF10B981))) {
                        append(trimmed.removePrefix("## "))
                    }
                }
                trimmed.startsWith("# ") -> {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(trimmed.removePrefix("# "))
                    }
                }
                trimmed.startsWith("- ") -> {
                    append("• ")
                    appendInlineMarkdown(trimmed.removePrefix("- "))
                }
                else -> appendInlineMarkdown(trimmed)
            }
            if (idx < lines.lastIndex) append("\n")
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String) {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = Color(0xFF93C5FD))) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('`')
                    i += 1
                }
            }
            else -> {
                append(text[i])
                i += 1
            }
        }
    }
}

@Composable
private fun SparklineChart(
    values: List<Float>,
    minVal: Float,
    maxVal: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (values.size < 2) {
            drawLine(
                color = color.copy(alpha = 0.25f),
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 2f
            )
            return@Canvas
        }

        val range = (maxVal - minVal).coerceAtLeast(1f)
        val stepX = size.width / (MAX_HISTORY_POINTS - 1).coerceAtLeast(1)
        val startIndex = MAX_HISTORY_POINTS - values.size

        val linePath = Path()
        val fillPath = Path()
        val points = values.mapIndexed { index, raw ->
            val x = (startIndex + index) * stepX
            val normalized = ((raw - minVal) / range).coerceIn(0f, 1f)
            val y = size.height - (normalized * (size.height - 6f)) - 3f
            Offset(x, y)
        }

        linePath.moveTo(points.first().x, points.first().y)
        fillPath.moveTo(points.first().x, size.height)
        fillPath.lineTo(points.first().x, points.first().y)

        for (i in 0 until points.lastIndex) {
            val p0 = points[i]
            val p1 = points[i + 1]
            val cx = (p0.x + p1.x) / 2f
            linePath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            fillPath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
        }

        fillPath.lineTo(points.last().x, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(color.copy(alpha = 0.28f), Color.Transparent)
            )
        )
        drawPath(
            path = linePath,
            color = color,
            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
