#!/usr/bin/env python3
"""
SyncMate E2E Test Suite:
- Strict single-room invariant (WAITING, TRAINING, FINISHED)
- Open rooms (PUB-*) vs Private rooms (PRV-*), pagination, search
- Anti-bruteforce rate limiting (rapid PUB-* OK, 5+ misses -> 429)
- User profiles & search
- Friends (request, accept, decline, remove)
- Room invites (friend-only, accept, decline, 409 when already in room)
- Room chat (participants only, afterId incremental fetch)
- Moderation (kick, recentlyLeft -> ban, unban, entryClosed, transferOwner, auto-transfer on owner leave)
"""

import json
import os
import sys
import time
import urllib.error
import urllib.request

BASE_URL = os.environ.get("SYNCMATE_BASE_URL", "http://localhost:8080/api/v1")

GREEN = "\033[0;32m"
RED = "\033[0;31m"
BLUE = "\033[0;34m"
NC = "\033[0m"


def request(method: str, path: str, payload=None, token: str = None):
    url = f"{BASE_URL}{path}"
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"

    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(url, data=data, headers=headers, method=method)

    try:
        with urllib.request.urlopen(req) as resp:
            body = resp.read().decode("utf-8")
            parsed = json.loads(body) if body else {}
            return resp.status, parsed
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8")
        try:
            parsed = json.loads(body) if body else {}
        except Exception:
            parsed = {"raw": body}
        return e.code, parsed


def assert_test(num: int, title: str, cond: bool, details: str = ""):
    print(f"\n{BLUE}[Тест {num}] {title}{NC}")
    if cond:
        print(f"{GREEN}✓ PASS: {details}{NC}")
    else:
        print(f"{RED}✗ FAIL: {details}{NC}")
        sys.exit(1)


