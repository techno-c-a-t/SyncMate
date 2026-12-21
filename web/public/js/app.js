import { GpsOutbox } from './gps-outbox.js?v=20261221a';
import { SyncMateApi, buildWsUrl } from './api.js?v=20261221c';
import { decodeWsServerEnvelope, encodeWsBatchEnvelope, encodeWsPingEnvelope } from './proto.js?v=20261221d';
import { drawTrajectory } from './trajectory.js?v=20261221a';
import {
  formatDuration,
  formatDistance,
  formatPaceValue,
  computePersonalElapsedSec,
  generateClientMessageId,
  reconcileFailedChatMessages,
  formatGoalLabel,
  extractFriendRequestId,
  mergeChatMessages,
  advanceChatCursor,
  mergeParticipantsWithSnapshot,
  validateCreateRoomInput,
  validateProfileInput
} from './room-helpers.js?v=20261221c';

const api = new SyncMateApi();

const state = {
  section: 'rooms',
  roomTab: 'tracks',
  profile: null,
  currentRoom: null,
  snapshot: null,
  snapshotReceivedAtMs: 0,
  roomSessionSeq: 0,
  leavingRoom: false,
  personalFinishError: false,
  roomSyncAbort: null,
  chatAbort: null,
  snapshotAbort: null,
  telemetryCardNodes: new Map(),
  publicPage: 0,
  publicTotalPages: 1,
  publicHasNext: false,
  publicQuery: '',
  publicRooms: [],
  incomingInvites: [],
  friends: [],
  friendRequests: { incoming: [], outgoing: [] },
  searchResults: [],
  chatMessages: [],
  chatCursorId: null,
  failedChatMessages: [],
  historyPage: 0,
  historyTotalPages: 1,
  historyHasNext: false,
  historyItems: [],
  historyTotals: { totalWorkouts: 0, totalDistanceMeters: 0, totalDurationSec: 0, totalCaloriesBurned: 0 },
  historyDetail: null,
  historySelectedUserId: null,
  historyTrack: [],
  historyTrackSeq: 0,
  historyTrackAbort: null,
  googleConfig: { enabled: false, clientId: '', hasWebCodeFlow: false },
  ws: null,
  wsConnected: false,
  wsRoomId: null,
  wsPingTimer: null,
  wsReconnectTimer: null,
  roomPollTimer: null,
  stopwatchTimer: null,
  gpsWatchId: null,
  telemetryErrors: new Set(),
  gpsStatus: null,
  gpsQueue: new GpsOutbox(),
  gpsFlushTimer: null,
  mockTimer: null,
  mockStep: 0,
  mockLat: 55.7158,
  mockLon: 37.5537,
  isRegisterMode: false,
  betaMode: api.betaMode
};

const $ = (id) => document.getElementById(id);

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

const recentToastAt = new Map();

function showToast(title, body = '', isError = false) {
  const key = `${isError ? 'E' : 'I'}:${title}:${body}`;
  const now = Date.now();
  if (now - (recentToastAt.get(key) || 0) < 4000) return;
  recentToastAt.set(key, now);

  const region = $('toast-region');
  while (region.childElementCount >= 3) {
    region.firstElementChild?.remove();
  }
  const card = el('div', isError ? 'toast is-error' : 'toast');
  card.append(el('div', 'toast-title', title));
  if (body) card.append(el('div', 'toast-body', body));
  region.append(card);
  setTimeout(() => card.remove(), 4200);
}

function formatActivityLabel(activityType) {
  switch (String(activityType || 'RUNNING').toUpperCase()) {
    case 'WALKING': return 'Ходьба';
    case 'CYCLING': return 'Вело';
    default: return 'Бег';
  }
}

function formatPace(speedMps) {
  if (!speedMps || speedMps < 0.25) return '— мин/км';
  const totalSec = Math.round(1000 / speedMps);
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  return `${min}:${String(sec).padStart(2, '0')} мин/км`;
}

function initials(name) {
  const clean = (name || 'SM').trim();
  const parts = clean.split(/\s+/);
  if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
  return clean.slice(0, 2).toUpperCase();
}

// --- Ping & Server URL ---

function renderPingStatus(status) {
  const authBtn = $('auth-ping-btn');
  const authTxt = $('auth-ping-text');
  const topBtn = $('top-ping-btn');
  const topTxt = $('top-ping-text');
  if (!status) {
    authBtn.className = 'badge-btn badge-neutral';
    authTxt.textContent = 'Проверка...';
    topBtn.className = 'badge-btn badge-neutral';
    topTxt.textContent = 'Пинг';
    return;
  }
  if (status.reachable) {
    authBtn.className = 'badge-btn badge-accent';
    authTxt.textContent = `Онлайн • ${status.latencyMs} мс`;
    topBtn.className = 'badge-btn badge-accent';
    topTxt.textContent = `Онлайн • ${status.latencyMs} мс`;
  } else {
    authBtn.className = 'badge-btn badge-danger';
    authTxt.textContent = 'Сервер недоступен';
    topBtn.className = 'badge-btn badge-danger';
    topTxt.textContent = 'Оффлайн';
  }
}

async function runPing(preferAuth = false, { silent = false } = {}) {
  try {
    const status = preferAuth && api.session ? await api.authPing() : await api.ping();
    renderPingStatus(status);
    return status;
  } catch (err) {
    renderPingStatus({ reachable: false, latencyMs: 0 });
    if (!silent) {
      showToast('Сервер недоступен', err.message, true);
    }
    return null;
  }
}

function syncServerUrlInputs() {
  $('auth-server-label').textContent = api.baseUrl.replace(/\/api\/v1$/, '');
  $('auth-server-input').value = api.baseUrl.replace(/\/api\/v1$/, '');
  $('settings-server-url').value = api.baseUrl.replace(/\/api\/v1$/, '');
}

// --- Mobile Navigation Drawer (<dialog> + scroll-snap + fallback) ---

function setupMobileDrawer() {
  const drawer = $('mobile-drawer');
  const openBtn = $('drawer-open');
  const closeBtn = $('drawer-close');
  const scroller = drawer.querySelector('.Drawer-scroller');
  const sheet = drawer.querySelector('.Drawer-sheet');

  if (!CSS.supports('animation-timeline: scroll()')) {
    scroller.addEventListener('scroll', () => {
      const width = Math.max(1, sheet.offsetWidth);
      const ratio = Math.max(0, Math.min(1, 1 - scroller.scrollLeft / width));
      drawer.style.setProperty('--drawer-backdrop', String(ratio));
    });
  }

  async function openDrawer() {
    drawer.showModal();
    if (!CSS.supports('scroll-initial-target', 'nearest')) {
      scroller.scrollTo({ left: scroller.offsetWidth, behavior: 'instant' });
      await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)));
    }
    scroller.scrollTo({ left: 0, behavior: 'auto' });
  }

  function closeDrawer() {
    scroller.scrollTo({ left: scroller.offsetWidth, behavior: 'auto' });
  }

  const threshold = Math.max(0.01, 1 / Math.max(320, window.innerWidth));
  const observer = new IntersectionObserver(
    (entries) => {
      const entry = entries[entries.length - 1];
      if (!drawer.open) return;
      if (entry.intersectionRatio < threshold) {
        drawer.close();
        openBtn.setAttribute('aria-expanded', 'false');
      } else if (entry.intersectionRatio >= 0.99) {
        openBtn.setAttribute('aria-expanded', 'true');
      }
    },
    { root: drawer, threshold: [threshold, 1] }
  );
  observer.observe(sheet);

  openBtn.addEventListener('click', openDrawer);
  closeBtn.addEventListener('click', closeDrawer);
  drawer.addEventListener('click', (e) => {
    if (!sheet.contains(e.target)) closeDrawer();
  });
  drawer.addEventListener('cancel', (e) => {
    if (e.cancelable) {
      e.preventDefault();
      closeDrawer();
    }
  });

  return { closeDrawer };
}

// --- Auth Form & Shell Routing ---

function setupAuthForm() {
  const form = $('auth-form');
  const userInput = $('auth-username');
  const passInput = $('auth-password');
  const userErr = $('auth-username-err');
  const passErr = $('auth-password-err');
  const submitErr = $('auth-submit-error');
  const submitBtn = $('auth-submit-btn');
  const tabLogin = $('tab-login');
  const tabRegister = $('tab-register');
  const heading = $('auth-form-heading');
  const togglePass = $('toggle-password-btn');

  function setMode(isReg) {
    state.isRegisterMode = isReg;
    tabLogin.classList.toggle('is-active', !isReg);
    tabLogin.setAttribute('aria-selected', String(!isReg));
    tabRegister.classList.toggle('is-active', isReg);
    tabRegister.setAttribute('aria-selected', String(isReg));
    heading.textContent = isReg ? 'Создать аккаунт' : 'Войти в аккаунт';
    submitBtn.textContent = isReg ? 'Зарегистрироваться' : 'Войти в SyncMate';
    passInput.setAttribute('autocomplete', isReg ? 'new-password' : 'current-password');
    submitErr.hidden = true;
  }

  tabLogin.addEventListener('click', () => setMode(false));
  tabRegister.addEventListener('click', () => setMode(true));

  togglePass.addEventListener('click', () => {
    const shown = passInput.type === 'text';
    passInput.type = shown ? 'password' : 'text';
    togglePass.setAttribute('aria-pressed', String(!shown));
    togglePass.textContent = shown ? 'Показать' : 'Скрыть';
  });

  function validateField(input, errEl, label) {
    if (!input.value.trim()) {
      errEl.textContent = `Введите ${label}`;
      input.setAttribute('aria-invalid', 'true');
      return false;
    }
    if (input.minLength > 0 && input.value.trim().length < input.minLength) {
      errEl.textContent = `Минимум ${input.minLength} симв.`;
      input.setAttribute('aria-invalid', 'true');
      return false;
    }
    errEl.textContent = '';
    input.removeAttribute('aria-invalid');
    return true;
  }

  let userEdited = false;
  let passEdited = false;
  userInput.addEventListener('input', () => {
    userEdited = true;
    userErr.textContent = '';
    userInput.removeAttribute('aria-invalid');
    submitErr.hidden = true;
  });
  passInput.addEventListener('input', () => {
    passEdited = true;
    passErr.textContent = '';
    passInput.removeAttribute('aria-invalid');
    submitErr.hidden = true;
  });
  userInput.addEventListener('blur', () => { if (userEdited) validateField(userInput, userErr, 'логин'); });
  passInput.addEventListener('blur', () => { if (passEdited) validateField(passInput, passErr, 'пароль'); });

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const okUser = validateField(userInput, userErr, 'логин');
    const okPass = validateField(passInput, passErr, 'пароль');
    if (!okUser) { userInput.focus(); return; }
    if (!okPass) { passInput.focus(); return; }

    submitBtn.disabled = true;
    submitErr.hidden = true;
    try {
      const u = userInput.value.trim();
      const p = passInput.value;
      if (state.isRegisterMode) {
        await api.register(u, p);
      } else {
        await api.login(u, p);
      }
      await onAuthenticated();
    } catch (err) {
      submitErr.textContent = err.message;
      submitErr.hidden = false;
    } finally {
      submitBtn.disabled = false;
    }
  });
}

let lastViewKey = '';

function updateShellChrome() {
  const authed = Boolean(api.session?.accessToken);
  const inRoom = Boolean(state.currentRoom);
  const nextViewKey = !authed ? 'auth' : (state.section === 'rooms' ? (inRoom ? 'rooms:active' : 'rooms:hub') : state.section);
  const viewChanged = nextViewKey !== lastViewKey;
  lastViewKey = nextViewKey;

  $('auth-view').hidden = authed;
  $('app-shell').hidden = !authed;
  if (!authed) {
    document.title = 'SyncMate — Вход';
    if (viewChanged) window.scrollTo(0, 0);
    return;
  }

  const profile = state.profile;
  const name = profile?.displayName || api.session?.username || 'Бегун';
  $('sidebar-username').textContent = name;
  $('sidebar-userid').textContent = `ID #${api.session?.userId ?? '—'}`;
  const av = $('sidebar-avatar');
  av.textContent = initials(name);
  if (profile?.avatarColor) av.style.background = profile.avatarColor;

  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.classList.toggle('is-active', btn.dataset.section === state.section);
  });

  const invitesCount = state.incomingInvites?.length || 0;
  const friendReqsCount = state.friendRequests.incoming?.length || 0;

  $('nav-badge-rooms').hidden = !inRoom;
  $('drawer-badge-rooms').hidden = !inRoom;

  for (const id of ['nav-badge-invites', 'drawer-badge-invites']) {
    const badge = $(id);
    if (!badge) continue;
    badge.hidden = invitesCount === 0;
    badge.textContent = String(invitesCount);
  }

  for (const id of ['nav-badge-friends', 'drawer-badge-friends']) {
    const badge = $(id);
    if (!badge) continue;
    badge.hidden = friendReqsCount === 0;
    badge.textContent = String(friendReqsCount);
  }

  $('section-rooms-hub').hidden = state.section !== 'rooms' || inRoom;
  $('section-active-room').hidden = state.section !== 'rooms' || !inRoom;
  $('section-history').hidden = state.section !== 'history';
  $('section-friends').hidden = state.section !== 'friends';
  $('section-profile').hidden = state.section !== 'profile';

  const titles = {
    rooms: inRoom ? ['Активная комната', 'Тренировка в реальном времени'] : ['Комнаты', 'Создайте забег или присоединитесь по инвайт-коду'],
    history: ['История тренировок', 'Завершённые пробежки, статистика и сохранённые маршруты'],
    friends: ['Друзья', 'Поиск бегунов и входящие заявки'],
    profile: ['Профиль и настройки', 'Данные бегуна, режим бета и загрузки']
  };
  const [title, subtitle] = titles[state.section];
  $('page-title').textContent = title;
  $('page-subtitle').textContent = subtitle;
  document.title = `${title} | SyncMate`;
  if (viewChanged) window.scrollTo(0, 0);
}

