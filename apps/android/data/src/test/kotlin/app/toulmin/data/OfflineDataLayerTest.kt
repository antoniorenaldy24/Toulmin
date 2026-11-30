package app.toulmin.data

import androidx.room.Room
import app.toulmin.core.Authority
import app.toulmin.core.B5Verdict
import app.toulmin.core.BUNDLED_SAMPLE_PRIVACY_CONTEXT
import app.toulmin.core.BibStatus
import app.toulmin.core.EvidenceSourceKind
import app.toulmin.core.Path
import app.toulmin.core.SourceFormat
import app.toulmin.core.classifyB5Baseline
import app.toulmin.core.computeB5InconsistentWith
import app.toulmin.core.computeCoverageMeter
import app.toulmin.core.formatCoverageHeader
import app.toulmin.core.recomputeB5Full
import app.toulmin.core.sha256hexBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Paths

class OfflineDataLayerTest {
    private fun repoRoot(): java.nio.file.Path {
        var cur: java.nio.file.Path? = Paths.get("").toAbsolutePath().normalize()
        while (cur != null) {
            if (Files.isDirectory(cur.resolve("packages")) && Files.isDirectory(cur.resolve("apps"))) {
                return cur
            }
            cur = cur.parent
        }
        error("Unable to resolve repo root")
    }

    private fun testAssetProvider(): BundledAssetProvider {
        val root = repoRoot()
        val appAssetsDir = root.resolve("apps/android/app/src/bundledSample/assets")
        val copyDir = root.resolve("packages/copy")
        val copyNames = listOf("en.json", "tokens.json", "glyphs.json")
        val copyManifestJson = buildString {
            append("{\"files\":{")
            append(
                copyNames.joinToString(",") { name ->
                    val sha = sha256hexBytes(Files.readAllBytes(copyDir.resolve(name)))
                    "\"$name\":\"$sha\""
                },
            )
            append("}}")
        }

        return BundledAssetProvider { assetPath ->
            when {
                assetPath == BundledAssetsLoader.COPY_MANIFEST_PATH -> copyManifestJson.encodeToByteArray()
                assetPath.startsWith("copy/") -> Files.readAllBytes(copyDir.resolve(assetPath.removePrefix("copy/")))
                else -> Files.readAllBytes(appAssetsDir.resolve(assetPath))
            }
        }
    }

