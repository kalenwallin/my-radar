import { createFileRoute } from '@tanstack/react-router'

// Roughly where the visitor is (from their network address, as Cloudflare sees it), so the map
// can open near them before the browser shares a precise location.
export const Route = createFileRoute('/api/where')({
  server: {
    handlers: {
      GET: ({ request }) => {
        const cf = (request as Request & { cf?: { latitude?: string; longitude?: string } }).cf
        const lat = Number(cf?.latitude)
        const lon = Number(cf?.longitude)
        const known = cf?.latitude !== undefined && Number.isFinite(lat) && Number.isFinite(lon)
        return new Response(JSON.stringify(known ? { lat, lon } : null), {
          headers: { 'Content-Type': 'application/json', 'Cache-Control': 'private, no-store' },
        })
      },
    },
  },
})
