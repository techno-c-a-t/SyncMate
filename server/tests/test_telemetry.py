#!/usr/bin/env python3
"""
SyncMate Telemetry E2E Test Suite:
- Rejects telemetry in WAITING and FINISHED (409)
- Rejects duplicate startWorkout (409)
- Broadcast interval validation (1/2/5/10 OK, 3 -> 400)
- REST JSON v1 & v2 ingest (Haversine distance, speed, heartRate)
- Anti-slop filtering (lat=999, duplicate timestamp, out-of-range HR)
- Soft anti-flash filtering (teleport jump >150m / >12.5 m/s -> rejected, distance unaffected, next valid point accepted)
- Snapshot (JSON + Protobuf Content-Type) & track retrieval
- Non-participant blocked (403)
- Raw WS handshake without token rejected (401)
"""

import json
import os
import socket
import sys
import time
import urllib.error
import urllib.request

BASE_URL = os.environ.get("SYNCMATE_BASE_URL", "http://localhost:8080/api/v1")

GREEN = "\033[0;32m"
RED = "\033[0;31m"
BLUE = "\033[0;34m"
NC = "\033[0m"


def request(method: str, path: str, payload=None, token: str = None, extra_headers=None, raw_bytes: bool = False):
    url = f"{BASE_URL}{path}"
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if extra_headers:
        headers.update(extra_headers)

    if isinstance(payload, (bytes, bytearray)):
        data = bytes(payload)
    elif payload is not None:
        data = json.dumps(payload).encode("utf-8")
    else:
        data = None

    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req) as resp:
            body = resp.read()
            if raw_bytes:
                return resp.status, body
            text = body.decode("utf-8")
            return resp.status, (json.loads(text) if text else {})
    except urllib.error.HTTPError as e:
        body = e.read()
        if raw_bytes:
            return e.code, body
        text = body.decode("utf-8")
        try:
            return e.code, (json.loads(text) if text else {})
        except Exception:
            return e.code, {"raw": text}


def assert_test(num: int, title: str, cond: bool, details: str = ""):
    print(f"\n{BLUE}[Тест {num}] {title}{NC}")
    if cond:
        print(f"{GREEN}✓ PASS: {details}{NC}")
    else:
        print(f"{RED}✗ FAIL: {details}{NC}")
        sys.exit(1)


def ws_handshake_status(host: str, port: int, path: str) -> int:
    sock = socket.create_connection((host, port), timeout=5)
    try:
        req = (
            f"GET {path} HTTP/1.1\r\n"
            f"Host: {host}:{port}\r\n"
            f"Upgrade: websocket\r\n"
            f"Connection: Upgrade\r\n"
            f"Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
            f"Sec-WebSocket-Version: 13\r\n\r\n"
        )
        sock.sendall(req.encode("ascii"))
        resp = sock.recv(1024).decode("ascii", errors="ignore")
        first_line = resp.splitlines()[0] if resp else ""
        parts = first_line.split()
        return int(parts[1]) if len(parts) >= 2 and parts[1].isdigit() else 0
    finally:
        sock.close()


