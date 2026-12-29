package app.zapretmobile.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0A0F0C)
val Panel = Color(0xFF121A15)
val Stroke = Color(0xFF1E3A29)
val Green = Color(0xFF2ECC71)
val GreenDark = Color(0xFF1B8A4B)
val TextMain = Color(0xFFE8F5EC)
val TextDim = Color(0xFF8FA396)

@Composable
fun ZapretTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Green,
        background = Bg,
        surface = Panel,
        onSurface = TextMain,
        onBackground = TextMain
    ),
    content = content
)
