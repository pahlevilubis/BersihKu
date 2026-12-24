package com.bersihku.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.LaptopWindows
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bersihku.app.backup.BackupItem
import com.bersihku.app.backup.BackupManager
import com.bersihku.app.backup.BackupManager.Phase
import com.bersihku.app.backup.MediaGroup
import com.bersihku.app.data.FileType
import com.bersihku.app.data.Keys
import com.bersihku.app.data.ScannedFile
import com.bersihku.app.data.formatCount
import com.bersihku.app.data.formatSize

private fun groupIcon(g: MediaGroup): ImageVector = when (g) {
    MediaGroup.KAMERA -> Icons.Filled.PhotoCamera
    MediaGroup.EDIT -> Icons.Filled.AutoFixHigh
    MediaGroup.SCREENSHOT -> Icons.Filled.Screenshot
    MediaGroup.INSTAGRAM -> Icons.Filled.PhotoLibrary
    MediaGroup.DOWNLOAD -> Icons.Filled.Download
    MediaGroup.LAINNYA -> Icons.Filled.Folder
    MediaGroup.TELEGRAM -> Icons.AutoMirrored.Filled.Send
    MediaGroup.WHATSAPP -> Icons.Filled.Forum
}

@Composable
fun BackupScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val st by BackupManager.state.collectAsStateWithLifecycle()
    var askNoLocation by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }

    LaunchedEffect(st.phase) {
        if (st.phase == Phase.KOSONG && st.note == null) BackupManager.collect(ctx)
    }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (BackupManager.hasLocationAccess(ctx)) BackupManager.start(ctx) else askNoLocation = true
    }
    val chosen = remember(st.items, st.off) { st.chosen }

    Scaffold(
        topBar = {
            SimpleTopBar(
                title = "Backup ke laptop",
                subtitle = "Foto & video dari seluruh HP",
                onBack = { vm.back() },
                actions = {
                    if (st.phase == Phase.SIAP || st.phase == Phase.SELESAI) {
                        IconButton(onClick = { BackupManager.collect(ctx) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Cari ulang")
                        }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp,
                bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            st.note?.let { n -> item { NoteCard(n) } }
            when (st.phase) {
                Phase.KOSONG -> item {
                    Button(onClick = { BackupManager.collect(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Cari foto & video") }
                }
                Phase.MENCARI -> item { CollectCard(st) { BackupManager.cancelCollect(); vm.back() } }
                Phase.MENUNGGU -> item { ConnectCard(st) { BackupManager.stop(ctx) } }
                Phase.MENGIRIM -> item { SendingCard(st) { confirmStop = true } }
                Phase.SIAP, Phase.SELESAI -> {
                    if (st.phase == Phase.SELESAI) item { DoneCard(st) }
                    if (st.safe.isNotEmpty()) {
                        item { SafeCard(st.safe) { vm.open(Screen.FileList(Keys.BACKUP)) } }
                    }
                    if (st.items.isEmpty()) {
                        item { EmptyState(Icons.Filled.PhotoLibrary, "Tidak ada foto atau video", "Belum ada yang bisa dibackup dari HP ini.") }
                    } else {
                        item { ChooseCard(st.items, st.off, chosen, st.safe) { BackupManager.toggle(it) } }
                        item {
                            Button(
                                onClick = {
                                    if (BackupManager.hasLocationAccess(ctx)) {
                                        BackupManager.start(ctx)
                                    } else {
                                        perms.launch(BackupManager.permissionsToAsk())
                                    }
                                },
                                enabled = chosen.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Icon(Icons.Filled.LaptopWindows, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Mulai Backup", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    if (askNoLocation) {
        AlertDialog(
            onDismissRequest = { askNoLocation = false },
            title = { Text("Lokasi foto tidak akan ikut") },
            text = {
                Text(
                    "Tanpa izin Foto & video, Android menghapus keterangan lokasi (GPS) dari foto yang disalin. " +
                        "Karena salinannya jadi tidak sama persis, file dari backup ini belum bisa dibersihkan dari HP."
                )
            },
            confirmButton = {
                Button(onClick = {
                    askNoLocation = false
                    perms.launch(BackupManager.permissionsToAsk())
                }) { Text("Beri izin") }
            },
            dismissButton = {
                TextButton(onClick = {
                    askNoLocation = false
                    BackupManager.start(ctx)
                }) { Text("Lanjut tanpa lokasi") }
            },
        )
    }
    if (confirmStop) {
        ConfirmDialog(
            title = "Hentikan backup?",
            text = "File yang sudah tersalin tetap aman di laptop. Backup berikutnya melanjutkan sisanya.",
            confirmText = "Hentikan",
            onDismiss = { confirmStop = false },
        ) {
            confirmStop = false
            BackupManager.stop(ctx)
        }
    }
}

@Composable
private fun Panel(color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = color), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun NoteCard(text: String) {
    Panel(MaterialTheme.colorScheme.secondaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = AmberSoft)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CollectCard(st: BackupManager.State, onCancel: () -> Unit) {
    Panel(MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 3.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    if (st.step == 0) "Mencari foto & video…" else "Mencocokkan yang kembar… ${st.percent}%",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "${formatCount(st.found)} file ditemukan",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("Batal") }
        }
    }
}

@Composable
private fun ChooseCard(
    items: List<BackupItem>,
    off: Set<MediaGroup>,
    chosen: List<BackupItem>,
    safe: List<ScannedFile>,
    onToggle: (MediaGroup) -> Unit,
) {
    val groups = remember(items) { items.groupBy { it.group }.toList().sortedByDescending { (_, l) -> l.sumOf { it.file.size } } }
    val copies = remember(items) { items.flatMap { it.copies } }
    val fresh = remember(chosen, safe) {
        val done = safe.mapTo(HashSet()) { it.path }
        chosen.filter { it.file.path !in done }
    }
    Panel {
        Text(
            "${formatCount(chosen.size)} foto & video",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            when {
                chosen.isEmpty() -> "Centang dulu yang mau dibackup"
                fresh.isEmpty() -> "Semuanya sudah ada di laptop"
                safe.isEmpty() -> "${formatSize(chosen.sumOf { it.file.size })} akan dirapikan ke satu folder di laptop"
                else -> "${formatCount(fresh.size)} file (${formatSize(fresh.sumOf { it.file.size })}) belum ada di laptop"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        for ((g, list) in groups) {
            val photos = BackupManager.count(list, FileType.FOTO)
            val videos = list.size - photos
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onToggle(g) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = g !in off, onCheckedChange = { onToggle(g) })
                Icon(groupIcon(g), null, tint = Mint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(g.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(
                            "${formatCount(photos)} foto".takeIf { photos > 0 },
                            "${formatCount(videos)} video".takeIf { videos > 0 },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    formatSize(list.sumOf { it.file.size }),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (copies.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "${formatCount(copies.size)} file kembar (${formatSize(copies.sumOf { it.size })}) cukup disalin sekali.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Step(number: Int, title: String, content: @Composable () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp)) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Mint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Text("$number", color = Mint, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ConnectCard(st: BackupManager.State, onStop: () -> Unit) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                if (st.laptop == null) "Menunggu laptop…" else "${st.laptop} tersambung. Lanjutkan di laptop.",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
        if (st.addresses.isEmpty()) {
            Text(
                "HP belum tersambung ke laptop. Sambungkan HP ke WiFi yang sama dengan laptop, atau pakai kabel USB (lihat di bawah).",
                style = MaterialTheme.typography.bodyMedium,
                color = AmberSoft,
            )
        } else {
            Step(1, "Ketik alamat ini di browser laptop") {
                for (a in st.addresses) {
                    Spacer(Modifier.height(6.dp))
                    Text(a.label, style = MaterialTheme.typography.labelMedium, color = soft)
                    Text(
                        "${a.ip}:${st.port}/${st.code}",
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = Mint,
                    )
                }
            }
            Step(2, "Unduh lalu jalankan BackupFoto.bat") {
                Text("Pilih folder tujuan di laptop, selanjutnya jalan sendiri.", style = MaterialTheme.typography.bodyMedium, color = soft)
            }
            Text(
                "Sudah pernah? Langsung klik dua kali BackupFoto.bat yang dulu, tidak perlu ketik alamat lagi.",
                style = MaterialTheme.typography.bodySmall,
                color = soft,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Usb, null, tint = AmberSoft, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "Tanpa WiFi: colok kabel USB ke laptop, matikan data seluler, lalu nyalakan Penambatan USB " +
                    "di Pengaturan › Koneksi › Hotspot Seluler dan Penambatan.",
                style = MaterialTheme.typography.bodySmall,
                color = soft,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Pakai WiFi rumah sendiri, jangan WiFi umum.",
            style = MaterialTheme.typography.bodySmall,
            color = soft,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Batal") }
    }
}

@Composable
private fun SendingCard(st: BackupManager.State, onStop: () -> Unit) {
    val part = if (st.planBytes > 0) (st.doneBytes.toDouble() / st.planBytes).toFloat().coerceIn(0f, 1f) else 0f
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Panel {
        Text("Menyalin ke ${st.laptop ?: "laptop"}", style = MaterialTheme.typography.titleMedium)
        Text(
            "${(part * 100).toInt()}%",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = Mint,
        )
        LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Text(
            "${formatCount(st.doneFiles)} dari ${formatCount(st.planFiles)} file • " +
                "${formatSize(st.doneBytes)} dari ${formatSize(st.planBytes)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (st.quietSeconds >= 15) {
            Text(
                "Tidak ada kabar dari laptop selama ${st.quietSeconds} detik. Cek jendela BackupFoto di laptop dan WiFi-nya.",
                style = MaterialTheme.typography.bodySmall,
                color = AmberSoft,
            )
        } else {
            val left = st.planBytes - st.doneBytes
            val eta = if (st.speed > 50_000 && left > 0) " • sisa ${duration(left / st.speed)}" else ""
            Text("${formatSize(st.speed)}/detik$eta", style = MaterialTheme.typography.bodySmall, color = soft)
            Text(st.current, style = MaterialTheme.typography.labelSmall, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (st.already > 0) {
            Text("${formatCount(st.already)} file sudah ada di laptop, tidak disalin ulang.", style = MaterialTheme.typography.bodySmall, color = soft)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Layar boleh dimatikan dan aplikasi lain boleh dipakai. Lebih aman sambil dicas.",
            style = MaterialTheme.typography.bodySmall,
            color = soft,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("Hentikan") }
    }
}

private fun duration(seconds: Long): String = when {
    seconds >= 3600 -> "${seconds / 3600} jam ${(seconds % 3600) / 60} menit"
    seconds >= 60 -> "${seconds / 60 + 1} menit"
    else -> "kurang dari 1 menit"
}

@Composable
private fun DoneCard(st: BackupManager.State) {
    val ok = st.failed == 0
    Panel(if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (ok) Mint else AmberSoft)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(if (ok) "Backup selesai" else "Backup selesai, ada yang gagal", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${formatCount(st.doneFiles)} file baru disalin atau dicocokkan, ${formatCount(st.already)} sudah ada sebelumnya." +
                        if (ok) "" else " ${formatCount(st.failed)} file gagal; jalankan sekali lagi untuk mencoba ulang.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SafeCard(safe: List<ScannedFile>, onOpen: () -> Unit) {
    val bytes = remember(safe) { safe.sumOf { it.size } }
    Panel(MaterialTheme.colorScheme.primaryContainer) {
        Text("Sudah aman di laptop", style = MaterialTheme.typography.titleMedium)
        Text(formatSize(bytes), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = Mint)
        Text(
            "${formatCount(safe.size)} file sudah dicocokkan sama persis dengan yang di laptop, jadi boleh dibersihkan dari HP. " +
                "Kamu yang pilih mana yang dihapus.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onOpen,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Filled.CleaningServices, null)
            Spacer(Modifier.width(8.dp))
            Text("Bersihkan dari HP", style = MaterialTheme.typography.titleMedium)
        }
    }
}
