'use strict';

/** 清单视图：活动清单（新增/编辑/删除）+ 勾选提交为今日承诺。 */
window.PP = window.PP || {};
PP.views = PP.views || {};

PP.views.list = (function () {
  var U = PP.util;
  var S = PP.symbols;
  var selected = {};
  var editingId = null;

  function render(root, state) {
    U.clear(root);
    var items = (state.activityList || []).filter(function (a) { return !a.done; });

    root.appendChild(U.h('section', { class: 'card' }, [
      U.h('h2', { class: 'card-title', text: '活动清单' }),
      U.h('p', { class: 'muted', text: '想到什么写什么，不必排序、不必写做法，只写「完成后的状态」。右侧用铅笔写预估番茄钟数。' }),
      form(state, items)
    ]));
  }

  function form(state, items) {
    var titleInput = U.h('input', { class: 'input', type: 'text', id: 'activity-title', placeholder: '完成后的状态，例如「客厅整洁」' });
    var estInput = U.h('input', { class: 'input input-num', type: 'number', min: '0', step: '1', id: 'activity-estimate', placeholder: '预估番茄数' });
    var deadlineInput = U.h('input', { class: 'input', type: 'datetime-local', id: 'activity-deadline' });
    var unplannedInput = U.h('input', { type: 'checkbox', id: 'activity-unplanned' });

    var submitLabel = editingId ? '保存修改' : '添加到活动清单';
    var submitBtn = U.h('button', { class: 'btn btn-primary', type: 'submit', text: submitLabel });

    var cancelBtn = editingId ? U.h('button', {
      class: 'btn btn-ghost', type: 'button', text: '取消编辑',
      onclick: function () { editingId = null; PP.store.render(); }
    }) : null;

    var formEl = U.h('form', {
      class: 'form-row',
      onsubmit: function (ev) {
        ev.preventDefault();
        var payload = {
          title: titleInput.value,
          estimate: estInput.value === '' ? 0 : Number(estInput.value),
          deadline: deadlineInput.value || null,
          unplanned: unplannedInput.checked
        };
        var p;
        if (editingId) {
          p = PP.api.updateActivity(editingId, payload);
        } else {
          p = PP.api.createActivity(payload);
        }
        p.then(function (res) {
          editingId = null;
          PP.store.set(res.state);
          if (res.warnings && res.warnings.length) alert(res.warnings.join('\n'));
        }).catch(function (err) { alert(err.message || String(err)); });
      }
    }, [
      U.h('div', { class: 'field field-grow' }, [U.h('label', { text: '活动' }), titleInput]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '预估（番茄）' }), estInput]),
      U.h('div', { class: 'field' }, [U.h('label', { text: '最后期限' }), deadlineInput]),
      U.h('div', { class: 'field field-check' }, [U.h('label', { text: '计划外 U' }), unplannedInput]),
      U.h('div', { class: 'field field-actions' }, [submitBtn, cancelBtn])
    ]);

    var wrap = U.h('div', {}, [formEl]);

    if (!items.length) {
      wrap.appendChild(U.h('div', { class: 'empty' }, [
        U.h('p', { text: '活动清单是空的。' }),
        U.h('p', { class: 'muted', text: '先在上面加一条。清单是「可能要做」的表，没有承诺感。' })
      ]));
      return wrap;
    }

    var table = U.h('table', { class: 'table' });
    table.appendChild(U.h('thead', {}, [U.h('tr', {}, [
      U.h('th', { text: '选' }), U.h('th', { text: '活动' }), U.h('th', { text: '预估' }),
      U.h('th', { text: '最后期限' }), U.h('th', { text: '' })
    ])]));
    var tbody = U.h('tbody');
    items.forEach(function (a) {
      var cb = U.h('input', { type: 'checkbox' });
      cb.checked = !!selected[a.id];
      cb.addEventListener('change', function () {
        if (cb.checked) selected[a.id] = true; else delete selected[a.id];
      });
      var nameCell = U.h('td', {}, [
        a.unplanned ? S.unplannedPrefix() : null,
        U.h('span', { text: a.title }),
        a.estimate > 7 ? U.h('span', { class: 'tag tag-warn', title: '预估超过 7 个番茄钟，建议拆分', text: '建议拆分' }) : null
      ]);
      var editBtn = U.h('button', {
        class: 'btn btn-ghost btn-sm', text: '编辑',
        onclick: function () {
          editingId = a.id;
          PP.store.render();
          setTimeout(function () {
            var t = U.el('activity-title');
            var e = U.el('activity-estimate');
            if (t) { t.value = a.title; t.focus(); }
            if (e) e.value = a.estimate;
          }, 0);
        }
      });
      var delBtn = U.h('button', {
        class: 'btn btn-danger btn-sm', text: '删除',
        onclick: function () {
          if (!confirm('删除活动「' + a.title + '」？')) return;
          PP.api.deleteActivity(a.id).then(function (r) { PP.store.set(r.state); }).catch(function (err) { alert(err.message); });
        }
      });
      tbody.appendChild(U.h('tr', {}, [
        U.h('td', {}, [cb]),
        nameCell,
        U.h('td', { text: String(a.estimate) }),
        U.h('td', { text: a.deadline ? a.deadline.replace('T', ' ') : '' }),
        U.h('td', {}, [editBtn, delBtn])
      ]));
    });
    table.appendChild(tbody);
    wrap.appendChild(table);

    var chosen = Object.keys(selected).filter(function (id) {
      return items.some(function (a) { return a.id === id; });
    });
    wrap.appendChild(U.h('div', { class: 'row row-actions' }, [
      U.h('button', {
        class: 'btn btn-primary',
        text: chosen.length ? '提交 ' + chosen.length + ' 项为今日承诺' : '勾选后提交为今日承诺',
        onclick: function () {
          if (!chosen.length) { alert('请先勾选至少一个活动'); return; }
          PP.api.commit(chosen).then(function (res) {
            selected = {};
            PP.store.set(res.state);
            if (res.warnings && res.warnings.length) alert(res.warnings.join('\n'));
          }).catch(function (err) { alert(err.message || String(err)); });
        }
      })
    ]));

    return wrap;
  }

  return { render: render };
})();
