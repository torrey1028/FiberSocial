package com.myhobbyislearning.fibersocial.ui

import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes

/**
 * Material glyphs the app needs that its material-icons-core dependency does not ship, so
 * they are defined here as vectors instead of inline in each screen. Each icon builds once,
 * on first use.
 */
object AppIcons {
    /**
     * Material's "notifications_none" glyph — the hollow bell that pairs with the filled
     * `Icons.Default.Notifications`, for the unsubscribed state of the feed's subscribe
     * control (issue #510).
     */
    val NotificationsNone: ImageVector by lazy {
        materialIcon(name = "Filled.NotificationsNone") {
            addPath(
                pathData = addPathNodes(
                    "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0" +
                        "-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v" +
                        "-1l-2-2zm-2 1H8v-6c0-2.48 1.51-4.5 4-4.5s4 2.02 4 4.5v6z",
                ),
                fill = SolidColor(Color.Black),
            )
        }
    }

    /** Material's "chat_bubble" glyph, for the entry to a group's chat. */
    val Chat: ImageVector by lazy {
        materialIcon(name = "Filled.ChatBubble") {
            addPath(
                pathData = addPathNodes(
                    "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2z",
                ),
                fill = SolidColor(Color.Black),
            )
        }
    }

    /** Material's "cloud_off" glyph, the "disconnected" mark on the chat button of a room not joined. */
    val CloudOff: ImageVector by lazy {
        materialIcon(name = "Filled.CloudOff") {
            addPath(
                pathData = addPathNodes(
                    "M19.35 10.04C18.67 6.59 15.64 4 12 4c-1.48 0-2.85.43-4.01 1.17l1.46 1.46C10.21 " +
                        "6.23 11.08 6 12 6c3.04 0 5.5 2.46 5.5 5.5v.5H19c1.66 0 3 1.34 3 3 0 1.13-.64 " +
                        "2.11-1.56 2.62l1.45 1.45C23.16 18.16 24 16.68 24 15c0-2.64-2.05-4.78-4.65-4.96z" +
                        "M3 5.27l2.75 2.74C2.56 8.15 0 10.77 0 14c0 3.31 2.69 6 6 6h11.73l2 2L21 20.73 " +
                        "4.27 4 3 5.27zM7.73 10l8 8H6c-2.21 0-4-1.79-4-4s1.79-4 4-4h1.73z",
                ),
                fill = SolidColor(Color.Black),
            )
        }
    }

    /** Material's "filter_list" glyph, for the feed's unread-topics toggle (issue #210). */
    val FilterList: ImageVector by lazy {
        materialIcon(name = "Filled.FilterList") {
            materialPath {
                moveTo(10.0f, 18.0f)
                horizontalLineToRelative(4.0f)
                verticalLineToRelative(-2.0f)
                horizontalLineToRelative(-4.0f)
                close()
                moveTo(3.0f, 6.0f)
                verticalLineToRelative(2.0f)
                horizontalLineToRelative(18.0f)
                verticalLineToRelative(-2.0f)
                close()
                moveTo(6.0f, 13.0f)
                horizontalLineToRelative(12.0f)
                verticalLineToRelative(-2.0f)
                horizontalLineToRelative(-12.0f)
                close()
            }
        }
    }

    /** Material's "Image" glyph, for the attach-image button. */
    val AttachImage: ImageVector by lazy {
        materialIcon(name = "Filled.Image") {
            materialPath {
                moveTo(21.0f, 19.0f)
                verticalLineTo(5.0f)
                curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                horizontalLineTo(5.0f)
                curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                verticalLineToRelative(14.0f)
                curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                horizontalLineToRelative(14.0f)
                curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                close()
                moveTo(8.5f, 13.5f)
                lineToRelative(2.5f, 3.01f)
                lineTo(14.5f, 12.0f)
                lineToRelative(4.5f, 6.0f)
                horizontalLineTo(5.0f)
                close()
            }
        }
    }
}
