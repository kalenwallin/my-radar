// The radar screen's logic: a port of the app's SimpleRadarActivity.
//
// It shows base reflectivity from the radar nearest to the user with the other radars around
// them drawn underneath, the user's location, warning outlines and shaded alert areas, a loop of
// the past hour that runs on into a forecast for the next hour, and a banner when an alert
// covers the user's location. The React components draw `state` and call the methods here.

import { activeKinds, alertsAt, fetchAreaAlerts, fetchStormWarnings } from './alerts.ts'
import type { AlertInfo, AreaAlert, Rgb, StormWarning } from './alerts.ts'
import { CLASSIFICATION, REFLECTIVITY, closestFrame, downloadFrame, listFrames, thinFrames } from './frames.ts'
import type { Frame } from './frames.ts'
import { mercatorDegrees } from './geo.ts'
import type { LatLon } from './geo.ts'
import { isFrom, toGrid } from './level3.ts'
import type { Scan } from './level3.ts'
import type { Forecast } from './nowcast.ts'
import { MODERATE_DBZ, levelOf } from './palette.ts'
import type { WorkerRequest, WorkerResponse } from './radar.worker.ts'
import { DEFAULT_PX_PER_KM, Renderer, downloadCloudTimes } from './renderer.ts'
import type { GeoLayer, ImageryKind } from './renderer.ts'
import { SITES, atDistance, friendlyName, getSite, nearestSites, siteDirectory, siteState } from './sites.ts'
import type { SiteDistance } from './sites.ts'

// nearby radars drawn under the main one
const MAX_NEIGHBORS = 5
const NEIGHBOR_RANGE_MILES = 250
const NEARBY_SELECTION_COUNT = 20
// With more radars than this selected, this many closest to the middle of the map stay loaded,
// plus every other selected one whose range reaches into view (the whole country, zoomed out).
export const NEAR_RADARS = 20
const RADAR_RANGE_KM = 460
const SCAN_CONCURRENCY = 8
const MAP_SETTLE_MS = 150

// watches / zone warnings are loaded for states with a radar this close to the user
const ALERT_RANGE_MILES = 400
const ALERT_REFRESH_MS = 3 * 60 * 1000

// loop: frames from the main radar over the last hour, each paired with the closest-in-time
// frame from every nearby radar
const LOOP_MS = 60 * 60 * 1000
const MAX_FRAMES = 12
const FRAME_MATCH_MS = 8 * 60 * 1000
// Radars farther from the middle of the map join a loop that is already playing, with scans
// for every other frame and at reduced detail.
const FAR_FRAME_STEP = 2
const FAR_FRAME_MATCH_MS = 13 * 60 * 1000

// a scan's classification is posted about when the scan is (see echoFilter.ts)
const CLASSIFICATION_MATCH_MS = 3 * 60 * 1000

const SPEEDS = [0.5, 1, 2]
export const SPEED_LABELS = ['½×', '1×', '2×']
const FRAME_DELAY_MS = 400

const REFRESH_INTERVAL_MS = 2 * 60 * 1000
// A radar makes a new scan every 4 to 10 minutes. The near ones are checked on every refresh and
// the rest less often, so the whole country isn't downloaded every time.
const NEAR_SCAN_MS = 0.9 * REFRESH_INTERVAL_MS
const FAR_SCAN_MS = 5 * 60 * 1000
// a radar coming back into view shows its last scan until the new one arrives, unless it's too old
const KEEP_SCAN_MS = 15 * 60 * 1000
// a radar that is down keeps serving its last scan, even for days; around the main one it's left out
const MAX_SCAN_AGE_MS = 30 * 60 * 1000
const CLOCK_INTERVAL_MS = 30 * 1000
const OLD_SCAN_MINUTES = 15

// where the map opens before anything is known about the visitor
const DEFAULT_LOCATION: LatLon = { lat: 41.2565, lon: -95.9345 }

// what each "Satellite imagery" choice draws, bottom first
export const IMAGERY_CHOICES: { label: string; kinds: ImageryKind[] }[] = [
  { label: 'None', kinds: [] },
  { label: 'Weather satellite (clouds)', kinds: ['clouds'] },
  { label: 'Aerial map', kinds: ['aerial'] },
  { label: 'Aerial map with clouds', kinds: ['aerial', 'clouds'] },
]

export type LoopMode = 'live' | 'loading' | 'playing' | 'paused'
export type StatusTone = 'normal' | 'warn' | 'forecast'

export type PickerOption = { code: string; id: string; name: string; distance: number; nearby: boolean; selected: boolean }

export type Banner = { title: string; detail: string; color: Rgb; alert: AlertInfo }

export type RadarState = {
  title: string
  status: string
  statusTone: StatusTone
  loopMode: LoopMode
  // frame times, oldest first; frames after `latest` are forecasts
  timeline: { times: number[]; latest: number; current: number } | null
  speedIndex: number
  banner: Banner | null
  alertKey: { event: string; color: Rgb }[]
  showLight: boolean
  showClutter: boolean
  imagery: number
  pickerOptions: PickerOption[]
  // alerts at the place last tapped
  alertSheet: AlertInfo[] | null
  toast: string | null
}

// timeMillis is the main radar's scan time, postedMillis when it was posted; scans[0] is the main
// radar's, then one per other radar (null: that radar has no scan close to this time)
type LoopFrame = { timeMillis: number; postedMillis: number; scans: (Scan | null)[] }

