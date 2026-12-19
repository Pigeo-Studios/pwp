# Правила PWP: Интерфейс

Экраны, UI-кит, HUD, цвета, иконки, клавиши, текст игроку.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Только `GuiGraphics` и UI-кит `com.pwp.coreclient.ui` (`UIButton`, `UICard`, `UIScrollArea`, `AdminForm`, …) + лейаут `ui/layout` (`Rect`, `Flow`, `Grid`, `TextFit`). Цвета/отступы — `PWPTheme` (warfare — `WTheme` поверх). Публичный API кита меняется только добавлением.
- **Новый экран игрока или админа — карточка в «Меню PWP»** (`PwpHub.register`, lang `pwp_core.hub.<id>.title/.desc`; core — `CoreHubEntries`, warfare — `WarfareHubEntries`). Не новая кнопка паузы, не предмет, не команда (команда — только фолбэк).
  Вид плитки — `PwpHub.tile(id)`: размер (`HubBento`, pwp-logic), обложка `Cover` (core — `HubCovers`, warfare —
  `WarfareHubTiles`), «живая строка» состояния, вес большой плитки «сейчас» (`hero`), место на «Главной» (`home()`).
- Статус человека (в лобби / в бою / не в сети — формой) и счётчик «новое» — только `UIStatus`.
- Строка игрока в списках «Сообщества» — только `UIPlayerRow` (ник не режется ради тега, роли, «где»).
- Звук интерфейса — только `UISound` (`click/back/open`, наведение — `UISound.hoverEdge` в `render` кликабельного
  виджета; звуки — `tools/generate_ui_sounds.py`, мягкие и глухие); ванильный `UI_BUTTON_CLICK` в экранах PWP не играть.
- HUD — только зоны `Hud.zones()`/`HudZones` (перекрытий нет по построению, тест на разрешения); гейт `WHud.hudVisible()`.
  Ванильный чат рисуется на z+50: `Hud.onChatPost` сбрасывает глубину, HUD PWP — поверх чата (рисовать после `CHAT_PANEL`);
  низ чата — над HP/БК (`HudZones.chatBottom`).
- Строку чата собирает клиент (`ClientChat.format`) и кладёт в ванильный `ChatComponent`; аватарка — глиф шрифта
  `pwp_core_client:avatar` (`AvatarGlyphs`, файл шрифта — `tools/generate_avatar_font.py`, тест сверяет со списками
  нашивок и ролей); вне чата — `AvatarIcon.draw`. Плашка канала и Tab в строке ввода — `ChatInputHooks`; канал и
  история — `ClientChat` (общие с чатом меню K). Вид HUD-чата — «лента» (`ChatPanel`, pwp-logic; решение 13.12): подложка
  строк — одна панель тона темы со скруглёнными углами, тише в закрытом чате (`ChatComponentStyleMixin` → `ChatLook`);
  над панелью — «T — чат» (закрыт) или подпись цветов каналов (открыт); канал — полоса 3 px = метка строки
  `ClientChat.tag` (упоминание — акцентом), в строке HUD «[КАНАЛ]» нет (`format(…, false)`), в истории K/деплоя — есть;
  строка ввода — шириной с чат (`ChatScreenStyleMixin`, `ChatInputHooks.inputRight`). Фикстуры: `core.chat.lines`,
  `core.chat.input`, `core.profile`.
