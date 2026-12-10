package dev.zerodroid.app

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zerodroid.core.runtime.AndroidHostCapabilityDiscovery
import dev.zerodroid.core.model.GuestDeviceIdentity
import dev.zerodroid.core.model.ImportArtifact
import dev.zerodroid.core.model.ImportArtifactId
import dev.zerodroid.core.model.ImportKind as DomainImportKind
import dev.zerodroid.core.model.ImportSource
import dev.zerodroid.core.model.ImportStage
import dev.zerodroid.core.model.ImageFormat
import dev.zerodroid.core.nativebridge.NativeImageProbe
import dev.zerodroid.core.nativebridge.NativeRuntime
import java.nio.ByteBuffer
import dev.zerodroid.core.model.VmState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

private enum class Tab(val title: String, val glyph: String) {
    HOME("概览", "⌂"), VMS("虚拟机", "▣"), SYSTEMS("系统", "▤"),
    IMPORT("导入", "⇧"), SETTINGS("设置", "⚙")
}

private data class VmUiModel(
    val id: String,
    val name: String,
    val profile: String,
    val vcpus: Int,
    val memoryGiB: Int,
    val densityDpi: Int,
    val identity: GuestDeviceIdentity,
    val state: VmState = VmState.CREATED
)
private enum class ImportKind(val title: String, val detail: String) {
    ROM("ROM / GSI", "Android ROM、GSI、OTA ZIP、payload.bin、super.img"),
    FIRMWARE("固件 / 分区", "boot、vendor_boot、init_boot、vbmeta、dtbo、super 等"),
    KERNEL("Kernel / DTB", "Android GKI Image、Image.gz、DTB、DTBO、initramfs")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZeroDroidApp() {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val store = remember { ZeroDroidStore(context.applicationContext) }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var kind by remember { mutableStateOf(ImportKind.ROM) }
    var configOpen by remember { mutableStateOf(false) }
    var vmName by remember { mutableStateOf("Android VM") }
    var profile by remember { mutableStateOf("Android 16 · GKI 6.12") }
    var cpu by remember { mutableFloatStateOf(4f) }
    var ram by remember { mutableFloatStateOf(4f) }
    var dpi by remember { mutableFloatStateOf(420f) }
    var imei by remember { mutableStateOf("") }
    var serial by remember { mutableStateOf("zerodroid-guest-01") }
    var mac by remember { mutableStateOf("02:00:00:00:00:01") }
    var capability by remember { mutableStateOf("尚未检测宿主虚拟化能力") }
    val artifacts = remember { mutableStateListOf<ImportArtifact>() }
    val virtualMachines = remember { mutableStateListOf<VmUiModel>() }
    val parsedSystems = remember { mutableStateListOf<StoredParsedSystemRecord>() }

    LaunchedEffect(store) {
        val snapshot = withContext(Dispatchers.IO) {
            Triple(store.loadImports(), store.loadVms(), store.loadParsedSystems())
        }
        artifacts.clear()
        artifacts.addAll(snapshot.first)
        virtualMachines.clear()
        virtualMachines.addAll(snapshot.second.map { record ->
            VmUiModel(
                id = record.id, name = record.name, profile = record.profile,
                vcpus = record.vcpus, memoryGiB = record.memoryGiB,
                densityDpi = record.densityDpi, identity = record.identity, state = record.state
            )
        })
        parsedSystems.clear()
        parsedSystems.addAll(snapshot.third)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                val (name, size, detected) = withContext(Dispatchers.IO) {
                    val info = documentInfo(context.contentResolver, uri)
                    Triple(info.first, info.second, probeDocumentFormat(context.contentResolver, uri))
                }
                val domainKind = when (kind) {
                    ImportKind.ROM -> DomainImportKind.ROM
                    ImportKind.FIRMWARE -> DomainImportKind.FIRMWARE_BUNDLE
                    ImportKind.KERNEL -> DomainImportKind.KERNEL_IMAGE
                }
                val artifact = ImportArtifact(
                    id = ImportArtifactId(UUID.randomUUID().toString()),
                    kind = domainKind,
                    source = ImportSource(uri.toString(), name, size),
                    stage = ImportStage.QUEUED,
                    detectedFormat = detected
                )
                runCatching { withContext(Dispatchers.IO) { store.saveImport(artifact) } }
                    .onSuccess {
                        artifacts.add(0, artifact)
                        snackbar.showSnackbar("已登记 $name · 格式签名: ${detected.uiTitle()}；完整解析尚未执行。")
                    }
                    .onFailure {
                        snackbar.showSnackbar("导入记录保存失败: " + (it.message ?: it.javaClass.simpleName))
                    }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (configOpen) "虚拟机配置" else "ZeroDroid")
                        Text(
                            if (configOpen) "Guest 硬件与设备身份" else "ARM64 Android Virtualization",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!configOpen) NavigationBar {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Text(item.glyph, style = MaterialTheme.typography.titleLarge) },
                        label = { Text(item.title) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (configOpen) {
            VmConfig(
                Modifier.padding(padding), vmName, { vmName = it }, profile, { profile = it },
                cpu, { cpu = it }, ram, { ram = it }, dpi, { dpi = it },
                imei, { imei = it.filter(Char::isDigit).take(15) },
                serial, { serial = it.take(64) }, mac, { mac = it.take(17) },
                onBack = { configOpen = false },
                onSave = { identity ->
                    val record = StoredVmRecord(
                        id = UUID.randomUUID().toString(),
                        name = vmName.trim(),
                        profile = profile,
                        vcpus = cpu.toInt(),
                        memoryGiB = ram.toInt(),
                        densityDpi = dpi.toInt(),
                        identity = identity,
                        state = VmState.CREATED
                    )
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { store.saveVm(record) } }
                            .onSuccess {
                                virtualMachines.add(
                                    0,
                                    VmUiModel(
                                        id = record.id, name = record.name, profile = record.profile,
                                        vcpus = record.vcpus, memoryGiB = record.memoryGiB,
                                        densityDpi = record.densityDpi, identity = record.identity,
                                        state = record.state
                                    )
                                )
                                configOpen = false
                                tab = Tab.VMS
                                snackbar.showSnackbar("虚拟机配置已持久化；运行后端尚未接通。")
                            }
                            .onFailure {
                                snackbar.showSnackbar("虚拟机配置保存失败: " + (it.message ?: it.javaClass.simpleName))
                            }
                    }
                }
            )
        } else when (tab) {
            Tab.HOME -> Home(
                Modifier.padding(padding), capability,
                onProbe = {
                    scope.launch {
                        capability = "正在检测 AVF / KVM 硬件虚拟化能力…"
                        capability = runCatching {
                            val report = withContext(Dispatchers.IO) {
                                AndroidHostCapabilityDiscovery(context).discover("microdroid")
                            }
                            val backend = report.decision.selectedBackend?.name ?: "UNSUPPORTED"
                            val details = report.decision.assessments.joinToString("\n") { assessment ->
                                assessment.backend.name + ": " +
                                    if (assessment.supported) "AVAILABLE" else
                                        "UNAVAILABLE · " + assessment.blockers.joinToString(", ")
                            }
                            "宿主架构: " + report.evidence.architecture.name +
                                "\n选定后端: " + backend + "\n" + details +
                                if (report.decision.supported) "" else
                                    "\n当前环境不满足真实硬件虚拟化条件；不会回退到 QEMU。"
                        }.getOrElse {
                            "检测失败: " + it.javaClass.simpleName + " " + it.message.orEmpty()
                        }
                    }
                },
                onConfigure = { configOpen = true }, count = artifacts.size
            )
            Tab.VMS -> VirtualMachines(
                Modifier.padding(padding), virtualMachines,
                onCreate = { configOpen = true }
            )
            Tab.SYSTEMS -> Systems(
                Modifier.padding(padding), artifacts, parsedSystems,
                onImport = { tab = Tab.IMPORT }, onConfigure = { configOpen = true }
            )
            Tab.IMPORT -> ImportPage(
                Modifier.padding(padding), kind, { kind = it }, artifacts,
                onPick = { picker.launch(arrayOf("*/*")) }
            )
            Tab.SETTINGS -> SettingsPage(Modifier.padding(padding)) { configOpen = true }
        }
    }
}

