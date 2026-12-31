package com.nada.music.ui.glass

/**
 * Shader AGSL (Android 13+) untuk kaca seperti tetesan air. Semua koordinat dalam piksel.
 *
 * Bentuk B bersifat opsional. Dengan `uMerge` > 0, A dan B menyatu seperti dua tetes air
 * yang bersentuhan.
 */
internal object GlassShaders {
    private const val SHAPES = """
        uniform float uDp;
        uniform float4 uA;      // pusat x, y, setengah lebar, setengah tinggi
        uniform float uRadiusA;
        uniform float4 uB;
        uniform float uRadiusB;
        uniform float uHasB;
        uniform float uMerge;
        uniform float2 uAmount; // kejelasan A dan B, 0..1

        float box(float2 p, float4 b, float r) {
            float2 q = abs(p - b.xy) - b.zw + r;
            // Hanya sudut yang butuh pangkat; sisi lurus cukup selisih biasa.
            if (min(q.x, q.y) <= 0.0) return max(q.x, q.y) - r;
            return pow(pow(q.x, 2.35) + pow(q.y, 2.35), 1.0 / 2.35) - r;
        }
        float dist(float2 p) {
            float a = box(p, uA, uRadiusA);
            if (uHasB < 0.5) return a;
            float b = box(p, uB, uRadiusB);
            if (uMerge < 0.5) return min(a, b);
            float h = max(uMerge - abs(a - b), 0.0) / uMerge;
            return min(a, b) - h * h * uMerge * 0.25;
        }
        // Seberapa jauh titik ini milik B, 0..1. Selama menyatu peralihannya halus, tanpa garis sambungan.
        float shareB(float2 p) {
            if (uHasB < 0.5) return 0.0;
            float w = max(uMerge, 0.01);
            return smoothstep(-w, w, box(p, uA, uRadiusA) - box(p, uB, uRadiusB));
        }
        float2 outward(float2 p) {
            float e = 0.6 * uDp;
            float2 g = float2(
                dist(p + float2(e, 0.0)) - dist(p - float2(e, 0.0)),
                dist(p + float2(0.0, e)) - dist(p - float2(0.0, e)));
            return g / max(length(g), 0.001);
        }
    """

    /** Membiaskan latar yang sudah diburamkan: di dekat tepi, isinya tertarik ke tengah. */
    const val REFRACTION = SHAPES + """
        uniform shader content;

        half4 main(float2 p) {
            float d = dist(p);
            if (d > 1.0) return half4(0.0);
            float b = shareB(p);
            float2 s = mix(uA.zw, uB.zw, b);
            float x = clamp(-d / min(min(s.x, s.y), 20.0 * uDp), 0.0, 1.0);
            float k = (1.0 - x) * (1.0 - x);
            float2 bend = k > 0.0 ? -outward(p) * k * k * 17.0 * uDp : float2(0.0);
            half3 c = half3(
                content.eval(p + bend * 0.93).r,
                content.eval(p + bend).g,
                content.eval(p + bend * 1.07).b);
            half lum = dot(c, half3(0.3, 0.59, 0.11));
            c = clamp(mix(half3(lum), c, 1.35), half3(0.0), half3(1.0));
            half a = half(smoothstep(0.7, -0.7, d) * mix(uAmount.x, uAmount.y, b));
            return half4(c * a, a);
        }
    """

    /** Lapisan di atasnya: rona susu, kilau yang memudar di sepanjang tepi, dan bayangan di luar. */
    const val LIGHT = SHAPES + """
        uniform float2 uLight;
        uniform float uTint;
        uniform float uGlow;

        half4 main(float2 p) {
            float d = dist(p);
            float b = shareB(p);
            float2 s = mix(uA.zw, uB.zw, b);
            float amount = mix(uAmount.x, uAmount.y, b);
            float far = max(dist(p - float2(1.5, 7.0) * uDp), 0.0) / (11.0 * uDp);
            float shadow = 0.34 * exp(-pow(far, 1.4));
            float inside = smoothstep(0.7, -0.7, d);
            if (inside <= 0.0) return half4(0.0, 0.0, 0.0, half(shadow * amount));

            float depth = max(-d, 0.0) / uDp;
            // Jauh dari tepi hanya tersisa ronanya; ini sebagian besar luas saat kaca memuai.
            if (depth > 40.0) return half4(half(clamp(uTint, 0.0, 1.0) * amount));
            float x = clamp(depth / min(min(s.x, s.y) / uDp, 20.0), 0.0, 1.0);
            float2 g = outward(p);
            float f = dot(g, uLight);
            float along = mix(dot((p - uA.xy) / uA.zw, uLight), dot((p - uB.xy) / uB.zw, uLight), b);
            float hi = pow(max(f, 0.0), 2.6) * smoothstep(-0.15, 1.35, along) * 1.35;
            float lo = pow(max(-f, 0.0), 3.0) * smoothstep(-0.05, 1.35, -along) * 0.95;
            float q = (depth - 0.9) / 0.75;
            float rim = exp(-q * q) * 0.72 + exp(-depth / 5.0) * 0.17;
            float v = uTint + 0.05 * (1.0 - x) + (hi + lo) * rim + uGlow * exp(-depth / 9.0);
            v = clamp(v, 0.0, 1.0) * inside;
            float a = v + shadow * (1.0 - inside);
            return half4(half3(half(v * amount)), half(a * amount));
        }
    """
}
