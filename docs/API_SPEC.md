# Спецификация REST API: Бронирование, выдача и возврат оборудования

## 1. Общие параметры, роли и настройки

- Базовый URL: `/api/v1`
- Формат: `application/json`, все временные метки в ISO 8601 (UTC).
- Авторизация: JWT в заголовке `Authorization: Bearer <accessToken>`.

### 1.1. Матрица ролей (roles + user_roles)

У одного пользователя может быть несколько записей в `user_roles`. При проверке доступа учитываются только записи, где `users.is_active = TRUE` и текущее время попадает в `[valid_from, valid_until]` (если `valid_until` задан).

| Код роли | Область действия и права |
| --- | --- |
| `ADMIN` | Глобальная (`event_id = NULL`). Полный доступ: создание пользователей и назначение ролей, управление каталогом моделей, экземпляров, мест хранения, рекомендаций и `booking_settings`, обработка любых заявок, согласование `PERSONAL_ADMIN`, закрытие `return_issues`. |
| `CURATOR` | Глобальная (`event_id = NULL`). Управление мероприятиями (`events`), просмотр всех заявок, одобрение/отклонение заявок (кроме блокировок по `PERSONAL_ADMIN`), разрешение конфликтов в очереди, продления, отмена до выдачи, физическая приёмка возвратов. Не редактирует пользователей, каталог и настройки. |
| `EVENT_CURATOR` | Ограничена конкретным `event_id` и сроком `valid_from..valid_until`. Права аналогичны `CURATOR`, но только для заявок, привязанных к назначенному мероприятию. |
| `STUDENT` | Базовая роль для создания и отслеживания своих заявок. Если у пользователя `users.is_trusted = TRUE`, активируется автоодобрение заявок и продлений при отсутствии конфликтов и личной техники. |

### 1.2. Системные настройки (booking_settings) и границы рабочего дня

Бизнес-валидация опирается на таблицу `booking_settings`:

- `default_max_booking_days` (`INT`, по умолчанию `14`) — максимальный срок бронирования, если у модели не задан `max_booking_days_override`.
- `university_pass_max_days` (`INT`, по умолчанию `5`) — минимальный срок подачи (в днях) для выноса вузовской техники за пределы корпуса (оформление материального пропуска).
- `admin_home_min_advance_hours` (`INT`, по умолчанию `24`) — минимальный срок подачи (в часах) для техники из дома администратора (`location_type = 'ADMIN_HOME'` или `owner_info = 'PERSONAL_ADMIN'`).
- `default_min_advance_hours` (`INT`, по умолчанию `0`) — базовый минимальный срок подачи (в часах), если у модели не задан `min_advance_hours_override`. Индивидуальное значение для отдельных моделей (например, 24 часа для проекторов и крупной техники, 0 для кабелей) задаётся через `min_advance_hours_override`.
- `task_type_priority_order` (`STRING`, по умолчанию `'EXHIBITION,DEFENSE,TEST'`) — порядок приоритета задач при сортировке очереди для куратора.
- `allow_student_extensions` (`BOOLEAN`, по умолчанию `true`) — глобальный переключатель возможности подавать запросы на продление.

При передаче только календарных дат (без времени) API подставляет границы стандартного рабочего дня: начало выдачи `09:00:00`, окончание возврата `18:00:00` (при необходимости эти значения также можно добавить в `booking_settings`).

## 2. Основные модели данных (DTO)

### UserProfileDto

```json
{
  "id": 7,
  "email": "ivanov@dvfu.ru",
  "fullName": "Иванов Иван Иванович",
  "phoneOrTelegram": "@ivanov_ii",
  "isTrusted": false,
  "isActive": true,
  "roles": [
    {
      "code": "STUDENT",
      "eventId": null,
      "validFrom": "2026-09-01T00:00:00Z",
      "validUntil": null
    }
  ]
}
```

### EquipmentModelDetailDto (карточка позиции в каталоге)

```json
{
  "id": 12,
  "name": "Проектор Epson EB-X41",
  "brand": "Epson",
  "model": "EB-X41",
  "category": { "id": 1, "code": "PROJECTOR", "name": "Проекторы" },
  "photoUrl": "https://.../epson.jpg",
  "specs": { "lumens": 3600, "ports": ["HDMI", "VGA"] },
  "isBookingBlocked": false,
  "blockReason": null,
  "effectiveMaxBookingDays": 14,
  "effectiveMinAdvanceHours": 24,
  "maxBookingDaysOverride": null,
  "minAdvanceHoursOverride": 24,
  "allowedTaskTypes": [
    { "id": 1, "code": "EXHIBITION", "name": "Выставка" },
    { "id": 2, "code": "DEFENSE", "name": "Защита" }
  ],
  "bookable": true,
  "availabilityNote": null,
  "totalWorkingUnits": 3,
  "availableUnitsCount": 2,
  "storageSectors": ["Корпус D, ауд. D401, Сектор B"],
  "recommendations": [
    {
      "id": 5,
      "sourceType": "MODEL",
      "recommendedModelId": 45,
      "recommendedModelName": "Кабель HDMI 5м",
      "recommendedQuantity": 1,
      "isMandatoryHint": true,
      "note": "Для подключения к ноутбуку"
    }
  ],
  "isArchived": false,
  "archivedAt": null
}
```