- Подсказка-текст в HUD — `WHud.hintPlate` (перенос строк), не `stackPlate` с `null`-значением (режет троеточием).
  Отказ `PlayerFeedback` (экшенбар → `FeedbackMessageBlock`) переносится в ширину низа-центра, /title ужимает `TitleFit`.
  Табло (тильда «`», Ё; Tab — боковая карта) — колонки только через `ScoreboardLayout` (pwp-logic, тест на окнах и GUI 2/3/4); про врага `ScoreboardData`
  шлёт только ник и пинг (ни очков, ни тикетов). Тикеты врага клиенту не уходят вообще (`TeamVisibility.tickets`
  → `HIDDEN_TICKETS`, на экране — `ticketsText`); сменилась команда/наблюдение — досылает `PacketHandler.viewersChanged`. Плашки в технике — `ClientVehicleSeats.vehicleStack()` (справа снизу HUD SBW). Номер отряда игроку — `SquadUIHelper.displayNumber`, не `squad.id`.
- Имя карты и режима игроку — `MatchNames` (warfare-клиент: `gui.pwpwarfare.map.name.<id>`, `pwp_core.mode.<id>`), не id.
- Цвета смысла (свои/враг/отряд/команда, BLUE/RED, успех/опасность) — только `TeamPalette` (pwp-logic, тест
  различимости в симуляции дальтонизма) → `TeamColors` → поля `PWPTheme`/`HudTheme`/`WTheme` (не `final`, их присваивает
  `applyPalette`/`refreshPalette`); своих литералов команды не зашивать. Форма «враг — ромб, свой — круг» — только
  `TeamColors.drawShape`; значки карты перекрашивает `MapIconRecolor` по картам ролей генератора — новый значок `_g/_r/_y`
  получает их сам. Режимы и проверка — `docs/COLORBLIND.md`.
- Подписи на картах — через `map/LabelPlacer` (`reset` → `block` иконок → `place`), а не голым `drawString`.
- Экраны с `EditBox`: Esc обрабатывать до делегирования в поле. Экраны в превью (`/pwpui`, `-Dpwp.uitest=true`) не шлют пакетов — сеть через слой «источник данных».
- Экран с возвратом — `UINav.Child`; Esc и кнопка ведут к родителю (`UINav.back`), подпись — `UINav.backLabel`; запрос
  данных — один раз, не в каждом `init()` (сетки — `CardGridScreen.onShown`: открытие и возврат, не ресайз).
  Редактор кита (серверное меню) — `KitEditorScreen.returnTo(список)` перед пакетом открытия.
- Снимки «до/после» всей галереи — `UiGalleryShooter` (`-Dpwp.uitest.shoot=all|<префиксы>`, `-Dpwp.uitest.shoot.combos=ru_ru:3,en_us:3`,
  `-Dpwp.uitest.shoot.dir`, `-Dpwp.uitest.shoot.quit`; кадры в `screenshots/<dir>/<язык>/`), разбор — `docs/UI_AUDIT.md`. В JvmArgs Prism значение — в кавычках
  (иначе Prism режет по запятым).
- Текст игроку — только ключи lang (`en_us`/`ru_ru`/`uk_ua`), аргументы `%s`, цвет `withStyle`, §-коды запрещены. Новый ключ — сразу во все три языка (`tools/pwp_doctor.py` проверяет).
- Иконки — процедурные силуэты, ячейка 32 px на прежний экранный размер: UI-кит `tools/generate_ui_textures.py`
  (порядок = `UIIcon`), warfare `tools/generate_warfare_ui_textures.py` (= `WarfareIcon`), роли `tools/generate_kit_icons.py`
  (белые, без рамок, символ во всю ячейку; командир — звезда, группа — ряд сетки ролей; оружие и техника — силуэты меток карты `tools/icon_src` через `mask_shape`, свои угловатые фигуры не рисовать); новая иконка — в конец списка, у разных предметов разные силуэты.
  Значки карты, компаса и меток (`textures/gui/map_icons`, техника видом сверху, `_g/_r/_y` — сторона) — только
  `tools/generate_map_icons.py` (`--prune` убирает файлы не от генератора); «до/после» — `tools/icon_contact_sheet.py`.
  Форму значка можно взять из листа генератора картинок: `tools/slice_icon_sheet.py` режет его в маску
  `tools/icon_src/<функция фигуры>.pgm`, цвет и ободок кладёт генератор (промпты и формат — `docs/ui-mocks/icons/regen/PROMPTS.md`).
  Все маски значков карты теперь из листов ChatGPT (`docs/ui-mocks/icons/regen/out/05,06`); роли китов без маски (командиры, медик,
  штурмовик, граната, снайпер, разведчик, механик, ПВО, none) — `tools/icon_src/kits/*.png` из листа `out/02` (`tools/slice_kit_sheet.py`).
- Клавиши — `KeyMapping` (переназначаемые); важная клавиша — в `assets/pwp_core_client/controls/whitelist.json`.
- Клавиша по умолчанию — одно действие. Делить можно, только если условие в коде разводит контексты: J — меню техники
  (в машине или глядя на неё, `VehicleRadialScreen.onKey`), иначе в лобби — меню лобби (`LobbyHud`); левый Ctrl — бег,
  при прицеливании — «Фокус». Свой `KeyConflictContext` красную подсветку не снимает (Forge 47.3.0 `KeyMapping.same`
  при разных контекстах сравнивает клавишу). Нампад 0–9 — прямая рация, левый Alt — только свободный обзор (сбрасывает
  чужие привязки своей клавиши). Голос: V — микрофон SVC «рядом» (`key.push_to_talk`; `key.voice_chat` — это меню SVC,
  оно на «.»), B/G/нампад — рации, на этих клавишах больше ничего; инвентарь — U (E — наклон). Сменил клавишу по
  умолчанию — новая версия `KeyDefaultsMigration` (иначе у установленных клиентов останется старая из options.txt).
  Шаг проверяй на копии `Pwpfiles/options.txt`: она старая (меню SVC на нампаде 4, KeybindAtlas на нампаде 1), и
  миграция у новых игроков начинает с неё. Пересечения клавиш у сборки — сгруппировать `key_*` из `options.txt`
  тестового клиента по клавише.
- Клавиша в подсказке — только `KeyNames.of(KeyMapping)` (латиница по коду GLFW, мышь — ЛКМ/ПКМ), не `getTranslatedKeyMessage`.
- Точка мира на экране — `ScreenProjection` с FOV кадра `RenderedFov.get()`, не `options.fov()`.
- Рисуешь в мире поверх всего (`RenderLevelStageEvent`) — как `WorldMarkersHud`: PoseStack камеры снять в `AFTER_WEATHER`,
  рисовать в `AFTER_LEVEL` с единичной глобальной modelview. В `AFTER_LEVEL` Forge 47.x отдаёт PoseStack проекции, не камеры;
  в `AFTER_WEATHER` поворот камеры уже и в modelview (дважды), а при «Фантастической» графике это слой погоды — без глубины уходит под блоки.
- Уведомления игроку — одна система `UIToast` (на экранах — справа сверху, в HUD — ярус ленты `HudZones.feed()`); сервер → клиент — `PacketNotification` (ключ lang). Своих тостов/лент не заводить.
- Размер экранов PWP отдельно от GUI Minecraft — `ScreenScale` (настройка `core.screen_scale`); экраны — классы
  `com.pwp.*`/`com.pigeostudios.*`. Масштаб окна меняет только `Init.Pre` показанного экрана (`== mc.screen`): моды
  инициализируют скрытые экраны (ReplayMod — jGui-обёртку каждого экрана), и чужой init сбивал масштаб открытому PWP.
