import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

export type StressClip = { name: string; duration: number; rate: string; encoder: 'libx264' | 'libx265' }
const encode = promisify(execFile)

/** Real moving fixtures; keep the event loop free to process HTTP idle-socket closes
 * during long encodes before the following multipart upload. */
export async function generateStressClip(
  clip: StressClip, output: string, preparedCodec?: 'h264' | 'hevc',
): Promise<void> {
  const encoder = preparedCodec === 'h264' ? 'libx264' : preparedCodec === 'hevc' ? 'libx265' : clip.encoder
  const extra = encoder === 'libx265'
    ? ['-x265-params', 'pools=2:frame-threads=2:log-level=error', '-tag:v', 'hvc1']
    : []
  const scale = preparedCodec ? '1920:1080' : '3840:2160'
  const bitrate = preparedCodec
    ? ['-b:v', '3104k', '-maxrate', '4500k', '-bufsize', '9000k', '-bf', '7', '-refs', '5', '-g', clip.rate === '60000/1001' ? '120' : '60']
    : ['-b:v', '14M', '-maxrate', '18M', '-bufsize', '36M']
  // Upscale a moving 720p pattern to exercise 4K decoding without the expense of
  // synthesising every source pixel procedurally.
  await encode('ffmpeg', [
    '-hide_banner', '-loglevel', 'error', '-y',
    '-f', 'lavfi', '-i', `testsrc2=size=1280x720:rate=${clip.rate}:duration=${clip.duration}`,
    '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo',
    '-vf', `scale=${scale}:flags=fast_bilinear,setsar=1`,
    '-c:v', encoder, '-preset', preparedCodec ? 'veryfast' : 'ultrafast', '-threads', '4', ...extra,
    ...bitrate, '-pix_fmt', 'yuv420p',
    '-c:a', 'aac', '-shortest', '-movflags', '+faststart', output,
  ], { timeout: 300_000 })
}
