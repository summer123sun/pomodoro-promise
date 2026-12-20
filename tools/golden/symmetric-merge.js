'use strict';

/**
 * 对称字段级 LWW 合并参考实现（阶段0 夹具生成用）。
 *
 * 未来 Windows（C#）与 Android（Java）两端各自实现同一算法，并用
 * fixtures/golden/merge-vectors.json 校验一致性。本文件只供生成夹具，
 * 不进入任何生产路径。
 *
 * 信封：{ value: object|null, updatedAt: string|null, fieldUpdatedAt: { [field]: string } }
 *   - null 信封表示该实体不存在；value === null 表示删除墓碑。
 *   - fieldUpdatedAt 只保留字符串值，键按字典序。
 *
 * 规则：
 *   1) 双方/一方为 null：返回归一化后的另一方（或空信封）。
 *   2) 双方都是墓碑：value=null，updatedAt=max(a.updatedAt,b.updatedAt)，fieldUpdatedAt={}。
 *   3) 一方墓碑 D、一方有值 V：比较实体级 updatedAt（缺失视为最小）。
 *      - 若 V.updatedAt 是字符串且（D.updatedAt 非字符串 或 V.updatedAt > D.updatedAt）：
 *        值复活。ft 对 V.value 每个键（按键字典序）取 V.fieldUpdatedAt[k]（若字符串），
 *        否则取 V.updatedAt（若字符串），否则省略；updatedAt = max(V.updatedAt, maxOfFieldTs(ft))。
 *      - 否则（含时间戳相等、双方都缺失、D 更晚）：墓碑胜，value=null，
 *        updatedAt=D.updatedAt（字符串或 null），fieldUpdatedAt={}。
 *   4) 双方都有对象值：键取并集按键字典序，逐字段：
 *      - 仅一方有该字段：取该方值；字段时间戳 = 该方 fieldUpdatedAt[f]（若字符串），
 *        否则该方 updatedAt（若字符串），否则不记时间戳。
 *      - 双方都有：比较字段时间戳（缺失视为最小）；更晚者胜；相等（含都缺失）时比较
 *        canonical(值) 的 UTF-16 码元字典序，较大者胜；值完全相等则任取。
 *        胜方字段时间戳若是字符串则记入 outTs[f]，否则不记。
 *      - updatedAt = max(maxOfFieldTs(outTs), a.updatedAt, b.updatedAt)；fieldUpdatedAt 键排序、只保留字符串。
 *   5) 结果不含 conflicts 字段。
 */

const entities = require('../../server/sync/entities');

function isStr(v) { return typeof v === 'string'; }

function maxTs(a, b) {
  if (!isStr(a)) return isStr(b) ? b : null;
  if (!isStr(b)) return a;
  return a > b ? a : b;
}

function maxOfFieldTs(fieldTs) {
  let best = null;
  const map = fieldTs || {};
  for (const k of Object.keys(map)) {
    const v = map[k];
    if (isStr(v) && (best === null || v > best)) best = v;
  }
  return best;
}

function emptyEnvelope() {
  return { value: null, updatedAt: null, fieldUpdatedAt: {} };
}

function normalizeEnvelope(env) {
  if (!env || typeof env !== 'object') return null;
  var value;
  if (env.value === undefined || env.value === null) value = null;
  else if (typeof env.value === 'object') value = entities.deepCopy(env.value);
  else value = null;
  return {
    value: value,
    updatedAt: isStr(env.updatedAt) ? env.updatedAt : null,
    fieldUpdatedAt: entities.sortedFieldTs(env.fieldUpdatedAt)
  };
}

function fillFromEntityTs(v) {
  const value = v.value && typeof v.value === 'object' && !Array.isArray(v.value) ? v.value : {};
  const keys = Object.keys(value).sort();
  const out = {};
  for (const k of keys) {
    const fieldTs = v.fieldUpdatedAt[k];
    if (isStr(fieldTs)) out[k] = fieldTs;
    else if (isStr(v.updatedAt)) out[k] = v.updatedAt;
  }
  return out;
}

