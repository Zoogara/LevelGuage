package com.example.levelgauge.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.levelgauge.Damping
import com.example.levelgauge.GaugeApp
import com.example.levelgauge.LevelStatus
import com.example.levelgauge.Settings
import com.example.levelgauge.ble.GaugeClient
import com.example.levelgauge.ble.GaugeConfig
import com.example.levelgauge.ble.GaugeState
import com.example.levelgauge.formatAngle
import com.example.levelgauge.levelStatus
import com.example.levelgauge.linkText
import com.example.levelgauge.pitchAdvice
import com.example.levelgauge.rollAdvice
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private val Green = Color(0xFF2E7D32)
private val Amber = Color(0xFFF9A825)
private val Red = Color(0xFFC62828)

private fun statusColor(s: LevelStatus) = when (s) {
    LevelStatus.LEVEL -> Green
    LevelStatus.CLOSE -> Amber
    LevelStatus.OFF -> Red
}

@Composable
fun LevelGaugeApp(client: GaugeClient, gauge: StateFlow<GaugeState>, settings: Settings) {
    val scheme: ColorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = scheme) {
        var tab by rememberSaveable { mutableStateOf(0) }
        var permsOk by remember { mutableStateOf(client.hasPermissions()) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permsOk = client.hasPermissions()
            if (permsOk) client.start(GaugeApp.OWNER)
        }
        LaunchedEffect(Unit) {
            if (!permsOk) launcher.launch(GaugeClient.requiredPermissions().toTypedArray())
        }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = {}, label = { Text("Gauge") })
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = {}, label = { Text("Setup") })
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                if (!permsOk) {
                    PermissionPrompt { launcher.launch(GaugeClient.requiredPermissions().toTypedArray()) }
                } else if (tab == 0) {
                    GaugeScreen(gauge, settings)
                } else {
                    SetupScreen(client, settings)
                }
            }
        }
    }
}

@Composable
private fun PermissionPrompt(onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Bluetooth permission is needed to talk to the level gauge.", textAlign = TextAlign.Center)
        Button(onClick = onGrant, modifier = Modifier.padding(top = 16.dp)) { Text("Grant permission") }
    }
}

