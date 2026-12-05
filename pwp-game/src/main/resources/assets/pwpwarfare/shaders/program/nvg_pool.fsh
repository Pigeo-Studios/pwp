#version 150

// Маска источников ПНВ — крупная сетка 48 строк (тексель ~2 % высоты кадра при любом разрешении). В тексель: r —
// максимум маски в блоке, g/b — центр источника в блоке (0..1, взвешенно по маске), a — радиус источника в долях
// диска ореола. Так ореол рисуется ровным кругом точно вокруг источника, а не квадратом по сетке.

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;    // маска 1/4 кадра
uniform vec2 OutSize;   // эта сетка

in vec2 texCoord;
out vec4 fragColor;

const float HALO_DISC = 0.028;   // как в nvg.fsh

void main() {
    vec2 cell = floor(texCoord * OutSize);
    ivec2 lo = ivec2(floor(cell * InSize / OutSize));
    ivec2 hi = ivec2(floor((cell + 1.0) * InSize / OutSize));
    float mx = 0.0;
    float sum = 0.0;
    vec2 c = vec2(0.0);
    for (int j = 0; j < 12; j++) {
        for (int i = 0; i < 12; i++) {
            ivec2 t = lo + ivec2(i, j);
            if (t.x >= hi.x || t.y >= hi.y) continue;
            float m = texelFetch(DiffuseSampler, t, 0).r;
            mx = max(mx, m);
            sum += m;
            c += m * (vec2(t) + 0.5);
        }
    }
    vec2 local = sum > 0.0 ? (c / sum) / InSize * OutSize - cell : vec2(0.5);
    float radius = sqrt(sum / 3.14159265) / InSize.y;   // в долях высоты кадра
    fragColor = vec4(mx, clamp(local, 0.0, 1.0), clamp(radius / HALO_DISC, 0.0, 1.0));
}