// --- Rooms Hub ---

async function loadHubData() {
  try {
    const [pubCodesPage, invites] = await Promise.all([
      api.getPublicRooms(state.publicPage, 12, state.publicQuery),
      api.getIncomingInvites().catch(() => [])
    ]);
    state.publicTotalPages = Math.max(1, pubCodesPage.totalPages || 1);
    state.publicHasNext = Boolean(pubCodesPage.hasNext);
    state.incomingInvites = invites || [];

    const codes = pubCodesPage.inviteCodes || [];
    const previews = await Promise.all(codes.map((c) => api.previewRoom(c).catch(() => null)));
    state.publicRooms = previews.filter(Boolean);
    renderHub();
  } catch (err) {
    showToast('Комнаты', err.message, true);
  }
}

function renderHub() {
  const invitesCard = $('incoming-invites-card');
  const invitesList = $('incoming-invites-list');
  invitesList.replaceChildren();
  invitesCard.hidden = state.incomingInvites.length === 0;
  for (const inv of state.incomingInvites) {
    const row = el('div', 'list-row list-row--actionable');
    const meta = el('div', 'list-row-meta');
    meta.append(el('div', 'user-name', inv.roomTitle || `Комната ${inv.inviteCode}`));
    const senderLabel = inv.senderDisplayName || inv.senderUsername || 'Участник';
    meta.append(el('div', 'muted-text', `От ${senderLabel} • Код: ${inv.inviteCode}`));
    const acts = el('div', 'list-row-actions');
    const acceptBtn = el('button', 'btn btn--primary btn--sm', 'Принять');
    acceptBtn.type = 'button';
    const declBtn = el('button', 'btn btn--secondary btn--sm', 'Отклонить');
    declBtn.type = 'button';

    acceptBtn.addEventListener('click', async () => {
      acceptBtn.disabled = true;
      declBtn.disabled = true;
      try {
        const room = await api.acceptInvite(inv.id);
        state.incomingInvites = state.incomingInvites.filter((item) => item.id !== inv.id);
        enterRoom(room);
      } catch (e) {
        acceptBtn.disabled = false;
        declBtn.disabled = false;
        showToast('Приглашение', e.message, true);
      }
    });
    declBtn.addEventListener('click', async () => {
      acceptBtn.disabled = true;
      declBtn.disabled = true;
      try {
        await api.declineInvite(inv.id);
        state.incomingInvites = state.incomingInvites.filter((item) => item.id !== inv.id);
        renderHub();
      } catch (e) {
        acceptBtn.disabled = false;
        declBtn.disabled = false;
        showToast('Приглашение', e.message, true);
      }
    });
    acts.append(acceptBtn, declBtn);
    row.append(meta, acts);
    invitesList.append(row);
  }

  const list = $('public-rooms-list');
  list.replaceChildren();
  if (state.publicRooms.length === 0) {
    list.append(el('p', 'muted-text', 'Открытых комнат пока нет. Создайте первую!'));
  } else {
    for (const r of state.publicRooms) {
      const tile = el('div', 'room-tile');
      const top = el('div', 'stack-list');
      top.append(el('div', 'room-tile-title', r.title));
      const badges = el('div', 'badge-row');
      badges.append(el('span', `badge ${r.status === 'TRAINING' ? 'badge-accent' : r.status === 'FINISHED' ? 'badge-neutral' : 'badge-warning'}`,
        r.status === 'TRAINING' ? 'Тренировка' : r.status === 'FINISHED' ? 'Завершена' : 'Ожидание'));
      badges.append(el('span', 'badge badge-accent', formatActivityLabel(r.activityType)));
      if (r.roomMode === 'MARATHON') badges.append(el('span', 'badge badge-purple', 'Марафон'));
      badges.append(el('span', 'badge badge-neutral', `${r.participants?.length || 0} чел.`));
      const goal = formatGoalLabel(r);
      if (goal) badges.append(el('span', 'badge badge-info', goal));
      top.append(badges);
      top.append(el('div', 'muted-text mono', r.inviteCode));

      const isClosedOrDone = Boolean(r.entryClosed) || r.status === 'FINISHED';
      const joinBtn = el('button', 'btn btn--primary btn--sm btn--full',
        r.status === 'FINISHED' ? 'Завершена' : r.entryClosed ? 'Вход закрыт' : 'Войти в комнату');
      joinBtn.type = 'button';
      joinBtn.disabled = isClosedOrDone;
      joinBtn.addEventListener('click', async () => {
        joinBtn.disabled = true;
        try {
          const joined = await api.joinRoom(r.inviteCode);
          enterRoom(joined);
        } catch (e) {
          joinBtn.disabled = false;
          showToast('Вход в комнату', e.message, true);
        }
      });

      tile.append(top, joinBtn);
      list.append(tile);
    }
  }

  $('rooms-page-label').textContent = `Стр. ${state.publicPage + 1} / ${state.publicTotalPages}`;
  $('rooms-prev-btn').disabled = state.publicPage <= 0;
  $('rooms-next-btn').disabled = !state.publicHasNext;
  updateShellChrome();
}

// --- Active Room, WebSocket & Browser GPS ---

function stopBrowserGps() {
  if (state.gpsWatchId !== null) {
    navigator.geolocation.clearWatch(state.gpsWatchId);
    state.gpsWatchId = null;
  }
  if (state.gpsFlushTimer) {
    clearInterval(state.gpsFlushTimer);
    state.gpsFlushTimer = null;
  }
  state.gpsQueue = new GpsOutbox();
  state.gpsStatus = null;
  const btn = $('web-gps-toggle-btn');
  btn.textContent = 'Старт веб-GPS';
  const st = state.currentRoom?.status;
  btn.className = `btn btn--sm ${st === 'TRAINING' ? 'btn--primary' : 'btn--secondary'}`;
}

function stopMockSimulator() {
  if (state.mockTimer) {
    clearInterval(state.mockTimer);
    state.mockTimer = null;
  }
  $('web-mock-toggle-btn').textContent = 'Симулятор GPS';
}

function abortRoomRequests() {
  if (state.roomSyncAbort) { try { state.roomSyncAbort.abort(); } catch {} state.roomSyncAbort = null; }
  if (state.chatAbort) { try { state.chatAbort.abort(); } catch {} state.chatAbort = null; }
  if (state.snapshotAbort) { try { state.snapshotAbort.abort(); } catch {} state.snapshotAbort = null; }
}

function isRoomSessionActive(roomId, seq) {
  return !state.leavingRoom && state.roomSessionSeq === seq && state.currentRoom?.id === roomId;
}

function teardownRoom() {
  state.roomSessionSeq += 1;
  state.leavingRoom = false;
  state.personalFinishError = false;
  abortRoomRequests();
  stopBrowserGps();
  stopMockSimulator();
  if (state.wsPingTimer) { clearInterval(state.wsPingTimer); state.wsPingTimer = null; }
  if (state.wsReconnectTimer) { clearTimeout(state.wsReconnectTimer); state.wsReconnectTimer = null; }
  if (state.roomPollTimer) { clearInterval(state.roomPollTimer); state.roomPollTimer = null; }
  if (state.stopwatchTimer) { clearInterval(state.stopwatchTimer); state.stopwatchTimer = null; }
  if (state.ws) {
    try { state.ws.close(1000, 'leave'); } catch {}
    state.ws = null;
  }
  state.wsConnected = false;
  state.wsRoomId = null;
  state.snapshotReceivedAtMs = 0;
  state.telemetryErrors.clear();
  state.telemetryCardNodes.clear();
  state.currentRoom = null;
  state.snapshot = null;
  state.chatMessages = [];
  state.chatCursorId = null;
  state.failedChatMessages = [];
  const grid = $('telemetry-cards-grid');
  if (grid) grid.replaceChildren();
}

function enterRoom(room) {
  teardownRoom();
  const seq = ++state.roomSessionSeq;
  state.currentRoom = room;
  state.section = 'rooms';
  updateShellChrome();
  renderActiveRoom();
  renderFailedChatMessages();

  loadChatMessages(room.id, false, seq);
  refreshTelemetry(room.id, seq);
  connectWs(room.id, seq);
  state.roomPollTimer = setInterval(() => syncCurrentRoom(seq), 5000);
  state.stopwatchTimer = setInterval(updateStopwatchUi, 1000);
}

async function syncCurrentRoom(expectedSeq = state.roomSessionSeq) {
  const room = state.currentRoom;
  if (!room || !api.session || state.leavingRoom || state.roomSessionSeq !== expectedSeq) return;
  const roomId = room.id;
  if (state.roomSyncAbort) { try { state.roomSyncAbort.abort(); } catch {} }
  const controller = new AbortController();
  state.roomSyncAbort = controller;
  try {
    const updated = await api.getRoomById(roomId, controller.signal);
    if (!isRoomSessionActive(roomId, expectedSeq)) return;
    const me = api.session?.userId;
    if (!(updated.participants || []).some((m) => m.id === me)) {
      teardownRoom();
      showToast('Комната', `Вы вышли из комнаты «${updated.title}»`, true);
      await loadHubData();
      updateShellChrome();
      return;
    }
    state.currentRoom = updated;
    if (updated.status === 'FINISHED') {
      stopBrowserGps();
      stopMockSimulator();
    }
    renderActiveRoom();
    if (!state.wsConnected) {
      await refreshTelemetry(roomId, expectedSeq);
    }
    await loadChatMessages(roomId, true, expectedSeq);
  } catch (err) {
    if (err?.name === 'AbortError' || !isRoomSessionActive(roomId, expectedSeq)) return;
    if (err.status === 403 || err.status === 404) {
      teardownRoom();
      await loadHubData();
      updateShellChrome();
    }
  } finally {
    if (state.roomSyncAbort === controller) state.roomSyncAbort = null;
  }
}

async function refreshTelemetry(roomId, expectedSeq = state.roomSessionSeq) {
  if (!isRoomSessionActive(roomId, expectedSeq)) return;
  if (state.snapshotAbort) { try { state.snapshotAbort.abort(); } catch {} }
  const controller = new AbortController();
  state.snapshotAbort = controller;
  try {
    const snapshot = await api.getTelemetrySnapshot(roomId, controller.signal);
    if (!snapshot || !isRoomSessionActive(roomId, expectedSeq)) return;
    state.snapshot = snapshot;
    state.snapshotReceivedAtMs = Date.now();
    renderActiveRoom();
  } catch {
    // Ignore aborted or background poll failure
  } finally {
    if (state.snapshotAbort === controller) state.snapshotAbort = null;
  }
}

function handleTelemetryError(roomId, code, message, expectedSeq = state.roomSessionSeq) {
  if (!isRoomSessionActive(roomId, expectedSeq) || state.telemetryErrors.has(code)) return;
  state.telemetryErrors.add(code);
  if (['INVALID_ROOM_STATE', 'ACCESS_DENIED', 'ROOM_NOT_FOUND'].includes(code)) {
    stopBrowserGps();
    stopMockSimulator();
    syncCurrentRoom(expectedSeq);
    refreshTelemetry(roomId, expectedSeq);
  }
  showToast('Телеметрия', message, true);
}

