package ai.antigem.data.jarvis

import ai.antigem.R
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.util.concurrent.ConcurrentHashMap

/**
 * Low-latency SoundPool player for Jarvis Live MIT-licensed audio cues (`assets/sounds/*.wav`
 * from upstream MIT archive, branded neutrally under Openagent / Jarvis Live).
 */
internal object JarvisCuePlayer {
    private const val KIND_START = 0
    private const val KIND_LISTEN = 1
    private const val KIND_HEARD = 2
    private const val KIND_DONE = 4
    private const val KIND_ERROR = 5

    private var pool: SoundPool? = null
    private val sampleIds = ConcurrentHashMap<Int, Int>()
    private val loaded = ConcurrentHashMap<Int, Boolean>()

    @Synchronized
    fun init(context: Context) {
        if (pool != null) return
        val app = context.applicationContext
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attrs).build()
        sp.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loaded[sampleId] = true
        }
        pool = sp
        mapOf(
            KIND_START to R.raw.jarvis_cue_start,
            KIND_LISTEN to R.raw.jarvis_cue_listen,
            KIND_HEARD to R.raw.jarvis_cue_heard,
            KIND_DONE to R.raw.jarvis_cue_done,
            KIND_ERROR to R.raw.jarvis_cue_error
        ).forEach { (kind, resId) ->
            runCatching { sp.load(app, resId, 1) }
                .getOrNull()
                ?.takeIf { it > 0 }
                ?.let { sampleIds[kind] = it }
        }
    }

    /** Plays the cue if SoundPool is ready; returns true if played. */
    fun play(context: Context, kind: Int): Boolean {
        init(context)
        val sp = pool ?: return false
        val sid = sampleIds[kind] ?: return false
        if (loaded[sid] != true) return false
        return sp.play(sid, 0.72f, 0.72f, 1, 0, 1f) != 0
    }
}