private fun probeDocumentFormat(resolver: ContentResolver, uri: Uri): ImageFormat {
    val prefix = resolver.openInputStream(uri)?.use { stream ->
        val bytes = ByteArray(64)
        val count = stream.read(bytes)
        if (count <= 0) null else bytes.copyOf(count)
    } ?: return ImageFormat.UNKNOWN
    val direct = ByteBuffer.allocateDirect(prefix.size)
    direct.put(prefix)
    direct.flip()
    val detected = runCatching { NativeRuntime.probeImageFormat(direct) }
        .getOrDefault(NativeImageProbe.UNKNOWN)
    return when (detected) {
        NativeImageProbe.ANDROID_SPARSE -> ImageFormat.ANDROID_SPARSE
        NativeImageProbe.ANDROID_BOOT -> ImageFormat.ANDROID_BOOT
        NativeImageProbe.ANDROID_VENDOR_BOOT -> ImageFormat.ANDROID_VENDOR_BOOT
        NativeImageProbe.AVB_VBMETA -> ImageFormat.AVB_VBMETA
        NativeImageProbe.ANDROID_PAYLOAD -> ImageFormat.OTA_PAYLOAD
        NativeImageProbe.ZIP_ARCHIVE -> ImageFormat.ZIP
        NativeImageProbe.ARM64_LINUX_IMAGE -> ImageFormat.ARM64_KERNEL_IMAGE
        NativeImageProbe.FLATTENED_DEVICE_TREE -> ImageFormat.DTB
        NativeImageProbe.UNKNOWN -> ImageFormat.UNKNOWN
    }
}

