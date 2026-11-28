/**
 * Central Phase 0 spike registry and suite orchestrator (`07` §1.1–§1.5).
 */

import { BACKEND_SPIKES } from "./runners/backendSpikes.js";
import { CLOUD_L2_SPIKES } from "./runners/cloudSpikes.js";
import { WEB_L1_SPIKES } from "./runners/l1Spikes.js";
import { WEB_PLATFORM_SPIKES } from "./runners/platformSpikes.js";
import { buildSpikeResultRecord } from "./runtime.js";
import type {
  Phase0SpikeId,
  SpikeCategory,
  SpikeDefinition,
  SpikeRunOptions,
  SpikeRunRecord,
  SpikeRuntimeContext,
} from "./types.js";

export const SPIKE_REGISTRY: readonly SpikeDefinition[] = [
  ...WEB_L1_SPIKES,
  ...WEB_PLATFORM_SPIKES,
  ...CLOUD_L2_SPIKES,
  ...BACKEND_SPIKES,
];

const SPIKE_MAP = new Map<Phase0SpikeId, SpikeDefinition>(
  SPIKE_REGISTRY.map((def) => [def.spikeId, def])
);

export function getSpikeDefinition(id: Phase0SpikeId): SpikeDefinition {
  const found = SPIKE_MAP.get(id);
  if (!found) {
    throw new Error(`Unknown Phase 0 spike ID: ${id}`);
  }
  return found;
}

export function listSpikesByCategory(category: SpikeCategory): readonly SpikeDefinition[] {
  return SPIKE_REGISTRY.filter((s) => s.category === category);
}

async function buildUnhandledErrorRecord(
  def: SpikeDefinition,
  ctx: SpikeRuntimeContext,
  startedAtMs: number,
  err: unknown
): Promise<SpikeRunRecord> {
  const message = err instanceof Error ? err.message : String(err);
  const stack = err instanceof Error ? (err.stack ?? null) : null;
  const environment = await ctx.inspectEnvironment().catch(() => ({
    executionMode: ctx.executionMode,
    platform: ctx.host.navigatorLike.platform ?? "unknown",
    userAgent: ctx.host.navigatorLike.userAgent ?? "unknown",
    chromeMajor: null,
    readiness: "unknown" as const,
    envReasons: [],
    capabilities: {
      promptApiAvailable: false,
      promptApiMeasureInputUsage: false,
      trustedTypesAvailable: false,
      workerAvailable: false,
      firebaseConfigPresent: false,
      recaptchaSiteKeyPresent: false,
      missingCloudFields: [],
    },
    firebaseSdkVersion: "unknown",
    pdfJsVersion: "unknown",
    domPurifyVersion: "unknown",
    collectedAtIso: new Date(ctx.host.nowMs()).toISOString(),
  }));

  return buildSpikeResultRecord({
    def,
    executionMode: ctx.executionMode,
    environment,
    status: "FAIL",
    primaryRecommended: false,
    summary: `${def.spikeId} threw an unhandled error: ${message}`,
    metrics: {
      unhandledError: message,
    },
    rawSamples: [
      {
        error: message,
        stack,
      },
    ],
    startedAtMs,
    finishedAtMs: ctx.host.nowMs(),
  });
}

export async function runSpike(
  id: Phase0SpikeId,
  ctx: SpikeRuntimeContext,
  options?: SpikeRunOptions
): Promise<SpikeRunRecord> {
  const def = getSpikeDefinition(id);
  const startedAtMs = ctx.host.nowMs();
  try {
    return await def.run(ctx, options);
  } catch (err) {
    return buildUnhandledErrorRecord(def, ctx, startedAtMs, err);
  }
}

export async function runSpikeSuite(
  ids: readonly Phase0SpikeId[],
  ctx: SpikeRuntimeContext,
  options?: SpikeRunOptions
): Promise<SpikeRunRecord[]> {
  const records: SpikeRunRecord[] = [];
  for (const id of ids) {
    const def = getSpikeDefinition(id);
    const startedAtMs = ctx.host.nowMs();
    try {
      records.push(await def.run(ctx, options));
    } catch (err) {
      records.push(await buildUnhandledErrorRecord(def, ctx, startedAtMs, err));
    }
  }
  return records;
}
