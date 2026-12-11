# Листы форм значков — промпты для ChatGPT (11.12)

Продолжение `docs/ui-mocks/markers/PROMPTS.md` (там уже нарезаны листы 1–5 и 34 маски). Здесь — листы, которых не
хватает или которые стоит перерисовать по правилам `docs/ui-reference/ICON_RULES.md`. ChatGPT рисует **только форму**:
цвет стороны, ободок и сглаживание накладывает генератор, поэтому значки не «мылятся» и не шумят.

Имена ячеек — это имена масок `tools/icon_src/<имя>.pgm`. Взяты из генераторов: метки и техника — `SETS` в
`tools/generate_map_icons.py`; роли — `KITS` в `tools/generate_kit_icons.py`; способности и постройки — `ICONS` в
`tools/generate_warfare_ui_textures.py` (раскладка = `WarfareIcon`).

## Какие листы нужны (по порядку важности)

| # | Лист | Ячеек | Зачем | Что делает код после нарезки |
|---|---|---|---|---|
| 1 | **K** — роли китов | 11 | у 11 из 19 ролей силуэт нарисован кодом из примитивов (медик, штурмовик, граната, снайпер, разведчик, механик, ПВО, 3 командира): мелкие, путаются в 10 px | строка `mask("k_<роль>")` вместо процедурной функции в `generate_kit_icons.py` (правка кода — моя, после нарезки) |
| 2 | **A** — способности и постройки радиалки | 8 | артналёт, штурмовик, РЭБ, мини-РЭБ, бункер, бойница, колючка, АГС — сейчас процедурные | `mask_shape("a_<имя>", values=(1,3))` в `generate_warfare_ui_textures.py` |
| 3 | **M** — пехота, расчёты, постройки | 12 | нет маски `m_atgm` (ПТРК на метке карты рисуется кодом); остальное — перерисовать «толще» | уже читаются генератором (`SETS`) |
| 4 | **V** — техника сверху | 12 | необязательно: все 12 масок есть; перерисовка, если в 10 px пары путаются | уже читаются |
| 5 | **O** — приказы и пинги | 11 | маски есть (лист 1/2); перерисовка только по итогам кадров | уже читаются |

Если делать один лист — **K**, затем **A**, а из M достаточно одного значка `m_atgm`.

## Общие правила

1. Новый чат, приложить `docs/ui-mocks/markers/ref/sheet_format_example.png` (формат, не дизайн) и, для M/V/O,
   `now_map_icons_1.png` / `now_map_icons_2.png`. Картинки Squad не прикладывать.
2. Вставить **общий блок** (ниже), под ним блок нужного листа.
3. Если на картинке подписи, тени, градиенты, серый, значки съехали или нарисовано меньше значков — ответить: «Redo.
   Same icons, strictly follow the format rules: pure #000000 / #FFFFFF / #FF0000 only, no text, one icon per cell,
   icons far apart». Обычно выходит со 2–3 попытки.
4. Сохранить PNG как `docs/ui-mocks/icons/in/sheet_<K|A|M|V|O>.png`.

### Общий блок (вставлять первым)

```
I need a sheet of flat pictogram icons for a military team shooter HUD. The attached "sheet_format_example.png"
shows the FORMAT only, not the designs.

FORMAT RULES (strict, the sheet is cut by a script):
- Canvas exactly 1536x1536 px, pure white background #FFFFFF.
- An invisible 4x4 grid of 384x384 cells. Exactly one icon per cell, in reading order (left to right, top to
  bottom). Unused cells stay completely empty.
- Each icon is centered in its cell and fits inside a 260x260 box: at least 60 px of empty white from every cell
  edge, so neighbours are far apart. No grid lines, frames, labels, numbers, letters, captions or watermark.
- Colors, flat fills only: #000000 black = the icon body; #FF0000 red = light details lying ON the body (the
  script turns them white); #FFFFFF white holes completely enclosed by black = dark details. No gradients, no
  shadows, no glow, no outline around the icon, no texture, no 3D, no anti-aliased grey edges if you can avoid it.
- Style: one uniform stroke/part thickness across the whole sheet (about 1/8 of the icon size, never thinner than
  1/10), slightly rounded corners everywhere, no hairlines, no parts that touch only at a corner, gaps between
  separate parts at least as wide as the thickness. Chunky silhouette first, detail second: every icon must be
  recognizable by its OUTLINE alone and still readable when shrunk to 12x12 px.
- Icons of one sheet must not look alike. Original designs, do not copy any existing game's icons.
```

---

## Лист K — роли китов (11 ячеек, белый символ во всю ячейку)

Имена: `k_officer,k_mechanic_officer,k_pilot_officer,k_medic,k_assault,k_grenadier,k_sniper,k_scout,k_mechanic,k_anti_air,k_lmg`

