@file:UseSerializers(
    TextRangeSerializer::class,
    QuantTupleSerializer::class,
    MetricClassSerializer::class,
    PComparatorSerializer::class,
    TupleSourceSerializer::class,
    BibStatusSerializer::class,
    MarkerKindSerializer::class,
    EvidenceSourceKindSerializer::class,
)

package app.toulmin.core

import kotlinx.serialization.UseSerializers
import kotlin.math.max

typealias StateFamily = String // "unresolved" or ClauseState.name
typealias B5PartnerResolver = (claimId: String, state: LedgerState) -> List<String>

data class ResultCache(
    val stage1: Map<String, Stage1Result>,
    val local: Map<String, LocalResult>,
    val cloud: Map<String, CloudResult>,
    val physical: Map<String, PhysicalResult>,
)

internal data class RefFactInternal(
    val refId: String,
    val bib: Versioned<BibPayload>?,
    val evidence: Versioned<EvidencePayload>?,
    val retracted: Boolean,
)

@kotlinx.serialization.Serializable
internal data class BibPayload(val bibStatus: BibStatus, val checkMetadata: Boolean)

@kotlinx.serialization.Serializable
internal data class EvidencePayload(val evidenceVersion: String, val hasEvidence: Boolean)

@kotlinx.serialization.Serializable
internal data class SelectionPayload(
    val evidenceVersion: String,
    val candidates: Int,
    val suspicious: Boolean,
)

internal data class ClaimSideFacts(
    val job: Versioned<Boolean>?,
    val heldNei: Versioned<HeldNei?>?,
    val override: Versioned<AuthorOverride?>?,
    val validOverridesByTarget: Map<String, Versioned<AuthorOverride?>>,
    val overrideUndo: Versioned<AuthorOverride?>?,
    val selections: Map<String, Selection>,
    val labNoteMismatch: Map<String, Versioned<LabNoteFlag?>>,
    val archived: Boolean,
    val l0Error: L0Error?,
    val b5InconsistentWith: List<String>?,
)

data class LedgerState internal constructor(
    val policy: PolicySnapshot,
    val promptVersion: String,
    val results: ResultCache,
    val refFacts: Map<String, RefFacts>,
    val entries: Map<String, ClaimLedgerEntry>,
    val overridesByKey: Map<String, Versioned<AuthorOverride?>>,
    internal val refInternals: Map<String, RefFactInternal>,
    internal val claimFacts: Map<String, ClaimSideFacts>,
)

private val DEFAULT_INITIAL_POLICY = PolicySnapshot(
    deviceProfile = "no_local_model",
    profiles = mapOf("no_local_model" to CONSERVATIVE_PROFILE),
    b4CountsAsReview = true,
)

private fun clonePolicySnapshot(policy: PolicySnapshot): PolicySnapshot {
    val cloned = LinkedHashMap<String, ProfilePolicy>()
    for (key in policy.profiles.keys.sortedWith(::compareCodeUnits)) {
        val src = policy.profiles[key] ?: continue
        val auth = LinkedHashMap<Task, Authority>(5)
        for (t in Task.entries) {
            auth[t] = src.authority[t] ?: Authority.ADVISORY
        }
        cloned[key] = ProfilePolicy(
            path = src.path,
            authority = auth,
            supportVerdicts = src.supportVerdicts,
            calibratedVariant = CalibratedVariant(src.calibratedVariant.schemaId, src.calibratedVariant.reasoningCap),
        )
    }
    return PolicySnapshot(
        deviceProfile = policy.deviceProfile,
        profiles = cloned,
        b4CountsAsReview = policy.b4CountsAsReview,
    )
}

fun createInitialLedgerState(
    policy: PolicySnapshot = DEFAULT_INITIAL_POLICY,
    promptVersion: String = DEFAULT_PROMPT_VERSION,
): LedgerState = LedgerState(
    policy = clonePolicySnapshot(policy),
    promptVersion = promptVersion,
    results = ResultCache(emptyMap(), emptyMap(), emptyMap(), emptyMap()),
    refFacts = emptyMap(),
    entries = emptyMap(),
    overridesByKey = emptyMap(),
    refInternals = emptyMap(),
    claimFacts = emptyMap(),
)

private fun dedupeAndSortStrings(items: List<String>): List<String> =
    items.toSet().sortedWith(::compareCodeUnits)

private fun <V> sortedMapFrom(map: Map<String, V>): Map<String, V> {
    val out = LinkedHashMap<String, V>(map.size)
    for (k in map.keys.sortedWith(::compareCodeUnits)) {
        out[k] = map[k]!!
    }
    return out
}

private inline fun <reified T> pickWinningResult(
    existing: T?,
    incoming: T,
    decidedAtFn: (T) -> Long,
): T {
    if (existing == null) return incoming
    val dIn = decidedAtFn(incoming)
    val dEx = decidedAtFn(existing)
    if (dIn != dEx) return if (dIn > dEx) incoming else existing
    return if (compareCodeUnits(jcsHash(incoming), jcsHash(existing)) > 0) incoming else existing
}

private inline fun <reified T> mergeVersioned(
    stored: Versioned<T>?,
    incoming: Versioned<T>,
): Versioned<T> {
    if (stored == null) return incoming
    if (incoming.seq != stored.seq) return if (incoming.seq > stored.seq) incoming else stored
    return if (compareCodeUnits(jcsHash(incoming.value), jcsHash(stored.value)) > 0) incoming else stored
}

private fun mergeSelection(stored: Selection?, incoming: Selection): Selection {
    if (stored == null) return incoming
    if (incoming.seq != stored.seq) return if (incoming.seq > stored.seq) incoming else stored
    val inHash = jcsHash(SelectionPayload(incoming.evidenceVersion, incoming.candidates, incoming.suspicious))
    val stHash = jcsHash(SelectionPayload(stored.evidenceVersion, stored.candidates, stored.suspicious))
    return if (compareCodeUnits(inHash, stHash) > 0) incoming else stored
}

private fun defaultRefFacts(refId: String): RefFacts = RefFacts(
    refId = refId,
    bibStatus = BibStatus.PENDING,
    retracted = false,
    checkMetadata = false,
    evidenceVersion = EMPTY_EVIDENCE_VERSION,
    hasEvidence = false,
    updatedSeq = 0L,
)

