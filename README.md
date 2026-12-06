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
./gradlew bootRun --args='--spring.profiles.active=dev'   # запуск с тестовыми данными из db/dev-seed
./gradlew test                                            # тесты
```

> Проверка работоспособности: `GET http://localhost:8080/api/v1/ping`

## Профили и тестовые данные

- По умолчанию (`application.properties`) Flyway применяет только миграции схемы и базовых справочников из `src/main/resources/db/migration/` — без тестовых пользователей.
- При включении профиля `dev` (`application-dev.properties`) дополнительно применяются тестовые данные из `src/main/resources/db/dev-seed/` (`V1000__dev_seed.sql`: каталог оборудования, места хранения, тестовые записи и учётные записи с заблокированным `password_hash`).
- Пароли и секреты не хранятся в репозитории: для локальной разработки они задаются только в локальном `.env` / на этапе инициализации безопасности.
- Если в локальном томе PostgreSQL ранее уже применялись старые миграции, перед запуском пересоздай том: `docker compose down -v && docker compose up -d`.
