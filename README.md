# HandOff-Backend

Бэкенд сервиса бронирования оборудования лаборатории. Java 21, Spring Boot, PostgreSQL.

## База данных (PostgreSQL в Docker)

Нужен Docker с Compose.

```bash
cp .env.example .env          # один раз, затем поменяй POSTGRES_PASSWORD
docker compose up -d          # запустить базу
docker compose ps             # статус, должно быть healthy
docker compose exec postgres psql -U handoff -d handoff   # консоль psql
docker compose down           # остановить, данные сохранятся
docker compose down -v        # остановить и удалить данные
```

Локальный compose — `compose.dev.yaml`, он выбран через `COMPOSE_FILE` в `.env`, поэтому `-f` указывать не нужно.
`compose.prod.yaml` — для тестового стенда, пока пустой.

Подключение из DBeaver, IntelliJ и т. п.: хост `localhost`, порт `5432`, база `handoff`, пользователь `handoff`, пароль из `.env`.
Если порт 5432 занят, поменяй `POSTGRES_PORT` в `.env`.
Порт открыт только на `127.0.0.1`: с других машин в сети к базе не подключиться.

База и пользователь создаются при первом запуске из переменных `.env`.
SQL- и sh-скрипты из `docker/postgres/init/` выполняются тоже только при первом запуске на пустом томе;
чтобы применить их заново, выполни `docker compose down -v` и снова `up -d`.

## Приложение

```bash
./gradlew bootRun                                         # запуск (только схема и базовые справочники)
./gradlew bootRun --args='--spring.profiles.active=dev'   # запуск с тестовыми данными из db/dev-seed и Swagger UI
./gradlew test                                            # тесты
```

> Проверка работоспособности: `GET http://localhost:8080/api/v1/ping`
> Swagger UI (только при `--spring.profiles.active=dev`): `http://localhost:8080/swagger-ui/index.html` (`http://localhost:8080/v3/api-docs`)

## Переменные окружения (`.env`)

Скопируйте `.env.example` в `.env` и заполните секреты перед запуском:

- `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_PORT`, `COMPOSE_FILE` — параметры локальной БД PostgreSQL.
- `JWT_SECRET` — **обязательный** секретный ключ для подписи JWT (`HS256`), без значения по умолчанию (приложение не запустится, если ключ пустой, короче 32 байт / 256 бит или равен шаблонной заглушке). Пример генерации 32-байтного Base64-ключа:
  - Linux/macOS: `openssl rand -base64 32`
  - PowerShell: `$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)`
- `JWT_ACCESS_EXPIRATION_SECONDS` — время жизни access-токена в секундах (по умолчанию `900`).
- `JWT_REFRESH_EXPIRATION_SECONDS` — время жизни refresh-токена в секундах (по умолчанию `604800`).
- `CORS_ALLOWED_ORIGINS` — список разрешённых origin через запятую (в профиле по умолчанию пуст; в `dev` по умолчанию `http://localhost:5173`; wildcard `*` запрещён).
- `DEV_ADMIN_PASSWORD`, `DEV_CURATOR_PASSWORD`, `DEV_TRUSTED_PASSWORD`, `DEV_STUDENT_PASSWORD` — опциональные локальные пароли для тестовых аккаунтов (`admin@handoff.local`, `curator@handoff.local`, `trusted@handoff.local`, `student@handoff.local`), используемые **только** при активном профиле `dev`. По умолчанию оставлены пустыми: пустые переменные оставляют аккаунты заблокированными (`!DISABLED_DEV_ACCOUNT_SET_VIA_ENV!`), а заданные значения должны быть длиной не менее 8 символов и не совпадать со слабыми шаблонными заглушками (инициализатор хэширует их через BCrypt только если в БД ещё стоит маркер блокировки).

## Профили и тестовые данные

- По умолчанию (`application.properties`) Flyway применяет только миграции схемы и базовых справочников из `src/main/resources/db/migration/` — без тестовых пользователей; Swagger/OpenAPI отключён (`springdoc.swagger-ui.enabled=false`, `springdoc.api-docs.enabled=false`).
- При включении профиля `dev` (`application-dev.properties`) дополнительно применяются тестовые данные из `src/main/resources/db/dev-seed/` (`V1000__dev_seed.sql`: каталог оборудования, места хранения, тестовые записи и учётные записи с заблокированным `password_hash`), включается Swagger UI, dev CORS (`http://localhost:5173`) и `DevAccountPasswordInitializer` для локальной инициализации паролей из `.env`.
- Пароли и секреты не хранятся в репозитории: для локальной разработки они задаются только в локальном `.env` и никогда не логируются.
- Если в локальном томе PostgreSQL ранее уже применялись старые миграции, перед запуском пересоздай том: `docker compose down -v && docker compose up -d`.
