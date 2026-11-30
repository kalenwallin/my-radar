// Draws the map with WebGL: satellite imagery (optional), shaded alert areas, the radars,
// map lines, alert and warning outlines and the location marker. The same layers, in the same
// order, as the app's NexradRender.
//
// World coordinates are described in geo.ts. The view is a center point and a scale in CSS
// pixels per world degree.

import { FILL_STRENGTH, triangulate } from './alerts.ts'
import type { Rgb } from './alerts.ts'
import { latitudeOf, mercatorDegrees, worldDegreesPerKm } from './geo.ts'
import { GRID_ROWS } from './level3.ts'
import { buildPalette } from './palette.ts'

export type GeoLayer = 'state' | 'county' | 'highway'
export type ImageryKind = 'aerial' | 'clouds'

// one radar's picture: GRID_ROWS rows (half degrees of compass azimuth) of `bins` bins
export type RadarPicture = { lat: number; lon: number; bins: number; binKm: number; grid: Uint8Array }

export type OutlinedShape = { color: Rgb; rings: Float64Array[] }

// Map lines: color, and the scale (CSS pixels per km) below which they are left out. The
// cutoffs are the app's zoom cutoffs (0.75 and 0.45) at its 411 dp wide, 800 unit view.
const PX_PER_KM_AT_ZOOM_1 = (411 / 800) * 1.9813
const GEO: Record<GeoLayer, { color: Rgb; minPxPerKm: number }> = {
  county: { color: [75, 75, 75], minPxPerKm: 0.75 * PX_PER_KM_AT_ZOOM_1 },
  state: { color: [255, 255, 255], minPxPerKm: 0 },
  highway: { color: [135, 135, 135], minPxPerKm: 0.45 * PX_PER_KM_AT_ZOOM_1 },
}
const GEO_ORDER: GeoLayer[] = ['county', 'state', 'highway']

// the app's default view: zoom 1.3
export const DEFAULT_PX_PER_KM = 1.3 * PX_PER_KM_AT_ZOOM_1
const MIN_PX_PER_KM = 0.06
const MAX_PX_PER_KM = 40

const WARNING_LINE_PX = 2
const AREA_LINE_PX = 1.5

// `low`..`high` is stretched to black..white and then dimmed by `brightness`, so the radar
// colors and map lines stay readable on top
const IMAGERY: Record<ImageryKind, { maxZoom: number; low: number; high: number; brightness: number }> = {
  // clear ground is mid gray in the infrared image; stretch it down to near black
  clouds: { maxZoom: 7, low: 0.33, high: 0.8, brightness: 0.9 },
  aerial: { maxZoom: 15, low: 0, high: 1, brightness: 0.6 },
}
const CLOUDS_URL = 'https://nowcoast.noaa.gov/geoserver/satellite/wms'
const CLOUDS_LAYER = 'goes_longwave_imagery'
const AERIAL_URL = 'https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile'
const MIN_TILE_ZOOM = 2
// tiles are drawn at up to this many screen pixels across before the next zoom level is used
const MAX_TILE_SCREEN_PIXELS = 512
const MAX_VISIBLE_TILES = 160
const MAX_TEXTURES = 320
const TILE_RETRY_MS = 30_000
// a loop frame uses the newest image that is not more than this much later than it
const CLOUD_TIME_TOLERANCE_MS = 150_000
// half the width of the web map world, in meters
const WORLD_HALF_METERS = 20037508.342789244

const VIEW_GLSL = `
uniform vec2 u_center;
uniform vec2 u_scale;
vec4 project(vec2 world) { return vec4((world - u_center) * u_scale, 0.0, 1.0); }
`

const FLAT_VS = `#version 300 es
${VIEW_GLSL}
in vec2 a_position;
void main() { gl_Position = project(a_position); }`
const FLAT_FS = `#version 300 es
precision mediump float;
uniform vec4 u_color;
out vec4 color;
void main() { color = u_color; }`

const COLOR_VS = `#version 300 es
${VIEW_GLSL}
in vec2 a_position;
in vec3 a_color;
out vec3 v_color;
void main() { gl_Position = project(a_position); v_color = a_color; }`
const COLOR_FS = `#version 300 es
precision mediump float;
in vec3 v_color;
out vec4 color;
void main() { color = vec4(v_color, 1.0); }`

