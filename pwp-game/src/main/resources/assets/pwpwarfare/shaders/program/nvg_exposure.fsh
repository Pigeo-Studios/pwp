#version 150

// Экспозиция трубки ПНВ с памятью (буфер 1×1, читается прошлый кадр): r — средняя яркость сцены, g — нагрузка
// источников на трубку / 4 (АРУ/BSP: площадь источников в кадре, центр весомее, фонарь в упор). Нарастает за ~0,08 с,
// спадает: яркость ~1,4 с, нагрузка ~1,6 с — после вспышки сцена ещё темнее, трубка «отходит». Хранится sqrt(значения): 8 бит на канал, тёмные сцены так точнее.

uniform sampler2D DiffuseSampler;
uniform sampler2D PrevSampler;
uniform float Dt;      // секунды с прошлого кадра
uniform float Reset;   // 1 — ПНВ только что включили: начать с текущей сцены

in vec2 texCoord;
out vec4 fragColor;

float lum(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

// шаг к цели с минимальным шагом 1,5/255 — иначе в 8 битах медленный спад застревает
float stepTo(float prev, float target, float rate) {
    float d = target - prev;
    float s = max(abs(d) * rate, min(abs(d), 1.5 / 255.0));
    return prev + sign(d) * s;
}

void main() {
    float avg = 0.0;
    float hot = 0.0;
    float center = 0.0;
    float wsum = 0.0;
    for (int i = 0; i < 16; i++) {
        for (int j = 0; j < 16; j++) {
            vec2 uv = vec2((float(i) + 0.5) / 16.0, (float(j) + 0.5) / 16.0);
            float l = lum(texture(DiffuseSampler, uv).rgb);
            avg += l;
            float h = smoothstep(0.80, 0.97, l);   // источник света, а не освещённая стена
            hot += h;
            float w = max(0.0, 1.0 - length(uv - 0.5) * 2.0);
            center += h * w;
            wsum += w;
        }
    }
    avg /= 256.0;
    hot /= 256.0;
    center /= max(wsum, 1.0);
    // фонарь в лицо — маленький, но очень яркий источник: сетка 16×16 его пропускает, поэтому центр кадра
    // (где прицел и куда смотрят) проверяем плотнее, 8×8 на средних 24 % — точка в упор слепит сильнее
    float spot = 0.0;
    for (int i = 0; i < 8; i++) {
        for (int j = 0; j < 8; j++) {
            vec2 uv = 0.5 + (vec2(float(i), float(j)) - 3.5) * 0.03;
            spot = max(spot, smoothstep(0.85, 0.99, lum(texture(DiffuseSampler, uv).rgb)));
        }
    }
    // нагрузка на трубку: площадь источников (8 × доля кадра) + центр + точка в упор; в буфер — /4
    float blind = clamp((hot * 8.0 + center * 2.0 + spot * 1.5) / 4.0, 0.0, 1.0);

    vec2 prev = texture(PrevSampler, vec2(0.5)).rg;
    prev *= prev;
    if (Reset > 0.5) prev = vec2(avg, blind);
    float attack = 1.0 - exp(-Dt / 0.08);
    float release = 1.0 - exp(-Dt / 1.4);
    float a = stepTo(prev.x, avg, avg > prev.x ? attack : release);
    float b = stepTo(prev.y, blind, blind > prev.y ? attack : 1.0 - exp(-Dt / 1.6));
    fragColor = vec4(sqrt(clamp(a, 0.0, 1.0)), sqrt(clamp(b, 0.0, 1.0)), 0.0, 1.0);
}
