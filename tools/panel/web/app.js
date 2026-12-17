/* PWP · Пульт управления — клиент панели (без библиотек). Сервер: tools/panel/pwp_panel.py. */
"use strict";

const TOKEN = document.querySelector('meta[name="pwp-token"]').content;
const MAX_LINES = 2500; // строк в одной консоли: старые выбрасываются, память не растёт
const LS = {
  get(k, d) { try { const v = localStorage.getItem("pwp." + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem("pwp." + k, JSON.stringify(v)); } catch { /* приватный режим */ } },
};

// ------------------------------------------------------------------ иконки
const ICONS = {
  overview: '<rect x="3" y="3" width="7" height="9" rx="1.5"/><rect x="14" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="12" width="7" height="9" rx="1.5"/><rect x="3" y="16" width="7" height="5" rx="1.5"/>',
  terminal: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 9l3 3-3 3M13 15h4"/>',
  globe: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.7 3.8 5.7 3.8 9s-1.3 6.3-3.8 9c-2.5-2.7-3.8-5.7-3.8-9S9.5 5.7 12 3z"/>',
  db: '<ellipse cx="12" cy="5.5" rx="7.5" ry="2.8"/><path d="M4.5 5.5v6.5c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8V5.5M4.5 12v6.5c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8V12"/>',
  sliders: '<path d="M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M20 18h0"/><circle cx="16" cy="6" r="2"/><circle cx="10" cy="12" r="2"/><circle cx="18" cy="18" r="2"/>',
  hammer: '<path d="M14.5 6.5l3 3M3 21l9-9M12.5 4.5l7 7-2 2-7-7z"/><path d="M12.5 4.5L15 2l7 7-2.5 2.5"/>',
  play: '<path d="M7 4.5v15l12-7.5z"/>',
  stop: '<rect x="6" y="6" width="12" height="12" rx="1.5"/>',
  restart: '<path d="M20 11a8 8 0 10-2.3 5.7M20 4v7h-7"/>',
  kill: '<circle cx="12" cy="12" r="9"/><path d="M15 9l-6 6M9 9l6 6"/>',
  folder: '<path d="M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2z"/>',
  file: '<path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8z"/><path d="M14 3v5h5"/>',
  power: '<path d="M12 3v9M6.3 6.3a8 8 0 1011.4 0"/>',
  rocket: '<path d="M5 15c-1.5 1.5-2 5-2 5s3.5-.5 5-2M9 15l-3-3c1-4 4-9 12-9 0 8-5 11-9 12z"/><circle cx="14.5" cy="9.5" r="1.5"/>',
  upload: '<path d="M12 16V4M7 9l5-5 5 5M4 17v2a2 2 0 002 2h12a2 2 0 002-2v-2"/>',
  check: '<path d="M4 12.5l5 5L20 6.5"/>',
  wand: '<path d="M4 20L16 8M14 4l1 2 2 1-2 1-1 2-1-2-2-1 2-1zM19 11l.7 1.3L21 13l-1.3.7L19 15l-.7-1.3L17 13l1.3-.7z"/>',
  layers: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>',
  doctor: '<path d="M6 3v6a5 5 0 0010 0V3M11 14v2a4 4 0 008 0v-2"/><circle cx="19" cy="12" r="2"/>',
  save: '<path d="M5 3h11l3 3v13a2 2 0 01-2 2H5a2 2 0 01-2-2V5a2 2 0 012-2z"/><path d="M7 3v5h8V3M7 21v-7h10v7"/>',
  restoreI: '<path d="M4 4v6h6"/><path d="M4.5 15a8 8 0 101.9-8.4L4 10"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  bot: '<rect x="4" y="8" width="16" height="11" rx="3"/><path d="M12 4v4M9 13h0M15 13h0M2 13v2M22 13v2"/>',
  lobby: '<rect x="3" y="4" width="18" height="7" rx="1.5"/><rect x="3" y="13" width="18" height="7" rx="1.5"/><path d="M7 7.5h0M7 16.5h0"/>',
  core: '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
  match: '<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="3"/><path d="M12 1v5M12 18v5M1 12h5M18 12h5"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
  eye: '<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
  lock: '<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 018 0v4"/>',
  x: '<path d="M6 6l12 12M18 6L6 18"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  history: '<path d="M3 12a9 9 0 109-9 9 9 0 00-6.4 2.6L3 8"/><path d="M3 3v5h5M12 7v5l3 2"/>',
  max: '<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>',
  pause: '<rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/>',
  down: '<path d="M12 4v16M5 13l7 7 7-7"/>',
  eraser: '<path d="M16 3l5 5-11 11H5l-2-2z"/><path d="M14 19h7"/>',
  wrap: '<path d="M4 6h16M4 12h12a3 3 0 010 6h-4M4 18h4"/><path d="M14 16l-2 2 2 2"/>',
  external: '<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 01-1 1H5a1 1 0 01-1-1V7a1 1 0 011-1h5"/>',
  shield: '<path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"/>',
  users: '<circle cx="9" cy="8" r="3.5"/><path d="M2 20c0-3.5 3-6 7-6s7 2.5 7 6M16 4.5a3.5 3.5 0 010 7M22 20c0-3-2-5-5-5.7"/>',
  zap: '<path d="M13 2L4 14h7l-1 8 9-12h-7z"/>',
  grid1: '<rect x="4" y="4" width="16" height="16" rx="2"/>',
  grid2: '<rect x="3" y="4" width="8" height="16" rx="1.5"/><rect x="13" y="4" width="8" height="16" rx="1.5"/>',
  grid3: '<rect x="3" y="4" width="8" height="16" rx="1.5"/><rect x="13" y="4" width="8" height="7" rx="1.5"/><rect x="13" y="13" width="8" height="7" rx="1.5"/>',
  grid4: '<rect x="3" y="4" width="8" height="7" rx="1.5"/><rect x="13" y="4" width="8" height="7" rx="1.5"/><rect x="3" y="13" width="8" height="7" rx="1.5"/><rect x="13" y="13" width="8" height="7" rx="1.5"/>',
  grid6: '<rect x="2" y="4" width="6" height="7" rx="1"/><rect x="9" y="4" width="6" height="7" rx="1"/><rect x="16" y="4" width="6" height="7" rx="1"/><rect x="2" y="13" width="6" height="7" rx="1"/><rect x="9" y="13" width="6" height="7" rx="1"/><rect x="16" y="13" width="6" height="7" rx="1"/>',
  send: '<path d="M4 12l16-8-6 16-2-6z"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5h0"/>',
  warn: '<path d="M12 3l10 18H2z"/><path d="M12 10v5M12 18h0"/>',
  code: '<path d="M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16"/>',
  form: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 9h4M7 14h10M15 9h2"/>',
  refresh: '<path d="M20 11a8 8 0 10-2.3 5.7M20 4v7h-7"/>',
  client: '<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>',
  megaphone: '<path d="M3 11v2a1 1 0 001 1h2l5 4V6L6 10H4a1 1 0 00-1 1z"/><path d="M15 8.5a4 4 0 010 7M18 6a7.5 7.5 0 010 12"/>',
  build: '<path d="M14.7 6.3a4 4 0 00-5.4 5.4L3 18l3 3 6.3-6.3a4 4 0 005.4-5.4l-2.5 2.5-2.5-.5-.5-2.5z"/>',
};
function icon(name, cls = "") {
  return `<svg class="i ${cls}" viewBox="0 0 24 24" aria-hidden="true">${ICONS[name] || ICONS.info}</svg>`;
}
function hydrateIcons(root = document) {
  root.querySelectorAll("[data-icon]").forEach(el => { el.outerHTML = icon(el.dataset.icon); });
}

// ------------------------------------------------------------------ DOM и формат
// null/false среди детей — «ничего» (иначе DOM вставит текст "null")
for (const m of ["replaceChildren", "append"]) {
  const orig = Element.prototype[m];
  Element.prototype[m] = function (...kids) { return orig.apply(this, kids.flat(Infinity).filter(k => k != null && k !== false)); };
}
const $ = (sel, root = document) => root.querySelector(sel);
function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k === "class") el.className = v;
    else if (k === "html") el.innerHTML = v;
    else if (k === "text") el.textContent = v;
    else if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
    else if (k === "style" && typeof v === "object") { for (const [sk, sv] of Object.entries(v)) { if (sk.startsWith("--")) el.style.setProperty(sk, sv); else el.style[sk] = sv; } }
    else el.setAttribute(k, v === true ? "" : v);
  }
  for (const kid of kids.flat(Infinity)) {
    if (kid == null || kid === false) continue;
    el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
  }
  return el;
}
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
function fmtBytes(b) {
  if (b == null) return "—";
  const u = ["Б", "КБ", "МБ", "ГБ"]; let i = 0; let v = Number(b);
  while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
  return (v >= 100 || i === 0 ? v.toFixed(0) : v.toFixed(1)) + " " + u[i];
}
function fmtDur(s) {
  if (s == null) return "—";
  s = Math.max(0, Math.floor(s));
  const d = Math.floor(s / 86400), hh = Math.floor(s % 86400 / 3600), m = Math.floor(s % 3600 / 60), ss = s % 60;
  if (d) return `${d}д ${hh}ч`;
  if (hh) return `${hh}ч ${m}м`;
  if (m) return `${m}м ${ss}с`;
  return `${ss}с`;
}
const fmtTime = t => new Date(t).toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
const fmtDate = t => new Date(t).toLocaleString("ru-RU", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" });
const STATE_TEXT = { up: "В строю", down: "Выключен", starting: "Запуск…", stopping: "Остановка…" };

// ------------------------------------------------------------------ API
async function api(path, body) {
  const opt = { method: body ? "POST" : "GET", headers: { "X-PWP-Token": TOKEN } };
  if (body) { opt.headers["Content-Type"] = "application/json"; opt.body = JSON.stringify(body); }
  let r;
  try { r = await fetch(path, opt); } catch (e) { throw new Error("Панель не отвечает — перезапустите ярлык «PWP Панель»"); }
  let data = null;
  try { data = await r.json(); } catch { /* пустой ответ */ }
  if (r.status === 403 && !api.reloading) { api.reloading = true; setTimeout(() => location.reload(), 300); } // панель перезапущена — новый токен
  if (!r.ok) throw new Error((data && data.error) || `Ошибка ${r.status}`);
  return data;
}
async function act(btn, fn) {
  if (btn) btn.classList.add("busy");
  try { return await fn(); } catch (e) { toast(e.message, "bad"); } finally { if (btn) btn.classList.remove("busy"); }
}
function report(res) {
  if (!res) return res;
  if (res.ok === false) toast(res.error || res.message || "Не получилось", "bad");
  else if (res.message) toast(res.message, "ok");
  return res;
}

// ------------------------------------------------------------------ тосты и модалки
function toast(text, kind = "", ms = 4200) {
  const t = h("div", { class: `toast ${kind}` }, h("span", { html: icon(kind === "bad" ? "warn" : kind === "ok" ? "check" : "info") }),
    h("div", { style: { flex: 1 } }, text), h("i", { class: "tm", style: { animationDuration: ms + "ms" } }));
  $("#toasts").append(t);
  const close = () => { t.classList.add("out"); setTimeout(() => t.remove(), 300); };
  t.addEventListener("click", close);
  setTimeout(close, ms);
}
function modal(build, { wide = false } = {}) {
  const host = $("#modalHost");
  return new Promise(resolve => {
    const box = h("div", { class: "modal" + (wide ? " wide" : "") });
    const done = v => { host.classList.remove("show"); host.innerHTML = ""; document.removeEventListener("keydown", onKey); resolve(v); };
    const onKey = e => { if (e.key === "Escape") done(null); };
    build(box, done);
    host.innerHTML = ""; host.append(box); host.classList.add("show");
    host.onclick = e => { if (e.target === host) done(null); };
    document.addEventListener("keydown", onKey);
    setTimeout(() => { const f = box.querySelector("input:not([type=radio]),textarea,.btn.primary"); if (f) f.focus(); }, 60);
  });
}
function confirmBox(title, text, okText = "Да", danger = false) {
  return modal((box, done) => {
    box.append(h("h3", { html: icon(danger ? "warn" : "info") + esc(title) }), h("p", { text }),
      h("div", { class: "acts" }, h("button", { class: "btn ghost", onclick: () => done(false) }, "Отмена"),
        h("button", { class: "btn " + (danger ? "danger" : "primary"), onclick: () => done(true) }, okText)));
  });
}

// ------------------------------------------------------------------ состояние и опрос
const store = { status: null, sources: [], listeners: new Set() };
function onStatus(fn) { store.listeners.add(fn); return () => store.listeners.delete(fn); }
async function pollStatus() {
  try {
    store.status = await api("/api/status");
    store.listeners.forEach(fn => { try { fn(store.status); } catch (e) { console.error(e); } });
    renderChrome(store.status);
  } catch (e) { renderChrome(null, e.message); }
  setTimeout(pollStatus, 2000);
}
async function loadSources() {
  try { store.sources = await api("/api/logsources"); } catch { /* панель перезапускается */ }
  setTimeout(loadSources, 8000);
}
function svcRows(st) { return st ? st.services.concat(st.matches) : []; }

function renderChrome(st, err) {
  const r = $("#readiness");
  if (!st) { r.innerHTML = `<div class="readiness st-fail"><span class="dot"></span><b>${esc(err || "Нет связи")}</b></div>`; return; }
  const core = st.services.filter(s => ["db", "core", "lobby"].includes(s.id));
  const up = core.filter(s => s.state === "up").length;
  const label = up === 3 ? "Стенд в строю" : up === 0 ? "Стенд выключен" : "Частично";
  r.innerHTML = `<div class="readiness"><div class="segs">${st.services.map(s => `<i class="seg ${s.state}" title="${esc(s.name)}: ${STATE_TEXT[s.state]}"></i>`).join("")}</div>
    <b>${label}</b><small>${up}/3 · матчей ${st.matches.filter(m => m.state === "up").length}</small></div>`;
  $("#autoToggle").checked = !!st.auto;
  const running = (st.jobs || []).filter(j => j.state === "running").length;
  const b = $('#nav a[data-page="build"] .badge');
  if (b) { b.textContent = running; b.style.display = running ? "" : "none"; }
}

// ------------------------------------------------------------------ навигация
const PAGES = [
  { id: "overview", title: "Обзор", icon: "overview", crumb: "Состояние стенда" },
  { id: "consoles", title: "Консоли", icon: "terminal", crumb: "Живые логи всех частей" },
  { id: "site", title: "Сайт", icon: "globe", crumb: "core-service · публичная статистика" },
  { id: "news", title: "Новости", icon: "megaphone", crumb: "Сайт · лаунчер · игра · Telegram · Discord" },
  { id: "holidays", title: "Праздники", icon: "info", crumb: "События core: даты, валюта, магазин дня, перемирие" },
  { id: "db", title: "База данных", icon: "db", crumb: "MariaDB · pwp_core" },
  { id: "settings", title: "Настройки", icon: "sliders", crumb: "Серверы, баланс, core, планировщик" },
  { id: "build", title: "Сборка и деплой", icon: "hammer", crumb: "Моды, контент, клиент" },
];
let current = null;
function buildNav() {
  const nav = $("#nav");
  for (const p of PAGES) {
    nav.append(h("a", { href: "#/" + p.id, "data-page": p.id, html: icon(p.icon) + `<span>${p.title}</span>` + (p.id === "build" ? '<span class="badge" style="display:none">0</span>' : "") }));
  }
  window.addEventListener("hashchange", route);
  route();
}
function route() {
  const id = (location.hash.match(/^#\/(\w+)/) || [])[1] || "overview";
  const page = PAGES.find(p => p.id === id) || PAGES[0];
  if (current && current.cleanup) current.cleanup();
  document.querySelectorAll("#nav a").forEach(a => a.classList.toggle("active", a.dataset.page === page.id));
  const a = $(`#nav a[data-page="${page.id}"]`);
  $("#navGlow").style.transform = `translateY(${a.offsetTop - 8}px)`;
  $("#pageTitle").textContent = page.title;
  $("#crumb").textContent = page.crumb;
  const host = $("#pageHost");
  host.innerHTML = "";
  host.scrollTop = 0;
  const el = h("div", { class: "page" });
  host.append(el);
  current = { id: page.id, cleanup: null };
  const ctx = current;
  RENDER[page.id](el, fn => { ctx.cleanup = fn; });
}
function go(page, arg) { if (arg) sessionStorage.setItem("pwp.arg." + page, JSON.stringify(arg)); location.hash = "#/" + page; }
function takeArg(page) { const v = sessionStorage.getItem("pwp.arg." + page); sessionStorage.removeItem("pwp.arg." + page); return v ? JSON.parse(v) : null; }

// ------------------------------------------------------------------ консоль (общий компонент)
class LogView {
  constructor({ src, compact = false, onSrc, closable = false } = {}) {
    this.src = src; this.offset = -1; this.timer = null; this.follow = true; this.filter = ""; this.wrap = LS.get("wrap", false);
    this.lines = 0; this.onSrc = onSrc; this.alive = false;
    this.body = h("div", { class: "con-body" + (this.wrap ? " wrap" : "") });
    this.body.addEventListener("scroll", () => {
      const atBottom = this.body.scrollHeight - this.body.scrollTop - this.body.clientHeight < 30;
      if (!atBottom && this.follow && !this._auto) this.setFollow(false);
      if (atBottom && !this.follow) this.setFollow(true);
    });
    this.sel = h("select", { class: "input", title: "Что показывать", onchange: () => this.setSrc(this.sel.value) });
    this.filterIn = h("input", { class: "input filter", placeholder: "Фильтр…", oninput: () => this.applyFilter(this.filterIn.value) });
    this.followBtn = h("button", { class: "btn icon on", title: "Следить за концом (пауза — прокрутите вверх)", html: icon("down"), onclick: () => this.setFollow(!this.follow) });
    this.wrapBtn = h("button", { class: "btn icon" + (this.wrap ? " on" : ""), title: "Переносить длинные строки", html: icon("wrap"), onclick: () => this.toggleWrap() });
    const clearBtn = h("button", { class: "btn icon", title: "Очистить экран (файл не трогается)", html: icon("eraser"), onclick: () => { this.body.innerHTML = ""; this.lines = 0; this.updateFoot(); } });
    const openBtn = h("button", { class: "btn icon", title: "Открыть файл лога", html: icon("external"), onclick: () => act(null, () => api("/api/open", { what: "log:" + this.src })) });
    this.maxBtn = h("button", { class: "btn icon", title: "Во весь экран", html: icon("max"), onclick: () => this.el.classList.toggle("max") });
    this.state = h("span", { class: "live" });
    this.foot = h("span", { class: "sp ellip" });
    this.rcon = h("div", { class: "con-rcon", style: { display: "none" } });
    const rin = h("input", { class: "input", placeholder: "Команда лобби (RCON), например: list · pwp server status", onkeydown: e => { if (e.key === "Enter") send(); } });
    const send = async () => {
      const c = rin.value.trim(); if (!c) return;
      this.appendText(`> ${c}\n`, "sys");
      const r = await act(null, () => api("/api/rcon", { cmd: c }));
      if (r) this.appendText((r.ok ? r.out : r.error) + "\n", r.ok ? "" : "err");
      rin.value = "";
    };
    this.rcon.append(rin, h("button", { class: "btn sm", html: icon("send") + "Отправить", onclick: send }));
    this.el = h("div", { class: "con" },
      h("div", { class: "con-head" }, this.sel, this.filterIn, this.followBtn, this.wrapBtn, clearBtn, openBtn, compact ? null : this.maxBtn),
      this.body, this.rcon, h("div", { class: "con-foot" }, this.state, this.foot));
    this.fillSelect();
  }
  fillSelect() {
    const groups = {};
    const order = { db: "База", core: "Core-service", lobby: "Лобби", bots: "Боты", scheduler: "Планировщик", job: "Задачи", panel: "Панель" };
    for (const s of store.sources) {
      const g = s.group.startsWith("match:") ? "Матчи" : (order[s.group] || s.group);
      (groups[g] = groups[g] || []).push(s);
    }
    const prev = this.src;
    this.sel.innerHTML = "";
    let found = false;
    for (const [g, list] of Object.entries(groups)) {
      const og = h("optgroup", { label: g });
      for (const s of list) { og.append(h("option", { value: s.id, text: s.name })); if (s.id === prev) found = true; }
      this.sel.append(og);
    }
    if (!found && prev) this.sel.append(h("option", { value: prev, text: prev }));
    this.sel.value = prev || "";
    this.rcon.style.display = (prev || "").startsWith("lobby") ? "" : "none";
  }
  setSrc(id) {
    this.src = id; this.offset = -1; this.body.innerHTML = ""; this.lines = 0; this.sel.value = id;
    this.rcon.style.display = id.startsWith("lobby") ? "" : "none";
    if (this.onSrc) this.onSrc(id);
    this.kick();
  }
  setFollow(v) { this.follow = v; this.followBtn.classList.toggle("on", v); if (v) this.scrollEnd(); }
  toggleWrap() { this.wrap = !this.wrap; LS.set("wrap", this.wrap); this.body.classList.toggle("wrap", this.wrap); this.wrapBtn.classList.toggle("on", this.wrap); }
  scrollEnd() { this._auto = true; this.body.scrollTop = this.body.scrollHeight; requestAnimationFrame(() => { this._auto = false; }); }
  classify(line) {
    if (/^(===|> )/.test(line)) return "sys";
    if (/\b(ERROR|FATAL|SEVERE|Exception|ОШИБКА)\b|Caused by|^\s+at [\w.$]+\(/.test(line)) return "err";
    if (/\bWARN(ING)?\b|ВНИМАНИЕ/.test(line)) return "wrn";
    if (/\b(DEBUG|TRACE)\b/.test(line)) return "dbg";
    if (/Done \(|BUILD SUCCESSFUL|ГОТОВО|Готово|запущен|ready for connections/i.test(line)) return "ok";
    return "";
  }
  appendText(text, force) {
    text = text.replace(/\x1b\[[0-9;?]*[A-Za-z]/g, "").replace(/\r/g, "");
    const parts = text.split("\n");
    if (parts[parts.length - 1] === "") parts.pop();
    if (!parts.length) return;
    const frag = document.createDocumentFragment();
    const f = this.filter.toLowerCase();
    for (let line of parts) {
      if (line.length > 3000) line = line.slice(0, 3000) + " …";
      const d = document.createElement("div");
      d.className = "ln " + (force || this.classify(line));
      d.textContent = line;
      if (f && !line.toLowerCase().includes(f)) d.classList.add("hidden");
      frag.append(d);
    }
    this.body.append(frag);
    this.lines += parts.length;
    const over = this.body.childElementCount - MAX_LINES;
    if (over > 0) { for (let i = 0; i < over; i++) this.body.firstElementChild.remove(); }
    if (this.follow) this.scrollEnd();
    this.updateFoot();
  }
  applyFilter(v) {
    this.filter = v.trim();
    const f = this.filter.toLowerCase();
    for (const d of this.body.children) d.classList.toggle("hidden", !!f && !d.textContent.toLowerCase().includes(f));
    if (this.follow) this.scrollEnd();
  }
  updateFoot(info) {
    if (info) this._info = info;
    const i = this._info || {};
    this.foot.textContent = `${i.path || ""}${i.size != null ? " · " + fmtBytes(i.size) : ""} · на экране ${Math.min(this.body.childElementCount, MAX_LINES)} из ${MAX_LINES} строк`;
  }
  async tick() {
    if (!this.alive || !this.src) return;
    const gen = this.gen = (this.gen || 0) + 1; // ответ на запрос к прежнему логу (после смены) — выбросить
    try {
      const r = await api(`/api/log?src=${encodeURIComponent(this.src)}&offset=${this.offset}`);
      if (!this.alive || gen !== this.gen) return;
      if (!r.exists) {
        if (!this.body.childElementCount) this.body.innerHTML = `<div class="con-empty">Лога пока нет — часть стенда ещё не запускалась.<br><span class="mono small">${esc(r.path)}</span></div>`;
        this.state.innerHTML = '<span class="dot"></span>нет файла';
      } else {
        if (r.reset || (this.offset >= 0 && r.offset < this.offset)) { this.body.innerHTML = ""; this.appendText("=== файл начат заново\n", "sys"); }
        const empty = this.body.querySelector(".con-empty"); if (empty) empty.remove();
        if (r.text) this.appendText(r.text);
        this.offset = r.offset;
        const fresh = r.mtime && Date.now() - r.mtime < 15000;
        this.state.innerHTML = `<span class="dot ${fresh ? "up" : ""}"></span>${fresh ? "пишет" : "тихо"}`;
        this.updateFoot(r);
      }
    } catch (e) { this.state.innerHTML = '<span class="dot"></span>' + esc(e.message); }
    this.timer = setTimeout(() => this.tick(), document.hidden ? 3000 : 800);
  }
  kick() { clearTimeout(this.timer); if (this.alive) this.tick(); }
  start() { this.alive = true; this.kick(); }
  stop() { this.alive = false; clearTimeout(this.timer); }
}

// ------------------------------------------------------------------ страницы
const RENDER = {};

// ============================== ОБЗОР
RENDER.overview = (el, setCleanup) => {
  const hero = h("div", { class: "hero" });
  const stats = {};
  for (const [k, title, ic, i] of [["players", "Игроков в лобби", "users", 0], ["matches", "Матчи", "match", 1], ["core", "Сайт и API", "globe", 2], ["db", "База данных", "db", 3]]) {
    const v = h("div", { class: "v", text: "—" }), s = h("div", { class: "s", text: " " });
    hero.append(h("div", { class: "card hud stat", style: { "--i": i } }, h("div", { class: "k", html: icon(ic) + title }), v, s, h("div", { class: "glyph", html: icon(ic) })));
    stats[k] = { v, s };
  }
  const svcGrid = h("div", { class: "grid g-svc" });
  const matchGrid = h("div", { class: "grid g-svc" });
  const matchEmpty = h("div", { class: "card", style: { "--i": 2 } }, h("div", { class: "muted", html: icon("match") + " Матчей нет. Их поднимает лобби: «Начать голосование» ниже или в игре F6 → «Лобби»." }));
  const rconOut = h("div", { class: "rcon-out", text: "Ответ лобби появится здесь." });
  const rconIn = h("input", { class: "input", placeholder: "Своя команда лобби (RCON)…", style: { flex: 1 }, onkeydown: e => { if (e.key === "Enter") rc(rconIn.value); } });
  const rc = async (cmd, btn) => {
    cmd = (cmd || "").trim(); if (!cmd) return;
    const r = await act(btn, () => api("/api/rcon", { cmd }));
    if (r) { rconOut.textContent = `> ${cmd}\n${r.ok ? r.out : r.error}`; rconOut.style.color = r.ok ? "" : "var(--danger)"; }
    if (!btn) rconIn.value = "";
  };
  const qb = (t, cmd, ic) => { const b = h("button", { class: "btn sm", html: icon(ic) + t }); b.onclick = () => rc(cmd, b); return b; };
  const lobbyCard = h("div", { class: "card hud", style: { "--i": 1 } },
    h("div", { class: "card-title", html: icon("lobby") + "Лобби · пульт" }),
    h("div", { class: "row wrap" }, qb("Статус матчей", "pwp server status", "info"), qb("Начать голосование", "pwp server start", "play"),
      qb("Остановить матч", "pwp server stop", "stop"), qb("Игроки", "list", "users")),
    h("div", { class: "row", style: { marginTop: "10px" } }, rconIn, h("button", { class: "btn sm", html: icon("send"), title: "Отправить", onclick: () => rc(rconIn.value) })),
    rconOut);
  const feed = h("div", { class: "feed" });
  const feedCard = h("div", { class: "card hud", style: { "--i": 2 } }, h("div", { class: "card-title", html: icon("history") + "Журнал событий" }), feed);
  el.append(hero, h("div", { class: "section-title", text: "Части стенда" }), svcGrid,
    h("div", { class: "section-title", text: "Матч-серверы" }), matchGrid, matchEmpty,
    h("div", { class: "section-title", text: "Управление" }), h("div", { class: "grid g-2" }, lobbyCard, feedCard));
  el.insertAdjacentHTML("beforeend", '<svg width="0" height="0" style="position:absolute"><defs><linearGradient id="sparkFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8fbf5a" stop-opacity=".35"/><stop offset="1" stop-color="#8fbf5a" stop-opacity="0"/></linearGradient></defs></svg>');

  const cards = new Map();
  let feedSeen = 0, feedShown = 0;
  const svcCard = (s, i) => {
    const refs = {};
    refs.chip = h("span", { class: "chip" });
    refs.metrics = { cpu: h("div", { class: "v" }), mem: h("div", { class: "v" }), up: h("div", { class: "v" }), port: h("div", { class: "v" }) };
    const sparkHost = h("div", { html: '<svg class="spark" viewBox="0 0 100 34" preserveAspectRatio="none"><path class="a"/><path class="l"/></svg>' });
    refs.spark = sparkHost.firstChild;
    refs.detail = h("div", { class: "svc-detail" });
    refs.actions = h("div", { class: "svc-actions" });
    refs.bar = h("div", { class: "match-bar", style: { display: "none" } }, h("i"));
    const m = (k, label) => h("div", { class: "metric" }, h("div", { class: "k", text: label }), refs.metrics[k]);
    refs.el = h("div", { class: "card hud hover svc", style: { "--i": i } },
      h("div", { class: "svc-head" }, h("div", { class: "svc-ico", html: icon(s.icon) }),
        h("div", { style: { flex: 1, minWidth: 0 } }, h("div", { class: "svc-name", text: s.name }), refs.sub = h("div", { class: "svc-sub ellip", text: s.sub })), refs.chip),
      h("div", { class: "svc-metrics" }, m("cpu", "ЦП"), m("mem", "ОЗУ"), m("up", "Аптайм"), m("port", s.port ? "Порт" : "PID")),
      refs.spark, refs.bar, refs.detail, refs.actions);
    refs.state = null;
    return refs;
  };
  const btn = (txt, ic, cls, fn) => { const b = h("button", { class: "btn sm " + (cls || ""), html: icon(ic) + txt }); b.onclick = () => fn(b); return b; };
  const svcAct = (id, action) => async b => {
    if (action === "kill" && !await confirmBox("Завершить процесс?", "Процесс будет убит сразу, несохранённое пропадёт. Обычная остановка — кнопка «Стоп».", "Завершить", true)) return;
    report(await act(b, () => api("/api/service", { id, action })));
  };
  const actionsFor = s => {
    const out = [];
    const isMatch = s.id.startsWith("match:");
    if (s.state === "down" && !isMatch) out.push(btn("Старт", "play", "ok", svcAct(s.id, "start")));
    if (s.state === "up" || s.state === "stopping") {
      out.push(btn(isMatch ? "Остановить" : "Стоп", "stop", "", svcAct(s.id, "stop")));
      if (!isMatch) out.push(btn("Перезапуск", "restart", "", svcAct(s.id, "restart")));
    }
    out.push(btn("Консоль", "terminal", "", () => go("consoles", { src: consoleFor(s.id) })));
    if (s.id === "core" && s.state === "up") out.push(btn("Сайт", "external", "", b => act(b, () => api("/api/open", { what: "site" }))));
    const folder = { db: "local", core: "logs.core", lobby: "lobby", bots: "bots", scheduler: "scheduler" }[s.id] || s.id;
    out.push(h("button", { class: "btn sm icon", title: "Открыть папку", html: icon("folder"), onclick: e => act(e.currentTarget, () => api("/api/open", { what: "folder:" + folder })) }));
    if (s.state === "up" && s.pid) out.push(h("button", { class: "btn sm icon danger", title: "Завершить процесс принудительно", html: icon("kill"), onclick: e => svcAct(s.id, "kill")(e.currentTarget) }));
    return out;
  };
  const update = (s, refs, slow) => {
    refs.el.classList.toggle("up", s.state === "up");
    refs.chip.className = "chip st-" + s.state;
    refs.chip.innerHTML = `<span class="dot"></span>${STATE_TEXT[s.state]}`;
    refs.metrics.cpu.textContent = s.cpu == null ? "—" : s.cpu.toFixed(1) + "%";
    refs.metrics.mem.textContent = s.mem == null ? "—" : s.mem >= 1073741824 ? (s.mem / 1073741824).toFixed(1) + " ГБ" : Math.round(s.mem / 1048576) + " МБ";
    refs.metrics.up.textContent = s.uptime == null ? "—" : fmtDur(s.uptime).replace(" ", "");
    refs.metrics.mem.title = s.mem == null ? "" : fmtBytes(s.mem);
    refs.metrics.port.textContent = s.port || s.pid || "—";
    const hist = (s.hist || []).map(x => x[0]);
    const max = Math.max(5, ...hist);
    const pts = hist.map((v, i) => [hist.length < 2 ? 0 : i / (hist.length - 1) * 100, 32 - v / max * 28]);
    const d = pts.length ? "M" + pts.map(p => p[0].toFixed(1) + " " + p[1].toFixed(1)).join(" L") : "";
    refs.spark.querySelector(".l").setAttribute("d", d);
    refs.spark.querySelector(".a").setAttribute("d", d ? d + " L100 34 L0 34 Z" : "");
    let detail = "";
    if (s.id === "core" && slow.core) detail = slow.core.ok ? `API отвечает за ${slow.core.ms} мс` : `API не отвечает (${slow.core.status || "нет связи"})`;
    if (s.id === "lobby" && slow.lobby) detail = slow.lobby.rcon ? `Онлайн ${slow.lobby.online ?? "?"} из ${slow.lobby.max ?? "?"} · RCON на связи` : `RCON: ${slow.lobby.error}`;
    if (s.id === "db" && slow.db) detail = slow.db.version ? `MariaDB ${slow.db.version}` : (slow.db.error || "");
    if (s.id === "bots" && s.state === "down") detail = "Telegram и Discord: нужен bots/config.py с токенами";
    if (s.id === "scheduler" && s.state === "down") detail = "Сам включает/выключает сервер по расписанию";
    if (s.match) {
      const m = s.match;
      const mode = m.mode ? ` · ${m.mode}` : "", sides = m.blue ? ` · ${m.blue} vs ${m.red}` : "";
      detail = s.state === "up"
        ? `Стадия: ${m.stage || "—"}${m.error ? " · ошибка " + m.error : ""}${mode}${sides}${m.age > 10 ? ` · обновлено ${m.age} с назад` : ""}`
        : `Сервер выключен · папка от прошлого матча (${m.stage || "—"}${mode})`;
      const [done, total] = m.prerender || [];
      refs.bar.style.display = total ? "" : "none";
      if (total) refs.bar.firstChild.style.width = Math.round(done / total * 100) + "%";
    }
    refs.detail.textContent = detail || " ";
    const sig = s.state + (s.pid || "");
    if (refs.state !== sig) { refs.state = sig; refs.actions.replaceChildren(...actionsFor(s)); }
  };
  const render = st => {
    if (!st) return;
    const slow = st.slow || {};
    const all = svcRows(st);
    all.forEach((s, i) => {
      let refs = cards.get(s.id);
      if (!refs) { refs = svcCard(s, i); cards.set(s.id, refs); (s.id.startsWith("match:") ? matchGrid : svcGrid).append(refs.el); }
      update(s, refs, slow);
    });
    for (const [id, refs] of cards) if (!all.find(s => s.id === id)) { refs.el.remove(); cards.delete(id); }
    matchEmpty.style.display = st.matches.length ? "none" : "";
    const lob = slow.lobby;
    stats.players.v.innerHTML = lob && lob.rcon ? `${lob.online ?? "?"}<small>/ ${lob.max ?? "?"}</small>` : "—";
    stats.players.s.textContent = lob ? (lob.rcon ? "по RCON лобби" : "RCON недоступен") : "лобби выключено";
    const mu = st.matches.filter(m => m.state === "up").length;
    stats.matches.v.innerHTML = `${mu}<small>/ ${st.matches.length}</small>`;
    stats.matches.s.textContent = st.matches.filter(m => m.state === "up").map(m => `${m.name}: ${m.match.stage || "—"}`).join(" · ") || "сейчас не идут";
    stats.core.v.innerHTML = slow.core ? (slow.core.ok ? `${slow.core.ms}<small>мс</small>` : "нет") : "—";
    stats.core.s.textContent = slow.core ? (slow.core.ok ? "127.0.0.1:8080 отвечает" : "core не отвечает") : "core выключен";
    const dbs = st.services.find(s => s.id === "db");
    stats.db.v.innerHTML = dbs && dbs.state === "up" ? "в строю" : "—";
    stats.db.s.textContent = slow.db && slow.db.version ? "MariaDB " + slow.db.version : "MariaDB · :3306";
    const ev = st.events || [];
    const last = ev.length ? ev[ev.length - 1].t : 0;
    if (last !== feedSeen) {
      feedSeen = last;
      feed.replaceChildren(...ev.slice().reverse().map(e => h("div", { class: "feed-item " + e.level + (e.t <= feedShown ? " noanim" : "") }, h("time", { text: fmtTime(e.t) }), h("span", { text: e.text }))));
      feedShown = last;
    }
  };
  render(store.status);
  setCleanup(onStatus(render));
};
function consoleFor(id) {
  if (id === "core") return "core.file";
  if (id === "lobby") return "lobby.file";
  if (id.startsWith("match:")) return id;
  return id;
}

// ============================== КОНСОЛИ
RENDER.consoles = (el, setCleanup) => {
  el.classList.add("full");
  const cfg = LS.get("cons", { layout: 4, srcs: ["lobby.file", "core.file", "db", "bots", "scheduler", "panel"] });
  const arg = takeArg("consoles");
  if (arg && arg.src) {
    const i = cfg.srcs.indexOf(arg.src);
    if (i < 0) cfg.srcs[0] = arg.src; else if (i >= cfg.layout) { cfg.srcs.splice(i, 1); cfg.srcs.unshift(arg.src); }
  }
  const grid = h("div", { class: "cons" });
  let views = [];
  const layouts = [[1, "grid1"], [2, "grid2"], [3, "grid3"], [4, "grid4"], [6, "grid6"]];
  const seg = h("div", { class: "seg-ctl" });
  const build = () => {
    views.forEach(v => v.stop());
    grid.className = "cons l" + cfg.layout;
    grid.innerHTML = "";
    views = [];
    for (let i = 0; i < cfg.layout; i++) {
      const v = new LogView({ src: cfg.srcs[i] || "panel", onSrc: id => { cfg.srcs[i] = id; LS.set("cons", cfg); } });
      v.el.style.setProperty("--i", i);
      grid.append(v.el); views.push(v); v.start();
    }
    seg.querySelectorAll("button").forEach(b => b.classList.toggle("on", +b.dataset.n === cfg.layout));
    LS.set("cons", cfg);
  };
  for (const [n, ic] of layouts) seg.append(h("button", { "data-n": n, title: `${n} ${n === 1 ? "консоль" : n < 5 ? "консоли" : "консолей"}`, html: icon(ic) + n, onclick: () => { cfg.layout = n; build(); } }));
  el.append(h("div", { class: "con-bar" }, seg, h("span", { class: "muted small", html: `Каждая консоль держит последние <b>${MAX_LINES}</b> строк — память не растёт. Полный лог — кнопка ${icon("external")}.` }),
    h("span", { class: "sp" }), h("span", { class: "dim small", text: "Esc — свернуть развёрнутую" })), grid);
  build();
  const resync = setInterval(() => views.forEach(v => v.fillSelect()), 8000);
  const onKey = e => { if (e.key === "Escape") grid.querySelectorAll(".con.max").forEach(c => c.classList.remove("max")); };
  document.addEventListener("keydown", onKey);
  setCleanup(() => { views.forEach(v => v.stop()); clearInterval(resync); document.removeEventListener("keydown", onKey); });
};

// ============================== САЙТ
RENDER.site = (el, setCleanup) => {
  const top = h("div", { class: "grid g-3" });
  const body = h("div");
  const refreshBtn = h("button", { class: "btn sm", html: icon("refresh") + "Обновить" });
  el.append(h("div", { class: "row", style: { marginBottom: "14px" } },
    h("button", { class: "btn primary", html: icon("external") + "Открыть сайт", onclick: e => act(e.currentTarget, () => api("/api/open", { what: "site" })) }),
    h("button", { class: "btn", html: icon("shield") + "Веб-модерация", onclick: e => act(e.currentTarget, () => api("/api/open", { what: "moderation" })) }),
    h("button", { class: "btn", html: icon("shield") + "Античит и игроки", onclick: e => act(e.currentTarget, () => api("/api/open", { what: "anticheat" })) }),
    h("span", { class: "sp" }), refreshBtn), top, body);
  const PROBES = [["page", "Главная страница /"], ["moderation", "Веб-модерация /admin/moderation"], ["health", "Здоровье API"],
    ["stats", "Публичная статистика"], ["online", "Онлайн"], ["seeding", "Сидинг"], ["top", "Топ игроков"], ["site", "Данные сайта"], ["news", "Новости"]];
  const kv = obj => {
    const cells = [];
    const walk = (o, p) => {
      for (const [k, v] of Object.entries(o || {})) {
        if (cells.length > 24) return;
        if (!p && k === "success") continue;
        if (!p && k === "data" && v && typeof v === "object" && !Array.isArray(v)) { walk(v, ""); continue; }
        if (v && typeof v === "object" && !Array.isArray(v)) walk(v, p ? p + "." + k : k);
        else if (!Array.isArray(v)) cells.push(h("div", { class: "cell" }, h("div", { class: "k", text: p ? p + "." + k : k, title: p ? p + "." + k : k }), h("div", { class: "v", text: v === null ? "—" : typeof v === "boolean" ? (v ? "да" : "нет") : String(v), title: String(v) })));
      }
    };
    walk(obj, "");
    return cells.length ? h("div", { class: "kv" }, cells) : h("div", { class: "muted small", text: "Нет числовых полей" });
  };
  const tableOf = arr => {
    const cols = Object.keys(arr[0] || {}).slice(0, 8);
    return h("div", { class: "table-wrap", style: { maxHeight: "320px" } }, h("table", { class: "t" },
      h("thead", {}, h("tr", {}, cols.map(c => h("th", { text: c })))),
      h("tbody", {}, arr.slice(0, 50).map((r, i) => h("tr", { style: { animationDelay: i * 15 + "ms" } }, cols.map(c => h("td", { text: typeof r[c] === "object" ? JSON.stringify(r[c]) : r[c] ?? "—" })))))));
  };
  const load = async () => {
    refreshBtn.classList.add("busy");
    let d;
    try { d = await api("/api/site"); } catch (e) { toast(e.message, "bad"); refreshBtn.classList.remove("busy"); return; }
    refreshBtn.classList.remove("busy");
    top.innerHTML = ""; body.innerHTML = "";
    if (!d.up) {
      body.append(h("div", { class: "card hud" }, h("div", { class: "empty", html: icon("globe") + "<div>Core-service выключен — сайта нет.</div>" },
        h("div", { style: { marginTop: "12px" } }, h("button", { class: "btn primary", html: icon("play") + "Запустить базу и core", onclick: e => act(e.currentTarget, async () => { report(await api("/api/all", { action: "start", bots: false })); }) })))));
      return;
    }
    const pr = d.probes;
    const probeCard = h("div", { class: "card hud", style: { "--i": 0 } }, h("div", { class: "card-title", html: icon("zap") + "Проверка адресов" }),
      PROBES.map(([k, t]) => { const p = pr[k] || {}; const ok = p.ok; return h("div", { class: "probe" }, h("span", { class: "chip " + (ok ? "st-ok" : "st-fail"), html: `<span class="dot"></span>${p.status || "—"}` }), h("span", { text: t }), h("span", { class: "ms", text: p.ms != null ? p.ms + " мс" : "" })); }));
    const health = (pr.health && pr.health.json) || {};
    const healthCard = h("div", { class: "card hud", style: { "--i": 1 } }, h("div", { class: "card-title", html: icon("shield") + "Здоровье core" }), kv(health),
      pr.page && pr.page.title ? h("div", { class: "muted small", style: { marginTop: "10px" }, text: "Заголовок сайта: " + pr.page.title }) : null);
    const seed = (pr.seeding && pr.seeding.json) || {};
    const statusCard = h("div", { class: "card hud", style: { "--i": 2 } }, h("div", { class: "card-title", html: icon("zap") + "Сидинг · до боя" }), kv(seed));
    top.append(probeCard, healthCard, statusCard);
    const sec = (title, ic, key, i) => {
      const p = pr[key] || {}; const j = p.json;
      const c = h("div", { class: "card hud", style: { "--i": i } }, h("div", { class: "card-title", html: icon(ic) + title + `<span class="sp"></span><span class="dim mono">${esc(SITE_PATH[key] || "")}</span>` }));
      if (!p.ok) c.append(h("div", { class: "notice bad", html: icon("warn") + esc(`Ответ ${p.status || "нет"}: ${p.error || (p.text || "").slice(0, 200)}`) }));
      else if (Array.isArray(j)) c.append(j.length ? (typeof j[0] === "object" ? tableOf(j) : h("pre", { class: "json", text: JSON.stringify(j, null, 2) })) : h("div", { class: "muted", text: "Пусто" }));
      else if (j && typeof j === "object") {
        const arrKey = Object.keys(j).find(k => Array.isArray(j[k]) && j[k].length && typeof j[k][0] === "object");
        c.append(kv(j));
        if (arrKey) c.append(h("div", { class: "muted small", style: { margin: "12px 0 6px" }, text: arrKey }), tableOf(j[arrKey]));
      }
      if (j !== undefined) c.append(h("details", {}, h("summary", { text: "JSON целиком" }), h("pre", { class: "json", text: JSON.stringify(j, null, 2) })));
      return c;
    };
    body.append(h("div", { class: "section-title", text: "Публичное API" }),
      h("div", { class: "grid g-2" }, sec("Статистика", "overview", "stats", 0), sec("Онлайн", "users", "online", 1), sec("Топ игроков", "match", "top", 2), sec("Новости", "info", "news", 3)));
  };
  refreshBtn.onclick = load;
  load();
  const t = setInterval(load, 20000);
  setCleanup(() => clearInterval(t));
};
const SITE_PATH = { stats: "/api/v1/public/stats", online: "/api/v1/public/online", seeding: "/api/v1/public/seeding", top: "/api/v1/public/top", news: "/api/v1/public/news" };

// ============================== НОВОСТИ
const NEWS_TAGS = { news: ["📰", "Новость", "#d1ad52"], update: ["🛠", "Обновление", "#8fbf5a"], event: ["🎯", "Событие", "#e6ae3e"], maintenance: ["⚙️", "Тех. работы", "#e2594a"] };
// Текст новости: абзацы через пустую строку, «- …» — пункты, короткая строка с двоеточием в начале абзаца
// («Что нового:») — подзаголовок; так же его оформляют сайт и боты (bots/news_feed.py, NEWS_HEADING)
const NEWS_HEADING = /^[^\s\-•*].{0,58}:$/;
function newsBlocks(body) {
  const out = [];
  let para = [], list = null;
  const flush = () => { if (para.length) out.push({ p: para.join("\n") }); para = []; if (list) out.push({ ul: list }); list = null; };
  for (const raw of String(body || "").replace(/\r/g, "").split("\n")) {
    const line = raw.trimEnd();
    const m = line.match(/^\s*[-•*]\s+(.*)$/);
    if (m) { if (para.length) { out.push({ p: para.join("\n") }); para = []; } (list = list || []).push(m[1]); continue; }
    if (!line.trim()) { flush(); continue; }
    if (list) { out.push({ ul: list }); list = null; }
    if (!para.length && NEWS_HEADING.test(line.trim())) { out.push({ hd: line.trim() }); continue; }
    para.push(line);
  }
  flush();
  return out;
}
function linkify(text) {
  const frag = document.createDocumentFragment();
  let last = 0;
  for (const m of String(text).matchAll(/https?:\/\/[^\s<>"]+/g)) {
    frag.append(text.slice(last, m.index), h("a", { href: m[0], target: "_blank", rel: "noopener", text: m[0] }));
    last = m.index + m[0].length;
  }
  frag.append(text.slice(last));
  return frag;
}
function newsBody(body, cls) {
  return h("div", { class: cls }, newsBlocks(body).map(b => b.hd != null ? h("p", { class: "pv-hd" }, h("b", { text: b.hd }))
    : b.p != null ? h("p", {}, linkify(b.p)) : h("ul", {}, b.ul.map(li => h("li", {}, linkify(li))))));
}
// «Опубликовать в…»: мс ⇄ значение datetime-local (местное время машины с пультом)
const toLocalInput = ms => { if (!ms) return ""; const d = new Date(ms); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); };
const fromLocalInput = v => { const t = v ? new Date(v).getTime() : 0; return Number.isFinite(t) && t > Date.now() ? t : null; };
const fmtWhen = ms => new Date(ms).toLocaleString("ru-RU", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
// Кого бот Discord позовёт новостью раздела (роли-подписки из bots/discord_layout.json, если сервер настроен скриптом)
const NEWS_PING = { news: "🔔 Новости", update: "🛠 Обновления", event: "🎯 Ивенты", maintenance: "🔔 Новости" };
const okImg = u => /^https?:\/\/\S+$/.test(u || "");

RENDER.news = (el, setCleanup) => {
  const blank = { id: null, title: "", body: "", tag: "update", imageUrl: "", pinned: false, published: true, notifyTg: true, notifyDiscord: true, startsAt: 0, publishAt: null };
  let draft = LS.get("newsDraft", { ...blank });
  let info = { items: [], bots: {} };
  let previewTab = LS.get("newsTab", "site");
  const errs = {};
  const save = () => LS.set("newsDraft", draft);

  const title = h("input", { class: "input", maxlength: 120, placeholder: "Например: Обновление 2.4 — новая карта и броня" });
  const tagSel = h("select", { class: "input" }, Object.entries(NEWS_TAGS).map(([k, [e, l]]) => h("option", { value: k, text: `${e}  ${l}` })));
  const img = h("input", { class: "input", placeholder: "https://… картинка (необязательно)" });
  // начало ивента (только раздел «Ивент»): лаунчер предложит «Напомнить за 15 мин»
  const starts = h("input", { class: "input", type: "datetime-local" });
  const startsRow = h("label", { class: "fl" }, h("span", { text: "Начало ивента (лаунчер напомнит за 15 минут)" }), starts);
  const body = h("textarea", { class: "input news-body", rows: 12, maxlength: 8000, placeholder: "Текст новости.\n\nПустая строка — новый абзац.\n- пункт списка\n- ещё пункт\n\nСсылки вставляйте как есть: https://…" });
  const counter = h("span", { class: "dim small mono" });
  const chk = (key, label) => { const i = h("input", { type: "checkbox" }); i.onchange = () => { draft[key] = i.checked; save(); render(); }; return [i, h("label", { class: "check" }, i, h("span", { class: "box" }), h("span", { text: label }))]; };
  const [pinI, pinL] = chk("pinned", "Закрепить сверху");
  const [pubI, pubL] = chk("published", "Опубликовать сразу (иначе — скрытая)");
  const [tgI, tgL] = chk("notifyTg", "Разослать в Telegram");
  const [dsI, dsL] = chk("notifyDiscord", "Разослать в Discord");
  const errBox = h("div");
  const mode = h("div", { class: "chip" });
  const pubBtn = h("button", { class: "btn primary big", html: icon("send") + "Опубликовать везде" });
  const newBtn = h("button", { class: "btn ghost", html: icon("plus") + "Новая", onclick: () => { draft = { ...blank }; save(); fill(); } });
  const botsNote = h("div", { class: "muted small" });
  // шаблоны — tools/panel/news_templates.json; выбор заполняет заголовок, раздел и текст
  let templates = [];
  const tplSel = h("select", { class: "input" }, h("option", { value: "", text: "— пустая —" }));
  tplSel.onchange = async () => {
    const t = templates.find(x => x.id === tplSel.value);
    tplSel.value = "";
    if (!t) return;
    if ((draft.title || draft.body) && !await confirmBox("Заменить текст шаблоном?", "Заголовок, раздел и текст черновика заменятся шаблоном «" + t.name + "». Слова в [скобках] — заменить перед публикацией.", "Заменить")) return;
    draft = { ...draft, title: t.title, body: t.body, tag: t.tag, pinned: !!t.pinned }; save(); fill();
  };
  api("/api/news/templates").then(r => { templates = r.templates || []; tplSel.append(...templates.map(t => h("option", { value: t.id, text: t.name }))); }).catch(() => {});
  const atI = h("input", { class: "input", type: "datetime-local" });
  atI.onchange = () => { draft.publishAt = fromLocalInput(atI.value); delete errs.publishAt; save(); render(); };
  const atClear = h("button", { class: "btn sm ghost", text: "Сразу", onclick: () => { draft.publishAt = null; atI.value = ""; save(); render(); } });

  const editor = h("div", { class: "card hud news-editor", style: { "--i": 0 } },
    h("div", { class: "card-title", html: icon("megaphone") + "Редактор<span class='sp'></span>" }, mode),
    h("div", { class: "news-form" },
      h("label", { class: "fl" }, h("span", { text: "Заголовок" }), title),
      h("div", { class: "news-row" }, h("label", { class: "fl" }, h("span", { text: "Шаблон" }), tplSel), h("label", { class: "fl" }, h("span", { text: "Раздел" }), tagSel)),
      h("div", { class: "news-row" }, h("label", { class: "fl", style: { flex: 2 } }, h("span", { text: "Картинка" }), img),
        h("label", { class: "fl" }, h("span", { text: "Опубликовать в… (пусто — сразу)" }), h("div", { class: "row" }, atI, atClear))),
      startsRow,
      h("label", { class: "fl" }, h("span", {}, "Текст ", counter), body),
      h("div", { class: "news-checks" }, pinL, pubL, tgL, dsL),
      botsNote, errBox,
      h("div", { class: "row" }, newBtn, h("span", { class: "sp" }), pubBtn)));

  const tabs = h("div", { class: "seg-ctl" });
  const stage = h("div", { class: "news-stage" });
  for (const [k, t, ic] of [["site", "Сайт", "globe"], ["launcher", "Лаунчер", "client"], ["tg", "Telegram", "send"], ["ds", "Discord", "bot"]]) {
    tabs.append(h("button", { "data-k": k, html: icon(ic) + t, onclick: () => { previewTab = k; LS.set("newsTab", k); render(); } }));
  }
  const preview = h("div", { class: "card hud", style: { "--i": 1 } }, h("div", { class: "card-title", html: icon("eye") + "Как это увидят<span class='sp'></span>" }, tabs), stage);
  const list = h("div", { class: "news-list" });
  el.append(h("div", { class: "news-layout" }, editor, preview), h("div", { class: "section-title", text: "Все новости" }), list);

  const fill = () => {
    title.value = draft.title; tagSel.value = draft.tag; img.value = draft.imageUrl; body.value = draft.body; starts.value = toLocalInput(draft.startsAt || 0);
    pinI.checked = draft.pinned; pubI.checked = draft.published; tgI.checked = draft.notifyTg; dsI.checked = draft.notifyDiscord;
    if (draft.publishAt && draft.publishAt <= Date.now()) draft.publishAt = null;
    atI.value = toLocalInput(draft.publishAt);
    Object.keys(errs).forEach(k => delete errs[k]);
    render();
  };
  for (const [inp, key] of [[title, "title"], [img, "imageUrl"], [body, "body"]]) inp.oninput = () => { draft[key] = inp.value; delete errs[key]; save(); render(); };
  tagSel.onchange = () => { draft.tag = tagSel.value; save(); render(); };
  starts.oninput = () => { draft.startsAt = starts.value ? new Date(starts.value).getTime() : 0; delete errs.startsAt; save(); render(); };

  const meta = (d, cls) => { const [e, l, c] = NEWS_TAGS[d.tag] || NEWS_TAGS.news; return h("span", { class: cls, style: { "--tc": c }, text: `${e} ${l}` }); };
  const renderStage = () => {
    const d = { ...draft, title: draft.title || "Заголовок новости", body: draft.body || "Здесь будет текст новости." };
    const when = new Date().toLocaleDateString("ru-RU", { day: "numeric", month: "long" });
    const [emoji, label, color] = NEWS_TAGS[d.tag] || NEWS_TAGS.news;
    let v;
    if (previewTab === "site") {
      v = h("div", { class: "pv-site" }, h("article", { class: d.pinned ? "pin" : "" },
        h("div", { class: "pv-meta" }, meta(d, "pv-tag"), h("span", { text: when }), d.pinned ? h("span", { class: "pv-pin", text: "📌 закреплено" }) : null),
        h("h3", { text: d.title }), newsBody(d.body, "pv-text"), okImg(d.imageUrl) ? h("img", { src: d.imageUrl, alt: "" }) : null));
    } else if (previewTab === "launcher") {
      v = h("div", { class: "pv-launcher" }, h("div", { class: "pv-lcard" },
        okImg(d.imageUrl) ? h("div", { class: "pv-lbanner", style: { backgroundImage: `url("${d.imageUrl.replace(/"/g, "")}")` } }) : h("div", { class: "pv-lbanner none", html: icon("megaphone") }),
        h("div", { class: "pv-lbody" }, h("div", { class: "pv-meta" }, meta(d, "pv-tag"), h("span", { text: when })), h("h4", { text: d.title }), h("div", { class: "pv-ltext", text: d.body }))),
        h("div", { class: "dim small", style: { marginTop: "8px" }, text: "Лаунчер берёт ту же ленту /api/v1/public/news и показывает текст как есть — пункты «- …» читаются списком." }));
    } else if (previewTab === "tg") {
      const lines = newsBlocks(d.body);
      v = h("div", { class: "pv-tg" }, h("div", { class: "pv-bubble" },
        okImg(d.imageUrl) ? h("div", { class: "pv-tgimg", style: { backgroundImage: `url("${d.imageUrl.replace(/"/g, "")}")` } }) : null,
        h("b", { text: `${emoji} ${d.title}` }), h("i", { text: label }),
        h("div", { class: "pv-tgtext" }, lines.map(bl => bl.hd != null ? h("p", {}, h("b", { text: bl.hd })) : bl.p != null ? h("p", {}, linkify(bl.p)) : h("p", {}, bl.ul.map((li, i) => [i ? "\n" : "", "• ", linkify(li)])))),
        h("span", { class: "pv-time", text: new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }) })),
        h("div", { class: "row", style: { gap: "6px", marginTop: "4px" } }, h("span", { class: "chip", text: "📰 Читать на сайте" }), h("span", { class: "chip", text: "🎮 Играть" })),
        d.notifyTg ? null : h("div", { class: "notice", style: { marginTop: "10px" }, html: icon("info") + "В Telegram не уйдёт — галочка снята." }));
    } else {
      v = h("div", { class: "pv-ds" }, h("div", { class: "pv-dsmsg" }, h("div", { class: "pv-dsava", html: icon("shield") }),
        h("div", { style: { minWidth: 0, flex: 1 } }, h("div", {}, h("b", { text: "PWP" }), h("span", { class: "pv-dsbot", text: "БОТ" }), h("span", { class: "pv-dsdate", text: "Сегодня" })),
          h("div", { class: "pv-dsping", text: "@" + (NEWS_PING[d.tag] || NEWS_PING.news) }),
          h("div", { class: "pv-embed", style: { borderLeftColor: color } }, h("div", { class: "pv-etitle", text: `${emoji} ${d.title}` }), newsBody(d.body, "pv-etext"),
            okImg(d.imageUrl) ? h("img", { src: d.imageUrl, alt: "" }) : null, h("div", { class: "pv-efoot", text: `PWP · ${label} • ${when}` })),
          h("div", { class: "row", style: { gap: "6px", marginTop: "6px" } }, h("span", { class: "chip", text: "📰 На сайте" }), h("span", { class: "chip", text: "🎮 Играть" })))),
        d.notifyDiscord ? null : h("div", { class: "notice", style: { marginTop: "10px" }, html: icon("info") + "В Discord не уйдёт — галочка снята." }));
    }
    stage.replaceChildren(...(draft.publishAt ? [h("div", { class: "notice", style: { marginBottom: "10px" }, html: icon("info") + esc("Выйдет " + fmtWhen(draft.publishAt) + ": до этого её не видно на сайте, в лаунчере и в игре; боты разошлют в это время.") })] : []), v);
  };
  const render = () => {
    counter.textContent = `${draft.body.length} / 8000`;
    startsRow.style.display = draft.tag === "event" ? "" : "none";
    starts.classList.toggle("bad", !!errs.startsAt);
    mode.textContent = draft.id ? `правка №${draft.id}` : "новая";
    pubBtn.innerHTML = icon(draft.id ? "save" : "send") + (draft.id ? "Сохранить изменения" : !draft.published ? "Сохранить скрытой" : draft.publishAt ? "Запланировать на " + esc(fmtWhen(draft.publishAt)) : "Опубликовать везде");
    atI.classList.toggle("bad", !!errs.publishAt);
    tabs.querySelectorAll("button").forEach(b => b.classList.toggle("on", b.dataset.k === previewTab));
    title.classList.toggle("bad", !!errs.title); body.classList.toggle("bad", !!errs.body); img.classList.toggle("bad", !!errs.imageUrl || (draft.imageUrl && !okImg(draft.imageUrl)));
    errBox.replaceChildren(...Object.values(errs).map(e => h("div", { class: "notice bad", html: icon("warn") + esc(e) })));
    const b = info.bots || {};
    botsNote.innerHTML = !info.up ? icon("warn") + " Core выключен — публиковать некуда. «Запустить всё» поднимет его."
      : !b.configured ? icon("info") + " Боты не настроены (нет bots/config.py) — новость будет на сайте, в лаунчере и в игре; в Telegram/Discord уйдёт, когда боты запустятся с каналами."
      : `${icon("bot")} Боты: Telegram ${b.tg ? "✓" : "— канал не задан"}, Discord ${b.discord ? "✓" : "— канал не задан"}${info.botsRunning ? "" : " · сейчас не запущены — разошлют, когда стартуют"}.`;
    renderStage();
  };
  pubBtn.onclick = () => act(pubBtn, async () => {
    if (!draft.id && draft.published && !await confirmBox(draft.publishAt ? "Запланировать новость?" : "Опубликовать новость?", (draft.publishAt ? "В " + fmtWhen(draft.publishAt) + " она появится на сайте, в лаунчере и в игре" : "Она сразу появится на сайте, в лаунчере и в игре") + (draft.notifyTg || draft.notifyDiscord ? ", а боты разошлют её в " + [draft.notifyTg ? "Telegram" : null, draft.notifyDiscord ? "Discord" : null].filter(Boolean).join(" и ") : "") + ". Удаления нет — только «скрыть».", draft.publishAt ? "Запланировать" : "Опубликовать")) return;
    const r = await api("/api/news/save", draft);
    if (!r.ok) { Object.assign(errs, r.errors || {}); toast(r.error || "Не сохранено", "bad"); render(); return; }
    toast(r.message, "ok");
    draft = { ...blank }; save(); fill(); load();
  });
  const load = async () => {
    try { info = await api("/api/news"); } catch (e) { info = { items: [], bots: {}, up: false }; toast(e.message, "bad"); }
    render();
    if (!info.items.length) { list.replaceChildren(h("div", { class: "card" }, h("div", { class: "empty", html: icon("megaphone") + `<div>${info.up ? "Новостей ещё нет — напишите первую." : "Core выключен."}</div>` }))); return; }
    list.replaceChildren(...info.items.map((n, i) => {
      const toggle = (key, val, txt) => h("button", { class: "btn sm", text: txt, onclick: e => act(e.currentTarget, async () => { const r = await api("/api/news/save", { ...n, [key]: val }); report(r); load(); }) });
      return h("div", { class: "card hover news-item" + (n.published ? "" : " off"), style: { "--i": Math.min(i, 8) } },
        h("div", { class: "news-item-head" }, meta(n, "pv-tag"), n.pinned ? h("span", { class: "chip", text: "📌 закреплена" }) : null, n.published ? null : h("span", { class: "chip st-fail", text: "скрыта" }),
          n.scheduled ? h("span", { class: "chip", text: "⏰ выйдет " + fmtWhen(n.publishAt) }) : null,
          h("span", { class: "chip", text: (n.notifyTg ? "TG ✓" : "TG —") + " · " + (n.notifyDiscord ? "DS ✓" : "DS —") }), h("span", { class: "sp" }), h("span", { class: "dim small", text: `№${n.id} · ${fmtDate(n.createdAt)}${n.author ? " · " + n.author : ""}` })),
        h("div", { class: "news-item-title", text: n.title }), h("div", { class: "muted small news-item-text", text: n.body }),
        h("div", { class: "row", style: { marginTop: "10px" } },
          h("button", { class: "btn sm", html: icon("form") + "Изменить", onclick: () => { draft = { ...blank, ...n, publishAt: n.scheduled ? n.publishAt : null }; save(); fill(); el.closest(".page-host").scrollTo({ top: 0, behavior: "smooth" }); } }),
          toggle("pinned", !n.pinned, n.pinned ? "Открепить" : "Закрепить"),
          toggle("published", !n.published, n.published ? "Скрыть" : "Показать")));
    }));
  };
  fill(); load();
  setCleanup(() => {});
};

// ============================== ПРАЗДНИКИ (docs/HOLIDAY_EVENTS_PLAN.md)
const HOLIDAY_PHASE = { off: "нет", teaser: "анонс", live: "идёт", break: "перерыв", afterglow: "после (рынок)" };
RENDER.holidays = (el, setCleanup) => {
  const list = h("div");
  const editor = h("div", { class: "card hud", style: { "--i": 1, marginTop: "12px" } });
  el.append(h("div", { class: "section-title", text: "События" }), list, editor);
  const openEditor = async (id) => {
    editor.replaceChildren(h("div", { class: "dim", text: "Загрузка…" }));
    let d;
    try { d = await api("/api/holidays/get?id=" + encodeURIComponent(id)); } catch (e) { toast(e.message, "bad"); editor.replaceChildren(); return; }
    const area = h("textarea", { class: "input", rows: 28, spellcheck: "false", style: { width: "100%", fontFamily: "monospace", fontSize: "12px" } });
    area.value = JSON.stringify(d.config || {}, null, 2);
    const saveBtn = h("button", { class: "btn acc", html: icon("check") + "Сохранить настройки" });
    saveBtn.onclick = () => act(saveBtn, async () => {
      const r = report(await api("/api/holidays/save", { id: d.id, kind: d.kind, enabled: d.enabled, config: area.value }));
      if (r && r.ok) load();
    });
    editor.replaceChildren(
      h("div", { class: "row" }, h("b", { text: `${d.id} · ${d.kind}` }), h("span", { class: "sp" }), saveBtn),
      h("div", { class: "dim small", style: { margin: "6px 0 10px" }, text: "Всё событие — один JSON: даты МСК (teaser, live[], afterglowUntil), валюта и потолки (tokens, 0 — по умолчанию), магазин дня (shop.items: skinId и цена), дорожка (track), цель (goal), задания (quests), моменты-перемирия (moments: at ISO со смещением, seconds, rewardSkinId, enabled), курс обмена (exchange), флаги боя (flags). Core проверяет даты и id вещей; прежние настройки панель копирует в backups." }),
      area);
  };
  const load = async () => {
    let info;
    try { info = await api("/api/holidays"); } catch (e) { info = { up: false, items: [] }; toast(e.message, "bad"); }
    if (!info.up) { list.replaceChildren(h("div", { class: "card" }, h("div", { class: "empty", html: icon("warn") + "<div>Core выключен — «Запустить всё» поднимет его.</div>" }))); return; }
    if (!info.items.length) { list.replaceChildren(h("div", { class: "card" }, h("div", { class: "empty", html: icon("info") + "<div>Событий нет — core создаёт заготовку Нового года при старте.</div>" }))); return; }
    list.replaceChildren(...info.items.map((e, i) => {
      const tog = h("button", { class: "btn sm" + (e.enabled ? "" : " acc"), text: e.enabled ? "Выключить" : "Включить" });
      tog.onclick = () => act(tog, async () => {
        if (!e.enabled && !await confirmBox("Включить событие?", "По его датам начнут начисляться валюта, откроется магазин дня, а в матчах в момент перемирия встанет пауза. Выключить можно в любой момент.", "Включить")) return;
        report(await api("/api/holidays/enable", { id: e.id, enabled: !e.enabled })); load();
      });
      return h("div", { class: "card hover", style: { "--i": Math.min(i, 8), marginBottom: "8px" } },
        h("div", { class: "row" },
          h("b", { text: e.id }), h("span", { class: "chip", text: e.kind }),
          h("span", { class: "chip" + (e.enabled ? "" : " st-fail"), text: e.enabled ? "включено" : "выключено" }),
          h("span", { class: "chip", text: "фаза: " + (HOLIDAY_PHASE[e.phase] || e.phase) }),
          e.valid ? null : h("span", { class: "chip st-fail", text: "даты не разобраны" }),
          e.exchangedAt ? h("span", { class: "chip", text: "остаток обменян" }) : null,
          h("span", { class: "sp" }), h("span", { class: "dim small", text: "ревизия " + e.rev }),
          h("button", { class: "btn sm", html: icon("form") + "Настройки", onclick: () => openEditor(e.id) }), tog));
    }));
  };
  load();
  setCleanup(() => {});
};

// ============================== БАЗА ДАННЫХ
RENDER.db = (el, setCleanup) => {
  const head = h("div", { class: "hero" });
  const backups = h("div");
  const list = h("div", { class: "tbl-list" });
  const viewer = h("div", { class: "card hud", style: { "--i": 2, minHeight: "300px" } });
  const tFilter = h("input", { class: "input", placeholder: "Поиск таблицы…", style: { width: "100%", marginBottom: "8px" } });
  el.append(head, h("div", { class: "section-title", text: "Резервные копии" }), backups, h("div", { class: "section-title", text: "Таблицы (только чтение)" }),
    h("div", { class: "db-layout" }, h("div", { class: "card hud", style: { "--i": 1 } }, tFilter, list), viewer));
  let st = null, curTable = null;
  const view = { offset: 0, limit: 50, order: null, desc: false, col: "", q: "", reveal: false };
  tFilter.oninput = () => renderList();
  const renderList = () => {
    if (!st || !st.tables) return;
    const f = tFilter.value.trim().toLowerCase();
    const maxSize = Math.max(1, ...st.tables.map(t => +t.size || 0));
    list.replaceChildren(...st.tables.filter(t => !f || t.name.includes(f)).map(t => h("div", { class: "tbl-item" + (t.name === curTable ? " on" : ""), onclick: () => openTable(t.name) },
      h("div", { class: "n", text: t.name }), h("div", { class: "c", text: `~${Number(t.rows_ || 0).toLocaleString("ru-RU")} · ${fmtBytes(t.size)}` }),
      h("div", { class: "bar" }, h("i", { style: { width: Math.max(2, (+t.size || 0) / maxSize * 100) + "%" } })))));
  };
  const statCard = (k, ic, v, s, i) => h("div", { class: "card hud stat", style: { "--i": i } }, h("div", { class: "k", html: icon(ic) + k }), h("div", { class: "v", html: v }), h("div", { class: "s", text: s }), h("div", { class: "glyph", html: icon(ic) }));
  const load = async () => {
    try { st = await api("/api/db/status"); } catch (e) { toast(e.message, "bad"); return; }
    head.innerHTML = "";
    if (!st.up) {
      head.style.display = "block";
      head.append(h("div", { class: "card hud" }, h("div", { class: "empty", html: icon("db") + "<div>MariaDB не запущена.</div>" },
        h("div", { style: { marginTop: "12px" } }, h("button", { class: "btn primary", html: icon("play") + "Запустить базу", onclick: e => act(e.currentTarget, async () => { report(await api("/api/service", { id: "db", action: "start" })); setTimeout(load, 4000); }) })))));
      backups.innerHTML = ""; list.innerHTML = ""; viewer.innerHTML = "";
      return;
    }
    head.style.display = "";
    const s = st.status || {};
    head.append(statCard("Версия", "db", esc((st.version || "").split("-")[0]), "MariaDB", 0),
      statCard("Работает", "clock", fmtDur(+s.Uptime), `соединений: ${s.Threads_connected || 0}`, 1),
      statCard("Размер pwp_core", "layers", fmtBytes(st.size), `таблиц: ${(st.tables || []).length}`, 2),
      statCard("Запросов", "zap", Number(s.Questions || 0).toLocaleString("ru-RU"), `принято ${fmtBytes(+s.Bytes_received)} · отдано ${fmtBytes(+s.Bytes_sent)}`, 3));
    if (st.error) head.append(h("div", { class: "notice bad", html: icon("warn") + esc(st.error) }));
    renderBackups();
    renderList();
    if (!curTable && st.tables && st.tables.length) openTable((st.tables.find(t => t.name === "players") || st.tables[0]).name);
  };
  const renderBackups = () => {
    const restoreDbs = (st.databases || []).filter(d => d.startsWith("pwp_core_restore_"));
    const mk = h("button", { class: "btn primary", html: icon("save") + "Сделать бэкап сейчас" });
    mk.onclick = () => act(mk, async () => { const r = await api("/api/db/backup", {}); toast("Бэкап начат — ход на странице «Сборка и деплой»", "ok"); watchJob(r.job.id, load); });
    const items = (st.backups || []).slice(0, 12).map((b, i) => h("div", { class: "hist-item", style: { animationDelay: i * 30 + "ms", cursor: "default" } },
      h("span", { html: icon("save") }), h("div", {}, h("div", { class: "mono small", text: b.name }), h("div", { class: "dim small", text: fmtDate(b.time) })),
      h("span", { class: "muted small", text: fmtBytes(b.size) }),
      h("button", { class: "btn sm", html: icon("restoreI") + "Восстановить", onclick: () => restoreDialog(b) })));
    backups.replaceChildren(h("div", { class: "card hud", style: { "--i": 0 } },
      h("div", { class: "row", style: { marginBottom: "12px" } }, mk, h("span", { class: "muted small", text: "mariadb-dump --single-transaction → pwp-local\\backups\\*.sql.gz (как бэкап на VPS)." }), h("span", { class: "sp" }),
        h("button", { class: "btn sm", html: icon("folder") + "Папка", onclick: e => act(e.currentTarget, () => api("/api/open", { what: "folder:backups" })) })),
      items.length ? h("div", { class: "hist" }, items) : h("div", { class: "muted", text: "Бэкапов ещё нет." }),
      restoreDbs.length ? h("div", { class: "notice info", style: { marginTop: "12px", marginBottom: 0 }, html: icon("info") + esc(`Восстановленные копии рядом с основной: ${restoreDbs.join(", ")}. Удалять базы панель не умеет нарочно — только вручную.`) }) : null));
  };
  const restoreDialog = async b => {
    const coreUp = (svcRows(store.status).find(s => s.id === "core") || {}).state === "up";
    const res = await modal((box, done) => {
      let target = "new";
      const conf = h("input", { class: "input", placeholder: "Введите pwp_core для подтверждения", style: { width: "100%", display: "none" } });
      const o1 = h("label", { class: "opt on" }, h("input", { type: "radio", name: "t", checked: true }), h("div", {}, h("b", { text: "В новую базу (безопасно)" }), h("small", { text: "Создаётся pwp_core_restore_<дата>. Основная база не меняется — можно сравнить и забрать нужное." })));
      const o2 = h("label", { class: "opt" }, h("input", { type: "radio", name: "t" }), h("div", {}, h("b", { text: "Заменить pwp_core" }), h("small", { text: "Таблицы из бэкапа перезапишут текущие. Перед этим панель сама сделает страховочный бэкап. Core-service должен быть остановлен." + (coreUp ? " Сейчас он работает!" : "") })));
      const pick = t => { target = t; o1.classList.toggle("on", t === "new"); o2.classList.toggle("on", t === "main"); conf.style.display = t === "main" ? "" : "none"; };
      o1.onclick = () => pick("new"); o2.onclick = () => pick("main");
      box.append(h("h3", { html: icon("restoreI") + "Восстановить бэкап" }), h("p", { class: "mono small", text: b.name }), o1, o2, conf,
        h("div", { class: "acts" }, h("button", { class: "btn ghost", onclick: () => done(null) }, "Отмена"),
          h("button", { class: "btn primary", onclick: () => done({ target, confirm: conf.value.trim() }) }, "Восстановить")));
    });
    if (!res) return;
    const r = await act(null, () => api("/api/db/restore", { name: b.name, target: res.target, confirm: res.confirm }));
    if (r && r.ok) { toast("Восстановление начато — ход на странице «Сборка и деплой»", "ok"); watchJob(r.job.id, load); }
  };
  const openTable = async name => {
    if (name !== curTable) Object.assign(view, { offset: 0, order: null, desc: false, col: "", q: "", reveal: false });
    curTable = name; renderList();
    viewer.innerHTML = '<div class="skel" style="height:26px;width:40%;margin-bottom:12px"></div><div class="skel" style="height:240px"></div>';
    let d;
    try {
      const qs = new URLSearchParams({ name, offset: view.offset, limit: view.limit, ...(view.order ? { order: view.order, desc: view.desc ? 1 : 0 } : {}), ...(view.col && view.q ? { col: view.col, q: view.q } : {}), ...(view.reveal ? { reveal: 1 } : {}) });
      d = await api("/api/db/table?" + qs);
    } catch (e) { viewer.innerHTML = ""; viewer.append(h("div", { class: "notice bad", html: icon("warn") + esc(e.message) })); return; }
    const colSel = h("select", { class: "input", style: { width: "180px" } }, h("option", { value: "", text: "колонка…" }), d.columns.map(c => h("option", { value: c.name, text: c.name })));
    colSel.value = view.col;
    const qIn = h("input", { class: "input", placeholder: "содержит…", value: view.q, style: { width: "200px" }, onkeydown: e => { if (e.key === "Enter") apply(); } });
    const apply = () => { view.col = colSel.value; view.q = qIn.value; view.offset = 0; openTable(name); };
    const masked = d.columns.some(c => c.masked);
    const revealable = d.columns.some(c => c.masked && !c.secret); // секреты (хэши, токены, коды) не показываются никогда
    const pages = Math.max(1, Math.ceil(d.total / d.limit)), page = Math.floor(d.offset / d.limit) + 1;
    const nav = (delta) => { view.offset = Math.max(0, Math.min((pages - 1) * d.limit, d.offset + delta * d.limit)); openTable(name); };
    const thead = h("tr", {}, d.columns.map(c => h("th", { title: c.type + (c.key ? " · " + c.key : ""), onclick: () => { view.desc = view.order === c.name ? !view.desc : false; view.order = c.name; openTable(name); } },
      h("span", { html: (c.masked ? icon("lock", "") : "") + esc(c.name) + (view.order === c.name ? (view.desc ? " ↓" : " ↑") : "") }), h("span", { class: "ty", text: c.type }))));
    const rows = d.rows.map((r, i) => h("tr", { style: { animationDelay: Math.min(i, 30) * 12 + "ms" } }, r.map((v, j) => h("td", {
      class: v === null ? "null" : d.columns[j].masked && (!view.reveal || d.columns[j].secret) ? "masked" : "", text: v === null ? "NULL" : v, title: v && v.length > 40 ? v.slice(0, 500) : null,
      ondblclick: () => v && modal((box, done) => box.append(h("h3", { text: d.columns[j].name }), h("pre", { class: "json", text: v }), h("div", { class: "acts" }, h("button", { class: "btn primary", onclick: () => done() }, "Закрыть"))), { wide: true }),
    }))));
    viewer.replaceChildren(
      h("div", { class: "row wrap", style: { marginBottom: "12px" } }, h("div", { class: "svc-name mono", text: name }), h("span", { class: "chip", text: `${d.total.toLocaleString("ru-RU")} строк` }), h("span", { class: "sp" }),
        colSel, qIn, h("button", { class: "btn sm", html: icon("search") + "Найти", onclick: apply }),
        revealable ? h("button", { class: "btn sm" + (view.reveal ? " danger" : ""), html: icon(view.reveal ? "lock" : "eye") + (view.reveal ? "Скрыть" : "Показать скрытое"), onclick: async () => {
          if (!view.reveal && !await confirmBox("Показать скрытые колонки?", "IP, HWID и почта игроков станут видны на экране, показ запишется в журнал панели. Пароли, токены и коды не показываются никогда. Не делайте этого при записи экрана или стриме.", "Показать", true)) return;
          view.reveal = !view.reveal; openTable(name);
        } }) : null),
      h("div", { class: "table-wrap", style: { maxHeight: "calc(100vh - 470px)", minHeight: "200px" } }, h("table", { class: "t" }, h("thead", {}, thead), h("tbody", {}, rows))),
      d.rows.length ? null : h("div", { class: "empty", text: "Нет строк" }),
      h("div", { class: "row", style: { marginTop: "10px" } }, h("span", { class: "muted small", text: `Строки ${d.total ? d.offset + 1 : 0}–${d.offset + d.rows.length} из ${d.total} · двойной щелчок — значение целиком${masked ? " · 🔒 — скрыто" : ""}` }), h("span", { class: "sp" }),
        h("select", { class: "input", style: { width: "90px", height: "28px" }, onchange: e => { view.limit = +e.target.value; view.offset = 0; openTable(name); } }, [25, 50, 100, 250].map(n => h("option", { value: n, text: n, selected: n === view.limit }))),
        h("button", { class: "btn sm icon", text: "‹", disabled: page <= 1, onclick: () => nav(-1) }), h("span", { class: "small mono", text: `${page} / ${pages}` }), h("button", { class: "btn sm icon", text: "›", disabled: page >= pages, onclick: () => nav(1) })));
  };
  load();
  const t = setInterval(() => { if (st && !st.up) load(); }, 5000);
  setCleanup(() => clearInterval(t));
};

function watchJob(id, then) {
  const tick = async () => {
    const j = (store.status && store.status.jobs || []).find(x => x.id === id);
    if (j && j.state !== "running") { toast(`${j.title}: ${j.state === "ok" ? "готово" : "ошибка — смотрите лог задачи"}`, j.state === "ok" ? "ok" : "bad"); if (then) then(); return; }
    setTimeout(tick, 1500);
  };
  setTimeout(tick, 1500);
}

// ============================== НАСТРОЙКИ
const SET_GROUPS = [
  ["server", "Сервер PWP", "shield"], ["balance", "Баланс PWP (Forge-TOML)", "sliders"], ["core", "Core-service", "core"], ["scheduler", "Планировщик", "clock"],
  ["props", "server.properties", "file"], ["mods", "Другие моды", "layers"],
];
RENDER.settings = (el, setCleanup) => {
  let files = [];
  let target = LS.get("setTarget", "lobby");
  let cur = null; // {meta, data, edits, mode, errors}
  const nav = h("div", { class: "set-nav" });
  const pane = h("div");
  el.append(h("div", { class: "set-layout" }, nav, pane));
  const tseg = h("div", { class: "seg-ctl", style: { width: "100%" } });
  for (const [t, label] of [["lobby", "Лобби"], ["template", "Шаблон матчей"]]) {
    tseg.append(h("button", { style: { flex: 1, justifyContent: "center" }, "data-t": t, text: label, onclick: () => { target = t; LS.set("setTarget", t); renderNav(); if (cur && cur.meta.target !== "local" && cur.meta.target !== "repo") { const twinId = cur.meta.id.replace(/^(\w+):(lobby|template)/, `$1:${t}`); const f = files.find(x => x.id === twinId); open(f ? f.id : null); } } }));
  }
  const modSearch = h("input", { class: "input", placeholder: "Найти мод…", style: { margin: "4px 0", width: "100%" }, oninput: () => renderNav() });
  const renderNav = () => {
    tseg.querySelectorAll("button").forEach(b => b.classList.toggle("on", b.dataset.t === target));
    const kids = [tseg];
    for (const [g, title, ic] of SET_GROUPS) {
      let list = files.filter(f => f.group === g && (f.target === target || f.target === "local" || f.target === "repo"));
      if (g === "mods") { const q = modSearch.value.trim().toLowerCase(); list = list.filter(f => !q || f.title.toLowerCase().includes(q)); }
      if (!list.length && g !== "mods") continue;
      kids.push(h("div", { class: "set-group", text: title }));
      if (g === "mods") kids.push(modSearch);
      for (const f of list) {
        kids.push(h("div", { class: "set-item" + (cur && cur.meta.id === f.id ? " on" : ""), onclick: () => guardLeave(() => open(f.id)) }, h("span", { html: icon(ic) }),
          h("div", { style: { minWidth: 0 } }, h("div", { class: "t", text: f.title + (f.exists ? "" : " · нет файла") }), h("div", { class: "d", text: f.desc }))));
      }
    }
    nav.replaceChildren(...kids);
  };
  const dirtyCount = () => cur ? (cur.mode === "raw" ? (cur.raw !== cur.data.raw ? 1 : 0) : Object.keys(cur.edits).length) : 0;
  const guardLeave = async fn => {
    if (dirtyCount() && !await confirmBox("Есть несохранённые изменения", "Уйти без сохранения? Изменения пропадут.", "Уйти", true)) return;
    fn();
  };
  const open = async id => {
    if (!id) { cur = null; pane.innerHTML = ""; pane.append(h("div", { class: "card hud" }, h("div", { class: "empty", html: icon("file") + "<div>Такого файла у выбранного сервера нет.</div>" }))); renderNav(); return; }
    LS.set("setFile", id);
    pane.innerHTML = '<div class="card"><div class="skel" style="height:28px;width:50%;margin-bottom:16px"></div><div class="skel" style="height:60px;margin-bottom:8px"></div><div class="skel" style="height:60px;margin-bottom:8px"></div><div class="skel" style="height:60px"></div></div>';
    let data;
    try { data = await api("/api/settings/get?id=" + encodeURIComponent(id)); } catch (e) { pane.innerHTML = ""; pane.append(h("div", { class: "notice bad", html: icon("warn") + esc(e.message) })); return; }
    cur = { meta: files.find(f => f.id === id) || { id, target: data.target }, data, edits: {}, errors: {}, mode: LS.get("setMode", "form") === "raw" ? "raw" : "form", raw: data.raw };
    renderNav(); renderPane();
  };
  const renderPane = () => {
    const d = cur.data;
    const search = h("input", { class: "input", placeholder: "Найти настройку…", style: { width: "220px" } });
    const modeSeg = h("div", { class: "seg-ctl" },
      h("button", { class: cur.mode === "form" ? "on" : "", html: icon("form") + "Форма", onclick: () => switchMode("form") }),
      h("button", { class: cur.mode === "raw" ? "on" : "", html: icon("code") + "Как текст", onclick: () => switchMode("raw") }));
    const histBtn = h("button", { class: "btn sm", html: icon("history") + "История", onclick: () => history() });
    const explBtn = h("button", { class: "btn sm icon", title: "Показать в проводнике", html: icon("folder"), onclick: e => act(e.currentTarget, () => api("/api/open", { what: "settings:" + d.id })) });
    const headEl = h("div", { class: "set-head" }, h("div", { style: { flex: 1, minWidth: 0 } }, h("h2", { text: d.title + (d.target === "lobby" ? " · лобби" : d.target === "template" ? " · шаблон матчей" : "") }), h("div", { class: "set-path", text: d.path })),
      cur.mode === "form" ? search : null, modeSeg, histBtn, explBtn);
    const notes = [];
    if (!d.exists) notes.push(h("div", { class: "notice info", html: icon("info") + esc(d.fromExample ? "Файла ещё нет — показан пример config.example.json. «Сохранить» создаст файл." : "Файла ещё нет. Сервер создаст его сам при запуске; «Сохранить» создаст его сразу с этими значениями.") }));
    if (d.parseError) notes.push(h("div", { class: "notice bad", html: icon("warn") + esc("Файл не разобран: " + d.parseError + ". Исправьте в режиме «Как текст».") }));
    if (d.id.startsWith("toml:")) notes.push(h("div", { class: "notice info", html: icon("info") + "Forge следит за файлом: большинство значений применяются на лету, остальное — после перезапуска сервера." }));
    if (d.id === "scheduler") notes.push(h("div", { class: "notice", html: icon("warn") + "Планировщик выполняет «Команду запуска/остановки» по расписанию. Проверьте их, прежде чем запускать его на этой машине." }));
    if (d.comment) notes.push(h("div", { class: "notice info", html: icon("info") + esc(d.comment) }));
    const content = h("div");
    const twinChk = d.twin ? h("label", { class: "check" }, h("input", { type: "checkbox", checked: LS.get("twin", true), onchange: e => LS.set("twin", e.target.checked) }), h("span", { class: "box" }), h("span", { text: "И в " + (d.target === "lobby" ? "шаблон матчей" : "лобби") })) : null;
    const countEl = h("b");
    const saveBtn = h("button", { class: "btn primary", html: icon("save") + "Сохранить" });
    const bar = h("div", { class: "savebar" }, h("span", { html: icon("warn") }), h("span", {}, "Изменено: ", countEl), h("span", { class: "sp" }), twinChk,
      h("button", { class: "btn ghost", text: "Отменить", onclick: () => { cur.edits = {}; cur.errors = {}; cur.raw = d.raw; renderPane(); } }), saveBtn);
    const refreshBar = () => { const n = dirtyCount(); countEl.textContent = cur.mode === "raw" ? "текст" : `${n} ${plural(n, "поле", "поля", "полей")}`; bar.classList.toggle("show", n > 0); };
    cur.refreshBar = refreshBar;
    saveBtn.onclick = () => act(saveBtn, async () => {
      const body = { id: d.id, twin: !!(twinChk && twinChk.querySelector("input").checked) };
      if (cur.mode === "raw") body.raw = cur.raw; else body.values = cur.edits;
      const r = await api("/api/settings/save", body);
      if (!r.ok) { cur.errors = r.errors || {}; toast(r.error || "Не сохранено", "bad"); if (cur.mode === "form") renderForm(content, search.value); return; }
      toast(r.message, "ok");
      await reloadList();
      open(d.id);
    });
    pane.replaceChildren(headEl, ...notes, content, bar);
    if (cur.mode === "raw") {
      const ta = h("textarea", { class: "input raw-editor", spellcheck: "false" });
      ta.value = cur.raw;
      ta.oninput = () => { cur.raw = ta.value; refreshBar(); };
      ta.onkeydown = e => { if (e.key === "Tab") { e.preventDefault(); const s = ta.selectionStart; ta.setRangeText("    ", s, ta.selectionEnd, "end"); cur.raw = ta.value; refreshBar(); } };
      content.append(h("div", { class: "notice info", html: icon("lock") + "Секреты (пароли, ключи, токены) показаны как «скрыто» — оставьте так, и при записи останется прежнее значение. Перед записью файл проверяется и копируется в историю." }), ta);
    } else {
      search.oninput = () => renderForm(content, search.value);
      renderForm(content, "");
    }
    refreshBar();
  };
  const switchMode = m => {
    if (m === cur.mode) return;
    if (dirtyCount()) { toast("Сначала сохраните или отмените изменения", "bad"); return; }
    cur.mode = m; LS.set("setMode", m); renderPane();
  };
  const renderForm = (content, q) => {
    q = (q || "").trim().toLowerCase();
    const groups = new Map();
    const sections = cur.data.sections || {};
    for (const f of cur.data.fields) {
      if (q && !(`${f.label} ${f.path} ${f.hint || ""} ${(f.orig || []).join(" ")}`.toLowerCase().includes(q))) continue;
      const g = f.group || "";
      if (!groups.has(g)) groups.set(g, []);
      groups.get(g).push(f);
    }
    const kids = [];
    let i = 0;
    for (const [g, list] of groups) {
      const sec = sections[g];
      const title = sec ? sec.label : (g || "Основное");
      kids.push(h("div", { class: "card hud field-group", style: { "--i": i++ } }, h("div", { class: "card-title", html: esc(title) + (sec && sec.hint ? `<span class="sp"></span><span class="dim" style="text-transform:none;letter-spacing:0">${esc(sec.hint)}</span>` : "") }), list.map(fieldRow)));
    }
    if (!kids.length) kids.push(h("div", { class: "empty", html: icon("search") + "<div>Ничего не найдено</div>" }));
    content.replaceChildren(...kids);
  };
  const fieldRow = f => {
    const has = Object.prototype.hasOwnProperty.call(cur.edits, f.path);
    const val = has ? cur.edits[f.path] : f.value;
    const row = h("div", { class: "field" + (has ? " dirty" : "") + (cur.errors[f.path] ? " bad" : "") + (f.type === "schedule" ? " wide" : "") });
    const set = v => {
      const same = JSON.stringify(v) === JSON.stringify(f.value);
      if (same) delete cur.edits[f.path]; else cur.edits[f.path] = v;
      delete cur.errors[f.path];
      row.classList.toggle("dirty", !same); row.classList.remove("bad");
      const e = row.querySelector(".err"); if (e) e.remove();
      const local = validateLocal(f, v);
      if (local) { row.classList.add("bad"); row.querySelector(".lbl-box").append(h("div", { class: "err", text: local })); }
      cur.refreshBar();
    };
    const range = f.min != null && f.max != null ? `${f.min} … ${f.max}` : f.min != null ? `≥ ${f.min}` : f.max != null ? `≤ ${f.max}` : "";
    const lbl = h("div", { class: "lbl-box" }, h("div", { class: "lbl" }, f.label, f.missing ? h("span", { class: "chip", style: { height: "18px", fontSize: "10px" }, text: "нет в файле" }) : null),
      h("div", { class: "key", text: f.path + (range ? "  ·  " + range : "") }),
      f.hint ? h("div", { class: "hint", text: f.hint }) : null,
      f.orig && f.orig.length && !f.hint ? h("div", { class: "hint", text: f.orig.join(" ") }) : f.orig && f.orig.length ? h("div", { class: "orig", text: f.orig.join(" ") }) : null,
      cur.errors[f.path] ? h("div", { class: "err", text: cur.errors[f.path] }) : null);
    row.append(lbl, h("div", { class: "ctl" }, control(f, val, set)));
    return row;
  };
  const control = (f, val, set) => {
    if (f.readonly || f.type === "raw") return h("div", { class: "mono small dim ellip", title: String(val), text: String(val) + "  (правка — «Как текст»)" });
    switch (f.type) {
      case "bool": {
        const inp = h("input", { type: "checkbox", checked: !!val, onchange: e => set(e.target.checked) });
        return h("label", { class: "tog" }, inp, h("span", { class: "switch" }, h("i")));
      }
      case "enum": return h("select", { class: "input", onchange: e => set(e.target.value) }, (val != null && !f.options.find(o => o[0] === val) ? [[val, val]] : []).concat(f.options).map(([v, t]) => h("option", { value: v, text: t, selected: v === val })));
      case "int": case "float": {
        const num = h("input", { class: "input", type: "number", step: f.type === "int" ? "1" : "any", value: val ?? "", oninput: e => { const v = e.target.value === "" ? null : Number(e.target.value); set(v); if (sl) syncSlider(v); } });
        let sl = null;
        const syncSlider = v => { if (!sl) return; sl.value = v; sl.style.setProperty("--p", ((v - f.min) / (f.max - f.min) * 100) + "%"); };
        if (f.min != null && f.max != null && f.max - f.min <= 100000 && f.max > f.min) {
          const step = f.type === "int" ? (f.max - f.min > 2000 ? Math.round((f.max - f.min) / 1000) : 1) : (f.max - f.min) / 200;
          sl = h("input", { type: "range", min: f.min, max: f.max, step, oninput: e => { const v = f.type === "int" ? Math.round(+e.target.value) : +(+e.target.value).toFixed(3); num.value = v; set(v); syncSlider(v); } });
          syncSlider(val ?? f.min);
          return h("div", { class: "range-pair" }, h("div", {}, sl, h("div", { class: "range-meta" }, h("span", { text: f.min }), h("span", { text: f.max }))), num);
        }
        return num;
      }
      case "time": return h("input", { class: "input", type: "time", value: val || "", style: { width: "130px" }, oninput: e => set(e.target.value) });
      case "secret": {
        const box = h("div", { class: "secret" });
        const show = () => box.replaceChildren(h("span", { class: "lock", html: icon("lock") + (f.isSet ? "задано · скрыто" : "не задано") }),
          h("button", { class: "btn sm", text: f.isSet ? "Заменить…" : "Задать…", onclick: () => {
            const inp = h("input", { class: "input", type: "password", placeholder: "Новое значение", autocomplete: "new-password", oninput: e => set(e.target.value || null) });
            box.replaceChildren(inp, h("button", { class: "btn sm icon", title: "Не менять", html: icon("x"), onclick: () => { set(null); delete cur.edits[f.path]; show(); cur.refreshBar(); } }));
            inp.focus();
          } }));
        show();
        return box;
      }
      case "list": {
        const items = Array.isArray(val) ? val.slice() : [];
        const box = h("div", { class: "chips" });
        const inp = h("input", { placeholder: "добавить…", onkeydown: e => { if ((e.key === "Enter" || e.key === ",") && inp.value.trim()) { e.preventDefault(); items.push(inp.value.trim()); inp.value = ""; set(items.slice()); draw(); } else if (e.key === "Backspace" && !inp.value && items.length) { items.pop(); set(items.slice()); draw(); } } });
        const draw = () => { box.replaceChildren(...items.map((it, i) => h("span", { class: "chip-x" }, it, h("button", { text: "×", onclick: () => { items.splice(i, 1); set(items.slice()); draw(); } }))), inp); };
        draw();
        return box;
      }
      case "schedule": {
        const days = [["monday", "Пн"], ["tuesday", "Вт"], ["wednesday", "Ср"], ["thursday", "Чт"], ["friday", "Пт"], ["saturday", "Сб"], ["sunday", "Вс"]];
        const sch = JSON.parse(JSON.stringify(val || {}));
        const box = h("div", { class: "sched" });
        const draw = () => box.replaceChildren(...days.map(([d, t]) => {
          const wins = sch[d] = sch[d] || [];
          return h("div", { class: "sched-day" }, h("b", { text: t }), h("div", { class: "sched-wins" }, wins.length ? wins.map((w, i) => h("span", { class: "sched-win" },
            h("input", { type: "time", value: w.start, oninput: e => { w.start = e.target.value; set(JSON.parse(JSON.stringify(sch))); } }), "—",
            h("input", { type: "time", value: w.end, oninput: e => { w.end = e.target.value; set(JSON.parse(JSON.stringify(sch))); } }),
            h("button", { html: icon("x"), title: "Убрать окно", onclick: () => { wins.splice(i, 1); set(JSON.parse(JSON.stringify(sch))); draw(); } }))) : h("span", { class: "dim small", text: "выходной" })),
            h("button", { class: "btn sm icon", title: "Добавить окно", html: icon("plus"), onclick: () => { wins.push({ start: "19:00", end: "23:00" }); set(JSON.parse(JSON.stringify(sch))); draw(); } }));
        }));
        draw();
        return box;
      }
      default: return h("input", { class: "input", value: val ?? "", oninput: e => set(e.target.value) });
    }
  };
  const validateLocal = (f, v) => {
    if (f.type === "int" || f.type === "float") {
      if (v == null || Number.isNaN(v)) return "нужно число";
      if (f.type === "int" && !Number.isInteger(v)) return "нужно целое число";
      if (f.min != null && v < f.min) return `не меньше ${f.min}`;
      if (f.max != null && v > f.max) return `не больше ${f.max}`;
    }
    if (f.type === "time" && v && !/^([01]?\d|2[0-3]):[0-5]\d$/.test(v)) return "время ЧЧ:ММ";
    return null;
  };
  const history = async () => {
    let list;
    try { list = await api("/api/settings/backups?id=" + encodeURIComponent(cur.data.id)); } catch (e) { toast(e.message, "bad"); return; }
    const pick = await modal((box, done) => {
      box.append(h("h3", { html: icon("history") + "История файла" }), h("p", { text: "Копия делается перед каждой записью из панели. Восстановление тоже сначала сохраняет текущую версию." }),
        list.length ? h("div", { class: "hist" }, list.slice(0, 30).map(b => h("div", { class: "hist-item", style: { cursor: "default" } }, h("span", { html: icon("file") }),
          h("div", {}, h("div", { class: "small", text: fmtDate(b.time) }), h("div", { class: "dim small mono", text: b.name })), h("span", { class: "muted small", text: fmtBytes(b.size) }),
          h("button", { class: "btn sm", html: icon("restoreI") + "Вернуть", onclick: () => done(b.name) })))) : h("div", { class: "muted", text: "Копий пока нет — файл ещё не меняли из панели." }),
        h("div", { class: "acts" }, h("button", { class: "btn ghost", onclick: () => done(null) }, "Закрыть")));
    });
    if (!pick) return;
    const r = await act(null, () => api("/api/settings/restore", { id: cur.data.id, name: pick }));
    if (r && r.ok) { toast(r.message, "ok"); open(cur.data.id); }
  };
  const reloadList = async () => { try { files = await api("/api/settings/list"); } catch (e) { toast(e.message, "bad"); } };
  (async () => {
    await reloadList();
    const want = LS.get("setFile", "server:lobby");
    const f = files.find(x => x.id === want) || files.find(x => x.id === "server:" + target);
    if (f && (f.target === "lobby" || f.target === "template")) target = f.target;
    renderNav();
    if (f) open(f.id);
  })();
  setCleanup(() => {});
};
function plural(n, a, b, c) { const m = n % 10, mm = n % 100; return m === 1 && mm !== 11 ? a : m >= 2 && m <= 4 && (mm < 10 || mm >= 20) ? b : c; }

// ============================== СБОРКА И ДЕПЛОЙ
RENDER.build = (el, setCleanup) => {
  let defs = [], standTargets = [], selected = null;
  const seenJobs = new Set();
  const groupsEl = h("div");
  const hist = h("div", { class: "hist" });
  const logHost = h("div", { class: "job-log" });
  let logView = null;
  el.append(groupsEl, h("div", { class: "section-title", text: "Задачи" }), h("div", { class: "grid", style: { gridTemplateColumns: "minmax(280px, 380px) minmax(0, 1fr)" } },
    h("div", { class: "card hud" }, hist), h("div", {}, logHost)));
  const cards = new Map();
  const runJob = async (d, opts, btn) => {
    let r = await act(btn, () => api("/api/jobs/run", { kind: d.id, opts }));
    if (r && r.live) {
      if (!await confirmBox("Это живой сервер", "Среди папок — Desktop\\PWP-Server, на нём играют. Старые jar уйдут в mods_backup_<дата>, сервер подхватит новые после перезапуска. Точно деплоить туда?", "Деплоить на живой", true)) return;
      r = await act(btn, () => api("/api/jobs/run", { kind: d.id, opts: { ...opts, live_ok: true } }));
    }
    if (r && r.ok) { toast(`${d.title}: начато`, "ok"); showLog(r.job.id); }
    else if (r) report(r);
  };
  const jobCard = (d, i) => {
    const opts = {};
    const optEls = (d.opts || []).map(o => {
      if (o.type === "bool") {
        opts[o.id] = LS.get(`job.${d.id}.${o.id}`, o.default);
        return h("label", { class: "check" }, h("input", { type: "checkbox", checked: opts[o.id], onchange: e => { opts[o.id] = e.target.checked; LS.set(`job.${d.id}.${o.id}`, e.target.checked); } }), h("span", { class: "box" }), h("span", { text: o.label }));
      }
      if (o.type === "paths") {
        opts[o.id] = LS.get(`job.${d.id}.${o.id}`, standTargets);
        const ta = h("textarea", { class: "input", rows: 2, spellcheck: "false", style: { fontSize: "12px" }, oninput: e => { opts[o.id] = e.target.value.split(/\r?\n/).map(s => s.trim()).filter(Boolean); LS.set(`job.${d.id}.${o.id}`, opts[o.id]); } });
        ta.value = opts[o.id].join("\n");
        return h("div", {}, h("div", { class: "muted small", style: { marginBottom: "4px" }, text: o.label + " — по одной на строку" }), ta,
          h("button", { class: "btn sm ghost", style: { marginTop: "6px" }, text: "Вернуть папки стенда", onclick: () => { opts[o.id] = standTargets.slice(); ta.value = standTargets.join("\n"); LS.set(`job.${d.id}.${o.id}`, opts[o.id]); } }));
      }
      return null;
    });
    const runBtn = h("button", { class: "btn " + (d.accent ? "primary" : ""), html: icon("play") + "Запустить" });
    runBtn.onclick = () => runJob(d, opts, runBtn);
    const prog = h("div", { class: "prog", style: { display: "none" } }, h("i"));
    const step = h("div", { class: "muted small ellip", style: { minHeight: "18px" } });
    const cancel = h("button", { class: "btn sm danger", html: icon("x") + "Отменить", style: { display: "none" } });
    const logBtn = h("button", { class: "btn sm", html: icon("terminal") + "Лог", style: { display: "none" } });
    const card = h("div", { class: "card hud hover job" + (d.accent ? " accent" : ""), style: { "--i": i } },
      h("div", { class: "job-head" }, h("div", { class: "job-ico", html: icon(d.icon) }), h("div", { style: { minWidth: 0 } }, h("div", { class: "job-title", text: d.title }), h("div", { class: "job-desc", text: d.desc }))),
      optEls.length ? h("div", { class: "job-opts" }, optEls) : null, prog, step, h("div", { class: "job-foot" }, runBtn, cancel, logBtn));
    cards.set(d.id, { card, runBtn, prog, step, cancel, logBtn });
    return card;
  };
  const renderHist = st => {
    const jobs = (st && st.jobs) || [];
    for (const [kind, c] of cards) {
      const j = jobs.find(x => x.kind === kind && x.state === "running");
      c.runBtn.disabled = !!j;
      c.prog.style.display = j ? "" : "none";
      c.cancel.style.display = j ? "" : "none";
      c.logBtn.style.display = j ? "" : "none";
      if (j) {
        const det = j.progress != null;
        c.prog.className = "prog stripes" + (det ? "" : " ind");
        c.prog.firstChild.style.width = det ? Math.round(j.progress * 100) + "%" : "";
        c.step.textContent = `${fmtDur((Date.now() - j.started) / 1000)} · ${j.step || "идёт…"}${j.tasks ? ` · задач Gradle: ${j.tasks}` : ""}`;
        c.cancel.onclick = async () => { if (await confirmBox("Отменить задачу?", "Процесс будет остановлен. Недособранное останется как есть.", "Отменить задачу", true)) report(await act(c.cancel, () => api("/api/jobs/cancel", { id: j.id }))); };
        c.logBtn.onclick = () => showLog(j.id);
      } else {
        const last = jobs.find(x => x.kind === kind);
        c.step.innerHTML = last ? `<span class="chip st-${last.state === "ok" ? "ok" : last.state === "fail" ? "fail" : "down"}" style="height:20px"><span class="dot"></span>${last.state === "ok" ? "готово" : last.state === "fail" ? "ошибка" : "отменено"}</span> <span class="dim">${fmtDate(last.started)}</span>` : "";
      }
    }
    const fresh = id => { const f = !seenJobs.has(id); seenJobs.add(id); return f; };
    hist.replaceChildren(...(jobs.length ? jobs.map((j, i) => h("div", { class: "hist-item" + (selected === j.id ? " on" : "") + (fresh(j.id) ? "" : " noanim"), style: { animationDelay: Math.min(i, 10) * 25 + "ms" }, onclick: () => showLog(j.id) },
      h("span", { class: "chip st-" + (j.state === "running" ? "starting" : j.state === "ok" ? "ok" : j.state === "fail" ? "fail" : "down"), style: { height: "20px", padding: "0 8px" }, html: '<span class="dot"></span>' }),
      h("div", { style: { minWidth: 0 } }, h("div", { class: "small ellip", text: j.title }), h("div", { class: "dim small ellip", text: j.state === "running" ? (j.step || "идёт…") : (j.step || "") })),
      h("span", { class: "dim small mono", text: j.ended ? fmtDur((j.ended - j.started) / 1000) : fmtDur((Date.now() - j.started) / 1000) }),
      h("span", { class: "dim small", text: fmtTime(j.started) }))) : [h("div", { class: "muted", text: "Задач ещё не было." })]));
  };
  const showLog = id => {
    selected = id;
    if (!logView) {
      logView = new LogView({ src: "job:" + id, compact: true });
      logView.el.style.height = "100%";
      logHost.append(logView.el);
      logView.start();
    } else logView.setSrc("job:" + id);
    api("/api/logsources").then(s => { store.sources = s; logView.fillSelect(); }).catch(() => logView.fillSelect());
    renderHist(store.status);
    logHost.scrollIntoView({ behavior: "smooth", block: "nearest" });
  };
  (async () => {
    let r;
    try { r = await api("/api/jobs"); } catch (e) { toast(e.message, "bad"); return; }
    defs = r.defs; standTargets = r.standTargets;
    const groups = {};
    defs.forEach(d => (groups[d.group] = groups[d.group] || []).push(d));
    let i = 0;
    for (const [g, list] of Object.entries(groups)) {
      groupsEl.append(h("div", { class: "section-title", text: g }), h("div", { class: "grid g-3" }, list.map(d => jobCard(d, i++))));
    }
    renderHist(store.status);
    const running = (store.status && store.status.jobs || []).find(j => j.state === "running");
    const arg = takeArg("build");
    if (arg && arg.job) showLog(arg.job); else if (running) showLog(running.id); else if (store.status && store.status.jobs && store.status.jobs[0]) showLog(store.status.jobs[0].id);
  })();
  const off = onStatus(renderHist);
  setCleanup(() => { off(); if (logView) logView.stop(); });
};

// ------------------------------------------------------------------ запуск
function initChrome() {
  hydrateIcons();
  const clock = () => { $("#clock").textContent = new Date().toLocaleTimeString("ru-RU", { hour: "2-digit", minute: "2-digit" }); };
  clock(); setInterval(clock, 10000);
  $("#autoToggle").addEventListener("change", e => act(null, async () => { const r = await api("/api/auto", { on: e.target.checked }); toast(r.auto ? "Авто включено: упавшее поднимется само" : "Авто выключено", "ok"); }));
  $("#startAllBtn").addEventListener("click", e => act(e.currentTarget, async () => { report(await api("/api/all", { action: "start", bots: true })); }));
  $("#stopAllBtn").addEventListener("click", async e => {
    if (!await confirmBox("Остановить весь стенд?", "Матчи, боты, лобби (с сохранением мира), core и база — по очереди. Авто выключится.", "Остановить всё", true)) return;
    act(e.currentTarget, async () => { report(await api("/api/all", { action: "stop" })); });
  });
  $("#quitBtn").addEventListener("click", async () => {
    if (!await confirmBox("Закрыть панель?", "Серверы, которые сейчас работают, продолжат работать. Открыть панель снова — ярлык «PWP Панель».", "Закрыть")) return;
    try { await api("/api/quit", {}); } catch { /* сервер уже вышел */ }
    window.close();
    document.body.innerHTML = '<div class="empty" style="margin:auto">Панель закрыта. Окно можно закрыть.</div>';
  });
}
initChrome();
buildNav();
loadSources();
pollStatus();
