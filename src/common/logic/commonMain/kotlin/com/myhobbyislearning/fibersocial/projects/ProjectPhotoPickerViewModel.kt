package com.myhobbyislearning.fibersocial.projects

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State of the pick-a-project-photo dialog. The dialog is [Hidden] until a composer's
 * attach menu opens it.
 */
sealed class ProjectPickerState {
    /** Dialog not shown. */
    object Hidden : ProjectPickerState()

    /** Fetching the user's project list. */
    object LoadingProjects : ProjectPickerState()

    /**
     * Choosing among the user's projects (only those with photos).
     * @property projects Projects to offer, in the API's order.
     */
    data class ProjectList(val projects: List<ProjectSummary>) : ProjectPickerState()

    /** Fetching [project]'s photos. */
    data class LoadingPhotos(val project: ProjectSummary) : ProjectPickerState()

    /**
     * Choosing among [project]'s photos.
     * @property photos All photos on the project.
     */
    data class PhotoGrid(val project: ProjectSummary, val photos: List<ProjectPhoto>) : ProjectPickerState()

    /**
     * A fetch failed; the dialog stays up so the user can dismiss (or reopen to retry).
     * @property message Human-readable error description.
     */
    data class Error(val message: String) : ProjectPickerState()
}

/**
 * Drives the pick-a-photo-from-your-projects dialog: loads the signed-in user's
 * projects, then a chosen project's photos, and builds the markdown a composer
 * inserts for the picked photo.
 *
 * This is the free alternative to uploading a device photo — project photo
 * hosting doesn't need a Ravelry Extras subscription, so the resulting markdown
 * simply references the photo's existing Ravelry URL (linked to the project,
 * matching what the website's own picker inserts).
 *
 * @param apiClient Used to fetch projects and photos.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class ProjectPhotoPickerViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<ProjectPickerState>(ProjectPickerState.Hidden)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Observable dialog state. */
    val state: StateFlow<ProjectPickerState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    private var username: Username? = null
    private var loadedProjects: List<ProjectSummary> = emptyList()

    /** A monotonically increasing token; results from a dismissed dialog may not surface. */
    private var generation = 0

    /**
     * Opens the dialog and loads [username]'s projects. Projects without photos are
     * dropped — there'd be nothing to pick. Always refetches: the list is one cheap
     * call and the user may have just added photos on the website.
     */
    fun open(username: Username) {
        this.username = username
        _state.value = ProjectPickerState.LoadingProjects
        val gen = ++generation
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                val projects = apiClient.getProjects(username).filter { it.photosCount > 0 }
                AppLog.d("ProjectPhotoPicker loaded ${projects.size} projects with photos")
                if (gen == generation) {
                    loadedProjects = projects
                    _state.value = ProjectPickerState.ProjectList(projects)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("ProjectPhotoPicker.open session expired")
                // Guarded like the state write: a load from a dismissed/superseded
                // dialog must not yank the user to the login screen.
                if (gen == generation) {
                    _state.value = ProjectPickerState.Hidden
                    sessionExpirySignal.signal(expiryToken)
                }
            } catch (e: Exception) {
                AppLog.error("ProjectPhotoPicker.open error", e)
                if (gen == generation) {
                    _state.value = ProjectPickerState.Error(e.message ?: "Failed to load your projects")
                }
            }
        }
    }

    /** Loads [project]'s photos and advances the dialog to the photo grid. */
    fun selectProject(project: ProjectSummary) {
        val owner = username ?: return
        _state.value = ProjectPickerState.LoadingPhotos(project)
        val gen = ++generation
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            try {
                // Drop photos with no usable URL so every tile in the grid is
                // insertable — a tap can't then silently dismiss with nothing added.
                val photos = apiClient.getProjectPhotos(owner, project.id).filter { it.embedUrl != null }
                AppLog.d("ProjectPhotoPicker loaded ${photos.size} photos for project ${project.id}")
                if (gen == generation) {
                    _state.value = ProjectPickerState.PhotoGrid(project, photos)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("ProjectPhotoPicker.selectProject session expired")
                if (gen == generation) {
                    _state.value = ProjectPickerState.Hidden
                    sessionExpirySignal.signal(expiryToken)
                }
            } catch (e: Exception) {
                AppLog.error("ProjectPhotoPicker.selectProject error", e)
                if (gen == generation) {
                    _state.value = ProjectPickerState.Error(e.message ?: "Failed to load the project's photos")
                }
            }
        }
    }

    /** Returns from the photo grid to the already-loaded project list. */
    fun backToProjects() {
        generation++
        _state.value = ProjectPickerState.ProjectList(loadedProjects)
    }

    /** Closes the dialog. In-flight loads are ignored when they land. */
    fun dismiss() {
        generation++
        _state.value = ProjectPickerState.Hidden
    }

    override fun resetSession() {
        dismiss()
        sessionExpirySignal.drain()
    }

    /**
     * Markdown a composer inserts for [photo]: the image linked to its project page,
     * matching the `[![alt](img)](project)` shape the website's own picker inserts.
     * Returns `null` if the photo has no usable URL.
     */
    fun markdownFor(project: ProjectSummary, photo: ProjectPhoto): String? {
        val imageUrl = photo.embedUrl ?: return null
        // Project names are user-controlled; a `[`, `]`, or `)` in the name would
        // close the ![alt](url) / [image](link) syntax early and break rendering.
        // The alt text is cosmetic, so drop those structural characters from it.
        val alt = project.name.replace(Regex("""[\[\]()]"""), "")
        val image = "![$alt]($imageUrl)"
        val owner = username
        if (owner == null || owner.value.isBlank() || project.permalink.isBlank()) return image
        return "[$image](https://www.ravelry.com/projects/$owner/${project.permalink})"
    }
}