private fun ImageFormat.uiTitle(): String = when (this) {
    ImageFormat.UNKNOWN -> "未知"
    ImageFormat.ZIP -> "ZIP 容器（尚未验证 OTA 内容）"
    ImageFormat.OTA_PAYLOAD -> "Android payload"
    ImageFormat.ANDROID_SPARSE -> "Android sparse image"
    ImageFormat.RAW_PARTITION -> "Raw 分区镜像"
    ImageFormat.SUPER_LP -> "Dynamic partition / super"
    ImageFormat.ANDROID_BOOT -> "Android boot image"
    ImageFormat.ANDROID_VENDOR_BOOT -> "Android vendor_boot"
    ImageFormat.ANDROID_INIT_BOOT -> "Android init_boot"
    ImageFormat.AVB_VBMETA -> "AVB vbmeta"
    ImageFormat.ARM64_KERNEL_IMAGE -> "ARM64 Linux Image"
    ImageFormat.DTB -> "Flattened Device Tree"
    ImageFormat.DTBO -> "Device Tree Overlay"
    ImageFormat.EXT4 -> "ext4"
    ImageFormat.EROFS -> "EROFS"
    ImageFormat.F2FS -> "F2FS"
}

private fun documentInfo(resolver: ContentResolver, uri: Uri): Pair<String, Long?> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Imported image"
    var size: Long? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) {
            val n = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val s = it.getColumnIndex(OpenableColumns.SIZE)
            if (n >= 0) name = it.getString(n) ?: name
            if (s >= 0 && !it.isNull(s)) size = it.getLong(s)
        }
    }
    return name to size
}
private fun bytes(value: Long?): String {
    if (value == null) return "大小未知"
    if (value < 1024) return value.toString() + " B"
    val units = listOf("KiB", "MiB", "GiB", "TiB")
    var amount = value.toDouble()
    var unit = units[0]
    for (candidate in units) {
        amount /= 1024.0
        unit = candidate
        if (amount < 1024.0 || candidate == units.last()) break
    }
    return String.format(Locale.ROOT, "%.1f %s", amount, unit)
}