private fun projectRefFacts(internal: RefFactInternal): RefFacts {
    val bibVal = internal.bib?.value
    val evVal = internal.evidence?.value
    val bibSeq = internal.bib?.seq ?: 0L
    val evSeq = internal.evidence?.seq ?: 0L
    return RefFacts(
        refId = internal.refId,
        bibStatus = bibVal?.bibStatus ?: BibStatus.PENDING,
        retracted = internal.retracted,
        checkMetadata = bibVal?.checkMetadata ?: false,
        evidenceVersion = evVal?.evidenceVersion ?: EMPTY_EVIDENCE_VERSION,
        hasEvidence = evVal?.hasEvidence ?: false,
        updatedSeq = max(bibSeq, evSeq),
    )
}

private fun getOrCreateSideFacts(
    claimFacts: MutableMap<String, ClaimSideFacts>,
    claimId: String,
): ClaimSideFacts = claimFacts.getOrPut(claimId) {
    ClaimSideFacts(
        job = null,
        heldNei = null,
        override = null,
        validOverridesByTarget = emptyMap(),
        overrideUndo = null,
        selections = emptyMap(),
        labNoteMismatch = emptyMap(),
        archived = false,
        l0Error = null,
        b5InconsistentWith = null,
    )
}

private fun overrideTargetKey(normalizedClaimHash: String, refIdsKey: String): String =
    "$normalizedClaimHash|$refIdsKey"

private fun recordOverrideIntoFacts(
    cf: ClaimSideFacts,
    incomingOv: Versioned<AuthorOverride?>,
): ClaimSideFacts {
    val mergedOverride = mergeVersioned(cf.override, incomingOv)
    val value = incomingOv.value
    if (value == null) {
        if (incomingOv.seq == 0L) return cf.copy(override = mergedOverride)
        val mergedUndo = mergeVersioned(cf.overrideUndo, incomingOv)
        return cf.copy(override = mergedOverride, overrideUndo = mergedUndo)
    }
    val nextByTarget = LinkedHashMap(cf.validOverridesByTarget)
    val tKey = overrideTargetKey(value.normalizedClaimHash, value.refIdsKey)
    val prevTarget = nextByTarget[tKey]
    nextByTarget[tKey] = mergeVersioned(prevTarget, incomingOv)
    return cf.copy(override = mergedOverride, validOverridesByTarget = sortedMapFrom(nextByTarget))
}

private fun effectiveOverrideForEntry(
    cf: ClaimSideFacts,
    normalizedClaimHash: String,
    refIdsKey: String,
): Versioned<AuthorOverride?>? {
    val targeted = cf.validOverridesByTarget[overrideTargetKey(normalizedClaimHash, refIdsKey)]
    if (targeted != null && cf.overrideUndo != null) {
        return mergeVersioned(targeted, cf.overrideUndo)
    }
    return targeted ?: cf.overrideUndo
}

private fun isValidOverrideForEntry(
    ov: Versioned<AuthorOverride?>,
    normalizedClaimHash: String,
    refIdsKey: String,
): Boolean {
    val v = ov.value ?: return true
    return v.normalizedClaimHash == normalizedClaimHash && v.refIdsKey == refIdsKey
}

private fun materializeEntry(
    entry: ClaimLedgerEntry,
    sideFacts: ClaimSideFacts,
    results: ResultCache,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    promptVersion: String,
    overridesByKey: Map<String, Versioned<AuthorOverride?>>,
): ClaimLedgerEntry {
    val activeProfile = policy.deviceProfile
    val s1Key = expectedStage1Key(entry.sentenceHash, activeProfile, promptVersion)
    val rawS1 = results.stage1[s1Key]
    val stage1 = if (
        rawS1 != null &&
        rawS1.resultKey == s1Key &&
        rawS1.promptVersion == promptVersion &&
        rawS1.schemaId == "TriageV1" &&
        rawS1.modelProfile == activeProfile
    ) {
        rawS1
    } else {
        null
    }

    val refIdsKey = refIdsKeyOf(entry.refs)
    val ovKey = overrideKeyOf(entry.docId, entry.normalizedClaimHash, refIdsKey)
    val sharedOv = overridesByKey[ovKey]
    val fromSideFacts = effectiveOverrideForEntry(sideFacts, entry.normalizedClaimHash, refIdsKey)
    val entryOvValid = isValidOverrideForEntry(entry.override, entry.normalizedClaimHash, refIdsKey)
    var effectiveOverride: Versioned<AuthorOverride?> = when {
        fromSideFacts != null -> fromSideFacts
        entryOvValid -> entry.override
        else -> Versioned(null, 0L)
    }
    if (fromSideFacts != null && entryOvValid) {
        effectiveOverride = mergeVersioned(effectiveOverride, entry.override)
    }
    if (sharedOv != null && isValidOverrideForEntry(sharedOv, entry.normalizedClaimHash, refIdsKey)) {
        effectiveOverride = mergeVersioned(effectiveOverride, sharedOv)
    }

    val sortedRefs = entry.refs.sortedWith { a, b -> compareCodeUnits(a.refId, b.refId) }
    val materializedRefs = ArrayList<ClauseRef>(sortedRefs.size)
    val seenRefIds = HashSet<String>()

    for (rawRef in sortedRefs) {
        if (!seenRefIds.add(rawRef.refId)) continue
        val rf = refFacts[rawRef.refId] ?: defaultRefFacts(rawRef.refId)
        val sideSel = sideFacts.selections[rawRef.refId]
        var selection = rawRef.selection
        if (sideSel != null) {
            selection = mergeSelection(selection, sideSel)
        }

        val localKeys = expectedLocalKeys(entry.normalizedClaimHash, rawRef.refId, rf.evidenceVersion, policy, promptVersion)
        var winningLocal: LocalResult? = null
        for (k in localKeys) {
            val cand = results.local[k]
            if (cand != null &&
                cand.resultKey == k &&
                cand.promptVersion == promptVersion &&
                cand.modelProfile == activeProfile &&
                cand.resultKey == localResultKey(
                    entry.normalizedClaimHash,
                    rawRef.refId,
                    rf.evidenceVersion,
                    cand.promptVersion,
                    cand.modelProfile,
                    cand.schemaId,
                    cand.reasoningCap,
                )
            ) {
                winningLocal = pickWinningResult(winningLocal, cand) { it.decidedAt }
            }
        }

        var winningCloud: CloudResult? = null
        for (c in results.cloud.values) {
            if (c.normalizedClaimHash == entry.normalizedClaimHash &&
                c.refId == rawRef.refId &&
                c.resultKey == cloudResultKey(c.normalizedClaimHash, c.approvedTextSha256, c.refId, c.promptVersion, c.adjudicator)
            ) {
                winningCloud = pickWinningResult(winningCloud, c) { it.decidedAt }
            }
        }

        var winningPhysical: PhysicalResult? = null
        for (ph in results.physical.values) {
            if (ph.normalizedClaimHash == entry.normalizedClaimHash &&
                ph.refId == rawRef.refId &&
                ph.capture.kind != PhysicalKind.LAB_NOTE &&
                ph.resultKey == physicalResultKey(ph.normalizedClaimHash, ph.refId, ph.capture.photoSha256)
            ) {
                winningPhysical = pickWinningResult(winningPhysical, ph) { it.decidedAt }
            }
        }

        materializedRefs.add(
            ClauseRef(
                refId = rawRef.refId,
                selection = selection,
                local = winningLocal,
                cloud = winningCloud,
                physical = winningPhysical,
            ),
        )
    }

    val b5List = if (sideFacts.b5InconsistentWith != null) {
        dedupeAndSortStrings(sideFacts.b5InconsistentWith)
    } else {
        dedupeAndSortStrings(entry.b5.inconsistentWith)
    }

    val labMap = LinkedHashMap<String, Versioned<LabNoteFlag?>>()
    for (item in entry.labNoteMismatch) {
        val ex = labMap[item.captureId]
        labMap[item.captureId] = mergeVersioned(ex, item.flag)
    }
    for ((cid, flag) in sideFacts.labNoteMismatch) {
        val ex = labMap[cid]
        labMap[cid] = mergeVersioned(ex, flag)
    }
    val labItems = labMap.keys.sortedWith(::compareCodeUnits).map { capId ->
        LabNoteMismatchItem(captureId = capId, flag = labMap[capId]!!)
    }

    return entry.copy(
        stage1 = stage1,
        refs = materializedRefs,
        heldNei = sideFacts.heldNei ?: entry.heldNei,
        job = sideFacts.job ?: entry.job,
        l0Error = sideFacts.l0Error ?: entry.l0Error,
        b5 = B5Flags(b5List),
        labNoteMismatch = labItems,
        suggestedRefIds = dedupeAndSortStrings(entry.suggestedRefIds),
        override = effectiveOverride,
        archived = sideFacts.archived || entry.archived,
    )
}

