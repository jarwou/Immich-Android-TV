const PREVIEW_REQUEUE_AFTER_MS = 30_000

/** Recover a missing asynchronously generated fixture preview once, not after every poll. */
export function shouldRequeuePreview(status: number, elapsedMs: number, alreadyQueued: boolean): boolean {
  return !alreadyQueued && status === 404 && elapsedMs >= PREVIEW_REQUEUE_AFTER_MS
}

/** Immich v4 asset job requests use assetIds, not the bulk-delete ids field. */
export function previewRequeueRequest(assetId: string) {
  return { assetIds: [assetId], name: 'regenerate-thumbnail' }
}