// An open loop: the past hour's frames, then the forecast's once it's ready.
type Loop = {
  // farther radars are added here (and to each frame) as their scans arrive
  sites: string[]
  frames: LoopFrame[]
  // may cover only the first of the sites, until it's worked out again with the added ones
  forecast: Forecast | null
  forecastDone: boolean
  // the radars asked for, including ones that aren't on the map yet
  requested: Set<string>
  // how many of those are still on their way into the loop
  joining: number
  // the frame on screen (-1 before the first)
  index: number
  timer: ReturnType<typeof setTimeout> | null
}

const PREFS = 'simple-radar'

type Prefs = {
  hidden: string[]
  added: string[]
  showLight: boolean
  hideClutter: boolean
  imagery: number
  speed: number
  location: LatLon | null
}

function readPrefs(): Prefs {
  const defaults: Prefs = { hidden: [], added: [], showLight: true, hideClutter: false, imagery: 0, speed: 1, location: null }
  try {
    return { ...defaults, ...(JSON.parse(localStorage.getItem(PREFS) ?? '{}') as Partial<Prefs>) }
  } catch {
    return defaults
  }
}

export function formatTime(millis: number): string {
  return millis === 0 ? '' : new Date(millis).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })
}

// "6:00 AM" today, "tomorrow 6:00 AM", otherwise "Tue 6:00 AM"
export function formatUntil(millis: number): string {
  if (millis === 0) {
    return ''
  }
  const time = formatTime(millis)
  const day = new Date(millis)
  const today = new Date()
  const tomorrow = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 1)
  if (day.toDateString() === today.toDateString()) {
    return time
  }
  if (day.toDateString() === tomorrow.toDateString()) {
    return `tomorrow ${time}`
  }
  return `${day.toLocaleDateString([], { weekday: 'short' })} ${time}`
}

// Run work on each item, a few at a time, until all are done or the signal is aborted.
async function runAll<T>(items: T[], concurrency: number, signal: AbortSignal, work: (item: T) => Promise<void>): Promise<void> {
  const queue = [...items]
  await Promise.all(
    Array.from({ length: Math.min(queue.length, concurrency) }, async () => {
      while (queue.length > 0 && !signal.aborted) {
        await work(queue.shift()!)
      }
    }),
  )
}

const minutesText = (minutes: number) => `${minutes} min`

function minutesAgo(millis: number): string {
  const minutes = Math.floor((Date.now() - millis) / 60_000)
  if (minutes < 1) {
    return 'just now'
  }
  return minutes >= 60 ? 'over an hour ago' : `${minutes} min ago`
}

export class RadarController {
  state: RadarState
  readonly renderer: Renderer

  private readonly listeners = new Set<() => void>()
  private readonly worker: Worker
  private readonly pending = new Map<number, (response: WorkerResponse) => void>()
  private nextRequest = 1
  private prefs = readPrefs()
  private disposed = false

  private userLatLon: LatLon
  private userMovedMap = false
  private mainSite: string
  // farthest first, which is the draw order (closer radars end up on top)
  private neighbors: string[] = []
  // the newest scan of each radar that is or was on the map
  private readonly live = new Map<string, Scan>()
  private latestScanMillis = 0
  private loadFailed = false
  private liveRun: AbortController | null = null
  // when each radar's scan is next worth downloading
  private readonly dueAt = new Map<string, number>()
  private mapSettleTimer: ReturnType<typeof setTimeout> | null = null

  private loop: Loop | null = null
  // identifies the open loop (null: live); results for another loop are dropped
  private loopRun: AbortController | null = null

  private warnings: StormWarning[] = []
  private areas: AreaAlert[] = []
  private areaStates = ''
  private areaLoadedAt = 0
  private alertRun = 0
  private cloudTimesLoading = false

  private refreshTimer: ReturnType<typeof setInterval> | null = null
  private clockTimer: ReturnType<typeof setInterval> | null = null
  private toastTimer: ReturnType<typeof setTimeout> | null = null

  constructor(canvas: HTMLCanvasElement) {
    this.renderer = new Renderer(canvas)
    this.worker = new Worker(new URL('./radar.worker.ts', import.meta.url), { type: 'module' })
    this.worker.onmessage = (event: MessageEvent<WorkerResponse>) => {
      this.pending.get(event.data.id)?.(event.data)
      this.pending.delete(event.data.id)
    }
    this.userLatLon = this.prefs.location ?? DEFAULT_LOCATION
    this.mainSite = nearestSites(this.userLatLon, 1)[0].code
    this.state = {
      title: friendlyName(this.mainSite),
      status: 'Loading radar…',
      statusTone: 'normal',
      loopMode: 'live',
      timeline: null,
      speedIndex: Math.min(SPEEDS.length - 1, Math.max(0, this.prefs.speed)),
      banner: null,
      alertKey: [],
      showLight: this.prefs.showLight,
      showClutter: !this.prefs.hideClutter,
      imagery: Math.min(IMAGERY_CHOICES.length - 1, Math.max(0, this.prefs.imagery)),
      pickerOptions: this.pickerOptions(),
      alertSheet: null,
      toast: null,
    }
    this.renderer.hiddenSites = new Set(this.prefs.hidden)
    this.renderer.imageryKinds = IMAGERY_CHOICES[this.state.imagery].kinds
    this.updateLightPrecipitation()
    this.renderer.setLocation(this.userLatLon.lat, this.userLatLon.lon)
    this.renderer.setView(this.userLatLon.lat, this.userLatLon.lon, DEFAULT_PX_PER_KM)
  }

