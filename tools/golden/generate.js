'use strict';

/**
 * 生成共享 golden 夹具（阶段0）。
 *   node tools/golden/generate.js
 * 产物：
 *   fixtures/golden/core-expected.json
 *   fixtures/golden/merge-vectors.json
 *   fixtures/golden/snapshot-vectors.json
 *
 * 依赖 server/ 与 windows/tools/parity/parity.js 作为参考实现；
 * 阶段4删除服务端后本脚本一并移除，仅保留静态夹具。
 */

const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const child = require('node:child_process');

const ROOT = path.resolve(__dirname, '..', '..');
const GOLDEN_DIR = path.join(ROOT, 'fixtures', 'golden');
const CASES_FILE = path.join(GOLDEN_DIR, 'core-cases.json');
const EXPECTED_FILE = path.join(GOLDEN_DIR, 'core-expected.json');
const MERGE_FILE = path.join(GOLDEN_DIR, 'merge-vectors.json');
const SNAPSHOT_FILE = path.join(GOLDEN_DIR, 'snapshot-vectors.json');
const PARITY_JS = path.join(ROOT, 'windows', 'tools', 'parity', 'parity.js');

const entities = require(path.join(ROOT, 'server', 'sync', 'entities'));
const symMerge = require(path.join(__dirname, 'symmetric-merge.js'));

const ID_RE = /^[amu]_[0-9a-z]+$/;

function isStrippedPath(kp) {
  return kp === 'state.today.notes' || kp === 'state.sync' || kp.indexOf('state.sync.') === 0;
}

/** 与 parity.js 的 makeNormalizer 一致：键排序遍历、剥离合成的元键、ID 归一化。 */
function normalizeCase(result) {
  const map = new Map();
  let n = 0;
  function norm(value, p) {
    if (typeof value === 'string') {
      if (ID_RE.test(value)) {
        if (!map.has(value)) map.set(value, '<ID#' + (++n) + '>');
        return map.get(value);
      }
      return value;
    }
    if (Array.isArray(value)) return value.map(function (v, i) { return norm(v, p + '[' + i + ']'); });
    if (value && typeof value === 'object') {
      const out = {};
      const keys = Object.keys(value).sort();
      for (const k of keys) {
        const kp = p ? p + '.' + k : k;
        if (isStrippedPath(kp)) continue;
        out[k] = norm(value[k], kp);
      }
      return out;
    }
    return value;
  }
  return norm(result, '');
}

function writeJson(file, data) {
  fs.writeFileSync(file, JSON.stringify(data, null, 2) + '\n', 'utf8');
}

function generateCoreExpected() {
  const doc = JSON.parse(fs.readFileSync(CASES_FILE, 'utf8'));
  const rawFile = path.join(os.tmpdir(), 'pp-golden-core-raw-' + process.pid + '.json');
  try {
    child.execFileSync(process.execPath, [PARITY_JS, 'run', CASES_FILE, rawFile], {
      cwd: ROOT,
      stdio: ['ignore', 'pipe', 'pipe']
    });
    const raw = JSON.parse(fs.readFileSync(rawFile, 'utf8'));
    if (!Array.isArray(raw) || raw.length !== doc.cases.length) {
      throw new Error('parity runner produced unexpected result count');
    }
    const expected = raw.map(normalizeCase);
    writeJson(EXPECTED_FILE, expected);
    console.log('GOLDEN_CORE ' + expected.length);
  } finally {
    try { fs.unlinkSync(rawFile); } catch (e) { /* ignore */ }
  }
}

const T1 = '2026-12-03T01:00:00.000Z';
const T2 = '2026-12-03T02:00:00.000Z';
const T3 = '2026-12-03T03:00:00.000Z';

function env(value, updatedAt, fieldUpdatedAt) {
  return {
    value: value,
    updatedAt: updatedAt === undefined ? null : updatedAt,
    fieldUpdatedAt: fieldUpdatedAt || {}
  };
}

