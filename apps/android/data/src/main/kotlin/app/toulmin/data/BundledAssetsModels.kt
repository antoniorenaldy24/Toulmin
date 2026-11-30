package app.toulmin.data

import android.content.res.AssetManager
import app.toulmin.core.Authority
import app.toulmin.core.BUNDLED_ROUTING_TABLE
import app.toulmin.core.BibStatus
import app.toulmin.core.EvidenceSourceKind
import app.toulmin.core.LEDGER_JSON
import app.toulmin.core.PolicySnapshot
import app.toulmin.core.ResolvedRoutingPolicy
import app.toulmin.core.ResolvePolicyOptions
import app.toulmin.core.resolvePolicyFromRoutingTableJson
import app.toulmin.core.sha256hexBytes
import kotlinx.serialization.Serializable

fun interface BundledAssetProvider {
    fun readBytes(assetPath: String): ByteArray

    fun readUtf8(assetPath: String): String = readBytes(assetPath).decodeToString()
}

class AndroidAssetProvider(private val assets: AssetManager) : BundledAssetProvider {
    override fun readBytes(assetPath: String): ByteArray =
        assets.open(assetPath).use { it.readBytes() }
}

@Serializable
data class CopyAssetManifest(
    val files: Map<String, String>,
)

@Serializable
data class RuntimeDefaultsAsset(
    val cloud_model: String = "gemini-3.8-flash",
    val prompt_version: String,
    val reasoning_word_cap: Int,
    val kill_switch_cloud: Boolean = false,
    val probe_set_version: String = "p2",
    val min_probe_agreement: Double = 0.8,
    val l2_max_inflight: Int = 2,
    val bm25_min_cov: Double,
    val l1_deadline_ms: Map<String, Long>,
    val l1_slot_release: String,
    val l1_settle_ceiling_ms: Long = 120_000L,
    val b4_counts_in_review: Boolean = true,
    val sample_pool_global: Int = 20,
    val o2_grid_enabled: Boolean = false,
    val audit_enabled_web: Boolean = true,
    val show_local_supports_default: Boolean = false,
    val device_profile_default: String,
    val embedded_tier_a_hash: String,
    val spike_flags: Map<String, Boolean>,
    val android_output_caps: Map<String, Int>,
)

@Serializable
data class SampleChunkSeed(
    val sourceKind: String,
    val section: String,
    val text: String,
)

@Serializable
data class SampleReferenceSeed(
    val refId: String,
    val citationKey: String,
    val doi: String? = null,
    val title: String,
    val authors: List<String> = emptyList(),
    val year: Int? = null,
    val bibStatus: String,
    val retracted: Boolean = false,
    val checkMetadata: Boolean = false,
    val licence: String? = null,
    val chunks: List<SampleChunkSeed> = emptyList(),
)

@Serializable
data class SampleBundleAsset(
    val docId: String,
    val title: String,
    val format: String,
    val retractionSnapshotSource: String = "bundled-retraction-watch-snapshot",
    val retractedRefIds: List<String>,
    val references: List<SampleReferenceSeed>,
    val expectedHeadlineSample: String,
)

data class LoadedBundledConfig(
    val runtimeDefaults: RuntimeDefaultsAsset,
    val routingPolicy: ResolvedRoutingPolicy,
    val copyManifest: CopyAssetManifest,
)

object BundledAssetsLoader {
    const val COPY_MANIFEST_PATH = "copy/manifest.json"
    const val ROUTING_TABLE_PATH = "config/routing_table.json"
    const val RUNTIME_DEFAULTS_PATH = "config/runtime_defaults.json"
    const val SAMPLE_TEX_PATH = "sample/sample.tex"
    const val SAMPLE_BIB_PATH = "sample/sample.bib"
    const val SAMPLE_BUNDLE_PATH = "sample/sample_bundle.json"

    fun loadAndVerifyCopyManifest(provider: BundledAssetProvider): CopyAssetManifest {
        val manifest = LEDGER_JSON.decodeFromString(
            CopyAssetManifest.serializer(),
            provider.readUtf8(COPY_MANIFEST_PATH),
        )
        for ((name, expectedSha) in manifest.files) {
            val actualSha = sha256hexBytes(provider.readBytes("copy/$name"))
            require(actualSha == expectedSha) {
                "Bundled copy asset $name hash mismatch: expected=$expectedSha actual=$actualSha"
            }
        }
        return manifest
    }

    fun loadRuntimeConfig(provider: BundledAssetProvider): LoadedBundledConfig {
        val manifest = loadAndVerifyCopyManifest(provider)
        val defaults = LEDGER_JSON.decodeFromString(
            RuntimeDefaultsAsset.serializer(),
            provider.readUtf8(RUNTIME_DEFAULTS_PATH),
        )
        val routingJson = provider.readUtf8(ROUTING_TABLE_PATH)
        val resolved = resolvePolicyFromRoutingTableJson(
            routingJson,
            ResolvePolicyOptions(
                deviceProfile = defaults.device_profile_default,
                embeddedTierAHash = defaults.embedded_tier_a_hash,
                expectedReasoningWordCap = defaults.reasoning_word_cap,
                b4CountsAsReview = defaults.b4_counts_in_review,
            ),
        )
        return LoadedBundledConfig(
            runtimeDefaults = defaults,
            routingPolicy = resolved,
            copyManifest = manifest,
        )
    }

    fun loadSampleBundle(provider: BundledAssetProvider): Triple<SampleBundleAsset, String, String> {
        val bundle = LEDGER_JSON.decodeFromString(
            SampleBundleAsset.serializer(),
            provider.readUtf8(SAMPLE_BUNDLE_PATH),
        )
        val tex = provider.readUtf8(SAMPLE_TEX_PATH)
        val bib = provider.readUtf8(SAMPLE_BIB_PATH)
        return Triple(bundle, tex, bib)
    }
}
