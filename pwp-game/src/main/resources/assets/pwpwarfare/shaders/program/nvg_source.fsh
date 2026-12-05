#version 150

// Маска источников света для ореола ПНВ (выход — 1/4 кадра). Ореол — свёртка ИЗОБРАЖЕНИЯ источника с пятном трубки
// (York/NRC: ореол — свойство трубки, порог по яркости), поэтому маска повторяет силуэт источника пиксель в пиксель:
// 1) светящиеся блоки из мира (NvgLights): пиксель кадра восстанавливается в точку мира по глубине и попадает в куб
//    блока — значит, это сам источник (светокамень целиком, а не круг в его центре: края блока под ореолом);
// 2) вспышки (дульный огонь, взрыв): пиксель белый ещё до усиления И заметно ярче окружения (high-pass);
// 3) фонари Open Lights у других — точка линзы (сила — насколько луч смотрит в камеру).
// В тексель — максимум по блоку 4×4 пикселей: далёкий факел в 2 пикселя не теряется. Числа — docs/LAYERS_PLAN.md §6.2.

uniform sampler2D DiffuseSampler;
uniform sampler2D DepthSampler;
uniform vec2 InSize;
uniform float Near;
uniform float Far;
uniform float DepthOk;
uniform float TanHalfFov;
uniform float CamYaw;
uniform float CamPitch;
// источники света из мира (NvgLights): u, v, дальность вдоль взгляда, сила·99 + полуразмер куба (0 — слот пуст)
uniform vec4 L0; uniform vec4 L1; uniform vec4 L2; uniform vec4 L3; uniform vec4 L4; uniform vec4 L5;
uniform vec4 L6; uniform vec4 L7; uniform vec4 L8; uniform vec4 L9; uniform vec4 L10; uniform vec4 L11;

in vec2 texCoord;
out vec4 fragColor;

float key(vec3 c) {
    return mix(dot(c, vec3(0.299, 0.587, 0.114)), max(c.r, max(c.g, c.b)), 0.5);
}

float linearDepth(float d) {
    float z = d * 2.0 - 1.0;
    return 2.0 * Near * Far / (Far + Near - z * (Far - Near));
}

// точка экрана (uv) на дальности z вдоль взгляда → смещение от камеры в осях мира (как у Minecraft: yaw 0 — на +Z)
vec3 worldOffset(vec2 uv, float z, float aspect) {
    float sy = sin(CamYaw), cy = cos(CamYaw), sp = sin(CamPitch), cp = cos(CamPitch);
    vec3 f = vec3(-sy * cp, -sp, cy * cp);
    vec3 r = vec3(-cy, 0.0, -sy);
    vec3 u = cross(r, f);
    vec2 ndc = uv * 2.0 - 1.0;
    return f * z + r * (ndc.x * TanHalfFov * aspect * z) + u * (ndc.y * TanHalfFov * z);
}

void main() {
    vec2 px = 1.0 / InSize;
    float aspect = InSize.x / InSize.y;
    vec4 lights[12] = vec4[](L0, L1, L2, L3, L4, L5, L6, L7, L8, L9, L10, L11);
    vec3 lc[12];
    float hasLights = 0.0;
    for (int i = 0; i < 12; i++) {
        lc[i] = lights[i].w >= 1.0 && fract(lights[i].w) >= 0.1 ? worldOffset(lights[i].xy, lights[i].z, aspect) : vec3(0.0);
        hasLights = max(hasLights, lights[i].w >= 1.0 && fract(lights[i].w) >= 0.1 ? 1.0 : 0.0);
    }
    float k = 0.0;
    float world = 0.0;
    for (int i = 0; i < 4; i++) {
        for (int j = 0; j < 4; j++) {
            vec2 at = texCoord + (vec2(float(i), float(j)) - 1.5) * px;
            k = max(k, key(texture(DiffuseSampler, at).rgb));
            if (DepthOk < 0.5 || hasLights < 0.5) continue;
            float d = texture(DepthSampler, at).r;
            if (d >= 1.0) continue;
            vec3 pw = worldOffset(at, linearDepth(d), aspect);
            for (int n = 0; n < 12; n++) {
                vec4 Lt = lights[n];
                float hs = fract(Lt.w);
                // фонари (полуразмер < 0,1) — без маски: линза меньше пикселя, их ореол рисует nvg.fsh по точке
                if (Lt.w < 1.0 || hs < 0.1) continue;
                vec3 dd = abs(pw - lc[n]);
                // запас 0,06 блока: покачивание камеры при ходьбе сдвигает кадр относительно проекции источника
                float e = max(dd.x, max(dd.y, dd.z)) - hs - 0.06;
                world = max(world, floor(Lt.w) / 99.0 * (1.0 - smoothstep(0.0, 0.05, e)));
            }
        }
    }
    // вспышки: окружение — среднее на 2 % и 4,5 % высоты кадра
    float sur = 0.0;
    for (int i = 0; i < 8; i++) {
        float a = 6.2831853 * float(i) / 8.0;
        vec2 d = vec2(cos(a) / aspect, sin(a));
        sur += key(texture(DiffuseSampler, texCoord + d * 0.020).rgb);
        sur += key(texture(DiffuseSampler, texCoord + d * 0.045).rgb);
    }
    sur /= 16.0;
    float flash = smoothstep(0.93, 0.995, k) * smoothstep(0.20, 0.45, k - sur);
    // фонари других (полуразмер < 0,1): точка линзы в этом текселе, если не закрыта стеной
    for (int n = 0; n < 12; n++) {
        vec4 Lt = lights[n];
        if (Lt.w < 1.0 || fract(Lt.w) >= 0.1) continue;
        vec2 dpx = abs(Lt.xy - texCoord) * InSize;
        if (max(dpx.x, dpx.y) > 0.75) continue;
        float lvis = 1.0;
        if (DepthOk > 0.5) {
            float ld = texture(DepthSampler, clamp(Lt.xy, 0.0, 1.0)).r;
            float scene = ld < 1.0 ? linearDepth(ld) : 1.0e6;
            lvis = smoothstep(-0.2, 0.2, scene - (Lt.z - 0.45));
        }
        world = max(world, floor(Lt.w) / 99.0 * lvis);
    }
    fragColor = vec4(max(flash, world), 0.0, 0.0, 1.0);
}
