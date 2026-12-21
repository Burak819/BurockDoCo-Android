package com.burock.doco

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Takes "Share › Burock DoCo" from other apps and hands it to the one [MainActivity]. That one cannot be `singleTask`
 * itself: Android would then close the sign-in page above it whenever the app's icon is tapped, for example by someone
 * who comes back with a code from a text message.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = Intent(intent).setClass(this, MainActivity::class.java)
        // Only the permission to read the shared files is passed on, nothing else another app may have asked for.
        shared.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or
            (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(shared)
        finish()
    }
}
