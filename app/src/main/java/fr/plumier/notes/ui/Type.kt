@file:OptIn(ExperimentalTextApi::class)

package fr.plumier.notes.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.plumier.notes.R

/** Police variable : chaque graisse demandée règle aussi l'axe wght, sinon le défaut du fichier s'applique. */
private fun variable(res: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

internal val Display = variable(R.font.bricolage_grotesque, 400, 500, 600, 700, 800)
internal val Body = variable(R.font.figtree, 400, 500, 600, 700, 800)

/** Chiffres de même chasse : les valeurs ne bougent pas pendant un réglage. */
internal val TextStyle.tnum get() = copy(fontFeatureSettings = "tnum")

private fun TextStyle.display(weight: FontWeight, size: Int, line: Int, spacing: Float = 0f) =
    copy(fontFamily = Display, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

private fun TextStyle.body(weight: FontWeight, size: Int, line: Int) =
    copy(fontFamily = Body, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp)

val SkibiType: Typography = Typography().run {
    copy(
        displayLarge = displayLarge.display(FontWeight.ExtraBold, 57, 64, -1f),
        displayMedium = displayMedium.display(FontWeight.ExtraBold, 45, 52, -0.75f),
        displaySmall = displaySmall.display(FontWeight.ExtraBold, 36, 44, -0.5f),
        headlineLarge = headlineLarge.display(FontWeight.ExtraBold, 32, 40, -0.5f),
        headlineMedium = headlineMedium.display(FontWeight.Bold, 28, 36, -0.25f),
        headlineSmall = headlineSmall.display(FontWeight.Bold, 24, 32),
        titleLarge = titleLarge.display(FontWeight.Bold, 22, 28),
        titleMedium = titleMedium.display(FontWeight.Bold, 18, 24),
        titleSmall = titleSmall.display(FontWeight.Bold, 15, 20),
        bodyLarge = bodyLarge.body(FontWeight.Normal, 16, 24),
        bodyMedium = bodyMedium.body(FontWeight.Normal, 15, 20),
        bodySmall = bodySmall.body(FontWeight.Normal, 13, 18),
        labelLarge = labelLarge.body(FontWeight.Medium, 15, 20),
        labelMedium = labelMedium.body(FontWeight.Medium, 13, 16),
        labelSmall = labelSmall.body(FontWeight.Medium, 12, 16),
    )
}

// extraSmall sert aux menus déroulants
val SkibiShapes = Shapes(
    extraSmall = RoundedCornerShape(16.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
