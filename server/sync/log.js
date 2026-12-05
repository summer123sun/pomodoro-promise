'use strict';

/**
 * 同步账本：全局 rev、变更日志裁剪、冲突记录、迁移补齐（SPEC §14.2 / §14.7）。
 *
 * state.sync 的形状：
 *   {
 *     rev: 42,
 *     updatedAt: "ISO",
 *     meta: { "<path>": { updatedAt, fieldUpdatedAt, rev } },
 *     log: [ { path, value, updatedAt, fieldUpdatedAt, rev } ],   // 最近 500 条
 *     logMinRev: 12,     // 被裁掉的条目中的最大 rev（客户端 since < 它就得全量拉）
 *     conflicts: [ { path, type, field, serverTs, clientTs } ]   // 最近 200 条
 *   }
 */

const entities = require('./entities');

const LOG_LIMIT = 500;
const CONFLICT_LIMIT = 200;

function emptySync(now) {
  return { rev: 0, updatedAt: now || null, meta: {}, log: [], logMinRev: 0, conflicts: [] };
}

/**
 * 保证 state.sync 存在且形状正确；并对「没有元数据」的实体做迁移补齐。
 * 迁移语义（SPEC §14.5）：旧数据被赋予「迁移时刻」的时间戳，
 * 于是迁移之前产生的客户端改动不会覆盖服务端现有值。
 */
function ensureSync(state, now) {
  let changed = false;
  if (!state.sync || typeof state.sync !== 'object' || Array.isArray(state.sync)) {
    state.sync = emptySync(now);
    changed = true;
  } else {
    const sync = state.sync;
    if (typeof sync.rev !== 'number' || !isFinite(sync.rev)) { sync.rev = 0; changed = true; }
    if (typeof sync.updatedAt !== 'string') { sync.updatedAt = now || null; changed = true; }
    if (!sync.meta || typeof sync.meta !== 'object' || Array.isArray(sync.meta)) { sync.meta = {}; changed = true; }
    if (!Array.isArray(sync.log)) { sync.log = []; changed = true; }
    if (typeof sync.logMinRev !== 'number') { sync.logMinRev = 0; changed = true; }
    if (!Array.isArray(sync.conflicts)) { sync.conflicts = []; changed = true; }
  }

  const ents = entities.extractEntities(state);
  const paths = Object.keys(ents).sort();
  for (let i = 0; i < paths.length; i++) {
    const path = paths[i];
    if (state.sync.meta[path]) continue;
    const ft = {};
    const fields = Object.keys(ents[path].value || {}).sort();
    for (let f = 0; f < fields.length; f++) ft[fields[f]] = now;
    state.sync.meta[path] = { updatedAt: now, fieldUpdatedAt: ft, rev: state.sync.rev };
    changed = true;
  }

  return changed;
}

/** 追加本次变更：分配 rev、写入 meta、追加日志并裁剪。 */
function appendChanges(state, changes, now) {
  if (!state.sync) ensureSync(state, now);
  const sync = state.sync;
  if (!changes || !changes.length) return 0;

  sync.rev += 1;
  sync.updatedAt = now;
  const rev = sync.rev;

  const entries = [];
  for (let i = 0; i < changes.length; i++) {
    const c = changes[i];
    entries.push({
      path: c.path,
      value: c.value,
      updatedAt: c.updatedAt,
      fieldUpdatedAt: c.fieldUpdatedAt,
      rev: rev
    });
    sync.meta[c.path] = {
      updatedAt: c.updatedAt,
      fieldUpdatedAt: c.fieldUpdatedAt,
      rev: rev
    };
  }

  sync.log = sync.log.concat(entries);
  if (sync.log.length > LOG_LIMIT) {
    const dropped = sync.log.slice(0, sync.log.length - LOG_LIMIT);
    sync.log = sync.log.slice(sync.log.length - LOG_LIMIT);
    for (let i = 0; i < dropped.length; i++) {
      const r = dropped[i].rev;
      if (typeof r === 'number' && r > sync.logMinRev) sync.logMinRev = r;
    }
  }
  return rev;
}

/** 追加冲突记录（只记录，不阻塞同步）。 */
function appendConflicts(state, conflicts) {
  if (!state.sync) ensureSync(state, null);
  if (!conflicts || !conflicts.length) return;
  state.sync.conflicts = state.sync.conflicts.concat(conflicts);
  if (state.sync.conflicts.length > CONFLICT_LIMIT) {
    state.sync.conflicts = state.sync.conflicts.slice(state.sync.conflicts.length - CONFLICT_LIMIT);
  }
}

module.exports = {
  LOG_LIMIT: LOG_LIMIT,
  CONFLICT_LIMIT: CONFLICT_LIMIT,
  emptySync: emptySync,
  ensureSync: ensureSync,
  appendChanges: appendChanges,
  appendConflicts: appendConflicts
};
