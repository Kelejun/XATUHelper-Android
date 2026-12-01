package com.xatune.app.platform

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * 基于纯 Java ZXing Core 的二维码生成、卡片渲染、相册解码与分享服务。
 */
object TimetableQRCodeService {
    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.ALSO_INVERTED to true
    )

    private val fastDecodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)
    )

    /** 生成锐利高清二维码（整数像素放大 + 2 模块白边静区，ECC L） */
    fun generateQrBitmap(text: String, dimension: Int = 840): Bitmap? {
        if (text.isEmpty()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                EncodeHintType.MARGIN to 0
            )
            val rawMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 1, 1, hints)
            val modules = rawMatrix.width
            if (modules <= 0 || rawMatrix.height <= 0) return null
            val quietModules = 4
            val totalModules = modules + quietModules * 2
            val modulePixels = maxOf(1, dimension / totalModules)
            val side = totalModules * modulePixels
            val pixels = IntArray(side * side) { Color.WHITE }
            for (my in 0 until modules) {
                for (mx in 0 until modules) {
                    if (rawMatrix.get(mx, my)) {
                        val startX = (mx + quietModules) * modulePixels
                        val startY = (my + quietModules) * modulePixels
                        for (dy in 0 until modulePixels) {
                            val rowOffset = (startY + dy) * side + startX
                            for (dx in 0 until modulePixels) {
                                pixels[rowOffset + dx] = Color.BLACK
                            }
                        }
                    }
                }
            }
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, side, 0, 0, side, side)
            }
        }.getOrNull()
    }

    /** 渲染可保存、可转发的课表二维码卡片图（1080×1360） */
    fun renderShareCard(
        qrBitmap: Bitmap,
        nickname: String,
        semesterName: String,
        contentLabel: String
    ): Bitmap {
        val cardWidth = 1080
        val cardHeight = 1360
        val bitmap = Bitmap.createBitmap(cardWidth, cardHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 柔和灰底
        canvas.drawColor(Color.rgb(245, 247, 250))

        // 白色圆角卡片
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(64f, 64f, cardWidth - 64f, cardHeight - 64f), 48f, 48f, cardPaint)

        // 标题
        val displayName = nickname.trim()
        val titleText = if (displayName.isEmpty()) "我的课表" else "${displayName}的课表"
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(26, 31, 41)
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(titleText, cardWidth / 2f, 168f, titlePaint)

        // 副标题
        val subtitleText = "$semesterName · $contentLabel"
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(107, 117, 133)
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(subtitleText, cardWidth / 2f, 224f, subtitlePaint)

        // 锐利二维码
        val qrSide = 780
        val left = (cardWidth - qrSide) / 2
        val top = 278
        val qrPaint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
        canvas.drawBitmap(qrBitmap, null, Rect(left, top, left + qrSide, top + qrSide), qrPaint)

        // 底部提示
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(115, 125, 140)
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("使用 XATune（iOS 1.1.10 / Android 1.1.14 及以上）扫码或从相册导入", cardWidth / 2f, 1156f, footerPaint)

        return bitmap
    }

    /** 实时相机 YUV 帧快速识别（返回完整 Result 以读取二维码定位点；单码失败时回退 MultiReader 避免高密度码伪定位点干扰） */
    fun decodeFromYuv(
        yPlane: ByteArray,
        width: Int,
        height: Int
    ): Result? {
        val source = PlanarYUVLuminanceSource(yPlane, width, height, 0, 0, width, height, false)
        val hybrid = BinaryBitmap(HybridBinarizer(source))
        val reader = QRCodeReader()
        runCatching { reader.decode(hybrid, fastDecodeHints) }.getOrNull()?.let { return it }
        runCatching {
            QRCodeMultiReader().decodeMultiple(hybrid, fastDecodeHints)
        }.getOrNull()?.let { results ->
            results.firstOrNull { it.text?.trim()?.startsWith(com.xatune.app.model.TimetableShareCodec.PREFIX) == true }?.let { return it }
            results.firstOrNull()?.let { return it }
        }
        val global = BinaryBitmap(GlobalHistogramBinarizer(source))
        runCatching {
            reader.reset()
            reader.decode(global, fastDecodeHints)
        }.getOrNull()?.let { return it }
        return runCatching {
            QRCodeMultiReader().decodeMultiple(global, fastDecodeHints)
        }.getOrNull()?.let { results ->
            results.firstOrNull { it.text?.trim()?.startsWith(com.xatune.app.model.TimetableShareCodec.PREFIX) == true }
                ?: results.firstOrNull()
        }
    }

    /** 从任意 Bitmap 解码二维码内容列表（多重二值化 + 多尺度回退，适配截屏、暗色模式与实拍图） */
    fun decodeQrStrings(bitmap: Bitmap): List<String> {
        val candidates = mutableListOf<Bitmap>()
        try {
            val scaledPrimary = scaleDownIfNeeded(bitmap, 1600)
            if (scaledPrimary !== bitmap) candidates.add(scaledPrimary)
            decodeFromBitmapSingle(scaledPrimary).takeIf { it.isNotEmpty() }?.let { return it }

            val scaledMedium = scaleDownIfNeeded(bitmap, 900)
            if (scaledMedium !== bitmap && scaledMedium !== scaledPrimary) {
                candidates.add(scaledMedium)
                decodeFromBitmapSingle(scaledMedium).takeIf { it.isNotEmpty() }?.let { return it }
            }

            // 尝试中心 72% 区域裁剪（适配带大片背景或聊天界面截图）
            val base = scaledPrimary
            if (base.width >= 300 && base.height >= 300) {
                val cropW = (base.width * 0.72f).toInt()
                val cropH = (base.height * 0.72f).toInt()
                val cropX = (base.width - cropW) / 2
                val cropY = (base.height - cropH) / 2
                val cropped = Bitmap.createBitmap(base, cropX, cropY, cropW, cropH)
                candidates.add(cropped)
                decodeFromBitmapSingle(cropped).takeIf { it.isNotEmpty() }?.let { return it }
            }
            return emptyList()
        } finally {
            candidates.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun decodeFromBitmapSingle(bitmap: Bitmap): List<String> {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return emptyList()
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source: LuminanceSource = RGBLuminanceSource(w, h, pixels)

        val found = linkedSetOf<String>()
        val hybrid = BinaryBitmap(HybridBinarizer(source))
        val global = BinaryBitmap(GlobalHistogramBinarizer(source))

        runCatching {
            QRCodeMultiReader().decodeMultiple(hybrid, decodeHints)
                .mapNotNull { it.text?.takeIf(String::isNotEmpty) }
                .forEach { found.add(it) }
        }
        if (found.isNotEmpty()) return found.toList()

        runCatching {
            QRCodeMultiReader().decodeMultiple(global, decodeHints)
                .mapNotNull { it.text?.takeIf(String::isNotEmpty) }
                .forEach { found.add(it) }
        }
        if (found.isNotEmpty()) return found.toList()

        runCatching {
            QRCodeReader().decode(hybrid, decodeHints)
                .text?.takeIf(String::isNotEmpty)?.let { found.add(it) }
        }
        if (found.isNotEmpty()) return found.toList()

        runCatching {
            QRCodeReader().decode(global, decodeHints)
                .text?.takeIf(String::isNotEmpty)?.let { found.add(it) }
        }
        if (found.isNotEmpty()) return found.toList()

        val pureHints = decodeHints + (DecodeHintType.PURE_BARCODE to true)
        runCatching {
            QRCodeReader().decode(hybrid, pureHints)
                .text?.takeIf(String::isNotEmpty)?.let { found.add(it) }
        }
        return found.toList()
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxSide: Int): Bitmap {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / maxDim.toFloat()
        val targetW = maxOf(1, (bitmap.width * ratio).toInt())
        val targetH = maxOf(1, (bitmap.height * ratio).toInt())
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    /** 从系统 Photo Picker 返回的 Uri 异步读取并识别二维码（无需存储权限） */
    suspend fun decodeQrStringsFromUri(context: Context, uri: Uri): List<String> = withContext(Dispatchers.Default) {
        val bitmap = decodeSampledBitmap(context, uri, 2048) ?: return@withContext emptyList()
        try {
            decodeQrStrings(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun decodeSampledBitmap(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        }.getOrNull()
    }

    /** 通过系统分享面板转发课表二维码卡片图片 */
    suspend fun shareQrCard(context: Context, bitmap: Bitmap, title: String): Boolean {
        val uri = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "share_qr").apply { mkdirs() }
                val file = File(dir, "xatune-timetable-qr.png")
                FileOutputStream(file).use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                    out.flush()
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
        } ?: return false

        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, title)
                clipData = ClipData.newUri(context.contentResolver, title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    /** 保存课表二维码卡片图片到系统相册 */
    internal suspend fun saveQrCardToGallery(context: Context, bitmap: Bitmap): SaveRewardQrResult =
        withContext(Dispatchers.IO) {
            if (SupportActions.needsLegacyStoragePermission(context)) {
                return@withContext SaveRewardQrResult.NEEDS_PERMISSION
            }
            val bytes = runCatching {
                ByteArrayOutputStream().use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                    out.toByteArray()
                }
            }.getOrNull() ?: return@withContext SaveRewardQrResult.FAILED

            val filename = "XATune_Timetable_QR_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${SupportActions.GALLERY_SUBDIR}")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = runCatching {
                    resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                }.getOrNull() ?: return@withContext SaveRewardQrResult.FAILED
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open gallery output stream")
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                    SaveRewardQrResult.SAVED
                } catch (_: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    SaveRewardQrResult.FAILED
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    val dir = File(baseDir, SupportActions.GALLERY_SUBDIR)
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, filename)
                    FileOutputStream(file).use { out ->
                        out.write(bytes)
                        out.flush()
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                    SaveRewardQrResult.SAVED
                }.getOrElse { SaveRewardQrResult.FAILED }
            }
        }
}
