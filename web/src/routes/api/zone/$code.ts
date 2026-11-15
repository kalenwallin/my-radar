import { createFileRoute } from '@tanstack/react-router'
import { zone } from '#/server/nws'

// Simplified outline of a county or forecast zone.
export const Route = createFileRoute('/api/zone/$code')({
  server: {
    handlers: {
      GET: ({ params, request }) => zone(params.code, request),
    },
  },
})