// a line segment a-b widened to u_width pixels; a_side is (0 or 1 along it, -1 or 1 across it)
const LINE_VS = `#version 300 es
${VIEW_GLSL}
uniform vec2 u_viewport;
uniform float u_width;
in vec2 a_a;
in vec2 a_b;
in vec2 a_side;
in vec3 a_color;
out vec3 v_color;
void main() {
  vec2 a = (a_a - u_center) * u_scale * u_viewport * 0.5;
  vec2 b = (a_b - u_center) * u_scale * u_viewport * 0.5;
  vec2 along = b - a;
  float len = length(along);
  along = len > 0.0001 ? along / len : vec2(1.0, 0.0);
  vec2 across = vec2(-along.y, along.x);
  float end = a_side.x * 2.0 - 1.0;
  vec2 p = mix(a, b, a_side.x) + (across * a_side.y + along * end) * u_width * 0.5;
  gl_Position = vec4(p / (u_viewport * 0.5), 0.0, 1.0);
  v_color = a_color;
}`

// One radar: a square around the site, each pixel looked up by its azimuth and range. No-echo
// bins and intensities below the display cutoff are skipped so other radars, alert areas and
// imagery show through.
const RADAR_VS = `#version 300 es
${VIEW_GLSL}
uniform vec2 u_site;
uniform float u_worldPerKm;
uniform float u_rangeKm;
in vec2 a_corner;
out vec2 v_km;
void main() {
  v_km = a_corner * u_rangeKm;
  gl_Position = project(u_site + v_km * u_worldPerKm);
}`
const RADAR_FS = `#version 300 es
precision highp float;
uniform sampler2D u_scan;
uniform sampler2D u_palette;
uniform float u_rangeKm;
uniform float u_binKm;
uniform float u_minLevel;
in vec2 v_km;
out vec4 color;
void main() {
  float range = length(v_km);
  if (range >= u_rangeKm) discard;
  float azimuth = degrees(atan(v_km.x, v_km.y));
  if (azimuth < 0.0) azimuth += 360.0;
  ivec2 size = textureSize(u_scan, 0);
  ivec2 cell = ivec2(min(int(range / u_binKm), size.x - 1), min(int(azimuth * 2.0), size.y - 1));
  float level = texelFetch(u_scan, cell, 0).r * 255.0;
  if (level < u_minLevel) discard;
  color = vec4(texelFetch(u_palette, ivec2(int(level + 0.5), 0), 0).rgb, 1.0);
}`

const TILE_VS = `#version 300 es
${VIEW_GLSL}
in vec2 a_position;
in vec2 a_texCoord;
out vec2 v_texCoord;
void main() { gl_Position = project(a_position); v_texCoord = a_texCoord; }`
const TILE_FS = `#version 300 es
precision mediump float;
uniform sampler2D u_texture;
uniform vec3 u_levels; // low, 1 / (high - low), brightness
uniform float u_overlay; // 1: how bright a pixel is is also how much it covers
in vec2 v_texCoord;
out vec4 color;
void main() {
  vec3 c = texture(u_texture, v_texCoord).rgb;
  c = clamp((c - u_levels.x) * u_levels.y, 0.0, 1.0);
  color = vec4(c * u_levels.z, mix(1.0, c.r, u_overlay));
}`

// The location marker, like the app's: a ring with a small pointer whose tip is the location.
const MARKER_VS = `#version 300 es
${VIEW_GLSL}
uniform vec2 u_viewport;
uniform vec2 u_location;
in vec2 a_corner;
out vec2 v_px;
void main() {
  v_px = a_corner * 16.0;
  vec4 center = project(u_location);
  gl_Position = vec4(center.xy + v_px / (u_viewport * 0.5), 0.0, 1.0);
}`
const MARKER_FS = `#version 300 es
precision mediump float;
in vec2 v_px;
out vec4 color;
void main() {
  float ring = 1.0 - smoothstep(0.9, 1.7, abs(length(v_px) - 12.0));
  float pointer = (1.0 - smoothstep(-0.6, 0.6, abs(v_px.x) - v_px.y)) * (1.0 - smoothstep(6.4, 7.6, v_px.y)) * step(0.0, v_px.y);
  float alpha = max(ring, pointer);
  if (alpha <= 0.0) discard;
  color = vec4(alpha);
}`

type Program = { program: WebGLProgram; uniforms: Record<string, WebGLUniformLocation | null>; attributes: Record<string, number> }

type Radar = { lat: number; lon: number; bins: number; binKm: number; texture: WebGLTexture }

type LineBatch = { vao: WebGLVertexArrayObject; buffer: WebGLBuffer; count: number }

type Tile = { kind: ImageryKind; time: number; zoom: number; x: number; y: number }
const tileKey = (tile: Tile) => `${tile.kind}/${tile.time}/${tile.zoom}/${tile.x}/${tile.y}`
const tilePlace = (tile: Tile) => `${tile.kind}/${tile.zoom}/${tile.x}/${tile.y}`

