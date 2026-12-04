# Метки и области карты — промпты для ChatGPT

Зачем: аудит 03.12 (метки в мире и на карте, зоны артналёта, кольца ФОБа, ралли). ChatGPT рисует два вида картинок:

1. **Листы значков** — только формы. Цвет стороны, тёмный ободок и сглаживание накладывает наш генератор, поэтому
   на готовых значках нет ни JPEG-шума, ни мыла, ни «почти чёрного». Нарезка — `tools/slice_icon_sheet.py`.
2. **Макеты карты** — картинки на выбор владельцу (как должны выглядеть зоны, кольца, ралли, цвета приказов).
   В игру они не идут: выбранный вариант я рисую кодом.

Референсы — папка `ref/`:

| Файл | Что это | Когда прикладывать |
|---|---|---|
| `sheet_format_example.png` | пример **формата** листа: белый фон, чёрный корпус, красные светлые детали, сетка 4×4 | к каждому листу значков |
| `now_orders_world.png` | нынешние приказы и пинги в мире на 6 фонах (справа — дальтонизм) | к листу A и к макетам |
| `now_map_icons_1.png`, `now_map_icons_2.png` | нынешние значки карты, слева в каждой ячейке — экранный размер | к листам B, C |

Картинки Squad (`docs/ui-reference/squad-frames/`) ChatGPT **не давать**: свои силуэты, чужую графику не берём.

---

## Как отдать лист значков

1. Новый чат ChatGPT, приложить `sheet_format_example.png` и нужный `now_*.png`.
2. Вставить **общий блок** и под ним блок листа (A, B, C или D).
3. Если на картинке есть подписи, тени, градиент, серый цвет или значки съехали с сетки, ответить: «Redo. Same
   icons, but strictly follow the format rules: pure #000000 / #FFFFFF / #FF0000 only, no text, one icon centered
   in each cell». Хорошо выходит со 2–3 попытки.
4. Сохранить PNG как `docs/ui-mocks/markers/in/sheet_<буква>.png` и сказать мне, я нарежу.

### Общий блок (вставлять первым)

```
I need a sheet of flat game map icons. The attached "sheet_format_example.png" shows the FORMAT only, not the
designs. The other attached image shows our current icons: keep their meaning, make them more distinct.

FORMAT RULES (strict, the sheet is sliced by a script):
- Canvas exactly 1024x1024 px, pure white background #FFFFFF.
- Invisible 4x4 grid of 256x256 cells. Exactly one icon per cell, in reading order (left to right, top to
  bottom). Unused cells stay completely empty.
- Each icon is centered in its cell, fits inside a 190x190 box, at least 30 px from every cell edge.
  Nothing crosses into a neighbour cell. No grid lines, no frames, no labels, no numbers, no letters.
- Only three colors, flat fills, no gradients, no shadows, no outlines, no glow, no texture, no 3D:
    #000000 black = the icon body (the script recolors it with the team color),
    #FF0000 red   = light details ON the body (they become white),
    #FFFFFF white holes fully enclosed by black = dark details (they become near-black).
- Shapes must stay readable at 12x12 px on screen: chunky silhouettes, no stroke thinner than 1/10 of the icon,
  no tiny details, no parts that only touch at a corner. Think of a 16x16 pixel grid.
- Every icon must be recognizable by its outline alone; icons in one sheet must not look alike.
- Military, clean, modern pictogram style. Original designs, no copying of any existing game's icons.
```

### Лист A — приказы, пинги, запросы, направления (11 значков)

Имена для нарезки: `o_move,o_attack,o_defend,o_build,o_eye,o_art_request,o_supply_request,s_arrow,s_pointer,s_flag,s_rally`

