import { illustratedAvatar } from './avatar.js';

const regionNames = new Intl.DisplayNames(['en'], { type: 'region' });
const micIcon = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5 11v1a7 7 0 0 0 14 0v-1m-7 8v3m-3 0h6"/></svg>';
const escape = value => String(value).replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
const action = (label, name, style = 'secondary', attributes = '') =>
  `<button type="button" class="button ${style}" data-mingle="${name}" ${attributes}>${label}</button>`;
const spinner = '<span class="spinner small-spinner" aria-hidden="true"></span>';

export class Mingle {
  constructor(host, api) {
    this.host = host;
    this.api = api;
    this.phase = 'idle';
    this.epoch = 0;
    this.muted = false;
    this.signalQueue = Promise.resolve();
    host.innerHTML = `<section class="narrow mingle">
      <header class="page-heading"><h1>Mingle</h1><p>Meet someone new through a random voice conversation.</p></header>
      <div class="mingle-content"></div><p class="sr-only" role="status"></p>
      <audio autoplay playsinline></audio>
      <dialog class="card mingle-dialog" aria-labelledby="mingle-dialog-title"></dialog>
      </section>`;
    this.content = host.querySelector('.mingle-content');
    this.status = host.querySelector('[role=status]');
    this.audio = host.querySelector('audio');
    this.dialog = host.querySelector('dialog');
    this.onClick = event => {
      const button = event.target.closest('[data-mingle]');
      if (button) this.click(button.dataset.mingle);
    };
    this.onSubmit = event => {
      if (!event.target.matches('[data-mingle-report]')) return;
      event.preventDefault();
      const data = Object.fromEntries(new FormData(event.target));
      this.safety('report', data);
    };
    host.addEventListener('click', this.onClick);
    host.addEventListener('submit', this.onSubmit);
    this.render();
  }

  render(focus) {
    if (this.destroyed) return;
    const active = this.phase === 'connecting' || this.phase === 'connected';
    const pending = ['starting', 'waiting', 'connecting'].includes(this.phase);
    const title = {
      idle: 'Ready to mingle?', starting: 'Starting Mingle…', waiting: 'Finding someone…',
      connecting: 'Connecting audio…', connected: 'Connected', ended: 'Conversation ended'
    }[this.phase];
    const peer = this.match?.country ? [regionNames.of(this.match.country), this.match.gender].filter(Boolean).join(' · ') : '';
    const mic = active && !this.muted && this.phase === 'connected'
      ? 'On' : active && this.muted ? 'Muted' : 'Off';
    const canSafety = this.match && (active || this.phase === 'ended') && this.socket?.readyState === WebSocket.OPEN;
    const safety = canSafety ? `<div class="row mingle-safety">
      ${action(this.reported ? 'Reported' : 'Report', 'report', 'secondary', this.reported ? 'disabled' : '')}
      ${action(this.blocked ? 'Blocked' : 'Block', 'block', 'secondary', this.blocked ? 'disabled' : '')}
    </div>` : '';
    const phaseCopy = {
      idle: 'Allow microphone access when prompted.',
      starting: 'Waiting for microphone access or the voice service.',
      waiting: 'Your microphone stays off until you connect.',
      connecting: 'Setting up your audio connection.',
      connected: 'You’re in an audio-only conversation.',
      ended: this.endReason || 'Your microphone is off.'
    }[this.phase];
    this.status.textContent = title + (peer && active ? ' · ' + peer : '');
    this.content.innerHTML = `<section class="card box mingle-stage">
      <div class="mingle-title">${pending ? spinner : ''}<h2>${title}</h2></div>
      ${peer && active ? `<div class="mingle-identity">${illustratedAvatar(this.match, 'mingle-avatar')}<p class="mingle-peer">${escape(peer)}</p></div>` : ''}
      <p class="muted mingle-copy">${escape(phaseCopy)}</p>
      <div class="mingle-mic">${micIcon}<span>Microphone <strong>${mic}</strong></span></div>
      ${this.problem ? `<p class="form-error" role="alert">${escape(this.problem)}</p>` : ''}
      ${this.audioBlocked && active ? action('Play audio', 'play') : ''}
      <div class="row mingle-actions">
        ${active ? action(this.muted ? 'Unmute' : 'Mute', 'mute', 'secondary', `aria-pressed="${this.muted}"`)
          + action('Skip', 'skip') + action('Disconnect', 'end', 'danger')
          : pending ? action('Cancel', 'cancel') : action('Start mingling', 'start', 'primary')}
      </div>${safety}
      </section>
      <p class="mingle-note muted">Audio only. You can report or block a caller during or after a conversation.</p>
      ${this.iceTransportPolicy === 'all' || this.phase === 'idle' ? '<p class="mingle-note muted">Direct calls can expose your network address to the other caller.</p>' : ''}`;
    if (focus) this.content.querySelector('[data-mingle="' + focus + '"]')?.focus({ preventScroll: true });
  }

