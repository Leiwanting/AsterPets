/**
 * MediaPipe FaceLandmarker 的 blendshape -> Live2D 标准参数映射。
 * 只依赖 Cubism 标准参数名（ParamAngleX/Y/Z、ParamEyeLOpen 等），
 * 绝大多数模型都带这些参数，缺失时由调用方跳过。
 */
(function (global) {
  "use strict";

  // 平滑用的一阶低通
  function smoother(alpha) {
    var st = {};
    return function (key, v) {
      var prev = st[key];
      var out = (prev === undefined) ? v : (prev + (v - prev) * alpha);
      st[key] = out;
      return out;
    };
  }

  function clamp(v, a, b) { return v < a ? a : (v > b ? b : v); }

  /**
   * @param {Array} cats  [{categoryName, score}] 形式
   * @param {Object} out 输出参数（会被写入）
   */
  function applyBlendshapes(cats, out, opts) {
    opts = opts || {};
    var g = function (n) {
      for (var i = 0; i < cats.length; i++) if (cats[i].categoryName === n) return cats[i].score;
      return 0;
    };

    // 头部朝向：用 blendshape 里的 head 分量（MediaPipe 有 headYaw/headPitch/headRoll）
    var yaw = g("headYaw") * 2 - 1;       // -1..1  (0.5 为中立)
    var pitch = g("headPitch") * 2 - 1;
    var roll = g("headRoll") * 2 - 1;

    // 眼球：eyeLook* 直接可用
    var eyeX = (g("eyeLookOutLeft") + g("eyeLookInRight") - g("eyeLookInLeft") - g("eyeLookOutRight")) * 0.5;
    var eyeY = (g("eyeLookUpLeft") + g("eyeLookUpRight") - g("eyeLookDownLeft") - g("eyeLookDownRight")) * 0.5;

    var blinkL = clamp(1 - g("eyeBlinkLeft"), 0, 1);
    var blinkR = clamp(1 - g("eyeBlinkRight"), 0, 1);

    var jaw = clamp(g("jawOpen"), 0, 1);
    var smile = clamp((g("mouthSmileLeft") + g("mouthSmileRight")) * 0.5, 0, 1);
    var frown = clamp((g("mouthFrownLeft") + g("mouthFrownRight")) * 0.5, 0, 1);
    var pucker = clamp(g("mouthPucker"), 0, 1);

    var browUp = clamp(g("browInnerUp"), 0, 1);
    var browDown = clamp((g("browDownLeft") + g("browDownRight")) * 0.5, 0, 1);

    // Live2D 标准参数范围
    var A = opts.angle || 30;        // 头部最大角度
    out.ParamAngleX = clamp(yaw * A, -A, A);
    out.ParamAngleY = clamp(-pitch * A * 0.6, -A, A);
    out.ParamAngleZ = clamp(roll * A * 0.6, -A, A);
    out.ParamEyeBallX = clamp(eyeX, -1, 1);
    out.ParamEyeBallY = clamp(-eyeY, -1, 1);
    out.ParamEyeLOpen = blinkL;
    out.ParamEyeROpen = blinkR;
    /**
     * 口型参数名因模型而异：
     *   Hiyori / 多数官方模型 → ParamMouthOpenY
     *   Mao（明日方舟系列）    → 只有 ParamA（LipSync 分组指定的就是它）
     *
     * 所以两个都写，让 Cubism 自己忽略不存在的那个。
     * 之前只写 ParamMouthOpenY，Mao 完全张不开嘴。
     */
    var MG = (opts.mouth === undefined) ? 1.0 : opts.mouth;
    var jawAdj = clamp(jaw * MG, 0, 1.5);
    out.ParamMouthOpenY = jawAdj;
    out.ParamA = jawAdj;
    out.ParamMouthForm = clamp(smile - frown, -1, 1);
    out.ParamBrowLY = browUp * 0.8 - browDown * 0.6;
    out.ParamBrowRY = browUp * 0.8 - browDown * 0.6;
    out.ParamBrowLForm = -browDown * 0.8;
    out.ParamBrowRForm = -browDown * 0.8;
    if (pucker > 0.1) out.ParamMouthForm = clamp(out.ParamMouthForm - pucker * 0.6, -1, 1);
    return out;
  }

  global.AsterFaceMap = { applyBlendshapes: applyBlendshapes, smoother: smoother, clamp: clamp };
})(typeof window !== "undefined" ? window : this);
