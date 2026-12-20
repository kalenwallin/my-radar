# MyRadar (web)

The app's start screen (the simple radar) as a web page: <https://radar.kalenwallin.com>.

TanStack Start on Cloudflare Workers. The Worker serves the page and relays the data the
browser can't fetch itself:

- `/api/nexrad/…` radar files and their listings from the NWS server (no cross-origin access)
- `/api/zone/CODE` county / forecast zone outlines, simplified and cached
- `/api/where` the visitor's rough location, used until the browser shares a precise one

Everything else (alerts, satellite tiles) is fetched by the browser directly.

```
pnpm install
npm run dev      # http://localhost:3000 (or the next free port)
npm run deploy   # build and publish to radar.kalenwallin.com
```

Cloudflare Workers Builds also builds and deploys `master` when the web app or its
shared raw map data changes. Build starts and results are posted to Discord;
see [deployment notifications](deployment-notifications/README.md).

`npm run geo` (run by dev and build) converts the map lines in `../app/src/main/res/raw`
into `public/geo`. `node scripts/gen-sites.mjs` regenerates the radar site table from
`RadarSites.kt`.

The code under `src/radar` mirrors the app's `SimpleRadar*.kt` files: `controller.ts` is the
activity, `renderer.ts` the OpenGL drawing, `nowcast.ts` the forecast, and so on.
