package com.cfsstudio.videoeditor

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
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
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFF4A9BFF), onPrimary = Color.White,
                secondaryContainer = Color(0xFF1B55B8), onSecondaryContainer = Color.White,
                background = Color(0xFF050914), surface = Color(0xFF0B1426)
            ) else lightColorScheme(
                primary = Color(0xFF1565D8),
                secondaryContainer = Color(0xFFCFE0FF), onSecondaryContainer = Color(0xFF06275C)
            )
            val top = if (dark) Color(0xFF0D2450) else Color(0xFFDCE9FF)
            MaterialTheme(colorScheme = colors) {
                Surface(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, colors.background))),
                    color = Color.Transparent, contentColor = colors.onBackground
                ) {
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
        val open = video
        if (open != null) {
            BackHandler { video = null }
            Column(Modifier.safeDrawingPadding().fillMaxSize()) {
                TextButton(onClick = { video = null }) { Text("‹ Home") }
                key(open, project) { Editor(open, project) }
            }
            return
        }
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val blue = Brush.horizontalGradient(listOf(Color(0xFF1246A8), Color(0xFF2F9BFF)))
            Column(Modifier.fillMaxWidth().background(blue, RoundedCornerShape(20.dp)).padding(20.dp)) {
                Text("Copyright Free Studio", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text("Edit only videos you own or have permission to use. Editing does not remove copyright.",
                    color = Color.White)
            }
            Button(onClick = { picker.launch(arrayOf("video/*")) }, Modifier.fillMaxWidth()) {
                Text("+ Create New Project")
            }
            LinkImport { project = null; video = it }
            FilledTonalButton(onClick = {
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
            History()
            settings()
        }
    }
}
