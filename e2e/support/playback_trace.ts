import assert from 'node:assert/strict'

export interface PlaybackSample {
  player: string
  wallMs: number
  mediaMs: number
  durationMs: number
  bufferedMs: number
  state: number
}

export function parsePlaybackWindow(logs: string, id: string): PlaybackSample[] {
  const begin = logs.lastIndexOf(`begin-${id}`)
  const end = logs.indexOf(`end-${id}`, begin)
  assert.ok(begin >= 0 && end > begin, 'Missing playback trace markers')
  const window = logs.slice(begin, end)
  const samples: PlaybackSample[] = []
  for (const [, player, wall, media, duration, buffered, state] of window.matchAll(
    /sample player=(-?\d+) wall=(\d+) media=(\d+) duration=(\d+) buffered=(\d+) state=(\d+)/g,
  )) {
    const sample = { player, wallMs: Number(wall), mediaMs: Number(media), durationMs: Number(duration),
      bufferedMs: Number(buffered), state: Number(state) }
    if (sample.wallMs !== samples.at(-1)?.wallMs) samples.push(sample)
  }
  assert.ok(samples.length >= 4, 'Too few on-device playback samples')
  assert.ok(samples.every(s => s.player === samples[0].player && s.durationMs === samples[0].durationMs),
    'Playback changed clips within the measurement window')
  for (let i = 1; i < samples.length; i++) {
    assert.ok(samples[i].wallMs > samples[i - 1].wallMs, 'Playback trace clock did not advance')
    assert.ok(samples[i].mediaMs >= samples[i - 1].mediaMs, 'Playback seeked backwards during the measurement')
  }
  return samples
}

export function measurePlaybackWindow(samples: PlaybackSample[]) {
  const first = samples[0]
  const last = samples.at(-1)!
  const spanMs = last.wallMs - first.wallMs
  let lastMovement = first.wallMs
  let longestStall = 0
  let maxSampleGap = 0
  for (let i = 1; i < samples.length; i++) {
    const sample = samples[i]
    const previous = samples[i - 1]
    maxSampleGap = Math.max(maxSampleGap, sample.wallMs - previous.wallMs)
    if (sample.mediaMs > previous.mediaMs) lastMovement = sample.wallMs
    else longestStall = Math.max(longestStall, sample.wallMs - lastMovement)
  }
  return { spanMs, rate: (last.mediaMs - first.mediaMs) / spanMs, longestStall, maxSampleGap }
}
