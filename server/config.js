'use strict';

const path = require('node:path');

const rootDir = path.resolve(__dirname, '..');

function intFromEnv(name, fallback) {
  const raw = process.env[name];
  if (!raw) return fallback;
  const n = Number.parseInt(raw, 10);
  return Number.isInteger(n) && n > 0 && n < 65536 ? n : fallback;
}

/**
 * 全局配置项。
 * 监听地址与端口都是配置项（SPEC §11 / 阶段三：Android 客户端远程访问），
 * 默认只监听本机回环；需要局域网访问时用 PP_HOST=0.0.0.0 启动。
 */
const config = {
  rootDir: rootDir,
  host: process.env.PP_HOST || 'localhost',
  port: intFromEnv('PP_PORT', 3017),
  token: process.env.PP_TOKEN || '',
  dataFile: process.env.PP_DATA_FILE || path.join(rootDir, 'data', 'state.json'),
  publicDir: path.join(rootDir, 'public'),
  indexFile: path.join(rootDir, 'index.html')
};

module.exports = config;