```
Sheet A: squad orders and pings shown on a tactical map and floating in the 3D world. Viewed from far away,
they must be told apart by outline alone. 11 icons in this order:
1. MOVE order: map pin / waypoint. Round head with a dark hole, sharp tip down.
2. ATTACK order: crosshair, but SOLID: a thick ring with four short thick ticks; the inside of the ring is an
   enclosed white hole with a solid black center dot (no see-through gaps that reach the outside).
3. DEFEND order: heater shield, a red vertical stripe on the left half.
4. BUILD order: hammer at 45 degrees, thick handle, block-shaped head.
5. PING "look here": eye shape, enclosed dark pupil, small red glint.
6. ARTILLERY REQUEST: thick ring with four ticks outside, a red 8-point burst star in the middle.
7. SUPPLY REQUEST: crate (rounded square) with an exclamation mark as an enclosed white hole.
8. ENEMY DIRECTION: thick arrow pointing up, wide head, short wide shaft.
9. PLAYER POSITION: navigation chevron pointing up (arrowhead with a notch at the back) - must look clearly
   different from icon 8 (no shaft, sharper, narrower).
10. CAPTURE / PICKUP: rectangular flag on a pole, flag waving to the right.
11. RALLY POINT: triangular pennant on a short pole standing in the middle of a thick ring lying on the ground -
   must look clearly different from icon 10 (pennant is a triangle, ring at the base).
```

### Лист B — техника, вид сверху носом вверх (12 значков)

Имена: `v_light,v_transport,v_logistic,v_apc,v_ifv,v_tracked,v_tank,v_aa,v_motorbike,v_heli_transport,v_heli_attack,v_drone`

```
Sheet B: military vehicles seen strictly FROM ABOVE, nose pointing UP. Body black, turrets/guns/rotors red.
Tracks are enclosed white stripes or separate black bands at both sides. Each class needs its own OUTLINE
(length, width, nose shape, wheels or tracks), not just a different inner symbol. 12 icons in this order:
1. LIGHT VEHICLE (jeep/MRAP): short, wide, four wheel bumps sticking out, red windshield bar.
2. TRANSPORT TRUCK: long and narrow, separate small cab at the front, empty cargo bed with two red benches.
3. LOGISTICS TRUCK: same length as 2 but the cargo bed is fully covered by one big red crate with a cross;
   make the cab a different shape from 2 so they differ in outline too.
4. WHEELED APC: long hull with a wedge nose, three wheel bumps per side, small red turret.
5. IFV: tracks at both sides, hull, medium round red turret with a short gun.
6. TRACKED TRANSPORT (no turret): tracks, long flat hull, two red hatches, small machine gun.
7. MAIN BATTLE TANK: wide tracks, big round red turret, LONG red gun far past the nose.
8. ANTI-AIR: tracks, red turret with two parallel guns and a radar dish at the back.
9. MOTORBIKE: very narrow body, red handlebar across.
10. TRANSPORT HELICOPTER: fat fuselage, tail boom, red two-blade rotor as a long X; one big main rotor disc
    shape, rear tail rotor.
11. ATTACK HELICOPTER: thin fuselage, stub wings with weapon pods, red rotor; clearly slimmer than 10 and with
    visible wings.
12. DRONE (quadcopter): X frame, four round rotors, red center.
```

### Лист C — пехота, расчёты, постройки (12 значков)

Имена: `m_infantry,m_mg,m_marksman,m_lat,m_hat,m_hmg,m_mortar,m_mine,s_fob,s_hab,s_ammo,s_repair`

```
Sheet C: enemy-spotted markers and structures. Weapons are seen from the SIDE, muzzle to the LEFT. 12 icons:
1. INFANTRY: soldier bust, helmet and shoulders, red visor bar.
2. MACHINE GUN: light MG on a bipod, box magazine.
3. MARKSMAN: long rifle with a big red scope.
4. LIGHT ANTI-TANK: short straight launcher tube, flip-up sight, grip.
5. HEAVY ANTI-TANK: RPG-style launcher at a diagonal with a large red warhead - must differ from 4 by outline.
6. HEAVY MACHINE GUN: big gun on a tall tripod.
7. MORTAR: tube at 45 degrees on a base plate, bipod.
8. MINE: low dome on the ground seen from the side, red fuse on top.
9. FOB (forward base): field radio box with a tall antenna and two red signal waves.
10. HAB (spawn shelter): sandbag dome with a dark doorway.
11. AMMO: ammo crate with three red cartridges standing in it.
12. REPAIR: thick wrench, diagonal.
```

