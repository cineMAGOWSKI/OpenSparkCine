// Desktopowe odpowiedniki kilku API Androida używanych przez kod monitor-ui.
@file:Suppress("unused")

package androidx.compose.ui.platform

import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.compositionLocalOf

/** Aplikacja podaje rozmiar okna w dp; ekrany OpenCine wybierają na tej podstawie układ. */
public val LocalConfiguration: ProvidableCompositionLocal<Configuration> = compositionLocalOf { Configuration(1280, 720) }

public val LocalView: ProvidableCompositionLocal<View> = staticCompositionLocalOf { View() }
