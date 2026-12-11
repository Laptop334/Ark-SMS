package com.ironveil.arksms.ionicons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Ionicons (https://ionic.io/ionicons, version 8.0.13, MIT licence) as Compose [ImageVector]s.
 *
 * Each shape has its own file in this folder, made from the official SVG by the converter in
 * the template's `claude/ionicons_update/tools/`, with a filled version (`Ionicons.Heart`) and an
 * outline version (`Ionicons.HeartOutline`); logos have one (`Ionicons.LogoGithub`). The sharp
 * style isn't included. `IoniconsIndex.kt` lists them all for pickers and finds one by its
 * Ionicons name (`Ionicons.byName("heart-outline")`). They work on Android and iOS.
 *
 * Style rule (Andy, 2026-12-03): outline for screen icons (toolbars, menus, buttons); filled for
 * selected and ticked states, the section you're on, and widgets.
 */
object Ionicons

/** One shape of an icon: SVG path data, drawn filled, stroked, or both. */
internal class IonPart(
    val d: String,
    val fill: Boolean = true,
    val stroke: Float = 0f,
    val cap: StrokeCap = StrokeCap.Butt,
    val join: StrokeJoin = StrokeJoin.Miter,
    val miter: Float = 4f,
    val evenOdd: Boolean = false
)

/** Builds an icon on its SVG grid (512x512 for nearly all), shown at 24dp like Material icons. */
internal fun ionIcon(name: String, vararg parts: IonPart, viewport: Float = 512f): ImageVector =
    ImageVector.Builder(
        name = "Ionicons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = viewport,
        viewportHeight = viewport
    ).apply {
        parts.forEach { p ->
            addPath(
                pathData = addPathNodes(p.d),
                pathFillType = if (p.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = if (p.fill) SolidColor(Color.Black) else null,
                stroke = if (p.stroke > 0f) SolidColor(Color.Black) else null,
                strokeLineWidth = p.stroke,
                strokeLineCap = p.cap,
                strokeLineJoin = p.join,
                strokeLineMiter = p.miter
            )
        }
    }.build()
