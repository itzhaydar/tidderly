const stun = [{ urls: 'stun:stun.cloudflare.com:3478' }];

export async function mingleTransport(env) {
  if (!env.MINGLE_TURN_KEY_ID || !env.MINGLE_TURN_API_TOKEN) {
    return { iceServers: stun, iceTransportPolicy: 'all' };
  }
  const endpoint = 'https://rtc.live.cloudflare.com/v1/turn/keys/'
    + encodeURIComponent(env.MINGLE_TURN_KEY_ID) + '/credentials/generate-ice-servers';
  const response = await fetch(endpoint, {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + env.MINGLE_TURN_API_TOKEN, 'Content-Type': 'application/json' },
    body: JSON.stringify({ ttl: 3600 })
  });
  if (!response.ok) throw new Error('Cloudflare TURN credentials unavailable: ' + response.status);
  const { iceServers } = await response.json();
  if (!Array.isArray(iceServers) || !iceServers.some(server =>
    [server.urls].flat().some(url => /^turns?:/.test(url))
  )) throw new Error('Cloudflare TURN returned no relay');
  return { iceServers, iceTransportPolicy: 'relay' };
}
