package com.xatune.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Warning
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xatune.app.model.TimetableShareCodec
import com.xatune.app.platform.TimetableQRCodeService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ScannerStatusKind { NORMAL, LOCKED, WARNING }

private val ScannerWarmYellow = Color(0xFFFFD61F)
private val ScannerCoralRed = Color(0xFFFF6B52)
private val ScannerGlassBg = Color(0x8A1C1C1E)

@Composable
fun TimetableQRScannerDialog(
    updatingPeerName: String? = null,
    onDismiss: () -> Unit,
    onDecoded: (TimetableShareCodec.Payload) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val defaultStatus = remember(updatingPeerName) {
        if (!updatingPeerName.isNullOrBlank()) "扫描「$updatingPeerName」的新课表" else "将课表二维码放入框内"
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var isCameraAvailable by remember { mutableStateOf(true) }
    var hasTorch by remember { mutableStateOf(false) }
    var isTorchOn by remember { mutableStateOf(false) }
    var isReadingPhoto by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var lockPulse by remember { mutableStateOf(false) }
    var lockedRectPx by remember { mutableStateOf<ComposeRect?>(null) }
    var statusText by remember(defaultStatus) { mutableStateOf(defaultStatus) }
    var statusKind by remember { mutableStateOf(ScannerStatusKind.NORMAL) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusAlphaTarget by remember { mutableStateOf(0f) }
    var lastRejectedCode by remember { mutableStateOf("") }
    var lastRejectedAt by remember { mutableLongStateOf(0L) }
    var resetFeedbackJob by remember { mutableStateOf<Job?>(null) }
    val shakeAnim = remember { Animatable(0f) }

    val controller = remember { Camera2QrController(context) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionRequested = true
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun showTransientWarning(message: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        statusKind = ScannerStatusKind.WARNING
        statusText = message
        scope.launch {
            shakeAnim.snapTo(0f)
            shakeAnim.animateTo(1f, animationSpec = tween(360))
            shakeAnim.snapTo(0f)
        }
        resetFeedbackJob?.cancel()
        resetFeedbackJob = scope.launch {
            delay(1800)
            if (!isLocked) {
                statusKind = ScannerStatusKind.NORMAL
                statusText = defaultStatus
            }
        }
    }

    fun triggerSuccessLock(
        payload: TimetableShareCodec.Payload,
        rawBoundsPx: ComposeRect?,
        viewWidthPx: Float,
        viewHeightPx: Float
    ) {
        if (isLocked) return
        resetFeedbackJob?.cancel()
        controller.pauseDetection()
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        isLocked = true
        statusKind = ScannerStatusKind.LOCKED
        statusText = "已识别 ${payload.nickname} 的课表"
        if (rawBoundsPx != null && rawBoundsPx.width > 20f && rawBoundsPx.height > 20f) {
            lockedRectPx = clampLockedRect(rawBoundsPx, viewWidthPx, viewHeightPx, density.density)
        }
        lockPulse = true
        scope.launch {
            delay(160)
            lockPulse = false
            delay(220)
            onDecoded(payload)
        }
    }

    fun handleCameraDetection(rawCode: String, rawBoundsPx: ComposeRect?, viewWidthPx: Float, viewHeightPx: Float) {
        if (isLocked) return
        try {
            val payload = TimetableShareCodec.decode(rawCode)
            triggerSuccessLock(payload, rawBoundsPx, viewWidthPx, viewHeightPx)
        } catch (e: Exception) {
            val now = SystemClock.elapsedRealtime()
            if (rawCode == lastRejectedCode && now - lastRejectedAt < 1800L) return
            lastRejectedCode = rawCode
            lastRejectedAt = now
            showTransientWarning(e.message ?: "二维码内容无效")
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isReadingPhoto = true
            statusKind = ScannerStatusKind.NORMAL
            statusText = "正在识别图片…"
            try {
                val strings = TimetableQRCodeService.decodeQrStringsFromUri(context, uri)
                if (strings.isEmpty()) {
                    showTransientWarning("图片中未识别到二维码")
                    return@launch
                }
                val prioritized = strings.sortedByDescending { it.trim().startsWith(TimetableShareCodec.PREFIX) }
                var lastError: String = TimetableShareCodec.ShareError.NOT_XATUNE_CODE.defaultMessage
                for (candidate in prioritized) {
                    try {
                        val payload = TimetableShareCodec.decode(candidate)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDecoded(payload)
                        return@launch
                    } catch (e: Exception) {
                        lastError = e.message ?: lastError
                    }
                }
                showTransientWarning(lastError)
            } finally {
                isReadingPhoto = false
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hasCameraPermission) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (granted != hasCameraPermission) hasCameraPermission = granted
                    if (granted && !isLocked) controller.resume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isTorchOn = false
                    controller.pause()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            resetFeedbackJob?.cancel()
            controller.release()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        ApplyDialogTransition(darkSystemIcons = false)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            val viewWidthPx = with(density) { maxWidth.toPx() }
            val viewHeightPx = with(density) { maxHeight.toPx() }

            val defaultRectPx = remember(viewWidthPx, viewHeightPx) {
                val side = minOf(viewWidthPx * 0.66f, viewHeightPx * 0.34f, with(density) { 264.dp.toPx() })
                val left = (viewWidthPx - side) / 2f
                val top = (viewHeightPx - side) / 2f - with(density) { 20.dp.toPx() }
                ComposeRect(left, top, left + side, top + side)
            }

            val breathingTransition = rememberInfiniteTransition(label = "reticleBreathing")
            val breathingInsetDp by breathingTransition.animateFloat(
                initialValue = 2.5f,
                targetValue = -3.5f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1550, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "breathingInset"
            )
            val breathingPx = if (isLocked) 0f else with(density) { breathingInsetDp.dp.toPx() }
            val targetRectPx = lockedRectPx ?: ComposeRect(
                defaultRectPx.left + breathingPx,
                defaultRectPx.top + breathingPx,
                defaultRectPx.right - breathingPx,
                defaultRectPx.bottom - breathingPx
            )

            val animSpec = if (isLocked) {
                spring<Float>(dampingRatio = 0.74f, stiffness = Spring.StiffnessMediumLow)
            } else {
                tween(durationMillis = 120)
            }
            val animLeft by animateFloatAsState(targetRectPx.left, animSpec, label = "rectLeft")
            val animTop by animateFloatAsState(targetRectPx.top, animSpec, label = "rectTop")
            val animRight by animateFloatAsState(targetRectPx.right, animSpec, label = "rectRight")
            val animBottom by animateFloatAsState(targetRectPx.bottom, animSpec, label = "rectBottom")
            val activeRect = ComposeRect(animLeft, animTop, animRight, animBottom)

            val lockScale by animateFloatAsState(
                targetValue = if (isLocked && lockPulse) 1.04f else 1.0f,
                animationSpec = tween(160),
                label = "lockScale"
            )
            val focusAlpha by animateFloatAsState(
                targetValue = focusAlphaTarget,
                animationSpec = tween(durationMillis = if (focusAlphaTarget > 0f) 120 else 600),
                label = "focusAlpha"
            )

            if (hasCameraPermission && isCameraAvailable) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                controller.focusAt(offset.x, offset.y)
                                focusPoint = offset
                                focusAlphaTarget = 1f
                                scope.launch {
                                    delay(300)
                                    focusAlphaTarget = 0f
                                }
                            }
                        },
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            controller.attach(
                                textureView = tv,
                                onAvailability = { available, torch ->
                                    isCameraAvailable = available
                                    hasTorch = torch
                                },
                                onDetect = { rawCode, bounds ->
                                    handleCameraDetection(rawCode, bounds, viewWidthPx, viewHeightPx)
                                }
                            )
                        }
                    }
                )

                val bracketColor = when (statusKind) {
                    ScannerStatusKind.NORMAL -> Color.White
                    ScannerStatusKind.LOCKED -> ScannerWarmYellow
                    ScannerStatusKind.WARNING -> ScannerCoralRed
                }
                val cornerRadiusPx = with(density) { (if (isLocked) 14.dp else 24.dp).toPx() }
                val strokeWidthPx = with(density) { (if (isLocked) 4.5.dp else 3.8.dp).toPx() }
                val shakeOffsetPx = with(density) { (sin(shakeAnim.value * PI * 4.0) * 8.0).toFloat().dp.toPx() }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = shakeOffsetPx
                        }
                ) {
                    // 半透明遮罩挖空取景框
                    val fullPath = Path().apply { addRect(ComposeRect(0f, 0f, size.width, size.height)) }
                    val cutoutPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = activeRect.left,
                                top = activeRect.top,
                                right = activeRect.right,
                                bottom = activeRect.bottom,
                                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                            )
                        )
                    }
                    val maskPath = Path.combine(PathOperation.Difference, fullPath, cutoutPath)
                    drawPath(maskPath, color = Color.Black.copy(alpha = if (isLocked) 0.22f else 0.44f))

                    // 锁定脉冲高亮填充
                    val cx = activeRect.center.x
                    val cy = activeRect.center.y
                    val halfW = (activeRect.width / 2f) * lockScale
                    val halfH = (activeRect.height / 2f) * lockScale
                    val drawRect = ComposeRect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)

                    if (isLocked) {
                        drawRoundRect(
                            color = bracketColor.copy(alpha = if (lockPulse) 0.20f else 0.06f),
                            topLeft = drawRect.topLeft,
                            size = drawRect.size,
                            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                        )
                    }

                    // 四角圆弧取景框
                    val r = minOf(cornerRadiusPx, minOf(drawRect.width, drawRect.height) / 3f)
                    val arm = maxOf(minOf(34.dp.toPx(), minOf(drawRect.width, drawRect.height) * 0.26f), r + 6.dp.toPx())
                    val brackets = Path().apply {
                        // 左上
                        moveTo(drawRect.left, drawRect.top + arm)
                        lineTo(drawRect.left, drawRect.top + r)
                        quadraticTo(drawRect.left, drawRect.top, drawRect.left + r, drawRect.top)
                        lineTo(drawRect.left + arm, drawRect.top)
                        // 右上
                        moveTo(drawRect.right - arm, drawRect.top)
                        lineTo(drawRect.right - r, drawRect.top)
                        quadraticTo(drawRect.right, drawRect.top, drawRect.right, drawRect.top + r)
                        lineTo(drawRect.right, drawRect.top + arm)
                        // 右下
                        moveTo(drawRect.right, drawRect.bottom - arm)
                        lineTo(drawRect.right, drawRect.bottom - r)
                        quadraticTo(drawRect.right, drawRect.bottom, drawRect.right - r, drawRect.bottom)
                        lineTo(drawRect.right - arm, drawRect.bottom)
                        // 左下
                        moveTo(drawRect.left + arm, drawRect.bottom)
                        lineTo(drawRect.left + r, drawRect.bottom)
                        quadraticTo(drawRect.left, drawRect.bottom, drawRect.left, drawRect.bottom - r)
                        lineTo(drawRect.left, drawRect.bottom - arm)
                    }
                    drawPath(
                        path = brackets,
                        color = bracketColor,
                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // 点按对焦框
                focusPoint?.let { pt ->
                    if (focusAlpha > 0.01f) {
                        val boxSize = 68.dp
                        val halfPx = with(density) { (boxSize / 2).toPx() }
                        Box(
                            modifier = Modifier
                                .offset { IntOffset((pt.x - halfPx).roundToInt(), (pt.y - halfPx).roundToInt()) }
                                .size(boxSize)
                                .graphicsLayer { alpha = focusAlpha }
                                .background(Color.Transparent)
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawRoundRect(
                                    color = ScannerWarmYellow,
                                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                        }
                    }
                }
            } else {
                // 无相机权限或无相机时的优雅引导
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 36.dp)
                        .padding(bottom = 50.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(
                        imageVector = if (isCameraAvailable) Icons.Default.CameraAlt else Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = if (isCameraAvailable) "需要相机权限以扫描课表二维码" else "当前设备无法使用相机",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "你也可以直接点下方「从相册识别」，选取好友发来的课表二维码图片。",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    if (isCameraAvailable && permissionRequested && !hasCameraPermission) {
                        Button(
                            onClick = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            colors = ButtonDefaults.buttonColors(
                                color = ScannerWarmYellow,
                                contentColor = Color.Black
                            )
                        ) {
                            Text("前往设置开启相机", color = Color.Black, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 顶部与底部悬浮控件
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(ScannerGlassBg)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ScannerGlassBg)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        when {
                            isReadingPhoto -> CircularProgressIndicator(
                                size = 14.dp,
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = Color.White)
                            )
                            statusKind == ScannerStatusKind.LOCKED -> Icon(
                                Icons.Default.CheckCircle,
                                null,
                                tint = ScannerWarmYellow,
                                modifier = Modifier.size(16.dp)
                            )
                            statusKind == ScannerStatusKind.WARNING -> Icon(
                                Icons.Default.Warning,
                                null,
                                tint = ScannerCoralRed,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = statusText,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.size(40.dp))
                }

                Spacer(Modifier.weight(1f))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "对方需更新至 iOS 1.1.10 / Android 1.1.14 或以上版本才能生成课表二维码",
                        color = Color.White.copy(alpha = 0.76f),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    if (hasTorch && hasCameraPermission && isCameraAvailable) {
                        Column(
                            modifier = Modifier
                                .width(80.dp)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val next = !isTorchOn
                                    isTorchOn = next
                                    controller.setTorch(next)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(if (isTorchOn) ScannerWarmYellow else ScannerGlassBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isTorchOn) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                                    contentDescription = if (isTorchOn) "关闭手电筒" else "打开手电筒",
                                    tint = if (isTorchOn) Color.Black else Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = if (isTorchOn) "已开启" else "手电筒",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .width(80.dp)
                            .clickable(enabled = !isReadingPhoto && !isLocked) {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(ScannerGlassBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = "从相册识别",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            text = "从相册识别",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                    }
                }
            }
        }
    }
}

private fun clampLockedRect(raw: ComposeRect, viewW: Float, viewH: Float, density: Float): ComposeRect {
    val pad = 12f * density
    val minSide = 92f * density
    val maxW = maxOf(minSide, viewW - 36f * density)
    val maxH = maxOf(minSide, viewH - 200f * density)
    val width = (raw.width + pad * 2).coerceIn(minSide, maxW)
    val height = (raw.height + pad * 2).coerceIn(minSide, maxH)
    val midX = raw.center.x.coerceIn(width / 2f + 18f * density, viewW - width / 2f - 18f * density)
    val midY = raw.center.y.coerceIn(height / 2f + 110f * density, viewH - height / 2f - 130f * density)
    return ComposeRect(midX - width / 2f, midY - height / 2f, midX + width / 2f, midY + height / 2f)
}

/**
 * 零三方相机依赖的 Camera2 + TextureView + YUV ImageReader 实时扫码控制器。
 */
private class Camera2QrController(private val context: Context) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val mainHandler = Handler(context.mainLooper)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var textureView: TextureView? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null

    private var cameraId: String? = null
    private var sensorOrientation: Int = 90
    private var activeArraySize: Rect? = null
    private var previewSize: Size = Size(1280, 720)
    private var analysisSize: Size = Size(1280, 720)
    private var isTorchOn: Boolean = false
    @Volatile private var detectionPaused: Boolean = false
    @Volatile private var lastAnalyzedAt: Long = 0L
    @Volatile private var released: Boolean = false

    private var onAvailability: ((Boolean, Boolean) -> Unit)? = null
    private var onDetect: ((String, ComposeRect?) -> Unit)? = null

    fun attach(
        textureView: TextureView,
        onAvailability: (Boolean, Boolean) -> Unit,
        onDetect: (String, ComposeRect?) -> Unit
    ) {
        this.textureView = textureView
        this.onAvailability = onAvailability
        this.onDetect = onDetect
        startThread()
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                openCamera(width, height)
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configureTransform(width, height)
            }
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
        if (textureView.isAvailable) {
            openCamera(textureView.width, textureView.height)
        }
    }

    fun resume() {
        if (released) return
        detectionPaused = false
        startThread()
        val tv = textureView ?: return
        if (tv.isAvailable && cameraDevice == null) {
            openCamera(tv.width, tv.height)
        }
    }

    fun pause() {
        isTorchOn = false
        closeCamera()
    }

    fun pauseDetection() {
        detectionPaused = true
    }

    fun release() {
        released = true
        detectionPaused = true
        isTorchOn = false
        closeCamera()
        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null
    }

    fun setTorch(enabled: Boolean) {
        isTorchOn = enabled
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        bgHandler?.post {
            runCatching {
                builder.set(
                    CaptureRequest.FLASH_MODE,
                    if (enabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
                session.setRepeatingRequest(builder.build(), null, bgHandler)
            }
        }
    }

    fun focusAt(viewX: Float, viewY: Float) {
        val tv = textureView ?: return
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        val sensorRect = activeArraySize ?: return
        if (tv.width <= 0 || tv.height <= 0) return

        bgHandler?.post {
            runCatching {
                val normX = (viewX / tv.width).coerceIn(0f, 1f)
                val normY = (viewY / tv.height).coerceIn(0f, 1f)
                val (sx, sy) = when (sensorOrientation) {
                    90 -> normY to (1f - normX)
                    270 -> (1f - normY) to normX
                    180 -> (1f - normX) to (1f - normY)
                    else -> normX to normY
                }
                val cx = (sx * sensorRect.width()).roundToInt()
                val cy = (sy * sensorRect.height()).roundToInt()
                val half = minOf(sensorRect.width(), sensorRect.height()) / 10
                val region = MeteringRectangle(
                    (cx - half).coerceIn(0, sensorRect.width() - 1),
                    (cy - half).coerceIn(0, sensorRect.height() - 1),
                    (half * 2).coerceAtMost(sensorRect.width()),
                    (half * 2).coerceAtMost(sensorRect.height()),
                    MeteringRectangle.METERING_WEIGHT_MAX - 1
                )
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                session.capture(builder.build(), null, bgHandler)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                session.setRepeatingRequest(builder.build(), null, bgHandler)
            }
        }
    }

    private fun startThread() {
        if (bgThread != null) return
        bgThread = HandlerThread("qr-camera-bg").apply { start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(viewWidth: Int, viewHeight: Int) {
        if (released) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        bgHandler?.post {
            runCatching {
                val backId = findBackCameraId()
                if (backId == null) {
                    mainHandler.post { onAvailability?.invoke(false, false) }
                    return@post
                }
                cameraId = backId
                val chars = cameraManager.getCameraCharacteristics(backId)
                sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                activeArraySize = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty()
                val yuvChoices = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
                previewSize = chooseOptimalSize(previewChoices, 1920, 1080)
                analysisSize = chooseOptimalSize(yuvChoices, 1280, 960)
                mainHandler.post {
                    onAvailability?.invoke(true, hasFlash)
                    configureTransform(viewWidth, viewHeight)
                }

                cameraManager.openCamera(backId, object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        if (released) {
                            device.close()
                            return
                        }
                        cameraDevice = device
                        createSession(device)
                    }
                    override fun onDisconnected(device: CameraDevice) {
                        device.close()
                        cameraDevice = null
                    }
                    override fun onError(device: CameraDevice, error: Int) {
                        device.close()
                        cameraDevice = null
                        mainHandler.post { onAvailability?.invoke(false, false) }
                    }
                }, bgHandler)
            }.onFailure {
                mainHandler.post { onAvailability?.invoke(false, false) }
            }
        }
    }

    private fun createSession(device: CameraDevice) {
        val tv = textureView ?: return
        val texture = tv.surfaceTexture ?: return
        texture.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(texture)

        imageReader?.close()
        val reader = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 2)
        reader.setOnImageAvailableListener({ ir ->
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (detectionPaused || released) return@setOnImageAvailableListener
                val now = SystemClock.elapsedRealtime()
                if (now - lastAnalyzedAt < 110L) return@setOnImageAvailableListener
                lastAnalyzedAt = now

                val plane = image.planes[0]
                val w = image.width
                val h = image.height
                val rowStride = plane.rowStride
                val buffer = plane.buffer
                val yBytes = ByteArray(w * h)
                if (rowStride == w) {
                    buffer.get(yBytes)
                } else {
                    val rowBuf = ByteArray(rowStride)
                    for (row in 0 until h) {
                        val remaining = buffer.remaining()
                        val toRead = minOf(rowStride, remaining)
                        buffer.get(rowBuf, 0, toRead)
                        System.arraycopy(rowBuf, 0, yBytes, row * w, minOf(w, toRead))
                    }
                }
                val result = TimetableQRCodeService.decodeFromYuv(yBytes, w, h) ?: return@setOnImageAvailableListener
                val rawText = result.text?.takeIf { it.isNotEmpty() } ?: return@setOnImageAvailableListener
                val mappedRect = mapResultPointsToView(result.resultPoints, w, h)
                mainHandler.post {
                    if (!detectionPaused && !released) {
                        onDetect?.invoke(rawText, mappedRect)
                    }
                }
            } catch (_: Throwable) {
                // 单帧异常忽略，继续扫描下一帧
            } finally {
                image.close()
            }
        }, bgHandler)
        imageReader = reader

        val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(previewSurface)
            addTarget(reader.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            set(
                CaptureRequest.FLASH_MODE,
                if (isTorchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
            )
        }
        previewRequestBuilder = builder

        @Suppress("DEPRECATION")
        device.createCaptureSession(
            listOf(previewSurface, reader.surface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (released || cameraDevice == null) {
                        session.close()
                        return
                    }
                    captureSession = session
                    runCatching {
                        session.setRepeatingRequest(builder.build(), null, bgHandler)
                    }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) {
                    mainHandler.post { onAvailability?.invoke(false, false) }
                }
            },
            bgHandler
        )
    }

    private fun closeCamera() {
        runCatching {
            if (isTorchOn) {
                previewRequestBuilder?.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                previewRequestBuilder?.let { captureSession?.capture(it.build(), null, bgHandler) }
            }
        }
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        previewRequestBuilder = null
    }

    private fun configureTransform(viewWidth: Int, viewHeight: Int) {
        val tv = textureView ?: return
        if (viewWidth <= 0 || viewHeight <= 0) return
        // 默认假设竖屏：TextureView 的 buffer 宽高在 90/270 传感器下旋转交换
        val rotated = sensorOrientation == 90 || sensorOrientation == 270
        val contentW = if (rotated) previewSize.height.toFloat() else previewSize.width.toFloat()
        val contentH = if (rotated) previewSize.width.toFloat() else previewSize.height.toFloat()
        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
        val contentAspect = contentW / contentH

        val scaleX: Float
        val scaleY: Float
        if (contentAspect > viewAspect) {
            scaleX = contentAspect / viewAspect
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewAspect / contentAspect
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        tv.setTransform(matrix)
    }

    private fun mapResultPointsToView(
        points: Array<com.google.zxing.ResultPoint>?,
        imgW: Int,
        imgH: Int
    ): ComposeRect? {
        val tv = textureView ?: return null
        if (points.isNullOrEmpty() || tv.width <= 0 || tv.height <= 0 || imgW <= 0 || imgH <= 0) return null
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
        val rotated = sensorOrientation == 90 || sensorOrientation == 270
        val dispW = if (rotated) imgH.toFloat() else imgW.toFloat()
        val dispH = if (rotated) imgW.toFloat() else imgH.toFloat()
        val scale = maxOf(viewW / dispW, viewH / dispH)
        val offsetX = (viewW - dispW * scale) / 2f
        val offsetY = (viewH - dispH * scale) / 2f

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        for (p in points) {
            val (rx, ry) = when (sensorOrientation) {
                90 -> (imgH - p.y) to p.x
                270 -> p.y to (imgW - p.x)
                180 -> (imgW - p.x) to (imgH - p.y)
                else -> p.x to p.y
            }
            val vx = rx * scale + offsetX
            val vy = ry * scale + offsetY
            minX = minOf(minX, vx)
            minY = minOf(minY, vy)
            maxX = maxOf(maxX, vx)
            maxY = maxOf(maxY, vy)
        }
        if (minX >= maxX || minY >= maxY) return null
        return ComposeRect(minX, minY, maxX, maxY)
    }

    private fun findBackCameraId(): String? {
        val ids = cameraManager.cameraIdList
        for (id in ids) {
            val facing = cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) return id
        }
        return ids.firstOrNull()
    }

    private fun chooseOptimalSize(choices: Array<out Size>, maxWidth: Int, maxHeight: Int): Size {
        val candidates = choices.filter { it.width <= maxWidth && it.height <= maxHeight && it.width >= 640 && it.height >= 480 }
        if (candidates.isEmpty()) return choices.minByOrNull { abs(it.width * it.height - 1280 * 720) } ?: Size(1280, 720)
        return candidates.maxByOrNull { it.width * it.height } ?: Size(1280, 720)
    }
}
