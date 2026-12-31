package dev.m1sk9.lunaticChat.paper.chat.channel

import dev.m1sk9.lunaticChat.engine.chat.channel.Channel
import dev.m1sk9.lunaticChat.engine.chat.channel.ChannelContext
import dev.m1sk9.lunaticChat.engine.chat.channel.ChannelData
import dev.m1sk9.lunaticChat.engine.chat.channel.ChannelMember
import dev.m1sk9.lunaticChat.engine.chat.channel.ChannelRole
import dev.m1sk9.lunaticChat.engine.exception.ChannelAlreadyExistsException
import dev.m1sk9.lunaticChat.engine.exception.ChannelLimitExceededException
import dev.m1sk9.lunaticChat.engine.exception.ChannelMemberLimitExceededException
import dev.m1sk9.lunaticChat.engine.exception.ChannelMemberNotFoundException
import dev.m1sk9.lunaticChat.engine.exception.ChannelNoOwnerPermissionException
import dev.m1sk9.lunaticChat.engine.exception.ChannelNotFoundException
import dev.m1sk9.lunaticChat.engine.exception.ChannelPlayerAlreadyBannedException
import dev.m1sk9.lunaticChat.engine.exception.ChannelPlayerNotBannedException
import dev.m1sk9.lunaticChat.paper.StoppableService
import dev.m1sk9.lunaticChat.paper.config.key.ChannelChatFeatureConfig
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger

