export default async function gateway(request, response) {
  response.setHeader('Cache-Control', 'no-store');
  const worker = process.env.TIDDERLY_WORKER_URL;
  if (!worker) return response.status(503).json({ error: 'The Tidderly API has not been configured.' });

  const incoming = new URL(request.url, 'http://vercel.internal');
  const route = request.query.route;
  if (typeof route !== 'string' || !/^[a-z0-9-]+(?:\/[a-z0-9-]+)*$/.test(route)) {
    return response.status(404).json({ error: 'API route not found.' });
  }
  try {
    const target = new URL('/api/' + route, worker);
    if (target.protocol !== 'https:') throw new Error('Expected an HTTPS Worker URL.');
    for (const param of ['feed', 'community', 'offset']) {
      const value = request.query[param] ?? incoming.searchParams.get(param);
      if (typeof value === 'string') target.searchParams.set(param, value);
    }
    const headers = new Headers();
    for (const name of ['cookie', 'origin', 'content-type']) {
      if (typeof request.headers[name] === 'string') headers.set(name, request.headers[name]);
    }
    const body = ['GET', 'HEAD'].includes(request.method) || request.body === undefined
      ? undefined : typeof request.body === 'string' ? request.body : JSON.stringify(request.body);
    const upstream = await fetch(target, { method: request.method, headers, body, redirect: 'manual' });
    const cookies = upstream.headers.getSetCookie();
    if (cookies.length) response.setHeader('Set-Cookie', cookies);
    response.setHeader('Content-Type', upstream.headers.get('Content-Type') || 'application/json');
    return response.status(upstream.status).send(await upstream.text());
  } catch (error) {
    console.error('Tidderly Worker request failed', error);
    return response.status(502).json({ error: 'The Tidderly API is unavailable. Try again.' });
  }
}