  start(): void {
    this.loadGeo()
    this.getContent()
    this.locate()
    this.refreshTimer = setInterval(() => {
      if (!document.hidden && this.loopRun === null) {
        this.getContent()
      }
    }, REFRESH_INTERVAL_MS)
    this.clockTimer = setInterval(() => this.updateStatus(), CLOCK_INTERVAL_MS)
    document.addEventListener('visibilitychange', this.onVisibilityChange)
  }

  dispose(): void {
    this.disposed = true
    this.liveRun?.abort()
    clearTimeout(this.mapSettleTimer ?? undefined)
    this.stopLoop()
    document.removeEventListener('visibilitychange', this.onVisibilityChange)
    clearInterval(this.refreshTimer ?? undefined)
    clearInterval(this.clockTimer ?? undefined)
    clearTimeout(this.toastTimer ?? undefined)
    this.worker.terminate()
    this.renderer.dispose()
  }

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  getState = (): RadarState => this.state

  private setState(change: Partial<RadarState>): void {
    if (this.disposed) {
      return
    }
    this.state = { ...this.state, ...change }
    this.listeners.forEach((listener) => listener())
  }

  private savePrefs(change: Partial<Prefs>): void {
    this.prefs = { ...this.prefs, ...change }
    try {
      localStorage.setItem(PREFS, JSON.stringify(this.prefs))
    } catch {
      // private browsing: the choice just isn't remembered
    }
  }

  private showToast(text: string): void {
    this.setState({ toast: text })
    clearTimeout(this.toastTimer ?? undefined)
    this.toastTimer = setTimeout(() => this.setState({ toast: null }), 5000)
  }

  // coming back to the tab: the picture may be many minutes old
  private readonly onVisibilityChange = (): void => {
    if (!document.hidden && this.loopRun === null && Date.now() - this.latestScanMillis > REFRESH_INTERVAL_MS) {
      this.getContent()
    }
  }

  private request(message: WorkerRequest): Promise<WorkerResponse> {
    return new Promise((resolve) => {
      this.pending.set(message.id, resolve)
      this.worker.postMessage(message)
    })
  }

  private async decode(scan: Uint8Array, classification: Uint8Array | null, coarse = false): Promise<Scan | null> {
    return (await this.request({ id: this.nextRequest++, type: 'decode', scan, classification, coarse })).scan ?? null
  }

  private async loadGeo(): Promise<void> {
    // state lines first: they are what makes the map readable
    for (const layer of ['state', 'county', 'highway'] as GeoLayer[]) {
      try {
        const response = await fetch(`/geo/${layer}.bin`)
        if (response.ok && !this.disposed) {
          this.renderer.setGeo(layer, new Float32Array(await response.arrayBuffer()))
        }
      } catch {
        // the map is still usable without this layer
      }
    }
  }

  //
  // Radar
  //

  private updateLightPrecipitation(): void {
    this.renderer.minLevel = this.state.showLight ? 0 : levelOf(MODERATE_DBZ)
    this.renderer.requestRender()
  }

  setShowLight(show: boolean): void {
    this.savePrefs({ showLight: show })
    this.setState({ showLight: show })
    this.updateLightPrecipitation()
  }

  // Hiding them downloads each scan's classification too, which doubles the downloads.
  setShowClutter(show: boolean): void {
    this.savePrefs({ hideClutter: !show })
    this.setState({ showClutter: show })
    // the scans have to be decoded again, so reload the latest ones; an open loop closes
    this.refresh()
  }

  setImagery(choice: number): void {
    this.savePrefs({ imagery: choice })
    this.setState({ imagery: choice })
    this.renderer.imageryKinds = IMAGERY_CHOICES[choice].kinds
    this.renderer.requestRender()
    this.loadCloudTimes(true)
  }

  // Cloud images are requested by time, so find out which times there are (a new one every few minutes).
  private async loadCloudTimes(showFailure = false): Promise<void> {
    if (!this.renderer.imageryKinds.includes('clouds') || this.cloudTimesLoading) {
      return
    }
    this.cloudTimesLoading = true
    const times = await downloadCloudTimes()
    this.cloudTimesLoading = false
    if (times.length > 0) {
      this.renderer.cloudTimes = times
      this.renderer.requestRender()
    } else if (showFailure && this.renderer.cloudTimes.length === 0) {
      this.showToast("Cloud imagery isn't available right now")
    }
  }

  // "Refresh" in the menu: back to live radar with everything reloaded.
  refresh(): void {
    this.dueAt.clear()
    this.closeLoop()
  }

  private getContent(): void {
    if (this.loopRun !== null || this.disposed) {
      return
    }
    this.setState({ title: friendlyName(this.mainSite) })
    if (this.latestScanMillis === 0) {
      this.setState({ status: 'Loading radar…', statusTone: 'normal' })
    }
    this.updateNeighbors()
    this.loadLiveScans()
    this.loadAlerts()
    this.loadCloudTimes()
  }

