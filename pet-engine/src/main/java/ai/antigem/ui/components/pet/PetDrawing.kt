package ai.antigem.ui.components.pet

import ai.antigem.i18n.L

/** Every pet. [id] is what Settings saves; [emoji] follows its name in "I'm …!", [treatEmoji] is on the menu's Treat chip. */
enum class PetKind(val id: String, val emoji: String, val treatEmoji: String, val specialEmoji: String) {
    TOM("tom", "💻", "⌨️", "⚡"),
    JERRY("jerry", "⚡", "⚡", "🚀"),
    POM("pom", "🌟", "⭐", "✨"),
    /** A picture pet from a pet pack (its saved pack ID); its name, treat and move come from the pack. */
    PACK("pack", "🐾", "🍪", "✨");

    val displayName: String get() = when (this) {
        TOM -> "Orbit"
        JERRY -> "Spark"
        POM -> "Nova"
        PACK -> L.pets.packs.kindName
    }

    /** A few words under the name in the pet grid. */
    val tag: String get() = when (this) {
        TOM -> "Smart Coding Buddy"
        JERRY -> "Fast Action Companion"
        POM -> "Helpful Live Guide"
        PACK -> L.pets.packs.kindTag
    }

    /** What it is and does (the pet's own settings page). */
    val about: String get() = when (this) {
        TOM -> "Orbit is Openagent's smart blue coding companion with a keen eye for syntax, diffs, and debugging."
        JERRY -> "Spark is Openagent's high-speed amber assistant built for quick clicks, fast navigation, and brisk tasks."
        POM -> "Nova is Openagent's mint-green helper companion that celebrates wins, cheers you on, and gently alerts when confirmation is needed."
        PACK -> L.pets.packs.kindAbout
    }

    /** The color sets (palette index = position); each pet's art has the same count. */
    val lookNames: List<String> get() = when (this) {
        TOM -> listOf("Classic Blue", "Indigo Night", "Cyan Frost", "Midnight Slate")
        JERRY -> listOf("Gold Amber", "Solar Tangerine", "Sunset Rose", "Champagne Mint")
        POM -> listOf("Mint Green", "Sky Cyan", "Soft Violet", "Coral Peach")
        PACK -> emptyList()
    }

    /** Optional choice per pet (none for Orbit/Spark/Nova). */
    val optionLabel: String? get() = null

    val optionValues: List<String> get() = emptyList()

    val defaultOption: Int get() = 0

    /** The signature move's name on the long-press menu and in Settings. */
    fun specialLabel(look: PetLook): String = when (this) {
        TOM -> "Code Pulse"
        JERRY -> "Turbo Dash"
        POM -> "Helper Orbit"
        PACK -> L.pets.packs.special
    }

    companion object {
        val DEFAULT: PetKind = TOM

        fun of(id: String?): PetKind = when (id?.lowercase()) {
            "orbit", "tom", "astra", "gemmy", "beep", "mochi", "kitsu", "frost", "cinder", "mist", "lotl" ->
                TOM
            "spark", "jerry" -> JERRY
            "nova", "pom" -> POM
            else -> entries.firstOrNull { it.id == id } ?: TOM
        }
        /** The code-drawn pets (the gallery's first part). */
        val drawn: List<PetKind> get() = entries.filter { it != PACK }
    }
}

/** One pet's look: color set, its extra option (-1 = the pet's default) and a nickname ("" = its own name). */
data class PetLook(val palette: Int = 0, val option: Int = -1, val nickname: String = "") {
    fun option(kind: PetKind): Int = if (option in kind.optionValues.indices) option else kind.defaultOption
    fun name(kind: PetKind): String = nickname.trim().ifEmpty { kind.displayName }
}

/** Ready-made battery / smoothness settings: still after [restAfter] s (0 = never), hover and moving frame rates. */
enum class PetPower(val restAfter: Int, val idleFps: Int, val moveFps: Int) {
    SAVER(2, 20, 30),
    BALANCED(5, 30, 0),
    LIVELY(15, 30, 0),
    ALWAYS(0, 30, 0)
}

/** Builds the art for [kind] in [look] at [d] px per dp (already times the user's size). */
fun createPetArt(kind: PetKind, look: PetLook, d: Float): PetArt {
    val p = look.palette.coerceIn(0, 3)
    return when (kind) {
        PetKind.TOM -> TomArt(d, p)
        PetKind.JERRY -> JerryArt(d, p)
        PetKind.POM -> PomArt(d, p)
        PetKind.PACK -> TomArt(d, p) // a pack needs its id: see createArtFor
    }
}