Примечания к DTO:

- Пустой массив `allowedTaskTypes` (или `null`) означает, что в `equipment_model_allowed_task_types` нет ограничений и модель доступна для всех типов задач.
- Поле `boxNumber` в каталоге не возвращается — студент видит только общий сектор (`storageSectors`).
- Если все рабочие экземпляры модели принадлежат внешним площадкам (`owner_info = 'EXTERNAL'` или `location_type = 'EXTERNAL_VENUE'`), возвращается `bookable: false` и `availabilityNote: "Уточнить доступность"`.

### RequestDetailDto (карточка заявки)

```json
{
  "id": 104,
  "user": { "id": 7, "fullName": "Иванов Иван Иванович", "isTrusted": false },
  "event": { "id": 3, "title": "День открытых дверей", "eventType": "INTERNAL" },
  "taskType": { "id": 2, "code": "DEFENSE", "name": "Защита" },
  "purpose": "Предзащита дипломного проекта",
  "usageLocation": "Аудитория D412",
  "usageBuilding": "Корпус D",
  "usageLocationType": "UNIVERSITY_BUILDING",
  "startDate": "2026-12-05T09:00:00Z",
  "endDate": "2026-12-05T18:00:00Z",
  "status": "APPROVED",
  "inQueue": false,
  "requiresOwnerApproval": false,
  "hasPendingExtension": false,
  "isReturnVerified": false,
  "reviewedByUserId": 2,
  "reviewedAt": "2026-12-02T11:20:00Z",
  "rejectionReason": null,
  "actualIssuedAt": null,
  "issuedByUserId": null,
  "actualReturnedAt": null,
  "receivedByUserId": null,
  "createdAt": "2026-12-02T10:05:00Z",
  "items": [
    {
      "id": 201,
      "modelId": 12,
      "modelName": "Проектор Epson EB-X41",
      "quantity": 1,
      "assignedUnits": [
        {
          "unitId": 31,
          "inventoryNumber": "INV-00412",
          "ownerInfo": "UNIVERSITY",
          "storageLocation": {
            "locationType": "AUDITORIUM",
            "building": "Корпус D",
            "room": "D401",
            "sector": "Сектор B",
            "boxNumber": "Коробка 4"
          }
        }
      ]
    }
  ],
  "extensions": [],
  "returnIssues": [],
  "statusHistory": [
    {
      "id": 1,
      "fromStatus": null,
      "toStatus": "PENDING",
      "changedByUserId": 7,
      "changedByFullName": "Иванов Иван Иванович",
      "comment": "Заявка создана",
      "changedAt": "2026-12-02T10:05:00Z"
    },
    {
      "id": 2,
      "fromStatus": "PENDING",
      "toStatus": "APPROVED",
      "changedByUserId": 2,
      "changedByFullName": "Петров Пётр Петрович",
      "comment": "Заявка одобрена",
      "changedAt": "2026-12-02T11:20:00Z"
    }
  ]
}
```

Примечания к DTO:

- `assignedUnits` (с точным `boxNumber`) заполняется и отображается студенту только в статусах `APPROVED`, `ISSUED`, `OVERDUE`, `RETURNED`, `DISPUTE`. В статусе `PENDING` массив пуст.
- `inQueue` — вычисляемый флаг (`true`, если для статуса `PENDING` на выбранный интервал по одной из моделей уже есть другие активные/ожидающие заявки).
- `requiresOwnerApproval` — вычисляемый флаг (`true`, если среди назначенных или доступных экземпляров заявки есть `owner_info = 'PERSONAL_ADMIN'`; в этом случае `/approve` доступен только `ADMIN`).
- `isReturnVerified` — вычисляется как `status == 'RETURNED' && receivedByUserId != null`.

## 3. Спецификация эндпоинтов API

### 3.1. Аутентификация и управление пользователями

Самостоятельная регистрация закрыта — учётные записи создаёт администратор.

