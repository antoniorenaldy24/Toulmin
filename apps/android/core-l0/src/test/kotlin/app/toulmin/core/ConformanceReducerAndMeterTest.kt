package app.toulmin.core

import app.toulmin.core.ConformanceTestHelper.asStringList
import app.toulmin.core.ConformanceTestHelper.bool
import app.toulmin.core.ConformanceTestHelper.boolOrNull
import app.toulmin.core.ConformanceTestHelper.intVal
import app.toulmin.core.ConformanceTestHelper.longVal
import app.toulmin.core.ConformanceTestHelper.str
import app.toulmin.core.ConformanceTestHelper.strOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class ConformanceReducerAndMeterTest {
    private val defaultClaimHash = "362798e22ccc7ab5a2d1bce94290b1559c90e4ff0e8286e40326afef6c09e703"
    private val defaultSentenceHash = "6f07f50a092a01d82c6a7bd7afa23a0740fc7776b2b0ef22adfdecef3da04a20"
    private val defaultApprovedSha = "0a2e2b9bd18b05ad0bb697c6ddb6317b83e22f7cee3bee59a91c1ad7b7de7f91"
    private val defaultPhotoSha = "cd3373a42702dc6795f9b84fdbc181452857b676b97d3964f04a22660cf5159a"

    private fun makePolicy(
        profile: String,
        path: Path,
        supportAuth: Authority = Authority.ADVISORY,
        b3Auth: Authority = Authority.ADVISORY,
        b4CountsAsReview: Boolean = true,
    ): PolicySnapshot = PolicySnapshot(
        deviceProfile = profile,
        b4CountsAsReview = b4CountsAsReview,
        profiles = mapOf(
            profile to ProfilePolicy(
                path = path,
                authority = mapOf(
                    Task.B1 to Authority.ADVISORY,
                    Task.B2 to Authority.ADVISORY,
                    Task.B3 to b3Auth,
                    Task.B5 to Authority.ADVISORY,
                    Task.O2 to Authority.ADVISORY,
                ),
                supportVerdicts = supportAuth,
                calibratedVariant = CalibratedVariant(schemaId = "VerdictV1", reasoningCap = 40),
            ),
        ),
    )

    private val policies: Map<String, PolicySnapshot> = mapOf(
        "standard_path_a" to makePolicy("web_chrome_nano", Path.A),
        "standard_path_a_support_auth" to makePolicy(
            "web_chrome_nano",
            Path.A,
            supportAuth = Authority.AUTHORITATIVE,
            b3Auth = Authority.AUTHORITATIVE,
        ),
        "standard_path_a_b4_false" to makePolicy("web_chrome_nano", Path.A, b4CountsAsReview = false),
        "standard_path_b" to makePolicy("web_chrome_nano", Path.B),
        "android_path_b" to makePolicy("android_aicore_stable", Path.B),
    )

    private val modes: Map<String, PrivacyContext> = mapOf(
        "standard_online" to PrivacyContext(PrivacyMode.STANDARD, cloudAvailable = true, quotaExhausted = false, quotaResetAt = null),
        "standard_exhausted" to PrivacyContext(PrivacyMode.STANDARD, cloudAvailable = true, quotaExhausted = true, quotaResetAt = 1700067600000L),
        "confidential" to PrivacyContext(PrivacyMode.CONFIDENTIAL, cloudAvailable = false, quotaExhausted = false, quotaResetAt = null),
        "bundled_sample" to BUNDLED_SAMPLE_PRIVACY_CONTEXT,
    )

    private val sessions: Map<String, SessionFacts> = mapOf(
        "default" to SessionFacts(localUnavailable = false, transient = emptyMap()),
        "local_unavailable" to SessionFacts(localUnavailable = true, transient = emptyMap()),
        "three_attempts_c_tr" to SessionFacts(
            localUnavailable = false,
            transient = mapOf("c-tr|ref-1" to TransientEntry(TransientReason.DEADLINE, attempts = 3)),
        ),
    )

    private fun parseSelection(obj: JsonObject?): Selection? {
        if (obj == null) return null
        return Selection(
            evidenceVersion = obj.str("evidenceVersion"),
            candidates = obj.intVal("candidates"),
            suspicious = obj.bool("suspicious"),
            seq = obj.longVal("seq"),
        )
    }

    private fun parseOverride(obj: JsonObject): AuthorOverride = AuthorOverride(
        dismissedState = ClauseState.valueOf(obj.str("dismissedState")),
        basis = OverrideBasis.valueOf(obj.str("basis")),
        captureId = obj.strOrNull("captureId"),
        normalizedClaimHash = obj.str("normalizedClaimHash"),
        refIdsKey = obj.str("refIdsKey"),
        note = obj.str("note"),
        createdAt = obj.longVal("createdAt"),
    )

    private fun parseEvidenceAnchor(obj: JsonObject?): EvidenceAnchor? {
        if (obj == null) return null
        val sn = obj["snapped"]!!.jsonObject
        return EvidenceAnchor(
            refId = obj.str("refId"),
            sourceKind = EvidenceSourceKind.fromWireName(obj.str("sourceKind")),
            chunkId = obj.str("chunkId"),
            evidenceIdx = obj.intVal("evidenceIdx"),
            snapped = TextRange(sn.intVal("start"), sn.intVal("end")),
            snippet = obj.str("snippet"),
        )
    }

    private fun parseFixtureEntry(f: JsonObject): ClaimLedgerEntry {
        val claimId = f.str("claimId")
        val claimHash = f.strOrNull("normalizedClaimHash") ?: defaultClaimHash
        val baseObj = f["baseline"]?.takeIf { it !is JsonNull }?.jsonObject
        val baseType = baseObj?.strOrNull("claimType")?.let { ClaimType.valueOf(it) } ?: ClaimType.QUANTITATIVE
        val baseWorth = baseObj?.strOrNull("worth")?.let { Worth.valueOf(it) } ?: Worth.HIGH
        val baseUncited = baseObj?.boolOrNull("uncited") ?: false

        val refsArr = f["refs"]!!.jsonArray.map { it.jsonObject }
        val clauseRefs = refsArr.map { r ->
            val refId = r.str("refId")
            val local = r["local"]?.takeIf { it !is JsonNull }?.jsonObject?.let { lo ->
                LocalResult(
                    resultKey = "L-fixture-$claimId-$refId",
                    verdict = LocalVerdict.valueOf(lo.str("verdict")),
                    rawVerdict = LocalVerdict.valueOf(lo.str("rawVerdict")),
                    anchor = null,
                    anchorFailReason = null,
                    microReasoning = "Aligned snippet.",
                    inferenceSource = InferenceSourceTag.ON_DEVICE,
                    modelProfile = lo.str("modelProfile"),
                    schemaId = lo.str("schemaId"),
                    reasoningCap = lo.intVal("reasoningCap"),
                    promptVersion = "p2.1",
                    decidedAt = 1700000000000L,
                )
            }
            val cloud = r["cloud"]?.takeIf { it !is JsonNull }?.jsonObject?.let { co ->
                CloudResult(
                    resultKey = "C-fixture-$claimId-$refId",
                    normalizedClaimHash = claimHash,
                    refId = refId,
                    verdict = CloudVerdict.valueOf(co.str("verdict")),
                    quote = "Evidence quote.",
                    quoteAnchor = null,
                    approvedTextSha256 = defaultApprovedSha,
                    alternativesDois = emptyList(),
                    noDifferenceNote = false,
                    adjudicator = Adjudicator.l2AdjudicateProvided,
                    inferenceSource = InferenceSourceTag.IN_CLOUD,
                    promptVersion = "p2.1",
                    decidedAt = 1700000000000L,
                )
            }
            val physical = r["physical"]?.takeIf { it !is JsonNull }?.jsonObject?.let { po ->
                PhysicalResult(
                    resultKey = "P-fixture-$claimId-$refId",
                    normalizedClaimHash = claimHash,
                    refId = refId,
                    verdict = PhysicalVerdict.valueOf(po.str("verdict")),
                    capture = PhysicalSource(
                        captureId = "cap-$claimId-$refId",
                        photoSha256 = defaultPhotoSha,
                        kind = PhysicalKind.valueOf(po.str("kind")),
                        linkedRefId = refId,
                        pageLabel = "p. 12, Table 1",
                        rowCropSha256 = null,
                        confirmedByAuthorAt = po["confirmedByAuthorAt"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toLong(),
                        entailmentConfirmedByAuthorAt = po["entailmentConfirmedByAuthorAt"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toLong(),
                    ),
                    inferenceSource = InferenceSourceTag.ON_DEVICE,
                    decidedAt = 1700000000000L,
                )
            }
            ClauseRef(
                refId = refId,
                selection = parseSelection(r["selection"]?.takeIf { it !is JsonNull }?.jsonObject),
                local = local,
                cloud = cloud,
                physical = physical,
            )
        }

        val heldObj = f["heldNei"]?.takeIf { it !is JsonNull }?.jsonObject
        val heldNei = if (heldObj != null) {
            Versioned(
                value = heldObj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let { HeldNei(it.longVal("since")) },
                seq = heldObj.longVal("seq"),
            )
        } else {
            Versioned<HeldNei?>(null, 0L)
        }

        val jobObj = f["job"]?.takeIf { it !is JsonNull }?.jsonObject
        val job = if (jobObj != null) Versioned(jobObj.bool("value"), jobObj.longVal("seq")) else Versioned(false, 0L)

        val ovObj = f["override"]?.takeIf { it !is JsonNull }?.jsonObject
        val ov = if (ovObj != null) {
            Versioned(
                value = ovObj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let { parseOverride(it) },
                seq = ovObj.longVal("seq"),
            )
        } else {
            Versioned<AuthorOverride?>(null, 0L)
        }

        val labNotes = f["labNoteMismatch"]?.takeIf { it !is JsonNull }?.jsonArray?.map { el ->
            val o = el.jsonObject
            val fObj = o["flag"]!!.jsonObject
            LabNoteMismatchItem(
                captureId = o.str("captureId"),
                flag = Versioned(
                    value = fObj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let {
                        LabNoteFlag(it.str("pageLabel"), it.longVal("confirmedByAuthorAt"))
                    },
                    seq = fObj.longVal("seq"),
                ),
            )
        } ?: emptyList()

        return ClaimLedgerEntry(
            claimId = claimId,
            docId = "doc-1",
            sentenceHash = defaultSentenceHash,
            occurrenceIndex = 0,
            clauseIndex = 0,
            section = "results",
            subsection = null,
            span = TextRange(0, 32),
            claimText = "Drug X reduced mortality by 30%.",
            normalizedClaimHash = claimHash,
            baseline = BaselineTriage(
                atoms = listOf(Atom(0, 5, baseType)),
                worth = baseWorth,
                claimType = baseType,
                uncited = baseUncited,
            ),
            stage1 = null,
            citationKeys = refsArr.map { it.str("refId") },
            possibleCitations = emptyList(),
            refs = clauseRefs,
            heldNei = heldNei,
            job = job,
            l0Error = f.strOrNull("l0Error")?.let { L0Error.valueOf(it) },
            b5 = B5Flags(f["b5"]?.takeIf { it !is JsonNull }?.jsonObject?.get("inconsistentWith")?.asStringList() ?: emptyList()),
            labNoteMismatch = labNotes,
            suggestedRefIds = emptyList(),
            override = ov,
            archived = f.boolOrNull("archived") ?: false,
            updatedAt = 1700000000000L,
        )
    }

    private fun parseRefFactsList(arr: JsonArray): Map<String, RefFacts> {
        val map = LinkedHashMap<String, RefFacts>()
        for (el in arr) {
            val o = el.jsonObject
            val rf = RefFacts(
                refId = o.str("refId"),
                bibStatus = BibStatus.entries.first { it.wireName == o.str("bibStatus") },
                retracted = o.bool("retracted"),
                checkMetadata = o.bool("checkMetadata"),
                evidenceVersion = o.str("evidenceVersion"),
                hasEvidence = o.bool("hasEvidence"),
                updatedSeq = o.longVal("updatedSeq"),
            )
            map[rf.refId] = rf
        }
        return map
    }

    private fun parseLedgerEntryFull(o: JsonObject): ClaimLedgerEntry =
        LEDGER_JSON.decodeFromJsonElement(ClaimLedgerEntry.serializer(), o)

    private fun parseLedgerEvent(obj: JsonObject): LedgerEvent = when (val type = obj.str("type")) {
        "ClauseCreated" -> LedgerEvent.ClauseCreated(parseLedgerEntryFull(obj["entry"]!!.jsonObject))
        "BibResolved" -> LedgerEvent.BibResolved(
            refId = obj.str("refId"),
            bibStatus = BibStatus.entries.first { it.wireName == obj.str("bibStatus") },
            retracted = obj.bool("retracted"),
            checkMetadata = obj.bool("checkMetadata"),
            seq = obj.longVal("seq"),
        )
        "RetractionSnapshot" -> LedgerEvent.RetractionSnapshot(obj["refIds"]!!.asStringList())
        "Stage1ResultArrived" -> LedgerEvent.Stage1ResultArrived(
            LEDGER_JSON.decodeFromJsonElement(Stage1Result.serializer(), obj["result"]!!.jsonObject),
        )
        "LocalResultArrived" -> LedgerEvent.LocalResultArrived(
            claimId = obj.str("claimId"),
            refId = obj.str("refId"),
            result = LEDGER_JSON.decodeFromJsonElement(LocalResult.serializer(), obj["result"]!!.jsonObject),
        )
        "EvidenceChanged" -> LedgerEvent.EvidenceChanged(
            refId = obj.str("refId"),
            evidenceVersion = obj.str("evidenceVersion"),
            hasEvidence = obj.bool("hasEvidence"),
            seq = obj.longVal("seq"),
        )
        "SelectionComputed" -> LedgerEvent.SelectionComputed(
            claimId = obj.str("claimId"),
            refId = obj.str("refId"),
            selection = parseSelection(obj["selection"]!!.jsonObject)!!,
        )
        "CloudResultArrived" -> LedgerEvent.CloudResultArrived(
            claimId = obj.str("claimId"),
            refId = obj.str("refId"),
            result = LEDGER_JSON.decodeFromJsonElement(CloudResult.serializer(), obj["result"]!!.jsonObject),
        )
        "PhysicalResultArrived" -> LedgerEvent.PhysicalResultArrived(
            claimId = obj.str("claimId"),
            result = LEDGER_JSON.decodeFromJsonElement(PhysicalResult.serializer(), obj["result"]!!.jsonObject),
        )
        "ClauseEdited" -> LedgerEvent.ClauseEdited(
            oldClaimIds = obj["oldClaimIds"]!!.asStringList(),
            newSegmentation = obj["newSegmentation"]!!.jsonArray.map { parseLedgerEntryFull(it.jsonObject) },
        )
        "JobState" -> LedgerEvent.JobState(obj.str("claimId"), obj.bool("inFlight"), obj.longVal("seq"))
        "HeldNei" -> LedgerEvent.HeldNeiChanged(
            claimId = obj.str("claimId"),
            value = obj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let { HeldNei(it.longVal("since")) },
            seq = obj.longVal("seq"),
        )
        "Override" -> LedgerEvent.OverrideChanged(
            claimId = obj.str("claimId"),
            value = obj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let { parseOverride(it) },
            seq = obj.longVal("seq"),
        )
        "B5Changed" -> LedgerEvent.B5Changed(obj["claimIds"]!!.asStringList())
        "L0Timeout" -> LedgerEvent.L0Timeout(obj.str("claimId"))
        "PolicyChanged" -> LedgerEvent.PolicyChanged(
            LEDGER_JSON.decodeFromJsonElement(PolicySnapshot.serializer(), obj["snapshot"]!!.jsonObject),
        )
        "LabNoteMismatch" -> LedgerEvent.LabNoteMismatchChanged(
            claimId = obj.str("claimId"),
            captureId = obj.str("captureId"),
            value = obj["value"]?.takeIf { it !is JsonNull }?.jsonObject?.let {
                LabNoteFlag(it.str("pageLabel"), it.longVal("confirmedByAuthorAt"))
            },
            seq = obj.longVal("seq"),
        )
        else -> error("Unknown fixture LedgerEvent type: $type")
    }

    @TestFactory
    fun `conformance l0 reducer json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("reducer.json")
        val tests = mutableListOf<DynamicTest>()

        for (el in vectors["deriveCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("derive: $id") {
                    val policy = policies.getValue(tc.str("policy"))
                    val mode = modes.getValue(tc.str("mode"))
                    val session = sessions.getValue(tc.str("session"))
                    val refFacts = parseRefFactsList(tc["refFacts"]!!.jsonArray)
                    val entry = parseFixtureEntry(tc["entry"]!!.jsonObject)

                    val actual = deriveClause(entry, refFacts, policy, mode, session)
                    val exp = tc["expected"]!!.jsonObject
                    val expectedRefStates = exp["refStates"]!!.jsonArray.map { r ->
                        val ro = r.jsonObject
                        RefStateEntry(ro.str("refId"), RefState.valueOf(ro.str("state")))
                    }
                    assertEquals(expectedRefStates, actual.refStates, id)
                    assertEquals(ClauseState.valueOf(exp.str("state")), actual.state, id)
                    val expectedCat = exp.strOrNull("category")?.let { name ->
                        MeterCategory.entries.first { it.name.equals(name, ignoreCase = true) }
                    }
                    assertEquals(expectedCat, actual.category, id)
                    assertEquals(Provenance.valueOf(exp.str("provenance")), actual.provenance, id)
                },
            )
        }

        for (el in vectors["reduceCases"]!!.jsonArray) {
            val tc = el.jsonObject
            val id = tc.str("id")
            tests.add(
                DynamicTest.dynamicTest("reduceLedger: $id") {
                    val policy = policies.getValue(tc.str("policy"))
                    val mode = modes.getValue(tc.str("mode"))
                    val session = sessions.getValue(tc.str("session"))
                    val events = tc["events"]!!.jsonArray.map { parseLedgerEvent(it.jsonObject) }
                    val state = reduceLedger(events, createInitialLedgerState(policy))
                    val exp = tc["expected"]!!.jsonObject
                    val entry = state.entries[exp.str("claimId")]
                    assertNotNull(entry, id)
                    val derived = deriveClause(entry!!, state.refFacts, state.policy, mode, session)
                    assertEquals(ClauseState.valueOf(exp.str("state")), derived.state, id)

                    if (exp.boolOrNull("localNull") == true) {
                        assertNull(entry.refs[0].local, id)
                    }
                    if (exp.boolOrNull("cloudNull") == true) {
                        assertNull(entry.refs[0].cloud, id)
                    }
                    exp.strOrNull("localVerdict")?.let { lv ->
                        assertEquals(LocalVerdict.valueOf(lv), entry.refs[0].local?.verdict, id)
                        assertEquals(exp.str("localReasoning"), entry.refs[0].local?.microReasoning, id)
                    }
                    exp.strOrNull("refBibStatus")?.let { bs ->
                        assertEquals(bs, state.refFacts["ref-1"]?.bibStatus?.wireName, id)
                    }
                    exp["labNoteCount"]?.takeIf { it !is JsonNull }?.let { cnt ->
                        assertEquals(cnt.jsonPrimitive.content.toInt(), entry.labNoteMismatch.size, id)
                    }
                },
            )
        }

        return tests
    }

    @TestFactory
    fun `conformance l0 meter json`(): List<DynamicTest> {
        val vectors = loadTierBGoldenObject("meter.json")
        return vectors["cases"]!!.jsonArray.map { el ->
            val tc = el.jsonObject
            val id = tc.str("id")
            DynamicTest.dynamicTest("meter: $id") {
                val policy = policies.getValue(tc.str("policy"))
                val mode = modes.getValue(tc.str("mode"))
                val session = sessions.getValue(tc.str("session"))
                val refFacts = parseRefFactsList(tc["refFacts"]!!.jsonArray)
                val entries = tc["entries"]!!.jsonArray.map { parseFixtureEntry(it.jsonObject) }

                val actual = computeCoverageMeter(entries, refFacts, policy, mode, session)
                val exp = tc["expected"]!!.jsonObject
                val byProvObj = exp["byProvenance"]!!.jsonObject
                val expectedByProv = linkedMapOf(
                    Provenance.DETERMINISTIC to byProvObj.intVal("DETERMINISTIC"),
                    Provenance.ON_DEVICE to byProvObj.intVal("ON_DEVICE"),
                    Provenance.CLOUD to byProvObj.intVal("CLOUD"),
                    Provenance.PHYSICAL_SOURCE to byProvObj.intVal("PHYSICAL_SOURCE"),
                    Provenance.AUTHOR to byProvObj.intVal("AUTHOR"),
                )
                assertEquals(exp.intVal("total"), actual.total, id)
                assertEquals(exp.intVal("supported"), actual.supported, id)
                assertEquals(exp.intVal("reviewed"), actual.reviewed, id)
                assertEquals(exp.intVal("local"), actual.local, id)
                assertEquals(exp.intVal("problems"), actual.problems, id)
                assertEquals(exp.intVal("to_review"), actual.toReview, id)
                assertEquals(exp.intVal("waiting"), actual.waiting, id)
                assertEquals(exp.intVal("unverifiable"), actual.unverifiable, id)
                assertEquals(exp.intVal("unchecked"), actual.unchecked, id)
                assertEquals(exp.intVal("notYetChecked"), actual.notYetChecked, id)
                assertEquals(exp.intVal("notCheckable"), actual.notCheckable, id)
                assertEquals(exp.intVal("numberMismatches"), actual.numberMismatches, id)
                assertEquals(exp.bool("quotaExhausted"), actual.quotaExhausted, id)
                val expectedReset = exp["quotaResetAt"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toLong()
                assertEquals(expectedReset, actual.quotaResetAt, id)
                assertEquals(expectedByProv, actual.byProvenance, id)

                val header = formatCoverageHeader(actual, tc.strOrNull("resetLocalTime"))
                assertEquals(exp.str("header"), header, id)
            }
        }
    }

    @Test
    fun `jcsSerialize obeys RFC 8785 lexicographic UTF-16 sorting and -0 normalization`() {
        val raw = Json.parseToJsonElement("""{"b":-0.0,"a":[true,null,"ok\n"],"":"empty"}""")
        assertEquals("""{"":"empty","a":[true,null,"ok\n"],"b":0}""", jcsSerializeElement(raw))
        assertEquals(sha256hex("""{"":"empty","a":[true,null,"ok\n"],"b":0}"""), jcsHash(raw))
    }

    @Test
    fun `reduceLedger is commutative across E4-E15 E6-E6b E5-E6 E12-E2 and E9-E7 arrival permutations`() {
        val claimHash = defaultClaimHash
        val entry = ClaimLedgerEntry(
            claimId = "c-perm",
            docId = "doc-1",
            sentenceHash = defaultSentenceHash,
            occurrenceIndex = 0,
            clauseIndex = 0,
            section = "results",
            subsection = null,
            span = TextRange(0, 32),
            claimText = "Drug X reduced mortality by 30%.",
            normalizedClaimHash = claimHash,
            baseline = BaselineTriage(
                atoms = listOf(Atom(0, 5, ClaimType.QUANTITATIVE)),
                worth = Worth.HIGH,
                claimType = ClaimType.QUANTITATIVE,
                uncited = false,
            ),
            stage1 = null,
            citationKeys = listOf("ref-1"),
            possibleCitations = emptyList(),
            refs = listOf(ClauseRef("ref-1", null, null, null, null)),
            heldNei = Versioned(null, 0L),
            job = Versioned(false, 0L),
            l0Error = null,
            b5 = B5Flags(),
            labNoteMismatch = emptyList(),
            suggestedRefIds = emptyList(),
            override = Versioned(null, 0L),
            archived = false,
            updatedAt = 1700000000000L,
        )
        val ev1 = sha256hex("ev-1")
        val evBib = LedgerEvent.BibResolved("ref-1", BibStatus.RESOLVED, retracted = false, checkMetadata = false, seq = 1L)
        val evEvidence = LedgerEvent.EvidenceChanged("ref-1", ev1, hasEvidence = true, seq = 1L)
        val evSel = LedgerEvent.SelectionComputed("c-perm", "ref-1", Selection(ev1, candidates = 2, suspicious = false, seq = 1L))
        val localKey = localResultKey(claimHash, "ref-1", ev1, "p2.1", "web_chrome_nano", "VerdictV1", 40)
        val evLocal = LedgerEvent.LocalResultArrived(
            "c-perm",
            "ref-1",
            LocalResult(
                resultKey = localKey,
                verdict = LocalVerdict.CONTRADICTS,
                rawVerdict = LocalVerdict.CONTRADICTS,
                anchor = null,
                anchorFailReason = null,
                microReasoning = "Direct mismatch.",
                inferenceSource = InferenceSourceTag.ON_DEVICE,
                modelProfile = "web_chrome_nano",
                schemaId = "VerdictV1",
                reasoningCap = 40,
                promptVersion = "p2.1",
                decidedAt = 1700000001000L,
            ),
        )
        val evStage1 = LedgerEvent.Stage1ResultArrived(
            Stage1Result(
                resultKey = stage1ResultKey(defaultSentenceHash, "p2.1", "web_chrome_nano", "TriageV1"),
                atoms = listOf(Atom(0, 5, ClaimType.QUANTITATIVE)),
                worth = Worth.HIGH,
                claimType = ClaimType.QUANTITATIVE,
                uncited = false,
                modelProfile = "web_chrome_nano",
                schemaId = "TriageV1",
                promptVersion = "p2.1",
                decidedAt = 1700000001000L,
            ),
        )
        val ov = AuthorOverride(
            dismissedState = ClauseState.HINT,
            basis = OverrideBasis.REVIEW,
            captureId = null,
            normalizedClaimHash = claimHash,
            refIdsKey = "ref-1",
            note = "Checked manually",
            createdAt = 1700000002000L,
        )
        val evOverride = LedgerEvent.OverrideChanged("c-perm", ov, seq = 1L)
        val evPhys = LedgerEvent.PhysicalResultArrived(
            "c-perm",
            PhysicalResult(
                resultKey = physicalResultKey(claimHash, "ref-1", defaultPhotoSha),
                normalizedClaimHash = claimHash,
                refId = "ref-1",
                verdict = PhysicalVerdict.SUPPORTED,
                capture = PhysicalSource("cap-1", defaultPhotoSha, PhysicalKind.PHYSICAL_TABLE, "ref-1", "p. 4", null, 1700000002000L, 1700000002000L),
                inferenceSource = InferenceSourceTag.ON_DEVICE,
                decidedAt = 1700000002000L,
            ),
        )
        val evClause = LedgerEvent.ClauseCreated(entry)

        val orderA = listOf(evClause, evBib, evEvidence, evSel, evLocal, evStage1, evOverride, evPhys)
        val orderB = listOf(evPhys, evOverride, evSel, evLocal, evStage1, evEvidence, evBib, evClause)
        val initPolicy = createInitialLedgerState(policies.getValue("standard_path_a"))
        val stateA = reduceLedger(orderA, initPolicy)
        val stateB = reduceLedger(orderB, initPolicy)
        assertEquals(stateA.entries, stateB.entries)
        assertEquals(stateA.refFacts, stateB.refFacts)
        assertEquals(stateA.overridesByKey, stateB.overridesByKey)
        assertEquals(
            deriveClause(stateA.entries.getValue("c-perm"), stateA.refFacts, stateA.policy, modes.getValue("standard_online"), sessions.getValue("default")),
            deriveClause(stateB.entries.getValue("c-perm"), stateB.refFacts, stateB.policy, modes.getValue("standard_online"), sessions.getValue("default")),
        )
    }
}