@Composable
private fun Page(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content
    )
}
@Composable
private fun Heading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun Home(modifier: Modifier, capability: String, onProbe: () -> Unit, onConfigure: () -> Unit, count: Int) {
    Page(modifier) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("独立 Android Guest", style = MaterialTheme.typography.headlineSmall)
                Text("Guest 运行真实 ARM64 Android Common Kernel / GKI，并通过硬件虚拟化执行；不使用 QEMU 或 syscall 兼容运行时。")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = {}, label = { Text("ARM64 Guest") })
                    AssistChip(onClick = {}, label = { Text("GKI Kernel") })
                }
                Button(onClick = onConfigure, modifier = Modifier.fillMaxWidth()) { Text("配置虚拟机") }
            }
        }
        Heading("宿主运行环境", "启动前必须验证 AVF 或受授权的 KVM/pKVM 后端")
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(capability)
                OutlinedButton(onClick = onProbe, modifier = Modifier.fillMaxWidth()) { Text("检测宿主虚拟化能力") }
                Text("若宿主不具备可用硬件虚拟化接口，完整 VM 必须标记 UNSUPPORTED；禁止 QEMU 回退。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Heading("工作区")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Metric("已安装系统", "0", Modifier.weight(1f))
            Metric("导入队列", count.toString(), Modifier.weight(1f))
        }
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Guest 启动状态", style = MaterialTheme.typography.titleMedium)
                Text("尚未完成端到端启动验证", color = MaterialTheme.colorScheme.error)
                LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
                Text("当前应用先提供配置与导入界面。GKI 构建、虚拟设备模型、镜像安装和 Guest 首次启动仍需底层逐项接通。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
@Composable
private fun Metric(label: String, value: String, modifier: Modifier) {
    Card(modifier) { Column(Modifier.padding(16.dp)) {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}
@Composable
private fun VirtualMachines(
    modifier: Modifier,
    machines: List<VmUiModel>,
    onCreate: () -> Unit
) {
    Page(modifier) {
        Heading("虚拟机", "管理 Guest 配置、运行状态与资源分配")
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
            Text("创建虚拟机")
        }
        if (machines.isEmpty()) {
            Card {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("尚未创建虚拟机", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "通过创建向导选择 Android GKI profile、vCPU、内存和 Guest 设备身份。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                        Text("开始创建向导")
                    }
                }
            }
        }
        machines.forEach { vm ->
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(vm.name, style = MaterialTheme.typography.titleMedium)
                            Text(vm.profile, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(vm.state.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    }
                    Text(
                        "${vm.vcpus} vCPU · ${vm.memoryGiB} GiB RAM · ${vm.densityDpi} dpi",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Serial: ${vm.identity.serialNumber} · MAC: ${vm.identity.wifiMacAddress}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                            Text("启动")
                        }
                        OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.weight(1f)) {
                            Text("停止")
                        }
                    }
                    Text(
                        "运行控制暂不可用：尚未接通真实 AVF/KVM VM 创建、vCPU 运行与 Guest boot 后端。不会使用 QEMU 回退。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun Systems(modifier: Modifier, artifacts: List<ImportArtifact>, parsedSystems: List<StoredParsedSystemRecord>, onImport: () -> Unit, onConfigure: () -> Unit) {
    Page(modifier) {
        Heading("已安装的系统", "完成镜像解析、兼容性检查和部署的 Guest 系统会显示在这里")
        if (parsedSystems.isNotEmpty()) {
            Heading("已解析系统", parsedSystems.size.toString() + " 个解析记录")
            parsedSystems.forEach { system ->
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(system.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("解析时间: " + system.inspectedAtEpochMillis.toString())
                        Text("来源: " + system.sourceArtifactIdsJson, style = MaterialTheme.typography.bodySmall)
                        Text("分区索引: " + system.partitionsJson, style = MaterialTheme.typography.bodySmall,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("兼容性报告: " + system.compatibilityJson, style = MaterialTheme.typography.bodySmall,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Card {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (parsedSystems.isEmpty()) "尚无已解析系统" else "继续导入其它系统", style = MaterialTheme.typography.titleMedium)
                Text("ROM 导入后还需解析 payload/OTA、LP 动态分区、AVB、文件系统和 Guest Kernel 兼容性，成功部署后才会出现在此列表。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("导入 ROM / GSI") }
                OutlinedButton(onClick = onConfigure, modifier = Modifier.fillMaxWidth()) { Text("配置新虚拟机") }
            }
        }
        if (artifacts.isNotEmpty()) {
            Heading("待解析文件", "已登记不等于已解析或安装")
            artifacts.forEach { ArtifactRow(it) }
        }
    }
}
@Composable
private fun ImportPage(modifier: Modifier, kind: ImportKind, onKind: (ImportKind) -> Unit, artifacts: List<ImportArtifact>, onPick: () -> Unit) {
    Page(modifier) {
        Heading("ROM 与固件导入", "使用系统文件选择器；不执行 ROM 内附带脚本")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ImportKind.entries.forEach {
                FilterChip(selected = kind == it, onClick = { onKind(it) }, label = { Text(it.title) })
            }
        }
        Card {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(kind.title, style = MaterialTheme.typography.titleLarge)
                Text(kind.detail)
                Button(onClick = onPick, modifier = Modifier.fillMaxWidth()) { Text("选择文件") }
                Text("后续解析器将处理 ZIP/OTA/payload、sparse image、super/LP metadata、boot/vendor_boot/init_boot、vbmeta、DTB/DTBO 等格式。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Heading("导入队列", artifacts.size.toString() + " 个文件")
        if (artifacts.isEmpty()) Text("尚未选择文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
        artifacts.forEach { ArtifactRow(it) }
    }
}
@Composable
private fun ArtifactRow(item: ImportArtifact) {
    Card {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.source.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.kind.uiTitle() + " · " + bytes(item.source.declaredSizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(item.stage.uiTitle(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            Text("签名识别: " + item.detectedFormat.uiTitle(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun DomainImportKind.uiTitle(): String = when (this) {
    DomainImportKind.ROM -> "ROM / GSI"
    DomainImportKind.OTA_PACKAGE -> "OTA 包"
    DomainImportKind.PARTITION_IMAGE -> "分区镜像"
    DomainImportKind.FIRMWARE_BUNDLE -> "固件包"
    DomainImportKind.KERNEL_IMAGE -> "Kernel 镜像"
    DomainImportKind.DEVICE_TREE -> "DTB / DTBO"
}

private fun ImportStage.uiTitle(): String = when (this) {
    ImportStage.QUEUED -> "已登记 · 等待解析"
    ImportStage.COPYING -> "正在复制到工作区"
    ImportStage.IDENTIFYING -> "正在识别镜像格式"
    ImportStage.INSPECTING -> "正在检查镜像结构"
    ImportStage.RESOLVING_PARTITIONS -> "正在解析分区"
    ImportStage.CHECKING_AVB -> "正在检查 AVB"
    ImportStage.CHECKING_COMPATIBILITY -> "正在检查 Guest 兼容性"
    ImportStage.READY -> "解析完成 · 等待安装"
    ImportStage.REJECTED -> "镜像不符合导入条件"
    ImportStage.FAILED -> "解析失败"
    ImportStage.CANCELLED -> "已取消"
}

@Composable
private fun VmConfig(
    modifier: Modifier, name: String, onName: (String) -> Unit,
    profile: String, onProfile: (String) -> Unit,
    cpu: Float, onCpu: (Float) -> Unit, ram: Float, onRam: (Float) -> Unit,
    dpi: Float, onDpi: (Float) -> Unit,
    imei: String, onImei: (String) -> Unit, serial: String, onSerial: (String) -> Unit,
    mac: String, onMac: (String) -> Unit, onBack: () -> Unit, onSave: (GuestDeviceIdentity) -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var identityError by remember { mutableStateOf<String?>(null) }
    Page(modifier) {
        OutlinedButton(onClick = onBack) { Text("退出创建向导") }
        Heading("创建虚拟机 · ${step + 1}/3", when (step) {
            0 -> "选择虚拟机名称与 Android Guest / GKI profile"
            1 -> "分配 Guest vCPU、内存与显示参数"
            else -> "配置 Guest 设备身份；实际效果取决于 Guest HAL 与设备模型"
        })
        LinearProgressIndicator(
            progress = { (step + 1) / 3f },
            modifier = Modifier.fillMaxWidth()
        )
        when (step) {
            0 -> {
                Heading("基本信息")
                OutlinedTextField(
                    value = name, onValueChange = onName,
                    label = { Text("虚拟机名称") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Heading("Android Guest Profile")
                listOf("Android 15 · GKI 6.6", "Android 16 · GKI 6.12", "Android 17 · GKI 6.18").forEach {
                    FilterChip(selected = profile == it, onClick = { onProfile(it) }, label = { Text(it) })
                }
                Text(
                    "Profile 选择不代表对应 GKI 已完成构建或当前宿主支持该 Guest。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            1 -> {
                Heading("虚拟硬件资源")
                ConfigSlider("vCPU", cpu, 1f..16f, onCpu, cpu.toInt().toString() + " 核")
                ConfigSlider("Guest RAM", ram, 1f..16f, onRam, ram.toInt().toString() + " GiB")
                ConfigSlider("显示密度", dpi, 120f..640f, onDpi, dpi.toInt().toString() + " dpi")
                Text(
                    "最终资源上限由 Host capability gate、Hypervisor 和 Guest machine profile 决定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> {
                Heading("Guest 设备身份")
                OutlinedTextField(
                    value = serial, onValueChange = { onSerial(it.take(64)) },
                    label = { Text("Guest 序列号") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = mac, onValueChange = { onMac(it.take(17)) },
                    label = { Text("虚拟 Wi-Fi MAC") }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = imei, onValueChange = { onImei(it.filter(Char::isDigit).take(15)) },
                    label = { Text("虚拟 IMEI（可选，15 位）") },
                    supportingText = { Text("包含 Luhn 校验；只有 Guest 基带/RIL 与虚拟设备实现后才可能生效。") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                identityError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "身份字段仅保存为 Guest 配置意图，不会修改宿主设备身份。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (step > 0) {
                OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f)) {
                    Text("上一步")
                }
            } else {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                    Text("取消")
                }
            }
            Button(
                onClick = {
                    if (step < 2) {
                        step++
                    } else {
                        runCatching {
                            require(name.isNotBlank()) { "虚拟机名称不能为空" }
                            GuestDeviceIdentity(
                                serialNumber = serial.trim(),
                                wifiMacAddress = mac.trim(),
                                imei = imei.trim().ifBlank { null }
                            )
                        }.onSuccess {
                            identityError = null
                            onSave(it)
                        }.onFailure {
                            identityError = it.message ?: "虚拟机配置无效"
                        }
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(if (step == 2) "创建配置" else "继续") }
        }
    }
}

@Composable
private fun ConfigSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit, valueText: String) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = value, onValueChange = change, valueRange = range)
    }
}
@Composable
private enum class SettingsCategory(val title: String, val detail: String) {
    GENERAL("常规", "默认 Guest profile、启动行为与虚拟机默认配置"),
    CPU_MEMORY("处理器与内存", "vCPU 拓扑、RAM 分配与资源策略"),
    DISPLAY("显示", "分辨率、密度、图形输出与旋转"),
    STORAGE("存储", "虚拟磁盘、分区映射与共享目录"),
    NETWORK("网络", "VirtIO 网卡、NAT、桥接与 DNS"),
    DEVICES("虚拟设备", "电源、传感器、输入、串口与设备身份"),
    SECURITY("安全", "AVB、Verified Boot、密钥与 Guest 隔离"),
    ADVANCED("高级", "Hypervisor、启动参数、快照与调度策略"),
    DEVELOPER("开发者", "Guest Kernel 日志、控制台与诊断")
}

@Composable
private fun SettingsPage(modifier: Modifier, onVmSettings: () -> Unit) {
    var selected by remember { mutableStateOf<SettingsCategory?>(null) }
    if (selected == null) {
        Page(modifier) {
            Heading("应用设置", "按功能域分层管理 Host 与 Guest 配置")
            SettingsCategory.entries.forEach { category ->
                Card {
                    TextButton(
                        onClick = { selected = category },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(category.title, style = MaterialTheme.typography.titleMedium)
                            Text(category.detail, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("配置状态", style = MaterialTheme.typography.titleMedium)
                    Text("部分开关当前仅提供设置界面状态，尚未写入持久化配置或应用到 Guest 设备模型。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    } else {
        Page(modifier) {
            OutlinedButton(onClick = { selected = null }) { Text("返回设置分类") }
            Heading(selected!!.title, selected!!.detail)
            when (selected!!) {
                SettingsCategory.GENERAL -> {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("虚拟机默认配置", style = MaterialTheme.typography.titleMedium)
                            Text("CPU、内存、Android profile、显示密度与 Guest 设备身份")
                            OutlinedButton(onClick = onVmSettings, modifier = Modifier.fillMaxWidth()) {
                                Text("打开虚拟机创建配置")
                            }
                        }
                    }
                    ToggleSetting("启动时自动运行", "启动 Host 应用时恢复选定 VM", false)
                    ToggleSetting("关闭时请求 Guest 关机", "优先执行 Guest shutdown，再释放后端资源", true)
                }
                SettingsCategory.CPU_MEMORY -> {
                    var vcpus by remember { mutableFloatStateOf(4f) }
                    var ram by remember { mutableFloatStateOf(4f) }
                    ConfigSlider("默认 vCPU", vcpus, 1f..16f, { vcpus = it }, vcpus.toInt().toString())
                    ConfigSlider("默认 RAM", ram, 1f..16f, { ram = it }, ram.toInt().toString() + " GiB")
                    ToggleSetting("允许资源超配", "仅在后端明确支持并提供隔离保证时启用", false)
                }
                SettingsCategory.DISPLAY -> {
                    var density by remember { mutableFloatStateOf(420f) }
                    ConfigSlider("默认显示密度", density, 120f..640f, { density = it }, density.toInt().toString() + " dpi")
                    ToggleSetting("自动适配窗口尺寸", "Host 窗口变化时调整 Guest 显示区域", true)
                    ToggleSetting("硬件图形加速", "需要经过验证的 GPU / 图形桥接后端", false)
                }
                SettingsCategory.STORAGE -> {
                    ToggleSetting("动态分区映射", "读取 super / LP metadata 并构建逻辑分区视图", true)
                    ToggleSetting("共享目录", "通过受控 VirtIO 文件系统暴露目录", false)
                    ToggleSetting("只读系统分区", "默认保护 system/vendor 等基础分区", true)
                }
                SettingsCategory.NETWORK -> {
                    ToggleSetting("虚拟网络设备", "VirtIO-net；没有设备模型时保持不可用", false)
                    ToggleSetting("NAT 网络", "由 Host 网络服务提供地址转换", false)
                    ToggleSetting("桥接网络", "依赖宿主权限与网络后端能力", false)
                }
                SettingsCategory.DEVICES -> {
                    ToggleSetting("虚拟电池", "向 Guest 暴露电池状态与充电事件", false)
                    ToggleSetting("虚拟传感器", "按设备模型提供传感器数据", false)
                    ToggleSetting("Guest 设备身份", "Serial、Wi-Fi MAC 与可选 telephony identity", true)
                    OutlinedButton(onClick = onVmSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("编辑虚拟机设备身份")
                    }
                }
                SettingsCategory.SECURITY -> {
                    ToggleSetting("检查 AVB 元数据", "解析 vbmeta 与 descriptor；不等于验证签名信任链", true)
                    ToggleSetting("强制 Verified Boot 策略", "需要可信密钥与完整验证实现", false)
                    ToggleSetting("只读导入源", "不修改原始 SAF 文档", true)
                }
                SettingsCategory.ADVANCED -> {
                    ToggleSetting("优先 Android Virtualization Framework", "仅在 API、服务和授权证据全部满足时选择", true)
                    ToggleSetting("允许 Direct KVM", "需要应用被授权并验证 EL2、stage-2、GIC 与 VM 创建", false)
                    ToggleSetting("Guest 快照", "需要后端支持内存和设备状态一致性快照", false)
                }
                SettingsCategory.DEVELOPER -> {
                    ToggleSetting("详细运行日志", "记录 Host、Hypervisor、Guest Kernel 和 VirtIO 事件", true)
                    ToggleSetting("串口控制台", "需要真实 Guest console 设备与日志流", true)
                    ToggleSetting("保留解析诊断", "记录镜像 parser 的错误码与兼容性阻断项", true)
                }
            }
            Text(
                "注意：当前分类与开关构成设置 UI/交互层；未接通的选项不会伪装成已生效的 Hypervisor、网络、GPU 或 Guest 功能。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToggleSetting(title: String, detail: String, initial: Boolean) {
    var checked by remember { mutableStateOf(initial) }
    Card {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = { checked = it })
        }
    }
}