| Метод и путь | Доступ | Запрос / Параметры | Ответ и бизнес-логика |
| --- | --- | --- | --- |
| `POST /auth/login` | Публичный | `{ "email", "password" }` | Проверяет `password_hash` и `users.is_active = TRUE`. Возвращает `{ "accessToken", "refreshToken", "tokenType": "Bearer", "expiresIn" }`. При неактивной учётной записи — `403 Forbidden`. |
| `POST /auth/refresh` | Публичный | `{ "refreshToken" }` | Проверяет валидность refresh-токена и `is_active`, выполняет **ротацию** refresh-токена (прежний токен отзывается) и возвращает новую пару токенов. |
| `POST /auth/logout` | Публичный | `{ "refreshToken" }` | Отзывает переданный `refreshToken`. Возвращает `204 No Content`. |
| `POST /auth/password-reset/request` | Публичный | `{ "email" }` | Создаёт одноразовый токен сброса пароля и отправляет ссылку на Email (если аккаунт существует и активен). Всегда возвращает `202 Accepted` с общим сообщением (защита от перечисления пользователей). |
| `POST /auth/password-reset/confirm` | Публичный | `{ "token", "newPassword" }` | Проверяет одноразовый токен сброса и его срок действия, обновляет `password_hash` и отзывает активные refresh-токены. Возвращает `204 No Content`. |
| `GET /users/me` | Все роли | — | Возвращает `UserProfileDto` текущего пользователя с его активными ролями. |
| `POST /users/me/change-password` | Все роли | `{ "currentPassword", "newPassword" }` | Смена собственного пароля текущего пользователя с проверкой `currentPassword` и отзывом старых refresh-токенов. Возвращает `204 No Content`. |
| `GET /users` | `ADMIN`, `CURATOR` | Query: `role`, `isTrusted`, `isActive`, `search` | Список пользователей (для куратора — справочно для связи со студентами и поиска контактов `phoneOrTelegram`). |
| `POST /users` | `ADMIN` | `{ "email", "password", "fullName", "phoneOrTelegram?", "isTrusted?", "roleCode", "eventId?", "validUntil?" }` | Создаёт запись в `users` и первичную роль в `user_roles` (с заполнением `assigned_by_id`). При дубликате email — `409 Conflict`. |
| `PATCH /users/{id}` | `ADMIN` | `{ "fullName?", "phoneOrTelegram?", "isTrusted?", "isActive?" }` | Изменяет профиль, статус активности или флаг доверенного студента (`is_trusted`). |
| `POST /users/{id}/roles` | `ADMIN` | `{ "roleCode", "eventId?", "validFrom?", "validUntil?" }` | Назначает дополнительную роль (например, `EVENT_CURATOR` с обязательным `eventId` и `validUntil > validFrom`). |
| `DELETE /users/{id}/roles/{userRoleId}` | `ADMIN` | — | Отзывает назначенную роль у пользователя. |

### 3.2. Справочники, места хранения и системные настройки

| Метод и путь | Доступ | Запрос / Параметры | Ответ и бизнес-логика |
| --- | --- | --- | --- |
| `GET /categories` | Все роли | — | Список категорий из `equipment_categories` (`id`, `code`, `name`, `description`). |
| `POST /categories` | `ADMIN` | `{ "code", "name", "description?" }` | Создаёт новую категорию оборудования. |
| `PUT /categories/{id}` | `ADMIN` | `{ "code", "name", "description?" }` | Обновляет категорию оборудования. |
| `DELETE /categories/{id}` | `ADMIN` | — | Удаляет категорию оборудования (при наличии ссылок — `409 Conflict`). Возвращает `204 No Content`. |
| `GET /task-types` | Все роли | — | Список типов задач из `task_types` (`EXHIBITION`, `DEFENSE`, `TEST`). |
| `POST /task-types` | `ADMIN` | `{ "code", "name", "description?" }` | Создаёт новый тип задачи. |
| `PUT /task-types/{id}` | `ADMIN` | `{ "code", "name", "description?" }` | Обновляет тип задачи. |
| `DELETE /task-types/{id}` | `ADMIN` | — | Удаляет тип задачи (при наличии ссылок — `409 Conflict`). Возвращает `204 No Content`. |
| `GET /storage-locations` | `ADMIN`, `CURATOR` | Query: `locationType`, `building`, `room`, `includeArchived` | Список мест хранения (`storage_locations`), по умолчанию без архивных (`isArchived`, `archivedAt`). Студентам прямой доступ к справочнику коробок закрыт. |
| `POST /storage-locations` | `ADMIN` | `{ "locationType", "building?", "room", "sector?", "boxNumber?", "notes?" }` | Создаёт новое место хранения (`room` обязателен). |
| `PUT /storage-locations/{id}` | `ADMIN` | Тело аналогично `POST` | Обновляет адрес хранения. |
| `POST /storage-locations/{id}/archive` | `ADMIN` | — | Архивирует место хранения (`isArchived = true`, `archivedAt = NOW()`). |
| `POST /storage-locations/{id}/unarchive` | `ADMIN` | — | Разархивирует место хранения (`isArchived = false`, `archivedAt = null`). |
| `GET /settings` | `ADMIN`, `CURATOR` | — | Возвращает все параметры `booking_settings` (ключ, значение, тип, описание). |
| `PATCH /settings/{settingKey}` | `ADMIN` | `{ "settingValue": "48" }` | Обновляет значение настройки с валидацией по `value_type` (`INT`, `BOOLEAN`, `STRING`), фиксирует `updated_by_user_id` и `updated_at`. |

