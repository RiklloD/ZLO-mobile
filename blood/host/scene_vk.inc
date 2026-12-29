// The garden in Vulkan (`scene.h`): painted into a picture of its own on the way to the frame that shows it, then
// made small and blurred for the glass that lies over it. Included by vulkan_android.c, whose dispatch it uses.
//
// One command buffer holds it all, so nothing here waits: the barriers of the render passes keep a painting behind the
// frames that still read the picture. The garden's pipeline takes a phone's driver a moment and is made on a thread.
#include "scene_spv.h"

#define SCENE_CHECK(call) do { rc = (call); if (rc != VK_SUCCESS) goto fail; } while (0)
enum { SCENE_NONE = 0, SCENE_MAKING = 1, SCENE_READY = 2, SCENE_REFUSED = 3 };
#define SCENE_FORMAT VK_FORMAT_R8G8B8A8_SRGB

static char g_scene_cache[512];
// Where the driver's work on the pipeline is kept between two starts.
BLOOD_ANDROID_EXPORT void blood_android_scene_cache(const char *path) { snprintf(g_scene_cache, sizeof(g_scene_cache), "%s", path ? path : ""); }

static uint32_t scene_memory(const BloodAndroidRenderer *r, uint32_t bits, VkMemoryPropertyFlags want) {
    for (uint32_t i = 0; i < r->mem_props.memoryTypeCount; i++)
        if ((bits & (1u << i)) && (r->mem_props.memoryTypes[i].propertyFlags & want) == want) return i;
    return UINT32_MAX;
}

static void scene_drop_picture(BloodAndroidRenderer *r, ScenePicture *p) {
    if (p->fb) r->vk.DestroyFramebuffer(r->device, p->fb, NULL);
    if (p->view) r->vk.DestroyImageView(r->device, p->view, NULL);
    if (p->image) r->vk.DestroyImage(r->device, p->image, NULL);
    if (p->memory) r->vk.FreeMemory(r->device, p->memory, NULL);
    VkDescriptorSet set = p->set;
    *p = (ScenePicture){ .set = set };
}

// `pass` none: a picture that is only copied into.
static bool scene_make_picture(BloodAndroidRenderer *r, ScenePicture *p, uint32_t w, uint32_t h, VkImageUsageFlags usage, VkRenderPass pass) {
    VkResult rc;
    VkImageCreateInfo ici = { .sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, .imageType = VK_IMAGE_TYPE_2D, .format = SCENE_FORMAT,
        .extent = { w, h, 1 }, .mipLevels = 1, .arrayLayers = 1, .samples = VK_SAMPLE_COUNT_1_BIT, .usage = usage };
    SCENE_CHECK(r->vk.CreateImage(r->device, &ici, NULL, &p->image));
    VkMemoryRequirements req;
    r->vk.GetImageMemoryRequirements(r->device, p->image, &req);
    uint32_t type = scene_memory(r, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (type == UINT32_MAX) type = scene_memory(r, req.memoryTypeBits, 0);
    VkMemoryAllocateInfo mai = { .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = req.size, .memoryTypeIndex = type };
    SCENE_CHECK(r->vk.AllocateMemory(r->device, &mai, NULL, &p->memory));
    SCENE_CHECK(r->vk.BindImageMemory(r->device, p->image, p->memory, 0));
    VkImageViewCreateInfo vci = { .sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO, .image = p->image, .viewType = VK_IMAGE_VIEW_TYPE_2D,
        .format = SCENE_FORMAT, .subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 } };
    SCENE_CHECK(r->vk.CreateImageView(r->device, &vci, NULL, &p->view));
    if (pass) {
        VkFramebufferCreateInfo fci = { .sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO, .renderPass = pass, .attachmentCount = 1,
            .pAttachments = &p->view, .width = w, .height = h, .layers = 1 };
        SCENE_CHECK(r->vk.CreateFramebuffer(r->device, &fci, NULL, &p->fb));
    }
    p->w = w;
    p->h = h;
    if (p->set) {
        VkDescriptorImageInfo look = { r->scene.sampler, p->view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL };
        VkWriteDescriptorSet write = { .sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = p->set, .descriptorCount = 1,
            .descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, .pImageInfo = &look };
        r->vk.UpdateDescriptorSets(r->device, 1, &write, 0, NULL);
    }
    return true;
fail:
    vk_note_err(r, rc);
    scene_drop_picture(r, p);
    return false;
}

