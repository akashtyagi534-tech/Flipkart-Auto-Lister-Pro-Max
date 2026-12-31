package com.lisa.ai.motion

enum class LisaMotionMode {
    IDLE,
    LISTENING,
    SPEAKING,
    TURN_LEFT,
    TURN_RIGHT,
    NOD,
    DANCE,
    WALK_FORWARD,
    WALK_BACKWARD,
    WALK_LEFT,
    WALK_RIGHT,
    ROTATE_360,
    WAVE,
    NAMASTE,
    LAUGH,
    SMILE,
    THINK,
    EXPLAIN,
    SIT,
    STAND,
    LOOK_AROUND,
    LOOK_AT_USER,
    HAPPY,
    SAD,
    SURPRISED
}

enum class LisaMotionCommand(
    val mode: LisaMotionMode?,
    val reply: String,
) {
    STOP(null, "Theek hai, ruk gayi."),
    DANCE(LisaMotionMode.DANCE, "Chalo, dance time! 💃"),
    WALK_FORWARD(LisaMotionMode.WALK_FORWARD, "Aa rahi hoon tere paas!"),
    WALK_BACKWARD(LisaMotionMode.WALK_BACKWARD, "Theek hai, peeche hat rahi hoon."),
    WALK_LEFT(LisaMotionMode.WALK_LEFT, "Left taraf chalti hoon."),
    WALK_RIGHT(LisaMotionMode.WALK_RIGHT, "Right taraf chalti hoon."),
    TURN_LEFT(LisaMotionMode.TURN_LEFT, "Left ghoom rahi hoon."),
    TURN_RIGHT(LisaMotionMode.TURN_RIGHT, "Right ghoom rahi hoon."),
    ROTATE_360(LisaMotionMode.ROTATE_360, "Dekho, poora 360 ghoom kar dikhati hoon!"),
    WAVE(LisaMotionMode.WAVE, "Hello! Haath hila rahi hoon 👋"),
    NAMASTE(LisaMotionMode.NAMASTE, "Namaste! 🙏"),
    SMILE(LisaMotionMode.SMILE, "Muskura diya! 😊"),
    LAUGH(LisaMotionMode.LAUGH, "Hahaha! Bahut funny!"),
    THINK(LisaMotionMode.THINK, "Hmm, soche ja rahi hoon..."),
    EXPLAIN(LisaMotionMode.EXPLAIN, "Chalo, haath se samjhati hoon."),
    SIT(LisaMotionMode.SIT, "Baith gayi, ab bolo."),
    STAND(LisaMotionMode.STAND, "Khadi ho gayi."),
    LOOK_AROUND(LisaMotionMode.LOOK_AROUND, "Idhar-udhar dekh rahi hoon."),
    LOOK_AT_USER(LisaMotionMode.LOOK_AT_USER, "Teri taraf dekh rahi hoon."),
    HAPPY(LisaMotionMode.HAPPY, "Main bahut khush hoon!"),
    SAD(LisaMotionMode.SAD, "Hmm... udaas mood hai."),
    SURPRISED(LisaMotionMode.SURPRISED, "Ooh! Sach me?"),
    NOD(LisaMotionMode.NOD, "Haan, bilkul."),
}

data class LisaMotionState(
    val mode: LisaMotionMode = LisaMotionMode.IDLE,
    val danceEnabled: Boolean = false,
    val yawDegrees: Float = 0f,
    val energy: Float = 0.2f,
    val seated: Boolean = false,
    val actionNonce: Int = 0,
    val lastCommand: LisaMotionCommand? = null,
)

object LisaMotionRouter {