### 3.3. Каталог моделей, физические экземпляры и рекомендации

| Метод и путь | Доступ | Запрос / Параметры | Ответ и бизнес-логика |
| --- | --- | --- | --- |
| `GET /equipment-models` | Все роли | Query: `categoryId`, `taskTypeId`, `startDate`, `endDate`, `search`, `includeBlocked` (только `ADMIN`), `includeArchived` (только `ADMIN`) | Основной каталог для студента. По умолчанию скрывает архивные (`is_archived = TRUE`), модели с `is_booking_blocked = TRUE` и модели без единого экземпляра в статусе `WORKING` (и с `unit.is_booking_blocked = FALSE`). Рассчитывает `availableUnitsCount` на интервал `[startDate, endDate]`, вычитая экземпляры из заявок в статусах `APPROVED`, `ISSUED`, `OVERDUE`. Внешние позиции (`EXTERNAL` / `EXTERNAL_VENUE`) возвращаются с `bookable = false` и пометкой «Уточнить доступность». Поле `boxNumber` скрыто. |
| `GET /equipment-models/{id}` | Все роли | Query: `startDate`, `endDate` | Возвращает `EquipmentModelDetailDto`: характеристики (`specs`), `maxBookingDaysOverride`, `minAdvanceHoursOverride`, `isArchived`, `archivedAt`, разрешённые типы задач, доступное количество на даты, общие секторы хранения и объединённый список рекомендаций (привязанных как к `source_model_id = id`, так и к `source_category_id = model.category_id`). |
| `GET /equipment-models/{id}/availability` | Все роли | Query: `from`, `to` (обязательные) | Возвращает `ModelAvailabilityCalendarDto` — агрегированный календарь доступности модели по дням (`date`, `totalUnits`, `occupiedUnits`, `availableUnits`) без раскрытия заявок и данных других пользователей. |
| `POST /equipment-models` | `ADMIN` | `{ "name", "brand?", "model?", "categoryId", "photoUrl?", "specs?", "maxBookingDaysOverride?", "minAdvanceHoursOverride?", "allowedTaskTypeIds": [1, 2] }` | Создаёт карточку модели и записи в `equipment_model_allowed_task_types`. |
| `PUT /equipment-models/{id}` | `ADMIN` | Тело аналогично `POST` + `{ "isBookingBlocked", "blockReason?" }` | Обновляет карточку модели. Если `isBookingBlocked = true`, поле `blockReason` обязательно (`400 Bad Request`). |
| `POST /equipment-models/{id}/archive` | `ADMIN` | — | Архивирует модель оборудования (`isArchived = true`, `archivedAt = NOW()`). |
| `POST /equipment-models/{id}/unarchive` | `ADMIN` | — | Разархивирует модель оборудования (`isArchived = false`, `archivedAt = null`). |
| `GET /equipment-units` | `ADMIN`, `CURATOR`, `EVENT_CURATOR` | Query: `modelId`, `conditionStatus`, `ownerInfo`, `storageLocationId`, `freeFrom`, `freeTo`, `includeArchived` | Список конкретных физических экземпляров с инвентарными/серийными номерами и точными адресами (по умолчанию без архивных). Используется куратором при подборе экземпляров и администратором при ревизии. |
| `POST /equipment-units` | `ADMIN` | `{ "modelId", "inventoryNumber", "serialNumber?", "ownerInfo", "requiresUniversityPass", "conditionStatus", "conditionNotes?", "storageLocationId" }` | Добавляет новый физический экземпляр в каталог. |
| `PUT /equipment-units/{id}` | `ADMIN` | Поля экземпляра + `{ "isBookingBlocked", "blockReason?" }` | Основной инструмент списания и вывода из эксплуатации после споров (А5): перевод `conditionStatus` в `DEFECTIVE` / `IN_REPAIR` / `LOST` / `WRITTEN_OFF` или установка `isBookingBlocked = true` (с обязательным `blockReason`), что сразу скрывает экземпляр из доступной выдачи. |
| `POST /equipment-units/{id}/archive` | `ADMIN` | — | Архивирует физический экземпляр оборудования (`isArchived = true`, `archivedAt = NOW()`). |
| `POST /equipment-units/{id}/unarchive` | `ADMIN` | — | Разархивирует физический экземпляр оборудования (`isArchived = false`, `archivedAt = null`). |
| `GET /recommendations` | Все роли | Query: `sourceType`, `sourceCategoryId`, `sourceModelId`, `recommendedModelId` | Возвращает список рекомендаций («с этим также берут») с опциональной фильтрацией. |
| `POST /recommendations` | `ADMIN` | `{ "sourceCategoryId?", "sourceModelId?", "recommendedModelId", "recommendedQuantity", "isMandatoryHint?", "note?" }` | Создаёт рекомендацию («с этим также берут»). Валидация XOR: заполнено ровно одно из `sourceCategoryId` / `sourceModelId`, и `sourceModelId != recommendedModelId`. |
| `DELETE /recommendations/{id}` | `ADMIN` | — | Удаляет рекомендацию. |