function connectWs(roomId, expectedSeq = state.roomSessionSeq) {
  if (!api.session?.accessToken || !isRoomSessionActive(roomId, expectedSeq)) return;
  if (state.ws) {
    try { state.ws.close(); } catch {}
    state.ws = null;
  }
  const url = buildWsUrl(api.baseUrl, roomId, api.session.accessToken);
  const ws = new WebSocket(url);
  ws.binaryType = 'arraybuffer';
  state.ws = ws;
  state.wsRoomId = roomId;

  ws.onopen = () => {
    if (state.ws !== ws || !isRoomSessionActive(roomId, expectedSeq)) {
      try { ws.close(); } catch {}
      return;
    }
    state.wsConnected = true;
    renderActiveRoom();
    if (state.wsPingTimer) clearInterval(state.wsPingTimer);
    state.wsPingTimer = setInterval(() => {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(encodeWsPingEnvelope(Date.now()));
      }
    }, 25000);
  };

  ws.onmessage = (evt) => {
    if (state.ws !== ws || !isRoomSessionActive(roomId, expectedSeq) || !(evt.data instanceof ArrayBuffer)) return;
    try {
      const msg = decodeWsServerEnvelope(evt.data);
      if (msg.type === 'room_snapshot') {
        state.snapshot = msg.payload;
        state.snapshotReceivedAtMs = Date.now();
        renderActiveRoom();
      } else if (msg.type === 'telemetry_ack') {
        if (msg.payload.acceptedCount > 0) state.telemetryErrors.clear();
        if (msg.payload.personalFinished) {
          stopBrowserGps();
          stopMockSimulator();
          refreshTelemetry(roomId, expectedSeq);
          showToast('Личный финиш', 'Дистанция завершена');
        }
      } else if (msg.type === 'room_status' && state.currentRoom) {
        state.currentRoom = { ...state.currentRoom, status: msg.payload };
        if (msg.payload === 'FINISHED') {
          stopBrowserGps();
          stopMockSimulator();
        }
        renderActiveRoom();
      } else if (msg.type === 'error') {
        handleTelemetryError(roomId, msg.payload.errorCode, msg.payload.message, expectedSeq);
      }
    } catch {
      // Ignore malformed frame
    }
  };

  ws.onclose = () => {
    if (state.ws !== ws) return;
    state.wsConnected = false;
    if (state.wsPingTimer) { clearInterval(state.wsPingTimer); state.wsPingTimer = null; }
    if (isRoomSessionActive(roomId, expectedSeq)) {
      renderActiveRoom();
      if (api.session) {
        state.wsReconnectTimer = setTimeout(() => connectWs(roomId, expectedSeq), 3000);
      }
    }
  };
}

function updateStopwatchUi() {
  const room = state.currentRoom;
  const badge = $('room-stopwatch-badge');
  const personalTime = $('personal-time-val');
  if (!room || room.status === 'WAITING') {
    badge.hidden = true;
    if (personalTime) personalTime.textContent = '00:00';
    return;
  }
  const startMs = state.snapshot?.startedAtMs || (room.startedAt ? Date.parse(room.startedAt) : 0);
  const mySnap = myTelemetrySnap();
  if (!startMs) {
    badge.hidden = true;
  } else {
    badge.hidden = false;
    if (room.status === 'FINISHED') {
      const endMs = state.snapshot?.finishedAtMs || (room.finishedAt ? Date.parse(room.finishedAt) : Date.now());
      badge.textContent = `Итог ${formatDuration((endMs - startMs) / 1000)}`;
    } else {
      badge.textContent = `Группа ${formatDuration((Date.now() - startMs) / 1000)}`;
    }
  }
  if (personalTime) {
    const personalSec = computePersonalElapsedSec({
      roomStatus: room.status,
      mySnap,
      snapshotReceivedAtMs: state.snapshotReceivedAtMs,
      nowMs: Date.now()
    });
    personalTime.textContent = formatDuration(personalSec);
  }
}

function renderActiveRoom() {
  const room = state.currentRoom;
  if (!room) return;
  const isOwner = room.ownerId === api.session?.userId;
  const st = room.status || 'WAITING';
  const mySnap = myTelemetrySnap();

  $('room-title').textContent = room.title;
  const stBadge = $('room-status-badge');
  stBadge.textContent = st === 'TRAINING' ? 'Тренировка' : st === 'FINISHED' ? 'Завершена' : 'Ожидание';
  stBadge.className = `badge ${st === 'TRAINING' ? 'badge-accent' : st === 'FINISHED' ? 'badge-neutral' : 'badge-warning'}`;

  $('room-activity-badge').textContent = formatActivityLabel(room.activityType);
  $('room-mode-badge').hidden = room.roomMode !== 'MARATHON';
  const goalTxt = formatGoalLabel(room);
  const gBadge = $('room-goal-badge');
  gBadge.hidden = !goalTxt;
  gBadge.textContent = goalTxt ? `Цель: ${goalTxt}` : '';

  const wsBadge = $('room-ws-badge');
  wsBadge.textContent = state.wsConnected ? `WS • тик ${room.broadcastIntervalSec}с` : 'WS оффлайн';
  wsBadge.className = `badge ${state.wsConnected ? 'badge-accent' : 'badge-warning'}`;

  $('copy-invite-btn').textContent = `Код: ${room.inviteCode}`;
  const leaveBtn = $('leave-room-btn');
  leaveBtn.textContent = state.leavingRoom ? 'Выходим...' : 'Выйти';
  leaveBtn.disabled = state.leavingRoom;
  updateStopwatchUi();

  // Personal metrics summary above feed (D5)
  const isCycling = String(room.activityType || 'RUNNING').toUpperCase() === 'CYCLING';
  $('personal-distance-val').textContent = formatDistance(mySnap?.totalDistanceMeters || 0);
  $('personal-pace-label').textContent = isCycling ? 'Скорость, км/ч' : 'Темп, мин/км';
  $('personal-pace-val').textContent = isCycling
    ? ((mySnap?.currentSpeedMps || 0) * 3.6).toFixed(1)
    : formatPaceValue(mySnap?.currentSpeedMps || 0);

  const queueBadge = $('web-queue-badge');
  const qLen = state.gpsQueue.points.length;
  if (state.gpsQueue.offline && qLen > 0) {
    queueBadge.hidden = false;
    queueBadge.textContent = `Нет ответа сервера • ${qLen} в очереди`;
  } else if (qLen > 0) {
    queueBadge.hidden = false;
    queueBadge.textContent = `Отправка GPS • ${qLen}`;
  } else {
    queueBadge.hidden = true;
  }

  // Geo & personal controls (W4 priority: room FINISHED > personalFinished > leaving > paused > tracking > finishError > training > waiting)
  const trackingOn = state.gpsWatchId !== null || state.mockTimer !== null;
  const isMyFinished = Boolean(mySnap?.personalFinished);
  const isMyPaused = Boolean(mySnap?.isPaused);
  const isMarathon = room.roomMode === 'MARATHON';

  const gpsBtn = $('web-gps-toggle-btn');
  gpsBtn.textContent = state.gpsWatchId !== null ? 'Стоп веб-GPS' : 'Старт веб-GPS';
  gpsBtn.className = `btn btn--sm ${state.gpsWatchId !== null ? 'btn--danger-outline' : (st === 'TRAINING' && !isMyFinished && !isMyPaused) ? 'btn--primary' : 'btn--secondary'}`;
  gpsBtn.disabled = state.leavingRoom || st !== 'TRAINING' || isMyFinished;

  $('web-beta-controls').hidden = !state.betaMode;
  $('web-mock-toggle-btn').disabled = state.leavingRoom || st !== 'TRAINING' || isMyFinished;
  $('web-flash-btn').disabled = state.leavingRoom || st !== 'TRAINING' || isMyFinished;

  const geoStatusEl = $('web-geo-status');
  if (st === 'FINISHED') {
    stopBrowserGps();
    stopMockSimulator();
    geoStatusEl.style.color = 'var(--text-secondary)';
    geoStatusEl.textContent = 'Тренировка завершена.';
  } else if (isMyFinished) {
    stopBrowserGps();
    stopMockSimulator();
    geoStatusEl.style.color = 'var(--accent)';
    geoStatusEl.textContent = 'Личный финиш зафиксирован. GPS остановлен.';
  } else if (state.leavingRoom) {
    geoStatusEl.style.color = 'var(--warning)';
    geoStatusEl.textContent = 'Выходим из комнаты, запись GPS остановлена...';
  } else if (isMyPaused) {
    geoStatusEl.style.color = 'var(--warning)';
    geoStatusEl.textContent = 'На личной паузе — нажмите «Продолжить», чтобы возобновить зачёт.';
  } else if (state.personalFinishError) {
    geoStatusEl.style.color = 'var(--warning)';
    geoStatusEl.textContent = 'Личный финиш не подтверждён. Запись остановлена — повторите финиш или возобновите GPS.';
  } else if (state.gpsWatchId !== null) {
    showGpsStatus();
  } else if (st === 'TRAINING') {
    geoStatusEl.style.color = 'var(--text)';
    geoStatusEl.textContent = 'Тренировка активна — нажмите «Старт веб-GPS» или наблюдайте с ПК.';
  } else {
    geoStatusEl.style.color = 'var(--text-secondary)';
    geoStatusEl.textContent = isOwner
      ? 'Нажмите «Начать тренировку», чтобы открыть запись GPS.'
      : 'Ожидание старта тренировки — после старта откроется веб-GPS.';
  }

  const showPersonalControls = st === 'TRAINING';
  $('web-personal-controls').hidden = !showPersonalControls;
  $('section-active-room').classList.toggle('has-action-dock', showPersonalControls && !isMyFinished);
  $('personal-marathon-hint').hidden = !(showPersonalControls && isMarathon && !isMyFinished);

  if (showPersonalControls) {
    const pauseBtn = $('personal-pause-btn');
    pauseBtn.textContent = isMyPaused ? 'Продолжить' : 'Пауза';
    pauseBtn.className = `btn btn--sm ${isMyPaused ? 'btn--primary' : 'btn--secondary'}`;
    pauseBtn.disabled = state.leavingRoom || isMyFinished || isMarathon;

    const finishBtn = $('personal-finish-btn');
    finishBtn.textContent = isMyFinished ? 'Финишировали' : 'Мой финиш';
    finishBtn.className = `btn btn--sm ${isMyFinished ? 'btn--secondary' : 'btn--secondary'}`;
    finishBtn.disabled = state.leavingRoom || isMyFinished;
  }

  // Owner group controls (separated from personal actions — D5/D2)
  $('owner-controls-box').hidden = !isOwner;
  if (isOwner) {
    const allParticipants = mergeParticipantsWithSnapshot(room.participants, state.snapshot?.participants);
    const activeRunnersCount = allParticipants.filter((p) => !p.personalFinished).length;
    $('owner-start-btn').disabled = state.leavingRoom || st !== 'WAITING';
    const finishAllBtn = $('owner-finish-btn');
    finishAllBtn.disabled = state.leavingRoom || st !== 'TRAINING';
    finishAllBtn.textContent = st === 'TRAINING' && activeRunnersCount > 0
      ? `Завершить для всех (${activeRunnersCount})`
      : 'Завершить для всех';
    $('owner-entry-btn').textContent = room.entryClosed ? 'Открыть вход' : 'Закрыть вход';
    $('owner-entry-btn').disabled = state.leavingRoom;
    $('owner-interval-group').querySelectorAll('button').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.interval) === room.broadcastIntervalSec);
      b.disabled = state.leavingRoom;
    });
  }

  // Members & moderation
  const membersList = $('room-members-list');
  membersList.replaceChildren();
  for (const m of room.participants || []) {
    const row = el('div', 'list-row list-row--actionable');
    const head = el('div', 'list-row-head');
    const av = el('div', 'avatar', initials(m.displayName || m.username));
    av.style.background = m.avatarColor || '#22C55E';
    const meta = el('div', 'list-row-meta');
    const title = m.displayName || m.username;
    meta.append(el('div', 'user-name', m.id === room.ownerId ? `${title} (Владелец)` : title));
    meta.append(el('div', 'muted-text', `@${m.username}`));
    head.append(av, meta);
    row.append(head);

    if (isOwner && m.id !== api.session?.userId) {
      const acts = el('div', 'list-row-actions');
      const trBtn = el('button', 'btn btn--secondary btn--sm', 'Владелец');
      trBtn.type = 'button';
      trBtn.addEventListener('click', () => handleModeration(() => api.transferOwner(room.id, m.id)));
      const kickBtn = el('button', 'btn btn--secondary btn--sm', 'Кик');
      kickBtn.type = 'button';
      kickBtn.addEventListener('click', () => handleModeration(() => api.kickUser(room.id, m.id)));
      const banBtn = el('button', 'btn btn--danger-outline btn--sm', 'Бан');
      banBtn.type = 'button';
      banBtn.addEventListener('click', () => handleModeration(() => api.banUser(room.id, m.id)));
      acts.append(trBtn, kickBtn, banBtn);
      row.append(acts);
    }
    membersList.append(row);
  }

  const banned = room.bannedUsers || [];
  $('room-moderation-card').hidden = !(isOwner && banned.length > 0);
  const banList = $('room-banned-list');
  banList.replaceChildren();
  for (const b of banned) {
    const row = el('div', 'list-row list-row--actionable');
    row.append(el('div', 'list-row-meta', `${b.displayName || b.username} (@${b.username})`));
    const acts = el('div', 'list-row-actions');
    const unbanBtn = el('button', 'btn btn--secondary btn--sm', 'Разбанить');
    unbanBtn.type = 'button';
    unbanBtn.addEventListener('click', () => handleModeration(() => api.unbanUser(room.id, b.id)));
    acts.append(unbanBtn);
    row.append(acts);
    banList.append(row);
  }

  renderTelemetryCards();
  updateShellChrome();
}

