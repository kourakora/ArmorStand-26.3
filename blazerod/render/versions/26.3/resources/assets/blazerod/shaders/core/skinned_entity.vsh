#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.3 GPU path (VertexShaderTransformRenderer): the vertex shader of the game's core/entity, with skinning
// and morph targets in front. The fragment shader is the game's own core/entity, so the outputs below have
// the same names, locations and types as the game's entity.vsh.

#if defined(PER_FACE_LIGHTING) || !defined(NO_CARDINAL_LIGHTING)
#include <minecraft:light.glsl>
#endif
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <blazerod:skinning.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#ifdef HAS_NORMAL
layout(location = 3) in vec3 Normal;
#endif
#ifdef SKINNED
layout(location = 4) in uvec4 Joint;
layout(location = 5) in vec4 Weight;
#endif

#if !defined(NO_OVERLAY) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler1;
#endif
#if !defined(EMISSIVE) && !defined(OIT_ALPHA_ONLY)
uniform sampler2D Sampler2;
#endif

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
layout(location = 2) out vec4 vertexPerFaceColorBack;
layout(location = 3) out vec4 vertexPerFaceColorFront;
#else
layout(location = 2) out vec4 vertexColor;
#endif
#ifndef EMISSIVE
layout(location = 4) out vec4 lightMapColor;
#endif
#ifndef NO_OVERLAY
layout(location = 5) out vec4 overlayColor;
#endif
layout(location = 6) out vec2 texCoord0;

void main() {
    vec3 position = Position;
    vec4 color = Color;
    vec2 texCoord = UV0;
#ifdef MORPHED
    position = blazerod_morph_position(position);
    color = blazerod_morph_color(color);
    texCoord = blazerod_morph_tex_coord(texCoord);
#endif

    vec4 local = vec4(position, 1.0);
#ifdef HAS_NORMAL
    vec3 normal = Normal;
#else
    // Same as the CPU path: no normal in the model -> straight up, not transformed
    vec3 normal = vec3(0.0, 1.0, 0.0);
#endif
#ifdef SKINNED
    local = blazerod_skin_position(local, Weight, Joint);
#ifdef HAS_NORMAL
    normal = blazerod_skin_normal(normal, Weight, Joint);
#endif
#endif
#ifdef HAS_NORMAL
    normal = normalize(mat3(ModelNormalMat) * normal);
#endif

    // Camera-relative position: the same space as the CPU path writes into the game's vertex buffer
    vec3 relative = (ModelMat * local).xyz;
    gl_Position = ProjMat * ModelViewMat * vec4(relative, 1.0);
    sphericalVertexDistance = fog_spherical_distance(relative);
    cylindricalVertexDistance = fog_cylindrical_distance(relative);

    color *= BaseColor;
#ifdef PER_FACE_LIGHTING
    vec2 light = minecraft_compute_light(Light0_Direction, Light1_Direction, normal);
    vertexPerFaceColorBack = minecraft_mix_light_separate(-light, color);
    vertexPerFaceColorFront = minecraft_mix_light_separate(light, color);
#elif defined(NO_CARDINAL_LIGHTING)
    vertexColor = color;
#else
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, normal, color);
#endif
#ifndef EMISSIVE
#ifdef OIT_ALPHA_ONLY
    lightMapColor = vec4(1.0);
#else
    lightMapColor = sample_lightmap(Sampler2, LightOverlay.xy);
#endif
#endif
#ifndef NO_OVERLAY
#ifdef OIT_ALPHA_ONLY
    overlayColor = vec4(1.0);
#else
    overlayColor = texelFetch(Sampler1, LightOverlay.zw, 0);
#endif
#endif
    texCoord0 = texCoord;
}
