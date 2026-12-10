# БК техники: патроны коробкой

SBW считает 1 предмет = 1 патрон, поэтому стопки `rifle_ammo`/`heavy_ammo` (64 в слоте) не вмещали ленты машин.
Патроны по типу лежат в `superbwarfare:ammo_box` — одна коробка (`Count = 1`) на машину, запас в NBT.

## Правило
- Один тип патронов — одна коробка в первом слоте этого типа; если типов два, ключи в одной коробке.
- Ключи NBT (int): `HandgunAmmo`, `RifleAmmo`, `ShotgunAmmo`, `SniperAmmo`, `HeavyAmmo`. Сейчас в пулах только Rifle и Heavy.
- Запас: `HeavyAmmo = max(2 x старая сумма, 1000)`, `RifleAmmo = max(2 x старая сумма, 2000)`, прочие — 2 x сумма
  (старая сумма — сумма `Count` прежних стопок).
- Снаряды, ракеты, батареи, маркеры — как раньше, стопками.
- Пополнение на станции техники: `VehicleRearm` (pwp-logic) считает шаг ~1 % запаса, применяет
  `VehicleStationBlockEntity`; у коробки запас — число патронов в NBT, а не число предметов.
- Источник — `content/factions/<ф>/vehicles.toml`, после правки `py -3 tools/pwp_content.py build`.

## Что изменено
| фракция | машина | тип | было | стало |
|---|---|---|---|---|
| germany | mrap | RifleAmmo | 600 | 2000 |
| germany | ifv | RifleAmmo | 600 | 2000 |
| germany | ifv_marder | RifleAmmo | 600 | 2000 |
| germany | tank | RifleAmmo | 600 | 2000 |
| germany | tank_2a4 | RifleAmmo | 600 | 2000 |
| germany | mrap_m2 | HeavyAmmo | 600 | 1200 |
| germany | supply_mg3 | RifleAmmo | 600 | 2000 |
| germany | ifv_puma_spike | RifleAmmo | 600 | 2000 |
| insurgency | mrap | HeavyAmmo | 300 | 1000 |
| insurgency | apc | HeavyAmmo | 300 | 1000 |
| insurgency | apc | RifleAmmo | 600 | 2000 |
| insurgency | ifv | RifleAmmo | 600 | 2000 |
| insurgency | ifv_technical | RifleAmmo | 600 | 2000 |
| insurgency | tank | RifleAmmo | 600 | 2000 |
| insurgency | tank | HeavyAmmo | 450 | 1000 |
| militia | mrap | HeavyAmmo | 300 | 1000 |
| militia | apc | HeavyAmmo | 300 | 1000 |
| militia | apc | RifleAmmo | 600 | 2000 |
| militia | ifv | RifleAmmo | 600 | 2000 |
| militia | ifv_technical | RifleAmmo | 600 | 2000 |
| militia | tank | RifleAmmo | 600 | 2000 |
| militia | tank | HeavyAmmo | 450 | 1000 |
| militia | apc_btr80 | HeavyAmmo | 450 | 1000 |
| militia | apc_btr80 | RifleAmmo | 600 | 2000 |
| militia | tank_t72b | HeavyAmmo | 450 | 1000 |
| militia | tank_t72b | RifleAmmo | 600 | 2000 |
| nato | mrap | RifleAmmo | 600 | 2000 |
| nato | apc | HeavyAmmo | 600 | 1200 |
| nato | ifv | RifleAmmo | 600 | 2000 |
| nato | ifv_marder | RifleAmmo | 600 | 2000 |
| nato | tank | RifleAmmo | 600 | 2000 |
| nato | tank_2a7 | RifleAmmo | 600 | 2000 |
| nato | mrap_m2 | HeavyAmmo | 600 | 1200 |
| nato | ifv_puma_spike | RifleAmmo | 600 | 2000 |
| pmc | mrap | HeavyAmmo | 600 | 1200 |
| pmc | apc | RifleAmmo | 600 | 2000 |
| pmc | ifv | RifleAmmo | 600 | 2000 |
| pmc | tank | RifleAmmo | 600 | 2000 |
| pmc | heli_attack | RifleAmmo | 600 | 2000 |
| pmc | mrap_caiman_up | HeavyAmmo | 600 | 1200 |
| pmc | mrap_rg33 | HeavyAmmo | 600 | 1200 |
| pmc | heli_attack_lbh | RifleAmmo | 600 | 2000 |
| russia | mrap | HeavyAmmo | 600 | 1200 |
| russia | apc | RifleAmmo | 600 | 2000 |
| russia | ifv | RifleAmmo | 600 | 2000 |
| russia | ifv_bmp3 | RifleAmmo | 600 | 2000 |
| russia | tank | RifleAmmo | 600 | 2000 |
| russia | tank | HeavyAmmo | 450 | 1000 |
| russia | tank_t90 | RifleAmmo | 600 | 2000 |
| russia | tank_t90 | HeavyAmmo | 600 | 1200 |
| russia | apc_typhoon | RifleAmmo | 600 | 2000 |
| russia | ifv_bmp2m | RifleAmmo | 600 | 2000 |
| russia | tank_b3m | HeavyAmmo | 450 | 1000 |
| russia | tank_b3m | RifleAmmo | 600 | 2000 |
| russia | heli_transport_mg | RifleAmmo | 600 | 2000 |
| ukraine | mrap | HeavyAmmo | 600 | 1200 |
| ukraine | apc | RifleAmmo | 600 | 2000 |
| ukraine | apc_btr82 | RifleAmmo | 600 | 2000 |
| ukraine | ifv | RifleAmmo | 600 | 2000 |
| ukraine | ifv_bradley | RifleAmmo | 600 | 2000 |
| ukraine | tank | RifleAmmo | 600 | 2000 |
| ukraine | tank | HeavyAmmo | 450 | 1000 |
| ukraine | tank_leopard | RifleAmmo | 600 | 2000 |
| ukraine | tank_abrams | HeavyAmmo | 600 | 1200 |
| ukraine | tank_abrams | RifleAmmo | 600 | 2000 |
| ukraine | aa | HeavyAmmo | 600 | 1200 |
| ukraine | mrap_kozak5 | RifleAmmo | 600 | 2000 |
| ukraine | mrap_novator | HeavyAmmo | 600 | 1200 |
| ukraine | ifv_bmp2 | RifleAmmo | 600 | 2000 |
| ukraine | apc_m113 | HeavyAmmo | 450 | 1000 |
| ukraine | heli_transport_mg | RifleAmmo | 600 | 2000 |
| usa | mrap | HeavyAmmo | 600 | 1200 |
| usa | apc | HeavyAmmo | 600 | 1200 |
| usa | ifv | RifleAmmo | 600 | 2000 |
| usa | tank | HeavyAmmo | 600 | 1200 |
| usa | tank | RifleAmmo | 600 | 2000 |
| usa | aa | HeavyAmmo | 600 | 1200 |
| usa | heli_attack_lb | RifleAmmo | 600 | 2000 |
| usa | apc_m113 | HeavyAmmo | 450 | 1000 |
| usa | tank_tusk | HeavyAmmo | 450 | 1000 |
| usa | tank_tusk | RifleAmmo | 600 | 2000 |
| usa | heli_transport_mg | RifleAmmo | 600 | 2000 |
| usa | heli_attack_lbh | RifleAmmo | 600 | 2000 |
