package jp.stackchan.localvoicepoc.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F0EB),
    onPrimaryContainer = Color(0xFF082F2B),
    secondary = Color(0xFFAA412F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBD2),
    onSecondaryContainer = Color(0xFF45150D),
    background = Color(0xFFFFFAF0),
    onBackground = Color(0xFF18201F),
    surface = Color(0xFFFFFDF7),
    onSurface = Color(0xFF18201F),
    surfaceVariant = Color(0xFFF0EFE6),
    onSurfaceVariant = Color(0xFF414947),
    outline = Color(0xFF6C7772),
    outlineVariant = Color(0xFFD9DFD8),
    surfaceContainer = Color(0xFFF2F1E8),
    surfaceContainerLow = Color(0xFFFFFDF7),
    surfaceContainerHigh = Color(0xFFE9EDE6),
    surfaceContainerHighest = Color(0xFFE2E9E0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF72D8CC),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF005049),
    onPrimaryContainer = Color(0xFFA0F2E8),
    secondary = Color(0xFFFFB4A3),
    onSecondary = Color(0xFF70200F),
    secondaryContainer = Color(0xFF913522),
    onSecondaryContainer = Color(0xFFFFDBD2),
    background = Color(0xFF101D20),
    onBackground = Color(0xFFE0E4E2),
    surface = Color(0xFF162427),
    onSurface = Color(0xFFE0E4E2),
    surfaceVariant = Color(0xFF3F4946),
    onSurfaceVariant = Color(0xFFBFC9C6),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3C4F50),
    surfaceContainer = Color(0xFF203033),
    surfaceContainerLow = Color(0xFF19282B),
    surfaceContainerHigh = Color(0xFF283C3E),
    surfaceContainerHighest = Color(0xFF314748),
)

private val StackChanShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

private val StackChanType = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, lineHeight = 34.sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, lineHeight = 31.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(lineHeight = 26.sp),
        bodyMedium = bodyMedium.copy(lineHeight = 22.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
fun StackChanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.activity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = StackChanShapes,
        typography = StackChanType,
        content = content,
    )
}
