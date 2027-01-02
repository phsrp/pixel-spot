package dev.vibe.pixelspot.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.random.Random

/** One thing on a home page row. */
sealed interface HomeCard {
    val key: String

    /** [note] is extra text behind the artist, like when the song was played. */
    data class Song(val track: TrackItem, val note: String? = null, override val key: String = track.uri) : HomeCard
    data class Album(val album: AlbumItem) : HomeCard { override val key get() = album.uri }
    data class Playlist(val playlist: PlaylistItem) : HomeCard { override val key get() = playlist.uri }
}

data class Shelf(val id: String, val title: String, val cards: List<HomeCard>, val about: String = "") {
    companion object {
        const val FORGOTTEN = "forgotten"
        const val JUMP_BACK_IN = "jump"
        const val NEW = "new"
        const val DISCOVER = "discover"
        const val REPEAT = "repeat"
        const val PLAYLISTS = "playlists"
        const val HISTORY = "history"
    }
}

private const val DAY = 24 * 60 * 60 * 1000L
private const val PAGE = 50

/**
 * Builds the rows of the home page from what Spotify lets apps read. Spotify's own mixes
 * (daylist, Daily Mix) aren't among it.
 *
 * "Forgotten favorites" follows Mystify's rule: liked at least 180 days ago, not played for 90
 * days, and a different pick every day.
 */
class HomeFeed(private val api: SpotifyApi, private val plays: PlayLog) {

    fun history(recent: List<Played>, now: Long = System.currentTimeMillis()) = Shelf(
        Shelf.HISTORY, "History",
        recent.map { HomeCard.Song(it.track, ago(now - it.at), key = "${it.at}${it.track.uri}") },
        "The last songs Spotify has in your history, from every app and device.",
    )

    /** The albums and playlists the last songs were played from, or the song itself. */
    suspend fun jumpBackIn(recent: List<Played>, mine: List<PlaylistItem>): Shelf {
        val byUri = mine.associateBy { it.uri }
        var lookups = 0
        val cards = recent.distinctBy { it.contextUri ?: it.track.uri }.mapNotNull { p ->
            val from = p.contextUri
            when {
                from == null -> HomeCard.Song(p.track)
                from.startsWith("spotify:album:") -> p.album?.let { HomeCard.Album(it) }
                from.startsWith("spotify:playlist:") -> (byUri[from]
                    // Somebody else's playlist. Spotify refuses its own mixes here.
                    ?: if (lookups++ < 5) attempt { api.playlist(from.substringAfterLast(':')) } else null)
                    ?.let { HomeCard.Playlist(it) }
                from.endsWith(":collection") -> null // Liked Songs already has its own button
                else -> HomeCard.Song(p.track)
            }
        }
        return Shelf(Shelf.JUMP_BACK_IN, "Jump back in", cards.distinctBy { it.key }.take(20))
    }

    suspend fun forgotten(recentTop: List<TrackItem>, now: Long = System.currentTimeMillis()): Shelf {
        val played = plays.since(now - 90 * DAY) + recentTop.map { it.uri }
        val today = now / DAY
        val old = oldLikes(now - 180 * DAY, today)
            .filter { it.uri !in played && !it.isLocal }
            .distinctBy { it.uri }
            .sortedBy { Random(today * 31 + it.uri.hashCode()).nextInt() }
        return Shelf(
            Shelf.FORGOTTEN, "Forgotten favorites",
            if (old.size < 5) emptyList() else old.take(20).map { HomeCard.Song(it) },
            "Songs you liked over six months ago and haven't played lately. New ones every day.",
        )
    }

    /** Songs liked before [limit]. Big libraries are sampled, as reading all of one takes too many requests. */
    private suspend fun oldLikes(limit: Long, today: Long): List<TrackItem> {
        val first = api.likedWithDates(0, DAY)
        val pages = (first.total + PAGE - 1) / PAGE
        suspend fun page(n: Int) = if (n == 0) first.items else api.likedWithDates(n * PAGE, DAY).items
        // Likes come newest first, so this finds the first page that reaches back far enough.
        var low = 0
        var high = pages
        while (low < high) {
            val middle = (low + high) / 2
            val last = page(middle).lastOrNull()
            if (last != null && last.at >= limit) low = middle + 1 else high = middle
        }
        return (low until pages).shuffled(Random(today)).take(5).flatMap { page(it) }.filter { it.at < limit }.map { it.track }
    }

    /** New releases, and older albums to discover, both by the artists played most. */
    suspend fun fromArtists(known: Set<String>, now: Long = System.currentTimeMillis()): Pair<Shelf, Shelf> {
        val artists = (attempt { api.topArtists("short_term", DAY) }.orEmpty() + attempt { api.topArtists("medium_term", DAY) }.orEmpty())
            .distinctBy { it.id }.take(12)
        val found = artists.chunked(3).flatMap { some ->
            coroutineScope {
                some.flatMap { a ->
                    listOf("album", "single").map { kind -> async { attempt { api.artistAlbums(a.id, kind, DAY) }.orEmpty() } }
                }.awaitAll().flatten()
            }
        }.distinctBy { it.uri }.distinctBy { it.name.lowercase() to it.artists }
        val recently = java.time.Instant.ofEpochMilli(now - 90 * DAY).toString().take(10)
        val (fresh, older) = found.partition { it.released >= recently }
        val today = now / DAY
        return Shelf(
            Shelf.NEW, "Fresh new music",
            fresh.sortedByDescending { it.released }.take(30).map { HomeCard.Album(it) },
            "Released in the last three months by artists you play.",
        ) to Shelf(
            Shelf.DISCOVER, "Discover",
            older.filter { it.uri !in known }.sortedBy { Random(today * 31 + it.uri.hashCode()).nextInt() }.take(30).map { HomeCard.Album(it) },
            "Albums you haven't saved, by artists you play. New ones every day.",
        )
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        fun ago(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 1 -> "just now"
                minutes < 60 -> "$minutes min ago"
                minutes < 24 * 60 -> "${minutes / 60} h ago"
                minutes < 48 * 60 -> "yesterday"
                else -> "${minutes / (24 * 60)} days ago"
            }
        }
    }
}