def main():
    suffix = str(int(time.time() * 1000))[-6:]
    u1, u2 = f"tel1_{suffix}", f"tel2_{suffix}"
    s1, a1 = request("POST", "/auth/register", {"username": u1, "password": "password123"})
    s2, a2 = request("POST", "/auth/register", {"username": u2, "password": "password123"})
    t1, t2 = a1["accessToken"], a2["accessToken"]

    sc, room = request("POST", "/rooms", {"title": f"Телеметрия {suffix}", "isPublic": True, "broadcastIntervalSec": 5}, token=t1)
    room_id = room["id"]
    assert_test(1, "Создание комнаты с broadcastIntervalSec=5",
                sc == 201 and room.get("broadcastIntervalSec") == 5,
                f"roomId={room_id}, interval={room.get('broadcastIntervalSec')}")

    # 2. Валидация интервала рассылки
    si_bad, _ = request("PUT", f"/rooms/{room_id}/broadcast-interval", {"broadcastIntervalSec": 3}, token=t1)
    si_ok, room_upd = request("PUT", f"/rooms/{room_id}/broadcast-interval", {"broadcastIntervalSec": 1}, token=t1)
    assert_test(2, "Валидация broadcastIntervalSec (3 -> 400, 1 -> 200)",
                si_bad == 400 and si_ok == 200 and room_upd.get("broadcastIntervalSec") == 1,
                f"bad={si_bad}, ok={si_ok}")

    # 3. Телеметрия в WAITING -> 409
    now_ms = int(time.time() * 1000)
    sw, _ = request("POST", f"/rooms/{room_id}/telemetry", {
        "schemaVersion": 1,
        "points": [{"lat": 53.9006, "lon": 27.5590, "timestampMs": now_ms}]
    }, token=t1)
    assert_test(3, "Телеметрия в WAITING отклоняется (409)", sw == 409, f"HTTP {sw}")

    # 4. Старт + запрет повторного старта
    st1, _ = request("POST", f"/rooms/{room_id}/start", token=t1)
    st2, _ = request("POST", f"/rooms/{room_id}/start", token=t1)
    assert_test(4, "Старт тренировки и запрет повторного старта (409)", st1 == 200 and st2 == 409, f"st1={st1}, st2={st2}")

    # 5. Батч v1 + v2 + анти-слоп + мягкий анти-флеш
    base_ms = int(time.time() * 1000) - 10_000
    batch = {
        "schemaVersion": 2,
        "points": [
            {"lat": 53.90000, "lon": 27.55900, "timestampMs": base_ms, "speedMps": 3.0, "heartRate": 145},
            {"lat": 53.90009, "lon": 27.55900, "timestampMs": base_ms + 3000, "speedMps": 3.3, "heartRate": 152},
            # Анти-слоп: координата вне [-90,90]
            {"lat": 999.0, "lon": 27.55900, "timestampMs": base_ms + 4000},
            # Анти-слоп: невалидный пульс
            {"lat": 53.90012, "lon": 27.55900, "timestampMs": base_ms + 4500, "heartRate": 320},
            # Мягкий анти-флеш: телепортация +500м за 2с (250 м/с!)
            {"lat": 53.90500, "lon": 27.55900, "timestampMs": base_ms + 5000},
            # Следующая нормальная точка (~10м от 53.90009 за 3с) — должна ПРИНЯТЬСЯ!
            {"lat": 53.90018, "lon": 27.55900, "timestampMs": base_ms + 6000, "speedMps": 3.3, "heartRate": 155},
        ]
    }
    si, ack = request("POST", f"/rooms/{room_id}/telemetry", batch, token=t1)
    dist = ack.get("totalDistanceMeters", 0)
    assert_test(5, "Батч v2 + анти-слоп + мягкий анти-флеш",
                si == 200 and ack.get("acceptedCount") == 3 and ack.get("rejectedCount") == 3
                and 15.0 <= dist <= 25.0 and ack.get("lastHeartRate") == 155,
                f"accepted={ack.get('acceptedCount')}, rejected={ack.get('rejectedCount')}, dist={dist:.1f}m, hr={ack.get('lastHeartRate')}")

    # 6. Snapshot JSON + Snapshot Protobuf + Track + 403 для постороннего
    ss_json, snap = request("GET", f"/rooms/{room_id}/telemetry/snapshot", token=t1)
    ss_pb, snap_bytes = request("GET", f"/rooms/{room_id}/telemetry/snapshot", token=t1,
                                extra_headers={"Accept": "application/x-protobuf"}, raw_bytes=True)
    st_tr, track = request("GET", f"/rooms/{room_id}/telemetry/track", token=t1)
    s_forbid, _ = request("GET", f"/rooms/{room_id}/telemetry/snapshot", token=t2)
    assert_test(6, "Snapshot (JSON + Protobuf), Track и 403 для не-участника",
                ss_json == 200 and len(snap.get("participants", [])) == 1
                and 2 <= len(snap["participants"][0].get("track", [])) <= 3
                and ss_pb == 200 and len(snap_bytes) > 10
                and st_tr == 200 and len(track) == 3
                and s_forbid == 403,
                f"snapTrack={len(snap['participants'][0].get('track', []))}, pbBytes={len(snap_bytes)}, track={len(track)}, outsider={s_forbid}")

    # 7. Raw WS handshake без токена -> 401
    from urllib.parse import urlparse
    parsed = urlparse(BASE_URL)
    ws_status_unauth = ws_handshake_status(parsed.hostname, parsed.port or 80, f"/ws/rooms/{room_id}")
    ws_status_forbid = ws_handshake_status(parsed.hostname, parsed.port or 80, f"/ws/rooms/{room_id}?token={t2}")
    assert_test(7, "Raw WS handshake защита (без токена -> 401, не-участник -> 403)",
                ws_status_unauth == 401 and ws_status_forbid == 403,
                f"unauth={ws_status_unauth}, forbid={ws_status_forbid}")

    # 8. Финиш + отказ телеметрии в FINISHED (409)
    sf, _ = request("POST", f"/rooms/{room_id}/finish", token=t1)
    s_after_fin, _ = request("POST", f"/rooms/{room_id}/telemetry", {
        "schemaVersion": 1,
        "points": [{"lat": 53.90025, "lon": 27.55900, "timestampMs": int(time.time() * 1000)}]
    }, token=t1)
    assert_test(8, "Финиш тренировки и отказ телеметрии в FINISHED (409)",
                sf == 200 and s_after_fin == 409, f"finish={sf}, after={s_after_fin}")

    # Cleanup room 1
    request("POST", f"/rooms/{room_id}/leave", token=t1)

    # 9. Профиль: обновление weightKg (валидация 25..250)
    sw_bad, _ = request("PUT", "/users/me", {"weightKg": 10.0}, token=t1)
    sw_ok, prof = request("PUT", "/users/me", {"weightKg": 80.5, "displayName": "Runner 80"}, token=t1)
    assert_test(9, "Профиль weightKg (10 -> 400, 80.5 -> 200)",
                sw_bad == 400 and sw_ok == 200 and abs(prof.get("weightKg", 0) - 80.5) < 0.01,
                f"bad={sw_bad}, ok={sw_ok}, weightKg={prof.get('weightKg')}")

    # 10. Режим MARATHON + структурированная цель DISTANCE_METERS (30м): запрет паузы (409) + автофиниш
    sc_m, m_room = request("POST", "/rooms", {
        "title": f"Марафон {suffix}",
        "isPublic": True,
        "roomMode": "MARATHON",
        "goalType": "DISTANCE_METERS",
        "goalValue": 30.0,
        "broadcastIntervalSec": 1
    }, token=t1)
    m_id = m_room["id"]
    sm_start, _ = request("POST", f"/rooms/{m_id}/start", token=t1)
    sm_pause, _ = request("POST", f"/rooms/{m_id}/telemetry/pause", token=t1)
    assert_test(10, "Режим MARATHON запрещает паузу (409) и сохраняет цель DISTANCE_METERS",
                sc_m == 201 and m_room.get("roomMode") == "MARATHON"
                and m_room.get("goalType") == "DISTANCE_METERS"
                and sm_start == 200 and sm_pause == 409,
                f"mode={m_room.get('roomMode')}, goal={m_room.get('goalType')}:{m_room.get('goalValue')}, pause={sm_pause}")

    # 11. Рельеф + шаги + калории + автофиниш по цели DISTANCE_METERS (30м)
    b2 = int(time.time() * 1000) - 12_000
    s_m_tel, m_ack = request("POST", f"/rooms/{m_id}/telemetry", {
        "schemaVersion": 2,
        "points": [
            {"lat": 53.90000, "lon": 27.55900, "timestampMs": b2, "speedMps": 3.2, "altitudeM": 200.0, "steps": 0, "accuracyM": 5.0},
            {"lat": 53.90015, "lon": 27.55900, "timestampMs": b2 + 5000, "speedMps": 3.3, "altitudeM": 206.0, "steps": 14, "accuracyM": 5.0},
            {"lat": 53.90032, "lon": 27.55900, "timestampMs": b2 + 10000, "speedMps": 3.4, "altitudeM": 212.0, "steps": 30, "accuracyM": 5.0},
        ]
    }, token=t1)
    s_m_snap, m_snap = request("GET", f"/rooms/{m_id}/telemetry/snapshot", token=t1)
    p0 = m_snap["participants"][0] if m_snap.get("participants") else {}
    # После автофиниша телеметрия должна отклоняться (409)
    s_after_pfin, _ = request("POST", f"/rooms/{m_id}/telemetry", {
        "schemaVersion": 2,
        "points": [{"lat": 53.90040, "lon": 27.55900, "timestampMs": b2 + 13000, "speedMps": 3.0}]
    }, token=t1)
    assert_test(11, "Автофиниш по цели DISTANCE_METERS + рельеф/калории/шаги/погода в snapshot",
                s_m_tel == 200 and m_ack.get("personalFinished") is True
                and m_ack.get("caloriesBurned", 0) > 0
                and m_ack.get("totalSteps", 0) >= 30
                and s_m_snap == 200 and p0.get("personalFinished") is True
                and p0.get("finishReason") == "GOAL_REACHED"
                and p0.get("personalFinishedAtMs", 0) > 0
                and m_snap.get("startedAtMs", 0) > 0
                and s_after_pfin == 409,
                f"dist={m_ack.get('totalDistanceMeters', 0):.1f}m, kcal={m_ack.get('caloriesBurned', 0):.2f}, "
                f"gain={m_ack.get('elevationGainMeters', 0):.1f}m, steps={m_ack.get('totalSteps')}, "
                f"cadence={p0.get('cadenceSpm')}, weather={p0.get('weatherTempC')}C/{p0.get('weatherSummary')}, "
                f"reason={p0.get('finishReason')}, afterFin={s_after_pfin}")

    request("POST", f"/rooms/{m_id}/finish", token=t1)
    request("POST", f"/rooms/{m_id}/leave", token=t1)

    # 12. Режим NORMAL: пауза, запрет телеметрии в паузе, ранняя отмена паузы (min duration), возобновление, cooldown, личный финиш
    sc_n, n_room = request("POST", "/rooms", {
        "title": f"ПаузаТест {suffix}",
        "isPublic": True,
        "roomMode": "NORMAL",
        "broadcastIntervalSec": 1
    }, token=t1)
    n_id = n_room["id"]
    request("POST", f"/rooms/{n_id}/start", token=t1)
    sp1, st_p1 = request("POST", f"/rooms/{n_id}/telemetry/pause", token=t1)
    # Во время паузы телеметрия -> 409
    s_while_p, _ = request("POST", f"/rooms/{n_id}/telemetry", {
        "schemaVersion": 2,
        "points": [{"lat": 53.9000, "lon": 27.5590, "timestampMs": int(time.time() * 1000)}]
    }, token=t1)
    # Немедленный resume должен отбиться 409 (если pause-min-seconds >= 2)
    sr_early, _ = request("POST", f"/rooms/{n_id}/telemetry/resume", token=t1)
    time.sleep(2.2)
    sr_ok, st_r = request("POST", f"/rooms/{n_id}/telemetry/resume", token=t1)
    # Сразу повторная пауза должна отбиться 409 (cooldown >= 3s)
    sp_cool, _ = request("POST", f"/rooms/{n_id}/telemetry/pause", token=t1)
    # Ручной личный финиш
    sp_fin, st_pf = request("POST", f"/rooms/{n_id}/telemetry/finish-personal", token=t1)
    p_p1 = (st_p1.get("participants") or [{}])[0]
    p_r = (st_r.get("participants") or [{}])[0]
    p_pf = (st_pf.get("participants") or [{}])[0]
    assert_test(12, "NORMAL: пауза, телеметрия в паузе (409), anti-abuse min/cooldown, личный финиш",
                sc_n == 201 and sp1 == 200 and p_p1.get("isPaused") is True
                and s_while_p == 409 and sr_early == 409
                and sr_ok == 200 and p_r.get("isPaused") is False
                and sp_cool == 409
                and sp_fin == 200 and p_pf.get("personalFinished") is True and p_pf.get("finishReason") == "MANUAL_FINISH",
                f"pause={sp1}, whilePaused={s_while_p}, earlyRes={sr_early}, res={sr_ok}, cool={sp_cool}, pFin={sp_fin}")

    request("POST", f"/rooms/{n_id}/finish", token=t1)
    request("POST", f"/rooms/{n_id}/leave", token=t1)

    print(f"\n{BLUE}================================================={NC}")
    print(f"{GREEN}   ВСЕ 12 E2E-ТЕСТОВ ТЕЛЕМЕТРИИ v2 ПРОЙДЕНЫ!     {NC}")
    print(f"{BLUE}================================================={NC}\n")


if __name__ == "__main__":
    main()
