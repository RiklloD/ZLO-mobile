// The garden as a picture: what the app asks to have painted, kept beside the uploaded images. The app fills it
// on the view's own thread (`blood_ui_shader_paint`); whichever renderer shows the next frame paints it on the way.
// It outlives a renderer, so a new surface paints the whole picture again without asking the app.
#pragma once

#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

// Two images past the uploaded ones: the garden, and the garden as smoked glass shows it.
#define ANDROID_SCENE_IMAGE 1025u
#define ANDROID_SCENE_SOFT  1026u
#define ANDROID_SCENE_BLOCK 64u
#define ANDROID_SCENE_TILES 4096u

typedef struct AndroidScene {
    float block[ANDROID_SCENE_BLOCK];
    uint8_t *data;
    uint32_t data_w, data_h, w, h;
    // A byte a tile of what is due, row by row. `whole`: all of it is.
    uint8_t part[ANDROID_SCENE_TILES];
    uint32_t part_n, columns;
    bool whole;
    // How bright and how colourful the glass lets the garden through, and how far down the garden is seen past what lies
    // over it: below that, 0 to 1 of its height, only the glass shows it.
    float glass[2], seen, painted;
    // Paintings asked for, and the last one that was handed to the GPU.
    uint64_t asked, done;
    // What a million pixels of it take, in nanoseconds; 0 where the GPU does not say.
    uint64_t took;
} AndroidScene;

static inline uint32_t android_scene_put(AndroidScene *s, uint32_t w, uint32_t h, const float *block, uint64_t block_n,
    const uint8_t *data, uint64_t data_len, uint32_t dw, uint32_t dh, const uint8_t *part, uint64_t part_n, uint64_t columns) {
    if (!w || !h || w > 8192u || h > 8192u || !block || !block_n || block_n > ANDROID_SCENE_BLOCK) return 0;
    if (!data || !dw || !dh || dw > 4096u || dh > 4096u || (uint64_t)dw * dh * 4u > data_len) return 0;
    if (!s->data || s->data_w != dw || s->data_h != dh) {
        uint8_t *room = malloc((size_t)dw * dh * 4u);
        if (!room) return 0;
        free(s->data);
        s->data = room;
        s->data_w = dw;
        s->data_h = dh;
        s->whole = true;
    }
    bool some = part && part_n && part_n <= ANDROID_SCENE_TILES && columns && part_n % columns == 0 && s->w == w && s->h == h && s->asked;
    bool waits = s->asked != s->done;
    if (!some) s->whole = true;
    else if (!waits) {
        s->whole = false;
        memcpy(s->part, part, part_n);
    } else if (!s->whole && s->part_n == part_n && s->columns == columns) {
        for (uint64_t i = 0; i < part_n; i++) s->part[i] |= part[i];
    } else s->whole = true;
    s->part_n = some ? (uint32_t)part_n : 0u;
    s->columns = some ? (uint32_t)columns : 0u;
    memset(s->block, 0, sizeof(s->block));
    memcpy(s->block, block, block_n * sizeof(float));
    memcpy(s->data, data, (size_t)dw * dh * 4u);
    s->w = w;
    s->h = h;
    s->asked++;
    return ANDROID_SCENE_IMAGE;
}

// More of it comes into sight than was painted: it is due again as it stands.
static inline void android_scene_see(AndroidScene *s, float seen) {
    s->seen = seen < 0.02f ? 0.02f : seen > 1.0f ? 1.0f : seen;
    if (s->asked && s->asked == s->done && s->seen > s->painted + 0.001f) { s->whole = true; s->asked++; }
}

static inline void android_scene_free(AndroidScene *s) {
    free(s->data);
    *s = (AndroidScene){0};
}