function createTelemetryCardNode(userId) {
  const card = el('article', 'telemetry-card');
  card.dataset.userId = String(userId);

  const head = el('div', 'telemetry-head');
  const av = el('div', 'avatar');
  const idCol = el('div', 'telemetry-id');
  const nameRow = el('div', 'telemetry-name-row');
  const nameEl = el('strong', '');
  const selfBadge = el('span', 'badge badge-info', 'Вы');
  const hrBadge = el('span', 'badge badge-danger');
  nameRow.append(nameEl, selfBadge, hrBadge);
  const speedEl = el('div', 'muted-text');
  idCol.append(nameRow, speedEl);
  head.append(av, idCol);

  const statusBadges = el('div', 'badge-row');
  const canvasWrap = el('div', 'telemetry-canvas-wrap');
  const canvas = el('canvas', 'telemetry-canvas');
  const scaleEl = el('span', 'canvas-scale mono', 'Ожидание GPS');
  canvasWrap.append(canvas, scaleEl);

  const metricsEl = el('div', 'metrics-strip');
  const foot = el('div', 'telemetry-foot');
  const distEl = el('span', 'distance-big mono');
  const gapBadge = el('span', 'badge badge-neutral');
  foot.append(distEl, gapBadge);

  card.append(head, statusBadges, canvasWrap, metricsEl, foot);
  return {
    card, av, nameEl, selfBadge, hrBadge, speedEl, statusBadges, canvas, scaleEl, metricsEl, distEl, gapBadge,
    lastTrackSig: '', lastBadgesSig: ''
  };
}

function renderTelemetryCards(forceRedraw = false) {
  const grid = $('telemetry-cards-grid');
  const room = state.currentRoom;
  if (!room) return;

  const participants = mergeParticipantsWithSnapshot(room.participants, state.snapshot?.participants);
  const myId = api.session?.userId;
  const me = participants.find((p) => p.userId === myId);
  const myDist = me ? (me.totalDistanceMeters || 0) : null;

  const activeIds = new Set(participants.map((p) => p.userId));
  for (const [uid, entry] of state.telemetryCardNodes.entries()) {
    if (!activeIds.has(uid)) {
      entry.card.remove();
      state.telemetryCardNodes.delete(uid);
    }
  }

  for (let idx = 0; idx < participants.length; idx++) {
    const p = participants[idx];
    const isSelf = p.userId === myId;
    let entry = state.telemetryCardNodes.get(p.userId);
    let isNew = false;
    if (!entry) {
      entry = createTelemetryCardNode(p.userId);
      state.telemetryCardNodes.set(p.userId, entry);
      isNew = true;
    }

    entry.card.className = `telemetry-card${isSelf ? ' is-self' : ''}${p.suspiciousActivity ? ' is-suspicious' : ''}`;
    const displayName = p.displayName || p.username;
    const color = p.avatarColor || '#22C55E';
    entry.av.textContent = initials(displayName);
    entry.av.style.background = color;
    entry.nameEl.textContent = displayName;
    entry.selfBadge.hidden = !isSelf;

    const showHr = Boolean(state.betaMode && p.lastHeartRate > 0);
    entry.hrBadge.hidden = !showHr;
    if (showHr) entry.hrBadge.textContent = `♥ ${p.lastHeartRate}`;

    const speedKmh = ((p.currentSpeedMps || 0) * 3.6).toFixed(1);
    const isCyclingRoom = String(state.currentRoom?.activityType || 'RUNNING').toUpperCase() === 'CYCLING';
    entry.speedEl.textContent = isCyclingRoom ? `${speedKmh} км/ч` : `${speedKmh} км/ч • ${formatPace(p.currentSpeedMps)}`;

    const badgeDefs = [];
    if (p.weatherTempC != null && Number.isFinite(p.weatherTempC)) {
      const t = Math.round(p.weatherTempC);
      const w = (p.weatherWindMps || 0).toFixed(1);
      const sum = p.weatherSummary ? ` • ${p.weatherSummary}` : '';
      badgeDefs.push(['badge badge-info', `${t > 0 ? '+' + t : t}°C • ${w} м/с${sum}`]);
    }
    if (p.track?.some((pt) => pt.breakBefore)) badgeDefs.push(['badge badge-warning', 'Разрыв трека • пропуск не зачтён']);
    if (p.isPaused) badgeDefs.push(['badge badge-warning', 'На паузе']);
    if (p.personalFinished) {
      const fTxt = p.finishReason === 'GOAL_REACHED'
        ? `Финиш ${formatDuration(p.activeDurationSec)} • Цель!`
        : `Финиш ${formatDuration(p.activeDurationSec)}`;
      badgeDefs.push(['badge badge-accent', fTxt]);
    }
    if (p.suspiciousActivity) badgeDefs.push(['badge badge-danger', 'Подозр.']);
    if (p.rejectedPoints > 0) badgeDefs.push(['badge badge-warning', `Отклонено: ${p.rejectedPoints}`]);

    const badgesSig = JSON.stringify(badgeDefs);
    if (badgesSig !== entry.lastBadgesSig) {
      entry.lastBadgesSig = badgesSig;
      entry.statusBadges.replaceChildren();
      for (const [cls, txt] of badgeDefs) {
        entry.statusBadges.append(el('span', cls, txt));
      }
      entry.statusBadges.hidden = badgeDefs.length === 0;
    }

    const gain = Math.round(p.elevationGainMeters || 0);
    const loss = Math.round(p.elevationLossMeters || 0);
    const kcal = Math.round(p.caloriesBurned || 0);
    const isCyclingRoom = String(state.currentRoom?.activityType || 'RUNNING').toUpperCase() === 'CYCLING';
    const steps = p.totalSteps || 0;
    const cadence = p.cadenceSpm > 0 ? ` (${p.cadenceSpm}/мин)` : '';
    entry.metricsEl.textContent = isCyclingRoom
      ? `↗ +${gain}м ↘ -${loss}м • ${kcal} ккал`
      : `↗ +${gain}м ↘ -${loss}м • ${kcal} ккал • ${steps} ш${cadence}`;
    entry.distEl.textContent = formatDistance(p.totalDistanceMeters);

    if (isSelf) {
      entry.gapBadge.className = 'badge badge-info';
      entry.gapBadge.textContent = p.hasPosition ? 'Ваша позиция' : 'Веб-просмотр';
    } else if (myDist === null) {
      entry.gapBadge.className = 'badge badge-neutral';
      entry.gapBadge.textContent = 'Ожидание';
    } else {
      const delta = Math.round((p.totalDistanceMeters || 0) - myDist);
      if (delta >= 5) {
        entry.gapBadge.className = 'badge badge-warning';
        entry.gapBadge.textContent = `+${formatDistance(delta)} впереди`;
      } else if (delta <= -5) {
        entry.gapBadge.className = 'badge badge-accent';
        entry.gapBadge.textContent = `−${formatDistance(Math.abs(delta))} позади`;
      } else {
        entry.gapBadge.className = 'badge badge-neutral';
        entry.gapBadge.textContent = 'Наравне';
      }
    }

    const currentAtIdx = grid.children[idx];
    if (currentAtIdx !== entry.card) {
      grid.insertBefore(entry.card, currentAtIdx || null);
    }

    const track = p.track || [];
    const lastPt = track[track.length - 1];
    const trackSig = `${track.length}:${lastPt?.timestampMs ?? 0}:${lastPt?.lat ?? 0}:${lastPt?.lon ?? 0}:${color}`;
    if (isNew || forceRedraw || trackSig !== entry.lastTrackSig) {
      entry.lastTrackSig = trackSig;
      const canvasRef = entry.canvas;
      const scaleRef = entry.scaleEl;
      requestAnimationFrame(() => drawTrajectory(canvasRef, track, color, scaleRef));
    }
  }
}

async function handleModeration(fn) {
  const roomId = state.currentRoom?.id;
  if (!roomId || state.leavingRoom) return;
  const seq = state.roomSessionSeq;
  try {
    const updated = await fn();
    if (!isRoomSessionActive(roomId, seq)) return;
    if (updated) state.currentRoom = updated;
    renderActiveRoom();
  } catch (err) {
    if (!isRoomSessionActive(roomId, seq)) return;
    showToast('Модерация', err.message, true);
  }
}

function sendPointsViaWs(schemaVersion, points) {
  if (!state.ws || state.ws.readyState !== WebSocket.OPEN || points.length === 0) return false;
  state.ws.send(encodeWsBatchEnvelope(schemaVersion, points));
  return true;
}

function myTelemetrySnap() {
  return (state.snapshot?.participants || []).find((p) => p.userId === api.session?.userId) || null;
}

function isMyPersonalPaused() {
  return Boolean(myTelemetrySnap()?.isPaused);
}

function isMyPersonalFinished() {
  return Boolean(myTelemetrySnap()?.personalFinished);
}

function showGpsStatus() {
  const status = $('web-geo-status');
  const queue = state.gpsQueue;
  status.style.color = queue.offline ? 'var(--warning)' : 'var(--accent)';
  status.textContent = queue.offline
    ? `Нет ответа сервера. В очереди GPS — ${queue.points.length}. Не закрывайте вкладку.`
    : state.gpsStatus || 'Поиск GPS-сигнала…';
  const queueBadge = $('web-queue-badge');
  if (queueBadge) {
    if (queue.offline && queue.points.length > 0) {
      queueBadge.hidden = false;
      queueBadge.textContent = `Нет ответа сервера • ${queue.points.length} в очереди`;
    } else if (queue.points.length > 0) {
      queueBadge.hidden = false;
      queueBadge.textContent = `Отправка GPS • ${queue.points.length}`;
    } else {
      queueBadge.hidden = true;
    }
  }
}

async function flushGpsBuffer() {
  const queue = state.gpsQueue;
  if (!queue.points.length) return true;
  if (state.currentRoom?.status !== 'TRAINING' || isMyPersonalPaused() || isMyPersonalFinished()) return false;
  const roomId = state.currentRoom.id;
  const seq = state.roomSessionSeq;
  const firstCaller = !queue.sending;
  try {
    const ack = await queue.flush((points, id) => {
      if (state.gpsQueue !== queue) throw new Error('Запись завершена');
      return api.ingestTelemetry(roomId, 2, points, id);
    });
    if (queue !== state.gpsQueue || !isRoomSessionActive(roomId, seq)) return false;
    if (firstCaller) {
      if (ack.acceptedCount > 0) state.telemetryErrors.clear();
      if (ack.personalFinished) stopBrowserGps();
      else showGpsStatus();
      if (!state.wsConnected || ack.personalFinished) refreshTelemetry(roomId, seq);
    }
    return !ack.personalFinished;
  } catch (err) {
    if (queue !== state.gpsQueue || !firstCaller) return false;
    if ([400, 401, 403, 404, 409].includes(err.status)) {
      stopBrowserGps();
      handleTelemetryError(roomId, err.code, err.message, seq);
    } else {
      queue.offline = true;
      showGpsStatus();
    }
    return false;
  }
}

window.addEventListener('online', flushGpsBuffer);
window.addEventListener('beforeunload', (event) => {
  if (state.gpsQueue.points.length) {
    event.preventDefault();
    event.returnValue = true;
  }
});

async function beforeWorkoutAction(action) {
  const roomId = state.currentRoom?.id;
  if (!roomId || state.leavingRoom) return;
  const seq = state.roomSessionSeq;
  if (!(await flushGpsBuffer())) {
    if (state.gpsQueue.points.length) showToast('GPS', 'Дождитесь отправки точек и повторите действие.', true);
    return;
  }
  if (isRoomSessionActive(roomId, seq)) await action();
}

