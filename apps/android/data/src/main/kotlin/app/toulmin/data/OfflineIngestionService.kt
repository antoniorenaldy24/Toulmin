package app.toulmin.data

import app.toulmin.core.Atom
import app.toulmin.core.B5Flags
import app.toulmin.core.B5Tuple
import app.toulmin.core.BaselineTriage
import app.toulmin.core.BaselineTriageInput
import app.toulmin.core.BibItemRef
import app.toulmin.core.BibStatus
import app.toulmin.core.ClaimLedgerEntry
import app.toulmin.core.ClaimNormOptions
import app.toulmin.core.ClauseRef
import app.toulmin.core.EvidenceSourceKind
import app.toulmin.core.LEDGER_JSON
import app.toulmin.core.MarkerKind
import app.toulmin.core.MarkerResolutionStatus
import app.toulmin.core.ResolveCitationsOptions
import app.toulmin.core.SourceFormat
import app.toulmin.core.TextRange
import app.toulmin.core.Versioned
import app.toulmin.core.applyB5IncrementalUpdate
import app.toulmin.core.baselineTriage
import app.toulmin.core.chunkAbstract
import app.toulmin.core.compareCodeUnits
import app.toulmin.core.computeClaimId
import app.toulmin.core.computeEvidenceVersion
import app.toulmin.core.createB5Index
import app.toulmin.core.extractDocumentTablesB5Tuples
import app.toulmin.core.extractLatexBibStyle
import app.toulmin.core.extractMarkdownNumberedReferences
import app.toulmin.core.extractProseB5Tuples
import app.toulmin.core.ingest.IngestedBibRecord
import app.toulmin.core.ingest.assignDeterministicRefId
import app.toulmin.core.ingest.parseBibTex
import app.toulmin.core.ingest.toBibliographyEntries
import app.toulmin.core.norm
import app.toulmin.core.normalizedClaimHash
import app.toulmin.core.partitionClauses
import app.toulmin.core.resolveCitationMarkers
import app.toulmin.core.sanitizeText
import app.toulmin.core.segmentDocument
import app.toulmin.core.sha256hex

data class OfflineIngestionResult(
    val document: LedgerDocumentEntity,
    val entries: List<ClaimLedgerEntry>,
    val refFacts: List<RefFactEntity>,
    val b5Tuples: List<QuantTupleEntity>,
    val b5Checks: List<B5CheckEntity>,
    val rawB5Tuples: List<B5Tuple>,
    val sentenceCount: Int,
)

/**
 * Pure offline Tier A + Tier B ingestion pipeline for single-file `.md`/`.tex` + `.bib`
 * per `03` §5.2, `06` §3.2 (`UPSTREAM_UNAVAILABLE` for unknown refs when offline), and `03` §4.1–§4.4.
 */