### 3.4. Календарь мероприятий

| Метод и путь | Доступ | Запрос / Параметры | Ответ и бизнес-логика |
| --- | --- | --- | --- |
| `GET /events` | Все роли | Query: `dateFrom`, `dateTo`, `eventType`, `includeArchived` | Список мероприятий (`id`, `title`, `eventType`, `venue`, `description`, `startDate`, `endDate`, `createdByUserId`, `isArchived`, `archivedAt`). По умолчанию архивные скрыты. |
| `GET /events/{id}` | Все роли | — | Детальная карточка мероприятия. |
| `POST /events` | `ADMIN`, `CURATOR` | `{ "title", "eventType", "venue?", "description?", "startDate", "endDate" }` | Создаёт мероприятие (`endDate > startDate`), записывает `created_by_user_id`. |
| `PUT /events/{id}` | `ADMIN`, `CURATOR` | Тело аналогично `POST` | Обновляет параметры мероприятия. |
| `POST /events/{id}/archive` | `ADMIN`, `CURATOR` | — | Архивирует мероприятие (`isArchived = true`, `archivedAt = NOW()`). |
| `POST /events/{id}/unarchive` | `ADMIN`, `CURATOR` | — | Разархивирует мероприятие (`isArchived = false`, `archivedAt = null`). |
| `DELETE /events/{id}` | `ADMIN` | — | Удаляет мероприятие без связанных заявок (при наличии заявок — `409 Conflict`). Возвращает `204 No Content`. |

### 3.5. Заявки на бронирование (основной поток)

#### `POST /requests` — создание заявки единым комплектом

Доступ: `STUDENT` (а также `CURATOR` / `ADMIN`, если им требуется бронировать технику на себя).

Тело запроса:

```json
{
  "eventId": 3,
  "taskTypeId": 2,
  "purpose": "Защита курсового проекта",
  "usageLocation": "Аудитория D412",
  "usageBuilding": "Корпус D",
  "usageLocationType": "UNIVERSITY_BUILDING",
  "startDate": "2026-12-05T09:00:00Z",
  "endDate": "2026-12-05T18:00:00Z",
  "items": [
    { "modelId": 12, "quantity": 1 },
    { "modelId": 45, "quantity": 2 }
  ]
}
```

Пошаговая серверная валидация перед сохранением:

1. Проверка `endDate > startDate` и подстановка дефолтного времени (`09:00:00` / `18:00:00`), если клиент передал даты без времени.
2. Проверка уникальности `modelId` внутри `items` и `quantity >= 1`.
3. Проверка доступности моделей: модель не заблокирована (`is_booking_blocked = FALSE`), имеет рабочие незаблокированные не-внешние экземпляры (`condition_status = 'WORKING'`, `owner_info != 'EXTERNAL'`, `location_type != 'EXTERNAL_VENUE'`), и запрошенное `quantity` не превышает общее количество таких экземпляров модели (при попытке добавить `EXTERNAL` возвращается `422 Unprocessable Entity`).
4. Проверка максимального срока бронирования: для каждой модели срок `endDate - startDate` не превышает `COALESCE(model.max_booking_days_override, settings.default_max_booking_days)`.
5. Проверка типа задачи: если для модели есть записи в `equipment_model_allowed_task_types`, переданный `taskTypeId` обязан входить в этот список.
6. Проверка минимального срока подачи (берётся максимум из применимых правил по всем позициям комплекта; срок в днях при сравнении переводится в часы):
   - базовый лаг модели: `COALESCE(model.min_advance_hours_override, settings.default_min_advance_hours)`;
   - техника из дома администратора: если для удовлетворения `quantity` приходится задействовать экземпляры с `location_type = 'ADMIN_HOME'` или `owner_info = 'PERSONAL_ADMIN'`, применяется `settings.admin_home_min_advance_hours`;
   - вынос вузовской техники за пределы корпуса: если `usageLocationType != 'UNIVERSITY_BUILDING'` и среди потенциальных экземпляров есть единицы с `requires_university_pass = TRUE` (или `owner_info = 'UNIVERSITY'`), требуется минимум `settings.university_pass_max_days` дней до `startDate`.

Логика сохранения и автоодобрения:

- Заявка сохраняется вместе со строками `request_items`.
- Обычный студент (`is_trusted = FALSE`): статус `PENDING`, экземпляры в `request_item_units` не резервируются. Если на эти даты уже есть конкурирующие заявки, в ответе возвращается `inQueue: true`.
- Доверенный студент (`is_trusted = TRUE`): если по каждой модели хватает свободных (не занятых в `APPROVED`/`ISSUED`/`OVERDUE`) экземпляров, нет пересекающихся `PENDING`-заявок на эти же модели и среди подбираемых экземпляров нет `owner_info = 'PERSONAL_ADMIN'`, заявка сразу получает статус `APPROVED`, а конкретные свободные экземпляры автоматически записываются в `request_item_units`. Иначе заявка уходит в `PENDING` на ручное рассмотрение.
- Уведомления: для `PENDING` создаются записи в `notifications` с типом `NEW_REQUEST` для кураторов и администраторов (и `EVENT_CURATOR`, если указан `eventId`).