function toggleBrowserGps() {
  if (state.gpsWatchId !== null) {
    if (state.gpsQueue.points.length && !confirm('Есть неотправленные точки. Остановить GPS и удалить их?')) return;
    stopBrowserGps();
    $('web-geo-status').textContent = 'Веб-GPS остановлен.';
    return;
  }
  const room = state.currentRoom;
  if (!room) return;
  if (room.status === 'WAITING') {
    const isOwner = room.ownerId === api.session?.userId;
    showToast(
      'Тренировка ещё не начата',
      isOwner ? 'Нажмите «Начать тренировку» ниже, затем включите веб-GPS.' : 'Дождитесь, пока владелец комнаты нажмёт «Начать тренировку».'
    );
    return;
  }
  if (room.status !== 'TRAINING') {
    showToast('Тренировка завершена', 'Отправка GPS недоступна в завершённой комнате.', true);
    return;
  }
  if (!navigator.geolocation) {
    showToast('Геолокация', 'Браузер не поддерживает Geolocation API', true);
    return;
  }
  if (!window.isSecureContext && location.hostname !== 'localhost' && location.hostname !== '127.0.0.1') {
    showToast('HTTPS обязателен', 'Браузерный GPS работает только по HTTPS', true);
    return;
  }
  stopMockSimulator();
  state.personalFinishError = false;
  state.telemetryErrors.clear();
  $('web-gps-toggle-btn').textContent = 'Стоп веб-GPS';
  $('web-gps-toggle-btn').className = 'btn btn--sm btn--danger-outline';
  $('web-geo-status').style.color = 'var(--text)';
  $('web-geo-status').textContent = 'Запрос координат у браузера...';

  const queue = state.gpsQueue;
  state.gpsWatchId = navigator.geolocation.watchPosition(
    (pos) => {
      if (queue !== state.gpsQueue) return;
      if (isMyPersonalPaused()) {
        const geoStatusEl = $('web-geo-status');
        geoStatusEl.style.color = 'var(--warning)';
        geoStatusEl.textContent = 'На паузе — отправка веб-GPS приостановлена.';
        return;
      }
      if (isMyPersonalFinished()) {
        stopBrowserGps();
        return;
      }
      const c = pos.coords;
      const geoStatusEl = $('web-geo-status');
      geoStatusEl.style.color = 'var(--accent)';
      geoStatusEl.textContent = state.gpsStatus = `Веб-GPS активен (±${Math.round(c.accuracy || 0)} м). Держите вкладку открытой.`;
      state.gpsQueue.points.push({
        lat: c.latitude,
        lon: c.longitude,
        timestampMs: pos.timestamp || Date.now(),
        altitudeM: Number.isFinite(c.altitude) ? c.altitude : null,
        accuracyM: Number.isFinite(c.accuracy) ? c.accuracy : null,
        speedMps: Number.isFinite(c.speed) && c.speed >= 0 ? c.speed : null
      });
      showGpsStatus();
      if (state.gpsQueue.points.length === 1) {
        flushGpsBuffer();
      }
    },
    (err) => {
      if (queue !== state.gpsQueue) return;
      if (err.code === 3 || err.code === 2) {
        $('web-geo-status').style.color = 'var(--warning)';
        $('web-geo-status').textContent = state.gpsStatus = 'Поиск GPS-сигнала (выйдите на открытое место или включите геолокацию)...';
        if (state.gpsQueue.offline) showGpsStatus();
        return;
      }
      const msg = err.code === 1
        ? 'Доступ к геолокации запрещён в настройках сайта/браузера.'
        : err.message;
      $('web-geo-status').style.color = 'var(--danger)';
      $('web-geo-status').textContent = msg;
      showToast('Веб-GPS', msg, true);
      stopBrowserGps();
    },
    { enableHighAccuracy: true, maximumAge: 5000, timeout: 25000 }
  );

  const intervalMs = Math.max(1, state.currentRoom?.broadcastIntervalSec || 2) * 1000;
  state.gpsFlushTimer = setInterval(flushGpsBuffer, intervalMs);
}

function toggleMockSimulator() {
  if (state.mockTimer) {
    stopMockSimulator();
    return;
  }
  if (state.gpsQueue.points.length) return showToast('GPS', 'Дождитесь отправки точек.', true);
  stopBrowserGps();
  state.telemetryErrors.clear();
  $('web-mock-toggle-btn').textContent = 'Стоп симулятор';
  state.mockTimer = setInterval(() => {
    if (state.currentRoom?.status !== 'TRAINING' || isMyPersonalFinished()) {
      stopMockSimulator();
      return;
    }
    if (isMyPersonalPaused()) return;
    const i = state.mockStep++;
    const angle = i * (3.2 / 120);
    const lat = 55.7158 + (120 * Math.cos(angle)) / 111320;
    const lon = 37.5537 + (120 * Math.sin(angle)) / (111320 * Math.cos((55.7158 * Math.PI) / 180));
    state.mockLat = lat;
    state.mockLon = lon;
    sendPointsViaWs(2, [{
      lat,
      lon,
      timestampMs: Date.now(),
      altitudeM: 140 + 25 * Math.sin(i * 0.15),
      steps: Math.round((i + 1) * (170 / 60)),
      accuracyM: 4.0,
      speedMps: 3.2 + 0.15 * Math.sin(i * 0.25),
      heartRate: Math.round(155 + 10 * Math.sin(i * 0.18))
    }]);
  }, 1500);
}

// --- Chat ---

async function loadChatMessages(roomId, incremental = false, expectedSeq = state.roomSessionSeq) {
  if (!isRoomSessionActive(roomId, expectedSeq)) return;
  if (state.chatAbort) { try { state.chatAbort.abort(); } catch {} }
  const controller = new AbortController();
  state.chatAbort = controller;
  try {
    const afterId = incremental ? state.chatCursorId : null;
    const incoming = await api.getChatMessages(roomId, afterId, controller.signal);
    if (!isRoomSessionActive(roomId, expectedSeq)) return;
    const list = Array.isArray(incoming) ? incoming : [];
    if (!incremental) {
      state.chatCursorId = advanceChatCursor(null, list);
      state.chatMessages = mergeChatMessages([], list);
    } else if (list.length > 0) {
      state.chatCursorId = advanceChatCursor(state.chatCursorId, list);
      state.chatMessages = mergeChatMessages(state.chatMessages, list);
    } else {
      return;
    }
    const reconciled = reconcileFailedChatMessages(state.failedChatMessages, list);
    if (reconciled.length !== state.failedChatMessages.length) {
      state.failedChatMessages = reconciled;
      renderFailedChatMessages();
    }
    renderChatMessages();
  } catch {
    // Silent on background poll or abort
  } finally {
    if (state.chatAbort === controller) state.chatAbort = null;
  }
}

async function sendChatText(txt, retryLocalId = null) {
  const roomId = state.currentRoom?.id;
  if (!roomId || state.leavingRoom) return;
  const seq = state.roomSessionSeq;
  const clientMessageId = retryLocalId || generateClientMessageId();
  try {
    const created = await api.sendChatMessage(roomId, txt, clientMessageId);
    if (!isRoomSessionActive(roomId, seq)) return;
    const nextFailed = state.failedChatMessages.filter((item) => item.localId !== clientMessageId);
    if (nextFailed.length !== state.failedChatMessages.length) {
      state.failedChatMessages = nextFailed;
      renderFailedChatMessages();
    }
    // Merge POST response by ID without advancing chatCursorId so messages created before ours are never skipped
    state.chatMessages = mergeChatMessages(state.chatMessages, [created]);
    renderChatMessages();
  } catch (err) {
    if (!isRoomSessionActive(roomId, seq)) return;
    if (retryLocalId !== null) {
      state.failedChatMessages = state.failedChatMessages.map((item) =>
        item.localId === retryLocalId ? { ...item, error: err.message, retrying: false } : item
      );
    } else {
      state.failedChatMessages.push({
        localId: clientMessageId,
        text: txt,
        error: err.message,
        retrying: false
      });
    }
    renderFailedChatMessages();
    showToast('Чат', err.message, true);
  }
}

function renderFailedChatMessages() {
  const box = $('chat-failed-list');
  if (!box) return;
  box.replaceChildren();
  box.hidden = state.failedChatMessages.length === 0;
  for (const item of state.failedChatMessages) {
    const row = el('div', 'chat-failed-item');
    const txtCol = el('div', 'chat-failed-text');
    txtCol.append(el('div', 'chat-failed-label', `Не отправлено: ${item.error || 'ошибка сети'}`));
    txtCol.append(el('div', '', item.text));
    const acts = el('div', 'list-row-actions');
    const retryBtn = el('button', 'btn btn--primary btn--sm', item.retrying ? 'Отправка...' : 'Повторить');
    retryBtn.type = 'button';
    retryBtn.disabled = Boolean(item.retrying);
    retryBtn.addEventListener('click', () => {
      item.retrying = true;
      renderFailedChatMessages();
      sendChatText(item.text, item.localId);
    });
    const dismissBtn = el('button', 'btn btn--ghost btn--sm', '✕');
    dismissBtn.type = 'button';
    dismissBtn.setAttribute('aria-label', 'Удалить неотправленное сообщение');
    dismissBtn.addEventListener('click', () => {
      state.failedChatMessages = state.failedChatMessages.filter((x) => x.localId !== item.localId);
      renderFailedChatMessages();
    });
    acts.append(retryBtn, dismissBtn);
    row.append(txtCol, acts);
    box.append(row);
  }
}

function renderChatMessages() {
  const box = $('chat-messages-list');
  box.replaceChildren();
  if (state.chatMessages.length === 0) {
    box.append(el('p', 'muted-text', 'Сообщений пока нет. Подбодрите команду!'));
    return;
  }
  const myId = api.session?.userId;
  for (const m of state.chatMessages) {
    const msg = el('div', `chat-msg${m.senderId === myId ? ' is-self' : ''}`);
    const t = m.createdAt ? new Date(m.createdAt).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' }) : '';
    msg.append(el('div', 'chat-meta', `${m.senderDisplayName || m.senderUsername} • ${t}`));
    msg.append(el('div', '', m.content));
    box.append(msg);
  }
  box.scrollTop = box.scrollHeight;
}

// --- Friends & Profile ---

async function loadSocialData() {
  try {
    const [friends, reqs, invites] = await Promise.all([
      api.getFriends().catch(() => []),
      api.getFriendRequests().catch(() => ({ incoming: [], outgoing: [] })),
      api.getIncomingInvites().catch(() => [])
    ]);
    state.friends = friends || [];
    state.friendRequests = reqs || { incoming: [], outgoing: [] };
    state.incomingInvites = invites || [];
    renderFriends();
    if (state.section === 'rooms' && !state.currentRoom) renderHub();
    updateShellChrome();
  } catch (err) {
    showToast('Друзья', err.message, true);
  }
}

