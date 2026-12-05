#version 150

// Экспозиция трубки ПНВ с памятью (буфер 1×1, читается прошлый кадр): r — средняя яркость сцены, g — нагрузка
// источников на трубку / 4 (АРУ/BSP: площадь источников в кадре, центр весомее, фонарь в упор). Нарастает за ~0,08 с,
// спадает: яркость ~1,4 с, нагрузка ~1,6 с — после вспышки сцена ещё темнее, трубка «отходит». Хранится sqrt(значения): 8 бит на канал, тёмные сцены так точнее.

uniform sampler2D DiffuseSampler;
uniform sampler2D PrevSampler;
uniform float Dt;      // секунды с прошлого кадра
uniform float Reset;   // 1 — ПНВ только что включили: начать с текущей сцены
uniform sampler2D DepthSampler;
uniform float Near;
uniform float Far;
uniform float DepthOk;
// источники света из мира (NvgLights, как в nvg.fsh)
uniform vec4 L0; uniform vec4 L1; uniform vec4 L2; uniform vec4 L3; uniform vec4 L4; uniform vec4 L5;
uniform vec4 L6; uniform vec4 L7; uniform vec4 L8; uniform vec4 L9; uniform vec4 L10; uniform vec4 L11;

in vec2 texCoord;
out vec4 fragColor;

float lum(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

// шаг к цели с минимальным шагом 1,5/255 — иначе в 8 битах медленный спад застревает
float linearDepth(float d) {
    float z = d * 2.0 - 1.0;
    return 2.0 * Near * Far / (Far + Near - z * (Far - Near));
}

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
    // источники из мира: видимые (не за стеной), ближе к центру — весомее; фонарь в лицо — сила 1
    vec4 lights[12] = vec4[](L0, L1, L2, L3, L4, L5, L6, L7, L8, L9, L10, L11);
    float lightLoad = 0.0;
    for (int i = 0; i < 12; i++) {
        vec4 Lt = lights[i];
        if (Lt.w < 1.0) continue;
        float strength = floor(Lt.w) / 99.0;
        float size = fract(Lt.w);
        float lvis = 1.0;
        if (DepthOk > 0.5) {
            float ld = texture(DepthSampler, clamp(Lt.xy, 0.0, 1.0)).r;
            float scene = ld < 1.0 ? linearDepth(ld) : 1.0e6;
            lvis = smoothstep(-0.2, 0.2, scene - (Lt.z - size * 1.5 - 0.35));
        }
        float cw = max(0.0, 1.0 - length(Lt.xy - 0.5) * 2.0);
        lightLoad += strength * lvis * (0.25 + 0.75 * cw) * 0.8;
    }
    // нагрузка на трубку: площадь ярких мест (8 × доля кадра) + центр + точка в упор + источники; в буфер — /4
    float blind = clamp((hot * 8.0 + center * 2.0 + spot * 1.5 + lightLoad) / 4.0, 0.0, 1.0);

    vec2 prev = texture(PrevSampler, vec2(0.5)).rg;
    prev *= prev;
    if (Reset > 0.5) prev = vec2(avg, blind);
    float attack = 1.0 - exp(-Dt / 0.08);
    float release = 1.0 - exp(-Dt / 1.4);
    float a = stepTo(prev.x, avg, avg > prev.x ? attack : release);
    float b = stepTo(prev.y, blind, blind > prev.y ? attack : 1.0 - exp(-Dt / 1.6));
    fragColor = vec4(sqrt(clamp(a, 0.0, 1.0)), sqrt(clamp(b, 0.0, 1.0)), 0.0, 1.0);
}
