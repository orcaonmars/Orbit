package com.hydrogen.ai.data

import android.content.Context
import com.hydrogen.ai.model.ChatConnectionPreference
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The person's own ordered list of services to offer when the current one is busy, out of quota or down.
 * Never holds a key; each service's key stays in the credential store. Off unless turned on.
 */
@Serializable
data class RelayOrder(
    val enabled: Boolean = false,
    val backups: List<ChatConnectionPreference> = emptyList(),
    /** One of LIGHT, BALANCED or FULL: how much of the chat a handoff carries. */
    val carry: String = "BALANCED"
) {
    companion object {
        const val MAX_BACKUPS = 4
    }
}

interface RelayOrderStore {
    fun load(): RelayOrder
    fun save(order: RelayOrder)
}

class InMemoryRelayOrderStore(private var order: RelayOrder = RelayOrder()) : RelayOrderStore {
    override fun load() = order
    override fun save(order: RelayOrder) { this.order = order }
}

class SharedPrefsRelayOrderStore(context: Context) : RelayOrderStore {
    private val prefs = context.applicationContext.getSharedPreferences("orbit_relay_order", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // A damaged entry turns the feature off instead of guessing an order.
    override fun load(): RelayOrder = prefs.getString(KEY, null)?.let {
        runCatching { json.decodeFromString(RelayOrder.serializer(), it) }.getOrNull()
    }?.let { it.copy(backups = it.backups.take(RelayOrder.MAX_BACKUPS)) } ?: RelayOrder()

    override fun save(order: RelayOrder) {
        prefs.edit().putString(KEY, json.encodeToString(RelayOrder.serializer(), order)).apply()
    }

    private companion object { const val KEY = "order" }
}
