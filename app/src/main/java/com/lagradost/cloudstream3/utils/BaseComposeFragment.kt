package com.lagradost.cloudstream3.utils

import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLandscape
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.UIHelper.fixSystemBarsPadding
import com.lagradost.cloudstream4.compose.Screen
import com.lagradost.cloudstream4.compose.createComposeView

abstract class BaseComposeFragment : Fragment(), Screen {
    protected open val reserveTopInset = false
    protected open val composeViewId = View.NO_ID

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val content = createComposeView(inflater, container, savedInstanceState).apply { id = composeViewId }
        // Keep the window inset listener on the host, independent of Compose's own inset handling.
        if (!reserveTopInset) return content
        return FrameLayout(inflater.context).apply {
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        this.view?.let { view ->
            fixSystemBarsPadding(
                view,
                padLeft = isLayout(TV or EMULATOR),
                padBottom = isLandscape(),
                reserveTopInset = reserveTopInset,
            )
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        fixSystemBarsPadding(
            view,
            padLeft = isLayout(TV or EMULATOR),
            padBottom = isLandscape(),
            reserveTopInset = reserveTopInset,
        )
    }

    override fun onResume() {
        super.onResume()
        if (reserveTopInset && !isLayout(TV or EMULATOR)) view?.let(ViewCompat::requestApplyInsets)
    }
}

abstract class BaseDialogComposeFragment : DialogFragment(), Screen {
    var systemBarsAddPadding = isLayout(TV or EMULATOR)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = createComposeView(inflater, container, savedInstanceState)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dialog?.window?.decorView?.let { view ->
            fixSystemBarsPadding(
                view,
                padLeft = systemBarsAddPadding,
                padBottom = systemBarsAddPadding || isLandscape()
            )
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setWindowAnimations(R.style.DialogFullscreenPlayer)
    }

    override fun getTheme(): Int {
        return R.style.DialogFullscreenPlayer
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        dialog?.window?.decorView?.let { view ->
            fixSystemBarsPadding(
                view,
                padLeft = systemBarsAddPadding,
                padBottom = systemBarsAddPadding || isLandscape()
            )
        }
    }
}
