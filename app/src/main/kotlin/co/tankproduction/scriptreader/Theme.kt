@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package co.tankproduction.scriptreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

val Black = Color(0xFF0B0B0B)
val Ivory = Color(0xFFF5F2EC)
val Dim = Color(0xFFA8A49C)
val Orange = Color(0xFFF28C28)
val Live = Color(0xFF58C777)
val Glass = Color(0xFF171717)
val Line = Ivory.copy(alpha = .16f)

private fun archivo(weight: Int) = Font(
    R.font.archivo, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(100f)),
)

val Archivo = FontFamily(archivo(400), archivo(600), archivo(700))
val Mono = FontFamily(
    Font(
        R.font.jetbrains_mono, FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    )
)

val Label = TextStyle(color = Ivory, fontFamily = Archivo, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
val Small = TextStyle(color = Dim, fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = .02.em)
