/*
 * M3 preview LUT vertex shader: fullscreen quad, passthrough texcoord.
 * GLSL ES 1.00: block comments only, pure ASCII (line comments and
 * non-ASCII source silently break compilation on some Adreno drivers).
 */
attribute vec4 aPosition;
attribute vec2 aTexCoord;
varying vec2 vTexCoord;

void main() {
    gl_Position = aPosition;
    vTexCoord = aTexCoord;
}
