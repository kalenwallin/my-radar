import { SITE_ROWS } from './sitesData.ts'
import { distanceMiles } from './geo.ts'
import type { LatLon } from './geo.ts'

export type Site = { code: string; name: string; lat: number; lon: number }
export type SiteDistance = Site & { distance: number }

export const SITES: ReadonlyArray<Site> = SITE_ROWS.map(([code, name, lat, lon]) => ({ code, name, lat, lon }))

const byCode = new Map(SITES.map((site) => [site.code, site]))

export function getSite(code: string): Site | undefined {
  return byCode.get(code)
}

// Nearest radars first; distance in whole miles like the app shows it.
export function nearestSites(location: LatLon, count: number): SiteDistance[] {
  return SITES.map((site) => atDistance(site, location))
    .sort((a, b) => a.distance - b.distance)
    .slice(0, count)
}

export function atDistance(site: Site, location: LatLon): SiteDistance {
  return { ...site, distance: Math.round(distanceMiles(location, site)) }
}

// "NE, Omaha" -> "Omaha, NE"
export function friendlyName(code: string): string {
  const parts = (byCode.get(code)?.name ?? '').split(', ')
  return parts.length === 2 ? `${parts[1]}, ${parts[0]}` : code
}

// two-letter state of a site ("NE")
export function siteState(site: Site): string {
  return site.name.split(',')[0].trim()
}

const PACIFIC = new Set(['HKI', 'HMO', 'HKM', 'HWA', 'APD', 'ACG', 'AIH', 'AHG', 'AKC', 'ABC', 'AEC', 'GUA'])

// the ICAO id the NWS server files a site under ("koax")
export function siteDirectory(code: string): string {
  const prefix = code === 'JUA' ? 't' : PACIFIC.has(code) ? 'p' : 'k'
  return prefix + code.toLowerCase()
}
