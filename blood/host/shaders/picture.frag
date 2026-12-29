#version 450
layout(push_constant) uniform Pc { vec2 viewport_dp; float scale; uint flags; } pc;
layout(set = 0, binding = 0) uniform sampler2D picture;
layout(location = 0) in vec2 v_pt;
layout(location = 1) in vec2 v_uv;
layout(location = 2) flat in vec4 v_clip;
layout(location = 3) flat in vec4 v_clip_radii;
layout(location = 4) flat in float v_alpha;
layout(location = 0) out vec4 out_color;

// A rounded clip, one radius a corner (top left, top right, bottom right, bottom left).
float inside(vec4 c, vec4 cr, vec2 p, float aa) {
    if (all(equal(c, vec4(0.0)))) return 1.0;
    vec2 lo = c.xy, hi = c.xy + c.zw;
    if (any(lessThan(p, lo)) || any(greaterThan(p, hi))) return 0.0;
    vec2 mid = (lo + hi) * 0.5;
    float r = p.y < mid.y ? (p.x < mid.x ? cr.x : cr.y) : (p.x < mid.x ? cr.w : cr.z);
    if (r <= 0.01) return 1.0;
    vec2 q = abs(p - mid) - (c.zw * 0.5 - vec2(r));
    float d = length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - r;
    return clamp(0.5 - d / (2.0 * aa), 0.0, 1.0);
}
void main() {
    float a = inside(v_clip, v_clip_radii, v_pt, 0.5 / max(pc.scale, 1.0)) * v_alpha;
    if (a <= 0.0005) discard;
    vec3 c = texture(picture, v_uv).rgb;
    if ((pc.flags & 4u) != 0u) c = mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-6)), vec3(1.0 / 2.4)) - 0.055, greaterThan(c, vec3(0.0031308)));
    out_color = vec4(c * a, a);
}
