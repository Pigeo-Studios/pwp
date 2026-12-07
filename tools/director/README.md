# Съёмка «Режиссёра» без рук

Кадры для трейлера и соцсетей на ботах: колонны, штурм, взрывы. Устройство «Режиссёра» — `docs/BOT_DIRECTOR.md`,
формат сценария — шапка `pwp-game/.../client/director/DirectorAutoTest.java`.

## Одной командой

Prism закрыть, затем:

```powershell
powershell -ExecutionPolicy Bypass -File tools\director\shoot.ps1 -Scene assault_rain
```

Скрипт сам поднимает стенд (если не запущен), запускает клиент со сценарием, ждёт `quit`, закрывает Prism и
возвращает `JvmArgs` инстанса. Кадры и `contact_sheet.png` — в
`%APPDATA%\PrismLauncher\instances\1.20.1\minecraft\screenshots\director_<сцена>_<время>\`.

- `-NewStand` — пересоздать стенд: чистая карта (воронки прошлых дублей стенд не чинит), свежие jar из `build\libs`.
- `-StopServer` — остановить стенд после съёмки.

## Сценарии (`scenes/`)

| Сцена | Что снимает |
|---|---|
| `assault_day` | штурм деревни днём: синие бегут к домам, камера низко за спинами, артналёт + подрывы |
| `assault_rain` | то же под дождём |
| `column_sunset` | колонна BMP-2/LAV-25 на закате, камера за машиной, артналёт по дороге |

Новый сценарий — копия похожего: места на takmachka (`tp`, `spreadplayers`), время/погода — `send env <day|sunset|dawn>
<clear|rain|thunder> true true`, взрывы — `send strike true <с>` (через N с после «Мотор!») или `summon minecraft:tnt`,
серия кадров — `burst <имя> <кадров> <каждые N тиков>`.

## Части

- `stand.ps1` — отдельный матч-сервер `%USERPROFILE%\pwp-director-stand\match`: порт 25590, RCON 25591, 30 мест,
  роль `match` (папка не `match_*` — без неё сервер встал бы лобби, где боты не думают). Общий стенд не трогает.
- `rcon.py` — консоль стенда: `py -3 tools\director\rcon.py "list" "pwpbot add 4 red"`.
- `sheet.py` — лист-обзор папки кадров (из сотни — 12 равномерно).