Роли рисуются **одним цветом** (без красного): дырки — белые замкнутые, всё остальное чёрное. Символ занимает почти всю
ячейку, как значки ролей Squad (рамок нет).

```
Sheet K: class icons of soldier roles. BLACK only plus enclosed white holes (no red on this sheet). The symbol
fills the box, no frame, no badge. 11 icons in reading order, cell 12 stays empty:
1. SQUAD COMMANDER: bold five-point star, slightly rounded tips.
2. VEHICLE-CREW COMMANDER: a steering wheel (rim, hub, three spokes) with a small star in the upper right corner,
   separated from the wheel by a white gap.
3. PILOT COMMANDER: a helicopter seen from above (fat body, tail boom, X rotor) with a small star in the upper
   right corner, separated by a white gap.
4. MEDIC: a thick plus-shaped cross with rounded ends, nothing else.
5. ASSAULT: two stacked upward chevrons (forward arrows) with a clear gap between them.
6. GRENADIER: a hand grenade: ribbed body, fuse top, side lever and pull ring.
7. SNIPER: a rifle scope reticle: thick ring with four thick ticks and a solid center dot, NOT see-through to the
   outside.
8. SCOUT: binoculars: two tubes with eyepieces and objective lenses (white holes), a thick bridge between them.
9. VEHICLE MECHANIC: a thick open-end wrench at 45 degrees with a small gear tooth on the head.
10. ANTI-AIR: a missile pointing straight up with two fins and an exhaust trail, a short distance above the
    ground line.
11. LIGHT MACHINE GUN: a belt-fed machine gun seen from the side, muzzle to the LEFT, with bipod and a box
    magazine, thick barrel.
```

## Лист A — способности и постройки радиалки (8 ячеек, белый символ)

Имена: `a_artillery,a_cas,a_reb,a_reb_mini,a_bunker,a_embrasure,a_wire,a_ags`

```
Sheet A: icons for command abilities and buildings in a radial menu. BLACK body, white enclosed holes, red only
for the single marked detail. 8 icons in reading order, cells 9-16 stay empty:
1. ARTILLERY STRIKE: a shell falling nose-down with a short motion tail, and a starburst explosion under it
   (burst in red).
2. CLOSE AIR SUPPORT: a jet aircraft seen from above, swept wings, two small wing pods, nose up.
3. ELECTRONIC WARFARE JAMMER: a chunky box with a lightning bolt hole, a tall mast with two crossbars and two
   thick signal arcs on each side (arcs in red).
4. SMALL JAMMER: like 3 but a small cube with ONE short antenna and one arc each side - must differ from 3 by
   outline (much smaller, one antenna).
5. BUNKER: a low sandbag dome with a narrow horizontal firing slit as an enclosed white hole.
6. EMBRASURE: a battlement wall segment with a plus-shaped cross slit cut through it.
7. BARBED WIRE: a thick coil spiral seen from the side, 3 loops, with two thick posts.
8. AUTOMATIC GRENADE LAUNCHER: short wide barrel to the LEFT, round drum with a belt, tripod.
```

## Лист M — пехота, расчёты, постройки (12 ячеек)

Имена: `m_infantry,m_mg,m_marksman,m_lat,m_hat,m_hmg,m_atgm,m_mortar,m_mine,s_fob,s_hab,s_ammo`

```
Sheet M: enemy-spotted markers and structures. Weapons are seen from the SIDE, muzzle to the LEFT, and must be
thick enough to read at 12 px (barrels at least 1/8 of the icon). 12 icons:
1. INFANTRY: soldier bust, helmet and shoulders, one red visor bar.
2. MACHINE GUN: light MG on a bipod, box magazine.
3. MARKSMAN: long rifle with a big red scope.
4. LIGHT ANTI-TANK: short straight launcher tube, flip-up sight, grip.
5. HEAVY ANTI-TANK: RPG-style launcher at a diagonal with a large red warhead - clearly different outline from 4.
6. HEAVY MACHINE GUN: big gun on a tall tripod.
7. ANTI-TANK MISSILE LAUNCHER (ATGM): thick launch tube on a tripod with a bulky guidance unit on top and a red
   missile tip in the front.
8. MORTAR: tube at 45 degrees on a base plate, bipod.
9. MINE: low dome seen from the side, red fuse knob on top.
10. FOB: field radio box with a tall antenna and two red signal arcs.
11. HAB (spawn shelter): sandbag dome with a dark doorway.
12. AMMO: crate with three red cartridges standing in it.
```

## Лист V — техника сверху, носом вверх (12 ячеек)

Имена: `v_light,v_transport,v_logistic,v_apc,v_ifv,v_tracked,v_tank,v_aa,v_motorbike,v_heli_transport,v_heli_attack,v_drone`

