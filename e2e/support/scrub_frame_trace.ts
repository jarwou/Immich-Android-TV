import assert from 'node:assert/strict'
import { adb } from '@giejay/android-e2e-runner/adb'
import { eventually } from '@giejay/android-e2e-runner/ui'
import { log } from '@giejay/android-e2e-runner/log'

const TAG = 'VideoScrubPreview'

export interface RenderedPreview {
  ptsUs: number
  releaseUs: number
}

interface HoldTrace {
  id: string
  previews: RenderedPreview[]
}

function traceLogs(): string {
  return adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', `${TAG}:D`)
}

/** A completed hold only includes decoded frames scheduled for surface release before key-up. */
function latestHoldTrace(logs: string): HoldTrace | undefined {
  const end = [...logs.matchAll(/end id=(\d+) at=(\d+)/g)].at(-1)
  if (!end) return undefined
  const [, id, endTime] = end
  if (!logs.includes(`begin id=${id}`)) return undefined
  const began = Number(id)
  const ended = Number(endTime)
  const previews: RenderedPreview[] = []
  for (const [, frameId, pts, callbackTime, releaseTime] of logs.matchAll(
    /frame id=(\d+) pts=(-?\d+) at=(\d+) release=(-?\d+)/g,
  )) {
    const releaseUs = Number(releaseTime)
    const ptsUs = Number(pts)
    if (frameId !== id || Number(callbackTime) > ended || releaseUs < began || releaseUs > ended) continue
    if (previews.at(-1)?.ptsUs !== ptsUs) previews.push({ ptsUs, releaseUs })
  }
  return { id, previews }
}

/**
 * Enable playback-thread instrumentation just for the test. Capturing full screenshots during a
 * 2.4-second hold previously took up to 1.3 seconds per capture on CI, both starving the decoder
 * and making a five-frame assertion mathematically impossible.
 */
export async function traceHeldFrames(key: string, durationMs: number): Promise<RenderedPreview[]> {
  const udid = process.env.E2E_UDID || undefined
  adb(udid, 'shell', 'setprop', `log.tag.${TAG}`, 'DEBUG')
  try {
    const previousId = latestHoldTrace(traceLogs())?.id
    adb(udid, 'shell', 'input', 'keyevent', '--duration', String(durationMs), key)
    await eventually('a fresh renderer trace exists for the completed remote hold', async () => {
      const trace = latestHoldTrace(traceLogs())
      return trace !== undefined && trace.id !== previousId
    }, 5_000)
    const trace = latestHoldTrace(traceLogs())
    assert.ok(trace && trace.id !== previousId, 'No renderer trace for the remote hold')
    log(`hold renderer releases: ${trace.previews.map(frame => `${frame.ptsUs}@${frame.releaseUs}`).join(',')}`)
    return trace.previews
  } finally {
    adb(udid, 'shell', 'setprop', `log.tag.${TAG}`, 'INFO')
  }
}
