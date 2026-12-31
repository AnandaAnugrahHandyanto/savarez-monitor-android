package me.anandaanugrah.monitor

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_HISTORY_POINTS = 30

data class DiskInfo(
    val mounted: Boolean = false,
    val percent: Double = 0.0,
    val usedGb: Double = 0.0,
    val totalGb: Double = 0.0
)

data class ServerMetrics(
    val activeHost: String = "",
    val connectionMode: String = "Offline",
    val hostname: String = "savarez-server",
    val cpuPercent: Double = 0.0,
    val ramPercent: Double = 0.0,
    val cpuTempC: Double? = null,
    val fanRpm: Int? = null,
    val diskRoot: DiskInfo = DiskInfo(),
    val diskBackup: DiskInfo = DiskInfo(),
    val osInfo: String = "-",
    val lastUpdated: String = "-",
    val error: String? = null
)

data class ServiceStatus(
    val name: String,
    val url: String,
    val up: Boolean,
    val latencyMs: Long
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

private suspend fun resolveHost(lanIp: String, tailscaleIp: String): Triple<String, String, JSONObject>? =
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

private suspend fun fetchMetricsOnly(
    activeIp: String,
    mode: String,
    hostname: String,
    osName: String
): ServerMetrics = withContext(Dispatchers.IO) {
    val base = "http://$activeIp:19999"

    var cpuPct = 0.0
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
                cpuPct = sum.coerceIn(0.0, 100.0)
            }
        }
    } catch (_: Exception) {}

    var ramPct = 0.0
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
                if (total > 0) ramPct = (used / total * 100.0).coerceIn(0.0, 100.0)
            }
        }
    } catch (_: Exception) {}

    val cpuTemp = fetchSingleValue(base, "sensors.temperature_coretemp-isa-0000_temp1_Package_id_0_input")
        ?: fetchSingleValue(base, "sensors.temperature_thinkpad-isa-0000_temp1_CPU_input")
    val fanRpm = fetchSingleValue(base, "sensors.fan_thinkpad-isa-0000_fan1_input")?.toInt()
    val diskRoot = fetchDiskInfo(base, "disk_space./")
    val diskBackup = fetchDiskInfo(base, "disk_space./mnt/backup")

    val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    ServerMetrics(
        activeHost = activeIp,
        connectionMode = mode,
        hostname = hostname,
        cpuPercent = cpuPct,
        ramPercent = ramPct,
        cpuTempC = cpuTemp,
        fanRpm = fanRpm,
        diskRoot = diskRoot,
        diskBackup = diskBackup,
        osInfo = osName,
        lastUpdated = timeText
    )
}

private suspend fun fetchServicesOnly(activeIp: String): List<ServiceStatus> =
    withContext(Dispatchers.IO) {
        val checks = listOf(
            "Immich" to "http://$activeIp:2283/api/server/ping",
            "Nextcloud" to "https://cloud.anandaanugrah.me/status.php",
            "Vaultwarden" to "https://vault.anandaanugrah.me",
            "Gitea" to "https://git.anandaanugrah.me",
            "Uptime Kuma" to "http://$activeIp:3005",
            "AdGuard Home" to "http://$activeIp:80"
        )
        checks.map { (name, url) ->
            val start = System.currentTimeMillis()
            val ok = try {
                val (code, _) = httpGet(url, timeoutMs = 2500)
                code in 200..399
            } catch (_: Exception) {
                false
            }
            ServiceStatus(name, url, ok, System.currentTimeMillis() - start)
        }
    }

