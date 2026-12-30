package com.brewlog.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.brewlog.app.domain.BeanSticker

/**
 * Takes the tap on a sticker and hands it to the app, without showing anything itself. Android opens NFC links inside a
 * task of its own: [MainActivity] there would be a second copy of the app next to the one already open.
 */
class StickerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.data
        if (BeanSticker.beanId(link?.toString()) != null) {
            startActivity(
                Intent(Intent.ACTION_VIEW, link, this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }
}
