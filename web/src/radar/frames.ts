// Level 3 files from the NWS server, fetched through this site's proxy (the NWS server doesn't
// allow cross-origin requests). The frame helpers are a port of the app's SimpleRadarFrames.

import { siteDirectory } from './sites.ts'

export const REFLECTIVITY = 'p94r0'
export const CLASSIFICATION = '165h0'

// name is the file on the server ("sn.0123"); time is when it was posted, epoch millis
export type Frame = { name: string; timeMillis: number }

const directory = (site: string, product: string) => `/api/nexrad/${product}/${siteDirectory(site)}`

// Frames posted at or after sinceMillis, oldest first. Empty if the listing can't be read.
export async function listFrames(site: string, product: string, sinceMillis: number, signal?: AbortSignal): Promise<Frame[]> {
  try {
    const response = await fetch(directory(site, product), { signal })
    if (!response.ok) {
      return []
    }
    const frames = (await response.json()) as Frame[]
    return frames.filter((frame) => frame.timeMillis >= sinceMillis).sort((a, b) => a.timeMillis - b.timeMillis)
  } catch {
    return []
  }
}

// name: "sn.last" for the newest scan. Null if nothing was downloaded.
export async function downloadFrame(site: string, product: string, name: string, signal?: AbortSignal): Promise<Uint8Array | null> {
  try {
    const response = await fetch(`${directory(site, product)}/${name}`, { signal })
    if (!response.ok) {
      return null
    }
    const bytes = new Uint8Array(await response.arrayBuffer())
    return bytes.length > 0 ? bytes : null
  } catch {
    return null
  }
}

// Keep at most maxCount frames, evenly spaced and always including the newest.
export function thinFrames(frames: Frame[], maxCount: number): Frame[] {
  if (frames.length <= maxCount) {
    return frames
  }
  const last = frames.length - 1
  const picked: Frame[] = []
  for (let i = 0; i < maxCount; i++) {
    const frame = frames[last - Math.floor((last * (maxCount - 1 - i)) / (maxCount - 1))]
    if (!picked.includes(frame)) {
      picked.push(frame)
    }
  }
  return picked
}

// The frame closest in time to timeMillis, if one is within toleranceMillis.
export function closestFrame(frames: Frame[], timeMillis: number, toleranceMillis: number): Frame | null {
  let best: Frame | null = null
  for (const frame of frames) {
    if (best === null || Math.abs(frame.timeMillis - timeMillis) < Math.abs(best.timeMillis - timeMillis)) {
      best = frame
    }
  }
  return best !== null && Math.abs(best.timeMillis - timeMillis) <= toleranceMillis ? best : null
}
