package org.opensparkcine.desktop

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration

/** OpenCine reads the screen size from Android's configuration; a window has to make one up. */
@Composable
internal fun ProvideWindowConfiguration(width: Int, height: Int, content: @Composable () -> Unit) {
    val configuration = remember(width, height) { Configuration(width, height) }
    CompositionLocalProvider(LocalConfiguration provides configuration, content = content)
}