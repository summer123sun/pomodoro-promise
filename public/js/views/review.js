'use strict';

/** 回顾视图：记录表四列 + 统计 + 鼓-缓冲区-绳子 + 每日回顾四阶段。 */
window.PP = window.PP || {};
PP.views = PP.views || {};

PP.views.review = (function () {
  var U = PP.util;

  var lastStats = null;
  var lastRecords = null;
  var lastReview = null;

  function render(root, state) {
    U.clear(root);

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '记录表' }),
      U.h('p', { class: 'muted', text: '起步阶段只跟踪「每天完成的番茄钟数」就够了；后期加两列：预估误差与重估次数。' }),
      recordsTable(state)
    ]));

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '统计' }),
      statsBlock(state)
    ]));

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '鼓 · 缓冲区 · 绳子' }),
      ropeBlock(state)
    ]));

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '每日回顾' }),
      U.h('p', { class: 'muted', text: '四步走完并留痕：跟踪 → 记录 → 处理 → 可视化。' }),
      reviewBlock(state)
    ]));
  }

  function recordsTable(state) {
    var table = U.h('table', { class: 'table' });
    table.appendChild(U.h('thead', {}, [U.h('tr', {}, [
      U.h('th', { text: '日期' }), U.h('th', { text: '番茄钟数' }),
      U.h('th', { text: '预估误差' }), U.h('th', { text: '重估次数' })
    ])]));
    var tbody = U.h('tbody');
    var rows = [];
    if (lastRecords) {
      lastRecords.forEach(function (r) { rows.push({ date: r.date, pomodoros: r.pomodoros, error: r.estimateError, re: r.reestimates, live: false }); });
    }
    rows.push({
      date: state.today.date, pomodoros: state.today.pomodorosCompleted || 0,
      error: errOf(state), re: reOf(state), live: true
    });
    rows.sort(function (a, b) { return a.date < b.date ? 1 : a.date > b.date ? -1 : 0; });
    rows.forEach(function (r) {
      tbody.appendChild(U.h('tr', { class: r.live ? 'row-live' : '' }, [
        U.h('td', {}, [U.h('span', { text: r.date }), r.live ? U.h('span', { class: 'tag tag-today', text: '今日' }) : null]),
        U.h('td', { text: String(r.pomodoros) }),
        U.h('td', { class: r.error < 0 ? 'neg' : (r.error > 0 ? 'pos' : ''), text: (r.error > 0 ? '+' : '') + String(r.error) }),
        U.h('td', { text: String(r.re) })
      ]));
    });
    table.appendChild(tbody);
    return U.h('div', {}, [
      table,
      U.h('p', { class: 'muted', text: '预估误差 = 预留方格总数 − 实际消耗番茄钟数：正数为高估，负数为低估。' })
    ]);
  }

  function errOf(state) {
    return (state.today.committed || []).reduce(function (sum, e) {
      if (!e.completed) return sum;
      var reserved = (e.slots || []).filter(function (s) { return s.kind === 'box'; }).length;
      var used = (e.slots || []).filter(function (s) { return s.filled; }).length;
      return sum + (reserved - used);
    }, 0);
  }

  function reOf(state) {
    return (state.today.committed || []).filter(function (e) {
      return (e.slots || []).some(function (s) { return s.kind !== 'box'; });
    }).length;
  }

  function statsBlock(state) {
    var box = U.h('div', { class: 'stat-grid' });
    if (!lastStats) {
      box.appendChild(U.h('p', { class: 'muted', text: '统计加载中…' }));
      return box;
    }
    box.appendChild(stat('日均番茄数', lastStats.avgDailyPomodoros.toFixed(1), '最近 6 个已完成自然日的标准长度番茄钟日均（不含当日）'));
    box.appendChild(stat('平均每活动番茄数', lastStats.avgPomodorosPerActivity.toFixed(1), '累计完成番茄钟数 ÷ 已完成活动数'));
    box.appendChild(stat('平均滞留天数', lastStats.avgLeadTimeDays.toFixed(1), '从写下到完成的天数'));
    return box;
  }

  function stat(label, value, hint) {
    return U.h('div', { class: 'stat' }, [
      U.h('div', { class: 'stat-label', text: label }),
      U.h('div', { class: 'stat-value', text: value }),
      U.h('div', { class: 'stat-hint muted', text: hint })
    ]);
  }

  function ropeBlock(state) {
    var box = U.h('div', {});
    if (!lastStats) {
      box.appendChild(U.h('p', { class: 'muted', text: '加载中…' }));
      return box;
    }
    var rope = lastStats.drumBufferRope;
    var grid = U.h('div', { class: 'stat-grid' }, [
      stat('鼓（近 6 个已完成自然日日均）', rope.drum.toFixed(1), '每天完成的番茄钟数'),
      stat('缓冲区（清单预估）', String(rope.buffer), '未完成活动的预估总和'),
      stat('目标缓冲区', String(Math.round(rope.target)), '鼓 × ' + rope.bufferDays + ' 天')
    ]);
    box.appendChild(grid);
    var msg = '';
    var cls = 'notice';
    if (rope.status === 'surplus') {
      cls = 'notice notice-warn';
      msg = '缓冲区过剩：清单里选项太多，容易挑花眼。该做取舍了。';
    } else if (rope.status === 'scarce') {
      cls = 'notice notice-warn';
      msg = '缓冲区萧条：清单太空，拽不出新活动了。可以再补充一些。';
    } else {
      cls = 'notice notice-ok';
      msg = '缓冲区与目标相当，节奏健康。';
    }
    box.appendChild(U.h('div', { class: cls }, [U.h('span', { text: msg })]));
    box.appendChild(U.h('p', { class: 'muted', text: '今日已完成 ' + rope.todayPomodoros + ' 个番茄钟（当日数仅供参考，判定只用日均鼓）。' }));
    return box;
  }

  var STAGES = [
    { key: 'tracked', label: '① 跟踪', desc: '今天实际发生了什么：完成几个番茄钟、中断几次。' },
    { key: 'recorded', label: '② 记录', desc: '把原始数据抄进记录表格。' },
    { key: 'processed', label: '③ 处理', desc: '把抽象数据变成结论：平均几个番茄钟、平均滞留几天。' },
    { key: 'visualized', label: '④ 可视化', desc: '组织信息，找出改进点，形成自己的流程。' }
  ];

  function reviewBlock(state) {
    var wrap = U.h('div', {});
    var stages = (lastReview && lastReview.stages) || { tracked: false, recorded: false, processed: false, visualized: false };
    STAGES.forEach(function (st) {
      var done = !!stages[st.key];
      var btnEl = U.h('button', {
        class: 'btn ' + (done ? 'btn-ok' : 'btn-ghost'),
        text: st.label + (done ? ' ✓' : ''),
        onclick: function () {
          PP.api.review(state.today.date, st.key).then(function (res) {
            lastReview = res.review;
            PP.store.set(res.state);
          }).catch(function (err) { alert(err.message || String(err)); });
        }
      });
      wrap.appendChild(U.h('div', { class: 'stage-row' + (done ? ' stage-done' : '') }, [
        btnEl,
        U.h('div', { class: 'stage-desc' }, [
          U.h('div', { text: st.desc }),
          done ? U.h('div', { class: 'muted', text: '已留痕' }) : null
        ])
      ]));
    });
    if (lastReview && lastReview.notes && lastReview.notes.length) {
      var ul = U.h('ul', { class: 'notes' });
      lastReview.notes.forEach(function (n) { ul.appendChild(U.h('li', { text: n })); });
      wrap.appendChild(U.h('div', { class: 'notice notice-info' }, [
        U.h('strong', { text: '回顾结论' }), ul
      ]));
    }
    var reviewed = lastReview ? lastReview.reviewed : false;
    wrap.appendChild(U.h('div', { class: 'notice ' + (reviewed ? 'notice-ok' : '') }, [
      U.h('span', { text: reviewed ? '今日回顾已完成（reviewed = true）' : '走完第 ④ 步即标记 reviewed' })
    ]));
    return wrap;
  }

  /** 拉取统计与记录（非阻塞，失败保持占位） */
  function load() {
    PP.api.stats().then(function (res) { lastStats = res.stats; PP.store.render(); }).catch(function () {});
    PP.api.records().then(function (res) { lastRecords = res.records; PP.store.render(); }).catch(function () {});
  }

  return { render: render, load: load };
})();
