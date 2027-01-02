import assert from 'node:assert/strict'
import { createServer, request, type IncomingMessage, type ServerResponse } from 'node:http'
import { log } from '@giejay/android-e2e-runner/log'

type CachedResponse = { bytes: Buffer; contentType: string }
export type CachedAsset = { basePath: string; sessionPath: string; files: Map<string, CachedResponse>; availabilityMs?: Map<string, number> }
export type RecordedAsset = CachedAsset & { availabilityMs: Map<string, number> }

async function download(url: URL, headers: Record<string, string>): Promise<Buffer> {
  const response = await fetch(url, { headers, signal: AbortSignal.timeout(35_000) })
  assert.ok(response.ok, `HLS capture HTTP ${response.status} for ${url.pathname}`)
  return Buffer.from(await response.arrayBuffer())
}

/** Record the actual Immich-generated HLS bytes and close its transcode session. */
export async function captureAsset(serverUrl: string, assetId: string, apiKey: string): Promise<RecordedAsset> {
  const base = new URL(`/api/assets/${assetId}/video/stream/`, serverUrl)
  const headers = { 'x-api-key': apiKey }
  const files = new Map<string, CachedResponse>()
  const availabilityMs = new Map<string, number>()
  const masterUrl = new URL('main.m3u8', base)
  const deadline = Date.now() + 45_000
  let master: string | undefined
  let start = 0
  let masterReady = 0
  while (Date.now() < deadline) {
    const requestStart = performance.now()
    const response = await fetch(masterUrl, { headers, signal: AbortSignal.timeout(20_000) })
    const body = await response.text()
    if (response.ok) {
      master = body
      // Exclude upload/metadata provisioning retries; include the successful HTTP request.
      start = requestStart
      masterReady = performance.now() - start
      break
    }
    assert.ok(response.status === 404 && body.includes('metadata'), `Master HTTP ${response.status}`)
    await new Promise(resolve => setTimeout(resolve, 1000))
  }
  const variant = master?.split('\n').map(line => line.trim())
    .find(line => /^[0-9a-f-]{36}\/\d+\/playlist\.m3u8$/.test(line))
  assert.ok(typeof master === 'string' && master.startsWith('#EXTM3U') && variant, 'HLS master was not ready')
  const session = new URL(variant.split('/')[0], base)
  const variantUrl = new URL(variant, base)
  const variantBase = new URL('.', variantUrl)
  const store = (url: URL, bytes: Buffer, contentType: string, ready = performance.now() - start) => {
    files.set(url.pathname, { bytes, contentType })
    availabilityMs.set(url.pathname, ready)
  }
  const playlistType = 'application/vnd.apple.mpegurl'
  try {
    store(masterUrl, Buffer.from(master), playlistType, masterReady)
    const media = await download(variantUrl, { ...headers, 'x-immich-hls-pos': '0' })
    store(variantUrl, media, playlistType)
    const playlist = media.toString()
    assert.ok(playlist.includes('#EXT-X-ENDLIST'), 'Expected a finite HLS playlist')
    const segments = playlist.split('\n').map(line => line.trim()).filter(line => /^seg_\d+\.m4s$/.test(line))
    assert.ok(segments.length > 0, 'Expected at least one media segment')
    const initUrl = new URL('init.mp4', variantBase)
    const init = await download(initUrl, { ...headers, 'x-immich-hls-init-segment': '0' })
    assert.ok(init.includes(Buffer.from('ftyp')), 'Invalid init segment')
    store(initUrl, init, 'video/mp4')
    for (const name of segments) {
      const url = new URL(name, variantBase)
      const bytes = await download(url, headers)
      assert.ok(bytes.includes(Buffer.from('moof')), `Invalid media segment ${name}`)
      store(url, bytes, 'video/mp4')
    }
    log(`Completed HLS capture: ${segments.length} segments in ${Math.round(performance.now() - start)} ms`)
  } finally {
    const closed = await fetch(session, { method: 'DELETE', headers, signal: AbortSignal.timeout(15_000) })
    assert.ok(closed.ok, `Could not release captured stream: HTTP ${closed.status}`)
  }
  return { basePath: base.pathname, sessionPath: session.pathname, files, availabilityMs }
}

function serveCached(req: IncomingMessage, res: ServerResponse, file: CachedResponse) {
  const { bytes, contentType } = file
  const headers: Record<string, string | number> = { 'Content-Type': contentType, 'Accept-Ranges': 'bytes' }
  let body = bytes
  let status = 200
  if (req.headers.range) {
    const range = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range)
    const first = range ? Number(range[1]) : -1
    const last = range && range[2] ? Math.min(Number(range[2]), bytes.length - 1) : bytes.length - 1
    if (first < 0 || first > last || first >= bytes.length) {
      res.writeHead(416, { 'Content-Range': `bytes */${bytes.length}` }).end()
      return
    }
    body = bytes.subarray(first, last + 1)
    status = 206
    headers['Content-Range'] = `bytes ${first}-${last}/${bytes.length}`
  }
  headers['Content-Length'] = body.length
  res.writeHead(status, headers).end(req.method === 'HEAD' ? undefined : body)
}

