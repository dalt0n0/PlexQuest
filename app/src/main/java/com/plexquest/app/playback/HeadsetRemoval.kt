package com.plexquest.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/** Calls back when the headset comes off. Sleep is a backstop, about 15 seconds later, should Quest stop announcing it. */
class HeadsetRemoval(private val onRemoved: () -> Unit) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            MOUNT -> if (!intent.getBooleanExtra("state", true)) onRemoved()
            Intent.ACTION_SCREEN_OFF -> onRemoved()
        }
    }

    fun register(context: Context) {
        val filter = IntentFilter(MOUNT).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        // Exported because the announcement comes from Quest's own app. The worst a forged one can do is pause.
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    companion object { const val MOUNT = "com.oculus.intent.action.MOUNT_STATE_CHANGED" }
}
