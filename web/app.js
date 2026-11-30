'use strict';
/* Nur Calendar – web (iPhone / any browser) version.
   Same features and the same Supabase data format as the Android app. */

const BUILD = '__BUILD__';
const SUPA_URL = 'https://iymtwfportqhexgymvsl.supabase.co';
const ANON = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Iml5bXR3ZnBvcnRxaGV4Z3ltdnNsIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU1NTMyMjksImV4cCI6MjExMTEyOTIyOX0.5LOHJ_UJ79Mlz-FXTA7xXLxEDciMFnt_FDNFLyCZ140';

const SYMPTOMS = ['Cramps', 'Headache', 'Bloating', 'Fatigue', 'Backache', 'Nausea', 'Acne', 'Cravings', 'Mood swings', 'Tender breasts'];
const MOODS = ['Happy', 'Calm', 'Sad', 'Anxious', 'Irritable', 'Tired'];
const FLOWS = ['Light', 'Medium', 'Heavy'];
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const MON3 = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const DOW3 = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const DAY = 86400000;

/* ───────────── dates (always 'YYYY-MM-DD' strings) ───────────── */
const pad = (n) => String(n).padStart(2, '0');
const fmtISO = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parse = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d, 12); };
const addDays = (s, n) => { const d = parse(s); d.setDate(d.getDate() + n); return fmtISO(d); };
const diff = (a, b) => Math.round((parse(b) - parse(a)) / DAY);
const todayISO = () => fmtISO(new Date());
const short = (s) => { const d = parse(s); return `${d.getDate()} ${MON3[d.getMonth()]}`; };
const med = (s) => { const d = parse(s); return `${d.getDate()} ${MON3[d.getMonth()]} ${d.getFullYear()}`; };
const withDow = (s) => { const d = parse(s); return `${DOW3[d.getDay()]}, ${d.getDate()} ${MON3[d.getMonth()]}`; };
const longDate = (s) => { const d = parse(s); return `${DOW3[d.getDay()]}, ${d.getDate()} ${MON3[d.getMonth()]} ${d.getFullYear()}`; };
const esc = (t) => String(t == null ? '' : t).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function prettyTime(iso) {
  if (!iso) return 'never';
  const d = new Date(iso);
  if (isNaN(d)) return iso;
  return `${d.getDate()} ${MON3[d.getMonth()]}, ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/* ───────────── state ───────────── */
const KEY = 'nur_calendar';
const defaults = () => ({ period: [], logs: {}, cycle: 28, plen: 5, mon: false, ram: [], snooze: '', code: '', role: '', synced: '' });
function load() {
  try { return Object.assign(defaults(), JSON.parse(localStorage.getItem(KEY)) || {}); } catch (e) { return defaults(); }
}
let S = load();
let SESSION = null;
try { SESSION = JSON.parse(localStorage.getItem('nur_session')); } catch (e) { SESSION = null; }

const now = new Date();
const UI = {
  tab: 0,
  month: { y: now.getFullYear(), m: now.getMonth() },
  dialog: null,
  form: { email: '', password: '', code: '' },
  msg: { account: '', share: '', update: '' },
  busy: false,
  lastBackup: '',
  conflict: null,
  newBuild: null,
  hintDismissed: localStorage.getItem('nur_hint') === '1',
};

function persist() { localStorage.setItem(KEY, JSON.stringify(S)); }
function commit() { persist(); schedulePush(); render(); }
function saveSession(s) {
  SESSION = s;
  if (s) localStorage.setItem('nur_session', JSON.stringify(s)); else localStorage.removeItem('nur_session');
}

/* ───────────── cycle logic ───────────── */
function periodsOf(days) {
  const sorted = [...new Set(days)].sort();
  const out = [];
  let start = null, prev = null;
  for (const d of sorted) {
    if (start === null) start = d;
    else if (diff(prev, d) > 2) { out.push({ start, end: prev, len: diff(start, prev) + 1 }); start = d; }
    prev = d;
  }
  if (start !== null) out.push({ start, end: prev, len: diff(start, prev) + 1 });
  return out;
}
const mean = (a) => a.reduce((x, y) => x + y, 0) / a.length;
function avgCycle(pers, dflt) {
  const gaps = [];
  for (let i = 1; i < pers.length; i++) gaps.push(diff(pers[i - 1].start, pers[i].start));
  const g = gaps.slice(-6).filter((x) => x >= 15 && x <= 60);
  return g.length ? Math.round(mean(g)) : dflt;
}
function avgPeriod(pers, dflt) {
  const l = pers.slice(-6).map((p) => p.len).filter((x) => x >= 1 && x <= 14);
  return l.length ? Math.round(mean(l)) : dflt;
}
function forecast() {
  const today = todayISO();
  const pers = periodsOf(S.period);
  const cycleLen = avgCycle(pers, S.cycle);
  const perLen = avgPeriod(pers, S.plen);
  const last = pers.length ? pers[pers.length - 1] : null;
  const nextStart = last ? addDays(last.start, cycleLen) : null;
  const nextEnd = nextStart ? addDays(nextStart, perLen - 1) : null;
  const predicted = new Set(), fertile = new Set(), ovu = new Set();
  if (last) {
    const starts = pers.map((p) => p.start);
    for (let k = 1; k <= 12; k++) starts.push(addDays(last.start, cycleLen * k));
    starts.forEach((st, i) => {
      if (i >= pers.length) {
        for (let n = 0; n < perLen; n++) { const d = addDays(st, n); if (d >= today) predicted.add(d); }
      }
      if (i >= 1) {
        const ov = addDays(st, -14);
        ovu.add(ov);
        for (let n = -5; n <= 1; n++) fertile.add(addDays(ov, n));
      }
    });
  }
  let pending = null;
  if (S.role !== 'viewer' && pers.length >= 2 && nextStart && today >= nextStart && (!S.snooze || today >= S.snooze)) pending = nextStart;
  return { today, pers, cycleLen, perLen, last, nextStart, nextEnd, predicted, fertile, ovu, pending };
}
function statusText(f) {
  if (!f.last) return ['Welcome 🌸', 'Tap any day on the calendar and mark it as a period day to start tracking. Predictions get better after a few cycles.'];
  const today = f.today;
  const cur = f.pers.find((p) => today >= p.start && today <= p.end);
  const until = f.nextStart ? diff(today, f.nextStart) : 0;
  let head;
  if (cur) head = `Period day ${diff(cur.start, today) + 1}`;
  else if (until > 1) head = `Next period in ${until} days`;
  else if (until === 1) head = 'Next period tomorrow';
  else if (until === 0) head = 'Period expected today';
  else head = `Period is ${-until} days late`;
  const parts = [];
  const cd = diff(f.last.start, today) + 1;
  if (cd >= 1) parts.push(`Cycle day ${cd}`);
  if (cur) {
    const end = cur.end > today ? cur.end : addDays(cur.start, f.perLen - 1);
    if (end >= today) parts.push(`Expected to end ${short(end)}`);
  } else if (f.nextStart && until >= 0) {
    parts.push(`Expected ${short(f.nextStart)} – ${short(f.nextEnd)}`);
  }
  parts.push(`Avg cycle ${f.cycleLen} days`);
  if (f.ovu.has(today)) parts.push('Estimated ovulation day');
  else if (f.fertile.has(today)) parts.push('In fertile window');
  return [head, parts.join(' · ')];
}
const ramadanOwed = (r) => S.period.filter((d) => d >= r.s && d <= r.e).length;
const ramadanPredicted = (f, r) => [...f.predicted].filter((d) => d >= r.s && d <= r.e && !S.period.includes(d)).length;
const logEmpty = (l) => !l || (!l.flow && (!l.sym || !l.sym.length) && !l.mood && !(l.note || '').trim());

/* ───────────── network ───────────── */
async function sb(path, { method = 'GET', body, token, headers = {} } = {}) {
  const r = await fetch(SUPA_URL + path, {
    method,
    headers: Object.assign({ apikey: ANON, Authorization: 'Bearer ' + (token || ANON), 'Content-Type': 'application/json' }, headers),
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return { code: r.status, text: await r.text() };
}
const ok = (r) => r.code >= 200 && r.code < 300;
async function rpc(fn, body) {
  const r = await sb('/rest/v1/rpc/' + fn, { method: 'POST', body });
  if (!ok(r)) throw new Error('HTTP ' + r.code);
  return r.text.trim();
}
function authError(r) {
  try { const o = JSON.parse(r.text); return o.msg || o.error_description || o.message || o.error || 'Error ' + r.code; } catch (e) { return 'Error ' + r.code; }
}
function toSession(o) {
  if (!o.access_token) return null;
  return {
    email: o.user.email, userId: o.user.id, access: o.access_token, refresh: o.refresh_token,
    expiresAt: o.expires_at || Math.floor(Date.now() / 1000) + (o.expires_in || 3600),
  };
}
async function freshSession() {
  if (!SESSION) return null;
  if (Date.now() / 1000 < SESSION.expiresAt - 60) return SESSION;
  try {
    const r = await sb('/auth/v1/token?grant_type=refresh_token', { method: 'POST', body: { refresh_token: SESSION.refresh } });
    if (!ok(r)) { saveSession(null); UI.msg.account = 'Your session expired. Please sign in again.'; render(); return null; }
    const s = toSession(JSON.parse(r.text));
    saveSession(s);
    return s;
  } catch (e) { return SESSION; }
}
const code12 = () => {
  const chars = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  const a = new Uint32Array(12); crypto.getRandomValues(a);
  return [...a].map((x) => chars[x % chars.length]).join('');
};
const normCode = (s) => String(s || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
const prettyCode = (c) => (c.match(/.{1,4}/g) || []).join('-');

function fullPayload() {
  const logs = {};
  for (const [d, l] of Object.entries(S.logs)) if (!logEmpty(l)) logs[d] = l;
  const p = { period: [...S.period].sort(), logs, cycle: S.cycle, plen: S.plen, mon: S.mon, ram: S.ram };
  if (S.role === 'owner') p.scode = S.code;
  return p;
}
const sharePayload = () => ({ period: [...S.period].sort(), cycle: S.cycle, plen: S.plen, ram: S.ram });

let pushTimer = null;
function schedulePush() {
  if (pushTimer) return;
  const share = S.role === 'owner';
  const backup = SESSION && S.role !== 'viewer';
  if (!share && !backup) return;
  pushTimer = setTimeout(async () => { pushTimer = null; await pushShare(); await pushAccount(); }, 2000);
}
async function pushShare() {
  if (S.role !== 'owner' || !S.code) return;
  try { await rpc('put_share', { p_code: S.code, p_data: sharePayload() }); UI.msg.share = 'Shared · up to date'; }
  catch (e) { UI.msg.share = "Couldn't reach the server. It will retry on the next change."; }
  render();
}
async function pushAccount() {
  if (S.role === 'viewer') return;
  const s = await freshSession();
  if (!s) return;
  try {
    const r = await sb('/rest/v1/user_data?on_conflict=user_id', {
      method: 'POST', token: s.access,
      headers: { Prefer: 'resolution=merge-duplicates,return=minimal' },
      body: { data: fullPayload(), updated_at: new Date().toISOString() },
    });
    if (!ok(r)) throw new Error();
    UI.lastBackup = new Date().toISOString();
    UI.msg.account = 'Backup is up to date';
  } catch (e) { UI.msg.account = "Couldn't reach the server. It will retry on the next change."; }
  render();
}
async function pullAccount(s) {
  const r = await sb('/rest/v1/user_data?select=data,updated_at&limit=1', { token: s.access });
  if (!ok(r)) throw new Error('HTTP ' + r.code);
  const arr = JSON.parse(r.text);
  return arr.length ? { data: arr[0].data, updatedAt: arr[0].updated_at } : null;
}
function applyFull(d) {
  const scode = d.scode || '';
  S = Object.assign(defaults(), {
    period: d.period || [], logs: d.logs || {}, cycle: d.cycle || 28, plen: d.plen || 5, mon: !!d.mon,
    ram: d.ram || [], code: scode, role: scode ? 'owner' : '',
  });
  commit();
}

/* ── account actions ── */
async function authenticate(create) {
  const email = (UI.form.email || '').trim(), password = UI.form.password || '';
  if (!email.includes('@') || email.length < 5) { UI.msg.account = 'Please enter a valid email address.'; return render(); }
  if (password.length < 6) { UI.msg.account = 'The password must be at least 6 characters.'; return render(); }
  UI.busy = true; UI.msg.account = create ? 'Creating account…' : 'Signing in…'; render();
  try {
    const r = await sb(create ? '/auth/v1/signup' : '/auth/v1/token?grant_type=password', { method: 'POST', body: { email, password } });
    if (!ok(r)) throw new Error(authError(r));
    const s = toSession(JSON.parse(r.text));
    if (!s) UI.msg.account = 'Account created. Please confirm your email address, then sign in.';
    else { saveSession(s); UI.form.password = ''; await afterSignIn(s); }
  } catch (e) {
    UI.msg.account = e instanceof TypeError ? "Couldn't connect. Check the internet and try again." : (e.message || "Couldn't sign in.");
  }
  UI.busy = false; render();
}
async function afterSignIn(s) {
  try {
    const remote = await pullAccount(s);
    const localEmpty = !S.period.length && !Object.keys(S.logs).length && !S.ram.length;
    if (!remote) { await pushAccount(); UI.msg.account = 'Signed in. Your data is now backed up.'; }
    else if (localEmpty) { applyFull(remote.data); UI.lastBackup = remote.updatedAt; UI.msg.account = 'Welcome back! Your data has been restored.'; }
    else { UI.conflict = remote; UI.msg.account = 'A backup was found for this account.'; }
  } catch (e) { UI.msg.account = "Signed in, but couldn't reach the backup. Please try again later."; }
}
function resolveConflict(restore) {
  const r = UI.conflict; UI.conflict = null;
  if (!r) return;
  if (restore) { applyFull(r.data); UI.lastBackup = r.updatedAt; UI.msg.account = 'Restored from your online backup.'; }
  else { UI.msg.account = 'Keeping the data on this phone.'; pushAccount(); }
  render();
}
async function deleteBackup() {
  UI.msg.account = 'Deleting…'; render();
  const s = await freshSession();
  if (!s) { UI.msg.account = 'Please sign in again first.'; return render(); }
  try {
    const r = await sb('/rest/v1/user_data?user_id=eq.' + s.userId, { method: 'DELETE', token: s.access });
    if (!ok(r)) throw new Error();
    UI.lastBackup = ''; UI.msg.account = 'Your online backup was deleted. A new backup is made when you next change something.';
  } catch (e) { UI.msg.account = "Couldn't delete the backup. Please try again."; }
  render();
}

/* ── share with partner ── */
async function startSharing() {
  S.code = code12(); S.role = 'owner'; persist(); UI.msg.share = 'Uploading…'; render();
  await pushShare();
}
async function joinViewer() {
  const code = normCode(UI.dialog && UI.dialog.code);
  if (code.length !== 12) { UI.msg.share = 'The share code has 12 characters.'; UI.dialog = null; return render(); }
  UI.dialog = null; UI.msg.share = 'Connecting…'; render();
  try {
    const txt = await rpc('get_share', { p_code: code });
    if (!txt || txt === 'null') { UI.msg.share = 'Code not found. Please check it and try again.'; return render(); }
    const o = JSON.parse(txt);
    S = Object.assign(defaults(), { mon: S.mon, code, role: 'viewer', synced: o.updated_at || '',
      period: o.data.period || [], cycle: o.data.cycle || 28, plen: o.data.plen || 5, ram: o.data.ram || [] });
    persist(); UI.msg.share = 'Connected';
  } catch (e) { UI.msg.share = "Couldn't connect. Check the internet and try again."; }
  render();
}
async function refreshSync() {
  if (!S.code) return;
  if (S.role === 'owner') return pushShare();
  if (S.role !== 'viewer') return;
  try {
    const txt = await rpc('get_share', { p_code: S.code });
    if (!txt || txt === 'null') { UI.msg.share = 'Share code not found.'; return render(); }
    const o = JSON.parse(txt);
    Object.assign(S, { period: o.data.period || [], cycle: o.data.cycle || 28, plen: o.data.plen || 5, ram: o.data.ram || [], synced: o.updated_at || '' });
    persist(); UI.msg.share = 'Up to date';
  } catch (e) { UI.msg.share = "Couldn't connect. Check the internet and try again."; }
  render();
}
async function stopSharing() {
  if (S.role === 'owner' && S.code) { try { await rpc('delete_share', { p_code: S.code }); } catch (e) { /* best effort */ } }
  S = S.role === 'viewer' ? Object.assign(defaults(), { mon: S.mon }) : Object.assign(S, { code: '', role: '', synced: '' });
  persist(); UI.msg.share = ''; schedulePush(); render();
}

/* ── app updates ── */
async function checkUpdate(silent) {
  if (!silent) { UI.msg.update = 'Checking…'; render(); }
  try {
    const r = await fetch('version.json?t=' + Date.now(), { cache: 'no-store' });
    const v = await r.json();
    if (Number(v.build) > Number(BUILD)) { UI.newBuild = v.build; if (!silent) UI.msg.update = 'A new version is available.'; }
    else { UI.newBuild = null; if (!silent) UI.msg.update = "You're up to date."; }
  } catch (e) { if (!silent) UI.msg.update = "Couldn't check for updates. Please check your internet connection."; }
  render();
}
async function applyUpdate() {
  try {
    const regs = await navigator.serviceWorker.getRegistrations();
    await Promise.all(regs.map((r) => r.unregister()));
    const keys = await caches.keys();
    await Promise.all(keys.map((k) => caches.delete(k)));
  } catch (e) { /* ignore */ }
  location.reload();
}

/* ───────────── views ───────────── */
const isIOS = /iphone|ipad|ipod/i.test(navigator.userAgent);
const standalone = window.navigator.standalone === true || matchMedia('(display-mode: standalone)').matches;

function calendarView(f) {
  const viewer = S.role === 'viewer';
  const [head, detail] = statusText(f);
  const { y, m } = UI.month;
  const first = new Date(y, m, 1, 12);
  const dim = new Date(y, m + 1, 0).getDate();
  const offset = S.mon ? (first.getDay() + 6) % 7 : first.getDay();
  const labels = S.mon ? ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'] : DOW3;
  const pset = new Set(S.period);
  let cells = '';
  for (let i = 0; i < offset; i++) cells += '<div class="cell empty"></div>';
  for (let d = 1; d <= dim; d++) {
    const iso = `${y}-${pad(m + 1)}-${pad(d)}`;
    const ram = S.ram.some((r) => iso >= r.s && iso <= r.e);
    const cls = pset.has(iso) ? 'period' : f.predicted.has(iso) ? 'pred' : f.ovu.has(iso) ? 'ovu' : f.fertile.has(iso) ? 'fert' : ram ? 'ram' : '';
    const l = S.logs[iso];
    const dot = l && ((l.sym && l.sym.length) || l.mood || (l.note || '').trim());
    cells += `<button class="cell ${cls}${iso === f.today ? ' today' : ''}" data-act="day" data-d="${iso}">${d}${dot ? '<i></i>' : ''}</button>`;
  }
  const curMonth = y === now.getFullYear() && m === now.getMonth();
  const todayLogged = pset.has(f.today);
  let top = '';
  if (UI.newBuild) top += `<div class="card teal row"><span class="grow">A new version is available.</span><button class="btn txt" data-act="applyUpdate">Update</button></div>`;
  if (isIOS && !standalone && !UI.hintDismissed) {
    top += `<div class="card teal"><b>Install on your iPhone</b><div class="small" style="color:var(--ink);margin:4px 0 8px">Tap the Share button in Safari, then “Add to Home Screen”. The app then opens full screen like a normal app.</div><button class="btn out" data-act="hint">Got it</button></div>`;
  }
  if (viewer) {
    top += `<div class="card row"><span class="grow small" style="color:var(--text)">👀 Viewing the shared calendar (view only)<br>Last updated: ${esc(prettyTime(S.synced))}</span><button class="btn txt" data-act="shareSync">Refresh</button></div>`;
  } else if (f.pending) {
    top += `<div class="card warn"><b>Was the prediction right?</b><p style="margin:6px 0 10px">Your period was predicted to start on ${esc(withDow(f.pending))} and last about ${f.perLen} days (until ${esc(withDow(addDays(f.pending, f.perLen - 1)))}).</p>
      <div class="col2"><button class="btn" data-act="confirmYes">Yes, correct</button><button class="btn out" data-act="confirmDifferent">Different date</button></div>
      <button class="btn txt" data-act="confirmLater">Not yet – ask me tomorrow</button></div>`;
  }
  return `<h1>Nur Calendar</h1><div class="stack">${top}
    <div class="card hl"><div class="big">${esc(head)}</div><div style="margin-top:4px">${esc(detail)}</div></div></div>
    <div class="mhead"><button data-act="prev">‹</button><span class="t">${MONTHS[m]} ${y}</span><button data-act="next">›</button></div>
    ${curMonth ? '' : '<div style="text-align:center"><button class="btn txt" data-act="thisMonth">Back to today</button></div>'}
    <div class="wd">${labels.map((l) => `<span>${l}</span>`).join('')}</div>
    <div class="grid">${cells}</div>
    <div class="legend"><span><b style="background:var(--rose)"></b>Period</span><span><b style="background:var(--rose-l)"></b>Predicted</span><span><b style="background:var(--teal-l)"></b>Fertile</span><span><b style="background:var(--teal)"></b>Ovulation</span><span><b style="background:var(--gold)"></b>Ramadan</span></div>
    ${viewer ? '' : `<button class="btn full" style="margin-top:16px" data-act="periodToday">${todayLogged ? 'Unmark today as period day' : '🩸  Period today'}</button>`}
    <p class="small" style="margin-top:12px">Predictions are estimates based on your logged cycles. They are not medical advice and cannot be used as contraception.</p>`;
}

function ramadanView(f) {
  const viewer = S.role === 'viewer';
  const owed = S.ram.reduce((a, r) => a + ramadanOwed(r), 0);
  const done = S.ram.reduce((a, r) => a + (r.m || 0), 0);
  const remaining = Math.max(0, owed - done);
  const cards = [...S.ram].map((r, i) => ({ r, i })).sort((a, b) => (a.r.s < b.r.s ? 1 : -1)).map(({ r, i }) => {
    const o = ramadanOwed(r), p = ramadanPredicted(f, r);
    return `<div class="card"><b>Ramadan ${r.s.slice(0, 4)}</b><div class="small">${med(r.s)} – ${med(r.e)}</div>
      <p style="margin:8px 0">Period days in Ramadan: ${o}${p > 0 ? `  (+${p} predicted)` : ''}</p>
      ${viewer ? `<div>Fasts made up: ${r.m || 0}</div>` : `<div class="row"><span class="grow">Fasts made up</span><div class="step"><button data-act="ramStep" data-i="${i}" data-n="-1">−</button><b>${r.m || 0}</b><button data-act="ramStep" data-i="${i}" data-n="1">+</button></div></div>
      <button class="btn txt" data-act="ramRemove" data-i="${i}">Remove</button>`}</div>`;
  }).join('');
  return `<h1>Ramadan</h1><div class="stack">
    <div class="card gold"><div>Fasts to make up</div><div class="num">${remaining}</div><div class="small" style="color:var(--ink)">Period days in Ramadan: ${owed} · made up: ${done}</div></div>
    ${S.ram.length ? '' : `<p>${viewer ? 'No Ramadan dates have been added yet.' : 'Add the dates of Ramadan. The app counts the period days that fall inside it, so you know how many fasts to make up.'}</p>`}
    ${cards}
    ${viewer ? '' : '<button class="btn full" data-act="ramAdd">🌙  Add Ramadan dates</button>'}</div>`;
}

function historyView(f) {
  const list = [...f.pers].reverse();
  const items = list.map((p, i) => {
    const cycle = i > 0 ? `Cycle: ${diff(p.start, list[i - 1].start)} days` : 'Current cycle';
    return `<div class="card"><b>${med(p.start)}</b><div class="small" style="color:var(--text)">Period: ${p.len} days · ${cycle}</div></div>`;
  }).join('');
  return `<h1>History</h1><div class="stack">
    <div class="card hl stat"><div><b>${f.cycleLen}</b><small>Avg cycle (days)</small></div><div><b>${f.perLen}</b><small>Avg period (days)</small></div><div><b>${list.length}</b><small>Periods logged</small></div></div>
    ${list.length ? items : '<p>No periods logged yet. Go to the calendar and tap a day to start.</p>'}</div>`;
}

function stepper(label, value, act) {
  return `<div class="row"><span class="grow">${label}</span><div class="step"><button data-act="${act}" data-n="-1">−</button><b>${value}</b><button data-act="${act}" data-n="1">+</button></div></div>`;
}

function accountCard() {
  const msg = UI.msg.account ? `<div class="small" style="color:var(--text);font-size:13px">${esc(UI.msg.account)}</div>` : '';
  if (SESSION) {
    return `<div class="card stack"><h2>Account &amp; backup</h2><div class="small">Signed in as</div><b>${esc(SESSION.email)}</b>
      <div class="small">Your data is backed up online automatically after every change, including symptoms, moods and notes. On a new phone, just sign in and everything comes back.</div>
      ${UI.lastBackup ? `<div>Last backup: ${esc(prettyTime(UI.lastBackup))}</div>` : ''}
      <div class="row"><button class="btn out" data-act="backupNow">Back up now</button><button class="btn out" data-act="signOut">Sign out</button></div>
      <button class="btn txt" data-act="delBackup">Delete my online backup</button>${msg}</div>`;
  }
  return `<div class="card stack"><h2>Account &amp; backup</h2>
    <div>Sign in to back up your data online. If you change phones, sign in again and everything comes back.</div>
    <input type="email" placeholder="Email" autocomplete="email" data-bind="form.email" value="${esc(UI.form.email)}">
    <input type="password" placeholder="Password (at least 6 characters)" autocomplete="current-password" data-bind="form.password" value="${esc(UI.form.password)}">
    <div class="col2"><button class="btn" data-act="signIn" ${UI.busy ? 'disabled' : ''}>Sign in</button><button class="btn out" data-act="createAcc" ${UI.busy ? 'disabled' : ''}>Create account</button></div>${msg}</div>`;
}

function shareCard() {
  const msg = UI.msg.share ? `<div class="small" style="color:var(--text);font-size:13px">${esc(UI.msg.share)}</div>` : '';
  let body;
  if (S.role === 'owner') {
    body = `<div class="small">Share code</div><div class="code">${esc(prettyCode(S.code))}</div>
      <div class="small">On your partner's phone, open Settings &gt; Share with partner &gt; View partner's calendar and enter this code. They will only see period dates, predictions and Ramadan make-up days. Symptoms, moods and notes stay private.</div>
      <div class="row"><button class="btn out" data-act="copyCode">Copy code</button><button class="btn out" data-act="shareSync">Sync now</button></div>
      <button class="btn txt" data-act="shareStop">Stop sharing</button>`;
  } else if (S.role === 'viewer') {
    body = `<b>Viewing a shared calendar</b><div>Last updated: ${esc(prettyTime(S.synced))}</div><div class="small">This phone refreshes automatically while the app is open.</div>
      <div class="row"><button class="btn out" data-act="shareSync">Refresh now</button><button class="btn txt" data-act="shareStop">Stop viewing</button></div>`;
  } else {
    body = `<div>Let your partner see when your next period is expected, and when it should end.</div>
      <button class="btn full" data-act="shareStart">Share my calendar</button>
      <button class="btn out full" data-act="shareJoinOpen">View partner's calendar</button>`;
  }
  return `<div class="card stack"><h2>Share with partner</h2>${body}${msg}</div>`;
}

