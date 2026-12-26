package ai.antigem.ui.components.pet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.cos
import kotlin.math.sin

/**
 * Astra: Original Openagent starlight orb companion with dual orbit halo & pulsing beacon crest.
 * Signature move: "Nova Flare" (orbital ring brightens and showers starlight sparks).
 */
internal class AstraArt(d: Float, palette: Int) : PetArt(d) {
    private val core: List<Color>
    private val limb: Color
    private val ink: Color
    private val ringColor: Color
    private val beacon: Color

    init {
        when (palette) {
            1 -> { // Mint Aurora
                core = listOf(Color(0xFFCFFCF1), Color(0xFF34D399), Color(0xFF047857))
                limb = Color(0xFF059669); ink = Color(0xFF064E3B); ringColor = Color(0xFFA7F3D0); beacon = Color(0xFFFBBF24)
            }
            2 -> { // Solar Sunset
                core = listOf(Color(0xFFFFE4D6), Color(0xFFFB7185), Color(0xFFC026D3))
                limb = Color(0xFFDB2777); ink = Color(0xFF500724); ringColor = Color(0xFFFBCFE8); beacon = Color(0xFFFDE047)
            }
            3 -> { // Deep Space Indigo
                core = listOf(Color(0xFF93C5FD), Color(0xFF3B82F6), Color(0xFF1E1B4B))
                limb = Color(0xFF2563EB); ink = Color(0xFF0F172A); ringColor = Color(0xFF67E8F9); beacon = Color(0xFF38BDF8)
            }
            else -> { // Classic Openagent Starlight Violet-Cyan
                core = listOf(Color(0xFFE0E7FF), Color(0xFF7C3AED), Color(0xFF312E81))
                limb = Color(0xFF6D28D9); ink = Color(0xFF1E1B4B); ringColor = Color(0xFF38BDF8); beacon = Color(0xFFFACC15)
            }
        }
    }

    override val face = FaceSpec(ink = ink)
    override val starColor = beacon

    /** Faceted hexagonal/orbital capsule silhouette centered on (0, 0). */
    private val bodyPath = Path().apply {
        moveTo(0f, -1.0f * r)
        cubicTo(0.75f * r, -0.96f * r, 1.04f * r, -0.35f * r, 1.0f * r, 0.16f * r)
        cubicTo(0.95f * r, 0.72f * r, 0.56f * r, 0.98f * r, 0f, 0.98f * r)
        cubicTo(-0.56f * r, 0.98f * r, -0.95f * r, 0.72f * r, -1.0f * r, 0.16f * r)
        cubicTo(-1.04f * r, -0.35f * r, -0.75f * r, -0.96f * r, 0f, -1.0f * r)
        close()
    }
    private val bodyBrush = Brush.verticalGradient(colors = core, startY = -r, endY = r)
    private val spirePath = Path()
    private val ringStroke = Stroke(width = 0.08f * r)

    // ---- signature move: Nova Flare ----

    override val specialDur = 1.6f

    override fun specialStart(s: PetSim) {
        s.say(s.lines.special(), 1.6f)
        s.jump(240f)
    }

    override fun specialTick(s: PetSim, prev: Float, t: Float) {
        if (crossed(prev, t, 0.35f)) {
            s.light()
            for (i in 0 until 8) {
                val a = i * PI_F / 4f
                s.fx(FX_GLINT, s.x, s.y - s.r * 1.65f + s.hop, cos(a) * 175f, sin(a) * 175f, 0.85f, 5f, drag = 2.5f, spin = 240f)
            }
        }
        if (crossed(prev, t, 0.9f)) s.burst(P_SPARKLE, 6)
    }

    override fun crumbs(s: PetSim) {
        s.fxBurst(FX_GLINT, 4, s.x, s.y + s.hop, 90f, 0.5f, 3f)
    }

    override fun DrawScope.drawTreat() {
        drawPath(star, Color(0xFFFACC15))
        drawPath(star, ink, style = unitOutline)
        drawCircle(Color(0xFF0EA5E9), radius = 0.11f, center = Offset.Zero)
    }

    // ---- drawing ----

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        drawOrbitHalo(s, back = true)
        drawFeet(s, this@AstraArt, limb, ink)
        drawArms(s, this@AstraArt, mood, limb, ink, extra = if (s.trick == Trick.SPECIAL) -70f * sin(s.trickP() * PI_F) else 0f)
        drawPath(bodyPath, bodyBrush)
        if (mood == Mood.ANGRY) drawPath(bodyPath, Color(0xFFFF3B3B).copy(alpha = 0.28f))
        drawOval(ringColor.copy(alpha = 0.18f), topLeft = Offset(-0.56f * r, 0.16f * r), size = Size(1.12f * r, 0.64f * r))
        drawPath(bodyPath, ink, style = outlineStroke)
        drawOval(Color.White.copy(alpha = 0.55f), topLeft = Offset(-0.62f * r, -0.78f * r), size = Size(0.32f * r, 0.18f * r))
        drawOrbitHalo(s, back = false)
        drawBeacon(s, mood)
        drawFace(s, this@AstraArt, mood)
    }

    private fun DrawScope.drawOrbitHalo(s: PetSim, back: Boolean) {
        val rot = if (back) -14f else 14f
        val alpha = if (back) 0.28f else 0.55f
        withTransform({
            rotate(rot + sin(s.animT * 1.4f) * 4f, Offset.Zero)
        }) {
            drawOval(
                color = ringColor.copy(alpha = alpha),
                topLeft = Offset(-1.28f * r, -0.32f * r),
                size = Size(2.56f * r, 0.64f * r),
                style = ringStroke
            )
        }
    }

    private fun DrawScope.drawBeacon(s: PetSim, mood: Mood) {
        val t = s.animT
        val baseY = -0.98f * r
        val len = 0.58f * r
        val ang = s.antenna.v * (PI_F / 180f)
        val tipX = sin(ang) * len
        val tipY = baseY - cos(ang) * len
        spirePath.reset()
        spirePath.moveTo(0f, baseY)
        spirePath.quadraticTo(sin(ang * 0.4f) * len * 0.5f, baseY - len * 0.55f, tipX, tipY)
        drawPath(spirePath, ink, style = featureStroke)

        val flare = if (s.trick == Trick.SPECIAL) sin(s.trickP() * PI_F) else 0f
        val pulse = when (mood) {
            Mood.THINKING -> 0.55f + 0.45f * sin(t * 7f)
            Mood.SLEEP -> 0.15f
            else -> 0.35f + 0.1f * sin(t * 2f)
        } + flare * 0.6f
        drawCircle(beacon.copy(alpha = (0.35f * pulse).coerceAtMost(0.7f)), radius = 0.42f * r * (0.8f + pulse * 0.4f + flare * 0.5f), center = Offset(tipX, tipY))
        withTransform({
            translate(tipX, tipY)
            rotate(t * 45f + flare * 360f, Offset.Zero)
            scale(0.24f * r * (1f + flare * 0.7f), 0.24f * r * (1f + flare * 0.7f), Offset.Zero)
        }) {
            drawPath(star, beacon)
            drawPath(star, ink, style = unitOutline)
        }

        if (mood == Mood.THINKING) {
            for (i in 0..2) {
                val o = t * 3f + i * 2.094f
                drawCircle(ringColor, radius = 0.07f * r, center = Offset(tipX + cos(o) * 0.55f * r, tipY + sin(o) * 0.24f * r))
            }
        }
    }
}
