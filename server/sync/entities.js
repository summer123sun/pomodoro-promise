'use strict';

/**
 * 实体视图抽取（SPEC §14.3）。
 *
 * 把状态拍平成 { path: envelope }：
 *   envelope = { value, updatedAt, fieldUpdatedAt }
 *   value   = 实体的业务字段全集（不含元字段）
 *
 * 元数据统一存放在 state.sync.meta[path]：
 *   - settings 是扁平标量对象，内联元字段会破坏既有「7 个键」回归守卫；
 *   - 统一存放让「抽取 / 合并 / 差分」三个函数对所有实体类型走同一条路径，
 *     两套实现（JS / C#）更容易逐字节对齐。
 */

const META_KEYS = ['updatedAt', 'fieldUpdatedAt', 'rev'];

/** today 参与 LWW 的顶层字段（timer 不参与：计时器永远以服务端为准） */
const TODAY_FIELDS = ['currentActivityId', 'date', 'pomodorosByMinutes', 'pomodorosCompleted'];

/** 取出实体的业务字段（剥掉三个元字段） */
function businessValue(entity) {
  const out = {};
  const src = entity && typeof entity === 'object' ? entity : {};
  const keys = Object.keys(src);
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    if (META_KEYS.indexOf(k) >= 0) continue;
    out[k] = src[k];
  }
  return out;
}

/** 字段时间戳映射：只保留字符串值，键按字典序排列（与 C# 侧 Ordinal 排序一致） */
function sortedFieldTs(raw) {
  const out = {};
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return out;
  const keys = Object.keys(raw).sort();
  for (let i = 0; i < keys.length; i++) {
    const k = keys[i];
    if (typeof raw[k] === 'string') out[k] = raw[k];
  }
  return out;
}

/** 两个对象键的并集，按字典序排序（合并 / 差分的共享助手） */
function sortedUnionKeys(a, b) {
  const set = {};
  for (const k of Object.keys(a || {})) set[k] = true;
  for (const k of Object.keys(b || {})) set[k] = true;
  return Object.keys(set).sort();
}

/** 读某个 path 的元数据 */
function metaOf(state, path) {
  const sync = state && state.sync && typeof state.sync === 'object' ? state.sync : null;
  const meta = sync && sync.meta && typeof sync.meta === 'object' ? sync.meta : null;
  const m = meta ? meta[path] : null;
  if (!m || typeof m !== 'object') return { updatedAt: null, fieldUpdatedAt: {}, rev: 0 };
  return {
    updatedAt: typeof m.updatedAt === 'string' ? m.updatedAt : null,
    fieldUpdatedAt: sortedFieldTs(m.fieldUpdatedAt),
    rev: typeof m.rev === 'number' ? m.rev : 0
  };
}

/** 用 path 对应的元数据给实体值套上信封 */
function entityEnvelope(state, path, value) {
  const m = metaOf(state, path);
  return { value: value, updatedAt: m.updatedAt, fieldUpdatedAt: m.fieldUpdatedAt };
}

/** 单键包装实体（settings/<key>、today/<field>） */
function wrapEntity(state, path, key, value) {
  const wrapped = {};
  wrapped[key] = value;
  return entityEnvelope(state, path, wrapped);
}

