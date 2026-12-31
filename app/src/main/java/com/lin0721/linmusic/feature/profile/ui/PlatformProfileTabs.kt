package com.lin0721.linmusic.feature.profile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.MelodiaStrings
import com.lin0721.linmusic.core.platform.UnifiedArtist
import com.lin0721.linmusic.core.platform.repository.UnifiedCollectedAlbum
import com.lin0721.linmusic.core.platform.toDeterministicLegacyId
import com.lin0721.linmusic.core.ui.components.AntiFlickerCoverImage
import com.lin0721.linmusic.core.ui.components.EmptyState
import com.lin0721.linmusic.core.ui.components.ErrorState
import com.lin0721.linmusic.core.ui.components.SongRow
import com.lin0721.linmusic.core.ui.components.SongRowData
import com.lin0721.linmusic.core.ui.icons.Leaderboard
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.feature.home.ui.LoadingIndicator
import com.lin0721.linmusic.feature.home.ui.withCoverParam
import com.lin0721.linmusic.feature.music.ui.PlatformCoverCard

internal fun LazyListScope.platformRecordItems(
    state: PlatformProfileUiState.Success,
    strings: MelodiaStrings,
    currentSongId: Long?,
    isPlaying: Boolean,
    onSelectPeriod: (weekly: Boolean) -> Unit,
    onRetry: () -> Unit,
    onPlay: (Int) -> Unit
) {
    val profile = strings.social.profile
    item(key = "record_periods") {
        ProfileRankSubTabs(
            subTab = if (state.recordWeekly) 0 else 1,
            onSubTabSelected = { onSelectPeriod(it == 0) },
            labels = listOf(profile.rankRecentWeek, profile.rankAllTime)
        )
    }
    val records = tabItems(state.activeRecordTab, MelodiaIcons.Leaderboard, profile.emptyListenRankTitle, onRetry) ?: return
    itemsIndexed(records, key = { index, _ -> "record_${state.recordWeekly}_$index" }) { index, item ->
        val track = item.track
        val songId = track.id.toDeterministicLegacyId()
        SongRow(
            data = SongRowData(
                id = songId,
                title = track.name,
                artist = track.artistNames,
                coverUrl = track.coverUrl,
                checkAvailability = false
            ),
            isActive = songId == currentSongId,
            isPlaying = isPlaying,
            index = index + 1,
            indexDigits = records.size.toString().length,
            showDownloadBadge = false,
            onClick = { onPlay(index) },
            trailingSlot = {
                if (item.playCount > 0) {
                    Text(text = profile.playCountText(item.playCount), color = MelodiaColors.TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }
}

internal fun LazyListScope.platformPlaylistItems(
    state: PlatformProfileUiState.Success,
    strings: MelodiaStrings,
    gridColumns: Int,
    onRetry: () -> Unit,
    onClick: (String) -> Unit
) {
    val profile = strings.social.profile
    tabItems(state.playlistTab, MelodiaIcons.Library, profile.emptyPlaylistsTitle, onRetry) ?: return
    listOf(
        profile.createdPlaylistsTitle to state.createdPlaylists,
        profile.collectedPlaylistsTitle to state.collectedPlaylists
    ).forEach { (title, playlists) ->
        if (playlists.isEmpty()) return@forEach
        item(key = "title_$title") {
            Text(
                text = title,
                color = MelodiaColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp)
            )
        }
        coverItems(
            keyPrefix = title,
            covers = playlists.map { playlist ->
                ProfileCover(
                    id = playlist.id.canonical,
                    coverUrl = playlist.coverUrl,
                    title = playlist.name,
                    subtitle = if (playlist.trackCount > 0) {
                        profile.playlistTrackCount(playlist.trackCount)
                    } else {
                        playlist.creator?.nickname.orEmpty()
                    }
                )
            },
            gridColumns = gridColumns,
            onClick = onClick
        )
    }
}

internal fun LazyListScope.platformAlbumItems(
    tab: PlatformProfileTabState<List<UnifiedCollectedAlbum>>,
    strings: MelodiaStrings,
    gridColumns: Int,
    onRetry: () -> Unit,
    onClick: (String) -> Unit
) {
    val albums = tabItems(tab, MelodiaIcons.Library, strings.social.profile.emptyAlbumsTitle, onRetry) ?: return
    coverItems(
        keyPrefix = "album",
        covers = albums.map { album ->
            ProfileCover(album.id.canonical, album.coverUrl, album.name, album.artists.joinToString(" / ") { it.name })
        },
        gridColumns = gridColumns,
        onClick = onClick
    )
}

internal fun LazyListScope.platformArtistItems(
    tab: PlatformProfileTabState<List<UnifiedArtist>>,
    strings: MelodiaStrings,
    onRetry: () -> Unit,
    onClick: (String) -> Unit
) {
    val artists = tabItems(tab, MelodiaIcons.Person, strings.social.profile.emptyArtistsTitle, onRetry) ?: return
    itemsIndexed(artists, key = { index, _ -> "artist_$index" }) { _, artist ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = artist.id != null) { artist.id?.let { onClick(it.canonical) } }
                .padding(horizontal = 20.dp, vertical = MelodiaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AntiFlickerCoverImage(
                url = artist.avatarUrl.withCoverParam("200y200"),
                modifier = Modifier.size(48.dp).clip(CircleShape)
            )
            Text(
                text = artist.name,
                color = MelodiaColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = MelodiaSpacing.md)
            )
        }
    }
}

private class ProfileCover(val id: String, val coverUrl: String, val title: String, val subtitle: String)

// gridColumns 为 0 时排成行
private fun LazyListScope.coverItems(
    keyPrefix: String,
    covers: List<ProfileCover>,
    gridColumns: Int,
    onClick: (String) -> Unit
) {
    if (gridColumns == 0) {
        itemsIndexed(covers, key = { index, _ -> "${keyPrefix}_$index" }) { _, cover ->
            ProfilePlaylistRow(
                name = cover.title,
                coverImgUrl = cover.coverUrl.withCoverParam("200y200"),
                subtitle = cover.subtitle,
                onClick = { onClick(cover.id) }
            )
        }
        return
    }
    itemsIndexed(covers.chunked(gridColumns), key = { index, _ -> "${keyPrefix}_row_$index" }) { _, row ->
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = MelodiaSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.md)
        ) {
            row.forEach { cover ->
                PlatformCoverCard(
                    coverUrl = cover.coverUrl.withCoverParam("300y300"),
                    title = cover.title,
                    onClick = { onClick(cover.id) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = cover.subtitle,
                        color = MelodiaColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            repeat(gridColumns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
        }
    }
}

// 有内容时返回列表；加载、失败、空由这里画好并返回 null
private fun <T> LazyListScope.tabItems(
    tab: PlatformProfileTabState<List<T>>,
    emptyIcon: ImageVector,
    emptyTitle: String,
    onRetry: () -> Unit
): List<T>? {
    val items = tab.items.orEmpty()
    val error = tab.error
    when {
        items.isNotEmpty() -> return items
        error != null -> item(key = "tab_error") { ErrorState(message = error, onRetry = onRetry) }
        tab.loaded && !tab.isLoading -> item(key = "tab_empty") { EmptyState(icon = emptyIcon, title = emptyTitle) }
        else -> item(key = "tab_loading") { LoadingIndicator() }
    }
    return null
}
