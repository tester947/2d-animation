package com.polyform.studio.render

object Shaders {
    const val MESH_VS = """#version 300 es
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNor;
layout(location=2) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uViewProj;
uniform mat3 uNormalMat;
uniform float uOutline;
out vec3 vPos; out vec3 vNor; out vec2 vUv;
void main() {
  vec4 wp = uModel * vec4(aPos, 1.0);
  vec3 n = normalize(uNormalMat * aNor);
  wp.xyz += n * uOutline;
  vPos = wp.xyz; vNor = n; vUv = aUv;
  gl_Position = uViewProj * wp;
}"""

    const val MESH_FS = """#version 300 es
precision highp float;
in vec3 vPos; in vec3 vNor; in vec2 vUv;
uniform vec3 uCam;
uniform vec4 uColor;
uniform float uMetal; uniform float uRough; uniform float uEmission;
uniform int uHasTex; uniform sampler2D uTex; uniform float uUvScale;
uniform int uFlat; uniform int uUnlit;
uniform vec3 uSunDir; uniform vec3 uSunColor; uniform float uAmbient;
uniform vec3 uSkyTop; uniform vec3 uSkyBottom; uniform float uExposure;
uniform int uLightCount;
uniform vec4 uLightPos[4];
uniform vec4 uLightColor[4];
uniform vec4 uLightDir[4];
uniform float uSelected;
out vec4 frag;
const float PI = 3.14159265;
float D_GGX(float NoH, float a) { float a2 = a*a; float d = NoH*NoH*(a2-1.0)+1.0; return a2/(PI*d*d); }
float V_Smith(float NoV, float NoL, float a) { float k = a*0.5; return 0.25/((NoV*(1.0-k)+k)*(NoL*(1.0-k)+k)); }
vec3 F_Schlick(float VoH, vec3 f0) { return f0 + (1.0-f0)*pow(1.0-VoH, 5.0); }
vec3 brdf(vec3 N, vec3 V, vec3 L, vec3 albedo, float metal, float rough) {
  vec3 H = normalize(V+L);
  float NoL = max(dot(N,L), 0.0); float NoV = max(dot(N,V), 1e-4);
  float NoH = max(dot(N,H), 0.0); float VoH = max(dot(V,H), 0.0);
  float a = max(rough*rough, 0.002);
  vec3 f0 = mix(vec3(0.04), albedo, metal);
  vec3 F = F_Schlick(VoH, f0);
  vec3 spec = D_GGX(NoH, a) * V_Smith(NoV, NoL, a) * F;
  vec3 diff = (1.0-F) * (1.0-metal) * albedo / PI;
  return (diff + spec) * NoL;
}
vec3 aces(vec3 x) { return clamp((x*(2.51*x+0.03))/(x*(2.43*x+0.59)+0.14), 0.0, 1.0); }
void main() {
  vec4 base = uColor; base.rgb = pow(base.rgb, vec3(2.2));
  if (uHasTex == 1) { vec4 t = texture(uTex, vUv * uUvScale); base.rgb *= pow(t.rgb, vec3(2.2)); }
  if (uUnlit == 1) { frag = vec4(pow(base.rgb, vec3(1.0/2.2)), 1.0); return; }
  vec3 N = uFlat == 1 ? normalize(cross(dFdx(vPos), dFdy(vPos))) : normalize(vNor);
  vec3 V = normalize(uCam - vPos);
  if (dot(N, V) < 0.0) N = -N;
  vec3 col = brdf(N, V, normalize(uSunDir), base.rgb, uMetal, uRough) * uSunColor * PI * 0.55;
  for (int i = 0; i < 4; i++) {
    if (i >= uLightCount) break;
    vec3 Lv = uLightPos[i].xyz - vPos; float d = length(Lv); vec3 L = Lv / max(d, 1e-4);
    float range = uLightColor[i].w;
    float att = pow(clamp(1.0 - pow(d/range, 4.0), 0.0, 1.0), 2.0) / (d*d + 1.0);
    if (uLightPos[i].w > 0.5) {
      float cd = dot(-L, normalize(uLightDir[i].xyz)); float c = uLightDir[i].w;
      att *= smoothstep(c, mix(c, 1.0, 0.25), cd);
    }
    col += brdf(N, V, L, base.rgb, uMetal, uRough) * uLightColor[i].rgb * att * PI;
  }
  float NoV = max(dot(N, V), 0.0);
  vec3 sky = mix(uSkyBottom, uSkyTop, N.y*0.5+0.5) + vec3(0.06);
  vec3 f0 = mix(vec3(0.04), base.rgb, uMetal);
  vec3 R = reflect(-V, N);
  vec3 env = mix(uSkyBottom, uSkyTop, R.y*0.5+0.5)*1.4 + vec3(0.9)*pow(max(R.y, 0.0), 6.0)*(1.0-uRough);
  vec3 F = f0 + (max(vec3(1.0-uRough), f0) - f0) * pow(1.0-NoV, 5.0);
  col += uAmbient * (base.rgb*(1.0-uMetal)*sky + env*F);
  col += base.rgb * uEmission * 4.0;
  col += uSelected * vec3(1.0, 0.5, 0.12) * pow(1.0-NoV, 4.0) * 0.35;
  col = aces(col * uExposure);
  frag = vec4(pow(col, vec3(1.0/2.2)), 1.0);
}"""