function mergeSymmetric(aRaw, bRaw) {
  const a = normalizeEnvelope(aRaw);
  const b = normalizeEnvelope(bRaw);

  if (!a && !b) return emptyEnvelope();
  if (!a) return b;
  if (!b) return a;

  const aDel = a.value === null;
  const bDel = b.value === null;

  if (aDel && bDel) {
    return { value: null, updatedAt: maxTs(a.updatedAt, b.updatedAt), fieldUpdatedAt: {} };
  }

  if (aDel !== bDel) {
    const d = aDel ? a : b;
    const v = aDel ? b : a;
    if (isStr(v.updatedAt) && (!isStr(d.updatedAt) || v.updatedAt > d.updatedAt)) {
      const ft = fillFromEntityTs(v);
      return {
        value: entities.deepCopy(v.value),
        updatedAt: maxTs(v.updatedAt, maxOfFieldTs(ft)),
        fieldUpdatedAt: ft
      };
    }
    return { value: null, updatedAt: d.updatedAt, fieldUpdatedAt: {} };
  }

  const aObj = a.value && typeof a.value === 'object' && !Array.isArray(a.value) ? a.value : {};
  const bObj = b.value && typeof b.value === 'object' && !Array.isArray(b.value) ? b.value : {};
  const keys = entities.sortedUnionKeys(aObj, bObj);
  const outValue = {};
  const outTs = {};

  for (const f of keys) {
    const inA = Object.prototype.hasOwnProperty.call(aObj, f);
    const inB = Object.prototype.hasOwnProperty.call(bObj, f);
    const tsA = isStr(a.fieldUpdatedAt[f]) ? a.fieldUpdatedAt[f] : null;
    const tsB = isStr(b.fieldUpdatedAt[f]) ? b.fieldUpdatedAt[f] : null;

    if (inA && !inB) {
      outValue[f] = entities.deepCopy(aObj[f]);
      const ts = isStr(tsA) ? tsA : a.updatedAt;
      if (isStr(ts)) outTs[f] = ts;
    } else if (!inA && inB) {
      outValue[f] = entities.deepCopy(bObj[f]);
      const ts = isStr(tsB) ? tsB : b.updatedAt;
      if (isStr(ts)) outTs[f] = ts;
    } else {
      let pickA;
      if (tsA !== null && tsB === null) pickA = true;
      else if (tsA === null && tsB !== null) pickA = false;
      else if (tsA !== tsB) pickA = tsA > tsB;
      else {
        const ca = entities.canonical(aObj[f]);
        const cb = entities.canonical(bObj[f]);
        pickA = ca >= cb;
      }
      outValue[f] = entities.deepCopy(pickA ? aObj[f] : bObj[f]);
      const chosenTs = pickA ? tsA : tsB;
      if (isStr(chosenTs)) outTs[f] = chosenTs;
    }
  }

  const ft = entities.sortedFieldTs(outTs);
  const updatedAt = maxTs(maxTs(a.updatedAt, b.updatedAt), maxOfFieldTs(ft));
  return { value: outValue, updatedAt: updatedAt, fieldUpdatedAt: ft };
}

/**
 * 快照级对称合并：按路径并集对每个信封执行 mergeSymmetric，并做确定性引用清理：
 *   - 活动合并结果为墓碑时，today/committed/<id> 若仍为值则一并改为墓碑；
 *   - today/currentActivityId 若仍指向被删活动则置 null（保留时间戳）。
 * 清理结果仍只取决于双方输入（与顺序无关），两端各自执行收敛到同一快照。
 */
function mergeSnapshots(localMap, remoteMap) {
  const a = localMap && typeof localMap === 'object' && !Array.isArray(localMap) ? localMap : {};
  const b = remoteMap && typeof remoteMap === 'object' && !Array.isArray(remoteMap) ? remoteMap : {};
  const keys = entities.sortedUnionKeys(a, b);
  const out = {};
  for (const k of keys) {
    out[k] = mergeSymmetric(a[k], b[k]);
  }
  for (const k of keys) {
    if (k.indexOf('activityList/') !== 0) continue;
    const env = out[k];
    if (!env || env.value !== null) continue;
    const id = k.slice('activityList/'.length);
    const delTs = env.updatedAt || null;
    const committedKey = 'today/committed/' + id;
    if (Object.prototype.hasOwnProperty.call(out, committedKey)) {
      const c = out[committedKey];
      if (c && c.value !== null) {
        out[committedKey] = {
          value: null,
          updatedAt: maxTs(c.updatedAt, delTs),
          fieldUpdatedAt: {}
        };
      }
    }
    const curKey = 'today/currentActivityId';
    const cur = out[curKey];
    if (cur && cur.value && typeof cur.value === 'object' && !Array.isArray(cur.value) && cur.value.currentActivityId === id) {
      const curFieldTs = isStr(cur.fieldUpdatedAt.currentActivityId) ? cur.fieldUpdatedAt.currentActivityId : null;
      const newFieldTs = maxTs(curFieldTs, delTs);
      const newFt = {};
      if (isStr(newFieldTs)) newFt.currentActivityId = newFieldTs;
      out[curKey] = {
        value: { currentActivityId: null },
        updatedAt: maxTs(cur.updatedAt, newFieldTs),
        fieldUpdatedAt: entities.sortedFieldTs(newFt)
      };
    }
  }
  return out;
}

module.exports = { mergeSymmetric: mergeSymmetric, mergeSnapshots: mergeSnapshots };
