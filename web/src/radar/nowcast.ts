// Forecast ("future radar") by extrapolation, the way most radar apps do it for the next hour.
// A port of the app's SimpleRadarNowcast:
//
//   1. For each radar, compare its newest scan with one from ~15 minutes earlier (and that one
//      with one ~15 minutes before it). Cut the older scan into 32 km squares and find where
//      each square's pattern of rain/snow went in the newer scan: that gives a motion vector.
//   2. Throw out vectors that disagree with their neighbors (or that are just ground clutter
//      sitting still), then blend the rest into one smooth motion map covering every radar.
//   3. For each future time, every range bin of each radar's newest scan looks upstream along
//      the motion map and takes the value it finds there.
//
// This moves the rain and snow that is there now. It can't predict storms forming, growing or
// dying, so it gets less reliable the further ahead it goes.

import { isFrom, valueAt } from './level3.ts'
import type { Header, Scan } from './level3.ts'

const BIN_KM = 1
const KM_PER_DEGREE_LAT = 110.57
const KM_PER_DEGREE_LON = 111.32

// forecast frames
const STEP_MINUTES = 5
const MAX_LEAD_MINUTES = 60

// don't forecast from a radar picture older than this
const MAX_SCAN_AGE_MINUTES = 20

// scan pairs used to measure motion: about 15 minutes apart
const PAIR_TARGET_MINUTES = 15
const PAIR_MIN_MINUTES = 8
const PAIR_MAX_MINUTES = 25
const PAIRS_PER_RADAR = 2

// a nearby radar's newest scan must be this close in time to the main radar's
const MATCH_MINUTES = 10

// motion matching grid around each radar
const CELL_KM = 4
const GRID_CELLS = 120 // 480 km across
const BLOCK = 8 // cells per side of a matched square (32 km)
const BLOCK_STRIDE = 4
const MAX_SPEED = 2.0 // km per minute (120 km/h)
const MAX_SEARCH = 10 // cells
const MIN_CORRELATION = 0.5
const MIN_ECHO_CELLS = 6
const ECHO_DBZ = 12
const CLUTTER_KM = 30 // skip squares this close to a radar

// quality control of the vectors (km per minute)
const NEIGHBOR_KM = 80
const MAX_DEVIATION = 0.5
const STILL_SPEED = 0.1
const MOVING_SPEED = 0.3
const MIN_VECTORS = 3

// the smooth motion map
const FIELD_SPACING_KM = 16
const FIELD_SIGMA_KM = 40
const FIELD_PRIOR_WEIGHT = 0.05

// a radar's scans from the loop (any order) and where the radar should be
export type RadarScans = { site: { lat: number; lon: number }; scans: Scan[] }

// validTimes[step]; scans[radar] is the scan each radar's frames were made from (null if that
// radar has no forecast); frames[step][radar] the forecast values, laid out like Scan.data
export type Forecast = {
  validTimes: number[]
  scans: (Scan | null)[]
  frames: (Uint8Array | null)[][]
}

type Vector = { x: number; y: number; u: number; v: number; weight: number }