export class Renderer {
  // center (world coordinates) and scale (CSS pixels per world degree)
  centerX = -96
  centerY = mercatorDegrees(41)
  pxPerDegree = 100

  // draw order of the radars (the first is at the bottom) and the ones not to draw
  radarOrder: string[] = []
  hiddenSites: ReadonlySet<string> = new Set()
  // palette level below which echoes are skipped (0: show everything)
  minLevel = 0

  // imagery to draw, bottom first; empty: none
  imageryKinds: ImageryKind[] = []
  // the times (oldest first) cloud images are available for
  cloudTimes: number[] = []
  // show the clouds as they were at this time (0: the newest image)
  cloudTargetTime = 0

  private readonly gl: WebGL2RenderingContext
  private width = 1
  private height = 1
  private dpr = 1
  private frame = 0
  private disposed = false

  private readonly flat: Program
  private readonly colored: Program
  private readonly line: Program
  private readonly radar: Program
  private readonly tile: Program
  private readonly marker: Program

  private readonly palette: WebGLTexture
  private readonly cornerVao: WebGLVertexArrayObject
  private readonly geo = new Map<GeoLayer, { vao: WebGLVertexArrayObject; count: number }>()
  private readonly radars = new Map<string, Radar>()
  private fill: { vao: WebGLVertexArrayObject; buffer: WebGLBuffer; count: number } | null = null
  private areaLines: LineBatch | null = null
  private warningLines: LineBatch | null = null
  private location: { x: number; y: number } | null = null

  private readonly tileVao: WebGLVertexArrayObject
  private readonly tileBuffer: WebGLBuffer
  private readonly tileVertices = new Float32Array(16)
  // least recently drawn first
  private readonly textures = new Map<string, WebGLTexture>()
  private readonly loading = new Set<string>()
  private readonly retryAfter = new Map<string, number>()
  // the tile last drawn at each place, shown until a newer cloud image for that place arrives
  private readonly lastDrawn = new Map<string, string>()
  private wanted = new Set<string>()
  private texturesKinds = ''