// `over` keeps what is in the picture: only some of it is painted.
static VkRenderPass scene_pass(BloodAndroidRenderer *r, bool over) {
    VkAttachmentDescription att = { .format = SCENE_FORMAT, .samples = VK_SAMPLE_COUNT_1_BIT,
        .loadOp = over ? VK_ATTACHMENT_LOAD_OP_LOAD : VK_ATTACHMENT_LOAD_OP_DONT_CARE, .storeOp = VK_ATTACHMENT_STORE_OP_STORE,
        .stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE, .stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE,
        .initialLayout = over ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED, .finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL };
    VkAttachmentReference ref = { .layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL };
    VkSubpassDescription sub = { .pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS, .colorAttachmentCount = 1, .pColorAttachments = &ref };
    VkSubpassDependency deps[2] = {
        { .srcSubpass = VK_SUBPASS_EXTERNAL, .srcStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
          .dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, .srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
          .dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT },
        { .dstSubpass = VK_SUBPASS_EXTERNAL, .srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
          .dstStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT, .srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
          .dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT },
    };
    VkRenderPassCreateInfo ci = { .sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO, .attachmentCount = 1, .pAttachments = &att,
        .subpassCount = 1, .pSubpasses = &sub, .dependencyCount = 2, .pDependencies = deps };
    VkRenderPass pass = VK_NULL_HANDLE;
    VkResult rc = r->vk.CreateRenderPass(r->device, &ci, NULL, &pass);
    if (rc != VK_SUCCESS) { vk_note_err(r, rc); return VK_NULL_HANDLE; }
    return pass;
}

typedef struct SceneStage { const uint32_t *code; size_t size; const char *entry; } SceneStage;

static VkResult scene_pipeline(const BloodVkDispatch *vk, VkDevice d, VkPipelineCache cache, SceneStage v, SceneStage f, VkPipelineLayout layout,
    VkRenderPass pass, bool quads, VkPipeline *out) {
    VkShaderModule mods[2] = { VK_NULL_HANDLE, VK_NULL_HANDLE };
    VkShaderModuleCreateInfo mv = { .sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = v.size, .pCode = v.code };
    VkShaderModuleCreateInfo mf = { .sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO, .codeSize = f.size, .pCode = f.code };
    VkResult rc = vk->CreateShaderModule(d, &mv, NULL, &mods[0]);
    if (rc == VK_SUCCESS) rc = vk->CreateShaderModule(d, &mf, NULL, &mods[1]);
    if (rc == VK_SUCCESS) {
        VkPipelineShaderStageCreateInfo stages[2] = {
            { .sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_VERTEX_BIT, .module = mods[0], .pName = v.entry },
            { .sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage = VK_SHADER_STAGE_FRAGMENT_BIT, .module = mods[1], .pName = f.entry },
        };
        VkVertexInputBindingDescription binding = { 0, sizeof(VkQuadGpu), VK_VERTEX_INPUT_RATE_INSTANCE };
        VkVertexInputAttributeDescription attrs[5] = {
            { 0, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(VkQuadGpu, rect) }, { 1, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(VkQuadGpu, clip) },
            { 2, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(VkQuadGpu, radii) }, { 4, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(VkQuadGpu, fill) },
            { 8, 0, VK_FORMAT_R32G32B32A32_SFLOAT, offsetof(VkQuadGpu, clip_radii) },
        };
        VkPipelineVertexInputStateCreateInfo vi = { .sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO };
        if (quads) { vi.vertexBindingDescriptionCount = 1; vi.pVertexBindingDescriptions = &binding; vi.vertexAttributeDescriptionCount = 5; vi.pVertexAttributeDescriptions = attrs; }
        VkPipelineInputAssemblyStateCreateInfo ia = { .sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO, .topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST };
        VkPipelineViewportStateCreateInfo vp = { .sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO, .viewportCount = 1, .scissorCount = 1 };
        VkPipelineRasterizationStateCreateInfo rs = { .sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO, .polygonMode = VK_POLYGON_MODE_FILL, .cullMode = VK_CULL_MODE_NONE, .lineWidth = 1.0f };
        VkPipelineMultisampleStateCreateInfo ms = { .sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO, .rasterizationSamples = VK_SAMPLE_COUNT_1_BIT };
        VkPipelineColorBlendAttachmentState att = { .blendEnable = quads, .srcColorBlendFactor = VK_BLEND_FACTOR_ONE, .dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,
            .srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE, .dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA, .colorWriteMask = 15 };
        VkPipelineColorBlendStateCreateInfo bl = { .sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO, .attachmentCount = 1, .pAttachments = &att };
        VkDynamicState moves[2] = { VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR };
        VkPipelineDynamicStateCreateInfo dy = { .sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO, .dynamicStateCount = 2, .pDynamicStates = moves };
        VkGraphicsPipelineCreateInfo ci = { .sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO, .stageCount = 2, .pStages = stages, .pVertexInputState = &vi,
            .pInputAssemblyState = &ia, .pViewportState = &vp, .pRasterizationState = &rs, .pMultisampleState = &ms, .pColorBlendState = &bl, .pDynamicState = &dy,
            .layout = layout, .renderPass = pass };
        rc = vk->CreateGraphicsPipelines(d, cache, 1, &ci, NULL, out);
        if (rc != VK_SUCCESS) *out = VK_NULL_HANDLE;
    }
    for (int i = 0; i < 2; i++) if (mods[i]) vk->DestroyShaderModule(d, mods[i], NULL);
    return rc;
}

