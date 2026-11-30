'use strict';

const timer = require('../domain/timer');
const common = require('./_common');

function start(state, body) {
  timer.startTimer(state, body || {});
  return common.ok(state, { timer: timer.timerState(state) });
}

function pause(state) {
  timer.pauseTimer(state);
  return common.ok(state, { timer: timer.timerState(state) });
}

function resume(state) {
  timer.resumeTimer(state);
  return common.ok(state, { timer: timer.timerState(state) });
}

/** R1：主动放弃 -> 该钟作废，不计入任何统计 */
function stop(state) {
  timer.stopTimer(state);
  return common.ok(state, { timer: timer.timerState(state) });
}

function ack(state) {
  timer.ackTimer(state);
  return common.ok(state, { timer: timer.timerState(state) });
}

function stateOnly(state) {
  timer.settleIfDue(state);
  return common.ok(state, { timer: timer.timerState(state) });
}

module.exports = { start: start, pause: pause, resume: resume, stop: stop, ack: ack, state: stateOnly };