function renderFriends() {
  const searchList = $('friend-search-results');
  searchList.replaceChildren();
  for (const u of state.searchResults) {
    const row = el('div', 'list-row list-row--actionable');
    row.append(el('div', 'list-row-meta', `${u.displayName || u.username} (@${u.username})`));
    const acts = el('div', 'list-row-actions');
    const addBtn = el('button', 'btn btn--primary btn--sm', 'Добавить');
    addBtn.type = 'button';
    addBtn.addEventListener('click', async () => {
      addBtn.disabled = true;
      try {
        await api.sendFriendRequest(u.username);
        showToast('Друзья', `Заявка отправлена @${u.username}`);
        await loadSocialData();
      } catch (e) {
        addBtn.disabled = false;
        showToast('Друзья', e.message, true);
      }
    });
    acts.append(addBtn);
    row.append(acts);
    searchList.append(row);
  }

  const reqIn = $('friend-requests-in');
  reqIn.replaceChildren();
  const incoming = state.friendRequests.incoming || [];
  if (incoming.length === 0) {
    reqIn.append(el('p', 'muted-text', 'Нет входящих заявок.'));
  } else {
    for (const r of incoming) {
      const reqId = extractFriendRequestId(r);
      const row = el('div', 'list-row list-row--actionable');
      const meta = el('div', 'list-row-meta');
      meta.append(el('div', 'user-name', r.displayName || r.username));
      meta.append(el('div', 'muted-text', `@${r.username}`));
      const acts = el('div', 'list-row-actions');
      const ok = el('button', 'btn btn--primary btn--sm', 'Принять');
      ok.type = 'button';
      const no = el('button', 'btn btn--secondary btn--sm', 'Отклонить');
      no.type = 'button';
      if (reqId === null) {
        ok.disabled = true;
        no.disabled = true;
      } else {
        ok.addEventListener('click', async () => {
          ok.disabled = true;
          no.disabled = true;
          try {
            await api.acceptFriendRequest(reqId);
            showToast('Друзья', `${r.displayName || r.username} добавлен(а) в друзья`);
            await loadSocialData();
          } catch (e) {
            ok.disabled = false;
            no.disabled = false;
            showToast('Заявка', e.message, true);
          }
        });
        no.addEventListener('click', async () => {
          ok.disabled = true;
          no.disabled = true;
          try {
            await api.declineFriendRequest(reqId);
            await loadSocialData();
          } catch (e) {
            ok.disabled = false;
            no.disabled = false;
            showToast('Заявка', e.message, true);
          }
        });
      }
      acts.append(ok, no);
      row.append(meta, acts);
      reqIn.append(row);
    }
  }

  const fList = $('friends-list');
  fList.replaceChildren();
  if (state.friends.length === 0) {
    fList.append(el('p', 'muted-text', 'Список друзей пока пуст.'));
  } else {
    for (const f of state.friends) {
      const row = el('div', 'list-row list-row--actionable');
      const head = el('div', 'list-row-head');
      const av = el('div', 'avatar', initials(f.displayName || f.username));
      av.style.background = f.avatarColor || '#38BDF8';
      const meta = el('div', 'list-row-meta');
      meta.append(el('div', 'user-name', f.displayName || f.username));
      const subText = f.favoriteActivity ? `@${f.username} • ${f.favoriteActivity}` : `@${f.username}`;
      meta.append(el('div', 'muted-text', subText));
      head.append(av, meta);
      const acts = el('div', 'list-row-actions');
      const del = el('button', 'btn btn--danger-outline btn--sm', 'Удалить');
      del.type = 'button';
      del.addEventListener('click', async () => {
        del.disabled = true;
        try {
          await api.removeFriend(f.userId);
          await loadSocialData();
        } catch (e) {
          del.disabled = false;
          showToast('Друзья', e.message, true);
        }
      });
      acts.append(del);
      row.append(head, acts);
      fList.append(row);
    }
  }
}

function clearProfileErrors() {
  for (const [inputId, errId] of [
    ['prof-display-name', 'prof-display-name-err'],
    ['prof-bio', 'prof-bio-err'],
    ['prof-activity', 'prof-activity-err'],
    ['prof-weight', 'prof-weight-err']
  ]) {
    $(inputId)?.removeAttribute('aria-invalid');
    const errEl = $(errId);
    if (errEl) errEl.textContent = '';
  }
  const submitErr = $('profile-submit-error');
  if (submitErr) submitErr.hidden = true;
}

function renderProfile() {
  const p = state.profile;
  clearProfileErrors();
  if (p) {
    $('prof-display-name').value = p.displayName || '';
    $('prof-bio').value = p.bio || '';
    $('prof-activity').value = p.favoriteActivity || 'Бег';
    $('prof-weight').value = p.weightKg != null ? String(p.weightKg) : '';
    if (p.avatarColor) $('prof-color').value = p.avatarColor.toUpperCase();
  }
  $('settings-beta-toggle').checked = state.betaMode;
  syncServerUrlInputs();
}

// --- History ---

function formatDateTime(iso) {
  if (!iso) return '—';
  try {
    return new Date(iso).toLocaleString('ru-RU', {
      day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit'
    });
  } catch {
    return iso;
  }
}

function cancelHistoryTrackRequest() {
  state.historyTrackSeq += 1;
  if (state.historyTrackAbort) {
    try { state.historyTrackAbort.abort(); } catch {}
    state.historyTrackAbort = null;
  }
}

async function loadHistory() {
  cancelHistoryTrackRequest();
  state.historyDetail = null;
  $('history-list-view').hidden = false;
  $('history-detail-view').hidden = true;
  try {
    const data = await api.getHistory(state.historyPage, 12);
    state.historyItems = data.content || [];
    state.historyTotalPages = Math.max(1, data.totalPages || 1);
    state.historyHasNext = Boolean(data.hasNext);
    state.historyTotals = data.totals || { totalWorkouts: 0, totalDistanceMeters: 0, totalDurationSec: 0, totalCaloriesBurned: 0 };
    renderHistoryList();
  } catch (err) {
    showToast('История', err.message, true);
  }
}

function renderHistoryList() {
  const t = state.historyTotals;
  $('hist-total-count').textContent = String(t.totalWorkouts ?? 0);
  $('hist-total-dist').textContent = formatDistance(t.totalDistanceMeters || 0);
  $('hist-total-dur').textContent = formatDuration(t.totalDurationSec || 0);
  $('hist-total-cal').textContent = `${Math.round(t.totalCaloriesBurned || 0)} ккал`;

  $('history-page-info').textContent = `Стр. ${state.historyPage + 1} / ${state.historyTotalPages}`;
  $('history-prev-btn').disabled = state.historyPage <= 0;
  $('history-next-btn').disabled = !state.historyHasNext;

  const list = $('history-list');
  list.replaceChildren();
  if (state.historyItems.length === 0) {
    list.append(el('p', 'muted-text', 'Завершённых тренировок с телеметрией пока нет.'));
    return;
  }

  for (const item of state.historyItems) {
    const card = el('div', 'list-row history-card');
    const meta = el('div', 'list-row-meta');
    const titleRow = el('div', 'badge-row');
    titleRow.append(el('strong', '', item.title || `Тренировка #${item.roomId}`));
    titleRow.append(el('span', 'badge badge-accent', formatActivityLabel(item.activityType)));
    titleRow.append(el('span', item.roomMode === 'MARATHON' ? 'badge badge-warning' : 'badge badge-neutral',
      item.roomMode === 'MARATHON' ? 'Марафон' : 'Обычный'));
    if (item.participantCount > 1) {
      titleRow.append(el('span', 'badge badge-accent', `#${item.myRank} из ${item.participantCount}`));
    }
    if (item.suspiciousActivity) {
      titleRow.append(el('span', 'badge badge-danger', 'Анти-чит'));
    }
    meta.append(titleRow);

    const isCyclingItem = String(item.activityType || 'RUNNING').toUpperCase() === 'CYCLING';
    const speedMetric = isCyclingItem ? `${((item.avgSpeedMps || 0) * 3.6).toFixed(1)} км/ч` : formatPace(item.avgSpeedMps);
    const summaryLine = `${formatDateTime(item.recordedAt)} • ${formatDistance(item.totalDistanceMeters)} • ${formatDuration(item.activeDurationSec)} • ${speedMetric} • ${Math.round(item.caloriesBurned)} ккал`;
    meta.append(el('div', 'muted-text', summaryLine));
    card.append(meta);

    const openBtn = el('button', 'btn btn--secondary btn--sm', 'Подробнее');
    openBtn.type = 'button';
    openBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      openHistoryDetail(item.roomId);
    });
    card.addEventListener('click', () => openHistoryDetail(item.roomId));
    card.append(openBtn);
    list.append(card);
  }
}

async function openHistoryDetail(roomId) {
  cancelHistoryTrackRequest();
  const detailSeq = state.historyTrackSeq;
  try {
    const detail = await api.getHistoryDetail(roomId);
    if (detailSeq !== state.historyTrackSeq) return;
    state.historyDetail = detail;
    state.historySelectedUserId = api.session?.userId ?? null;
    state.historyTrack = detail.myTrack || [];
    $('history-list-view').hidden = true;
    $('history-detail-view').hidden = false;
    renderHistoryDetail();
    window.scrollTo(0, 0);
  } catch (err) {
    showToast('История', err.message, true);
  }
}

function renderHistoryDetail() {
  const detail = state.historyDetail;
  if (!detail) return;
  const s = detail.summary;
  $('hist-detail-title').textContent = s.title || `Тренировка #${s.roomId}`;
  const weather = s.weatherSummary ? ` • ${s.weatherSummary}${s.weatherTempC != null ? ` (${Math.round(s.weatherTempC)}°C)` : ''}` : '';
  $('hist-detail-meta').textContent = `${formatDateTime(s.recordedAt)} • Код: ${s.inviteCode} • Место #${s.myRank} из ${s.participantCount}${weather}`;

  const stats = $('hist-detail-stats');
  stats.replaceChildren();
  const isCyclingDetail = String(s.activityType || 'RUNNING').toUpperCase() === 'CYCLING';
  const tiles = [
    ['Дистанция', formatDistance(s.totalDistanceMeters)],
    ['Время', formatDuration(s.activeDurationSec)],
    [isCyclingDetail ? 'Ср. скорость' : 'Ср. темп', isCyclingDetail ? `${((s.avgSpeedMps || 0) * 3.6).toFixed(1)} км/ч` : formatPace(s.avgSpeedMps)],
    ['Калории', `${Math.round(s.caloriesBurned)} ккал`],
    ['Набор / сброс', `+${Math.round(s.elevationGainMeters)} / -${Math.round(s.elevationLossMeters)} м`],
    ['Активность', formatActivityLabel(s.activityType)]
  ];
  for (const [k, v] of tiles) {
    const c = el('div', 'card kpi-card');
    c.append(el('span', 'eyebrow', k), el('strong', 'kpi-value', v));
    stats.append(c);
  }

  const partsList = $('hist-participants-list');
  partsList.replaceChildren();
  let selectedColor = '#22C55E';
  let selectedName = 'Ваш трек';
  for (const p of detail.participants || []) {
    const isSelected = p.userId === state.historySelectedUserId;
    if (isSelected) {
      selectedColor = p.avatarColor || '#22C55E';
      selectedName = p.displayName || p.username;
    }
    const row = el('div', 'list-row history-card');
    if (isSelected) row.style.borderColor = selectedColor;
    const head = el('div', 'list-row-head');
    const av = el('div', 'avatar', `#${p.rank}`);
    av.style.background = p.avatarColor || '#22C55E';
    const meta = el('div', 'list-row-meta');
    meta.append(el('div', 'user-name', `${p.displayName || p.username} (@${p.username})`));
    meta.append(el('div', 'muted-text', `${formatDistance(p.totalDistanceMeters)} • ${formatDuration(p.activeDurationSec)} • ${Math.round(p.caloriesBurned)} ккал`));
    head.append(av, meta);
    const viewBtn = el('button', isSelected ? 'btn btn--primary btn--sm' : 'btn btn--secondary btn--sm', isSelected ? 'На карте' : 'Трек');
    viewBtn.type = 'button';
    const selectParticipant = async () => {
      cancelHistoryTrackRequest();
      const reqSeq = state.historyTrackSeq;
      const controller = new AbortController();
      state.historyTrackAbort = controller;
      try {
        const track = await api.getHistoryTrack(s.roomId, p.userId, controller.signal);
        if (reqSeq !== state.historyTrackSeq || state.historyDetail?.summary?.roomId !== s.roomId) return;
        state.historySelectedUserId = p.userId;
        state.historyTrack = track || [];
        renderHistoryDetail();
      } catch (e) {
        if (e?.name === 'AbortError' || reqSeq !== state.historyTrackSeq) return;
        showToast('Трек', e.message, true);
      } finally {
        if (state.historyTrackAbort === controller) state.historyTrackAbort = null;
      }
    };
    viewBtn.addEventListener('click', (e) => { e.stopPropagation(); selectParticipant(); });
    row.addEventListener('click', selectParticipant);
    row.append(head, viewBtn);
    partsList.append(row);
  }

  $('hist-track-owner').textContent = selectedName + (state.historyTrack.some((pt) => pt.breakBefore) ? ' • Разрыв трека' : '');
  requestAnimationFrame(() => {
    drawTrajectory($('history-track-canvas'), state.historyTrack, selectedColor);
  });
}

// --- Google OAuth2 ---

async function refreshGoogleAuthUi() {
  try {
    const cfg = await api.getGoogleAuthConfig();
    state.googleConfig = cfg;
    $('google-auth-block').hidden = !(cfg && cfg.enabled && cfg.hasWebCodeFlow);
  } catch {
    $('google-auth-block').hidden = true;
  }
}

function parseJwtPayloadUnsafe(jwt) {
  try {
    const part = String(jwt || '').split('.')[1];
    if (!part) return null;
    const b64 = part.replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(b64));
  } catch {
    return null;
  }
}

