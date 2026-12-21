# SyncMate — Гайд для AI-агентов (архитектура и тестирование)

Этот документ описывает устройство репозитория **SyncMate** (ветка `java_fork`), ключевые архитектурные инварианты и воспроизводимые способы проверки всех модулей — от unit-тестов до живых E2E-прогонов в Chrome и на Android-эмуляторе.

Сопутствующая документация в `docs/`:
- `docs/MVC_MVP_architecture.pdf` — исходная схема архитектуры.
- `docs/usecases.md` — функциональные сценарии и антисценарии.

---

## 1. Структура монорепозитория

| Путь | Технологии | Назначение |
| --- | --- | --- |
| `proto/telemetry.proto` | Protobuf v3 | Единый бинарный контракт телеметрии и WebSocket-сообщений |
| `server/` | Java 21, Spring Boot 3.3.4, Gradle 9.6, JPA/Hibernate, PostgreSQL / H2 | REST API (`/api/v1/**`), Raw WebSocket (`/ws/rooms/{roomId}`), анти-чит, погода/высоты, история |
| `web/` | Vanilla ES Modules, HTML5, CSS3 (без бандлера), nginx (Docker) | Веб-клиент (ПК + мобильный браузер, Web-GPS, Canvas-траектории) |
| `mobile/` | Kotlin, Jetpack Compose (M3), OkHttp, Protobuf Lite | Android-клиент с фоновой службой GPS (`WorkoutTrackingService`) |
| `app/` | Java 21, Swing (MVC), OkHttp, Protobuf | Десктопный ПК-клиент |
| `docker-compose.yml` | Postgres 16 + Server + Nginx Web | Прод-развёртывание (веб на `127.0.0.1:${SYNCMATE_PORT:-8081}`) |
| `.github/workflows/` | GitHub Actions | `server-ci.yml` (сборка сервера), `build-clients.yml` (APK + Desktop ZIP) |

---

## 2. Карта модулей и ключевых файлов

### 2.1. Сервер (`server/src/main/java/com/syncmate/`)
- `auth/` — регистрация, логин, Google OAuth2 (`auth/google/`), JWT Access (15 мин) + Refresh Token (30 дней, ротация и сброс всех сессий при повторном использовании старого refresh), `JwtAuthenticationFilter`.
- `user/` — профиль пользователя (`displayName` ≤ 60, `bio` ≤ 500, `favoriteActivity` ≤ 40, `weightKg` ∈ [25, 250]), поиск пользователей.
- `friend/` — заявки в друзья (`FriendRequestDto.requestId` — именно ID заявки, не путать с `userId`), список друзей.
- `room/` — комнаты (`RoomService`, `RoomController`), инвайт-коды (`PUB-XXXXXX` / `PRV-XXXXXXXX`), `RoomInviteService` (приглашения только друзьям), rate-limiter `room/security/` против перебора `PRV-*` (5 промахов → HTTP 429).
- `chat/` — чат комнаты (`ChatController`, `ChatService`, `ChatMessage`). Поддерживает пагинацию `afterId` и идемпотентность отправки по `clientMessageId`.
- `telemetry/` — приём батчей (`TelemetryService`, HTTP Protobuf/JSON + WebSocket `telemetry/ws/`), мягкий анти-чит, разрывы трека `breakBefore`, `PendingFix`, кэш упрощённых треков, `TelemetryBroadcastCoordinator`, внешние данные `telemetry/external/` (Open-Meteo для погоды и высот).
- `history/` — журнал завершённых тренировок, агрегированная статистика, рейтинг и треки участников (`HistoryService`).
- `common/` — `GlobalExceptionHandler` (единый формат `ErrorResponse`), `RequestLoggingFilter`, `DataInitializer` (в профиле `test` создаёт сид-аккаунты `alex_runner`, `john_doe` и др. с паролем `password123`).

