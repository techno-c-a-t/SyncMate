import assert from 'node:assert/strict';
import test from 'node:test';
import {
  formatGoalLabel,
  formatPaceValue,
  computePersonalElapsedSec,
  generateClientMessageId,
  reconcileFailedChatMessages,
  extractFriendRequestId,
  mergeChatMessages,
  advanceChatCursor,
  mergeParticipantsWithSnapshot,
  validateCreateRoomInput,
  validateProfileInput
} from '../public/js/room-helpers.js';

test('W1: extracts requestId and never confuses it with userId or missing id', () => {
  assert.equal(extractFriendRequestId({ requestId: 42, userId: 7 }), 42);
  assert.equal(extractFriendRequestId({ id: 99, userId: 7 }), null);
  assert.equal(extractFriendRequestId({ requestId: null, userId: 7 }), null);
  assert.equal(extractFriendRequestId({ requestId: 0, userId: 7 }), null);
});

test('W3: chat cursor only advances from GET results and merges out-of-order POST safely', () => {
  let cursor = advanceChatCursor(null, [{ id: 5, content: 'init' }]);
  assert.equal(cursor, 5);
  // User A posts message #7 before polling message #6 from User B
  let messages = mergeChatMessages([{ id: 5, content: 'init' }], [{ id: 7, content: 'second' }]);
  // Cursor must still be 5, NOT 7!
  assert.equal(cursor, 5);
  // Next GET afterId=5 returns [6, 7]
  const fetched = [{ id: 6, content: 'first' }, { id: 7, content: 'second' }];
  cursor = advanceChatCursor(cursor, fetched);
  messages = mergeChatMessages(messages, fetched);
  assert.equal(cursor, 7);
  assert.deepEqual(messages.map((m) => m.id), [5, 6, 7]);
});

test('W5: trajectories roster merges room participants with partial snapshot', () => {
  const roomMembers = [
    { id: 1, username: 'alice', displayName: 'Alice', avatarColor: '#22C55E' },
    { id: 2, username: 'bob', displayName: 'Bob', avatarColor: '#38BDF8' }
  ];
  const snapshotParticipants = [
    { userId: 1, username: 'alice', totalDistanceMeters: 120, hasPosition: true, track: [{ lat: 55, lon: 37 }] }
  ];
  const merged = mergeParticipantsWithSnapshot(roomMembers, snapshotParticipants);
  assert.equal(merged.length, 2);
  assert.equal(merged[0].userId, 1);
  assert.equal(merged[0].totalDistanceMeters, 120);
  assert.equal(merged[1].userId, 2);
  assert.equal(merged[1].hasPosition, false);
  assert.equal(merged[1].totalDistanceMeters, 0);
});

test('W6: goal label formats 20s, 60s, 90s and exact distances without rounding bugs', () => {
  assert.equal(formatGoalLabel({ goalType: 'DURATION_SEC', goalValue: 20 }), '00:20');
  assert.equal(formatGoalLabel({ goalType: 'DURATION_SEC', goalValue: 60 }), '1 мин');
  assert.equal(formatGoalLabel({ goalType: 'DURATION_SEC', goalValue: 90 }), '01:30');
  assert.equal(formatGoalLabel({ goalType: 'DISTANCE_METERS', goalValue: 5000 }), '5 км');
  assert.equal(formatGoalLabel({ goalType: 'DISTANCE_METERS', goalValue: 1250 }), '1.25 км');
  assert.equal(formatGoalLabel({ goalType: 'DISTANCE_METERS', goalValue: 550 }), '550 м');
});

test('W6: create room validation blocks empty goal value when goalType is selected', () => {
  const emptyGoal = validateCreateRoomInput({ title: 'Run', goalType: 'DISTANCE_METERS', goalValueRaw: '' });
  assert.equal(emptyGoal.valid, false);
  assert.ok(emptyGoal.errors.goalValue);

  const noGoal = validateCreateRoomInput({ title: 'Run', goalType: 'NONE', goalValueRaw: '' });
  assert.equal(noGoal.valid, true);
  assert.equal(noGoal.goalValue, null);
});

