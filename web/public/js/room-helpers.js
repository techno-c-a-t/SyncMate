export function formatDuration(sec) {
  const s = Math.max(0, Math.floor(sec || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  const pad = (n) => String(n).padStart(2, '0');
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(rem)}` : `${pad(m)}:${pad(rem)}`;
}

export function formatDistance(meters) {
  const m = Math.max(0, meters || 0);
  return m >= 1000 ? `${(m / 1000).toFixed(2)} км` : `${Math.round(m)} м`;
}

export function formatPaceValue(speedMps) {
  if (!speedMps || speedMps < 0.25) return '—';
  const totalSec = Math.round(1000 / speedMps);
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  return `${min}:${String(sec).padStart(2, '0')}`;
}

export function computePersonalElapsedSec({ roomStatus, mySnap, snapshotReceivedAtMs = 0, nowMs = Date.now() }) {
  if (!roomStatus || roomStatus === 'WAITING') return 0;
  const baseSec = Math.max(0, Math.floor(mySnap?.activeDurationSec || 0));
  if (roomStatus === 'FINISHED' || mySnap?.personalFinished || mySnap?.isPaused) {
    return baseSec;
  }
  const hasStartedPersonal = Boolean(mySnap && ((mySnap.acceptedPoints || 0) > 0 || baseSec > 0));
  if (!hasStartedPersonal) return 0;
  const deltaSec = snapshotReceivedAtMs > 0
    ? Math.max(0, Math.floor((nowMs - snapshotReceivedAtMs) / 1000))
    : 0;
  return baseSec + deltaSec;
}

export function generateClientMessageId() {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  return `msg_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 10)}`;
}

export function reconcileFailedChatMessages(failedMessages, serverMessages) {
  if (!Array.isArray(failedMessages) || failedMessages.length === 0) return [];
  if (!Array.isArray(serverMessages) || serverMessages.length === 0) return failedMessages;
  const deliveredIds = new Set();
  for (const m of serverMessages) {
    if (m && typeof m.clientMessageId === 'string' && m.clientMessageId.trim()) {
      deliveredIds.add(m.clientMessageId.trim());
    }
  }
  if (deliveredIds.size === 0) return failedMessages;
  return failedMessages.filter((item) => !deliveredIds.has(item.localId));
}

export function formatGoalDistance(meters) {
  const m = Math.round(Number(meters) || 0);
  if (m < 1000) return `${m} м`;
  if (m % 1000 === 0) return `${m / 1000} км`;
  if (m % 100 === 0) return `${(m / 1000).toFixed(1)} км`;
  if (m % 10 === 0) return `${(m / 1000).toFixed(2)} км`;
  return `${m} м`;
}

export function formatGoalLabel(room) {
  if (!room) return '';
  const parts = [];
  if (room.goal && room.goal.trim()) parts.push(room.goal.trim());
  if (room.goalType && room.goalType !== 'NONE' && room.goalValue > 0) {
    if (room.goalType === 'DISTANCE_METERS') {
      parts.push(formatGoalDistance(room.goalValue));
    } else if (room.goalType === 'DURATION_SEC') {
      const sec = Math.round(room.goalValue);
      parts.push(sec >= 60 && sec % 60 === 0 ? `${sec / 60} мин` : formatDuration(sec));
    } else if (room.goalType === 'CALORIES') {
      parts.push(`${Math.round(room.goalValue)} ккал`);
    } else if (room.goalType === 'GEO_POINT') {
      parts.push('финишная точка');
    }
  }
  return parts.join(' • ');
}

export function extractFriendRequestId(request) {
  const id = request?.requestId;
  if (id === undefined || id === null || id === '') return null;
  const num = Number(id);
  return Number.isInteger(num) && num > 0 ? num : null;
}

export function mergeChatMessages(existing, incoming) {
  const byId = new Map();
  for (const m of existing || []) {
    if (m && m.id != null) byId.set(m.id, m);
  }
  for (const m of incoming || []) {
    if (m && m.id != null) byId.set(m.id, m);
  }
  return Array.from(byId.values()).sort((a, b) => Number(a.id) - Number(b.id));
}

export function advanceChatCursor(currentCursor, fetchedMessages) {
  let cursor = currentCursor ?? null;
  for (const m of fetchedMessages || []) {
    if (m && m.id != null) {
      const id = Number(m.id);
      if (cursor === null || id > cursor) cursor = id;
    }
  }
  return cursor;
}

export function mergeParticipantsWithSnapshot(roomParticipants, snapshotParticipants) {
  const snapById = new Map();
  for (const p of snapshotParticipants || []) {
    if (p && p.userId != null) snapById.set(p.userId, p);
  }

  const merged = [];
  const seen = new Set();

  for (const m of roomParticipants || []) {
    if (!m || m.id == null) continue;
    seen.add(m.id);
    const snap = snapById.get(m.id);
    if (snap) {
      merged.push({
        ...snap,
        username: snap.username || m.username,
        displayName: snap.displayName ?? m.displayName,
        avatarColor: snap.avatarColor || m.avatarColor
      });
    } else {
      merged.push({
        userId: m.id,
        username: m.username,
        displayName: m.displayName,
        avatarColor: m.avatarColor,
        hasPosition: false,
        totalDistanceMeters: 0,
        currentSpeedMps: 0,
        avgSpeedMps: 0,
        elevationGainMeters: 0,
        elevationLossMeters: 0,
        caloriesBurned: 0,
        totalSteps: 0,
        cadenceSpm: 0,
        acceptedPoints: 0,
        rejectedPoints: 0,
        isPaused: false,
        personalFinished: false,
        activeDurationSec: 0,
        track: []
      });
    }
  }

  // Keep any snapshot participant not yet reflected in room.participants
  if ((roomParticipants || []).length === 0) {
    for (const p of snapshotParticipants || []) {
      if (p && p.userId != null && !seen.has(p.userId)) {
        seen.add(p.userId);
        merged.push(p);
      }
    }
  }

  return merged.sort((a, b) => {
    const d = (b.totalDistanceMeters || 0) - (a.totalDistanceMeters || 0);
    if (d !== 0) return d;
    return Number(a.userId || 0) - Number(b.userId || 0);
  });
}

export function validateCreateRoomInput({ title, goalType, goalValueRaw }) {
  const errors = {};
  const cleanTitle = String(title || '').trim();
  if (!cleanTitle) {
    errors.title = 'Введите название комнаты';
  } else if (cleanTitle.length > 80) {
    errors.title = 'Название не должно превышать 80 символов';
  }

  let goalValue = null;
  if (goalType && goalType !== 'NONE') {
    const trimmed = String(goalValueRaw ?? '').trim();
    const num = Number(trimmed.replace(',', '.'));
    if (!trimmed || !Number.isFinite(num) || num <= 0) {
      errors.goalValue = 'Укажите положительное число для выбранной цели';
    } else {
      goalValue = num;
    }
  }

  return {
    valid: Object.keys(errors).length === 0,
    errors,
    cleanTitle,
    goalValue
  };
}

export function validateProfileInput({ displayName, bio, favoriteActivity, weightRaw }) {
  const errors = {};
  const cleanName = String(displayName || '').trim();
  const cleanBio = String(bio || '').trim();
  const cleanActivity = String(favoriteActivity || '').trim();
  const cleanWeightStr = String(weightRaw ?? '').trim().replace(',', '.');

  if (cleanName.length > 60) {
    errors.displayName = 'Отображаемое имя не должно превышать 60 символов';
  }
  if (cleanBio.length > 500) {
    errors.bio = 'Описание не должно превышать 500 символов';
  }
  if (cleanActivity.length > 40) {
    errors.favoriteActivity = 'Любимая активность не должна превышать 40 символов';
  }

  const weightNum = cleanWeightStr ? Number(cleanWeightStr) : NaN;
  if (!cleanWeightStr || !Number.isFinite(weightNum) || weightNum < 25 || weightNum > 250) {
    errors.weightKg = 'Укажите вес от 25 до 250 кг';
  }

  return {
    valid: Object.keys(errors).length === 0,
    errors,
    payload: {
      displayName: cleanName,
      bio: cleanBio,
      favoriteActivity: cleanActivity || 'Бег',
      weightKg: Number.isFinite(weightNum) ? weightNum : null
    }
  };
}
