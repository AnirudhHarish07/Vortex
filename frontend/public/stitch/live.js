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

  /* Header chips shared by every page: connection state, last-synced time and the signed-in role. */
  const header = {
    _conn: null, _sync: null,
    init() {
      const h = document.querySelector('header');
      if (!h) return;
      const leaves = [...h.querySelectorAll('span')].filter((el) => !el.querySelector('span') || el.children.length === 0);
      for (const el of leaves) {
        const t = el.textContent.trim();
        if (/^Online via|^Connecting|^Offline via/.test(t)) this._conn = el;
        else if (/^Last synced|^Syncing/.test(t)) this._sync = el;
        else if (/Responder|Admin|Hari R\./.test(t) && el.previousElementSibling) {
          const s = session() || {};
          const role = ({ super_admin: 'Super Admin', admin: 'Admin', responder: 'Responder', family: 'Household' })[s.role] || s.role || 'User';
          el.textContent = s.role === 'family' && s.box_id ? s.box_id + ' · Household' : role;
          el.previousElementSibling.textContent = role.slice(0, 2).toUpperCase();
        }
      }
      if (this._conn) this._conn.textContent = 'Connecting…';
      if (this._sync) this._sync.textContent = 'Syncing…';
    },
    ok() {
      if (this._conn) { this._conn.textContent = 'Online'; this._conn.parentElement.style.color = '#2ECC8F'; }
      if (this._sync) this._sync.textContent = 'Last synced ' + hm(new Date().toISOString());
    },
    fail(message) {
      if (this._conn) { this._conn.textContent = 'Cannot reach server'; this._conn.parentElement.style.color = '#FFB020'; }
      if (this._sync) this._sync.textContent = message || 'Sync failed';
    }
  };

  /** The open (not closed / withdrawn / cancelled) alerts of a ranked feed, one per box (the newest
   *  one from that box), kept in the feed's rank order. */
  function openByBox(feed) {
    const open = feed.filter((a) => !a.withdrawn && a.event !== 'CANCEL' && a.status !== 'Closed');
    const when = (a) => Date.parse(a.received_at) || Date.parse(a.pressed_at) || 0;
    const newest = new Map();
    for (const a of open) {
      const cur = newest.get(a.box_id);
      if (!cur || when(a) > when(cur) || (when(a) === when(cur) && Number(a.id) > Number(cur.id))) newest.set(a.box_id, a);
    }
    return open.filter((a) => newest.get(a.box_id) === a);
  }

  /** NOW / SOON / COUNTDOWN / URGENT / CLOSED label for a ranked alert. */
  function urgencyOf(item) {
    const level = Array.isArray(item.rank) ? item.rank[0] : 2;
    if (level >= 8) return 'closed';
    if (/^urgent/i.test(item.priority_reason || '')) return 'urgent';
    return level === 0 ? 'now' : level === 1 ? 'soon' : 'countdown';
  }

  const NEED = {
    VENTILATOR: ['Ventilator', 'pulmonology'], OXYGEN: ['Oxygen', 'air'], DIALYSIS: ['Dialysis', 'water_drop'],
    WHEELCHAIR: ['Wheelchair', 'accessible'], EVACUATE: ['Evacuate', 'directions_run'], POWER_OFF: ['Power Off', 'power_off'],
    POWER_ON: ['Power On', 'power'], CHECKIN: ['Check-in', 'check_circle'], CANCEL: ['Cancelled', 'cancel']
  };
  const ROUTES = { wifi: 'Wi-Fi', lora: 'LoRa', mesh: 'Mesh', cellular: 'Cellular' };

  window.VIORA = { session, logout, api, esc, hm, duration, header, openByBox, urgencyOf, NEED, ROUTES };
})();
