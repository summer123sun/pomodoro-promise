'use strict';

/**
 * 原书符号系统渲染（SPEC §9.2）：
 *  □ 空心方格 / 方格内红色 X / ○ 圆圈内 X（二次预估） / △ 三角形内 X（三次预估）
 *  ' 撇号 = 内部中断    - 减号 = 外部中断    U 前缀 = 计划外
 */
window.PP = window.PP || {};

PP.symbols = (function () {
  var U = PP.util;

  function slotNode(slot, idx) {
    var kind = slot.kind;
    var cls = 'sym sym-' + kind + (slot.filled ? ' sym-filled' : '');
    var label = slot.filled ? 'X' : '';
    var title = kind === 'box' ? '预估格' : (kind === 'circle' ? '二次预估' : '三次预估');
    var node = U.h('span', {
      class: cls, title: title,
      'data-slot-index': idx,
      'aria-label': title + (slot.filled ? '（已完成）' : '（未完成）')
    }, [label]);
    return node;
  }

  /** 渲染一行的预估格序列（按 slots 顺序：所有 box -> 所有 circle -> 所有 triangle） */
  function slotsRow(entry) {
    var wrap = U.h('span', { class: 'slots' });
    (entry.slots || []).forEach(function (slot, i) { wrap.appendChild(slotNode(slot, i)); });
    return wrap;
  }

  /** 中断标记：撇号 / 减号 */
  function marksRow(entry) {
    var wrap = U.h('span', { class: 'marks' });
    (entry.internalMarks || []).forEach(function () {
      wrap.appendChild(U.h('span', { class: 'mark mark-internal', title: '内部中断', text: "'" }));
    });
    (entry.externalMarks || []).forEach(function () {
      wrap.appendChild(U.h('span', { class: 'mark mark-external', title: '外部中断', text: '-' }));
    });
    return wrap;
  }

  /** 计划外紧急条目前缀 */
  function unplannedPrefix() {
    return U.h('span', { class: 'u-mark', title: '计划外（Unplanned）', text: 'U' });
  }

  return { slotNode: slotNode, slotsRow: slotsRow, marksRow: marksRow, unplannedPrefix: unplannedPrefix };
})();
