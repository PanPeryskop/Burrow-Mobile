package io.github.panperyskop.burrow.ui

import android.annotation.SuppressLint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import io.github.panperyskop.burrow.data.Prefs

enum class Touch { Tap, On, Off, Pick, Step, Pull, Good, Bad }

@SuppressLint("InlinedApi")
fun Touch.code(sdk: Int = Build.VERSION.SDK_INT): Int = when (this) {
    Touch.Tap -> HapticFeedbackConstants.CONTEXT_CLICK
    Touch.On -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.VIRTUAL_KEY
    Touch.Off -> if (sdk >= 34) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CONTEXT_CLICK
    Touch.Pick -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CONTEXT_CLICK
    Touch.Step -> if (sdk >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    Touch.Pull -> if (sdk >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CONTEXT_CLICK
    Touch.Good -> if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
    Touch.Bad -> if (sdk >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
}

@Stable
class Feel(private val view: View, private val prefs: Prefs) {
    operator fun invoke(touch: Touch) {
        if (prefs.choices.value.touch) view.performHapticFeedback(touch.code())
    }

    fun tap(run: () -> Unit): () -> Unit = {
        this(Touch.Tap)
        run()
    }

    fun flip(run: (Boolean) -> Unit): (Boolean) -> Unit = {
        run(it)
        this(if (it) Touch.On else Touch.Off)
    }
}

@Composable
fun rememberFeel(): Feel {
    val view = LocalView.current
    val prefs = LocalCore.current.prefs
    return remember(view, prefs) { Feel(view, prefs) }
}

@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.buttonColors(), content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.Button(rememberFeel().tap(onClick), modifier, enabled = enabled, colors = colors, content = content)

@Composable
fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(), content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.FilledTonalButton(rememberFeel().tap(onClick), modifier, enabled = enabled, colors = colors, content = content)

@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(rememberFeel().tap(onClick), modifier, enabled = enabled, contentPadding = contentPadding, content = content)

@Composable
fun Switch(checked: Boolean, onChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val feel = rememberFeel()
    androidx.compose.material3.Switch(checked, onChange?.let(feel::flip), modifier, enabled = enabled)
}

@Composable
fun Chip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    val feel = rememberFeel()
    androidx.compose.material3.FilterChip(
        selected,
        {
            if (!selected) feel(Touch.Pick)
            onClick()
        },
        label,
    )
}

@Composable
fun Pull(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val feel = rememberFeel()
    val state = rememberPullToRefreshState()
    val busy by rememberUpdatedState(refreshing)
    LaunchedEffect(state) {
        snapshotFlow { state.distanceFraction >= 1f }.collect { if (it && !busy) feel(Touch.Pull) }
    }
    PullToRefreshBox(refreshing, onRefresh, modifier, state, content = content)
}