class ChannelManager(
    private val storage: ChannelStorage,
    private val logger: Logger,
    private val config: ChannelChatFeatureConfig,
) : StoppableService {
    private val channelsCache = ConcurrentHashMap<String, Channel>()
    private val membersCache = ConcurrentHashMap<String, CopyOnWriteArrayList<ChannelMember>>()
    private val activeChannels = ConcurrentHashMap<UUID, String>()

    // Handed to the debounced write, which reads it when it finally runs rather than when it was
    // queued - so a batched write persists every change made during the delay, not just the one
    // that started it.
    @Volatile
    private var latestSnapshot: ChannelData = ChannelData()

    /**
     * Initializes the ChannelManager by loading data from storage.
     */
    fun initialize() {
        val data = storage.loadFromDisk()
        channelsCache.putAll(data.channels)
        data.members.forEach { (channelId, members) ->
            membersCache[channelId] = CopyOnWriteArrayList(members)
        }
        data.activeChannels.forEach { (playerIdStr, channelId) ->
            try {
                val playerId = UUID.fromString(playerIdStr)
                activeChannels[playerId] = channelId
            } catch (e: IllegalArgumentException) {
                logger.warning("Invalid UUID in activeChannels: $playerIdStr")
            }
        }
        logger.info("ChannelManager initialized with ${channelsCache.size} channels and ${activeChannels.size} active channels.")
    }

    /**
     * Creates a new channel.
     *
     * @param channel The channel to create.
     * @return Result containing the created channel or an error if the channel already exists.
     * @throws ChannelAlreadyExistsException if a channel with the same ID already exists.
     * @throws ChannelLimitExceededException if the server has reached the maximum channel limit.
     */
    fun createChannel(channel: Channel): Result<Channel> {
        if (channelsCache.containsKey(channel.id)) {
            return Result.failure(ChannelAlreadyExistsException(channel.id))
        }

        // Check if max channels limit is reached (0 means unlimited)
        if (config.maxChannelsPerServer > 0 && channelsCache.size >= config.maxChannelsPerServer) {
            return Result.failure(ChannelLimitExceededException(config.maxChannelsPerServer))
        }

        channelsCache[channel.id] = channel

        val ownerMember =
            ChannelMember(
                channelId = channel.id,
                playerId = channel.ownerId,
                role = ChannelRole.OWNER,
            )
        membersCache[channel.id] = CopyOnWriteArrayList(listOf(ownerMember))

        // Set the owner's active channel
        setPlayerChannel(channel.ownerId, channel.id)

        saveToStorage()
        logger.info("Created new channel with ID ${channel.id}.")
        return Result.success(channel)
    }

    /**
     * Deletes a channel.
     *
     * @param channelId The ID of the channel to delete.
     * @param requesterId The ID of the player requesting the deletion.
     * @param hasBypassPermission Whether the requester has bypass permission.
     * @return Result indicating success or failure of the deletion.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun deleteChannel(
        channelId: String,
        requesterId: UUID,
        hasBypassPermission: Boolean = false,
    ): Result<Unit> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        if (channel.ownerId != requesterId && !hasBypassPermission) {
            return Result.failure(ChannelNoOwnerPermissionException(requesterId))
        }

        // Clear active channel for all players who have this channel active
        activeChannels.entries.removeIf { it.value == channelId }

        channelsCache.remove(channelId)
        membersCache.remove(channelId)

        saveToStorage()
        logger.info("Owner with ID $requesterId deleted channel with ID $channelId.")
        return Result.success(Unit)
    }

    /**
     * Retrieves a channel by its ID.
     *
     * @param channelId The ID of the channel to retrieve.
     * @return Result containing the channel or an error if not found.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun getChannel(channelId: String): Result<Channel> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))
        return Result.success(channel)
    }

    /**
     * Retrieves all channels.
     */
    fun getAllChannels(): List<Channel> = channelsCache.values.toList()

    /**
     * Retrieves all public channels, sorted by name.
     */
    fun getPublicChannels(): List<Channel> =
        channelsCache.values
            .filter { !it.isPrivate }
            .sortedBy { it.name }

    /**
     * Retrieves members of a channel.
     *
     * @param channelId The ID of the channel.
     * @return Result containing the list of channel members or an error if the channel is not found.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun getChannelMembers(channelId: String): Result<List<ChannelMember>> {
        channelsCache[channelId]
            ?: return Result.failure(ChannelNotFoundException(channelId))

        val members = membersCache[channelId]?.toList() ?: emptyList()
        return Result.success(members)
    }

    /**
     * Answers whether a player belongs to a channel without handing out the member list.
     *
     * [getChannelMembers] copies the list defensively, which is the wrong price to pay for a
     * question that only needs to scan it.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player.
     * @return Result containing true if the player is a member.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun isMember(
        channelId: String,
        playerId: UUID,
    ): Result<Boolean> {
        channelsCache[channelId]
            ?: return Result.failure(ChannelNotFoundException(channelId))

        val members = membersCache[channelId] ?: return Result.success(false)
        return Result.success(members.any { it.playerId == playerId })
    }

    /**
     * Returns the ids of every existing channel the player belongs to.
     *
     * Walks the membership lists once in place; asking per channel meant copying every channel's
     * member list to answer a question about one player.
     *
     * @param playerId The UUID of the player.
     */
    fun channelIdsOf(playerId: UUID): List<String> =
        membersCache
            .asSequence()
            .filter { (channelId, members) ->
                channelsCache.containsKey(channelId) && members.any { it.playerId == playerId }
            }.map { it.key }
            .toList()

    /**
     * Adds a member to a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player to add.
     * @param role The role of the new member.
     * @return Result indicating success or failure of the operation.
     * @throws ChannelNotFoundException if the channel does not exist.
     * @throws ChannelMemberLimitExceededException if the channel has reached the maximum member limit.
     */
    fun addMember(
        channelId: String,
        playerId: UUID,
        role: ChannelRole,
    ): Result<Unit> {
        channelsCache[channelId]
            ?: return Result.failure(ChannelNotFoundException(channelId))

        val members =
            membersCache.getOrPut(channelId) {
                CopyOnWriteArrayList()
            }

        // Check if max members limit is reached (0 means unlimited)
        if (config.maxMembersPerChannel > 0 && members.size >= config.maxMembersPerChannel) {
            return Result.failure(ChannelMemberLimitExceededException(channelId, config.maxMembersPerChannel))
        }
        val newMember =
            ChannelMember(
                channelId = channelId,
                playerId = playerId,
                role = role,
                joinedAt = System.currentTimeMillis(),
            )

        members.add(newMember)
        saveToStorage()

        return Result.success(Unit)
    }

    /**
     * Removes a member from a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player to remove.
     * @return Result indicating success or failure of the operation.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun removeMember(
        channelId: String,
        playerId: UUID,
    ): Result<Unit> {
        channelsCache[channelId]
            ?: return Result.failure(ChannelNotFoundException(channelId))

        val members =
            membersCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        val removed = members.removeIf { it.playerId == playerId }
        if (!removed) {
            return Result.failure(ChannelMemberNotFoundException(channelId))
        }

        saveToStorage()
        return Result.success(Unit)
    }

    /**
     * Checks if a player is banned from a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player to check.
     * @return Result containing true if banned, false otherwise.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun isPlayerBanned(
        channelId: String,
        playerId: UUID,
    ): Result<Boolean> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        return Result.success(channel.bannedPlayers.contains(playerId))
    }

    /**
     * Bans a player from a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player to ban.
     * @return Result containing the updated channel or an error.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun banPlayer(
        channelId: String,
        playerId: UUID,
    ): Result<Channel> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        // Check if player is already banned
        if (channel.bannedPlayers.contains(playerId)) {
            return Result.failure(ChannelPlayerAlreadyBannedException(playerId, channelId))
        }

        // Add player to banned list
        val updatedChannel = channel.copy(bannedPlayers = channel.bannedPlayers + playerId)
        channelsCache[channelId] = updatedChannel

        // Remove from members if currently a member
        membersCache[channelId]?.removeIf { it.playerId == playerId }

        // Clear active channel if this was the player's active channel
        if (activeChannels[playerId] == channelId) {
            activeChannels.remove(playerId)
        }

        saveToStorage()
        logger.info("Player $playerId banned from channel $channelId.")
        return Result.success(updatedChannel)
    }

    /**
     * Unbans a player from a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player to unban.
     * @return Result containing the updated channel or an error.
     * @throws ChannelNotFoundException if the channel does not exist.
     * @throws ChannelPlayerNotBannedException if the player is not banned.
     */
    fun unbanPlayer(
        channelId: String,
        playerId: UUID,
    ): Result<Channel> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        // Check if player is actually banned
        if (!channel.bannedPlayers.contains(playerId)) {
            return Result.failure(ChannelPlayerNotBannedException(playerId, channelId))
        }

        // Remove player from banned list
        val updatedChannel = channel.copy(bannedPlayers = channel.bannedPlayers - playerId)
        channelsCache[channelId] = updatedChannel

        saveToStorage()
        logger.info("Player $playerId unbanned from channel $channelId.")
        return Result.success(updatedChannel)
    }

    /**
     * Updates a member's role in a channel.
     *
     * @param channelId The ID of the channel.
     * @param playerId The UUID of the player whose role to update.
     * @param newRole The new role for the member.
     * @return Result indicating success or failure of the operation.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun updateMemberRole(
        channelId: String,
        playerId: UUID,
        newRole: ChannelRole,
    ): Result<Unit> {
        channelsCache[channelId]
            ?: return Result.failure(ChannelNotFoundException(channelId))

        val members =
            membersCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        if (members.none { it.playerId == playerId }) return Result.failure(ChannelNotFoundException(channelId))

        // Not removed and added back: chat is delivered on other threads, and a message sent in
        // between would be refused because its sender is not a member.
        members.replaceAll { if (it.playerId == playerId) it.copy(role = newRole) else it }

        saveToStorage()
        return Result.success(Unit)
    }

    /**
     * Updates the channel owner.
     *
     * @param channelId The ID of the channel.
     * @param newOwnerId The UUID of the new owner.
     * @return Result containing the updated channel or an error.
     * @throws ChannelNotFoundException if the channel does not exist.
     */
    fun updateChannelOwner(
        channelId: String,
        newOwnerId: UUID,
    ): Result<Channel> {
        val channel =
            channelsCache[channelId]
                ?: return Result.failure(ChannelNotFoundException(channelId))

        // Update channel owner
        val updatedChannel = channel.copy(ownerId = newOwnerId)
        channelsCache[channelId] = updatedChannel

        // Update member roles - new owner becomes OWNER, old owner becomes MODERATOR
        membersCache[channelId]?.replaceAll { member ->
            when (member.playerId) {
                newOwnerId -> member.copy(role = ChannelRole.OWNER)
                channel.ownerId -> member.copy(role = ChannelRole.MODERATOR)
                else -> member
            }
        }

        saveToStorage()
        logger.info("Channel $channelId owner changed from ${channel.ownerId} to $newOwnerId.")
        return Result.success(updatedChannel)
    }

    /**
     * Saves the current state of channels and members to storage asynchronously.
     */
    private fun saveToStorage() {
        latestSnapshot = snapshot()
        storage.queueAsyncSave { latestSnapshot }
        logger.fine("${channelsCache.size} channels queued for saving to storage.")
    }

    /**
     * A point-in-time copy of everything persisted.
     *
     * Taken on the mutating thread, because the three caches are separate: read from the write
     * thread instead, a snapshot could catch a channel already removed from [channelsCache] while
     * its [membersCache] entry still existed, and persist the halves inconsistently. Copying the
     * caches is cheap; it is the file write that the debounce is there to coalesce.
     */
    private fun snapshot(): ChannelData =
        ChannelData(
            channels = channelsCache.toMap(),
            members = membersCache.mapValues { it.value.toList() },
            activeChannels = activeChannels.mapKeys { it.key.toString() },
        )

    /**
     * Saves the current state of channels and members to storage synchronously.
     * Should only br called during server shutdown.
     */
    override fun stop() = saveToDisk()

    fun saveToDisk() {
        storage.saveToDisk(snapshot())
    }

    /**
     * Gets the active channel of a player.
     *
     * @param playerId The UUID of the player.
     * @return The ID of the active channel or null if none is set.
     */
    fun getPlayerChannel(playerId: UUID): String? = activeChannels[playerId]

    /**
     * Gets the full channel context (channel and members) of a player's active channel.
     *
     * @param playerId The UUID of the player.
     * @return The ChannelContext of the active channel or null if none is set.
     */
    fun getPlayerChannelContext(playerId: UUID): ChannelContext? {
        val channelId = activeChannels[playerId] ?: return null
        getChannelContext(channelId)?.let { return it }

        activeChannels.remove(playerId)
        saveToStorage()
        return null
    }

    /**
     * Gets the full channel context (channel and members) of a channel.
     *
     * @param channelId The ID of the channel.
     * @return The ChannelContext of the channel or null if it does not exist.
     */
    fun getChannelContext(channelId: String): ChannelContext? {
        val channel = channelsCache[channelId] ?: return null
        val members = membersCache[channelId]?.toList() ?: return null

        return ChannelContext(
            channel = channel,
            members = members,
        )
    }

    /**
     * Restores the active channel of a player based on their channel membership.
     * If the player is a member of multiple channels, the most recently joined one is selected.
     *
     * @param playerId The UUID of the player.
     * @return The restored ChannelContext, or null if the player is not a member of any channel.
     */
    fun restorePlayerChannel(playerId: UUID): ChannelContext? {
        // Already has an active channel
        getPlayerChannelContext(playerId)?.let { return it }

        // Find the most recently joined channel for this player
        val channelId =
            membersCache.entries
                .mapNotNull { (channelId, members) ->
                    members.find { it.playerId == playerId }?.let { member ->
                        channelId to member.joinedAt
                    }
                }.maxByOrNull { it.second }
                ?.first ?: return null

        val channel = channelsCache[channelId] ?: return null
        val members = membersCache[channelId]?.toList() ?: return null

        activeChannels[playerId] = channelId
        saveToStorage()

        return ChannelContext(
            channel = channel,
            members = members,
        )
    }

    /**
     * Sets the active channel of a player.
     *
     * @param playerId The UUID of the player.
     * @param channelId The ID of the channel to set as active, or null to clear the active channel.
     */
    fun setPlayerChannel(
        playerId: UUID,
        channelId: String?,
    ) {
        // Returning early when nothing moved matters on the quit path, which clears the active
        // channel for every player whether or not they had one: a snapshot copies all three caches
        // and stringifies every active channel's UUID, and a mass disconnect would pay that once per
        // player in a single tick.
        val changed =
            if (channelId == null) {
                activeChannels.remove(playerId) != null
            } else {
                activeChannels.put(playerId, channelId) != channelId
            }
        if (!changed) return

        saveToStorage()
    }
}