```
Sheet V: military vehicles seen strictly FROM ABOVE, nose pointing UP. Body black, turrets/guns/rotors red.
Tracks are separate black bands at both sides with a thin white gap to the hull. Each class needs its OWN OUTLINE
(length, width, nose shape, wheel bumps or tracks), not just a different inner symbol. 12 icons:
1. LIGHT VEHICLE (jeep/MRAP): short and wide, four wheel bumps, red windshield bar.
2. TRANSPORT TRUCK: long and narrow, separate small cab, empty bed with two red benches.
3. LOGISTICS TRUCK: same length as 2, bed covered by one big red crate with a cross, different cab shape.
4. WHEELED APC: long hull with a wedge nose, three wheel bumps per side, small red turret.
5. IFV: tracks, hull, medium round red turret with a short gun.
6. TRACKED TRANSPORT (no turret): tracks, long flat hull, two red hatches, small machine gun.
7. MAIN BATTLE TANK: wide tracks, big round red turret, LONG red gun far past the nose.
8. ANTI-AIR: tracks, red turret with two parallel guns and a radar dish at the back.
9. MOTORBIKE: very narrow body, red handlebar across.
10. TRANSPORT HELICOPTER: fat fuselage, tail boom, red two-blade rotor as a long X, small tail rotor.
11. ATTACK HELICOPTER: thin fuselage, stub wings with weapon pods, red rotor; slimmer than 10.
12. DRONE (quadcopter): X frame, four round rotors, red center.
```

## Лист O — приказы, пинги, направления (11 ячеек)

Имена: `o_move,o_attack,o_defend,o_build,o_eye,o_art_request,o_supply_request,s_arrow,s_pointer,s_flag,s_rally`

```
Sheet O: squad orders and pings shown on a tactical map and in the 3D world; told apart by outline alone. 11 icons:
1. MOVE: map pin, round head with a dark hole, sharp tip down.
2. ATTACK: SOLID crosshair: thick ring with four short thick ticks, enclosed white inside, solid center dot.
3. DEFEND: heater shield with a red vertical stripe on the left half.
4. BUILD: hammer at 45 degrees, thick handle, block head.
5. LOOK HERE: eye, enclosed dark pupil, small red glint.
6. ARTILLERY REQUEST: thick ring with four ticks outside, red 8-point burst in the middle.
7. SUPPLY REQUEST: rounded-square crate with an exclamation mark as an enclosed white hole.
8. ENEMY DIRECTION: thick arrow pointing up, wide head, short wide shaft.
9. PLAYER POSITION: navigation chevron pointing up, notch at the back, no shaft - differs from 8.
10. CAPTURE/PICKUP: rectangular flag on a pole, waving right.
11. RALLY: triangular pennant on a short pole inside a thick ring lying on the ground - differs from 10.
```

---

## Как нарезать (делаю я или владелец)

Папка для листов: `docs/ui-mocks/icons/in/` (создать). Windows PowerShell, из корня репозитория.

**Лист держит сетку** (значки по клеткам 4×4, пустые ячейки — `-` в списке имён):

```
py -3 tools/slice_icon_sheet.py docs/ui-mocks/icons/in/sheet_K.png --grid 4x4 --names k_officer,k_mechanic_officer,k_pilot_officer,k_medic,k_assault,k_grenadier,k_sniper,k_scout,k_mechanic,k_anti_air,k_lmg --preview build/slice_k.png
```

**Сетку не держит** (ChatGPT часто так, см. «Итог нарезки» в markers/PROMPTS.md) — сначала номера, потом выбор:

```
py -3 tools/slice_icon_sheet.py docs/ui-mocks/icons/in/sheet_K.png --auto --index build/idx_k.png
py -3 tools/slice_icon_sheet.py docs/ui-mocks/icons/in/sheet_K.png --auto --pick k_officer=0,k_medic=3,... --preview build/slice_k.png
```

Тонкое (стволы, мачты, колючка) утолщить: `--pick a_wire=6+4` (номер+N px маски 256).
Предупреждение «фигура касается края ячейки» — лист съехал, переделать. Пустая ячейка — значок не нарисован.

После нарезки: маски в `tools/icon_src/`; **подключение листов K и A требует правки генераторов**
(`mask("k_…")` / `mask_shape("a_…")`) — это отдельный шаг кода, не нарезки. M, V, O подхватываются сразу:
`py -3 tools/generate_map_icons.py`, затем `py -3 tools/icon_contact_sheet.py --compare` — «до/после» на 32, 16, 10 px.
Кривой значок — лист заново; не взялся — остаётся процедурный.

## Не проверено

Промпты не прогонялись в ChatGPT; сколько попыток нужно и держит ли он сетку 1536×1536 — неизвестно (по опыту листов 1–4
не держит, поэтому дан путь `--auto`). Подключение масок K и A в генераторах не сделано и не проверено на 10 px.
