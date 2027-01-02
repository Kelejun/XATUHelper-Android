package com.xatune.app.ui

import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xatune.app.model.*
import com.xatune.app.platform.*
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable internal fun rememberCheckinLocationSettings(): State<CheckinLocationSettings> {
    val context = LocalContext.current
    val store = remember(context) { CheckinLocationPreferences(context) }
    val state = remember(store) { mutableStateOf(store.read()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> state.value = store.read() }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

@Composable internal fun CheckinLocationPicker(locationSource: CurrentLocationSource? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { CheckinLocationPreferences(context) }
    val original = remember { preferences.read().coordinate ?: CheckinCoordinate(34.383, 108.981) }
    var latitude by rememberSaveable { mutableStateOf("%.6f".format(Locale.ROOT, original.latitude)) }
    var longitude by rememberSaveable { mutableStateOf("%.6f".format(Locale.ROOT, original.longitude)) }
    var system by rememberSaveable { mutableStateOf(original.system) }
    var systemMenu by remember { mutableStateOf(false) }
    val selected = latitude.trim().toDoubleOrNull()?.let { lat -> longitude.trim().toDoubleOrNull()?.let { lng -> CheckinCoordinate(lat, lng, system).takeIf { it.isValid } } }
    var mapCenter by remember { mutableStateOf(original.gps()) }
    LaunchedEffect(selected) {
        kotlinx.coroutines.delay(350)
        selected?.gps()?.let { mapCenter = it }
    }
    val source = locationSource ?: remember(context) { AndroidCurrentLocationSource(context) }
    val scope = rememberCoroutineScope()
    var locating by remember { mutableStateOf(false) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    var locationError by remember { mutableStateOf(false) }
    fun useCurrentLocation() {
        if (locating) return
        scope.launch {
            locating = true
            locationMessage = null
            locationError = false
            try {
                val result = source.locate()
                val point = result.coordinate.gps()
                if (!point.isValid) throw LocationRequestException("定位结果无效，请重试。")
                latitude = "%.6f".format(Locale.ROOT, point.latitude)
                longitude = "%.6f".format(Locale.ROOT, point.longitude)
                system = CoordinateSystem.WGS84
                mapCenter = point
                locationMessage = "已填入当前位置${result.accuracyMeters?.let { " · 定位精度约 ${kotlin.math.ceil(it.toDouble()).toInt()} 米" }.orEmpty()}，请确认后保存。"
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { locationError = true; locationMessage = (error as? LocationRequestException)?.message ?: "暂时无法定位，请检查系统定位和权限后重试。" }
            finally { locating = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it } || source.hasPermission) useCurrentLocation()
        else { locationError = true; locationMessage = "未获得定位权限，请在系统的应用权限中允许定位后重试。" }
    }
    val scrollBehavior = MiuixScrollBehavior()
    val back = Modifier.predictiveBack(onBack = onBack)
    Scaffold(
        modifier = back,
        topBar = {
            TopAppBar(
                title = "选择签到位置",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回设置",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    val saveEnabled = selected != null && !locating
                    val saveTint = if (saveEnabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                    AppTextActionButton(
                        onClick = { selected?.let { preferences.save(it); onBack() } },
                        enabled = saveEnabled,
                        contentColor = saveTint,
                        modifier = Modifier.testTag("saveCheckinLocation")
                    ) {
                        Icon(Icons.Default.Check, null, tint = saveTint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("保存", color = saveTint, fontWeight = FontWeight.Medium)
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CoordinateMap(mapCenter) { point ->
                            mapCenter = point
                            latitude = "%.6f".format(Locale.ROOT, point.latitude)
                            longitude = "%.6f".format(Locale.ROOT, point.longitude)
                            system = CoordinateSystem.WGS84
                        }
                        Text(
                            "移动地图，将十字中心对准要传入的位置；也可以直接输入经纬度。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        AppSecondaryButton(
                            onClick = {
                                if (source.hasPermission) useCurrentLocation()
                                else permission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION))
                            },
                            enabled = !locating,
                            cornerRadius = 999.dp,
                            modifier = Modifier.fillMaxWidth().testTag("useCurrentLocation")
                        ) {
                            if (locating) {
                                CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.MyLocation, null, tint = MiuixTheme.colorScheme.onSecondaryVariant, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (locating) "正在获取当前位置…" else "使用当前位置",
                                color = MiuixTheme.colorScheme.onSecondaryVariant
                            )
                        }
                    }
                }
                locationMessage?.let { InfoPanel(it) }
                if (locationError) {
                    AppTextActionButton(onClick = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                        Text("系统定位设置", color = MiuixTheme.colorScheme.primary)
                    }
                }
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CardHeader(
                            title = "坐标",
                            icon = Icons.Default.LocationOn,
                            tint = MiuixTheme.colorScheme.primary
                        )
                        Box {
                            AppSecondaryButton(
                                onClick = { systemMenu = true },
                                cornerRadius = 999.dp,
                                modifier = Modifier.fillMaxWidth().testTag("coordinateSystem")
                            ) {
                                Text(system.title, color = MiuixTheme.colorScheme.onSecondaryVariant)
                            }
                            AppDropdownMenu(expanded = systemMenu, onDismissRequest = { systemMenu = false }) {
                                CoordinateSystem.entries.forEach { entry ->
                                    AppDropdownMenuItem(
                                        text = entry.title,
                                        selected = entry == system,
                                        onClick = { system = entry; systemMenu = false }
                                    )
                                }
                            }
                        }
                        AppTextField(
                            value = latitude,
                            onValueChange = { latitude = it },
                            label = "纬度（-90～90）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            isError = selected == null,
                            cornerRadius = 12.dp,
                            modifier = Modifier.testTag("checkinLatitude")
                        )
                        AppTextField(
                            value = longitude,
                            onValueChange = { longitude = it },
                            label = "经度（-180～180）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            isError = selected == null,
                            cornerRadius = 12.dp,
                            modifier = Modifier.testTag("checkinLongitude")
                        )
                        if (selected == null) {
                            Text(
                                "请输入有效的经纬度。",
                                color = MiuixTheme.colorScheme.error,
                                style = MiuixTheme.textStyles.footnote1
                            )
                        }
                    }
                }
                InfoPanel("地图选点使用 GPS（WGS84）；手动输入地图或高德坐标时请选择 GCJ02。传给签到网页前会统一为 GPS 坐标。保存位置后，还需在设置中开启「传入定位」。")
            }
        }
    }
}
