package com.xatune.app.platform

import android.Manifest
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.xatune.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

internal enum class WechatLaunchResult {
    OPENED_SCANNER,
    OPENED_HOME,
    NOT_INSTALLED,
    FAILED
}

internal enum class SaveRewardQrResult {
    SAVED,
    NEEDS_PERMISSION,
    FAILED
}

internal object SupportActions {
    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val WECHAT_LAUNCHER_ACTIVITY = "com.tencent.mm.ui.LauncherUI"
    const val WECHAT_SCAN_SHORTCUT_EXTRA = "LauncherUI.From.Scaner.Shortcut"
    const val GALLERY_SUBDIR = "XATune"

    fun buildWechatScanIntent(): Intent = Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
        component = ComponentName(WECHAT_PACKAGE, WECHAT_LAUNCHER_ACTIVITY)
        putExtra(WECHAT_SCAN_SHORTCUT_EXTRA, true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    fun needsLegacyStoragePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != PackageManager.PERMISSION_GRANTED
    }

    internal fun dispatchWechatLaunch(
        hasHomeIntent: Boolean,
        tryStartScanner: () -> Boolean,
        tryStartHome: () -> Boolean
    ): WechatLaunchResult {
        if (!hasHomeIntent) return WechatLaunchResult.NOT_INSTALLED
        if (tryStartScanner()) return WechatLaunchResult.OPENED_SCANNER
        if (tryStartHome()) return WechatLaunchResult.OPENED_HOME
        return WechatLaunchResult.FAILED
    }

    fun openWechat(context: Context): WechatLaunchResult {
        val homeIntent = context.packageManager.getLaunchIntentForPackage(WECHAT_PACKAGE)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return dispatchWechatLaunch(
            hasHomeIntent = homeIntent != null,
            tryStartScanner = {
                runCatching {
                    context.startActivity(buildWechatScanIntent())
                }.isSuccess
            },
            tryStartHome = {
                val target = homeIntent ?: return@dispatchWechatLaunch false
                runCatching {
                    context.startActivity(target)
                }.isSuccess
            }
        )
    }

    suspend fun saveRewardQrToGallery(context: Context): SaveRewardQrResult = withContext(Dispatchers.IO) {
        if (needsLegacyStoragePermission(context)) return@withContext SaveRewardQrResult.NEEDS_PERMISSION
        val bytes = runCatching {
            val bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.wechat_reward_qr)
                ?: return@runCatching null
            try {
                ByteArrayOutputStream().use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out))
                    out.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        }.getOrNull() ?: return@withContext SaveRewardQrResult.FAILED
        val filename = "XATune_WeChat_Support_${System.currentTimeMillis()}.jpg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStoreQ(context, filename, bytes)
        } else {
            saveLegacyPictures(context, filename, bytes)
        }
    }

    private fun saveViaMediaStoreQ(context: Context, filename: String, bytes: ByteArray): SaveRewardQrResult {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$GALLERY_SUBDIR")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return SaveRewardQrResult.FAILED
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Unable to open gallery output stream")
            val completed = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, completed, null, null)
            SaveRewardQrResult.SAVED
        } catch (_: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            SaveRewardQrResult.FAILED
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacyPictures(context: Context, filename: String, bytes: ByteArray): SaveRewardQrResult {
        return runCatching {
            val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val dir = File(baseDir, GALLERY_SUBDIR)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, filename)
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
            SaveRewardQrResult.SAVED
        }.getOrElse { SaveRewardQrResult.FAILED }
    }
}
