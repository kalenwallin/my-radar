// Alerts from api.weather.gov (which allows requests straight from the browser).
//
//  - Storm-based warnings (tornado, severe thunderstorm, flash flood, snow squall) come with
//    their own outline and are drawn as colored outlines, like the app's warning polygons.
//  - Watches and zone-based warnings are issued for whole counties or forecast zones, so the
//    API gives zone codes (UGC, e.g. NEZ052 or NEC055) instead of an outline. They are shaded
//    by zone. A port of the app's SimpleRadarAlerts; zone outlines come from /api/zone, which
//    simplifies and caches them.

import { ringContains } from './geo.ts'

const ALERTS_URL = 'https://api.weather.gov/alerts/active?event='

export type Rgb = readonly [number, number, number]

export type AlertText = {
  headline: string
  area: string
  sender: string
  description: string
  instruction: string
}

// An alert as the alert sheet and the banner show it.
export type AlertInfo = {
  event: string
  color: Rgb
  bannerColor: Rgb
  // 0 if unknown
  endsMillis: number
  url: string
  text: AlertText
}

type Properties = Record<string, unknown>

const string = (properties: Properties, name: string): string => {
  const value = properties[name]
  return typeof value === 'string' ? value : ''
}

// NWS text is hard-wrapped at ~69 columns; keep the paragraphs, drop the wrapping
const reflow = (text: string): string =>
  text
    .trim()
    .split(/\n\s*\n/)
    .map((paragraph) => paragraph.replace(/\s*\n\s*/g, ' ').trim())
    .join('\n\n')

function alertText(properties: Properties): AlertText {
  const parameters = properties.parameters as Record<string, unknown> | undefined
  const headline = (parameters?.NWSheadline as unknown[] | undefined)?.[0]
  return {
    // "...WINTER STORM WARNING REMAINS IN EFFECT UNTIL 6 AM CST SATURDAY..."
    headline: typeof headline === 'string' ? headline : '',
    area: string(properties, 'areaDesc'),
    sender: string(properties, 'senderName'),
    description: reflow(string(properties, 'description')),
    instruction: reflow(string(properties, 'instruction')),
  }
}

const parseTime = (time: string): number => {
  const millis = Date.parse(time)
  return Number.isNaN(millis) ? 0 : millis
}

async function fetchAlerts(events: string[], signal?: AbortSignal): Promise<{ id: string; properties: Properties; geometry: unknown }[] | null> {
  try {
    const response = await fetch(ALERTS_URL + events.map((event) => encodeURIComponent(event)).join(','), {
      signal,
      headers: { Accept: 'application/geo+json' },
    })
    if (!response.ok) {
      return null
    }
    const json = (await response.json()) as { features?: { id?: string; properties?: Properties; geometry?: unknown }[] }
    return (json.features ?? []).map((feature) => ({
      id: feature.id ?? '',
      properties: feature.properties ?? {},
      geometry: feature.geometry ?? null,
    }))
  } catch {
    return null
  }
}

// GeoJSON Polygon / MultiPolygon -> outer rings as lon, lat, lon, lat, ... (holes are ignored)
function outerRings(geometry: unknown): Float64Array[] {
  const shape = geometry as { type?: string; coordinates?: unknown } | null
  if (shape === null || !Array.isArray(shape.coordinates)) {
    return []
  }
  const polygons = shape.type === 'Polygon' ? [shape.coordinates] : shape.type === 'MultiPolygon' ? shape.coordinates : []
  const rings: Float64Array[] = []
  for (const polygon of polygons as number[][][][]) {
    const outer = polygon?.[0]
    if (Array.isArray(outer) && outer.length >= 3) {
      const ring = new Float64Array(outer.length * 2)
      outer.forEach((point, i) => {
        ring[i * 2] = point[0]
        ring[i * 2 + 1] = point[1]
      })
      rings.push(ring)
    }
  }
  return rings
}

//
// Storm-based warnings
//

// Most dangerous first: the banner shows the first one that covers the user. Colors are the
// app's (the NWS map colors) and its banner colors.
const WARNING_KINDS: ReadonlyArray<{ event: string; color: Rgb; bannerColor: Rgb }> = [
  { event: 'Tornado Warning', color: [243, 85, 243], bannerColor: [198, 40, 40] },
  { event: 'Severe Thunderstorm Warning', color: [255, 255, 0], bannerColor: [230, 81, 0] },
  { event: 'Snow Squall Warning', color: [199, 21, 133], bannerColor: [106, 27, 154] },
  { event: 'Flash Flood Warning', color: [0, 255, 0], bannerColor: [27, 94, 32] },
]

export type StormWarning = AlertInfo & { priority: number; rings: Float64Array[] }

