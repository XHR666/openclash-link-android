package io.github.xhr666.openclashlink.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight, bespoke 24dp vector icon set for OpenClash Link + OpenWrt mobile UI.
 * Avoids pulling the 10MB+ material-icons-extended artifact while keeping razor-sharp rendering.
 */
object AppIcons {
    private fun strokeIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    private val strokeColor = SolidColor(Color.Black)

    val Shield: ImageVector by lazy {
        strokeIcon("Shield") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16.2f, 16f, 19.6f, 12f, 21f)
                curveTo(8f, 19.6f, 5f, 16.2f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
                moveTo(9.2f, 12.2f)
                lineTo(11.1f, 14.1f)
                lineTo(15f, 10.2f)
            }
        }
    }

    val Tunnel: ImageVector by lazy {
        strokeIcon("Tunnel") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 18f)
                verticalLineTo(12f)
                arcTo(8f, 8f, 0f, false, true, 20f, 12f)
                verticalLineTo(18f)
                moveTo(8f, 18f)
                verticalLineTo(12.5f)
                arcTo(4f, 4f, 0f, false, true, 16f, 12.5f)
                verticalLineTo(18f)
                moveTo(12f, 12f)
                verticalLineTo(18f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        strokeIcon("Bolt") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(13f, 2.5f)
                lineTo(5.5f, 13f)
                horizontalLineTo(12f)
                lineTo(11f, 21.5f)
                lineTo(18.5f, 11f)
                horizontalLineTo(12f)
                close()
            }
        }
    }

    val Globe: ImageVector by lazy {
        strokeIcon("Globe") {
            path(stroke = strokeColor, strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                arcTo(9f, 9f, 0f, true, true, 11.99f, 3f)
                moveTo(3.5f, 9f)
                horizontalLineTo(20.5f)
                moveTo(3.5f, 15f)
                horizontalLineTo(20.5f)
                moveTo(12f, 3f)
                curveTo(14.5f, 6f, 14.5f, 18f, 12f, 21f)
                moveTo(12f, 3f)
                curveTo(9.5f, 6f, 9.5f, 18f, 12f, 21f)
            }
        }
    }

    val Router: ImageVector by lazy {
        strokeIcon("Router") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 14f)
                horizontalLineTo(20f)
                arcTo(2f, 2f, 0f, false, true, 22f, 16f)
                verticalLineTo(18f)
                arcTo(2f, 2f, 0f, false, true, 20f, 20f)
                horizontalLineTo(4f)
                arcTo(2f, 2f, 0f, false, true, 2f, 18f)
                verticalLineTo(16f)
                arcTo(2f, 2f, 0f, false, true, 4f, 14f)
                close()
                moveTo(7f, 14f)
                verticalLineTo(8f)
                moveTo(17f, 14f)
                verticalLineTo(6f)
                moveTo(6f, 17f)
                horizontalLineTo(6.1f)
                moveTo(10f, 17f)
                horizontalLineTo(10.1f)
            }
        }
    }

    val Wifi: ImageVector by lazy {
        strokeIcon("Wifi") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 9f)
                curveTo(8f, 4.5f, 16f, 4.5f, 21f, 9f)
                moveTo(6.5f, 13f)
                curveTo(9.5f, 10.2f, 14.5f, 10.2f, 17.5f, 13f)
                moveTo(10f, 16.5f)
                curveTo(11.1f, 15.5f, 12.9f, 15.5f, 14f, 16.5f)
                moveTo(12f, 19.5f)
                horizontalLineTo(12.05f)
            }
        }
    }

    val Nodes: ImageVector by lazy {
        strokeIcon("Nodes") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6f, 6f); arcTo(2.5f, 2.5f, 0f, true, true, 5.99f, 6f)
                moveTo(18f, 6f); arcTo(2.5f, 2.5f, 0f, true, true, 17.99f, 6f)
                moveTo(12f, 18f); arcTo(2.5f, 2.5f, 0f, true, true, 11.99f, 18f)
                moveTo(8.5f, 6f); horizontalLineTo(15.5f)
                moveTo(7.3f, 8.2f); lineTo(10.8f, 15.8f)
                moveTo(16.7f, 8.2f); lineTo(13.2f, 15.8f)
            }
        }
    }

    val Server: ImageVector by lazy {
        strokeIcon("Server") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 4f); horizontalLineTo(20f); verticalLineTo(10f); horizontalLineTo(4f); close()
                moveTo(4f, 14f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(4f); close()
                moveTo(7.5f, 7f); horizontalLineTo(7.6f)
                moveTo(7.5f, 17f); horizontalLineTo(7.6f)
            }
        }
    }

    val Radar: ImageVector by lazy {
        strokeIcon("Radar") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f)
                moveTo(12f, 7f); arcTo(5f, 5f, 0f, true, true, 11.99f, 7f)
                moveTo(12f, 12f); lineTo(18f, 6f)
            }
        }
    }

    val Terminal: ImageVector by lazy {
        strokeIcon("Terminal") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 5f); horizontalLineTo(20f); verticalLineTo(19f); horizontalLineTo(4f); close()
                moveTo(7.5f, 9.5f); lineTo(10.5f, 12f); lineTo(7.5f, 14.5f)
                moveTo(12.5f, 14.5f); horizontalLineTo(16.5f)
            }
        }
    }

    val Rollback: ImageVector by lazy {
        strokeIcon("Rollback") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 9f); lineTo(8.5f, 4.5f)
                moveTo(4f, 9f); lineTo(8.5f, 13.5f)
                moveTo(4f, 9f); horizontalLineTo(14.5f)
                arcTo(5.5f, 5.5f, 0f, true, true, 14.5f, 20f)
                horizontalLineTo(9f)
            }
        }
    }

    val Firewall: ImageVector by lazy {
        strokeIcon("Firewall") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 5f); horizontalLineTo(21f); verticalLineTo(19f); horizontalLineTo(3f); close()
                moveTo(3f, 10f); horizontalLineTo(21f)
                moveTo(3f, 14.5f); horizontalLineTo(21f)
                moveTo(9f, 5f); verticalLineTo(10f)
                moveTo(15f, 10f); verticalLineTo(14.5f)
                moveTo(10f, 14.5f); verticalLineTo(19f)
            }
        }
    }

    val Devices: ImageVector by lazy {
        strokeIcon("Devices") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 6f); horizontalLineTo(16f); verticalLineTo(15f); horizontalLineTo(3f); close()
                moveTo(2f, 18f); horizontalLineTo(14f)
                moveTo(16f, 10f); horizontalLineTo(21f); verticalLineTo(19f); horizontalLineTo(16f); close()
            }
        }
    }

    val Speed: ImageVector by lazy {
        strokeIcon("Speed") {
            path(stroke = strokeColor, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 17f)
                arcTo(8.5f, 8.5f, 0f, true, true, 20f, 17f)
                moveTo(12f, 14f); lineTo(16.5f, 9.5f)
                moveTo(12f, 14f); horizontalLineTo(12.05f)
            }
        }
    }
}
