package ai.antigem.ui.ads

import ai.antigem.BuildConfig
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Coordinates Google UMP consent and initializes Google Mobile Ads SDK for
 * non-intrusive **Google AdMob Banner Ads ONLY** (zero rewarded/interstitial video ads).
 */
object OpenagentConsentManager {
    private val lock = Any()
    @Volatile private var initialized = false
    @Volatile private var initializing = false
    @Volatile private var allowed = false
    @Volatile private var privacyRequired = false
    private val pendingCallbacks = mutableListOf<(Boolean) -> Unit>()

    fun canRequestAds(): Boolean = allowed
    fun isPrivacyOptionsRequired(): Boolean = privacyRequired

    fun prepare(activity: Activity, onReady: (Boolean) -> Unit) {
        val runImmediate = synchronized(lock) {
            if (initialized) true else {
                pendingCallbacks.add(onReady)
                if (initializing) return
                initializing = true
                false
            }
        }
        if (runImmediate) {
            onReady(allowed)
            return
        }

        val info = runCatching { UserMessagingPlatform.getConsentInformation(activity) }.getOrNull()
        if (info == null) {
            completeInit(activity, canShow = true, privacyOpt = false)
            return
        }
        val params = ConsentRequestParameters.Builder().build()
        runCatching {
            info.requestConsentInfoUpdate(
                activity,
                params,
                {
                    if (activity.isFinishing || activity.isDestroyed) {
                        completeInit(activity, canShow = false, privacyOpt = false)
                        return@requestConsentInfoUpdate
                    }
                    runCatching {
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                            val canShow = runCatching { info.canRequestAds() }.getOrDefault(true)
                            val priv = runCatching {
                                info.privacyOptionsRequirementStatus ==
                                    com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                            }.getOrDefault(false)
                            completeInit(activity, canShow, priv)
                        }
                    }.onFailure {
                        completeInit(activity, canShow = runCatching { info.canRequestAds() }.getOrDefault(true), privacyOpt = false)
                    }
                },
                {
                    val canShow = runCatching { info.canRequestAds() }.getOrDefault(true)
                    completeInit(activity, canShow, privacyOpt = false)
                }
            )
        }.onFailure {
            completeInit(activity, canShow = false, privacyOpt = false)
        }
    }

    private fun completeInit(activity: Activity, canShow: Boolean, privacyOpt: Boolean) {
        allowed = canShow
        privacyRequired = privacyOpt
        if (!canShow) {
            val cbs = synchronized(lock) {
                initialized = true
                initializing = false
                pendingCallbacks.toList().also { pendingCallbacks.clear() }
            }
            cbs.forEach { it(false) }
            return
        }
        runCatching {
            MobileAds.initialize(activity.applicationContext) {
                Log.d("OpenagentAds", "AdMob Banner/Text initialized (test unit ${BuildConfig.ADMOB_BANNER_UNIT_ID})")
                val cbs = synchronized(lock) {
                    initialized = true
                    initializing = false
                    pendingCallbacks.toList().also { pendingCallbacks.clear() }
                }
                cbs.forEach { it(true) }
            }
        }.onFailure {
            val cbs = synchronized(lock) {
                initialized = true
                initializing = false
                pendingCallbacks.toList().also { pendingCallbacks.clear() }
            }
            cbs.forEach { it(false) }
        }
    }

    fun showPrivacyOptions(activity: Activity, onDone: (Boolean) -> Unit) {
        val info = runCatching { UserMessagingPlatform.getConsentInformation(activity) }.getOrNull() ?: return
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            val canShow = runCatching { info.canRequestAds() }.getOrDefault(true)
            allowed = canShow
            privacyRequired = runCatching {
                info.privacyOptionsRequirementStatus ==
                    com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
            }.getOrDefault(false)
            onDone(canShow)
        }
    }
}

