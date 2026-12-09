# mapgen — генератор карт PWP по темам

Python (numpy, Pillow), детерминирован по seed. Карта = модуль `mapgen/maps/<id>.py` (тема, точки, линии, дороги, постройки).

    py -3 tools/mapgen/gen.py zarechye                 # мир + map_config + PNG + lang
    py -3 tools/mapgen/gen.py zarechye --plan-only     # только план, превью и файлы репо (~10 с)
    py -3 -m unittest discover -s tools/mapgen/tests   # проверки без игры (~1 мин)

Мир пишется в `%USERPROFILE%\pwp-local\mapgen-out\<id>\` (region + level-заготовка), в репо — `maps/<id>/map_config.json`,
`textures/gui/maps/<id>.png`, ключ `gui.pwpwarfare.map.name.<id>` в трёх языках.

- Рельеф: шум + гребневой шум (холмистость), гряды `ridge`, балки `ravine`, долина реки, пруды; базы ровные.
- Дороги: профиль сглажен, уклон ограничен, мосты (арочный / ферменный / взорванный), брод.
- Дома (`houses.py`) с интерьером, мебелью Doomsday Decoration, лестницами; усадьбы (`yards.py`) с двором и хозпостройками;
  особые здания (`buildings.py`): школа, церковь, элеватор, завод, стройка с краном, вышка и т. д.
- Каждая постройка проверяется BFS шагами игрока (`walk.py`): в каждую комнату можно зайти и выйти.
- Точки — сетью как в Squad: `POINTS` в 5 слоях по 3; RAAS берёт по одной из слоя (`RaasChain`, паттерн `raas`),
  AAS/«Вторжение» — одну из линий `LANES` (свободные паттерны, лобби выбирает случайно, слой может закрепить).
  Мало укрытий на точке — `cover_point` дописывает сараи, гаражи, руины.
