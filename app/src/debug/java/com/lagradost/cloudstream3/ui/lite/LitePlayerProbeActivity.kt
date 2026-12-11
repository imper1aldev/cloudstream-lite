package com.lagradost.cloudstream3.ui.lite

import android.view.KeyEvent
import androidx.fragment.app.Fragment
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.IPlayer

/** Debug-only host for the real player fragment, including framework recreation. */
class LitePlayerProbeActivity : androidx.appcompat.app.AppCompatActivity() {
    companion object { var instrumentedPlayer: IPlayer? = null }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        CommonActivity.dispatchKeyEvent(this, event) ?: super.dispatchKeyEvent(event)

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onAttachFragment(fragment: Fragment) {
        super.onAttachFragment(fragment)
        if (fragment is GeneratorPlayer) instrumentedPlayer?.let { fragment.player = it }
    }
}