    private val directCommandWords = setOf(
        "lisa", "hey", "please", "zara", "abhi", "ek", "baar", "ho", "raho", "jao", "ja",
        "dance", "nach", "naach", "ruko", "ruk", "stop", "band", "karo", "kar", "do", "de",
        "dikhao", "dikha", "ghoom", "ghum", "ghumo", "ke", "360", "poora", "round", "turn",
        "around", "left", "right", "baaye", "daaye", "mere", "paas", "aao", "come", "closer",
        "here", "walk", "forward", "chalo", "chal", "aage", "badho", "idhar", "peeche", "piche",
        "backward", "go", "back", "door", "haath", "hilao", "hilaao", "wave", "bye", "goodbye",
        "tata", "alvida", "namaste", "namaskar", "smile", "muskurao", "muskura", "laugh", "hasi",
        "hanso", "hasso", "think", "socho", "sochna", "soch", "explain", "samjhao", "samjhaao",
        "baitho", "baith", "sit", "down", "khade", "stand", "up", "utho", "uth", "look", "udhar",
        "aas", "dekho", "dekh", "yahan", "at", "me", "taraf", "happy", "khush", "celebrate",
        "khushi", "sad", "dukhi", "udaas", "surprise", "hairan", "shock", "wow", "nod", "haan",
        "bolo", "hello", "hi", "music", "play", "bajao", "chalao", "gaana", "song",
    )

    fun matchCommand(rawInput: String): LisaMotionCommand? {
        val q = rawInput.trim().lowercase()
        if (q.isBlank()) return null
        val normalized = q.replace(Regex("[^a-z0-9\\u0900-\\u097F]+"), " ").trim()
        val words = normalized.split(" ").filter { it.isNotBlank() }.toSet()
        fun has(vararg phrases: String): Boolean = phrases.any { q.contains(it) }
        fun hasWord(vararg candidates: String): Boolean = candidates.any { it in words }
        fun phraseOrWord(phrase: String, word: String): Boolean =
            q.contains(phrase) || word in words

        return when {
            has("stop dance", "dance band", "dance stop", "ruk jao", "band karo", "bas karo") ||
                phraseOrWord("ruko", "ruko") || phraseOrWord("stop", "stop") -> LisaMotionCommand.STOP
            has("dance", "nach", "naach", "music play", "music bajao", "music chalao",
                "gaana bajao", "gaana chalao", "song play", "music") && !has("music band") ->
                LisaMotionCommand.DANCE
            has("360", "ghoom kar", "ghoom ke", "ghum kar", "ghum ke", "turn around",
                "poora ghoom", "round ghoom") -> LisaMotionCommand.ROTATE_360
            has("mere paas aao", "paas aao", "come closer", "come here", "walk forward",
                "forward chalo", "aage chalo", "aage badho", "idhar aao") ->
                LisaMotionCommand.WALK_FORWARD
            has("peeche jao", "piche jao", "peeche chalo", "walk backward", "go back",
                "door jao", "peeche hat") -> LisaMotionCommand.WALK_BACKWARD
            has("left chalo", "left walk", "baaye chalo", "baaye jao", "walk left") ->
                LisaMotionCommand.WALK_LEFT
            has("right chalo", "right walk", "daaye chalo", "daaye jao", "walk right") ->
                LisaMotionCommand.WALK_RIGHT
            has("turn left", "left ghum") || (!has("left chalo", "baaye chalo") && "baaye" in words) ->
                LisaMotionCommand.TURN_LEFT
            has("turn right", "right ghum") || (!has("right chalo", "daaye chalo") && "daaye" in words) ->
                LisaMotionCommand.TURN_RIGHT
            has("haath hilao", "haath hilaao", "goodbye") || hasWord("wave", "bye", "tata", "alvida") ||
                (normalized == "hello" || normalized == "hi" || normalized == "hello lisa" ||
                    normalized == "hi lisa" || normalized == "hey lisa") -> LisaMotionCommand.WAVE
            has("namaste", "namaskar") -> LisaMotionCommand.NAMASTE
            has("smile", "muskurao", "muskura") -> LisaMotionCommand.SMILE
            has("laugh", "hasi") || hasWord("hanso", "hasso") -> LisaMotionCommand.LAUGH
            has("think", "socho", "sochna", "soch kar") -> LisaMotionCommand.THINK
            has("explain", "samjhao", "samjhaao") -> LisaMotionCommand.EXPLAIN
            has("baitho", "baith jao") || (normalized == "sit" || "sit down" in q || "sit karo" in q) ->
                LisaMotionCommand.SIT
            has("khade ho", "khade raho", "stand up", "stand karo") ||
                (normalized == "stand" || hasWord("utho")) || has("uth jao") -> LisaMotionCommand.STAND
            has("look around", "idhar udhar dekho", "aas paas dekho", "around dekho") ->
                LisaMotionCommand.LOOK_AROUND
            has("idhar dekho", "yahan dekho", "look at me", "look here", "mere taraf dekho",
                "idhar dekh") -> LisaMotionCommand.LOOK_AT_USER
            has("happy", "khush", "celebrate", "khushi") -> LisaMotionCommand.HAPPY
            has("surprise", "hairan", "shock", "wow") -> LisaMotionCommand.SURPRISED
            has("sad", "dukhi", "udaas") || "sad" in words -> LisaMotionCommand.SAD
            has("nod", "haan bolo") -> LisaMotionCommand.NOD
            else -> null
        }
    }

