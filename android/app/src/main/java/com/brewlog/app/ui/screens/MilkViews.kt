package com.brewlog.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brewlog.app.LocalContainer
import com.brewlog.app.domain.MilkStep
import com.brewlog.app.domain.grams
import com.brewlog.app.domain.tr
import com.brewlog.app.machine.MachineStatus
import com.brewlog.app.ui.components.MilkPitcher
import com.brewlog.app.ui.components.PITCHER_RATIO
import com.brewlog.app.ui.theme.GoodGreen
import com.brewlog.app.ui.theme.WarnOrange

/** "Milk drink" as a switch. The whole row switches, so TalkBack reads it together with its title. */
@Composable
internal fun MilkToggle(checked: Boolean, onChange: (Boolean) -> Unit, title: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = title)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * Pitcher on the scale, tare, pour the milk to the recipe's amount: before the shot, or after it while the machine
 * heats up for steam. [onDone] gets the milk, or null when it was skipped.
 */
@Composable
internal fun MilkStepScreen(target: Double, steaming: Boolean, onCancel: () -> Unit, onDone: (Double?) -> Unit) {
    val container = LocalContainer.current
    val scaleReady by container.scale.ready.collectAsStateWithLifecycle()
    val scaleWeight by container.scale.weight.collectAsStateWithLifecycle()
    val machine by container.machine.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(settings.keepAwake) {
        view.keepScreenOn = settings.keepAwake
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onCancel)
    MilkStepContent(
        target = target,
        // The phone's scale, or the one connected to GaggiMate.
        weight = when {
            scaleReady -> scaleWeight
            machine.isConnected && machine.status.hasWeight -> machine.status.weight
            else -> null
        },
        steam = machine.status.takeIf { steaming },
        onTare = {
            if (scaleReady) container.scale.tare() else container.machine.tareScale()
            container.haptics.tap()
        },
        onDone = onDone,
    )
}

/** [steam]: the machine that heats up for steam meanwhile. */
@Composable
internal fun MilkStepContent(target: Double, weight: Double?, steam: MachineStatus?, onTare: () -> Unit, onDone: (Double?) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Opacity, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(tr("Weigh the milk"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            if (weight == null) {
                Text(tr("No scale connected. Pour {amount} of milk.", "amount" to target.grams()), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(tr("Pitcher on the scale, tare, then pour to {amount}.", "amount" to target.grams()), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Gives way on a small phone.
                MilkPitcher(MilkStep.progress(weight, target).toFloat(), weight.grams(), reached = weight >= target - MilkStep.REACHED_WITHIN,
                    label = tr("Weigh the milk"), modifier = Modifier.weight(1f, fill = false).heightIn(max = 220.dp).aspectRatio(PITCHER_RATIO))
                ActionTile(tr("Tare"), Icons.Filled.VerticalAlignBottom, Modifier.width(200.dp), tinted = true, onClick = onTare)
            }
            if (steam != null) SteamStatus(steam)
        }
        PrimaryButton(tr("Done"), modifier = Modifier.widthIn(max = 560.dp)) { onDone(weight?.let(MilkStep::recorded)) }
        TextButton(onClick = { onDone(null) }) { Text(tr("Skip"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun SteamStatus(status: MachineStatus) {
    val temperature = status.temperature
    val target = status.targetTemperature?.takeIf { it > 0 }
    val ready = temperature != null && target != null && temperature >= target - 2
    val color = if (ready) GoodGreen else WarnOrange
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ready) Icons.Filled.CheckCircle else Icons.Filled.LocalFireDepartment, null, Modifier.size(20.dp), tint = color)
        Spacer(Modifier.width(6.dp))
        val heating = if (temperature != null && target != null) " · ${temperature.toInt()} / ${target.toInt()} °C" else ""
        Text(if (ready) tr("Steam ready") else tr("Steam heating") + heating, color = color, fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium)
    }
}
