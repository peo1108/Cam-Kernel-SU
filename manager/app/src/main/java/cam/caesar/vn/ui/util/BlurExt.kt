package cam.caesar.vn.ui.util

import cam.caesar.vn.ui.component.glass.rememberAnimatedStandIn
import cam.caesar.vn.ui.component.glass.animated
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.BoxScope
import cam.caesar.vn.ui.component.glass.LocalGlassBackgroundState
import cam.caesar.vn.ui.component.glass.LocalGlassPageMoving
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import cam.caesar.vn.ui.component.glass.GlassDefaults
import cam.caesar.vn.ui.component.expand.expandBar
import cam.caesar.vn.ui.component.glass.LocalGlassBackdrop
import cam.caesar.vn.ui.component.glass.LocalGlassInBar
import cam.caesar.vn.ui.component.liquid.lens
import cam.caesar.vn.ui.component.liquid.rememberCombinedBackdrop
import cam.caesar.vn.ui.component.liquid.vibrancy
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.isRenderEffectSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Records page content (without a background fill) so bars can sample it. The glass page
 * background is sampled separately through [LocalGlassBackdrop].
 */
@Composable
fun rememberBlurBackdrop(enableBlur: Boolean): LayerBackdrop? {
    if (!enableBlur || !isRenderEffectSupported()) return null
    return rememberLayerBackdrop()
}

/**
 * Bar container. Top bars are fully transparent (iOS style: title and glass droplet buttons
 * float over the page); with [scrollBehavior] they get a scroll edge effect, a blur that fades out
 * downwards, only while content is scrolled under them. With [glass] the bar is a glass slab
 * sampling the page background and the content scrolling under it, used by the docked bottom bar.
 */
@Composable
fun BlurredBar(
    backdrop: LayerBackdrop?,
    blurActive: Boolean = true,
    glass: Boolean = false,
    scrollBehavior: ScrollBehavior? = null,
    content: @Composable () -> Unit,
) {
    val pageGlass = LocalGlassBackdrop.current
    // An animated background would make every bar surface re-record each frame; it has no detail
    // worth refracting, so the bar samples a static stand-in color under the content instead.
    val animatedBackground = LocalGlassBackgroundState.current.source.animated
    val background: Backdrop? = if (animatedBackground) rememberAnimatedStandIn() else pageGlass
    // Controls in the bar (droplet buttons, search field) refract the content scrolling under it.
    val sample: Backdrop? = when {
        !blurActive || backdrop == null -> pageGlass
        background != null -> rememberCombinedBackdrop(background, backdrop)
        else -> backdrop
    }
    if (!glass || sample == null || backdrop == null || !blurActive) {
        CompositionLocalProvider(LocalGlassBackdrop provides sample, LocalGlassInBar provides true) {
            Box(modifier = Modifier.expandBar()) {
                if (sample != null && backdrop != null && blurActive) ScrollEdge(sample, scrollBehavior)
                content()
            }
        }
        return
    }
    val surface = MiuixTheme.colorScheme.surface
    Box(
        modifier = Modifier.expandBar().drawBackdrop(
            backdrop = sample,
            shape = { BarShape },
            effects = {
                vibrancy()
                blur(GlassDefaults.barBlur.toPx(), GlassDefaults.barBlur.toPx())
                lens(GlassDefaults.barLensHeight.toPx(), GlassDefaults.barLensAmount.toPx())
            },
            onDrawSurface = {
                drawRect(surface.copy(alpha = GlassDefaults.barTintMax))
            },
        ),
    ) {
        CompositionLocalProvider(LocalGlassBackdrop provides sample, LocalGlassInBar provides true) {
            content()
        }
    }
}

/** How far content has scrolled under the bar: 0 at rest, 1 once the bar is fully overlapped. */
private fun ScrollBehavior.edgeFraction(): Float =
    maxOf(state.collapsedFraction, state.overlappedFraction).coerceIn(0f, 1f)

/**
 * Scroll edge effect drawn behind the bar content: a blur that is strongest at the top and fades
 * out completely at the bottom edge (alpha mask on this layer only, the title stays sharp).
 */
@Composable
private fun BoxScope.ScrollEdge(sample: Backdrop, scrollBehavior: ScrollBehavior?) {
    if (scrollBehavior == null || LocalGlassPageMoving.current) return
    // Only toggles composition when content starts or stops overlapping; the strength itself is
    // read in the layer block, so scrolling does not recompose the bar.
    val active by remember(scrollBehavior) { derivedStateOf { scrollBehavior.edgeFraction() > 0.01f } }
    if (!active) return
    val surface = MiuixTheme.colorScheme.surface
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = scrollBehavior.edgeFraction()
            }
            .drawWithContent {
                drawContent()
                drawRect(EdgeFadeMask, blendMode = BlendMode.DstIn)
            }
            .drawBackdrop(
                backdrop = sample,
                shape = { BarShape },
                effects = {
                    blur(GlassDefaults.edgeBlur.toPx(), GlassDefaults.edgeBlur.toPx())
                },
                onDrawSurface = {
                    drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = GlassDefaults.edgeTint), Color.Transparent)))
                },
                progressiveGradient = ProgressiveBlur.Top,
            )
    )
}

private val EdgeFadeMask = Brush.verticalGradient(0.55f to Color.Black, 1f to Color.Transparent)

// Corner-based so the lens shader can refract along the bar edges.
private val BarShape = RoundedCornerShape(0.dp)