  constructor(private readonly canvas: HTMLCanvasElement) {
    const gl = canvas.getContext('webgl2', { alpha: false, antialias: true, depth: false, stencil: false })
    if (gl === null) {
      throw new Error('WebGL 2 is not available')
    }
    this.gl = gl
    this.flat = this.createProgram(FLAT_VS, FLAT_FS)
    this.colored = this.createProgram(COLOR_VS, COLOR_FS)
    this.line = this.createProgram(LINE_VS, COLOR_FS)
    this.radar = this.createProgram(RADAR_VS, RADAR_FS)
    this.tile = this.createProgram(TILE_VS, TILE_FS)
    this.marker = this.createProgram(MARKER_VS, MARKER_FS)

    gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1)
    this.palette = this.createTexture(gl.NEAREST)
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 256, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, buildPalette())

    // a square from -1 to 1, shared by the radar and marker programs (attribute 0 in both)
    this.cornerVao = gl.createVertexArray()!
    gl.bindVertexArray(this.cornerVao)
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW)
    gl.enableVertexAttribArray(0)
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0)

    this.tileVao = gl.createVertexArray()!
    gl.bindVertexArray(this.tileVao)
    this.tileBuffer = gl.createBuffer()!
    gl.bindBuffer(gl.ARRAY_BUFFER, this.tileBuffer)
    gl.bufferData(gl.ARRAY_BUFFER, this.tileVertices.byteLength, gl.DYNAMIC_DRAW)
    gl.enableVertexAttribArray(0)
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 16, 0)
    gl.enableVertexAttribArray(1)
    gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 16, 8)
    gl.bindVertexArray(null)
  }

  dispose(): void {
    this.disposed = true
    cancelAnimationFrame(this.frame)
  }

  //
  // View
  //

  setSize(width: number, height: number, dpr: number): void {
    this.width = Math.max(1, width)
    this.height = Math.max(1, height)
    this.dpr = dpr
    this.canvas.width = Math.round(this.width * dpr)
    this.canvas.height = Math.round(this.height * dpr)
    this.requestRender()
  }

  get pxPerKm(): number {
    return this.pxPerDegree * worldDegreesPerKm(latitudeOf(this.centerY))
  }

  // Center on a place at a scale given in CSS pixels per km there.
  setView(lat: number, lon: number, pxPerKm: number): void {
    this.centerX = lon
    this.centerY = mercatorDegrees(lat)
    this.pxPerDegree = pxPerKm / worldDegreesPerKm(lat)
    this.requestRender()
  }

  centerOn(lat: number, lon: number): void {
    this.centerX = lon
    this.centerY = mercatorDegrees(lat)
    this.requestRender()
  }

  panBy(dxPixels: number, dyPixels: number): void {
    this.centerX -= dxPixels / this.pxPerDegree
    this.centerY = Math.min(84, Math.max(-60, this.centerY + dyPixels / this.pxPerDegree))
    this.requestRender()
  }

  // Zoom by a factor, keeping the point under (x, y) (CSS pixels from the top left) in place.
  zoomAt(x: number, y: number, factor: number): void {
    const before = this.pxPerKm
    const scale = Math.min(MAX_PX_PER_KM, Math.max(MIN_PX_PER_KM, before * factor)) / before
    const worldX = this.centerX + (x - this.width / 2) / this.pxPerDegree
    const worldY = this.centerY - (y - this.height / 2) / this.pxPerDegree
    this.pxPerDegree *= scale
    this.centerX = worldX - (x - this.width / 2) / this.pxPerDegree
    this.centerY = worldY + (y - this.height / 2) / this.pxPerDegree
    this.requestRender()
  }

  // the place under a point given in CSS pixels from the top left
  latLonAt(x: number, y: number): { lat: number; lon: number } {
    return {
      lat: latitudeOf(this.centerY - (y - this.height / 2) / this.pxPerDegree),
      lon: this.centerX + (x - this.width / 2) / this.pxPerDegree,
    }
  }

  // whether any of the square reaching this far from a place is on screen
  isInView(lat: number, lon: number, reachKm: number): boolean {
    const reach = reachKm * worldDegreesPerKm(lat)
    return (
      Math.abs(lon - this.centerX) <= reach + this.width / 2 / this.pxPerDegree &&
      Math.abs(mercatorDegrees(lat) - this.centerY) <= reach + this.height / 2 / this.pxPerDegree
    )
  }

  //
  // Layers
  //

  // segments: x, y, x, y per line segment, in world coordinates (public/geo/*.bin)
  setGeo(layer: GeoLayer, segments: Float32Array): void {
    const gl = this.gl
    const vao = gl.createVertexArray()!
    gl.bindVertexArray(vao)
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
    gl.bufferData(gl.ARRAY_BUFFER, segments, gl.STATIC_DRAW)
    gl.enableVertexAttribArray(0)
    gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0)
    gl.bindVertexArray(null)
    this.geo.set(layer, { vao, count: segments.length / 2 })
    this.requestRender()
  }

  // null removes a radar's picture
  setRadar(code: string, picture: RadarPicture | null): void {
    const gl = this.gl
    let radar = this.radars.get(code)
    if (picture === null) {
      if (radar !== undefined) {
        gl.deleteTexture(radar.texture)
        this.radars.delete(code)
      }
    } else {
      if (radar === undefined) {
        radar = { lat: picture.lat, lon: picture.lon, bins: picture.bins, binKm: picture.binKm, texture: this.createTexture(gl.NEAREST) }
        this.radars.set(code, radar)
      }
      radar.lat = picture.lat
      radar.lon = picture.lon
      radar.bins = picture.bins
      radar.binKm = picture.binKm
      gl.bindTexture(gl.TEXTURE_2D, radar.texture)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.R8, picture.bins, GRID_ROWS, 0, gl.RED, gl.UNSIGNED_BYTE, picture.grid)
    }
    this.requestRender()
  }

  hasRadar(code: string): boolean {
    return this.radars.has(code)
  }

  // the radars being drawn
  get visibleRadarCount(): number {
    return this.radarOrder.filter((code) => this.radars.has(code) && !this.hiddenSites.has(code)).length
  }

  // Shaded alert areas, in draw order: dimmed fills (drawn under the radar) and full-color
  // outlines (drawn over it).
  setAreaShapes(shapes: OutlinedShape[]): void {
    const gl = this.gl
    const fill: number[] = []
    for (const shape of shapes) {
      // dimmed for the black background
      const [r, g, b] = shape.color.map((channel) => (channel / 255) * FILL_STRENGTH)
      for (const ring of shape.rings) {
        const n = ring.length / 2
        const xs = new Float64Array(n)
        const ys = new Float64Array(n)
        for (let i = 0; i < n; i++) {
          xs[i] = ring[i * 2]
          ys[i] = mercatorDegrees(ring[i * 2 + 1])
        }
        for (const index of triangulate(xs, ys)) {
          fill.push(xs[index], ys[index], r, g, b)
        }
      }
    }
    if (this.fill !== null) {
      gl.deleteBuffer(this.fill.buffer)
      gl.deleteVertexArray(this.fill.vao)
      this.fill = null
    }
    if (fill.length > 0) {
      const vao = gl.createVertexArray()!
      gl.bindVertexArray(vao)
      const buffer = gl.createBuffer()!
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer)
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(fill), gl.STATIC_DRAW)
      gl.enableVertexAttribArray(0)
      gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 20, 0)
      gl.enableVertexAttribArray(1)
      gl.vertexAttribPointer(1, 3, gl.FLOAT, false, 20, 8)
      gl.bindVertexArray(null)
      this.fill = { vao, buffer, count: fill.length / 5 }
    }
    this.areaLines = this.replaceLines(this.areaLines, shapes)
    this.requestRender()
  }

  // storm-based warning outlines, in draw order
  setWarningShapes(shapes: OutlinedShape[]): void {
    this.warningLines = this.replaceLines(this.warningLines, shapes)
    this.requestRender()
  }

  setLocation(lat: number, lon: number): void {
    this.location = { x: lon, y: mercatorDegrees(lat) }
    this.requestRender()
  }

  requestRender(): void {
    if (this.frame === 0 && !this.disposed) {
      this.frame = requestAnimationFrame(() => {
        this.frame = 0
        this.draw()
      })
    }
  }

  //
  // Drawing
  //

  private draw(): void {
    const gl = this.gl
    if (this.disposed || gl.isContextLost()) {
      return
    }
    gl.viewport(0, 0, this.canvas.width, this.canvas.height)
    gl.clearColor(0, 0, 0, 1)
    gl.clear(gl.COLOR_BUFFER_BIT)
    gl.disable(gl.BLEND)

    const hasImagery = this.drawImagery()

    if (this.fill !== null) {
      this.use(this.colored)
      if (hasImagery) {
        // the fills are already dimmed for the plain background; let the imagery show through the rest
        gl.enable(gl.BLEND)
        gl.blendColor(0, 0, 0, FILL_STRENGTH)
        gl.blendFunc(gl.ONE, gl.ONE_MINUS_CONSTANT_ALPHA)
      }
      gl.bindVertexArray(this.fill.vao)
      gl.drawArrays(gl.TRIANGLES, 0, this.fill.count)
      gl.disable(gl.BLEND)
    }

    this.drawRadars()

    const pxPerKm = this.pxPerKm
    this.use(this.flat)
    for (const layer of GEO_ORDER) {
      const lines = this.geo.get(layer)
      if (lines !== undefined && pxPerKm > GEO[layer].minPxPerKm) {
        const [r, g, b] = GEO[layer].color
        gl.uniform4f(this.flat.uniforms.u_color, r / 255, g / 255, b / 255, 1)
        gl.bindVertexArray(lines.vao)
        gl.drawArrays(gl.LINES, 0, lines.count)
      }
    }

    this.drawLines(this.areaLines, AREA_LINE_PX)

    if (this.location !== null) {
      this.use(this.marker)
      gl.uniform2f(this.marker.uniforms.u_viewport, this.width, this.height)
      gl.uniform2f(this.marker.uniforms.u_location, this.location.x, this.location.y)
      gl.enable(gl.BLEND)
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
      gl.bindVertexArray(this.cornerVao)
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
      gl.disable(gl.BLEND)
    }

    this.drawLines(this.warningLines, WARNING_LINE_PX)
    gl.bindVertexArray(null)
  }

  // farthest first, so closer radars end up on top
  private drawRadars(): void {
    const gl = this.gl
    this.use(this.radar)
    gl.uniform1f(this.radar.uniforms.u_minLevel, Math.max(2, this.minLevel))
    gl.uniform1i(this.radar.uniforms.u_scan, 0)
    gl.uniform1i(this.radar.uniforms.u_palette, 1)
    gl.activeTexture(gl.TEXTURE1)
    gl.bindTexture(gl.TEXTURE_2D, this.palette)
    gl.activeTexture(gl.TEXTURE0)
    gl.bindVertexArray(this.cornerVao)
    for (const code of this.radarOrder) {
      const radar = this.radars.get(code)
      if (radar === undefined || this.hiddenSites.has(code)) {
        continue
      }
      gl.uniform2f(this.radar.uniforms.u_site, radar.lon, mercatorDegrees(radar.lat))
      gl.uniform1f(this.radar.uniforms.u_worldPerKm, worldDegreesPerKm(radar.lat))
      gl.uniform1f(this.radar.uniforms.u_rangeKm, radar.bins * radar.binKm)
      gl.uniform1f(this.radar.uniforms.u_binKm, radar.binKm)
      gl.bindTexture(gl.TEXTURE_2D, radar.texture)
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
    }
  }

  private drawLines(lines: LineBatch | null, widthPixels: number): void {
    if (lines === null) {
      return
    }
    const gl = this.gl
    this.use(this.line)
    gl.uniform2f(this.line.uniforms.u_viewport, this.width, this.height)
    gl.uniform1f(this.line.uniforms.u_width, widthPixels)
    gl.bindVertexArray(lines.vao)
    gl.drawArrays(gl.TRIANGLES, 0, lines.count)
  }

  private replaceLines(old: LineBatch | null, shapes: OutlinedShape[]): LineBatch | null {
    const gl = this.gl
    if (old !== null) {
      gl.deleteBuffer(old.buffer)
      gl.deleteVertexArray(old.vao)
    }
    // per vertex: a.xy, b.xy, side.xy, color.rgb; two triangles per segment
    const sides = [0, -1, 1, -1, 0, 1, 0, 1, 1, -1, 1, 1]
    const data: number[] = []
    for (const shape of shapes) {
      const [r, g, b] = shape.color.map((channel) => channel / 255)
      for (const ring of shape.rings) {
        const n = ring.length / 2
        for (let i = 0; i < n; i++) {
          const j = (i + 1) % n
          const ax = ring[i * 2]
          const ay = mercatorDegrees(ring[i * 2 + 1])
          const bx = ring[j * 2]
          const by = mercatorDegrees(ring[j * 2 + 1])
          for (let k = 0; k < 12; k += 2) {
            data.push(ax, ay, bx, by, sides[k], sides[k + 1], r, g, b)
          }
        }
      }
    }
    if (data.length === 0) {
      return null
    }
    const vao = gl.createVertexArray()!
    gl.bindVertexArray(vao)
    const buffer = gl.createBuffer()!
    gl.bindBuffer(gl.ARRAY_BUFFER, buffer)
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(data), gl.STATIC_DRAW)
    const { a_a, a_b, a_side, a_color } = this.line.attributes
    const stride = 36
    gl.enableVertexAttribArray(a_a)
    gl.vertexAttribPointer(a_a, 2, gl.FLOAT, false, stride, 0)
    gl.enableVertexAttribArray(a_b)
    gl.vertexAttribPointer(a_b, 2, gl.FLOAT, false, stride, 8)
    gl.enableVertexAttribArray(a_side)
    gl.vertexAttribPointer(a_side, 2, gl.FLOAT, false, stride, 16)
    gl.enableVertexAttribArray(a_color)
    gl.vertexAttribPointer(a_color, 3, gl.FLOAT, false, stride, 24)
    gl.bindVertexArray(null)
    return { vao, buffer, count: data.length / 9 }
  }

  //
  // Satellite imagery: standard 256 pixel web map tiles, each a square in world coordinates.
  // A port of the app's SimpleRadarImagery.
  //

  // Draw the tiles covering the view. False if imagery is off.
  private drawImagery(): boolean {
    const gl = this.gl
    const kinds = this.imageryKinds
    if (kinds.join() !== this.texturesKinds) {
      for (const texture of this.textures.values()) {
        gl.deleteTexture(texture)
      }
      this.textures.clear()
      this.lastDrawn.clear()
      this.texturesKinds = kinds.join()
    }
    if (kinds.length === 0) {
      this.wanted = new Set()
      return false
    }
    const left = this.centerX - this.width / 2 / this.pxPerDegree
    const right = this.centerX + this.width / 2 / this.pxPerDegree
    const bottom = this.centerY - this.height / 2 / this.pxPerDegree
    const top = this.centerY + this.height / 2 / this.pxPerDegree
    const worldPixels = 360 * this.pxPerDegree * this.dpr
    const layers = kinds.map((kind): Tile[] => {
      // no cloud tiles until the image times are known
      const time = kind === 'clouds' ? this.cloudTime() : 0
      if (time === null) {
        return []
      }
      const zoom = Math.min(IMAGERY[kind].maxZoom, Math.max(MIN_TILE_ZOOM, Math.ceil(Math.log2(worldPixels / MAX_TILE_SCREEN_PIXELS))))
      const count = 2 ** zoom
      const clamp = (value: number) => Math.min(count - 1, Math.max(0, Math.floor(value)))
      const firstColumn = clamp(((left + 180) / 360) * count)
      const lastColumn = clamp(((right + 180) / 360) * count)
      const firstRow = clamp(((180 - top) / 360) * count)
      const lastRow = clamp(((180 - bottom) / 360) * count)
      if ((lastColumn - firstColumn + 1) * (lastRow - firstRow + 1) > MAX_VISIBLE_TILES) {
        return []
      }
      const tiles: Tile[] = []
      for (let y = firstRow; y <= lastRow; y++) {
        for (let x = firstColumn; x <= lastColumn; x++) {
          tiles.push({ kind, time, zoom, x, y })
        }
      }
      return tiles
    })
    this.wanted = new Set(layers.flat().map(tileKey))
    this.use(this.tile)
    gl.uniform1i(this.tile.uniforms.u_texture, 0)
    gl.activeTexture(gl.TEXTURE0)
    gl.bindVertexArray(this.tileVao)
    layers.forEach((tiles, index) => {
      if (tiles.length === 0) {
        return
      }
      const levels = IMAGERY[tiles[0].kind]
      // a layer over another one covers it only as much as its pixels are bright
      const overlay = index > 0
      gl.uniform3f(this.tile.uniforms.u_levels, levels.low, 1 / (levels.high - levels.low), levels.brightness)
      gl.uniform1f(this.tile.uniforms.u_overlay, overlay ? 1 : 0)
      if (overlay) {
        gl.enable(gl.BLEND)
        gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA)
      }
      const count = 2 ** tiles[0].zoom
      const size = 360 / count
      for (const tile of tiles) {
        const x = (tile.x * 360) / count - 180
        const y = 180 - (tile.y * 360) / count
        const key = tileKey(tile)
        const texture = this.textures.get(key)
        if (texture !== undefined) {
          // mark as recently drawn
          this.textures.delete(key)
          this.textures.set(key, texture)
          this.lastDrawn.set(tilePlace(tile), key)
          this.drawTile(texture, x, y, size, 0, 0, 1)
        } else {
          this.requestTile(tile)
          this.drawStandIn(tile, x, y, size)
        }
      }
      gl.disable(gl.BLEND)
    })
    // drop the textures drawn longest ago
    for (const [key, texture] of this.textures) {
      if (this.textures.size <= MAX_TEXTURES) {
        break
      }
      if (!this.wanted.has(key)) {
        gl.deleteTexture(texture)
        this.textures.delete(key)
      }
    }
    return true
  }

  // Until a tile arrives show the last image drawn there, or else part of a coarser tile.
  private drawStandIn(tile: Tile, x: number, y: number, size: number): void {
    const last = this.textures.get(this.lastDrawn.get(tilePlace(tile)) ?? '')
    if (last !== undefined) {
      this.drawTile(last, x, y, size, 0, 0, 1)
      return
    }
    for (let levels = 1; levels <= Math.min(5, tile.zoom); levels++) {
      const parent: Tile = { ...tile, zoom: tile.zoom - levels, x: tile.x >> levels, y: tile.y >> levels }
      const texture = this.textures.get(tileKey(parent)) ?? this.textures.get(this.lastDrawn.get(tilePlace(parent)) ?? '')
      if (texture !== undefined) {
        const span = 1 / 2 ** levels
        this.drawTile(texture, x, y, size, (tile.x - (parent.x << levels)) * span, (tile.y - (parent.y << levels)) * span, span)
        return
      }
    }
  }

  // (x, y) is the top left corner; (u, v) and span pick the part of the texture to show
  private drawTile(texture: WebGLTexture, x: number, y: number, size: number, u: number, v: number, span: number): void {
    const gl = this.gl
    this.tileVertices.set([x, y, u, v, x, y - size, u, v + span, x + size, y, u + span, v, x + size, y - size, u + span, v + span])
    gl.bindBuffer(gl.ARRAY_BUFFER, this.tileBuffer)
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, this.tileVertices)
    gl.bindTexture(gl.TEXTURE_2D, texture)
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
  }

  // The newest image that isn't later than the wanted time; null until the times are known.
  private cloudTime(): number | null {
    const times = this.cloudTimes
    if (times.length === 0) {
      return null
    }
    if (this.cloudTargetTime === 0) {
      return times[times.length - 1]
    }
    for (let i = times.length - 1; i >= 0; i--) {
      if (times[i] <= this.cloudTargetTime + CLOUD_TIME_TOLERANCE_MS) {
        return times[i]
      }
    }
    return times[0]
  }

  private requestTile(tile: Tile): void {
    const key = tileKey(tile)
    const retry = this.retryAfter.get(key)
    if ((retry !== undefined && performance.now() < retry) || this.loading.has(key)) {
      return
    }
    this.loading.add(key)
    const image = new Image()
    image.crossOrigin = 'anonymous'
    image.onload = () => {
      this.loading.delete(key)
      this.retryAfter.delete(key)
      if (this.disposed || !this.imageryKinds.includes(tile.kind)) {
        return
      }
      const gl = this.gl
      const texture = this.createTexture(gl.LINEAR)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, image)
      this.textures.set(key, texture)
      this.requestRender()
    }
    image.onerror = () => {
      this.loading.delete(key)
      this.retryAfter.set(key, performance.now() + TILE_RETRY_MS)
    }
    image.src = tileUrl(tile)
  }

  //
  // GL helpers
  //

  private use(program: Program): void {
    const gl = this.gl
    gl.useProgram(program.program)
    gl.uniform2f(program.uniforms.u_center, this.centerX, this.centerY)
    gl.uniform2f(program.uniforms.u_scale, (2 * this.pxPerDegree) / this.width, (2 * this.pxPerDegree) / this.height)
  }

  private createTexture(filter: number): WebGLTexture {
    const gl = this.gl
    const texture = gl.createTexture()!
    gl.bindTexture(gl.TEXTURE_2D, texture)
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, filter)
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, filter)
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE)
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE)
    return texture
  }

  private createProgram(vertexSource: string, fragmentSource: string): Program {
    const gl = this.gl
    const program = gl.createProgram()!
    for (const [type, source] of [
      [gl.VERTEX_SHADER, vertexSource],
      [gl.FRAGMENT_SHADER, fragmentSource],
    ] as const) {
      const shader = gl.createShader(type)!
      gl.shaderSource(shader, source)
      gl.compileShader(shader)
      if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
        throw new Error(`Shader: ${gl.getShaderInfoLog(shader)}`)
      }
      gl.attachShader(program, shader)
    }
    // the position-like attribute of every program is attribute 0, so they can share buffers
    for (const name of ['a_position', 'a_corner']) {
      gl.bindAttribLocation(program, 0, name)
    }
    gl.bindAttribLocation(program, 1, vertexSource.includes('a_texCoord') ? 'a_texCoord' : 'a_color')
    gl.linkProgram(program)
    if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
      throw new Error(`Program: ${gl.getProgramInfoLog(program)}`)
    }
    const uniforms: Program['uniforms'] = {}
    for (let i = 0; i < gl.getProgramParameter(program, gl.ACTIVE_UNIFORMS); i++) {
      const name = gl.getActiveUniform(program, i)!.name
      uniforms[name] = gl.getUniformLocation(program, name)
    }
    const attributes: Program['attributes'] = {}
    for (let i = 0; i < gl.getProgramParameter(program, gl.ACTIVE_ATTRIBUTES); i++) {
      const name = gl.getActiveAttrib(program, i)!.name
      attributes[name] = gl.getAttribLocation(program, name)
    }
    return { program, uniforms, attributes }
  }
}

