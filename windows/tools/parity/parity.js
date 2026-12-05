'use strict';

/**
 * 双实现一致性比对工具（Windows 客户端 vs 服务端）。
 *
 *   node parity.js run    <cases.json> <js-output.json>
 *   node parity.js compare <cases.json> <js-output.json> <cs-output.json>
 *
 * 关键设计：
 *  - 固定时钟：monkey-patch global.Date（仅本脚本内生效，server/ 一行不动），
 *    使两侧的 nowIso / localDate / endsAt / remainingSeconds 逐字节一致。
 *  - id 归一化：uid() 含随机段，两侧不可复现，比对前按首次出现顺序映射为 <ID#n>。
 *  - 双比对：① canonical JSON（键排序）逐字节相等；② 原始键序序列逐字节相等。
 *  - state.today.notes 是桌面端唯一扩展（SPEC §13.3），比对前从两侧一并剥离。
 */

const fs = require('node:fs');
const path = require('node:path');

const REPO = path.resolve(__dirname, '..', '..', '..');
const ID_RE = /^[amu]_[0-9a-z]+$/;

function patchClock(iso) {
  const FIXED = Date.parse(iso);
  const RealDate = Date;
  class FixedDate extends RealDate {
    constructor(...args) {
      if (args.length === 0) super(FIXED);
      else super(...args);
    }
    static now() { return FIXED; }
  }
  global.Date = FixedDate;
}

function loadCtx() {
  return {
    rules: require(path.join(REPO, 'server', 'domain', 'rules')),
    stats: require(path.join(REPO, 'server', 'domain', 'stats')),
    timer: require(path.join(REPO, 'server', 'domain', 'timer')),
    activitiesApi: require(path.join(REPO, 'server', 'api', 'activities')),
    todayApi: require(path.join(REPO, 'server', 'api', 'today')),
    timerApi: require(path.join(REPO, 'server', 'api', 'timer')),
    recordsApi: require(path.join(REPO, 'server', 'api', 'records')),
    settingsApi: require(path.join(REPO, 'server', 'api', 'settings')),
    syncEntities: require(path.join(REPO, 'server', 'sync', 'entities')),
    syncMerge: require(path.join(REPO, 'server', 'sync', 'merge')),
    syncStamp: require(path.join(REPO, 'server', 'sync', 'stamp'))
  };
}

function stripState(r) {
  const copy = Object.assign({}, r);
  delete copy.state;
  return copy;
}