private fun applyClauseCreatedInPlace(
    entry: ClaimLedgerEntry,
    entries: MutableMap<String, ClaimLedgerEntry>,
    claimFacts: MutableMap<String, ClaimSideFacts>,
    overridesByKey: MutableMap<String, Versioned<AuthorOverride?>>,
    results: ResultCache,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    promptVersion: String,
) {
    val cid = entry.claimId
    val existingEntry = entries[cid]
    val prevFacts = getOrCreateSideFacts(claimFacts, cid)

    val mergedSelections = LinkedHashMap(prevFacts.selections)
    if (existingEntry != null) {
        for (r in existingEntry.refs) {
            val sel = r.selection ?: continue
            mergedSelections[r.refId] = mergeSelection(mergedSelections[r.refId], sel)
        }
    }
    for (r in entry.refs) {
        val sel = r.selection ?: continue
        mergedSelections[r.refId] = mergeSelection(mergedSelections[r.refId], sel)
    }

    val combinedRefsById = LinkedHashMap<String, ClauseRef>()
    for (r in existingEntry?.refs.orEmpty()) combinedRefsById[r.refId] = r
    for (r in entry.refs) combinedRefsById[r.refId] = r
    val combinedRefs = combinedRefsById.values.sortedWith { a, b -> compareCodeUnits(a.refId, b.refId) }

    val mergedJob = mergeVersioned(prevFacts.job ?: existingEntry?.job, entry.job)
    val mergedHeldNei = mergeVersioned(prevFacts.heldNei ?: existingEntry?.heldNei, entry.heldNei)

    val refIdsKey = refIdsKeyOf(combinedRefs)
    val ovKey = overrideKeyOf(entry.docId, entry.normalizedClaimHash, refIdsKey)
    val ovFacts = recordOverrideIntoFacts(prevFacts, entry.override)

    val validOvForKey = effectiveOverrideForEntry(ovFacts, entry.normalizedClaimHash, refIdsKey)
    if (validOvForKey != null) {
        overridesByKey[ovKey] = mergeVersioned(overridesByKey[ovKey], validOvForKey)
    }

    val mergedLabMap = LinkedHashMap(prevFacts.labNoteMismatch)
    for (item in existingEntry?.labNoteMismatch.orEmpty()) {
        mergedLabMap[item.captureId] = mergeVersioned(mergedLabMap[item.captureId], item.flag)
    }
    for (item in entry.labNoteMismatch) {
        mergedLabMap[item.captureId] = mergeVersioned(mergedLabMap[item.captureId], item.flag)
    }

    val mergedArchived = prevFacts.archived || (existingEntry?.archived ?: false) || entry.archived
    val mergedL0Error = prevFacts.l0Error ?: existingEntry?.l0Error ?: entry.l0Error

    val updatedFacts = ClaimSideFacts(
        job = mergedJob,
        heldNei = mergedHeldNei,
        override = ovFacts.override,
        validOverridesByTarget = ovFacts.validOverridesByTarget,
        overrideUndo = ovFacts.overrideUndo,
        selections = sortedMapFrom(mergedSelections),
        labNoteMismatch = sortedMapFrom(mergedLabMap),
        archived = mergedArchived,
        l0Error = mergedL0Error,
        b5InconsistentWith = prevFacts.b5InconsistentWith,
    )
    claimFacts[cid] = updatedFacts

    val skeleton = entry.copy(
        refs = combinedRefs,
        updatedAt = if (existingEntry != null) max(existingEntry.updatedAt, entry.updatedAt) else entry.updatedAt,
    )
    entries[cid] = materializeEntry(skeleton, updatedFacts, results, refFacts, policy, promptVersion, overridesByKey)

    if (overridesByKey.containsKey(ovKey)) {
        for (otherId in entries.keys.toList()) {
            if (otherId == cid) continue
            val otherEntry = entries[otherId]!!
            val otherKey = overrideKeyOf(otherEntry.docId, otherEntry.normalizedClaimHash, refIdsKeyOf(otherEntry.refs))
            if (otherKey == ovKey) {
                val otherFacts = getOrCreateSideFacts(claimFacts, otherId)
                entries[otherId] = materializeEntry(
                    otherEntry,
                    otherFacts,
                    results,
                    refFacts,
                    policy,
                    promptVersion,
                    overridesByKey,
                )
            }
        }
    }
}

