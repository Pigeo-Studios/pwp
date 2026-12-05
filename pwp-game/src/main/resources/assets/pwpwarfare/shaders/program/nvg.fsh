#version 150

// ПНВ PWP (ClientLayerSky → NvgPostEffect, профиль прибора — NvgDevice): усиление имеющегося света, фосфор (зелёный
// или белый), зерно от освещённости, 1/2/4 трубы, шторка при опускании, автозатемнение от яркого света, дальность
// прибора по глубине мира, ореол засветки только от источников света (ядро + хвост постоянного размера), ослепление
// с «отходом» и молочной пеленой. Фактура настоящей трубки: соты волоконной пластины на светлом, чёрные точки-дефекты,
// мыльность оптики по прибору и расфокус вблизи, звёзды и светлое небо. Разбор эффектов — docs/LAYERS_PLAN.md §6.4.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ExposureSampler;   // nvg_exposure: r — средняя яркость с памятью, g — ослепление (sqrt)
uniform vec2 InSize;
uniform float Time;
uniform float Gain;         // усиление яркости (лунный свет ~0,05 → ~0,4)
uniform float Power;        // 0..1 — прогрев трубки
uniform float Range;        // дальность прибора в блоках
uniform float Near;
uniform float Far;
uniform float DepthOk;      // 1 — глубина мира снята до рук
uniform float TubeRadius;   // радиус трубы в долях высоты экрана
uniform float TubeSoftness;
uniform float Tubes;        // 1 — монокуляр, 2 — бинокуляр, 4 — панорама
uniform float Phosphor;     // 0 — зелёный, 1 — белый
uniform float Noise;        // множитель зерна
uniform float Slide;        // 1 — очки опущены, 0 — подняты (уехали вверх)
uniform float Cover;        // насколько корпус закрывает обзор вокруг труб
uniform float Soft;         // мыльность оптики, пиксели на 1080p
uniform float Seed;         // узор дефектов трубки (у каждого прибора свой)
uniform float CamYaw;       // поворот камеры, радианы (для звёзд)
uniform float CamPitch;
uniform float TanHalfFov;   // tan(FOV/2) кадра по вертикали
uniform float Stars;        // 0..1 — видно ли звёзды (ночь без дождя)

in vec2 texCoord;
out vec4 fragColor;

