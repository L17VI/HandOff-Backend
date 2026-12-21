# HandOff-Backend

Бэкенд сервиса бронирования оборудования лаборатории. Java 21, Spring Boot, PostgreSQL, Flyway.

## Основные возможности

- Аутентификация по JWT (`HS256`) с ротацией refresh-токенов, выходом (`POST /auth/logout`), сменой и восстановлением пароля по одноразовому токену.
- Ролевая модель (`ADMIN`, `CURATOR`, `EVENT_CURATOR`, `STUDENT`, включая `is_trusted`).
- Справочники категорий, типов задач, мест хранения, системных настроек (`booking_settings`) и рекомендаций («с этим также берут»).
- Каталог моделей и физических экземпляров с переопределениями ограничений (`maxBookingDaysOverride`, `minAdvanceHoursOverride`), мягкой архивацией (`archive`/`unarchive`, `includeArchived`) и календарём доступности по дням.
- Календарь мероприятий с архивацией и безопасным удалением мероприятий без связанных заявок.
- Полный цикл заявок: создание, автоодобрение, согласование с резервом экземпляров, выдача, возврат, проверка коробки, урегулирование споров с автопереходом `DISPUTE ↔ RETURNED`, история смены статусов, отмена и продления.
- Фоновый планировщик: напоминания о возврате, фиксация просрочки (`OVERDUE`), автоматическое истечение заявок (`EXPIRED`).
- Загрузка и выдача фотографий с проверкой magic bytes (`/api/v1/files/photos`).
- Web-уведомления с дублированием на Email (SMTP / Mailpit) и real-time доставкой через SSE по короткоживущему одноразовому тикету (`POST /notifications/stream-ticket` + `GET /notifications/stream?ticket=...`).

## Запуск в режиме разработки (dev)

Нужен Docker с Compose.

```bash
cp .env.example .env          # один раз, затем поменяй POSTGRES_PASSWORD и задай JWT_SECRET
docker compose up -d          # запустить postgres и mailpit (compose.dev.yaml)
docker compose ps             # статус, postgres должен быть healthy
docker compose exec postgres psql -U handoff -d handoff   # консоль psql
docker compose down           # остановить, данные сохранятся
docker compose down -v        # остановить и удалить данные
```

Локальный compose — `compose.dev.yaml`, он выбран через `COMPOSE_FILE` в `.env`, поэтому `-f` указывать не нужно.
Порты `postgres` (`5432`) и `mailpit` (`1025`, `8025`) открыты только на `127.0.0.1`: с других машин в сети они недоступны.

Запуск приложения и тестов:

```bash
./gradlew bootRun                                         # запуск (только схема и базовые справочники)
./gradlew bootRun --args='--spring.profiles.active=dev'   # запуск с тестовыми данными из db/dev-seed и Swagger UI
./gradlew test                                            # тесты
```

> Проверка работоспособности: `GET http://localhost:8080/api/v1/ping`
> Swagger UI (только при `--spring.profiles.active=dev`): `http://localhost:8080/swagger-ui/index.html` (`http://localhost:8080/v3/api-docs`)

## Запуск в контейнерах (prod)

Файл `compose.prod.yaml` собирает образ приложения из multi-stage `Dockerfile` (от непривилегированного пользователя `appuser`) и поднимает его в изолированной сети вместе с `postgres:17-alpine`.
Порт PostgreSQL (`5432`) наружу **не публикуется**; на хост выводится только порт backend (`${SERVER_PORT:-8080}:8080`). Данные БД и загруженные фотографии хранятся в именованных томах `handoff-pgdata` и `handoff-photos`.

Перед запуском задайте обязательные переменные окружения (например, в `.env` на сервере; файл `.env` не должен попадать в Git):

- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`
- `JWT_SECRET` (не короче 32 байт / 256 бит)
- `PASSWORD_RESET_FRONTEND_BASE_URL` (например, `https://app.example.com`)

```bash
docker compose -f compose.prod.yaml up -d --build
docker compose -f compose.prod.yaml ps
docker compose -f compose.prod.yaml logs -f backend
```

Проверка конфигурации без запуска:

```bash
docker compose -f compose.prod.yaml config --quiet
```

## Переменные окружения

Реальные секреты не хранятся в репозитории — задавайте их только в локальном `.env` или в окружении runtime:

### База данных и сервер
- `COMPOSE_FILE` — `compose.dev.yaml` локально или `compose.prod.yaml` на сервере.
- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` — параметры подключения к PostgreSQL (**обязательный** пароль).
- `POSTGRES_PORT` — локальный порт PostgreSQL для `compose.dev.yaml` (по умолчанию `5432`).
- `SERVER_PORT` — внешний порт backend в `compose.prod.yaml` (по умолчанию `8080`).

### JWT и сброс пароля
- `JWT_SECRET` — **обязательный** секретный ключ для подписи JWT (`HS256`), без значения по умолчанию (не короче 32 байт / 256 бит). Пример генерации:
  - Linux/macOS: `openssl rand -base64 32`
  - PowerShell: `$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)`
- `JWT_ACCESS_EXPIRATION_SECONDS` — время жизни access-токена в секундах (по умолчанию `900`).
- `JWT_REFRESH_EXPIRATION_SECONDS` — время жизни refresh-токена в секундах (по умолчанию `604800`).
- `PASSWORD_RESET_TOKEN_TTL_SECONDS` — время жизни одноразового токена сброса пароля (по умолчанию `1800`).
- `PASSWORD_RESET_FRONTEND_BASE_URL` — базовый URL фронтенда для ссылок сброса пароля без завершающего `/` (в `dev` по умолчанию `http://localhost:5173`).
- `PASSWORD_RESET_FRONTEND_PATH` — путь страницы сброса пароля на фронтенде (по умолчанию `/reset-password`; для hash-роутинга, например `/#/reset-password`).

