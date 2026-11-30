package app.toulmin.data

/**
 * Storage accounting & LRU eviction helpers per `06` §3.11:
 * - Non-bundled cached evidence <= 200 MB (LRU by `last_used_at`, bundled sample exempt)
 * - Physical capture photos/crops <= 500 MB (lists oldest captures for author-confirmed cleanup)
 */
object OfflineStorageManager {
    const val MAX_EVIDENCE_CACHE_BYTES: Long = 200L * 1024L * 1024L
    const val MAX_CAPTURE_MEDIA_BYTES: Long = 500L * 1024L * 1024L

    data class EvictionReport(
        val evictedRefIds: List<String>,
        val remainingNonBundledBytes: Long,
    )

    data class CaptureBudgetStatus(
        val totalBytes: Long,
        val limitBytes: Long,
        val overBudget: Boolean,
        val oldestCaptures: List<PhysicalCaptureEntity>,
    )

    suspend fun enforceEvidenceCacheBudget(
        evidenceDao: EvidenceDao,
        maxBytes: Long = MAX_EVIDENCE_CACHE_BYTES,
    ): EvictionReport {
        var current = evidenceDao.getNonBundledByteSize()
        if (current <= maxBytes) {
            return EvictionReport(emptyList(), current)
        }
        val evicted = ArrayList<String>()
        val candidates = evidenceDao.getEvictableRefIdsOldestFirst()
        for (refId in candidates) {
            if (current <= maxBytes) break
            val deleted = evidenceDao.deleteNonBundledForRef(refId)
            if (deleted > 0) {
                evicted.add(refId)
                current = evidenceDao.getNonBundledByteSize()
            }
        }
        return EvictionReport(evicted, current)
    }

    suspend fun inspectCaptureBudget(
        ledgerDao: LedgerDao,
        incomingBytes: Long = 0L,
        maxBytes: Long = MAX_CAPTURE_MEDIA_BYTES,
    ): CaptureBudgetStatus {
        val existing = ledgerDao.getTotalCaptureBytes()
        val projected = existing + incomingBytes.coerceAtLeast(0L)
        val oldest = if (projected > maxBytes) {
            ledgerDao.getAllCapturesOldestFirst()
        } else {
            emptyList()
        }
        return CaptureBudgetStatus(
            totalBytes = existing,
            limitBytes = maxBytes,
            overBudget = projected > maxBytes,
            oldestCaptures = oldest,
        )
    }
}
