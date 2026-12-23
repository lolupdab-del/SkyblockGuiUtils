#version 330

// Outlines whatever is drawn in an item's picture: colours the empty pixels that are close enough to a filled one.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

uniform sampler2D Sampler0;

in vec2 texel;
in vec4 vertexColor;
in float radius;
flat in ivec2 boxMin;
flat in ivec2 boxMax;

out vec4 fragColor;

// items share one big texture, so anything outside this item's own box counts as empty
bool filled(ivec2 p) {
    if (any(lessThan(p, boxMin)) || any(greaterThanEqual(p, boxMax))) return false;
    return texelFetch(Sampler0, p, 0).a > 0.1;
}

void main() {
    ivec2 here = ivec2(floor(texel));
    if (filled(here)) discard;

    int reach = int(ceil(radius));
    float coverage = 0.0;
    for (int y = -reach; y <= reach; y++) {
        for (int x = -reach; x <= reach; x++) {
            float c = clamp(radius + 0.5 - length(vec2(x, y)), 0.0, 1.0);
            if (c > coverage && filled(here + ivec2(x, y))) coverage = c;
        }
    }
    if (coverage <= 0.0) discard;
    fragColor = vec4(vertexColor.rgb, vertexColor.a * coverage) * ColorModulator;
}
