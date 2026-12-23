#version 330

// Copies of dynamicimports.glsl and projection.glsl, like the vanilla GUI shaders
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

in vec3 Position;
in vec2 UV0;       // position in the item's picture, in texels
in vec4 Color;
in ivec2 UV1;      // first texel of the item's picture
in ivec2 UV2;      // one past its last texel
in float LineWidth; // outline thickness in texels

out vec2 texel;
out vec4 vertexColor;
out float radius;
flat out ivec2 boxMin;
flat out ivec2 boxMax;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texel = UV0;
    vertexColor = Color;
    radius = LineWidth;
    boxMin = UV1;
    boxMax = UV2;
}
