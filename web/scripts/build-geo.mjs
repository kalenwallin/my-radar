// Converts the Android app's map line files (res/raw) into files the web renderer can load
// straight into a vertex buffer.
//
// Source: big-endian float32, four per line segment: lat, lon, lat, lon (west longitudes
// positive). Output: little-endian float32, four per segment: x, y, x, y where x is degrees
// east and y is "Mercator degrees" north (see src/radar/geo.ts).
import { existsSync, mkdirSync, readFileSync, statSync, writeFileSync } from 'node:fs'

const FILES = { state: 'statev2', county: 'county', highway: 'hwv4' }
const rawDir = new URL('../../app/src/main/res/raw/', import.meta.url)
const outDir = new URL('../public/geo/', import.meta.url)
mkdirSync(outDir, { recursive: true })

const mercatorDegrees = (lat) =>
  (180 / Math.PI) * Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360))

for (const [name, file] of Object.entries(FILES)) {
  const sourceUrl = new URL(file, rawDir)
  const targetUrl = new URL(`${name}.bin`, outDir)
  if (!existsSync(sourceUrl)) {
    if (existsSync(targetUrl)) continue
    throw new Error(`Missing ${sourceUrl.pathname} and no built ${name}.bin to fall back on`)
  }
  if (existsSync(targetUrl) && statSync(targetUrl).mtimeMs >= statSync(sourceUrl).mtimeMs) continue
  const source = readFileSync(sourceUrl)
  const count = Math.floor(source.length / 16) * 4
  const out = new Float32Array(count)
  for (let i = 0; i < count; i += 2) {
    out[i] = -source.readFloatBE((i + 1) * 4)
    out[i + 1] = mercatorDegrees(source.readFloatBE(i * 4))
  }
  writeFileSync(targetUrl, new Uint8Array(out.buffer))
  console.log(`geo: ${name}.bin, ${count / 4} segments`)
}
