'use strict';

/** 设置视图：时长、间隔、缓冲区天数、音效、数据导出/导入。 */
window.PP = window.PP || {};
PP.views = PP.views || {};

PP.views.settings = (function () {
  var U = PP.util;

  function render(root, state) {
    var keep = keepToken(root);
    U.clear(root);
    var s = state.settings;

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '设置' }),
      U.h('p', { class: 'muted', text: '25 分钟没有科学依据，不存在四海皆准的最佳长度。频繁中断就缩短；换档后请重新积累基线。' }),
      form(s)
    ]));

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '数据' }),
      U.h('p', { class: 'muted', text: '数据保存在后端的 data/state.json（原子写）。导出/导入用于备份或迁移。' }),
      U.h('div', { class: 'row row-actions' }, [
        U.h('button', { class: 'btn btn-ghost', text: '导出数据', onclick: exportData }),
        U.h('button', { class: 'btn btn-ghost', text: '导入数据（覆盖当前）', onclick: importData })
      ])
    ]));

    root.appendChild(tokenCard());
    restoreToken(root, keep);
  }

  /**
   * 访问令牌卡片。令牌只存在本机浏览器（localStorage['pp_token']），
   * 不会提交给服务端；服务端通过环境变量 PP_TOKEN 持有同一个值。
   */
  function tokenCard() {
    var input = U.h('input', {
      class: 'input', type: 'password', id: 'settings-token',
      value: PP.api.token(), placeholder: '与服务端 PP_TOKEN 相同的令牌'
    });
    input.addEventListener('change', function () { PP.api.setToken(input.value); });
    return U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '访问令牌' }),
      U.h('p', { class: 'muted', text: '服务端设置了 PP_TOKEN 时填入同一个令牌；留空则不发送 Authorization 头（默认，本地单机即如此）。令牌只保存在本机浏览器。' }),
      U.h('div', { class: 'form-grid' }, [
        U.h('div', { class: 'field field-grow' }, [U.h('label', { text: '令牌' }), input]),
        U.h('div', { class: 'field field-actions' }, [
          U.h('button', { class: 'btn btn-primary', type: 'button', text: '保存令牌', onclick: function () {
            PP.api.setToken(input.value);
            alert('访问令牌已保存');
          }})
        ])
      ])
    ]);
  }

  /**
   * 视图每秒随状态刷新被重建，令牌输入框的值与焦点需要保留，
   * 否则刚输入的字符会被清空。只针对令牌框，不改变其他字段的既有行为。
   */
  function keepToken(root) {
    var n = root.querySelector('[id="settings-token"]');
    if (!n) return null;
    var keep = { value: n.value, focused: (document.activeElement === n), start: null, end: null };
    try { keep.start = n.selectionStart; keep.end = n.selectionEnd; } catch (e) { /* ignore */ }
    return keep;
  }

  function restoreToken(root, keep) {
    if (!keep) return;
    var n = root.querySelector('[id="settings-token"]');
    if (!n) return;
    n.value = keep.value;
    if (keep.focused) {
      n.focus();
      if (keep.start !== null && n.setSelectionRange) {
        try { n.setSelectionRange(keep.start, keep.end); } catch (e) { /* ignore */ }
      }
    }
  }

  function form(s) {
    var name = U.h('input', { class: 'input', type: 'text', value: s.userName || '', placeholder: '你的名字' });
    var pomo = U.h('input', { class: 'input input-num', type: 'number', min: '1', max: '180', value: String(s.pomodoroMinutes) });
    var sb = U.h('input', { class: 'input input-num', type: 'number', min: '1', max: '60', value: String(s.shortBreakMinutes) });
    var lb = U.h('input', { class: 'input input-num', type: 'number', min: '1', max: '120', value: String(s.longBreakMinutes) });
    var every = U.h('input', { class: 'input input-num', type: 'number', min: '1', max: '12', value: String(s.longBreakEvery) });
    var days = U.h('input', { class: 'input input-num', type: 'number', min: '1', max: '90', value: String(s.bufferDays) });
    var sound = U.h('input', { type: 'checkbox' });
    sound.checked = !!s.soundEnabled;

    return U.h('form', {
      class: 'form-grid',
      onsubmit: function (ev) {
        ev.preventDefault();
        PP.api.updateSettings({
          userName: name.value,
          pomodoroMinutes: Number(pomo.value),
          shortBreakMinutes: Number(sb.value),
          longBreakMinutes: Number(lb.value),
          longBreakEvery: Number(every.value),
          bufferDays: Number(days.value),
          soundEnabled: sound.checked
        }).then(function (res) {
          PP.store.set(res.state);
          alert('设置已保存');
        }).catch(function (err) { alert(err.message || String(err)); });
      }
    }, [
      U.h('div', { class: 'field field-grow' }, [U.h('label', { text: '姓名' }), name]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '番茄钟（分钟）' }), pomo]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '短休息（分钟）' }), sb]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '长休息（分钟）' }), lb]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '每几个钟长休息' }), every]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '缓冲区天数' }), days]),
      U.h('div', { class: 'field field-check' }, [U.h('label', { text: '音效' }), sound]),
      U.h('div', { class: 'field field-actions' }, [U.h('button', { class: 'btn btn-primary', type: 'submit', text: '保存设置' })])
    ]);
  }

  /** 导出：前端 Blob（零新端点） */
  function exportData() {
    PP.api.state().then(function (res) {
      var blob = new Blob([JSON.stringify(res.state, null, 2)], { type: 'application/json' });
      var url = URL.createObjectURL(blob);
      var a = U.h('a', { href: url, download: 'pomodoro-promise-' + U.todayStr() + '.json' });
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
    }).catch(function (err) { alert(err.message || String(err)); });
  }

  /** 导入：需二次确认（覆盖当前状态，不可逆） */
  function importData() {
    var input = U.h('input', { type: 'file', accept: 'application/json' });
    input.addEventListener('change', function () {
      var file = input.files && input.files[0];
      if (!file) return;
      if (!confirm('导入将【覆盖】当前全部数据，且无法撤销。确定继续？')) return;
      var reader = new FileReader();
      reader.onload = function () {
        var parsed;
        try { parsed = JSON.parse(reader.result); } catch (e) { alert('文件不是合法 JSON'); return; }
        PP.api.importState(parsed).then(function (res) {
          PP.store.set(res.state);
          alert('导入完成');
        }).catch(function (err) { alert(err.message || String(err)); });
      };
      reader.readAsText(file);
    });
    input.click();
  }

  return { render: render };
})();