  // Download the scans that are due, starting in the middle of the map. Scans already on the map
  // stay until then. Cancels downloads still pending from before (they stay due).
  private async loadLiveScans(): Promise<void> {
    this.liveRun?.abort()
    const run = new AbortController()
    this.liveRun = run
    const main = this.mainSite
    const now = Date.now()
    const near = new Set([main, ...this.byMapDistance(this.neighbors).slice(0, NEAR_RADARS - 1)])
    const queue = [...new Set([main, ...this.byMapDistance(this.neighbors)])].filter((code) => (this.dueAt.get(code) ?? 0) <= now)
    await runAll(queue, SCAN_CONCURRENCY, run.signal, async (site) => {
      const latest = await this.loadLatestScan(site, run.signal)
      if (run.signal.aborted) {
        return
      }
      const isDown = latest !== null && site !== main && Date.now() - latest.header.timeMillis > MAX_SCAN_AGE_MS
      const scan = isDown ? null : latest
      // one that failed is tried again soon
      this.dueAt.set(site, Date.now() + (near.has(site) || scan === null ? NEAR_SCAN_MS : FAR_SCAN_MS))
      if (site === main) {
        this.loadFailed = scan === null
        this.latestScanMillis = scan?.header.timeMillis ?? 0
      }
      this.showLive(site, scan)
      this.updateStatus()
    })
  }

  // Download and decode a radar's newest scan (without birds, bugs and ground clutter when
  // those are hidden). Null if it can't be loaded or isn't from that radar.
  private async loadLatestScan(code: string, signal: AbortSignal): Promise<Scan | null> {
    const [bytes, classification] = await Promise.all([
      downloadFrame(code, REFLECTIVITY, 'sn.last', signal),
      this.prefs.hideClutter ? downloadFrame(code, CLASSIFICATION, 'sn.last', signal) : null,
    ])
    if (bytes === null || signal.aborted) {
      return null
    }
    const scan = await this.decode(bytes, classification)
    const site = getSite(code)
    return scan !== null && site !== undefined && scan.header.timeMillis !== 0 && isFrom(scan.header, site) ? scan : null
  }

  private showLive(code: string, scan: Scan | null): void {
    if (scan === null) {
      this.live.delete(code)
    } else {
      this.live.set(code, scan)
    }
    this.showScan(code, scan, scan?.data ?? null)
  }

  // values: laid out like scan.data (the scan's own, or a forecast made from it)
  private showScan(code: string, scan: Scan | null, values: Uint8Array | null): void {
    const site = getSite(code)
    if (scan === null || values === null || site === undefined) {
      this.renderer.setRadar(code, null)
    } else {
      this.renderer.setRadar(code, { lat: site.lat, lon: site.lon, bins: scan.bins, binKm: scan.binKm, grid: toGrid(scan, values) })
    }
  }

  //
  // Nearby radars
  //

  // These six sites (the main radar plus five neighbors) are selected by default.
  private defaultNeighborSites(): SiteDistance[] {
    return nearestSites(this.userLatLon, MAX_NEIGHBORS + 1)
      .filter((site) => site.code !== this.mainSite && site.distance <= NEIGHBOR_RANGE_MILES)
      .slice(0, MAX_NEIGHBORS)
  }

  private siteAtUserDistance(code: string): SiteDistance | null {
    const site = getSite(code)
    return site === undefined ? null : atDistance(site, this.userLatLon)
  }

  private selectedNeighborSites(): SiteDistance[] {
    const sites = new Map<string, SiteDistance>()
    for (const site of this.defaultNeighborSites()) {
      sites.set(site.code, site)
    }
    for (const code of this.prefs.added) {
      const site = this.siteAtUserDistance(code)
      if (site !== null && code !== this.mainSite && !sites.has(code)) {
        sites.set(code, site)
      }
    }
    return [...sites.values()]
  }

  private mapDistanceSquared(site: { lat: number; lon: number }): number {
    const dx = site.lon - this.renderer.centerX
    const dy = mercatorDegrees(site.lat) - this.renderer.centerY
    return dx * dx + dy * dy
  }

  private byMapDistance(codes: string[]): string[] {
    return codes
      .map((code) => ({ code, distance: this.mapDistanceSquared(getSite(code)!) }))
      .sort((a, b) => a.distance - b.distance)
      .map(({ code }) => code)
  }

  private activeNeighborSites(): string[] {
    const selected = this.selectedNeighborSites()
    if (selected.length < NEAR_RADARS) {
      return this.inDrawOrder(selected.map((site) => site.code))
    }
    const visible = selected.map((site) => site.code).filter((code) => !this.renderer.hiddenSites.has(code))
    return this.inDrawOrder(
      this.byMapDistance(visible).filter((code, index) => {
        const site = getSite(code)!
        return index < NEAR_RADARS - 1 || this.renderer.isInView(site.lat, site.lon, RADAR_RANGE_KM)
      }),
    )
  }

  // farthest from the user first, so closer radars end up on top
  private inDrawOrder(codes: string[]): string[] {
    const distances = new Map(codes.map((code) => [code, this.siteAtUserDistance(code)?.distance ?? 0]))
    return [...codes].sort((a, b) => distances.get(b)! - distances.get(a)!)
  }

