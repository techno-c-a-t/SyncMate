import { SyncMateApi, buildWsUrl } from './api.js?v=20261219e';
import { decodeWsServerEnvelope, encodeWsBatchEnvelope, encodeWsPingEnvelope } from './proto.js?v=20261219e';
import { drawTrajectory } from './trajectory.js?v=20261219e';

const api = new SyncMateApi();

const state = {
  section: 'rooms',
  roomTab: 'tracks',
  profile: null,
  currentRoom: null,
  snapshot: null,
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
  historyPage: 0,
  historyTotalPages: 1,
  historyHasNext: false,
  historyItems: [],
  historyTotals: { totalWorkouts: 0, totalDistanceMeters: 0, totalDurationSec: 0, totalCaloriesBurned: 0 },
  historyDetail: null,
  historySelectedUserId: null,
  historyTrack: [],
  googleConfig: { enabled: false, clientId: '', hasWebCodeFlow: false },
  ws: null,
  wsConnected: false,
  wsRoomId: null,
  wsPingTimer: null,
  wsReconnectTimer: null,
  roomPollTimer: null,
  stopwatchTimer: null,
  gpsWatchId: null,
  gpsBuffer: [],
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

function formatDuration(sec) {
  const s = Math.max(0, Math.floor(sec || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  const pad = (n) => String(n).padStart(2, '0');
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(rem)}` : `${pad(m)}:${pad(rem)}`;
}

function formatPace(speedMps) {
  if (!speedMps || speedMps < 0.25) return '— мин/км';
  const totalSec = Math.round(1000 / speedMps);
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  return `${min}:${String(sec).padStart(2, '0')} мин/км`;
}

function formatDistance(meters) {
  const m = Math.max(0, meters || 0);
  return m >= 1000 ? `${(m / 1000).toFixed(2)} км` : `${Math.round(m)} м`;
}

function formatGoalLabel(room) {
  const parts = [];
  if (room.goal && room.goal.trim()) parts.push(room.goal.trim());
  if (room.goalType && room.goalType !== 'NONE' && room.goalValue > 0) {
    if (room.goalType === 'DISTANCE_METERS') {
      parts.push(room.goalValue >= 1000 ? `${(room.goalValue / 1000).toFixed(1)} км` : `${Math.round(room.goalValue)} м`);
    } else if (room.goalType === 'DURATION_SEC') {
      parts.push(`${Math.round(room.goalValue / 60)} мин`);
    } else if (room.goalType === 'CALORIES') {
      parts.push(`${Math.round(room.goalValue)} ккал`);
    }
  }
  return parts.join(' • ');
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

  $('nav-badge-rooms').hidden = !inRoom;
  const friendReqsCount = (state.friendRequests.incoming?.length || 0) + (state.incomingInvites?.length || 0);
  const fBadge = $('nav-badge-friends');
  fBadge.hidden = friendReqsCount === 0;
  fBadge.textContent = String(friendReqsCount);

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
    const row = el('div', 'list-row');
    const meta = el('div', 'list-row-meta');
    meta.append(el('div', 'user-name', inv.roomTitle || `Комната ${inv.inviteCode}`));
    meta.append(el('div', 'muted-text', `От ${inv.fromUsername} • Код: ${inv.inviteCode}`));
    const acts = el('div', 'inline-form-actions');
    const acceptBtn = el('button', 'btn btn--primary btn--sm', 'Принять');
    acceptBtn.type = 'button';
    acceptBtn.addEventListener('click', async () => {
      try {
        const room = await api.acceptInvite(inv.id);
        enterRoom(room);
      } catch (e) { showToast('Приглашение', e.message, true); }
    });
    const declBtn = el('button', 'btn btn--secondary btn--sm', 'Отклонить');
    declBtn.type = 'button';
    declBtn.addEventListener('click', async () => {
      try {
        await api.declineInvite(inv.id);
        await loadHubData();
      } catch (e) { showToast('Приглашение', e.message, true); }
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
      if (r.roomMode === 'MARATHON') badges.append(el('span', 'badge badge-purple', 'Марафон'));
      badges.append(el('span', 'badge badge-neutral', `${r.participants?.length || 0} чел.`));
      const goal = formatGoalLabel(r);
      if (goal) badges.append(el('span', 'badge badge-info', goal));
      top.append(badges);
      top.append(el('div', 'muted-text mono', r.inviteCode));

      const joinBtn = el('button', 'btn btn--primary btn--sm btn--full', r.entryClosed ? 'Вход закрыт' : 'Войти в комнату');
      joinBtn.type = 'button';
      joinBtn.disabled = Boolean(r.entryClosed);
      joinBtn.addEventListener('click', async () => {
        try {
          const joined = await api.joinRoom(r.inviteCode);
          enterRoom(joined);
        } catch (e) { showToast('Вход в комнату', e.message, true); }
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
  state.gpsBuffer = [];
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

function teardownRoom() {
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
  state.currentRoom = null;
  state.snapshot = null;
  state.chatMessages = [];
}

function enterRoom(room) {
  const sameRoom = state.currentRoom?.id === room.id;
  if (!sameRoom) {
    teardownRoom();
  }
  state.currentRoom = room;
  state.section = 'rooms';
  updateShellChrome();
  renderActiveRoom();

  if (!sameRoom) {
    loadChatMessages(room.id);
    api.getTelemetrySnapshot(room.id).then((snap) => {
      if (state.currentRoom?.id === room.id) {
        state.snapshot = snap;
        renderTelemetryCards();
        renderActiveRoom();
      }
    }).catch(() => {});
    connectWs(room.id);
    state.roomPollTimer = setInterval(syncCurrentRoom, 5000);
    state.stopwatchTimer = setInterval(updateStopwatchUi, 1000);
  }
}

async function syncCurrentRoom() {
  const room = state.currentRoom;
  if (!room || !api.session) return;
  try {
    const updated = await api.getRoomById(room.id);
    const me = api.session.userId;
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
    await loadChatMessages(room.id, true);
  } catch (err) {
    if (err.status === 403 || err.status === 404) {
      teardownRoom();
      await loadHubData();
      updateShellChrome();
    }
  }
}

function connectWs(roomId) {
  if (!api.session?.accessToken) return;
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
    if (state.ws !== ws) return;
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
    if (state.ws !== ws || !(evt.data instanceof ArrayBuffer)) return;
    try {
      const msg = decodeWsServerEnvelope(evt.data);
      if (msg.type === 'room_snapshot') {
        state.snapshot = msg.payload;
        renderTelemetryCards();
        renderActiveRoom();
      } else if (msg.type === 'telemetry_ack') {
        if (msg.payload.personalFinished) {
          stopBrowserGps();
          stopMockSimulator();
          showToast('Личный финиш', msg.payload.finishReason || 'Дистанция завершена');
        }
      } else if (msg.type === 'room_status' && state.currentRoom) {
        state.currentRoom = { ...state.currentRoom, status: msg.payload };
        renderActiveRoom();
      } else if (msg.type === 'error') {
        if (msg.payload.errorCode === 'INVALID_ROOM_STATE' && isMyPersonalPaused()) {
          state.gpsBuffer = [];
          return;
        }
        showToast(`Телеметрия (${msg.payload.errorCode})`, msg.payload.message, true);
      }
    } catch {
      // Ignore malformed frame
    }
  };

  ws.onclose = () => {
    if (state.ws !== ws) return;
    state.wsConnected = false;
    if (state.wsPingTimer) { clearInterval(state.wsPingTimer); state.wsPingTimer = null; }
    renderActiveRoom();
    if (state.currentRoom?.id === roomId && api.session) {
      state.wsReconnectTimer = setTimeout(() => connectWs(roomId), 3000);
    }
  };
}

function updateStopwatchUi() {
  const room = state.currentRoom;
  const badge = $('room-stopwatch-badge');
  if (!room || room.status === 'WAITING') {
    badge.hidden = true;
    return;
  }
  const startMs = state.snapshot?.startedAtMs || (room.startedAt ? Date.parse(room.startedAt) : 0);
  if (!startMs) {
    badge.hidden = true;
    return;
  }
  badge.hidden = false;
  if (room.status === 'FINISHED') {
    const endMs = state.snapshot?.finishedAtMs || (room.finishedAt ? Date.parse(room.finishedAt) : Date.now());
    badge.textContent = `Итог ${formatDuration((endMs - startMs) / 1000)}`;
  } else {
    badge.textContent = `⏱ ${formatDuration((Date.now() - startMs) / 1000)}`;
  }
}

function renderActiveRoom() {
  const room = state.currentRoom;
  if (!room) return;
  const isOwner = room.ownerId === api.session?.userId;
  const st = room.status || 'WAITING';

  $('room-title').textContent = room.title;
  const stBadge = $('room-status-badge');
  stBadge.textContent = st === 'TRAINING' ? 'Тренировка' : st === 'FINISHED' ? 'Завершена' : 'Ожидание';
  stBadge.className = `badge ${st === 'TRAINING' ? 'badge-accent' : st === 'FINISHED' ? 'badge-neutral' : 'badge-warning'}`;

  $('room-mode-badge').hidden = room.roomMode !== 'MARATHON';
  const goalTxt = formatGoalLabel(room);
  const gBadge = $('room-goal-badge');
  gBadge.hidden = !goalTxt;
  gBadge.textContent = goalTxt ? `Цель: ${goalTxt}` : '';

  const wsBadge = $('room-ws-badge');
  wsBadge.textContent = state.wsConnected ? `WS • тик ${room.broadcastIntervalSec}с` : 'WS оффлайн';
  wsBadge.className = `badge ${state.wsConnected ? 'badge-accent' : 'badge-warning'}`;

  $('copy-invite-btn').textContent = `Код: ${room.inviteCode}`;
  updateStopwatchUi();

  // Geo & personal controls
  const trackingOn = state.gpsWatchId !== null || state.mockTimer !== null;
  const gpsBtn = $('web-gps-toggle-btn');
  gpsBtn.disabled = !trackingOn && st === 'FINISHED';
  gpsBtn.className = `btn btn--sm ${trackingOn ? 'btn--danger-outline' : st === 'TRAINING' ? 'btn--primary' : 'btn--secondary'}`;
  $('web-beta-controls').hidden = !state.betaMode;

  const mySnap = (state.snapshot?.participants || []).find((p) => p.userId === api.session?.userId);
  const geoStatusEl = $('web-geo-status');
  if (mySnap?.personalFinished) {
    stopBrowserGps();
    stopMockSimulator();
  }
  if (state.gpsWatchId !== null) {
    if (mySnap?.isPaused) {
      geoStatusEl.style.color = 'var(--warning)';
      geoStatusEl.textContent = 'На паузе — отправка веб-GPS приостановлена.';
    } else {
      geoStatusEl.style.color = 'var(--accent)';
    }
  } else if (st === 'TRAINING') {
    geoStatusEl.style.color = 'var(--text)';
    geoStatusEl.textContent = mySnap?.isPaused
      ? 'Тренировка на личной паузе — нажмите «Продолжить», чтобы возобновить.'
      : 'Тренировка активна — нажмите «Старт веб-GPS» или наблюдайте с ПК.';
  } else if (st === 'FINISHED') {
    geoStatusEl.style.color = '';
    geoStatusEl.textContent = 'Тренировка завершена.';
  } else {
    geoStatusEl.style.color = '';
    geoStatusEl.textContent = isOwner
      ? 'Нажмите «Начать тренировку» ниже, чтобы включить веб-GPS.'
      : 'Ожидание старта тренировки — после старта откроется веб-GPS.';
  }

  const canPersonal = st === 'TRAINING' && (Boolean(mySnap?.hasPosition) || trackingOn || state.betaMode);
  $('web-personal-controls').hidden = !canPersonal;
  if (canPersonal) {
    const isPaused = Boolean(mySnap?.isPaused);
    const isFin = Boolean(mySnap?.personalFinished);
    $('personal-pause-btn').textContent = isPaused ? 'Продолжить' : 'Пауза';
    $('personal-pause-btn').disabled = isFin || room.roomMode === 'MARATHON';
    $('personal-finish-btn').disabled = isFin;
  }

  // Owner controls
  $('owner-controls-box').hidden = !isOwner;
  if (isOwner) {
    $('owner-start-btn').disabled = st !== 'WAITING';
    $('owner-finish-btn').disabled = st !== 'TRAINING';
    $('owner-entry-btn').textContent = room.entryClosed ? 'Открыть вход' : 'Закрыть вход';
    $('owner-interval-group').querySelectorAll('button').forEach((b) => {
      b.classList.toggle('is-active', Number(b.dataset.interval) === room.broadcastIntervalSec);
    });
  }

  // Members & moderation
  const membersList = $('room-members-list');
  membersList.replaceChildren();
  for (const m of room.participants || []) {
    const row = el('div', 'list-row');
    const av = el('div', 'avatar', initials(m.displayName || m.username));
    av.style.background = m.avatarColor || '#22C55E';
    const meta = el('div', 'list-row-meta');
    const title = m.displayName || m.username;
    meta.append(el('div', 'user-name', m.id === room.ownerId ? `${title} (Владелец)` : title));
    meta.append(el('div', 'muted-text', `@${m.username}`));
    row.append(av, meta);

    if (isOwner && m.id !== api.session?.userId) {
      const acts = el('div', 'inline-form-actions');
      const trBtn = el('button', 'btn btn--secondary btn--sm', 'Сделать владельцем');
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
    const row = el('div', 'list-row');
    row.append(el('div', 'list-row-meta', `${b.displayName || b.username} (@${b.username})`));
    const unbanBtn = el('button', 'btn btn--secondary btn--sm', 'Разбанить');
    unbanBtn.type = 'button';
    unbanBtn.addEventListener('click', () => handleModeration(() => api.unbanUser(room.id, b.id)));
    row.append(unbanBtn);
    banList.append(row);
  }

  renderTelemetryCards();
  updateShellChrome();
}

function renderTelemetryCards() {
  const grid = $('telemetry-cards-grid');
  grid.replaceChildren();

  const room = state.currentRoom;
  if (!room) return;

  let participants = state.snapshot?.participants || [];
  if (participants.length === 0) {
    participants = (room.participants || []).map((m) => ({
      userId: m.id,
      username: m.username,
      displayName: m.displayName,
      avatarColor: m.avatarColor,
      hasPosition: false,
      totalDistanceMeters: 0,
      currentSpeedMps: 0,
      elevationGainMeters: 0,
      elevationLossMeters: 0,
      caloriesBurned: 0,
      totalSteps: 0,
      cadenceSpm: 0,
      track: []
    }));
  } else {
    participants = [...participants].sort((a, b) => (b.totalDistanceMeters || 0) - (a.totalDistanceMeters || 0));
  }

  const myId = api.session?.userId;
  const me = participants.find((p) => p.userId === myId);
  const myDist = me ? (me.totalDistanceMeters || 0) : null;

  for (const p of participants) {
    const isSelf = p.userId === myId;
    const card = el('article', `telemetry-card${isSelf ? ' is-self' : ''}${p.suspiciousActivity ? ' is-suspicious' : ''}`);

    const head = el('div', 'telemetry-head');
    const av = el('div', 'avatar', initials(p.displayName || p.username));
    av.style.background = p.avatarColor || '#22C55E';
    const idCol = el('div', 'telemetry-id');
    const nameRow = el('div', 'telemetry-name-row');
    nameRow.append(el('strong', '', p.displayName || p.username));
    if (isSelf) nameRow.append(el('span', 'badge badge-info', 'Вы'));
    if (state.betaMode && p.lastHeartRate > 0) nameRow.append(el('span', 'badge badge-danger', `♥ ${p.lastHeartRate}`));
    idCol.append(nameRow);
    const speedKmh = ((p.currentSpeedMps || 0) * 3.6).toFixed(1);
    idCol.append(el('div', 'muted-text', `${speedKmh} км/ч • ${formatPace(p.currentSpeedMps)}`));
    head.append(av, idCol);
    card.append(head);

    const statusBadges = el('div', 'badge-row');
    if (p.weatherTempC != null && Number.isFinite(p.weatherTempC)) {
      const t = Math.round(p.weatherTempC);
      const w = (p.weatherWindMps || 0).toFixed(1);
      const sum = p.weatherSummary ? ` • ${p.weatherSummary}` : '';
      statusBadges.append(el('span', 'badge badge-info', `${t > 0 ? '+' + t : t}°C • ${w} м/с${sum}`));
    }
    if (p.isPaused) statusBadges.append(el('span', 'badge badge-warning', 'На паузе'));
    if (p.personalFinished) {
      const fTxt = p.finishReason === 'GOAL_REACHED'
        ? `Финиш ${formatDuration(p.activeDurationSec)} • Цель!`
        : `Финиш ${formatDuration(p.activeDurationSec)}`;
      statusBadges.append(el('span', 'badge badge-accent', fTxt));
    }
    if (p.suspiciousActivity) statusBadges.append(el('span', 'badge badge-danger', 'Подозр.'));
    if (p.rejectedPoints > 0) statusBadges.append(el('span', 'badge badge-warning', `Отклонено: ${p.rejectedPoints}`));
    if (statusBadges.childNodes.length > 0) card.append(statusBadges);

    const canvasWrap = el('div', 'telemetry-canvas-wrap');
    const canvas = el('canvas', 'telemetry-canvas');
    const scaleEl = el('span', 'canvas-scale mono', 'Ожидание GPS');
    canvasWrap.append(canvas, scaleEl);
    card.append(canvasWrap);

    const gain = Math.round(p.elevationGainMeters || 0);
    const loss = Math.round(p.elevationLossMeters || 0);
    const kcal = Math.round(p.caloriesBurned || 0);
    const steps = p.totalSteps || 0;
    const cadence = p.cadenceSpm > 0 ? ` (${p.cadenceSpm}/мин)` : '';
    card.append(el('div', 'metrics-strip', `↗ +${gain}м ↘ -${loss}м • ${kcal} ккал • ${steps} ш${cadence}`));

    const foot = el('div', 'telemetry-foot');
    foot.append(el('span', 'distance-big mono', formatDistance(p.totalDistanceMeters)));
    let gapBadge;
    if (isSelf) {
      gapBadge = el('span', 'badge badge-info', p.hasPosition ? 'Ваша позиция' : 'Веб-просмотр');
    } else if (myDist === null) {
      gapBadge = el('span', 'badge badge-neutral', 'Ожидание');
    } else {
      const delta = Math.round((p.totalDistanceMeters || 0) - myDist);
      if (delta >= 5) gapBadge = el('span', 'badge badge-warning', `+${formatDistance(delta)} впереди`);
      else if (delta <= -5) gapBadge = el('span', 'badge badge-accent', `−${formatDistance(Math.abs(delta))} позади`);
      else gapBadge = el('span', 'badge badge-neutral', 'Наравне');
    }
    foot.append(gapBadge);
    card.append(foot);

    grid.append(card);
    requestAnimationFrame(() => drawTrajectory(canvas, p.track || [], p.avatarColor || '#22C55E', scaleEl));
  }
}

async function handleModeration(fn) {
  try {
    const updated = await fn();
    if (updated) state.currentRoom = updated;
    renderActiveRoom();
  } catch (err) {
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

let gpsFlushInFlight = false;

async function flushGpsBuffer() {
  if (gpsFlushInFlight || state.gpsBuffer.length === 0 || !state.currentRoom) return;
  if (state.currentRoom.status !== 'TRAINING' || isMyPersonalPaused() || isMyPersonalFinished()) {
    state.gpsBuffer = [];
    return;
  }
  const roomId = state.currentRoom.id;
  const batch = state.gpsBuffer.slice(0, 60);
  if (sendPointsViaWs(2, batch)) {
    state.gpsBuffer.splice(0, batch.length);
    return;
  }
  gpsFlushInFlight = true;
  try {
    await api.ingestTelemetry(roomId, 2, batch);
    state.gpsBuffer.splice(0, batch.length);
    const snap = await api.getTelemetrySnapshot(roomId).catch(() => null);
    if (snap && state.currentRoom?.id === roomId) {
      state.snapshot = snap;
      renderTelemetryCards();
    }
  } catch (err) {
    if (err.status === 400 || err.status === 403 || err.status === 404 || err.status === 409) {
      state.gpsBuffer.splice(0, batch.length);
    }
  } finally {
    gpsFlushInFlight = false;
  }
}

function toggleBrowserGps() {
  if (state.gpsWatchId !== null) {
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
  $('web-gps-toggle-btn').textContent = 'Стоп веб-GPS';
  $('web-gps-toggle-btn').className = 'btn btn--sm btn--danger-outline';
  $('web-geo-status').style.color = 'var(--text)';
  $('web-geo-status').textContent = 'Запрос координат у браузера...';

  state.gpsWatchId = navigator.geolocation.watchPosition(
    (pos) => {
      if (isMyPersonalPaused()) {
        state.gpsBuffer = [];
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
      geoStatusEl.textContent = `Веб-GPS активен (±${Math.round(c.accuracy || 0)} м). Держите вкладку открытой.`;
      if (state.gpsBuffer.length >= 200) state.gpsBuffer.shift();
      state.gpsBuffer.push({
        lat: c.latitude,
        lon: c.longitude,
        timestampMs: pos.timestamp || Date.now(),
        altitudeM: Number.isFinite(c.altitude) ? c.altitude : null,
        accuracyM: Number.isFinite(c.accuracy) ? c.accuracy : null,
        speedMps: Number.isFinite(c.speed) && c.speed >= 0 ? c.speed : null
      });
      if (state.gpsBuffer.length === 1) {
        flushGpsBuffer();
      }
    },
    (err) => {
      if (err.code === 3) {
        $('web-geo-status').style.color = 'var(--warning)';
        $('web-geo-status').textContent = 'Поиск GPS-сигнала (выйдите на открытое место или включите геолокацию)...';
        return;
      }
      const msg = err.code === 1
        ? 'Доступ к геолокации запрещён в настройках сайта/браузера.'
        : (err.code === 2 ? 'Геолокация недоступна на этом устройстве.' : err.message);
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
  stopBrowserGps();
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

async function loadChatMessages(roomId, incremental = false) {
  try {
    const afterId = incremental && state.chatMessages.length > 0
      ? state.chatMessages[state.chatMessages.length - 1].id
      : null;
    const incoming = await api.getChatMessages(roomId, afterId);
    if (!incremental) {
      state.chatMessages = incoming || [];
    } else if (incoming && incoming.length > 0) {
      const ids = new Set(state.chatMessages.map((m) => m.id));
      for (const m of incoming) {
        if (!ids.has(m.id)) state.chatMessages.push(m);
      }
    } else {
      return;
    }
    renderChatMessages();
  } catch {
    // Silent on background poll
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
    updateShellChrome();
  } catch (err) {
    showToast('Друзья', err.message, true);
  }
}

function renderFriends() {
  const searchList = $('friend-search-results');
  searchList.replaceChildren();
  for (const u of state.searchResults) {
    const row = el('div', 'list-row');
    row.append(el('div', 'list-row-meta', `${u.displayName || u.username} (@${u.username})`));
    const addBtn = el('button', 'btn btn--primary btn--sm', 'Добавить');
    addBtn.type = 'button';
    addBtn.addEventListener('click', async () => {
      try {
        await api.sendFriendRequest(u.username);
        showToast('Друзья', `Заявка отправлена @${u.username}`);
        await loadSocialData();
      } catch (e) { showToast('Друзья', e.message, true); }
    });
    row.append(addBtn);
    searchList.append(row);
  }

  const reqIn = $('friend-requests-in');
  reqIn.replaceChildren();
  const incoming = state.friendRequests.incoming || [];
  if (incoming.length === 0) {
    reqIn.append(el('p', 'muted-text', 'Нет входящих заявок.'));
  } else {
    for (const r of incoming) {
      const row = el('div', 'list-row');
      row.append(el('div', 'list-row-meta', `${r.displayName || r.username} (@${r.username})`));
      const acts = el('div', 'inline-form-actions');
      const ok = el('button', 'btn btn--primary btn--sm', 'Принять');
      ok.type = 'button';
      ok.addEventListener('click', async () => {
        try { await api.acceptFriendRequest(r.id); await loadSocialData(); }
        catch (e) { showToast('Заявка', e.message, true); }
      });
      const no = el('button', 'btn btn--secondary btn--sm', 'Отклонить');
      no.type = 'button';
      no.addEventListener('click', async () => {
        try { await api.declineFriendRequest(r.id); await loadSocialData(); }
        catch (e) { showToast('Заявка', e.message, true); }
      });
      acts.append(ok, no);
      row.append(acts);
      reqIn.append(row);
    }
  }

  const fList = $('friends-list');
  fList.replaceChildren();
  if (state.friends.length === 0) {
    fList.append(el('p', 'muted-text', 'Список друзей пока пуст.'));
  } else {
    for (const f of state.friends) {
      const row = el('div', 'list-row');
      const av = el('div', 'avatar', initials(f.displayName || f.username));
      av.style.background = f.avatarColor || '#38BDF8';
      const meta = el('div', 'list-row-meta');
      meta.append(el('div', 'user-name', f.displayName || f.username));
      meta.append(el('div', 'muted-text', `@${f.username} • ${f.favoriteActivity || 'Бег'}`));
      const del = el('button', 'btn btn--danger-outline btn--sm', 'Удалить');
      del.type = 'button';
      del.addEventListener('click', async () => {
        try { await api.removeFriend(f.userId); await loadSocialData(); }
        catch (e) { showToast('Друзья', e.message, true); }
      });
      row.append(av, meta, del);
      fList.append(row);
    }
  }
}

function renderProfile() {
  const p = state.profile;
  if (p) {
    $('prof-display-name').value = p.displayName || '';
    $('prof-bio').value = p.bio || '';
    $('prof-activity').value = p.favoriteActivity || 'Бег';
    $('prof-weight').value = p.weightKg || 70;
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

async function loadHistory() {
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
    titleRow.append(el('span', item.roomMode === 'MARATHON' ? 'badge badge-warning' : 'badge badge-neutral',
      item.roomMode === 'MARATHON' ? 'Марафон' : 'Обычный'));
    if (item.participantCount > 1) {
      titleRow.append(el('span', 'badge badge-accent', `#${item.myRank} из ${item.participantCount}`));
    }
    if (item.suspiciousActivity) {
      titleRow.append(el('span', 'badge badge-danger', 'Анти-чит'));
    }
    meta.append(titleRow);

    const summaryLine = `${formatDateTime(item.recordedAt)} • ${formatDistance(item.totalDistanceMeters)} • ${formatDuration(item.activeDurationSec)} • ${formatPace(item.avgSpeedMps)} • ${Math.round(item.caloriesBurned)} ккал`;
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
  try {
    const detail = await api.getHistoryDetail(roomId);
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
  const tiles = [
    ['Дистанция', formatDistance(s.totalDistanceMeters)],
    ['Время', formatDuration(s.activeDurationSec)],
    ['Ср. темп', formatPace(s.avgSpeedMps)],
    ['Калории', `${Math.round(s.caloriesBurned)} ккал`],
    ['Набор / сброс', `+${Math.round(s.elevationGainMeters)} / -${Math.round(s.elevationLossMeters)} м`],
    ['Шаги', String(s.totalSteps || 0)]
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
    const av = el('div', 'avatar', `#${p.rank}`);
    av.style.background = p.avatarColor || '#22C55E';
    const meta = el('div', 'list-row-meta');
    meta.append(el('div', 'user-name', `${p.displayName || p.username} (@${p.username})`));
    meta.append(el('div', 'muted-text', `${formatDistance(p.totalDistanceMeters)} • ${formatDuration(p.activeDurationSec)} • ${Math.round(p.caloriesBurned)} ккал`));
    const viewBtn = el('button', isSelected ? 'btn btn--primary btn--sm' : 'btn btn--secondary btn--sm', isSelected ? 'На карте' : 'Трек');
    viewBtn.type = 'button';
    const selectParticipant = async () => {
      try {
        state.historySelectedUserId = p.userId;
        state.historyTrack = await api.getHistoryTrack(s.roomId, p.userId);
        renderHistoryDetail();
      } catch (e) {
        showToast('Трек', e.message, true);
      }
    };
    viewBtn.addEventListener('click', (e) => { e.stopPropagation(); selectParticipant(); });
    row.addEventListener('click', selectParticipant);
    row.append(av, meta, viewBtn);
    partsList.append(row);
  }

  $('hist-track-owner').textContent = selectedName;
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
  $('close-info-dialog-btn').addEventListener('click', () => infoDialog.close());

  $('preview-code-btn').addEventListener('click', async () => {
    const code = $('join-code-input').value.trim();
    if (!code) { showToast('Предпросмотр', 'Введите инвайт-код', true); return; }
    try {
      const r = await api.previewRoom(code);
      $('info-dialog-title').textContent = r.title;
      const body = $('info-dialog-body');
      body.replaceChildren(
        el('div', '', `Код: ${r.inviteCode}`),
        el('div', 'muted-text', `Статус: ${r.status} • Участников: ${r.participants?.length || 0}`),
        el('div', 'muted-text', formatGoalLabel(r) || 'Цель не задана')
      );
      const acts = $('info-dialog-actions');
      acts.replaceChildren();
      const joinBtn = el('button', 'btn btn--primary', 'Войти');
      joinBtn.type = 'button';
      joinBtn.addEventListener('click', async () => {
        infoDialog.close();
        try { enterRoom(await api.joinRoom(r.inviteCode)); }
        catch (err) { showToast('Вход', err.message, true); }
      });
      acts.append(joinBtn);
      infoDialog.showModal();
    } catch (err) { showToast('Предпросмотр', err.message, true); }
  });

  // Create room dialog
  const createDialog = $('create-room-dialog');
  $('open-create-room-btn').addEventListener('click', () => createDialog.showModal());
  $('close-create-room-btn').addEventListener('click', () => createDialog.close());
  $('cancel-create-room-btn').addEventListener('click', () => createDialog.close());
  $('create-room-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const title = $('new-room-title').value.trim();
    if (!title) { $('new-room-title').focus(); return; }
    const goalType = $('new-room-goal-type').value;
    const rawVal = Number($('new-room-goal-val').value);
    const goalValue = goalType !== 'NONE' && Number.isFinite(rawVal) && rawVal > 0 ? rawVal : null;
    try {
      const room = await api.createRoom({
        title,
        goal: $('new-room-goal-text').value.trim(),
        isPublic: $('new-room-public').checked,
        broadcastIntervalSec: Number($('new-room-interval').value),
        roomMode: $('new-room-mode').value,
        goalType,
        goalValue
      });
      createDialog.close();
      $('create-room-form').reset();
      enterRoom(room);
    } catch (err) { showToast('Создание комнаты', err.message, true); }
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
      if (state.roomTab === 'tracks') renderTelemetryCards();
    });
  });

  $('copy-invite-btn').addEventListener('click', async () => {
    if (!state.currentRoom?.inviteCode) return;
    try {
      await navigator.clipboard.writeText(state.currentRoom.inviteCode);
      showToast('Скопировано', state.currentRoom.inviteCode);
    } catch { showToast('Код комнаты', state.currentRoom.inviteCode); }
  });
  $('refresh-room-btn').addEventListener('click', syncCurrentRoom);
  $('leave-room-btn').addEventListener('click', async () => {
    if (!state.currentRoom) return;
    const id = state.currentRoom.id;
    teardownRoom();
    try { await api.leaveRoom(id); } catch {}
    await loadHubData();
    updateShellChrome();
  });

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

  $('personal-pause-btn').addEventListener('click', async () => {
    if (!state.currentRoom) return;
    const mySnap = (state.snapshot?.participants || []).find((p) => p.userId === api.session?.userId);
    try {
      if (mySnap?.isPaused) {
        await api.resumePersonal(state.currentRoom.id);
      } else {
        state.gpsBuffer = [];
        await api.pausePersonal(state.currentRoom.id);
      }
      state.snapshot = await api.getTelemetrySnapshot(state.currentRoom.id);
      renderActiveRoom();
    } catch (e) { showToast('Пауза', e.message, true); }
  });
  $('personal-finish-btn').addEventListener('click', async () => {
    if (!state.currentRoom) return;
    try {
      stopBrowserGps();
      stopMockSimulator();
      state.snapshot = await api.getTelemetrySnapshot(state.currentRoom.id).catch(() => state.snapshot);
      await api.finishPersonal(state.currentRoom.id);
      await syncCurrentRoom();
    } catch (e) { showToast('Личный финиш', e.message, true); }
  });

  $('owner-start-btn').addEventListener('click', () => handleModeration(() => api.startWorkout(state.currentRoom.id)));
  $('owner-finish-btn').addEventListener('click', () => handleModeration(() => api.finishWorkout(state.currentRoom.id)));
  $('owner-entry-btn').addEventListener('click', () => handleModeration(() => api.updateEntryClosed(state.currentRoom.id, !state.currentRoom.entryClosed)));
  $('owner-interval-group').querySelectorAll('button').forEach((b) => {
    b.addEventListener('click', () => handleModeration(() => api.updateBroadcastInterval(state.currentRoom.id, Number(b.dataset.interval))));
  });

  $('open-invite-friend-btn').addEventListener('click', () => {
    if (!state.currentRoom) return;
    $('info-dialog-title').textContent = 'Пригласить друга';
    const body = $('info-dialog-body');
    body.replaceChildren();
    if (state.friends.length === 0) {
      body.append(el('p', 'muted-text', 'Сначала добавьте друзей в разделе «Друзья».'));
    } else {
      for (const f of state.friends) {
        const row = el('div', 'list-row');
        row.append(el('div', 'list-row-meta', `${f.displayName || f.username} (@${f.username})`));
        const btn = el('button', 'btn btn--primary btn--sm', 'Пригласить');
        btn.type = 'button';
        btn.addEventListener('click', async () => {
          try {
            await api.inviteFriend(state.currentRoom.id, f.userId);
            showToast('Приглашение', `Отправлено @${f.username}`);
          } catch (e) { showToast('Приглашение', e.message, true); }
        });
        row.append(btn);
        body.append(row);
      }
    }
    $('info-dialog-actions').replaceChildren();
    infoDialog.showModal();
  });

  $('chat-send-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!state.currentRoom) return;
    const input = $('chat-input');
    const txt = input.value.trim();
    if (!txt) return;
    input.value = '';
    try {
      const created = await api.sendChatMessage(state.currentRoom.id, txt);
      state.chatMessages.push(created);
      renderChatMessages();
    } catch (err) { showToast('Чат', err.message, true); }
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

  // Profile
  $('profile-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    try {
      const weight = Number($('prof-weight').value);
      state.profile = await api.updateMyProfile({
        displayName: $('prof-display-name').value.trim(),
        bio: $('prof-bio').value.trim(),
        favoriteActivity: $('prof-activity').value.trim() || 'Бег',
        avatarColor: $('prof-color').value,
        weightKg: Number.isFinite(weight) && weight > 0 ? weight : 70
      });
      renderProfile();
      updateShellChrome();
      showToast('Профиль', 'Изменения сохранены');
    } catch (err) { showToast('Профиль', err.message, true); }
  });

  window.addEventListener('resize', () => {
    if (state.currentRoom && state.roomTab === 'tracks') renderTelemetryCards();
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