function tileUrl(tile: Tile): string {
  if (tile.kind === 'aerial') {
    return `${AERIAL_URL}/${tile.zoom}/${tile.y}/${tile.x}`
  }
  const size = (2 * WORLD_HALF_METERS) / 2 ** tile.zoom
  const west = -WORLD_HALF_METERS + tile.x * size
  const north = WORLD_HALF_METERS - tile.y * size
  const box = [west, north - size, west + size, north].map((value) => value.toFixed(3)).join(',')
  return (
    `${CLOUDS_URL}?service=WMS&version=1.1.1&request=GetMap&layers=${CLOUDS_LAYER}&styles=` +
    `&format=image/jpeg&bgcolor=0x000000&srs=EPSG:3857&width=256&height=256` +
    `&bbox=${box}&time=${new Date(tile.time).toISOString()}`
  )
}

// The times (oldest first) cloud images are available for; empty if the download failed.
export async function downloadCloudTimes(): Promise<number[]> {
  try {
    const xml = await (await fetch(`${CLOUDS_URL}?service=WMS&version=1.3.0&request=GetCapabilities`)).text()
    const layer = xml.indexOf(`<Name>${CLOUDS_LAYER}</Name>`)
    const start = layer < 0 ? -1 : xml.indexOf('<Dimension name="time"', layer)
    const open = start < 0 ? -1 : xml.indexOf('>', start)
    const end = open < 0 ? -1 : xml.indexOf('</Dimension>', open)
    if (end < 0) {
      return []
    }
    const times = new Set<number>()
    for (const part of xml.slice(open + 1, end).split(',')) {
      for (const time of parseTimes(part.trim())) {
        times.add(time)
      }
    }
    return [...times].filter((time) => !Number.isNaN(time)).sort((a, b) => a - b)
  } catch {
    return []
  }
}

// one time, or "start/end/step" (step like PT5M)
function parseTimes(text: string): number[] {
  const parts = text.split('/')
  if (parts.length !== 3) {
    return text === '' ? [] : [Date.parse(text)]
  }
  const end = Date.parse(parts[1])
  const duration = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/.exec(parts[2])
  const step = Math.max(
    60_000,
    duration === null ? 0 : (Number(duration[1] ?? 0) * 3600 + Number(duration[2] ?? 0) * 60 + Number(duration[3] ?? 0)) * 1000,
  )
  const times: number[] = []
  // only the recent part matters
  for (let time = Math.max(Date.parse(parts[0]), end - 500 * step); time <= end; time += step) {
    times.push(time)
  }
  return times
}
