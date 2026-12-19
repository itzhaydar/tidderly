import { DurableObject } from 'cloudflare:workers';

const reasons = new Set(['harassment', 'sexual-content', 'threats', 'spam', 'other']);
const timestamp = () => Math.floor(Date.now() / 1000);

function send(socket, event) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return;
  try { socket.send(JSON.stringify(event)); } catch { /* Close handler releases the match. */ }
}

function validSignal(signal) {
  if (!signal || typeof signal !== 'object') return false;
  if (signal.type === 'ice') {
    const candidate = signal.candidate;
    return candidate && typeof candidate.candidate === 'string' && candidate.candidate.length <= 2048
      && (candidate.sdpMLineIndex === 0 || (candidate.sdpMLineIndex === null && typeof candidate.sdpMid === 'string'))
      && (candidate.sdpMid === null || typeof candidate.sdpMid === 'string');
  }
  if (signal.type !== 'offer' && signal.type !== 'answer') return false;
  if (typeof signal.sdp !== 'string' || signal.sdp.length > 12_000) return false;
  const media = signal.sdp.match(/^m=.*$/gm);
  return media?.length === 1 && /^m=audio [1-9]\d* UDP\/TLS\/RTP\/SAVPF /.test(media[0]);
}

export class MingleRoom extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.pending = Promise.resolve();
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'));
  }

  run(operation) {
    const result = this.pending.then(operation);
    this.pending = result.catch(error => console.error('Mingle room operation failed', error));
    return result;
  }

  async fetch(request) {
    const userId = request.headers.get('X-Mingle-User');
    if (new URL(request.url).pathname === '/revoke' && request.method === 'POST' && userId) {
      return this.run(() => {
        const socket = this.find(userId);
        if (socket) {
          this.end(socket, socket.deserializeAttachment(), 'disconnected', false);
          socket.close(1008, 'Session revoked');
        }
        return new Response(null, { status: 204 });
      });
    }
    if (request.headers.get('Upgrade')?.toLowerCase() !== 'websocket') return new Response(null, { status: 426 });
    const country = request.headers.get('X-Mingle-Country');
    const gender = request.headers.get('X-Mingle-Gender');
    if (!userId || !country || !gender) return new Response(null, { status: 401 });
    return this.run(async () => {
      const active = await this.env.DB.prepare('SELECT 1 FROM users WHERE id = ?').bind(userId).first();
      if (!active) return new Response(null, { status: 401 });
      for (const socket of this.ctx.getWebSockets()) {
        const state = socket.deserializeAttachment();
        if (state && !state.country) socket.close(1012, 'Mingle updated');
      }
      const pair = new WebSocketPair();
      if (this.find(userId) || this.ctx.getWebSockets().length >= 400) {
        pair[1].accept();
        send(pair[1], { type: 'error', message: 'Mingle is already open in another tab or is full. Close the other tab or try again.' });
        pair[1].close(1008, 'Unavailable');
      } else {
        this.ctx.acceptWebSocket(pair[1], [userId]);
        pair[1].serializeAttachment({ userId, country, gender, status: 'idle', last: null, rate: { time: 0, count: 0 } });
        send(pair[1], { type: 'ready' });
      }
      return new Response(null, { status: 101, webSocket: pair[0] });
    });
  }

  find(userId) {
    return this.ctx.getWebSockets(userId).find(socket => socket.readyState === WebSocket.OPEN);
  }

  async enqueue(socket, state) {
    if (state.status === 'matched' || state.status === 'waiting') return;
    state.status = 'waiting';
    state.queued = Date.now();
    socket.serializeAttachment(state);
    send(socket, { type: 'waiting' });
    const { results } = await this.env.DB.prepare(`
      SELECT blocked_id AS user FROM mingle_blocks WHERE blocker_id = ?
      UNION SELECT blocker_id AS user FROM mingle_blocks WHERE blocked_id = ?
    `).bind(state.userId, state.userId).all();
    const blocked = new Set(results.map(row => row.user));
    const waiting = this.ctx.getWebSockets().filter(peer => peer !== socket && peer.readyState === WebSocket.OPEN)
      .map(peer => ({ peer, state: peer.deserializeAttachment() }))
      .filter(other => other.state?.status === 'waiting' && other.state.country && other.state.gender && !blocked.has(other.state.userId)
        && other.state.userId !== state.skipped && other.state.skipped !== state.userId)
      .sort((a, b) => a.state.queued - b.state.queued);
    if (!waiting.length || socket.readyState !== WebSocket.OPEN) return;
    const { peer, state: other } = waiting[0];
    const matchId = crypto.randomUUID();
    state.status = other.status = 'matched';
    state.skipped = other.skipped = null;
    state.last = { matchId, userId: other.userId };
    other.last = { matchId, userId: state.userId };
    state.sentDescription = other.sentDescription = false;
    state.offerer = false;
    other.offerer = true;
    socket.serializeAttachment(state);
    peer.serializeAttachment(other);
    send(socket, { type: 'matched', matchId, country: other.country, gender: other.gender, offerer: false });
    send(peer, { type: 'matched', matchId, country: state.country, gender: state.gender, offerer: true });
  }

  end(socket, state, reason, notifySelf = true) {
    if (state.status !== 'matched') return;
    state.status = 'idle';
    socket.serializeAttachment(state);
    const peer = this.find(state.last.userId);
    const other = peer?.deserializeAttachment();
    if (other?.status === 'matched' && other.last.matchId === state.last.matchId) {
      other.status = 'idle';
      peer.serializeAttachment(other);
      send(peer, { type: 'ended', matchId: state.last.matchId, reason: 'partner-left' });
    }
    if (notifySelf) send(socket, { type: 'ended', matchId: state.last.matchId, reason });
  }

  async handle(socket, raw) {
    const state = socket.deserializeAttachment();
    if (!state || typeof raw !== 'string' || raw.length > 16_384) return;
    const time = timestamp();
    if (state.rate.time !== time) state.rate = { time, count: 0 };
    if (++state.rate.count > 60) {
      this.end(socket, state, 'disconnected', false);
      socket.close(1008, 'Rate limit');
      return;
    }
    socket.serializeAttachment(state);
    let message;
    try { message = JSON.parse(raw); } catch { return; }
    if (!message || typeof message !== 'object') return;
    if (message.type === 'join') return this.enqueue(socket, state);
    if (message.type === 'cancel' && state.status === 'waiting') {
      state.status = 'idle';
      socket.serializeAttachment(state);
      send(socket, { type: 'idle' });
      return;
    }
    if (!state.last || message.matchId !== state.last.matchId) return;
    if (message.type === 'report' && reasons.has(message.reason) && typeof message.details === 'string' && message.details.length <= 500) {
      await this.env.DB.prepare('INSERT OR IGNORE INTO mingle_reports VALUES (?, ?, ?, ?, ?, ?)')
        .bind(state.last.matchId, state.userId, state.last.userId, message.reason, message.details.trim(), time).run();
      send(socket, { type: 'reported', matchId: state.last.matchId });
      return;
    }
    if (message.type === 'block') {
      await this.env.DB.prepare('INSERT OR IGNORE INTO mingle_blocks VALUES (?, ?, ?)')
        .bind(state.userId, state.last.userId, time).run();
      this.end(socket, state, 'blocked');
      send(socket, { type: 'blocked', matchId: state.last.matchId });
      return;
    }
    if (state.status !== 'matched') return;
    if (message.type === 'disconnect' || message.type === 'skip') {
      if (message.type === 'skip') state.skipped = state.last.userId;
      this.end(socket, state, message.type, message.type !== 'skip');
      if (message.type === 'skip') await this.enqueue(socket, state);
      return;
    }
    if (message.type !== 'signal' || !validSignal(message.signal)) return;
    if (message.signal.type !== 'ice') {
      if (state.sentDescription || (message.signal.type === 'offer') !== state.offerer) return;
      state.sentDescription = true;
      socket.serializeAttachment(state);
    }
    const peer = this.find(state.last.userId);
    const other = peer?.deserializeAttachment();
    if (other?.status === 'matched' && other.last.matchId === message.matchId) {
      send(peer, { type: 'signal', matchId: message.matchId, signal: message.signal });
    }
  }

  webSocketMessage(socket, message) {
    return this.run(async () => {
      try {
        await this.handle(socket, message);
      } catch (error) {
        console.error('Mingle request failed', error);
        send(socket, { type: 'error', message: 'Mingle could not complete that action. Try again.' });
        const state = socket.deserializeAttachment();
        if (state?.status === 'waiting') {
          state.status = 'idle';
          socket.serializeAttachment(state);
          send(socket, { type: 'idle' });
        }
      }
    });
  }

  webSocketClose(socket) {
    return this.run(() => {
      const state = socket.deserializeAttachment();
      if (state) this.end(socket, state, 'disconnected', false);
    });
  }

  webSocketError(socket) {
    return this.webSocketClose(socket);
  }
}
