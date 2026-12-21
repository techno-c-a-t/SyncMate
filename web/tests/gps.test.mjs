import { test } from 'node:test';
import assert from 'node:assert/strict';
import { GpsOutbox } from '../public/js/gps-outbox.js';
import { drawTrajectory } from '../public/js/trajectory.js';
import { decodeWsServerEnvelope } from '../public/js/proto.js';

test('a lost ACK freezes only the first batch and preserves all later samples', async () => {
  const box = new GpsOutbox();
  box.points.push(1);
  let firstId;
  await assert.rejects(box.flush(async (_, id) => {
    firstId = id;
    throw new Error('offline');
  }));
  for (let i = 2; i <= 245; i++) box.points.push(i);
  const sent = [];
  const send = async (points, id) => {
    if (!sent.length) assert.equal(id, firstId);
    sent.push(points);
    return { acceptedCount: points.length, rejectedCount: 0 };
  };
  await Promise.all([box.flush(send), box.flush(send)]);
  assert.deepEqual(sent.map(b => b.length), [1, 100, 100, 44]);
  assert.deepEqual(sent.flat(), Array.from({ length: 245 }, (_, i) => i + 1));
  assert.equal(box.points.length, 0);
});

test('missing confirmation keeps the queue, definitive rejection consumes the point', async () => {
  const box = new GpsOutbox();
  box.points.push(1);
  await assert.rejects(box.flush(async () => ({})));
  assert.equal(box.points.length, 1);
  await box.flush(async () => ({ acceptedCount: 0, rejectedCount: 1 }));
  assert.equal(box.points.length, 0);
});

test('live WebSocket snapshot preserves the start of a new segment', () => {
  const msg = decodeWsServerEnvelope(Uint8Array.of(10, 6, 42, 4, 122, 2, 40, 1).buffer);
  assert.equal(msg.payload.participants[0].track[0].breakBefore, true);
});

function render(points) {
  globalThis.window = { devicePixelRatio: 1 };
  const paths = [];
  let path;
  const ctx = new Proxy({
    beginPath() { path = []; },
    moveTo() { path.push('move'); },
    bezierCurveTo() { path.push('curve'); },
    stroke() { if (path.includes('curve')) paths.push(path); }
  }, { get: (obj, key) => obj[key] ?? (() => {}) });
  const label = {};
  drawTrajectory({ getContext: () => ctx, getBoundingClientRect: () => ({}) }, points, '#fff', label);
  return { paths, label: label.textContent };
}

test('canvas skips gaps on every paint pass and ignores an isolated initial fix for scale', () => {
  const points = [55, 55.00003, 55.01, 55.01003].map((lat, i) => ({ lat, lon: 37, breakBefore: i === 2 }));
  const { paths } = render(points);
  assert.ok(paths.length);
  for (const p of paths) assert.deepEqual(p, ['move', 'curve', 'move', 'curve']);
  assert.match(render(points.slice(1)).label, /~3 м/);
});
