package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.AuthRepository
import com.myhobbyislearning.fibersocial.auth.RavelryOAuthClient
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.groups.GroupMapStore
import com.myhobbyislearning.fibersocial.groups.GroupMembershipsStore
import io.ktor.client.HttpClient

/** Builds the [AuthRepository] node of the Ravelry client graph. */
fun ravelryAuthRepository(
    httpClient: HttpClient,
    tokenStorage: TokenStorage,
    clientId: String,
    clientSecret: String,
): AuthRepository = AuthRepository(RavelryOAuthClient(httpClient, clientId, clientSecret), tokenStorage)

/** Builds the API client, wired to refresh through [authRepository] on session expiry. */
fun ravelryApiClient(
    httpClient: HttpClient,
    tokenStorage: TokenStorage,
    authRepository: AuthRepository,
    groupMap: GroupMapStore? = null,
    groupMemberships: GroupMembershipsStore? = null,
): RavelryApiClient = RavelryApiClient(
    httpClient = httpClient,
    tokenStorage = tokenStorage,
    refreshToken = { authRepository.refreshToken() },
    groupMap = groupMap,
    groupMemberships = groupMemberships,
)
