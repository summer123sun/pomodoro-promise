'use strict';

/** Web Audio API 合成铃音（零音频文件依赖）。 */
window.PP = window.PP || {};

PP.sound = (function () {
  var ctx = null;

  function context() {
    if (!ctx) {
      var AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return null;
      ctx = new AC();
    }
    if (ctx.state === 'suspended' && ctx.resume) ctx.resume();
    return ctx;
  }

  /** 番茄钟响铃：两声清脆的金属感提示音 */
  function bell() {
    var c = context();
    if (!c) return;
    var t0 = c.currentTime;
    [0, 0.28].forEach(function (offset, i) {
      var osc = c.createOscillator();
      var gain = c.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(i === 0 ? 880 : 1174.66, t0 + offset);
      gain.gain.setValueAtTime(0.0001, t0 + offset);
      gain.gain.exponentialRampToValueAtTime(0.28, t0 + offset + 0.015);
      gain.gain.exponentialRampToValueAtTime(0.0001, t0 + offset + 0.9);
      osc.connect(gain);
      gain.connect(c.destination);
      osc.start(t0 + offset);
      osc.stop(t0 + offset + 1.0);
    });
  }

  /** 放弃/作废：低沉短音 */
  function thunk() {
    var c = context();
    if (!c) return;
    var t0 = c.currentTime;
    var osc = c.createOscillator();
    var gain = c.createGain();
    osc.type = 'triangle';
    osc.frequency.setValueAtTime(220, t0);
    osc.frequency.exponentialRampToValueAtTime(110, t0 + 0.25);
    gain.gain.setValueAtTime(0.0001, t0);
    gain.gain.exponentialRampToValueAtTime(0.2, t0 + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.35);
    osc.connect(gain);
    gain.connect(c.destination);
    osc.start(t0);
    osc.stop(t0 + 0.4);
  }

  return { bell: bell, thunk: thunk, unlock: context };
})();
