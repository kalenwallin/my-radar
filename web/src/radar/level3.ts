// NEXRAD Level 3 radial products (8-bit base reflectivity, hydrometeor classification).
// A port of the readers in the app's SimpleRadarNowcast.

import bz2 from 'bz2'

export const REFLECTIVITY_PRODUCT_CODE = 94
export const CLASSIFICATION_PRODUCT_CODE = 165

export type Header = { lat: number; lon: number; timeMillis: number; productCode: number }

// One decoded scan: 8-bit values by radial and range bin.
export type Scan = {
  header: Header
  radials: number
  bins: number
  // length of each range bin
  binKm: number
  // values[radial * bins + bin]
  data: Uint8Array
  // tenths of a degree of compass azimuth -> the radial covering it
  azimuthIndex: Uint16Array
  // compass azimuth at the middle of each radial, degrees
  centerAzimuth: Float32Array
}

// offset of the product description block, just past the 0xFFFF divider that follows the
// text (WMO) header and the message header
function descriptionOffset(view: DataView): number {
  let offset = 0
  while (offset + 2 <= view.byteLength) {
    if (view.getInt16(offset) === -1) {
      return offset + 2
    }
    offset += 2
  }
  return -1
}

export function readHeader(bytes: Uint8Array): Header | null {
  try {
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
    const start = descriptionOffset(view)
    if (start < 0) {
      return null
    }
    const lat = view.getInt32(start) / 1000
    const lon = view.getInt32(start + 4) / 1000
    const productCode = view.getUint16(start + 10)
    const date = view.getUint16(start + 20)
    const time = view.getInt32(start + 22)
    return { lat, lon, productCode, timeMillis: ((date - 1) * 86400 + time) * 1000 }
  } catch {
    return null
  }
}

// Null if the file isn't a readable scan of the wanted product.
export function readScan(bytes: Uint8Array, productCode: number): Scan | null {
  const header = readHeader(bytes)
  if (header === null || header.productCode !== productCode) {
    return null
  }
  try {
    const outer = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
    // the symbology block (bzip2) starts 100 bytes into the description block
    const compressed = bytes.subarray(descriptionOffset(outer) + 100)
    const raw = bz2.decompress(compressed)
    const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength)
    const bins = view.getUint16(20)
    const radials = view.getUint16(28)
    if (bins < 1 || bins > 2000 || radials < 1 || radials > 1000) {
      return null
    }
    const data = new Uint8Array(radials * bins)
    const azimuths = new Float32Array(radials)
    let offset = 30
    for (let radial = 0; radial < radials; radial++) {
      const count = view.getUint16(offset)
      azimuths[radial] = view.getUint16(offset + 2) / 10
      offset += 6
      const keep = Math.min(count, bins)
      data.set(raw.subarray(offset, offset + keep), radial * bins)
      offset += count
    }
    const widths = new Float32Array(radials)
    const centerAzimuth = new Float32Array(radials)
    for (let radial = 0; radial < radials; radial++) {
      const width = (azimuths[(radial + 1) % radials] - azimuths[radial] + 360) % 360
      widths[radial] = width > 0 && width <= 5 ? width : 1
      centerAzimuth[radial] = (azimuths[radial] + widths[radial] / 2) % 360
    }
    return { header, radials, bins, binKm: 1, data, azimuthIndex: azimuthTable(azimuths, widths), centerAzimuth }
  } catch {
    return null
  }
}

function azimuthTable(azimuths: Float32Array, widths: Float32Array): Uint16Array {
  const table = new Int32Array(3600).fill(-1)
  for (let radial = 0; radial < azimuths.length; radial++) {
    const start = Math.round(azimuths[radial] * 10)
    const span = Math.max(1, Math.round(widths[radial] * 10))
    for (let k = 0; k < span; k++) {
      table[(start + k + 3600) % 3600] = radial
    }
  }
  // any gaps take the radial before them
  let last = 0
  for (let k = table.length - 1; k >= 0; k--) {
    if (table[k] >= 0) {
      last = table[k]
      break
    }
  }
  const out = new Uint16Array(3600)
  for (let k = 0; k < table.length; k++) {
    if (table[k] >= 0) {
      last = table[k]
    }
    out[k] = last
  }
  return out
}

// value at a point x km east and y km north of the radar (0 = no echo)
export function valueAt(scan: Scan, x: number, y: number): number {
  const bin = Math.floor(Math.sqrt(x * x + y * y) / scan.binKm)
  if (bin >= scan.bins) {
    return 0
  }
  let azimuth = (Math.atan2(x, y) * 180) / Math.PI
  if (azimuth < 0) {
    azimuth += 360
  }
  return scan.data[scan.azimuthIndex[Math.floor(azimuth * 10) % 3600] * scan.bins + bin]
}

// The same scan with COARSE_BINS range bins merged into each one, a quarter of the memory: enough
// for radars far from the middle of the map. A merged bin has an echo when at least half of its
// bins do.
const COARSE_BINS = 4

export function coarsen(scan: Scan): Scan {
  const bins = Math.floor(scan.bins / COARSE_BINS)
  const data = new Uint8Array(scan.radials * bins)
  for (let radial = 0; radial < scan.radials; radial++) {
    for (let bin = 0; bin < bins; bin++) {
      const start = radial * scan.bins + bin * COARSE_BINS
      let sum = 0
      let echoes = 0
      for (let i = start; i < start + COARSE_BINS; i++) {
        // 0 and 1 are no echo and range folded
        if (scan.data[i] >= 2) {
          sum += scan.data[i]
          echoes += 1
        }
      }
      if (echoes * 2 >= COARSE_BINS) {
        data[radial * bins + bin] = Math.round(sum / echoes)
      }
    }
  }
  return { ...scan, bins, binKm: scan.binKm * COARSE_BINS, data }
}

// Rows of the picture the renderer draws: one per half degree of compass azimuth.
export const GRID_ROWS = 720

// values is laid out like scan.data (the scan itself, or a forecast made from it)
export function toGrid(scan: Scan, values: Uint8Array): Uint8Array {
  const grid = new Uint8Array(GRID_ROWS * scan.bins)
  for (let row = 0; row < GRID_ROWS; row++) {
    const radial = scan.azimuthIndex[row * 5 + 2]
    grid.set(values.subarray(radial * scan.bins, (radial + 1) * scan.bins), row * scan.bins)
  }
  return grid
}

export function isFrom(header: Header, site: { lat: number; lon: number }): boolean {
  return Math.abs(header.lat - site.lat) < 0.1 && Math.abs(header.lon - site.lon) < 0.1
}