/**
 * Clean Anchored Adaptive Banner Ad using official Google AdMob Test Banner ID (`ca-app-pub-3940256099942544/6300978111`).
 * Never overlaps chat composer boxes or terminal emulator surfaces.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpenagentBannerAd(
    modifier: Modifier = Modifier,
    renderLiveAdView: Boolean = true
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    val imeVisible = WindowInsets.isImeVisible
    var canShow by remember(activity) { mutableStateOf(OpenagentConsentManager.canRequestAds()) }
    var privacyReq by remember(activity) { mutableStateOf(OpenagentConsentManager.isPrivacyOptionsRequired()) }

    LaunchedEffect(activity, renderLiveAdView) {
        if (!renderLiveAdView || activity.isFinishing || activity.isDestroyed) return@LaunchedEffect
        OpenagentConsentManager.prepare(activity) { ok ->
            canShow = ok
            privacyReq = OpenagentConsentManager.isPrivacyOptionsRequired()
        }
    }

    // Policy & UX guard: pause & hide banner with 0.dp height while keyboard is open without
    // destroying/recreating AdView, preventing repeated artificial ad requests on keyboard toggles.
    Surface(
        modifier = (if (imeVisible) modifier.fillMaxWidth().height(0.dp)
        else modifier.fillMaxWidth().imePadding())
            .semantics { contentDescription = "Openagent Banner Ad" },
        color = Color.Transparent
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (canShow && renderLiveAdView && !activity.isFinishing && !activity.isDestroyed) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val widthDp = maxWidth.value.toInt().coerceIn(280, 720)
                    val adSize = remember(activity, widthDp) {
                        runCatching {
                            AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp)
                        }.getOrNull()
                    }
                    val adView = remember(activity, adSize) {
                        if (adSize == null) null else runCatching {
                            AdView(activity).apply {
                                adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                                setAdSize(adSize)
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                )
                            }
                        }.getOrNull()
                    }
                    if (adSize != null && adView != null) {
                        DisposableEffect(adView) {
                            onDispose {
                                runCatching {
                                    adView.pause()
                                    adView.removeAllViews()
                                    adView.destroy()
                                }
                            }
                        }
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { adView },
                            update = { view ->
                                runCatching {
                                    if (imeVisible) {
                                        view.visibility = View.GONE
                                        view.pause()
                                    } else {
                                        view.visibility = View.VISIBLE
                                        view.resume()
                                        if (view.tag != "loaded" && !activity.isFinishing && !activity.isDestroyed) {
                                            view.tag = "loaded"
                                            view.loadAd(AdRequest.Builder().build())
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (imeVisible) 0.dp else adSize.height.dp)
                                .alpha(if (imeVisible) 0f else 1f)
                        )
                    }
                }
            }
            if (privacyReq && !imeVisible) {
                TextButton(
                    onClick = {
                        OpenagentConsentManager.showPrivacyOptions(activity) { ok ->
                            canShow = ok
                            privacyReq = OpenagentConsentManager.isPrivacyOptionsRequired()
                        }
                    }
                ) {
                    Text("Ad privacy options", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/**
 * Legacy helper retained for binary compatibility; delegates directly to real AdMob [OpenagentBannerAd].
 */
@Deprecated("Use OpenagentBannerAd directly (Banner Ads only)", ReplaceWith("OpenagentBannerAd(modifier)"))
@Composable
fun OpenagentTextSponsoredStrip(
    headline: String = "Openagent ${ai.antigem.data.local.OpenagentFreeCliCatalog.DISPLAY_VERSION} · Hypron Technologies",
    modifier: Modifier = Modifier
) {
    OpenagentBannerAd(modifier = modifier)
}

/**
 * Continuous 4-side sequential pop-up + stroke-drawing motion graphic around the Openagent logo.
 * Top -> Right -> Bottom -> Left accents pop in sequentially while an orbital cyan/purple/white
 * stroke continuously draws around the emblem. Respects device & app reduce-motion settings.
 */
