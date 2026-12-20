'use strict';

/** 通用工具：DOM、日期、格式化。全局命名空间 PP（不使用 ES Modules）。 */
window.PP = window.PP || {};

PP.util = (function () {
  function el(id) { return document.getElementById(id); }

  function h(tag, attrs, children) {
    var node = document.createElement(tag);
    if (attrs) {
      Object.keys(attrs).forEach(function (k) {
        if (k === 'class') node.className = attrs[k];
        else if (k === 'text') node.textContent = attrs[k];
        else if (k === 'html') node.innerHTML = attrs[k];
        else if (k.indexOf('on') === 0 && typeof attrs[k] === 'function') node.addEventListener(k.slice(2), attrs[k]);
        else if (attrs[k] !== null && attrs[k] !== undefined && attrs[k] !== false) node.setAttribute(k, attrs[k]);
      });
    }
    (children || []).forEach(function (c) {
      if (c === null || c === undefined) return;
      node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
    });
    return node;
  }

  function clear(node) { while (node && node.firstChild) node.removeChild(node.firstChild); }

  function pad2(n) { return (n < 10 ? '0' : '') + n; }

  function fmtClock(totalSeconds) {
    var s = Math.max(0, Math.round(totalSeconds || 0));
    var m = Math.floor(s / 60);
    var sec = s % 60;
    if (m > 99) m = 99;
    return pad2(m) + ':' + pad2(sec);
  }

  function fmtDate(iso) {
    if (!iso) return '';
    var d = new Date(iso);
    if (isNaN(d.getTime())) return '';
    return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
  }

  function todayStr() {
    var d = new Date();
    return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
  }

  function weekdayCn(isoDate) {
    var names = ['日', '一', '二', '三', '四', '五', '六'];
    var parts = String(isoDate || todayStr()).split('-');
    var d = new Date(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2]));
    return '星期' + names[d.getDay()];
  }

  function escapeHtml(s) {
    return String(s === null || s === undefined ? '' : s)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function debounce(fn, wait) {
    var t = null;
    return function () {
      var args = arguments, self = this;
      if (t) clearTimeout(t);
      t = setTimeout(function () { fn.apply(self, args); }, wait);
    };
  }

  /** 卡片段落：section.card > h2.card-title + children */
  function card(title, children) {
    return h('section', { class: 'card' }, [
      h('h2', { class: 'card-title', text: title })
    ].concat(children));
  }

  /** 统一的错误提示文案 */
  function alertErr(err) { alert(err.message || String(err)); }

  return {
    el: el, h: h, clear: clear, pad2: pad2, fmtClock: fmtClock, fmtDate: fmtDate,
    todayStr: todayStr, weekdayCn: weekdayCn, escapeHtml: escapeHtml, debounce: debounce,
    card: card, alertErr: alertErr
  };
})();
