"""Writes the shaders of the garden as words of SPIR-V: ZLO's own scene (WGSL, by naga) and the three beside it (GLSL)."""
import pathlib, struct, subprocess, sys, tempfile
zlo, here, out, naga, tools = (pathlib.Path(a) for a in sys.argv[1:6])
VERTEX = """struct UiShaderOut { @builtin(position) pos: vec4<f32>, @location(0) uv: vec2<f32> };
@vertex fn ui_shader_vs(@builtin(vertex_index) i: u32) -> UiShaderOut {
    let p = vec2<f32>(f32((i << 1u) & 2u), f32(i & 2u));
    return UiShaderOut(vec4<f32>(p.x * 2.0 - 1.0, 1.0 - p.y * 2.0, 0.0, 1.0), p);
}
"""
def run(*a): subprocess.run([str(x) for x in a], check=True)
def words(name, spv):
    n = struct.unpack(f"<{len(spv) // 4}I", spv)
    return f"static const uint32_t {name}[] = {{\n" + "\n".join("    " + ", ".join(f"0x{w:08x}u" for w in n[i:i + 8]) + "," for i in range(0, len(n), 8)) + "\n};\n"
with tempfile.TemporaryDirectory() as t:
    t = pathlib.Path(t)
    (t / "scene.wgsl").write_text(VERTEX + (zlo / "prelude.wgsl").read_text() + (zlo / "orrery.wgsl").read_text())
    run(naga, t / "scene.wgsl", t / "scene.spv")
    run(tools / "spirv-val", "--target-env", "vulkan1.1", t / "scene.spv")
    text = "// Made by spirv.py. Do not edit.\n#pragma once\n#include <stdint.h>\n" + words("scene_spv", (t / "scene.spv").read_bytes())
    for f in ("picture.vert", "picture.frag", "soft.vert", "soft.frag"):
        run(tools / "glslc", "--target-env=vulkan1.1", "-O", here / "shaders" / f, "-o", t / f)
        text += words(f.replace(".", "_") + "_spv", (t / f).read_bytes())
out.write_text(text)
