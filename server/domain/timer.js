'use strict';

const rules = require('./rules');

const KINDS = ['focus', 'shortBreak', 'longBreak', 'transaction'];

function defaultMinutes(state, kind) {
  const s = state.settings || {};
  if (kind === 'focus') return Number(s.pomodoroMinutes) || 25;
  if (kind === 'shortBreak') return Number(s.shortBreakMinutes) || 5;
  if (kind === 'longBreak') return Number(s.longBreakMinutes) || 20;
  return 40;
}

function startTimer(state, payload) {
  const body = payload || {};
  const kind = body.kind || 'focus';
  if (KINDS.indexOf(kind) === -1) throw new rules.RuleError('未知的计时类型：' + kind);
  const t = state.timer;
  if (t.status === 'running') throw new rules.RuleError('已有计时器在运行');
  let minutes = body.minutes === undefined || body.minutes === null ? defaultMinutes(state, kind) : Number(body.minutes);
  if (!Number.isFinite(minutes) || minutes <= 0 || minutes > 240) throw new rules.RuleError('计时长度必须是 1~240 分钟');
  minutes = Math.round(minutes);
  let activityId = null;
  if (kind === 'focus') {
    activityId = body.activityId || state.today.currentActivityId;
    const entry = activityId ? rules.findCommitted(state, activityId) : null;
    if (!entry) throw new rules.RuleError('请先在今日待办中选一个当前活动');
    if (entry.completed) throw new rules.RuleError('该活动已完成');
  }
  const now = Date.now();
  t.status = 'running';
  t.kind = kind;
  t.minutes = minutes;
  t.activityId = activityId;
  t.startedAt = new Date(now).toISOString();
  t.endsAt = new Date(now + minutes * 60000).toISOString();
  t.remainingSeconds = minutes * 60;
  t.settled = null;
  t.ringing = false;
  return t;
}

function pauseTimer(state) {
  const t = state.timer;
  if (t.status !== 'running') throw new rules.RuleError('没有正在运行的计时器');
  t.remainingSeconds = remainingSeconds(state);
  t.status = 'paused';
  return t;
}

function resumeTimer(state) {
  const t = state.timer;
  if (t.status !== 'paused') throw new rules.RuleError('没有已暂停的计时器');
  const now = Date.now();
  t.endsAt = new Date(now + t.remainingSeconds * 1000).toISOString();
  t.status = 'running';
  return t;
}

/** R1 主动放弃：作废当前钟，不计入任何统计 */
function stopTimer(state) {
  const t = state.timer;
  if (t.status === 'idle') throw new rules.RuleError('没有正在运行的计时器');
  t.voidedCount = (t.voidedCount || 0) + 1;
  t.status = 'idle';
  t.startedAt = null;
  t.endsAt = null;
  t.remainingSeconds = 0;
  t.activityId = null;
  t.settled = null;
  t.ringing = false;
  return t;
}

function remainingSeconds(state) {
  const t = state.timer;
  if (t.status === 'paused') return Math.max(0, Number(t.remainingSeconds) || 0);
  if (t.status !== 'running' || !t.endsAt) return 0;
  const left = Math.ceil((new Date(t.endsAt).getTime() - Date.now()) / 1000);
  return left > 0 ? left : 0;
}

/**
 * 惰性结算：钟走完但前端没调 ack 时，由任何读请求按 endsAt 自动判定并结算。
 * 结算内容与 ack 完全一致（分桶计数 + 画 X），由 settled 标记保证只结算一次。
 */
function settleIfDue(state) {
  const t = state.timer;
  if (t.status !== 'running' || !t.endsAt || t.settled) return false;
  if (Date.now() < new Date(t.endsAt).getTime()) return false;
  settle(state);
  return true;
}

function settle(state) {
  const t = state.timer;
  const today = state.today;
  const minutes = t.minutes;
  const bucket = String(minutes);
  const buckets = today.pomodorosByMinutes || (today.pomodorosByMinutes = {});
  t.settled = { at: new Date().toISOString(), kind: t.kind, minutes: minutes, activityId: t.activityId };
  t.ringing = true;
  t.status = 'idle';
  t.startedAt = null;
  t.endsAt = null;
  t.remainingSeconds = 0;
  if (t.kind === 'focus') {
    buckets[bucket] = (buckets[bucket] || 0) + 1;
    const std = Number(state.settings.pomodoroMinutes) || 25;
    if (minutes === std) today.pomodorosCompleted = (today.pomodorosCompleted || 0) + 1;
    if (t.activityId) {
      const entry = rules.findCommitted(state, t.activityId);
      if (entry && !entry.completed) rules.drawX(state, t.activityId);
    }
  } else if (t.kind === 'transaction') {
    buckets[bucket] = (buckets[bucket] || 0) + 1;
  }
  return t.settled;
}

/** 前端响铃后回执：确认结算并停止响铃 */
function ackTimer(state) {
  const t = state.timer;
  settleIfDue(state);
  t.ringing = false;
  return t;
}

function timerState(state) {
  const t = state.timer;
  return {
    status: t.status,
    kind: t.kind,
    minutes: t.minutes,
    activityId: t.activityId,
    startedAt: t.startedAt,
    endsAt: t.endsAt,
    remainingSeconds: remainingSeconds(state),
    voidedCount: t.voidedCount || 0,
    ringing: !!t.ringing,
    settled: t.settled || null
  };
}

module.exports = {
  KINDS: KINDS,
  startTimer: startTimer,
  pauseTimer: pauseTimer,
  resumeTimer: resumeTimer,
  stopTimer: stopTimer,
  remainingSeconds: remainingSeconds,
  settleIfDue: settleIfDue,
  settle: settle,
  ackTimer: ackTimer,
  timerState: timerState
};
