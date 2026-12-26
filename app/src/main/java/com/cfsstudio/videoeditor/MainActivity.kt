package com.cfsstudio.videoeditor

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { getSharedPreferences("settings", MODE_PRIVATE) }
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
            val colors = if (!dark) lightColorScheme(primary = Color(0xFF1565D8)) else darkColorScheme(
                primary = Color(0xFF2F80FF), onPrimary = Color.White,
                background = Color.Black, surface = Color.Black
            )
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    Home {
                        Settings(dark) {
                            dark = it
                            prefs.edit().putBoolean("dark", it).apply()
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Home(settings: @Composable () -> Unit) {
        var video by remember { mutableStateOf<Uri?>(null) }
        var project by remember { mutableStateOf<org.json.JSONObject?>(null) }
        var recent by remember { mutableStateOf(listOf<org.json.JSONObject>()) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) {
                project = null
                video = it
            }
        }
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Copyright Free Studio", style = MaterialTheme.typography.headlineSmall)
            Text("Edit only videos you own or have permission to use. Editing does not remove copyright.")
            Button(onClick = { picker.launch(arrayOf("video/*")) }, Modifier.fillMaxWidth()) {
                Text("Import video")
            }
            LinkImport { project = null; video = it }
            OutlinedButton(onClick = {
                recent = getSharedPreferences("projects", MODE_PRIVATE).all.values
                    .map { org.json.JSONObject(it as String) }
            }) { Text("Recent projects") }
            recent.forEachIndexed { i, p ->
                TextButton(onClick = {
                    project = p
                    video = Uri.parse(p.getString("uri"))
                    recent = emptyList()
                }) {
                    Text("Project ${i + 1}: ${Uri.parse(p.getString("uri")).lastPathSegment}")
                }
            }
            video?.let { uri -> key(uri, project) { Editor(uri, project) } }
            History()
            settings()
        }
    }
}
