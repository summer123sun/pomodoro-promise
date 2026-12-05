'use strict';

/**
 * 差分捕获（SPEC §14.7）。
 *
 * diffEnvelopes(beforeEnts, afterEnts, now) -> { changes, meta }
 *   changes = [{ path, value, updatedAt, fieldUpdatedAt }]  写后实体快照（value 为完整实体对象）
 *   meta    = { path: { updatedAt, fieldUpdatedAt } }       写后的字段时间戳（rev 由账本分配）
 *
 * 规则：
 *   - 字段值深度比较（键序无关）发生变化 -> 该字段的时间戳 = 服务端当前时刻
 *   - 实体新增 -> 全部字段的时间戳 = 服务端当前时刻
 *   - 实体消失 -> 记一条 value 为 null 的变更（删除传播给客户端）
 *
 * stampDiff(before, after, now) 是给 parity 用的便捷包装（直接吃两份完整状态）。
 */

const entities = require('./entities');
const merge = require('./merge');

function diffEnvelopes(beforeEnts, afterEnts, now) {
  const before = beforeEnts || {};
  const after = afterEnts || {};

  const pathSet = {};
  const beforePaths = Object.keys(before);
  const afterPaths = Object.keys(after);
  for (let i = 0; i < beforePaths.length; i++) pathSet[beforePaths[i]] = true;
  for (let i = 0; i < afterPaths.length; i++) pathSet[afterPaths[i]] = true;
  const paths = Object.keys(pathSet).sort();

  const changes = [];
  const meta = {};

  for (let i = 0; i < paths.length; i++) {
    const path = paths[i];
    const a = before[path] || null;
    const b = after[path] || null;

    if (!b) {
      changes.push({ path: path, value: null, updatedAt: now, fieldUpdatedAt: {} });
      meta[path] = { updatedAt: now, fieldUpdatedAt: {} };
      continue;
    }

    if (!a) {
      const ft = {};
      const keys = Object.keys(b.value || {}).sort();
      for (let k = 0; k < keys.length; k++) ft[keys[k]] = now;
      changes.push({ path: path, value: b.value, updatedAt: now, fieldUpdatedAt: ft });
      meta[path] = { updatedAt: now, fieldUpdatedAt: ft };
      continue;
    }

    const aObj = a.value && typeof a.value === 'object' ? a.value : {};
    const bObj = b.value && typeof b.value === 'object' ? b.value : {};
    const keySet = {};
    const aKeys = Object.keys(aObj);
    const bKeys = Object.keys(bObj);
    for (let k = 0; k < aKeys.length; k++) keySet[aKeys[k]] = true;
    for (let k = 0; k < bKeys.length; k++) keySet[bKeys[k]] = true;
    const fields = Object.keys(keySet).sort();

    const changed = [];
    for (let k = 0; k < fields.length; k++) {
      const f = fields[k];
      const inA = Object.prototype.hasOwnProperty.call(aObj, f);
      const inB = Object.prototype.hasOwnProperty.call(bObj, f);
      if (inA !== inB) { changed.push(f); continue; }
      if (!entities.deepEqual(aObj[f], bObj[f])) changed.push(f);
    }
    if (!changed.length) continue;

    const ft = entities.sortedFieldTs(b.fieldUpdatedAt);
    for (let k = 0; k < changed.length; k++) ft[changed[k]] = now;
    const updatedAt = merge.maxOfFieldTs(ft);
    changes.push({ path: path, value: bObj, updatedAt: updatedAt, fieldUpdatedAt: ft });
    meta[path] = { updatedAt: updatedAt, fieldUpdatedAt: ft };
  }

  return { changes: changes, meta: meta };
}

function stampDiff(before, after, now) {
  return diffEnvelopes(entities.extractEntities(before), entities.extractEntities(after), now);
}

module.exports = { diffEnvelopes: diffEnvelopes, stampDiff: stampDiff };
