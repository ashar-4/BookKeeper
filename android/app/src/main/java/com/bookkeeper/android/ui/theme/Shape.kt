package com.bookkeeper.android.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object BookKeeperShapes {
    val small = RoundedCornerShape(4.dp)
    val control = RoundedCornerShape(6.dp)
    val medium = RoundedCornerShape(8.dp)
    val card = RoundedCornerShape(12.dp)
    val pill = RoundedCornerShape(50)
}

val BookKeeperMaterialShapes = Shapes(
    extraSmall = BookKeeperShapes.small,
    small = BookKeeperShapes.control,
    medium = BookKeeperShapes.medium,
    large = BookKeeperShapes.card,
    extraLarge = BookKeeperShapes.card,
)