  send(message) {
    if (this.socket?.readyState !== WebSocket.OPEN) return false;
    this.socket.send(JSON.stringify(message));
    return true;
  }

  async start() {
    if (!['idle', 'ended'].includes(this.phase)) return;
    if (!navigator.mediaDevices?.getUserMedia || !window.RTCPeerConnection) {
      this.problem = 'This browser does not support microphone calls here. Use a current browser over HTTPS.';
      this.render();
      return;
    }
    const epoch = ++this.epoch;
    this.problem = '';
    this.match = null;
    this.muted = false;
    this.reported = this.blocked = false;
    this.phase = 'starting';
    this.render('cancel');
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true }, video: false });
      if (this.epoch !== epoch || this.destroyed) {
        stream.getTracks().forEach(track => track.stop());
        return;
      }
      this.stream = stream;
      for (const track of stream.getAudioTracks()) {
        track.enabled = false;
        track.addEventListener('ended', () => {
          if (this.stream === stream) this.fail('Microphone access was interrupted.');
        }, { once: true });
      }
      if (this.socket?.readyState === WebSocket.OPEN && Date.now() < this.transportExpires) {
        this.send({ type: 'join' });
        return;
      }
      this.closeSocket();
      const ticket = await this.api('/mingle/ticket', { method: 'POST' });
      if (this.epoch !== epoch || this.destroyed) return;
      this.iceTransportPolicy = ticket.iceTransportPolicy;
      this.iceServers = ticket.iceServers;
      this.transportExpires = Date.now() + 45 * 60 * 1000;
      const socket = new WebSocket(ticket.socketUrl);
      this.socket = socket;
      this.socketTimer = setTimeout(() => {
        if (this.socket === socket && this.phase === 'starting') this.fail('Could not reach Mingle. Try again.');
      }, 12_000);
      socket.addEventListener('open', () => {
        if (this.socket === socket) this.ping = setInterval(() => {
          if (socket.readyState === WebSocket.OPEN) socket.send('ping');
        }, 25_000);
      });
      socket.addEventListener('message', event => {
        if (this.socket !== socket || event.data === 'pong') return;
        let message;
        try { message = JSON.parse(event.data); } catch { return; }
        this.signalQueue = this.signalQueue.then(() => {
          if (this.socket === socket && !this.destroyed) return this.receive(message);
        }).catch(() => {
          if (this.socket === socket && !this.destroyed) this.fail('Could not connect the audio. Try again.');
        });
      });
      socket.addEventListener('close', () => {
        if (this.socket !== socket) return;
        this.closeSocket();
        if (this.phase === 'ended' || this.phase === 'idle') return this.render();
        this.fail(this.problem || 'The connection to Mingle was lost. Try again.');
      });
    } catch (error) {
      if (this.epoch !== epoch || this.destroyed) return;
      const errors = {
        NotAllowedError: 'Microphone access is blocked. Allow it in your browser settings and try again.',
        NotFoundError: 'No microphone was found. Connect one and try again.',
        NotReadableError: 'Your microphone is unavailable. Close other apps using it and try again.'
      };
      this.fail(errors[error.name] || error.message || 'Mingle is unavailable. Try again.');
    }
  }

  async receive(message) {
    if (message.type === 'ready' && this.phase === 'starting') {
      clearTimeout(this.socketTimer);
      this.send({ type: 'join' });
    } else if (message.type === 'waiting' && this.stream && ['starting', 'waiting'].includes(this.phase)) {
      this.phase = 'waiting';
      this.render('cancel');
    } else if (message.type === 'matched' && this.phase === 'waiting') {
      await this.connect(message);
    } else if (message.type === 'signal' && this.match?.matchId === message.matchId && this.peer) {
      await this.signal(message.signal);
    } else if (message.type === 'ended' && this.match?.matchId === message.matchId) {
      this.finish(message.reason === 'partner-left' ? 'The other caller left. Your microphone is off.' : '');
    } else if (message.type === 'idle' && ['starting', 'waiting'].includes(this.phase)) {
      this.stopMedia();
      this.phase = 'idle';
      this.render('start');
    } else if ((message.type === 'reported' || message.type === 'blocked') && this.match?.matchId === message.matchId) {
      if (message.type === 'reported') this.reported = true;
      else this.blocked = true;
      this.dialog.close();
      this.render();
      this.status.textContent = this.blocked ? 'Caller blocked.' : 'Report submitted.';
    } else if (message.type === 'error') {
      this.problem = message.message;
      if (this.dialog.open) {
        this.dialog.querySelector('.dialog-error').textContent = message.message;
        this.dialog.querySelectorAll('button').forEach(button => { button.disabled = false; });
      }
      if (this.phase === 'starting') this.fail(message.message);
      else this.render();
    }
  }

  async connect(message) {
    this.closePeer();
    this.match = message;
    this.reported = this.blocked = false;
    this.phase = 'connecting';
    this.pendingIce = [];
    this.render();
    const peer = new RTCPeerConnection({ iceServers: this.iceServers, iceTransportPolicy: this.iceTransportPolicy });
    this.peer = peer;
    for (const track of this.stream.getAudioTracks()) peer.addTrack(track, this.stream);
    peer.onicecandidate = event => {
      if (event.candidate && this.peer === peer) {
        this.send({ type: 'signal', matchId: message.matchId, signal: { type: 'ice', candidate: event.candidate.toJSON() } });
      }
    };
    peer.ontrack = event => {
      if (this.peer !== peer || event.track.kind !== 'audio') return;
      this.audio.srcObject = event.streams[0] || new MediaStream([event.track]);
      this.play(peer);
    };
    peer.onconnectionstatechange = () => {
      if (this.peer !== peer) return;
      clearTimeout(this.disconnectTimer);
      if (peer.connectionState === 'connected') {
        clearTimeout(this.connectTimer);
        this.phase = 'connected';
        this.enableMic(!this.muted);
        this.render();
      } else if (peer.connectionState === 'failed') {
        this.fail('Audio could not connect. Try another match.');
      } else if (peer.connectionState === 'disconnected') {
        this.enableMic(false);
        this.phase = 'connecting';
        this.render();
        this.disconnectTimer = setTimeout(() => {
          if (this.peer === peer && peer.connectionState !== 'connected') this.fail('The audio connection was interrupted.');
        }, 8000);
      }
    };
    this.connectTimer = setTimeout(() => {
      if (this.peer === peer && peer.connectionState !== 'connected') this.fail('Audio could not connect. Try another match.');
    }, 28_000);
    if (message.offerer) {
      try {
        const offer = await peer.createOffer();
        if (this.peer !== peer) return;
        await peer.setLocalDescription(offer);
        if (this.peer === peer) this.send({ type: 'signal', matchId: message.matchId, signal: { type: 'offer', sdp: peer.localDescription.sdp } });
      } catch (error) {
        if (this.peer === peer) throw error;
      }
    }
  }

  async signal(signal) {
    const peer = this.peer;
    const matchId = this.match.matchId;
    try {
      if (signal.type === 'ice') {
        if (peer.remoteDescription) await peer.addIceCandidate(signal.candidate);
        else this.pendingIce.push(signal.candidate);
        return;
      }
      await peer.setRemoteDescription({ type: signal.type, sdp: signal.sdp });
      if (this.peer !== peer) return;
      for (const candidate of this.pendingIce.splice(0)) await peer.addIceCandidate(candidate);
      if (signal.type === 'offer' && this.peer === peer) {
        const answer = await peer.createAnswer();
        if (this.peer !== peer) return;
        await peer.setLocalDescription(answer);
        if (this.peer === peer) this.send({ type: 'signal', matchId, signal: { type: 'answer', sdp: peer.localDescription.sdp } });
      }
    } catch (error) {
      if (this.peer === peer) throw error;
    }
  }

  async play(peer = this.peer) {
    try {
      await this.audio.play();
      if (this.peer === peer && this.audioBlocked) {
        this.audioBlocked = false;
        this.render();
      }
    } catch {
      if (this.peer === peer) {
        this.audioBlocked = true;
        this.render('play');
      }
    }
  }

  enableMic(enabled) {
    this.stream?.getAudioTracks().forEach(track => { track.enabled = enabled; });
  }

  closePeer() {
    clearTimeout(this.connectTimer);
    clearTimeout(this.disconnectTimer);
    const peer = this.peer;
    this.peer = null;
    peer?.close();
    this.audio.srcObject = null;
    this.audioBlocked = false;
  }

  stopMedia() {
    this.closePeer();
    const stream = this.stream;
    this.stream = null;
    stream?.getTracks().forEach(track => track.stop());
  }

  closeSocket() {
    clearTimeout(this.socketTimer);
    clearInterval(this.ping);
    const socket = this.socket;
    this.socket = null;
    if (socket && socket.readyState < WebSocket.CLOSING) socket.close();
  }

  finish(reason = '') {
    this.stopMedia();
    this.phase = 'ended';
    this.endReason = reason;
    this.render(this.dialog.open ? undefined : 'start');
  }

  fail(message) {
    if (this.match) this.send({ type: 'disconnect', matchId: this.match.matchId });
    else this.closeSocket();
    this.problem = message;
    this.finish();
  }

  safety(type, data = {}) {
    if (!this.match) return;
    if (!this.send({ type, matchId: this.match.matchId, ...data })) {
      this.dialog.querySelector('.dialog-error').textContent = 'The connection was lost. This action was not sent.';
      return;
    }
    this.dialog.querySelectorAll('button').forEach(button => { button.disabled = true; });
    clearTimeout(this.safetyTimer);
    this.safetyTimer = setTimeout(() => {
      if (!this.dialog.open) return;
      this.dialog.querySelector('.dialog-error').textContent = 'No confirmation received. You can safely retry.';
      this.dialog.querySelectorAll('button').forEach(button => { button.disabled = false; });
    }, 7000);
  }

  openDialog(type) {
    if (!this.match) return;
    this.dialog.innerHTML = type === 'report'
      ? `<h2 id="mingle-dialog-title">Report caller</h2><form class="form" data-mingle-report>
          <label>Reason<select name="reason" required><option value="">Choose a reason</option><option value="harassment">Harassment</option><option value="sexual-content">Sexual content</option><option value="threats">Threats</option><option value="spam">Spam</option><option value="other">Other</option></select></label>
          <label>Details (optional)<textarea name="details" maxlength="500" rows="3"></textarea></label>
          <p class="dialog-error form-error" role="alert"></p><div class="row">${action('Cancel', 'dialog-close')}<button class="button primary" type="submit">Submit report</button></div></form>`
      : `<h2 id="mingle-dialog-title">Block this caller?</h2>
          <p class="muted">You won’t be matched again. Any active conversation will end.</p><p class="dialog-error form-error" role="alert"></p>
          <div class="row">${action('Cancel', 'dialog-close')}${action('Block caller', 'block-confirm', 'danger')}</div>`;
    this.dialog.showModal();
  }

  click(name) {
    if (name === 'start') return this.start();
    if (name === 'play') return this.play();
    if (name === 'mute') {
      this.muted = !this.muted;
      this.enableMic(!this.muted && this.phase === 'connected');
      return this.render('mute');
    }
    if (name === 'cancel') {
      ++this.epoch;
      this.closeSocket();
      this.stopMedia();
      this.phase = 'idle';
      return this.render('start');
    }
    if (name === 'dialog-close') return this.dialog.close();
    if (name === 'report' || name === 'block') return this.openDialog(name);
    if (name === 'block-confirm') return this.safety('block');
    if (!this.match) return;
    if (name === 'end') {
      this.send({ type: 'disconnect', matchId: this.match.matchId });
      return this.finish();
    }
    if (name === 'skip') {
      if (!this.send({ type: 'skip', matchId: this.match.matchId })) return this.fail('The connection to Mingle was lost.');
      this.closePeer();
      this.enableMic(false);
      this.phase = 'waiting';
      this.render('cancel');
    }
  }

  destroy() {
    this.destroyed = true;
    ++this.epoch;
    clearTimeout(this.safetyTimer);
    this.closeSocket();
    this.stopMedia();
    this.host.removeEventListener('click', this.onClick);
    this.host.removeEventListener('submit', this.onSubmit);
  }
}