private fun rematerializeAll(
    entries: MutableMap<String, ClaimLedgerEntry>,
    claimFacts: MutableMap<String, ClaimSideFacts>,
    results: ResultCache,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    promptVersion: String,
    overridesByKey: Map<String, Versioned<AuthorOverride?>>,
    predicate: ((ClaimLedgerEntry) -> Boolean)? = null,
) {
    for (cid in entries.keys.toList()) {
        val entry = entries[cid]!!
        if (predicate != null && !predicate(entry)) continue
        val cf = getOrCreateSideFacts(claimFacts, cid)
        entries[cid] = materializeEntry(entry, cf, results, refFacts, policy, promptVersion, overridesByKey)
    }
}

fun applyEvent(
    state: LedgerState,
    event: LedgerEvent,
    b5Resolver: B5PartnerResolver? = null,
): LedgerState {
    var policy = clonePolicySnapshot(state.policy)
    val promptVersion = state.promptVersion
    val stage1Map = LinkedHashMap(state.results.stage1)
    val localMap = LinkedHashMap(state.results.local)
    val cloudMap = LinkedHashMap(state.results.cloud)
    val physicalMap = LinkedHashMap(state.results.physical)
    val refInternals = LinkedHashMap(state.refInternals)
    val refFacts = LinkedHashMap(state.refFacts)
    val entries = LinkedHashMap(state.entries)
    val overridesByKey = LinkedHashMap(state.overridesByKey)
    val claimFacts = LinkedHashMap(state.claimFacts)

    fun currentResultCache() = ResultCache(stage1Map, localMap, cloudMap, physicalMap)

    when (event) {
        is LedgerEvent.ClauseCreated -> {
            applyClauseCreatedInPlace(
                event.entry,
                entries,
                claimFacts,
                overridesByKey,
                currentResultCache(),
                refFacts,
                policy,
                promptVersion,
            )
        }
        is LedgerEvent.BibResolved -> {
            val prev = refInternals[event.refId] ?: RefFactInternal(event.refId, null, null, false)
            val mergedBib = mergeVersioned(prev.bib, Versioned(BibPayload(event.bibStatus, event.checkMetadata), event.seq))
            val updated = prev.copy(bib = mergedBib, retracted = prev.retracted || event.retracted)
            refInternals[event.refId] = updated
            refFacts[event.refId] = projectRefFacts(updated)
        }
        is LedgerEvent.RetractionSnapshot -> {
            for (refId in event.refIds) {
                val prev = refInternals[refId] ?: RefFactInternal(refId, null, null, false)
                val updated = prev.copy(retracted = true)
                refInternals[refId] = updated
                refFacts[refId] = projectRefFacts(updated)
            }
        }
        is LedgerEvent.Stage1ResultArrived -> {
            val r = event.result
            stage1Map[r.resultKey] = pickWinningResult(stage1Map[r.resultKey], r) { it.decidedAt }
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey) {
                expectedStage1Key(it.sentenceHash, policy.deviceProfile, promptVersion) == r.resultKey
            }
        }
        is LedgerEvent.LocalResultArrived -> {
            val r = event.result
            localMap[r.resultKey] = pickWinningResult(localMap[r.resultKey], r) { it.decidedAt }
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey) {
                it.claimId == event.claimId || it.refs.any { ref -> ref.refId == event.refId }
            }
        }
        is LedgerEvent.EvidenceChanged -> {
            val prev = refInternals[event.refId] ?: RefFactInternal(event.refId, null, null, false)
            val mergedEv = mergeVersioned(
                prev.evidence,
                Versioned(EvidencePayload(event.evidenceVersion, event.hasEvidence), event.seq),
            )
            val updated = prev.copy(evidence = mergedEv)
            refInternals[event.refId] = updated
            refFacts[event.refId] = projectRefFacts(updated)
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey) {
                it.refs.any { ref -> ref.refId == event.refId }
            }
        }
        is LedgerEvent.SelectionComputed -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            val nextSelections = LinkedHashMap(cf.selections)
            nextSelections[event.refId] = mergeSelection(nextSelections[event.refId], event.selection)
            val updatedCf = cf.copy(selections = sortedMapFrom(nextSelections))
            claimFacts[event.claimId] = updatedCf
            val existingEntry = entries[event.claimId]
            if (existingEntry != null) {
                entries[event.claimId] = materializeEntry(
                    existingEntry,
                    updatedCf,
                    currentResultCache(),
                    refFacts,
                    policy,
                    promptVersion,
                    overridesByKey,
                )
            }
        }
        is LedgerEvent.CloudResultArrived -> {
            val r = event.result
            cloudMap[r.resultKey] = pickWinningResult(cloudMap[r.resultKey], r) { it.decidedAt }
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey) {
                it.normalizedClaimHash == r.normalizedClaimHash && it.refs.any { ref -> ref.refId == event.refId }
            }
        }
        is LedgerEvent.PhysicalResultArrived -> {
            val r = event.result
            physicalMap[r.resultKey] = pickWinningResult(physicalMap[r.resultKey], r) { it.decidedAt }
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey) {
                it.claimId == event.claimId || it.normalizedClaimHash == r.normalizedClaimHash
            }
        }
        is LedgerEvent.ClauseEdited -> {
            for (oldId in event.oldClaimIds) {
                val cf = getOrCreateSideFacts(claimFacts, oldId)
                claimFacts[oldId] = cf.copy(archived = true)
                entries[oldId]?.let { entries[oldId] = it.copy(archived = true) }
            }
            for (newEntry in event.newSegmentation) {
                applyClauseCreatedInPlace(
                    newEntry,
                    entries,
                    claimFacts,
                    overridesByKey,
                    currentResultCache(),
                    refFacts,
                    policy,
                    promptVersion,
                )
            }
        }
        is LedgerEvent.JobState -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            val existingEntry = entries[event.claimId]
            val mergedJob = mergeVersioned(cf.job ?: existingEntry?.job, Versioned(event.inFlight, event.seq))
            claimFacts[event.claimId] = cf.copy(job = mergedJob)
            if (existingEntry != null) entries[event.claimId] = existingEntry.copy(job = mergedJob)
        }
        is LedgerEvent.HeldNeiChanged -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            val existingEntry = entries[event.claimId]
            val mergedHeld = mergeVersioned(cf.heldNei ?: existingEntry?.heldNei, Versioned(event.value, event.seq))
            claimFacts[event.claimId] = cf.copy(heldNei = mergedHeld)
            if (existingEntry != null) entries[event.claimId] = existingEntry.copy(heldNei = mergedHeld)
        }
        is LedgerEvent.OverrideChanged -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            val existingEntry = entries[event.claimId]
            val updatedCf = recordOverrideIntoFacts(cf, Versioned(event.value, event.seq))
            claimFacts[event.claimId] = updatedCf
            if (existingEntry != null) {
                val refIdsKey = refIdsKeyOf(existingEntry.refs)
                val ovKey = overrideKeyOf(existingEntry.docId, existingEntry.normalizedClaimHash, refIdsKey)
                val validOv = effectiveOverrideForEntry(updatedCf, existingEntry.normalizedClaimHash, refIdsKey)
                if (validOv != null) {
                    overridesByKey[ovKey] = mergeVersioned(overridesByKey[ovKey], validOv)
                    for (otherId in entries.keys.toList()) {
                        val otherEntry = entries[otherId]!!
                        val otherKey = overrideKeyOf(
                            otherEntry.docId,
                            otherEntry.normalizedClaimHash,
                            refIdsKeyOf(otherEntry.refs),
                        )
                        if (otherKey == ovKey) {
                            val otherCf = getOrCreateSideFacts(claimFacts, otherId)
                            entries[otherId] = materializeEntry(
                                otherEntry,
                                otherCf,
                                currentResultCache(),
                                refFacts,
                                policy,
                                promptVersion,
                                overridesByKey,
                            )
                        }
                    }
                } else {
                    entries[event.claimId] = materializeEntry(
                        existingEntry,
                        updatedCf,
                        currentResultCache(),
                        refFacts,
                        policy,
                        promptVersion,
                        overridesByKey,
                    )
                }
            }
        }
        is LedgerEvent.B5Changed -> {
            val tempState = LedgerState(
                policy = policy,
                promptVersion = promptVersion,
                results = currentResultCache(),
                refFacts = refFacts,
                entries = entries,
                overridesByKey = overridesByKey,
                refInternals = refInternals,
                claimFacts = claimFacts,
            )
            for (cid in event.claimIds) {
                val cf = getOrCreateSideFacts(claimFacts, cid)
                val existingEntry = entries[cid]
                if (b5Resolver != null) {
                    val resolved = dedupeAndSortStrings(b5Resolver(cid, tempState).filter { it != cid })
                    claimFacts[cid] = cf.copy(b5InconsistentWith = resolved)
                    if (existingEntry != null) entries[cid] = existingEntry.copy(b5 = B5Flags(resolved))
                } else if (existingEntry != null) {
                    entries[cid] = existingEntry.copy(b5 = B5Flags(dedupeAndSortStrings(existingEntry.b5.inconsistentWith)))
                }
            }
        }
        is LedgerEvent.L0Timeout -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            claimFacts[event.claimId] = cf.copy(l0Error = L0Error.PARSE_TIMEOUT)
            entries[event.claimId]?.let { entries[event.claimId] = it.copy(l0Error = L0Error.PARSE_TIMEOUT) }
        }
        is LedgerEvent.PolicyChanged -> {
            policy = clonePolicySnapshot(event.snapshot)
            rematerializeAll(entries, claimFacts, currentResultCache(), refFacts, policy, promptVersion, overridesByKey)
        }
        is LedgerEvent.LabNoteMismatchChanged -> {
            val cf = getOrCreateSideFacts(claimFacts, event.claimId)
            val nextMap = LinkedHashMap(cf.labNoteMismatch)
            nextMap[event.captureId] = mergeVersioned(nextMap[event.captureId], Versioned(event.value, event.seq))
            val updatedCf = cf.copy(labNoteMismatch = sortedMapFrom(nextMap))
            claimFacts[event.claimId] = updatedCf
            val existingEntry = entries[event.claimId]
            if (existingEntry != null) {
                entries[event.claimId] = materializeEntry(
                    existingEntry,
                    updatedCf,
                    currentResultCache(),
                    refFacts,
                    policy,
                    promptVersion,
                    overridesByKey,
                )
            }
        }
    }

    return LedgerState(
        policy = policy,
        promptVersion = promptVersion,
        results = ResultCache(
            stage1 = sortedMapFrom(stage1Map),
            local = sortedMapFrom(localMap),
            cloud = sortedMapFrom(cloudMap),
            physical = sortedMapFrom(physicalMap),
        ),
        refFacts = sortedMapFrom(refFacts),
        entries = sortedMapFrom(entries),
        overridesByKey = sortedMapFrom(overridesByKey),
        refInternals = sortedMapFrom(refInternals),
        claimFacts = sortedMapFrom(claimFacts),
    )
}

