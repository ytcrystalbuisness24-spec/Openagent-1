package ai.antigem.ui.components.pet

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
 * Jerry: Original Openagent speedster mouse/bot (#FFB300) with oversized ears & bolt tail.
 * Signature move: "Turbo Dash" (lightning hop + speed spark burst).
 */
internal class JerryArt(d: Float, palette: Int) : PetArt(d) {
    private val core: List<Color>
    private val limb: Color
    private val ink: Color
    private val earInner: Color
    private val boltColor: Color

    init {
        when (palette) {
            1 -> { // Solar Tangerine
                core = listOf(Color(0xFFFFEDD5), Color(0xFFF97316), Color(0xFFC2410C))
                limb = Color(0xFFEA580C); ink = Color(0xFF431407); earInner = Color(0xFFFDBA74); boltColor = Color(0xFFFDE047)
            }
            2 -> { // Sunset Rose
                core = listOf(Color(0xFFFFE4E6), Color(0xFFFB7185), Color(0xFFBE123C))
                limb = Color(0xFFE11D48); ink = Color(0xFF4C0519); earInner = Color(0xFFFDA4AF); boltColor = Color(0xFFFACC15)
            }
            3 -> { // Champagne Mint
                core = listOf(Color(0xFFFEF9C3), Color(0xFFFACC15), Color(0xFF0D9488))
                limb = Color(0xFFCA8A04); ink = Color(0xFF134E4A); earInner = Color(0xFF99F6E4); boltColor = Color(0xFF2DD4BF)
            }
            else -> { // Classic Jerry Openagent Gold-Amber (#FFB300)
                core = listOf(Color(0xFFFEF3C7), Color(0xFFFFB300), Color(0xFFD97706))
                limb = Color(0xFFB45309); ink = Color(0xFF451A03); earInner = Color(0xFFFDE68A); boltColor = Color(0xFFFEF08A)
            }
        }
    }

    override val face = FaceSpec(animalMouth = true, ink = ink, cheek = Color(0xFFFDBA74))
    override val sparkleColor = boltColor

    private val bodyPath = Path().apply {
        moveTo(0f, -0.90f * r)
        cubicTo(0.74f * r, -0.90f * r, 0.98f * r, -0.32f * r, 0.94f * r, 0.16f * r)
        cubicTo(0.90f * r, 0.72f * r, 0.54f * r, 0.95f * r, 0f, 0.95f * r)
        cubicTo(-0.54f * r, 0.95f * r, -0.90f * r, 0.72f * r, -0.94f * r, 0.16f * r)
        cubicTo(-0.98f * r, -0.32f * r, -0.74f * r, -0.90f * r, 0f, -0.90f * r)
        close()
    }
    private val boltTail = Path()
    private val bodyBrush = Brush.verticalGradient(colors = core, startY = -r, endY = r)

    override val specialDur = 1.35f

    override fun specialStart(s: PetSim) {
        s.say(s.lines.special(), 1.45f)
        s.jump(270f)
    }

    override fun specialTick(s: PetSim, prev: Float, t: Float) {
        if (crossed(prev, t, 0.25f)) {
            s.light()
            for (i in 0 until 7) {
                val a = i * PI_F * 2f / 7f
                s.fx(FX_GLINT, s.x, s.y + s.hop, cos(a) * 190f, sin(a) * 190f, 0.75f, 4.5f, drag = 2.6f, spin = 300f)
            }
        }
        if (crossed(prev, t, 0.75f)) s.burst(P_SPARKLE, 6)
    }

    override fun crumbs(s: PetSim) {
        s.fxBurst(FX_GLINT, 3, s.x, s.y + s.hop, 95f, 0.45f, 3f)
    }

    override fun DrawScope.drawTreat() {
        drawOval(Color(0xFFFDE047), topLeft = Offset(-0.55f, -0.55f), size = Size(1.1f, 1.1f))
        drawOval(ink, topLeft = Offset(-0.55f, -0.55f), size = Size(1.1f, 1.1f), style = unitOutline)
    }

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        drawBoltTail(s)
        drawFeet(s, this@JerryArt, limb, ink)
        drawArms(s, this@JerryArt, mood, limb, ink, extra = if (s.trick == Trick.SPECIAL) -75f * sin(s.trickP() * PI_F) else 0f)
        for (side in intArrayOf(-1, 1)) {
            val ex = side * 0.76f * r
            val ey = -0.82f * r
            drawCircle(core[1], radius = 0.44f * r, center = Offset(ex, ey))
            drawCircle(earInner, radius = 0.25f * r, center = Offset(ex, ey))
            drawCircle(ink, radius = 0.44f * r, center = Offset(ex, ey), style = outlineStroke)
        }
        drawPath(bodyPath, bodyBrush)
        if (mood == Mood.ANGRY) drawPath(bodyPath, Color(0xFFFF3B3B).copy(alpha = 0.25f))
        drawPath(bodyPath, ink, style = outlineStroke)
        drawOval(Color.White.copy(alpha = 0.52f), topLeft = Offset(-0.56f * r, -0.72f * r), size = Size(0.28f * r, 0.16f * r))
        drawFace(s, this@JerryArt, mood)
    }

    private fun DrawScope.drawBoltTail(s: PetSim) {
        val bounce = sin(s.animT * 5.5f) * 0.16f * r
        boltTail.reset()
        boltTail.moveTo(0.84f * r, 0.44f * r)
        boltTail.lineTo(1.22f * r, 0.22f * r + bounce)
        boltTail.lineTo(1.06f * r, 0.04f * r + bounce)
        boltTail.lineTo(1.42f * r, -0.22f * r + bounce)
        drawPath(boltTail, ink, style = Stroke(width = 0.15f * r, cap = StrokeCap.Round))
        drawPath(boltTail, boltColor, style = Stroke(width = 0.09f * r, cap = StrokeCap.Round))
    }
}