/** 抽取全部 LWW 实体 */
function extractEntities(state) {
  const out = {};
  const settings = state && state.settings && typeof state.settings === 'object' ? state.settings : {};
  const sKeys = Object.keys(settings).sort();
  for (let i = 0; i < sKeys.length; i++) {
    const k = sKeys[i];
    out['settings/' + k] = wrapEntity(state, 'settings/' + k, k, settings[k]);
  }

  const list = state && Array.isArray(state.activityList) ? state.activityList : [];
  for (let i = 0; i < list.length; i++) {
    const item = list[i];
    if (!item || typeof item.id !== 'string') continue;
    const path = 'activityList/' + item.id;
    out[path] = entityEnvelope(state, path, businessValue(item));
  }

  const today = state && state.today && typeof state.today === 'object' ? state.today : {};
  const committed = Array.isArray(today.committed) ? today.committed : [];
  for (let i = 0; i < committed.length; i++) {
    const entry = committed[i];
    if (!entry || typeof entry.activityId !== 'string') continue;
    const path = 'today/committed/' + entry.activityId;
    out[path] = entityEnvelope(state, path, businessValue(entry));
  }

  const urgent = Array.isArray(today.unplannedUrgent) ? today.unplannedUrgent : [];
  for (let i = 0; i < urgent.length; i++) {
    const item = urgent[i];
    if (!item || typeof item.id !== 'string') continue;
    const path = 'today/unplannedUrgent/' + item.id;
    out[path] = entityEnvelope(state, path, businessValue(item));
  }

  const records = state && Array.isArray(state.records) ? state.records : [];
  for (let i = 0; i < records.length; i++) {
    const row = records[i];
    if (!row || typeof row.date !== 'string') continue;
    const path = 'records/' + row.date;
    out[path] = entityEnvelope(state, path, businessValue(row));
  }

  for (let i = 0; i < TODAY_FIELDS.length; i++) {
    const f = TODAY_FIELDS[i];
    if (!Object.prototype.hasOwnProperty.call(today, f)) continue;
    out['today/' + f] = wrapEntity(state, 'today/' + f, f, today[f]);
  }

  return out;
}

/** 解析 path -> { kind, key } */
function parsePath(path) {
  const s = String(path || '');
  const slash = s.indexOf('/');
  if (slash < 0) return null;
  const head = s.slice(0, slash);
  const rest = s.slice(slash + 1);
  if (head === 'settings') return { kind: 'settings', key: rest };
  if (head === 'today') {
    if (rest.indexOf('committed/') === 0) return { kind: 'committed', key: rest.slice('committed/'.length) };
    if (rest.indexOf('unplannedUrgent/') === 0) return { kind: 'unplannedUrgent', key: rest.slice('unplannedUrgent/'.length) };
    return { kind: 'todayField', key: rest };
  }
  if (head === 'activityList') return { kind: 'activity', key: rest };
  if (head === 'records') return { kind: 'record', key: rest };
  return null;
}

/** 把合并结果写回状态 + sync.meta */
function applyEntity(state, path, merged, rev) {
  const p = parsePath(path);
  if (!p) return false;
  if (!state.sync) state.sync = { rev: 0, updatedAt: null, meta: {}, log: [], conflicts: [] };
  if (!state.sync.meta || typeof state.sync.meta !== 'object') state.sync.meta = {};

  const removed = !merged || merged.value === null || merged.value === undefined;
  let applied = false;

  if (p.kind === 'settings') {
    if (removed) return false;
    if (!state.settings || typeof state.settings !== 'object') state.settings = {};
    state.settings[p.key] = merged.value[p.key];
    applied = true;
  } else if (p.kind === 'todayField') {
    if (!state.today || typeof state.today !== 'object') state.today = {};
    if (removed) return false;
    state.today[p.key] = merged.value[p.key];
    applied = true;
  } else if (p.kind === 'activity') {
    if (!Array.isArray(state.activityList)) state.activityList = [];
    const idx = state.activityList.findIndex(function (a) { return a && a.id === p.key; });
    if (removed) {
      if (idx >= 0) { state.activityList.splice(idx, 1); applied = true; }
      const t = state.today;
      if (t && Array.isArray(t.committed)) {
        t.committed = t.committed.filter(function (e) { return e && e.activityId !== p.key; });
      }
      if (t && t.currentActivityId === p.key) t.currentActivityId = null;
    } else {
      const item = Object.assign({}, merged.value);
      item.id = p.key;
      if (idx >= 0) state.activityList[idx] = item; else state.activityList.push(item);
      // SY-09-AC3：离线改标题必须与在线路径（server/api/activities.js）一致地级联今日待办标题
      if (typeof item.title === 'string' && state.today && Array.isArray(state.today.committed)) {
        for (const e of state.today.committed) {
          if (e && e.activityId === p.key) e.title = item.title;
        }
      }
      applied = true;
    }
  } else if (p.kind === 'committed') {
    if (!state.today || typeof state.today !== 'object') state.today = {};
    if (!Array.isArray(state.today.committed)) state.today.committed = [];
    const idx = state.today.committed.findIndex(function (e) { return e && e.activityId === p.key; });
    if (removed) {
      if (idx >= 0) { state.today.committed.splice(idx, 1); applied = true; }
    } else {
      const item = Object.assign({}, merged.value);
      item.activityId = p.key;
      if (idx >= 0) state.today.committed[idx] = item; else state.today.committed.push(item);
      applied = true;
    }
  } else if (p.kind === 'unplannedUrgent') {
    if (!state.today || typeof state.today !== 'object') state.today = {};
    if (!Array.isArray(state.today.unplannedUrgent)) state.today.unplannedUrgent = [];
    const idx = state.today.unplannedUrgent.findIndex(function (e) { return e && e.id === p.key; });
    if (removed) {
      if (idx >= 0) { state.today.unplannedUrgent.splice(idx, 1); applied = true; }
    } else {
      const item = Object.assign({}, merged.value);
      item.id = p.key;
      if (idx >= 0) state.today.unplannedUrgent[idx] = item; else state.today.unplannedUrgent.push(item);
      applied = true;
    }
  } else if (p.kind === 'record') {
    if (!Array.isArray(state.records)) state.records = [];
    const idx = state.records.findIndex(function (r) { return r && r.date === p.key; });
    if (removed) {
      if (idx >= 0) { state.records.splice(idx, 1); applied = true; }
    } else {
      const row = Object.assign({}, merged.value);
      row.date = p.key;
      if (idx >= 0) state.records[idx] = row; else state.records.push(row);
      applied = true;
    }
  }

  if (!applied) return false;
  state.sync.meta[path] = {
    updatedAt: merged.updatedAt || null,
    fieldUpdatedAt: merged.fieldUpdatedAt || {},
    rev: typeof rev === 'number' ? rev : 0
  };
  return true;
}