fun reduceLedger(
    events: List<LedgerEvent>,
    initial: LedgerState = createInitialLedgerState(),
    b5Resolver: B5PartnerResolver? = null,
): LedgerState {
    var state = initial
    for (ev in events) {
        state = applyEvent(state, ev, b5Resolver)
    }
    return state
}

// ───────────────────────── Pure Derivation (`derive`, `R1`–`R14`, `C0`–`C16`) ─────────────────────────

private data class RefEval(
    val refId: String,
    val state: RefState,
    val rule: String,
    val r4Source: String?,
    val r12SubA: Boolean,
)

private fun valuesOk(ph: PhysicalResult?): Boolean =
    ph != null &&
        (ph.capture.kind == PhysicalKind.PHYSICAL_TABLE || ph.capture.kind == PhysicalKind.PHYSICAL_TEXT) &&
        ph.capture.confirmedByAuthorAt != null

private fun entailOk(ph: PhysicalResult?): Boolean =
    valuesOk(ph) && ph?.capture?.entailmentConfirmedByAuthorAt != null

private fun isCalibrated(l: LocalResult?, pl: ProfilePolicy?): Boolean =
    l != null && pl != null &&
        l.schemaId == pl.calibratedVariant.schemaId &&
        l.reasoningCap == pl.calibratedVariant.reasoningCap

