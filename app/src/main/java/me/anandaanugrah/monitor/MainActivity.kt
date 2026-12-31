package me.anandaanugrah.monitor

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ServerMetrics(
    val activeHost: String = "",
    val connectionMode: String = "Offline",
    val hostname: String = "savarez-server",
    val cpuPercent: Double = 0.0,
    val ramPercent: Double = 0.0,
    val diskRootPercent: Double = 0.0,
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

private suspend fun fetchMetrics(lanIp: String, tailscaleIp: String): Pair<ServerMetrics, List<ServiceStatus>> =
    withContext(Dispatchers.IO) {
        val candidates = listOf(lanIp to "LAN", tailscaleIp to "Tailscale")
        var activeIp = ""
        var mode = "Offline"
        var infoBody = ""

        for ((ip, label) in candidates) {
            if (ip.isBlank()) continue
            try {
                val (code, body) = httpGet("http://$ip:19999/api/v1/info", timeoutMs = 1500)
                if (code == 200 && body.isNotBlank()) {
                    activeIp = ip
                    mode = label
                    infoBody = body
                    break
                }
            } catch (_: Exception) {
                // try next candidate
            }
        }

        if (activeIp.isEmpty()) {
            return@withContext ServerMetrics(
                connectionMode = "Offline",
                error = "Tidak bisa menjangkau server lewat LAN ($lanIp) maupun Tailscale ($tailscaleIp)."
            ) to emptyList()
        }

        val info = try { JSONObject(infoBody) } catch (_: Exception) { JSONObject() }
        val hostname = info.optString("hostname", "savarez-server")
        val osName = info.optString("os_name", "Ubuntu")

        var cpuPct = 0.0
        try {
            val (c, b) = httpGet("http://$activeIp:19999/api/v1/data?chart=system.cpu&after=-5&points=1&format=json")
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
            val (c, b) = httpGet("http://$activeIp:19999/api/v1/data?chart=system.ram&after=-5&points=1&format=json")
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

        var diskPct = 0.0
        try {
            val (c, b) = httpGet("http://$activeIp:19999/api/v1/data?chart=disk_space./&after=-5&points=1&format=json")
            if (c == 200) {
                val root = JSONObject(b)
                val labels = root.optJSONArray("labels")
                val data = root.optJSONArray("data")
                if (labels != null && data != null && data.length() > 0) {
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
                    if (total > 0) diskPct = (used / total * 100.0).coerceIn(0.0, 100.0)
                }
            }
        } catch (_: Exception) {}

        val checks = listOf(
            "Immich" to "http://$activeIp:2283/api/server/ping",
            "Nextcloud" to "https://cloud.anandaanugrah.me/status.php",
            "Vaultwarden" to "https://vault.anandaanugrah.me",
            "Gitea" to "https://git.anandaanugrah.me",
            "Uptime Kuma" to "http://$activeIp:3005",
            "AdGuard Home" to "http://$activeIp:80"
        )

        val services = checks.map { (name, url) ->
            val start = System.currentTimeMillis()
            val ok = try {
                val (code, _) = httpGet(url, timeoutMs = 2500)
                code in 200..399
            } catch (_: Exception) {
                false
            }
            ServiceStatus(name, url, ok, System.currentTimeMillis() - start)
        }

        val timeText = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date())

        ServerMetrics(
            activeHost = activeIp,
            connectionMode = mode,
            hostname = hostname,
            cpuPercent = cpuPct,
            ramPercent = ramPct,
            diskRootPercent = diskPct,
            osInfo = osName,
            lastUpdated = timeText
        ) to services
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
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(lanIp, tailscaleIp, refreshTrigger) {
        while (true) {
            isRefreshing = true
            val (m, s) = fetchMetrics(lanIp, tailscaleIp)
            metrics = m
            services = s
            isRefreshing = false
            delay(8000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Savarez Monitor", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (metrics.connectionMode == "Offline") "Offline" else "${metrics.connectionMode} · ${metrics.activeHost}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (metrics.connectionMode == "Offline") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { refreshTrigger++ }) {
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
            if (isRefreshing) {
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
                        MetricCard("CPU Usage", metrics.cpuPercent, Icons.Default.Memory)
                    }
                    item {
                        MetricCard("RAM Usage", metrics.ramPercent, Icons.Default.Memory)
                    }
                    item {
                        MetricCard("OS Disk (/)", metrics.diskRootPercent, Icons.Default.Storage)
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
private fun MetricCard(
    title: String,
    percent: Double,
    icon: androidx.compose.ui.graphics.vector.ImageVector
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
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "${"%.1f".format(percent)}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            LinearProgressIndicator(
                progress = { (percent / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
        }
    }
}
