// Level 3 files from the NWS server, fetched through this site's proxy (the NWS server doesn't
// allow cross-origin requests). The frame helpers are a port of the app's SimpleRadarFrames.

import { siteDirectory } from './sites.ts'

export const REFLECTIVITY = 'p94r0'
export const CLASSIFICATION = '165h0'

// name is the file on the server ("sn.0123"); time is when it was posted, epoch millis
export type Frame = { name: string; timeMillis: number }

const directory = (site: string, product: string) => `/api/nexrad/${product}/${siteDirectory(site)}`

// the server now and then leaves a request hanging
const TIMEOUT_MS = 10_000

// A loop asks for hundreds of files at once. Only this many are fetched at a time, so the timeout
// covers the download and not the wait for a free connection.
const MAX_FETCHES = 8
let fetching = 0
const waiting: (() => void)[] = []

// Fetch and read a file, trying again once if it stalls or the connection fails. Throws after that.
async function get<T>(url: string, read: (response: Response) => Promise<T>, signal?: AbortSignal): Promise<T | null> {
  if (fetching >= MAX_FETCHES) {
    await new Promise<void>((resolve) => waiting.push(resolve))
  } else {
    fetching += 1
  }
  try {
    for (let attempt = 1; ; attempt++) {
      signal?.throwIfAborted()
      const timeout = AbortSignal.timeout(TIMEOUT_MS)
      try {
        const response = await fetch(url, { signal: signal === undefined ? timeout : AbortSignal.any([signal, timeout]) })
        return response.ok ? await read(response) : null
      } catch (error) {
        if (attempt === 2) {
          throw error
        }
      }
    }
  } finally {
    // hand the place to the next one waiting
    const next = waiting.shift()
    if (next === undefined) {
      fetching -= 1
    } else {
      next()
    }
  }
}

// Frames posted at or after sinceMillis, oldest first. Empty if the listing can't be read.
export async function listFrames(site: string, product: string, sinceMillis: number, signal?: AbortSignal): Promise<Frame[]> {
  try {
    const frames = (await get(directory(site, product), (response) => response.json() as Promise<Frame[]>, signal)) ?? []
    return frames.filter((frame) => frame.timeMillis >= sinceMillis).sort((a, b) => a.timeMillis - b.timeMillis)
  } catch {
    return []
  }
}

// name: "sn.last" for the newest scan. Null if nothing was downloaded.
export async function downloadFrame(site: string, product: string, name: string, signal?: AbortSignal): Promise<Uint8Array | null> {
  try {
    const buffer = await get(`${directory(site, product)}/${name}`, (response) => response.arrayBuffer(), signal)
    if (buffer === null) {
      return null
    }
    const bytes = new Uint8Array(buffer)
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
