# pwp-pip — журнал форка PiP-прицелов TaCZ

Оригинал: «TaCZ Enhanced PiP Scopes» 0.1.0 (автор shumoi), github `shumai0919/TaCZ-PiP-Scope-mod`, тег `v0.1.0`
(коммит `4b68228`). Разрешение на использование в PWP получено владельцем 07.12.2026, упоминание не требуется.

## Как устроено (оригинал)
- Мир рисуется второй раз (`ScopeFramebufferPrototype`: `levelRenderer.renderLevel` в свой `RenderTarget`, камера та же,
  проекция суженная), картинка кладётся в маску окуляра (`ScopeLensComposite`), сетка — поверх.
- Зум всего экрана TaCZ гасит `CameraSetupEventMixin` (отмена `applyScopeMagnification`).
- Embeddium: `EmbeddiumWorldRendererMixin` отменяет `SodiumWorldRenderer.setupTerrain` во втором проходе —
  видимые чанки основного кадра. Oculus, Distant Horizons, GpuShift — свои миксины (`@Pseudo`, необязательные).
- Миксины `remap = false` с mcp- и SRG-именем цели, рефмапа нет (исключение в `tools/check_reobf.py`).
- Настройки — `config/tacz_pip_scope-client.toml` (`enableLensComposite`, `enableWorldFovPrototype`, разрешение, FPS).

## Правки PWP (TaCZ 1.1.8 → 1.2.0-hotfix)
1. `BedrockAttachmentModelMixin`: `renderOcularAndDivision` и `renderTempPart` получили `MultiBufferSource`.
2. `BedrockGunModelMixin`: `disableItemEntityStencilTest` теперь только в `render(..., r, g, b, a, MultiBufferSource)`.
3. `BedrockModelProfileMixin`: отрисовка — перегрузка с `MultiBufferSource`, `OculusCompat.endBatch(MultiBufferSource)`.
4. Тепловизор и ПНВ TaCZ 1.2.0 (`ScopeLensConfig.vision_mode` ≠ NORMAL) — целиком родной рендер и зум TaCZ
   (`OpticalModel.taczpip$nativeLens`, `OpticsPolicy.useNativeLens`): PiP их не подменяет.
5. `mods.toml`: только клиент (`displayTest = IGNORE_ALL_VERSION`), TaCZ ≥ 1.2.0, Forge 47 (стенд 47.3/47.4).
6. Сборка — модуль репо (`build.gradle` по образцу `pwp-fpv`, TaCZ через `fg.deobf` из Pwpfiles), spotless.
7. Оптика от бедра (`HipLens`, `hipLens`/`hipOpening`/`hipMaxFps`): второй проход идёт и без прицеливания, картинка
   сдвинута так, что под перекрестием — центр линзы (центр линзы — с прошлого кадра), зрачок — доля `hipOpening`
   линзы (по умолчанию 95 % — почти вся линза, решение владельца 07.12; меньше — «туннель» выходного зрачка). Зрачок шейдер считает от центра экрана со сдвигом `EyeBoxState.shiftX/Y` (px) — у туннеля сдвиг = центр
   линзы, иначе линза чёрная. Тело ствола внутри линзы — только в ADS (`aimingProgress() > .95`).
8. Частота линзы по умолчанию — каждый кадр (`pipMaxFps = 0`; было 30 — рвано). Настройки игроку — вкладка «Графика»
   настроек интерфейса PWP (`PipScopeSettings` в pwp-game пишет этот конфиг через `ConfigTracker`).
9. Линза от бедра дешевле (17.12.2026): `hipMaxFps` по умолчанию 30 (PWP при «как игра» пишет 30, явный предел — как
   есть), во втором проходе от бедра нет частиц и блоков-сущностей (`hipParticles`/`hipBlockEntities` = false,
   `ScopeFramebufferPrototype.skipParticles/skipBlockEntities`). Прицеливание не тронуто (каждый кадр, всё рисуется).
   `ModList.isLoaded` (embeddium/rubidium/acceleratedrendering/oculus/DH) — один раз, не каждый кадр.
10. Сетка = точка попадания (18.12.2026): сдвиг картинки к центру линзы (`HipLens.offset`) — и в ADS, не только от
   бедра. У оригинала в ADS увеличение шло вокруг центра экрана; при приседе и лёжа ганпак наклоняет ствол («slide»,
   TaCZ Tweaks), окуляр уходит из центра, и сетка показывала ниже точки, куда TaCZ пускает пулю (по взгляду).
11. Линза без отставания на кадр (18.12.2026): мир рисуется до рук по центру линзы прошлого кадра, при наложении
   шейдер `scope_image` досдвигает все выборки картинки на `ImageShift` = центр, под который рисовали
   (`HipLens.offset`), минус центр линзы этого кадра (`HipLens.imageShift`); первый кадр ADS тоже верный. Защита
   луча прицеливания от искажений (`aimGuard`) — вокруг центра линзы, не экрана. В GLSL — только ASCII.

## Обновил TaCZ — сверь
`BedrockAttachmentModel.renderOcularAndDivision/renderTempPart`, `BedrockGunModel.render` (вызов
`RenderHelper.disableItemEntityStencilTest`), `BedrockModel.render` (вызов `OculusCompat.endBatch`),
`CameraSetupEvent.applyScopeMagnification/applyGunModelFovModifying`,
`FirstPersonRenderGunEvent.applyFirstPersonPositioningTransform`, поля `ocularNodePaths/isScopeOcular/divisionNodePaths/scopeLens`.
Сверка — `javap -p -c` по прод-jar TaCZ.

## Проверка
- `gradlew :pwp-pip:build` + `py -3 tools/check_reobf.py`.
- Стенд: `tools\pwp-prism.ps1 -Build`, ствол с оптикой (4×/8×), ADS: внутри линзы — увеличение, вокруг — обычный FOV.
- Замер: клиент с `-Dtaczpip.profile=true` — раз в 10 с в лог `[PiP CPU metrics]` (кадр с PiP / без, второй проход)
  и `[PiP GPU metrics]` (у оригинала был выключен константой).