### Лист D — символы плашек спавнов (4 значка)

Имена: `sym_fob,sym_rally,sym_main,sym_station`

Плашка (цветной квадрат) — наша, ChatGPT рисует только символ.

```
Sheet D: white symbols that sit on small colored square badges of spawn points. Draw only the symbol in
black (no badge, no red needed). 4 icons in the first row:
1. FOB: tent with a radio mast.
2. RALLY: triangular pennant on a pole.
3. MAIN BASE: castle tower with battlements and a gate.
4. VEHICLE STATION: wrench over a small wheel.
```

---

## Макеты карты (на выбор владельцу)

Приложить `now_orders_world.png` и `now_map_icons_1.png`. Формат — 1536×1024, вид сверху на блочную местность
(трава, песок, дорога, домики, лес) как карта в Minecraft-игре. Это эскиз решения, а не готовый ассет. Каждый вариант —
отдельным запросом: общий блок макета плюс блок варианта.

### Общий блок макета

```
Make a UI mockup, 1536x1024: a top-down tactical map of a blocky voxel world (grass, sand, a road, small
houses, a forest, a river), flat colors, seen straight from above, like the in-game map of a military
team-shooter. Draw on top of it the map overlays described below, at realistic in-game size (icons about
36-45 px on this canvas, thin crisp lines, small clean labels). Our team is BLUE, the enemy is RED. No
watermark, no window frame, no extra UI except what is described. The attached images show our current
icons - keep that pictogram style.

Always draw:
- a capture point with a small flag badge and a progress ring, labeled "Мост";
- our FOB: a blue square badge with a white tent+mast symbol, with its build radius (50 m) and its
  "no other FOB" radius (150 m) as two circles;
- two rally points of our team: one is OURS (squad 1), one belongs to squad 3; each has a small squad number;
- squad orders: a MOVE pin and an ATTACK crosshair from our squad leader, a MOVE pin from fireteam Bravo and a
  DEFEND shield from fireteam Charlie, each with a distance label like "240 м";
- our own artillery strike in progress (a circle about 60 m wide) with a phase and a timer label
  "Залп 2/3 · 0:12";
- our position as a navigation chevron.
```

### Вариант A — «цвет = чей приказ»

```
Variant A. Colors:
- Squad leader orders: yellow #F2D24E. Fireteam Bravo: pink #FF7AB6. Fireteam Charlie: teal #5FD3C4.
  The order TYPE is shown only by the shape (pin, crosshair, shield, hammer).
- Our artillery zone: orange #FFAA33, 2 px solid outline plus light diagonal hatching inside (20% opacity),
  label on a dark rounded plate just above the circle.
- FOB circles: 50 m - dashed white line; 150 m - thin blue line at 50% opacity. Small "50 м" / "150 м" tags
  where the circles cross the right edge of the badge row.
- Rally points: our squad's rally is bright with a ring; the other squad's rally is dimmed with its number
  "3" in a small dark circle at the badge corner.
```

### Вариант B — «цвет = тип приказа, звено — буквой»

```
Variant B. Colors:
- Order type by color AND shape: move - yellow #F2D24E, attack - red-orange #FF6B3D, defend - sky blue
  #6EC6FF, build - tan #D9A066. Fireteam orders get a small dark badge with the letter "B" or "C" at the
  bottom-right corner of the icon.
- Our artillery zone: orange #FFAA33 circle filled at 15% with a thicker inner edge (3 px), phase label
  centered inside the circle on a dark plate.
- FOB circles: both as soft filled discs (50 m - 12% white, 150 m - 6% blue), no lines.
- Rally points: all team rallies the same size, each with its squad number in a dark circle; ours has a thin
  yellow outline.
```

