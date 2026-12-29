#version 450
// The garden through smoked glass: a small painting of it, blurred across and then down.
layout(push_constant) uniform Pass { vec2 dir; vec2 grade; uint kind; } pass;
layout(set = 0, binding = 0) uniform sampler2D from;
layout(location = 0) in vec2 uv;
layout(location = 0) out vec4 out_color;
void main() {
    // A bell of sigma 4.6 pixels, two of them in each look.
    vec3 sum = texture(from, uv).rgb * 0.0867;
    const float at[5] = float[5](1.4824, 3.4592, 5.4364, 7.4139, 9.3919);
    const float w[5] = float[5](0.1640, 0.1292, 0.0843, 0.0456, 0.0204);
    float all = 0.0867;
    for (int i = 0; i < 5; i++) {
        sum += (texture(from, uv + pass.dir * at[i]).rgb + texture(from, uv - pass.dir * at[i]).rgb) * w[i];
        all += 2.0 * w[i];
    }
    vec3 c = sum / all;
    if (pass.kind == 2u) {
        float grey = dot(c, vec3(0.2126, 0.7152, 0.0722));
        c = max(mix(vec3(grey), c, pass.grade.y), vec3(0.0)) * pass.grade.x;
    }
    out_color = vec4(c, 1.0);
}