object OfflineIngestionService {
    fun ingestDocumentOffline(
        docId: String,
        title: String,
        sourceText: String,
        bibText: String,
        format: SourceFormat,
        documentKind: String = "single_file",
        isBundledSample: Boolean = false,
        routingTableVersion: String = "bundled",
        nowMs: Long,
        knownRefSeed: Map<String, RefFactEntity> = emptyMap(),
    ): OfflineIngestionResult {
        val bibParsed = parseBibTex(bibText)
        val bibByRefId: Map<String, IngestedBibRecord> = bibParsed.records.associateBy { it.refId }
        val bibByKey: Map<String, IngestedBibRecord> = bibParsed.records.associateBy { it.key }
        val bibliographyEntries = toBibliographyEntries(bibParsed.records)

        val seg = segmentDocument(sourceText, format)
        val bibStyle = if (format == SourceFormat.LATEX) extractLatexBibStyle(sourceText) else null
        val bibItems = seg.preMaskResult.bibItems.map { BibItemRef(it.key, it.label) }
        val mdRefs = if (format == SourceFormat.MD) {
            extractMarkdownNumberedReferences(sourceText, seg.preMaskResult)
        } else {
            null
        }
        val resolveOptions = ResolveCitationsOptions(
            entries = bibliographyEntries,
            bibItems = bibItems.takeIf { it.isNotEmpty() },
            markdownNumberedRefs = mdRefs?.takeIf { it.isNotEmpty() },
            bibStyle = bibStyle,
        )

        val seedByRefId = LinkedHashMap<String, RefFactEntity>(knownRefSeed.size)
        val seedByKey = LinkedHashMap<String, RefFactEntity>(knownRefSeed.size)
        for ((k, rf) in knownRefSeed) {
            seedByRefId[rf.refId] = rf
            seedByRefId.putIfAbsent(k, rf)
            if (rf.citationKey.isNotEmpty()) {
                seedByKey[rf.citationKey] = rf
            }
        }

        fun lookupSeed(refId: String, keyHint: String? = null): RefFactEntity? =
            seedByRefId[refId] ?: keyHint?.let { seedByKey[it] ?: seedByRefId[it] }

        val entries = ArrayList<ClaimLedgerEntry>()
        val proseB5 = ArrayList<B5Tuple>()
        val usedRefIds = LinkedHashSet<String>()
        val refIdToKeyHint = LinkedHashMap<String, String>()

        for (sent in seg.sentences) {
            val sentNormMap = norm(sent.rawText).map
            val clauses = partitionClauses(sent.maskedText, sent.markers)
            for (clause in clauses) {
                val claimId = computeClaimId(docId, sent.sentenceHash, sent.occurrenceIndex, clause.clauseIndex)
                val normHash = normalizedClaimHash(clause.claimText, ClaimNormOptions(format = format))

                val resolution = resolveCitationMarkers(clause.markers, resolveOptions)
                val possibleSpans = resolution.possibleCitations.map { it.range }

                val citationKeys = ArrayList<String>()
                val clauseRefIds = ArrayList<String>()

                for (rm in resolution.resolvedMarkers) {
                    val m = rm.marker
                    val isResolved = rm.status == MarkerResolutionStatus.RESOLVED && rm.refIds.isNotEmpty()
                    if (m.kind == MarkerKind.EXPLICIT) {
                        for (k in m.keys) {
                            if (!citationKeys.contains(k)) citationKeys.add(k)
                        }
                    }
                    for (id in rm.refIds) {
                        if (!clauseRefIds.contains(id)) clauseRefIds.add(id)
                        val keyHint = bibByRefId[id]?.key ?: seedByRefId[id]?.citationKey ?: m.keys.firstOrNull()
                        if (keyHint != null) {
                            refIdToKeyHint.putIfAbsent(id, keyHint)
                            if (isResolved && !citationKeys.contains(keyHint)) {
                                citationKeys.add(keyHint)
                            }
                        }
                    }
                    if (rm.status == MarkerResolutionStatus.UNRESOLVED_KEY) {
                        for (uk in rm.unresolvedKeys) {
                            val seededDirect = seedByKey[uk] ?: seedByRefId[uk]
                            val unresolvedRefId = seededDirect?.refId ?: assignDeterministicRefId(key = uk)
                            if (!clauseRefIds.contains(unresolvedRefId)) clauseRefIds.add(unresolvedRefId)
                            refIdToKeyHint.putIfAbsent(unresolvedRefId, uk)
                        }
                    }
                }

                usedRefIds.addAll(clauseRefIds)

                val hasResolvedCit = resolution.resolvedMarkers.any {
                    it.status == MarkerResolutionStatus.RESOLVED && it.refIds.isNotEmpty()
                }

                // `clause.claimText` already has citation markers and reporting frames stripped by `partitionClauses`,
                // so pass `emptyList()` instead of sentence-relative marker spans (`03` §3.4).
                val triage = baselineTriage(
                    BaselineTriageInput(
                        clauseText = clause.claimText,
                        section = sent.section.wireName,
                        hasResolvedCitation = hasResolvedCit,
                        citationSpans = emptyList(),
                        format = format,
                    ),
                )

                val rawClauseStart = sent.start + (sentNormMap.getOrNull(clause.span.start) ?: clause.span.start.coerceAtMost(sent.rawText.length))
                val rawClauseEnd = sent.start + (sentNormMap.getOrNull(clause.span.end) ?: clause.span.end.coerceAtMost(sent.rawText.length))

                val entry = ClaimLedgerEntry(
                    claimId = claimId,
                    docId = docId,
                    sentenceHash = sent.sentenceHash,
                    occurrenceIndex = sent.occurrenceIndex,
                    clauseIndex = clause.clauseIndex,
                    section = sent.section.wireName,
                    subsection = sent.subsection,
                    span = TextRange(rawClauseStart, rawClauseEnd),
                    claimText = clause.claimText,
                    normalizedClaimHash = normHash,
                    baseline = BaselineTriage(
                        atoms = triage.atoms.map { Atom(it.start, it.end, it.claimType) },
                        worth = triage.worth,
                        claimType = triage.claimType,
                        uncited = triage.uncited,
                    ),
                    stage1 = null,
                    citationKeys = citationKeys,
                    possibleCitations = possibleSpans,
                    refs = clauseRefIds
                        .sortedWith(::compareCodeUnits)
                        .map { refId -> ClauseRef(refId, null, null, null, null) },
                    heldNei = Versioned(null, 0L),
                    job = Versioned(false, 0L),
                    l0Error = null,
                    b5 = B5Flags(),
                    labNoteMismatch = emptyList(),
                    suggestedRefIds = emptyList(),
                    override = Versioned(null, 0L),
                    archived = false,
                    updatedAt = nowMs,
                )
                entries.add(entry)

                proseB5.addAll(
                    extractProseB5Tuples(
                        app.toulmin.core.ExtractProseB5Input(
                            docId = docId,
                            claimId = claimId,
                            text = clause.claimText,
                            section = sent.section.wireName,
                            sentenceHash = sent.sentenceHash,
                            occurrence = sent.occurrenceIndex,
                            format = format,
                        ),
                    ),
                )
            }
        }

        val tableB5 = extractDocumentTablesB5Tuples(sourceText, format, docId)
        val allB5 = proseB5 + tableB5
        val b5Result = applyB5IncrementalUpdate(createB5Index(), app.toulmin.core.B5MutationBatch(upsert = allB5))

        val refEntities = ArrayList<RefFactEntity>()
        val allRefIds = LinkedHashSet<String>().apply {
            addAll(usedRefIds)
            bibParsed.records.forEach { add(it.refId) }
        }
        val emptyEv = computeEvidenceVersion(emptyList())
        for (refId in allRefIds) {
            val bib = bibByRefId[refId]
            val keyHint = refIdToKeyHint[refId] ?: bib?.key
            val seeded = lookupSeed(refId, keyHint)
            if (seeded != null) {
                refEntities.add(
                    seeded.copy(
                        refId = refId,
                        docId = docId,
                        citationKey = keyHint ?: seeded.citationKey,
                        lastUsedAt = nowMs,
                    ),
                )
            } else {
                val citKey = bib?.key ?: keyHint ?: refId.removePrefix("key:")
                val resolvedBib = bib ?: bibByKey[citKey]
                val bibStatus = if (resolvedBib == null) {
                    BibStatus.UNRESOLVED_KEY.wireName
                } else {
                    // Offline import cannot reach Crossref/OpenAlex (`06` §3.2)
                    BibStatus.UPSTREAM_UNAVAILABLE.wireName
                }
                val authorNames = resolvedBib?.authors?.map { au ->
                    when {
                        !au.literal.isNullOrEmpty() -> au.literal!!
                        !au.given.isNullOrEmpty() -> "${au.family}, ${au.given}"
                        else -> au.family
                    }
                } ?: emptyList()
                refEntities.add(
                    RefFactEntity(
                        refId = refId,
                        docId = docId,
                        citationKey = citKey,
                        doi = resolvedBib?.doi,
                        title = resolvedBib?.title ?: "",
                        authorsJson = LEDGER_JSON.encodeToString(authorNames),
                        year = resolvedBib?.year?.toIntOrNull(),
                        bibStatus = bibStatus,
                        retracted = false,
                        checkMetadata = false,
                        evidenceVersion = emptyEv,
                        hasEvidence = false,
                        licence = null,
                        updatedSeq = 1L,
                        lastUsedAt = nowMs,
                    ),
                )
            }
        }

        val b5Entities = allB5.map { t ->
            QuantTupleEntity(
                tupleId = t.tupleId,
                docId = t.docId,
                claimId = t.claimId,
                sentenceHash = t.sentenceHash,
                occurrence = t.occurrence,
                section = t.section,
                metricClass = t.metricClass.wireName,
                keyLemmas = t.keyLemmas.joinToString(" "),
                valueRaw = t.valueRaw,
                unitRaw = t.unitRaw,
                valueNorm = t.valueNorm,
                valueLo = t.valueLo,
                valueHi = t.valueHi,
                sigDigits = t.sigDigits,
                pComparator = t.pComparator?.wireName,
                unitCanon = t.unitCanon,
                source = t.source.wireName,
                spanStart = t.span.start,
                spanEnd = t.span.end,
                windowText = t.windowText,
                updatedAt = nowMs,
            )
        }

        val b5CheckEntities = b5Result.index.checks.values.map { chk ->
            B5CheckEntity(
                pairKey = chk.pairKey,
                tupleA = chk.tupleA,
                tupleB = chk.tupleB,
                verdict = chk.verdict.name,
                provenance = chk.provenance.name,
                checkedAt = chk.checkedAt ?: nowMs,
            )
        }

        val docEntity = LedgerDocumentEntity(
            docId = docId,
            title = title,
            sourceFormat = format.wireName,
            documentKind = documentKind,
            isBundledSample = isBundledSample,
            sourceText = sourceText,
            bibText = bibText,
            routingTableVersion = routingTableVersion,
            createdAt = nowMs,
            updatedAt = nowMs,
        )

        return OfflineIngestionResult(
            document = docEntity,
            entries = entries,
            refFacts = refEntities,
            b5Tuples = b5Entities,
            b5Checks = b5CheckEntities,
            rawB5Tuples = allB5,
            sentenceCount = seg.sentences.size,
        )
    }

