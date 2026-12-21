package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import android.app.Application
import android.content.Context
import com.myhobbyislearning.fibersocial.app.AppStores
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The shared group stores replaced Android's SharedPreferences-direct ones. They must read
 * the data that those wrote, from the same prefs file and key, or an update would lose the
 * user's group order.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GroupStoreCompatTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val stores = AppStores { name -> plainKeyValueStore(app, name) }

    @Test
    fun `the group order store reads the file and key of the former Android store`() = runBlocking {
        app.getSharedPreferences("group_order", Context.MODE_PRIVATE).edit().putString("order", "[3,1,2]").commit()

        // The first account that logs in gets the settings of the former, per-device store.
        stores.selectAccount("1", AccountSelection.generation)
        assertEquals(listOf(GroupId(3L), GroupId(1L), GroupId(2L)), stores.newGroupOrder().load())
    }

    @Test
    fun `the group last-viewed store reads the file and key of the former Android store`() = runBlocking {
        app.getSharedPreferences("group_last_viewed", Context.MODE_PRIVATE)
            .edit().putString("last_viewed", """{"7":1000}""").commit()

        stores.selectAccount("1", AccountSelection.generation)
        assertEquals(mapOf(GroupId(7L) to 1000L), stores.newGroupLastViewed().load())
    }
}