static void *scene_compile(void *arg) {
    BloodAndroidRenderer *r = arg;
    VkScene *s = &r->scene;
    void *had = NULL;
    size_t n = 0;
    FILE *f = g_scene_cache[0] ? fopen(g_scene_cache, "rb") : NULL;
    if (f) {
        if (fseek(f, 0, SEEK_END) == 0 && ftell(f) > 0 && ftell(f) < 8 * 1024 * 1024) {
            n = (size_t)ftell(f);
            rewind(f);
            had = malloc(n);
            if (!had || fread(had, 1, n, f) != n) { free(had); had = NULL; n = 0; }
        }
        fclose(f);
    }
    VkPipelineCache cache = VK_NULL_HANDLE;
    // The driver looks at the head of what it is given and passes over what another one wrote.
    VkPipelineCacheCreateInfo cci = { .sType = VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO, .initialDataSize = n, .pInitialData = had };
    if (r->vk.CreatePipelineCache(r->device, &cci, NULL, &cache) != VK_SUCCESS) cache = VK_NULL_HANDLE;
    free(had);
    struct timespec t0 = {0}, t1 = {0};
    clock_gettime(CLOCK_MONOTONIC, &t0);
    VkResult rc = scene_pipeline(&r->vk, r->device, cache, (SceneStage){ scene_spv, sizeof(scene_spv), "ui_shader_vs" }, (SceneStage){ scene_spv, sizeof(scene_spv), "fs_main" },
        s->garden_layout, s->fresh, false, &s->garden);
    clock_gettime(CLOCK_MONOTONIC, &t1);
#if defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_INFO, "zlo-garden", "pipeline %d in %llu us, cache %zu", (int)rc, (unsigned long long)vk_elapsed_us(t0, t1), n);
#endif
    if (rc == VK_SUCCESS && cache && g_scene_cache[0]) {
        size_t now = 0;
        if (r->vk.GetPipelineCacheData(r->device, cache, &now, NULL) == VK_SUCCESS && now && now != n) {
            void *all = malloc(now);
            char part[sizeof(g_scene_cache) + 8];
            snprintf(part, sizeof(part), "%s.part", g_scene_cache);
            FILE *o = all && r->vk.GetPipelineCacheData(r->device, cache, &now, all) == VK_SUCCESS ? fopen(part, "wb") : NULL;
            if (o) {
                bool whole = fwrite(all, 1, now, o) == now;
                if (fclose(o) == 0 && whole) (void)rename(part, g_scene_cache);
            }
            free(all);
        }
    }
    if (cache) r->vk.DestroyPipelineCache(r->device, cache, NULL);
    atomic_store_explicit(&s->state, rc == VK_SUCCESS ? SCENE_READY : SCENE_REFUSED, memory_order_release);
    return NULL;
}

// The room for one painting's numbers: the block, then the picture of numbers.
#define SCENE_ROOM (512u + 128u * 85u * 4u)
#define SCENE_STILL BLOOD_VK_FRAMES
// A set for each frame's garden, for the still, and for each frame's small garden behind the glass.
#define SCENE_SETS (2 * BLOOD_VK_FRAMES + 1)
#define SCENE_SOFT_W 120u

