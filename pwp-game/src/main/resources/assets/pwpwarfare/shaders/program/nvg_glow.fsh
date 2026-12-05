#version 150

// Широкое свечение засветки ПНВ (как в играх: яркий свет «заливает» трубу во все стороны, чем больше и ярче
// источник — тем шире и сильнее). Сетка источников nvg_pool (48 строк, ячейка ~2 % высоты кадра) размывается
// раздельным гауссом в три масштаба сразу: r — ~3 %, g — ~8 %, b — ~20 % высоты кадра. Ядро НЕ нормировано: одна
// ячейка даёт 1 в центре, большой источник суммируется (nvg.fsh насыщает) — свет растёт с площадью источника.
// Первый проход (First = 1, по горизонтали) берёт из ячейки «энергию» = яркость × площадь, второй — по вертикали.
// Буфер 8-битный: хранится sqrt(сумма / S) после первого прохода и sqrt(сумма / S²) после второго (S — сумма
// весов ядра), так слабое широкое свечение одной ячейки не теряется в округлении; nvg.fsh: значение = v² · S².

uniform sampler2D DiffuseSampler;
uniform vec2 InSize;
uniform vec2 Dir;      // (1, 0) — по горизонтали, (0, 1) — по вертикали
uniform float First;

in vec2 texCoord;
out vec4 fragColor;

const float HALO_DISC = 0.028;   // как в nvg.fsh / nvg_pool.fsh
const vec3 SIGMA = vec3(1.4, 4.0, 10.0);   // в ячейках сетки
const int R = 30;                            // 3σ широкого
const vec3 S = vec3(3.5093, 10.0265, 25.0092);   // сумма весов ядра на [-R, R]

vec3 energy(ivec2 t) {
    vec4 c = texelFetch(DiffuseSampler, t, 0);
    if (First < 0.5) return c.rgb * c.rgb * S;   // сумма первого прохода
    // доля ячейки под источником: радиус светлого (a — в долях диска ореола) → площадь круга / площадь ячейки
    float r = c.a * HALO_DISC * InSize.y;
    float cover = clamp(3.14159265 * r * r, 0.0, 1.0);
    // даже точечный далёкий фонарь светит заметно (трубка усиливает его до насыщения)
    float e = c.r * (0.3 + 0.7 * cover);
    return vec3(e);
}

void main() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    ivec2 lim = ivec2(InSize) - 1;
    ivec2 d = ivec2(Dir);
    vec3 acc = vec3(0.0);
    for (int i = -R; i <= R; i++) {
        ivec2 t = at + d * i;
        if (t.x < 0 || t.y < 0 || t.x > lim.x || t.y > lim.y) continue;   // за кадром света нет
        float fi = float(i);
        vec3 w = exp(-fi * fi / (2.0 * SIGMA * SIGMA));
        acc += energy(t) * w;
    }
    fragColor = vec4(sqrt(clamp(acc / (First > 0.5 ? S : S * S), 0.0, 1.0)), 1.0);
}
