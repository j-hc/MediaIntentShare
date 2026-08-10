package com.jhc.mediaintentshare

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.jhc.mediaintentshare.ui.theme.MediaIntentShareTheme

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            startServiceIfNeeded()
        } else {
            Toast.makeText(this, "Notification permission denied. Service might not show properly.", Toast.LENGTH_SHORT).show()
            startServiceIfNeeded()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MediaIntentShareTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    SettingsScreen(
                        onSave = { host, port ->
                            saveSettings(host, port)
                            restartService()
                        },
                        onSendCommand = { command, data ->
                            val sendIntent = Intent(this, TcpClientService::class.java).apply {
                                action = "SEND_DATA"
                                putExtra("command", command)
                                putExtra("data", data)
                            }
                            ContextCompat.startForegroundService(this, sendIntent)
                        }
                    )
                }
            }
        }

        checkPermissionsAndStart()
    }

    private fun checkPermissionsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startServiceIfNeeded()
            }
        } else {
            startServiceIfNeeded()
        }
    }

    private fun startServiceIfNeeded() {
        val serviceIntent = Intent(this, TcpClientService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)
    }

    private fun restartService() {
        val stopIntent = Intent(this, TcpClientService::class.java).apply {
            action = "STOP_SERVICE"
        }
        startService(stopIntent)

        Handler(Looper.getMainLooper()).postDelayed({
            startServiceIfNeeded()
        }, 500)
    }

    private fun saveSettings(host: String, port: Int) {
        val prefs = getSharedPreferences("TcpPrefs", MODE_PRIVATE)
        prefs.edit().apply {
            putString("host", host)
            putInt("port", port)
            apply()
        }
        Toast.makeText(this, "Settings saved. Restarting service...", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun SettingsScreen(onSave: (String, Int) -> Unit, onSendCommand: (Int, String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("TcpPrefs", Context.MODE_PRIVATE) }
    
    var host by remember { mutableStateOf(prefs.getString("host", "127.0.0.1") ?: "") }
    var portString by remember { mutableStateOf(prefs.getInt("port", 7070).let { if (it == -1) "" else it.toString() }) }
    var url by remember { mutableStateOf("") }
    var volume by remember { mutableFloatStateOf(50f) }
    var positionPercent by remember { mutableFloatStateOf(0f) }
    var timeString by remember { mutableStateOf("00:00:00") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
//        verticalArrangement = Arrangement.Center
    ) {
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("Host Address") },
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            singleLine = true,
            leadingIcon = {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_menu_send),
                    contentDescription = null
                )
            }
        )

        OutlinedTextField(
            value = portString,
            onValueChange = { portString = it },
            label = { Text("Port Number") },
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            leadingIcon = {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_dialog_map),
                    contentDescription = null
                )
            }
        )

        Button(
            onClick = {
                val hostTrimmed = host.trim()
                val port = portString.trim().toIntOrNull()

                if (hostTrimmed.isEmpty() || port == null) {
                    Toast.makeText(context, "Enter both a valid host and port", Toast.LENGTH_SHORT).show()
                } else {
                    onSave(hostTrimmed, port)
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Text("Save and Connect")
        }

        Spacer(modifier = Modifier.height(32.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(32.dp))

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("URL") },
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            singleLine = true,
            leadingIcon = {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_menu_share),
                    contentDescription = null
                )
            }
        )

        Button(
            onClick = {
                if (url.isNotBlank()) {
                    onSendCommand(TcpClientService.CMD_MANUAL_SEND, url)
                } else {
                    Toast.makeText(context, "Enter a URL to send", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp)
        ) {
            Text("Send")
        }

        Spacer(modifier = Modifier.height(32.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        Text("Position", style = MaterialTheme.typography.labelLarge)
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = timeString,
                onValueChange = { timeString = it },
                label = { Text("h:m:s") },
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Button(
                onClick = {
                    val totalSeconds = parseTime(timeString)
                    if (totalSeconds != null) {
                        onSendCommand(TcpClientService.CMD_SEEK_TO, totalSeconds.toString())
                    } else {
                        Toast.makeText(context, "Invalid time format. Use H:M:S", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.height(56.dp)
            ) {
                Text("Seek")
            }
        }

        Slider(
            value = positionPercent,
            onValueChange = { positionPercent = it },
            onValueChangeFinished = {
                onSendCommand(TcpClientService.CMD_SEEK_PERCENT, positionPercent.toInt().toString())
            },
            valueRange = 0f..100f,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        Text("Volume: ${volume.toInt()}%", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = volume,
            onValueChange = { volume = it },
            onValueChangeFinished = {
                onSendCommand(TcpClientService.CMD_VOLUME, volume.toInt().toString())
            },
            valueRange = 0f..100f,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onSendCommand(TcpClientService.CMD_SEEK_BACKWARD, "") }) {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_media_rew),
                    contentDescription = "Seek Backward"
                )
            }
            IconButton(onClick = { onSendCommand(TcpClientService.CMD_STOP, "") }) {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_menu_close_clear_cancel),
                    contentDescription = "Stop"
                )
            }
            IconButton(onClick = { onSendCommand(TcpClientService.CMD_PAUSE, "") }) {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_media_pause),
                    contentDescription = "Pause"
                )
            }
            IconButton(onClick = { onSendCommand(TcpClientService.CMD_RESUME, "") }) {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_media_play),
                    contentDescription = "Resume"
                )
            }
            IconButton(onClick = { onSendCommand(TcpClientService.CMD_SEEK_FORWARD, "") }) {
                Icon(
                    painter = painterResource(id = android.R.drawable.ic_media_ff),
                    contentDescription = "Seek Forward"
                )
            }
        }
    }
}

fun parseTime(time: String): Int? {
    return try {
        val parts = time.split(":").map { it.trim().toInt() }
        when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