    const val GRID_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uViewProj;
out vec3 vPos;
void main() { vPos = aPos; gl_Position = uViewProj * vec4(aPos, 1.0); }"""

    const val GRID_FS = """#version 300 es
precision highp float;
in vec3 vPos;
uniform vec3 uCam;
out vec4 frag;
float grid(vec2 p, float s) {
  vec2 c = p / s;
  vec2 g = abs(fract(c - 0.5) - 0.5) / fwidth(c);
  return 1.0 - min(min(g.x, g.y), 1.0);
}
void main() {
  float d = length(vPos.xz - uCam.xz);
  float fade = 1.0 - smoothstep(10.0, 60.0 + uCam.y * 4.0, d);
  float g1 = grid(vPos.xz, 1.0) * 0.22;
  float g10 = grid(vPos.xz, 10.0) * 0.45;
  vec3 col = vec3(0.62, 0.66, 0.78);
  float a = max(g1, g10);
  vec2 fw = fwidth(vPos.xz) * 1.5;
  if (abs(vPos.z) < fw.y) { col = vec3(0.95, 0.30, 0.35); a = 0.9; }
  if (abs(vPos.x) < fw.x) { col = vec3(0.45, 0.85, 0.30); a = 0.9; }
  frag = vec4(col, a * fade);
}"""

    const val BG_VS = """#version 300 es
out vec2 vUv;
void main() {
  vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
  vUv = p * 0.5;
  gl_Position = vec4(p * 2.0 - 1.0, 0.999, 1.0);
}"""

    const val BG_FS = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform vec3 uTop; uniform vec3 uBottom;
out vec4 frag;
void main() {
  float t = clamp(vUv.y, 0.0, 1.0);
  vec3 c = mix(uBottom, uTop, smoothstep(0.0, 1.0, t));
  float v = length(vUv - vec2(0.5, 0.55));
  c *= 1.0 - v * 0.35;
  frag = vec4(c, 1.0);
}"""

    const val LINE_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uMvp;
uniform float uPointSize;
void main() { gl_Position = uMvp * vec4(aPos, 1.0); gl_PointSize = uPointSize; }"""

    const val LINE_FS = """#version 300 es
precision mediump float;
uniform vec4 uColor;
uniform int uRound;
out vec4 frag;
void main() {
  if (uRound == 1) { vec2 c = gl_PointCoord - 0.5; if (dot(c, c) > 0.25) discard; }
  frag = uColor;
}"""
}
