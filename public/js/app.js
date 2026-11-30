'use strict';

/**
 * 应用入口：视图切换、全局重渲染调度、快捷键。
 * 依赖顺序（传统 <script> 顺序加载，非 ES Modules）：
 *   util -> api -> state -> symbols -> sound -> timer -> views/* -> app
 */
window.PP = window.PP || {};

PP.app = (function () {
  var U = PP.util;
  var VIEWS = [
    { key: 'today', label: '今日', render: function () { return PP.views.today.render; } },
    { key: 'list', label: '清单', render: function () { return PP.views.list.render; } },
    { key: 'review', label: '回顾', render: function () { return PP.views.review.render; } },
    { key: 'settings', label: '设置', render: function () { return PP.views.settings.render; } }
  ];

  function viewRoot(key) { return U.el('view-' + key); }

  /** 整体重渲染：当前视图 + 头部 + 底部 Tab */
  function renderAll(state, view) {
    if (!state) return;
    VIEWS.forEach(function (v) {
      var sec = viewRoot(v.key);
      if (sec) sec.className = 'view' + (v.key === view ? ' view-active' : '');
    });
    var root = viewRoot(view);
    if (!root) return;
    var viewApi = PP.views[view];
    if (viewApi && viewApi.render) viewApi.render(root, state);

    var header = U.el('app-header');
    if (header) {
      U.clear(header);
      header.appendChild(U.h('div', { class: 'brand' }, [
        U.h('span', { class: 'brand-mark', text: '🍅' }),
        U.h('span', { class: 'brand-name', text: '番茄承诺' })
      ]));
      header.appendChild(U.h('div', { class: 'header-meta' }, [
        U.h('span', { class: 'muted', text: state.settings.userName || '未署名' }),
        U.h('span', { class: 'muted', text: state.today.date + ' ' + U.weekdayCn(state.today.date) })
      ]));
    }

    var tabs = U.el('tabbar');
    if (tabs) {
      U.clear(tabs);
      VIEWS.forEach(function (v) {
        tabs.appendChild(U.h('button', {
          class: 'tab' + (v.key === view ? ' tab-active' : ''),
          'data-view': v.key,
          text: v.label,
          onclick: function () { PP.store.setView(v.key); }
        }));
      });
    }
  }

  function boot() {
    PP.store.subscribe(renderAll);

    PP.api.state().then(function (res) {
      PP.store.set(res.state);
      PP.timer.startPolling();
      if (PP.views.review.load) PP.views.review.load();
    }).catch(function (err) {
      var root = viewRoot('today');
      if (root) root.appendChild(U.h('div', { class: 'notice notice-warn' }, [
        U.h('span', { text: '无法连接后端：' + (err.message || err) })
      ]));
    });

    document.addEventListener('keydown', function (ev) {
      var tag = (ev.target && ev.target.tagName) || '';
      if (tag === 'INPUT' || tag === 'TEXTAREA') return;
      if (ev.code === 'Space') {
        ev.preventDefault();
        toggleTimer();
      } else if (ev.key === 'Escape') {
        ev.preventDefault();
        voidTimer();
      }
    });

    document.addEventListener('visibilitychange', function () {
      if (!document.hidden && PP.timer.poll) PP.timer.poll();
    });
  }

  /** 空格：开始 / 暂停 / 继续 */
  function toggleTimer() {
    var state = PP.store.get();
    if (!state) return;
    var t = state.timer;
    if (t.status === 'running') {
      PP.api.pauseTimer().then(function (r) { PP.store.set(r.state); }).catch(function () {});
    } else if (t.status === 'paused') {
      PP.api.resumeTimer().then(function (r) { PP.store.set(r.state); }).catch(function () {});
    } else {
      var activityId = state.today.currentActivityId;
      if (!activityId) { alert('请先选一个当前活动'); return; }
      PP.api.startTimer({ kind: 'focus', minutes: state.settings.pomodoroMinutes, activityId: activityId })
        .then(function (r) { PP.store.set(r.state); }).catch(function (err) { alert(err.message || String(err)); });
    }
  }

  /** Esc：放弃当前钟（需二次确认） */
  function voidTimer() {
    var state = PP.store.get();
    if (!state || state.timer.status === 'idle') return;
    if (!confirm('放弃当前番茄钟？该钟将作废，不计入任何统计。')) return;
    PP.api.stopTimer().then(function (r) {
      PP.sound.thunk();
      PP.store.set(r.state);
    }).catch(function () {});
  }

  return { boot: boot, renderAll: renderAll };
})();

document.addEventListener('DOMContentLoaded', function () { PP.app.boot(); });
