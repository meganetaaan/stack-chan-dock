package jp.stackchan.localvoicepoc.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import jp.stackchan.localvoicepoc.conversation.ConversationPhase

// Coordinates follow the 1280px C+ launcher illustration. Cache the paths across audio frames.
private class CompanionArtwork {
    private fun path(data: String) = PathParser().parsePathString(data).toPath()
    private val ink = Color(0xFF2B2224)
    private val foot = Brush.verticalGradient(listOf(Color(0xFF686570), Color(0xFF393841)), 920f, 1120f)
    private val side = Brush.linearGradient(
        listOf(Color(0xFFE4E0E4), Color(0xFF9DA1B1)), Offset(820f, 300f), Offset(990f, 880f))
    private val ivory = Brush.verticalGradient(listOf(Color(0xFFFFF9F0), Color(0xFFE7D7CE)), 205f, 950f)
    private val glass = Brush.linearGradient(
        listOf(Color(0xFF39343E), Color(0xFF100E16), Color(0xFF201C26)), Offset(320f, 275f), Offset(690f, 920f))
    private val leftFoot = path("M277 978 Q277 959 309 928 L567 938 L567 1060 Q567 1108 529 1106 L305 1099 Q277 1097 277 1070 Z")
    private val rightFoot = path("M580 982 Q580 953 612 933 L925 890 Q952 897 952 931 L952 1025 Q952 1045 930 1059 L846 1112 Q835 1119 811 1118 L608 1110 Q580 1109 580 1082 Z")
    private val footShade = path("M833 1112 L844 993 L944 921 L946 1026 Q946 1043 925 1055 Z")
    private val shell = path("M264 249 L504 140 Q535 129 569 133 L954 177 Q1062 187 1058 300 L1026 790 Q1021 849 967 884 L835 958 L242 918 Z")
    private val top = path("M274 249 L505 145 Q535 133 569 138 L955 182 Q1012 187 1035 227 L854 345 Z")
    private val rim = path("M225 312 Q232 222 320 231 L798 274 Q877 281 865 374 L822 874 Q812 972 728 961 L252 925 Q173 918 182 826 Z")
    private val screen = path("M249 325 Q255 254 322 261 L781 303 Q843 309 836 378 L792 860 Q785 931 724 923 L258 887 Q205 882 211 824 Z")
    private val reflection = path("M252 325 Q258 257 322 264 L546 285 L231 567 Z")
    private val outline = Stroke(7f)

    fun draw(scope: DrawScope, lift: Float, gaze: Float, voice: Float, mouth: Float) = with(scope) {
        drawOval(ink.copy(alpha = .13f), Offset(244f, 1058f), Size(730f, 90f))
        drawRoundRect(ink, Offset(336f, 880f), Size(490f, 107f), CornerRadius(35f))
        drawPath(leftFoot, foot)
        drawPath(rightFoot, foot)
        drawPath(footShade, Color(0xFF34323A))
        drawPath(leftFoot, ink, style = outline)
        drawPath(rightFoot, ink, style = outline)
        translate(top = lift) {
            drawPath(shell, side)
            drawPath(top, Color(0xFFFFF3E8))
            drawPath(shell, ink, style = outline)
            for (i in 0..2) {
                val center = Offset(927f + 42f * i, 380f - 22f * i)
                rotate(16f, center) {
                    drawOval(ink, center - Offset(13f, 25f), Size(26f, 50f))
                }
            }
            drawPath(rim, ivory)
            drawPath(rim, ink, style = outline)
            drawPath(screen, glass)
            drawPath(reflection, Color.White.copy(alpha = .16f))
            drawPath(screen, Color(0xFF100E13), style = outline)
            drawCircle(Color(0xFF80605A), 19f, Offset(505f, 847f))
            drawCircle(ink, 13f, Offset(505f, 847f))
            rotate(4.6f, Offset(516f, 562f)) {
                for (sideIndex in 0..1) {
                    val x = 395f + sideIndex * 242f
                    drawOval(Color.White, Offset(x - 18f + gaze * .5f, 544f + gaze - voice * 12f),
                        Size(36f, 36f + voice * 24f))
                }
                drawRoundRect(Color.White, Offset(436f, 635f - mouth / 2), Size(160f, mouth),
                    CornerRadius(mouth * .4f))
            }
        }
    }
}

/** Decorative companion. The adjacent status text conveys the same information to TalkBack. */
@Composable
internal fun StackChanFace(
    size: Dp,
    phase: ConversationPhase = ConversationPhase.IDLE,
    level: Float = 0f,
) {
    val artwork = remember { CompanionArtwork() }
    val listening = phase == ConversationPhase.LISTENING || phase == ConversationPhase.RECORDING
    val thinking = phase == ConversationPhase.THINKING || phase == ConversationPhase.TRANSCRIBING
    val speaking = phase == ConversationPhase.SPEAKING
    val lift by animateFloatAsState(if (listening || speaking) -32f else 0f, tween(230), label = "lift")
    val gaze by animateFloatAsState(if (thinking) -48f else 0f, label = "gaze")
    val voice by animateFloatAsState(if (listening) level.coerceIn(0f, 1f) else 0f, tween(90), label = "voice")
    val mouth by animateFloatAsState(if (speaking) 76f else 15f, label = "mouth")
    val accent = MaterialTheme.colorScheme.primary
    val halo = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 1280f, pivot = Offset.Zero) {
            drawCircle(halo.copy(alpha = .64f), 586f + 36f * voice, Offset(640f, 640f))
            artwork.draw(this, lift, gaze, voice, mouth)
            if (thinking) {
                repeat(3) { drawCircle(accent, 17f + 5f * it, Offset(887f + it * 79f, 109f - it * 32f)) }
            } else {
                val direction = if (speaking) 1f else -1f
                val x = if (speaking) 1100f else 188f
                for (i in -1..1) {
                    val start = Offset(x + direction * i * 54f, 198f + i * 35f)
                    drawLine(if (i == 0) Color(0xFFFF956E) else accent, start,
                        start + Offset(direction * (i + 1) * 24f, -54f - voice * 46f), 22f, StrokeCap.Round)
                }
            }
        }
    }
}