    fun isDirectCommand(rawInput: String): Boolean {
        if (matchCommand(rawInput) == null) return false
        val tokens = rawInput.lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097F\\s]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .split(" ")
        return tokens.isNotEmpty() && tokens.size <= 6 && tokens.all { it in directCommandWords }
    }

    fun replyFor(command: LisaMotionCommand, rawInput: String = ""): String {
        val q = rawInput.lowercase()
        if (command == LisaMotionCommand.WAVE &&
            listOf("bye", "goodbye", "tata", "alvida").any { q.contains(it) }
        ) {
            return "Bye! Phir milte hain 👋"
        }
        return command.reply
    }

    fun resolveCommand(
        rawInput: String,
        current: LisaMotionState,
        isListening: Boolean,
        isSpeaking: Boolean,
    ): LisaMotionState {
        val command = matchCommand(rawInput)
        if (command != null) {
            return applyCommand(command, current, isListening, isSpeaking)
        }
        // Keep persistent/one-shot physical actions alive while voice state changes;
        // they are returned to the voice mode by completeAction() / the STOP command.
        if (current.danceEnabled || isOneShot(current.mode) || current.mode == LisaMotionMode.SIT) {
            return current
        }
        return current.copy(
            mode = baseVoiceMode(isListening, isSpeaking),
            yawDegrees = 0f,
            energy = voiceEnergy(isListening, isSpeaking),
        )
    }

    private fun applyCommand(
        command: LisaMotionCommand,
        current: LisaMotionState,
        isListening: Boolean,
        isSpeaking: Boolean,
    ): LisaMotionState {
        val nextNonce = current.actionNonce + 1
        val mode = command.mode
        if (command == LisaMotionCommand.STOP) {
            return current.copy(
                mode = baseVoiceMode(isListening, isSpeaking),
                danceEnabled = false,
                yawDegrees = 0f,
                energy = voiceEnergy(isListening, isSpeaking),
                actionNonce = nextNonce,
                lastCommand = command,
            )
        }
        if (mode == null) return current
        return when (mode) {
            LisaMotionMode.DANCE -> current.copy(
                mode = mode, danceEnabled = true, yawDegrees = 0f, energy = 1f,
                actionNonce = nextNonce, lastCommand = command,
            )
            LisaMotionMode.TURN_LEFT -> current.copy(
                mode = mode, danceEnabled = false, yawDegrees = -28f, energy = 0.65f,
                actionNonce = nextNonce, lastCommand = command,
            )
            LisaMotionMode.TURN_RIGHT -> current.copy(
                mode = mode, danceEnabled = false, yawDegrees = 28f, energy = 0.65f,
                actionNonce = nextNonce, lastCommand = command,
            )
            LisaMotionMode.NOD -> current.copy(
                mode = mode, danceEnabled = false, yawDegrees = 0f, energy = 0.55f,
                actionNonce = nextNonce, lastCommand = command,
            )
            LisaMotionMode.SIT -> current.copy(
                mode = mode, danceEnabled = false, yawDegrees = 0f, energy = 0.3f,
                seated = true, actionNonce = nextNonce, lastCommand = command,
            )
            LisaMotionMode.STAND -> current.copy(
                mode = mode, danceEnabled = false, yawDegrees = 0f, energy = 0.4f,
                seated = false, actionNonce = nextNonce, lastCommand = command,
            )
            else -> current.copy(
                mode = mode,
                danceEnabled = false,
                yawDegrees = 0f,
                energy = when (mode) {
                    LisaMotionMode.WALK_LEFT, LisaMotionMode.WALK_RIGHT,
                    LisaMotionMode.WALK_FORWARD, LisaMotionMode.WALK_BACKWARD -> 0.7f
                    LisaMotionMode.ROTATE_360 -> 0.75f
                    LisaMotionMode.LAUGH, LisaMotionMode.HAPPY -> 0.85f
                    LisaMotionMode.SAD -> 0.2f
                    LisaMotionMode.SURPRISED -> 0.8f
                    LisaMotionMode.THINK -> 0.35f
                    LisaMotionMode.EXPLAIN -> 0.65f
                    else -> 0.55f
                },
                actionNonce = nextNonce,
                lastCommand = command,
            )
        }
    }

    fun isOneShot(mode: LisaMotionMode): Boolean = mode in oneShotDurations

    fun durationMs(mode: LisaMotionMode): Long = oneShotDurations[mode] ?: 0L

    fun completeAction(
        current: LisaMotionState,
        isListening: Boolean,
        isSpeaking: Boolean,
    ): LisaMotionState {
        if (current.danceEnabled || !isOneShot(current.mode)) return current
        return current.copy(
            mode = baseVoiceMode(isListening, isSpeaking),
            yawDegrees = 0f,
            energy = voiceEnergy(isListening, isSpeaking),
            lastCommand = null,
        )
    }

    private fun baseVoiceMode(isListening: Boolean, isSpeaking: Boolean): LisaMotionMode = when {
        isSpeaking -> LisaMotionMode.SPEAKING
        isListening -> LisaMotionMode.LISTENING
        else -> LisaMotionMode.IDLE
    }

    private fun voiceEnergy(isListening: Boolean, isSpeaking: Boolean): Float = when {
        isSpeaking -> 0.85f
        isListening -> 0.65f
        else -> 0.2f
    }

    private val oneShotDurations: Map<LisaMotionMode, Long> = mapOf(
        LisaMotionMode.WALK_FORWARD to 2400L,
        LisaMotionMode.WALK_BACKWARD to 2400L,
        LisaMotionMode.WALK_LEFT to 2400L,
        LisaMotionMode.WALK_RIGHT to 2400L,
        LisaMotionMode.TURN_LEFT to 1300L,
        LisaMotionMode.TURN_RIGHT to 1300L,
        LisaMotionMode.ROTATE_360 to 2600L,
        LisaMotionMode.WAVE to 2200L,
        LisaMotionMode.NAMASTE to 2200L,
        LisaMotionMode.SMILE to 1800L,
        LisaMotionMode.LAUGH to 1800L,
        LisaMotionMode.THINK to 2400L,
        LisaMotionMode.EXPLAIN to 2600L,
        LisaMotionMode.STAND to 900L,
        LisaMotionMode.LOOK_AROUND to 2600L,
        LisaMotionMode.LOOK_AT_USER to 1600L,
        LisaMotionMode.HAPPY to 2200L,
        LisaMotionMode.SAD to 2400L,
        LisaMotionMode.SURPRISED to 1600L,
        LisaMotionMode.NOD to 1100L,
    )
}

