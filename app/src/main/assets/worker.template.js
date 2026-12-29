// Cloudflare Worker: лёгкий VLESS-over-WebSocket прокси для Bypass Kit.
// Как развернуть (бесплатно, без VPS):
//   1. Зайдите на https://dash.cloudflare.com → Workers & Pages → Create → Create Worker.
//   2. Назовите воркер (например, my-tunnel) → Deploy.
//   3. Edit code → удалите всё и вставьте ЭТОТ файл целиком → Deploy.
//   4. Скопируйте адрес вида https://my-tunnel.<ваш-аккаунт>.workers.dev в приложение Bypass Kit.
//
// Важно: UUID и WS_PATH ниже уже сгенерированы под ваш компьютер.
// Никому не показывайте этот файл: он даёт доступ к прокси.

import { connect } from 'cloudflare:sockets';

const UUID = "__UUID__";
const WS_PATH = "__WS_PATH__";

const UUID_BYTES = (() => {
  const hex = UUID.replace(/-/g, '');
  const out = new Uint8Array(16);
  for (let i = 0; i < 16; i++) out[i] = parseInt(hex.substr(i * 2, 2), 16);
  return out;
})();

function uuidMatches(buf) {
  for (let i = 0; i < 16; i++) if (buf[i] !== UUID_BYTES[i]) return false;
  return true;
}

function ipv4ToString(b) {
  return `${b[0]}.${b[1]}.${b[2]}.${b[3]}`;
}

function ipv6ToString(b) {
  const parts = [];
  for (let i = 0; i < 16; i += 2) parts.push(((b[i] << 8) | b[i + 1]).toString(16));
  return parts.join(':');
}

class VlessSession {
  constructor(ws) {
    this.ws = ws;
    this.buffer = new Uint8Array(0);
    this.headerDone = false;
    this.closed = false;
    this.socket = null;
    this.writer = null;
    this.writeChain = Promise.resolve();
    ws.addEventListener('message', (ev) => this.onMessage(ev));
    ws.addEventListener('close', () => this.close());
    ws.addEventListener('error', () => this.close());
  }

  close() {
    if (this.closed) return;
    this.closed = true;
    try { if (this.socket) this.socket.close(); } catch (e) {}
    try { this.ws.close(); } catch (e) {}
  }

  append(chunk) {
    const merged = new Uint8Array(this.buffer.length + chunk.length);
    merged.set(this.buffer, 0);
    merged.set(chunk, this.buffer.length);
    this.buffer = merged;
  }

  onMessage(ev) {
    if (this.closed) return;
    let chunk;
    if (ev.data instanceof ArrayBuffer) chunk = new Uint8Array(ev.data);
    else if (ArrayBuffer.isView(ev.data)) chunk = new Uint8Array(ev.data.buffer, ev.data.byteOffset, ev.data.byteLength);
    else { this.close(); return; }
    if (this.headerDone) { this.queueWrite(chunk); return; }
    this.append(chunk);
    this.tryParseHeader();
  }

  queueWrite(chunk) {
    if (!this.writer || this.closed || !chunk.length) return;
    const copy = chunk.slice();
    this.writeChain = this.writeChain
      .then(() => this.writer.write(copy))
      .catch(() => this.close());
  }

  tryParseHeader() {
    const b = this.buffer;
    if (b.length < 18) return;
    if (b[0] !== 0) { this.close(); return; }
    if (!uuidMatches(b.subarray(1, 17))) { this.close(); return; }
    const addonsLen = b[17];
    let p = 18 + addonsLen;
    if (b.length < p + 4) return;
    const cmd = b[p];
    const port = (b[p + 1] << 8) | b[p + 2];
    const atyp = b[p + 3];
    p += 4;
    let host = '';
    if (atyp === 1) {
      if (b.length < p + 4) return;
      host = ipv4ToString(b.subarray(p, p + 4));
      p += 4;
    } else if (atyp === 2) {
      if (b.length < p + 1) return;
      const len = b[p];
      p += 1;
      if (b.length < p + len) return;
      host = new TextDecoder().decode(b.subarray(p, p + len));
      p += len;
    } else if (atyp === 3) {
      if (b.length < p + 16) return;
      host = ipv6ToString(b.subarray(p, p + 16));
      p += 16;
    } else {
      this.close();
      return;
    }
    if (cmd !== 1) { this.close(); return; } // поддерживается только TCP
    if (!host || !port) { this.close(); return; }
    const rest = b.slice(p);
    this.buffer = new Uint8Array(0);
    this.headerDone = true;
    try {
      this.socket = connect({ hostname: host, port });
    } catch (e) {
      this.close();
      return;
    }
    this.writer = this.socket.writable.getWriter();
    this.socket.closed.catch(() => {}).finally(() => this.close());
    this.pumpSocket();
    this.queueWrite(rest);
  }

  async pumpSocket() {
    try {
      // Ответ VLESS: версия 0, длина addons 0
      this.ws.send(new Uint8Array([0, 0]));
      const reader = this.socket.readable.getReader();
      while (!this.closed) {
        const { value, done } = await reader.read();
        if (done) break;
        if (value && value.byteLength) this.ws.send(value);
      }
    } catch (e) {
      // соединение закрыто
    } finally {
      this.close();
    }
  }
}

export default {
  async fetch(request) {
    const url = new URL(request.url);
    const upgrade = (request.headers.get('Upgrade') || '').toLowerCase();
    if (upgrade !== 'websocket' || url.pathname !== WS_PATH) {
      return new Response('Not Found', { status: 404 });
    }
    const pair = new WebSocketPair();
    const client = pair[0];
    const server = pair[1];
    server.accept();
    new VlessSession(server);
    return new Response(null, { status: 101, webSocket: client });
  },
};
