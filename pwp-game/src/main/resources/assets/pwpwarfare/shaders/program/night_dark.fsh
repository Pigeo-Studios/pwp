#version 150

// Тьма ночного слоя (NightDarkness): мир нарисован обычной лунной ночью, фонари Open Lights уже досветили кадр.
// Здесь у каждого пикселя остаётся только свет блоков: точка мира по глубине → уровни света блоков и неба из сеток
// вокруг камеры → доля, что остаётся (RatioSampler.r: свет блоков + немного луны, см. NightDarkness). Добавку фонарей (кадр − кадр до Open
// Lights) не трогаем. Пиксель ярче, чем его мог осветить свет этой точки (вспышка, трассер, ник), — светится сам и
// остаётся как есть. Небо (глубина 1) и цвет тумана — как были: так же вела себя тьма True Darkness.

uniform sampler2D DiffuseSampler;   // кадр после Open Lights
uniform sampler2D BeforeSampler;    // кадр до Open Lights (UseBefore = 1)
uniform sampler2D DepthSampler;     // глубина мира
uniform sampler2D NearSampler;      // ближняя сетка: срезы по z в атласе 8 в ряд, r — свет блоков, g — неба
uniform sampler2D FarSampler;       // дальняя сетка, так же
uniform sampler2D RatioSampler;     // 16×16 (блок, небо): r — доля, что остаётся; g — яркость ванильной карты света

uniform mat4 InvViewProj;   // клип → смещение от камеры в мире
uniform vec3 CamNear;       // камера в клетках ближней сетки
uniform vec3 CamFar;        // камера в блоках от начала дальней сетки
uniform float NearN;
uniform float FarN;
uniform float FarCell;
uniform vec2 NearAtlas;
uniform vec2 FarAtlas;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float FogShape;     // 0 — шар, 1 — цилиндр
uniform float UseBefore;
uniform float FlashGain;   // добавка фонарей ×: Open Lights вычел из неё лунную сцену, которую мы гасим
uniform float Debug;       // -Dpwp.night.debug: левая половина — r свет блоков, g неба, b туман

const float DARK_NEAR = 0.5;   // сила тьмы у камеры
const float DARK_FROM = 6.0;   // блоков: до сюда — DARK_NEAR
const float DARK_FAR = 48.0;   // блоков: отсюда — полная

in vec2 texCoord;
out vec4 fragColor;

float lum(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec2 tileOf(float z, float n) {
    return vec2(mod(z, 8.0), floor(z / 8.0)) * n;
}

// уровни (блок, небо) 0..1 в непрерывной точке сетки: клетка i — [i, i+1); билинейно в срезе, линейно между срезами
vec2 gridLevels(sampler2D atlas, vec3 cell, float n, vec2 size) {
    vec3 c = clamp(cell, vec3(0.5), vec3(n - 0.5));
    float zf = c.z - 0.5;
    float z0 = floor(zf);
    float z1 = min(z0 + 1.0, n - 1.0);
    vec2 a = texture(atlas, (tileOf(z0, n) + c.xy) / size).rg;
    vec2 b = texture(atlas, (tileOf(z1, n) + c.xy) / size).rg;
    return mix(a, b, zf - z0);
}

// вес «точка внутри сетки»: у края — плавно к соседней сетке
float inside(vec3 cell, float n) {
    vec3 lo = cell;
    vec3 hi = vec3(n) - cell;
    float edge = min(min(min(lo.x, lo.y), lo.z), min(min(hi.x, hi.y), hi.z));
    return clamp((edge - 1.0) / 3.0, 0.0, 1.0);
}

// уровни (блок, небо) в точке мира (смещение от камеры): ближняя сетка, у её края — дальняя, за ней — открытое небо
vec2 levelsAt(vec3 p) {
    vec3 nearCell = CamNear + p;
    vec3 farCell = (CamFar + p) / FarCell;
    vec2 outside = vec2(0.0, 1.0);
    vec2 far = mix(outside, gridLevels(FarSampler, farCell, FarN, FarAtlas), inside(farCell, FarN));
    return mix(far, gridLevels(NearSampler, nearCell, NearN, NearAtlas), inside(nearCell, NearN));
}

void main() {
    vec4 now = texture(DiffuseSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    if (depth >= 1.0) {
        fragColor = now;
        return;
    }
    vec3 base = UseBefore > 0.5 ? texture(BeforeSampler, texCoord).rgb : now.rgb;
    vec3 added = max(now.rgb - base, vec3(0.0)) * FlashGain;

    vec4 w = InvViewProj * vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec3 rel = w.xyz / w.w;
    vec3 normal = cross(dFdx(rel), dFdy(rel));
    float nl = length(normal);
    normal = nl > 1e-6 ? normal / nl : vec3(0.0, 1.0, 0.0);
    if (dot(normal, rel) > 0.0) normal = -normal;
    // свет — с открытой стороны поверхности (внутри непрозрачного блока свет 0). Нормаль по глубине врёт на краях и в
    // дырах листвы (соседние пиксели — куст и земля за ним) — тогда выручает шаг к камере: там всегда открыто;
    // а шаг к камере на скользящем взгляде остаётся в земле — тогда выручает нормаль. Берём больший свет.
    vec2 levels = max(levelsAt(rel + normal * 0.55), levelsAt(rel - normalize(rel) * 0.55));
    vec2 rl = texture(RatioSampler, (levels * 15.0 + 0.5) / 16.0).rg;

    // туман ванили: mix(поверхность, цвет тумана, k)
    float dist = FogShape > 0.5 ? max(length(rel.xz), abs(rel.y)) : length(rel);
    float k = dist <= FogStart ? 0.0 : (dist < FogEnd ? smoothstep(FogStart, FogEnd, dist) : 1.0) * FogColor.a;
    k = min(k, 0.995);
    vec3 surface = max((base - FogColor.rgb * k) / (1.0 - k), vec3(0.0));

    // светится сам: заметно ярче, чем свет этой точки мог бы осветить даже белую поверхность (запас — на
    // сглаженное освещение и тени граней; иначе светлые блоки — снег, песок — «светились» в темноте)
    float selfLit = smoothstep(rl.g * 1.8 + 0.06, rl.g * 2.6 + 0.12, lum(surface));
    // вблизи тьма вдвое слабее, к DARK_FAR — полная: рядом видно, вдаль — ночь (руки — так же, NightDarkness.DARK_NEAR)
    float strength = mix(DARK_NEAR, 1.0, smoothstep(DARK_FROM, DARK_FAR, dist));
    vec3 dark = mix(surface * mix(1.0, rl.r, strength), surface, selfLit);
    fragColor = vec4(mix(dark, FogColor.rgb, k) + added, now.a);
    if (Debug > 0.5 && texCoord.x < 0.5) fragColor = vec4(levels.x, levels.y * 0.5, k, 1.0);
}