/** 深拷贝（JSON 语义） */
function deepCopy(value) {
  return value === undefined ? undefined : JSON.parse(JSON.stringify(value));
}

/** 规范化 JSON 文本（键排序）——用于「深度相等」比较，消除键序差异 */
function canonical(value) {
  if (value === undefined) return 'null';
  if (value === null) return 'null';
  const t = typeof value;
  if (t === 'number') return Number.isFinite(value) ? JSON.stringify(value) : 'null';
  if (t === 'boolean' || t === 'string') return JSON.stringify(value);
  if (Array.isArray(value)) {
    const parts = [];
    for (let i = 0; i < value.length; i++) parts.push(canonical(value[i]));
    return '[' + parts.join(',') + ']';
  }
  if (t === 'object') {
    const keys = Object.keys(value).sort();
    const parts = [];
    for (let i = 0; i < keys.length; i++) {
      parts.push(JSON.stringify(keys[i]) + ':' + canonical(value[keys[i]]));
    }
    return '{' + parts.join(',') + '}';
  }
  return 'null';
}

/** 深度相等（键序无关）。对 JSON 值直接递归比较，避免 canonical() 构造整棵字符串 */
function deepEqual(a, b) {
  if (a === b) return true;
  const ta = typeof a;
  if (a === null || b === null || ta !== typeof b) return canonical(a) === canonical(b);
  if (ta === 'number') return (!Number.isFinite(a) || !Number.isFinite(b)) ? canonical(a) === canonical(b) : a === b;
  if (ta !== 'object') return (ta === 'string' || ta === 'boolean') ? false : canonical(a) === canonical(b);
  const aArr = Array.isArray(a);
  if (aArr !== Array.isArray(b)) return false;
  if (aArr) {
    if (a.length !== b.length) return false;
    for (let i = 0; i < a.length; i++) if (!deepEqual(a[i], b[i])) return false;
    return true;
  }
  const aKeys = Object.keys(a);
  if (aKeys.length !== Object.keys(b).length) return false;
  for (const k of aKeys) {
    if (!Object.prototype.hasOwnProperty.call(b, k) || !deepEqual(a[k], b[k])) return false;
  }
  return true;
}

module.exports = {
  META_KEYS: META_KEYS,
  TODAY_FIELDS: TODAY_FIELDS,
  businessValue: businessValue,
  sortedFieldTs: sortedFieldTs,
  sortedUnionKeys: sortedUnionKeys,
  metaOf: metaOf,
  extractEntities: extractEntities,
  applyEntity: applyEntity,
  parsePath: parsePath,
  deepCopy: deepCopy,
  canonical: canonical,
  deepEqual: deepEqual
};
