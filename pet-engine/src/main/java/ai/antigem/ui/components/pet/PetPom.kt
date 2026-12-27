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
 * Pom: Original Openagent helper orb/bot (#00D1A9) with orbit ring & glowing beacon star.
 * Signature move: "Helper Orbit" (mint halo pulse + heart & starlight shower).
 */
internal class PomArt(d: Float, palette: Int) : PetArt(d) {
    private val core: List<Color>
    private val limb: Color
    private val ink: Color
    private val ringColor: Color
    private val beacon: Color

    init {
        when (palette) {
            1 -> { // Sky Cyan
                core = listOf(Color(0xFFE0F2FE), Color(0xFF38BDF8), Color(0xFF0284C7))
                limb = Color(0xFF0EA5E9); ink = Color(0xFF0C4A6E); ringColor = Color(0xFFBAE6FD); beacon = Color(0xFFFACC15)
            }
            2 -> { // Soft Violet
                core = listOf(Color(0xFFEDE9FE), Color(0xFFA855F7), Color(0xFF6D28D9))
                limb = Color(0xFF7C3AED); ink = Color(0xFF2E1065); ringColor = Color(0xFFDDD6FE); beacon = Color(0xFFFACC15)
            }
            3 -> { // Coral Peach
                core = listOf(Color(0xFFFFE4E6), Color(0xFFFB7185), Color(0xFFE11D48))
                limb = Color(0xFFF43F5E); ink = Color(0xFF4C0519); ringColor = Color(0xFFFECDD3); beacon = Color(0xFFFDE047)
            }
            else -> { // Classic Pom Openagent Mint (#00D1A9)
                core = listOf(Color(0xFFCCFBF1), Color(0xFF00D1A9), Color(0xFF047857))
                limb = Color(0xFF059669); ink = Color(0xFF064E3B); ringColor = Color(0xFF5EEAD4); beacon = Color(0xFFFACC15)
            }
        }
    }

    override val face = FaceSpec(ink = ink, cheek = Color(0xFFF9A8D4))
    override val starColor = beacon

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
        if (crossed(prev, t, 0.9f)) s.burst(P_HEART, 6)
    }

    override fun crumbs(s: PetSim) {
        s.fxBurst(FX_GLINT, 4, s.x, s.y + s.hop, 90f, 0.5f, 3f)
    }

    override fun DrawScope.drawTreat() {
        drawPath(star, Color(0xFFFACC15))
        drawPath(star, ink, style = unitOutline)
        drawCircle(core[1], radius = 0.11f, center = Offset.Zero)
    }

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        drawOrbitHalo(s, back = true)
        drawFeet(s, this@PomArt, limb, ink)
        drawArms(s, this@PomArt, mood, limb, ink, extra = if (s.trick == Trick.SPECIAL) -70f * sin(s.trickP() * PI_F) else 0f)
        drawPath(bodyPath, bodyBrush)
        if (mood == Mood.ANGRY) drawPath(bodyPath, Color(0xFFFF3B3B).copy(alpha = 0.28f))
        drawOval(ringColor.copy(alpha = 0.18f), topLeft = Offset(-0.56f * r, 0.16f * r), size = Size(1.12f * r, 0.64f * r))
        drawPath(bodyPath, ink, style = outlineStroke)
        drawOval(Color.White.copy(alpha = 0.55f), topLeft = Offset(-0.62f * r, -0.78f * r), size = Size(0.32f * r, 0.18f * r))
        drawOrbitHalo(s, back = false)
        drawBeacon(s, mood)
        drawFace(s, this@PomArt, mood)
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
    }
}