static bool scene_begin(BloodAndroidRenderer *r) {
    VkScene *s = &r->scene;
    if (s->tried) return s->numbers != VK_NULL_HANDLE;
    s->tried = true;
    VkDevice d = r->device;
    VkResult rc = VK_SUCCESS;
    s->fresh = scene_pass(r, false);
    s->over = scene_pass(r, true);
    if (!s->fresh || !s->over) return false;
    VkSamplerCreateInfo sci = { .sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO, .magFilter = VK_FILTER_LINEAR, .minFilter = VK_FILTER_LINEAR,
        .addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE, .addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE, .addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE };
    SCENE_CHECK(r->vk.CreateSampler(d, &sci, NULL, &s->sampler));
    VkDescriptorSetLayoutBinding nb[2] = {
        { .binding = 0, .descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, .descriptorCount = 1, .stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT },
        { .binding = 1, .descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE, .descriptorCount = 1, .stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT },
    };
    VkDescriptorSetLayoutCreateInfo nl = { .sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount = 2, .pBindings = nb };
    SCENE_CHECK(r->vk.CreateDescriptorSetLayout(d, &nl, NULL, &s->numbers_layout));
    VkDescriptorSetLayoutBinding pb = { .binding = 0, .descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, .descriptorCount = 1, .stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT };
    VkDescriptorSetLayoutCreateInfo pl = { .sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount = 1, .pBindings = &pb };
    SCENE_CHECK(r->vk.CreateDescriptorSetLayout(d, &pl, NULL, &s->look_layout));
    VkDescriptorPoolSize sizes[3] = { { VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, SCENE_SETS }, { VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE, SCENE_SETS }, { VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 3 } };
    VkDescriptorPoolCreateInfo pci = { .sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, .maxSets = SCENE_SETS + 3, .poolSizeCount = 3, .pPoolSizes = sizes };
    SCENE_CHECK(r->vk.CreateDescriptorPool(d, &pci, NULL, &s->pool));
    VkPipelineLayoutCreateInfo gl = { .sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &s->numbers_layout };
    SCENE_CHECK(r->vk.CreatePipelineLayout(d, &gl, NULL, &s->garden_layout));
    VkPushConstantRange soft = { VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(ScenePass) };
    VkPipelineLayoutCreateInfo sl = { .sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &s->look_layout, .pushConstantRangeCount = 1, .pPushConstantRanges = &soft };
    SCENE_CHECK(r->vk.CreatePipelineLayout(d, &sl, NULL, &s->soft_layout));
    VkPushConstantRange quad = { VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(VkQuadPushConstants) };
    VkPipelineLayoutCreateInfo ql = { .sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount = 1, .pSetLayouts = &s->look_layout, .pushConstantRangeCount = 1, .pPushConstantRanges = &quad };
    SCENE_CHECK(r->vk.CreatePipelineLayout(d, &ql, NULL, &s->picture_layout));
    SCENE_CHECK(scene_pipeline(&r->vk, d, VK_NULL_HANDLE, (SceneStage){ soft_vert_spv, sizeof(soft_vert_spv), "main" }, (SceneStage){ soft_frag_spv, sizeof(soft_frag_spv), "main" }, s->soft_layout, s->fresh, false, &s->soft));

    VkBufferCreateInfo bci = { .sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = SCENE_ROOM * (SCENE_STILL + 1), .usage = VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT };
    SCENE_CHECK(r->vk.CreateBuffer(d, &bci, NULL, &s->room));
    VkMemoryRequirements req;
    r->vk.GetBufferMemoryRequirements(d, s->room, &req);
    VkMemoryAllocateInfo mai = { .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = req.size,
        .memoryTypeIndex = scene_memory(r, req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) };
    SCENE_CHECK(r->vk.AllocateMemory(d, &mai, NULL, &s->room_memory));
    SCENE_CHECK(r->vk.BindBufferMemory(d, s->room, s->room_memory, 0));
    void *at = NULL;
    SCENE_CHECK(r->vk.MapMemory(d, s->room_memory, 0, VK_WHOLE_SIZE, 0, &at));
    s->mapped = at;
    if (!scene_make_picture(r, &s->data, 128, 85, VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, VK_NULL_HANDLE)) return false;
    VkDescriptorSetLayout layouts[SCENE_SETS + 3];
    VkDescriptorSet sets[SCENE_SETS + 3];
    for (uint32_t i = 0; i < SCENE_SETS + 3; i++) layouts[i] = i < SCENE_SETS ? s->numbers_layout : s->look_layout;
    VkDescriptorSetAllocateInfo ai = { .sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, .descriptorPool = s->pool, .descriptorSetCount = SCENE_SETS + 3, .pSetLayouts = layouts };
    SCENE_CHECK(r->vk.AllocateDescriptorSets(d, &ai, sets));
    for (uint32_t i = 0; i < SCENE_SETS; i++) {
        bool small = i > SCENE_STILL;
        uint32_t slot = small ? i - SCENE_STILL - 1 : i;
        if (small) s->small[slot] = sets[i];
        else s->sets[slot] = sets[i];
        VkDescriptorBufferInfo b = { s->room, (VkDeviceSize)slot * SCENE_ROOM + (small ? 256 : 0), 256 };
        VkDescriptorImageInfo m = { VK_NULL_HANDLE, s->data.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL };
        VkWriteDescriptorSet w[2] = {
            { .sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = sets[i], .dstBinding = 0, .descriptorCount = 1, .descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, .pBufferInfo = &b },
            { .sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet = sets[i], .dstBinding = 1, .descriptorCount = 1, .descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE, .pImageInfo = &m },
        };
        r->vk.UpdateDescriptorSets(d, 2, w, 0, NULL);
    }
    s->garden_pic.set = sets[SCENE_SETS];
    s->soft_a.set = sets[SCENE_SETS + 1];
    s->soft_b.set = sets[SCENE_SETS + 2];
    // The GPU's own clock, where its queue has one.
    VkPhysicalDeviceProperties props;
    r->vk.GetPhysicalDeviceProperties(r->phys_device, &props);
    uint32_t qn = 0;
    r->vk.GetPhysicalDeviceQueueFamilyProperties(r->phys_device, &qn, NULL);
    VkQueueFamilyProperties *q = qn ? calloc(qn, sizeof(*q)) : NULL;
    if (q) {
        r->vk.GetPhysicalDeviceQueueFamilyProperties(r->phys_device, &qn, q);
        if (r->queue_family < qn && q[r->queue_family].timestampValidBits >= 32) s->tick = props.limits.timestampPeriod;
        free(q);
    }
    if (s->tick > 0) {
        VkQueryPoolCreateInfo qi = { .sType = VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO, .queryType = VK_QUERY_TYPE_TIMESTAMP, .queryCount = 2 * BLOOD_VK_FRAMES };
        if (r->vk.CreateQueryPool(d, &qi, NULL, &s->clock) != VK_SUCCESS) { s->clock = VK_NULL_HANDLE; s->tick = 0; }
    }
    s->numbers = s->sets[0];
    atomic_store_explicit(&s->state, SCENE_MAKING, memory_order_release);
    s->threaded = pthread_create(&s->thread, NULL, scene_compile, r) == 0;
    if (!s->threaded) (void)scene_compile(r);
    return true;
fail:
    vk_note_err(r, rc);
    s->numbers = VK_NULL_HANDLE;
    atomic_store_explicit(&s->state, SCENE_REFUSED, memory_order_release);
    return false;
}