async function handleGoogleCallbackIfPresent() {
  if (window.location.pathname !== '/oauth/google/callback') return false;
  const params = new URLSearchParams(window.location.search);
  const error = params.get('error');
  const code = params.get('code');
  const oauthState = params.get('state');
  const redirectUri = `${window.location.origin}/oauth/google/callback`;
  window.history.replaceState({}, '', '/');

  if (error) {
    showToast('Вход через Google', `Авторизация отменена (${error})`, true);
    return false;
  }
  if (!code || !oauthState) return false;

  const statePayload = parseJwtPayloadUnsafe(oauthState);
  if (statePayload?.platform === 'mobile') {
    const deepLink = `syncmate://oauth/google?code=${encodeURIComponent(code)}&state=${encodeURIComponent(oauthState)}`;
    updateShellChrome();
    const dlg = $('info-dialog');
    $('info-dialog-title').textContent = 'Возврат в приложение SyncMate';
    const body = $('info-dialog-body');
    body.replaceChildren(el('p', 'muted-text', 'Авторизация в Google завершена. Нажмите кнопку ниже, если приложение SyncMate не открылось автоматически.'));
    const actions = $('info-dialog-actions');
    actions.replaceChildren();
    const openLink = el('a', 'btn btn--primary', 'Открыть SyncMate');
    openLink.href = deepLink;
    const closeBtn = el('button', 'btn btn--secondary', 'Закрыть');
    closeBtn.type = 'button';
    closeBtn.addEventListener('click', () => dlg.close());
    actions.append(closeBtn, openLink);
    dlg.showModal();
    window.location.href = deepLink;
    return false;
  }

  try {
    await api.loginWithGoogleCode(code, redirectUri, oauthState);
    showToast('Вход через Google', 'Добро пожаловать в SyncMate!');
    await onAuthenticated();
    return true;
  } catch (err) {
    showToast('Вход через Google', err.message, true);
    return false;
  }
}

// --- Bootstrap & Event Wiring ---

async function onAuthenticated() {
  updateShellChrome();
  try {
    state.profile = await api.getMyProfile();
    renderProfile();
  } catch {}
  await runPing(true);
  const activeRoom = await api.getMyActiveRoom().catch(() => null);
  if (activeRoom) {
    enterRoom(activeRoom);
  } else {
    await loadHubData();
  }
  await loadSocialData();
}

