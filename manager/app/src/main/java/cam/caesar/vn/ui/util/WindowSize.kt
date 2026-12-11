package cam.caesar.vn.ui.util

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density

@Composable
fun shouldShowSplitPane(): Boolean {
    val density = Density(LocalResources.current.displayMetrics.density)
    val direction = LocalLayoutDirection.current
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.captionBar).union(WindowInsets.displayCutout)
    val availableWidth = LocalWindowInfo.current.containerSize.width -
        safeInsets.getLeft(density, direction) - safeInsets.getRight(density, direction)
    return availableWidth >= 840f * density.density
}

/**
 * The Files tab shows both panels side by side from 600dp up, also on a tablet held upright: a
 * file row needs far less width than the pages [shouldShowSplitPane] is for. Phones keep one panel.
 */
@Composable
fun shouldShowTwoFilePanels(): Boolean {
    val windowInfo = LocalWindowInfo.current
    val deviceDensity = LocalResources.current.displayMetrics.density
    return windowInfo.containerSize.width / deviceDensity >= 600f
}
