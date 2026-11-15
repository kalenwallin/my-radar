// Map math shared by the renderer and the data code.
//
// World coordinates: x is degrees east, y is "Mercator degrees" north (equal to the latitude
// near the equator, 180 at the top of the web map). A web map tile is a square in these.

export type LatLon = { lat: number; lon: number }

export const KM_PER_DEGREE = 111.32

export function mercatorDegrees(lat: number): number {
  return (180 / Math.PI) * Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360))
}

export function latitudeOf(mercatorY: number): number {
  return (360 / Math.PI) * Math.atan(Math.exp((mercatorY * Math.PI) / 180)) - 90
}

// Degrees of world coordinates per km at a latitude (Mercator stretches by 1 / cos(latitude)).
export function worldDegreesPerKm(lat: number): number {
  return 1 / (KM_PER_DEGREE * Math.cos((lat * Math.PI) / 180))
}

// Great-circle distance in miles (same formula the app uses).
export function distanceMiles(a: LatLon, b: LatLon): number {
  const rad = Math.PI / 180
  const cosine =
    Math.sin(a.lat * rad) * Math.sin(b.lat * rad) +
    Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.cos((a.lon - b.lon) * rad)
  return (Math.acos(Math.min(1, Math.max(-1, cosine))) / rad) * 60 * 1.1515
}

// ring: lon, lat, lon, lat, ...
export function ringContains(ring: ArrayLike<number>, lat: number, lon: number): boolean {
  let inside = false
  const n = ring.length / 2
  for (let i = 0, j = n - 1; i < n; j = i++) {
    const xi = ring[i * 2]
    const yi = ring[i * 2 + 1]
    const xj = ring[j * 2]
    const yj = ring[j * 2 + 1]
    if (yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) {
      inside = !inside
    }
  }
  return inside
}