function dispatch(op, state, args, ctx) {
  const rules = ctx.rules, stats = ctx.stats, timer = ctx.timer;
  switch (op) {
    case 'test.forceElapsed':
      state.timer.endsAt = new Date(Date.now() - 1000).toISOString();
      return undefined;
    case 'rules.validateEstimate': return rules.validateEstimate(args.raw);
    case 'rules.buildSlots': return rules.buildSlots(args.estimate);
    case 'rules.commitActivities': return rules.commitActivities(state, args.activityIds);
    case 'rules.pickActivity': return rules.pickActivity(state, args.activityId);
    case 'rules.markInterruption': return rules.markInterruption(state, args.payload || {});
    case 'rules.finishActivity': return rules.finishActivity(state, args.activityId);
    case 'rules.undoFinish': return rules.undoFinish(state, args.activityId);
    case 'rules.drawX': return rules.drawX(state, args.activityId);
    case 'rules.applyReestimate': return rules.applyReestimate(state, args.activityId, args.count);
    case 'rules.computeEstimateError': return rules.computeEstimateError(state.today.committed);
    case 'rules.countReestimates': return rules.countReestimates(state.today.committed);
    case 'rules.finalizeDay': return rules.finalizeDay(state);
    case 'rules.ensureCurrentDay': return rules.ensureCurrentDay(state);
    case 'rules.refreshTodayRecord': return rules.refreshTodayRecord(state);
    case 'stats.avgDailyPomodoros': return stats.avgDailyPomodoros(state, args.days);
    case 'stats.drumBufferRope': return stats.drumBufferRope(state);
    case 'stats.totalPomodoros': return stats.totalPomodoros(state);
    case 'stats.avgPomodorosPerActivity': return stats.avgPomodorosPerActivity(state);
    case 'stats.avgLeadTimeDays': return stats.avgLeadTimeDays(state);
    case 'stats.buildStats': return stats.buildStats(state);
    case 'timer.startTimer': return timer.startTimer(state, args.payload || {});
    case 'timer.pauseTimer': return timer.pauseTimer(state);
    case 'timer.resumeTimer': return timer.resumeTimer(state);
    case 'timer.stopTimer': return timer.stopTimer(state);
    case 'timer.remainingSeconds': return timer.remainingSeconds(state);
    case 'timer.settleIfDue': return timer.settleIfDue(state);
    case 'timer.settle': return timer.settle(state);
    case 'timer.ackTimer': return timer.ackTimer(state);
    case 'timer.timerState': return timer.timerState(state);
    case 'api.activitiesList': return stripState(ctx.activitiesApi.list(state));
    case 'api.activitiesCreate': return stripState(ctx.activitiesApi.create(state, args.body || {}));
    case 'api.activitiesUpdate': return stripState(ctx.activitiesApi.update(state, args.id, args.body || {}));
    case 'api.activitiesRemove': return stripState(ctx.activitiesApi.remove(state, args.id));
    case 'api.todayCommit': return stripState(ctx.todayApi.commit(state, args.body || {}));
    case 'api.todayPick': return stripState(ctx.todayApi.pick(state, args.body || {}));
    case 'api.todayMark': return stripState(ctx.todayApi.mark(state, args.body || {}));
    case 'api.todaySlot': return stripState(ctx.todayApi.slot(state, args.body || {}));
    case 'api.todayFinish': return stripState(ctx.todayApi.finish(state, args.body || {}));
    case 'api.todayUndoFinish': return stripState(ctx.todayApi.undoFinish(state, args.body || {}));
    case 'api.timerStart': return stripState(ctx.timerApi.start(state, args.body || {}));
    case 'api.timerPause': return stripState(ctx.timerApi.pause(state));
    case 'api.timerResume': return stripState(ctx.timerApi.resume(state));
    case 'api.timerStop': return stripState(ctx.timerApi.stop(state));
    case 'api.timerAck': return stripState(ctx.timerApi.ack(state));
    case 'api.timerState': return stripState(ctx.timerApi.state(state));
    case 'api.recordsList': return stripState(ctx.recordsApi.list(state));
    case 'api.review': return stripState(ctx.recordsApi.review(state, args.body || {}));
    case 'api.statsOnly': return stripState(ctx.recordsApi.stats(state));
    case 'api.settingsGet': return stripState(ctx.settingsApi.get(state));
    case 'api.settingsUpdate': return stripState(ctx.settingsApi.update(state, args.body || {}));
    case 'api.settingsImport': return stripState(ctx.settingsApi.importState(state, args.body || {}));
    // ---- 同步合并规则（SPEC §14.3 / §14.4 / §14.7）：与 C# 侧 SyncMerger 逐字节比对 ----
    case 'sync.extractEntities': return ctx.syncEntities.extractEntities(args.state);
    case 'sync.mergeEntity': return ctx.syncMerge.mergeEntity(args.a === undefined ? null : args.a, args.b === undefined ? null : args.b);
    case 'sync.stampDiff': return ctx.syncStamp.stampDiff(args.before, args.after, args.now);
    default: throw new Error('unknown op: ' + op);
  }
}

function runCase(c, doc, ctx) {
  const state = JSON.parse(JSON.stringify(doc.states[c.state]));
  const out = { id: c.id };
  try {
    let value;
    for (const step of c.steps) {
      value = dispatch(step.op, state, step.args || {}, ctx);
    }
    out.ok = true;
    if (value !== undefined) out.value = value;
  } catch (err) {
    out.ok = false;
    out.error = err && err.message ? err.message : String(err);
  }
  out.state = state;
  return out;
}

/**
 * 比对时从两侧一并剥离的键：
 *   - state.today.notes : 桌面端相对服务端 state.json 的唯一扩展（SPEC §13.3）
 *   - state.sync        : 同步账本（rev / meta / log / conflicts），服务端内部账本，不是业务状态
 */
function isStrippedPath(kp) {
  return kp === 'state.today.notes' || kp === 'state.sync' || kp.indexOf('state.sync.') === 0;
}