uint32_t blood_android_scene_state(BloodAndroidRenderer *r) {
    if (!r || r->device_lost) return SCENE_NONE;
    (void)scene_begin(r);
    return atomic_load_explicit(&r->scene.state, memory_order_acquire);
}

// The block and the numbers of a painting go into `slot` of the room, and from there onto the GPU.
static void scene_send(BloodAndroidRenderer *r, VkCommandBuffer cmd, uint32_t slot, const float *block, const uint8_t *data) {
    VkScene *s = &r->scene;
    uint8_t *at = s->mapped + (size_t)slot * SCENE_ROOM;
    memcpy(at, block, ANDROID_SCENE_BLOCK * sizeof(float));
    // The same garden for the glass: vector 12 is the page in points, then its pixels a point.
    memcpy(at + 256, block, ANDROID_SCENE_BLOCK * sizeof(float));
    float small = (float)SCENE_SOFT_W / (block[48] > 1.0f ? block[48] : 1.0f);
    memcpy(at + 256 + 50 * sizeof(float), &small, sizeof(small));
    memcpy(at + 512, data, 128u * 85u * 4u);
    VkImageMemoryBarrier b = { .sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .oldLayout = VK_IMAGE_LAYOUT_UNDEFINED,
        .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .image = s->data.image, .subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 } };
    r->vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 0, NULL, 1, &b);
    VkBufferImageCopy copy = { .bufferOffset = (VkDeviceSize)slot * SCENE_ROOM + 512, .imageSubresource = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1 }, .imageExtent = { 128, 85, 1 } };
    r->vk.CmdCopyBufferToImage(cmd, s->room, s->data.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    b.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    b.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    b.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    b.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    r->vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, 0, NULL, 0, NULL, 1, &b);
}

// `w` by `h` of it are painted on, the topmost `to` rows.
static void scene_open(BloodAndroidRenderer *r, VkCommandBuffer cmd, VkRenderPass pass, const ScenePicture *p, uint32_t w, uint32_t h, uint32_t to) {
    VkRenderPassBeginInfo rp = { .sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO, .renderPass = pass, .framebuffer = p->fb, .renderArea = { .extent = { w, to } } };
    VkViewport vp = { 0, 0, (float)w, (float)h, 0, 1 };
    VkRect2D sc = { .extent = { w, to } };
    r->vk.CmdBeginRenderPass(cmd, &rp, VK_SUBPASS_CONTENTS_INLINE);
    r->vk.CmdSetViewport(cmd, 0, 1, &vp);
    r->vk.CmdSetScissor(cmd, 0, 1, &sc);
}

static void scene_soften(BloodAndroidRenderer *r, VkCommandBuffer cmd, const ScenePicture *from, const ScenePicture *to, ScenePass pass) {
    VkScene *s = &r->scene;
    scene_open(r, cmd, s->fresh, to, to->w, to->h, to->h);
    r->vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->soft);
    r->vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->soft_layout, 0, 1, &from->set, 0, NULL);
    r->vk.CmdPushConstants(cmd, s->soft_layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(pass), &pass);
    r->vk.CmdDraw(cmd, 3, 1, 0, 0);
    r->vk.CmdEndRenderPass(cmd);
}

static AndroidScene *scene_asked(const BloodAndroidRenderer *r) { return r->images ? (AndroidScene *)&r->images->scene : NULL; }

