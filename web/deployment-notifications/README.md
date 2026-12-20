# Deployment notifications

Cloudflare Workers Builds sends production build events for `radar-web` to
`#deployments` in kalen's server. It follows MyWeather’s setup: a dedicated event
subscription and queue feed a notification Worker, which posts Discord embeds.

Only the `master` branch is delivered. Messages announce build starts, successful
deployments, and failed builds or deployments. They include the branch, short
commit hash, and Cloudflare build logs, with mentions disabled.

- Worker: `radar-deployment-notifications`
- Discord webhook: `MyRadar Deployments` in `#deployments`
- Queue: `radar-deployments` (`88b6c5aabca549b688f361143bf9d54a`)
- Failed-delivery queue: `radar-deployments-failed`
- Subscription: `radar-deployment-results` (`eb765870e38748df846483cb92dd716a`)
- Event source: `workersBuilds.worker`, Worker name `radar-web`
- Events: `build.started`, `build.succeeded`, `build.failed`

The webhook URL is stored as the Worker secret `DISCORD_WEBHOOK_URL`. Never
commit it. Failed Discord deliveries retry after 60 seconds, up to five retries,
then move to the failed-delivery queue. This Worker has no public HTTP endpoint.

The webhook avatar and notification payload use `https://radar.kalenwallin.com/icon.png`,
a 512×512 PNG rendered directly from `assets/icon.svg` in the repository root.
Regenerate it from the repository root with:

```sh
rsvg-convert --width 512 --height 512 --output web/public/icon.png assets/icon.svg
```

## Workers Builds connection

In Cloudflare, `radar-web` → **Settings** → **Builds** connects `kalenwallin/my-radar`:

- Production branch: `master`
- Root directory: `web`
- Build command: `npm run build`
- Deploy command: `npx wrangler deploy`
- Preview builds: disabled
- Package manager: pnpm 11.10.0, pinned in `web/package.json`
- Build watch paths: `web/*` and `app/src/main/res/raw/*`

The shared raw map data is included because `npm run geo` reads it during web
builds. Other Android-only changes do not redeploy the web app. Manual local
Wrangler deploys do not emit Workers Builds events.

## Maintenance

Run from `web/` with Node.js 22.18 or later:

```sh
npm run notifications:test
npm run notifications:typecheck
npm run notifications:deploy
npx wrangler secret put DISCORD_WEBHOOK_URL -c deployment-notifications/wrangler.jsonc
npx wrangler queues subscription list radar-deployments -c deployment-notifications/wrangler.jsonc
```

After changing bindings, regenerate the environment types:

```sh
npx wrangler types deployment-notifications/worker-configuration.d.ts --include-runtime false -c deployment-notifications/wrangler.jsonc
```

The event subscription is managed separately from Wrangler configuration. To
change its events, update the existing subscription instead of creating another:

```sh
npx wrangler queues subscription update radar-deployments --id eb765870e38748df846483cb92dd716a --events build.started,build.succeeded,build.failed -c deployment-notifications/wrangler.jsonc
```

Verify live delivery by running a production Workers Build and confirming both
the start and result messages in Discord. Local tests cannot verify live delivery.

[Cloudflare Workers Builds events](https://developers.cloudflare.com/workers/ci-cd/builds/event-subscriptions/)
