#version 450
// A rectangle that shows the garden, or its softened copy, from the same instances as every other quad.
layout(push_constant) uniform Pc { vec2 viewport_dp; float scale; uint flags; } pc;
layout(location = 0) in vec4 in_rect;
layout(location = 1) in vec4 in_clip;
layout(location = 2) in vec4 in_uv;
layout(location = 4) in vec4 in_tint;
layout(location = 8) in vec4 in_clip_radii;
layout(location = 0) out vec2 v_pt;
layout(location = 1) out vec2 v_uv;
layout(location = 2) flat out vec4 v_clip;
layout(location = 3) flat out vec4 v_clip_radii;
layout(location = 4) flat out float v_alpha;
const vec2 corners[6] = vec2[6](vec2(0,0), vec2(1,0), vec2(0,1), vec2(1,0), vec2(1,1), vec2(0,1));
void main() {
    vec2 c = corners[gl_VertexIndex];
    vec2 pt = in_rect.xy + c * in_rect.zw;
    v_pt = pt;
    v_uv = mix(in_uv.xy, in_uv.zw, c);
    v_clip = in_clip;
    v_clip_radii = in_clip_radii;
    v_alpha = in_tint.a;
    vec2 ndc = pt / max(pc.viewport_dp, vec2(1.0)) * 2.0 - 1.0;
    uint rot = pc.flags & 3u;
    if (rot == 1u) ndc = vec2(-ndc.y, ndc.x);
    else if (rot == 2u) ndc = -ndc;
    else if (rot == 3u) ndc = vec2(ndc.y, -ndc.x);
    gl_Position = vec4(ndc, 0.0, 1.0);
}
