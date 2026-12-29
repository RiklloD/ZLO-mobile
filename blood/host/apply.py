"""Puts the garden's picture into the Android host of Blood's `ui`. Every place it touches is named here; one that moved
stops the build."""
import pathlib, sys
host = pathlib.Path(sys.argv[1])
def edit(name, *changes):
    f = host / name
    t = f.read_text()
    for old, new in changes:
        if t.count(old) != 1: sys.exit(f"{name}: found {t.count(old)} times, not once:\n{old}")
        t = t.replace(old, new)
    f.write_text(t)
edit("image_store.h",
    ("#include <string.h>\n", '#include <string.h>\n\n#include "scene.h"\n'),
    ("    uint64_t generation;\n} AndroidImages;", "    uint64_t generation;\n    AndroidScene scene;\n} AndroidImages;"))
edit("native_activity.c",
    ("BLOOD_ANDROID_EXPORT uint64_t blood_ui_font_metrics(\n", '#include "scene_host.inc"\n\nBLOOD_ANDROID_EXPORT uint64_t blood_ui_font_metrics(\n'),
    ("android_image_release(&host->images, id);\n            free(host);", "android_image_release(&host->images, id);\n            android_scene_free(&host->images.scene);\n            free(host);"))
edit("vulkan_android.c",
    ('#include "vulkan_text_android.h"\n', '#include "vulkan_text_android.h"\n#include "scene_vk.h"\n'),
    ("    X(CmdPipelineBarrier) X(CmdCopyBufferToImage) X(CmdBindDescriptorSets)\n",
     "    X(CmdPipelineBarrier) X(CmdCopyBufferToImage) X(CmdBindDescriptorSets) \\\n    X(CreateQueryPool) X(DestroyQueryPool) X(GetQueryPoolResults) X(CmdResetQueryPool) X(CmdWriteTimestamp) \\\n"
     "    X(CreatePipelineCache) X(DestroyPipelineCache) X(GetPipelineCacheData) X(CmdCopyImageToBuffer)\n"),
    ("struct BloodAndroidRenderer {\n    Card card;\n", "struct BloodAndroidRenderer {\n    Card card;\n    VkScene scene;\n"),
    ("// Caller must ensure the device is idle (or lost) before calling.\nstatic void vk_destroy_swapchain(", '#include "scene_vk.inc"\n\n// Caller must ensure the device is idle (or lost) before calling.\nstatic void vk_destroy_swapchain('),
    ("    uint32_t counts[DRAW_TYPES][BLOOD_VK_TEXT_BUCKETS];\n} VkDraws;",
     "    uint32_t counts[DRAW_TYPES][BLOOD_VK_TEXT_BUCKETS];\n    // The instances that show the garden, in order, and which of its two pictures.\n    uint32_t scenes, scene_at[16], scene_id[16];\n} VkDraws;"),
    ("        if (!r->images || !m->image || m->image > ANDROID_IMAGE_SLOTS) continue;\n",
     "        if (m->image == ANDROID_SCENE_IMAGE || m->image == ANDROID_SCENE_SOFT) {\n"
     "            if (draws->scenes == 16u) continue;\n"
     "            draws->scene_at[draws->scenes] = n;\n"
     "            draws->scene_id[draws->scenes++] = m->image;\n"
     "            VkQuadGpu *g = &dst[n++];\n"
     "            *g = (VkQuadGpu){ .meta = { 103 } };\n"
     "            memcpy(g->rect, &m->rect, sizeof(g->rect));\n"
     "            scene_place(r, m->image, g->rect, g->radii);\n"
     "            vk_unpack_f16x4(g->fill, &m->tint);\n"
     "            if (m->flags & UI_FLAG_CLIP_INDEX) vk_set_clip(g, clips, m->flags >> 16);\n"
     "            else memcpy(g->clip, &m->clip, sizeof(g->clip));\n"
     "            draws->counts[IMAGE][(i < base ? 0 : 256) + ui_draw_band(m->flags)]++;\n"
     "            continue;\n"
     "        }\n"
     "        if (!r->images || !m->image || m->image > ANDROID_IMAGE_SLOTS) continue;\n"),
    ("    float s = (isfinite(r->scale) && r->scale > 0.0f) ? r->scale : 1.0f;\n    CardRange range = {0};\n",
     "    scene_record(r, f->cmd_buf, frame_idx);\n    float s = (isfinite(r->scale) && r->scale > 0.0f) ? r->scale : 1.0f;\n    CardRange range = {0};\n"),
    ("        uint32_t bound = 0u, t_off = 0u;\n", "        uint32_t bound = 0u, t_off = 0u, scene_next = 0u;\n"),
    ("                uint32_t count = draws->counts[type][b];\n                if (!count) continue;\n",
     "                for (uint32_t left = draws->counts[type][b], count; left; left -= count) {\n"
     "                count = left;\n"
     "                // The garden has a pipeline of its own: what lies before it in the band is drawn first, then it, then the rest.\n"
     "                if (type == IMAGE) {\n"
     "                    while (scene_next < draws->scenes && draws->scene_at[scene_next] < first[type]) scene_next++;\n"
     "                    uint32_t at = scene_next < draws->scenes ? draws->scene_at[scene_next] : UINT32_MAX;\n"
     "                    if (at == first[type]) {\n"
     "                        const ScenePicture *look = scene_shows(r, draws->scene_id[scene_next]);\n"
     "                        if (look && look->set && scene_picture_ready(r)) {\n"
     "                            r->vk.CmdBindPipeline(f->cmd_buf, VK_PIPELINE_BIND_POINT_GRAPHICS, r->scene.picture);\n"
     "                            r->vk.CmdPushConstants(f->cmd_buf, r->scene.picture_layout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0u, sizeof(pc), &pc);\n"
     "                            r->vk.CmdBindVertexBuffers(f->cmd_buf, 0u, 1u, &f->vb, &off);\n"
     "                            r->vk.CmdBindDescriptorSets(f->cmd_buf, VK_PIPELINE_BIND_POINT_GRAPHICS, r->scene.picture_layout, 0, 1, &look->set, 0, NULL);\n"
     "                            r->vk.CmdDraw(f->cmd_buf, 6u, 1u, 0u, at);\n"
     "                            bound = 0u;\n"
     "                        }\n"
     "                        first[type]++;\n"
     "                        count = 1u;\n"
     "                        continue;\n"
     "                    }\n"
     "                    if (at < first[type] + count) count = at - first[type];\n"
     "                }\n"),
    ("type == TRIANGLE ? 3 : 6, count, 0, first[type]);\n                first[type] += count;\n", "type == TRIANGLE ? 3 : 6, count, 0, first[type]);\n                first[type] += count;\n                }\n"),
    ("    if (rc != VK_SUCCESS) { vk_note_err(r, rc); goto drop; }\n    if ((r->surface_lost ||", "    if (rc != VK_SUCCESS) { vk_note_err(r, rc); goto drop; }\n    scene_read_clock(r, r->frame_index);\n    if ((r->surface_lost ||"),
    ("    r->card.content = r->card.pending;\n", "    r->card.content = r->card.pending;\n    scene_settle(r, r->frame_index, false);\n"),
    ("drop:\n    if (!r->device_lost) r->dropped_frames++;\n", "drop:\n    scene_settle(r, r->frame_index, true);\n    if (!r->device_lost) r->dropped_frames++;\n"),
    ("            r->text_pass = NULL;\n            vk_destroy_swapchain(r);\n", "            r->text_pass = NULL;\n            scene_destroy(r);\n            vk_destroy_swapchain(r);\n"))