function buildMergeInputs() {
  const aVal = env({ title: '写季度报告', estimate: 2 }, T2, { estimate: T2, title: T2 });
  return [
    { id: 'both-null', a: null, b: null },
    { id: 'only-a-value', a: aVal, b: null },
    { id: 'only-b-value', a: null, b: env({ title: '读书' }, T1, {}) },
    { id: 'only-a-tombstone', a: env(null, T2, {}), b: null },
    { id: 'identical',
      a: env({ title: '客厅整洁', estimate: 3 }, T2, { estimate: T2, title: T2 }),
      b: env({ title: '客厅整洁', estimate: 3 }, T2, { estimate: T2, title: T2 }) },
    { id: 'a-title-newer-b-estimate-newer',
      a: env({ title: '新标题', estimate: 5 }, T2, { title: T3, estimate: T1 }),
      b: env({ title: '旧标题', estimate: 2 }, T1, { title: T1, estimate: T2 }) },
    { id: 'b-field-newer-wins',
      a: env({ title: '旧', estimate: 1 }, T2, { title: T1, estimate: T1 }),
      b: env({ title: '新', estimate: 1 }, T1, { title: T2, estimate: T1 }) },
    { id: 'equal-ts-same-value',
      a: env({ title: '相同', estimate: 1 }, T2, { title: T2, estimate: T2 }),
      b: env({ title: '相同', estimate: 1 }, T1, { title: T2, estimate: T2 }) },
    { id: 'equal-ts-different-value-tiebreak',
      a: env({ title: 'Alpha' }, T2, { title: T2 }),
      b: env({ title: 'Beta' }, T2, { title: T2 }) },
    { id: 'equal-ts-tiebreak-nested-array',
      a: env({ slots: [{ kind: 'box', filled: false }] }, T2, { slots: T2 }),
      b: env({ slots: [{ kind: 'box', filled: true }] }, T2, { slots: T2 }) },
    { id: 'one-sided-fields-both-directions',
      a: env({ title: '甲', estimate: 2 }, T2, { title: T2 }),
      b: env({ title: '乙', done: true }, T1, { done: T1 }) },
    { id: 'missing-field-ts-vs-present-ts',
      a: env({ title: '无字段时间戳' }, T1, {}),
      b: env({ title: '有字段时间戳' }, T1, { title: T2 }) },
    { id: 'both-field-ts-missing-unicode-tiebreak',
      a: env({ title: '乙' }, null, {}),
      b: env({ title: '甲' }, null, {}) },
    { id: 'delete-equal-ts-first-deleted',
      a: env(null, T2, {}),
      b: env({ title: '复活?' }, T2, { title: T2 }) },
    { id: 'delete-equal-ts-second-deleted',
      a: env({ title: '复活?' }, T2, { title: T2 }),
      b: env(null, T2, {}) },
    { id: 'delete-newer-first-deleted',
      a: env(null, T3, {}),
      b: env({ title: '旧值' }, T2, { title: T2 }) },
    { id: 'delete-newer-second-deleted',
      a: env({ title: '旧值' }, T2, { title: T2 }),
      b: env(null, T3, {}) },
    { id: 'delete-older-resurrect-value-first',
      a: env({ title: '保留', estimate: 1 }, T2, { title: T2 }),
      b: env(null, T1, {}) },
    { id: 'delete-older-resurrect-value-second',
      a: env(null, T1, {}),
      b: env({ title: '保留', estimate: 1 }, T2, { title: T2 }) },
    { id: 'both-deleted-different-ts',
      a: env(null, T1, {}),
      b: env(null, T3, {}) },
    { id: 'both-deleted-null-ts',
      a: env(null, null, {}),
      b: env(null, null, {}) },
    { id: 'entity-updated-at-fallback-one-sided-field',
      a: env({ title: '甲', estimate: 3 }, T2, { title: T2 }),
      b: env({ title: '甲' }, T1, { title: T1 }) },
    { id: 'equal-ts-boolean-tiebreak',
      a: env({ soundEnabled: true }, T2, { soundEnabled: T2 }),
      b: env({ soundEnabled: false }, T2, { soundEnabled: T2 }) },
    { id: 'multi-field-mixed',
      a: env({ title: '标题A', estimate: 2, deadline: '2026-12-05', done: false }, T2,
        { title: T3, estimate: T1, deadline: T2 }),
      b: env({ title: '标题B', estimate: 4, deadline: '2026-12-06', done: true }, T1,
        { title: T1, estimate: T2, deadline: T2 }) },
    { id: 'tombstone-vs-missing-ts-value',
      a: env(null, null, {}),
      b: env({ title: '无时间戳' }, null, {}) }
  ];
}

function canonicalEnvelope(v) {
  return entities.canonical(v);
}