### 2.2. Веб-клиент (`web/public/`)
- `index.html` и `styles.css` — SPA-разметка (авторизация, хаб комнат, активная комната, история, друзья, профиль), адаптив 320px–1440px+.
- `js/api.js` — HTTP-клиент (`SyncMateApi`), авто-refresh токенов, поддержка `AbortSignal`.
- `js/proto.js` — **ручной** Protobuf-кодек/декодек для `telemetry.proto` (без кодогенерации!).
- `js/gps-outbox.js` — офлайн-очередь точек GPS со стабильным `uploadId` на ретраях.
- `js/room-helpers.js` — чистые функции (форматирование целей/темпа, расчёт личного таймера, слияние чата и ростера, валидация форм, реконсиляция `failedChatMessages`).
- `js/trajectory.js` — отрисовка 2D-траекторий на `<canvas>` с разрывами `breakBefore`.
- `js/app.js` — состояние SPA, WebSocket, поллинг, веб-GPS, in-place обновление DOM-карточек телеметрии.
- `web/tests/` — unit-тесты на встроенном `node:test` (`audit-fixes.test.mjs`, `gps.test.mjs`).

### 2.3. Android-клиент (`mobile/app/src/main/java/com/syncmate/mobile/`)
- `network/SyncMateApi.kt`, `TelemetryWsClient.kt` — REST + Protobuf HTTP + WebSocket; `normalizeBaseUrl()` нормализует схему и суффикс `/api/v1` в нижнем регистре.
- `geo/LocationTracker.kt`, `KalmanLocationFilter.kt`, `StepCounterTracker.kt` — реальный GPS, фильтр Калмана, симулятор GPS (в бета-режиме), аппаратный шагомер.
- `service/WorkoutTrackingService.kt`, `GpsOutbox.kt` — Foreground Service, офлайн-буфер `GpsOutbox`, мост `WorkoutDaemonBridge` (`DaemonState`, `flushBeforeAction`, `freezeForFinish`, `onOutboxDrainedForFinish`, `onBatchAck`).
- `viewmodel/SyncMateViewModel.kt`, `SyncMateUiContract.kt` — единый `StateFlow<SyncMateUiState>`, управление комнатой, чатом, автостартом GPS, паузой и офлайн-финишем.
- `ui/screens/` — `AuthScreen`, `RoomsHubScreen`, `ActiveRoomScreen`, `HistoryScreen`, `FriendsScreen`, `ProfileScreen`.
- `ui/components/TrajectoryComponents.kt` — канвас траекторий, `formatPaceValue`, `computePersonalElapsedSec`, карточки участников.

### 2.4. Десктопный клиент (`app/src/main/java/com/syncmate/client/`)
- MVC-приложение на Java Swing: `controller/` (`RoomController` и др.), `network/` (`ApiContracts`), `view/` (`ActiveRoomView`, `HistoryView`), `theme/` (`TrajectoryCanvas`).

---

## 3. Ключевые архитектурные инварианты (не ломать!)

1. **Контракт `proto/telemetry.proto` и Web-кодек**
   - `server/`, `mobile/`, `app/` генерируют классы из `proto/telemetry.proto` через Gradle.
   - `web/public/js/proto.js` написан вручную — при любом изменении `.proto` его нужно синхронизировать вручную и проверять `web/tests/gps.test.mjs`.

2. **Жизненный цикл комнаты и завершённые комнаты**
   - Статусы: `WAITING` → `TRAINING` → `FINISHED`.
   - Вход по коду или инвайту в `FINISHED`-комнату **запрещён** (HTTP `409 Conflict`), приглашения в завершённые комнаты скрываются из входящих.
   - После выхода из `FINISHED`-комнаты история и рейтинг участника сохраняются в `/api/v1/history`.
   - При входе нового участника в комнату `RoomService` публикует `TelemetryUpdatedEvent` после коммита транзакции; клиенты всегда строят ростер траекторий как merge `room.participants` + `snapshot.participants` (участники видны ещё в `WAITING`).

