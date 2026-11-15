// Hides radar echoes that aren't rain or snow. A port of the app's SimpleRadarEchoFilter.
//
// In clear air each radar shows a ring of light echoes around itself: birds, bats and insects
// plus ground clutter. The radar's hydrometeor classification (product 165) labels every range
// bin as biological, ground clutter, rain, snow, hail and so on. The labels are noisy from bin
// to bin, so each base reflectivity bin (1 degree by 1 km) is judged by its neighborhood: it is
// hidden when, within NEIGHBORHOOD_DEGREES and NEIGHBORHOOD_KM of it, bins labeled biological or
// clutter outnumber bins labeled as precipitation. Where nothing is labeled, echoes are kept.

import type { Header, Scan } from './level3.ts'

const ROWS = 360
const RANGE_KM = 460
// classification range bins are 0.25 km
const BINS_PER_KM = 4
const NEIGHBORHOOD_DEGREES = 2
const NEIGHBORHOOD_KM = 2
const MAX_TIME_DIFFERENCE_MS = 10 * 60 * 1000

// classification codes; 0 (no data), 140 (unknown) and 150 (range folded) count as neither
const BIOLOGICAL = 10
const GROUND_CLUTTER = 20
const FIRST_PRECIPITATION = 30 // ice crystals
const LAST_PRECIPITATION = 130 // hail

export type EchoFilter = { header: Header; hidden: Uint8Array }

const rowOf = (azimuth: number) => ((Math.floor(azimuth) % ROWS) + ROWS) % ROWS

export function buildEchoFilter(classification: Scan): EchoFilter {
  const notWeather = new Int32Array(ROWS * RANGE_KM)
  const weather = new Int32Array(ROWS * RANGE_KM)
  const bins = Math.min(classification.bins, RANGE_KM * BINS_PER_KM)
  for (let radial = 0; radial < classification.radials; radial++) {
    const row = rowOf(classification.centerAzimuth[radial]) * RANGE_KM
    for (let bin = 0; bin < bins; bin++) {
      const code = classification.data[radial * classification.bins + bin]
      if (code === BIOLOGICAL || code === GROUND_CLUTTER) {
        notWeather[row + (bin >> 2)] += 1
      } else if (code >= FIRST_PRECIPITATION && code <= LAST_PRECIPITATION) {
        weather[row + (bin >> 2)] += 1
      }
    }
  }
  const nearNotWeather = neighborhoodSums(notWeather)
  const nearWeather = neighborhoodSums(weather)
  const hidden = new Uint8Array(ROWS * RANGE_KM)
  for (let cell = 0; cell < hidden.length; cell++) {
    if (nearNotWeather[cell] > nearWeather[cell]) {
      hidden[cell] = 1
    }
  }
  return { header: classification.header, hidden }
}

// each cell's sum over the cells around it (radials wrap around, range doesn't)
function neighborhoodSums(counts: Int32Array): Int32Array {
  const alongRange = new Int32Array(counts.length)
  for (let row = 0; row < ROWS; row++) {
    const start = row * RANGE_KM
    for (let km = 0; km < RANGE_KM; km++) {
      let sum = 0
      const last = Math.min(RANGE_KM - 1, km + NEIGHBORHOOD_KM)
      for (let k = Math.max(0, km - NEIGHBORHOOD_KM); k <= last; k++) {
        sum += counts[start + k]
      }
      alongRange[start + km] = sum
    }
  }
  const sums = new Int32Array(counts.length)
  for (let row = 0; row < ROWS; row++) {
    for (let km = 0; km < RANGE_KM; km++) {
      let sum = 0
      for (let d = -NEIGHBORHOOD_DEGREES; d <= NEIGHBORHOOD_DEGREES; d++) {
        sum += alongRange[((row + d + ROWS) % ROWS) * RANGE_KM + km]
      }
      sums[row * RANGE_KM + km] = sum
    }
  }
  return sums
}

// Whether a classification can be used for a base reflectivity scan: same radar, and the same
// volume scan or the one next to it (clutter and birds barely move in that time).
export function filterMatches(filter: EchoFilter, scan: Header): boolean {
  return (
    Math.abs(filter.header.lat - scan.lat) < 0.1 &&
    Math.abs(filter.header.lon - scan.lon) < 0.1 &&
    Math.abs(filter.header.timeMillis - scan.timeMillis) <= MAX_TIME_DIFFERENCE_MS
  )
}

// Blank out the hidden echoes of a decoded base reflectivity scan.
export function applyEchoFilter(filter: EchoFilter, scan: Scan): void {
  const bins = Math.min(scan.bins, RANGE_KM)
  for (let radial = 0; radial < scan.radials; radial++) {
    const row = rowOf(scan.centerAzimuth[radial]) * RANGE_KM
    for (let bin = 0; bin < bins; bin++) {
      if (filter.hidden[row + bin] === 1) {
        scan.data[radial * scan.bins + bin] = 0
      }
    }
  }
}
