package com.saitech.credaerp.credaerp_assistant

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

import io.flutter.embedding.android.FlutterActivity

class MainActivity : FlutterActivity() {
    private val channel = "credaerp/whatsapp"
    private val updaterChannel = "credaerp/assistant_updater"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channel).setMethodCallHandler { call, result ->
            if (call.method != "shareProvisionalPdf") {
                result.notImplemented()
                return@setMethodCallHandler
            }
            try {
                val bytes = call.argument<ByteArray>("bytes") ?: throw IllegalArgumentException("PDF bytes missing")
                val filename = call.argument<String>("filename") ?: "CredaERP-Provisional.pdf"
                val phone = call.argument<String>("phone") ?: ""
                val message = call.argument<String>("message") ?: ""
                val file = File(cacheDir, filename).apply { writeBytes(bytes) }
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                val packageName = when {
                    isInstalled("com.whatsapp.w4b") -> "com.whatsapp.w4b"
                    isInstalled("com.whatsapp") -> "com.whatsapp"
                    else -> throw IllegalStateException("WhatsApp is not installed")
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    setPackage(packageName)
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, message)
                    putExtra("jid", "$phone@s.whatsapp.net")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newRawUri("CredaERP provisional bill", uri)
                }
                startActivity(intent)
                result.success(true)
            } catch (e: Exception) {
                result.error("WHATSAPP_SHARE_FAILED", e.message, null)
            }
        }
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, updaterChannel).setMethodCallHandler { call, result ->
            when (call.method) {
                "getAppVersion" -> try {
                    val info = packageManager.getPackageInfo(packageName, 0)
                    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
                    result.success(mapOf("versionName" to (info.versionName ?: "1.0.0"), "versionCode" to code))
                } catch (e: Exception) { result.error("VERSION_ERROR", e.message, null) }
                "canRequestPackageInstalls" -> result.success(Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())
                "openInstallPermissionSetting" -> try {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply { data = Uri.parse("package:$packageName") })
                    result.success(true)
                } catch (e: Exception) { result.error("SETTING_FAILED", e.message, null) }
                "installApk" -> {
                    val path = call.argument<String>("filePath")
                    val file = path?.let(::File)
                    if (file == null || !file.exists() || !file.canRead() || file.length() == 0L) {
                        result.error("FILE_NOT_FOUND", "APK file does not exist or cannot be read", null)
                    } else try {
                        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                        startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                        result.success(true)
                    } catch (e: Exception) { result.error("INSTALL_FAILED", e.message, null) }
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun isInstalled(packageName: String): Boolean = try {
        packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) { false }
}