3. **Телеметрия, GPS-очередь и офлайн-финиш**
   - Все клиенты отправляют батчи с идемпотентным `uploadId` (`GpsOutbox`), сервер запоминает последний `uploadId` в `ParticipantTelemetryState`.
   - **Android офлайн-финиш**: `onFinishPersonal()` сначала замораживает сбор GPS/шагов (`WorkoutDaemonBridge.freezeForFinish` / `ACTION_FREEZE_FOR_FINISH`), **не останавливая сервис и не сбрасывая `outbox` и `uploadId`**. Если `flushBeforeAction` не смог выгрузить очередь (нет сети), `stopTrackingInternal()` вызывать **нельзя** — UI переходит в `finishPendingUpload` («Ожидает отправки», кнопка «Повторить финиш (N в очереди)»), а при восстановлении сети и опустошении очереди `onOutboxDrainedForFinish` автоматически завершает `POST /finish-personal`.
   - **Разрывы трека**: поле `breakBefore` должно сохраняться на сервере (включая инкрементальный кэш `snapshotTrackCache` в `TelemetryService`), передаваться по Protobuf/JSON и рисоваться разрывом на Canvas.
   - **Асинхронная ошибка запуска сенсоров (Android)**: если `startSensors()` внутри `WorkoutTrackingService` вернул `false`, сервис выставляет `DaemonState.sensorInitFailed = true` (сохраняя флаг в `onDestroy()`), а ViewModel ставит `autoStartFailed = true`, не сбрасывая `autoStartedRoomId` (нет петли автостарта, видна кнопка «Повторить GPS»).

4. **Личный таймер vs время группы и компактная вёрстка**
   - «Время группы» (`room.startedAt` → бейдж `Группа 00:00`) и «Моё время» (`activeDurationSec`) строго разделены.
   - На личной паузе, при `finishPendingUpload` и после личного финиша «Моё время» **замирает** (включая `00:00`, без подмены временем группы и без отката назад при уходе в офлайн-финиш).
   - В панели личных метрик единицы измерения вынесены в подпись (`Темп, мин/км` → значение `—` или `10:30`), в вебе при `max-width: 600px` сетка становится 2-колоночной с `Дистанция` на всю верхнюю строку (без обрезки на `320px`).

5. **Чат и защита от дублей / пропусков**
   - Курсор `afterId` обновляется **только** по ответам `GET /messages`, но не по ответу `POST /messages` (чтобы не пропустить сообщения собеседников с меньшим ID).
   - Каждая новая отправка генерирует `clientMessageId` (UUID, ≤ 64 симв.), который переиспользуется при «Повторить». Сервер дедуплицирует по уникальному ограничению `uk_chat_room_sender_client_msg (room_id, sender_id, client_message_id)`. Если ответ `POST` пропал, но сервер сохранил сообщение, очередной `GET` автоматически удаляет запись из `failedChatMessages` по совпадению `clientMessageId`.

6. **Гонки сетевых запросов и выход из комнаты**
   - Все асинхронные запросы комнаты привязаны к монотонному `roomSessionSeq` (+ `AbortController` в вебе). Устаревшие ответы игнорируются.
   - Выход из комнаты переводит UI в `leavingRoom`, останавливает GPS/WS/поллинг, а при сетевой ошибке сверяется с `GET /rooms/my`.

7. **Схема БД (PostgreSQL)**
   - В `application.yml` сейчас `spring.jpa.hibernate.ddl-auto: update` (автодобавление новых колонок при старте).
   - Если на сервере включат `validate` или ручные миграции, критичные колонки из недавних доработок:
     - `telemetry_points.break_before` (`boolean not null default false`)
     - `participant_telemetry_states`: поля `pending_*`, `last_upload_id`, `last_upload_accepted`
     - `chat_messages.client_message_id` (`varchar(64)` nullable) + unique constraint `uk_chat_room_sender_client_msg (room_id, sender_id, client_message_id)`

---

## 4. Среда и требования

- **JDK 21**: `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64` (важно передавать явно при запуске Gradle и `java -jar`).
- **Node.js 22+**: встроенный тест-раннер `node --test` и глобальный `WebSocket` (для Chrome CDP без npm-зависимостей).
- **Python 3**: для API E2E-скриптов `server/tests/test_*.py` и статики `http.server`.
- **Android SDK**: `~/Android/Sdk` (`emulator`, `platform-tools/adb`, системный образ `android-36.1/google_apis_playstore/x86_64`).
- **Chrome**: `/usr/bin/google-chrome` (для headless E2E и проверки вёрстки).

