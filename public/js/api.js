'use strict';

/** 后端 API 封装。所有写操作返回完整新状态，前端整体重渲染。 */
window.PP = window.PP || {};

PP.api = (function () {
  function request(method, path, body) {
    var opts = { method: method, headers: { 'Content-Type': 'application/json' } };
    if (body !== undefined) opts.body = JSON.stringify(body);
    return fetch(path, opts).then(function (res) {
      return res.text().then(function (text) {
        var data = null;
        try { data = text ? JSON.parse(text) : null; } catch (e) { data = null; }
        if (!res.ok || !data || data.ok === false) {
          var msg = (data && data.error) ? data.error : ('请求失败（' + res.status + '）');
          var err = new Error(msg);
          err.status = res.status;
          throw err;
        }
        return data;
      });
    });
  }

  function get(path) { return request('GET', path); }
  function post(path, body) { return request('POST', path, body || {}); }
  function put(path, body) { return request('PUT', path, body || {}); }
  function patch(path, body) { return request('PATCH', path, body || {}); }
  function del(path) { return request('DELETE', path); }

  return {
    get: get, post: post, put: put, patch: patch, del: del,
    state: function () { return get('/api/state'); },
    activities: function () { return get('/api/activities'); },
    createActivity: function (b) { return post('/api/activities', b); },
    updateActivity: function (id, b) { return patch('/api/activities/' + id, b); },
    deleteActivity: function (id) { return del('/api/activities/' + id); },
    commit: function (ids) { return post('/api/today/commit', { activityIds: ids }); },
    pick: function (activityId) { return post('/api/today/pick', { activityId: activityId }); },
    mark: function (b) { return post('/api/today/mark', b); },
    slot: function (activityId, reestimateCount) {
      var body = { activityId: activityId };
      if (reestimateCount !== undefined && reestimateCount !== null) body.reestimateCount = reestimateCount;
      return post('/api/today/slot', body);
    },
    finish: function (activityId) { return post('/api/today/finish', { activityId: activityId }); },
    undoFinish: function (activityId) { return post('/api/today/undo-finish', { activityId: activityId }); },
    startTimer: function (b) { return post('/api/timer/start', b || {}); },
    pauseTimer: function () { return post('/api/timer/pause'); },
    resumeTimer: function () { return post('/api/timer/resume'); },
    stopTimer: function () { return post('/api/timer/stop', { reason: 'void' }); },
    timerState: function () { return get('/api/timer/state'); },
    ackTimer: function () { return post('/api/timer/ack'); },
    records: function () { return get('/api/records'); },
    review: function (date, stage) { return post('/api/review', { date: date, stage: stage }); },
    stats: function () { return get('/api/stats'); },
    settings: function () { return get('/api/settings'); },
    updateSettings: function (b) { return put('/api/settings', b); },
    importState: function (state) { return post('/api/import', { state: state }); }
  };
})();
