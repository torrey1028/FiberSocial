package com.myhobbyislearning.fibersocial.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.myhobbyislearning.fibersocial.auth.AuthState
import com.myhobbyislearning.fibersocial.feed.FeedScreen
import com.myhobbyislearning.fibersocial.feed.LocalProjectLinkOpener
import com.myhobbyislearning.fibersocial.login.LoginScreen
import com.myhobbyislearning.fibersocial.login.WebViewLoginScreen
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import com.myhobbyislearning.fibersocial.settings.CURRENT_TERMS_VERSION
import com.myhobbyislearning.fibersocial.settings.TermsAcceptance
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import com.myhobbyislearning.fibersocial.settings.ThemeSettings
import com.myhobbyislearning.fibersocial.settings.shouldShowTermsGate
import com.myhobbyislearning.fibersocial.terms.TermsGateScreen
import com.myhobbyislearning.fibersocial.ui.FiberSocialTheme
import com.myhobbyislearning.fibersocial.ui.LinkFailureHost
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener
import kotlinx.coroutines.launch

/** Saves the theme override as its name. The default saver cannot save an enum on every target. */
private val ThemeModeSaver = Saver<ThemeMode?, String>(
    save = { it?.name ?: "" },
    restore = { name -> ThemeMode.entries.firstOrNull { it.name == name } },
)

/**
 * The root of the app on both platforms: theme, terms gate, login, session expiry and the feed.
 * The platform supplies only what differs through [host]. Its view models come in [models].
 * The settings stores come from [FeedScreenModels.stores], so every part of the tree sees the
 * same data.
 */
