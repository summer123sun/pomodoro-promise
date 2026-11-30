'use strict';

const fs = require('node:fs');
const path = require('node:path');
const config = require('./config');

let cache = null;

function ensureDir(file) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
}

function load() {
  if (cache) return cache;
  if (!fs.existsSync(config.dataFile)) return null;
  try {
    cache = JSON.parse(fs.readFileSync(config.dataFile, 'utf8'));
    return cache;
  } catch (err) {
    const backup = config.dataFile + '.corrupt-' + Date.now();
    try { fs.renameSync(config.dataFile, backup); } catch (ignore) { /* ignore */ }
    console.error('[store] 状态文件损坏，已备份为 ' + backup + '，将以初始状态启动');
    cache = null;
    return null;
  }
}

/** 原子写：先写临时文件，再 rename 覆盖，避免断电/崩溃写坏文件（DoD 12）。 */
function save(state) {
  ensureDir(config.dataFile);
  const tmp = config.dataFile + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(state, null, 2), 'utf8');
  fs.renameSync(tmp, config.dataFile);
  cache = state;
  return state;
}

function clearCache() { cache = null; }

module.exports = { load: load, save: save, clearCache: clearCache, ensureDir: ensureDir };
