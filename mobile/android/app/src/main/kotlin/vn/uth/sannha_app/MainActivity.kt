package vn.uth.sannha_app

import android.content.Intent
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * Hands `sannha://login?code=...` links (the end of Google sign-in, see lib/google_login.dart) to
 * Flutter: at start through "initialLink", later through "link".
 */
class MainActivity : FlutterActivity() {
    private var links: MethodChannel? = null
    private var initialLink: String? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        initialLink = loginLink(intent)
        links = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "vn.uth.sannha/links").also {
            it.setMethodCallHandler { call, result ->
                if (call.method == "initialLink") {
                    result.success(initialLink)
                    initialLink = null
                } else {
                    result.notImplemented()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val link = loginLink(intent) ?: return
        val channel = links
        if (channel != null) channel.invokeMethod("link", link) else initialLink = link
    }

    private fun loginLink(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (intent.action != Intent.ACTION_VIEW || data.scheme != "sannha" || data.host != "login") return null
        return data.toString()
    }
}