float lum(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

float linearDepth(float d) {
    float z = d * 2.0 - 1.0;
    return 2.0 * Near * Far / (Far + Near - z * (Far - Near));
}

// труба: x — маска (1 внутри, мягкий край), y — яркость с тёмным краем
vec2 tube(vec2 p, vec2 c, float rad) {
    float d = length(p - c);
    float m = 1.0 - smoothstep(rad - TubeSoftness, rad, d);
    return vec2(m, m * (1.0 - 0.38 * smoothstep(rad * 0.5, rad, d)));
}

// источник света: почти белый пиксель до усиления (освещённые блоки Minecraft так не светятся). Насыщенный цвет
// (красная линия ИК-лазера, цветные блоки) источником не считается — иначе ореол тянется вдоль луча
float source(vec3 c) {
    return smoothstep(0.82, 0.97, mix(lum(c), max(c.r, max(c.g, c.b)), 0.5));
}

vec2 maxTube(vec2 a, vec2 b) {
    return vec2(max(a.x, b.x), max(a.y, b.y));
}

// соты волоконной пластины: x — близость к стенке ячейки (1 на стенке), y — номер ячейки для разброса яркости
vec3 honeycomb(vec2 px) {
    const vec2 s = vec2(1.0, 1.7320508);
    vec2 a = mod(px, s) - s * 0.5;
    vec2 b = mod(px - s * 0.5, s) - s * 0.5;
    vec2 g = dot(a, a) < dot(b, b) ? a : b;
    vec2 ap = abs(g);
    float d = max(dot(ap, s * 0.5), ap.x);   // 0 — центр, 0,5 — стенка
    return vec3(smoothstep(0.38, 0.5, d), px - g);
}

// чёрные точки на трубке: у прибора свой узор, 4 мягких пятна на трубу, видны только на светлом
float blemish(vec2 p, vec2 c, float rad, float tubeIdx) {
    float k = 1.0;
    for (int i = 0; i < 4; i++) {
        vec2 h = vec2(hash(vec2(Seed * 7.1 + tubeIdx, float(i) * 3.7)), hash(vec2(float(i) * 5.3, Seed * 2.9 + tubeIdx)));
        float ang = h.x * 6.2831853;
        vec2 pos = c + vec2(cos(ang), sin(ang)) * rad * (0.15 + 0.7 * h.y);
        float r = rad * (0.006 + 0.02 * hash(h * 9.0));
        k *= 1.0 - 0.45 * (1.0 - smoothstep(r * 0.35, r, length(p - pos)));
    }
    return k;
}

// направление луча камеры в мире (как у Minecraft: yaw 0 — на +Z, pitch > 0 — вниз)
vec3 rayDir(float aspect) {
    vec2 ndc = texCoord * 2.0 - 1.0;
    float sy = sin(CamYaw), cy = cos(CamYaw), sp = sin(CamPitch), cp = cos(CamPitch);
    vec3 f = vec3(-sy * cp, -sp, cy * cp);
    vec3 r = vec3(-cy, 0.0, -sy);
    vec3 u = cross(r, f);
    return normalize(f + ndc.x * TanHalfFov * aspect * r + ndc.y * TanHalfFov * u);
}

// звёзды по граням куба вокруг камеры: стоят на небе при поворотах; px — угловой размер пикселя
float stars(vec3 d, float px) {
    vec3 a = abs(d);
    vec2 uv;
    float face;
    float m;
    if (a.x > a.y && a.x > a.z) { uv = d.yz; m = a.x; face = d.x > 0.0 ? 1.0 : 2.0; }
    else if (a.y > a.z) { uv = d.xz; m = a.y; face = d.y > 0.0 ? 3.0 : 4.0; }
    else { uv = d.xy; m = a.z; face = d.z > 0.0 ? 5.0 : 6.0; }
    uv /= m;
    const float N = 140.0;
    vec2 cell = floor(uv * N);
    float h = hash(cell + face * 131.7);
    if (h < 0.975) return 0.0;
    vec2 ctr = (cell + 0.2 + 0.6 * vec2(hash(cell + 17.3 + face), hash(cell - 9.1 + face))) / N;
    float dist = length(uv - ctr) * m;   // в радианах примерно
    float b = pow((h - 0.975) / 0.025, 3.0);
    return (0.25 + 0.75 * b) * (1.0 - smoothstep(px * 0.6, px * 1.6, dist));
}

void main() {
    float aspect = InSize.x / InSize.y;
    float hpx = InSize.y / 1080.0;   // масштаб «пикселя 1080p»
    vec2 p = (texCoord - 0.5) * vec2(aspect, 1.0);
    float yOff = (1.0 - Slide) * 1.05;   // очки едут сверху

    // трубы прибора
    vec2 t;
    float s = TubeRadius * 0.36;
    float o = TubeRadius * 1.15;
    if (Tubes < 1.5) {
        t = tube(p, vec2(0.0, yOff), TubeRadius);
    } else {
        t = maxTube(tube(p, vec2(-s, yOff), TubeRadius), tube(p, vec2(s, yOff), TubeRadius));
        if (Tubes > 3.0) {
            // GPNVG: боковые трубы меньше и тусклее
            vec2 side = maxTube(tube(p, vec2(-o, yOff), TubeRadius * 0.78), tube(p, vec2(o, yOff), TubeRadius * 0.78));
            t = maxTube(t, vec2(side.x, side.y * 0.85));
        }
    }

    vec3 raw = texture(DiffuseSampler, texCoord).rgb;
    if (t.x <= 0.0) {
        // вне труб — обычная ночь, корпус прибора закрывает её по мере опускания
        fragColor = vec4(raw * (1.0 - Slide * Cover), 1.0);
        return;
    }

    // линза: к краю картинка чуть растянута (по центру кадра — проще и без швов между трубами)
    vec2 q = (texCoord - 0.5) * vec2(aspect, 1.0);
    float r = length(q);
    vec2 uv = clamp(0.5 + q * (1.0 + 0.10 * r * r) / vec2(aspect, 1.0), 0.0, 1.0);

    // глубина: дальность прибора, расфокус вблизи и небо для звёзд
    float vis = 1.0;
    float defocus = 0.0;
    bool sky = false;
    if (DepthOk > 0.5) {
        float d = texture(DepthSampler, uv).r;
        if (d < 1.0) {
            float dist = linearDepth(d);
            vis = exp(-max(0.0, dist - Range * 0.3) / Range);
            // прибор сфокусирован на даль: в 1–4 блоках картинка мылится (слабо — ближний бой не ломаем)
            defocus = 1.0 - smoothstep(1.2, 4.0, dist);
        } else {
            sky = true;
        }
    }

    // мыльность оптики (по прибору) + расфокус: 4 диагональных отсчёта вокруг точки
    vec3 src = texture(DiffuseSampler, uv).rgb;
    float blurPx = (Soft + 1.6 * defocus) * hpx;
    if (blurPx > 0.25) {
        vec2 bo = blurPx / InSize;
        vec3 acc = src * 2.0;
        acc += texture(DiffuseSampler, uv + vec2(bo.x, bo.y)).rgb;
        acc += texture(DiffuseSampler, uv + vec2(-bo.x, bo.y)).rgb;
        acc += texture(DiffuseSampler, uv + vec2(bo.x, -bo.y)).rgb;
        acc += texture(DiffuseSampler, uv + vec2(-bo.x, -bo.y)).rgb;
        src = acc / 6.0;
    }
    float L = lum(src);

    // автозатемнение (ABC) с памятью: после вспышки усиление ещё ~1,5 с ниже — темнота проваливается
    vec2 ex = texture(ExposureSampler, vec2(0.5)).rg;
    float avg = ex.x * ex.x;
    float blind = ex.y * ex.y;
    float gain = Gain / (1.0 + 1.5 * max(0.0, avg * Gain - 1.0));
    float light = clamp(avg * Gain, 0.0, 1.0);   // насколько сцене хватает света — от него зерно и соты

    float x = L * gain * vis;
    x = x / (1.0 + x);

    // небо в ПНВ светлое (звёзды и свечение ночного неба трубка видит лучше глаза), к горизонту светлее
    if (sky && Stars > 0.0) {
        vec3 dir = rayDir(aspect);
        float up = clamp(dir.y, 0.0, 1.0);
        x += Stars * (0.05 + 0.09 * (1.0 - smoothstep(0.0, 0.45, up)));
        float px = 2.0 * TanHalfFov / InSize.y;
        x += Stars * smoothstep(-0.02, 0.12, dir.y) * stars(dir, px) * 0.9;
    }

    // засветка — только от источников света (пламя, лампа, фонарь, вспышка, дульный огонь): в кадре это почти белые
    // пиксели ещё до усиления. Освещённая стена рядом с лампой ореол не даёт — подходишь ближе, и картинка не
    // «перегорает», а растёт только сам источник. Ореол рождается в трубке, поэтому его размер постоянный в долях
    // трубы при любой дальности: ядро (узкое, плотное) + хвост (широкий, мягкий). Чем темнее сцена (усиление выше),
    // тем сильнее светится источник — автозатемнение (ABC) в светлом ореол ослабляет
    vec2 unit = vec2(1.0 / aspect, 1.0) * (TubeRadius / 0.45);
    float core = 0.0;
    float tail = 0.0;
    for (int k = 0; k < 4; k++) {
        float ring = k == 0 ? 0.006 : (k == 1 ? 0.016 : (k == 2 ? 0.050 : 0.120));
        float w = k == 0 ? 1.0 : (k == 1 ? 0.8 : (k == 2 ? 0.6 : 0.4));
        float acc = 0.0;
        for (int i = 0; i < 12; i++) {
            float a = 6.2831853 * float(i) / 12.0 + ring * 40.0;
            vec2 off = vec2(cos(a), sin(a)) * ring * unit;
            acc += source(texture(DiffuseSampler, uv + off).rgb);
        }
        if (k < 2) core += w * acc; else tail += w * acc;
    }
    float boost = clamp(gain / 8.0, 0.35, 1.6);
    core /= 12.0 * 1.8;
    tail /= 12.0 * 1.0;
    float hot = source(src);
    x = x + (core * 2.4 + tail * (1.2 + 3.0 * blind)) * boost + hot * 1.2;

    // пелена — только ослепление источником (фонарь в лицо, вспышка): картинка уходит в молочно-белое и «отходит»
    // ~2 с. Просто светлое помещение пелены не даёт — его гасит автозатемнение
    x = mix(x, 0.95 + 0.25 * x, clamp(blind, 0.0, 1.0) * 0.8);

    // соты волоконной пластины: проступают на светлом, в темноте их прячет зерно
    vec3 hc = honeycomb(texCoord * InSize / (6.0 * hpx));
    float bright = smoothstep(0.25, 0.85, x);
    x *= 1.0 - bright * (0.07 * hc.x + 0.03 * (hash(hc.yz) - 0.5));

    // чёрные точки-дефекты трубки (на светлом заметнее)
    float bl;
    if (Tubes < 1.5) {
        bl = blemish(p, vec2(0.0, yOff), TubeRadius, 0.0);
    } else {
        bl = p.x < 0.0 ? blemish(p, vec2(-s, yOff), TubeRadius, 1.0) : blemish(p, vec2(s, yOff), TubeRadius, 2.0);
    }
    x *= mix(1.0, bl, 0.35 + 0.65 * bright);

    // зерно трубки (сцинтилляция): 24 кадра/с; мало света — крупное и сильное, светло — мелкое и слабое
    float tf = floor(Time * 24.0);
    vec2 cell = floor(texCoord * InSize / (mix(2.2, 1.2, light) * hpx));
    float n = hash(cell + tf) - 0.5;
    float spark = step(1.0 - 0.0012 * Noise * (1.5 - light), hash(cell * 1.37 + tf * 1.7));
    float amp = Noise * mix(0.24, 0.06, light) * mix(1.0, 0.35, clamp(x, 0.0, 1.0));
    x += n * amp + spark * 0.45;
    x = clamp(x, 0.0, 1.25) * Power;

    // фосфор: зелёный (тёмное — зелёное, яркое — к бело-зелёному) или белый (серо-голубоватый)
    float xc = clamp(x, 0.0, 1.0);
    vec3 green = vec3(0.10, 0.95, 0.32) * x + vec3(0.75, 0.30, 0.60) * xc * xc * xc * xc;
    vec3 white = vec3(0.80, 0.90, 1.00) * x + vec3(0.15, 0.10, 0.05) * xc * xc * xc;
    vec3 col = mix(green, white, Phosphor) * t.y;

    // край трубы мягко переходит в закрытый корпусом обзор
    vec3 outside = raw * (1.0 - Slide * Cover);
    fragColor = vec4(mix(outside, col, t.x), 1.0);
}
