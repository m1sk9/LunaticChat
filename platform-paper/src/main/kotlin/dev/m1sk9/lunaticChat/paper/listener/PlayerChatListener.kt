package dev.m1sk9.lunaticChat.paper.listener

import dev.m1sk9.lunaticChat.engine.debug.DebugCategory
import dev.m1sk9.lunaticChat.engine.debug.DebugLogger
import dev.m1sk9.lunaticChat.paper.chat.channel.ChannelManager
import dev.m1sk9.lunaticChat.paper.chat.handler.ChannelDelivery
import dev.m1sk9.lunaticChat.paper.chat.handler.ChannelMessageHandler
import dev.m1sk9.lunaticChat.paper.converter.RomanjiConverter
import dev.m1sk9.lunaticChat.paper.converter.convertWithRomajiBlocking
import dev.m1sk9.lunaticChat.paper.i18n.LanguageManager
import dev.m1sk9.lunaticChat.paper.i18n.MessageFormatter
import dev.m1sk9.lunaticChat.paper.settings.PlayerSettingsManager
import dev.m1sk9.lunaticChat.paper.velocity.CrossServerChatManager
import io.papermc.paper.event.player.AsyncChatEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener

class PlayerChatListener(
    private val channelManager: ChannelManager?,
    private val channelMessageHandler: ChannelMessageHandler?,
    private val channelChatGate: ChannelChatGate,
    private val romajiConverter: RomanjiConverter?,
    private val settingsManager: PlayerSettingsManager,
    private val crossServerChatManager: CrossServerChatManager?,
    private val languageManager: LanguageManager,
    private val debug: DebugLogger = DebugLogger.Disabled,
) : Listener {
    private val plainTextSerializer = PlainTextComponentSerializer.plainText()

    // Not ignoreCancelled: the route has to be taken for a muted message too, or it would stay behind.
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onChat(event: AsyncChatEvent) {
        val heldRoute = channelChatGate.takeRoute(event)
        if (event.isCancelled) return

        val message = plainTextSerializer.serialize(event.message())
        val route = heldRoute ?: channelManager?.routeOf(event.player.uniqueId, message) ?: ChatRoute.Global

        if (route is ChatRoute.Channel && channelMessageHandler != null) {
            handleChannelChat(event, route, message, channelMessageHandler)
        } else {
            handleGlobalChat(event, message)
        }
    }

    private fun handleChannelChat(
        event: AsyncChatEvent,
        route: ChatRoute.Channel,
        message: String,
        handler: ChannelMessageHandler,
    ) {
        val player = event.player
        debug.log(DebugCategory.CHAT) { "Routing ${player.name} to channel ${route.id}" }

        event.isCancelled = true
        event.viewers().clear()
        event.message(Component.empty())

        when (handler.sendChannelMessage(player, route.id, convert(player, message))) {
            ChannelDelivery.DELIVERED -> Unit
            ChannelDelivery.NOT_MEMBER -> notifyUndelivered(player, route, "channel.undelivered.notMember")
            ChannelDelivery.CHANNEL_NOT_FOUND -> notifyUndelivered(player, route, "channel.undelivered.channelNotFound")
        }
    }

    private fun notifyUndelivered(
        player: Player,
        route: ChatRoute.Channel,
        messageKey: String,
    ) {
        debug.log(DebugCategory.CHAT) { "Dropped a message from ${player.name} to channel ${route.id}: $messageKey" }
        player.sendMessage(
            MessageFormatter.formatError(languageManager.getMessage(messageKey, mapOf("channel" to route.name))),
        )
    }

    /**
     * Handles global chat message routing, relaying through Velocity when cross-server chat is
     * enabled (in which case [crossServerChatManager] is non-null).
     */
    private fun handleGlobalChat(
        event: AsyncChatEvent,
        message: String,
    ) {
        val player = event.player
        val hasPrefix = message.startsWith(GLOBAL_PREFIX)
        val messageWithoutPrefix = if (hasPrefix) message.drop(1).trim() else message

        if (hasPrefix && messageWithoutPrefix.isEmpty()) {
            debug.log(DebugCategory.CHAT) { "Cancelled a bare '$GLOBAL_PREFIX' from ${player.name}" }
            event.isCancelled = true
            return
        }

        debug.log(DebugCategory.CHAT) {
            "Routing ${player.name} to global chat (relayed across servers: ${crossServerChatManager != null})"
        }

        val displayMessage = convert(player, messageWithoutPrefix)
        crossServerChatManager?.sendGlobalMessage(player.uniqueId, player.name, displayMessage)
        event.message(Component.text(displayMessage))
    }

    private fun convert(
        player: Player,
        message: String,
    ): String =
        if (romajiConverter != null && settingsManager.getSettings(player.uniqueId).japaneseConversionEnabled) {
            convertWithRomajiBlocking(message, romajiConverter)
        } else {
            message
        }
}
