package com.simplemodding.quest

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Colours from the Simple Modding ADB Tool design system.
private val Ink = Color(0xFF111214)
private val Surface100 = Color(0xFF1F2123)
private val Surface200 = Color(0xFF2C2F32)
private val Surface300 = Color(0xFF3A3D41)
private val Surface400 = Color(0xFF54585D)
private val TextPrimary = Color(0xFFD0D2D5)
private val TextMuted = Color(0xFFB4B7BC)
private val Accent = Color(0xFF3DDC84)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = Ink, background = Ink, surface = Surface100)) {
                QuestScreen()
            }
        }
    }
}

private fun Modifier.stripes(): Modifier = drawBehind {
    val stops = arrayOf(
        0f to Surface100, 0.25f to Surface100,
        0.25f to Surface200, 0.5f to Surface200,
        0.5f to Surface300, 0.75f to Surface300,
        0.75f to Surface400, 1f to Surface400,
    )
    drawRect(Brush.linearGradient(*stops, start = Offset.Zero, end = Offset(size.width, size.width * 0.12f)))
}

@Composable
private fun QuestScreen() {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }

    fun show(text: String) {
        message = text
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Row(
            Modifier.fillMaxWidth().stripes().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.logo),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text("SIMPLE MODDING", color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 24.sp, letterSpacing = 0.5.sp)
                Text("Android Settings for Quest", color = TextMuted, fontSize = 15.sp)
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("Open Android Settings", color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 32.sp)
                Text(
                    "The Quest menu hides the normal Android Settings. This opens it the same way Lightning Launcher does.",
                    color = TextMuted,
                    fontSize = 18.sp,
                    lineHeight = 26.sp,
                )

                Button(
                    onClick = { show(SettingsLauncher.openAndroidSettings(context)) },
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink),
                ) {
                    Text("Open Android Settings", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                }

                OutlinedButton(
                    onClick = { show(SettingsLauncher.openViaAppInfo(context)) },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Surface400),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                ) {
                    Text("Open the Settings info page", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                }

                OutlinedButton(
                    onClick = { show(SettingsLauncher.openDeveloperOptions(context)) },
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Surface400),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                ) {
                    Text("Try Developer options", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                }

                message?.let {
                    Box(
                        Modifier.fillMaxWidth()
                            .background(Surface100, RoundedCornerShape(12.dp))
                            .border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .padding(18.dp),
                    ) {
                        Text(it, color = TextPrimary, fontSize = 18.sp, lineHeight = 26.sp)
                    }
                }

                Column(
                    Modifier.fillMaxWidth()
                        .background(Surface100, RoundedCornerShape(12.dp))
                        .border(1.dp, Surface300, RoundedCornerShape(12.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("If a small info window opens", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        "That is the Settings app's info page. It is the way in. Click \"Open\" on it and Android Settings will start.",
                        color = TextMuted,
                        fontSize = 16.sp,
                        lineHeight = 23.sp,
                    )
                }
            }
        }
    }
}
