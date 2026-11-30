'use strict';

/** 所有写操作完成后返回完整的新状态（SPEC §8 约定）。 */
function ok(state, extra) {
  return Object.assign({ ok: true, state: state }, extra || {});
}

function fail(err) {
  const status = err && err.statusCode ? err.statusCode : 400;
  return { ok: false, status: status, error: (err && err.message) || '请求无法处理' };
}

module.exports = { ok: ok, fail: fail };
