// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.compose.ui.unit.dp

/** A three-by-three grid of rounded squares, drawn here for the More apps row. */
val AppsGridIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("AppsGrid", 24.dp, 24.dp, 24f, 24f).apply {
        for (row in 0..2) for (col in 0..2) {
            val x = 3.5f + col * 6.5f; val y = 3.5f + row * 6.5f
            addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M${x + 1},$y h2 a1,1 0 0 1 1,1 v2 a1,1 0 0 1 -1,1 h-2 a1,1 0 0 1 -1,-1 v-2 a1,1 0 0 1 1,-1 z").toNodes(),
                fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black))
        }
    }.build()
}
