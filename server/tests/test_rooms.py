#!/usr/bin/env python3
"""
SyncMate Room Lifecycle E2E Test Suite
Тестирование базовых механизмов комнат:
- Создание комнаты с целью
- Получение инвайт-кода
- Вход и выход пользователей
- Изменение цели админом (не-админ получает отказ)
- Старт тренировки админом
- Вход и выход во время активной тренировки (TRAINING)
- Завершение тренировки админом (FINISHED)
- Вход и выход после завершения тренировки
"""

import json
import os
import sys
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
        print(f"{RED}[ERROR] Ошибка соединения с {url}: {e}{NC}")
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
    print(f"{BLUE}=============================================={NC}")
    print(f"{BLUE}      ТЕСТИРОВАНИЕ МЕХАНИЗМОВ КОМНАТ SYNCMATE {NC}")
    print(f"{BLUE}=============================================={NC}")

    # 1. Логин двух пользователей: админа и участника
    status1, auth_admin = request(
        "POST",
        "/auth/login",
        payload={"username": "alex_runner", "password": "password123"},
    )
    admin_token = auth_admin.get("accessToken")

    status2, auth_runner = request(
        "POST",
        "/auth/login",
        payload={"username": "john_doe", "password": "password123"},
    )
    runner_token = auth_runner.get("accessToken")

    assert_test(
        1,
        "Аутентификация участников",
        status1 == 200 and status2 == 200 and admin_token and runner_token,
        f"Админ: alex_runner (ID={auth_admin.get('userId')}), Участник: john_doe (ID={auth_runner.get('userId')})",
    )

    # 1b. Проверка GET /rooms/my до создания/входа -> Ожидаем 204
    status_my_before, _ = request("GET", "/rooms/my", token=runner_token)
    assert_test(
        1,
        "GET /rooms/my до входа в комнату возвращает 204",
        status_my_before == 204,
        f"HTTP {status_my_before}",
    )

    # 2. Создание комнаты админом с указанием цели
    status, room = request(
        "POST",
        "/rooms",
        payload={
            "title": "Утренний забег в Лужниках",
            "goal": "5 км в легком темпе",
        },
        token=admin_token,
    )
    room_id = room.get("id")
    invite_code = room.get("inviteCode")

    assert_test(
        2,
        "Создание комнаты с целью",
        status == 201
        and room.get("status") == "WAITING"
        and room.get("goal") == "5 км в легком темпе"
        and "alex_runner" in room.get("participantUsernames", []),
        f"ID={room_id}, Код={invite_code}, Цель='{room.get('goal')}', Статус={room.get('status')}",
    )

    # 3. Участник запрашивает инфо о комнате по инвайт-коду
    status, room_info = request(
        "GET", f"/rooms/join/{invite_code}", token=runner_token
    )
    assert_test(
        3,
        "Просмотр информации о комнате по коду",
        status == 200 and room_info.get("goal") == "5 км в легком темпе",
        f"Цель комнаты видна участнику: '{room_info.get('goal')}'",
    )

    # 4. Участник заходит в комнату
    status, joined_room = request(
        "POST", f"/rooms/join/{invite_code}", token=runner_token
    )
    assert_test(
        4,
        "Вход участника в комнату",
        status == 200
        and "john_doe" in joined_room.get("participantUsernames", []),
        f"Участники в комнате: {joined_room.get('participantUsernames')}",
    )

    # 5. Админ обновляет цель комнаты
    status, updated_goal_room = request(
        "PUT",
        f"/rooms/{room_id}/goal",
        payload={"goal": "10 км с ускорениями"},
        token=admin_token,
    )
    assert_test(
        5,
        "Админ обновляет цель комнаты",
        status == 200 and updated_goal_room.get("goal") == "10 км с ускорениями",
        f"Новая цель: '{updated_goal_room.get('goal')}'",
    )

    # 6. Не-админ пытается обновить цель -> Ожидаем 400
    status, err_goal = request(
        "PUT",
        f"/rooms/{room_id}/goal",
        payload={"goal": "Хакерская цель"},
        token=runner_token,
    )
    assert_test(
        6,
        "Защита: Не-админ не может менять цель (403)",
        status == 403,
        f"Отклонено сервером: HTTP {status}, message='{err_goal.get('message')}'",
    )

    # 7. Админ стартует тренировку
    status, training_room = request(
        "POST", f"/rooms/{room_id}/start", token=admin_token
    )
    assert_test(
        7,
        "Админ запускает тренировку",
        status == 200 and training_room.get("status") == "TRAINING",
        f"Статус комнаты изменен на: {training_room.get('status')}",
    )

    # 8. Участник ВЫХОДИТ во время тренировки (TRAINING)
    status, left_room = request(
        "POST", f"/rooms/{room_id}/leave", token=runner_token
    )
    assert_test(
        8,
        "Выход участника во время активной тренировки (TRAINING)",
        status == 200
        and "john_doe" not in left_room.get("participantUsernames", []),
        f"Участник john_doe успешно вышел: {left_room.get('participantUsernames')}",
    )

    # 9. Участник ВХОДИТ ОБРАТНО во время тренировки (TRAINING)
    status, rejoined_room = request(
        "POST", f"/rooms/join/{invite_code}", token=runner_token
    )
    assert_test(
        9,
        "Вход участника во время активной тренировки (TRAINING)",
        status == 200
        and "john_doe" in rejoined_room.get("participantUsernames", []),
        f"Участник john_doe успешно вернулся: {rejoined_room.get('participantUsernames')}",
    )

    # 10. Не-админ пытается завершить тренировку -> Ожидаем 403
    status, err_finish = request(
        "POST", f"/rooms/{room_id}/finish", token=runner_token
    )
    assert_test(
        10,
        "Защита: Не-админ не может завершить тренировку (403)",
        status == 403,
        f"Отклонено сервером: HTTP {status}, message='{err_finish.get('message')}'",
    )

    # 11. Админ завершает тренировку
    status, finished_room = request(
        "POST", f"/rooms/{room_id}/finish", token=admin_token
    )
    assert_test(
        11,
        "Админ завершает тренировку",
        status == 200 and finished_room.get("status") == "FINISHED",
        f"Статус комнаты изменен на: {finished_room.get('status')}",
    )

    # 12. Участник ВЫХОДИТ после завершения тренировки (FINISHED)
    status, left_finished = request(
        "POST", f"/rooms/{room_id}/leave", token=runner_token
    )
    assert_test(
        12,
        "Выход участника после завершения (FINISHED)",
        status == 200
        and "john_doe" not in left_finished.get("participantUsernames", []),
        f"Участник john_doe вышел: {left_finished.get('participantUsernames')}",
    )

    # 13. Участник ВХОДИТ в завершенную комнату (FINISHED)
    status, joined_finished = request(
        "POST", f"/rooms/join/{invite_code}", token=runner_token
    )
    assert_test(
        13,
        "Вход участника в завершенную комнату (FINISHED)",
        status == 200
        and "john_doe" in joined_finished.get("participantUsernames", []),
        f"Вход в FINISHED комнату работает: {joined_finished.get('participantUsernames')}",
    )

    # 14. GET /rooms/my возвращает 200 с активной комнатой после входа
    status_my_active, my_room = request("GET", "/rooms/my", token=runner_token)
    assert_test(
        14,
        "GET /rooms/my возвращает активную комнату (200)",
        status_my_active == 200 and my_room.get("id") == room_id,
        f"HTTP {status_my_active}, roomId={my_room.get('id')}",
    )

    # 15. Повторный логин и проверка GET /rooms/my -> 200
    status_relogin, auth_relogin = request(
        "POST",
        "/auth/login",
        payload={"username": "john_doe", "password": "password123"},
    )
    relogin_token = auth_relogin.get("accessToken")
    status_my_relogin, my_room_relogin = request(
        "GET", "/rooms/my", token=relogin_token
    )
    assert_test(
        15,
        "GET /rooms/my после повторного логина возвращает 200",
        status_relogin == 200
        and status_my_relogin == 200
        and my_room_relogin.get("id") == room_id,
        f"HTTP {status_my_relogin}, roomId={my_room_relogin.get('id')}",
    )

    # 16. Выход из комнаты и проверка GET /rooms/my -> 204
    status_leave_my, _ = request("POST", f"/rooms/{room_id}/leave", token=relogin_token)
    status_my_after_leave, _ = request("GET", "/rooms/my", token=relogin_token)
    assert_test(
        16,
        "GET /rooms/my после выхода из комнаты возвращает 204",
        status_leave_my == 200 and status_my_after_leave == 204,
        f"leave HTTP {status_leave_my}, /rooms/my HTTP {status_my_after_leave}",
    )

    # Cleanup: админ тоже выходит из комнаты, чтобы не блокировать следующие тесты
    request("POST", f"/rooms/{room_id}/leave", token=admin_token)

    print(f"\n{BLUE}=============================================={NC}")
    print(f"{GREEN}   ВСЕ 16 ТЕСТОВ МЕХАНИЗМОВ КОМНАТ ПРОЙДЕНЫ!  {NC}")
    print(f"{BLUE}=============================================={NC}\n")


if __name__ == "__main__":
    main()

