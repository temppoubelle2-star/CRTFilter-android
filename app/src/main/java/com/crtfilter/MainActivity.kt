package com.crtfilter

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF39FF88), background = Color(0xFF080D18))) {
                Surface(Modifier.fillMaxSize()) { Screen() }
            }
        }
    }
}

// clé, libellé, valeur par défaut
val sliders = listOf(
    Triple("scan", "Lignes de balayage", .5f),
    Triple("mask", "Masque RVB", .2f),
    Triple("vignette", "Vignettage", .5f),
    Triple("noise", "Grain", .1f),
    Triple("flicker", "Scintillement", .15f),
    Triple("roll", "Bande défilante", .2f),
    Triple("tintPower", "Force de la teinte", .2f)
)

@Composable
fun Screen() {
    val c = LocalContext.current
    val p = remember { prefs(c) }
    var on by remember { mutableStateOf(false) }
    var boot by remember { mutableStateOf(p.getBoolean("boot", true)) }
    var tint by remember { mutableIntStateOf(p.getInt("tint", 0)) }
    var version by remember { mutableIntStateOf(0) }
    val service = Intent(c, CrtService::class.java)
    fun start() { p.edit().putBoolean("on", true).apply(); c.startForegroundService(service); on = true }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }
    LaunchedEffect(Unit) {
        // Relance le filtre s'il était actif (après une mise à jour ou un arrêt forcé)
        if (p.getBoolean("on", false) && Settings.canDrawOverlays(c)) start()
        while (true) { on = p.getBoolean("on", false); delay(500) }
    }

    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("FILTRE CRT", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(if (on) "Activé" else "Désactivé")
            Switch(on, { wanted ->
                if (!wanted) {
                    p.edit().putBoolean("on", false).apply(); c.stopService(service); on = false
                } else if (!Settings.canDrawOverlays(c)) {
                    c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")))
                } else if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                else start()
            })
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Relancer au démarrage")
            Switch(boot, { boot = it; p.edit().putBoolean("boot", it).apply() })
        }
        key(version) {
            sliders.forEach { (k, label, def) ->
                var v by remember { mutableFloatStateOf(p.getFloat(k, def)) }
                Text("$label : ${(v * 100).toInt()} %")
                Slider(v, { v = it; p.edit().putFloat(k, it).apply() })
            }
            var step by remember { mutableFloatStateOf(p.getFloat("spacing", 4f)) }
            Text("Espacement des lignes : ${step.toInt()} px")
            Slider(step, { step = it; p.edit().putFloat("spacing", it).apply() }, valueRange = 2f..12f, steps = 9)
        }
        Text("Teinte du phosphore")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Aucune", "Verte", "Ambre").forEachIndexed { i, name ->
                FilterChip(tint == i, { tint = i; p.edit().putInt("tint", i).apply() }, { Text(name) })
            }
        }
        OutlinedButton({
            val e = p.edit()
            sliders.forEach { e.remove(it.first) }
            e.remove("spacing").remove("tint").apply()
            tint = 0; version++
        }) { Text("Réglages par défaut") }
    }
}
