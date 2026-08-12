package com.jarvis.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.ai.core.Jarvis
import com.jarvis.ai.core.Orchestrator
import com.jarvis.ai.service.JarvisAccessibilityService
import com.jarvis.ai.service.JarvisForegroundService
import com.jarvis.ai.ui.JarvisBg
import com.jarvis.ai.ui.JarvisBlue
import com.jarvis.ai.ui.JarvisCyan
import com.jarvis.ai.ui.JarvisGreen
import com.jarvis.ai.ui.JarvisMuted
import com.jarvis.ai.ui.JarvisRed
import com.jarvis.ai.ui.JarvisSurface
import com.jarvis.ai.ui.JarvisText
import com.jarvis.ai.ui.JarvisTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JarvisTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = JarvisBg) {
                    HomeScreen()
                }
            }
        }
    }
}

/* ----------------------------- Permissions ----------------------------- */

private fun overlayGranted(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

private fun micGranted(ctx: Context): Boolean =
    ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

private fun notifGranted(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
}

private fun accessibilityGranted(ctx: Context): Boolean {
    val expected = ctx.packageName + "/" + JarvisAccessibilityService::class.java.name
    val enabled = Settings.Secure.getString(
        ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
}

/* ------------------------------- UI ------------------------------------ */

@Composable
private fun HomeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var refresh by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }

    // Rafraîchit l'état des permissions au retour dans l'app
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh++ }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refresh++ }

    // Recalcule à chaque tick
    val overlayOk = remember(refresh) { overlayGranted(ctx) }
    val accessOk = remember(refresh) { accessibilityGranted(ctx) }
    val micOk = remember(refresh) { micGranted(ctx) }
    val notifOk = remember(refresh) { notifGranted(ctx) }
    val keyOk = remember(refresh) { Jarvis.config.hasKey }

    val allReady = overlayOk && accessOk && micOk && keyOk

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(12.dp))
        JarvisOrb(active = running && allReady)
        Spacer(Modifier.height(14.dp))
        Text(
            "JARVIS",
            color = JarvisText,
            fontSize = 34.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 8.sp
        )
        Text(
            if (running && allReady) "En ligne · à l'écoute"
            else if (allReady) "Prêt — appuie sur Activer"
            else "Configuration requise",
            color = if (allReady) JarvisCyan else JarvisMuted,
            fontSize = 13.sp,
            letterSpacing = 1.sp
        )

        Spacer(Modifier.height(24.dp))

        // Bouton principal
        Button(
            onClick = {
                if (running) {
                    JarvisForegroundService.stop(ctx)
                    running = false
                } else {
                    JarvisForegroundService.start(ctx)
                    running = true
                }
            },
            enabled = allReady,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) JarvisRed else JarvisCyan,
                contentColor = JarvisBg,
                disabledContainerColor = JarvisSurface,
                disabledContentColor = JarvisMuted
            )
        ) {
            Text(
                if (running) "Arrêter Jarvis" else "Activer Jarvis",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        }

        Spacer(Modifier.height(24.dp))

        SectionTitle("Configuration")
        Spacer(Modifier.height(10.dp))

        StatusCard(
            title = "Clé IA (Groq)",
            subtitle = if (keyOk) "Clé détectée · gratuit" else "Aucune clé — voir réglages",
            ok = keyOk
        )
        StatusCard(
            title = "Superposition à l'écran",
            subtitle = "Affiche la bulle Jarvis par-dessus les apps",
            ok = overlayOk,
            action = if (!overlayOk) "Autoriser" else null,
            onAction = {
                val i = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + ctx.packageName)
                )
                ctx.startActivity(i)
            }
        )
        StatusCard(
            title = "Accessibilité (voir & agir)",
            subtitle = "Lit l'écran et exécute les actions",
            ok = accessOk,
            action = if (!accessOk) "Activer" else null,
            onAction = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        )
        StatusCard(
            title = "Microphone",
            subtitle = "Pour t'entendre parler",
            ok = micOk,
            action = if (!micOk) "Autoriser" else null,
            onAction = { micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) }
        )
        StatusCard(
            title = "Notifications",
            subtitle = "Garde Jarvis actif en arrière-plan",
            ok = notifOk,
            action = if (!notifOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Autoriser" else null,
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        )

        Spacer(Modifier.height(20.dp))
        SettingsCard(onSaved = { refresh++ })

        Spacer(Modifier.height(20.dp))
        SectionTitle("Tester une commande")
        Spacer(Modifier.height(10.dp))
        TestConsole(onSend = { text, setResult ->
            scope.launch {
                setResult("…")
                val summary = Orchestrator.process(text, allowVision = false)
                setResult(summary)
            }
        })

        Spacer(Modifier.height(28.dp))
        Text(
            "Astuce : une fois activé, appuie sur la bulle bleue puis parle.\n" +
                "« Ouvre YouTube », « Cherche la météo à Paris », « Que vois-tu à l'écran ? »",
            color = JarvisMuted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = JarvisMuted,
        fontSize = 12.sp,
        letterSpacing = 2.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun StatusCard(
    title: String,
    subtitle: String,
    ok: Boolean,
    action: String? = null,
    onAction: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (ok) JarvisGreen else JarvisRed)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = JarvisText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = JarvisMuted, fontSize = 12.sp)
            }
            if (action != null) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp)
                ) { Text(action, color = JarvisCyan, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
private fun SettingsCard(onSaved: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(Jarvis.config.groqKey) }
    var textModel by remember { mutableStateOf(Jarvis.config.textModel) }
    var visionModel by remember { mutableStateOf(Jarvis.config.visionModel) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisSurface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Réglages avancés", color = JarvisText, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Fermer" else "Ouvrir", color = JarvisCyan)
                }
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Field("Clé Groq (gsk_...)", key) { key = it }
                Field("Modèle texte", textModel) { textModel = it }
                Field("Modèle vision", visionModel) { visionModel = it }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        Jarvis.config.groqKey = key
                        Jarvis.config.textModel = textModel
                        Jarvis.config.visionModel = visionModel
                        onSaved()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisBlue, contentColor = Color.White
                    )
                ) { Text("Enregistrer") }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, color = JarvisMuted) },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
    )
}