private fun appendHistory(current: List<Float>, next: Float): List<Float> {
    val updated = current + next
    return if (updated.size > MAX_HISTORY_POINTS) updated.takeLast(MAX_HISTORY_POINTS) else updated
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavarezMonitorApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("savarez_monitor", Context.MODE_PRIVATE) }

    var lanIp by remember { mutableStateOf(prefs.getString("lan_ip", "192.168.1.5") ?: "192.168.1.5") }
    var tailscaleIp by remember { mutableStateOf(prefs.getString("ts_ip", "100.120.215.46") ?: "100.120.215.46") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }

    var metrics by remember { mutableStateOf(ServerMetrics()) }
    var services by remember { mutableStateOf<List<ServiceStatus>>(emptyList()) }
    var cpuHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var ramHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var tempHistory by remember { mutableStateOf<List<Float>>(emptyList()) }
    var fanHistory by remember { mutableStateOf<List<Float>>(emptyList()) }

    var isInitialLoading by remember { mutableStateOf(true) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    // Real-time metrics loop (silent updates every 1.5s, no jarring progress bar)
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
                val next = fetchMetricsOnly(activeIp, mode, hostname, osName)
                metrics = next
                cpuHistory = appendHistory(cpuHistory, next.cpuPercent.toFloat())
                ramHistory = appendHistory(ramHistory, next.ramPercent.toFloat())
                next.cpuTempC?.let { tempHistory = appendHistory(tempHistory, it.toFloat()) }
                next.fanRpm?.let { fanHistory = appendHistory(fanHistory, it.toFloat()) }
                isInitialLoading = false
            } catch (_: Exception) {
                activeIp = ""
            }
            delay(1500)
        }
    }

    // Separate slower loop for external/service health checks so they never stall live charts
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
                            color = if (metrics.connectionMode == "Offline") MaterialTheme.colorScheme.error else Color(0xFF10B981)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        isInitialLoading = true
                        refreshTrigger++
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                    label = { Text("Overview") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Dns, contentDescription = null) },
                    label = { Text("Services") }
                )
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

            if (selectedTab == 0) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    item {
                        SparklineMetricCard(
                            title = "CPU Usage",
                            valueText = "${"%.1f".format(metrics.cpuPercent)}%",
                            icon = Icons.Default.Memory,
                            history = cpuHistory,
                            minVal = 0f,
                            maxVal = 100f,
                            accentColor = MaterialTheme.colorScheme.primary
                        )
                    }
                    item {
                        SparklineMetricCard(
                            title = "RAM Usage",
                            valueText = "${"%.1f".format(metrics.ramPercent)}%",
                            icon = Icons.Default.Memory,
                            history = ramHistory,
                            minVal = 0f,
                            maxVal = 100f,
                            accentColor = Color(0xFF38BDF8)
                        )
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
                        DiskCard(
                            title = "OS Disk (/)",
                            disk = metrics.diskRoot
                        )
                    }
                    item {
                        DiskCard(
                            title = "Backup Disk (/mnt/backup)",
                            disk = metrics.diskBackup
                        )
                    }
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Host: ${metrics.hostname}", fontWeight = FontWeight.SemiBold)
                                Text("OS: ${metrics.osInfo}", style = MaterialTheme.typography.bodySmall)
                                Text("Update terakhir: ${metrics.lastUpdated}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(services) { svc ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(svc.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${svc.latencyMs} ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (svc.up) Icons.Default.CheckCircle else Icons.Default.CloudOff,
                                        contentDescription = null,
                                        tint = if (svc.up) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (svc.up) "UP" else "DOWN",
                                        fontWeight = FontWeight.Bold,
                                        color = if (svc.up) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        var tempLan by remember { mutableStateOf(lanIp) }
        var tempTs by remember { mutableStateOf(tailscaleIp) }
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
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    lanIp = tempLan.trim()
                    tailscaleIp = tempTs.trim()
                    prefs.edit()
                        .putString("lan_ip", lanIp)
                        .putString("ts_ip", tailscaleIp)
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
                    style = MaterialTheme.typography.titleMedium,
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
    accentColor: Color
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    disk: DiskInfo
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
                Text(
                    if (disk.mounted) "${"%.1f".format(disk.percent)}%" else "Unmounted",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (disk.mounted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
            }
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
            Text(
                text = if (disk.mounted) {
                    "${"%.1f".format(disk.usedGb)} GB / ${"%.1f".format(disk.totalGb)} GB"
                } else {
                    "Disk tidak terpasang atau belum terbaca Netdata"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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

        values.forEachIndexed { index, raw ->
            val x = (startIndex + index) * stepX
            val normalized = ((raw - minVal) / range).coerceIn(0f, 1f)
            val y = size.height - (normalized * (size.height - 6f)) - 3f
            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }

        val lastX = (startIndex + values.lastIndex) * stepX
        fillPath.lineTo(lastX, size.height)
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