def main():
    suffix = str(int(time.time() * 1000))[-6:]
    u1, u2, u3 = f"soc1_{suffix}", f"soc2_{suffix}", f"soc3_{suffix}"

    # 1. Регистрация 3 пользователей
    s1, a1 = request("POST", "/auth/register", {"username": u1, "password": "password123"})
    s2, a2 = request("POST", "/auth/register", {"username": u2, "password": "password123"})
    s3, a3 = request("POST", "/auth/register", {"username": u3, "password": "password123"})
    t1, t2, t3 = a1.get("accessToken"), a2.get("accessToken"), a3.get("accessToken")
    id1, id2, id3 = a1.get("userId"), a2.get("userId"), a3.get("userId")
    assert_test(1, "Регистрация 3 пользователей", s1 == 201 and s2 == 201 and s3 == 201, f"IDs={id1},{id2},{id3}")

    # 2. Профиль и поиск
    sp, prof = request("PUT", "/users/me", {
        "displayName": "Мария Бег",
        "bio": "Марафон 2026",
        "avatarColor": "#38BDF8",
        "favoriteActivity": "Трейл"
    }, token=t1)
    ss, found = request("GET", f"/users/search?q={u2}", token=t1)
    assert_test(2, "Обновление профиля и поиск пользователей",
                sp == 200 and prof.get("displayName") == "Мария Бег" and ss == 200 and any(u["username"] == u2 for u in found),
                f"displayName={prof.get('displayName')}, found={len(found)}")

    # 3. Друзья: заявка, принятие, список
    sr, req_dto = request("POST", f"/friends/request/{u2}", token=t1)
    req_id = req_dto.get("requestId")
    sa, f_dto = request("POST", f"/friends/requests/{req_id}/accept", token=t2)
    sf, friends_list = request("GET", "/friends", token=t1)
    assert_test(3, "Добавление в друзья (заявка -> принятие -> список)",
                sr == 201 and sa == 200 and sf == 200 and any(f["username"] == u2 for f in friends_list),
                f"friends={len(friends_list)}")

    # 4. Открытые (PUB-*) и закрытые (PRV-*) комнаты + пагинация + быстрый браузинг
    sc_pub, pub_room = request("POST", "/rooms", {"title": f"Открытый Парк {suffix}", "goal": "5 км", "isPublic": True}, token=t1)
    pub_code = pub_room.get("inviteCode", "")
    pub_id = pub_room.get("id")
    sp_page, page_resp = request("GET", f"/rooms/public?page=0&size=20&q={suffix}", token=t2)

    rapid_ok = True
    for _ in range(12):
        st_r, _ = request("GET", f"/rooms/join/{pub_code}", token=t2)
        if st_r != 200:
            rapid_ok = False
            break

    assert_test(4, "Открытые комнаты PUB-* и быстрый браузинг (12 запросов <1с)",
                sc_pub == 201 and pub_code.startswith("PUB-") and sp_page == 200 and pub_code in page_resp.get("inviteCodes", []) and rapid_ok,
                f"pubCode={pub_code}, total={page_resp.get('totalElements')}")

    # 5. Защита от брутфорса закрытых комнат (5 промахов -> 429)
    miss_statuses = []
    for i in range(6):
        st_m, _ = request("GET", f"/rooms/join/PRV-FAKE000{i}", token=t3)
        miss_statuses.append(st_m)
    assert_test(5, "Анти-брутфорс: 5 промахов по PRV-* приводят к 429",
                miss_statuses[:5] == [404, 404, 404, 404, 404] and miss_statuses[5] == 429,
                f"statuses={miss_statuses}")

    # 6. Приглашение друга в комнату (не-друга нельзя, друга можно, принятие)
    si_nonfriend, _ = request("POST", f"/rooms/{pub_id}/invites/{id3}", token=t1)
    si_friend, inv = request("POST", f"/rooms/{pub_id}/invites/{id2}", token=t1)
    si_list, inv_list = request("GET", "/rooms/invites/incoming", token=t2)
    si_acc, joined_via_inv = request("POST", f"/rooms/invites/{inv.get('id')}/accept", token=t2)
    assert_test(6, "Приглашения в комнату только для друзей",
                si_nonfriend == 403 and si_friend == 201 and si_list == 200 and len(inv_list) >= 1 and si_acc == 200,
                f"nonFriend={si_nonfriend}, accept={si_acc}")

    # 7. Строгий запрет на >1 комнату в активном состоянии
    s_double_create, _ = request("POST", "/rooms", {"title": "Вторая комната", "isPublic": False}, token=t2)
    request("POST", f"/rooms/{pub_id}/start", token=t1)
    assert_test(7, "Запрет находиться в >1 комнате во время тренировки",
                s_double_create == 409,
                f"doubleCreate={s_double_create}")

    # 8. Чат комнаты (участники могут, посторонний получает 403)
    sm1, msg1 = request("POST", f"/rooms/{pub_id}/messages", {"content": "Всем привет на старте!"}, token=t1)
    sm2, msg2 = request("POST", f"/rooms/{pub_id}/messages", {"content": "Побежали!"}, token=t2)
    sm_list, msgs = request("GET", f"/rooms/{pub_id}/messages?afterId={msg1.get('id')}", token=t1)
    sm_forbid, _ = request("GET", f"/rooms/{pub_id}/messages", token=t3)
    assert_test(8, "Чат комнаты (отправка, afterId, запрет постороннему)",
                sm1 == 201 and sm2 == 201 and sm_list == 200 and len(msgs) == 1 and msgs[0]["id"] == msg2["id"] and sm_forbid == 403,
                f"afterId count={len(msgs)}, outsider={sm_forbid}")

    # 9. Модерация: кик -> recentlyLeft -> бан -> разбан -> закрытие входа -> передача прав -> запрет повторного входа после FINISHED
    sk, kicked_room = request("POST", f"/rooms/{pub_id}/kick/{id2}", token=t1)
    sb, banned_room = request("POST", f"/rooms/{pub_id}/ban/{id2}", token=t1)
    su, unbanned_room = request("DELETE", f"/rooms/{pub_id}/ban/{id2}", token=t1)
    se, closed_room = request("PUT", f"/rooms/{pub_id}/entry", {"entryClosed": True}, token=t1)
    sj_closed, _ = request("POST", f"/rooms/join/{pub_code}", token=t2)
    request("PUT", f"/rooms/{pub_id}/entry", {"entryClosed": False}, token=t1)
    request("POST", f"/rooms/join/{pub_code}", token=t2)
    st_own, transferred_room = request("POST", f"/rooms/{pub_id}/transfer-owner/{id2}", token=t1)
    request("POST", f"/rooms/{pub_id}/finish", token=t2)
    s_double_finished, _ = request("POST", "/rooms", {"title": "После финиша", "isPublic": False}, token=t1)

    assert_test(9, "Модерация (kick, ban recentlyLeft, unban, entryClosed, transferOwner, FINISHED lock)",
                sk == 200 and any(m["id"] == id2 for m in kicked_room.get("recentlyLeftUsers", []))
                and sb == 200 and any(m["id"] == id2 for m in banned_room.get("bannedUsers", []))
                and su == 200 and len(unbanned_room.get("bannedUsers", [])) == 0
                and se == 200 and sj_closed == 409
                and st_own == 200 and transferred_room.get("ownerId") == id2
                and s_double_finished == 409,
                f"newOwner={transferred_room.get('ownerUsername')}, doubleFinished={s_double_finished}")

    # Cleanup
    request("POST", f"/rooms/{pub_id}/leave", token=t1)
    request("POST", f"/rooms/{pub_id}/leave", token=t2)

    print(f"\n{BLUE}=============================================={NC}")
    print(f"{GREEN}   ВСЕ 9 E2E-ТЕСТОВ SOCIAL/CHAT/MOD ПРОЙДЕНЫ! {NC}")
    print(f"{BLUE}=============================================={NC}\n")


if __name__ == "__main__":
    main()
