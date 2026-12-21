const STORAGE_SESSION = 'syncmate_web_session';
const STORAGE_SERVER = 'syncmate_web_server';
const STORAGE_BETA = 'syncmate_web_beta';

export function normalizeBaseUrl(raw) {
  let clean = (raw || '').trim();
  if (!clean) {
    clean = window.location.origin;
  }
  while (clean.endsWith('/')) clean = clean.slice(0, -1);
  if (!clean.endsWith('/api/v1')) clean += '/api/v1';
  return clean;
}

export function buildWsUrl(baseUrl, roomId, accessToken) {
  let root = normalizeBaseUrl(baseUrl).replace(/\/api\/v1$/, '');
  if (root.startsWith('https://')) {
    root = 'wss://' + root.slice('https://'.length);
  } else if (root.startsWith('http://')) {
    root = 'ws://' + root.slice('http://'.length);
  }
  return `${root}/ws/rooms/${roomId}?token=${encodeURIComponent(accessToken)}`;
}

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export class SyncMateApi {
  constructor() {
    this.baseUrl = normalizeBaseUrl(localStorage.getItem(STORAGE_SERVER) || window.location.origin);
    this.session = this.loadSession();
    this.betaMode = localStorage.getItem(STORAGE_BETA) === 'true';
    this.refreshPromise = null;
    this.onSessionChange = null;
  }

  loadSession() {
    try {
      const raw = localStorage.getItem(STORAGE_SESSION);
      if (!raw) return null;
      const parsed = JSON.parse(raw);
      return parsed?.accessToken ? parsed : null;
    } catch {
      return null;
    }
  }

  setSession(session) {
    this.session = session || null;
    if (session && session.accessToken) {
      localStorage.setItem(STORAGE_SESSION, JSON.stringify(session));
    } else {
      localStorage.removeItem(STORAGE_SESSION);
    }
    if (this.onSessionChange) this.onSessionChange(this.session);
  }

  setBaseUrl(raw) {
    this.baseUrl = normalizeBaseUrl(raw);
    localStorage.setItem(STORAGE_SERVER, this.baseUrl);
    return this.baseUrl;
  }

  setBetaMode(enabled) {
    this.betaMode = Boolean(enabled);
    localStorage.setItem(STORAGE_BETA, String(this.betaMode));
  }

  async request(method, path, body = null, auth = true, retryOn401 = true, signal = undefined) {
    const headers = {};
    if (body !== null) {
      headers['Content-Type'] = 'application/json';
    }
    if (auth) {
      if (!this.session?.accessToken) {
        throw new ApiError(401, 'NO_SESSION', 'Требуется вход в аккаунт');
      }
      headers['Authorization'] = `Bearer ${this.session.accessToken}`;
    }

    const res = await fetch(`${this.baseUrl}${path}`, {
      method,
      signal,
      headers,
      body: body !== null ? JSON.stringify(body) : undefined
    });

    if (res.status === 401 && auth && retryOn401 && this.session?.refreshToken) {
      const refreshed = await this.tryRefresh();
      if (refreshed) {
        return this.request(method, path, body, auth, false, signal);
      }
    }

    if (res.status === 204) return null;

    const text = await res.text();
    let json = null;
    try {
      json = text ? JSON.parse(text) : null;
    } catch {
      json = null;
    }

    if (!res.ok) {
      const errCode = json?.errorCode || json?.code || `HTTP_${res.status}`;
      const isHtml = /^\s*</.test(text || '');
      const cleanText = isHtml ? '' : (text || '').trim().slice(0, 240);
      const errMsg = json?.message || cleanText || `Ошибка сервера (${res.status})`;
      throw new ApiError(res.status, errCode, errMsg);
    }
    return json;
  }

  async tryRefresh() {
    if (!this.session?.refreshToken) return false;
    if (this.refreshPromise) return this.refreshPromise;
    this.refreshPromise = (async () => {
      try {
        const data = await this.request('POST', '/auth/refresh', {
          refreshToken: this.session.refreshToken
        }, false, false, AbortSignal.timeout(12000));
        this.setSession(data);
        return true;
      } catch (err) {
        if (![400, 401, 403].includes(err.status)) throw err;
        this.setSession(null);
        return false;
      } finally {
        this.refreshPromise = null;
      }
    })();
    return this.refreshPromise;
  }

  async ping() {
    const t0 = performance.now();
    const data = await this.request('GET', '/ping', null, false, false);
    return { reachable: true, authenticated: false, latencyMs: Math.round(performance.now() - t0), message: data?.status || 'OK' };
  }

  async authPing() {
    const t0 = performance.now();
    const data = await this.request('GET', '/auth_ping', null, true, true);
    return { reachable: true, authenticated: true, latencyMs: Math.round(performance.now() - t0), message: data?.username || 'OK' };
  }

  async login(username, password) {
    const s = await this.request('POST', '/auth/login', { username, password }, false, false);
    this.setSession(s);
    return s;
  }

  async register(username, password) {
    const s = await this.request('POST', '/auth/register', { username, password }, false, false);
    this.setSession(s);
    return s;
  }

  getGoogleAuthConfig() {
    return this.request('GET', '/auth/google/config', null, false, false);
  }

  getGoogleAuthUrl(redirectUri) {
    return this.request('GET', `/auth/google/url?redirectUri=${encodeURIComponent(redirectUri)}`, null, false, false);
  }

  async loginWithGoogleCode(code, redirectUri, state) {
    const s = await this.request('POST', '/auth/google/code', { code, redirectUri, state }, false, false);
    this.setSession(s);
    return s;
  }

  async logout() {
    const refreshToken = this.session?.refreshToken;
    try {
      if (refreshToken) {
        await this.request('POST', '/auth/logout', { refreshToken }, false, false);
      }
    } finally {
      this.setSession(null);
    }
  }

  async logoutAll() {
    try {
      await this.request('POST', '/auth/logout-all', null, true, true);
    } finally {
      this.setSession(null);
    }
  }

  getMyProfile() { return this.request('GET', '/users/me', null, true); }
  updateMyProfile(payload) { return this.request('PUT', '/users/me', payload, true); }
  searchUsers(q) { return this.request('GET', `/users/search?q=${encodeURIComponent(q)}`, null, true); }

  getPublicRooms(page = 0, size = 12, q = '') {
    return this.request('GET', `/rooms/public?page=${page}&size=${size}&q=${encodeURIComponent(q)}`, null, true);
  }
  async getMyActiveRoom() {
    try {
      return await this.request('GET', '/rooms/my', null, true);
    } catch (e) {
      if (e.status === 404) return null;
      throw e;
    }
  }
  getRoomById(id, signal = undefined) { return this.request('GET', `/rooms/${id}`, null, true, true, signal); }
  previewRoom(code) { return this.request('GET', `/rooms/join/${encodeURIComponent(code)}`, null, true); }
  joinRoom(code) { return this.request('POST', `/rooms/join/${encodeURIComponent(code)}`, {}, true); }
  createRoom(payload) { return this.request('POST', '/rooms', payload, true); }
  leaveRoom(id) { return this.request('POST', `/rooms/${id}/leave`, null, true); }
  startWorkout(id) { return this.request('POST', `/rooms/${id}/start`, null, true); }
  finishWorkout(id) { return this.request('POST', `/rooms/${id}/finish`, null, true); }
  updateGoal(id, payload) { return this.request('PUT', `/rooms/${id}/goal`, payload, true); }
  updateEntryClosed(id, entryClosed) { return this.request('PUT', `/rooms/${id}/entry`, { entryClosed }, true); }
  updateBroadcastInterval(id, broadcastIntervalSec) {
    return this.request('PUT', `/rooms/${id}/broadcast-interval`, { broadcastIntervalSec }, true);
  }
  kickUser(id, uid) { return this.request('POST', `/rooms/${id}/kick/${uid}`, null, true); }
  banUser(id, uid) { return this.request('POST', `/rooms/${id}/ban/${uid}`, null, true); }
  unbanUser(id, uid) { return this.request('POST', `/rooms/${id}/unban/${uid}`, null, true); }
  transferOwner(id, uid) { return this.request('POST', `/rooms/${id}/transfer-owner/${uid}`, null, true); }
  inviteFriend(id, uid) { return this.request('POST', `/rooms/${id}/invites/${uid}`, null, true); }
  getIncomingInvites() { return this.request('GET', '/rooms/invites/incoming', null, true); }
  acceptInvite(inviteId) { return this.request('POST', `/rooms/invites/${inviteId}/accept`, null, true); }
  declineInvite(inviteId) { return this.request('POST', `/rooms/invites/${inviteId}/decline`, null, true); }

  getChatMessages(roomId, afterId = null, signal = undefined) {
    const suffix = afterId ? `?afterId=${afterId}` : '';
    return this.request('GET', `/rooms/${roomId}/messages${suffix}`, null, true, true, signal);
  }
  sendChatMessage(roomId, content, clientMessageId = null) {
    const body = clientMessageId ? { content, clientMessageId } : { content };
    return this.request('POST', `/rooms/${roomId}/messages`, body, true);
  }

  getTelemetrySnapshot(roomId, signal = undefined) { return this.request('GET', `/rooms/${roomId}/telemetry/snapshot`, null, true, true, signal); }
  ingestTelemetry(roomId, schemaVersion, points, uploadId) {
    return this.request('POST', `/rooms/${roomId}/telemetry`, { schemaVersion, points, uploadId }, true, true, AbortSignal.timeout(12000));
  }
  pausePersonal(roomId) { return this.request('POST', `/rooms/${roomId}/telemetry/pause`, null, true); }
  resumePersonal(roomId) { return this.request('POST', `/rooms/${roomId}/telemetry/resume`, null, true); }
  finishPersonal(roomId) { return this.request('POST', `/rooms/${roomId}/telemetry/finish-personal`, null, true); }

  getFriends() { return this.request('GET', '/friends', null, true); }
  getFriendRequests() { return this.request('GET', '/friends/requests', null, true); }
  sendFriendRequest(username) { return this.request('POST', `/friends/request/${encodeURIComponent(username)}`, null, true); }
  acceptFriendRequest(id) { return this.request('POST', `/friends/requests/${id}/accept`, null, true); }
  declineFriendRequest(id) { return this.request('POST', `/friends/requests/${id}/decline`, null, true); }
  removeFriend(uid) { return this.request('DELETE', `/friends/${uid}`, null, true); }

  getHistory(page = 0, size = 12) {
    return this.request('GET', `/history?page=${page}&size=${size}`, null, true);
  }
  getHistoryDetail(roomId) {
    return this.request('GET', `/history/${roomId}`, null, true);
  }
  getHistoryTrack(roomId, userId = null, signal = undefined) {
    const q = userId != null ? `?userId=${encodeURIComponent(userId)}` : '';
    return this.request('GET', `/history/${roomId}/track${q}`, null, true, true, signal);
  }
}
