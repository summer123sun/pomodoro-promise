'use strict';

/**
 * 计时器前端：SVG 环形进度 + 倒数 MM:SS + 轮询 /api/timer/state 对齐服务端时间。
 * 番茄钟由后端计时，关闭浏览器再打开仍然正确。
 */
window.PP = window.PP || {};

PP.timer = (function () {
  var U = PP.util;
  var RADIUS = 88;
  var CIRC = 2 * Math.PI * RADIUS;
  var pollTimer = null;
  var lastRungAt = null;

  function kindLabel(kind) {
    if (kind === 'shortBreak') return '短休息';
    if (kind === 'longBreak') return '长休息';
    if (kind === 'transaction') return '事务番茄钟';
    return '专注';
  }

  /** 环形进度 SVG（倒计时：越接近结束，圆环越满） */
  function ring(timerState) {
    var total = (timerState.minutes || 25) * 60;
    var left = timerState.remainingSeconds || 0;
    var ratio = total > 0 ? left / total : 0;
    if (ratio < 0) ratio = 0;
    if (ratio > 1) ratio = 1;
    var offset = CIRC * (1 - ratio);
    var svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 200 200');
    svg.setAttribute('class', 'ring');
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', '剩余 ' + U.fmtClock(left));

    var track = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    track.setAttribute('cx', '100'); track.setAttribute('cy', '100'); track.setAttribute('r', String(RADIUS));
    track.setAttribute('class', 'ring-track');
    svg.appendChild(track);

    var bar = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    bar.setAttribute('cx', '100'); bar.setAttribute('cy', '100'); bar.setAttribute('r', String(RADIUS));
    bar.setAttribute('class', 'ring-bar');
    bar.setAttribute('stroke-dasharray', String(CIRC));
    bar.setAttribute('stroke-dashoffset', String(offset));
    svg.appendChild(bar);

    var text = U.h('div', { class: 'ring-center' }, [
      U.h('div', { class: 'ring-clock', id: 'ring-clock', text: U.fmtClock(left) }),
      U.h('div', { class: 'ring-kind', id: 'ring-kind', text: kindLabel(timerState.kind) })
    ]);
    var wrap = U.h('div', { class: 'ring-wrap' }, [svg, text]);
    return wrap;
  }

  /** 轮询服务端计时状态；到点后服务端会惰性结算并返回完整状态 */
  function poll() {
    return PP.api.timerState().then(function (res) {
      if (res.state) PP.store.set(res.state);
      var t = res.timer || {};
      if (t.ringing && t.settled && t.settled.at !== lastRungAt) {
        lastRungAt = t.settled.at;
        onRung(t);
      }
      return res;
    }).catch(function () { /* 轮询失败静默重试 */ });
  }

  function onRung(t) {
    var state = PP.store.get();
    if (state && state.settings && state.settings.soundEnabled) PP.sound.bell();
    flashTitle('番茄钟结束！');
    if (t.kind === 'focus') {
      // 专注钟结束后自动进入休息；每 longBreakEvery 个番茄钟安排一次长休息
      var s = state ? state.settings : {};
      var every = s.longBreakEvery || 4;
      var done = state ? (state.today.pomodorosCompleted || 0) : 0;
      var nextKind = done > 0 && done % every === 0 ? 'longBreak' : 'shortBreak';
      var mins = nextKind === 'longBreak' ? (s.longBreakMinutes || 20) : (s.shortBreakMinutes || 5);
      setTimeout(function () {
        PP.api.startTimer({ kind: nextKind, minutes: mins })
          .then(function (r) { if (r.state) PP.store.set(r.state); })
          .catch(function () {});
      }, 1200);
    }
  }

  var titleTimer = null;
  var baseTitle = '';
  function flashTitle(text) {
    if (document.hidden) {
      baseTitle = document.title;
      var on = false;
      if (titleTimer) clearInterval(titleTimer);
      titleTimer = setInterval(function () {
        on = !on;
        document.title = on ? text : baseTitle;
      }, 900);
    } else {
      document.title = text;
      setTimeout(function () { document.title = '番茄承诺 · Pomodoro Promise'; }, 3000);
    }
  }

  function startPolling() {
    if (pollTimer) return;
    pollTimer = setInterval(function () { poll(); }, 1000);
  }

  function stopPolling() {
    if (pollTimer) { clearInterval(pollTimer); pollTimer = null; }
  }

  return {
    ring: ring, poll: poll, startPolling: startPolling, stopPolling: stopPolling,
    kindLabel: kindLabel, flashTitle: flashTitle
  };
})();