function generateMergeVectors() {
  const inputs = buildMergeInputs();
  const vectors = inputs.map(function (v) {
    const expected = symMerge.mergeSymmetric(v.a, v.b);
    const swapped = symMerge.mergeSymmetric(v.b, v.a);
    if (canonicalEnvelope(expected) !== canonicalEnvelope(swapped)) {
      throw new Error('merge symmetry violated: ' + v.id);
    }
    const idemA = symMerge.mergeSymmetric(v.a, expected);
    const idemB = symMerge.mergeSymmetric(v.b, expected);
    if (canonicalEnvelope(idemA) !== canonicalEnvelope(expected)) {
      throw new Error('merge idempotence (a) violated: ' + v.id);
    }
    if (canonicalEnvelope(idemB) !== canonicalEnvelope(expected)) {
      throw new Error('merge idempotence (b) violated: ' + v.id);
    }
    return { id: v.id, a: v.a, b: v.b, expected: expected };
  });
  const doc = {
    _comment: '对称字段级 LWW 合并向量（由 tools/golden/generate.js 生成）。规则见 fixtures/golden/README.md。',
    vectors: vectors
  };
  writeJson(MERGE_FILE, doc);
  console.log('GOLDEN_MERGE ' + vectors.length);
}

function buildSnapshotInputs() {
  const settingsUser = env({ userName: '夏天' }, T1, { userName: T1 });
  const settingsSound = env({ soundEnabled: false }, T2, { soundEnabled: T2 });
  const activityFull = env(
    { title: '写报告', estimate: 2, done: false },
    T1,
    { title: T1, estimate: T1, done: T1 }
  );
  const committedFull = env(
    { activityId: 'a_1', title: '写报告', completed: false, used: 0 },
    T1,
    { activityId: T1, title: T1, completed: T1, used: T1 }
  );
  return [
    {
      id: 'disjoint-entities-union',
      local: {
        'settings/userName': settingsUser,
        'activityList/a_local': env(
          { title: '本地活动', estimate: 2 },
          T1,
          { title: T1, estimate: T1 }
        )
      },
      remote: {
        'settings/soundEnabled': settingsSound
      }
    },
    {
      id: 'field-merge-across-sides',
      local: {
        'activityList/a_1': env(
          { title: '新标题', estimate: 1 },
          T3,
          { title: T3, estimate: T1 }
        )
      },
      remote: {
        'activityList/a_1': env(
          { title: '旧标题', estimate: 5 },
          T2,
          { title: T1, estimate: T2 }
        )
      }
    },
    {
      id: 'activity-tombstone-cascades-committed-and-current',
      local: {
        'activityList/a_1': env(null, T3, {})
      },
      remote: {
        'activityList/a_1': activityFull,
        'today/committed/a_1': committedFull,
        'today/currentActivityId': env({ currentActivityId: 'a_1' }, T2, { currentActivityId: T2 })
      }
    },
    {
      id: 'tombstone-vs-live-and-remote-only',
      local: {
        'activityList/a_gone': env(null, T2, {})
      },
      remote: {
        'activityList/a_gone': env({ title: '旧活动' }, T1, { title: T1 }),
        'today/date': env({ date: '2026-12-03' }, T1, { date: T1 })
      }
    }
  ];
}

function generateSnapshotVectors() {
  const inputs = buildSnapshotInputs();
  const vectors = inputs.map(function (v) {
    const expected = symMerge.mergeSnapshots(v.local, v.remote);
    const swapped = symMerge.mergeSnapshots(v.remote, v.local);
    if (entities.canonical(expected) !== entities.canonical(swapped)) {
      throw new Error('snapshot merge symmetry violated: ' + v.id);
    }
    const idem = symMerge.mergeSnapshots(expected, v.remote);
    if (entities.canonical(idem) !== entities.canonical(expected)) {
      throw new Error('snapshot merge idempotence violated: ' + v.id);
    }
    return { id: v.id, local: v.local, remote: v.remote, expected: expected };
  });
  const doc = {
    _comment: '对称快照合并向量（路径并集 + 删除级联清理；由 tools/golden/generate.js 生成）。规则见 fixtures/golden/README.md。',
    vectors: vectors
  };
  writeJson(SNAPSHOT_FILE, doc);
  console.log('GOLDEN_SNAPSHOT ' + vectors.length);
}

generateCoreExpected();
generateMergeVectors();
generateSnapshotVectors();
