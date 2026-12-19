#!/usr/bin/env python3
"""
SyncMate Auth (Access + Refresh) & Ping E2E Test Suite
Проверяет:
- публичный /ping и защищенный /auth_ping (401 без токена)
- логин и выдачу пары accessToken + refreshToken
- невозможность использовать refreshToken вместо accessToken
- ротацию refresh-токена (POST /auth/refresh)
- защиту от повторного использования старого refresh-токена (reuse detection)
- регистрацию, logout и logout-all
- обработку ошибок (поддельный токен, неверный пароль, дубликат username)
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
YELLOW = "\033[1;33m"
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
            status = resp.status
            body = resp.read().decode("utf-8")
            parsed = json.loads(body) if body else {}
            return status, parsed
    except urllib.error.HTTPError as e:
        status = e.code
        body = e.read().decode("utf-8")
        try:
            parsed = json.loads(body) if body else {}
        except Exception:
            parsed = {"raw": body}
        return status, parsed
    except Exception as e:
        print(f"{RED}[ERROR] Ошибка соединения с сервером {url}: {e}{NC}")
        print(f"{YELLOW}Убедитесь, что сервер запущен: ./gradlew bootRun{NC}")
        sys.exit(1)


def assert_test(step_num: int, title: str, condition: bool, details: str = ""):
    print(f"\n{BLUE}[Тест {step_num}] {title}{NC}")
    if condition:
        print(f"{GREEN}✓ PASS: {details}{NC}")
    else:
        print(f"{RED}✗ FAIL: {details}{NC}")
        sys.exit(1)


def main():
    print(f"{BLUE}=================================================={NC}")
    print(f"{BLUE}  ТЕСТИРОВАНИЕ AUTH (ACCESS + REFRESH) И PING     {NC}")
    print(f"{BLUE}=================================================={NC}")

    # 1. Публичный ping
    status, res = request("GET", "/ping")
    assert_test(
        1,
        "Публичный GET /api/v1/ping",
        status == 200 and res.get("message") == "pong",
        f"HTTP {status}, ответ: {res}",
    )

    # 2. Закрытый auth_ping без токена -> 401
    status, res = request("GET", "/auth_ping")
    assert_test(
        2,
        "Защищенный GET /api/v1/auth_ping без токена",
        status == 401 and res.get("errorCode") == "UNAUTHORIZED",
        f"HTTP {status}, ответ: {res}",
    )

    # 3. Логин существующего пользователя alex_runner -> пара access + refresh
    status, res = request(
        "POST",
        "/auth/login",
        payload={"username": "alex_runner", "password": "password123"},
    )
    access_1 = res.get("accessToken")
    refresh_1 = res.get("refreshToken")
    assert_test(
        3,
        "Логин alex_runner (выдача access + refresh)",
        status == 200
        and bool(access_1)
        and bool(refresh_1)
        and res.get("tokenType") == "Bearer"
        and res.get("expiresIn") == 900,
        f"userId={res.get('userId')}, expiresIn={res.get('expiresIn')}с, access={len(access_1 or '')} симв., refresh={len(refresh_1 or '')} симв.",
    )

    # 4. auth_ping с валидным accessToken
    status, res = request("GET", "/auth_ping", token=access_1)
    assert_test(
        4,
        "GET /api/v1/auth_ping с валидным accessToken",
        status == 200
        and res.get("username") == "alex_runner"
        and res.get("message") == "auth_pong",
        f"userId={res.get('userId')}, username={res.get('username')}",
    )

    # 5. Защита: refreshToken нельзя использовать как Bearer accessToken
    status, res = request("GET", "/auth_ping", token=refresh_1)
    assert_test(
        5,
        "Защита: refreshToken отклоняется на /auth_ping",
        status == 401,
        f"HTTP {status}, errorCode={res.get('errorCode')}",
    )

    # 6. Ротация токена через POST /auth/refresh
    status, res = request(
        "POST", "/auth/refresh", payload={"refreshToken": refresh_1}
    )
    access_2 = res.get("accessToken")
    refresh_2 = res.get("refreshToken")
    assert_test(
        6,
        "Обновление пары токенов (POST /api/v1/auth/refresh)",
        status == 200
        and bool(access_2)
        and bool(refresh_2)
        and refresh_2 != refresh_1,
        f"Выдан новый refreshToken (отличается от старого), userId={res.get('userId')}",
    )

    # 7. Новый accessToken работает на /auth_ping
    status, res = request("GET", "/auth_ping", token=access_2)
    assert_test(
        7,
        "GET /api/v1/auth_ping с обновленным accessToken",
        status == 200 and res.get("username") == "alex_runner",
        f"Обновленный токен валиден: {res.get('username')}",
    )

    # 8. Reuse detection: повторное использование старого refresh_1 сжигает ВСЕ сессии юзера
    status_old, res_old = request(
        "POST", "/auth/refresh", payload={"refreshToken": refresh_1}
    )
    status_new, res_new = request(
        "POST", "/auth/refresh", payload={"refreshToken": refresh_2}
    )
    assert_test(
        8,
        "Защита от reuse: повтор старого refresh сбрасывает и новый refresh",
        status_old == 401
        and res_old.get("errorCode") == "INVALID_TOKEN"
        and status_new == 401,
        f"Старый: HTTP {status_old} ({res_old.get('message')}); Новый после сброса: HTTP {status_new}",
    )

    # 9. Регистрация нового пользователя
    new_username = f"runner_{int(time.time())}"
    status, res = request(
        "POST",
        "/auth/register",
        payload={"username": new_username, "password": "securePass2026!"},
    )
    reg_access = res.get("accessToken")
    reg_refresh = res.get("refreshToken")
    assert_test(
        9,
        f"Регистрация нового пользователя ({new_username})",
        status == 201 and bool(reg_access) and bool(reg_refresh),
        f"Пользователь создан, userId={res.get('userId')}",
    )

    # 10. Logout отзывает конкретный refreshToken
    status_out, _ = request(
        "POST", "/auth/logout", payload={"refreshToken": reg_refresh}
    )
    status_after, res_after = request(
        "POST", "/auth/refresh", payload={"refreshToken": reg_refresh}
    )
    assert_test(
        10,
        "Logout отзывает refresh-токен",
        status_out == 204 and status_after == 401,
        f"POST /logout -> HTTP {status_out}, повторный /refresh -> HTTP {status_after}",
    )

    # 11. Logout-all отзывает все сессии пользователя
    _, login_a = request(
        "POST",
        "/auth/login",
        payload={"username": new_username, "password": "securePass2026!"},
    )
    _, login_b = request(
        "POST",
        "/auth/login",
        payload={"username": new_username, "password": "securePass2026!"},
    )
    status_all, _ = request("POST", "/auth/logout-all", token=login_a["accessToken"])
    status_ref_a, _ = request(
        "POST", "/auth/refresh", payload={"refreshToken": login_a["refreshToken"]}
    )
    status_ref_b, _ = request(
        "POST", "/auth/refresh", payload={"refreshToken": login_b["refreshToken"]}
    )
    assert_test(
        11,
        "POST /api/v1/auth/logout-all сбрасывает все сессии пользователя",
        status_all == 204 and status_ref_a == 401 and status_ref_b == 401,
        f"logout-all -> HTTP {status_all}, сессия A -> HTTP {status_ref_a}, сессия B -> HTTP {status_ref_b}",
    )

    # 12. Поддельный токен, неверный пароль, дубликат username
    st_fake, _ = request("GET", "/auth_ping", token="fake.invalid.jwt_token")
    st_badpw, res_badpw = request(
        "POST",
        "/auth/login",
        payload={"username": "alex_runner", "password": "WRONG_PASSWORD"},
    )
    st_dup, res_dup = request(
        "POST",
        "/auth/register",
        payload={"username": "alex_runner", "password": "password123"},
    )
    assert_test(
        12,
        "Негативные сценарии (поддельный токен / неверный пароль / дубликат)",
        st_fake == 401
        and st_badpw == 401
        and res_badpw.get("errorCode") == "BAD_CREDENTIALS"
        and st_dup == 400,
        f"fake={st_fake}, bad_pw={st_badpw}, dup={st_dup} ({res_dup.get('message')})",
    )

    print(f"\n{BLUE}=================================================={NC}")
    print(f"{GREEN}  ВСЕ 12 ТЕСТОВ AUTH (ACCESS + REFRESH) ПРОЙДЕНЫ! {NC}")
    print(f"{BLUE}=================================================={NC}\n")


if __name__ == "__main__":
    main()
