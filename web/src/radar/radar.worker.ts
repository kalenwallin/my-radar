// Decoding scans and working out the forecast take long enough to stutter the map, so they run
// here, off the main thread.

import { applyEchoFilter, buildEchoFilter, filterMatches } from './echoFilter.ts'
import { CLASSIFICATION_PRODUCT_CODE, REFLECTIVITY_PRODUCT_CODE, coarsen, readScan } from './level3.ts'
import type { Scan } from './level3.ts'
import { forecast } from './nowcast.ts'
import type { Forecast, RadarScans } from './nowcast.ts'

export type WorkerRequest =
  // classification: the same radar's hydrometeor classification, to hide non-weather echoes with.
  // coarse: merge range bins to save memory.
  | { id: number; type: 'decode'; scan: Uint8Array; classification: Uint8Array | null; coarse: boolean }
  | { id: number; type: 'forecast'; radars: RadarScans[]; nowMillis: number }

export type WorkerResponse = { id: number; scan?: Scan | null; forecast?: Forecast | null }

function decode(bytes: Uint8Array, classification: Uint8Array | null, coarse: boolean): Scan | null {
  const scan = readScan(bytes, REFLECTIVITY_PRODUCT_CODE)
  if (scan !== null && classification !== null) {
    const labels = readScan(classification, CLASSIFICATION_PRODUCT_CODE)
    if (labels !== null) {
      const filter = buildEchoFilter(labels)
      // a classification from another time is ignored: the scan is shown as it is
      if (filterMatches(filter, scan.header)) {
        applyEchoFilter(filter, scan)
      }
    }
  }
  return scan !== null && coarse ? coarsen(scan) : scan
}

self.onmessage = (event: MessageEvent<WorkerRequest>) => {
  const request = event.data
  let response: WorkerResponse
  try {
    response =
      request.type === 'decode'
        ? { id: request.id, scan: decode(request.scan, request.classification, request.coarse) }
        : { id: request.id, forecast: forecast(request.radars, request.nowMillis) }
  } catch {
    response = request.type === 'decode' ? { id: request.id, scan: null } : { id: request.id, forecast: null }
  }
  // hand the data over instead of copying it: a forecast for the whole country is large
  const buffers = [response.scan?.data, ...(response.forecast?.frames.flat() ?? [])].flatMap((values) =>
    values ? [values.buffer] : [],
  )
  self.postMessage(response, { transfer: buffers })
}
