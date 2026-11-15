// The app's default reflectivity colors (CODENH, res/raw/colormaprefcodenh.txt) for the 8-bit
// base reflectivity product: 256 levels in half-dBZ steps starting at -32 dBZ.
// A port of ColorPalette.generate and UtilityNexradColors, so the colors match the app.

const LINES: ReadonlyArray<readonly [number, number, number, number]> = [
  [-20, 64, 64, 80],
  [-6, 100, 100, 130],
  [-5, 31, 42, 104],
  [0, 53, 77, 164],
  [11, 79, 118, 236],
  [12, 3, 101, 31],
  [20, 41, 172, 49],
  [31, 80, 245, 69],
  [32, 255, 247, 39],
  [40, 255, 176, 28],
  [50, 255, 84, 13],
  [63, 188, 0, 0],
  [64, 231, 7, 203],
  [75, 253, 132, 250],
  [76, 190, 158, 245],
  [80, 0, 235, 230],
  [81, 255, 255, 255],
  [95, 255, 255, 255],
]

export const MIN_DBZ = 5
export const MODERATE_DBZ = 30
export const MAX_DBZ = 70

type Rgb = readonly [number, number, number]

// android.graphics.Color.colorToHSV
function toHsv([r, g, b]: Rgb): [number, number, number] {
  const max = Math.max(r, g, b)
  const min = Math.min(r, g, b)
  const delta = max - min
  const value = max / 255
  if (delta === 0) {
    return [0, 0, value]
  }
  let hue: number
  if (r === max) {
    hue = (g - b) / delta
  } else if (g === max) {
    hue = 2 + (b - r) / delta
  } else {
    hue = 4 + (r - g) / delta
  }
  hue *= 60
  if (hue < 0) {
    hue += 360
  }
  return [hue, delta / max, value]
}

// android.graphics.Color.HSVToColor
function fromHsv(h: number, s: number, v: number): Rgb {
  const saturation = Math.min(1, Math.max(0, s))
  const value = Math.min(1, Math.max(0, v))
  const byte = (x: number) => Math.round(x * 255)
  if (saturation === 0) {
    return [byte(value), byte(value), byte(value)]
  }
  const hx = h < 0 || h >= 360 ? 0 : h / 60
  const sector = Math.floor(hx)
  const f = hx - sector
  const p = value * (1 - saturation)
  const q = value * (1 - saturation * f)
  const t = value * (1 - saturation * (1 - f))
  switch (sector) {
    case 0:
      return [byte(value), byte(t), byte(p)]
    case 1:
      return [byte(q), byte(value), byte(p)]
    case 2:
      return [byte(p), byte(value), byte(t)]
    case 3:
      return [byte(p), byte(q), byte(value)]
    case 4:
      return [byte(t), byte(p), byte(value)]
    default:
      return [byte(value), byte(p), byte(q)]
  }
}

function interpolateHue(a: number, b: number, proportion: number): number {
  const diff = b - a
  if (diff > 180 - 0.01) {
    const transformed = (360 - (b - a)) * -1
    return transformed < 0 ? transformed + 360 : transformed
  }
  if (b > a) {
    return Math.abs(a + (b - a) * proportion)
  }
  if (a > 270 && b < 90) {
    return a + (360 - a + b) * proportion
  }
  return a + (b - a) * proportion
}

function interpolateColor(a: Rgb, b: Rgb, proportion: number): Rgb {
  const hsvA = toHsv(a)
  const hsvB = toHsv(b)
  return fromHsv(
    interpolateHue(hsvA[0], hsvB[0], proportion),
    hsvA[1] + (hsvB[1] - hsvA[1]) * proportion,
    hsvA[2] + (hsvB[2] - hsvA[2]) * proportion,
  )
}

// 256 RGBA colors; level 0 (no echo) is transparent
export function buildPalette(): Uint8Array {
  const colors: Rgb[] = []
  const first: Rgb = [LINES[0][1], LINES[0][2], LINES[0][3]]
  for (let dbz = -32; dbz < LINES[0][0]; dbz++) {
    colors.push(first, first)
  }
  LINES.forEach((line, index) => {
    const low: Rgb = [line[1], line[2], line[3]]
    colors.push(low, low)
    if (index < LINES.length - 1) {
      const next = LINES[index + 1]
      const high: Rgb = [next[1], next[2], next[3]]
      const diff = next[0] - line[0]
      for (let j = 1; j < diff; j++) {
        colors.push(
          interpolateColor(low, high, (j * 2 - 1) / (diff * 2)),
          interpolateColor(low, high, (j * 2) / (diff * 2)),
        )
      }
    }
  })
  const out = new Uint8Array(256 * 4)
  for (let level = 1; level < 256; level++) {
    const color = colors[Math.min(level, colors.length - 1)]
    out[level * 4] = color[0]
    out[level * 4 + 1] = color[1]
    out[level * 4 + 2] = color[2]
    out[level * 4 + 3] = 255
  }
  return out
}

// palette level of a reflectivity
export function levelOf(dbz: number): number {
  return Math.min(255, Math.max(0, Math.floor((dbz + 32) * 2)))
}