// "O.NEW.KOAX.TO.W.0012.261115T2130Z-261115T2215Z": still running and not expired / cancelled
function isVtecCurrent(vtec: string, now: number): boolean {
  if (vtec.startsWith('O.EXP') || vtec.startsWith('O.CAN')) {
    return false
  }
  const end = /-(\d{2})(\d{2})(\d{2})T(\d{2})(\d{2})Z/.exec(vtec)
  if (end === null) {
    return true
  }
  const [, year, month, day, hour, minute] = end
  // "000000T0000Z" means until further notice
  if (year === '00' && month === '00') {
    return true
  }
  return now < Date.UTC(2000 + Number(year), Number(month) - 1, Number(day), Number(hour), Number(minute))
}

// Null if the download failed (keep showing what was there).
export async function fetchStormWarnings(signal?: AbortSignal): Promise<StormWarning[] | null> {
  const features = await fetchAlerts(
    WARNING_KINDS.map((kind) => kind.event),
    signal,
  )
  if (features === null) {
    return null
  }
  const now = Date.now()
  const warnings: StormWarning[] = []
  for (const feature of features) {
    const priority = WARNING_KINDS.findIndex((kind) => kind.event === string(feature.properties, 'event'))
    const rings = outerRings(feature.geometry)
    const parameters = feature.properties.parameters as Record<string, unknown> | undefined
    const vtec = (parameters?.VTEC as unknown[] | undefined)?.[0]
    if (priority < 0 || rings.length === 0 || (typeof vtec === 'string' && !isVtecCurrent(vtec, now))) {
      continue
    }
    const kind = WARNING_KINDS[priority]
    warnings.push({
      event: kind.event,
      color: kind.color,
      bannerColor: kind.bannerColor,
      endsMillis: parseTime(string(feature.properties, 'expires')),
      url: feature.id,
      text: alertText(feature.properties),
      priority,
      rings,
    })
  }
  return warnings.sort((a, b) => a.priority - b.priority)
}

//
// Watches and zone-based warnings
//

// NWS hazard map colors (https://www.weather.gov/help-map). Lowest priority first: that's the
// draw order, so where alerts overlap the more serious one ends up on top.
const AREA_KINDS: ReadonlyArray<{ event: string; color: Rgb; bannerColor: Rgb }> = [
  { event: 'Flood Watch', color: [46, 139, 87], bannerColor: [27, 94, 32] },
  { event: 'Winter Storm Watch', color: [70, 130, 180], bannerColor: [40, 85, 130] },
  { event: 'Severe Thunderstorm Watch', color: [219, 112, 147], bannerColor: [160, 60, 95] },
  { event: 'Tornado Watch', color: [255, 255, 0], bannerColor: [140, 110, 0] },
  { event: 'Ice Storm Warning', color: [139, 0, 139], bannerColor: [123, 31, 162] },
  { event: 'Winter Storm Warning', color: [255, 105, 180], bannerColor: [194, 24, 91] },
  { event: 'Blizzard Warning', color: [255, 69, 0], bannerColor: [216, 67, 21] },
]

export const FILL_STRENGTH = 0.3

// rings are the outer boundaries of the alert's zones
export type AreaAlert = AlertInfo & { ordinal: number; rings: Float64Array[] }

const zoneShapes = new Map<string, Promise<Float64Array[]>>()

// Outline of one county ("NEC055") or forecast zone ("NEZ052"); empty if it can't be loaded.
function zoneShape(code: string): Promise<Float64Array[]> {
  let shape = zoneShapes.get(code)
  if (shape === undefined) {
    shape = (async () => {
      const response = await fetch(`/api/zone/${code}`)
      if (!response.ok) {
        throw new Error(`zone ${code}: ${response.status}`)
      }
      const json = (await response.json()) as { rings: number[][] }
      return json.rings.map((ring) => Float64Array.from(ring))
    })().catch(() => {
      // try again next time
      zoneShapes.delete(code)
      return []
    })
    zoneShapes.set(code, shape)
  }
  return shape
}

async function pooled<T>(items: T[], limit: number, work: (item: T) => Promise<void>): Promise<void> {
  let next = 0
  await Promise.all(
    Array.from({ length: Math.min(limit, items.length) }, async () => {
      while (next < items.length) {
        await work(items[next++])
      }
    }),
  )
}

// Active watches / zone-based warnings for the given states (2-letter codes), with the outlines
// of their zones, lowest priority first. Null if the download failed.
export async function fetchAreaAlerts(states: Set<string>, signal?: AbortSignal): Promise<AreaAlert[] | null> {
  const features = await fetchAlerts(
    AREA_KINDS.map((kind) => kind.event),
    signal,
  )
  if (features === null) {
    return null
  }
  const now = Date.now()
  const parsed: { alert: AreaAlert; codes: string[] }[] = []
  for (const feature of features) {
    const properties = feature.properties
    const ordinal = AREA_KINDS.findIndex((kind) => kind.event === string(properties, 'event'))
    if (ordinal < 0 || string(properties, 'status') !== 'Actual' || string(properties, 'messageType') === 'Cancel') {
      continue
    }
    const endsMillis = parseTime(string(properties, 'ends') || string(properties, 'expires'))
    if (endsMillis !== 0 && endsMillis < now) {
      continue
    }
    const ugc = (properties.geocode as Record<string, unknown> | undefined)?.UGC
    const codes = (Array.isArray(ugc) ? (ugc as unknown[]) : []).filter(
      (code): code is string =>
        typeof code === 'string' && code.length === 6 && states.has(code.slice(0, 2)) && (code[2] === 'C' || code[2] === 'Z'),
    )
    if (codes.length > 0) {
      const kind = AREA_KINDS[ordinal]
      parsed.push({
        alert: {
          event: kind.event,
          color: kind.color,
          bannerColor: kind.bannerColor,
          endsMillis,
          url: feature.id,
          text: alertText(properties),
          ordinal,
          rings: [],
        },
        codes,
      })
    }
  }
  const shapes = new Map<string, Float64Array[]>()
  await pooled([...new Set(parsed.flatMap((it) => it.codes))], 8, async (code) => {
    shapes.set(code, await zoneShape(code))
  })
  if (signal?.aborted) {
    return null
  }
  return parsed
    .map(({ alert, codes }) => ({ ...alert, rings: codes.flatMap((code) => shapes.get(code) ?? []) }))
    .filter((alert) => alert.rings.length > 0)
    .sort((a, b) => a.ordinal - b.ordinal)
}