export type CachedHlsProxy = {
  port: number
  segmentHits: Map<string, number>
  requestedAssets: ReadonlySet<string>
  originalRequests: ReadonlySet<string>
  close: () => Promise<void>
}

/** A loopback-only test proxy; all non-HLS requests still go to the real isolated Immich server. */
export async function startCachedHlsProxy(serverUrl: string, assetIds: string[], apiKey: string, segmentIntervalMs = 0): Promise<CachedHlsProxy> {
  const assets: CachedAsset[] = []
  for (const id of assetIds) assets.push(await captureAsset(serverUrl, id, apiKey))
  return startPreparedHlsProxy(serverUrl, assets, segmentIntervalMs)
}

/** Serve prepared fixture bytes using the same HTTP paths, pacing and forwarding as recorded HLS. */
export async function startPreparedHlsProxy(
  serverUrl: string, assets: CachedAsset[], segmentIntervalMs = 0, replayRecordedTiming = false,
  nativeFailure?: 'error' | 'stall',
): Promise<CachedHlsProxy> {
  const segmentHits = new Map(assets.map(asset => [asset.basePath, 0]))
  const requestedAssets = new Set<string>()
  const originalRequests = new Set<string>()
  assert.ok(Number.isFinite(segmentIntervalMs) && segmentIntervalMs >= 0, 'Invalid segment interval')
  if (replayRecordedTiming) {
    assert.ok(assets.every(asset => [...asset.files.keys()].every(name => {
      const ready = asset.availabilityMs?.get(name)
      return ready !== undefined && Number.isFinite(ready) && ready >= 0
    })), 'Recorded HLS is missing a response availability time')
  }
  // Approximate sequential segment production with independent clocks for each clip.
  // The recorded bytes stay identical; no encoder runs during playback.
  const sessionStarts = new Map<string, number>()
  const upstream = new URL(serverUrl)
  const server = createServer((req, res) => {
    const url = new URL(req.url ?? '/', upstream)
    if (url.origin !== upstream.origin) {
      res.writeHead(400).end()
      return
    }
    const original = assets.find(value => url.pathname === value.basePath.replace(/\/video\/stream\/$/, '/original'))
    if (original && req.method === 'GET') {
      originalRequests.add(original.basePath)
      if (nativeFailure === 'error') { res.writeHead(404).end(); return }
      if (nativeFailure === 'stall') return // Deliberately no bytes until the player cancels the request.
    }
    const asset = assets.find(value => url.pathname.startsWith(value.basePath))
    if (asset) {
      if (req.method === 'DELETE' && url.pathname === asset.sessionPath) {
        sessionStarts.delete(asset.basePath)
        res.writeHead(204).end()
        return
      }
      const file = asset.files.get(url.pathname)
      if (!file || (req.method !== 'GET' && req.method !== 'HEAD')) {
        res.writeHead(404).end()
        return
      }
      if (req.method === 'GET') {
        requestedAssets.add(asset.basePath)
        if (!sessionStarts.has(asset.basePath)) sessionStarts.set(asset.basePath, performance.now())
      }
      const segment = /\/seg_(\d+)\.m4s$/.exec(url.pathname)
      const readyIndex = segment ? Number(segment[1]) + 1 : url.pathname.endsWith('/init.mp4') ? 1 : 0
      // Replay the observed HTTP availability schedule when supplied; other controls
      // keep their existing fixed segment pacing and acceptance assertions.
      const readyAt = replayRecordedTiming ? asset.availabilityMs!.get(url.pathname)! : readyIndex * segmentIntervalMs
      const delay = Math.max(0, (sessionStarts.get(asset.basePath) ?? performance.now()) +
        readyAt - performance.now())
      const respond = () => {
        if (res.destroyed || res.writableEnded) return
        if (req.method === 'GET' && segment) {
          segmentHits.set(asset.basePath, (segmentHits.get(asset.basePath) ?? 0) + 1)
        }
        serveCached(req, res, file)
      }
      if (delay > 0) {
        const timer = setTimeout(respond, delay)
        res.once('close', () => clearTimeout(timer))
      } else respond()
      return
    }
    // Stream unchanged requests and responses; never buffer normal Immich traffic.
    const forward = request(url, { method: req.method, headers: { ...req.headers, host: upstream.host } }, incoming => {
      res.writeHead(incoming.statusCode ?? 502, incoming.headers)
      incoming.pipe(res)
    })
    forward.on('error', () => {
      if (!res.headersSent) res.writeHead(502)
      res.end()
    })
    res.on('close', () => { if (!res.writableEnded) forward.destroy() })
    req.pipe(forward)
  })
  await new Promise<void>((resolve, reject) => server.once('error', reject).listen(0, '127.0.0.1', resolve))
  const address = server.address()
  assert.ok(address && typeof address !== 'string', 'Proxy did not bind a local port')
  return {
    port: address.port,
    segmentHits,
    requestedAssets,
    originalRequests,
    close: () => new Promise<void>((resolve, reject) => {
      server.close(error => error ? reject(error) : resolve())
      server.closeAllConnections()
    }),
  }
}
