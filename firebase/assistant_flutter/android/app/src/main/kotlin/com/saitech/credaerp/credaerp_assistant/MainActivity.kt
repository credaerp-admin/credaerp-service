package com.saitech.credaerp.credaerp_assistant

import android.content.Intent
import androidx.core.content.FileProvider
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

import io.flutter.embedding.android.FlutterActivity

class MainActivity : FlutterActivity() {
    private val channel = "credaerp/whatsapp"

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
    }

    private fun isInstalled(packageName: String): Boolean = try {
        packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) { false }
}