// Forecast frames every STEP_MINUTES from the main radar's newest scan up to an hour from now.
// radars[0] is the main radar. Returns null when there isn't enough moving rain or snow to
// measure motion from (or the data is too old).
export function forecast(radars: RadarScans[], nowMillis: number): Forecast | null {
  // newest scan of each radar, plus older ones to measure motion against
  const chains = radars.map((radar) =>
    pickChain(
      radar.scans
        .filter((scan) => isFrom(scan.header, radar.site))
        .sort((a, b) => a.header.timeMillis - b.header.timeMillis),
    ),
  )
  const mainLatest = chains[0][0]?.header
  if (mainLatest === undefined || nowMillis - mainLatest.timeMillis > MAX_SCAN_AGE_MINUTES * 60_000) {
    return null
  }
  // radars whose newest scan is far off the main radar's are left out
  const scans = chains.map((chain) =>
    chain.length === 0 || Math.abs(chain[0].header.timeMillis - mainLatest.timeMillis) > MATCH_MINUTES * 60_000
      ? []
      : chain,
  )
  if (scans[0].length === 0) {
    return null
  }
  const offsets = scans.map((chain) => (chain.length > 0 ? offsetKm(chain[0].header, mainLatest) : null))
  // motion vectors from every radar, in km east/north of the main radar
  const vectors: Vector[] = []
  scans.forEach((chain, radar) => {
    const offset = offsets[radar]
    if (offset === null) {
      return
    }
    const grids = chain.map(toMotionGrid)
    for (let pair = 0; pair < chain.length - 1; pair++) {
      const minutes = (chain[pair].header.timeMillis - chain[pair + 1].header.timeMillis) / 60_000
      // older pairs count a little less
      matchBlocks(grids[pair + 1], grids[pair], minutes, offset, pair === 0 ? 1.0 : 0.7, vectors)
    }
  })
  const field = motionField(cleanVectors(vectors), scans, offsets)
  if (field === null) {
    return null
  }
  const validTimes: number[] = []
  for (
    let time = mainLatest.timeMillis + STEP_MINUTES * 60_000;
    time <= nowMillis + MAX_LEAD_MINUTES * 60_000 &&
    time - mainLatest.timeMillis <= (MAX_LEAD_MINUTES + MAX_SCAN_AGE_MINUTES) * 60_000;
    time += STEP_MINUTES * 60_000
  ) {
    validTimes.push(time)
  }
  if (validTimes.length === 0) {
    return null
  }
  const perRadar = scans.map((chain, radar) => {
    const scan = chain[0]
    const offset = offsets[radar]
    if (scan === undefined || offset === null) {
      return null
    }
    return advect(
      scan,
      offset,
      field,
      validTimes.map((time) => (time - scan.header.timeMillis) / 60_000),
    )
  })
  return {
    validTimes,
    scans: scans.map((chain) => chain[0] ?? null),
    frames: validTimes.map((_, step) => perRadar.map((frames) => frames?.[step] ?? null)),
  }
}

// newest first: the newest scan, then ones roughly PAIR_TARGET_MINUTES apart before it
function pickChain(sorted: Scan[]): Scan[] {
  if (sorted.length === 0) {
    return []
  }
  const chain = [sorted[sorted.length - 1]]
  while (chain.length <= PAIRS_PER_RADAR) {
    const newer = chain[chain.length - 1].header.timeMillis
    let best: Scan | null = null
    let bestDistance = Infinity
    for (const scan of sorted) {
      const gap = (newer - scan.header.timeMillis) / 60_000
      if (gap >= PAIR_MIN_MINUTES && gap <= PAIR_MAX_MINUTES && Math.abs(gap - PAIR_TARGET_MINUTES) < bestDistance) {
        best = scan
        bestDistance = Math.abs(gap - PAIR_TARGET_MINUTES)
      }
    }
    if (best === null) {
      break
    }
    chain.push(best)
  }
  return chain
}

// where a radar is, in km east and north of the main radar
function offsetKm(header: Header, main: Header): [number, number] {
  const meanLat = (((header.lat + main.lat) / 2) * Math.PI) / 180
  return [
    (header.lon - main.lon) * KM_PER_DEGREE_LON * Math.cos(meanLat),
    (header.lat - main.lat) * KM_PER_DEGREE_LAT,
  ]
}

//
// Motion
//

// GRID_CELLS x GRID_CELLS cells around the radar (row 0 furthest south), each the average of
// four samples of reflectivity above ECHO_DBZ (no echo = 0).
function toMotionGrid(scan: Scan): Float32Array {
  const grid = new Float32Array(GRID_CELLS * GRID_CELLS)
  const half = GRID_CELLS / 2
  for (let row = 0; row < GRID_CELLS; row++) {
    for (let column = 0; column < GRID_CELLS; column++) {
      let sum = 0
      for (let sub = 0; sub < 4; sub++) {
        const x = (column - half + 0.25 + 0.5 * (sub % 2)) * CELL_KM
        const y = (row - half + 0.25 + 0.5 * (sub >> 1)) * CELL_KM
        const value = valueAt(scan, x, y)
        if (value >= 2) {
          sum += Math.max(0, value / 2 - 32 - ECHO_DBZ)
        }
      }
      grid[row * GRID_CELLS + column] = sum / 4
    }
  }
  return grid
}

