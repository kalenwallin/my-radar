// Server side (Cloudflare Worker): the NWS data this site relays to the browser.

const RADAR_BASE = 'https://tgftp.nws.noaa.gov/SL.us008001/DF.of/DC.radar'
const ZONES_URL = 'https://api.weather.gov/zones'
// api.weather.gov turns away requests without a user agent
const USER_AGENT = 'radar-web/1.0'

// ~300 m; plenty for county-sized shapes and keeps them small
const SIMPLIFY_DEGREES = 0.003

const PRODUCTS = new Set(['p94r0', '165h0'])
const MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec']

const json = (body: unknown, cacheControl: string, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': cacheControl },
  })

const notFound = () => new Response('Not found', { status: 404, headers: { 'Cache-Control': 'no-store' } })

// path: "p94r0/koax" (the frames on the server), "p94r0/koax/sn.last" or "p94r0/koax/sn.0123"
export async function nexrad(path: string): Promise<Response> {
  const [product, site, file, ...rest] = path.split('/')
  if (rest.length > 0 || !PRODUCTS.has(product) || !/^[a-z]{4}$/.test(site ?? '')) {
    return notFound()
  }
  const directory = `${RADAR_BASE}/DS.${product}/SI.${site}/`
  if (file === undefined || file === '') {
    const response = await fetch(directory)
    if (!response.ok) {
      return notFound()
    }
    // one row of the listing:
    // <a href="sn.0248">sn.0248</a></td><td align="right">14-Nov-2026 09:47  </td>
    const rows = (await response.text()).matchAll(
      /href="(sn\.[0-9]{4})">.*?([0-9]{2})-([A-Za-z]{3})-([0-9]{4}) ([0-9]{2}):([0-9]{2})/g,
    )
    const frames = []
    for (const [, name, day, month, year, hour, minute] of rows) {
      // the listing is in UTC
      frames.push({
        name,
        timeMillis: Date.UTC(Number(year), MONTHS.indexOf(month.toLowerCase()), Number(day), Number(hour), Number(minute)),
      })
    }
    return json(frames, 'public, max-age=20')
  }
  if (!/^sn\.(last|[0-9]{4})$/.test(file)) {
    return notFound()
  }
  const response = await fetch(directory + file)
  if (!response.ok || response.body === null) {
    return notFound()
  }
  return new Response(response.body, {
    headers: {
      'Content-Type': 'application/octet-stream',
      // numbered files are overwritten as the server's counter wraps around (about once a day)
      'Cache-Control': file === 'sn.last' ? 'public, max-age=20' : 'public, max-age=600',
    },
  })
}

// Outline of one county ("NEC055") or forecast zone ("NEZ052"): outer rings as
// [lon, lat, lon, lat, ...], simplified. Zone shapes rarely change, so they are cached for long.
export async function zone(code: string, request: Request): Promise<Response> {
  if (!/^[A-Z]{2}[CZ][0-9]{3}$/.test(code)) {
    return notFound()
  }
  const cache = (globalThis as unknown as { caches?: { default?: Cache } }).caches?.default
  const cacheKey = new Request(new URL(`/api/zone/${code}`, request.url).toString())
  const cached = await cache?.match(cacheKey)
  if (cached) {
    return cached
  }
  const type = code[2] === 'C' ? 'county' : 'forecast'
  const response = await fetch(`${ZONES_URL}/${type}/${code}`, {
    headers: { 'User-Agent': USER_AGENT, Accept: 'application/geo+json' },
  })
  if (!response.ok) {
    return notFound()
  }
  const geometry = ((await response.json()) as { geometry?: { type?: string; coordinates?: unknown } }).geometry
  const coordinates = geometry?.coordinates
  const polygons = (
    !Array.isArray(coordinates) ? [] : geometry?.type === 'Polygon' ? [coordinates] : geometry?.type === 'MultiPolygon' ? coordinates : []
  ) as number[][][][]
  const rings: number[][] = []
  for (const polygon of polygons) {
    // holes are ignored
    const outer = polygon?.[0]
    if (!Array.isArray(outer)) {
      continue
    }
    const simplified = simplify(outer, SIMPLIFY_DEGREES)
    if (simplified.length >= 3) {
      rings.push(simplified.flatMap(([lon, lat]) => [Math.round(lon * 1e4) / 1e4, Math.round(lat * 1e4) / 1e4]))
    }
  }
  const result = json({ rings }, 'public, max-age=604800')
  if (cache) {
    await cache.put(cacheKey, result.clone())
  }
  return result
}

// Douglas-Peucker on lon/lat points
function simplify(points: number[][], tolerance: number): number[][] {
  if (points.length < 4) {
    return points
  }
  const keep = new Uint8Array(points.length)
  keep[0] = 1
  keep[points.length - 1] = 1
  const stack: [number, number][] = [[0, points.length - 1]]
  while (stack.length > 0) {
    const [start, end] = stack.pop()!
    let maxDistance = 0
    let index = -1
    for (let i = start + 1; i < end; i++) {
      const distance = distanceToSegment(points[i], points[start], points[end])
      if (distance > maxDistance) {
        maxDistance = distance
        index = i
      }
    }
    if (index !== -1 && maxDistance > tolerance) {
      keep[index] = 1
      stack.push([start, index], [index, end])
    }
  }
  return points.filter((_, i) => keep[i] === 1)
}

function distanceToSegment(p: number[], a: number[], b: number[]): number {
  const dx = b[0] - a[0]
  const dy = b[1] - a[1]
  const lengthSquared = dx * dx + dy * dy
  if (lengthSquared === 0) {
    return Math.hypot(p[0] - a[0], p[1] - a[1])
  }
  const t = Math.min(1, Math.max(0, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / lengthSquared))
  return Math.hypot(p[0] - (a[0] + t * dx), p[1] - (a[1] + t * dy))
}
