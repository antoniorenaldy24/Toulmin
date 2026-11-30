package app.toulmin.data

import app.toulmin.core.Authority
import app.toulmin.core.AuthorOverride
import app.toulmin.core.B5Flags
import app.toulmin.core.B5Index
import app.toulmin.core.B5Tuple
import app.toulmin.core.BUNDLED_SAMPLE_PRIVACY_CONTEXT
import app.toulmin.core.BibStatus
import app.toulmin.core.ClaimLedgerEntry
import app.toulmin.core.ClauseState
import app.toulmin.core.CoverageMeter
import app.toulmin.core.EvidenceSourceKind
import app.toulmin.core.LEDGER_JSON
import app.toulmin.core.LedgerEvent
import app.toulmin.core.MetricClass
import app.toulmin.core.OverrideBasis
import app.toulmin.core.PComparator
import app.toulmin.core.PolicySnapshot
import app.toulmin.core.RefFacts
import app.toulmin.core.SessionFacts
import app.toulmin.core.SourceFormat
import app.toulmin.core.TextRange
import app.toulmin.core.TupleSource
import app.toulmin.core.Versioned
import app.toulmin.core.computeB5InconsistentWith
import app.toulmin.core.computeCoverageMeter
import app.toulmin.core.createInitialLedgerState
import app.toulmin.core.deriveClause
import app.toulmin.core.formatCoverageHeader
import app.toulmin.core.reduceLedger
import app.toulmin.core.recomputeB5Full

data class DocumentLedgerSnapshot(
    val document: LedgerDocumentEntity,
    val entries: List<ClaimLedgerEntry>,
    val refFacts: Map<String, RefFacts>,
    val policy: PolicySnapshot,
    val meter: CoverageMeter,
    val headerSummary: String,
    val runtimeDefaults: RuntimeDefaultsAsset,
)