// Find where each square of `older` moved to in `newer` (best correlation within the distance
// it could have traveled) and add a vector for each confident match.
function matchBlocks(
  older: Float32Array,
  newer: Float32Array,
  minutes: number,
  offset: [number, number],
  weight: number,
  out: Vector[],
): void {
  if (minutes < PAIR_MIN_MINUTES - 1 || minutes > PAIR_MAX_MINUTES + 1) {
    return
  }
  const n = GRID_CELLS
  const search = Math.min(MAX_SEARCH, Math.ceil((MAX_SPEED * minutes) / CELL_KM))
  const side = 2 * search + 1
  const scores = new Float32Array(side * side)
  const count = BLOCK * BLOCK
  for (let top = 0; top + BLOCK <= n; top += BLOCK_STRIDE) {
    for (let left = 0; left + BLOCK <= n; left += BLOCK_STRIDE) {
      const centerX = (left + BLOCK / 2 - n / 2) * CELL_KM
      const centerY = (top + BLOCK / 2 - n / 2) * CELL_KM
      if (Math.hypot(centerX, centerY) < CLUTTER_KM) {
        continue
      }
      let sumA = 0
      let sumAA = 0
      let echoes = 0
      for (let j = 0; j < BLOCK; j++) {
        const rowStart = (top + j) * n + left
        for (let i = 0; i < BLOCK; i++) {
          const a = older[rowStart + i]
          sumA += a
          sumAA += a * a
          if (a > 0) {
            echoes += 1
          }
        }
      }
      const varianceA = sumAA - (sumA * sumA) / count
      if (echoes < MIN_ECHO_CELLS || varianceA <= 1e-3) {
        continue
      }
      let best = -2
      let bestIndex = -1
      for (let dy = -search; dy <= search; dy++) {
        for (let dx = -search; dx <= search; dx++) {
          const index = (dy + search) * side + dx + search
          const shiftedLeft = left + dx
          const shiftedTop = top + dy
          let score = -2
          if (shiftedLeft >= 0 && shiftedTop >= 0 && shiftedLeft + BLOCK <= n && shiftedTop + BLOCK <= n) {
            let sumB = 0
            let sumBB = 0
            let sumAB = 0
            for (let j = 0; j < BLOCK; j++) {
              const rowA = (top + j) * n + left
              const rowB = (shiftedTop + j) * n + shiftedLeft
              for (let i = 0; i < BLOCK; i++) {
                const a = older[rowA + i]
                const b = newer[rowB + i]
                sumB += b
                sumBB += b * b
                sumAB += a * b
              }
            }
            const varianceB = sumBB - (sumB * sumB) / count
            if (varianceB > 1e-3) {
              score = (sumAB - (sumA * sumB) / count) / Math.sqrt(varianceA * varianceB)
            }
          }
          scores[index] = score
          if (score > best) {
            best = score
            bestIndex = index
          }
        }
      }
      const bestDx = (bestIndex % side) - search
      const bestDy = Math.floor(bestIndex / side) - search
      // a best match on the edge of the search area means the real one may be further away
      if (best >= MIN_CORRELATION && Math.abs(bestDx) < search && Math.abs(bestDy) < search) {
        const moveX = bestDx + peakOffset(scores[bestIndex - 1], best, scores[bestIndex + 1])
        const moveY = bestDy + peakOffset(scores[bestIndex - side], best, scores[bestIndex + side])
        out.push({
          x: offset[0] + centerX,
          y: offset[1] + centerY,
          u: (moveX * CELL_KM) / minutes,
          v: (moveY * CELL_KM) / minutes,
          weight: best * weight,
        })
      }
    }
  }
}

// sub-cell position of a correlation peak from a parabola through it and its neighbors
function peakOffset(before: number, peak: number, after: number): number {
  if (before < -1.5 || after < -1.5) {
    return 0
  }
  const curvature = before - 2 * peak + after
  return curvature < 0 ? Math.min(0.5, Math.max(-0.5, (before - after) / (2 * curvature))) : 0
}

const bucketKey = (column: number, row: number) => `${column},${row}`

