package com.myhobbyislearning.fibersocial.testing

import com.myhobbyislearning.fibersocial.net.ParseDispatcher
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import kotlinx.coroutines.Dispatchers

/**
 * A [MockEngine] that answers on the calling coroutine's thread ([Dispatchers.Unconfined]).
 * The default engine dispatcher is [Dispatchers.IO], so a caller sometimes suspended until
 * a real thread answered and sometimes did not. The branch counts of every suspend call
 * site then changed from run to run. With this engine a handler that does not suspend
 * returns inline, every time.
 *
 * The call also moves [ParseDispatcher] (the decode and parse hop of `offMain`) from
 * `Dispatchers.Default` to [Dispatchers.Unconfined] for the same reason. A test that swaps
 * [ParseDispatcher] itself still does so after this call and restores its own value.
 */
fun inlineMockEngine(handler: MockRequestHandler): MockEngine {
    ParseDispatcher.dispatcher = Dispatchers.Unconfined
    return MockEngine(
        MockEngineConfig().apply {
            dispatcher = Dispatchers.Unconfined
            addHandler(handler)
        },
    )
}