@Composable
fun GaugeScreen(gauge: StateFlow<GaugeState>, settings: Settings) {
    val state by gauge.collectAsStateWithLifecycle()
    val flipRoll by settings.flipRoll.collectAsStateWithLifecycle()
    val flipPitch by settings.flipPitch.collectAsStateWithLifecycle()
    val cfg = state.config
    val angles = state.angles

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Wider than tall (landscape): cards side by side. Otherwise stacked.
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(linkText(state.link, state.message), style = MaterialTheme.typography.labelLarge)
            if (angles == null || cfg == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Waiting for data…", style = MaterialTheme.typography.titleMedium)
                }
            } else {
                val roll = if (flipRoll) -angles.rollDeg else angles.rollDeg
                val pitch = if (flipPitch) -angles.pitchDeg else angles.pitchDeg
                val cards: @Composable (Modifier, Modifier) -> Unit = { rollMod, pitchMod ->
                    GaugeCard(
                        "Roll (left / right)", formatAngle(roll),
                        rollAdvice(angles.rollDeg, cfg.wheelbaseCm, flipRoll),
                        levelStatus(roll, cfg.rollZoneCdeg / 100.0), rollMod,
                    )
                    GaugeCard(
                        "Pitch (nose / tail)", formatAngle(pitch),
                        pitchAdvice(angles.pitchDeg, cfg.drawbarCm, flipPitch),
                        levelStatus(pitch, cfg.pitchZoneCdeg / 100.0), pitchMod,
                    )
                }
                if (landscape) {
                    Row(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) { cards(Modifier.weight(1f).fillMaxHeight(), Modifier.weight(1f).fillMaxHeight()) }
                } else {
                    cards(Modifier.weight(1f), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GaugeCard(title: String, angle: String, advice: String, status: LevelStatus, modifier: Modifier) {
    // Dark text on amber, white on green and red, for contrast.
    val fg = if (status == LevelStatus.CLOSE) Color.Black else Color.White
    Column(
        modifier.fillMaxWidth().background(statusColor(status), RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = fg, fontSize = 18.sp)
        Text(angle, color = fg, fontSize = 64.sp, fontWeight = FontWeight.Bold)
        Text(advice, color = fg, fontSize = 26.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun SetupScreen(client: GaugeClient, settings: Settings) {
    val state by client.state.collectAsStateWithLifecycle()
    val flipRoll by settings.flipRoll.collectAsStateWithLifecycle()
    val flipPitch by settings.flipPitch.collectAsStateWithLifecycle()
    val damping by settings.damping.collectAsStateWithLifecycle()
    val cfg = state.config
    var confirmZero by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(linkText(state.link, state.message), style = MaterialTheme.typography.labelLarge)

        Text("Display (this phone)", style = MaterialTheme.typography.titleMedium)
        SwitchRow("Reverse roll direction", flipRoll, settings::setFlipRoll)
        SwitchRow("Reverse pitch direction", flipPitch, settings::setFlipPitch)
        Text("Damping (steadier numbers, slower response)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Damping.entries.forEach { d ->
                FilterChip(selected = damping == d, onClick = { settings.setDamping(d) }, label = { Text(d.label) })
            }
        }

        Text("Calibration (stored on the device)", style = MaterialTheme.typography.titleMedium)
        if (cfg == null) {
            Text("Connect to the gauge to edit calibration.")
        } else {
            ConfigForm(cfg) { client.writeConfig(it) }
            OutlinedButton(onClick = { confirmZero = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Zero angles now")
            }
            TextButton(onClick = { client.clearZero() }, modifier = Modifier.fillMaxWidth()) {
                Text("Clear zero offsets")
            }
        }
    }

    if (confirmZero) {
        AlertDialog(
            onDismissRequest = { confirmZero = false },
            title = { Text("Zero angles?") },
            text = {
                Text(
                    "Make sure the gauge is firmly mounted on a known level surface. " +
                        "The current roll and pitch will become 0.",
                )
            },
            confirmButton = {
                TextButton(onClick = { client.zeroNow(); confirmZero = false }) { Text("Zero") }
            },
            dismissButton = { TextButton(onClick = { confirmZero = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun fmtDeg(cdeg: Int) = String.format(Locale.US, "%.2f", cdeg / 100.0)

@Composable
private fun ConfigForm(cfg: GaugeConfig, onSave: (GaugeConfig) -> Unit) {
    // Re-seed the fields whenever the device reports a different config.
    var rollZone by remember(cfg) { mutableStateOf(fmtDeg(cfg.rollZoneCdeg)) }
    var pitchZone by remember(cfg) { mutableStateOf(fmtDeg(cfg.pitchZoneCdeg)) }
    var wheelbase by remember(cfg) { mutableStateOf(cfg.wheelbaseCm.toString()) }
    var drawbar by remember(cfg) { mutableStateOf(cfg.drawbarCm.toString()) }

    // Same limits the firmware enforces: zones up to 10 degrees, lengths up to 20 m.
    val parsed = run {
        val rz = rollZone.toDoubleOrNull()?.let { Math.round(it * 100).toInt() }
        val pz = pitchZone.toDoubleOrNull()?.let { Math.round(it * 100).toInt() }
        val wb = wheelbase.toIntOrNull()
        val db = drawbar.toIntOrNull()
        if (rz != null && pz != null && wb != null && db != null &&
            rz in 0..1000 && pz in 0..1000 && wb in 0..2000 && db in 0..2000
        ) GaugeConfig(rz, pz, wb, db) else null
    }

    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    Field("Roll level zone (± degrees)", rollZone, decimal) { rollZone = it }
    Field("Pitch level zone (± degrees)", pitchZone, decimal) { pitchZone = it }
    Field("Wheelbase / track width (cm)", wheelbase, number) { wheelbase = it }
    Field("Drawbar length (cm)", drawbar, number) { drawbar = it }
    Button(
        onClick = { parsed?.let(onSave) },
        enabled = parsed != null && parsed != cfg,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (parsed == null) "Check values" else "Save to device") }
}

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardOptions, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = keyboard,
        modifier = Modifier.fillMaxWidth(),
    )
}
