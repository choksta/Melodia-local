package com.lin0721.linmusic.core.network

import com.lin0721.linmusic.core.auth.AuthEvents
import com.lin0721.linmusic.core.log.AppLogger
import kotlin.coroutines.cancellation.CancellationException

data class FetchedPage<T>(
    val items: List<T>,
    val hasMore: Boolean?
)

// 网易云分页响应统一转为 FetchedPage，业务码判定与 apiFlow 保持一致
internal inline fun <R, T> toNeteaseFetchedPage(
    response: R,
    code: (R) -> Int,
    items: (R) -> List<T>,
    hasMore: (R) -> Boolean?,
    logTag: String
): Result<FetchedPage<T>> {
    val respCode = code(response)
    return when (respCode) {
        200 -> Result.success(FetchedPage(items = items(response), hasMore = hasMore(response)))
        301 -> {
            AuthEvents.notifyUnauthorized()
            Result.failure(AppError.Unauthorized)
        }
        else -> {
            AppLogger.e(logTag, "业务错误码 code=$respCode")
            Result.failure(AppError.BizError(respCode, null))
        }
    }
}

suspend fun <T, K> fetchAllPages(
    pageSize: Int,
    maxPages: Int,
    logTag: String,
    maxItems: Int = Int.MAX_VALUE,
    // 结果会写入离线缓存时传 false，避免截断列表覆盖完整缓存
    allowPartial: Boolean = true,
    keyOf: (T) -> K,
    fetchPage: suspend (pageIndex: Int, offset: Int) -> Result<FetchedPage<T>>
): Result<List<T>> {
    val safePageSize = pageSize.coerceAtLeast(1)
    val safeMaxPages = maxPages.coerceAtLeast(1)
    val safeMaxItems = maxItems.coerceAtLeast(1)
    val collected = LinkedHashMap<K, T>()
    var offset = 0

    for (pageIndex in 0 until safeMaxPages) {
        val pageResult = try {
            fetchPage(pageIndex, offset)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(mapToAppError(e))
        }

        val page = pageResult.getOrElse { err ->
            if (collected.isEmpty()) return Result.failure(err)
            if (!allowPartial) {
                AppLogger.w(logTag, "分页中途失败，丢弃已取到的 ${collected.size} 条", err)
                return Result.failure(err)
            }
            AppLogger.w(logTag, "分页中途失败，已取到 ${collected.size} 条", err)
            return Result.success(collected.values.toList().take(safeMaxItems))
        }

        if (page.items.isEmpty()) break

        val before = collected.size
        page.items.forEach { item ->
            collected.getOrPut(keyOf(item)) { item }
        }
        offset += page.items.size

        val hasMore = page.hasMore ?: (page.items.size >= safePageSize)
        if (!hasMore || collected.size == before || collected.size >= safeMaxItems) break

        // 达到上限但服务端仍指示有下一页，记录日志提醒
        if (pageIndex == safeMaxPages - 1) {
            AppLogger.w(logTag, "已触达翻页上限($safeMaxPages)，停止拉取，已取到 ${collected.size} 条")
        }
    }

    return Result.success(collected.values.toList().take(safeMaxItems))
}
