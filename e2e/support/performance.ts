import assert from 'node:assert/strict'
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { adb } from '@giejay/android-e2e-runner/adb'

const udid = process.env.E2E_UDID || undefined
export const build = process.env.E2E_OPTIMIZED === '1' ? 'optimized' : 'debug'
const appPackage = 'nl.giejay.android.tv.immich.' + build
const outputDir = path.resolve('reports', 'performance', build, process.env.PERF_TRIAL || '1')

export type FrameStats = {
  frames: number
  jankyFrames: number
  jankPercent: number
  p95FrameMs: number
  p99FrameMs: number
}

export type PerformanceSample = {
  name: string
  round: number
  responseMs: number[]
  frames: FrameStats
  pssKb: number | null
}

/** Gfxinfo reports window rendering, not hardware-decoder video frame drops. */
export function resetFrameStats(): void {
  adb(udid, 'shell', 'dumpsys', 'gfxinfo', appPackage, 'reset')
}

function metric(raw: string, expression: RegExp): number {
  const match = expression.exec(raw)
  assert.ok(match, 'Missing gfxinfo metric: ' + expression)
  return Number(match[1].replaceAll(',', ''))
}

export function readFrameStats(name: string, round: number): FrameStats {
  const raw = adb(udid, 'shell', 'dumpsys', 'gfxinfo', appPackage)
  mkdirSync(outputDir, { recursive: true })
  writeFileSync(path.join(outputDir, name + '-' + round + '-gfxinfo.txt'), raw)
  const frames = metric(raw, /Total frames rendered:\s*([\d,]+)/)
  const jankyFrames = metric(raw, /Janky frames:\s*([\d,]+)/)
  assert.ok(frames >= 10, 'Not enough rendered frames to compare: ' + frames)
  assert.ok(jankyFrames <= frames)
  return {
    frames,
    jankyFrames,
    jankPercent: 100 * jankyFrames / frames,
    p95FrameMs: metric(raw, /95th percentile:\s*([\d.]+)ms/),
    p99FrameMs: metric(raw, /99th percentile:\s*([\d.]+)ms/),
  }
}

export function readMemoryKb(name: string, round: number): number | null {
  const raw = adb(udid, 'shell', 'dumpsys', 'meminfo', appPackage)
  writeFileSync(path.join(outputDir, name + '-' + round + '-meminfo.txt'), raw)
  const match = /TOTAL PSS:\s*([\d,]+)/.exec(raw)
  return match ? Number(match[1].replaceAll(',', '')) : null
}

export function savePerformance(samples: PerformanceSample[]): void {
  assert.equal(samples.length, 6, 'Expected three measured rounds per journey')
  mkdirSync(outputDir, { recursive: true })
  writeFileSync(path.join(outputDir, 'samples.json'), JSON.stringify({ build, samples }, null, 2) + '\n')
  console.log('[performance] ' + JSON.stringify({ build, samples }))
}