test('W8: profile validation matches server limits (25-250kg, 60/500/40 chars) and rejects blank weight', () => {
  assert.equal(validateProfileInput({ displayName: 'A'.repeat(61), bio: '', favoriteActivity: 'Бег', weightRaw: '70' }).valid, false);
  assert.equal(validateProfileInput({ displayName: 'A'.repeat(60), bio: 'B'.repeat(500), favoriteActivity: 'C'.repeat(40), weightRaw: '25' }).valid, true);
  assert.equal(validateProfileInput({ displayName: 'Ok', bio: '', favoriteActivity: 'Бег', weightRaw: '250' }).valid, true);
  assert.equal(validateProfileInput({ displayName: 'Ok', bio: '', favoriteActivity: 'Бег', weightRaw: '251' }).valid, false);
  assert.equal(validateProfileInput({ displayName: 'Ok', bio: '', favoriteActivity: 'Бег', weightRaw: '' }).valid, false);
});

test('Recheck #2: chat clientMessageId generation and failed queue reconciliation after GET poll', () => {
  const cid1 = generateClientMessageId();
  const cid2 = generateClientMessageId();
  assert.ok(cid1 && cid1.length <= 64);
  assert.notEqual(cid1, cid2);

  const failed = [
    { localId: cid1, text: 'Дошло, но ответ пропал', error: 'timeout' },
    { localId: cid2, text: 'Реально не дошло', error: 'offline' }
  ];
  const serverFetched = [
    { id: 101, content: 'Дошло, но ответ пропал', clientMessageId: cid1 }
  ];
  const remaining = reconcileFailedChatMessages(failed, serverFetched);
  assert.equal(remaining.length, 1);
  assert.equal(remaining[0].localId, cid2);
});

test('Recheck #3: personal clock freezes on pause (including 0s), ticks while active, never substitutes group time', () => {
  const t0 = 1_700_000_000_000;
  // Waiting -> 0
  assert.equal(computePersonalElapsedSec({ roomStatus: 'WAITING', mySnap: null, snapshotReceivedAtMs: t0, nowMs: t0 + 9000 }), 0);
  // Training, no points yet -> 0 (not group clock!)
  assert.equal(computePersonalElapsedSec({
    roomStatus: 'TRAINING',
    mySnap: { acceptedPoints: 0, activeDurationSec: 0, isPaused: false, personalFinished: false },
    snapshotReceivedAtMs: t0,
    nowMs: t0 + 15000
  }), 0);
  // Training, paused at 0s -> stays 0s!
  assert.equal(computePersonalElapsedSec({
    roomStatus: 'TRAINING',
    mySnap: { acceptedPoints: 0, activeDurationSec: 0, isPaused: true, personalFinished: false },
    snapshotReceivedAtMs: t0,
    nowMs: t0 + 25000
  }), 0);
  // Training, paused at 42s -> stays frozen at 42s even 30s later!
  assert.equal(computePersonalElapsedSec({
    roomStatus: 'TRAINING',
    mySnap: { acceptedPoints: 8, activeDurationSec: 42, isPaused: true, personalFinished: false },
    snapshotReceivedAtMs: t0,
    nowMs: t0 + 30000
  }), 42);
  // Training, resumed (not paused) -> ticks from 42s!
  assert.equal(computePersonalElapsedSec({
    roomStatus: 'TRAINING',
    mySnap: { acceptedPoints: 8, activeDurationSec: 42, isPaused: false, personalFinished: false },
    snapshotReceivedAtMs: t0,
    nowMs: t0 + 5000
  }), 47);
  // Personal finished -> stays frozen at activeDurationSec!
  assert.equal(computePersonalElapsedSec({
    roomStatus: 'TRAINING',
    mySnap: { acceptedPoints: 12, activeDurationSec: 95, isPaused: false, personalFinished: true },
    snapshotReceivedAtMs: t0,
    nowMs: t0 + 60000
  }), 95);
});

test('Recheck #4: pace value omits inline units so 320px cards never clip', () => {
  assert.equal(formatPaceValue(0), '—');
  assert.equal(formatPaceValue(0.1), '—');
  assert.equal(formatPaceValue(1000 / 630), '10:30');
  assert.equal(formatPaceValue(1000 / 315), '5:15');
});
