'use strict';

/** 前端状态仓库 + 整体重渲染调度。 */
window.PP = window.PP || {};

PP.store = (function () {
  var current = null;
  var listeners = [];
  var view = 'today';

  function get() { return current; }

  function set(next) {
    current = next;
    render();
  }

  function subscribe(fn) { listeners.push(fn); }

  function render() {
    if (!current) return;
    listeners.forEach(function (fn) {
      try { fn(current, view); } catch (e) { console.error(e); }
    });
  }

  function setView(next) { view = next; render(); }
  function getView() { return view; }

  /** 统一的写操作包装：成功后用后端返回的完整状态整体重渲染 */
  function mutate(promise) {
    return promise.then(function (res) {
      if (res && res.state) set(res.state);
      return res;
    });
  }

  return {
    get: get, set: set, subscribe: subscribe, render: render,
    setView: setView, getView: getView, mutate: mutate
  };
})();
