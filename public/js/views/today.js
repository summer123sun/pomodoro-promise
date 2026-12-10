'use strict';

/** 今日视图：番茄钟 + 当前活动 + 今日待办 + 计划外紧急。 */
window.PP = window.PP || {};
PP.views = PP.views || {};

PP.views.today = (function () {
  var U = PP.util;
  var S = PP.symbols;

  function render(root, state) {
    U.clear(root);
    var today = state.today;

    root.appendChild(section('今日 · ' + U.weekdayCn(today.date), [
      timerBlock(state),
      currentBlock(state),
      todoBlock(state),
      urgentBlock(state)
    ]));
  }

  function section(title, children) {
    return U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: title })
    ].concat(children));
  }

  function timerBlock(state) {
    var t = state.timer;
    var running = t.status === 'running';
    var paused = t.status === 'paused';
    var kind = PP.timer.kindLabel(t.kind);

    var actions = U.h('div', { class: 'row row-actions' });
    if (!running && !paused) {
      actions.appendChild(btn('开始番茄钟', 'primary', function () { startTimer(state); }));
      actions.appendChild(btn('事务钟 40 分钟', 'ghost', function () {
        PP.api.startTimer({ kind: 'transaction', minutes: 40 })
          .then(function (r) { PP.store.set(r.state); })
          .catch(showErr);
      }));
    } else if (running) {
      actions.appendChild(btn('暂停', 'ghost', function () {
        PP.api.pauseTimer().then(function (r) { PP.store.set(r.state); }).catch(showErr);
      }));
      actions.appendChild(btn('放弃（作废）', 'danger', function () {
        if (!confirm('放弃当前番茄钟？该钟将作废，不计入任何统计。')) return;
        PP.api.stopTimer().then(function (r) {
          PP.sound.thunk();
          PP.store.set(r.state);
          PP.timer.flashTitle('该番茄钟已作废');
        }).catch(showErr);
      }));
    } else {
      actions.appendChild(btn('继续', 'primary', function () {
        PP.api.resumeTimer().then(function (r) { PP.store.set(r.state); }).catch(showErr);
      }));
    }

    var meta = U.h('div', { class: 'row row-meta' }, [
      chip('今日番茄 ' + (state.today.pomodorosCompleted || 0)),
      chip('作废 ' + (state.timer.voidedCount || 0)),
      chip('未完成预估 ' + totalReserved(state))
    ]);

    return U.h('div', { class: 'timer-block' }, [
      PP.timer.ring(t),
      U.h('div', { class: 'timer-meta' }, [
        U.h('div', { class: 'timer-state', text: statusText(t) + ' · ' + kind }),
        meta,
        actions
      ])
    ]);
  }

  function statusText(t) {
    if (t.status === 'running') return '进行中';
    if (t.status === 'paused') return '已暂停';
    return '空闲';
  }

  function totalReserved(state) {
    return (state.today.committed || []).reduce(function (sum, e) {
      return sum + (e.slots || []).filter(function (s) { return s.kind === 'box'; }).length;
    }, 0);
  }

  function currentBlock(state) {
    var today = state.today;
    var entry = (today.committed || []).filter(function (e) { return e.activityId === today.currentActivityId; })[0];
    if (!entry) {
      return U.h('div', { class: 'empty' }, [
        U.h('p', { text: '还没有当前活动。' }),
        U.h('p', { class: 'muted', text: '到「清单」勾选活动，提交为今日承诺，再点一条设为当前活动。' })
      ]);
    }

    var title = U.h('div', { class: 'current-title' }, [
      U.h('strong', { text: entry.title }),
      S.marksRow(entry)
    ]);

    var controls = U.h('div', { class: 'row row-actions' });
    controls.appendChild(btn('完成活动', 'primary', function () {
      PP.api.finish(entry.activityId).then(function (r) { PP.store.set(r.state); }).catch(showErr);
    }));
    controls.appendChild(btn('撤销完成', 'ghost', function () {
      PP.api.undoFinish(entry.activityId).then(function (r) { PP.store.set(r.state); }).catch(showErr);
    }));

    var markRow = U.h('div', { class: 'row row-actions' }, [
      btn('内部中断（\'）', 'ghost', function () {
        var title2 = prompt('内部中断：想到什么事？记下来，然后继续。');
        if (!title2) return;
        PP.api.mark({ type: 'internal', title: title2, place: 'today' })
          .then(function (r) { PP.store.set(r.state); }).catch(showErr);
      }),
      btn('外部中断（-）', 'ghost', function () {
        var title2 = prompt('外部中断：谁来打断你？记下来，然后继续。');
        if (!title2) return;
        PP.api.mark({ type: 'external', title: title2, place: 'today' })
          .then(function (r) { PP.store.set(r.state); }).catch(showErr);
      })
    ]);

    var reestimate = reestimateBlock(state, entry);

    return U.h('div', { class: 'current-block' }, [title, S.slotsRow(entry), reestimate, controls, markRow]);
  }

  /** R6：重估提示 —— 询问「还需要几个番茄钟？」，数量决定追加的圆圈/三角形个数 */
  function reestimateBlock(state, entry) {
    if (entry.needsSplit) {
      return U.h('div', { class: 'notice notice-warn' }, [
        U.h('strong', { text: '建议拆分活动：' }),
        U.h('span', { text: '三次预估仍不够，说明这项活动太复杂。停下来分析原因，拆成更小的活动。' })
      ]);
    }
    if (!entry.pendingReestimate) return null;
    var isCircle = entry.pendingReestimate.next === 'circle';
    var input = U.h('input', {
      type: 'number', min: '1', max: '99', value: '1', id: 'reestimate-count',
      class: 'input input-num'
    });
    return U.h('div', { class: 'notice notice-info' }, [
      U.h('div', {}, [
        U.h('strong', { text: isCircle ? '方格用完了 —— 二次预估：' : '圆圈用完了 —— 三次预估：' }),
        U.h('span', { text: '这项活动还需要几个番茄钟？' })
      ]),
      U.h('div', { class: 'row row-actions' }, [
        input,
        btn('追加', 'primary', function () {
          var n = parseInt(input.value, 10);
          if (!isFinite(n) || n < 1) { alert('请输入 >= 1 的整数'); return; }
          PP.api.slot(entry.activityId, n)
            .then(function (r) { PP.store.set(r.state); }).catch(showErr);
        }),
        U.h('span', { class: 'muted', text: '数量 = 二次预估的数目（原书第 5 章）' })
      ])
    ]);
  }

  function todoBlock(state) {
    var list = state.today.committed || [];
    // R2：一个番茄钟内不切换当前活动（SPEC §7 R2）
    var timerBusy = !!(state.timer && (state.timer.status === 'running' || state.timer.status === 'paused'));
    if (!list.length) {
      return U.h('div', { class: 'empty' }, [
        U.h('p', { text: '今日待办是空的。' }),
        U.h('p', { class: 'muted', text: '早晨从活动清单挑几项填进来 —— 挑中即代表拒绝了没选的，这就是专注力的来源。' })
      ]);
    }
    var wrap = U.h('div', { class: 'todo-list' });
    list.forEach(function (entry) {
      var row = U.h('div', { class: 'todo-row' + (entry.completed ? ' todo-done' : '') }, [
        U.h('button', {
          class: 'btn btn-pick' + (entry.activityId === state.today.currentActivityId ? ' btn-current' : ''),
          title: timerBusy ? '番茄钟进行中，不能切换当前活动（等响铃后再切换）' : '设为当前活动（任一时刻只有一个）',
          text: entry.activityId === state.today.currentActivityId ? '●' : '○',
          disabled: timerBusy,
          onclick: function () {
            if (timerBusy) { showErr({ message: '番茄钟进行中，不能切换当前活动（等响铃后再切换）' }); return; }
            PP.api.pick(entry.activityId).then(function (r) { PP.store.set(r.state); }).catch(showErr);
          }
        }),
        U.h('div', { class: 'todo-main' }, [
          U.h('div', { class: 'todo-title' }, [
            U.h('span', { text: entry.title }),
            S.marksRow(entry),
            entry.completed ? U.h('span', { class: 'tag tag-done', text: '已完成' }) : null
          ]),
          S.slotsRow(entry)
        ])
      ]);
      wrap.appendChild(row);
    });
    if (timerBusy) {
      wrap.appendChild(U.h('p', { class: 'muted', text: '番茄钟进行中，当前活动已锁定；等响铃或休息结束后才能切换。' }));
    }
    return wrap;
  }

  function urgentBlock(state) {
    var items = state.today.unplannedUrgent || [];
    if (!items.length) {
      return U.h('div', { class: 'empty empty-sm' }, [
        U.h('p', { class: 'muted', text: '计划外紧急区是空的。中断时把事情记在这里，就不用记在脑子里。' })
      ]);
    }
    var wrap = U.h('div', { class: 'urgent-list' });
    items.forEach(function (item) {
      wrap.appendChild(U.h('div', { class: 'urgent-row' + (item.done ? ' urgent-done' : '') }, [
        U.h('span', { class: 'mark ' + (item.from === 'internal' ? 'mark-internal' : 'mark-external'), text: item.from === 'internal' ? "'" : '-' }),
        U.h('span', { class: 'urgent-title', text: item.title })
      ]));
    });
    return wrap;
  }

  function startTimer(state) {
    var activityId = state.today.currentActivityId;
    if (!activityId) { alert('请先选一个当前活动'); return; }
    PP.api.startTimer({ kind: 'focus', minutes: state.settings.pomodoroMinutes, activityId: activityId })
      .then(function (r) { PP.store.set(r.state); })
      .catch(showErr);
  }

  function btn(label, kind, onclick) {
    return U.h('button', { class: 'btn btn-' + kind, text: label, onclick: onclick });
  }

  function chip(text) { return U.h('span', { class: 'chip', text: text }); }

  function showErr(err) { alert(err.message || String(err)); }

  return { render: render, showErr: showErr, btn: btn, chip: chip };
})();
