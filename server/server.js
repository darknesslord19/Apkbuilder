// RemoteDesk sinyal sunucusu: ID/şifre doğrulama + WebRTC sinyal aktarımı.
// Ekran görüntüsü bu sunucudan GEÇMEZ; cihazlar arası (P2P/TURN) akar.
const { WebSocketServer } = require('ws');
const crypto = require('crypto');

const PORT = process.env.PORT || 8080;
const MAX_FAILS = 5;
const wss = new WebSocketServer({ port: PORT });

const peers = new Map();     // id -> { ws, password, pending:Set<viewerId> }
const sessions = new Set();  // "hostId:viewerId" (host kabul etti)

const send = (ws, o) => { if (ws && ws.readyState === 1) ws.send(JSON.stringify(o)); };
const newId = () => {
  let id;
  do { id = String(crypto.randomInt(100000000, 999999999)); } while (peers.has(id));
  return id;
};
const safeEq = (a, b) => {
  const x = Buffer.from(String(a)), y = Buffer.from(String(b));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
};
const inSession = (a, b) => sessions.has(`${a}:${b}`) || sessions.has(`${b}:${a}`);

wss.on('connection', (ws) => {
  ws.id = null; ws.fails = 0; ws.alive = true;
  ws.on('pong', () => { ws.alive = true; });

  ws.on('message', (raw) => {
    if (raw.length > 64 * 1024) return;
    let m; try { m = JSON.parse(raw); } catch { return; }

    if (m.type === 'register') {
      const pw = String(m.password || '');
      if (pw.length < 6 || pw.length > 32) return send(ws, { type: 'error', code: 'bad_register' });
      let id = /^\d{9}$/.test(m.id || '') && !peers.has(m.id) ? m.id : newId();
      ws.id = id;
      peers.set(id, { ws, password: pw, pending: new Set() });
      return send(ws, { type: 'registered', id });
    }
    if (!ws.id) return;

    switch (m.type) {
      case 'connect': { // viewer -> host
        const host = peers.get(String(m.to));
        if (!host || host.ws === ws) return send(ws, { type: 'error', code: 'not_found' });
        if (ws.fails >= MAX_FAILS) return send(ws, { type: 'error', code: 'blocked' });
        if (!safeEq(m.password, host.password)) {
          ws.fails++;
          return send(ws, { type: 'error', code: 'bad_password' });
        }
        ws.fails = 0;
        host.pending.add(ws.id);
        send(host.ws, { type: 'incoming', from: ws.id });
        break;
      }
      case 'accepted': { // host -> viewer
        const host = peers.get(ws.id);
        const to = String(m.to);
        if (!host.pending.delete(to)) return;
        sessions.add(`${ws.id}:${to}`);
        send(peers.get(to)?.ws, { type: 'accepted', from: ws.id });
        break;
      }
      case 'rejected': {
        const host = peers.get(ws.id);
        const to = String(m.to);
        if (!host.pending.delete(to)) return;
        send(peers.get(to)?.ws, { type: 'rejected', from: ws.id });
        break;
      }
      case 'signal': { // offer / answer / ice
        const to = String(m.to);
        if (!inSession(ws.id, to)) return;
        send(peers.get(to)?.ws, { type: 'signal', from: ws.id, data: m.data });
        break;
      }
      case 'hangup': {
        const to = String(m.to);
        sessions.delete(`${ws.id}:${to}`); sessions.delete(`${to}:${ws.id}`);
        send(peers.get(to)?.ws, { type: 'hangup', from: ws.id });
        break;
      }
    }
  });

  ws.on('close', () => {
    if (!ws.id) return;
    const id = ws.id;
    if (peers.get(id)?.ws === ws) peers.delete(id);
    for (const s of [...sessions]) {
      const [h, v] = s.split(':');
      if (h === id || v === id) {
        sessions.delete(s);
        send(peers.get(h === id ? v : h)?.ws, { type: 'hangup', from: id });
      }
    }
  });
});

setInterval(() => {
  wss.clients.forEach((ws) => {
    if (!ws.alive) return ws.terminate();
    ws.alive = false; ws.ping();
  });
}, 30000);

console.log(`Sinyal sunucusu :${PORT} portunda`);