@Composable
fun App(host: AppHost, models: FeedScreenModels) {
    val stores = models.stores
    // Hoisted above the theme so the Settings screen's override applies instantly, app-wide.
    // null until the store loads; rendering the SYSTEM default in that gap matches the launch
    // window theme, so SYSTEM and matching users see no flash.
    //
    // rememberSaveable, not remember: on an Android config change (rotation, system day/night
    // toggle) the resolved mode is restored from the instance state, so an override user does
    // not flash the SYSTEM default while the async reload runs.
    val themeStore = remember(stores) { stores.newThemeSettings() }
    var themeMode by rememberSaveable(stateSaver = ThemeModeSaver) { mutableStateOf<ThemeMode?>(null) }
    // Only load when there is no restored value, so a config change keeps the restored mode.
    LaunchedEffect(Unit) { if (themeMode == null) themeMode = themeStore.load().mode }
    val themeScope = rememberCoroutineScope()

    FiberSocialTheme(mode = themeMode ?: ThemeMode.SYSTEM) {
        LinkFailureHost {
            val authState by host.auth.state.collectAsState()
            var showWebView by remember { mutableStateOf(false) }

            // Terms-of-use gate (issue #408, Apple Guideline 1.2): it must appear before "Log in with
            // Ravelry" can be used, and (issue #424) before the feed of a logged-in user whose
            // acceptance is wiped or stale. null while loading; the hold branch below keeps
            // EVERYTHING back for that gap.
            //
            // rememberSaveable, not remember (same reason as themeMode). It saves the Int version,
            // which is the only field of TermsAcceptance and which every target can save.
            val termsStore = remember(stores) { stores.newTermsAcceptance() }
            var termsVersion by rememberSaveable { mutableStateOf<Int?>(null) }
            val termsAcceptance = termsVersion?.let { TermsAcceptance(version = it) }
            LaunchedEffect(Unit) {
                if (termsVersion == null) {
                    // Fail CLOSED: an unreadable store gates (and the gate saves again on Agree)
                    // rather than leave termsVersion null for ever, which the hold branch would
                    // show as a permanent blank screen.
                    termsVersion = runCatching { termsStore.load() }.getOrElse { TermsAcceptance() }.version
                }
            }
            val termsScope = rememberCoroutineScope()

            // Branch order is load-bearing (issue #424):
            // 1. While the acceptance store is still loading (null), hold everything: a brief blank
            //    frame. The normal branches in that gap showed feed content, started its network
            //    load, and (on iOS) popped the notification-permission prompt for a launch that then
            //    needed the gate. That is content before agreement, which Guideline 1.2 forbids.
            // 2. Defensive: the gate outranks showWebView. Agreeing leaves showWebView alone, so a
            //    login web view that was waiting behind the gate would open right after.
            // 3. The Error-retry path (issue #149) is unaffected: shouldShowTermsGate never gates
            //    AuthState.Error, so a retry still re-opens the web view.
            if (termsAcceptance == null) {
                Box(Modifier.fillMaxSize())
            } else if (shouldShowTermsGate(authState, termsAcceptance)) {
                val linkOpener = rememberLinkOpener()
                TermsGateScreen(
                    onOpenFullTerms = {
                        linkOpener.openSafely("https://torrey1028.github.io/FiberSocial/terms-of-use.html")
                    },
                    onAgree = {
                        val updated = TermsAcceptance(version = CURRENT_TERMS_VERSION)
                        termsVersion = updated.version
                        termsScope.launch { termsStore.save(updated) }
                    },
                )
            } else if (showWebView) {
                WebViewLoginScreen(
                    // A supplier, not a built URL: the web view makes a fresh authorize URL when
                    // the server derails the flow (stale challenge) and it must restart.
                    buildAuthUrl = { host.buildAuthUrl() },
                    onAuthComplete = { code, state, cookie ->
                        showWebView = false
                        host.handleAuthCode(code, state, cookie)
                    },
                    // Leave the web view and report it, rather than sit on a dead authorize page
                    // (issue #394). Routed through failLogin so a refusal by the authorization
                    // server lands where the state-mismatch rejection does: AuthState.Error on the
                    // login screen, which already offers a retry.
                    onAuthError = { message ->
                        showWebView = false
                        host.auth.failLogin(message)
                    },
                    onBack = { showWebView = false },
                )
            } else {
                when (authState) {
                    is AuthState.Unauthenticated ->
                        LoginScreen(onLoginClick = { showWebView = true })
                    is AuthState.Error ->
                        LoginScreen(
                            errorMessage = (authState as AuthState.Error).message,
                            isNotice = (authState as AuthState.Error).isNotice,
                            onLoginClick = { showWebView = true },
                        )
                    AuthState.ReloginRequired -> {
                        // A login from before the message scope (issue #392): sign out once (the same
                        // sign out as the Settings button: the settings stay), then say why on the
                        // login screen.
                        // The token is cleared and every later login records its scope, so this
                        // runs once. Nothing of the feed is shown meanwhile. When a reset is
                        // already running, it ends the session itself: leave the spinner now.
                        LaunchedEffect(Unit) {
                            val started = models.sessionEnd.end {
                                host.auth.noticeReloginForMessages()
                            }
                            if (!started) host.auth.noticeReloginForMessages()
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    AuthState.Loading ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    is AuthState.Authenticated -> {
                        val notificationSettingsStore = remember(stores) { stores.newNotificationSettings() }
                        val mutedTopicsStore = remember(stores) { stores.newMutedTopics() }
                        // Per-group notification subscriptions (issue #510). One instance for the
                        // whole tree: the feed's subscribe control renders off this store's flow, so
                        // a second instance would hold its own copy and the control would go stale.
                        val subscribedGroupsStore = remember(stores) { stores.newSubscribedGroups() }
                        // Local blocked-users list (issue #410). The one instance: the feed selects
                        // the account of this store before it shows the feed, and the session reset
                        // detaches the same object.
                        val blockedUsersStore = models.blockedUsersStore
                        // Last viewed feed destination (issue #381): FeedScreen reads and writes the
                        // Messages leg; the feed view model wraps the same store for the other legs.
                        val lastDestinationStore = remember(stores) { stores.newLastDestination() }
                        LaunchedEffect(Unit) {
                            models.load()
                            host.onAuthenticated(notificationSettingsStore.load().effectivePollCadence)
                        }
                        LaunchedEffect(blockedUsersStore) { blockedUsersStore.load() }
                        // The subscriptions belong to the account, and the account is selected when the
                        // feed fetches the user: load them again once it is known.
                        val selectedAccount by stores.accountSettings.selected.collectAsState()
                        LaunchedEffect(subscribedGroupsStore, selectedAccount) { subscribedGroupsStore.load() }
                        // On session expiry: show the web view login before clearing auth, so the
                        // login screen does not flash between the state change and the web view.
                        LaunchedEffect(models) {
                            models.sessionExpired.collect {
                                // The same sign-out as the Sign out button: it keeps the settings of
                                // every account, and the next login gets its own.
                                models.sessionEnd.onSessionExpired(
                                    showLogin = { showWebView = true },
                                    logout = { host.auth.logout() },
                                )
                            }
                        }
                        val pendingDeepLink by host.deepLink.collectAsState()
                        // Project links tapped in post content open the in-app project page
                        // (issue #103); tapping a username opens the profile (issue #194).
                        CompositionLocalProvider(
                            LocalProjectLinkOpener provides { link -> models.projectPage.open(link) },
                            LocalProfileOpener provides { username -> models.userProfile.open(username) },
                        ) {
                            FeedScreen(
                                viewModel = models,
                                // Reset first: the models outlive the session, and a different
                                // account that logs in next must not see this one's data.
                                onLogout = { models.sessionEnd.onExplicitLogout { host.auth.logout() } },
                                onSignOutAndErase = { models.sessionEnd.onEraseLogout { host.auth.logout() } },
                                signOutAndEraseEnabled = selectedAccount != null,
                                deepLink = pendingDeepLink,
                                onDeepLinkConsumed = { host.consumeDeepLink() },
                                themeMode = themeMode,
                                onThemeModeSelected = { mode ->
                                    themeMode = mode
                                    themeScope.launch { themeStore.save(ThemeSettings(mode = mode)) }
                                },
                                notificationSettingsStore = notificationSettingsStore,
                                mutedTopicsStore = mutedTopicsStore,
                                subscribedGroupsStore = subscribedGroupsStore,
                                blockedUsersStore = blockedUsersStore,
                                lastDestinationStore = lastDestinationStore,
                                onPollCadenceChanged = { host.onPollCadenceChanged(it) },
                                ensureNotificationPermission = { host.ensureNotificationPermission() },
                                debugPanelEnabled = host.isDebugBuild,
                                onRunNotificationSync = { host.runNotificationSync() },
                                deviceInfo = host.deviceInfo,
                                appVersion = host.appVersion,
                            )
                        }
                    }
                }
            }
        }
    }
}