private fun evaluateRef(
    r: ClauseRef,
    e: ClaimLedgerEntry,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    mode: PrivacyContext,
    session: SessionFacts,
): RefEval {
    val f = refFacts[r.refId] ?: defaultRefFacts(r.refId)
    val sel = if (r.selection != null && r.selection.evidenceVersion == f.evidenceVersion) r.selection else null
    val l = r.local
    val pl = if (l != null) policyOf(policy, l.modelProfile) else null
    val pd = policyOf(policy, policy.deviceProfile)
    val ph = r.physical
    val tr = session.transient["${e.claimId}|${r.refId}"]

    // R1
    if (f.bibStatus == BibStatus.DOI_NOT_FOUND || f.bibStatus == BibStatus.UNRESOLVED_KEY || f.retracted) {
        return RefEval(r.refId, RefState.REF_PROBLEM, "R1", null, false)
    }
    // R2
    if (r.cloud?.verdict == CloudVerdict.CONTRADICTED) {
        return RefEval(r.refId, RefState.CONTRADICTED_CONFIRMED, "R2", null, false)
    }
    // R3
    if (r.cloud?.verdict == CloudVerdict.PARTIAL) {
        return RefEval(r.refId, RefState.PARTIAL_CONFIRMED, "R3", null, false)
    }
    // R4
    if (r.cloud?.verdict == CloudVerdict.SUPPORTED || (ph?.verdict == PhysicalVerdict.SUPPORTED && entailOk(ph))) {
        val src = if (r.cloud?.verdict == CloudVerdict.SUPPORTED) "CLOUD" else "PHYSICAL_SOURCE"
        return RefEval(r.refId, RefState.SUPPORTED_CONFIRMED, "R4", src, false)
    }
    // R5
    if (r.cloud?.verdict == CloudVerdict.NEI) {
        return RefEval(r.refId, RefState.UNVERIFIABLE, "R5", null, false)
    }
    // R6
    if (ph?.verdict == PhysicalVerdict.CONTRADICTS && valuesOk(ph)) {
        val st = if (pd.path == Path.A) RefState.HINT else RefState.ALIGNED_ESCALATING
        return RefEval(r.refId, st, "R6", null, false)
    }
    // R7
    if (sel?.suspicious == true) {
        return RefEval(r.refId, RefState.SOURCE_FLAGGED, "R7", null, false)
    }
    // R8
    if (l?.verdict == LocalVerdict.CONTRADICTS) {
        val st = if (pl!!.path == Path.A) RefState.HINT else RefState.ALIGNED_ESCALATING
        return RefEval(r.refId, st, "R8", null, false)
    }
    // R9
    if ((l?.verdict == LocalVerdict.SUPPORTED && isCalibrated(l, pl) && pl!!.supportVerdicts == Authority.AUTHORITATIVE) ||
        (ph?.verdict == PhysicalVerdict.SUPPORTED && valuesOk(ph) && !entailOk(ph) && pd.supportVerdicts == Authority.AUTHORITATIVE)
    ) {
        return RefEval(r.refId, RefState.SUPPORTED_LOCAL, "R9", null, false)
    }
    // R10
    if (l?.verdict == LocalVerdict.SUPPORTED || (ph?.verdict == PhysicalVerdict.SUPPORTED && valuesOk(ph) && !entailOk(ph))) {
        val st = if (mode.cloudAvailable) RefState.WAITING else RefState.EVIDENCE_FOUND_LOCAL
        return RefEval(r.refId, st, "R10", null, false)
    }
    // R11
    if (e.job.value || e.heldNei.value != null) {
        return RefEval(r.refId, RefState.CHECKING, "R11", null, false)
    }
    // R12
    val r12a = l?.verdict == LocalVerdict.NEI_SILENT_ESCALATE
    val r12b = ph?.verdict == PhysicalVerdict.NEI && valuesOk(ph)
    val r12c = f.bibStatus == BibStatus.UPSTREAM_UNAVAILABLE ||
        f.bibStatus == BibStatus.RATE_LIMITED ||
        f.bibStatus == BibStatus.NOT_INDEXED ||
        f.bibStatus == BibStatus.AMBIGUOUS
    val r12d = f.bibStatus == BibStatus.RESOLVED && (!f.hasEvidence || sel?.candidates == 0)
    val r12e = l == null && (session.localUnavailable || (tr != null && tr.attempts >= 3))
    if (r12a || r12b || r12c || r12d || r12e) {
        val st = when {
            f.bibStatus == BibStatus.AMBIGUOUS -> RefState.UNVERIFIABLE
            mode.cloudAvailable -> RefState.WAITING
            else -> RefState.UNVERIFIABLE
        }
        return RefEval(r.refId, st, "R12", null, r12a)
    }
    // R13
    if (f.bibStatus == BibStatus.PENDING && l == null && r.cloud == null && ph == null) {
        return RefEval(r.refId, RefState.UNCHECKED, "R13", null, false)
    }
    // R14
    return RefEval(r.refId, RefState.UNCHECKED, "R14", null, false)
}

fun stateFamily(state: ClauseState): StateFamily = when (state) {
    ClauseState.WAITING, ClauseState.UNVERIFIABLE, ClauseState.SOURCE_FLAGGED, ClauseState.MIXED_SUPPORT -> "unresolved"
    else -> state.name
}

private fun computeEffectiveTriage(
    entry: ClaimLedgerEntry,
    policy: PolicySnapshot,
): Pair<EffectiveTriage, Boolean> {
    val s1 = entry.stage1
    val pp = if (s1 != null) policyOf(policy, s1.modelProfile) else null
    val b1Auth = s1 != null && pp != null && pp.authority[Task.B1] == Authority.AUTHORITATIVE
    val b2Auth = s1 != null && pp != null && pp.authority[Task.B2] == Authority.AUTHORITATIVE

    val atoms = (if (b1Auth) s1!!.atoms else entry.baseline.atoms).map { Atom(it.start, it.end, it.claimType) }
    val worth = if (b2Auth) s1!!.worth else entry.baseline.worth
    val claimType = if (b2Auth) s1!!.claimType else entry.baseline.claimType
    val uncited = if (b2Auth) s1!!.uncited else entry.baseline.uncited
    return EffectiveTriage(atoms, worth, claimType, uncited) to b2Auth
}