@Composable
private fun TestConsole(onSend: (String, (String) -> Unit) -> Unit) {
    var input by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisSurface)
    ) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Écris une commande à tester", color = JarvisMuted) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { if (input.isNotBlank()) onSend(input) { r -> result = r } },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisCyan, contentColor = JarvisBg
                )
            ) { Text("Envoyer à Jarvis", fontWeight = FontWeight.Bold) }
            if (result.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(result, color = JarvisText, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun JarvisOrb(active: Boolean) {
    val transition = rememberInfiniteTransition(label = "orb")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing)),
        label = "angle"
    )
    val angle2 by transition.animateFloat(
        initialValue = 360f, targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "angle2"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f, targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1700), repeatMode = RepeatMode.Reverse),
        label = "pulse"
    )

    val core = if (active) JarvisCyan else JarvisMuted

    androidx.compose.foundation.Canvas(modifier = Modifier.size(190.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val rMax = size.minDimension / 2f

        // Halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(core.copy(alpha = 0.22f), Color.Transparent),
                center = c, radius = rMax
            ),
            radius = rMax, center = c
        )
        // Noyau
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(core.copy(alpha = 0.9f), core.copy(alpha = 0.05f)),
                center = c, radius = rMax * 0.34f * pulse
            ),
            radius = rMax * 0.34f * pulse, center = c
        )
        // Anneaux tournants
        rotate(angle, pivot = c) {
            drawArc(
                color = core.copy(alpha = 0.9f),
                startAngle = 0f, sweepAngle = 110f, useCenter = false,
                topLeft = Offset(c.x - rMax * 0.72f, c.y - rMax * 0.72f),
                size = androidx.compose.ui.geometry.Size(rMax * 1.44f, rMax * 1.44f),
                style = Stroke(width = 6f, cap = StrokeCap.Round)
            )
        }
        rotate(angle2, pivot = c) {
            drawArc(
                color = JarvisBlue.copy(alpha = 0.8f),
                startAngle = 180f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(c.x - rMax * 0.9f, c.y - rMax * 0.9f),
                size = androidx.compose.ui.geometry.Size(rMax * 1.8f, rMax * 1.8f),
                style = Stroke(width = 3f, cap = StrokeCap.Round)
            )
        }
        drawCircle(
            color = core.copy(alpha = 0.5f),
            radius = rMax * 0.55f, center = c,
            style = Stroke(width = 1.5f)
        )
    }
}
