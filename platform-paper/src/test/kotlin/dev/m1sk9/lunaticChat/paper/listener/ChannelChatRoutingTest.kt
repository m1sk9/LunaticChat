package dev.m1sk9.lunaticChat.paper.listener

import dev.m1sk9.lunaticChat.engine.chat.channel.ChannelRole
import dev.m1sk9.lunaticChat.engine.debug.DebugLogger
import dev.m1sk9.lunaticChat.engine.settings.PlayerChatSettings
import dev.m1sk9.lunaticChat.paper.TestUtils
import dev.m1sk9.lunaticChat.paper.chat.channel.ChannelManager
import dev.m1sk9.lunaticChat.paper.chat.channel.ChannelStorage
import dev.m1sk9.lunaticChat.paper.chat.handler.ChannelMessageHandler
import dev.m1sk9.lunaticChat.paper.config.key.ChannelChatFeatureConfig
import dev.m1sk9.lunaticChat.paper.converter.RomanjiConverter
import dev.m1sk9.lunaticChat.paper.i18n.LanguageManager
import dev.m1sk9.lunaticChat.paper.settings.PlayerSettingsManager
import dev.m1sk9.lunaticChat.paper.velocity.CrossServerChatManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import io.papermc.paper.chat.ChatRenderer
import io.papermc.paper.event.player.AsyncChatEvent
import kotlinx.coroutines.CancellationException
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.chat.SignedMessage
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.bukkit.plugin.EventExecutor
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.RegisteredListener
import java.util.UUID
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Runs messages through the real handler lists in the order Paper's ChatProcessor uses: the legacy
 * event through MONITOR first, then AsyncChatEvent, which inherits its body and cancellation.
 */
@Suppress(
    // Deprecated on purpose: the tests post AsyncPlayerChatEvent and listen to it as DiscordSRV does.
    // With AsyncChatEvent alone they could not notice a leak.
    "DEPRECATION",
)
class ChannelChatRoutingTest {
    private val aliceId = TestUtils.createTestUUID(1)
    private val bobId = TestUtils.createTestUUID(2)
    private val carolId = TestUtils.createTestUUID(3)
    private val alice = TestUtils.createMockPlayer(uuid = aliceId, name = "Alice")
    private val bob = TestUtils.createMockPlayer(uuid = bobId, name = "Bob")
    private val carol = TestUtils.createMockPlayer(uuid = carolId, name = "Carol")

    private val plugin = pluginRegisteringForReal()
    private val otherPlugin = pluginRegisteringForReal()
    private val crossServerChatManager = mockk<CrossServerChatManager>(relaxed = true)
    private val languageManager =
        mockk<LanguageManager>(relaxed = true) {
            every { getMessage(any(), any()) } answers { "${firstArg<String>()} ${secondArg<Map<String, String>>()["channel"]}" }
        }
    private val channels =
        ChannelManager(
            storage = mockk<ChannelStorage>(relaxed = true),
            logger = Logger.getAnonymousLogger().apply { useParentHandlers = false },
            config = ChannelChatFeatureConfig(enabled = true),
        )
    private val gate = ChannelChatGate(plugin)
    private val romajiConverter = mockk<RomanjiConverter> { coEvery { convert(any()) } throws CancellationException("shutting down") }
    private val settingsManager =
        mockk<PlayerSettingsManager> {
            every { getSettings(any()) } answers { PlayerChatSettings(uuid = firstArg(), japaneseConversionEnabled = false) }
        }

    /** What a legacy MONITOR listener such as DiscordSRV would forward. */
    private val forwarded = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        mockkStatic(Bukkit::class)
        every { Bukkit.getPlayer(any<UUID>()) } returns null
        mapOf(aliceId to alice, bobId to bob, carolId to carol).forEach { (id, player) -> every { Bukkit.getPlayer(id) } returns player }

        channels.createChannel(TestUtils.createTestChannel(id = "staff", name = "Staff", ownerId = aliceId))
        channels.addMember("staff", bobId, ChannelRole.MEMBER)
        channels.createChannel(TestUtils.createTestChannel(id = "other", name = "Other", ownerId = carolId))
        channels.setPlayerChannel(carolId, null)

