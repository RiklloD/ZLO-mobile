// What a renderer holds of the garden (`scene_vk.inc`).
#pragma once
#include <stdatomic.h>
#include <stdio.h>

typedef struct ScenePicture {
    VkImage image;
    VkDeviceMemory memory;
    VkImageView view;
    VkFramebuffer fb;
    VkDescriptorSet set;
    uint32_t w, h;
} ScenePicture;

typedef struct ScenePass { float dir[2], grade[2]; uint32_t kind; } ScenePass;

typedef struct VkScene {
    atomic_uint state;
    bool tried, threaded, any, sent, sent_whole;
    // The pixels a frame on its way painted, when it painted all of them.
    uint64_t timed[2];
    pthread_t thread;
    VkRenderPass fresh, over;
    VkSampler sampler;
    VkDescriptorSetLayout numbers_layout, look_layout;
    VkDescriptorPool pool;
    // One a frame on its way, and one for a still.
    VkDescriptorSet sets[3], small[2], numbers;
    VkPipelineLayout garden_layout, soft_layout, picture_layout;
    VkPipeline garden, soft, picture;
    VkFormat picture_for;
    VkBuffer room;
    VkDeviceMemory room_memory;
    uint8_t *mapped;
    ScenePicture data, garden_pic, soft_a, soft_b;
    VkQueryPool clock;
    double tick;
    uint64_t sent_no;
    float sent_seen;
    // How much of the picture is in use: it is as large as the screen, and painted smaller while the camera flies.
    uint32_t used_w, used_h;
} VkScene;