  // Keep the selected radars for this part of the map. Returns true if the layers changed.
  // During a loop, radars are only added: the ones already in it keep playing.
  private updateNeighbors(): boolean {
    let sites = this.activeNeighborSites()
    if (this.loopRun !== null) {
      sites = this.inDrawOrder([...new Set([...this.neighbors, ...sites])])
    }
    const order = [...sites, this.mainSite]
    const before = this.renderer.radarOrder
    if (order.join() === before.join()) {
      return false
    }
    const wanted = new Set(order)
    for (const code of before) {
      if (!wanted.has(code)) {
        this.renderer.setRadar(code, null)
      }
    }
    this.neighbors = sites
    this.renderer.radarOrder = order
    if (this.loopRun === null) {
      const shown = new Set(before)
      for (const code of order) {
        if (!shown.has(code)) {
          const scan = this.live.get(code)
          if (scan !== undefined && Date.now() - scan.header.timeMillis < KEEP_SCAN_MS) {
            this.showScan(code, scan, scan.data)
          } else {
            this.dueAt.delete(code)
          }
        }
      }
    }
    this.renderer.requestRender()
    return true
  }

  private hasVisibleSites(): boolean {
    return this.renderer.radarOrder.some((code) => !this.renderer.hiddenSites.has(code))
  }

  // Nearby radars start checked. Every site in the catalog can be added.
  private pickerOptions(): PickerOption[] {
    const defaults = new Set([this.mainSite, ...this.defaultNeighborSites().map((site) => site.code)])
    const added = new Set(this.prefs.added)
    const hidden = new Set(this.prefs.hidden)
    return nearestSites(this.userLatLon, SITES.length).map((site, index) => ({
      code: site.code,
      id: siteDirectory(site.code).toUpperCase(),
      name: friendlyName(site.code),
      distance: site.distance,
      nearby: index < NEARBY_SELECTION_COUNT,
      selected: !hidden.has(site.code) && (defaults.has(site.code) || added.has(site.code)),
    }))
  }

  // Show or hide radars from the picker. Sites outside the default six are remembered as additions.
  setSitesSelected(codes: string[], selected: boolean, { rememberDefaults = false } = {}): void {
    const defaults = new Set([this.mainSite, ...this.defaultNeighborSites().map((site) => site.code)])
    const hidden = new Set(this.prefs.hidden)
    const added = new Set(this.prefs.added)
    for (const code of codes) {
      if (selected) {
        hidden.delete(code)
        if (rememberDefaults || !defaults.has(code)) {
          added.add(code)
        }
      } else {
        hidden.add(code)
        added.delete(code)
      }
    }
    this.savePrefs({ hidden: [...hidden].sort(), added: [...added].sort() })
    this.renderer.hiddenSites = hidden
    this.renderer.requestRender()
    this.loadAfterMapMove()
    this.setState({ pickerOptions: this.pickerOptions() })
    if (this.loop !== null && this.loop.index >= 0) {
      this.showFrameStatus(this.loop, this.loop.index)
    } else {
      this.updateStatus()
    }
  }

  //
  // Loop
  //

  // The loop is "open" from pressing Play until Live (or a refresh, a radar change or leaving).
  // While open it is playing or paused on a frame: the timeline slider picks a frame (and
  // pauses), the speed button changes how fast it plays.

  onPlayButton(): void {
    if (this.loopRun === null) {
      this.startLoop()
    } else if (this.loop === null) {
      // still loading: cancel
      this.closeLoop()
    } else if (this.state.loopMode === 'playing') {
      this.pauseLoop()
    } else {
      this.playLoop(this.loop)
    }
  }

  private async startLoop(): Promise<void> {
    const run = new AbortController()
    this.loopRun = run
    // a refresh that is still loading would draw over the loop's first frames
    this.liveRun?.abort()
    this.setState({ loopMode: 'loading', status: 'Loading the last hour…', statusTone: 'normal' })
    const sites = [this.mainSite, ...this.byMapDistance(this.neighbors).slice(0, NEAR_RADARS - 1)]
    const frames = await this.downloadLoop(sites, run.signal)
    if (this.loopRun !== run) {
      return
    }
    if (frames.length < 2) {
      this.loopRun = null
      this.setState({ loopMode: 'live', status: "Couldn't load the loop. Try again in a minute.", statusTone: 'normal' })
      return
    }
    const loop: Loop = { sites, frames, forecast: null, forecastDone: false, requested: new Set(sites), joining: 0, index: -1, timer: null }
    this.loop = loop
    // the rest aren't in this frame yet; don't leave live scans under it
    for (const code of this.neighbors) {
      if (!loop.requested.has(code)) {
        this.renderer.setRadar(code, null)
      }
    }
    this.updateTimeline(loop)
    // the forecast is worked out while the past hour plays and joins the loop when ready
    this.makeForecast(loop, run).then(() => this.addLoopRadars(loop, run))
    this.playLoop(loop)
  }

  // Add the radars on the map that aren't in the loop yet (they are farther from the middle of
  // the map), then work out the forecast again with them. Called again when the map moves.
  private async addLoopRadars(loop: Loop, run: AbortController): Promise<void> {
    const added = this.byMapDistance(this.neighbors).filter((code) => !loop.requested.has(code))
    if (this.loopRun !== run || added.length === 0) {
      return
    }
    added.forEach((code) => loop.requested.add(code))
    loop.joining += added.length
    const before = loop.sites.length
    await runAll(added, SCAN_CONCURRENCY, run.signal, async (code) => {
      const scans = await this.downloadFarFrames(code, loop, run.signal)
      loop.joining -= 1
      if (this.loopRun !== run || scans.every((scan) => scan === null)) {
        return
      }
      loop.sites.push(code)
      loop.frames.forEach((frame, index) => frame.scans.push(scans[index]))
      if (loop.index >= 0 && loop.index < loop.frames.length) {
        const scan = scans[loop.index]
        this.showScan(code, scan, scan?.data ?? null)
      }
    })
    if (this.loopRun === run && loop.sites.length > before) {
      await this.makeForecast(loop, run)
    }
  }

