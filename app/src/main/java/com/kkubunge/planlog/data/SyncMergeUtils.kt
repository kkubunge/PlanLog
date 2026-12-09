package com.kkubunge.planlog.data

import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.TravelSpot

data class BookmarkMergeResult(
    val merged: List<SavedPlaceBookmark>,
    val shouldUpload: Boolean,
)

/**
 * 북마크 양방향 동기화 병합 및 스팟 정규화용 순수 유틸리티.
 * Android Repository와 단위 테스트에서 동일하게 검증한다.
 */
object SyncMergeUtils {

    /**
     * 로컬 북마크와 원격 북마크를 tombstone(삭제 대기 ID) 및 upsert(추가/수정 대기 ID) 기반으로 안전하게 병합한다.
     * - 로컬에서 삭제한 ID는 원격에 남아있더라도 절대 부활시키지 않는다.
     * - 다른 기기에서 삭제되어 원격에서 사라진 ID(이전 동기화에 알려져 있던 ID)는 로컬에서도 제거한다.
     * - 로컬에서 새로 추가/수정한 ID는 로컬 값을 우선 유지한다.
     */
    fun mergeBookmarks(
        local: List<SavedPlaceBookmark>,
        remote: List<SavedPlaceBookmark>?,
        remoteSha: String,
        lastKnownRemoteSha: String,
        knownRemoteIds: Set<String>,
        pendingUpsertIds: Set<String>,
        pendingDeleteIds: Set<String>,
        legacyPendingUpload: Boolean,
    ): BookmarkMergeResult {
        if (remote == null) {
            val cleanLocal = local
                .filterNot { it.id in pendingDeleteIds }
                .distinctBy { it.id }
                .sortedByDescending { it.createdAtMs }
            val shouldUpload = cleanLocal.isNotEmpty() ||
                legacyPendingUpload ||
                pendingUpsertIds.isNotEmpty() ||
                pendingDeleteIds.isNotEmpty()
            return BookmarkMergeResult(merged = cleanLocal, shouldUpload = shouldUpload)
        }

        val hasExplicitPending = pendingUpsertIds.isNotEmpty() || pendingDeleteIds.isNotEmpty()
        val remoteMap = remote.associateBy { it.id }
        val localMap = local
            .filterNot { it.id in pendingDeleteIds }
            .associateBy { it.id }
            .toMutableMap()

        // 1. 이전 동기화에서 원격에 존재했던 항목이 원격에서 사라졌다면 다른 기기에서 삭제된 것으로 처리
        for (knownId in knownRemoteIds) {
            if (knownId !in remoteMap && knownId !in pendingUpsertIds) {
                localMap.remove(knownId)
            }
        }

        // 2. 원격 항목 반영 (로컬 삭제 대기 항목은 제외, 로컬 수정 대기 항목은 로컬 우선)
        for ((id, remoteItem) in remoteMap) {
            if (id in pendingDeleteIds) continue
            if (id in pendingUpsertIds) continue
            if (legacyPendingUpload && !hasExplicitPending && id in localMap) continue
            localMap[id] = remoteItem
        }

        val merged = localMap.values
            .sortedByDescending { it.createdAtMs }

        val remoteDiffers = merged.size != remote.size ||
            merged.any { bm -> remoteMap[bm.id] != bm }

        val shouldUpload = if (hasExplicitPending || legacyPendingUpload) {
            remoteDiffers || pendingDeleteIds.isNotEmpty() || pendingUpsertIds.isNotEmpty()
        } else {
            // 로컬에만 새로 생겼는데 pending 플래그가 누락된 경우(초기 마이그레이션 등) 보호
            localMap.keys.any { it !in remoteMap && it !in knownRemoteIds }
        }

        // 원격 변경이 없고 업로드할 것도 없으면 원격 SHA가 다를 때만 최신 병합 결과 적용
        val finalMerged = if (!shouldUpload && remoteSha != lastKnownRemoteSha) {
            merged
        } else {
            merged
        }

        return BookmarkMergeResult(
            merged = finalMerged,
            shouldUpload = shouldUpload,
        )
    }

    /**
     * 여행 일수가 줄어들 때 초과 일차에 있던 장소들을 마지막 일차(safeDayCount)로 이동시켜
     * 화면에서 사라지는 유령 데이터가 되지 않도록 보정한다.
     */
    fun clampSpotsToDayCount(spots: List<TravelSpot>, safeDayCount: Int): List<TravelSpot> {
        val maxDay = safeDayCount.coerceAtLeast(1)
        val hasOverflow = spots.any { it.dayNumber > maxDay }
        if (!hasOverflow) return spots

        val maxOrderInLastDay = spots
            .filter { it.dayNumber == maxDay }
            .maxOfOrNull { it.orderIndex } ?: -1
        var nextOrder = maxOrderInLastDay + 1

        val adjusted = spots.map { spot ->
            if (spot.dayNumber > maxDay) {
                val moved = spot.copy(dayNumber = maxDay, orderIndex = nextOrder)
                nextOrder++
                moved
            } else {
                spot
            }
        }
        return normalizeSpotOrder(adjusted)
    }

    /**
     * 일차별 orderIndex를 0부터 연속되도록 정규화한다.
     */
    fun normalizeSpotOrder(spots: List<TravelSpot>): List<TravelSpot> {
        return spots.groupBy { it.dayNumber }
            .toSortedMap()
            .flatMap { (_, daySpots) ->
                daySpots.sortedWith(compareBy({ it.orderIndex }, { it.startTime }))
                    .mapIndexed { idx, s -> s.copy(orderIndex = idx) }
            }
    }
}
