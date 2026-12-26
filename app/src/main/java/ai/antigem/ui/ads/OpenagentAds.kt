package ai.antigem.ui.ads

import ai.antigem.BuildConfig
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.view.ViewGroup
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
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
 * non-intrusive **Banner Ads & Inline Text Sponsored Ads ONLY** (zero rewarded/interstitial video ads).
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
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    val canShow = runCatching { info.canRequestAds() }.getOrDefault(true)
                    val priv = runCatching {
                        info.privacyOptionsRequirementStatus ==
                            com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    }.getOrDefault(false)
                    completeInit(activity, canShow, priv)
                }
            },
            {
                val canShow = runCatching { info.canRequestAds() }.getOrDefault(true)
                completeInit(activity, canShow, privacyOpt = false)
            }
        )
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
@Composable
fun OpenagentBannerAd(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    var canShow by remember(activity) { mutableStateOf(OpenagentConsentManager.canRequestAds()) }
    var privacyReq by remember(activity) { mutableStateOf(OpenagentConsentManager.isPrivacyOptionsRequired()) }

    LaunchedEffect(activity) {
        OpenagentConsentManager.prepare(activity) { ok ->
            canShow = ok
            privacyReq = OpenagentConsentManager.isPrivacyOptionsRequired()
        }
    }

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (canShow) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val widthDp = maxWidth.value.toInt().coerceIn(300, 720)
                val adSize = remember(activity, widthDp) {
                    AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp)
                }
                val adView = remember(activity, adSize) {
                    AdView(activity).apply {
                        adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                        setAdSize(adSize)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                }
                DisposableEffect(adView) {
                    onDispose { adView.destroy() }
                }
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { adView },
                    update = { view ->
                        if (view.tag != "loaded") {
                            view.tag = "loaded"
                            view.loadAd(AdRequest.Builder().build())
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(adSize.height.dp)
                )
            }
        }
        if (privacyReq) {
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

/**
 * Low-profile inline Text Ad / Sponsored card — Banner + Text Ads only (no full-screen popups).
 */
@Composable
fun OpenagentTextSponsoredStrip(
    headline: String = "Openagent ${ai.antigem.data.local.OpenagentFreeCliCatalog.DISPLAY_VERSION} · Hypron Technologies · Banner & Text Ads",
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Ad",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.padding(start = 8.dp))
            Text(
                text = headline,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
        }
    }
}
