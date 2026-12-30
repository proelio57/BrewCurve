package com.brewlog.app.tools

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import java.io.IOException

/** Reads and writes the link on an NFC sticker. Talks to the sticker, so never on the main thread. */
object StickerWriter {
    enum class Result { WRITTEN, MOVED_AWAY, READ_ONLY, TOO_SMALL, UNSUPPORTED }

    /** The link on the sticker, "" when it holds something else, null when it is empty. */
    fun content(tag: Tag): String? {
        val records = Ndef.get(tag)?.cachedNdefMessage?.records.orEmpty().filter { it.tnf != NdefRecord.TNF_EMPTY }
        if (records.isEmpty()) return null
        return records.first().toUri()?.toString().orEmpty()
    }

    fun write(tag: Tag, link: String): Result {
        val message = NdefMessage(NdefRecord.createUri(link))
        return try {
            val ndef = Ndef.get(tag)
            if (ndef != null) ndef.use {
                it.connect()
                when {
                    !it.isWritable -> Result.READ_ONLY
                    it.maxSize < message.byteArrayLength -> Result.TOO_SMALL
                    else -> { it.writeNdefMessage(message); Result.WRITTEN }
                }
            } else {
                // Fresh from the roll some have no format yet.
                val blank = NdefFormatable.get(tag) ?: return Result.UNSUPPORTED
                blank.use { it.connect(); it.format(message) }
                Result.WRITTEN
            }
        } catch (_: IOException) {
            Result.MOVED_AWAY
        } catch (_: SecurityException) {
            // "Tag is out of date": lifted and held on again in between.
            Result.MOVED_AWAY
        } catch (_: FormatException) {
            Result.UNSUPPORTED
        }
    }
}
