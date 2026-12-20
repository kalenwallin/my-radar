import { test, mock } from 'node:test';
import assert from 'node:assert/strict';
import worker, { buildNotification, deliverNotification } from './index.ts';

const env = {
  ACCOUNT_ID: '237d967ddf37a3b1587e673236320925',
  WORKER_NAME: 'radar-web',
  BRANCH: 'master',
  DISCORD_WEBHOOK_URL: 'https://discord.com/api/webhooks/123/test-token',
};
const event = (status = 'started') => ({
  type: `cf.workersBuilds.worker.build.${status}`,
  source: { workerName: 'radar-web' },
  payload: { buildUuid: 'build-id', buildTriggerMetadata: { branch: 'master', commitHash: 'abcdef123456' } },
});

test('formats build start, successful deployment, and failure messages', () => {
  for (const [status, title] of [
    ['started', '🔨 MyRadar build started'],
    ['succeeded', '✅ MyRadar deployment succeeded'],
    ['failed', '❌ MyRadar build or deployment failed'],
  ]) {
    const body = buildNotification(event(status), env);
    assert.equal(body.username, 'MyRadar Deployments');
    assert.equal(body.avatar_url, 'https://radar.kalenwallin.com/icon.png');
    assert.deepEqual(body.allowed_mentions, { parse: [] });
    assert.equal(body.embeds[0].title, title);
    assert.equal(body.embeds[0].fields[1].value, 'abcdef1');
    assert.match(body.embeds[0].url, /\/radar-web\/production\/builds\/build-id$/);
  }
});

test('ignores other Workers, preview branches, canceled events, and missing metadata', async () => {
  const preview = event();
  preview.payload.buildTriggerMetadata.branch = 'feature';
  for (const ignored of [
    { ...event(), source: { workerName: 'weather-desktop' } },
    preview, event('canceled'), {}, { type: event().type },
  ]) {
    assert.equal(buildNotification(ignored, env), null);
    const send = mock.fn();
    await deliverNotification(ignored, env, send);
    assert.equal(send.mock.callCount(), 0);
  }
});

test('requires Discord confirmation and surfaces delivery failures for retry', async () => {
  const send = mock.fn(async () => new Response('{}'));
  await deliverNotification(event(), env, send);
  const [url, options] = send.mock.calls[0].arguments;
  assert.equal(url.searchParams.get('wait'), 'true');
  assert.equal(options.method, 'POST');
  assert.equal(JSON.parse(options.body).embeds[0].title, '🔨 MyRadar build started');
  await assert.rejects(deliverNotification(event(), env, async () => new Response(null, { status: 429 })), /HTTP 429/);
  for (const invalid of ['invalid', 'http://discord.com/api/webhooks/123/token', 'https://example.com/api/webhooks/123/token']) {
    await assert.rejects(deliverNotification(event(), { ...env, DISCORD_WEBHOOK_URL: invalid }, send), /not configured correctly/);
  }
});

test('acknowledges deliveries and retries failures without exposing the webhook', async () => {
  const send = mock.method(globalThis, 'fetch', async () => new Response('{}'));
  const log = mock.method(console, 'error', () => {});
  try {
    const message = { body: event(), ack: mock.fn(), retry: mock.fn() };
    await worker.queue({ messages: [message] }, env);
    assert.equal(message.ack.mock.callCount(), 1);
    assert.equal(message.retry.mock.callCount(), 0);
    send.mock.mockImplementation(async () => { throw new Error(env.DISCORD_WEBHOOK_URL); });
    const failed = { body: event(), ack: mock.fn(), retry: mock.fn() };
    await worker.queue({ messages: [failed] }, env);
    assert.equal(failed.ack.mock.callCount(), 0);
    assert.deepEqual(failed.retry.mock.calls[0].arguments, [{ delaySeconds: 60 }]);
    assert.ok(!JSON.stringify(log.mock.calls).includes('test-token'));
  } finally {
    mock.restoreAll();
  }
});