    fun buildEvidenceEntities(
        refId: String,
        sourceKind: EvidenceSourceKind,
        rawSectionTexts: List<Pair<String, String>>,
        isBundled: Boolean,
        nowMs: Long,
    ): Pair<String, List<EvidenceUnitEntity>> {
        val units = if (sourceKind == EvidenceSourceKind.ABSTRACT) {
            chunkAbstract(refId, rawSectionTexts.joinToString("\n\n") { it.second })
        } else {
            val out = ArrayList<app.toulmin.core.EvidenceUnit>()
            rawSectionTexts.forEachIndexed { idx, (section, text) ->
                val rawChunkId = app.toulmin.core.computeChunkId(refId, sourceKind, section, idx, sha256hex(text))
                out.add(app.toulmin.core.EvidenceUnit(rawChunkId, sourceKind, section, text, idx))
            }
            out
        }
        val chunkIds = ArrayList<String>(units.size)
        val entities = units.map { u ->
            val san = sanitizeText(u.text)
            chunkIds.add(u.chunkId)
            EvidenceUnitEntity(
                chunkId = u.chunkId,
                refId = refId,
                sourceKind = u.sourceKind.wireName,
                section = u.section,
                ordinal = u.ordinal,
                rawText = u.text,
                sanitizedText = san.text,
                flaggedInjection = san.blocked,
                patternIds = san.reasons.joinToString(","),
                evidenceVersion = "",
                byteSize = u.text.encodeToByteArray().size.toLong(),
                isBundled = isBundled,
                lastUsedAt = nowMs,
            )
        }
        val evVer = computeEvidenceVersion(chunkIds)
        return evVer to entities.map { it.copy(evidenceVersion = evVer) }
    }
}
