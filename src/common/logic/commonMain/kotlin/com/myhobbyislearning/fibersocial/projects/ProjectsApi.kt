package com.myhobbyislearning.fibersocial.projects

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.net.offMain
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * The projects domain: project list, detail, photos, comments and pattern info.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here and keeps the
 * caller-facing contract of each call in its KDoc.
 *
 * Takes the shared JSON transport, so auth, refresh and 403 handling stay in one place.
 */
internal class ProjectsApi(
    private val json: RavelryJsonTransport,
) {

    suspend fun getProjects(username: Username): List<ProjectSummary> {
        // Ravelry reverses a sort with a trailing "_": "created_" is newest first.
        val raw = json.get(RavelryEndpoints.projectList(username)) {
            append("sort", "created_")
        }
        return offMain { lenientJson.decodeFromString<ProjectsListResponse>(raw).projects }
    }

    suspend fun getProjectPhotos(username: Username, projectId: Long): List<ProjectPhoto> =
        getProjectDetail(username, projectId.toString()).photos

    suspend fun getProjectDetail(username: Username, idOrPermalink: String): ProjectDetail {
        val raw = json.get(RavelryEndpoints.project(username, idOrPermalink))
        return offMain { lenientJson.decodeFromString<ProjectDetailResponse>(raw).project }
    }

    suspend fun getProjectComments(username: Username, projectId: Long): List<ProjectComment> {
        // Only the first page is fetched: ask for the maximum page size (100).
        val raw = json.get(RavelryEndpoints.projectComments(username, projectId)) {
            append("sort", "time")
            append("page_size", "100")
        }
        return offMain { lenientJson.decodeFromString<ProjectCommentsResponse>(raw).comments }
    }

    suspend fun postProjectComment(projectId: Long, body: String): ProjectComment {
        val raw = json.post(
            RavelryEndpoints.COMMENTS_CREATE,
            form = Parameters.build {
                append("type", "project")
                append("commented_id", projectId.toString())
                append("body", body)
            },
        )
        return try {
            offMain { lenientJson.decodeFromString<ProjectCommentResponse>(raw).comment }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("postProjectComment($projectId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the project before retrying, the comment may have posted.")
        }
    }

    suspend fun deleteComment(commentId: Long) {
        json.delete(RavelryEndpoints.comment(commentId))
    }

    suspend fun getPatternInfo(patternId: Long): PatternInfo {
        val raw = json.get(RavelryEndpoints.pattern(patternId))
        return offMain { lenientJson.decodeFromString<PatternResponse>(raw).patternOrThrow }
    }

    @Serializable private data class ProjectsListResponse(val projects: List<ProjectSummary> = emptyList())
    @Serializable private data class ProjectDetailResponse(val project: ProjectDetail)
    @Serializable private data class ProjectCommentsResponse(val comments: List<ProjectComment> = emptyList())
    @Serializable private data class ProjectCommentResponse(val comment: ProjectComment)
    // Ravelry's patterns/show nests the pattern under "pattern"; some doc revisions say
    // "patterns" — accept either so a wording drift can't blank the pattern link.
    @Serializable private data class PatternResponse(
        val pattern: PatternInfo? = null,
        val patterns: PatternInfo? = null,
    ) {
        val patternOrThrow: PatternInfo get() = pattern ?: patterns ?: error("No pattern in response")
    }
}
