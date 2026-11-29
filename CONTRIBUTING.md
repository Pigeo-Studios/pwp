# Как внести вклад в PWP

Коротко. Подробные правила кода — [`AGENTS.md`](AGENTS.md), план — [`docs/ROADMAP.md`](docs/ROADMAP.md),
сверка с Squad — [`docs/SQUAD_PARITY.md`](docs/SQUAD_PARITY.md).

## Ветки

- Рабочая ветка — **`rewrite/unified`**. Новая работа — своя ветка от неё (`feat/…`, `fix/…`), PR — обратно в неё.
- `main` — снимок прошлой версии, в неё сливает только владелец.
- Слитая ветка удаляется; если её нужно сохранить — тег `archive/<ветка>`.

## Перед PR

```powershell
gradlew spotlessApply
gradlew build
py -3 tools/pwp_doctor.py
```

- JDK 17: `-Dorg.gradle.java.home=<путь к JDK 17>`. Чужие моды для компиляции берутся из `../Pwpfiles` (или `PWPFILES_DIR`).
- Быстро гонять только логику: `gradlew :pwp-logic:test` (~3 с).
- Новая логика с правилами — в `pwp-logic` (без Minecraft) и с тестом.
- Текст игроку — ключи lang сразу в трёх языках: `en_us`, `ru_ru`, `uk_ua`.
- Киты, техника, дивизии — правка в `content/` → `py -3 tools/pwp_content.py build`; `maps/` руками не трогать.
- Сеть: новый пакет — в конец канала, ломает старый клиент — поднять `PROTOCOL_VERSION`.

## Коммиты

По-русски, в стиле `тип(область): что сделано — зачем` (`feat`, `fix`, `docs`, `refactor`, `test`). Один коммит — один
законченный шаг. Секреты (`core-service/config.json`, ключи, `bots/config.py`) не коммитить никогда.

## Проверка в игре

Локальный стенд одной командой: `tools\pwp-local.ps1 -Build -Start` (MariaDB → core-service → лобби → матч), клиент —
инстанс Prism `tools\pwp-prism.ps1 -Build` (появится «PWP-dev», «Играть» идёт на стенд). Что
проверено — отметить `[x]` в [`docs/TEST_CHECKLIST.md`](docs/TEST_CHECKLIST.md).