### Вариант C — «минимум цвета, максимум контраста»

```
Variant C. Colors:
- All orders white with a thick dark outline; squad leader orders are big, fireteam orders are 75% size with
  a small colored tab under them (Bravo pink #FF7AB6, Charlie teal #5FD3C4).
- Our artillery zone: dashed orange #FFAA33 circle 2 px, every few seconds a pulse ring; label as a small
  dark tag with a cannon pictogram at the circle's top edge.
- FOB circles: only the 150 m ring, dotted blue; the 50 m build radius is shown as a soft white glow around
  the badge.
- Rally points: only our squad's rally has full color; other squads' rallies are small grey badges with
  numbers.
```

---

## Что дальше (делаю я)

1. Нарезка: `py -3 tools/slice_icon_sheet.py docs/ui-mocks/markers/in/sheet_a.png --grid 4x4 --names <имена листа>
   --preview build/slice_a.png` → маски `tools/icon_src/<имя>.pgm`. Проверяю превью; кривой значок — лист заново
   или маска не берётся (тогда остаётся процедурный).
2. `py -3 tools/generate_map_icons.py` берёт маску вместо процедурной формы, если она есть (`shape_icon`), цвет и
   ободок — свои. `py -3 tools/icon_contact_sheet.py --src <снимок> --compare` — «до/после».
3. Макеты карты — владелец выбирает A/B/C (или смесь), я рисую выбранное кодом и снимаю в галерее `/pwpui`.

---

## Итог нарезки (03.12)

ChatGPT сетку 4×4 не держит: значки всех листов вперемешку и в свободной раскладке. Поэтому нарезка умеет `--auto`
(значки ищутся по пятнам, `--index` рисует номера, `--pick имя=номер`, `имя=номер+N` — утолщить на N px маски).
Листы — `in/sheet_1..4.png`, маски — `tools/icon_src/` (34 шт.), «до/после» — `compare_v2.png`.

Взято всё, что ChatGPT нарисовал под наши значки. Тонкие формы утолщены: оружие +7, миномёт +5, вышка ФОБа +4,
ЛПТ +4, винты вертолётов +3, дрон и запрос арты +2.

Недостающие (тяжёлый ПТ, мина, ремонт, плашки «ралли» и «станция») — лист E ниже, тоже нарезан.

Цвета — вариант A (решение владельца 03.12): цвет — чей приказ (лидер #F2D24E, Bravo #FF7AB6, Charlie #A68CFF —
сиреневый вместо бирюзового: при дейтеранопии бирюзовый сливался с розовым в серый), тип — форма; ободок приказов
толще (`ORDER_RIM`). Зона арты — оранжевая со штриховкой и подписью фазы (`ArtilleryPlan.phase`), чужие ралли
приглушены. Лист E нарезан (`in/sheet_5.png`). Приказы в мире — `orders_world_v2.png`.

### Лист E — недостающие (5 значков)

Имена: `m_hat,m_mine,s_repair,sym_rally,sym_station`

```
Sheet E: 5 more icons in exactly the same format (black body, red light details, white enclosed holes),
first row of the 4x4 grid, then the first cell of the second row:
1. HEAVY ANTI-TANK: shoulder-fired launcher at a 30 degree diagonal, thick tube, big pointed red warhead at the
   front end, grip and sight under the tube. Chunky, no thin parts.
2. ANTI-TANK MINE: flat wide disc seen from the side, slightly domed top, short red fuse knob in the middle.
3. REPAIR: thick open-end wrench at 45 degrees.
4. RALLY (badge symbol, black only): triangular pennant on a short pole.
5. VEHICLE STATION (badge symbol, black only): wrench crossing a small wheel.
```
