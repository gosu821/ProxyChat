package com.netsync.utility.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object NothingIcons {

    private fun build(name: String, strokeWidth: Float = 1.9f, block: PathBuilder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block
            )
        }.build()
    }

    val Power: ImageVector by lazy {
        build("Power") {
            moveTo(12f, 3.6f)
            lineTo(12f, 11.4f)
            moveTo(6.6f, 6.8f)
            curveTo(4.4f, 8.6f, 3.6f, 11.7f, 4.7f, 14.5f)
            curveTo(5.8f, 17.2f, 8.7f, 19f, 12f, 19f)
            curveTo(15.3f, 19f, 18.2f, 17.2f, 19.3f, 14.5f)
            curveTo(20.4f, 11.7f, 19.6f, 8.6f, 17.4f, 6.8f)
        }
    }

    val Settings: ImageVector by lazy {
        build("Settings") {
            moveTo(4f, 7f)
            lineTo(20f, 7f)
            moveTo(4f, 12f)
            lineTo(20f, 12f)
            moveTo(4f, 17f)
            lineTo(20f, 17f)
            moveTo(9f, 4.5f)
            lineTo(9f, 9.5f)
            moveTo(15f, 9.5f)
            lineTo(15f, 14.5f)
            moveTo(7f, 14.5f)
            lineTo(7f, 19.5f)
        }
    }

    val Lock: ImageVector by lazy {
        build("Lock") {
            moveTo(6f, 11f)
            lineTo(18f, 11f)
            lineTo(18f, 20f)
            lineTo(6f, 20f)
            close()
            moveTo(8.5f, 11f)
            lineTo(8.5f, 8f)
            curveTo(8.5f, 5.8f, 10f, 4.2f, 12f, 4.2f)
            curveTo(14f, 4.2f, 15.5f, 5.8f, 15.5f, 8f)
            lineTo(15.5f, 11f)
        }
    }

    val Refresh: ImageVector by lazy {
        build("Refresh") {
            moveTo(19f, 8.5f)
            curveTo(17.7f, 5.9f, 15f, 4.3f, 12f, 4.3f)
            curveTo(7.7f, 4.3f, 4.3f, 7.7f, 4.3f, 12f)
            curveTo(4.3f, 16.3f, 7.7f, 19.7f, 12f, 19.7f)
            curveTo(15.6f, 19.7f, 18.7f, 17.4f, 19.6f, 14.2f)
            moveTo(15.2f, 8.5f)
            lineTo(19f, 8.5f)
            lineTo(19f, 4.7f)
        }
    }

    val Sync: ImageVector by lazy {
        build("Sync") {
            moveTo(4.5f, 11.5f)
            curveTo(4.8f, 7.4f, 8.1f, 4.5f, 12.2f, 4.5f)
            curveTo(15f, 4.5f, 17.3f, 5.9f, 18.7f, 8f)
            moveTo(15.2f, 8f)
            lineTo(18.7f, 8f)
            lineTo(18.7f, 4.5f)
            moveTo(19.5f, 12.5f)
            curveTo(19.2f, 16.6f, 15.9f, 19.5f, 11.8f, 19.5f)
            curveTo(9f, 19.5f, 6.7f, 18.1f, 5.3f, 16f)
            moveTo(8.8f, 16f)
            lineTo(5.3f, 16f)
            lineTo(5.3f, 19.5f)
        }
    }

    val Eye: ImageVector by lazy {
        build("Eye") {
            moveTo(2.5f, 12f)
            curveTo(4.8f, 7.8f, 8.1f, 5.6f, 12f, 5.6f)
            curveTo(15.9f, 5.6f, 19.2f, 7.8f, 21.5f, 12f)
            curveTo(19.2f, 16.2f, 15.9f, 18.4f, 12f, 18.4f)
            curveTo(8.1f, 18.4f, 4.8f, 16.2f, 2.5f, 12f)
            close()
            moveTo(12f, 9.2f)
            curveTo(13.5f, 9.2f, 14.7f, 10.4f, 14.7f, 12f)
            curveTo(14.7f, 13.6f, 13.5f, 14.8f, 12f, 14.8f)
            curveTo(10.5f, 14.8f, 9.3f, 13.6f, 9.3f, 12f)
            curveTo(9.3f, 10.4f, 10.5f, 9.2f, 12f, 9.2f)
            close()
        }
    }

    val EyeOff: ImageVector by lazy {
        build("EyeOff") {
            moveTo(2.5f, 12f)
            curveTo(4.8f, 7.8f, 8.1f, 5.6f, 12f, 5.6f)
            curveTo(15.9f, 5.6f, 19.2f, 7.8f, 21.5f, 12f)
            curveTo(19.2f, 16.2f, 15.9f, 18.4f, 12f, 18.4f)
            curveTo(8.1f, 18.4f, 4.8f, 16.2f, 2.5f, 12f)
            close()
            moveTo(12f, 9.2f)
            curveTo(13.5f, 9.2f, 14.7f, 10.4f, 14.7f, 12f)
            curveTo(14.7f, 13.6f, 13.5f, 14.8f, 12f, 14.8f)
            curveTo(10.5f, 14.8f, 9.3f, 13.6f, 9.3f, 12f)
            curveTo(9.3f, 10.4f, 10.5f, 9.2f, 12f, 9.2f)
            close()
            moveTo(4f, 4f)
            lineTo(20f, 20f)
        }
    }

    val Copy: ImageVector by lazy {
        build("Copy") {
            moveTo(9f, 9f)
            lineTo(19f, 9f)
            lineTo(19f, 20f)
            lineTo(9f, 20f)
            close()
            moveTo(5f, 15f)
            lineTo(5f, 4f)
            lineTo(15f, 4f)
        }
    }

    val Wifi: ImageVector by lazy {
        build("Wifi") {
            moveTo(2.5f, 9.5f)
            curveTo(5.3f, 6.5f, 8.5f, 5f, 12f, 5f)
            curveTo(15.5f, 5f, 18.7f, 6.5f, 21.5f, 9.5f)
            moveTo(6f, 13f)
            curveTo(7.7f, 11.3f, 9.7f, 10.4f, 12f, 10.4f)
            curveTo(14.3f, 10.4f, 16.3f, 11.3f, 18f, 13f)
            moveTo(12f, 16.8f)
            lineTo(12f, 18.2f)
        }
    }

    val Devices: ImageVector by lazy {
        build("Devices") {
            moveTo(3f, 5f)
            lineTo(15f, 5f)
            lineTo(15f, 15f)
            lineTo(3f, 15f)
            close()
            moveTo(6.5f, 19f)
            lineTo(11.5f, 19f)
            moveTo(9f, 15f)
            lineTo(9f, 19f)
            moveTo(17.5f, 9f)
            lineTo(21f, 9f)
            lineTo(21f, 20f)
            lineTo(17.5f, 20f)
            close()
        }
    }

    val Shield: ImageVector by lazy {
        build("Shield") {
            moveTo(12f, 3.2f)
            lineTo(19f, 6f)
            lineTo(19f, 11.7f)
            curveTo(19f, 15.8f, 16.2f, 18.9f, 12f, 20.8f)
            curveTo(7.8f, 18.9f, 5f, 15.8f, 5f, 11.7f)
            lineTo(5f, 6f)
            close()
        }
    }

    val ArrowUp: ImageVector by lazy {
        build("ArrowUp") {
            moveTo(12f, 19f)
            lineTo(12f, 5f)
            moveTo(6.5f, 10.5f)
            lineTo(12f, 5f)
            lineTo(17.5f, 10.5f)
        }
    }

    val ArrowDown: ImageVector by lazy {
        build("ArrowDown") {
            moveTo(12f, 5f)
            lineTo(12f, 19f)
            moveTo(6.5f, 13.5f)
            lineTo(12f, 19f)
            lineTo(17.5f, 13.5f)
        }
    }

    val Check: ImageVector by lazy {
        build("Check") {
            moveTo(4.8f, 12.6f)
            lineTo(9.6f, 17.4f)
            lineTo(19.2f, 6.6f)
        }
    }

    val Close: ImageVector by lazy {
        build("Close") {
            moveTo(5.5f, 5.5f)
            lineTo(18.5f, 18.5f)
            moveTo(18.5f, 5.5f)
            lineTo(5.5f, 18.5f)
        }
    }

    val Backspace: ImageVector by lazy {
        build("Backspace") {
            moveTo(8f, 5.5f)
            lineTo(20f, 5.5f)
            lineTo(20f, 18.5f)
            lineTo(8f, 18.5f)
            lineTo(3f, 12f)
            close()
            moveTo(11f, 9.3f)
            lineTo(16f, 14.7f)
            moveTo(16f, 9.3f)
            lineTo(11f, 14.7f)
        }
    }
}
