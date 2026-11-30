# PWP Core Service

HTTP API (Javalin) + MySQL/MariaDB: игроки, экономика, матчи, киты, техника, дивизии, карты, косметика, модерация,
новости, античит, сайт. Java 17, свой Gradle-проект. Правила кода — [`AGENTS.md`](../AGENTS.md), «Core-service».

## Сборка и запуск
```powershell
cd core-service; .\gradlew.bat test shadowJar
```
```powershell
java -jar build\libs\core-service-1.0.0.jar config.json
```

Нужна база `pwp_core`; таблицы сервис создаёт сам (`DatabaseManager`), SQL для ручных миграций — `sql/`.
`config.json` — секреты (пароль БД, API-ключи): не публиковать. Полный локальный стенд — `tools\pwp-local.ps1`,
развёртка на VPS — [`docs/VPS_DEPLOY.md`](../docs/VPS_DEPLOY.md).

## Где что (`src/main/java/com/pwp/core`)
| Папка | Что |
|---|---|
| `api/` | контроллеры REST |
| `auth/` | ключи и сессии, `AccessPolicy`, IP клиента |
| `db/` | пул соединений и репозитории |
| `backup/`, `metrics/` | ночной дамп БД, метрики |
| `model/` | классы данных |

Сайт и веб-модерация — `src/main/resources/site/`.