//
// Lookups
//

const covers = (rings: Float64Array[], lat: number, lon: number) => rings.some((ring) => ringContains(ring, lat, lon))

// Everything in effect at a point: storm-based warnings (the most urgent) first, then watches /
// zone-based warnings, most serious first.
export function alertsAt(warnings: StormWarning[], areas: AreaAlert[], lat: number, lon: number): AlertInfo[] {
  return [
    ...warnings.filter((warning) => covers(warning.rings, lat, lon)),
    ...[...areas].reverse().filter((alert) => covers(alert.rings, lat, lon)),
  ]
}

// the kinds of area alerts on the map, most serious first, for the color key
export function activeKinds(areas: AreaAlert[]): { event: string; color: Rgb }[] {
  const seen = new Map<number, { event: string; color: Rgb }>()
  for (const alert of areas) {
    seen.set(alert.ordinal, { event: alert.event, color: alert.color })
  }
  return [...seen.entries()].sort((a, b) => b[0] - a[0]).map(([, kind]) => kind)
}

//
// Drawing
//

// Ear clipping for a simple polygon (no holes). Returns vertex indices, 3 per triangle.
export function triangulate(xs: ArrayLike<number>, ys: ArrayLike<number>): number[] {
  let n = xs.length
  // drop a closing point that repeats the first
  if (n > 3 && xs[0] === xs[n - 1] && ys[0] === ys[n - 1]) {
    n -= 1
  }
  if (n < 3) {
    return []
  }
  let area = 0
  for (let i = 0; i < n; i++) {
    const j = (i + 1) % n
    area += xs[i] * ys[j] - xs[j] * ys[i]
  }
  const remaining = Array.from({ length: n }, (_, i) => (area > 0 ? i : n - 1 - i))
  const triangles: number[] = []
  let i = 0
  let misses = 0
  while (remaining.length > 3) {
    const size = remaining.length
    const a = remaining[(i + size - 1) % size]
    const b = remaining[i % size]
    const c = remaining[(i + 1) % size]
    if (isEar(a, b, c, remaining, xs, ys)) {
      triangles.push(a, b, c)
      remaining.splice(i % size, 1)
      misses = 0
      if (i >= remaining.length) {
        i = 0
      }
    } else {
      i = (i + 1) % size
      misses += 1
      if (misses > size) {
        // degenerate leftovers (self-touching after simplification): fan them
        for (let k = 1; k < remaining.length - 1; k++) {
          triangles.push(remaining[0], remaining[k], remaining[k + 1])
        }
        return triangles
      }
    }
  }
  triangles.push(...remaining)
  return triangles
}

function isEar(a: number, b: number, c: number, remaining: number[], xs: ArrayLike<number>, ys: ArrayLike<number>): boolean {
  const cross = (xs[b] - xs[a]) * (ys[c] - ys[b]) - (ys[b] - ys[a]) * (xs[c] - xs[b])
  if (cross <= 0) {
    return false
  }
  for (const p of remaining) {
    if (p === a || p === b || p === c) {
      continue
    }
    if ((xs[p] === xs[a] && ys[p] === ys[a]) || (xs[p] === xs[b] && ys[p] === ys[b]) || (xs[p] === xs[c] && ys[p] === ys[c])) {
      continue
    }
    const d1 = (xs[p] - xs[b]) * (ys[a] - ys[b]) - (xs[a] - xs[b]) * (ys[p] - ys[b])
    const d2 = (xs[p] - xs[c]) * (ys[b] - ys[c]) - (xs[b] - xs[c]) * (ys[p] - ys[c])
    const d3 = (xs[p] - xs[a]) * (ys[c] - ys[a]) - (xs[c] - xs[a]) * (ys[p] - ys[a])
    const hasNegative = d1 < 0 || d2 < 0 || d3 < 0
    const hasPositive = d1 > 0 || d2 > 0 || d3 > 0
    if (!(hasNegative && hasPositive)) {
      return false
    }
  }
  return true
}
