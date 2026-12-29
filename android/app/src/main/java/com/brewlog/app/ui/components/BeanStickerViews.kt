package com.brewlog.app.ui.components

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brewlog.app.LocalContainer
import com.brewlog.app.domain.Bean
import com.brewlog.app.domain.BeanSticker
import com.brewlog.app.domain.tr
import com.brewlog.app.tools.StickerWriter
import com.brewlog.app.ui.theme.GoodGreen

/** Phones without NFC don't get to see the stickers at all. */
@Composable
fun rememberHasNfc(): Boolean {
    val context = LocalContext.current
    return remember { NfcAdapter.getDefaultAdapter(context) != null }
}

private sealed interface Step {
    data object Waiting : Step
    /** Didn't work; the next touch tries again. */
    data class Failed(val why: String) : Step
    /** The sticker holds something else: only [sticker] may be written over after a yes. */
    data class Asking(val question: String, val sticker: List<Byte>) : Step
    data object Linked : Step
}

/** "Hold the sticker to your phone": writes the link to [bean] on the next sticker that comes close. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkStickerSheet(bean: Bean, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val adapter = remember { NfcAdapter.getDefaultAdapter(context) }
    var isOn by remember { mutableStateOf(adapter?.isEnabled == true) }
    var step by remember { mutableStateOf<Step>(Step.Waiting) }
    var mayReplace by remember { mutableStateOf<List<Byte>?>(null) }

    // Back from the system settings, NFC may be on.
    LifecycleResumeEffect(adapter) {
        isOn = adapter?.isEnabled == true
        onPauseOrDispose { }
    }

    /** Off the main thread. Returns null when there is nothing to do. */
    fun touched(tag: Tag): Step? {
        if (step == Step.Linked) return null
        val id = tag.id.toList()
        if (mayReplace != id) {
            when (val before = BeanSticker.before(StickerWriter.content(tag), bean.id, container.repository.data.value.beans)) {
                BeanSticker.Before.Free -> {}
                BeanSticker.Before.AlreadyLinked -> return Step.Linked
                is BeanSticker.Before.OtherBeans ->
                    return Step.Asking(tr("This sticker belongs to {name}. Use it for these beans instead?", "name" to before.bean.name), id)
                BeanSticker.Before.SomethingElse ->
                    return Step.Asking(tr("There is already something else on this sticker. Replace it?"), id)
            }
        }
        return when (StickerWriter.write(tag, BeanSticker.link(bean.id))) {
            StickerWriter.Result.WRITTEN -> Step.Linked
            StickerWriter.Result.MOVED_AWAY -> Step.Failed(tr("That was too quick. Hold the sticker still for a moment."))
            StickerWriter.Result.READ_ONLY -> Step.Failed(tr("This sticker is locked and can't be changed. Try another one."))
            StickerWriter.Result.TOO_SMALL -> Step.Failed(tr("This sticker is too small for the link. Try another one."))
            StickerWriter.Result.UNSUPPORTED -> Step.Failed(tr("This kind of sticker doesn't work. NTAG213, 215 and 216 do."))
        }
    }

    if (activity != null && adapter != null && isOn) {
        // Stays on until the sheet closes: otherwise Android would open the link just written, with the sticker still there.
        DisposableEffect(activity, bean.id) {
            adapter.enableReaderMode(activity, { tag ->
                val next = touched(tag)
                if (next == Step.Linked) runCatching { adapter.ignore(tag, 1_500, null, null) }
                if (next != null) activity.runOnUiThread {
                    step = next
                    container.haptics.tap()
                }
            }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null)
            onDispose { runCatching { adapter.disableReaderMode(activity) } }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val now = step
            StickerIcon(linked = now == Step.Linked, waiting = isOn && (now == Step.Waiting || now is Step.Failed))
            val title = when {
                !isOn -> tr("NFC is switched off")
                now == Step.Linked -> tr("Sticker linked")
                now is Step.Asking -> tr("Replace this sticker?")
                else -> tr("Hold the sticker to your phone")
            }
            val text = when {
                !isOn -> tr("Switch it on to link a sticker.")
                now == Step.Linked -> tr("Tap it with your phone and {name} is chosen for the next brew.", "name" to bean.name)
                now is Step.Asking -> now.question
                now is Step.Failed -> now.why
                mayReplace != null -> tr("Once more, and it belongs to {name}.", "name" to bean.name)
                else -> tr("On most phones the spot is on the back, near the top. Foil bags can block it: then use a clip or a jar.")
            }
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            when {
                !isOn -> Button(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } }) { Text(tr("Open settings")) }
                now == Step.Linked -> Button(onClick = onDismiss) { Text(tr("Done")) }
                now is Step.Asking -> {
                    Button(onClick = { mayReplace = now.sticker; step = Step.Waiting }) { Text(tr("Replace")) }
                    TextButton(onClick = onDismiss) { Text(tr("Cancel")) }
                }
                else -> TextButton(onClick = onDismiss) { Text(tr("Cancel")) }
            }
        }
    }
}

@Composable
private fun StickerIcon(linked: Boolean, waiting: Boolean) {
    val pulse = if (!waiting) 1f else rememberInfiniteTransition(label = "sticker")
        .animateFloat(1f, 1.12f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse").value
    val color = if (linked) GoodGreen else MaterialTheme.colorScheme.primary
    Box(
        Modifier.padding(top = 8.dp).scale(pulse).size(88.dp).background(color.copy(alpha = 0.15f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(if (linked) Icons.Filled.CheckCircle else Icons.Filled.Nfc, null, Modifier.size(44.dp), tint = color) }
}

/** A tapped sticker whose bag is finished or not on this phone: link it to other beans, for a sticker on a jar or a clip. */
@Composable
fun UnusedStickerDialog(beanId: String, onShow: (String) -> Unit, onDismiss: () -> Unit) {
    val beans = LocalContainer.current.repository.data.collectAsStateWithLifecycle().value.beans
    val finished = beans.firstOrNull { it.id == beanId }
    val open = beans.filter { !it.isArchived }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val next = open.firstOrNull { it.id == chosen }
    when {
        next != null -> LinkStickerSheet(next, onDismiss)
        choosing -> BeanSheet(open, selectedId = null, suggestEspresso = null, onClose = onDismiss) { chosen = it }
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (finished == null) tr("Beans not found") else tr("{name} is finished", "name" to finished.name)) },
            text = {
                Text(if (finished == null) tr("The beans of this sticker aren't on this phone. You can link it to other beans.")
                    else tr("Refilled the jar? Link its sticker to other beans."))
            },
            confirmButton = {
                if (open.isEmpty()) TextButton(onClick = onDismiss) { Text(tr("OK")) }
                else TextButton(onClick = { choosing = true }) { Text(tr("Choose beans")) }
            },
            dismissButton = {
                if (finished != null) TextButton(onClick = { onShow(finished.id) }) { Text(tr("Show these beans")) }
                else if (open.isNotEmpty()) TextButton(onClick = onDismiss) { Text(tr("Not now")) }
            },
        )
    }
}