#### Остальные эндпоинты основного жизненного цикла заявок

| Метод и путь | Доступ | Запрос / Параметры | Логика, переходы статусов и уведомления |
| --- | --- | --- | --- |
| `GET /requests` | Все роли | Query: `mine` (`true`/`false`), `status`, `taskTypeId`, `eventId`, `needsReturnVerification` (`true`/`false`), `hasPendingExtension` (`true`/`false`), `modelId`, `dateFrom`, `dateTo` | `STUDENT` видит только `mine=true`. `EVENT_CURATOR` — только свои и заявки по своему `event_id`. `CURATOR` и `ADMIN` — все. При фильтрации `status=PENDING` поддерживается сортировка по `booking_settings.task_type_priority_order` (`EXHIBITION > DEFENSE > TEST`) и дате создания. Флаг `needsReturnVerification=true` возвращает заявки с `status = 'RETURNED' AND received_by_user_id IS NULL`. |
| `GET /requests/{id}` | Инициатор, `CURATOR`, `ADMIN`, профильный `EVENT_CURATOR` | — | Возвращает `RequestDetailDto` (включая `statusHistory`). Раскрывает `assignedUnits` с `storageLocation.boxNumber` только начиная со статуса `APPROVED`. |
| `GET /requests/{id}/history` | Инициатор, `CURATOR`, `ADMIN`, профильный `EVENT_CURATOR` | — | Возвращает полную хронологическую историю смены статусов заявки (`List<RequestStatusHistoryDto>`). |
| `POST /requests/{id}/approve` | `ADMIN`, `CURATOR`, профильный `EVENT_CURATOR` | Опционально: `{ "unitAssignments": [{ "requestItemId": 201, "unitIds": [31] }] }` | Перевод `PENDING` → `APPROVED`. Если `unitAssignments` не передан, сервер сам подбирает свободные экземпляры (предпочитая `AUDITORIUM` перед `ADMIN_HOME`). Проверки: количество `unitIds` совпадает с `quantity`; все экземпляры свободны на `[startDate, endDate]`; если среди выбранных экземпляров есть `owner_info = 'PERSONAL_ADMIN'`, доступ разрешён только `ADMIN` (иначе `409 Conflict`). Побочные эффекты в транзакции: записывает `request_item_units`, заполняет `reviewed_by_user_id` и `reviewed_at`. Автоматически переводит в `REJECTED` (с `rejection_reason = "Оборудование зарезервировано по другой заявке"`) только те `PENDING`-заявки на пересекающиеся даты, для которых после резерва не остаётся достаточного количества свободных экземпляров. Отправляет `REQUEST_APPROVED` победителю и `REQUEST_REJECTED` отклонённым студентам. |
| `POST /requests/{id}/reject` | `ADMIN`, `CURATOR`, профильный `EVENT_CURATOR` | `{ "rejectionReason": "string (обязательно, непустое)" }` | Перевод `PENDING` → `REJECTED`. Записывает `rejection_reason`, `reviewed_by_user_id`, `reviewed_at`. Отправляет уведомление `REQUEST_REJECTED`. |
| `POST /requests/{id}/pickup` | Инициатор заявки (также `CURATOR`, `ADMIN`, профильный `EVENT_CURATOR`) | — | Перевод `APPROVED` → `ISSUED`. Доступно в день начала брони (`CURRENT_DATE >= DATE(start_date)`). Записывает `actual_issued_at = NOW()`, `issued_by_user_id = currentUserId`. |
| `POST /requests/{id}/return` | Инициатор заявки | `{ "hasIssues": false, "issues": [{ "unitId": 31, "issueType": "DAMAGE", "description": "Треснул корпус", "photoUrls": ["..."] }] }` | Доступно в статусах `ISSUED` и `OVERDUE`. Записывает `actual_returned_at = NOW()`. Если `hasIssues = false`: ставит `status = 'RETURNED'`, `received_by_user_id = NULL` (заявка попадает в очередь на физический осмотр). Если `hasIssues = true`: массив `issues` обязателен (минимум 1 запись с валидным `unitId` из заявки и непустым `description`), создаются строки в `return_issues` (`reported_by_user_id = currentUserId`), заявка переводится в финальный статус `DISPUTE`. |
| `POST /requests/{id}/verify-return` | `ADMIN`, `CURATOR`, профильный `EVENT_CURATOR` | `{ "isComplete": true, "issues": [{ "unitId": 31, "issueType": "MISSING_PART", "description": "Нет пульта", "photoUrls": [] }] }` | Физическая проверка коробки. Доступно при `status = 'RETURNED'` и `received_by_user_id IS NULL`. Проставляет `received_by_user_id = currentUserId`. Если `isComplete = true`: заявка остаётся в финальном статусе `RETURNED` и уходит из очереди проверки. Если `isComplete = false`: массив `issues` обязателен (минимум 1 запись с валидным `unitId` из заявки и непустым `description`, как в `/return`), создаются записи в `return_issues`, заявка переводится в финальный статус `DISPUTE`. Автоматические штрафы и автоблокировка в каталоге не выполняются — списание или ремонт оформляются отдельно через `PUT /equipment-units/{id}`. |