    private fun testAndroidContextDouble(): android.content.Context {
        return object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getPackageName(): String = "app.toulmin.test"
        }
    }

    private fun createInMemoryRoomDb(): Pair<ToulminDatabase, JvmSqliteDriver> {
        val driver = JvmSqliteDriver()
        val db = Room.inMemoryDatabaseBuilder<ToulminDatabase>(context = testAndroidContextDouble())
            .setDriver(driver)
            .setQueryCoroutineContext(Dispatchers.IO)
            .allowMainThreadQueries()
            .build()
        return db to driver
    }

    @Test
    fun `bundled routing_table runtime_defaults and copy manifest verify cleanly and resolve conservative offline policy`() {
        val config = BundledAssetsLoader.loadRuntimeConfig(testAssetProvider())
        val d = config.runtimeDefaults
        assertEquals("gemini-3.8-flash", d.cloud_model)
        assertEquals("p2.1", d.prompt_version)
        assertEquals(40, d.reasoning_word_cap)
        assertFalse(d.kill_switch_cloud)
        assertEquals("p2", d.probe_set_version)
        assertEquals(0.8, d.min_probe_agreement)
        assertEquals(2, d.l2_max_inflight)
        assertEquals(0.25, d.bm25_min_cov)
        assertEquals(30_000L, d.l1_deadline_ms["android"])
        assertEquals("ON_SETTLE", d.l1_slot_release)
        assertEquals(120_000L, d.l1_settle_ceiling_ms)
        assertTrue(d.b4_counts_in_review)
        assertEquals(20, d.sample_pool_global)
        assertFalse(d.o2_grid_enabled)
        assertTrue(d.audit_enabled_web)
        assertFalse(d.show_local_supports_default)
        assertEquals(50, d.android_output_caps["TriageFlatV1"])
        assertEquals(212, d.android_output_caps["VerdictFlatV1"])
        assertEquals(145, d.android_output_caps["B5CheckV1_text_json"])
        assertEquals(71, d.android_output_caps["O2PhysicalExtractFlatV1"])

        assertTrue(config.routingPolicy.accepted, "routing issues=${config.routingPolicy.issues}")
        assertEquals("bundled", config.routingPolicy.effectiveTable.version)
        assertEquals(d.b4_counts_in_review, config.routingPolicy.policy.b4CountsAsReview)
        val profile = config.routingPolicy.policy.profiles[d.device_profile_default]!!
        assertEquals(Path.B, profile.path)
        assertEquals(Authority.ADVISORY, profile.supportVerdicts)
    }

    @Test
    fun `sample manuscript ingestion satisfies canonical refs, unresolved triage, clean paragraph, O1-O3, and B5 pairing`() {
        val (bundle, tex, bib) = BundledAssetsLoader.loadSampleBundle(testAssetProvider())
        val refSeed = bundle.references.associate { ref ->
            val evVer = app.toulmin.core.computeEvidenceVersion(listOf("seed-${ref.refId}"))
            ref.refId to RefFactEntity(
                refId = ref.refId,
                docId = bundle.docId,
                citationKey = ref.citationKey,
                doi = ref.doi,
                title = ref.title,
                authorsJson = "[]",
                year = ref.year,
                bibStatus = ref.bibStatus,
                retracted = ref.retracted || ref.refId in bundle.retractedRefIds,
                checkMetadata = ref.checkMetadata,
                evidenceVersion = evVer,
                hasEvidence = ref.chunks.isNotEmpty(),
                licence = ref.licence,
                updatedSeq = 1L,
                lastUsedAt = 10_000L,
            )
        }

        val ingested = OfflineIngestionService.ingestDocumentOffline(
            docId = bundle.docId,
            title = bundle.title,
            sourceText = tex,
            bibText = bib,
            format = SourceFormat.LATEX,
            isBundledSample = true,
            nowMs = 10_000L,
            knownRefSeed = refSeed,
        )

        val entries = ingested.entries
        assertTrue(entries.size >= 11, "Expected >=11 claims in sample manuscript, got ${entries.size}")
        val missingKeyEntry = entries.firstOrNull { "smith2020missing" in it.citationKeys }
        assertNotNull(missingKeyEntry, "Missing smith2020missing citation")
        assertEquals(listOf("key:smith2020missing"), missingKeyEntry!!.refs.map { it.refId })
        assertTrue(entries.any { it.baseline.uncited && it.claimText.contains("42 percent") }, "Missing uncited empirical claim")
        assertTrue(entries.any { it.claimText.contains("37 percent") }, "Missing 37% vs 23% claim")
        assertTrue(entries.any { it.claimText.contains("increase") }, "Missing increase vs decrease claim")
        assertTrue(entries.any { it.claimText.contains("15 mg") }, "Missing O1 full-text claim")
        assertTrue(entries.any { it.claimText.contains("mean arterial pressure") }, "Missing O2 printed-table claim")
        assertTrue(entries.any { it.claimText.contains("Bench titration") }, "Missing O3 lab-note claim")

        val rfMap = ingested.refFacts.associate { rf ->
            rf.refId to app.toulmin.core.RefFacts(
                refId = rf.refId,
                bibStatus = BibStatus.entries.first { it.wireName == rf.bibStatus },
                retracted = rf.retracted,
                checkMetadata = rf.checkMetadata,
                evidenceVersion = rf.evidenceVersion,
                hasEvidence = rf.hasEvidence,
                updatedSeq = rf.updatedSeq,
            )
        }
        assertEquals(BibStatus.DOI_NOT_FOUND, rfMap["doi:10.5555/toulmin-sample-nonexistent-0001"]?.bibStatus)
        assertTrue(rfMap["doi:10.1186/s12916-022-09999-z"]?.retracted == true)
        assertEquals(BibStatus.UNRESOLVED_KEY, rfMap["key:smith2020missing"]?.bibStatus)

        val config = BundledAssetsLoader.loadRuntimeConfig(testAssetProvider())
        val b5Authority = config.routingPolicy.policy.profiles[config.runtimeDefaults.device_profile_default]
            ?.authority?.get(app.toulmin.core.Task.B5) ?: Authority.ADVISORY
        assertEquals(Authority.ADVISORY, b5Authority)

        val b5 = recomputeB5Full(ingested.rawB5Tuples)
        val entriesWithB5 = entries.map { e ->
            e.copy(b5 = app.toulmin.core.B5Flags(computeB5InconsistentWith(b5.index, e.claimId, b5Authority)))
        }
        val claim48 = entriesWithB5.first { it.claimText.contains("48 participants") }
        val claim46 = entriesWithB5.first { it.claimText.contains("46 participants") }
        assertEquals("abstract", claim48.section)
        assertEquals("results", claim46.section)
        assertTrue(claim46.claimId in claim48.b5.inconsistentWith, "Expected B5 badge link 48 -> 46 under advisory")
        assertTrue(claim48.claimId in claim46.b5.inconsistentWith, "Expected B5 badge link 46 -> 48 under advisory")

        val has48vs46 = b5.keptPairs.any { pair ->
            val a = b5.index.tuples.getValue(pair.tupleA)
            val c = b5.index.tuples.getValue(pair.tupleB)
            setOf(a.valueNorm, c.valueNorm) == setOf(48.0, 46.0) &&
                classifyB5Baseline(a, c) == B5Verdict.INCONSISTENT
        }
        assertTrue(has48vs46, "Expected 48 vs 46 INCONSISTENT baseline pair in keptPairs=${b5.keptPairs}")

        val meter = computeCoverageMeter(
            entriesWithB5,
            rfMap,
            config.routingPolicy.policy,
            BUNDLED_SAMPLE_PRIVACY_CONTEXT,
            app.toulmin.core.SessionFacts(false, emptyMap()),
        )
        assertTrue(meter.problems >= 3, "Expected at least 3 reference problem claims")
        assertTrue(meter.toReview >= 1, "Expected at least 1 uncited empirical claim in to_review")
        assertTrue(meter.numberMismatches >= 2, "Expected >=2 B5 numberMismatches under advisory, got ${meter.numberMismatches}")
        assertTrue(formatCoverageHeader(meter).contains("of ${meter.total} claims"))
    }

    @Test
    fun `offline user import handles MarkerResolutionStatus RESOLVED, heuristic citationKeys, sorted multi-refs, and unresolved uncited triage`() {
        val tex = """
            \section{Introduction}
            Drug X lowered mortality by 20 percent \cite{offline_paper2024}.
            Unseen claim reached 18 percent \cite{missing_key}.
            \section{Discussion}
            Protective benefit was observed (Doe, 2024).
            Multi-ref comparison favored outcomes \cite{zeta_ref, offline_paper2024}.
        """.trimIndent()
        val bib = """
            @string{venue = "Journal of " # {Medicine}}
            @article{offline_paper2024,
              title = {Offline Trial},
              author = {Doe, J.},
              journal = venue,
              year = {2024},
              doi = {https://doi.org/10.1234/offline-test}
            }
            @article{zeta_ref,
              title = {Secondary Trial},
              author = {Zeta, K.},
              year = {2023}
            }
        """.trimIndent()

        val ingested = OfflineIngestionService.ingestDocumentOffline(
            docId = "user-doc-1",
            title = "Offline User Draft",
            sourceText = tex,
            bibText = bib,
            format = SourceFormat.LATEX,
            isBundledSample = false,
            nowMs = 20_000L,
        )
        val byId = ingested.refFacts.associateBy { it.refId }
        assertEquals(BibStatus.UPSTREAM_UNAVAILABLE.wireName, byId["doi:10.1234/offline-test"]?.bibStatus)
        assertEquals("offline_paper2024", byId["doi:10.1234/offline-test"]?.citationKey)
        assertEquals(BibStatus.UNRESOLVED_KEY.wireName, byId["key:missing_key"]?.bibStatus)
        assertEquals("missing_key", byId["key:missing_key"]?.citationKey)

        // Explicit resolved marker against local .bib => uncited=false even though bibStatus=UPSTREAM_UNAVAILABLE
        val citedOffline = ingested.entries.first { it.claimText.contains("lowered mortality") }
        assertFalse(citedOffline.baseline.uncited)
        assertEquals(listOf("offline_paper2024"), citedOffline.citationKeys)

        // Resolved HEURISTIC Author-Year marker => uncited=false, worth=HIGH on EXISTENCE, key recorded in citationKeys
        val heuristic = ingested.entries.first { it.claimText.contains("Protective benefit") }
        assertFalse(heuristic.baseline.uncited)
        assertEquals(app.toulmin.core.Worth.HIGH, heuristic.baseline.worth)
        assertEquals(listOf("offline_paper2024"), heuristic.citationKeys)
        assertEquals(listOf("doi:10.1234/offline-test"), heuristic.refs.map { it.refId })
        assertTrue(heuristic.possibleCitations.isEmpty())

        // Unresolved explicit key => MarkerResolutionStatus.UNRESOLVED_KEY => baseline.uncited=true in Discussion/Introduction/Results
        val unseen = ingested.entries.first { "missing_key" in it.citationKeys }
        assertTrue(unseen.baseline.uncited)
        assertEquals(listOf("key:missing_key"), unseen.refs.map { it.refId })
        assertTrue(unseen.possibleCitations.isEmpty())

        // Multi-ref entry keeps refs sorted lexicographically by canonical refId (`01` §2.1)
        val multi = ingested.entries.first { it.claimText.contains("Multi-ref") }
        assertEquals(listOf("doi:10.1234/offline-test", "key:zeta_ref"), multi.refs.map { it.refId })

        // Regression guard for citationSpans coordinate-space mismatch (`03` §3.4) and raw span mapping with zero-width chars:
        // Lead reporting frame + citation must NOT suppress quantitative extraction inside clause.claimText.
        val leadTex = "\\section{Results}\nAccording\u200B to Doe (2024), mortality\u200B was 12 percent."
        val leadIngested = OfflineIngestionService.ingestDocumentOffline(
            docId = "user-doc-lead",
            title = "Lead Frame Test",
            sourceText = leadTex,
            bibText = bib,
            format = SourceFormat.LATEX,
            isBundledSample = false,
            nowMs = 20_000L,
        )
        val leadEntry = leadIngested.entries.single()
        assertEquals(app.toulmin.core.ClaimType.QUANTITATIVE, leadEntry.baseline.claimType)
        assertEquals(app.toulmin.core.Worth.HIGH, leadEntry.baseline.worth)
        assertFalse(leadEntry.baseline.uncited)
        assertEquals(listOf("offline_paper2024"), leadEntry.citationKeys)
        assertTrue(leadTex.substring(leadEntry.span.start, leadEntry.span.end).contains("12 percent"))
    }

    @Test
    fun `real Room SQLite execution verifies ensureSeeded, FTS4 queries, QuantTuple FTS4, import, LRU eviction, and delete-all reseed`() = runBlocking {
        val (db, driver) = createInMemoryRoomDb()
        try {
            var now = 10_000L
            val repo = OfflineLedgerRepository(db, testAssetProvider()) { now }

            val seeded = repo.ensureSeeded()
            assertEquals("bundled-sample-v1", seeded.document.docId)
            assertTrue(seeded.entries.isNotEmpty())
            assertTrue(seeded.refFacts.containsKey("doi:10.1186/s12916-022-09999-z"))
            assertTrue(seeded.refFacts.containsKey("key:smith2020missing"))
            assertTrue(seeded.meter.numberMismatches >= 2, "Expected Item 7 B5 numberMismatches >= 2 in seeded Room ledger")
            val seeded48 = seeded.entries.first { it.claimText.contains("48 participants") }
            val seeded46 = seeded.entries.first { it.claimText.contains("46 participants") }
            assertEquals("abstract", seeded48.section)
            assertEquals("results", seeded46.section)
            assertTrue(seeded46.claimId in seeded48.b5.inconsistentWith)
            assertTrue(seeded48.claimId in seeded46.b5.inconsistentWith)

            // Execute real Room @Fts4 MATCH queries against `evidence_fts`
            val o1Hits = repo.searchEvidenceFts("doi:10.1371/journal.pone.0290441", "infusion")
            assertTrue(o1Hits.any { it.sanitizedText.contains("15 mg per day") }, "Expected O1 fulltext FTS4 hit")

            val allHits = repo.searchEvidenceFts(null, "cardiac OR troponin")
            assertTrue(
                allHits.any { it.refId == "doi:10.1186/s12872-023-03120-8" },
                "Expected sanitized FTS4 hit for cardiac/troponin without boolean syntax error",
            )

            // Adversarial FTS4 inputs (hyphens, %, parens, bare boolean keywords) must never crash MATCH
            assertEquals("beta* blocker*", OfflineLedgerRepository.sanitizeFts4PrefixQuery("beta-blocker"))
            assertEquals("30*", OfflineLedgerRepository.sanitizeFts4PrefixQuery("30%"))
            assertEquals("", OfflineLedgerRepository.sanitizeFts4PrefixQuery("OR AND NOT () %--"))
            val betaHits = repo.searchEvidenceFts(null, "beta-blocker")
            assertTrue(betaHits.any { it.refId == "doi:10.1186/s13063-022-06511-4" }, "Expected hyphenated FTS4 hit")
            assertTrue(repo.searchEvidenceFts(null, "AND OR () ---%").isEmpty())

            // Execute real Room @Fts4 query against `quant_tuples_fts` (stemmed key_lemmas: "trial", "ambulatori", ...)
            val qHits = db.quantTupleDao().searchLemmaCandidates("bundled-sample-v1", "sample_size", "trial*")
            assertTrue(qHits.size >= 2, "Expected >=2 sample_size tuples via quant_tuples_fts, got ${qHits.size}")

            // Import a local document into real SQLite DB
            now += 1000L
            val imported = repo.importLocalSingleFileDocument(
                docId = "local-user-draft",
                title = "Local Imported Study",
                sourceText = "\\section{Results}\nTreatment reduced events by 25 percent \\cite{u1}.",
                bibText = "@article{u1, title={User Ref}, author={Lee, A.}, year={2024}, doi={10.1234/user-ref-1}}",
                format = SourceFormat.LATEX,
            )
            assertEquals("local-user-draft", imported.document.docId)
            assertEquals(BibStatus.UPSTREAM_UNAVAILABLE, imported.refFacts["doi:10.1234/user-ref-1"]?.bibStatus)

            // Verify OfflineStorageManager LRU eviction on real DB (bundled sample stays exempt!)
            val olderUnits = listOf(
                EvidenceUnitEntity(
                    chunkId = "user-c1",
                    refId = "doi:10.1234/old-ref",
                    sourceKind = "abstract",
                    section = "abstract",
                    ordinal = 0,
                    rawText = "Older cached abstract",
                    sanitizedText = "Older cached abstract",
                    flaggedInjection = false,
                    patternIds = "",
                    evidenceVersion = "v1",
                    byteSize = 1_500_000L,
                    isBundled = false,
                    lastUsedAt = 100L,
                ),
                EvidenceUnitEntity(
                    chunkId = "user-c2",
                    refId = "doi:10.1234/new-ref",
                    sourceKind = "abstract",
                    section = "abstract",
                    ordinal = 0,
                    rawText = "Newer cached abstract",
                    sanitizedText = "Newer cached abstract",
                    flaggedInjection = false,
                    patternIds = "",
                    evidenceVersion = "v2",
                    byteSize = 1_000_000L,
                    isBundled = false,
                    lastUsedAt = 500L,
                ),
            )
            db.evidenceDao().upsertAll(olderUnits)
            val evReport = OfflineStorageManager.enforceEvidenceCacheBudget(db.evidenceDao(), maxBytes = 1_200_000L)
            assertEquals(listOf("doi:10.1234/old-ref"), evReport.evictedRefIds)
            assertTrue(evReport.remainingNonBundledBytes <= 1_200_000L)
            // Bundled sample evidence remains intact
            assertTrue(db.evidenceDao().getForRef("doi:10.1371/journal.pone.0290441").isNotEmpty())

            // Verify `AC-OFF-10`: Settings -> Delete all local data clears user docs & restores clean bundled sample
            now += 1000L
            val restored = repo.deleteLocalDataAndReseed()
            assertEquals("bundled-sample-v1", restored.document.docId)
            assertEquals(1, db.ledgerDao().countDocuments())
        } finally {
            db.close()
            driver.closeAnchor()
        }
    }

    @Test
    fun `Room KSP generated ToulminDatabase schema and exported schema JSON match 03 4_3_1`() {
        val genImpl = repoRoot().resolve("apps/android/data/build/generated/ksp/debug/kotlin/app/toulmin/data/ToulminDatabase_Impl.kt")
        assertTrue(Files.isRegularFile(genImpl), "Missing Room KSP generated impl: $genImpl")
        val sqlSource = Files.readAllBytes(genImpl).toString(Charsets.UTF_8)
        for (table in listOf(
            "CREATE TABLE IF NOT EXISTS `quant_tuples`",
            "CREATE VIRTUAL TABLE IF NOT EXISTS `quant_tuples_fts` USING FTS4(",
            "CREATE TABLE IF NOT EXISTS `b5_checks`",
            "CREATE TABLE IF NOT EXISTS `results`",
            "CREATE TABLE IF NOT EXISTS `evidence_units`",
            "CREATE VIRTUAL TABLE IF NOT EXISTS `evidence_fts` USING FTS4(",
            "CREATE TABLE IF NOT EXISTS `ref_facts`",
            "CREATE TABLE IF NOT EXISTS `ledger_documents`",
            "CREATE TABLE IF NOT EXISTS `ledger_entries`",
            "CREATE TABLE IF NOT EXISTS `author_overrides`",
            "CREATE TABLE IF NOT EXISTS `physical_captures`",
            "CREATE TABLE IF NOT EXISTS `probe_runs`",
            "ix_qt_doc_class",
            "ix_qt_sentence",
            "ix_b5_a",
            "ix_b5_b",
            "ix_results_lookup",
        )) {
            assertTrue(sqlSource.contains(table), "Missing DDL statement in Room generated DB: $table")
        }
        val exportedSchema = repoRoot().resolve("apps/android/data/schemas/app.toulmin.data.ToulminDatabase/1.json")
        assertTrue(Files.isRegularFile(exportedSchema), "Expected exported Room schema JSON at $exportedSchema")
        assertEquals(200L * 1024L * 1024L, OfflineStorageManager.MAX_EVIDENCE_CACHE_BYTES)
        assertEquals(500L * 1024L * 1024L, OfflineStorageManager.MAX_CAPTURE_MEDIA_BYTES)
    }

    @Test
    fun `data module source tree has zero Firebase imports or ISO date literals`() {
        val dataSrc = repoRoot().resolve("apps/android/data/src/main")
        val isoDatePattern = Regex("""\b20\d{2}-\d{2}-\d{2}\b""")
        Files.walk(dataSrc).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.toString().endsWith(".kt") }.forEach { path ->
                val text = Files.readAllBytes(path).toString(Charsets.UTF_8)
                assertFalse(text.contains("com.google.firebase"), "Forbidden Firebase import in $path")
                assertFalse(text.contains("firebase"), "Forbidden Firebase reference in $path")
                assertFalse(isoDatePattern.containsMatchIn(text), "Forbidden ISO date literal in $path")
            }
        }
    }

    @Test
    fun `evidence chunk builder creates valid chunks and version hash for O1 fulltext`() = runBlocking {
        val (bundle, _, _) = BundledAssetsLoader.loadSampleBundle(testAssetProvider())
        val o1Ref = bundle.references.first { it.refId == "doi:10.1371/journal.pone.0290441" }
        val fulltextChunks = o1Ref.chunks.filter { it.sourceKind == "FULLTEXT" }
        val (evVer, entities) = OfflineIngestionService.buildEvidenceEntities(
            refId = o1Ref.refId,
            sourceKind = EvidenceSourceKind.FULLTEXT,
            rawSectionTexts = fulltextChunks.map { it.section to it.text },
            isBundled = true,
            nowMs = 10_000L,
        )
        assertTrue(evVer.length == 64)
        assertEquals(1, entities.size)
        assertTrue(entities.first().sanitizedText.contains("15 mg per day"))
    }
}