// Paints what is due at the head of a frame's commands.
static void scene_record(BloodAndroidRenderer *r, VkCommandBuffer cmd, uint32_t frame) {
    VkScene *s = &r->scene;
    AndroidScene *a = scene_asked(r);
    s->sent = false;
    if (!a || !a->asked || blood_android_scene_state(r) != SCENE_READY) return;
    if (a->asked == a->done && s->any) return;
    if (a->data_w != 128 || a->data_h != 85) return;
    bool whole = a->whole || !s->any || s->used_w != a->w || s->used_h != a->h;
    // The room is the screen's own, once: smaller paintings use a corner of it.
    uint32_t w = a->w > r->width_px ? a->w : r->width_px, h = a->h > r->height_px ? a->h : r->height_px;
    if (w > r->max_image_dim_2d || h > r->max_image_dim_2d) return;
    if (s->garden_pic.w < a->w || s->garden_pic.h < a->h || !s->garden_pic.image) {
        // Frames on their way may still show the picture that goes.
        if (s->garden_pic.image && r->vk.DeviceWaitIdle(r->device) != VK_SUCCESS) return;
        scene_drop_picture(r, &s->garden_pic);
        s->any = false;
        whole = true;
        VkImageUsageFlags use = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        if (!scene_make_picture(r, &s->garden_pic, w, h, use, s->fresh)) return;
        uint32_t sh = (uint32_t)((uint64_t)a->h * SCENE_SOFT_W / a->w);
        if (sh < 1) sh = 1;
        if (s->soft_a.h != sh) {
            scene_drop_picture(r, &s->soft_a);
            scene_drop_picture(r, &s->soft_b);
            if (!scene_make_picture(r, &s->soft_a, SCENE_SOFT_W, sh, use, s->fresh) || !scene_make_picture(r, &s->soft_b, SCENE_SOFT_W, sh, use, s->fresh)) return;
        }
    }
    float seen = a->seen > 0 ? a->seen : 1;
    uint32_t to = (uint32_t)ceilf((float)a->h * seen);
    if (to < 1) to = 1;
    if (to > a->h) to = a->h;
    if (s->clock) {
        r->vk.CmdResetQueryPool(cmd, s->clock, frame * 2, 2);
        r->vk.CmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, s->clock, frame * 2);
    }
    scene_send(r, cmd, frame, a->block, a->data);
    scene_open(r, cmd, whole ? s->fresh : s->over, &s->garden_pic, a->w, a->h, to);
    r->vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden);
    r->vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden_layout, 0, 1, &s->sets[frame], 0, NULL);
    if (whole) r->vk.CmdDraw(cmd, 3, 1, 0, 0);
    else {
        // The same triangle through a scissor for each run of tiles: a pixel comes out as it does when all is painted.
        uint32_t rows = a->part_n / a->columns;
        for (uint32_t y = 0; y < rows; y++) for (uint32_t x = 0; x < a->columns; x++) {
            if (!a->part[y * a->columns + x]) continue;
            uint32_t from = x;
            while (x < a->columns && a->part[y * a->columns + x]) x++;
            uint32_t x0 = (uint32_t)((uint64_t)from * a->w / a->columns), x1 = (uint32_t)(((uint64_t)x * a->w + a->columns - 1) / a->columns);
            uint32_t y0 = (uint32_t)((uint64_t)y * a->h / rows), y1 = (uint32_t)(((uint64_t)(y + 1) * a->h + rows - 1) / rows);
            if (x1 > a->w) x1 = a->w;
            if (y1 > to) y1 = to;
            if (y0 >= y1) continue;
            VkRect2D sc = { { (int32_t)x0, (int32_t)y0 }, { x1 - x0, y1 - y0 } };
            r->vk.CmdSetScissor(cmd, 0, 1, &sc);
            r->vk.CmdDraw(cmd, 3, 1, 0, 0);
        }
    }
    r->vk.CmdEndRenderPass(cmd);
    if (s->clock) r->vk.CmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, s->clock, frame * 2 + 1);
    // Behind the glass it is painted once more, small, and blurred across and down.
    scene_open(r, cmd, s->fresh, &s->soft_a, s->soft_a.w, s->soft_a.h, s->soft_a.h);
    r->vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden);
    r->vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden_layout, 0, 1, &s->small[frame], 0, NULL);
    r->vk.CmdDraw(cmd, 3, 1, 0, 0);
    r->vk.CmdEndRenderPass(cmd);
    scene_soften(r, cmd, &s->soft_a, &s->soft_b, (ScenePass){ { 1.0f / (float)s->soft_a.w, 0 }, { 1, 1 }, 1 });
    scene_soften(r, cmd, &s->soft_b, &s->soft_a, (ScenePass){ { 0, 1.0f / (float)s->soft_a.h }, { a->glass[0] > 0 ? a->glass[0] : 1, a->glass[1] > 0 ? a->glass[1] : 1 }, 2 });
    s->sent = true;
    s->sent_whole = whole;
    s->sent_no = a->asked;
    s->sent_seen = seen;
    s->used_w = a->w;
    s->used_h = a->h;
}