  private frameCount(loop: Loop): number {
    return loop.frames.length + (loop.forecast?.validTimes.length ?? 0)
  }

  private timeOf(loop: Loop, index: number): number {
    return index < loop.frames.length ? loop.frames[index].timeMillis : loop.forecast!.validTimes[index - loop.frames.length]
  }

  // Play from the frame after the one on screen (from the start after the last one).
  private playLoop(loop: Loop): void {
    clearTimeout(loop.timer ?? undefined)
    this.setState({ loopMode: 'playing' })
    const step = () => {
      if (this.loop !== loop) {
        return
      }
      const count = this.frameCount(loop)
      const index = (loop.index + 1) % count
      this.showFrame(loop, index)
      const delay = FRAME_DELAY_MS / SPEEDS[this.state.speedIndex]
      // linger on the newest scan and the last forecast so it's clear where each part ends
      const hold = index === loop.frames.length - 1 || index === count - 1 ? delay * 2 : 0
      loop.timer = setTimeout(step, delay + hold)
    }
    step()
  }

  private pauseLoop(): void {
    if (this.loop === null) {
      return
    }
    clearTimeout(this.loop.timer ?? undefined)
    this.loop.timer = null
    this.setState({ loopMode: 'paused' })
  }

  // A frame picked on the timeline: pause there.
  scrubLoop(index: number): void {
    if (this.loop === null) {
      return
    }
    this.pauseLoop()
    this.showFrame(this.loop, index)
  }

  private stopLoop(): void {
    this.loopRun?.abort()
    clearTimeout(this.loop?.timer ?? undefined)
    this.loop = null
    this.loopRun = null
    this.renderer.cloudTargetTime = 0
  }

  // Close the loop (if open) and go back to the newest scans, reloading them.
  closeLoop(): void {
    this.stopLoop()
    this.setState({ loopMode: 'live', timeline: null })
    for (const code of this.renderer.radarOrder) {
      const scan = this.live.get(code) ?? null
      this.showScan(code, scan, scan?.data ?? null)
    }
    this.updateStatus()
    this.getContent()
  }

  // Draw one frame of the loop: a past scan from each radar, or a forecast.
  private showFrame(loop: Loop, index: number): void {
    if (index < 0 || index >= this.frameCount(loop)) {
      return
    }
    if (index < loop.frames.length) {
      // a nearby radar with no scan close to this frame's time is left out of it
      loop.frames[index].scans.forEach((scan, radar) => this.showScan(loop.sites[radar], scan, scan?.data ?? null))
    } else {
      const forecast = loop.forecast!
      const step = index - loop.frames.length
      // radars added since the forecast was made have none yet
      loop.sites.forEach((code, radar) => this.showScan(code, forecast.scans[radar] ?? null, forecast.frames[step][radar] ?? null))
    }
    // clouds as they were at this frame's time (the newest image for forecast frames)
    this.renderer.cloudTargetTime = this.timeOf(loop, index)
    this.renderer.requestRender()
    loop.index = index
    this.updateTimeline(loop)
    this.showFrameStatus(loop, index)
  }

  private updateTimeline(loop: Loop): void {
    this.setState({
      timeline: {
        times: Array.from({ length: this.frameCount(loop) }, (_, index) => this.timeOf(loop, index)),
        latest: loop.frames.length - 1,
        current: Math.max(0, loop.index),
      },
    })
  }

  private showFrameStatus(loop: Loop, index: number): void {
    const time = this.timeOf(loop, index)
    const latest = loop.frames.length - 1
    let status: string
    let tone: StatusTone = 'normal'
    if (index < latest) {
      status = `${formatTime(time)} · ${minutesAgo(time)}`
    } else if (index === latest) {
      status =
        loop.forecastDone && loop.forecast === null && loop.joining === 0
          ? `${formatTime(time)} · latest scan · no rain or snow moving to forecast`
          : `${formatTime(time)} · latest scan`
    } else {
      const minutes = Math.round((time - Date.now()) / 60_000)
      status = minutes <= 0 ? `Forecast for ${formatTime(time)} · now` : `Forecast for ${formatTime(time)} · in ${minutesText(minutes)}`
      tone = 'forecast'
    }
    this.setState({ status: this.hasVisibleSites() ? status : 'No radars selected · tap the title to choose', statusTone: tone })
  }

  // Forecast frames for every radar in the loop, from its scans: none if there's nothing to
  // forecast or it failed.
  private async makeForecast(loop: Loop, run: AbortController): Promise<void> {
    const radars = loop.sites.map((code, radar) => ({
      site: getSite(code)!,
      scans: [...new Set(loop.frames.map((frame) => frame.scans[radar]).filter((scan): scan is Scan => scan !== null))],
    }))
    const response = await this.request({ id: this.nextRequest++, type: 'forecast', radars, nowMillis: Date.now() })
    if (this.loopRun !== run) {
      return
    }
    loop.forecast = response.forecast ?? loop.forecast
    loop.forecastDone = true
    this.updateTimeline(loop)
    if (loop.index === loop.frames.length - 1) {
      this.showFrameStatus(loop, loop.index)
    }
  }

