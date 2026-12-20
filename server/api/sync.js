'use strict';

/**
 * 同步端点（SPEC §14.6）。
 *
 *   GET  /api/sync/state                 -> { ok, rev, state }
 *   GET  /api/sync/changes?since=&limit= -> { ok, rev, changes, hasMore, truncated }
 *   POST /api/sync/push                  -> { ok, rev, applied, merged, conflicts, errors, state }
 *
 * LWW 裁决全部发生在服务端（server/sync/merge.js），客户端只负责带时间戳推入与回填返回值。
 */

const rules = require('../domain/rules');
const settingsApi = require('./settings');
const entities = require('../sync/entities');
const merge = require('../sync/merge');
const log = require('../sync/log');

function revOf(state) {
  return state.sync && typeof state.sync.rev === 'number' ? state.sync.rev : 0;
}

/** GET /api/sync/state —— 权威全量状态 */
function getState(state) {
  return { ok: true, rev: revOf(state), state: state };
}

/** GET /api/sync/changes —— 增量拉取 */
function getChanges(state, query) {
  const q = query || {};
  const sinceRaw = Number(q.since);
  const since = isFinite(sinceRaw) && sinceRaw > 0 ? Math.floor(sinceRaw) : 0;
  const limitRaw = Number(q.limit);
  let limit = isFinite(limitRaw) && limitRaw > 0 ? Math.floor(limitRaw) : 200;
  if (limit > log.LOG_LIMIT) limit = log.LOG_LIMIT;

  const sync = state.sync || log.emptySync(null);
  const entries = Array.isArray(sync.log) ? sync.log : [];
  const logMinRev = typeof sync.logMinRev === 'number' ? sync.logMinRev : 0;
  const truncated = since < logMinRev;

  // sync.log 按 rev 非递减追加：二分定位第一条 rev > since 的条目，避免全量扫描
  let lo = 0;
  let hi = entries.length;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (entries[mid].rev > since) hi = mid; else lo = mid + 1;
  }
  const page = entries.slice(lo, lo + limit);
  const hasMore = truncated || (entries.length - lo) > page.length;

  return {
    ok: true,
    rev: revOf(state),
    changes: page,
    hasMore: hasMore,
    truncated: truncated
  };
}

/** 推入前的规则校验（服务端是规则的唯一实现处，客户端不得绕过） */
function validateEntity(p, value, state) {
  if (value === null) return null;
  if (typeof value !== 'object' || Array.isArray(value)) return '实体值必须是对象';
  if (p.kind === 'activity') {
    if (typeof value.title !== 'string' || !value.title.trim()) return '活动标题不能为空';
    if (value.estimate !== undefined) {
      try { rules.validateEstimate(value.estimate); } catch (err) { return err.message; }
    }
    return null;
  }
  if (p.kind === 'committed') {
    if (!Array.isArray(value.slots)) return '今日待办条目缺少 slots';
    return null;
  }
  if (p.kind === 'unplannedUrgent') {
    if (typeof value.title !== 'string' || !value.title.trim()) return '中断事项标题不能为空';
    return null;
  }
  if (p.kind === 'record') {
    if (typeof value.date !== 'string' || !value.date) return '记录行缺少 date';
    return null;
  }
  if (p.kind === 'settings') {
    if (!Object.prototype.hasOwnProperty.call(value, p.key)) return '实体值缺少字段 ' + p.key;
    try { settingsApi.validateValue(p.key, value[p.key]); } catch (err) { return err.message; }
    return null;
  }
  if (p.kind === 'todayField') {
    if (p.key === 'date') {
      if (typeof value.date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value.date)) return '日期格式必须是 YYYY-MM-DD';
    }
    if (p.key === 'pomodorosCompleted') {
      if (!Number.isInteger(value.pomodorosCompleted)) return '番茄计数必须是整数';
    }
    if (p.key === 'pomodorosByMinutes') {
      const buckets = value.pomodorosByMinutes;
      if (!buckets || typeof buckets !== 'object' || Array.isArray(buckets)) return '番茄分桶必须是对象';
      const keys = Object.keys(buckets);
      for (let i = 0; i < keys.length; i++) {
        if (!Number.isInteger(buckets[keys[i]])) return '番茄分桶的计数必须是整数';
      }
    }
    return null;
  }
  return null;
}

/** POST /api/sync/push —— 客户端推入本地改动，服务端做字段级 LWW */
function push(state, body) {
  const b = body || {};
  const incoming = Array.isArray(b.changes) ? b.changes : [];
  const applied = [];
  const merged = [];
  const conflicts = [];
  const errors = [];

  const serverEnts = entities.extractEntities(state);
  const accepted = [];

  for (let i = 0; i < incoming.length; i++) {
    const ch = incoming[i] || {};
    const path = typeof ch.path === 'string' ? ch.path : '';
    if (!path) { errors.push({ path: path, error: '缺少 path' }); continue; }
    const p = entities.parsePath(path);
    if (!p) { errors.push({ path: path, error: '未知的实体路径' }); continue; }

    const value = ch.value === undefined ? null : ch.value;
    const problem = validateEntity(p, value, state);
    if (problem) { errors.push({ path: path, error: problem }); continue; }

    const serverEnv = serverEnts[path] || null;
    const clientEnv = {
      value: value,
      updatedAt: typeof ch.updatedAt === 'string' ? ch.updatedAt : null,
      fieldUpdatedAt: entities.sortedFieldTs(ch.fieldUpdatedAt)
    };

    const res = merge.mergeEntity(serverEnv, clientEnv);
    const wrote = entities.applyEntity(state, path, res, 0);
    if (!wrote) { errors.push({ path: path, error: '该路径不支持写入' }); continue; }

    serverEnts[path] = { value: res.value, updatedAt: res.updatedAt, fieldUpdatedAt: res.fieldUpdatedAt };
    if (!serverEnv) applied.push(path); else merged.push(path);
    for (let c = 0; c < res.conflicts.length; c++) {
      const cf = res.conflicts[c];
      conflicts.push({
        path: path,
        type: cf.type,
        field: cf.field,
        serverTs: cf.serverTs,
        clientTs: cf.clientTs
      });
    }
    accepted.push({
      path: path,
      value: res.value,
      updatedAt: res.updatedAt,
      fieldUpdatedAt: res.fieldUpdatedAt
    });
  }

  const now = rules.nowIso();
  if (accepted.length) log.appendChanges(state, accepted, now);
  log.appendConflicts(state, conflicts);

  return {
    ok: true,
    rev: revOf(state),
    applied: applied,
    merged: merged,
    conflicts: conflicts,
    errors: errors,
    state: state
  };
}

module.exports = { getState: getState, getChanges: getChanges, push: push };