function settingsView() {
  const viewer = S.role === 'viewer';
  return `<h1>Settings</h1><div class="stack">
    ${viewer ? '' : `<div class="card stack"><h2>Cycle</h2>${stepper('Cycle length (days)', S.cycle, 'cycle')}${stepper('Period length (days)', S.plen, 'plen')}
      <div class="small">These are used until you have logged a few periods. After that, predictions use your own averages.</div></div>`}
    <div class="card"><div class="row"><span class="grow">Week starts on Monday</span><label class="sw"><input type="checkbox" data-act="monToggle" ${S.mon ? 'checked' : ''}><span></span></label></div></div>
    ${viewer ? '' : accountCard()}
    ${shareCard()}
    <div class="card stack"><h2>App update</h2><div>Version 1.0.${esc(BUILD)}</div>
      ${UI.newBuild ? '<b style="color:var(--teal)">New version available</b>' : ''}
      ${UI.msg.update ? `<div class="small" style="color:var(--text);font-size:13px">${esc(UI.msg.update)}</div>` : ''}
      <div class="row"><button class="btn out" data-act="checkUpdate">Check for updates</button>${UI.newBuild ? '<button class="btn" data-act="applyUpdate">Update now</button>' : ''}</div></div>
    <div class="card stack"><h2>About</h2><b>Nur Calendar 💗</b>
      <div class="small">Your data stays on this phone unless you sign in to back it up or share it. Predictions are estimates and not a substitute for medical advice.</div></div></div>`;
}