class OfflineLedgerRepository(
    private val db: ToulminDatabase,
    private val assets: BundledAssetProvider,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val quantDao = db.quantTupleDao()
    private val evidenceDao = db.evidenceDao()
    private val refDao = db.refFactDao()
    private val ledgerDao = db.ledgerDao()

    suspend fun ensureSeeded(): DocumentLedgerSnapshot {
        val count = ledgerDao.countDocuments()
        if (count == 0) {
            seedBundledSampleInternal()
        }
        val docs = ledgerDao.getAllDocuments()
        val targetDoc = docs.firstOrNull { it.isBundledSample } ?: docs.first()
        return loadDocumentSnapshot(targetDoc.docId)
    }

    suspend fun deleteLocalDataAndReseed(): DocumentLedgerSnapshot {
        db.clearAllLocalTables()
        seedBundledSampleInternal()
        val docs = ledgerDao.getAllDocuments()
        val sampleDoc = docs.first { it.isBundledSample }
        return loadDocumentSnapshot(sampleDoc.docId)
    }

    private suspend fun seedBundledSampleInternal() {
        val nowMs = clockMs()
        val config = BundledAssetsLoader.loadRuntimeConfig(assets)
        val (bundle, tex, bib) = BundledAssetsLoader.loadSampleBundle(assets)

        val allEvidenceEntities = ArrayList<EvidenceUnitEntity>()
        val seededRefs = LinkedHashMap<String, RefFactEntity>()

        for (ref in bundle.references) {
            val sectionsByKind = ref.chunks.groupBy { EvidenceSourceKind.fromWireName(it.sourceKind.uppercase()) }
            val chunkIds = ArrayList<String>()
            for ((kind, kindChunks) in sectionsByKind) {
                val (evVerPart, entities) = OfflineIngestionService.buildEvidenceEntities(
                    refId = ref.refId,
                    sourceKind = kind,
                    rawSectionTexts = kindChunks.map { it.section to it.text },
                    isBundled = true,
                    nowMs = nowMs,
                )
                if (evVerPart.isNotEmpty()) {
                    entities.forEach { chunkIds.add(it.chunkId) }
                }
                allEvidenceEntities.addAll(entities)
            }
            val evVersion = app.toulmin.core.computeEvidenceVersion(chunkIds)
            val updatedEvidenceEntities = allEvidenceEntities.map {
                if (it.refId == ref.refId) it.copy(evidenceVersion = evVersion) else it
            }
            allEvidenceEntities.clear()
            allEvidenceEntities.addAll(updatedEvidenceEntities)

            seededRefs[ref.refId] = RefFactEntity(
                refId = ref.refId,
                docId = bundle.docId,
                citationKey = ref.citationKey,
                doi = ref.doi,
                title = ref.title,
                authorsJson = LEDGER_JSON.encodeToString(ref.authors),
                year = ref.year,
                bibStatus = ref.bibStatus,
                retracted = ref.retracted || ref.refId in bundle.retractedRefIds,
                checkMetadata = ref.checkMetadata,
                evidenceVersion = evVersion,
                hasEvidence = chunkIds.isNotEmpty(),
                licence = ref.licence,
                updatedSeq = 1L,
                lastUsedAt = nowMs,
            )
        }

        val ingested = OfflineIngestionService.ingestDocumentOffline(
            docId = bundle.docId,
            title = bundle.title,
            sourceText = tex,
            bibText = bib,
            format = SourceFormat.fromWireName(bundle.format),
            documentKind = "single_file",
            isBundledSample = true,
            routingTableVersion = config.routingPolicy.effectiveTable.version,
            nowMs = nowMs,
            knownRefSeed = seededRefs,
        )

        val authority = config.routingPolicy.policy.profiles[config.runtimeDefaults.device_profile_default]
            ?.authority?.get(app.toulmin.core.Task.B5) ?: Authority.ADVISORY
        val entryEntities = buildReducedEntryEntities(
            ingested = ingested,
            policy = config.routingPolicy.policy,
            b5Authority = authority,
            retractedRefIds = bundle.retractedRefIds,
            nowMs = nowMs,
        )

        db.withWriteTransaction {
            ledgerDao.upsertDocument(ingested.document)
            refDao.upsertAll(ingested.refFacts)
            if (allEvidenceEntities.isNotEmpty()) {
                evidenceDao.upsertAll(allEvidenceEntities)
            }
            if (ingested.b5Tuples.isNotEmpty()) {
                quantDao.upsertAll(ingested.b5Tuples)
            }
            if (ingested.b5Checks.isNotEmpty()) {
                quantDao.upsertChecks(ingested.b5Checks)
            }
            ledgerDao.upsertEntries(entryEntities)
        }
    }

    suspend fun importLocalSingleFileDocument(
        docId: String,
        title: String,
        sourceText: String,
        bibText: String,
        format: SourceFormat,
    ): DocumentLedgerSnapshot {
        val nowMs = clockMs()
        val config = BundledAssetsLoader.loadRuntimeConfig(assets)
        val ingested = OfflineIngestionService.ingestDocumentOffline(
            docId = docId,
            title = title,
            sourceText = sourceText,
            bibText = bibText,
            format = format,
            documentKind = "single_file",
            isBundledSample = false,
            routingTableVersion = config.routingPolicy.effectiveTable.version,
            nowMs = nowMs,
        )

        val authority = config.routingPolicy.policy.profiles[config.runtimeDefaults.device_profile_default]
            ?.authority?.get(app.toulmin.core.Task.B5) ?: Authority.ADVISORY
        val entryEntities = buildReducedEntryEntities(
            ingested = ingested,
            policy = config.routingPolicy.policy,
            b5Authority = authority,
            retractedRefIds = emptyList(),
            nowMs = nowMs,
        )

        db.withWriteTransaction {
            quantDao.deleteForDoc(docId)
            quantDao.deleteOrphanChecks()
            refDao.deleteForDoc(docId)
            ledgerDao.deleteEntriesForDoc(docId)
            ledgerDao.upsertDocument(ingested.document)
            if (ingested.refFacts.isNotEmpty()) refDao.upsertAll(ingested.refFacts)
            if (ingested.b5Tuples.isNotEmpty()) quantDao.upsertAll(ingested.b5Tuples)
            if (ingested.b5Checks.isNotEmpty()) quantDao.upsertChecks(ingested.b5Checks)
            ledgerDao.upsertEntries(entryEntities)
        }
        return loadDocumentSnapshot(docId)
    }

    private fun buildReducedEntryEntities(
        ingested: OfflineIngestionResult,
        policy: PolicySnapshot,
        b5Authority: Authority,
        retractedRefIds: List<String>,
        nowMs: Long,
    ): List<LedgerEntryEntity> {
        val b5Full = recomputeB5Full(ingested.rawB5Tuples)
        val events = ArrayList<LedgerEvent>()
        ingested.refFacts.forEach { rf ->
            events.add(
                LedgerEvent.BibResolved(
                    refId = rf.refId,
                    bibStatus = BibStatus.entries.first { it.wireName == rf.bibStatus },
                    retracted = rf.retracted,
                    checkMetadata = rf.checkMetadata,
                    seq = rf.updatedSeq,
                ),
            )
            events.add(
                LedgerEvent.EvidenceChanged(
                    refId = rf.refId,
                    evidenceVersion = rf.evidenceVersion,
                    hasEvidence = rf.hasEvidence,
                    seq = rf.updatedSeq,
                ),
            )
        }
        if (retractedRefIds.isNotEmpty()) {
            events.add(LedgerEvent.RetractionSnapshot(retractedRefIds))
        }
        ingested.entries.forEach { entry ->
            val b5Flagged = computeB5InconsistentWith(b5Full.index, entry.claimId, b5Authority)
            events.add(LedgerEvent.ClauseCreated(entry.copy(b5 = B5Flags(b5Flagged))))
        }
        val state = reduceLedger(events, createInitialLedgerState(policy))
        return state.entries.values.map { e ->
            LedgerEntryEntity(
                claimId = e.claimId,
                docId = e.docId,
                occurrenceIndex = e.occurrenceIndex,
                clauseIndex = e.clauseIndex,
                normalizedClaimHash = e.normalizedClaimHash,
                entryJson = LEDGER_JSON.encodeToString(e),
                updatedAt = nowMs,
            )
        }
    }

    suspend fun searchEvidenceFts(refId: String?, query: String): List<EvidenceUnitEntity> {
        val sanitizedQuery = sanitizeFts4PrefixQuery(query)
        if (sanitizedQuery.isEmpty()) return emptyList()
        return if (refId != null) {
            evidenceDao.searchForRef(refId, sanitizedQuery)
        } else {
            evidenceDao.searchAll(sanitizedQuery)
        }
    }

    companion object {
        private val FTS4_RESERVED_OPERATORS = setOf("AND", "OR", "NOT", "NEAR")
        private val FTS4_SAFE_TOKEN_REGEX = Regex("""[\p{L}\p{N}_]+""")

        /**
         * Sanitizes arbitrary user queries into safe SQLite FTS4 prefix expressions so hyphens,
         * `%`, quotes, parentheses, and bare boolean keywords cannot trigger malformed `MATCH` syntax.
         */
        fun sanitizeFts4PrefixQuery(rawQuery: String): String {
            val tokens = FTS4_SAFE_TOKEN_REGEX.findAll(rawQuery)
                .map { it.value }
                .filter { it.isNotEmpty() && !FTS4_RESERVED_OPERATORS.contains(it) }
                .distinct()
                .take(12)
                .toList()
            return tokens.joinToString(" ") { "$it*" }
        }
    }

    suspend fun loadDocumentSnapshot(docId: String): DocumentLedgerSnapshot {
        val config = BundledAssetsLoader.loadRuntimeConfig(assets)
        val doc = ledgerDao.getDocument(docId) ?: error("Unknown docId=$docId")
        val rawEntries = ledgerDao.getEntriesForDoc(docId).map {
            LEDGER_JSON.decodeFromString(ClaimLedgerEntry.serializer(), it.entryJson)
        }
        val refFactsList = refDao.getForDoc(docId)
        val refFactsMap = refFactsList.associate { rf ->
            rf.refId to RefFacts(
                refId = rf.refId,
                bibStatus = BibStatus.entries.first { it.wireName == rf.bibStatus },
                retracted = rf.retracted,
                checkMetadata = rf.checkMetadata,
                evidenceVersion = rf.evidenceVersion,
                hasEvidence = rf.hasEvidence,
                updatedSeq = rf.updatedSeq,
            )
        }

        val mode = BUNDLED_SAMPLE_PRIVACY_CONTEXT
        val session = SessionFacts(localUnavailable = false, transient = emptyMap())
        val m = computeCoverageMeter(rawEntries, refFactsMap, config.routingPolicy.policy, mode, session)
        val header = formatCoverageHeader(m)
        return DocumentLedgerSnapshot(
            document = doc,
            entries = rawEntries,
            refFacts = refFactsMap,
            policy = config.routingPolicy.policy,
            meter = m,
            headerSummary = header,
            runtimeDefaults = config.runtimeDefaults,
        )
    }
}
