/* Shared live-data helpers for the VIORA pages. Calls go to same-origin /api/* (Vercel proxies them to the backend). */
(function () {
  const KEY = 'viora-session';
  const session = () => { try { return JSON.parse(sessionStorage.getItem(KEY) || 'null'); } catch { return null; } };

  function logout() {
    sessionStorage.removeItem(KEY);
    location.replace('/stitch/viora_login.html');
  }

  async function api(path, { method = 'GET', body } = {}) {
    const s = session();
    if (!s || !s.access_token) { logout(); throw new Error('Not signed in'); }
    const headers = { Accept: 'application/json', Authorization: 'Bearer ' + s.access_token };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    let res;
    try {
      res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    } catch {
      throw Object.assign(new Error('Cannot reach the server'), { status: 0 });
    }
    const data = await res.json().catch(() => null);
    if (res.status === 401) { logout(); throw Object.assign(new Error('Session expired'), { status: 401 }); }
    if (!res.ok) throw Object.assign(new Error((data && data.error) || 'Request failed (HTTP ' + res.status + ')'), { status: res.status });
    return data;
  }

  const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  const hm = (iso) => {
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? '--:--' : d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', hour12: false });
  };

  function duration(seconds) {
    if (seconds == null || !Number.isFinite(Number(seconds))) return 'Unknown';
    const s = Number(seconds);
    if (s <= 0) return 'Overdue';
    return Math.floor(s / 3600) + 'h ' + String(Math.floor((s % 3600) / 60)).padStart(2, '0') + 'm';
  }

  window.VIORA = { session, logout, api, esc, hm, duration };
})();
