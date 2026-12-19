const stun = [{ urls: 'stun:stun.cloudflare.com:3478' }];

export async function mingleTransport(env) {
  const key = env.MINGLE_TURN_KEY_ID;
  const secret = env.MINGLE_TURN_API_TOKEN;
  if (!key && !secret) return { iceServers: stun, iceTransportPolicy: 'all' };
  if (!key || !secret) throw new Error('Cloudflare TURN secrets must be set together.');

  const endpoint = 'https://rtc.live.cloudflare.com/v1/turn/keys/'
    + encodeURIComponent(key) + '/credentials/generate-ice-servers';
  const response = await fetch(endpoint, {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + secret, 'Content-Type': 'application/json' },
    body: JSON.stringify({ ttl: 3600 }),
    signal: AbortSignal.timeout(6000)
  });
  if (!response.ok) throw new Error('Cloudflare TURN credentials unavailable: ' + response.status);

  const { iceServers } = await response.json();
  // STUN entries are unnecessary in relay-only mode. The browser receives only temporary relay credentials.
  const relays = (Array.isArray(iceServers) ? iceServers : []).flatMap(server => {
    const urls = (Array.isArray(server?.urls) ? server.urls : [server?.urls]).filter(url =>
      typeof url === 'string' && /^turns?:/.test(url) && !/:53(?:[?]|$)/.test(url)
    );
    return urls.length && typeof server.username === 'string' && server.username &&
      typeof server.credential === 'string' && server.credential
      ? [{ urls, username: server.username, credential: server.credential }] : [];
  });
  if (!relays.length) throw new Error('Cloudflare TURN returned no relay with credentials.');
  return { iceServers: relays, iceTransportPolicy: 'relay' };
}