// The frame went out: what it painted is there. `lost`: it did not, and all of it is due again.
static void scene_settle(BloodAndroidRenderer *r, uint32_t frame, bool lost) {
    VkScene *s = &r->scene;
    if (!s->sent) return;
    s->sent = false;
    AndroidScene *a = scene_asked(r);
    if (lost || !a) { s->any = false; return; }
    s->any = true;
    s->timed[frame] = s->clock && s->sent_whole ? (uint64_t)((double)s->used_w * s->used_h * s->sent_seen) : 0;
    if (s->sent_whole) a->painted = s->sent_seen;
    else if (s->sent_seen < a->painted) a->painted = s->sent_seen;
    a->done = s->sent_no;
    a->whole = false;
}

static void scene_read_clock(BloodAndroidRenderer *r, uint32_t frame) {
    VkScene *s = &r->scene;
    uint64_t px = s->timed[frame];
    if (!s->clock || !px) return;
    s->timed[frame] = 0;
    uint64_t t[2] = {0};
    if (r->vk.GetQueryPoolResults(r->device, s->clock, frame * 2, 2, sizeof(t), t, sizeof(t[0]), VK_QUERY_RESULT_64_BIT) != VK_SUCCESS || t[1] <= t[0]) return;
    AndroidScene *a = scene_asked(r);
    if (a) a->took = (uint64_t)((double)(t[1] - t[0]) * s->tick * 1e6 / (double)px);
}

static const ScenePicture *scene_shows(const BloodAndroidRenderer *r, uint32_t image) {
    const VkScene *s = &r->scene;
    if (!s->any && !s->sent) return NULL;
    return image == ANDROID_SCENE_IMAGE ? &s->garden_pic : image == ANDROID_SCENE_SOFT ? &s->soft_a : NULL;
}

// Which part of the picture a rectangle of the page shows: the garden stands still behind the page, so whatever shows it,
// wherever it is, shows what is right behind it.
static void scene_place(const BloodAndroidRenderer *r, uint32_t image, const float rect[4], float uv[4]) {
    const VkScene *s = &r->scene;
    const AndroidScene *a = scene_asked(r);
    float px = r->scale > 0 ? r->scale : 1, w = (float)r->width_px / px, h = (float)r->height_px / px;
    float kx = 1, ky = 1;
    if (image == ANDROID_SCENE_IMAGE && s->garden_pic.w && a) {
        // A corner of the room, less half a pixel: what lies past it is from before.
        kx = ((float)a->w - 0.5f) / (float)s->garden_pic.w;
        ky = ((float)a->h - 0.5f) / (float)s->garden_pic.h;
    }
    uv[0] = rect[0] / w * kx;
    uv[1] = rect[1] / h * ky;
    uv[2] = (rect[0] + rect[2]) / w * kx;
    uv[3] = (rect[1] + rect[3]) / h * ky;
}

static bool scene_picture_ready(BloodAndroidRenderer *r) {
    VkScene *s = &r->scene;
    if (s->picture && s->picture_for == r->view_format) return true;
    if (s->picture) { (void)r->vk.DeviceWaitIdle(r->device); r->vk.DestroyPipeline(r->device, s->picture, NULL); s->picture = VK_NULL_HANDLE; }
    VkResult rc = scene_pipeline(&r->vk, r->device, VK_NULL_HANDLE, (SceneStage){ picture_vert_spv, sizeof(picture_vert_spv), "main" }, (SceneStage){ picture_frag_spv, sizeof(picture_frag_spv), "main" },
        s->picture_layout, r->render_pass, true, &s->picture);
    if (rc != VK_SUCCESS) { vk_note_err(r, rc); return false; }
    s->picture_for = r->view_format;
    return true;
}