### Безопасность и CORS
- `CORS_ALLOWED_ORIGINS` — список разрешённых origin через запятую (в профиле по умолчанию пуст; в `dev` по умолчанию `http://localhost:5173`; wildcard `*` запрещён).
- `AUTH_RATE_LIMIT_ENABLED` — включение лимита запросов на auth-эндпоинты (по умолчанию `true`).
- `AUTH_RATE_LIMIT_MAX_REQUESTS` — максимум запросов за окно (по умолчанию `20`).
- `AUTH_RATE_LIMIT_WINDOW_SECONDS` — размер окна в секундах (по умолчанию `60`).

### Планировщик фоновых задач
- `SCHEDULING_ENABLED` — включение фоновых задач (по умолчанию `true`).
- `SCHEDULER_RETURN_REMINDERS_MS` — задержка проверки напоминаний о возврате в мс (по умолчанию `300000`).
- `SCHEDULER_OVERDUE_MS` — задержка проверки просрочки в мс (по умолчанию `60000`).
- `SCHEDULER_EXPIRATION_MS` — задержка проверки истечения заявок в мс (по умолчанию `60000`).
- `SCHEDULER_TOKEN_CLEANUP_MS` — задержка очистки протухших auth-токенов старше 7 дней в мс (по умолчанию `3600000`).

### Почтовые уведомления (SMTP / Mailpit)
- `MAIL_ENABLED` — включение отправки писем (по умолчанию `false`).
- `MAIL_FROM` — адрес отправителя (по умолчанию `noreply@handoff.local`).
- `MAIL_HOST`, `MAIL_PORT` — SMTP-сервер (по умолчанию `localhost:1025`).
- `MAIL_USERNAME`, `MAIL_PASSWORD` — учётные данные SMTP (по умолчанию пусто).
- `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS` — включение SMTP AUTH и STARTTLS (по умолчанию `false`).
- `MAILPIT_SMTP_PORT`, `MAILPIT_UI_PORT` — локальные порты Mailpit в `compose.dev.yaml` (по умолчанию `1025` и `8025`).

### Хранилище фотографий
- `PHOTO_STORAGE_TYPE` — тип хранилища (`local`).
- `PHOTO_STORAGE_LOCAL_DIR` — директория хранения фотографий (по умолчанию `./data/photos`, в контейнере `/app/data/photos`).
- `PHOTO_STORAGE_MAX_FILE_SIZE_BYTES` — максимальный размер файла в байтах (по умолчанию `5242880`, т.е. 5 МБ).

### Real-time уведомления (SSE)
- `SSE_TICKET_TTL_SECONDS` — время жизни одноразового тикета SSE в секундах (по умолчанию `30`).
- `SSE_EMITTER_TIMEOUT_MS` — таймаут SSE-соединения в мс (по умолчанию `300000`).
- `SSE_MAX_CONNECTIONS_PER_USER` — максимум одновременных SSE-подключений на пользователя (по умолчанию `5`).

### Тестовые пароли (только профиль `dev`)
- `DEV_ADMIN_PASSWORD`, `DEV_CURATOR_PASSWORD`, `DEV_TRUSTED_PASSWORD`, `DEV_STUDENT_PASSWORD` — опциональные локальные пароли для тестовых аккаунтов (`admin@handoff.local`, `curator@handoff.local`, `trusted@handoff.local`, `student@handoff.local`). По умолчанию пустые: аккаунты остаются заблокированными (`!DISABLED_DEV_ACCOUNT_SET_VIA_ENV!`), заданные значения должны быть длиной не менее 8 символов.

## Профили и тестовые данные

- По умолчанию (`application.properties`) Flyway применяет только миграции схемы и базовых справочников из `src/main/resources/db/migration/` — без тестовых пользователей; Swagger/OpenAPI отключён (`springdoc.swagger-ui.enabled=false`, `springdoc.api-docs.enabled=false`).
- При включении профиля `dev` (`application-dev.properties`) дополнительно применяются тестовые данные из `src/main/resources/db/dev-seed/` (`V1000__dev_seed.sql`), включается Swagger UI, dev CORS (`http://localhost:5173`) и `DevAccountPasswordInitializer`.
- Если в локальном томе PostgreSQL ранее уже применялись старые миграции, перед запуском пересоздай том: `docker compose down -v && docker compose up -d`.
