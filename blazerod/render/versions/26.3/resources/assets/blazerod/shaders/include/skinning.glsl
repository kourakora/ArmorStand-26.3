// 26.3 GPU path (VertexShaderTransformRenderer): data for one draw, skinning and morph targets.
// The same math as the 1.21.8 shaders (joint.glsl, skin.glsl, morph.glsl), written for the 26.3 shader
// compiler (SPIR-V for both OpenGL and Vulkan): no SSBO, only uniform blocks and texel buffers.
#ifndef BLAZEROD_SKINNING_GLSL
#define BLAZEROD_SKINNING_GLSL

// One block per draw (std140, 192 bytes). Written by SkinnedDrawData.
layout(std140) uniform BlazeRodDraw {
    // Model matrix of this primitive (camera-relative), and its normal matrix
    mat4 ModelMat;
    mat4 ModelNormalMat;
    // Material base color
    vec4 BaseColor;
    // xy: light map coordinates (same as the UV2 of a vanilla vertex), zw: overlay coordinates (UV1)
    ivec4 LightOverlay;
    // x: first texel of this draw in Joints
    // y: first value of this draw in MorphWeights
    // z: first value of this draw in MorphTargetIndices
    // w: joints in the skin (joints outside it are skipped, like the CPU path)
    ivec4 DataOffsets;
    // x: vertex count, y: position targets, z: color targets, w: texture coordinate targets
    ivec4 MorphCounts;
};

#ifdef SKINNED
// 2 matrices per joint (position, normal), 4 RGBA32F texels each = 8 texels per joint
uniform samplerBuffer Joints;

mat4 blazerod_joint_position(uint index) {
    int base = DataOffsets.x + int(index) * 8;
    return mat4(
        texelFetch(Joints, base),
        texelFetch(Joints, base + 1),
        texelFetch(Joints, base + 2),
        texelFetch(Joints, base + 3)
    );
}

mat3 blazerod_joint_normal(uint index) {
    int base = DataOffsets.x + int(index) * 8 + 4;
    return mat3(
        texelFetch(Joints, base).xyz,
        texelFetch(Joints, base + 1).xyz,
        texelFetch(Joints, base + 2).xyz
    );
}

// Same as the CPU path (CpuTransformRenderer): a joint is used only when its weight is not (almost) zero
// and its index is inside the skin, so no matrix is read for unused or broken joints.
bool blazerod_joint_used(float weight, uint joint) {
    return weight >= 1e-6 && joint < uint(DataOffsets.w);
}

vec4 blazerod_skin_position(vec4 position, vec4 weight, uvec4 joint) {
    if (weight == vec4(0.0)) {
        return position;
    }
    vec3 skinned = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        if (blazerod_joint_used(weight[i], joint[i])) {
            skinned += (blazerod_joint_position(joint[i]) * position).xyz * weight[i];
        }
    }
    // The CPU path keeps only xyz (w = 1)
    return vec4(skinned, 1.0);
}

vec3 blazerod_skin_normal(vec3 normal, vec4 weight, uvec4 joint) {
    if (weight == vec4(0.0)) {
        return normal;
    }
    vec3 skinned = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        if (blazerod_joint_used(weight[i], joint[i])) {
            skinned += blazerod_joint_normal(joint[i]) * normal * weight[i];
        }
    }
    return skinned;
}
#endif // SKINNED

#ifdef MORPHED
#ifndef MAX_ENABLED_MORPH_TARGETS
#error "MAX_ENABLED_MORPH_TARGETS not defined"
#endif

// Morph target data of the primitive: texel (vertex + target * vertex count)
uniform samplerBuffer MorphPositionData;  // RGBA32F, xyz used
uniform samplerBuffer MorphColorData;     // RGBA32F
uniform samplerBuffer MorphTexCoordData;  // RG32F
// Weights of all targets (position, then color, then texture coordinate targets)
uniform samplerBuffer MorphWeights;       // R32F
// Enabled targets: [position count, color count, texture coordinate count,
//  then for each i: position target, color target, texture coordinate target]
uniform isamplerBuffer MorphTargetIndices; // R32I

vec3 blazerod_morph_position(vec3 base) {
    vec3 delta = vec3(0.0);
    int count = texelFetch(MorphTargetIndices, DataOffsets.z + 0).x;
    for (int i = 0; i < MAX_ENABLED_MORPH_TARGETS; i++) {
        if (i >= count) {
            break;
        }
        int target = texelFetch(MorphTargetIndices, DataOffsets.z + 3 + 3 * i + 0).x;
        float weight = texelFetch(MorphWeights, DataOffsets.y + target).x;
        delta += texelFetch(MorphPositionData, gl_VertexIndex + target * MorphCounts.x).xyz * weight;
    }
    return base + delta;
}

vec4 blazerod_morph_color(vec4 base) {
    vec4 delta = vec4(0.0);
    int count = texelFetch(MorphTargetIndices, DataOffsets.z + 1).x;
    for (int i = 0; i < MAX_ENABLED_MORPH_TARGETS; i++) {
        if (i >= count) {
            break;
        }
        int target = texelFetch(MorphTargetIndices, DataOffsets.z + 3 + 3 * i + 1).x;
        float weight = texelFetch(MorphWeights, DataOffsets.y + MorphCounts.y + target).x;
        delta += texelFetch(MorphColorData, gl_VertexIndex + target * MorphCounts.x) * weight;
    }
    return base + delta;
}

vec2 blazerod_morph_tex_coord(vec2 base) {
    vec2 delta = vec2(0.0);
    int count = texelFetch(MorphTargetIndices, DataOffsets.z + 2).x;
    for (int i = 0; i < MAX_ENABLED_MORPH_TARGETS; i++) {
        if (i >= count) {
            break;
        }
        int target = texelFetch(MorphTargetIndices, DataOffsets.z + 3 + 3 * i + 2).x;
        float weight = texelFetch(MorphWeights, DataOffsets.y + MorphCounts.y + MorphCounts.z + target).x;
        delta += texelFetch(MorphTexCoordData, gl_VertexIndex + target * MorphCounts.x).xy * weight;
    }
    return base + delta;
}
#endif // MORPHED

#endif // BLAZEROD_SKINNING_GLSL
