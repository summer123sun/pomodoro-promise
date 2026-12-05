'use strict';

/**
 * 字段级 LWW 合并（SPEC §14.4）。
 *
 * 角色固定：a = 服务端 / 权威侧，b = 客户端侧。
 * 规则（全表见 SPEC §14.4）：
 *   - B 的字段时间戳更晚      -> 取 B 的值
 *   - 时间戳相等              -> 取 A 的值（以服务端为准）
 *   - 任一方缺失该字段的时间戳 -> 取 A 的值（以服务端为准）
 *   - 字段只在 B 有（客户端新增）-> 取 B 的值
 *   - 实体级删除同样按「更晚者胜」
 *
 * 时间戳一律是定长 ISO 串（YYYY-MM-DDTHH:mm:ss.sssZ），字典序即时间序。
 */

const entities = require('./entities');

/** b 是否比 a 更晚（两边都必须有字符串时间戳） */
function isNewer(tsB, tsA) {
  if (typeof tsB !== 'string') return false;
  if (typeof tsA !== 'string') return false;
  return tsB > tsA;
}

/** 取两个时间戳的较大者（null 视为缺失） */
function maxTs(a, b) {
  if (typeof a !== 'string') return typeof b === 'string' ? b : null;
  if (typeof b !== 'string') return a;
  return a > b ? a : b;
}

/** 一组字段时间戳里的最大值 */
function maxOfFieldTs(fieldTs) {
  const map = fieldTs || {};
  const keys = Object.keys(map).sort();
  let best = null;
  for (let i = 0; i < keys.length; i++) {
    const v = map[keys[i]];
    if (typeof v === 'string' && (best === null || v > best)) best = v;
  }
  return best;
}

/** 空信封 */
function emptyEnvelope() {
  return { value: null, updatedAt: null, fieldUpdatedAt: {} };
}

/** 客户端新增实体：字段时间戳缺失时用实体级 updatedAt 兜底 */
function fillFromEntityTs(envelope) {
  const value = envelope.value && typeof envelope.value === 'object' ? envelope.value : {};
  const ts = entities.sortedFieldTs(envelope.fieldUpdatedAt);
  const out = {};
  const keys = Object.keys(value).sort();
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    out[k] = typeof ts[k] === 'string' ? ts[k] : (envelope.updatedAt || null);
  }
  return out;
}

/**
 * 合并两个实体信封。
 * @param {object|null} a 服务端侧信封 { value, updatedAt, fieldUpdatedAt }
 * @param {object|null} b 客户端侧信封
 * @returns {{value: object|null, updatedAt: string|null, fieldUpdatedAt: object, conflicts: Array}}
 */
function mergeEntity(a, b) {
  if (!b) {
    if (!a) return { value: null, updatedAt: null, fieldUpdatedAt: {}, conflicts: [] };
    return {
      value: a.value === undefined ? null : a.value,
      updatedAt: a.updatedAt || null,
      fieldUpdatedAt: entities.sortedFieldTs(a.fieldUpdatedAt),
      conflicts: []
    };
  }

  if (!a) {
    const ft = fillFromEntityTs(b);
    return {
      value: b.value === undefined ? null : b.value,
      updatedAt: maxTs(b.updatedAt || null, maxOfFieldTs(ft)),
      fieldUpdatedAt: ft,
      conflicts: []
    };
  }

  const aValue = a.value === undefined ? null : a.value;
  const bValue = b.value === undefined ? null : b.value;
  const aTs = entities.sortedFieldTs(a.fieldUpdatedAt);
  const bTs = entities.sortedFieldTs(b.fieldUpdatedAt);
  const aUpdated = a.updatedAt || null;
  const bUpdated = b.updatedAt || null;

  const aDeleted = aValue === null;
  const bDeleted = bValue === null;

  if (aDeleted && bDeleted) {
    return { value: null, updatedAt: aUpdated, fieldUpdatedAt: aTs, conflicts: [] };
  }

  if (aDeleted && !bDeleted) {
    // 服务端已删，客户端仍有值：B 更晚则复活，否则保持删除
    if (isNewer(bUpdated, aUpdated)) {
      const ft = fillFromEntityTs(b);
      return {
        value: bValue,
        updatedAt: maxTs(bUpdated, maxOfFieldTs(ft)),
        fieldUpdatedAt: ft,
        conflicts: []
      };
    }
    return {
      value: null,
      updatedAt: aUpdated,
      fieldUpdatedAt: aTs,
      conflicts: [{ type: 'delete', field: null, serverTs: aUpdated, clientTs: bUpdated }]
    };
  }

  if (!aDeleted && bDeleted) {
    // 客户端请求删除：B 更晚则删除生效，否则保持服务端值
    if (isNewer(bUpdated, aUpdated)) {
      return { value: null, updatedAt: bUpdated, fieldUpdatedAt: {}, conflicts: [] };
    }
    return {
      value: aValue,
      updatedAt: aUpdated,
      fieldUpdatedAt: aTs,
      conflicts: [{ type: 'delete', field: null, serverTs: aUpdated, clientTs: bUpdated }]
    };
  }

  // 双方都有值：逐字段裁决
  const aObj = aValue && typeof aValue === 'object' ? aValue : {};
  const bObj = bValue && typeof bValue === 'object' ? bValue : {};
  const keySet = {};
  const aKeys = Object.keys(aObj);
  const bKeys = Object.keys(bObj);
  for (let i = 0; i < aKeys.length; i++) keySet[aKeys[i]] = true;
  for (let i = 0; i < bKeys.length; i++) keySet[bKeys[i]] = true;
  const keys = Object.keys(keySet).sort();

  const merged = {};
  const mergedTs = {};
  const conflicts = [];

  for (let i = 0; i < keys.length; i++) {
    const f = keys[i];
    const inA = Object.prototype.hasOwnProperty.call(aObj, f);
    const inB = Object.prototype.hasOwnProperty.call(bObj, f);
    const tsA = aTs[f];
    const tsB = bTs[f];

    if (inA && !inB) {
      merged[f] = aObj[f];
      if (typeof tsA === 'string') mergedTs[f] = tsA;
    } else if (!inA && inB) {
      merged[f] = bObj[f];
      mergedTs[f] = typeof tsB === 'string' ? tsB : (bUpdated || null);
    } else if (isNewer(tsB, tsA)) {
      merged[f] = bObj[f];
      mergedTs[f] = tsB;
    } else {
      merged[f] = aObj[f];
      if (typeof tsA === 'string') mergedTs[f] = tsA;
      if (!entities.deepEqual(aObj[f], bObj[f])) {
        conflicts.push({
          type: 'field',
          field: f,
          serverTs: typeof tsA === 'string' ? tsA : null,
          clientTs: typeof tsB === 'string' ? tsB : null
        });
      }
    }
  }

  const outTs = {};
  const outKeys = Object.keys(mergedTs).sort();
  for (let i = 0; i < outKeys.length; i++) {
    const k = outKeys[i];
    if (typeof mergedTs[k] === 'string') outTs[k] = mergedTs[k];
  }

  return {
    value: merged,
    updatedAt: maxOfFieldTs(outTs),
    fieldUpdatedAt: outTs,
    conflicts: conflicts
  };
}

module.exports = {
  isNewer: isNewer,
  maxTs: maxTs,
  maxOfFieldTs: maxOfFieldTs,
  mergeEntity: mergeEntity
};