function modalView() {
  const d = UI.dialog;
  if (UI.conflict) {
    return `<div class="overlay"><div class="dlg"><h3>Backup found</h3><p>This account already has a backup from ${esc(prettyTime(UI.conflict.updatedAt))}, and this phone also has its own data. Which one do you want to keep?</p>
      <div class="actions" style="flex-direction:column;align-items:stretch"><button class="btn" data-act="conflictUse">Use the online backup</button><button class="btn out" data-act="conflictKeep">Keep this phone's data</button></div></div></div>`;
  }
  if (!d) return '';
  if (d.type === 'day') {
    const inRam = S.ram.some((r) => d.date >= r.s && d.date <= r.e);
    return `<div class="overlay"><div class="dlg"><h3>${esc(longDate(d.date))}</h3>
      <div class="row"><b class="grow">Period day</b><label class="sw"><input type="checkbox" data-act="dayPeriod" ${d.period ? 'checked' : ''}><span></span></label></div>
      ${d.period && inRam ? '<p class="small" style="color:var(--text)">🌙 This day is in Ramadan, so it counts as a fast to make up.</p>' : ''}
      ${d.period ? `<b style="display:block;margin-top:12px">Flow</b><div class="chips three">${FLOWS.map((l, i) => `<button class="chip${d.flow === i + 1 ? ' on' : ''}" data-act="chipFlow" data-v="${i + 1}">${l}</button>`).join('')}</div>` : ''}
      <b style="display:block;margin-top:12px">Symptoms</b><div class="chips">${SYMPTOMS.map((s) => `<button class="chip${d.sym.includes(s) ? ' on' : ''}" data-act="chipSym" data-v="${s}">${s}</button>`).join('')}</div>
      <b style="display:block;margin-top:12px">Mood</b><div class="chips">${MOODS.map((s) => `<button class="chip${d.mood === s ? ' on' : ''}" data-act="chipMood" data-v="${s}">${s}</button>`).join('')}</div>
      <label class="f">Note</label><textarea data-bind="dialog.note">${esc(d.note)}</textarea>
      <div class="actions"><button class="btn txt" data-act="dlgCancel">Cancel</button><button class="btn txt" data-act="daySave">Save</button></div></div></div>`;
  }
  if (d.type === 'actual') {
    return `<div class="overlay"><div class="dlg"><h3>When did your period start?</h3>
      <label class="f">Start date</label><input type="date" data-bind="dialog.start" value="${esc(d.start)}">
      <div class="row" style="margin-top:12px"><span class="grow">Number of days</span><div class="step"><button data-act="actualLen" data-n="-1">−</button><b>${d.len}</b><button data-act="actualLen" data-n="1">+</button></div></div>
      <p class="small">You can still tap single days on the calendar to adjust them later.</p>
      <div class="actions"><button class="btn txt" data-act="dlgCancel">Cancel</button><button class="btn txt" data-act="actualSave">Save</button></div></div></div>`;
  }
  if (d.type === 'ramadan') {
    const bad = d.e < d.s;
    return `<div class="overlay"><div class="dlg"><h3>Ramadan dates</h3>
      <label class="f">First day</label><input type="date" data-bind="dialog.s" value="${esc(d.s)}">
      <label class="f">Last day</label><input type="date" data-bind="dialog.e" value="${esc(d.e)}">
      ${bad ? '<p class="err">The last day must be after the first day.</p>' : ''}
      <div class="actions"><button class="btn txt" data-act="dlgCancel">Cancel</button><button class="btn txt" data-act="ramSave" ${bad ? 'disabled' : ''}>Save</button></div></div></div>`;
  }
  if (d.type === 'join') {
    return `<div class="overlay"><div class="dlg"><h3>Enter share code</h3>
      <input type="text" placeholder="12-character code" autocapitalize="characters" autocomplete="off" data-bind="dialog.code" value="${esc(d.code)}">
      <div class="actions"><button class="btn txt" data-act="dlgCancel">Cancel</button><button class="btn txt" data-act="shareJoin">Connect</button></div></div></div>`;
  }
  return '';
}

