const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET,POST,OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type',
  'Access-Control-Max-Age': '86400'
};
function json(obj, status) {
  return new Response(JSON.stringify(obj), {
    status: status || 200,
    headers: { ...CORS, 'Content-Type': 'application/json' }
  });
}
function validKey(k) {
  return typeof k === 'string' && /^[A-Za-z0-9_-]{4,64}$/.test(k);
}
export default {
  async fetch(request, env) {
    if (request.method === 'OPTIONS') return new Response(null, { headers: CORS });
    const url = new URL(request.url);

    if (url.pathname === '/version') {
      const v = await env.GRADEBOOK.get('meta:version');
      return new Response(v || JSON.stringify({ versionCode: 0, versionName: '', apkUrl: '' }), {
        headers: { ...CORS, 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }
      });
    }

    if (url.pathname === '/apk') {
      const b64 = await env.GRADEBOOK.get('apk:latest');
      if (!b64) return json({ error: 'no apk' }, 404);
      const bin = Uint8Array.from(atob(b64), c => c.charCodeAt(0));
      return new Response(bin, {
        headers: {
          ...CORS,
          'Content-Type': 'application/vnd.android.package-archive',
          'Content-Disposition': 'attachment; filename="EnglishGradebook.apk"',
          'Cache-Control': 'no-store'
        }
      });
    }

    if (url.pathname === '/win') {
      if (!env.WINDOWS_BUCKET) return json({ error: 'no windows storage' }, 404);
      const object = await env.WINDOWS_BUCKET.get('EnglishGradebook-Windows-x64.zip');
      if (!object) return json({ error: 'no windows build' }, 404);
      const headers = new Headers(CORS);
      headers.set('Content-Type', 'application/zip');
      headers.set('Content-Disposition', 'attachment; filename="EnglishGradebook-Windows-x64.zip"');
      headers.set('Cache-Control', 'no-store');
      if (object.size) headers.set('Content-Length', String(object.size));
      return new Response(object.body, { headers });
    }

    const key = url.searchParams.get('key');
    if (!validKey(key)) return json({ error: 'invalid sync code' }, 400);
    const kvKey = 'gb:' + key;

    if (url.pathname === '/load') {
      const wantPrev = url.searchParams.get('prev') === '1';
      const v = await env.GRADEBOOK.get(kvKey + (wantPrev ? ':prev' : ''));
      return new Response(v || 'null', {
        headers: { ...CORS, 'Content-Type': 'application/json', 'Cache-Control': 'no-store' }
      });
    }

    if (url.pathname === '/save') {
      if (request.method !== 'POST') return json({ error: 'use POST' }, 405);
      const text = await request.text();
      if (text.length > 4000000) return json({ error: 'too large' }, 413);
      let obj;
      try { obj = JSON.parse(text); } catch (e) { return json({ error: 'invalid json' }, 400); }
      if (!obj || !Array.isArray(obj.students)) return json({ error: 'missing students' }, 400);
      obj.updatedAt = Date.now();
      const previous = await env.GRADEBOOK.get(kvKey);
      if (previous) {
        try { await env.GRADEBOOK.put(kvKey + ':prev', previous); } catch (e) {}
      }
      await env.GRADEBOOK.put(kvKey, JSON.stringify(obj));
      return json({ ok: true, updatedAt: obj.updatedAt, students: obj.students.length });
    }

    return json({ error: 'not found' }, 404);
  }
};