### 3.6. Альтернативные потоки: отмена, продления и инциденты

| Метод и путь | Доступ | Запрос / Параметры | Логика, переходы статусов и уведомления |
| --- | --- | --- | --- |
| `POST /requests/{id}/cancel` | Инициатор, `CURATOR`, `ADMIN`, профильный `EVENT_CURATOR` | — | Поток А1. Доступно только в статусах `PENDING` и `APPROVED` (в остальных статусах, включая `ISSUED`, — `409 Conflict`). Переводит в `CANCELLED`. При отмене из `APPROVED` удаляет/освобождает резерв экземпляров (`request_item_units`), делая их снова доступными на эти даты. |
| `POST /requests/{id}/extensions` | Инициатор заявки | `{ "newEndDate": "2026-12-07T18:00:00Z", "reason": "Не успели закончить замеры" }` | Поток А2 (запрос продления). Проверяет `booking_settings.allow_student_extensions = true`, статус заявки `ISSUED` или `OVERDUE`, `newEndDate > request.endDate` и `newEndDate > NOW()`, отсутствие активного продления (`has_pending_extension = false`) и соблюдение максимального срока бронирования (`newEndDate - startDate`). Для доверенного студента (`is_trusted = TRUE`): если все назначенные `unit_id` свободны на интервал `(old_end_date, new_end_date]`, нет конкурирующих `PENDING`-заявок и среди назначенных экземпляров нет `owner_info = 'PERSONAL_ADMIN'`, продление сразу сохраняется в `request_extensions` со статусом `APPROVED`, `requests.end_date` обновляется на `newEndDate`, а статус `OVERDUE` снимается обратно в `ISSUED`. В остальных случаях: создаётся запись в `request_extensions` со статусом `PENDING` (`old_end_date = request.end_date`), а у заявки ставится `has_pending_extension = TRUE`. |
| `POST /requests/{id}/extensions/{extensionId}/approve` | `ADMIN`, `CURATOR`, профильный `EVENT_CURATOR` | — | Проверяет, что `extension.status == 'PENDING'`, заявка находится в статусе `ISSUED` или `OVERDUE` и все назначенные экземпляры свободны на `(old_end_date, new_end_date]`. Если среди назначенных экземпляров есть `owner_info = 'PERSONAL_ADMIN'`, доступ разрешён только `ADMIN` (иначе `409 Conflict`, как в `/approve`). В одной транзакции: переводит `request_extensions.status` в `APPROVED` (фиксируя `reviewed_by_user_id`, `reviewed_at`), обновляет `requests.end_date = new_end_date`, сбрасывает `requests.has_pending_extension = FALSE`, и если заявка была в `OVERDUE` — возвращает её в `ISSUED`. Создаёт уведомление `EXTENSION_DECISION`. |
| `POST /requests/{id}/extensions/{extensionId}/reject` | `ADMIN`, `CURATOR`, профильный `EVENT_CURATOR` | `{ "rejectionReason": "string (обязательно)" }` | Переводит `request_extensions.status` в `REJECTED`, сохраняет `rejection_reason`, `reviewed_by_user_id`, `reviewed_at`, сбрасывает `requests.has_pending_extension = FALSE`. Прежний `requests.end_date` сохраняется. Создаёт уведомление `EXTENSION_DECISION`. |
| `PATCH /requests/{id}/issues/{issueId}` | `ADMIN` | `{ "isResolved": true, "resolutionNotes": "Студент возместил кабель" }` | Поток А5 (учёт урегулирования). Позволяет администратору зафиксировать итог личного урегулирования инцидента в `return_issues`. Выполняет автоматический переход статуса заявки: если все инциденты по заявке закрыты (`isResolved = true`), `DISPUTE` → `RETURNED`; при повторном открытии инцидента (`isResolved = false`) `RETURNED` → `DISPUTE`. Переход фиксируется в `statusHistory`. |

### 3.7. Загрузка и выдача фотографий

| Метод и путь | Доступ | Запрос / Параметры | Логика |
| --- | --- | --- | --- |
| `POST /files/photos` | Все роли | `multipart/form-data`, часть `file` | Проверяет тип изображения по magic bytes (JPEG, PNG, WebP), размер файла (`PHOTO_STORAGE_MAX_FILE_SIZE_BYTES`, по умолчанию 5 МБ), сохраняет под сгенерированным именем и возвращает `201 Created` с `{ "filename", "url", "contentType", "sizeBytes" }`. |
| `GET /files/photos/{filename}` | Публичный | Path: `filename` | Проверяет имя файла от path traversal и возвращает бинарное содержимое изображения с `Content-Type`, `Content-Disposition: inline` и `Cache-Control: public, max-age=31536000, immutable`. |

