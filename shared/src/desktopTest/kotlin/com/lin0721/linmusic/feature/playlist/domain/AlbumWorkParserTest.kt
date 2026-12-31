package com.lin0721.linmusic.feature.playlist.domain

import com.lin0721.linmusic.core.model.Artist
import com.lin0721.linmusic.core.model.Track
import com.lin0721.linmusic.core.network.crypto.NeteaseCrypto
import com.lin0721.linmusic.feature.playlist.data.AlbumDetailV3Response
import com.lin0721.linmusic.feature.playlist.data.ShowreelDto
import com.lin0721.linmusic.feature.playlist.data.ShowreelSongDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Serializable
private data class SampleAlbumV3(
    val code: Int = 0,
    val songs: List<SampleSong> = emptyList(),
    val showreels: List<ShowreelDto>? = null
)

@Serializable
private data class SampleSong(
    val id: Long,
    val name: String = ""
)

class AlbumWorkParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadSample(name: String): SampleAlbumV3 {
        val stream = javaClass.classLoader!!.getResourceAsStream("album_works/$name")
            ?: error("缺少测试样本: $name")
        return json.decodeFromString(stream.bufferedReader().use { it.readText() })
    }

    @Test
    fun albumCacheKeyMatchesExpectedValue() {
        assertEquals("+pIEaBF7Hujq+IYL4tvUHQ==", NeteaseCrypto.albumCacheKey(1921574L))
    }

    @Test
    fun parseBeethovenSonatasSample() {
        val sample = loadSample("1921574.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(2, visible.size)
        val first = visible[0]
        assertEquals("Piano Sonata No.1 in F minor, Op.2 No.1", first.name)
        assertEquals("Ludwig van Beethoven", first.composer)
        assertEquals(listOf(WorkCredit("表演家", "Daniel Barenboim")), first.performers)
        assertEquals(4, first.movements.size)
        assertEquals("1. Allegro", first.movements[0].name)
    }

    @Test
    fun parseFourSeasonsSample() {
        val sample = loadSample("136032008.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(2, visible.size)
        assertEquals("Antonio Vivaldi", visible[0].composer)
        assertEquals(4, visible[0].performers.size)
        assertEquals("I. Allegro", visible[0].movements[0].name)
    }

    @Test
    fun parseGoldbergStripsSharedColonPrefix() {
        val sample = loadSample("35012345.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(1, visible.size)
        val work = visible[0]
        assertEquals("Johann Sebastian Bach", work.composer)
        assertEquals(32, work.movements.size)
        assertEquals("Aria", work.movements.first().name)
        assertEquals("Aria da capo", work.movements.last().name)
        assertTrue(work.movements.none { it.name.startsWith("Goldberg Variations, BWV 988:") })
    }

    @Test
    fun parseRequiemHandlesComposerOnlyGroups() {
        val sample = loadSample("37407025.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(sample.showreels!!.size, visible.size)
        assertNull(visible[0].name)
        assertEquals("Wolfgang Amadeus Mozart", visible[0].composer)
        assertEquals("Requiem in D Minor, K. 626 (completed by F.X. Süssmayr)", visible[1].name)
        assertEquals("Wolfgang Amadeus Mozart", visible[1].composer)
        assertNull(visible.last().name)
        assertEquals("Ludwig van Beethoven", visible.last().composer)
        assertNull(findTrackWorkInfo(visible, 533202194L))
        assertEquals("Kyrie eleison", findTrackWorkInfo(visible, 533202195L)?.movementName)
    }

    @Test
    fun parseComposerFromOtherArtistsWhenComposerNameIsNull() {
        val sample = loadSample("39295756.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(2, visible.size)
        assertEquals("Ludwig van Beethoven", visible[0].composer)
        assertEquals(
            listOf(
                WorkCredit("表演家", "Berliner Philharmoniker"),
                WorkCredit("指挥家", "Herbert von Karajan")
            ),
            visible[0].performers
        )
    }

    @Test
    fun keepComposerInPerformersWhenComposerNameIsPresent() {
        val sample = loadSample("78222504.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val visible = resolveVisibleAlbumWorks(raw, sample.songs.map { it.id })

        assertEquals(2, visible.size)
        assertEquals("Ralph Vaughan Williams", visible[0].composer)
        assertTrue(visible[0].performers.contains(WorkCredit("作曲家", "Leonard Bernstein")))
    }

    @Test
    fun popAlbumWithoutShowreelsReturnsEmpty() {
        val sample = loadSample("177237088.json")
        assertNull(sample.showreels)
        assertTrue(parseAlbumShowreels(sample.showreels).isEmpty())

        val dto = json.decodeFromString<AlbumDetailV3Response>("""{"code":200,"showreels":null}""")
        assertTrue(parseAlbumShowreels(dto.showreels).isEmpty())
    }

    @Test
    fun handleBlockedArtistsAndRemoveEmptyGroup() {
        val sample = loadSample("1921574.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val secondWorkIds = sample.showreels!![1].songList!!.map { it.songId!!.toLong() }
        val visible = resolveVisibleAlbumWorks(raw, secondWorkIds.drop(1))

        assertEquals(1, visible.size)
        assertEquals(3, visible[0].movements.size)
        assertEquals(secondWorkIds.drop(1), visible[0].movements.map { it.songId })
    }

    @Test
    fun fallbackToFlatWhenTrackUncoveredOrOrderMismatch() {
        val sample = loadSample("39295756.json")
        val raw = parseAlbumShowreels(sample.showreels)
        val ids = sample.songs.map { it.id }

        assertTrue(resolveVisibleAlbumWorks(raw, ids + 999999L).isEmpty())
        assertTrue(resolveVisibleAlbumWorks(raw, ids.reversed()).isEmpty())
        assertTrue(resolveVisibleAlbumWorks(raw + raw, ids + ids).isEmpty())
    }

    @Test
    fun handleNullableDtoFieldsSafely() {
        val raw = parseAlbumShowreels(
            listOf(
                ShowreelDto(showreelName = null, composerName = null, otherArtists = null, songList = null),
                ShowreelDto(
                    showreelName = "作品集: Valid",
                    composerName = null,
                    otherArtists = listOf("bad-format"),
                    songList = listOf(
                        ShowreelSongDto(songId = "not-a-number", songName = "x"),
                        ShowreelSongDto(songId = "10", songName = "Part: One"),
                        ShowreelSongDto(songId = "11", songName = "Other: Two")
                    )
                )
            )
        )
        assertEquals(1, raw.size)
        assertEquals(2, raw[0].movements.size)
        assertEquals("Part: One", raw[0].movements[0].name)
        assertTrue(raw[0].performers.isEmpty())
    }

    @Test
    fun resolveTrackWorkMatchesSongIdOnly() {
        val info = workInfo("Beethoven")
        assertEquals(info, resolveTrackWork(info, 42L))
        assertNull(resolveTrackWork(info, 99L))
        assertNull(resolveTrackWork(info, null))
        assertNull(resolveTrackWork(null, 42L))
    }

    @Test
    fun findTrackWorkInfoSkipsBlankMovementName() {
        val works = listOf(AlbumWork("Sonata", null, emptyList(), listOf(AlbumMovement(1L, ""), AlbumMovement(2L, "Adagio"))))
        assertNull(findTrackWorkInfo(works, 1L))
        assertEquals("Adagio", findTrackWorkInfo(works, 2L)?.movementName)
    }

    @Test
    fun formatPerformersAndPlayerBarSubtitle() {
        val credits = listOf(WorkCredit("指挥家", "Karajan"), WorkCredit("管弦乐团", "Berliner Philharmoniker"))
        val labels = mapOf("指挥家" to "Conductor", "管弦乐团" to "Orchestra")
        assertEquals("Conductor Karajan · Orchestra Berliner Philharmoniker", formatWorkPerformers(credits) { labels.getValue(it) })
        assertEquals("Sonata No.1 · Beethoven", formatPlayerBarWorkSubtitle(workInfo("Beethoven")))
        assertEquals("Sonata No.1", formatPlayerBarWorkSubtitle(workInfo(null)))
    }

    @Test
    fun resolveCreditArtistsMatchesWholeNameThenSplits() {
        val artists = listOf(Artist(id = 1L, name = "Krystian Zimerman"), Artist(id = 2L, name = "AC/DC"), Artist(id = 3L, name = "Edgar Meyer"))
        assertEquals(listOf(1L), resolveCreditArtists(WorkCredit("钢琴家", "krystian zimerman"), artists).map { it.id })
        assertEquals(listOf(2L), resolveCreditArtists(WorkCredit("表演家", "AC/DC"), artists).map { it.id })
        val split = resolveCreditArtists(WorkCredit("表演家", "Edgar Meyer/Unknown"), artists)
        assertEquals(listOf(3L to "Edgar Meyer", 0L to "Unknown"), split.map { it.id to it.name })
    }

    @Test
    fun composerOnlyWorksStillGroupAndHeadinglessAlbumFlattens() {
        val named = AlbumWork("Work A", "Composer", emptyList(), listOf(AlbumMovement(1L, "M1")))
        val composerOnly = AlbumWork(null, "Composer", emptyList(), listOf(AlbumMovement(2L, "T2"), AlbumMovement(3L, "T3")))
        val headingless = AlbumWork(null, null, emptyList(), listOf(AlbumMovement(4L, "T4")))

        assertEquals(2, resolveVisibleAlbumWorks(listOf(named, composerOnly), listOf(1L, 2L, 3L)).size)
        assertEquals(1, resolveVisibleAlbumWorks(listOf(composerOnly), listOf(2L, 3L)).size)
        assertTrue(resolveVisibleAlbumWorks(listOf(headingless), listOf(4L)).isEmpty())
    }

    @Test
    fun trackTranslationDeserializesNullAndMissingSafely() {
        val lenJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val nullTns = lenJson.decodeFromString<Track>("""{"id":1,"name":"A","tns":null}""")
        val missingTns = lenJson.decodeFromString<Track>("""{"id":2,"name":"B"}""")
        assertTrue(nullTns.tns.isEmpty())
        assertNull(nullTns.translatedName)
        assertNull(missingTns.translatedName)

        val sameName = Track(id = 3L, name = "Aria", tns = listOf("  aria  "))
        assertNull(sameName.translatedName)
        val pickFirst = Track(id = 4L, name = "Aria", tns = listOf(" ", " 咏叹调 ", "其他"))
        assertEquals("咏叹调", pickFirst.translatedName)
    }

    @Test
    fun splitWorkTranslationCoversRealSamples() {
        assertEquals(
            "f小调第1号钢琴奏鸣曲，作品 2" to "第1乐章 快板",
            splitWorkTranslation("f小调第1号钢琴奏鸣曲，作品 2 - 第1乐章 快板")
        )
        assertEquals(
            "降E大调第18号钢琴奏鸣曲，作品 31" to "第3乐章“狩猎”",
            splitWorkTranslation("降E大调第18号钢琴奏鸣曲，作品 31 - 第3乐章“狩猎”")
        )
        assertEquals(
            "A大调第7号交响曲, 作品92" to "第二乐章.小快板",
            splitWorkTranslation("A大调第7号交响曲, 作品92:第二乐章.小快板")
        )
        assertEquals(
            "夜曲, 作品9" to "第1号 降B小调",
            splitWorkTranslation("夜曲, 作品9:第1号 降B小调")
        )
        assertNull(splitWorkTranslation("降E大调第2号夜曲，作品 9"))
        assertEquals(
            "维瓦尔第《四季》：G小调小提琴第二协奏曲 RV 315，《夏》" to "第三乐章：急板",
            splitWorkTranslation("维瓦尔第《四季》：G小调小提琴第二协奏曲 RV 315，《夏》第三乐章：急板")
        )
    }

    @Test
    fun playingTranslationKeepsMovementPartOnlyForWorks() {
        val full = "f小调第1号钢琴奏鸣曲，作品 2 - 第1乐章 快板"
        val detail = Track(id = 42L, name = "Sonata: 1. Allegro", tns = listOf(full))
        assertEquals("第1乐章 快板", playingTranslation(detail, 42L, workInfo(null)))
        assertEquals(full, playingTranslation(detail, 42L, null))
        assertNull(playingTranslation(detail, 7L, null))
        assertEquals("夜曲第2首", playingTranslation(detail.copy(tns = listOf("夜曲第2首")), 42L, workInfo(null)))
    }

    private fun workInfo(composer: String?) = TrackWorkInfo(42L, "1. Allegro", "Sonata No.1", composer, emptyList())
}
