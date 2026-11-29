package com.nazareech.nutrikey.shared.data.remote.nostr

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object NostrDefaults {
    const val KIND_APP_SPECIFIC_DATA: Int = 30078
    const val DEFAULT_RELAY_TIMEOUT_MS: Long = 8_000L

    val DEFAULT_RELAYS: List<String> = listOf(
        "wss://relay.damus.io",
        "wss://nos.lol",
        "wss://relay.primal.net",
    )
}

@Serializable
data class NostrEvent(
    val id: String,
    val pubkey: String,
    @SerialName("created_at")
    val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>>,
    val content: String,
    val sig: String,
) {
    fun dTagValue(): String? =
        tags.firstOrNull { it.size >= 2 && it[0] == "d" }?.get(1)

    fun recipientPubkeys(): List<String> =
        tags.filter { it.size >= 2 && it[0] == "p" }.map { it[1].lowercase() }
}

data class NostrFilter(
    val kinds: List<Int> = listOf(NostrDefaults.KIND_APP_SPECIFIC_DATA),
    val authors: List<String>? = null,
    val recipientPubkeys: List<String>? = null,
    val dTags: List<String>? = null,
    val sinceEpochSeconds: Long? = null,
    val limit: Int? = null,
)

sealed interface RelayIncomingFrame {
    data class EventFrame(
        val subscriptionId: String,
        val event: NostrEvent,
    ) : RelayIncomingFrame

    data class OkFrame(
        val eventId: String,
        val accepted: Boolean,
        val message: String,
    ) : RelayIncomingFrame

    data class EoseFrame(
        val subscriptionId: String,
    ) : RelayIncomingFrame

    data class NoticeFrame(
        val message: String,
    ) : RelayIncomingFrame

    data class UnknownFrame(
        val raw: String,
    ) : RelayIncomingFrame
}

data class RelayPublishResult(
    val relayUrl: String,
    val accepted: Boolean,
    val message: String? = null,
)

data class NostrFetchResult(
    val events: List<NostrEvent>,
    val succeededRelays: List<String>,
    val failedRelays: Map<String, String>,
)
