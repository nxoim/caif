package com.nxoim.caif.shared

/**
 * What a flight turns into its destination.
 */
internal sealed interface Outgoing {
    val place: Participant

    class Live(val participant: Participant) : Outgoing {
        override val place get() = participant
    }

    class Interrupted(
        val outgoing: Live,
        val incoming: Participant,
        val progress: Float,
        val effect: SharedElementEffect
    ) : Outgoing {
        override val place get() = incoming
    }

    fun participants() = when (this) {
        is Live -> listOf(participant)
        is Interrupted -> listOf(outgoing.participant, incoming)
    }

    fun participantOrNull() = (this as? Live)?.participant

    /**
     * Only the latest interruption is remembered. Of older ones,
     * the content that was visible the most is left.
     */
    fun simplified(): Live = when (this) {
        is Live -> this
        is Interrupted -> if (progress < 0.5f) outgoing else Live(incoming)
    }
}