private fun deriveWithoutOverride(
    entry: ClaimLedgerEntry,
    sortedRefs: List<ClauseRef>,
    refEvals: List<RefEval>,
    triage: EffectiveTriage,
    uncitedFromStage1: Boolean,
    refFacts: Map<String, RefFacts>,
    mode: PrivacyContext,
): Pair<ClauseState, Provenance> {
    val n = sortedRefs.size
    // C2
    if (refEvals.any { it.state == RefState.REF_PROBLEM }) return ClauseState.REFERENCE_PROBLEM to Provenance.DETERMINISTIC
    // C3
    if (refEvals.any { it.state == RefState.CONTRADICTED_CONFIRMED }) return ClauseState.CONTRADICTED to Provenance.CLOUD
    // C4
    val hintPair = refEvals.firstOrNull { it.state == RefState.HINT }
    if (hintPair != null) {
        return ClauseState.HINT to (if (hintPair.rule == "R6") Provenance.PHYSICAL_SOURCE else Provenance.ON_DEVICE)
    }
    // C4b
    if (n >= 1 &&
        triage.claimType == ClaimType.METHODOLOGICAL &&
        refEvals.none {
            it.state == RefState.SUPPORTED_CONFIRMED ||
                it.state == RefState.SUPPORTED_LOCAL ||
                it.state == RefState.PARTIAL_CONFIRMED
        } &&
        entry.heldNei.value == null
    ) {
        return ClauseState.NOT_CHECKABLE to Provenance.NONE
    }
    // C5
    if (n == 0 && triage.uncited) {
        return ClauseState.UNCITED_EMPIRICAL to (if (uncitedFromStage1) Provenance.ON_DEVICE else Provenance.DETERMINISTIC)
    }
    // C6
    if (refEvals.any { it.state == RefState.PARTIAL_CONFIRMED }) return ClauseState.PARTLY_SUPPORTED to Provenance.CLOUD
    // C7
    if (n >= 2 &&
        refEvals.any { it.state == RefState.SUPPORTED_CONFIRMED || it.state == RefState.SUPPORTED_LOCAL } &&
        refEvals.any { it.state == RefState.UNVERIFIABLE || (it.state == RefState.ALIGNED_ESCALATING && !mode.cloudAvailable) }
    ) {
        return ClauseState.MIXED_SUPPORT to Provenance.NONE
    }
    // C8
    if (entry.l0Error == L0Error.PARSE_TIMEOUT) return ClauseState.UNVERIFIABLE to Provenance.DETERMINISTIC
    // C9
    if (refEvals.any { it.state == RefState.CHECKING } ||
        (refEvals.any { it.state == RefState.UNCHECKED } && refEvals.any { it.state != RefState.UNCHECKED })
    ) {
        return ClauseState.CHECKING to Provenance.NONE
    }
    // C10
    val waitingPair = refEvals.firstOrNull {
        it.state == RefState.WAITING || (it.state == RefState.ALIGNED_ESCALATING && mode.cloudAvailable)
    }
    if (waitingPair != null) {
        val prov = if (waitingPair.rule == "R10" || (waitingPair.rule == "R12" && waitingPair.r12SubA)) {
            Provenance.ON_DEVICE
        } else {
            Provenance.NONE
        }
        return ClauseState.WAITING to prov
    }
    // C11
    if (refEvals.any { it.state == RefState.SOURCE_FLAGGED }) return ClauseState.SOURCE_FLAGGED to Provenance.NONE
    // C12
    val hasSupp = refEvals.any { it.state == RefState.SUPPORTED_CONFIRMED || it.state == RefState.SUPPORTED_LOCAL }
    val decidingUnv = refEvals.firstOrNull {
        it.state == RefState.UNVERIFIABLE || (it.state == RefState.ALIGNED_ESCALATING && !mode.cloudAvailable)
    }
    if (decidingUnv != null && !hasSupp) {
        val prov = when {
            decidingUnv.rule == "R5" -> Provenance.CLOUD
            decidingUnv.rule == "R10" || (decidingUnv.rule == "R12" && decidingUnv.r12SubA) -> Provenance.ON_DEVICE
            else -> Provenance.NONE
        }
        return ClauseState.UNVERIFIABLE to prov
    }
    // C13
    if (n >= 1 && refEvals.all { it.state == RefState.SUPPORTED_CONFIRMED }) {
        val hasPhysical = refEvals.any { it.r4Source == "PHYSICAL_SOURCE" }
        return ClauseState.SUPPORTED to (if (hasPhysical) Provenance.PHYSICAL_SOURCE else Provenance.CLOUD)
    }
    // C14
    if (n >= 1 && refEvals.all { it.state == RefState.SUPPORTED_CONFIRMED || it.state == RefState.SUPPORTED_LOCAL }) {
        return ClauseState.SUPPORTED_LOCAL to Provenance.ON_DEVICE
    }
    // C14b
    if (n >= 1 &&
        refEvals.all {
            it.state == RefState.SUPPORTED_CONFIRMED ||
                it.state == RefState.SUPPORTED_LOCAL ||
                it.state == RefState.EVIDENCE_FOUND_LOCAL
        } &&
        refEvals.any { it.state == RefState.EVIDENCE_FOUND_LOCAL }
    ) {
        return ClauseState.LOCAL_EVIDENCE to Provenance.ON_DEVICE
    }
    // C15
    if (sortedRefs.any { (refFacts[it.refId] ?: defaultRefFacts(it.refId)).checkMetadata }) {
        return ClauseState.CHECK_METADATA to Provenance.DETERMINISTIC
    }
    // C16
    return ClauseState.UNCHECKED to Provenance.NONE
}

object ToulminReducer : LedgerReducer {
    override fun category(
        state: ClauseState,
        policy: PolicySnapshot,
        mode: PrivacyContext,
    ): MeterCategory? = when (state) {
        ClauseState.SUPPORTED -> MeterCategory.SUPPORTED
        ClauseState.REVIEWED_BY_AUTHOR -> MeterCategory.REVIEWED
        ClauseState.SUPPORTED_LOCAL, ClauseState.LOCAL_EVIDENCE -> MeterCategory.LOCAL
        ClauseState.REFERENCE_PROBLEM, ClauseState.CONTRADICTED -> MeterCategory.PROBLEMS
        ClauseState.HINT, ClauseState.PARTLY_SUPPORTED, ClauseState.CHECK_METADATA -> MeterCategory.TO_REVIEW
        ClauseState.UNCITED_EMPIRICAL -> if (policy.b4CountsAsReview) MeterCategory.TO_REVIEW else MeterCategory.UNCHECKED
        ClauseState.WAITING -> MeterCategory.WAITING
        ClauseState.SOURCE_FLAGGED -> if (mode.mode == PrivacyMode.STANDARD) MeterCategory.WAITING else MeterCategory.UNVERIFIABLE
        ClauseState.UNVERIFIABLE, ClauseState.MIXED_SUPPORT -> MeterCategory.UNVERIFIABLE
        ClauseState.UNCHECKED, ClauseState.CHECKING -> MeterCategory.UNCHECKED
        ClauseState.NOT_CHECKABLE -> null
    }

