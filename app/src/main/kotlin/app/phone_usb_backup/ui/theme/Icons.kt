package app.phone_usb_backup.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Stroke icons drawn like the design (24 × 24, round caps). Tint them with Icon's tint. */
object CalmIcons {
    private fun icon(name: String, stroke: Float = 2f, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            stroke = SolidColor(Color.Black), strokeLineWidth = stroke,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
        ).build()

    val Check = icon("check", 3f) { moveTo(5f, 12f); lineTo(10f, 17f); lineTo(19f, 7f) }
    val Download = icon("download") {
        moveTo(12f, 4f); lineTo(12f, 15f)
        moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f)
        moveTo(5f, 20f); lineTo(19f, 20f)
    }
    val Lock = icon("lock", 2.25f) {
        moveTo(7f, 11f); lineTo(17f, 11f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); lineTo(19f, 19f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f); lineTo(7f, 21f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        lineTo(5f, 13f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
        moveTo(8f, 11f); lineTo(8f, 7f); arcToRelative(4f, 4f, 0f, false, true, 8f, 0f); lineTo(16f, 11f)
    }
    val Unlocked = icon("unlocked", 2.25f) {
        moveTo(7f, 11f); lineTo(17f, 11f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); lineTo(19f, 19f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f); lineTo(7f, 21f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        lineTo(5f, 13f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
        moveTo(8f, 11f); lineTo(8f, 7f); arcToRelative(4f, 4f, 0f, false, true, 4f, -4f)
    }
    /** A gear: eight trapezoid teeth around a hub circle. */
    val Settings = icon("settings") {
        val teeth = 8
        val inner = 7.5f
        val outer = 10f
        val rootHalf = 14.0 // half width of a tooth at its root, in degrees
        val tipHalf = 9.0 // half width at its tip
        fun point(radius: Float, degrees: Double): Pair<Float, Float> {
            val a = Math.toRadians(degrees)
            return (12f + radius * Math.cos(a).toFloat()) to (12f + radius * Math.sin(a).toFloat())
        }
        for (i in 0 until teeth) {
            val centre = i * 360.0 / teeth
            val steps = listOf(
                inner to centre - rootHalf, outer to centre - tipHalf,
                outer to centre + tipHalf, inner to centre + rootHalf,
            )
            for ((j, s) in steps.withIndex()) {
                val (x, y) = point(s.first, s.second)
                if (i == 0 && j == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        close()
        moveTo(12f, 9f); arcToRelative(3f, 3f, 0f, true, true, 0f, 6f); arcToRelative(3f, 3f, 0f, true, true, 0f, -6f); close()
    }
    val Back = icon("back", 2.5f) { moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f) }
    val Chevron = icon("chevron", 2.5f) { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
    val Alert = icon("alert", 2.5f) { moveTo(12f, 7f); lineTo(12f, 13f); moveTo(12f, 17f); lineTo(12.01f, 17f) }
    val Cross = icon("cross", 2.5f) { moveTo(7f, 7f); lineTo(17f, 17f); moveTo(17f, 7f); lineTo(7f, 17f) }
    val Usb = icon("usb") {
        moveTo(10f, 2f); lineTo(14f, 2f); lineTo(14f, 8f); lineTo(10f, 8f); close()
        moveTo(9f, 8f); lineTo(15f, 8f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); lineTo(17f, 20f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f); lineTo(9f, 22f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        lineTo(7f, 10f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
    }
    val Plus = icon("plus", 2.5f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Folder = icon("folder") {
        moveTo(3f, 7f); arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); lineTo(9f, 5f); lineTo(11f, 7f); lineTo(19f, 7f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); lineTo(21f, 17f); arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        lineTo(5f, 19f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f); close()
    }
    val File = icon("file") {
        moveTo(14f, 3f); lineTo(7f, 3f); arcToRelative(2f, 2f, 0f, false, false, -2f, 2f); lineTo(5f, 19f)
        arcToRelative(2f, 2f, 0f, false, false, 2f, 2f); lineTo(17f, 21f); arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
        lineTo(19f, 8f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }
    val Play = icon("play") { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
    val Person = icon("person") {
        moveTo(12f, 4f); arcToRelative(4f, 4f, 0f, true, true, 0f, 8f); arcToRelative(4f, 4f, 0f, true, true, 0f, -8f); close()
        moveTo(4f, 21f); arcToRelative(8f, 7f, 0f, false, true, 16f, 0f)
    }
}