function render() {
  const f = forecast();
  const y = window.scrollY;
  const views = [calendarView, ramadanView, historyView, settingsView];
  document.getElementById('screen').innerHTML = views[UI.tab](f);
  document.getElementById('nav').innerHTML = [['📅', 'Calendar'], ['🌙', 'Ramadan'], ['📈', 'History'], ['⚙️', 'Settings']]
    .map(([ic, l], i) => `<button class="${UI.tab === i ? 'on' : ''}" data-act="tab" data-i="${i}"><span class="ic">${ic}</span>${l}</button>`).join('');
  renderModal();
  window.scrollTo(0, y);
}
function renderModal() { document.getElementById('modal').innerHTML = modalView(); }

/* ───────────── events ───────────── */
function setPath(path, val) {
  const [a, b] = path.split('.');
  (a === 'dialog' ? UI.dialog : UI[a])[b] = val;
}
document.addEventListener('input', (e) => {
  const p = e.target.dataset && e.target.dataset.bind;
  if (p) setPath(p, e.target.value);
});
document.addEventListener('change', (e) => {
  const t = e.target, p = t.dataset && t.dataset.bind;
  if (p) {
    setPath(p, t.value);
    if (UI.dialog && UI.dialog.type === 'ramadan') {
      if (p === 'dialog.s' && UI.dialog.e < UI.dialog.s) UI.dialog.e = addDays(UI.dialog.s, 29);
      renderModal();
    }
  }
  if (t.dataset && t.dataset.act === 'dayPeriod') { UI.dialog.period = t.checked; if (!t.checked) UI.dialog.flow = 0; renderModal(); }
  if (t.dataset && t.dataset.act === 'monToggle') { S.mon = t.checked; commit(); }
});
const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