        gate.reserveRelease()
        gate.open(channels)
        val listener =
            PlayerChatListener(
                channelManager = channels,
                channelMessageHandler =
                    ChannelMessageHandler(
                        TestUtils.createTestMessageFormats(),
                        null,
                        channels,
                        languageManager,
                        null,
                        DebugLogger.Disabled,
                    ),
                channelChatGate = gate,
                romajiConverter = romajiConverter,
                settingsManager = settingsManager,
                crossServerChatManager = crossServerChatManager,
                languageManager = languageManager,
            )
        AsyncChatEvent.getHandlerList().register(
            RegisteredListener(listener, { _, e -> listener.onChat(e as AsyncChatEvent) }, EventPriority.HIGHEST, plugin, false),
        )
        onLegacy(EventPriority.MONITOR) { if (!it.isCancelled) forwarded += it.message }
    }

    @AfterTest
    fun tearDown() {
        AsyncChatEvent.getHandlerList().run { listOf(plugin, otherPlugin).forEach(::unregister) }
        AsyncPlayerChatEvent.getHandlerList().run { listOf(plugin, otherPlugin).forEach(::unregister) }
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `a channel message reaches its members and is hidden from both events`() {
        val result = chat(alice, "secret")

        assertTrue(result.isCancelled)
        assertTrue(result.viewers().isEmpty())
        assertEquals("", result.text())
        assertEquals(1, bob.channelMessages("secret"))
        assertEquals(0, carol.channelMessages("secret"))
        assertEquals(emptyList(), forwarded)
    }

    @Test
    fun `a channel message whose conversion throws does not fall through to global chat`() {
        every { settingsManager.getSettings(aliceId) } returns PlayerChatSettings(uuid = aliceId, japaneseConversionEnabled = true)

        val result = chat(alice, "secret")

        assertTrue(result.isCancelled)
        assertTrue(result.viewers().isEmpty())
        assertEquals("", result.text())
        assertEquals(emptyList(), forwarded)
        verify(exactly = 0) { crossServerChatManager.sendGlobalMessage(any(), any(), any()) }
    }

    @Test
    fun `a message prefixed with an exclamation mark goes to global chat from inside a channel`() {
        val result = chat(alice, "! hello all")

        assertFalse(result.isCancelled)
        assertEquals("hello all", result.text())
        assertEquals(listOf("! hello all"), forwarded)
        assertEquals(0, bob.channelMessages("hello all"))
    }

    @Test
    fun `a prefix behind legacy colour codes still selects global chat`() {
        onLegacy(EventPriority.NORMAL) { it.message = "§a" + it.message }

        assertFalse(chat(alice, "!hello").isCancelled)
        assertEquals(listOf("§a!hello"), forwarded)
    }

    @Test
    fun `a bare exclamation mark is discarded`() {
        assertTrue(chat(alice, "!").isCancelled)
        verify(exactly = 0) { crossServerChatManager.sendGlobalMessage(any(), any(), any()) }
    }

    @Test
    fun `a player without a channel chats globally`() {
        val result = chat(carol, "hi")

        assertFalse(result.isCancelled)
        assertEquals("hi", result.text())
        assertEquals(listOf("hi"), forwarded)
        verify { crossServerChatManager.sendGlobalMessage(carolId, "Carol", "hi") }
    }

    @Test
    fun `a legacy mute is never lifted, up to the priority just before the gate`() {
        EventPriority.entries.filter { it < EventPriority.MONITOR }.forEach { priority ->
            val mute = onLegacy(priority) { it.isCancelled = true }

            assertTrue(chat(alice, "muted at $priority").isCancelled, "legacy mute at $priority")
            AsyncPlayerChatEvent.getHandlerList().unregister(mute)
        }
        verify(exactly = 0) { bob.sendMessage(any<Component>()) }
        verifyNoNotice(alice)
    }

    @Test
    fun `a modern mute stops channel chat without a notice`() {
        EventPriority.entries.filter { it < EventPriority.HIGHEST }.forEach { priority ->
            val mute = onModern(priority) { it.isCancelled = true }

            assertTrue(chat(alice, "muted at $priority").isCancelled, "modern mute at $priority")
            AsyncChatEvent.getHandlerList().unregister(mute)
        }
        verify(exactly = 0) { bob.sendMessage(any<Component>()) }
        verifyNoNotice(alice)
    }

    @Test
    fun `a message muted after its sender left the channel brings no notice`() {
        onModern(EventPriority.LOW) {
            leave(aliceId)
            it.isCancelled = true
        }

        chat(alice, "secret")

        verifyNoNotice(alice)
    }

    @Test
    fun `filters on either event change what the channel receives`() {
        onLegacy(EventPriority.HIGHEST) { it.message = it.message.replace("bad", "***") }
        onModern(EventPriority.NORMAL) { it.message(Component.text(it.text().replace("worse", "---"))) }

        chat(alice, "bad and worse")

        assertEquals(1, bob.channelMessages("*** and ---"))
    }

    @Test
    fun `leaving before delivery tells only the sender and reaches nobody else`() {
        onModern(EventPriority.LOW) { leave(aliceId) }

        val result = chat(alice, "secret")

        assertTrue(result.isCancelled)
        assertEquals("", result.text())
        assertEquals(listOf("[LC] channel.undelivered.notMember Staff"), alice.received())
        assertEquals(emptyList(), bob.received())
        assertEquals(emptyList(), forwarded)
        verify(exactly = 0) { crossServerChatManager.sendGlobalMessage(any(), any(), any()) }
    }

    @Test
    fun `being banned before delivery is reported like leaving`() {
        onModern(EventPriority.LOW) { if (it.player == bob) channels.banPlayer("staff", bobId) }
        channels.setPlayerChannel(bobId, "staff")

        chat(bob, "secret")

        assertEquals(listOf("[LC] channel.undelivered.notMember Staff"), bob.received())
        assertEquals(emptyList(), alice.received())
    }

    @Test
    fun `a channel deleted before delivery is reported as gone`() {
        onModern(EventPriority.LOW) { channels.deleteChannel("staff", aliceId) }

        assertTrue(chat(alice, "secret").isCancelled)
        assertEquals(listOf("[LC] channel.undelivered.channelNotFound Staff"), alice.received())
        assertEquals(emptyList(), bob.received())
    }

    @Test
    fun `switching channels before delivery keeps the message in the channel it was written for`() {
        channels.addMember("other", aliceId, ChannelRole.MEMBER)
        onModern(EventPriority.LOW) { channels.setPlayerChannel(aliceId, "other") }

        chat(alice, "secret")

        assertEquals(1, bob.channelMessages("secret"))
        assertEquals(emptyList(), carol.received())
        verifyNoNotice(alice)
    }

    @Test
    fun `disconnecting before delivery still delivers to the channel`() {
        onModern(EventPriority.LOW) { channels.setPlayerChannel(aliceId, null) }

        assertTrue(chat(alice, "secret").isCancelled)
        assertEquals(1, bob.channelMessages("secret"))
    }

    @Test
    fun `joining a channel after writing does not pull a global message into it`() {
        onModern(EventPriority.LOW) { channels.setPlayerChannel(carolId, "other") }

        assertFalse(chat(carol, "hi").isCancelled)
        assertEquals(listOf("hi"), forwarded)
    }

    @Test
    fun `a legacy event that never becomes a modern one does not affect the next message`() {
        post(AsyncPlayerChatEvent(true, alice, "probe", mutableSetOf()))

        val global = chat(carol, "hi")
        val muted = onLegacy(EventPriority.LOWEST) { it.isCancelled = true }
        post(AsyncPlayerChatEvent(true, alice, "probe", mutableSetOf()))
        val afterMute = chat(alice, "muted")
        AsyncPlayerChatEvent.getHandlerList().unregister(muted)

        assertFalse(global.isCancelled)
        assertTrue(afterMute.isCancelled)
        assertEquals(0, bob.channelMessages("muted"))
        assertEquals(1, bob.also { chat(alice, "next") }.channelMessages("next"))
    }

    @Test
    fun `a marker left behind does not lift the cancellation of a muted message`() {
        post(AsyncPlayerChatEvent(true, alice, "probe", mutableSetOf()))
        onLegacy(EventPriority.LOWEST) { it.isCancelled = true }

        assertTrue(chat(alice, "muted").isCancelled)
        assertEquals(emptyList(), bob.received())
    }

    @Test
    fun `an event posted by another plugin while a message is handled keeps its own cancellation`() {
        var nested: AsyncChatEvent? = null
        onModern(EventPriority.LOW) {
            if (nested == null) {
                nested = modernEvent(alice, "nested", cancelled = true)
                post(nested)
            }
        }

        chat(alice, "secret")

        assertTrue(nested!!.isCancelled)
        assertEquals(1, bob.channelMessages("secret"))
        assertEquals(0, bob.channelMessages("nested"))
    }

    @Test
    fun `a message only seen as a modern event is routed by the active channel`() {
        val event = modernEvent(alice, "secret", cancelled = false).also(::post)

        assertTrue(event.isCancelled)
        assertEquals(1, bob.channelMessages("secret"))
    }

    @Test
    fun `the release stays ahead of listeners registered later at the lowest priority`() {
        onModern(EventPriority.LOWEST) { }

        assertEquals(
            plugin,
            AsyncChatEvent
                .getHandlerList()
                .registeredListeners
                .first()
                .plugin,
        )
    }

    @Test
    fun `closing the gate leaves none of its listeners behind`() {
        val unused = pluginRegisteringForReal()
        val closed = ChannelChatGate(unused).apply { reserveRelease() }

        closed.close()

        val listeners = AsyncChatEvent.getHandlerList().registeredListeners + AsyncPlayerChatEvent.getHandlerList().registeredListeners
        assertTrue(listeners.none { it.plugin == unused })
    }

    private fun chat(
        player: Player,
        message: String,
    ): AsyncChatEvent {
        val legacy = AsyncPlayerChatEvent(true, player, message, mutableSetOf()).also(::post)
        return modernEvent(player, legacy.message, legacy.isCancelled).also(::post)
    }

    private fun modernEvent(
        player: Player,
        message: String,
        cancelled: Boolean,
    ): AsyncChatEvent {
        val body = Component.text(message)
        return AsyncChatEvent(
            true,
            player,
            mutableSetOf<Audience>(alice, bob, carol),
            ChatRenderer.defaultRenderer(),
            body,
            body,
            mockk<SignedMessage>(),
        ).apply { isCancelled = cancelled }
    }

    /** Like Paper's event manager, a listener that throws does not stop the ones after it. */
    private fun post(event: Event) = event.handlers.registeredListeners.forEach { runCatching { it.callEvent(event) } }

    private fun onLegacy(
        priority: EventPriority,
        body: (AsyncPlayerChatEvent) -> Unit,
    ) = register(AsyncPlayerChatEvent.getHandlerList(), priority) { body(it as AsyncPlayerChatEvent) }

    private fun onModern(
        priority: EventPriority,
        body: (AsyncChatEvent) -> Unit,
    ) = register(AsyncChatEvent.getHandlerList(), priority) { body(it as AsyncChatEvent) }

    private fun register(
        handlers: HandlerList,
        priority: EventPriority,
        body: (Event) -> Unit,
    ) = RegisteredListener(object : Listener {}, { _, e -> body(e) }, priority, otherPlugin, false).also(handlers::register)

    private fun leave(playerId: UUID) {
        channels.removeMember("staff", playerId)
        channels.setPlayerChannel(playerId, null)
    }

    private fun AsyncChatEvent.text() = PlainTextComponentSerializer.plainText().serialize(message())

    private fun Player.received(): List<String> {
        val messages = mutableListOf<Component>()
        verify(atLeast = 0) { sendMessage(capture(messages)) }
        return messages.map(PlainTextComponentSerializer.plainText()::serialize)
    }

    private fun Player.channelMessages(text: String) = received().count { it.endsWith(": $text") }

    private fun verifyNoNotice(player: Player) = assertEquals(emptyList(), player.received().filter { "undelivered" in it })

    private fun pluginRegisteringForReal(): Plugin =
        mockk<Plugin>(relaxed = true) {
            every { isEnabled } returns true
            every { server.pluginManager.registerEvent(any(), any(), any(), any(), any(), any<Boolean>()) } answers {
                AsyncPlayerChatEvent.getHandlerList().register(
                    RegisteredListener(secondArg(), arg<EventExecutor>(3), thirdArg(), arg(4), arg(5)),
                )
            }
        }
}
