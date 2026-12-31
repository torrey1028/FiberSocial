package com.myhobbyislearning.fibersocial.chat

import android.content.Context
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.app.AppStores
import com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.ravelryApiClient
import com.myhobbyislearning.fibersocial.net.ravelryAuthRepository
import com.myhobbyislearning.fibersocial.net.ravelryHttpClient
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import com.myhobbyislearning.fibersocial.storage.AUTH_PREFS_NAME
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.storage.encryptedKeyValueStore
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import kotlin.coroutines.cancellation.CancellationException
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** What [ChatRoomService] runs for one joined room: the socket, the poll and the frame logic. */
internal interface ChatRoomRuntime {
    /** Leaves the room now (stored room cleared, leave request made) and ends the runtime. */
    suspend fun leave()

    /** Stops the connection and releases the clients. It makes no leave request. */
    fun close()
}

/** Builds the [ChatRoomRuntime] of a room. A test replaces the default with a fake. */
internal fun interface ChatRoomRuntimeFactory {
    /**
     * Returns the runtime for [room], or null when the stored room is not [room] any more.
     * [onEnded] is called once after the session left or found the room already left.
     */
    suspend fun create(
        context: Context,
        room: JoinedChat,
        scope: CoroutineScope,
        holder: ChatRoomHolder,
        sink: ChatLineSink,
        onEnded: () -> Unit,
    ): ChatRoomRuntime?
}

/** The client graph one runtime uses: the API client and how to release it. */
internal class ChatClientGraph(val apiClient: RavelryApiClient, val close: () -> Unit)

/** The real graph: its own HTTP client, token storage and auth repository. */
internal fun realChatClientGraph(context: Context): ChatClientGraph {
    val httpClient = ravelryHttpClient()
    val tokenStorage = KeyValueTokenStorage(encryptedKeyValueStore(context, AUTH_PREFS_NAME))
    val authRepository = ravelryAuthRepository(
        httpClient = httpClient,
        tokenStorage = tokenStorage,
        clientId = BuildConfig.RAVELRY_CLIENT_ID,
        clientSecret = BuildConfig.RAVELRY_CLIENT_SECRET,
    )
    return ChatClientGraph(ravelryApiClient(httpClient, tokenStorage, authRepository), httpClient::close)
}

/**
 * What [ChatRoomSession] reads about the user: the username (the one stored at the join,
 * [knownUsername]; a room joined with none asks Ravelry once, and a failed read gives null, so
 * nothing notifies until it works), the blocked list as it is on disk at the time of the frame,
 * and the "Chat messages" switch.
 */
internal fun chatRoomInputs(
    apiClient: RavelryApiClient,
    settings: NotificationSettingsStore,
    blocked: BlockedUsersStore,
    knownUsername: Username? = null,
): ChatRoomSessionInputs {
    var username: Username? = knownUsername
    return ChatRoomSessionInputs(
        username = {
            username ?: try {
                apiClient.getCurrentUser().username.also { username = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("chat service username failed", e)
                null
            }
        },
        blockedUsernames = {
            // The list changes on the screen: read what is on disk now.
            blocked.load()
            blocked.blockedUsernames.value
        },
        chatMessagesEnabled = { settings.load().chatMessagesEnabled },
    )
}

/**
 * The runtime on the real clients ([graph]): its own HTTP client and stores (the service can
 * outlive every activity, so it cannot borrow the view model's), the one [JoinedRoomConnection]
 * published in the holder, and the [ChatRoomSession] that turns frames into notifications.
 */
internal class DefaultChatRoomRuntimeFactory(
    private val graph: (Context) -> ChatClientGraph = ::realChatClientGraph,
) : ChatRoomRuntimeFactory {
    /** What [prepare] reads and builds off the main thread. */
    private data class Prepared(
        val store: JoinedChatsStore,
        val stored: JoinedChat,
        val clients: ChatClientGraph,
        val inputs: ChatRoomSessionInputs,
    )

    private suspend fun prepare(app: Context, room: JoinedChat): Prepared? {
        val stores = AppStores { name -> plainKeyValueStore(app, name) }
        val store = stores.newJoinedChats()
        val stored = store.load()?.takeIf { it.chatId == room.chatId } ?: return null
        val clients = graph(app)
        val inputs = chatRoomInputs(
            clients.apiClient,
            stores.newNotificationSettings(),
            KeyValueBlockedUsersStore(plainKeyValueStore(app, StoreNames.BLOCKED_USERS)),
            stored.username?.let(::Username),
        )
        return Prepared(store, stored, clients, inputs)
    }

    override suspend fun create(
        context: Context,
        room: JoinedChat,
        scope: CoroutineScope,
        holder: ChatRoomHolder,
        sink: ChatLineSink,
        onEnded: () -> Unit,
    ): ChatRoomRuntime? {
        val app = context.applicationContext
        // The disk and Keystore work runs off the main thread, where the service scope lives. It
        // is not cancelled half way. When the start is cancelled meanwhile, withContext throws
        // on its way back and drops the value, so the clients are kept here and closed then.
        var built: Prepared? = null
        val prepared = try {
            withContext(Dispatchers.IO + NonCancellable) { prepare(app, room).also { built = it } }
        } catch (e: CancellationException) {
            built?.clients?.close()
            throw e
        } ?: return null
        val (store, stored, clients, inputs) = prepared
        val apiClient = clients.apiClient
        val membership = ChatMembership(store, apiClient::leaveChat, onRoomLeft = holder::roomLeft)
        lateinit var session: ChatRoomSession
        val connection = JoinedRoomConnection(
            chatId = room.chatId,
            apiClient = apiClient,
            scope = scope,
            resumeFrom = stored.lastFrameId,
            // The session is over: leave (the request fails on its own too) and stop.
            onSessionExpired = { scope.launch { session.leave() } },
        )
        session = ChatRoomSession(
            room = stored,
            feed = connection,
            store = store,
            membership = membership,
            holder = holder,
            inputs = inputs,
            sink = sink,
            scope = scope,
            onEnded = onEnded,
        )
        session.start()
        holder.publish(connection)
        connection.start()
        return object : ChatRoomRuntime {
            override suspend fun leave() = session.leave()

            override fun close() {
                session.stop()
                connection.stop()
                holder.withdraw(connection)
                clients.close()
            }
        }
    }
}