    override fun derive(
        entry: ClaimLedgerEntry,
        refFacts: Map<String, RefFacts>,
        policy: PolicySnapshot,
        mode: PrivacyContext,
        session: SessionFacts,
    ): DerivedClause {
        val sortedRefs = entry.refs.sortedWith { a, b -> compareCodeUnits(a.refId, b.refId) }
        val (triage, uncitedFromStage1) = computeEffectiveTriage(entry, policy)
        val refEvals = sortedRefs.map { evaluateRef(it, entry, refFacts, policy, mode, session) }
        val refStates = refEvals.map { RefStateEntry(it.refId, it.state) }

        // C0
        if (sortedRefs.isEmpty() && !triage.uncited) {
            val st = ClauseState.NOT_CHECKABLE
            return DerivedClause(entry.claimId, triage, refStates, st, category(st, policy, mode), Provenance.NONE)
        }

        val (withoutState, withoutProv) = deriveWithoutOverride(
            entry,
            sortedRefs,
            refEvals,
            triage,
            uncitedFromStage1,
            refFacts,
            mode,
        )

        // C1
        val ov = entry.override.value
        val refIdsKey = refIdsKeyOf(sortedRefs)
        if (ov != null &&
            ov.normalizedClaimHash == entry.normalizedClaimHash &&
            ov.refIdsKey == refIdsKey &&
            stateFamily(withoutState) == stateFamily(ov.dismissedState)
        ) {
            val st = ClauseState.REVIEWED_BY_AUTHOR
            return DerivedClause(entry.claimId, triage, refStates, st, category(st, policy, mode), Provenance.AUTHOR)
        }

        return DerivedClause(
            claimId = entry.claimId,
            triage = triage,
            refStates = refStates,
            state = withoutState,
            category = category(withoutState, policy, mode),
            provenance = withoutProv,
        )
    }

    override fun meter(
        entries: List<ClaimLedgerEntry>,
        refFacts: Map<String, RefFacts>,
        policy: PolicySnapshot,
        mode: PrivacyContext,
        session: SessionFacts,
    ): CoverageMeter {
        var supported = 0
        var reviewed = 0
        var local = 0
        var problems = 0
        var toReview = 0
        var waiting = 0
        var unverifiable = 0
        var unchecked = 0
        var notCheckable = 0
        var numberMismatches = 0

        val byProv = linkedMapOf(
            Provenance.DETERMINISTIC to 0,
            Provenance.ON_DEVICE to 0,
            Provenance.CLOUD to 0,
            Provenance.PHYSICAL_SOURCE to 0,
            Provenance.AUTHOR to 0,
        )

        for (entry in entries) {
            if (entry.archived) continue
            val derived = derive(entry, refFacts, policy, mode, session)
            val cat = derived.category
            if (cat == null) {
                notCheckable++
                continue
            }
            when (cat) {
                MeterCategory.SUPPORTED -> supported++
                MeterCategory.REVIEWED -> reviewed++
                MeterCategory.LOCAL -> local++
                MeterCategory.PROBLEMS -> problems++
                MeterCategory.TO_REVIEW -> toReview++
                MeterCategory.WAITING -> waiting++
                MeterCategory.UNVERIFIABLE -> unverifiable++
                MeterCategory.UNCHECKED -> unchecked++
            }
            if (entry.b5.inconsistentWith.isNotEmpty() ||
                entry.labNoteMismatch.any { it.flag.value != null }
            ) {
                numberMismatches++
            }
            if (cat != MeterCategory.UNCHECKED && derived.provenance != Provenance.NONE) {
                byProv[derived.provenance] = (byProv[derived.provenance] ?: 0) + 1
            }
        }

        val total = supported + reviewed + local + problems + toReview + waiting + unverifiable + unchecked
        val notYetChecked = local + unchecked
        return CoverageMeter(
            total = total,
            supported = supported,
            reviewed = reviewed,
            local = local,
            problems = problems,
            toReview = toReview,
            waiting = waiting,
            unverifiable = unverifiable,
            unchecked = unchecked,
            notYetChecked = notYetChecked,
            notCheckable = notCheckable,
            numberMismatches = numberMismatches,
            quotaExhausted = mode.quotaExhausted,
            quotaResetAt = mode.quotaResetAt,
            byProvenance = byProv,
        )
    }
}

fun deriveClause(
    entry: ClaimLedgerEntry,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    mode: PrivacyContext,
    session: SessionFacts,
): DerivedClause = ToulminReducer.derive(entry, refFacts, policy, mode, session)

fun computeCoverageMeter(
    entries: List<ClaimLedgerEntry>,
    refFacts: Map<String, RefFacts>,
    policy: PolicySnapshot,
    mode: PrivacyContext,
    session: SessionFacts,
): CoverageMeter = ToulminReducer.meter(entries, refFacts, policy, mode, session)

fun computeCoverageMeter(
    state: LedgerState,
    mode: PrivacyContext,
    session: SessionFacts,
): CoverageMeter = ToulminReducer.meter(state.entries.values.toList(), state.refFacts, state.policy, mode, session)

private fun formatMeterInt(n: Int): String {
    if (n < 10_000) return n.toString()
    val raw = n.toString()
    val chunks = ArrayList<String>()
    var i = raw.length
    while (i > 0) {
        val start = max(0, i - 3)
        chunks.add(raw.substring(start, i))
        i = start
    }
    return chunks.asReversed().joinToString(",")
}

fun formatCoverageHeader(m: CoverageMeter, resetLocalTime: String? = null): String {
    val base = "${formatMeterInt(m.supported)} supported \u00B7 " +
        "${formatMeterInt(m.reviewed)} reviewed \u00B7 " +
        "${formatMeterInt(m.problems)} problems \u00B7 " +
        "${formatMeterInt(m.toReview)} to review \u00B7 " +
        "${formatMeterInt(m.waiting)} waiting \u00B7 " +
        "${formatMeterInt(m.unverifiable)} can't verify \u00B7 " +
        "${formatMeterInt(m.notYetChecked)} not yet checked \u2014 of " +
        "${formatMeterInt(m.total)} claims"
    return if (m.quotaExhausted && resetLocalTime != null) {
        "$base \u00B7 cloud checks resume at $resetLocalTime"
    } else {
        base
    }
}