function bucketsOf(vectors: Vector[], originX: number, originY: number, size: number): Map<string, Vector[]> {
  const buckets = new Map<string, Vector[]>()
  for (const vector of vectors) {
    const key = bucketKey(
      Math.floor(Math.trunc(vector.x - originX) / size),
      Math.floor(Math.trunc(vector.y - originY) / size),
    )
    const bucket = buckets.get(key)
    if (bucket === undefined) {
      buckets.set(key, [vector])
    } else {
      bucket.push(vector)
    }
  }
  return buckets
}

// Drop vectors that disagree with the ones around them, and still ones (ground clutter) when
// everything else is moving.
function cleanVectors(vectors: Vector[]): Vector[] {
  if (vectors.length < MIN_VECTORS) {
    return vectors
  }
  const buckets = bucketsOf(vectors, 0, 0, NEIGHBOR_KM)
  const consistent = vectors.filter((vector) => {
    const column = Math.floor(Math.trunc(vector.x) / NEIGHBOR_KM)
    const row = Math.floor(Math.trunc(vector.y) / NEIGHBOR_KM)
    const near: Vector[] = []
    for (let dRow = -1; dRow <= 1; dRow++) {
      for (let dColumn = -1; dColumn <= 1; dColumn++) {
        for (const other of buckets.get(bucketKey(column + dColumn, row + dRow)) ?? []) {
          if (other !== vector && Math.hypot(other.x - vector.x, other.y - vector.y) <= NEIGHBOR_KM) {
            near.push(other)
          }
        }
      }
    }
    if (near.length < 3) {
      return true
    }
    const u = weightedMedian(near, (it) => it.u)
    const v = weightedMedian(near, (it) => it.v)
    return Math.hypot(vector.u - u, vector.v - v) <= MAX_DEVIATION
  })
  if (consistent.length < MIN_VECTORS) {
    return consistent
  }
  const u = weightedMedian(consistent, (it) => it.u)
  const v = weightedMedian(consistent, (it) => it.v)
  return Math.hypot(u, v) >= MOVING_SPEED
    ? consistent.filter((it) => Math.hypot(it.u, it.v) >= STILL_SPEED)
    : consistent
}

function weightedMedian(vectors: Vector[], value: (vector: Vector) => number): number {
  const sorted = [...vectors].sort((a, b) => value(a) - value(b))
  const half = sorted.reduce((sum, it) => sum + it.weight, 0) / 2
  let total = 0
  for (const vector of sorted) {
    total += vector.weight
    if (total >= half) {
      return value(vector)
    }
  }
  return value(sorted[sorted.length - 1])
}

// motion in km per minute (east, north) on a regular grid, sampled with bilinear interpolation
type MotionField = {
  originX: number
  originY: number
  columns: number
  rows: number
  u: Float32Array
  v: Float32Array
}