/** What a pet says. Shared lines for everyone, plus each pet's own hello, taps, signature move and treat. */
class PetLines(
    private val kind: PetKind,
    private val petName: String,
    private val axe: Boolean = true,
    /** A picture pet's own lines by kind (hello, tap, work, done...): used first. */
    private val custom: Map<String, List<String>> = emptyMap(),
    private val emoji: String = kind.emoji,
    private val special: String = ""
) {
    private fun c(key: String): String? = custom[key]?.randomOrNull()?.replace("{name}", petName)

    fun name(): String = c("name") ?: L.pets.common.imName(petName, emoji)

    fun hello(): String = c("hello") ?: when (kind) {
        PetKind.TOM -> listOf("Hi! 👋 Let's write some clean code.", L.components.floatingMascot.heyThere, L.components.floatingMascot.helloFriend).random()
        PetKind.JERRY -> listOf("Hi! ⚡ Ready when you are!", L.components.floatingMascot.heyThere).random()
        PetKind.POM -> listOf("Hi! 🌟 How can I help?", L.components.floatingMascot.helloFriend).random()
        PetKind.PACK -> listOf("Hi! 👋", L.components.floatingMascot.heyThere, L.components.floatingMascot.helloFriend).random()
    }

    fun tap(): String = c("tap") ?: (
        when (kind) {
            PetKind.TOM -> listOf(
                L.components.floatingMascot.heheThatTickles,
                L.components.floatingMascot.letsBuildSomethingCool,
                L.components.floatingMascot.bugsWhere,
                "Compiling thoughts… 💻"
            )
            PetKind.JERRY -> listOf(
                "Zip-zap! Need a quick tap? ⚡",
                L.components.floatingMascot.needAHand,
                L.components.floatingMascot.youreDoingGreat,
                "Fast mode ready! 🚀"
            )
            PetKind.POM -> listOf(
                L.components.floatingMascot.youreDoingGreat,
                L.components.floatingMascot.needAHand,
                L.components.floatingMascot.coffeeBreak,
                "Everything's looking great! 🌟"
            )
            PetKind.PACK -> listOf(L.components.floatingMascot.heheThatTickles, L.components.floatingMascot.needAHand, L.components.floatingMascot.youreDoingGreat)
        } + name()
        ).random()

    fun special(): String = c("special") ?: when (kind) {
        PetKind.TOM -> "Deploying clean code! 💻⚡"
        PetKind.JERRY -> "Zooming through tasks! ⚡🚀"
        PetKind.POM -> "Right beside you! 🌟✨"
        PetKind.PACK -> special.ifEmpty { "✨" }
    }

    /** The second half of a two-part move (falls back to [special]). */
    fun special2(): String = special()

    fun eat(): String = c("eat") ?: listOf(
        L.pets.common.yum,
        when (kind) {
            PetKind.TOM -> "Fresh syntax boost! 💻"
            PetKind.JERRY -> "Turbo charge! ⚡"
            PetKind.POM -> "Sparkly treat! ⭐"
            PetKind.PACK -> L.pets.common.yum
        }
    ).random()

    fun work(): String = c("work") ?: listOf(
        L.components.floatingMascot.onIt, "Thinking… 🤔", L.components.floatingMascot.agentIsCooking,
        when (kind) {
            PetKind.TOM -> "Reviewing code paths… 💻"
            PetKind.JERRY -> "Executing swiftly… ⚡"
            PetKind.POM -> "Guiding the workspace… 🌟"
            PetKind.PACK -> L.components.floatingMascot.onIt
        }
    ).random()

    fun grab(): String = c("grab") ?: listOf("Woah! 😲", L.components.floatingMascot.whereAreWeGoing, L.components.floatingMascot.upWeGo, L.components.floatingMascot.carefulWithMe).random()
    fun fling(): String = c("fling") ?: listOf("Wheeee! 🚀", "Yaaay! 🎢", L.components.floatingMascot.woohoo).random()
    fun ouch(): String = c("ouch") ?: listOf("Ouch! 💫", L.components.floatingMascot.oof, "Bonk! 🤕").random()
    fun dizzy(): String = c("dizzy") ?: listOf(L.components.floatingMascot.woahDizzy, L.components.floatingMascot.theRoomIsSpinning).random()
    fun angry(): String = c("angry") ?: listOf(L.components.floatingMascot.heyStopPoking, L.components.floatingMascot.grrThatsEnough).random()
    fun wake(): String = c("wake") ?: listOf(L.components.floatingMascot.huhImAwake, L.components.floatingMascot.fiveMoreMinutes, L.components.floatingMascot.whaOhHi).random()
    fun done(): String = c("done") ?: listOf("Done! ✨", L.components.floatingMascot.taDa, L.components.floatingMascot.allFinished).random()
    fun dance(): String = c("dance") ?: L.components.floatingMascot.letsDance
    fun nap(): String = c("nap") ?: L.components.floatingMascot.napTime
    fun bye(): String = c("bye") ?: L.components.floatingMascot.byeBye
    /** A chat waits for the user ([appLine] is the app's own "X needs you"). */
    fun waiting(chatTitle: String, appLine: String): String = c("waiting")?.replace("{chat}", chatTitle) ?: appLine
    fun failed(line: String): String = c("error") ?: line

    companion object {
        val EMPTY get() = PetLines(PetKind.TOM, "Tom")
    }
}
