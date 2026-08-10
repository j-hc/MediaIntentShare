package com.jhc.mediaintentshare

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class IntentHandlerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        if (Intent.ACTION_VIEW == intent.action) {
            var uriString = intent.toUri(0).toString()

            val extraHeaders = intent.extras?.getStringArray("headers")?.joinToString("&")
            if (!extraHeaders.isNullOrEmpty()) {
                uriString += ";headers=" + URLEncoder.encode(
                    extraHeaders,
                    StandardCharsets.UTF_8.toString()
                )
            }
            val sendIntent = Intent(this, TcpClientService::class.java).apply {
                action = "SEND_DATA"
                putExtra("command", TcpClientService.CMD_INTENT_SHARE)
                putExtra("data", uriString)
            }
            ContextCompat.startForegroundService(this, sendIntent)

            Log.d("MediaIntentShare", "Intent catch: '$uriString'")
        }
    }
}
