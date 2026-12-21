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
 * The Wi-Fi Vault mark: a rounded blue gradient tile with white Wi-Fi arcs and a dot.
 * The same art is used by the launcher icon (see res/drawable/ic_launcher_*.xml), so the app
 * and the icon look like one brand.
 */
@Composable
fun VaultLogo(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.width
        // The tile.
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF3192F3), Color(0xFF0D47A1)),
                start = Offset(0f, 0f),
                end = Offset(s, s)
            ),
            size = Size(s, s),
            cornerRadius = CornerRadius(s * 0.27f, s * 0.27f)
        )
        // The Wi-Fi arcs, on the same places as in the launcher icon (a 58-unit tile).
        val u = s / 58f
        val cx = 29f * u
        val cy = 41f * u
        val stroke = 5.4f * u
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
