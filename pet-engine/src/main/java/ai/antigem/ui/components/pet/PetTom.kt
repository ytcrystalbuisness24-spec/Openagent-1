package ai.antigem.ui.components.pet

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tom: Original Openagent coding cat/bot (#4A90E2) with smart visor glasses & tail wave.
 * Signature move: "Code Pulse" (cyber halo flare + glint burst).
 */
internal class TomArt(d: Float, palette: Int) : PetArt(d) {
    private val core: List<Color>
    private val limb: Color
    private val ink: Color
    private val earInner: Color
    private val visorColor: Color

    init {
        when (palette) {
            1 -> { // Indigo Night
                core = listOf(Color(0xFFC7D2FE), Color(0xFF6366F1), Color(0xFF312E81))
                limb = Color(0xFF4F46E5); ink = Color(0xFF1E1B4B); earInner = Color(0xFFA5B4FC); visorColor = Color(0xFF38BDF8)
            }
            2 -> { // Cyan Frost
                core = listOf(Color(0xFFCFFAFE), Color(0xFF06B6D4), Color(0xFF0E7490))
                limb = Color(0xFF0891B2); ink = Color(0xFF164E63); earInner = Color(0xFF67E8F9); visorColor = Color(0xFF0EA5E9)
            }
            3 -> { // Midnight Slate
                core = listOf(Color(0xFFE2E8F0), Color(0xFF64748B), Color(0xFF1E293B))
                limb = Color(0xFF475569); ink = Color(0xFF0F172A); earInner = Color(0xFF94A3B8); visorColor = Color(0xFF38BDF8)
            }
            else -> { // Classic Tom Openagent Blue (#4A90E2)
                core = listOf(Color(0xFFDBEAFE), Color(0xFF4A90E2), Color(0xFF1D4ED8))
                limb = Color(0xFF2563EB); ink = Color(0xFF172554); earInner = Color(0xFF93C5FD); visorColor = Color(0xFF38BDF8)
            }
        }
    }

    override val face = FaceSpec(animalMouth = true, ink = ink, cheek = Color(0xFF93C5FD))
    override val sparkleColor = visorColor

    private val bodyPath = Path().apply {
        moveTo(0f, -0.92f * r)
        cubicTo(0.76f * r, -0.92f * r, 1.02f * r, -0.30f * r, 0.98f * r, 0.18f * r)
        cubicTo(0.94f * r, 0.72f * r, 0.56f * r, 0.96f * r, 0f, 0.96f * r)
        cubicTo(-0.56f * r, 0.96f * r, -0.94f * r, 0.72f * r, -0.98f * r, 0.18f * r)
        cubicTo(-1.02f * r, -0.30f * r, -0.76f * r, -0.92f * r, 0f, -0.92f * r)
        close()
    }
    private val earLeft = Path().apply {
        moveTo(-0.78f * r, -0.56f * r)
        lineTo(-0.92f * r, -1.24f * r)
        lineTo(-0.28f * r, -0.84f * r)
        close()
    }
    private val earRight = Path().apply {
        moveTo(0.78f * r, -0.56f * r)
        lineTo(0.92f * r, -1.24f * r)
        lineTo(0.28f * r, -0.84f * r)
        close()
    }
    private val tailPath = Path()
    private val bodyBrush = Brush.verticalGradient(colors = core, startY = -r, endY = r)
    private val glassesStroke = Stroke(width = 0.08f * r, cap = StrokeCap.Round)

    override val specialDur = 1.45f

    override fun specialStart(s: PetSim) {
        s.say(s.lines.special(), 1.5f)
        s.jump(230f)
    }

    override fun specialTick(s: PetSim, prev: Float, t: Float) {
        if (crossed(prev, t, 0.3f)) {
            s.light()
            for (i in 0 until 6) {
                val a = i * PI_F / 3f
                s.fx(FX_GLINT, s.x, s.y + s.hop, cos(a) * 165f, sin(a) * 165f, 0.8f, 4.5f, drag = 2.4f, spin = 220f)
            }
        }
        if (crossed(prev, t, 0.85f)) s.burst(P_SPARKLE, 5)
    }

    override fun crumbs(s: PetSim) {
        s.fxBurst(FX_GLINT, 3, s.x, s.y + s.hop, 85f, 0.45f, 3f)
    }

    override fun DrawScope.drawTreat() {
        drawRoundRect(
            color = Color(0xFF38BDF8),
            topLeft = Offset(-0.6f, -0.45f),
            size = Size(1.2f, 0.9f),
            cornerRadius = CornerRadius(0.25f, 0.25f)
        )
        drawRoundRect(
            color = ink,
            topLeft = Offset(-0.6f, -0.45f),
            size = Size(1.2f, 0.9f),
            cornerRadius = CornerRadius(0.25f, 0.25f),
            style = unitOutline
        )
    }

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        drawTail(s)
        drawFeet(s, this@TomArt, limb, ink)
        drawArms(s, this@TomArt, mood, limb, ink, extra = if (s.trick == Trick.SPECIAL) -60f * sin(s.trickP() * PI_F) else 0f)
        drawPath(earLeft, core[1]); drawPath(earLeft, ink, style = outlineStroke)
        drawPath(earRight, core[1]); drawPath(earRight, ink, style = outlineStroke)
        withTransform({ scale(0.58f, 0.58f, Offset(-0.66f * r, -0.82f * r)) }) { drawPath(earLeft, earInner) }
        withTransform({ scale(0.58f, 0.58f, Offset(0.66f * r, -0.82f * r)) }) { drawPath(earRight, earInner) }
        drawPath(bodyPath, bodyBrush)
        if (mood == Mood.ANGRY) drawPath(bodyPath, Color(0xFFFF3B3B).copy(alpha = 0.25f))
        drawPath(bodyPath, ink, style = outlineStroke)
        drawOval(Color.White.copy(alpha = 0.48f), topLeft = Offset(-0.58f * r, -0.74f * r), size = Size(0.28f * r, 0.16f * r))
        drawFace(s, this@TomArt, mood)
        drawGlasses()
    }

    private fun DrawScope.drawTail(s: PetSim) {
        val wag = sin(s.animT * 3.8f) * 0.28f * r
        tailPath.reset()
        tailPath.moveTo(0.86f * r, 0.42f * r)
        tailPath.quadraticTo(1.38f * r, 0.20f * r + wag, 1.32f * r, -0.28f * r + wag)
        drawPath(tailPath, ink, style = Stroke(width = 0.16f * r, cap = StrokeCap.Round))
        drawPath(tailPath, limb, style = Stroke(width = 0.10f * r, cap = StrokeCap.Round))
    }

    private fun DrawScope.drawGlasses() {
        val ey = face.eyeY * r
        val dx = face.eyeDX * r
        val lensW = 0.54f * r
        val lensH = 0.44f * r
        drawRoundRect(
            color = visorColor.copy(alpha = 0.14f),
            topLeft = Offset(-dx - lensW / 2f, ey - lensH / 2f),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(0.14f * r, 0.14f * r)
        )
        drawRoundRect(
            color = ink,
            topLeft = Offset(-dx - lensW / 2f, ey - lensH / 2f),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(0.14f * r, 0.14f * r),
            style = glassesStroke
        )
        drawRoundRect(
            color = visorColor.copy(alpha = 0.14f),
            topLeft = Offset(dx - lensW / 2f, ey - lensH / 2f),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(0.14f * r, 0.14f * r)
        )
        drawRoundRect(
            color = ink,
            topLeft = Offset(dx - lensW / 2f, ey - lensH / 2f),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(0.14f * r, 0.14f * r),
            style = glassesStroke
        )
        drawLine(ink, Offset(-dx + lensW / 2f, ey), Offset(dx - lensW / 2f, ey), strokeWidth = 0.08f * r)
    }
}