function bindEvents(drawerCtrl) {
  $('auth-ping-btn').addEventListener('click', () => runPing(false));
  $('top-ping-btn').addEventListener('click', () => runPing(true));
  $('room-ping-btn').addEventListener('click', () => runPing(true));
  $('settings-ping-btn').addEventListener('click', () => runPing(Boolean(api.session)));

  $('auth-apply-server-btn').addEventListener('click', () => {
    api.setBaseUrl($('auth-server-input').value);
    syncServerUrlInputs();
    runPing(false);
    refreshGoogleAuthUi();
  });

  $('google-login-btn').addEventListener('click', async () => {
    const btn = $('google-login-btn');
    btn.disabled = true;
    try {
      const redirectUri = `${window.location.origin}/oauth/google/callback`;
      const res = await api.getGoogleAuthUrl(redirectUri);
      window.location.assign(res.authUrl);
    } catch (err) {
      btn.disabled = false;
      showToast('Google OAuth2', err.message, true);
    }
  });

  $('settings-apply-url-btn').addEventListener('click', () => {
    api.setBaseUrl($('settings-server-url').value);
    syncServerUrlInputs();
    if (state.currentRoom) connectWs(state.currentRoom.id);
    runPing(Boolean(api.session));
    showToast('Сервер обновлён', api.baseUrl);
  });

  $('settings-beta-toggle').addEventListener('change', (e) => {
    state.betaMode = Boolean(e.target.checked);
    api.setBetaMode(state.betaMode);
    if (!state.betaMode) stopMockSimulator();
    renderActiveRoom();
    showToast(state.betaMode ? 'Бета-режим включён' : 'Обычный режим', state.betaMode ? 'Доступны симулятор и пульс' : 'Инструменты отладки скрыты');
  });

  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.addEventListener('click', async () => {
      state.section = btn.dataset.section;
      drawerCtrl.closeDrawer();
      updateShellChrome();
      if (state.section === 'rooms' && !state.currentRoom) await loadHubData();
      if (state.section === 'history') await loadHistory();
      if (state.section === 'friends') await loadSocialData();
      if (state.section === 'profile') {
        state.profile = await api.getMyProfile().catch(() => state.profile);
        renderProfile();
      }
    });
  });

  const resetAuthAfterLogout = () => {
    $('auth-form').reset();
    $('auth-username-err').textContent = '';
    $('auth-password-err').textContent = '';
    $('auth-username').removeAttribute('aria-invalid');
    $('auth-password').removeAttribute('aria-invalid');
    $('auth-submit-error').hidden = true;
    $('tab-login').click();
  };

  const handleLogout = async () => {
    teardownRoom();
    drawerCtrl.closeDrawer();
    await api.logout();
    state.profile = null;
    resetAuthAfterLogout();
    updateShellChrome();
  };
  $('sidebar-logout-btn').addEventListener('click', handleLogout);
  $('drawer-logout-btn').addEventListener('click', handleLogout);
  $('logout-all-btn').addEventListener('click', async () => {
    teardownRoom();
    await api.logoutAll();
    state.profile = null;
    resetAuthAfterLogout();
    updateShellChrome();
  });

  // Hub actions
  $('public-search-form').addEventListener('submit', (e) => {
    e.preventDefault();
    state.publicQuery = $('public-search-input').value.trim();
    state.publicPage = 0;
    loadHubData();
  });
  $('rooms-prev-btn').addEventListener('click', () => {
    if (state.publicPage > 0) { state.publicPage--; loadHubData(); }
  });
  $('rooms-next-btn').addEventListener('click', () => {
    if (state.publicHasNext) { state.publicPage++; loadHubData(); }
  });

  $('join-code-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const code = $('join-code-input').value.trim();
    if (!code) return;
    try {
      const room = await api.joinRoom(code);
      enterRoom(room);
    } catch (err) { showToast('Вход по коду', err.message, true); }
  });

  const infoDialog = $('info-dialog');
  const setInfoFeedback = (message = '', kind = 'danger') => {
    const fb = $('info-dialog-feedback');
    if (!fb) return;
    if (!message) {
      fb.hidden = true;
      fb.textContent = '';
      return;
    }
    fb.className = `alert ${kind === 'success' ? 'alert--success' : 'alert--danger'}`;
    fb.textContent = message;
    fb.hidden = false;
  };
  $('close-info-dialog-btn').addEventListener('click', () => infoDialog.close());

  $('preview-code-btn').addEventListener('click', async () => {
    const code = $('join-code-input').value.trim();
    if (!code) { showToast('Предпросмотр', 'Введите инвайт-код', true); return; }
    try {
      const r = await api.previewRoom(code);
      setInfoFeedback('');
      $('info-dialog-title').textContent = r.title;
      const body = $('info-dialog-body');
      const statusText = r.status === 'TRAINING' ? 'Тренировка' : r.status === 'FINISHED' ? 'Завершена' : 'Ожидание';
      body.replaceChildren(
        el('div', '', `Код: ${r.inviteCode}`),
        el('div', 'muted-text', `Статус: ${statusText} • Участников: ${r.participants?.length || 0}`),
        el('div', 'muted-text', formatGoalLabel(r) || 'Цель не задана')
      );
      const acts = $('info-dialog-actions');
      acts.replaceChildren();
      const joinBtn = el('button', 'btn btn--primary',
        r.status === 'FINISHED' ? 'Тренировка завершена' : r.entryClosed ? 'Вход закрыт' : 'Войти');
      joinBtn.type = 'button';
      joinBtn.disabled = Boolean(r.entryClosed) || r.status === 'FINISHED';
      joinBtn.addEventListener('click', async () => {
        joinBtn.disabled = true;
        try {
          const joined = await api.joinRoom(r.inviteCode);
          infoDialog.close();
          enterRoom(joined);
        } catch (err) {
          joinBtn.disabled = false;
          setInfoFeedback(err.message, 'danger');
        }
      });
      acts.append(joinBtn);
      infoDialog.showModal();
    } catch (err) { showToast('Предпросмотр', err.message, true); }
  });

  // Create room dialog (W6)
  const createDialog = $('create-room-dialog');
  const clearCreateRoomErrors = () => {
    $('new-room-title-err').textContent = '';
    $('new-room-title').removeAttribute('aria-invalid');
    $('new-room-goal-val-err').textContent = '';
    $('new-room-goal-val').removeAttribute('aria-invalid');
    $('create-room-submit-err').hidden = true;
    $('create-room-submit-err').textContent = '';
  };
  const syncGoalFieldState = () => {
    const type = $('new-room-goal-type').value;
    const valInput = $('new-room-goal-val');
    const valLabel = $('new-room-goal-val-label');
    $('new-room-goal-val-err').textContent = '';
    valInput.removeAttribute('aria-invalid');
    if (type === 'NONE') {
      valInput.disabled = true;
      valInput.required = false;
      valInput.value = '';
      valInput.placeholder = 'Не требуется';
      valLabel.textContent = 'Значение цели';
    } else {
      valInput.disabled = false;
      valInput.required = true;
      if (type === 'DISTANCE_METERS') {
        valLabel.textContent = 'Дистанция (м)';
        valInput.placeholder = 'Например, 5000';
      } else if (type === 'DURATION_SEC') {
        valLabel.textContent = 'Время (сек)';
        valInput.placeholder = 'Например, 1800';
      } else if (type === 'CALORIES') {
        valLabel.textContent = 'Калории (ккал)';
        valInput.placeholder = 'Например, 300';
      }
    }
  };
  $('new-room-goal-type').addEventListener('change', syncGoalFieldState);
  $('new-room-title').addEventListener('input', () => {
    $('new-room-title-err').textContent = '';
    $('new-room-title').removeAttribute('aria-invalid');
    $('create-room-submit-err').hidden = true;
  });
  $('new-room-goal-val').addEventListener('input', () => {
    $('new-room-goal-val-err').textContent = '';
    $('new-room-goal-val').removeAttribute('aria-invalid');
    $('create-room-submit-err').hidden = true;
  });

  $('open-create-room-btn').addEventListener('click', () => {
    clearCreateRoomErrors();
    syncGoalFieldState();
    createDialog.showModal();
  });
  $('close-create-room-btn').addEventListener('click', () => createDialog.close());
  $('cancel-create-room-btn').addEventListener('click', () => createDialog.close());
  $('create-room-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    clearCreateRoomErrors();
    const goalType = $('new-room-goal-type').value;
    const validation = validateCreateRoomInput({
      title: $('new-room-title').value,
      goalType,
      goalValueRaw: $('new-room-goal-val').value
    });
    if (!validation.valid) {
      if (validation.errors.title) {
        $('new-room-title-err').textContent = validation.errors.title;
        $('new-room-title').setAttribute('aria-invalid', 'true');
      }
      if (validation.errors.goalValue) {
        $('new-room-goal-val-err').textContent = validation.errors.goalValue;
        $('new-room-goal-val').setAttribute('aria-invalid', 'true');
      }
      if (validation.errors.title) $('new-room-title').focus();
      else if (validation.errors.goalValue) $('new-room-goal-val').focus();
      return;
    }
    const submitBtn = $('create-room-submit-btn');
    submitBtn.disabled = true;
    try {
      const room = await api.createRoom({
        title: validation.cleanTitle,
        goal: $('new-room-goal-text').value.trim(),
        isPublic: $('new-room-public').checked,
        broadcastIntervalSec: Number($('new-room-interval').value),
        roomMode: $('new-room-mode').value,
        activityType: $('new-room-activity').value,
        goalType,
        goalValue: validation.goalValue
      });
      createDialog.close();
      $('create-room-form').reset();
      syncGoalFieldState();
      enterRoom(room);
    } catch (err) {
      const errBox = $('create-room-submit-err');
      errBox.textContent = err.message;
      errBox.hidden = false;
    } finally {
      submitBtn.disabled = false;
    }
  });

  // Active room tabs & controls
  document.querySelectorAll('[data-roomtab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.roomTab = btn.dataset.roomtab;
      document.querySelectorAll('[data-roomtab]').forEach((b) => {
        const active = b.dataset.roomtab === state.roomTab;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-selected', String(active));
      });
      $('room-tab-tracks').hidden = state.roomTab !== 'tracks';
      $('room-tab-chat').hidden = state.roomTab !== 'chat';
      $('room-tab-members').hidden = state.roomTab !== 'members';
      if (state.roomTab === 'tracks') renderTelemetryCards(true);
    });
  });

  $('copy-invite-btn').addEventListener('click', async () => {
    if (!state.currentRoom?.inviteCode) return;
    try {
      await navigator.clipboard.writeText(state.currentRoom.inviteCode);
      showToast('Скопировано', state.currentRoom.inviteCode);
    } catch { showToast('Код комнаты', state.currentRoom.inviteCode); }
  });
  $('refresh-room-btn').addEventListener('click', () => syncCurrentRoom(state.roomSessionSeq));

  // Leave room with "Leaving" state, request cancellation & /rooms/my reconciliation (W2)
  $('leave-room-btn').addEventListener('click', () => beforeWorkoutAction(async () => {
    if (!state.currentRoom || state.leavingRoom) return;
    const id = state.currentRoom.id;
    const leavingSeq = ++state.roomSessionSeq;
    state.leavingRoom = true;
    abortRoomRequests();
    stopBrowserGps();
    stopMockSimulator();
    if (state.roomPollTimer) { clearInterval(state.roomPollTimer); state.roomPollTimer = null; }
    if (state.wsReconnectTimer) { clearTimeout(state.wsReconnectTimer); state.wsReconnectTimer = null; }
    if (state.wsPingTimer) { clearInterval(state.wsPingTimer); state.wsPingTimer = null; }
    if (state.ws) {
      try { state.ws.close(1000, 'leaving'); } catch {}
      state.ws = null;
      state.wsConnected = false;
    }
    renderActiveRoom();

    try {
      await api.leaveRoom(id);
    } catch (err) {
      if (state.roomSessionSeq !== leavingSeq || state.currentRoom?.id !== id) return;
      // Reconcile uncertain outcome against /rooms/my
      let reconciled = false;
      try {
        const active = await api.getMyActiveRoom();
        if (state.roomSessionSeq !== leavingSeq) return;
        if (!active || active.id !== id) {
          reconciled = true;
          if (active) {
            enterRoom(active);
            return;
          }
        }
      } catch {
        // Still offline / uncertain
      }
      if (!reconciled) {
        state.leavingRoom = false;
        const resumeSeq = ++state.roomSessionSeq;
        connectWs(id, resumeSeq);
        state.roomPollTimer = setInterval(() => syncCurrentRoom(resumeSeq), 5000);
        renderActiveRoom();
        showToast('Выход не подтверждён', 'Запись GPS остановлена. Проверьте соединение и повторите выход.', true);
        return;
      }
    }
    if (state.roomSessionSeq !== leavingSeq || state.currentRoom?.id !== id) return;
    teardownRoom();
    await loadHubData();
    updateShellChrome();
  }));

  $('web-gps-toggle-btn').addEventListener('click', toggleBrowserGps);
  $('web-mock-toggle-btn').addEventListener('click', toggleMockSimulator);
  $('web-flash-btn').addEventListener('click', () => {
    if (state.currentRoom?.status !== 'TRAINING') return;
    sendPointsViaWs(2, [{
      lat: state.mockLat + 500 / 111320,
      lon: state.mockLon,
      timestampMs: Date.now(),
      speedMps: 500,
      heartRate: 160
    }]);
    showToast('Вброс флеша', 'Отправлен тестовый скачок +500 м');
  });

  $('personal-pause-btn').addEventListener('click', () => beforeWorkoutAction(async () => {
    if (!state.currentRoom || state.leavingRoom) return;
    const roomId = state.currentRoom.id;
    const seq = state.roomSessionSeq;
    const btn = $('personal-pause-btn');
    btn.disabled = true;
    try {
      const snapshot = isMyPersonalPaused()
        ? await api.resumePersonal(roomId)
        : await api.pausePersonal(roomId);
      if (!isRoomSessionActive(roomId, seq)) return;
      state.personalFinishError = false;
      state.snapshot = snapshot;
      state.snapshotReceivedAtMs = Date.now();
      renderActiveRoom();
    } catch (e) {
      if (!isRoomSessionActive(roomId, seq)) return;
      renderActiveRoom();
      showToast('Пауза', e.message, true);
    }
  }));

  $('personal-finish-btn').addEventListener('click', () => beforeWorkoutAction(async () => {
    const roomId = state.currentRoom?.id;
    if (!roomId || state.leavingRoom) return;
    const seq = state.roomSessionSeq;
    const btn = $('personal-finish-btn');
    btn.disabled = true;
    try {
      const snapshot = await api.finishPersonal(roomId);
      if (!isRoomSessionActive(roomId, seq)) return;
      state.personalFinishError = false;
      state.snapshot = snapshot;
      state.snapshotReceivedAtMs = Date.now();
      stopBrowserGps();
      stopMockSimulator();
      renderActiveRoom();
    } catch (e) {
      if (!isRoomSessionActive(roomId, seq)) return;
      stopBrowserGps();
      stopMockSimulator();
      state.personalFinishError = true;
      renderActiveRoom();
      showToast('Личный финиш не подтверждён', `${e.message}. Запись остановлена — повторите финиш или возобновите GPS.`, true);
    }
  }));

  $('owner-start-btn').addEventListener('click', () => handleModeration(() => api.startWorkout(state.currentRoom.id)));

  // Owner group finish requires confirmation showing how many participants are still running (D5/D2)
  $('owner-finish-btn').addEventListener('click', () => {
    const room = state.currentRoom;
    if (!room || state.leavingRoom) return;
    const allParticipants = mergeParticipantsWithSnapshot(room.participants, state.snapshot?.participants);
    const activeCount = allParticipants.filter((p) => !p.personalFinished).length;
    setInfoFeedback('');
    $('info-dialog-title').textContent = 'Завершить тренировку для всех?';
    const body = $('info-dialog-body');
    const summaryText = activeCount > 0
      ? `Сейчас ещё продолжают тренировку: ${activeCount} чел. После общего финиша запись остановится у всех участников.`
      : 'Все участники уже финишировали. Завершить комнату и сохранить итоги?';
    body.replaceChildren(el('p', 'muted-text', summaryText));
    const acts = $('info-dialog-actions');
    acts.replaceChildren();
    const cancelBtn = el('button', 'btn btn--secondary', 'Отмена');
    cancelBtn.type = 'button';
    cancelBtn.addEventListener('click', () => infoDialog.close());
    const confirmBtn = el('button', 'btn btn--warning', activeCount > 0 ? `Завершить для всех (${activeCount})` : 'Завершить для всех');
    confirmBtn.type = 'button';
    confirmBtn.addEventListener('click', () => {
      infoDialog.close();
      beforeWorkoutAction(() => handleModeration(() => api.finishWorkout(room.id)));
    });
    acts.append(cancelBtn, confirmBtn);
    infoDialog.showModal();
  });

  $('owner-entry-btn').addEventListener('click', () => handleModeration(() => api.updateEntryClosed(state.currentRoom.id, !state.currentRoom.entryClosed)));
  $('owner-interval-group').querySelectorAll('button').forEach((b) => {
    b.addEventListener('click', () => handleModeration(() => api.updateBroadcastInterval(state.currentRoom.id, Number(b.dataset.interval))));
  });

  $('open-invite-friend-btn').addEventListener('click', async () => {
    if (!state.currentRoom) return;
    const roomId = state.currentRoom.id;
    try {
      const freshFriends = await api.getFriends();
      if (Array.isArray(freshFriends)) state.friends = freshFriends;
    } catch {}
    if (state.currentRoom?.id !== roomId) return;
    setInfoFeedback('');
    $('info-dialog-title').textContent = 'Пригласить друга';
    const body = $('info-dialog-body');
    body.replaceChildren();
    if (state.friends.length === 0) {
      body.append(el('p', 'muted-text', 'Сначала добавьте друзей в разделе «Друзья».'));
    } else {
      for (const f of state.friends) {
        const row = el('div', 'list-row list-row--actionable');
        row.append(el('div', 'list-row-meta', `${f.displayName || f.username} (@${f.username})`));
        const acts = el('div', 'list-row-actions');
        const btn = el('button', 'btn btn--primary btn--sm', 'Пригласить');
        btn.type = 'button';
        btn.addEventListener('click', async () => {
          btn.disabled = true;
          setInfoFeedback('');
          try {
            await api.inviteFriend(roomId, f.userId);
            btn.textContent = 'Отправлено';
            setInfoFeedback(`Приглашение отправлено @${f.username}`, 'success');
          } catch (e) {
            btn.disabled = false;
            setInfoFeedback(e.message, 'danger');
          }
        });
        acts.append(btn);
        row.append(acts);
        body.append(row);
      }
    }
    const acts = $('info-dialog-actions');
    const closeBtn = el('button', 'btn btn--secondary', 'Закрыть');
    closeBtn.type = 'button';
    closeBtn.addEventListener('click', () => infoDialog.close());
    acts.replaceChildren(closeBtn);
    infoDialog.showModal();
  });

  $('chat-send-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!state.currentRoom || state.leavingRoom) return;
    const input = $('chat-input');
    const txt = input.value.trim();
    if (!txt) return;
    input.value = '';
    await sendChatText(txt);
  });
  $('chat-input').addEventListener('keydown', (e) => {
    if (e.isComposing) return;
  });

  // History
  $('history-refresh-btn').addEventListener('click', () => loadHistory());
  $('history-prev-btn').addEventListener('click', () => {
    if (state.historyPage > 0) { state.historyPage--; loadHistory(); }
  });
  $('history-next-btn').addEventListener('click', () => {
    if (state.historyHasNext) { state.historyPage++; loadHistory(); }
  });
  $('hist-back-btn').addEventListener('click', () => {
    cancelHistoryTrackRequest();
    state.historyDetail = null;
    $('history-detail-view').hidden = true;
    $('history-list-view').hidden = false;
    window.scrollTo(0, 0);
  });

  // Friends
  $('friend-search-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const q = $('friend-search-input').value.trim();
    if (!q) { state.searchResults = []; renderFriends(); return; }
    try {
      state.searchResults = await api.searchUsers(q);
      renderFriends();
    } catch (err) { showToast('Поиск', err.message, true); }
  });

  // Profile (W8)
  for (const [inputId, errId] of [
    ['prof-display-name', 'prof-display-name-err'],
    ['prof-bio', 'prof-bio-err'],
    ['prof-activity', 'prof-activity-err'],
    ['prof-weight', 'prof-weight-err']
  ]) {
    $(inputId).addEventListener('input', () => {
      $(inputId).removeAttribute('aria-invalid');
      $(errId).textContent = '';
      $('profile-submit-error').hidden = true;
    });
  }

  $('profile-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    clearProfileErrors();
    const validation = validateProfileInput({
      displayName: $('prof-display-name').value,
      bio: $('prof-bio').value,
      favoriteActivity: $('prof-activity').value,
      weightRaw: $('prof-weight').value
    });
    if (!validation.valid) {
      const fieldMap = [
        ['displayName', 'prof-display-name', 'prof-display-name-err'],
        ['bio', 'prof-bio', 'prof-bio-err'],
        ['favoriteActivity', 'prof-activity', 'prof-activity-err'],
        ['weightKg', 'prof-weight', 'prof-weight-err']
      ];
      let firstInvalid = null;
      for (const [key, inputId, errId] of fieldMap) {
        if (validation.errors[key]) {
          $(inputId).setAttribute('aria-invalid', 'true');
          $(errId).textContent = validation.errors[key];
          if (!firstInvalid) firstInvalid = $(inputId);
        }
      }
      firstInvalid?.focus();
      return;
    }
    const submitBtn = $('profile-submit-btn');
    submitBtn.disabled = true;
    try {
      state.profile = await api.updateMyProfile({
        ...validation.payload,
        avatarColor: $('prof-color').value
      });
      renderProfile();
      updateShellChrome();
      showToast('Профиль', 'Изменения сохранены');
    } catch (err) {
      const errBox = $('profile-submit-error');
      errBox.textContent = err.message;
      errBox.hidden = false;
    } finally {
      submitBtn.disabled = false;
    }
  });

  window.addEventListener('resize', () => {
    if (state.currentRoom && state.roomTab === 'tracks') renderTelemetryCards(true);
    if (state.section === 'history' && state.historyDetail) renderHistoryDetail();
  });

  // Compact mobile topbar auto-hide on downward scroll
  const topbar = document.querySelector('.topbar');
  if (topbar) {
    let lastScrollY = window.scrollY;
    window.addEventListener('scroll', () => {
      if (window.innerWidth >= 1024) {
        topbar.classList.remove('is-hidden');
        return;
      }
      const maxScroll = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      const y = Math.max(0, Math.min(window.scrollY, maxScroll));
      if (y === lastScrollY) return;
      topbar.classList.toggle('is-hidden', y > lastScrollY && y > topbar.offsetHeight);
      lastScrollY = y;
    }, { passive: true });
  }
}

// Init
(async function boot() {
  syncServerUrlInputs();
  setupAuthForm();
  const drawerCtrl = setupMobileDrawer();
  bindEvents(drawerCtrl);
  runPing(false, { silent: true });
  refreshGoogleAuthUi();

  const handledOAuth = await handleGoogleCallbackIfPresent();
  if (handledOAuth) return;

  if (api.session?.accessToken) {
    onAuthenticated();
  } else {
    updateShellChrome();
  }
})();