// Smooth motion map over all the radars: a Gaussian-weighted average of nearby vectors,
// leaning towards the overall motion where there are few or none.
function motionField(vectors: Vector[], scans: Scan[][], offsets: ([number, number] | null)[]): MotionField | null {
  if (vectors.length < MIN_VECTORS) {
    return null
  }
  const overallU = weightedMedian(vectors, (it) => it.u)
  const overallV = weightedMedian(vectors, (it) => it.v)
  let minX = Infinity
  let minY = Infinity
  let maxX = -Infinity
  let maxY = -Infinity
  scans.forEach((chain, radar) => {
    const offset = offsets[radar]
    if (chain.length === 0 || offset === null) {
      return
    }
    const reach = chain[0].bins * BIN_KM
    minX = Math.min(minX, offset[0] - reach)
    minY = Math.min(minY, offset[1] - reach)
    maxX = Math.max(maxX, offset[0] + reach)
    maxY = Math.max(maxY, offset[1] + reach)
  })
  const columns = Math.ceil((maxX - minX) / FIELD_SPACING_KM) + 1
  const rows = Math.ceil((maxY - minY) / FIELD_SPACING_KM) + 1
  const u = new Float32Array(columns * rows)
  const v = new Float32Array(columns * rows)
  const reach = 3 * FIELD_SIGMA_KM
  const twoSigmaSquared = 2 * FIELD_SIGMA_KM * FIELD_SIGMA_KM
  const buckets = bucketsOf(vectors, minX, minY, reach)
  for (let row = 0; row < rows; row++) {
    const y = minY + row * FIELD_SPACING_KM
    for (let column = 0; column < columns; column++) {
      const x = minX + column * FIELD_SPACING_KM
      let sumU = FIELD_PRIOR_WEIGHT * overallU
      let sumV = FIELD_PRIOR_WEIGHT * overallV
      let sumWeight = FIELD_PRIOR_WEIGHT
      const bucketColumn = Math.floor(Math.trunc(x - minX) / reach)
      const bucketRow = Math.floor(Math.trunc(y - minY) / reach)
      for (let dRow = -1; dRow <= 1; dRow++) {
        for (let dColumn = -1; dColumn <= 1; dColumn++) {
          for (const vector of buckets.get(bucketKey(bucketColumn + dColumn, bucketRow + dRow)) ?? []) {
            const dx = vector.x - x
            const dy = vector.y - y
            const distanceSquared = dx * dx + dy * dy
            if (distanceSquared < reach * reach) {
              const weight = vector.weight * Math.exp(-distanceSquared / twoSigmaSquared)
              sumU += weight * vector.u
              sumV += weight * vector.v
              sumWeight += weight
            }
          }
        }
      }
      u[row * columns + column] = sumU / sumWeight
      v[row * columns + column] = sumV / sumWeight
    }
  }
  return { originX: minX, originY: minY, columns, rows, u, v }
}

function sampleField(field: MotionField, x: number, y: number, out: Float32Array): void {
  const fx = Math.min(field.columns - 1.001, Math.max(0, (x - field.originX) / FIELD_SPACING_KM))
  const fy = Math.min(field.rows - 1.001, Math.max(0, (y - field.originY) / FIELD_SPACING_KM))
  const column = Math.floor(fx)
  const row = Math.floor(fy)
  const tx = fx - column
  const ty = fy - row
  const i00 = row * field.columns + column
  const i10 = i00 + 1
  const i01 = i00 + field.columns
  const i11 = i01 + 1
  const { u, v } = field
  out[0] = (u[i00] * (1 - tx) + u[i10] * tx) * (1 - ty) + (u[i01] * (1 - tx) + u[i11] * tx) * ty
  out[1] = (v[i00] * (1 - tx) + v[i10] * tx) * (1 - ty) + (v[i01] * (1 - tx) + v[i11] * tx) * ty
}

// One forecast per lead time (minutes after the scan): each bin takes the value found upstream
// along the motion at its position.
function advect(scan: Scan, offset: [number, number], field: MotionField, leads: number[]): Uint8Array[] {
  const size = scan.radials * scan.bins
  const east = new Float32Array(scan.radials)
  const north = new Float32Array(scan.radials)
  for (let radial = 0; radial < scan.radials; radial++) {
    const azimuth = (scan.centerAzimuth[radial] * Math.PI) / 180
    east[radial] = Math.sin(azimuth)
    north[radial] = Math.cos(azimuth)
  }
  // the motion at each bin doesn't change with lead time
  const us = new Float32Array(size)
  const vs = new Float32Array(size)
  const motion = new Float32Array(2)
  for (let radial = 0; radial < scan.radials; radial++) {
    for (let bin = 0; bin < scan.bins; bin++) {
      const index = radial * scan.bins + bin
      const range = (bin + 0.5) * BIN_KM
      sampleField(field, range * east[radial] + offset[0], range * north[radial] + offset[1], motion)
      us[index] = motion[0]
      vs[index] = motion[1]
    }
  }
  return leads.map((lead) => {
    const out = new Uint8Array(size)
    for (let radial = 0; radial < scan.radials; radial++) {
      for (let bin = 0; bin < scan.bins; bin++) {
        const index = radial * scan.bins + bin
        const range = (bin + 0.5) * BIN_KM
        out[index] = valueAt(scan, range * east[radial] - us[index] * lead, range * north[radial] - vs[index] * lead)
      }
    }
    return out
  })
}