@Composable
fun OpenagentFourSideMotionBadge(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reduced = ai.antigem.ui.settings.animationsOff(context)
    val transition = rememberInfiniteTransition(label = "openagent_four_side")
    val phase = if (!reduced) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "four_side_phase"
        ).value
    } else 0.25f

    val drawProgress = if (!reduced) {
        val cycle = (phase * 2f) % 1f
        sin(cycle * PI).toFloat().coerceIn(0.15f, 1f)
    } else 0.85f

    fun sidePulse(slot: Int): Float {
        if (reduced) return 0.92f
        val d = ((phase * 4f - slot + 4f) % 4f)
        return when {
            d < 0.9f -> 0.55f + 0.45f * sin((d / 0.9f) * PI).toFloat()
            else -> 0.35f
        }
    }

    val topP = sidePulse(0)
    val rightP = sidePulse(1)
    val bottomP = sidePulse(2)
    val leftP = sidePulse(3)

    Box(
        modifier = modifier.size(136.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(104.dp)) {
            val strokeW = 2.6.dp.toPx()
            val inset = strokeW / 2f
            val arcSize = Size(size.width - strokeW, size.height - strokeW)
            drawArc(
                color = Color(0xFF7C3AED).copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = 1.4.dp.toPx())
            )
            rotate(degrees = phase * 360f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color(0xFF00D4FF),
                            Color(0xFF7C3AED),
                            Color(0xFFFFFFFF),
                            Color(0xFF00D4FF)
                        )
                    ),
                    startAngle = -90f,
                    sweepAngle = 110f + 220f * drawProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
        }

        Surface(
            shape = CircleShape,
            color = Color.White,
            border = BorderStroke(1.5.dp, Color(0xFF7C3AED).copy(alpha = 0.25f)),
            modifier = Modifier
                .size(66.dp)
                .scale(0.96f + 0.05f * drawProgress)
        ) {
            Image(
                painter = painterResource(id = ai.antigem.R.drawable.openagent_logo),
                contentDescription = "Openagent",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(62.dp)
                    .padding(6.dp)
                    .clip(CircleShape)
            )
        }

        FourSideAccentChip("CLIs", topP, Color(0xFF00D4FF), Alignment.TopCenter, 0, (-12 * (1f - topP)).roundToInt())
        FourSideAccentChip("Live", rightP, Color(0xFFA855F7), Alignment.CenterEnd, (12 * (1f - rightP)).roundToInt(), 0)
        FourSideAccentChip("Code", bottomP, Color(0xFF38BDF8), Alignment.BottomCenter, 0, (12 * (1f - bottomP)).roundToInt())
        FourSideAccentChip("Fast", leftP, Color(0xFFFFFFFF), Alignment.CenterStart, (-12 * (1f - leftP)).roundToInt(), 0)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.FourSideAccentChip(
    label: String,
    pulse: Float,
    accent: Color,
    alignment: Alignment,
    offsetX: Int,
    offsetY: Int
) {
    Surface(
        modifier = Modifier
            .align(alignment)
            .offset { IntOffset(offsetX, offsetY) }
            .scale(0.84f + 0.18f * pulse)
            .alpha(0.45f + 0.55f * pulse),
        shape = CircleShape,
        color = Color(0xFF111827).copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f + 0.55f * pulse))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

/**
 * Purple & White looping working / grinding text indicator for Openagent workspace
 * (respects device & in-app reduce-motion setting).
 */
@Composable
fun OpenagentWorkingLoopIndicator(
    active: Boolean,
    statusText: String = "Openagent Working",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reduced = ai.antigem.ui.settings.animationsOff(context)
    val transition = rememberInfiniteTransition(label = "openagent_working_loop")
    val angle = if (active && !reduced) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "gear_spin"
        ).value
    } else 0f

    val pulse = if (active && !reduced) {
        transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "text_pulse"
        ).value
    } else 0.9f

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF7C3AED).copy(alpha = 0.14f),
        border = BorderStroke(1.dp, Color(0xFFA855F7).copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Canvas(modifier = Modifier.size(18.dp)) {
                rotate(degrees = angle) {
                    drawArc(
                        color = Color(0xFFA855F7),
                        startAngle = 0f,
                        sweepAngle = 220f,
                        useCenter = false,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                rotate(degrees = -angle * 1.4f) {
                    drawArc(
                        color = Color.White,
                        startAngle = 45f,
                        sweepAngle = 150f,
                        useCenter = false,
                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
            Text(
                text = if (active && !reduced) {
                    val dots = ".".repeat(((angle / 90f).toInt() % 3) + 1)
                    "$statusText$dots"
                } else {
                    statusText
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = pulse),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // 4-side sequential indicator dots looping continuously
            val activeStep = ((angle / 90f).toInt() % 4)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (idx in 0 until 4) {
                    val lit = !reduced && idx == activeStep
                    Canvas(modifier = Modifier.size(6.dp)) {
                        drawCircle(
                            color = if (lit) Color(0xFF00D4FF) else Color.White.copy(alpha = 0.3f)
                        )
                    }
                }
            }
        }
    }
}