document.addEventListener('click', async (e) => {
  const el = e.target.closest('[data-act]');
  if (!el || el.tagName === 'INPUT') {
    if (e.target.classList && e.target.classList.contains('overlay') && UI.dialog && !UI.conflict) { UI.dialog = null; renderModal(); }
    return;
  }
  const a = el.dataset.act, v = el.dataset.v, i = Number(el.dataset.i), n = Number(el.dataset.n);
  const today = todayISO();
  switch (a) {
    case 'tab': UI.tab = i; render(); window.scrollTo(0, 0); break;
    case 'prev': UI.month.m--; if (UI.month.m < 0) { UI.month.m = 11; UI.month.y--; } render(); break;
    case 'next': UI.month.m++; if (UI.month.m > 11) { UI.month.m = 0; UI.month.y++; } render(); break;
    case 'thisMonth': UI.month = { y: now.getFullYear(), m: now.getMonth() }; render(); break;
    case 'hint': UI.hintDismissed = true; localStorage.setItem('nur_hint', '1'); render(); break;
    case 'day': {
      if (S.role === 'viewer') break;
      const l = S.logs[el.dataset.d] || {};
      UI.dialog = { type: 'day', date: el.dataset.d, period: S.period.includes(el.dataset.d), flow: l.flow || 0, sym: [...(l.sym || [])], mood: l.mood || '', note: l.note || '' };
      renderModal(); break;
    }
    case 'chipFlow': UI.dialog.flow = UI.dialog.flow === Number(v) ? 0 : Number(v); renderModal(); break;
    case 'chipSym': UI.dialog.sym = UI.dialog.sym.includes(v) ? UI.dialog.sym.filter((x) => x !== v) : [...UI.dialog.sym, v]; renderModal(); break;
    case 'chipMood': UI.dialog.mood = UI.dialog.mood === v ? '' : v; renderModal(); break;
    case 'dlgCancel': UI.dialog = null; renderModal(); break;
    case 'daySave': {
      const d = UI.dialog;
      S.period = d.period ? [...new Set([...S.period, d.date])] : S.period.filter((x) => x !== d.date);
      const log = { flow: d.period ? d.flow : 0, sym: d.sym, mood: d.mood, note: (d.note || '').trim() };
      if (logEmpty(log)) delete S.logs[d.date]; else S.logs[d.date] = log;
      UI.dialog = null; commit(); break;
    }
    case 'periodToday':
      S.period = S.period.includes(today) ? S.period.filter((x) => x !== today) : [...S.period, today]; commit(); break;
    case 'confirmYes': {
      const f = forecast();
      const add = []; for (let k = 0; k < f.perLen; k++) add.push(addDays(f.pending, k));
      S.period = [...new Set([...S.period, ...add])]; S.snooze = ''; commit(); break;
    }
    case 'confirmLater': S.snooze = addDays(today, 1); commit(); break;
    case 'confirmDifferent': UI.dialog = { type: 'actual', start: today, len: forecast().perLen }; renderModal(); break;
    case 'actualLen': UI.dialog.len = clamp(UI.dialog.len + n, 1, 10); renderModal(); break;
    case 'actualSave': {
      const d = UI.dialog; if (!d.start) break;
      const add = []; for (let k = 0; k < d.len; k++) add.push(addDays(d.start, k));
      S.period = [...new Set([...S.period, ...add])]; S.snooze = ''; UI.dialog = null; commit(); break;
    }
    case 'ramAdd': UI.dialog = { type: 'ramadan', s: today, e: addDays(today, 29) }; renderModal(); break;
    case 'ramSave': { const d = UI.dialog; S.ram = [...S.ram, { s: d.s, e: d.e, m: 0 }].sort((x, y) => (x.s < y.s ? -1 : 1)); UI.dialog = null; commit(); break; }
    case 'ramRemove': S.ram.splice(i, 1); commit(); break;
    case 'ramStep': { const r = S.ram[i]; r.m = clamp((r.m || 0) + n, 0, ramadanOwed(r)); commit(); break; }
    case 'cycle': S.cycle = clamp(S.cycle + n, 20, 45); commit(); break;
    case 'plen': S.plen = clamp(S.plen + n, 2, 10); commit(); break;
    case 'signIn': authenticate(false); break;
    case 'createAcc': authenticate(true); break;
    case 'signOut': saveSession(null); UI.conflict = null; UI.lastBackup = ''; UI.msg.account = ''; render(); break;
    case 'backupNow': UI.msg.account = 'Backing up…'; render(); pushAccount(); break;
    case 'delBackup': deleteBackup(); break;
    case 'conflictUse': resolveConflict(true); break;
    case 'conflictKeep': resolveConflict(false); break;
    case 'shareStart': startSharing(); break;
    case 'shareJoinOpen': UI.dialog = { type: 'join', code: '' }; renderModal(); break;
    case 'shareJoin': joinViewer(); break;
    case 'shareSync': UI.msg.share = 'Syncing…'; render(); refreshSync(); break;
    case 'shareStop': stopSharing(); break;
    case 'copyCode':
      try { await navigator.clipboard.writeText(prettyCode(S.code)); UI.msg.share = 'Code copied'; } catch (err) { UI.msg.share = 'Copy failed. Please write the code down.'; }
      render(); break;
    case 'checkUpdate': checkUpdate(false); break;
    case 'applyUpdate': applyUpdate(); break;
  }
});

/* ───────────── start ───────────── */
render();
checkUpdate(true);
refreshSync();
if (SESSION && S.role !== 'viewer') pushAccount();
setInterval(() => { if (S.role === 'viewer' && document.visibilityState === 'visible') refreshSync(); }, 60000);
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') { checkUpdate(true); if (S.role === 'viewer') refreshSync(); } });
if ('serviceWorker' in navigator && location.protocol.startsWith('http')) navigator.serviceWorker.register('sw.js').catch(() => {});
