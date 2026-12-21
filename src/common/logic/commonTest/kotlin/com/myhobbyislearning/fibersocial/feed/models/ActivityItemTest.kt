package com.myhobbyislearning.fibersocial.feed.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Cases mirror the shapes seen on real captured Activity pages, with every personal value
 * (usernames, item names, designers) replaced by an invented one: both username-parsing
 * traps only show up on realistic data (see [parseActorUsername]).
 */
class ActivityItemTest {

    // --- ActivityType ---------------------------------------------------------------

    @Test
    fun `every type has a distinct query key and icon modifier`() {
        val queryKeys = ActivityType.entries.map { it.queryKey }
        val iconModifiers = ActivityType.entries.map { it.iconModifier }
        assertEquals(queryKeys.size, queryKeys.toSet().size, "duplicate query key")
        assertEquals(iconModifiers.size, iconModifiers.toSet().size, "duplicate icon modifier")
        assertEquals(8, ActivityType.entries.size)
    }

    @Test
    fun `query keys are the type_1 through type_8 set Ravelry expects`() {
        assertEquals(
            (1..8).map { "type_$it" }.toSet(),
            ActivityType.allQueryKeys.toSet(),
        )
    }

    @Test
    fun `icon modifiers observed on real items resolve to their type`() {
        // These four were seen on actual items in captured pages.
        assertEquals(ActivityType.ProjectPhoto, ActivityType.fromIconModifier("projects"))
        assertEquals(ActivityType.StashPhoto, ActivityType.fromIconModifier("stash"))
        assertEquals(ActivityType.QueuedPattern, ActivityType.fromIconModifier("queue"))
        assertEquals(ActivityType.Favorite, ActivityType.fromIconModifier("favorites"))
    }

    @Test
    fun `icon modifiers inferred from the filter menu resolve to their type`() {
        // Unconfirmed against a real item — see fromIconModifier's provenance note.
        assertEquals(ActivityType.ForumPostLinking, ActivityType.fromIconModifier("magic-link"))
        assertEquals(ActivityType.Comment, ActivityType.fromIconModifier("comment"))
        assertEquals(ActivityType.HandspunPhoto, ActivityType.fromIconModifier("handspun"))
        assertEquals(ActivityType.FiberPhoto, ActivityType.fromIconModifier("fiber"))
    }

    @Test
    fun `an unrecognised icon modifier resolves to null rather than throwing`() {
        // A ninth activity type Ravelry adds later must not blank the feed.
        assertNull(ActivityType.fromIconModifier("something-new"))
        assertNull(ActivityType.fromIconModifier(""))
    }

    @Test
    fun `every type is reachable from its own icon modifier`() {
        ActivityType.entries.forEach { type ->
            assertEquals(type, ActivityType.fromIconModifier(type.iconModifier))
        }
    }

    // --- parseActorUsername ---------------------------------------------------------

    @Test
    fun `project photo takes the username from the possessive title`() {
        assertEquals(
            Username("knitter_alpha"),
            parseActorUsername(
                title = "knitter_alpha's Example Dove V-neck",
                targetUrl = "https://www.ravelry.com/projects/knitter_alpha/example-dove-v-neck",
            ),
        )
    }

    @Test
    fun `stash photo takes the username from the title`() {
        assertEquals(
            Username("yarnfox"),
            parseActorUsername(
                title = "yarnfox stashed Sample Star Cluster",
                targetUrl = "https://www.ravelry.com/people/yarnfox/stash/sample-star-cluster-3",
            ),
        )
    }

    @Test
    fun `favorite takes the username from the title when the pattern url has none`() {
        // The dominant shape on a real captured page: most items were favorites like this.
        assertEquals(
            Username("woolbat42"),
            parseActorUsername(
                title = "woolbat42 favorited Sample Shawl by Jörn Beispiel",
                targetUrl = "https://www.ravelry.com/patterns/library/sample-shawl-5",
            ),
        )
    }

    @Test
    fun `queued pattern takes the username from the title too`() {
        assertEquals(
            Username("purlpanda"),
            parseActorUsername(
                title = "purlpanda queued HARBOR Tote by Mia Beispiel",
                targetUrl = "https://www.ravelry.com/patterns/library/harbor-tote",
            ),
        )
    }

    @Test
    fun `a username ending in s survives the possessive apostrophe`() {
        // The trap: splitting on "'s" would yield "yarnotter" / "spindlewhale".
        assertEquals(
            Username("yarnotters"),
            parseActorUsername(
                title = "yarnotters' Example Rainbow Sock",
                targetUrl = "https://www.ravelry.com/patterns/library/example-rainbow-sock",
            ),
        )
        assertEquals(
            Username("spindlewhales"),
            parseActorUsername(
                title = "spindlewhales' Sample Striped Beanie",
                targetUrl = "https://www.ravelry.com/patterns/library/sample-striped-beanie",
            ),
        )
    }

    @Test
    fun `an ordinary possessive is stripped from the title`() {
        assertEquals(
            Username("gaugegoat"),
            parseActorUsername(
                title = "gaugegoat's Scrap Ruffle Shorties",
                targetUrl = "https://www.ravelry.com/patterns/library/scrap-shorty-set",
            ),
        )
    }

    @Test
    fun `the title wins over the url because the url names the target's owner`() {
        assertEquals(
            Username("alice"),
            parseActorUsername(
                title = "alice favorited bob's Socks",
                targetUrl = "https://www.ravelry.com/projects/bob/socks",
            ),
        )
    }

    @Test
    fun `a blank title falls back to the username in the url`() {
        assertEquals(
            Username("alice"),
            parseActorUsername(title = "   ", targetUrl = "https://www.ravelry.com/projects/alice/socks"),
        )
        assertEquals(
            Username("alice"),
            parseActorUsername(title = "", targetUrl = "https://www.ravelry.com/people/alice/stash/wool"),
        )
    }

    @Test
    fun `a relative target url still yields the username`() {
        assertEquals(
            Username("alice"),
            parseActorUsername(title = "", targetUrl = "/projects/alice/socks"),
        )
    }

    @Test
    fun `a query string on the target url does not leak into the username`() {
        assertEquals(
            Username("alice"),
            parseActorUsername(
                title = "",
                targetUrl = "https://www.ravelry.com/projects/alice/socks?page=2",
            ),
        )
    }

    @Test
    fun `a url with no username slot and an empty title yields an empty string`() {
        assertEquals(
            Username(""),
            parseActorUsername(title = "", targetUrl = "https://www.ravelry.com/patterns/library/x"),
        )
    }

    @Test
    fun `a truncated path does not throw`() {
        assertEquals(
            Username(""),
            parseActorUsername(title = "", targetUrl = "https://www.ravelry.com/projects"),
        )
    }

    // --- ActivityItem ---------------------------------------------------------------

    @Test
    fun `an item carries the id as its sort key and the relative time verbatim`() {
        val item = ActivityItem(
            id = 100000001L,
            type = ActivityType.StashPhoto,
            relativeTime = "less than a minute ago",
            actorUsername = Username("yarnfox"),
            title = "yarnfox stashed Sample Star Cluster",
            thumbnailUrl = null,
            targetUrl = "https://www.ravelry.com/people/yarnfox/stash/sample-star-cluster-3",
        )
        assertEquals(100000001L, item.id)
        // Stored exactly as Ravelry worded it — not reformatted, not parsed to an instant.
        assertEquals("less than a minute ago", item.relativeTime)
        assertNull(item.thumbnailUrl)
    }
}