> **Важно про Gradle**: не запускайте одновременно 3 тяжёлых Gradle-сборки (`server`, `mobile`, `app`) — параллельные компиляторы Kotlin/Java создают сильную конкуренцию за CPU/RAM. Запускайте модули последовательно. Для перезапуска только одного тестового класса в Android используйте `:app:testDebugUnitTest --rerun --tests ...` (а не `--rerun-tasks`, который пересобирает весь Kotlin).

---

## 5. Как тестировать проект

### 5.1. Быстрая шпаргалка команд (без поднятия стенда)

```bash
# 1. Сервер: unit + Spring Boot интеграционные тесты (H2, профиль test) и сборка JAR
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./server/gradlew -p server test bootJar

# 2. Веб: синтаксис JS + unit-тесты
for f in web/public/js/*.js; do node --check "$f" || exit 1; done && node --test web/tests/*.test.mjs

# 3. Android: unit-тесты + сборка debug APK
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mobile/gradlew -p mobile testDebugUnitTest assembleDebug

# 4. Desktop Swing: unit-тесты (и сборка архива при необходимости: distZip)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./app/gradlew -p app test
```

### 5.2. Поднятие локального тестового стенда (Server + Web)

Профиль `test` (`server/src/main/resources/application-test.yml`) запускает H2 в памяти (`create-drop`), отключает внешние запросы `open-meteo`, задаёт короткие тайминги пауз (`2с` / `3с`) и создаёт тестовых пользователей (`alex_runner`, `john_doe`, пароль `password123`).

```bash
# Собрать серверный JAR (если были правки)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./server/gradlew -p server bootJar

# Терминал 1: Spring Boot на 127.0.0.1:18080 (важно указывать конкретный JAR, не wildcard из-за *-plain.jar!)
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 /usr/lib/jvm/java-21-openjdk-amd64/bin/java \
  -jar server/build/libs/syncmate-server-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=test \
  --server.port=18080 \
  --server.address=127.0.0.1 \
  --syncmate.telemetry.pause-min-seconds=2 \
  --syncmate.telemetry.pause-cooldown-seconds=2

# Терминал 2: статика веб-клиента на 127.0.0.1:18081
python3 -m http.server 18081 --bind 127.0.0.1 --directory web/public

# Проверка готовности:
curl -fsS http://127.0.0.1:18080/api/v1/ping
```

### 5.3. Живые API E2E-тесты (Python — 49 тестов)

Запускать против чистого экземпляра локального сервера (`127.0.0.1:18080`):

```bash
SYNCMATE_BASE_URL=http://127.0.0.1:18080/api/v1 python3 -c '
import glob, subprocess, sys
for f in sorted(glob.glob("server/tests/test_*.py")):
    print("===", f, "===")
    r = subprocess.run([sys.executable, f])
    if r.returncode != 0:
        sys.exit(r.returncode)
print("ALL PYTHON API TESTS PASSED!")
'
```
Состав: `test_auth.py` (12), `test_rooms.py` (16), `test_social_chat_mod.py` (9), `test_telemetry.py` (12).

### 5.4. Живой интеграционный тест Android-клиента (`MobileLiveIntegrationTest`)

Проверяет реальный `SyncMateApi` + `TelemetryWsClient` (Protobuf + WS + комнаты + модерацию + бан/разбан) против локального сервера:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mobile/gradlew -p mobile \
  :app:testDebugUnitTest --rerun \
  --tests com.syncmate.mobile.MobileLiveIntegrationTest \
  -DrunLiveIntegration=true \
  -DliveBaseUrl=http://127.0.0.1:18080/api/v1
