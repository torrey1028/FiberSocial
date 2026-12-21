package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.projects.ProjectSummary
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State of the in-app user-profile page. [Hidden] until a username is tapped. */
sealed class UserProfileState {
    /** No profile open. */
    object Hidden : UserProfileState()

    /** Fetching [username]'s profile. */
    data class Loading(val username: Username) : UserProfileState()

    /**
     * Profile loaded.
     * @property projects The user's projects (newest first); empty if none or the
     *   fetch failed — a project list is secondary to the header.
     * @property groups The groups the user belongs to; empty if none/failed.
     */
    data class Loaded(
        val profile: UserProfile,
        val projects: List<ProjectSummary>,
        val groups: List<Group>,
    ) : UserProfileState()

    /**
     * The profile fetch failed (private/deleted user, or a network error).
     * @property message Human-readable error description.
     */
    data class Error(val username: Username, val message: String) : UserProfileState()
}

/**
 * Drives the in-app user-profile page (issue #194): a tapped username opens here,
 * showing the user's header, their projects, and the groups they're in.
 *
 * @param apiClient Used to fetch the profile, projects, and group memberships.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class UserProfileViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<UserProfileState>(UserProfileState.Hidden)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Observable profile page state. */
    val state: StateFlow<UserProfileState> = _state.asStateFlow()

    private val _openCount = MutableStateFlow(0)

    /**
     * How many times [open] has been called. A screen that records "opened from this
     * profile" compares it with the current count, so the same user opened again is a new
     * open — even when the load ends before the next frame and no Loading state is seen.
     */
    val openCount: StateFlow<Int> = _openCount.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /** A monotonically increasing token; results from a dismissed page may not surface. */
    @Volatile
    private var generation = 0

    /**
     * Opens the profile for [username] and loads it. The profile itself is required (its
     * failure is the page's error); projects and group memberships are best-effort and
     * load alongside it — either failing just yields an empty section.
     */
    fun open(username: Username) {
        // Bump first: a late load of the old profile then fails its generation check.
        val gen = ++generation
        _openCount.update { it + 1 }
        val expiryToken = sessionExpirySignal.token()
        _state.value = UserProfileState.Loading(username)
        scope.launch {
            try {
                // Projects and groups are best-effort — each swallows its own failure to
                // an empty list — so their async children never fail the scope. The
                // profile is fetched directly (not in an async child) so a genuine
                // failure surfaces here in the try rather than propagating to the parent
                // job out of reach of this catch. All three still overlap: the asyncs
                // start before the profile request.
                val projectsDeferred = async {
                    try {
                        apiClient.getProjects(username)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
                val groupsDeferred = async {
                    try {
                        apiClient.getUserGroups(username)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
                val profile = apiClient.getUserProfile(username)
                val projects = projectsDeferred.await()
                val groups = groupsDeferred.await()
                _state.update {
                    if (gen == generation) UserProfileState.Loaded(profile, projects, groups) else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("UserProfileViewModel.open session expired")
                // Guard the login-routing signal by generation: a load from a dismissed or
                // superseded page must not yank the user to the login screen; the active
                // page's own load will surface the expiry if the session is really gone.
                _state.update { if (gen == generation) UserProfileState.Hidden else it }
                if (gen == generation) sessionExpirySignal.signal(expiryToken)
            } catch (e: Exception) {
                AppLog.error("UserProfileViewModel.open error", e)
                _state.update {
                    if (gen == generation) {
                        UserProfileState.Error(username, e.message ?: "Couldn't load the profile")
                    } else {
                        it
                    }
                }
            }
        }
    }

    /** Refetches after a [UserProfileState.Error]. No-op in other states. */
    fun retry() {
        val current = _state.value
        if (current is UserProfileState.Error) open(current.username)
    }

    override fun resetSession() {
        dismiss()
        sessionExpirySignal.drain()
    }

    /** Closes the page. In-flight loads are ignored when they land. */
    fun dismiss() {
        generation++
        _state.value = UserProfileState.Hidden
    }
}
