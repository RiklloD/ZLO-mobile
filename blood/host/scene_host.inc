// The app's side of the garden's picture (`scene.h`), as `pkg/ui/ui_shader.h` has it for the desktop's hosts, and
// two calls of the phone's own. Included by native_activity.c.
uint32_t blood_android_scene_state(BloodAndroidRenderer *r);
bool blood_android_scene_still(BloodAndroidRenderer *r, const float *block, uint64_t block_n, const uint8_t *data, uint64_t data_len, uint32_t side, uint8_t *out);

BLOOD_ANDROID_EXPORT uint64_t blood_ui_shader_state(uint64_t host, uint64_t slot) {
    BloodAndroidHost *s = blood_android_borrow_lookup_pinned(host);
    if (!s) return 0;
    uint64_t state = slot == 0 && s->has_renderer ? blood_android_scene_state(s->renderer) : 0;
    (void)blood_android_unpin(s);
    return state;
}

BLOOD_ANDROID_EXPORT uint64_t blood_ui_shader_paint(uint64_t host, uint64_t slot, uint64_t image, uint64_t w, uint64_t h, const float *block, uint64_t block_n,
    const uint8_t *data, uint64_t data_len, uint64_t data_w, uint64_t data_h, const uint8_t *part, uint64_t part_n, uint64_t columns) {
    (void)image;
    if (slot != 0 || w > 8192 || h > 8192 || data_w > 4096 || data_h > 4096) return 0;
    BloodAndroidHost *s = blood_android_borrow_lookup_pinned(host);
    if (!s) return 0;
    uint64_t id = android_scene_put(&s->images.scene, (uint32_t)w, (uint32_t)h, block, block_n, data, data_len, (uint32_t)data_w, (uint32_t)data_h, part, part_n, columns);
    (void)blood_android_unpin(s);
    return id;
}

// How the glass lets the garden through and how far down it is seen past what lies over it. Answers what a million pixels
// of it take on the GPU, in nanoseconds, or 0.
BLOOD_ANDROID_EXPORT uint64_t zlo_scene_glass(uint64_t host, float bright, float colour, float seen) {
    BloodAndroidHost *s = blood_android_borrow_lookup_pinned(host);
    if (!s) return 0;
    s->images.scene.glass[0] = bright;
    s->images.scene.glass[1] = colour;
    android_scene_see(&s->images.scene, seen);
    uint64_t took = s->images.scene.took;
    (void)blood_android_unpin(s);
    return took;
}

// Paints a picture of its own and keeps it as an uploaded image, cut to a disc; its id, or 0.
BLOOD_ANDROID_EXPORT uint64_t zlo_scene_still(uint64_t host, uint64_t image, uint64_t side, const float *block, uint64_t block_n, const uint8_t *data, uint64_t data_len) {
    if (!side || side > 512) return 0;
    BloodAndroidHost *s = blood_android_borrow_lookup_pinned(host);
    if (!s) return 0;
    uint64_t id = 0;
    uint8_t *px = malloc((size_t)side * side * 4u);
    if (px && s->has_renderer && blood_android_scene_still(s->renderer, block, block_n, data, data_len, (uint32_t)side, px)) {
        float half = (float)side * 0.5f;
        for (uint64_t y = 0; y < side; y++) for (uint64_t x = 0; x < side; x++) {
            float dx = (float)x + 0.5f - half, dy = (float)y + 0.5f - half, in = half - 0.5f - sqrtf(dx * dx + dy * dy);
            px[(y * side + x) * 4 + 3] = in >= 0.5f ? 255 : in <= -0.5f ? 0 : (uint8_t)((in + 0.5f) * 255.0f);
        }
        id = android_image_put(&s->images, image, px, side * side * 4u, side, side);
    }
    free(px);
    (void)blood_android_unpin(s);
    return id;
}