// A small picture of its own, painted now and handed back as pixels: a planet by itself.
bool blood_android_scene_still(BloodAndroidRenderer *r, const float *block, uint64_t block_n, const uint8_t *data, uint64_t data_len, uint32_t side, uint8_t *out) {
    if (!r || !block || !block_n || block_n > ANDROID_SCENE_BLOCK || !data || data_len < 128u * 85u * 4u || !side || side > 512u) return false;
    if (blood_android_scene_state(r) != SCENE_READY) return false;
    VkScene *s = &r->scene;
    VkDevice d = r->device;
    ScenePicture pic = {0};
    VkBuffer buf = VK_NULL_HANDLE;
    VkDeviceMemory mem = VK_NULL_HANDLE;
    VkCommandPool pool = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    void *at = NULL;
    bool ok = false;
    VkResult rc = VK_SUCCESS;
    if (!scene_make_picture(r, &pic, side, side, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT, s->fresh)) return false;
    VkBufferCreateInfo bci = { .sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = (VkDeviceSize)side * side * 4, .usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT };
    SCENE_CHECK(r->vk.CreateBuffer(d, &bci, NULL, &buf));
    VkMemoryRequirements req;
    r->vk.GetBufferMemoryRequirements(d, buf, &req);
    VkMemoryAllocateInfo mai = { .sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, .allocationSize = req.size,
        .memoryTypeIndex = scene_memory(r, req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) };
    SCENE_CHECK(r->vk.AllocateMemory(d, &mai, NULL, &mem));
    SCENE_CHECK(r->vk.BindBufferMemory(d, buf, mem, 0));
    SCENE_CHECK(r->vk.MapMemory(d, mem, 0, VK_WHOLE_SIZE, 0, &at));
    VkCommandPoolCreateInfo pci = { .sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO, .flags = VK_COMMAND_POOL_CREATE_TRANSIENT_BIT, .queueFamilyIndex = r->queue_family };
    SCENE_CHECK(r->vk.CreateCommandPool(d, &pci, NULL, &pool));
    VkCommandBufferAllocateInfo cai = { .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = pool, .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount = 1 };
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    SCENE_CHECK(r->vk.AllocateCommandBuffers(d, &cai, &cmd));
    VkFenceCreateInfo fci = { .sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
    SCENE_CHECK(r->vk.CreateFence(d, &fci, NULL, &fence));
    VkCommandBufferBeginInfo bi = { .sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO, .flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT };
    SCENE_CHECK(r->vk.BeginCommandBuffer(cmd, &bi));
    float whole[ANDROID_SCENE_BLOCK] = {0};
    memcpy(whole, block, block_n * sizeof(float));
    scene_send(r, cmd, SCENE_STILL, whole, data);
    scene_open(r, cmd, s->fresh, &pic, side, side, side);
    r->vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden);
    r->vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, s->garden_layout, 0, 1, &s->sets[SCENE_STILL], 0, NULL);
    r->vk.CmdDraw(cmd, 3, 1, 0, 0);
    r->vk.CmdEndRenderPass(cmd);
    VkImageMemoryBarrier b = { .sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT,
        .oldLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, .newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .image = pic.image, .subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 } };
    r->vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 0, NULL, 1, &b);
    VkBufferImageCopy copy = { .imageSubresource = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1 }, .imageExtent = { side, side, 1 } };
    r->vk.CmdCopyImageToBuffer(cmd, pic.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buf, 1, &copy);
    VkMemoryBarrier host = { .sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER, .srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .dstAccessMask = VK_ACCESS_HOST_READ_BIT };
    r->vk.CmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, 1, &host, 0, NULL, 0, NULL);
    SCENE_CHECK(r->vk.EndCommandBuffer(cmd));
    VkSubmitInfo si = { .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .commandBufferCount = 1, .pCommandBuffers = &cmd };
    SCENE_CHECK(r->vk.QueueSubmit(r->queue, 1, &si, fence));
    SCENE_CHECK(r->vk.WaitForFences(d, 1, &fence, VK_TRUE, UINT64_MAX));
    memcpy(out, at, (size_t)side * side * 4u);
    ok = true;
fail:
    if (rc != VK_SUCCESS) vk_note_err(r, rc);
    if (fence) r->vk.DestroyFence(d, fence, NULL);
    if (pool) r->vk.DestroyCommandPool(d, pool, NULL);
    if (buf) r->vk.DestroyBuffer(d, buf, NULL);
    if (mem) r->vk.FreeMemory(d, mem, NULL);
    scene_drop_picture(r, &pic);
    return ok;
}

// The device is idle or lost.
static void scene_destroy(BloodAndroidRenderer *r) {
    VkScene *s = &r->scene;
    VkDevice d = r->device;
    if (s->threaded) pthread_join(s->thread, NULL);
    scene_drop_picture(r, &s->garden_pic);
    scene_drop_picture(r, &s->soft_a);
    scene_drop_picture(r, &s->soft_b);
    scene_drop_picture(r, &s->data);
    if (s->clock) r->vk.DestroyQueryPool(d, s->clock, NULL);
    if (s->room) r->vk.DestroyBuffer(d, s->room, NULL);
    if (s->room_memory) r->vk.FreeMemory(d, s->room_memory, NULL);
    for (int i = 0; i < 3; i++) { VkPipeline p = i == 0 ? s->garden : i == 1 ? s->soft : s->picture; if (p) r->vk.DestroyPipeline(d, p, NULL); }
    for (int i = 0; i < 3; i++) { VkPipelineLayout l = i == 0 ? s->garden_layout : i == 1 ? s->soft_layout : s->picture_layout; if (l) r->vk.DestroyPipelineLayout(d, l, NULL); }
    if (s->pool) r->vk.DestroyDescriptorPool(d, s->pool, NULL);
    if (s->numbers_layout) r->vk.DestroyDescriptorSetLayout(d, s->numbers_layout, NULL);
    if (s->look_layout) r->vk.DestroyDescriptorSetLayout(d, s->look_layout, NULL);
    if (s->sampler) r->vk.DestroySampler(d, s->sampler, NULL);
    if (s->fresh) r->vk.DestroyRenderPass(d, s->fresh, NULL);
    if (s->over) r->vk.DestroyRenderPass(d, s->over, NULL);
    memset(s, 0, sizeof(*s));
}