  // List the main radar's frames from the last hour, match each nearby radar's frames to them
  // by time, and download and decode everything.
  private async downloadLoop(sites: string[], signal: AbortSignal): Promise<LoopFrame[]> {
    const withFilters = this.prefs.hideClutter
    const mainFrames = thinFrames(await listFrames(sites[0], REFLECTIVITY, Date.now() - LOOP_MS, signal), MAX_FRAMES)
    if (mainFrames.length < 2) {
      return []
    }
    const since = mainFrames[0].timeMillis - FRAME_MATCH_MS
    const perSite = await Promise.all(
      sites.map(async (site, radar) => {
        const wanted: (Frame | null)[] =
          radar === 0
            ? mainFrames
            : await listFrames(site, REFLECTIVITY, since, signal).then((available) =>
                mainFrames.map((frame) => closestFrame(available, frame.timeMillis, FRAME_MATCH_MS)),
              )
        return this.downloadFrames(site, wanted, since, withFilters, signal)
      }),
    )
    const frames: LoopFrame[] = []
    mainFrames.forEach((frame, index) => {
      const main = perSite[0][index]
      if (main !== null) {
        frames.push({ timeMillis: main.header.timeMillis || frame.timeMillis, postedMillis: frame.timeMillis, scans: perSite.map((scans) => scans[index]) })
      }
    })
    return frames
  }

  // Download and decode one radar's loop frames (null: no frame at that time). Frames repeated
  // in the list are downloaded once. withFilters: each is decoded without the echoes its
  // classification says aren't weather.
  private async downloadFrames(code: string, frames: (Frame | null)[], sinceMillis: number, withFilters: boolean, signal: AbortSignal, coarse = false): Promise<(Scan | null)[]> {
    const site = getSite(code)
    const unique = [...new Map(frames.filter((frame): frame is Frame => frame !== null).map((frame) => [frame.name, frame])).values()]
    const classified = withFilters ? await listFrames(code, CLASSIFICATION, sinceMillis, signal) : []
    const scans = new Map<string, Scan | null>()
    await Promise.all(
      unique.map(async (frame) => {
        const label = closestFrame(classified, frame.timeMillis, CLASSIFICATION_MATCH_MS)
        const [bytes, classification] = await Promise.all([
          downloadFrame(code, REFLECTIVITY, frame.name, signal),
          label === null ? null : downloadFrame(code, CLASSIFICATION, label.name, signal),
        ])
        const scan = bytes === null || signal.aborted ? null : await this.decode(bytes, classification, coarse)
        scans.set(frame.name, scan !== null && site !== undefined && isFrom(scan.header, site) ? scan : null)
      }),
    )
    return frames.map((frame) => (frame === null ? null : (scans.get(frame.name) ?? null)))
  }

  // Coarse scans of a radar for a loop's frames. Only the scans closest to every FAR_FRAME_STEPth
  // frame (counting from the newest) are downloaded; the frames between share them.
  private async downloadFarFrames(code: string, loop: Loop, signal: AbortSignal): Promise<(Scan | null)[]> {
    const times = loop.frames.map((frame) => frame.postedMillis)
    const since = times[0] - FRAME_MATCH_MS
    const available = await listFrames(code, REFLECTIVITY, since, signal)
    const kept = times
      .filter((_, index) => (times.length - 1 - index) % FAR_FRAME_STEP === 0)
      .map((time) => closestFrame(available, time, FRAME_MATCH_MS))
      .filter((frame): frame is Frame => frame !== null)
    const frames = times.map((time) => closestFrame(kept, time, FAR_FRAME_MATCH_MS))
    return this.downloadFrames(code, frames, since, this.prefs.hideClutter, signal, true)
  }

  changeSpeed(): void {
    const speedIndex = (this.state.speedIndex + 1) % SPEEDS.length
    this.savePrefs({ speed: speedIndex })
    this.setState({ speedIndex })
  }

  //
  // Labels
  //

  private updateStatus(): void {
    if (this.loopRun !== null) {
      return
    }
    if (!this.hasVisibleSites()) {
      this.setState({ status: 'No radars selected · tap the title to choose', statusTone: 'normal' })
      return
    }
    if (this.loadFailed) {
      this.setState({ status: `Couldn't load the ${friendlyName(this.mainSite)} radar. Check your connection.`, statusTone: 'warn' })
      return
    }
    if (this.latestScanMillis === 0) {
      return
    }
    const minutes = Math.floor((Date.now() - this.latestScanMillis) / 60_000)
    const isOld = minutes >= OLD_SCAN_MINUTES
    const count = this.renderer.visibleRadarCount
    this.setState({
      status:
        `${isOld ? 'Radar image is old' : 'Updated'}${isOld ? ':' : ''} ${formatTime(this.latestScanMillis)} · ` +
        `${minutesAgo(this.latestScanMillis)} · ${count} ${count === 1 ? 'radar' : 'radars'}`,
      statusTone: isOld ? 'warn' : 'normal',
    })
  }

  //
  // Alerts
  //

  // states (2-letter codes) with a radar within reach of the map around the user
  private nearbyStates(): Set<string> {
    return new Set(
      nearestSites(this.userLatLon, 30)
        .filter((site) => site.distance <= ALERT_RANGE_MILES)
        .map(siteState)
        .filter((state) => state.length === 2),
    )
  }

