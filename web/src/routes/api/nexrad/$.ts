import { createFileRoute } from '@tanstack/react-router'
import { nexrad } from '#/server/nws'

// Relays radar files and their directory listings from the NWS server.
export const Route = createFileRoute('/api/nexrad/$')({
  server: {
    handlers: {
      GET: ({ params }) => nexrad(params._splat ?? ''),
    },
  },
})
