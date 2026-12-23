precision highp float;
precision highp sampler2D;

/*
 * M3 preview 3D LUT sampler.
 *
 * Grading without the optional viewfinder overlay matches tools/06_lut_reference.py.
 * Pipeline:
 *   sRGB (display domain, sampled from camera preview texture)
 *     -> sRGB EOTF decode -> linear Rec.709
 *     -> Rec709ToVGamut matrix -> linear V-Gamut
 *     -> V-Log encode
 *     -> trilinear sample of 3D cube packed as a 1089x33 slice image
 *     -> display domain output (SurfaceFlinger treats it as sRGB)
 *
 * NOTE: GLSL ES 1.00 does NOT support line comments and rejects non-ASCII
 * source in some drivers, so this file uses block comments only and pure
 * ASCII text. Both caused total compiler silence on Adreno.
 *
 * Texture packing (produced by 06_lut_reference.py --emit-cube-glsl):
 *   width = size*size = 33*33 = 1089, height = size = 33
 *   slice b occupies row b; inside a row pixel index k = r*n + g
 *
 * Alignment rules (breaking any of these invalidates the deltaE00 gate):
 *   - sRGB EOTF is piecewise (0.04045 threshold / 12.92 / 1.055 and 2.4)
 *   - V-Log breakpoint is 0.01 in the LINEAR domain, not in code value
 *   - cube packing index order is r-major then g (see emit-cube-glsl)
 *   - trilinear weights must be symmetric
 */

uniform sampler2D uTexture;
uniform sampler2D uLut;
uniform float uLutSize;
uniform float uStrength;
uniform float uDisplayLut;
uniform int uExposureAssist;
uniform mat3 uRec709ToVGamut;
uniform vec2 uTexSize;

varying vec2 vTexCoord;

/* sRGB EOTF: display domain -> linear. Identical to reference srgb_decode. */
vec3 srgbToLinear(vec3 c) {
    vec3 lo = c / 12.92;
    vec3 hi = pow((c + 0.055) / 1.055, vec3(2.4));
    return mix(lo, hi, step(vec3(0.04045), c));
}

/*
 * V-Log encode: linear V-Gamut -> code value.
 *   x <  0.01 : y = 5.6*x + 0.125
 *   x >= 0.01 : y = 0.241514*log10(x + 0.00873) + 0.598206
 * log10(t) = log2(t) * 0.30102999566398
 */
vec3 vlogEncode(vec3 x) {
    x = clamp(x, 0.0, 1.0);
    vec3 lo = 5.6 * x + 0.125;
    vec3 hi = 0.241514 * (log2(x + 0.00873) * 0.30102999566398) + 0.598206;
    return clamp(mix(lo, hi, step(vec3(0.01), x)), 0.0, 1.0);
}

/*
 * Packed LUT coordinate: slice b occupies row b, pixel index inside the row
 * is k = r*n + g. See the packing note above.
 */
vec2 lutUv(float r, float g, float b, float n) {
    float width = n * n;
    float x = (r * n + g + 0.5) / width;
    float y = (b + 0.5) / n;
    return vec2(x, y);
}

/* Trilinear sample: blend 8 corners by fractional (r,g,b) weights. */
vec3 sampleLut(vec3 rgb) {
    float n = uLutSize;
    float nm1 = n - 1.0;

    vec3 c = clamp(rgb, 0.0, 1.0);
    vec3 pos = c * nm1;
    vec3 i0 = floor(pos);
    vec3 f = pos - i0;
    vec3 i1 = min(i0 + 1.0, vec3(nm1));

    vec3 c000 = texture2D(uLut, lutUv(i0.r, i0.g, i0.b, n)).rgb;
    vec3 c100 = texture2D(uLut, lutUv(i1.r, i0.g, i0.b, n)).rgb;
    vec3 c010 = texture2D(uLut, lutUv(i0.r, i1.g, i0.b, n)).rgb;
    vec3 c110 = texture2D(uLut, lutUv(i1.r, i1.g, i0.b, n)).rgb;
    vec3 c001 = texture2D(uLut, lutUv(i0.r, i0.g, i1.b, n)).rgb;
    vec3 c101 = texture2D(uLut, lutUv(i1.r, i0.g, i1.b, n)).rgb;
    vec3 c011 = texture2D(uLut, lutUv(i0.r, i1.g, i1.b, n)).rgb;
    vec3 c111 = texture2D(uLut, lutUv(i1.r, i1.g, i1.b, n)).rgb;

    vec3 c00 = mix(c000, c100, f.r);
    vec3 c10 = mix(c010, c110, f.r);
    vec3 c01 = mix(c001, c101, f.r);
    vec3 c11 = mix(c011, c111, f.r);

    vec3 c0 = mix(c00, c10, f.g);
    vec3 c1 = mix(c01, c11, f.g);

    return mix(c0, c1, f.b);
}

void main() {
    vec4 src = texture2D(uTexture, vTexCoord);
    vec3 display = src.rgb;
    // Standard video is encoded without a creative LUT. Preserve the same display RGB.
    if (uStrength <= 0.0 && uExposureAssist == 0) {
        gl_FragColor = vec4(display, 1.0);
        return;
    }

    vec3 lin709 = srgbToLinear(display);
    vec3 linV = uRec709ToVGamut * lin709;
    vec3 vlog = vlogEncode(linV);
    vec3 graded = sampleLut(mix(vlog, display, uDisplayLut));
    vec3 outRgb = mix(display, graded, clamp(uStrength, 0.0, 1.0));

    if (uExposureAssist != 0) {
        float luma = dot(outRgb, vec3(0.2126, 0.7152, 0.0722));
        if (luma >= 0.97) outRgb = mix(outRgb, vec3(1.0, 0.06, 0.08), 0.72);
        else if (luma <= 0.03) outRgb = mix(outRgb, vec3(0.08, 0.33, 1.0), 0.72);
    }
    gl_FragColor = vec4(clamp(outRgb, 0.0, 1.0), src.a);
}
