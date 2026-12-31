package dev.m1sk9.lunaticChat.paper.listener

import dev.m1sk9.lunaticChat.paper.chat.channel.ChannelManager
import io.papermc.paper.event.player.AsyncChatEvent
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.RegisteredListener
import java.util.UUID

internal const val GLOBAL_PREFIX = '!'

internal sealed interface ChatRoute {
    data object Global : ChatRoute

    data class Channel(
        val id: String,
        val name: String,
    ) : ChatRoute
}

/**
 * Hides channel chat from plugins that listen to the legacy [AsyncPlayerChatEvent].
 *
 * Cancelling [AsyncChatEvent] alone does not keep channel chat private: Paper posts the legacy event
 * first, through MONITOR, and plugins such as DiscordSRV read that one by default. The deprecated
 * event is therefore the only place to stop them. Once Paper removes it, this whole class can go and
 * [PlayerChatListener] can decide the route by itself.
 *
 * The legacy event is cancelled, and the cancellation lifted again before other [AsyncChatEvent]
 * listeners run. Delivering from the legacy event instead would take channel chat away from every
 * mute or filter plugin that listens to [AsyncChatEvent].
 */
class ChannelChatGate(
    private val plugin: Plugin,
) : Listener {
    private class Held(
        val playerId: UUID,
        val route: ChatRoute,
    ) {
        var releasedInto: AsyncChatEvent? = null
    }

    // Not keyed by player: Paper posts both events for one message back to back on one thread, so the
    // next message on that thread replaces whatever a legacy event without a successor left behind.
    // Not a stack either, although the outer message is lost when a plugin makes someone else chat, or
    // posts a legacy event for them, before the outer AsyncChatEvent: a leftover looks the same as an
    // outer message, so it would be kept and could later lift the cancellation of an unrelated one.
    private val held = ThreadLocal<Held?>()

    private val releaseListener =
        RegisteredListener(
            this,
            { _, event -> (event as? AsyncChatEvent)?.let(::release) },
            EventPriority.LOWEST,
            plugin,
            false,
        )

    /**
     * Puts the release ahead of every other LOWEST listener. Must be called from `onLoad`.
     *
     * Not done through PluginManager, which refuses listeners before `onEnable`. Registering there
     * would let a plugin enabled earlier cancel first, and the release would undo its mute.
     */
    fun reserveRelease() = AsyncChatEvent.getHandlerList().register(releaseListener)

    /** Withdraws [reserveRelease], for a server that turns out not to use channel chat. */
    fun close() = AsyncChatEvent.getHandlerList().unregister(releaseListener)

    // Deprecated on purpose: DiscordSRV and others read AsyncPlayerChatEvent, and listening to
    // AsyncChatEvent instead would not hide anything from them.
    @Suppress("DEPRECATION")
    fun open(channelManager: ChannelManager) {
        plugin.server.pluginManager.registerEvent(
            AsyncPlayerChatEvent::class.java,
            this,
            // Cancelling at MONITOR breaks its read-only convention, but anything earlier would run
            // before some mute plugins. A cancellation added on top of ours leaves no trace, so
            // releasing ours would let the muted message through.
            EventPriority.MONITOR,
            { _, event -> (event as? AsyncPlayerChatEvent)?.let { hold(it, channelManager) } },
            plugin,
            // Cancelled messages are still needed to clear a marker left on this thread.
            false,
        )
    }

    // Deprecated on purpose: this is the event DiscordSRV and others read, so it is the one to cancel.
    // AsyncChatEvent comes too late for that.
    @Suppress("DEPRECATION")
    private fun hold(
        event: AsyncPlayerChatEvent,
        channelManager: ChannelManager,
    ) {
        held.remove()
        if (event.isCancelled) return

        val text = PLAIN_TEXT.serialize(LEGACY_TEXT.deserialize(event.message))
        val route = channelManager.routeOf(event.player.uniqueId, text)
        held.set(Held(event.player.uniqueId, route))
        if (route is ChatRoute.Channel) event.isCancelled = true
    }

    private fun release(event: AsyncChatEvent) {
        val message = held.get() ?: return
        // Already released: this event was posted by another plugin while that message is handled.
        if (message.releasedInto != null) return
        if (message.playerId != event.player.uniqueId) return held.remove()

        message.releasedInto = event
        if (message.route is ChatRoute.Channel) event.isCancelled = false
    }

    /**
     * The route legacy listeners were shown for [event], or null if they never saw this message.
     *
     * Not looked up again here: a player who joins or leaves a channel between the two events would
     * have a message hidden as channel chat go to everyone, or the other way round.
     */
    internal fun takeRoute(event: AsyncChatEvent): ChatRoute? {
        val message = held.get()?.takeIf { it.releasedInto === event } ?: return null
        held.remove()
        return message.route
    }

    private companion object {
        val PLAIN_TEXT = PlainTextComponentSerializer.plainText()
        val LEGACY_TEXT = LegacyComponentSerializer.legacySection()
    }
}

internal fun ChannelManager.routeOf(
    playerId: UUID,
    text: String,
): ChatRoute {
    if (text.startsWith(GLOBAL_PREFIX)) return ChatRoute.Global
    val channel = getPlayerChannelContext(playerId)?.channel ?: return ChatRoute.Global
    return ChatRoute.Channel(channel.id, channel.name)
}
