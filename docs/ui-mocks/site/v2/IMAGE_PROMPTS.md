# Картинки сайта — задания для ChatGPT

Как делать:
1. Новый чат ChatGPT. К **каждому** сообщению прикрепить `docs/ui-mocks/site/v2/gen/hero_gen.jpg` — это образец стиля (главная картинка, уже сделана).
2. Вставить задание (блок кода — одна строка, копируется целиком).
3. Скачать картинку и сохранить в `docs/ui-mocks/site/v2/out/` под именем из заголовка.

Если вышло с текстом, буквами или «плоско, как скриншот» — ответить: `Redo it: no text or letters anywhere, keep the cinematic lighting and depth, keep everything made of blocks.`

## Пачкой — все 8 одним сообщением

Прикрепить `gen/hero_gen.jpg` и вставить. ChatGPT будет выдавать картинки по одной; если остановится — написать `Continue with the next image.`
```
Attached is the key art you made for my game's website. Make 8 new images for the site, ONE AFTER ANOTHER, each as a separate image, in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, small flag patch on the shoulder, realistic weapons and vehicles, volumetric light, dust, shallow depth of field. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. Rules for all 8: no text, no letters, no logos, no UI, no watermark. 1) Format 4:4.6, bottom third darker: two infantrymen between ruined block houses, a rifleman aiming and a medic with a red-cross bag kneeling by a wounded soldier, overcast late afternoon, smoke. 2) Format 4:4.6, bottom third darker: a blocky main battle tank and an 8-wheeled APC rolling through a muddy field toward the camera at dusk, headlights on, dirt flying, a transport helicopter low behind them. 3) Format 4:4.6, bottom third darker: five blocky soldiers around their squad leader pointing at a paper map on an ammo crate, next to a sandbag forward base with a tall radio mast, evening light. 4) Format 16:9: a military base at dawn, soldiers loading crates into a supply truck, vehicles lined up, floodlights still on, mist. 5) Format 16:9: a huge battle seen from a hill, dozens of soldiers advancing across a field toward a block village, tracer fire, smoke screens, two armored vehicles, warm sunset. 6) Format 16:9: an epic landscape of a deep steep ravine through rolling hills, a small block village with a church on its edge, a river below, autumn forest, a dirt road with a lone armored vehicle, golden morning light. 7) Format 21:9, dark, low contrast and calm with no bright spot in the middle (text will sit on it): a quiet night camp behind the front, soldiers resting around a small fire near a parked APC, tents, sandbags, starry sky. 8) Format 21:9, calm darker center (headline and button go there): a line of soldiers seen from behind walking toward a smoking horizon at sunrise, one turning back as if inviting the viewer to join.
```
Готовые сохранять по номеру: 1 `tile_infantry.png`, 2 `tile_vehicles.png`, 3 `tile_squad.png`, 4 `news_beta.png`, 5 `news_event.png`, 6 `news_map.png`, 7 `bg_community.png`, 8 `cta.png`.

## 1 — плитка «Пехота» → `tile_infantry.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, small flag patch on the shoulder, realistic weapons, volumetric light, dust, shallow depth of field. Format: nearly square, slightly taller than wide (4:4.6). Scene: close shot of two infantrymen moving between ruined block-built houses, a rifleman aiming and a medic with a red-cross bag kneeling beside a wounded soldier, overcast late afternoon, smoke drifting. Keep the bottom third darker for a caption. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 2 — плитка «Техника» → `tile_vehicles.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, realistic military vehicles, volumetric light, dust, shallow depth of field. Format: nearly square, slightly taller than wide (4:4.6). Scene: a blocky main battle tank and an 8-wheeled APC rolling through a muddy field toward the camera at dusk, headlights on, dirt flying from the tracks, a transport helicopter low in the sky behind them, burning wreck far away. Keep the bottom third darker for a caption. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 3 — плитка «Отряд» → `tile_squad.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, volumetric light, shallow depth of field. Format: nearly square, slightly taller than wide (4:4.6). Scene: a squad of five blocky soldiers gathered around their squad leader who points at a paper map on an ammo crate, next to a sandbag forward base with a tall radio mast, evening light, calm before the attack. Keep the bottom third darker for a caption. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 4 — обложка новости «Готовимся к бете» → `news_beta.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, volumetric light, shallow depth of field. Format: wide 16:9. Scene: a military base at dawn, blocky soldiers loading crates into a supply truck, vehicles lined up, floodlights still on, mist over the ground, a sense of getting ready for something big. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 5 — обложка новости «Бой 50 на 50» → `news_event.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, realistic weapons and vehicles, volumetric light, shallow depth of field. Format: wide 16:9. Scene: a huge battle seen from a hill, dozens of blocky soldiers advancing across a field toward a block-built village, tracer fire, smoke screens, two armored vehicles, warm sunset light. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 6 — обложка новости «Новая карта Крутой Яр» → `news_map.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, volumetric light, atmospheric haze. Format: wide 16:9. Scene: an epic landscape of a deep steep ravine cutting through rolling hills, a small block-built village with a church on the edge of the ravine, a river at the bottom, autumn forest, a dirt road with a lone armored vehicle, golden morning light, no people in focus. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 7 — фон «Сообщества» → `bg_community.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads, volumetric light. Format: very wide 21:9. Scene: a quiet night camp behind the front line, blocky soldiers resting around a small fire near a parked APC, tents and sandbags, starry sky, warm firelight. The image will sit behind text and chat, so keep it dark, low contrast and calm, with no bright spots in the middle. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```

## 8 — призыв внизу главной → `cta.png`
```
Attached is the key art you made for my game's website. Make a new image in exactly the same blocky voxel world and the same cinematic shader-render look: everything made of cubes and blocks, blocky soldiers with cubic heads in balaclavas, camo uniforms, volumetric light, shallow depth of field. Format: very wide 21:9. Scene: a line of blocky soldiers seen from behind, walking toward a smoking horizon at sunrise, one of them turning back as if inviting the viewer to join. The center of the image must be calm and darker because a headline and a button will be placed there. It must look believable, like a real in-game screenshot of this game taken with good shaders: true-to-life proportions of soldiers, weapons and vehicles, real military gear and tactics, natural lighting, no exaggerated explosions, no fantasy or sci-fi details, no heroic poster poses. No text, no letters, no logos, no UI, no watermark.
```
