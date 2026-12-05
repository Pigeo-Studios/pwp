#version 150

// Маска источников света для ореола ПНВ (выход — 1/4 кадра). Источник — пиксель почти белый ещё до усиления И заметно
// ярче своего окружения (high-pass): освещённая стена ярка вся, её окружение тоже — ореола не даёт; пламя, лампа,
// фара, вспышка — яркое пятно на тёмном. В тексель — максимум по блоку 4×4 пикселей: далёкий факел в 2 пикселя не
// теряется. Эталон и числа — docs/LAYERS_PLAN.md §6.2 (York/NRC: ореол — свойство трубки, порог по яркости).

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;

in vec2 texCoord;
out vec4 fragColor;

float key(vec3 c) {
    return mix(dot(c, vec3(0.299, 0.587, 0.114)), max(c.r, max(c.g, c.b)), 0.5);
}

void main() {
    vec2 px = 1.0 / InSize;
    float k = 0.0;
    for (int i = 0; i < 4; i++) {
        for (int j = 0; j < 4; j++) {
            k = max(k, key(texture(DiffuseSampler, texCoord + (vec2(float(i), float(j)) - 1.5) * px).rgb));
        }
    }
    // окружение: среднее на 2 % и 4,5 % высоты кадра
    float aspect = InSize.x / InSize.y;
    float sur = 0.0;
    for (int i = 0; i < 8; i++) {
        float a = 6.2831853 * float(i) / 8.0;
        vec2 d = vec2(cos(a) / aspect, sin(a));
        sur += key(texture(DiffuseSampler, texCoord + d * 0.020).rgb);
        sur += key(texture(DiffuseSampler, texCoord + d * 0.045).rgb);
    }
    sur /= 16.0;
    float m = smoothstep(0.88, 0.98, k) * smoothstep(0.20, 0.45, k - sur);
    fragColor = vec4(m, 0.0, 0.0, 1.0);
}