### 3.8. Web-уведомления и real-time SSE

| Метод и путь | Доступ | Запрос / Параметры | Логика |
| --- | --- | --- | --- |
| `GET /notifications` | Все роли | Query: `unreadOnly` (`true`/`false`), `page`, `size` | Возвращает список уведомлений текущего пользователя из `notifications` (`id`, `requestId`, `notificationType`, `title`, `message`, `isRead`, `readAt`, `createdAt`), отсортированный по `created_at DESC` (использует индекс `idx_notifications_user_unread`). |
| `PATCH /notifications/{id}/read` | Владелец уведомления | — | Проставляет `is_read = TRUE` и `read_at = NOW()` (удовлетворяет `CHECK`-ограничению `is_read = TRUE => read_at IS NOT NULL`). |
| `POST /notifications/read-all` | Все роли | — | Массово отмечает все непрочитанные уведомления текущего пользователя прочитанными с фиксацией `read_at = NOW()`. |
| `POST /notifications/stream-ticket` | Все роли | — | Выпускает короткоживущий **одноразовый** тикет (`201 Created`, `{ "ticket", "expiresAt" }`, по умолчанию TTL 30 с) для подключения к SSE. Тикет хранится на сервере только в виде SHA-256 хэша (сырой тикет не логируется). |
| `GET /notifications/stream` | По одноразовому тикету | Query: `ticket` | Открывает поток `text/event-stream` (**JWT в URL не передаётся и не принимается**). Тикет атомарно удаляется при первом использовании; невалидный/истёкший тикет — `401 Unauthorized`, неактивный пользователь — `403 Forbidden`. При подключении приходит событие `connected`, далее — события `notification` (`id`, `data: NotificationDto`) после коммита транзакции. Число одновременных SSE-подключений на пользователя ограничено (`SSE_MAX_CONNECTIONS_PER_USER`, по умолчанию `5`; при превышении старое соединение закрывается). |

## 4. Фоновые системные задачи (планировщик)

Реализация сценария требует трёх фоновых джобов, работающих поверх таблиц `requests` и `notifications` (с дублированием отправки на Email):

1. Напоминания о возврате: проверяет заявки в статусе `ISSUED`, до `end_date` которых осталось ≤ 24 часов и ≤ 2 часов. Создаёт web-уведомление с типом `RETURN_REMINDER` и отправляет письмо студенту (с дедупликацией, чтобы не отправлять повторно).
2. Фиксация просрочки (поток А4): находит заявки со `status = 'ISSUED'` и `end_date < NOW()`. Переводит их в статус `OVERDUE`, создаёт уведомления `OVERDUE_ALERT` студенту и кураторам (плюс Email).
3. Автоматическое истечение заявок (поток А3):
   - заявки в статусе `PENDING`, у которых `start_date <= NOW()` (куратор не успел рассмотреть);
   - заявки в статусе `APPROVED`, у которых `end_date <= NOW()` (студент не забрал технику за весь период бронирования — резерв в `request_item_units` освобождается).

   Статус перехода: `EXPIRED` (после добавления этого значения в `CHECK`-ограничение `requests.status` в БД; до обновления миграции — временный fallback на `CANCELLED`, альтернатива — `REJECTED` с системным `rejection_reason`, см. Расхождение №1).

## 5. Сводка стандартных кодов ошибок

- `400 Bad Request` — нарушение формата входных данных (пустой `rejectionReason`, `endDate <= startDate`, пустой `blockReason` при блокировке, неверный `value_type` настройки).
- `401 Unauthorized` — отсутствует или истёк `accessToken`.
- `403 Forbidden` — недостаточно прав роли (`CURATOR` пытается редактировать каталог, `EVENT_CURATOR` обращается к чужому мероприятию, `users.is_active = FALSE`).
- `404 Not Found` — сущность не найдена.
- `409 Conflict` — конфликт состояния или бизнес-блокировка (попытка отменить уже выданную заявку или иная операция в недопустимом для неё статусе, нехватка свободных экземпляров при `/approve` или `/extensions/approve`, попытка куратора одобрить заявку или продление с `PERSONAL_ADMIN`, повторное продление при `has_pending_extension = true`, дубликат email при создании пользователя).
- `422 Unprocessable Entity` — нарушение бизнес-правил при создании заявки (позиция `EXTERNAL`, заблокированная модель или `quantity` больше числа подходящих экземпляров, превышен `max_booking_days`, не соблюдён минимальный срок подачи в часах или в днях на оформление пропуска (`university_pass_max_days`), недопустимый `taskTypeId` для модели).
