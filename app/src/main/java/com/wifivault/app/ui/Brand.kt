package com.wifivault.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Wi-Fi Vault mark, drawn with the same art and places as the launcher icon
 * (see res/drawable/ic_launcher_*.xml): a light blue gradient rounded square, a blue gradient
 * tile with a soft shadow, and white Wi-Fi arcs and a dot. The app and the icon look like one
 * brand.
 */
@Composable
fun VaultLogo(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.width
        // The light blue gradient background, the same as ic_launcher_background.
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFF4F9FF), Color(0xFFBAD5FF)),
                start = Offset(0f, 0f),
                end = Offset(s, s)
            ),
            size = Size(s, s),
            cornerRadius = CornerRadius(s * 0.27f, s * 0.27f)
        )
        // A launcher shows the middle 72 of the icon's 108 units, so the mark is drawn in the
        // same 72-unit window (units 18..90 of the launcher art): the tile sits at 7..65
        // (58 units wide) and the arcs have the same centre and size as in the launcher icon.
        val u = s / 72f
        val left = 7f * u
        val top = 7f * u
        val tile = 58f * u
        val radius = CornerRadius(19f * u, 19f * u)
        // Soft shadow under the tile.
        drawRoundRect(
            color = Color(0x380B3D91),
            topLeft = Offset(left, top + 2.5f * u),
            size = Size(tile, tile),
            cornerRadius = radius
        )
        // The blue gradient tile.
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF3192F3), Color(0xFF0D47A1)),
                start = Offset(left, top),
                end = Offset(left + tile, top + tile)
            ),
            topLeft = Offset(left, top),
            size = Size(tile, tile),
            cornerRadius = radius
        )
        // The white Wi-Fi arcs and the dot.
        val cx = 36f * u
        val cy = 48f * u
        val stroke = 5.2f * u
        val radii = floatArrayOf(25f, 17f, 9f)
        for (r in radii) {
            val rr = r * u
            drawArc(
                color = Color.White,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - rr, cy - rr),
                size = Size(2f * rr, 2f * rr),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        drawCircle(color = Color.White, radius = 3.3f * u, center = Offset(cx, cy + 1.5f * u))
    }
}