```

### 5.5. Живые Web E2E и проверка вёрстки (Chrome CDP)

- Веб-клиент читает URL сервера из `localStorage.getItem('syncmate_web_server')` (для локальных тестов выставляйте `'http://127.0.0.1:18080/api/v1'`).
- Если Playwright не установлен, используйте `/usr/bin/google-chrome --headless=new --remote-debugging-port=0` + встроенный `WebSocket` в Node 22 для управления 2 независимыми вкладками/профилями.
- Обязательные вьюпорты для визуальной проверки и проверки `scrollWidth <= innerWidth`:
  - `320×768` (минимальный смартфон: проверить `Дистанция / Моё время / Темп, мин/км` без `scrollWidth > clientWidth` даже на `12.45 км / 01:05:00 / 10:30`),
  - `360×768` / `375×812` (мобильный док `Пауза / Мой финиш` виден без скролла, заявки в друзья стекаются в 2 строки),
  - `768×1024` (планшет),
  - `1366×768` / `1440×900` (десктоп: личная панель над карточками траекторий).
- После правок в `web/public/styles.css` или `web/public/js/*.js` не забывайте обновлять query-параметры `?v=...` в `web/public/index.html` и импортах `web/public/js/app.js`, чтобы браузер не держал старый кэш.

### 5.6. Живое тестирование Android на эмуляторе

На машине настроен готовый AVD `SyncMate_API_36` (Android 36.1, `x86_64`, `/dev/kvm`).

> **Критично для этой машины**: здесь гибридная графика (AMD iGPU + NVIDIA dGPU). Запуск эмулятора с `-gpu auto` или `-gpu host` падает с `SIGSEGV` (код 139) в `gfxstream`. **Всегда** запускайте с `-gpu swiftshader_indirect`!

```bash
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
export ADB="$ANDROID_SDK_ROOT/platform-tools/adb"

# 1. Запуск эмулятора (в фоне)
"$ANDROID_SDK_ROOT/emulator/emulator" -avd SyncMate_API_36 \
  -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save -no-snapshot-load &

# 2. Дождаться полной загрузки
"$ADB" -s emulator-5554 wait-for-device
until [ "$("$ADB" -s emulator-5554 shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done

# 3. Пробросить локальный сервер 18080 в эмулятор и установить APK (с выдачей runtime-разрешений -g)
"$ADB" -s emulator-5554 reverse tcp:18080 tcp:18080
"$ADB" -s emulator-5554 install -r -g mobile/app/build/outputs/apk/debug/app-debug.apk
"$ADB" -s emulator-5554 shell am start -n com.syncmate.mobile/.MainActivity
```

Полезные приёмы при автотестах на эмуляторе:
- **Подача реальных GPS-координат** (обратите внимание: сначала долгота `lon`, потом широта `lat`!):
  ```bash
  "$ADB" -s emulator-5554 emu geo fix 37.61700 55.75100
  ```
- **Симуляция честного офлайна (разрыв существующих OkHttp Keep-Alive соединений)**:
  `adb reverse --remove` закрывает только новые подключения, а открытый keep-alive сокет может ещё жить. Надёжный способ заморозить сервер без потери H2-базы:
  ```bash
  kill -STOP <server_pid>   # OkHttp readTimeout = 10s -> сработает офлайн-очередь / ошибка чата
  # ... проверяем UI и действия в офлайне ...
  kill -CONT <server_pid>   # связь восстановлена, очередь GpsOutbox выгружается автоматически
  ```
- **Инспекция UI и скриншоты**:
  ```bash
  "$ADB" -s emulator-5554 shell uiautomator dump /sdcard/ui.xml && "$ADB" -s emulator-5554 shell cat /sdcard/ui.xml
  "$ADB" -s emulator-5554 exec-out screencap -p > /tmp/emu-screen.png
  ```
- **Чистая остановка после тестов**:
  ```bash
  "$ADB" -s emulator-5554 emu kill
  ```
- **Физический телефон по USB**: если подключён реальный смартфон, **не переустанавливайте и не очищайте** пользовательский пакет `com.syncmate.mobile` без явного запроса пользователя; для тестов используйте эмулятор `emulator-5554` (всегда указывайте `-s emulator-5554`).

---

## 6. Чек-лист перед завершением задачи

1. Все затронутые модули собраны и прошли тесты (`server`, `web`, `mobile`, `app`).
2. Если менялись API/контракты или UX — прогнан живой сценарий (Python API / Chrome CDP / Android-эмулятор).
3. Все временные процессы (локальный Spring Boot на `18080`, `http.server` на `18081`, эмулятор) остановлены, порты свободны.
4. В репозитории нет временных скриншотов, дампов и одноразовых скриптов (`git status` чистый от мусора), а в `docs/` лежат только актуальные проектные документы.