function makeNormalizer() {
  const map = new Map();
  let n = 0;
  function norm(value, p) {
    if (typeof value === 'string') {
      if (ID_RE.test(value)) {
        if (!map.has(value)) { map.set(value, '<ID#' + (++n) + '>'); }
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
  return function (v) { return norm(v, ''); };
}

function keySignature(value, p, out) {
  if (Array.isArray(value)) {
    value.forEach(function (v, i) { keySignature(v, p + '[' + i + ']', out); });
    return out;
  }
  if (value && typeof value === 'object') {
    for (const k of Object.keys(value)) {
      const kp = p ? p + '.' + k : k;
      if (isStrippedPath(kp)) continue;
      out.push(kp);
      keySignature(value[k], kp, out);
    }
  }
  return out;
}

function resolve(root, p) {
  let cur = root;
  const parts = p.replace(/\[(\d+)\]/g, '.$1').split('.');
  for (const part of parts) {
    if (cur === null || cur === undefined) return undefined;
    cur = cur[part];
  }
  return cur;
}

function checkExpect(expect, result) {
  const problems = [];
  for (const e of expect || []) {
    const actual = resolve(result, e.path);
    if (Object.prototype.hasOwnProperty.call(e, 'equals')) {
      if (JSON.stringify(actual) !== JSON.stringify(e.equals)) {
        problems.push(e.path + ': expected ' + JSON.stringify(e.equals) + ' got ' + JSON.stringify(actual));
      }
    } else if (Object.prototype.hasOwnProperty.call(e, 'length')) {
      if (!Array.isArray(actual) || actual.length !== e.length) {
        problems.push(e.path + ': expected length ' + e.length + ' got ' + JSON.stringify(actual));
      }
    } else if (e.isEmpty) {
      const empty = Array.isArray(actual)
        ? actual.length === 0
        : (actual && typeof actual === 'object' ? Object.keys(actual).length === 0 : false);
      if (!empty) problems.push(e.path + ': expected empty got ' + JSON.stringify(actual));
    }
  }
  return problems;
}

function cmdRun(args) {
  const doc = JSON.parse(fs.readFileSync(args[0], 'utf8'));
  patchClock(doc.clock);
  const ctx = loadCtx();
  const results = doc.cases.map(function (c) { return runCase(c, doc, ctx); });
  fs.writeFileSync(args[1], JSON.stringify(results, null, 2), 'utf8');
  console.log('JS_CASES ' + results.length);
}

function cmdCompare(args) {
  const doc = JSON.parse(fs.readFileSync(args[0], 'utf8'));
  const jsRes = JSON.parse(fs.readFileSync(args[1], 'utf8'));
  const csRes = JSON.parse(fs.readFileSync(args[2], 'utf8'));

  const byId = {};
  csRes.forEach(function (r) { byId[r.id] = r; });

  let failed = 0;
  let checked = 0;

  for (let i = 0; i < jsRes.length; i++) {
    const j = jsRes[i];
    const c = byId[j.id];
    const label = '[' + j.id + ']';
    if (!c) {
      failed++;
      console.log(label + ' MISSING in cs output');
      continue;
    }
    checked++;

    const nj = makeNormalizer()(j);
    const nc = makeNormalizer()(c);

    const cj = JSON.stringify(nj);
    const cc = JSON.stringify(nc);
    if (cj !== cc) {
      failed++;
      console.log(label + ' VALUE MISMATCH');
      console.log('  js: ' + cj.slice(0, 600));
      console.log('  cs: ' + cc.slice(0, 600));
      continue;
    }

    const sj = keySignature(j, '', []);
    const sc = keySignature(c, '', []);
    if (JSON.stringify(sj) !== JSON.stringify(sc)) {
      failed++;
      console.log(label + ' KEY ORDER MISMATCH');
      for (let k = 0; k < Math.max(sj.length, sc.length); k++) {
        if (sj[k] !== sc[k]) {
          console.log('  first diff at #' + k + ' js=' + sj[k] + ' cs=' + sc[k]);
          break;
        }
      }
      continue;
    }

    const problems = checkExpect(doc.cases[i].expect, j);
    if (problems.length) {
      failed++;
      console.log(label + ' EXPECT FAILED');
      problems.forEach(function (p) { console.log('  ' + p); });
    }
  }

  console.log('PARITY_CASES ' + checked + ' FAILED ' + failed);
  if (failed > 0) process.exit(1);
}

const cmd = process.argv[2];
if (cmd === 'run') cmdRun(process.argv.slice(3));
else if (cmd === 'compare') cmdCompare(process.argv.slice(3));
else { console.error('usage: parity.js run|compare ...'); process.exit(2); }