  private async loadAlerts(): Promise<void> {
    const run = ++this.alertRun
    const states = this.nearbyStates()
    const statesKey = [...states].sort().join()
    const areasDue = statesKey !== this.areaStates || Date.now() - this.areaLoadedAt >= ALERT_REFRESH_MS
    const [warnings, areas] = await Promise.all([fetchStormWarnings(), areasDue ? fetchAreaAlerts(states) : null])
    if (run !== this.alertRun || this.disposed) {
      return
    }
    if (warnings !== null) {
      this.warnings = warnings
      // the most dangerous kind is drawn last, on top
      this.renderer.setWarningShapes([...warnings].reverse())
    }
    if (areas !== null) {
      this.areas = areas
      this.areaStates = statesKey
      this.areaLoadedAt = Date.now()
      this.renderer.setAreaShapes(areas)
      this.setState({ alertKey: activeKinds(areas) })
    }
    this.updateBanner()
  }

  // Storm-based warnings first (they are the most urgent), then watches / zone-based warnings.
  private updateBanner(): void {
    const alert = alertsAt(this.warnings, this.areas, this.userLatLon.lat, this.userLatLon.lon)[0]
    if (alert === undefined) {
      this.setState({ banner: null })
      return
    }
    const until = formatUntil(alert.endsMillis)
    this.setState({
      banner: {
        title: `${alert.event} for your location`,
        detail: until === '' ? 'Tap to read' : `Until ${until} · tap to read`,
        color: alert.bannerColor,
        alert,
      },
    })
  }

  // Tap a warning outline or a shaded county to read the alert.
  onMapTap(x: number, y: number): void {
    const { lat, lon } = this.renderer.latLonAt(x, y)
    const found = alertsAt(this.warnings, this.areas, lat, lon)
    if (found.length > 0) {
      this.setState({ alertSheet: found })
    }
  }

  openBanner(): void {
    if (this.state.banner !== null) {
      this.setState({ alertSheet: [this.state.banner.alert] })
    }
  }

  closeAlertSheet(): void {
    this.setState({ alertSheet: null })
  }

  //
  // Location
  //

  // called when the user pans or zooms, so the map stops following their location
  onUserMovedMap(): void {
    this.userMovedMap = true
    this.onMapViewportChanged()
  }

  onMapViewportChanged(): void {
    if (this.prefs.added.length + MAX_NEIGHBORS >= NEAR_RADARS) {
      clearTimeout(this.mapSettleTimer ?? undefined)
      this.mapSettleTimer = setTimeout(() => this.loadAfterMapMove(), MAP_SETTLE_MS)
    }
  }

  // The map moved or the selection changed: load the radars that are now wanted.
  private loadAfterMapMove(): void {
    const changed = this.updateNeighbors()
    if (this.loopRun === null) {
      if (changed) {
        this.updateStatus()
        this.loadLiveScans()
      }
    } else if (this.loop !== null && this.loop.forecastDone) {
      this.addLoopRadars(this.loop, this.loopRun)
    }
  }

  // The "my location" button: back to the default zoom, centered on the user.
  goToMyLocation(): void {
    this.renderer.setView(this.userLatLon.lat, this.userLatLon.lon, DEFAULT_PX_PER_KM)
    this.userMovedMap = false
    this.loadAfterMapMove()
    this.locate(true)
  }

  private centerOnUser(): void {
    this.renderer.centerOn(this.userLatLon.lat, this.userLatLon.lon)
    this.userMovedMap = false
  }

  // Ask the browser where the user is. Until it answers (or if it won't), a first-time visitor
  // gets the rough location of their network address.
  private async locate(askedByUser = false): Promise<void> {
    if (this.prefs.location === null && !askedByUser) {
      fetch('/api/where')
        .then((response) => (response.ok ? (response.json() as Promise<LatLon | null>) : null))
        .then((where) => {
          // a precise location may have arrived first
          if (where !== null && this.prefs.location === null) {
            this.onNewLocation(where.lat, where.lon, false)
          }
        })
        .catch(() => {})
    }
    if (!('geolocation' in navigator)) {
      return
    }
    navigator.geolocation.getCurrentPosition(
      (position) => this.onNewLocation(position.coords.latitude, position.coords.longitude, true),
      (error) => {
        if (error.code === error.PERMISSION_DENIED) {
          this.showToast('Allow location so the radar can find you. Showing your approximate location for now.')
        }
      },
      { maximumAge: 60_000, timeout: 20_000 },
    )
  }

  private onNewLocation(lat: number, lon: number, precise: boolean): void {
    if (this.disposed || !Number.isFinite(lat) || !Number.isFinite(lon)) {
      return
    }
    this.userLatLon = { lat, lon }
    if (precise) {
      // two decimals (about a kilometer) is plenty to open the map in the right place next time
      this.savePrefs({ location: { lat: Math.round(lat * 100) / 100, lon: Math.round(lon * 100) / 100 } })
    }
    this.renderer.setLocation(lat, lon)
    if (!this.userMovedMap) {
      this.centerOnUser()
    }
    const site = nearestSites(this.userLatLon, 1)[0].code
    if (site !== this.mainSite) {
      this.mainSite = site
      this.latestScanMillis = 0
      this.stopLoop()
      this.setState({ loopMode: 'live', timeline: null, pickerOptions: this.pickerOptions() })
      this.getContent()
    } else {
      this.setState({ pickerOptions: this.pickerOptions() })
      this.loadAfterMapMove()
      this.loadAlerts()
    }
  }
}
