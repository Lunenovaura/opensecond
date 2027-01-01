const LITE = document.body.hasAttribute("data-lite");
// Page de dons du projet (Ko-fi). Laisser vide pour masquer la carte « Soutenir le projet ».
const DONATE_URL = "https://ko-fi.com/opensecond";

// ---------- thème ----------
function getTheme() { try { return localStorage.getItem("theme") || "auto"; } catch (e) { return "auto"; } }
function applyTheme(t) {
  if (t === "light" || t === "dark") document.documentElement.dataset.theme = t;
  else delete document.documentElement.dataset.theme;
  const light = t === "light" || (t === "auto" && matchMedia("(prefers-color-scheme: light)").matches);
  const m = document.querySelector('meta[name="theme-color"]'); if (m) m.content = light ? "#ffffff" : "#0f1012";
  document.querySelectorAll("[data-theme-v]").forEach((b) => b.classList.toggle("on", b.dataset.themeV === t));
}
applyTheme(getTheme());
matchMedia("(prefers-color-scheme: light)").addEventListener?.("change", () => applyTheme(getTheme()));
document.addEventListener("click", (e) => {
  const b = e.target.closest("[data-theme-v]"); if (!b) return;
  try { localStorage.setItem("theme", b.dataset.themeV); } catch (err) {}
  applyTheme(b.dataset.themeV);
});

"use strict";
const $ = (s, root = document) => root.querySelector(s);
const $$ = (s, root = document) => [...root.querySelectorAll(s)];

const MOIS_L = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre"];
const MOIS_C = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."];
const JOURS_L = ["dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi"];
const JOURS_C = ["dim.", "lun.", "mar.", "mer.", "jeu.", "ven.", "sam."];
const SIZES = { petite: 0.04, moyenne: 0.06, grande: 0.085 };

const state = {
  me: null, month: null, clips: new Map(), playerDay: null,
  add: { file: null, rotation: 0, duration: 1 },
  exp: { prefs: null, type: "annee", clips: [], playing: false, index: 0, fonts: [], defaultFont: "", music: [] },
  filmTimer: null,
};

// ---------------------------------------------------------------- utilitaires
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
async function api(path, opts = {}) {
  const headers = { "X-Requested-With": "une-seconde", ...(opts.headers || {}) };
  const res = await fetch(path, { credentials: "same-origin", ...opts, headers });
  if (res.status === 401) { showLogin(); throw new Error("Non connecté"); }
  const data = res.headers.get("content-type")?.includes("json") ? await res.json() : null;
  if (!res.ok) throw new Error(data?.detail || `Erreur ${res.status}`);
  return data;
}
const json = (method, body) => ({ method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
const pad = (n) => String(n).padStart(2, "0");
const iso = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const parseIso = (s) => { const [y, m, d] = s.split("-").map(Number); return new Date(y, m - 1, d); };
const lastDay = (y, m) => new Date(y, m, 0).getDate();
const dayLabel = (s) => { const d = parseIso(s); return `${JOURS_L[d.getDay()]} ${d.getDate()} ${MOIS_L[d.getMonth()]}`; };
const monthLabel = (ym) => { const [y, m] = ym.split("-").map(Number); return `${MOIS_L[m - 1]} ${y}`; };
const fmtSec = (n) => `${(+n).toFixed(1).replace(".", ",").replace(",0", "")} s`;
const fmtSize = (b) => (!b ? "0 Ko" : b > 1e6 ? `${(b / 1e6).toFixed(1).replace(".", ",")} Mo` : `${Math.max(1, Math.round(b / 1e3))} Ko`);
const plural = (n, w) => `${n} ${w}${n > 1 ? "s" : ""}`;
function dateText(s, fmt) {
  const d = parseIso(s);
  if (fmt === "numerique") return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}`;
  if (fmt === "long") return `${JOURS_L[d.getDay()]} ${d.getDate()} ${MOIS_L[d.getMonth()]} ${d.getFullYear()}`;
  if (fmt === "jour-mois") return `${d.getDate()} ${MOIS_L[d.getMonth()]}`;
  return `${JOURS_C[d.getDay()]} ${d.getDate()} ${MOIS_C[d.getMonth()]} ${d.getFullYear()}`;
}
function toast(msg, ms = 3200) {
  const t = $("#toast");
  t.textContent = msg;
  t.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { t.hidden = true; }, ms);
}
function bindChips(container, onPick) {
  $$("button", container).forEach((b) => b.addEventListener("click", () => {
    $$("button", container).forEach((x) => x.classList.toggle("on", x === b));
    onPick(b.dataset.v);
  }));
}
const setChip = (container, v) => $$("button", container).forEach((x) => x.classList.toggle("on", x.dataset.v === String(v)));

// ---------------------------------------------------------------- connexion, installation, invitations
const XRW = { "X-Requested-With": "une-seconde" };
async function postJSON(path, body) {
  const res = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json", ...XRW }, body: JSON.stringify(body) });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.detail || `Erreur ${res.status}`);
  return data;
}
const AUTH = {
  login: { title: "OpenSecond", intro: "One second a day. Yours forever." },
  setup: { title: "Bienvenue 👋", intro: "Première installation : crée le compte administrateur. Le code d'installation est affiché dans les logs du conteneur." },
  register: { title: "Tu es invité·e 🎬", intro: "Crée ton compte pour commencer ton journal vidéo." },
  reset: { title: "Nouveau mot de passe", intro: "" },
};
let authToken = "";
function showAuth(mode, extra = "") {
  $("#app").hidden = true;
  $("#view-login").hidden = false;
  $$(".auth-form").forEach((f) => { f.hidden = f.dataset.mode !== mode; });
  $("#auth-title").textContent = AUTH[mode].title;
  $("#auth-intro").textContent = extra || AUTH[mode].intro;
  $("#auth-intro").hidden = !$("#auth-intro").textContent;
  $("#auth-back").hidden = mode === "login" || mode === "setup";
  $("#login-error").textContent = "";
}
async function showLogin() {
  try {
    const s = await (await fetch("/api/setup")).json();
    showAuth(s.needed ? "setup" : "login");
  } catch (_) { showAuth("login"); }
}
function goHome() { history.replaceState(null, "", "#/"); }
async function afterAuth() { state.exp.prefs = null; goHome(); await boot(); }
function samePasswords(f) {
  if (f.password.value !== f.password2.value) throw new Error("Les deux mots de passe ne sont pas identiques");
}
$("#login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = e.target;
  try { await postJSON("/api/login", { username: f.username.value, password: f.password.value }); await afterAuth(); }
  catch (err) { $("#login-error").textContent = err.message; }
});
$("#setup-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = e.target;
  try {
    samePasswords(f);
    await postJSON("/api/setup", { code: f.code.value, username: f.username.value, password: f.password.value });
    await afterAuth();
    toast("🎉 Compte administrateur créé ! Invite d'autres personnes depuis les Réglages.", 5000);
  } catch (err) { $("#login-error").textContent = err.message; }
});
$("#register-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = e.target;
  try {
    samePasswords(f);
    await postJSON("/api/register", { token: authToken, username: f.username.value, password: f.password.value });
    await afterAuth();
    toast("🎉 Compte créé, bienvenue !");
  } catch (err) { $("#login-error").textContent = err.message; }
});
$("#reset-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const f = e.target;
  try {
    samePasswords(f);
    await postJSON("/api/reset", { token: authToken, password: f.password.value });
    await afterAuth();
    toast("Mot de passe changé ✓");
  } catch (err) { $("#login-error").textContent = err.message; }
});
$("#auth-back").addEventListener("click", () => { goHome(); showLogin(); });
$("#logout").addEventListener("click", async () => { await fetch("/api/logout", { method: "POST", headers: XRW }); state.me = null; showLogin(); });
$("#logout-all").addEventListener("click", async () => {
  if (!confirm("Déconnecter ce compte de tous les appareils (téléphone, PC…) ?")) return;
  await fetch("/api/logout-all", { method: "POST", headers: XRW });
  state.me = null;
  showLogin();
});
async function handleTokenLink() {
  const m = location.hash.match(/^#\/(invitation|reinitialiser)\/([\w-]+)$/);
  if (!m) return false;
  const kind = m[1] === "invitation" ? "invite" : "reset";
  authToken = m[2];
  try {
    const t = await postJSON("/api/token", { token: authToken, kind });
    if (kind === "invite") showAuth("register", t.role === "admin" ? "Tu es invité·e en tant qu'administrateur. Crée ton compte." : "");
    else showAuth("reset", `Choisis un nouveau mot de passe pour le compte « ${t.username} ».`);
  } catch (err) {
    showAuth("login");
    $("#login-error").textContent = err.message;
    $("#auth-back").hidden = true;
  }
  return true;
}

// ---------------------------------------------------------------- série / motivation
async function refreshMe() {
  const me = await api("/api/me");
  state.me = me;
  if (!me.onboarded && !LITE) setTimeout(() => { if (!$("#onboard").open) openOnboarding(); }, 0);
  $("#hello").textContent = me.user.charAt(0).toUpperCase() + me.user.slice(1);
  $("#admin-card").hidden = me.role !== "admin";
  $("#pill-streak").textContent = me.streak;
  $("#flame-pill").classList.toggle("cold", me.streak === 0);
  $("#stat-streak").textContent = me.streak;
  $("#stat-streak-unit").textContent = me.streak > 1 ? "jours d'affilée" : "jour d'affilée";
  $("#stat-best").textContent = me.best_streak;
  $("#stat-total").textContent = me.total;
  $("#streak-card").classList.toggle("cold", me.streak === 0);
  const next = me.milestones.find((m) => m > me.streak) || me.streak + 100;
  const prev = [...me.milestones].reverse().find((m) => m <= me.streak) || 0;
  $("#milestone-fill").style.width = `${Math.round(((me.streak - prev) / (next - prev)) * 100)}%`;
  $("#milestone-label").textContent = `prochain palier : ${next} j`;

  const alert = $("#alert-today");
  alert.hidden = me.today_done;
  if (!me.today_done) {
    const late = new Date().getHours() >= 18;
    alert.classList.toggle("danger", me.streak > 0 && late);
    $("#alert-title").textContent = me.streak > 0 ? `🔥 Série en danger : ${plural(me.streak, "jour")}` : "Ta seconde d'aujourd'hui manque";
    $("#alert-text").textContent = me.streak > 0 ? "Ajoute ta seconde avant minuit pour la garder." : "Commence une nouvelle série dès aujourd'hui.";
  }
}

// ---------------------------------------------------------------- navigation
const VIEWS = { calendar: "#view-calendar", add: "#view-add", export: "#view-export", settings: "#view-settings" };
function route() {
  if (!state.me) return;
  const [path, query] = location.hash.replace(/^#/, "").split("?");
  const params = new URLSearchParams(query || "");
  let name = { "/ajouter": "add", "/modifier": "add", "/exporter": "export", "/reglages": "settings" }[path] || "calendar";
  if (LITE && (name === "add" || name === "export")) name = "calendar";
  Object.entries(VIEWS).forEach(([k, sel]) => { $(sel).hidden = k !== name; });
  $$(".tabbar a").forEach((a) => a.classList.toggle("active", a.dataset.tab === name));
  $("#fab").hidden = LITE || name !== "calendar";
  clearInterval(state.filmTimer);
  stopPreview();
  if (name === "calendar") renderCalendar();
  if (name === "add") (path === "/modifier" ? openEdit : openAdd)(params.get("jour") || state.me.today);
  if (name === "export") openExport();
  if (name === "settings") loadSettings();
  window.scrollTo(0, 0);
}
window.addEventListener("hashchange", route);
document.addEventListener("click", (e) => {
  const go = e.target.closest("[data-go]");
  if (go) location.hash = go.dataset.go;
});

// ---------------------------------------------------------------- agenda
async function renderCalendar() {
  if (LITE) await loadLiteProjects();
  const ym = state.month;
  const [y, m] = ym.split("-").map(Number);
  $("#month-title").textContent = monthLabel(ym);
  const list = await api(`/api/clips?start=${ym}-01&end=${ym}-${lastDay(y, m)}`);
  state.clips = new Map(list.map((c) => [c.day, c]));
  const offset = (new Date(y, m - 1, 1).getDay() + 6) % 7;
  const grid = $("#grid");
  grid.innerHTML = "";
  for (let i = 0; i < offset; i++) grid.insertAdjacentHTML("beforeend", '<div class="day empty"></div>');
  for (let d = 1; d <= lastDay(y, m); d++) {
    const key = `${ym}-${pad(d)}`;
    const c = state.clips.get(key);
    const btn = document.createElement("button");
    btn.className = "day";
    btn.innerHTML = `<span class="n">${d}</span>`;
    if (c && c.id && c.on_server) {
      btn.classList.add("has");
      btn.style.backgroundImage = `url("/media/clip/${key}.jpg?v=${encodeURIComponent(c.v)}")`;
      if (c.type === "photo") btn.insertAdjacentHTML("beforeend", '<span class="ph">📷</span>');
    } else if (c && !c.id) btn.classList.add("pending");
    else btn.classList.add("missing");
    if (c && c.reserve) btn.insertAdjacentHTML("beforeend", `<span class="plus">+${c.reserve}</span>`);
    if (key === state.me.today) btn.classList.add("today");
    if (key > state.me.today) { btn.classList.add("future"); btn.disabled = true; }
    btn.setAttribute("aria-label", `${dayLabel(key)}${c && c.id ? " : seconde enregistrée" : c ? " : réserve à choisir" : ""}`);
    if (LITE) {
      const p = state.liteProject;
      if (p && (key < p.debut || key > p.fin)) btn.classList.add("outside");
      btn.addEventListener("click", () => { if (c) openDay(key); });
      if (!c) btn.disabled = true;
    } else btn.addEventListener("click", () => (c ? (location.hash = `#/modifier?jour=${key}`) : openPicker(key)));
    grid.appendChild(btn);
  }
  const done = list.filter((c) => c.id).length;
  const passed = ym === state.me.today.slice(0, 7) ? +state.me.today.slice(8) : lastDay(y, m);
  $("#month-count").textContent = ym > state.me.today.slice(0, 7) ? "" : `${done}/${passed} jours`;
  $("#next-month").disabled = ym >= state.me.today.slice(0, 7);
}
function shiftMonth(delta) {
  const [y, m] = state.month.split("-").map(Number);
  state.month = iso(new Date(y, m - 1 + delta, 1)).slice(0, 7);
  renderCalendar();
}
$("#prev-month").addEventListener("click", () => shiftMonth(-1));
$("#next-month").addEventListener("click", () => shiftMonth(1));
$("#alert-cta").addEventListener("click", () => openPicker(state.me.today));

// ---------------------------------------------------------------- fiche d'un jour (seconde choisie + réserve)
const player = $("#player");
const pv = $("#player-video"), pp = $("#player-photo");
let dayData = null;
async function openDay(day) {
  dayData = await api(`/api/days/${day}`);
  renderDay();
  if (!player.open) player.showModal();
}
function renderDay() {
  const d = dayData, c = d.chosen;
  state.playerDay = d.day;
  $("#player-title").textContent = dayLabel(d.day);
  pv.hidden = !c || c.type !== "video";
  pp.hidden = !c || c.type !== "photo";
  $("#player-empty").hidden = !!c;
  $("#player-saved").hidden = !c;
  $("#player-chosen-opts").hidden = !c;
  if (c && c.type === "video") { pv.src = `/media/item/${c.id}?v=${c.v}`; } else { pv.pause(); pv.removeAttribute("src"); }
  if (c && c.type === "photo") pp.src = `/media/item/${c.id}?v=${c.v}`;
  if (c) {
    const when = c.added ? new Date(c.added).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "";
    $("#player-meta").textContent = `${c.type === "photo" ? "Photo" : "Vidéo"} · ${fmtSec(c.duration)} · ${fmtSize(c.size)}${when ? ` · ajoutée le ${when}` : ""}`;
    $("#player-caption").value = d.caption || "";
    let capEl = $("#lite-caption");
    if (LITE) {
      if (!capEl) { capEl = document.createElement("p"); capEl.id = "lite-caption"; capEl.className = "lite-caption"; $("#player-saved").after(capEl); }
      capEl.textContent = d.caption ? `« ${d.caption} »` : "";
    }
    $("#player-forward-row").hidden = c.type !== "video";
    $("#player-dur-row").hidden = c.type !== "photo";
    $("#player-forward").checked = c.forward;
    setChip($("#player-dur"), c.duration);
  }
  const orig = $("#player-original");
  orig.hidden = !(c && c.original);
  if (c && c.original) { orig.href = `/media/original/${c.id}`; orig.textContent = `⬇︎ Télécharger l'original (${fmtSize(c.original_size)})`; }
  $("#player-move").hidden = !c;
  $("#player-reserve-box").hidden = !d.reserve.length;
  $("#player-reserve").innerHTML = d.reserve.map((r) => `<div class="res-item" data-id="${esc(r.id)}">
      <div class="thumb" style="background-image:url('/media/item/${esc(r.id)}?thumb=1&v=${esc(r.v)}')"><span class="kind">${r.type === "photo" ? "📷" : `🎬 ${fmtSec(r.duration)}`}</span></div>
      <div class="acts"><button data-act="choose" title="En faire la seconde du jour" aria-label="Choisir">✓</button>
        <button data-act="move" title="Déplacer vers un autre jour" aria-label="Déplacer">⇆</button>
        <button data-act="del" title="Supprimer" aria-label="Supprimer">🗑</button></div></div>`).join("");
}
async function dayAction(fn) {
  try { const r = await fn(); if (r && r.day) dayData = r; renderDay(); await refreshMe(); renderCalendar(); }
  catch (err) { toast(err.message); }
}
function askDay(title) {
  const v = prompt(`${title}\nDate au format AAAA-MM-JJ :`, state.playerDay);
  if (!v) return null;
  if (!/^\d{4}-\d{2}-\d{2}$/.test(v.trim())) { toast("Format attendu : AAAA-MM-JJ, par exemple 2027-02-14"); return null; }
  return v.trim();
}
$("#player-reserve").addEventListener("click", (e) => {
  const b = e.target.closest("[data-act]");
  if (!b) return;
  const id = b.closest("[data-id]").dataset.id;
  if (b.dataset.act === "choose") dayAction(() => api(`/api/items/${id}/choose`, { method: "POST" }));
  if (b.dataset.act === "del" && confirm("Envoyer cet élément à la corbeille ? (récupérable 30 jours sur le serveur)"))
    dayAction(() => api(`/api/items/${id}`, { method: "DELETE" }));
  if (b.dataset.act === "move") {
    const t = askDay("Déplacer vers quel jour ?");
    if (t) dayAction(async () => (await api(`/api/items/${id}/move`, json("POST", { day: t }))).from);
  }
});
$("#player-move").addEventListener("click", () => {
  const c = dayData.chosen;
  const t = askDay("Déplacer la seconde du jour vers quel jour ?");
  if (!t) return;
  dayAction(async () => {
    const target = await api(`/api/days/${t}`);
    if (target.chosen && !confirm(`Le ${dayLabel(t)} a déjà une seconde. La remplacer ? L'ancienne part à la corbeille.`)) return dayData;
    const r = await api(`/api/items/${c.id}/move`, json("POST", { day: t, replace: true }));
    closePlayer();
    toast(`Déplacée au ${dayLabel(t)} ✓`);
    return r.from;
  });
});
$("#player-caption-save").addEventListener("click", () => dayAction(() => api(`/api/days/${state.playerDay}`, json("PUT", { caption: $("#player-caption").value }))).then(() => toast("Légende enregistrée ✓")));
$("#player-caption").addEventListener("keydown", (e) => { if (e.key === "Enter") $("#player-caption-save").click(); });
$("#player-forward").addEventListener("change", (e) => dayAction(() => api(`/api/items/${dayData.chosen.id}`, json("PUT", { forward: e.target.checked }))));
bindChips($("#player-dur"), (v) => dayAction(() => api(`/api/items/${dayData.chosen.id}`, json("PUT", { duration: +v }))));
function closePlayer() { pv.pause(); pv.removeAttribute("src"); player.close(); }
$("#player-close").addEventListener("click", closePlayer);
player.addEventListener("click", (e) => { if (e.target === player) closePlayer(); });
$("#player-add").addEventListener("click", () => { const d = state.playerDay; closePlayer(); openPicker(d); });
$("#player-delete").addEventListener("click", async () => {
  if (!confirm(`Supprimer tout le ${dayLabel(state.playerDay)} (seconde et réserve) ? Tout part dans la corbeille du serveur pendant 30 jours.`)) return;
  await api(`/api/clips/${state.playerDay}`, { method: "DELETE" });
  closePlayer();
  await refreshMe();
  renderCalendar();
});

// ---------------------------------------------------------------- formats du film
const ASPECT_NAMES = { "16:9": "Paysage 16:9", "9:16": "Portrait 9:16", "1:1": "Carré 1:1", "4:5": "Vertical 4:5" };
const FIT_NAMES = { flou: "fond flouté", recadrer: "recadré (zoom)", bandes: "bandes noires" };
function formatFor(day) {
  const list = state.me.film_formats || [{ from: "2000-01-01", aspect: "16:9", fit: "flou" }];
  let cur = list[0];
  list.forEach((f) => { if (f.from <= day) cur = f; });
  return cur;
}
const fmtText = (f) => `${ASPECT_NAMES[f.aspect]} · ${FIT_NAMES[f.fit]}`;

// ---------------------------------------------------------------- choisir un fichier pour un jour
const picker = $("#picker");
function openPicker(day) {
  state.add = { day, file: null, rotation: 0 };
  $("#picker-title").textContent = `Seconde du ${dayLabel(day)}`;
  $("#input-camera").value = "";
  $("#input-gallery").value = "";
  picker.showModal();
}
$("#picker-close").addEventListener("click", () => picker.close());
picker.addEventListener("click", (e) => { if (e.target === picker) picker.close(); });
function fileChosen(file, day) {
  if (!file) return;
  if (picker.open) picker.close();
  if (player.open) closePlayer();
  state.add = { day, file, rotation: 0, baseRot: 0, crop: null, fit: "", kind: file.type.startsWith("image/") ? "photo" : "video", start: 0 };
  location.hash = `#/ajouter?jour=${day}`;
}
$("#input-camera").addEventListener("change", (e) => fileChosen(e.target.files[0], state.add.day));
$("#input-gallery").addEventListener("change", (e) => fileChosen(e.target.files[0], state.add.day));
// bouton caméra flottant : toujours pour aujourd'hui
$("#fab-input").addEventListener("click", () => { $("#fab-input").value = ""; });
$("#fab-input").addEventListener("change", (e) => fileChosen(e.target.files[0], state.me.today));

// ---------------------------------------------------------------- éditeur d'une seconde
const preview = $("#preview");
const photo = $("#preview-photo");
const addFrame = $("#add-frame");
const strip = $("#strip"), stripWin = $("#strip-win");

function openAdd(day) {
  if (!state.add || !state.add.file || state.add.day !== day) {
    // pas de fichier (page rechargée…) : on repasse par le choix
    location.replace("#/");
    setTimeout(() => openPicker(day > state.me.today ? state.me.today : day), 50);
    return;
  }
  const f = formatFor(day);
  state.add.format = f;
  state.add.duration = state.me.clip_duration || 1;
  $("#add-title").textContent = `Seconde du ${dayLabel(day)}`;
  $("#add-format").textContent = `Format du film : ${fmtText(f)} · ${fmtSec(state.add.duration)}`;
  $("#editor").hidden = false;
  $("#done").hidden = true;
  $("#progress").hidden = true;
  $("#add-error").textContent = "";
  $("#save-clip").disabled = false;
  $("#add-caption").value = "";
  $("#add-forward").checked = false;
  $("#rot-val").textContent = "0°";
  $("#edit-more").hidden = true;
  $("#change-video").textContent = "Changer";
  $("#save-clip").textContent = "Enregistrer";
  state.add.existing = null;
  state.add.baseRot = 0;
  state.add.crop = null;
  state.add.fit = "";
  $("#video-only").hidden = false;
  $("#strip-off").hidden = true;
  const isPhoto = state.add.kind === "photo";
  $("#video-only").hidden = isPhoto;
  $("#audio-opts").hidden = isPhoto;
  $("#trim-hint").hidden = isPhoto;
  preview.hidden = isPhoto;
  photo.hidden = !isPhoto;
  $("#trim-len").textContent = fmtSec(state.add.duration);
  sizeFrame();
  const url = URL.createObjectURL(state.add.file);
  if (isPhoto) { preview.removeAttribute("src"); photo.src = url; }
  else { photo.removeAttribute("src"); preview.src = url; preview.muted = false; preview.play().catch(() => {}); buildStrip(url); }
  api(`/api/days/${day}`).then((d) => {
    state.add.replacing = !!d.chosen;
    if (d.caption) $("#add-caption").value = d.caption;
  }).catch(() => {});
}
// rouvrir une seconde déjà enregistrée pour la corriger
async function openEdit(day) {
  let d;
  try { d = await api(`/api/days/${day}`); } catch (e) { toast(e.message); location.replace("#/"); return; }
  const it = d.chosen;
  if (!it) { location.replace("#/"); openPicker(day); return; }
  const f = formatFor(day);
  const useOrig = it.type === "video" && it.original;
  state.add = { day, file: null, existing: it, kind: it.type, rotation: 0, baseRot: useOrig ? it.rotation : 0,
    crop: it.crop ? { ...it.crop } : null, fit: it.crop ? "recadrer" : (it.fit || ""), start: it.start || 0, start0: it.start || 0, duration: it.duration, format: f,
    useOrig, caption0: d.caption || "" };
  $("#add-title").textContent = `Seconde du ${dayLabel(day)}`;
  $("#add-format").textContent = `Format du film : ${fmtText(f)} · ${fmtSec(it.duration)}`;
  $("#editor").hidden = false;
  $("#done").hidden = true;
  $("#progress").hidden = true;
  $("#add-error").textContent = "";
  $("#save-clip").disabled = false;
  $("#save-clip").textContent = "Enregistrer";
  $("#change-video").textContent = "Changer la vidéo";
  $("#edit-more").hidden = false;
  $("#add-caption").value = d.caption || "";
  $("#add-forward").checked = !!it.forward;
  $("#rot-val").textContent = "0°";
  const isPhoto = it.type === "photo";
  $("#video-only").hidden = isPhoto || !useOrig;
  $("#strip-off").hidden = isPhoto || useOrig;
  $("#audio-opts").hidden = isPhoto;
  $("#trim-hint").hidden = isPhoto || !useOrig;
  api("/api/settings").then((st) => {
    $("#strip-off-tip").hidden = $("#strip-off-enable").hidden = !!st.keep_originals;
  }).catch(() => {});
  $("#trim-hint").textContent = useOrig ? "Fais glisser le cadre sur le passage que tu veux garder."
    : "Pour garder un autre moment de la vidéo, touche « Changer la vidéo » et choisis-la à nouveau (la vidéo d'origine n'est pas conservée sur le serveur).";
  preview.hidden = isPhoto;
  photo.hidden = !isPhoto;
  $("#trim-len").textContent = fmtSec(it.duration);
  sizeFrame();
  const url = useOrig ? `/media/original/${it.id}?view=1` : `/media/item/${it.id}?v=${it.v}`;
  if (isPhoto) { preview.removeAttribute("src"); photo.src = url; }
  else { photo.removeAttribute("src"); preview.src = url; preview.muted = false; preview.play().catch(() => {}); if (useOrig) buildStrip(url); }
}
$("#strip-off-enable").addEventListener("click", async () => {
  try {
    const st = await api("/api/settings");
    await api("/api/settings", json("PUT", { ...st, keep_originals: true }));
    $("#strip-off-tip").hidden = $("#strip-off-enable").hidden = true;
    toast("C'est activé : la bande restera disponible pour tes prochaines vidéos ✓");
  } catch (e) { toast(e.message); }
});
$("#edit-options").addEventListener("click", () => { preview.pause(); openDay(state.add.day); });
async function saveEdit() {
  const a = state.add, it = a.existing;
  const body = { crop: a.crop, fit: a.crop ? "recadrer" : a.fit, forward: $("#add-forward").checked };
  if (a.rotation) body.rotate = a.rotation;
  if (a.useOrig && Math.abs((a.start || 0) - a.start0) > 0.01) body.start = a.start;
  if (body.rotate && a.crop && !a.useOrig) { /* le cadrage reste en place sur l'image tournée */ }
  $("#save-clip").disabled = true;
  $("#progress").hidden = !(body.rotate || "start" in body);
  $("#progress-bar").style.width = "100%";
  $("#progress-label").textContent = "Mise à jour de ta seconde…";
  try {
    await api(`/api/items/${it.id}`, json("PUT", body));
    const cap = $("#add-caption").value.trim();
    if (cap !== a.caption0.trim()) await api(`/api/days/${a.day}`, json("PUT", { caption: cap }));
  } catch (e) {
    $("#add-error").textContent = e.message; $("#save-clip").disabled = false; $("#progress").hidden = true; return;
  }
  preview.pause();
  toast("Modifications enregistrées ✓");
  state.month = a.day.slice(0, 7);
  location.hash = "#/";
}
$("#add-back").addEventListener("click", () => { preview.pause(); location.hash = "#/"; });
$("#change-video").addEventListener("click", () => { preview.pause(); openPicker(state.add.day); });

function sizeFrame() {
  const [a, b] = state.add.format.aspect.split(":").map(Number);
  const st = $("#stage");
  const scale = Math.min(st.clientWidth / a, Math.min(window.innerHeight * 0.55, 560) / b);
  addFrame.style.width = `${Math.floor(a * scale)}px`;
  addFrame.style.height = `${Math.floor(b * scale)}px`;
  addFrame.className = `frame fit-${state.add.format.fit}`;
  placeMedia();
}
function placeMedia() {
  // reproduit le montage : la vidéo (tournée si besoin) est placée dans le cadre du film
  const el = state.add.kind === "photo" ? photo : preview;
  const vw = el.videoWidth || el.naturalWidth, vh = el.videoHeight || el.naturalHeight;
  if (!vw || !vh) return;
  const r = ((state.add.baseRot || 0) + state.add.rotation) % 360;
  const fw = addFrame.clientWidth, fh = addFrame.clientHeight;
  const rw = r % 180 ? vh : vw, rh = r % 180 ? vw : vh;  // taille une fois tournée
  const fit = state.add.fit || state.add.format.fit, c = state.add.crop;
  addFrame.className = `frame fit-${c ? "recadrer" : fit}${addFrame.classList.contains("dragging") ? " dragging" : ""}`;
  // même calcul que le montage (voir segment_cmd côté serveur)
  const k = c ? Math.max(fw / rw, fh / rh) * c.zoom : fit === "recadrer" ? Math.max(fw / rw, fh / rh) : Math.min(fw / rw, fh / rh);
  const ox = Math.max(0, rw * k - fw), oy = Math.max(0, rh * k - fh);
  const dx = c ? -ox * (c.x - 0.5) : 0, dy = c ? -oy * (c.y - 0.5) : 0;
  state.add.overflow = [ox, oy];
  el.style.width = `${vw}px`;
  el.style.height = `${vh}px`;
  el.style.transform = `translate(${dx}px, ${dy}px) translate(-50%, -50%) rotate(${r}deg) scale(${k})`;
  renderCrop();
  paintBg(el);
}
function renderCrop() {
  const a = state.add, c = a.crop;
  const st = $("#crop-state");
  st.textContent = c ? "Cadré à la main" : a.fit ? `Pour cette seconde : ${FIT_NAMES[a.fit]}` : `Réglage du film : ${FIT_NAMES[a.format.fit] || ""}`;
  st.classList.toggle("manual", !!c || !!a.fit);
  $("#crop-zoom").value = c ? c.zoom : 1;
  $$("#item-fit [data-v]").forEach((b) => b.classList.toggle("on", b.dataset.v === (c ? "recadrer" : a.fit)));
}
$("#item-fit").addEventListener("click", (e) => {
  const b = e.target.closest("[data-v]"); if (!b || !state.add) return;
  state.add.fit = b.dataset.v;
  state.add.crop = null;  // zoom : recentré ; flou / bandes : toute l'image
  placeMedia();
});
// glisser pour cadrer, pincer / molette / curseur pour zoomer
const cropPointers = new Map();
let cropStart = null;
function ensureCrop() {
  if (!state.add.crop) { state.add.crop = { x: 0.5, y: 0.5, zoom: 1 }; state.add.fit = "recadrer"; }
  return state.add.crop;
}
addFrame.addEventListener("pointerdown", (e) => {
  if (!state.add) return;
  addFrame.setPointerCapture(e.pointerId);
  cropPointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
  const pts = [...cropPointers.values()];
  cropStart = { c: state.add.crop ? { ...state.add.crop } : null, pts: pts.map((p) => ({ ...p })),
    dist: pts.length > 1 ? Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y) : 0 };
});
addFrame.addEventListener("pointermove", (e) => {
  if (!cropPointers.has(e.pointerId) || !cropStart) return;
  cropPointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
  const pts = [...cropPointers.values()];
  if (!cropStart.c) {  // on ne passe en cadrage à la main qu'au premier vrai mouvement
    const p0 = cropStart.pts[0], p = pts[0];
    if (pts.length < 2 && Math.hypot(p.x - p0.x, p.y - p0.y) < 5) return;
    cropStart.c = { ...ensureCrop() };
    addFrame.classList.add("dragging");
    placeMedia();
  }
  const c = state.add.crop;
  if (pts.length > 1 && cropStart.dist) {
    const d = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y);
    c.zoom = Math.min(4, Math.max(1, cropStart.c.zoom * (d / cropStart.dist)));
  } else {
    const [ox, oy] = state.add.overflow || [0, 0];
    const p0 = cropStart.pts[0], p = pts[0];
    if (ox) c.x = Math.min(1, Math.max(0, cropStart.c.x - (p.x - p0.x) / ox));
    if (oy) c.y = Math.min(1, Math.max(0, cropStart.c.y - (p.y - p0.y) / oy));
  }
  placeMedia();
});
function cropEnd(e) {
  cropPointers.delete(e.pointerId);
  const pts = [...cropPointers.values()];
  cropStart = pts.length ? { c: { ...state.add.crop }, pts: pts.map((p) => ({ ...p })), dist: 0 } : null;
  if (!pts.length) addFrame.classList.remove("dragging");
}
addFrame.addEventListener("pointerup", cropEnd);
addFrame.addEventListener("pointercancel", cropEnd);
addFrame.addEventListener("wheel", (e) => {
  if (!state.add) return;
  e.preventDefault();
  const c = ensureCrop();
  c.zoom = Math.min(4, Math.max(1, c.zoom * (e.deltaY < 0 ? 1.08 : 1 / 1.08)));
  placeMedia();
}, { passive: false });
$("#crop-zoom").addEventListener("input", (e) => { ensureCrop().zoom = Number(e.target.value); addFrame.classList.add("dragging"); placeMedia(); });
$("#crop-zoom").addEventListener("change", () => addFrame.classList.remove("dragging"));

function paintBg(el) {
  const c = $("#add-bg");
  try {
    c.width = 64; c.height = 64;
    c.getContext("2d").drawImage(el, 0, 0, 64, 64);
  } catch (_) { /* image pas encore prête */ }
}
preview.addEventListener("loadedmetadata", () => { placeMedia(); updateTrim(); });
preview.addEventListener("seeked", () => paintBg(preview));
photo.addEventListener("load", placeMedia);
window.addEventListener("resize", () => { if (!$("#view-add").hidden && state.add?.format) sizeFrame(); });

// bande d'images façon logiciel de montage
async function buildStrip(url) {
  const owner = state.add;
  const cv = $("#strip-canvas");
  const w = strip.clientWidth, h = strip.clientHeight, ratio = window.devicePixelRatio || 1;
  cv.width = w * ratio; cv.height = h * ratio;
  const ctx = cv.getContext("2d");
  ctx.fillStyle = "#222"; ctx.fillRect(0, 0, cv.width, cv.height);
  const v = document.createElement("video");
  v.muted = true; v.playsInline = true; v.preload = "auto"; v.src = url;
  await new Promise((ok) => { v.onloadeddata = ok; v.onerror = ok; });
  if (!v.duration || !isFinite(v.duration)) return;
  const tileW = Math.max(1, Math.round((h * ratio) * (v.videoWidth / v.videoHeight || 1)));
  const n = Math.max(4, Math.ceil(cv.width / tileW));
  for (let i = 0; i < n; i++) {
    if (state.add !== owner || $("#view-add").hidden) return;  // éditeur fermé ou autre vidéo
    await new Promise((ok) => { v.onseeked = ok; v.currentTime = Math.min(v.duration - 0.05, (i + 0.5) * (v.duration / n)); });
    try { ctx.drawImage(v, i * (cv.width / n), 0, cv.width / n + 1, cv.height); } catch (_) { return; }
  }
}
function updateTrim() {
  const dur = preview.duration;
  if (!isFinite(dur) || dur <= 0) { stripWin.style.left = "0"; stripWin.style.width = "100%"; return; }
  const len = Math.min(state.add.duration, dur);
  state.add.start = Math.max(0, Math.min(state.add.start || 0, dur - len));
  stripWin.style.width = `${(len / dur) * 100}%`;
  stripWin.style.left = `${(state.add.start / dur) * 100}%`;
  $("#trim-start").textContent = fmtSec(state.add.start);
  $("#trim-dur").textContent = `vidéo de ${fmtSec(dur)}`;
  $("#trim-hint").textContent = dur <= state.add.duration ? "Vidéo courte : elle sera prise en entier." : "Fais glisser le cadre sur le passage que tu veux garder.";
}
let dragging = false, dragOffset = 0;
function stripPos(e) {
  const r = strip.getBoundingClientRect();
  return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width));
}
strip.addEventListener("pointerdown", (e) => {
  const dur = preview.duration;
  if (!isFinite(dur)) return;
  dragging = true;
  strip.setPointerCapture(e.pointerId);
  const winStart = state.add.start / dur, winLen = Math.min(state.add.duration, dur) / dur;
  const p = stripPos(e);
  dragOffset = p >= winStart && p <= winStart + winLen ? p - winStart : winLen / 2;
  moveWin(e);
});
strip.addEventListener("pointermove", (e) => { if (dragging) moveWin(e); });
strip.addEventListener("pointerup", () => { dragging = false; preview.currentTime = state.add.start; preview.play().catch(() => {}); });
function moveWin(e) {
  const dur = preview.duration;
  state.add.start = Math.round((stripPos(e) - dragOffset) * dur * 20) / 20;
  updateTrim();
  preview.currentTime = state.add.start;
}
preview.addEventListener("timeupdate", () => {
  if (dragging || state.add.kind !== "video") return;
  const s0 = state.add.start || 0;
  if (preview.currentTime < s0 - 0.05 || preview.currentTime > s0 + state.add.duration) preview.currentTime = s0;
});
$("#rot-left").addEventListener("click", () => { state.add.rotation = (state.add.rotation + 270) % 360; $("#rot-val").textContent = `${state.add.rotation}°`; placeMedia(); });
$("#rot-right").addEventListener("click", () => { state.add.rotation = (state.add.rotation + 90) % 360; $("#rot-val").textContent = `${state.add.rotation}°`; placeMedia(); });

$("#save-clip").addEventListener("click", () => {
  const a = state.add;
  if (a && a.existing && !a.file) return saveEdit();
  if (!a || !a.file) return;
  if (a.replacing && !confirm(`Remplacer la seconde du ${dayLabel(a.day)} ? L'ancienne reste 30 jours dans la corbeille du serveur.`)) return;
  const fd = new FormData();
  fd.append("file", a.file);
  fd.append("day", a.day);
  fd.append("start", a.kind === "photo" ? 0 : (a.start || 0));
  fd.append("duration", a.duration);
  fd.append("rotation", a.rotation);
  fd.append("keep_audio", "true");
  fd.append("forward", $("#add-forward").checked ? "true" : "false");
  fd.append("caption", $("#add-caption").value);
  if (a.crop) fd.append("crop", JSON.stringify(a.crop));
  if (a.crop || a.fit) fd.append("fit", a.crop ? "recadrer" : a.fit);
  fd.append("client_id", (crypto.randomUUID && crypto.randomUUID()) || String(Date.now()));
  const xhr = new XMLHttpRequest();
  xhr.open("POST", "/api/clips");
  xhr.setRequestHeader("X-Requested-With", "une-seconde");
  $("#progress").hidden = false;
  $("#progress-bar").style.width = "0%";
  $("#save-clip").disabled = true;
  $("#add-error").textContent = "";
  xhr.upload.onprogress = (ev) => {
    if (!ev.lengthComputable) return;
    const p = Math.round((ev.loaded / ev.total) * 100);
    $("#progress-bar").style.width = `${p}%`;
    $("#progress-label").textContent = p < 100 ? `Envoi vers le serveur… ${p} %` : (a.kind === "photo" ? "Préparation de ta photo…" : "Découpe de ta séquence…");
  };
  const fail = (msg) => { $("#add-error").textContent = msg; $("#save-clip").disabled = false; $("#progress").hidden = true; };
  xhr.onload = async () => {
    if (xhr.status === 401) return showLogin();
    let data = {};
    try { data = JSON.parse(xhr.responseText); } catch (_) { /* rien */ }
    if (xhr.status < 200 || xhr.status >= 300) return fail(data.detail || `Erreur ${xhr.status}`);
    preview.pause();
    await refreshMe();
    state.month = a.day.slice(0, 7);
    showDone(data);
  };
  xhr.onerror = () => fail("Connexion perdue pendant l'envoi. Ton fichier est toujours sélectionné : réessaie.");
  xhr.send(fd);
});
function showDone(d) {
  const it = d.item || {};
  $("#editor").hidden = true;
  $("#done").hidden = false;
  $("#done-title").textContent = d.streak > 1 ? `${d.streak} jours d'affilée !` : "Seconde enregistrée !";
  $("#done-where").textContent = `C'est la seconde du ${dayLabel(d.day)}.`;
  $("#done-size").textContent = `${it.type === "photo" ? "Photo" : "Vidéo"} · ${fmtSize(it.size)}`;
  $("#done-original").hidden = !it.original;
  $("#done-original-size").textContent = it.original ? fmtSize(it.original_size || state.add.file.size) : "";
  const ms = $("#done-milestone");
  ms.hidden = !(d.milestone || d.new_best);
  if (d.milestone) ms.textContent = `🏆 Palier débloqué : ${d.milestone} jours d'affilée !`;
  else if (d.new_best) ms.textContent = "⭐ Nouveau record de série !";
  state.add.file = null;
  const f = $("#done-flame");
  f.style.animation = "none";
  void f.offsetWidth;
  f.style.animation = "";
}

// ---------------------------------------------------------------- export : formulaire
const form = $("#export-form");

$("#fmt-override-btn").addEventListener("click", () => {
  const f = formatFor(period().start);
  Object.assign(state.exp.prefs, { aspect: f.aspect, fit: f.fit });
  state.exp.override = true;
  $$("[data-name]", form).forEach((c) => setChip(c, state.exp.prefs[c.dataset.name]));
  renderFrame();
});
$("#fmt-override-cancel").addEventListener("click", () => { state.exp.override = false; renderFrame(); });
async function openExport() {
  state.exp.override = false;
  if (!state.exp.prefs) {
    const [s, fonts] = await Promise.all([api("/api/settings"), api("/api/fonts")]);
    state.exp.prefs = s.export;
    state.exp.fonts = fonts.fonts;
    state.exp.defaultFont = fonts.default;
    $("#font-select").innerHTML = fonts.fonts.map((f) =>
      `<option value="${esc(f.id)}">${f.custom ? "★ " : ""}${esc(f.name)}</option>`).join("");
    buildPeriodSelects();
  }
  await loadMusic();
  applyPrefsToForm();
  await loadPreviewClips();
  renderFilms();
}

function buildPeriodSelects() {
  const now = parseIso(state.me.today);
  const firstYear = state.me.first_day ? +state.me.first_day.slice(0, 4) : now.getFullYear();
  $("#period-year").innerHTML = "";
  for (let y = now.getFullYear(); y >= Math.min(firstYear, now.getFullYear()); y--) $("#period-year").add(new Option(`Année ${y}`, y));
  $("#period-month").innerHTML = "";
  for (let i = 0; i < 36; i++) {
    const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
    const ym = iso(d).slice(0, 7);
    $("#period-month").add(new Option(monthLabel(ym), ym));
  }
  $("#period-start").value = state.me.first_day || state.me.today;
  $("#period-end").value = state.me.today;
  setPeriodType("annee");
}
function setPeriodType(t) {
  state.exp.type = t;
  setChip($("#period-type"), t);
  $("#period-year").hidden = t !== "annee";
  $("#period-month").hidden = t !== "mois";
  $(".period-free").hidden = t !== "libre";
}
bindChips($("#period-type"), (v) => { setPeriodType(v); loadPreviewClips(); });
["#period-year", "#period-month", "#period-start", "#period-end"].forEach((s) => $(s).addEventListener("change", loadPreviewClips));

function period() {
  if (state.exp.type === "annee") {
    const y = $("#period-year").value;
    return { start: `${y}-01-01`, end: `${y}-12-31`, label: `Année ${y}` };
  }
  if (state.exp.type === "mois") {
    const ym = $("#period-month").value;
    const [y, m] = ym.split("-").map(Number);
    return { start: `${ym}-01`, end: `${ym}-${lastDay(y, m)}`, label: monthLabel(ym) };
  }
  let s = $("#period-start").value || state.me.today, e = $("#period-end").value || state.me.today;
  if (e < s) [s, e] = [e, s];
  return { start: s, end: e, label: `Du ${parseIso(s).toLocaleDateString("fr-FR")} au ${parseIso(e).toLocaleDateString("fr-FR")}` };
}

// chips de préférences
$$("[data-name]", form).forEach((c) => bindChips(c, (v) => { state.exp.prefs[c.dataset.name] = v; renderFrame(); }));
form.photo_zoom.addEventListener("change", () => { state.exp.prefs.photo_zoom = form.photo_zoom.checked; renderFrame(); });
["fade_in", "fade_out", "duck_level"].forEach((k) => form[k].addEventListener("input", () => { state.exp.prefs[k] = +form[k].value; renderFrame(); }));
form.date_font.addEventListener("change", () => { state.exp.prefs.date_font = form.date_font.value; renderFrame(); });
form.music_id.addEventListener("change", () => { state.exp.prefs.music_id = form.music_id.value; stopPreview(); renderFrame(); });
form.music_volume.addEventListener("input", () => { state.exp.prefs.music_volume = +form.music_volume.value; renderFrame(); });
form.clip_volume.addEventListener("input", () => { state.exp.prefs.clip_volume = +form.clip_volume.value; renderFrame(); });

function applyPrefsToForm() {
  const p = state.exp.prefs;
  if (!p.date_font || !state.exp.fonts.some((f) => f.id === p.date_font)) p.date_font = state.exp.defaultFont;
  if (p.music_id && !state.exp.music.some((m) => m.id === p.music_id)) p.music_id = "";
  $$("[data-name]", form).forEach((c) => setChip(c, p[c.dataset.name]));
  if (!p.text_mode) p.text_mode = p.dates === false ? "aucun" : "date";
  form.photo_zoom.checked = p.photo_zoom !== false;
  ["fade_in", "fade_out", "duck_level"].forEach((k) => { form[k].value = p[k] ?? { fade_in: 1, fade_out: 3, duck_level: 25 }[k]; });
  form.date_font.value = p.date_font;
  form.music_id.value = p.music_id;
  form.music_volume.value = p.music_volume;
  form.clip_volume.value = p.clip_volume;
  renderFrame();
}

// ---------------------------------------------------------------- export : musique
async function loadMusic() {
  state.exp.music = await api("/api/music");
  const sel = $("#music-select");
  sel.innerHTML = '<option value="">Aucune musique</option>' + state.exp.music.map((m) =>
    `<option value="${esc(m.id)}">${esc(m.name)} (${Math.floor(m.duration / 60)}:${pad(Math.round(m.duration % 60))})</option>`).join("");
  if (state.exp.prefs) sel.value = state.exp.prefs.music_id || "";
}
$("#music-input").addEventListener("change", async (e) => {
  const file = e.target.files[0];
  if (!file) return;
  $("#music-msg").textContent = "Envoi de la musique…";
  const fd = new FormData();
  fd.append("file", file);
  try {
    const m = await api("/api/music", { method: "POST", body: fd });
    await loadMusic();
    state.exp.prefs.music_id = m.id;
    form.music_id.value = m.id;
    $("#music-msg").textContent = `« ${m.name} » ajoutée ✓`; // textContent : pas d'injection possible
    renderFrame();
  } catch (err) { $("#music-msg").textContent = err.message; }
  e.target.value = "";
});
$("#music-delete").addEventListener("click", async () => {
  const id = form.music_id.value;
  if (!id || !confirm("Supprimer ce morceau de ta bibliothèque ?")) return;
  await api(`/api/music/${id}`, { method: "DELETE" });
  state.exp.prefs.music_id = "";
  await loadMusic();
  renderFrame();
});

// ---------------------------------------------------------------- export : aperçu
const frame = $("#frame"), fv = $("#frame-video"), audio = $("#pv-audio");
const loadedFonts = new Map();

async function loadPreviewClips() {
  stopPreview();
  const p = period();
  state.exp.clips = (await api(`/api/clips?start=${p.start}&end=${p.end}`)).filter((c) => c.id);
  state.exp.prefs.clip_length = "origine";
  renderFrame();
}
function clipLen(c) {
  const cap = state.exp.prefs.clip_length;
  return cap === "origine" ? c.duration : Math.min(c.duration, +cap);
}
async function fontFamily(id) {
  if (!id) return "sans-serif";
  if (!loadedFonts.has(id)) {
    const name = `f${loadedFonts.size}`;
    const face = new FontFace(name, `url("/api/fonts/file?id=${encodeURIComponent(id)}")`);
    loadedFonts.set(id, face.load().then((f) => { document.fonts.add(f); return name; }).catch(() => "sans-serif"));
  }
  return loadedFonts.get(id);
}
function effFormat() {
  const p = state.exp.prefs;
  return state.exp.override ? { aspect: p.aspect, fit: p.fit } : formatFor(period().start);
}
async function renderFrame() {
  const p = state.exp.prefs;
  if (!p) return;
  const eff = effFormat();
  const [a, b] = eff.aspect.split(":").map(Number);
  frame.style.aspectRatio = `${a} / ${b}`;
  const wrap = $(".frame-wrap");
  const maxW = wrap.clientWidth, maxH = Math.min(window.innerHeight * 0.55, 560);
  const scale = Math.min(maxW / a, maxH / b);
  frame.style.width = `${Math.floor(a * scale)}px`;
  frame.style.height = `${Math.floor(b * scale)}px`;
  frame.className = `frame fit-${eff.fit}`;
  $("#fmt-label").textContent = fmtText(eff);
  $("#fmt-label").nextElementSibling.textContent = state.exp.override ? "(pour cet export uniquement)" : "(d'après tes réglages)";
  $("#format-info").classList.toggle("overridden", !!state.exp.override);
  $("#fmt-override").hidden = !state.exp.override;
  $("#fmt-override-btn").hidden = !!state.exp.override;
  const per = period();
  const changes = (state.me.film_formats || []).filter((f) => f.from > per.start && f.from <= per.end);
  const warn = $("#fmt-span-warn");
  warn.hidden = !changes.length || state.exp.override;
  if (changes.length) warn.textContent = `ℹ️ Ton format change le ${parseIso(changes[0].from).toLocaleDateString("fr-FR")} pendant cette période. Le film entier sera en ${fmtText(eff)} (le format du début de la période).`;
  $("#date-opts").hidden = p.text_mode === "aucun";
  $("#music-fx").hidden = !p.music_id;
  $("#fi-val").textContent = p.fade_in ? fmtSec(p.fade_in) : "aucun";
  $("#fo-val").textContent = p.fade_out ? fmtSec(p.fade_out) : "aucun";
  $("#dk-val").textContent = `${p.duck_level} %`;
  $("#music-opts").hidden = !p.music_id;
  $("#music-delete").hidden = !p.music_id;
  $("#cv-field").hidden = p.music_id && p.music_mode === "remplacer";
  $("#mv-val").textContent = `${p.music_volume} %`;
  $("#cv-val").textContent = `${p.clip_volume} %`;

  const clips = state.exp.clips;
  const total = clips.reduce((s, c) => s + clipLen(c), 0);
  $("#pv-count").textContent = `${plural(clips.length, "séquence")} · ${Math.floor(total / 60)} min ${pad(Math.round(total % 60))} s`;
  $("#frame-empty").hidden = clips.length > 0;
  $("#pv-play").disabled = clips.length === 0;
  $("#export-btn").disabled = clips.length === 0;
  const res = { 720: "720p", 1080: "1080p", 2160: "4K" }[p.resolution];
  $("#export-summary").textContent = clips.length
    ? `${period().label} · ${eff.aspect} · ${res} · ${p.codec === "h264" ? "H.264" : "H.265"}${p.music_id ? " · avec musique" : ""}`
    : "";

  const c = clips[Math.min(state.exp.index, clips.length - 1)] || null;
  applyClipFit(c);
  if (!state.exp.playing) {
    const poster = $("#frame-poster");
    poster.hidden = !c;
    fv.hidden = true;
    $("#frame-photo").hidden = true;
    if (c) {
      poster.src = `/media/clip/${c.day}.jpg?v=${encodeURIComponent(c.v)}`;
      $("#frame-bg").src = poster.src;
    }
  }
  await renderDate(c);
}
// chaque seconde peut avoir sa propre adaptation et son cadrage à la main : l'aperçu les reproduit
function applyClipFit(c) {
  const fit = c && c.crop ? "recadrer" : (c && c.fit) || effFormat().fit;
  frame.className = `frame fit-${fit}`;
  const cr = c && c.crop;
  [fv, $("#frame-poster"), $("#frame-photo")].forEach((el) => {
    el.style.objectPosition = cr ? `${cr.x * 100}% ${cr.y * 100}%` : "";
    el.style.transformOrigin = cr ? `${cr.x * 100}% ${cr.y * 100}%` : "";
    el.style.setProperty("--z", cr ? cr.zoom : 1);
  });
}
async function renderDate(c) {
  const p = state.exp.prefs, el = $("#frame-date");
  const date = c ? dateText(c.day, p.date_format) : "";
  const cap = c ? (c.caption || "").trim() : "";
  const text = !c ? "" : { date, legende: cap, "les-deux": cap ? `${cap}\n${date}` : date, aucun: "" }[p.text_mode || "date"];
  el.hidden = !text;
  if (el.hidden) return;
  el.textContent = text;
  el.className = `frame-date ${p.date_color}`;
  const w = frame.clientWidth, h = frame.clientHeight, short = Math.min(w, h);
  const size = Math.max(8, short * SIZES[p.date_size]);
  const m = short * 0.05;
  el.style.fontSize = `${size}px`;
  el.style.fontFamily = await fontFamily(p.date_font);
  const [v, hz] = p.date_position.split("-");
  el.style.top = v === "haut" ? `${m}px` : "auto";
  el.style.bottom = v === "bas" ? `${m}px` : "auto";
  el.style.left = hz === "gauche" ? `${m}px` : hz === "centre" ? "50%" : "auto";
  el.style.right = hz === "droite" ? `${m}px` : "auto";
  el.style.transform = hz === "centre" ? "translateX(-50%)" : "";
}
window.addEventListener("resize", () => { if (!$("#view-export").hidden) renderFrame(); });

let photoTimer = null, fadeTimer = null, pvStart = 0, pvTotal = 0;
function playIndex(i) {
  const clips = state.exp.clips;
  clearTimeout(photoTimer);
  if (i >= clips.length) { stopPreview(true); return; }
  state.exp.index = i;
  const c = clips[i], p = state.exp.prefs;
  const fp = $("#frame-photo");
  $("#frame-bg").src = `/media/clip/${c.day}.jpg?v=${encodeURIComponent(c.v)}`;
  state.exp.forward = !!c.forward;
  applyClipFit(c);
  if (c.type === "photo") {
    fv.pause();
    fv.hidden = true;
    fp.hidden = false;
    fp.classList.remove("zoom");
    fp.src = `/media/clip/${c.day}.photo?v=${encodeURIComponent(c.v)}`;
    fp.style.setProperty("--kb", `${clipLen(c)}s`);
    void fp.offsetWidth;
    if (p.photo_zoom !== false) fp.classList.add("zoom");
    $("#frame-poster").hidden = true;
    photoTimer = setTimeout(() => { if (state.exp.playing) playIndex(i + 1); }, clipLen(c) * 1000);
  } else {
    fp.hidden = true;
    fv.src = `/media/clip/${c.day}.mp4?v=${encodeURIComponent(c.v)}`;
    fv.muted = !c.sound || (p.music_id && p.music_mode === "remplacer" && !c.forward) || p.clip_volume === 0;
    fv.volume = Math.min(1, p.clip_volume / 100);
    fv.hidden = false;
    fv.play().then(() => { $("#frame-poster").hidden = true; }).catch(() => {});
  }
  $("#pv-pos").textContent = `${dayLabel(c.day)} (${i + 1}/${clips.length})`;
  renderDate(c);
  const next = clips[i + 1];
  if (next) { const pre = new Image(); pre.src = `/media/clip/${next.day}.jpg?v=${encodeURIComponent(next.v)}`; }
}
fv.addEventListener("timeupdate", () => {
  if (!state.exp.playing) return;
  const c = state.exp.clips[state.exp.index];
  if (c && fv.currentTime >= clipLen(c) - 0.03) playIndex(state.exp.index + 1);
});
fv.addEventListener("ended", () => { if (state.exp.playing) playIndex(state.exp.index + 1); });
fv.addEventListener("error", () => { if (state.exp.playing) playIndex(state.exp.index + 1); });

function musicLevel() {
  // volume de la musique dans l'aperçu : fondus + baisse sur les séquences au son mis en avant
  const p = state.exp.prefs, t = (Date.now() - pvStart) / 1000;
  let v = Math.min(1, p.music_volume / 100);
  if (p.fade_in > 0 && t < p.fade_in) v *= t / p.fade_in;
  if (p.fade_out > 0 && pvTotal - t < p.fade_out) v *= Math.max(0, (pvTotal - t) / p.fade_out);
  if (state.exp.forward) v *= p.duck_level / 100;
  return Math.max(0, Math.min(1, v));
}
function startPreview() {
  const p = state.exp.prefs;
  state.exp.playing = true;
  $("#pv-play").textContent = "⏸ Pause";
  const startIndex = state.exp.index >= state.exp.clips.length - 1 ? 0 : state.exp.index;
  pvTotal = state.exp.clips.slice(startIndex).reduce((s, c) => s + clipLen(c), 0);
  pvStart = Date.now();
  if (p.music_id) {
    audio.src = `/media/music/${p.music_id}`;
    audio.volume = musicLevel();
    audio.currentTime = 0;
    audio.play().catch(() => {});
    clearInterval(fadeTimer);
    fadeTimer = setInterval(() => { audio.volume = musicLevel(); }, 80);
  }
  playIndex(startIndex);
}
function stopPreview(reset = false) {
  state.exp.playing = false;
  clearTimeout(photoTimer);
  clearInterval(fadeTimer);
  fv.pause();
  audio.pause();
  if (reset) state.exp.index = 0;
  $("#pv-play").textContent = "▶ Aperçu";
  $("#pv-pos").textContent = "";
}
$("#pv-play").addEventListener("click", () => (state.exp.playing ? stopPreview() : startPreview()));

// ---------------------------------------------------------------- export : lancement et liste
form.addEventListener("submit", async (e) => {
  e.preventDefault();
  stopPreview();
  const p = period();
  try {
    await api("/api/films", json("POST", { ...p, render: { ...state.exp.prefs, ...effFormat(), clip_length: "origine" }, override_format: !!state.exp.override }));
    toast("🎬 Export lancé ! Tu peux fermer l'appli, il continue sur le serveur.");
    renderFilms();
    $("#film-list").scrollIntoView({ behavior: "smooth", block: "start" });
  } catch (err) { toast(err.message); }
});

async function renderFilms() {
  const films = await api("/api/films");
  const list = $("#film-list");
  list.innerHTML = films.length ? "" : '<p class="hint">Aucun export pour l\'instant.</p>';
  for (const f of films) {
    const r = f.params.render || {};
    const res = { 720: "720p", 1080: "1080p", 2160: "4K" }[r.resolution] || "";
    const el = document.createElement("div");
    el.className = "film";
    let badge = '<span class="badge">en attente</span>';
    if (f.status === "prêt") badge = `<span class="badge ok">${Math.floor(f.seconds / 60)} min ${pad(Math.round(f.seconds % 60))}</span>`;
    else if (f.status === "erreur") badge = '<span class="badge err">erreur</span>';
    else if (f.status === "en cours") badge = `<span class="badge">${f.total ? Math.round((f.progress / f.total) * 100) : 0} %</span>`;
    el.innerHTML = `<div class="meta"><div><strong>${esc(f.label)}</strong><small>${esc(r.aspect || "")} · ${res} · ${r.codec === "h265" ? "H.265" : "H.264"}${r.music_id ? " · musique" : ""}</small><small>${new Date(f.created).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" })}</small></div>${badge}</div>`;
    if (f.status === "en cours" || f.status === "en attente") {
      const pct = f.total ? Math.round((f.progress / f.total) * 100) : 0;
      el.insertAdjacentHTML("beforeend", `<div class="progress"><div class="bar" style="width:${pct}%"></div><span>${f.status === "en attente" ? "En file d'attente…" : `Montage ${f.progress}/${f.total}`}</span></div>`);
    } else if (f.status === "prêt") {
      el.insertAdjacentHTML("beforeend", `<video controls playsinline preload="metadata" src="/media/film/${esc(f.id)}.mp4"></video>
        <div class="row"><a class="btn primary" href="/media/film/${esc(f.id)}.mp4?download=1">⬇︎ Télécharger</a><button class="btn danger" data-del="${esc(f.id)}">Supprimer</button></div>`);
    } else {
      el.insertAdjacentHTML("beforeend", `<p class="error">${esc(f.error || "Échec de l'export")}</p><div class="row"><button class="btn danger" data-del="${esc(f.id)}">Supprimer</button></div>`);
    }
    list.appendChild(el);
  }
  $$("[data-del]", list).forEach((b) => b.addEventListener("click", async () => {
    if (!confirm("Supprimer cet export ? Tes séquences ne sont pas touchées.")) return;
    await api(`/api/films/${b.dataset.del}`, { method: "DELETE" });
    renderFilms();
  }));
  clearInterval(state.filmTimer);
  if (films.some((f) => f.status === "en cours" || f.status === "en attente")) state.filmTimer = setInterval(renderFilms, 2500);
}

// ---------------------------------------------------------------- réglages
const sform = $("#settings-form");
let defaultDur = 1;
bindChips($("#default-dur"), (v) => { defaultDur = +v; });
async function loadSettings() {
  $("#acc-name").textContent = state.me.user;
  $("#acc-role").textContent = state.me.role === "admin" ? " (administrateur)" : "";
  $("#acc-storage").textContent = fmtSize(state.me.storage || 0);
  const b = state.me.backup || {};
  const ago = (iso) => { const h = (Date.now() - new Date(iso)) / 36e5; return h < 1 ? "il y a moins d'une heure" : h < 48 ? `il y a ${Math.round(h)} h` : `il y a ${Math.round(h / 24)} jours`; };
  const fresh = b.last_success && (Date.now() - new Date(b.last_success)) < 36 * 36e5;
  $("#acc-backup").classList.toggle("warn", !fresh);
  $("#acc-backup-check").textContent = fresh ? "✓" : "!";
  $("#acc-backup-title").textContent = !b.configured ? "Pas de sauvegarde automatique" : fresh ? "Serveur sauvegardé" : "Sauvegarde en retard";
  $("#acc-backup-text").textContent = !b.configured ? "L'administrateur n'a pas configuré de dossier de sauvegarde."
    : b.last_success ? `Dernière sauvegarde réussie ${ago(b.last_success)}` : "Aucune sauvegarde réussie pour l'instant";
  if (state.me.role === "admin") renderAdmin();
  renderDevices();
  loadFonts().catch(() => {});
  $("#donate-card").hidden = !DONATE_URL;
  if (DONATE_URL) $("#donate-link").href = DONATE_URL;
  const s = await api("/api/settings");
  settingsFormats = s.film_formats;
  state.me.film_formats = s.film_formats;
  renderFormats();
  $("#fmt-editor").hidden = true;
  $("#fmt-change").hidden = false;
  defaultDur = s.clip_duration;
  setChip($("#default-dur"), s.clip_duration);
  sform.keep_originals.checked = s.keep_originals;
  sform.ntfy_url.value = s.ntfy_url;
  renderReminders(s.reminders || []);
  $("#settings-msg").textContent = "";
}
async function saveSettings() {
  await api("/api/settings", json("PUT", {
    clip_duration: defaultDur, keep_originals: sform.keep_originals.checked, film_formats: settingsFormats,
    ntfy_url: sform.ntfy_url.value, reminders: $$("#reminders input").map((i) => i.value).filter(Boolean),
  }));
  state.me.clip_duration = defaultDur;
  state.me.film_formats = settingsFormats;
}
let settingsFormats = [];
let fmtDraft = { aspect: "16:9", fit: "flou" };
function renderFormats() {
  const now = formatFor(state.me.today);
  $("#fmt-list").innerHTML = settingsFormats.map((f, i) => `<div class="fmt-row ${f === now || (f.from === now.from) ? "now" : ""}">
      <span><b>${i === 0 ? "Depuis le début" : `À partir du ${parseIso(f.from).toLocaleDateString("fr-FR")}`}</b><small>${fmtText(f)}${f.from === now.from ? " · en ce moment" : ""}</small></span>
      ${i === 0 ? "" : `<button type="button" data-fmt="${i}" aria-label="Retirer ce changement">✕</button>`}</div>`).join("");
}
$("#fmt-list").addEventListener("click", async (e) => {
  const b = e.target.closest("[data-fmt]");
  if (!b) return;
  settingsFormats.splice(+b.dataset.fmt, 1);
  await saveSettings();
  renderFormats();
  toast("Changement de format retiré");
});
bindChips($("#fmt-aspect"), (v) => { fmtDraft.aspect = v; });
bindChips($("#fmt-fit"), (v) => { fmtDraft.fit = v; });
$("#fmt-change").addEventListener("click", () => {
  const cur = formatFor(state.me.today);
  fmtDraft = { aspect: cur.aspect, fit: cur.fit };
  setChip($("#fmt-aspect"), cur.aspect);
  setChip($("#fmt-fit"), cur.fit);
  const [y] = state.me.today.split("-").map(Number);
  $("#fmt-from").value = settingsFormats.length === 1 && !state.me.total ? state.me.today : `${y + 1}-01-01`;
  $("#fmt-editor").hidden = false;
  $("#fmt-change").hidden = true;
});
$("#fmt-cancel").addEventListener("click", () => { $("#fmt-editor").hidden = true; $("#fmt-change").hidden = false; });
$("#fmt-apply").addEventListener("click", async () => {
  const from = $("#fmt-from").value;
  if (!from) return toast("Choisis une date de début");
  const first = settingsFormats[0];
  const others = settingsFormats.filter((f, i) => i > 0 && f.from !== from);
  // une date avant (ou égale à) tout le reste remplace le format « depuis le début »
  const rest = from <= (others[0]?.from || "9999") && (from <= "2000-01-01" || !state.me.first_day || from <= state.me.first_day)
    ? [{ from: first.from, ...fmtDraft }, ...others]
    : [first, ...others, { from, ...fmtDraft }];
  settingsFormats = rest.sort((a, b) => a.from.localeCompare(b.from));
  try {
    await saveSettings();
    const s = await api("/api/settings");
    settingsFormats = s.film_formats;
    state.me.film_formats = s.film_formats;
    renderFormats();
    $("#fmt-editor").hidden = true;
    $("#fmt-change").hidden = false;
    toast("Format enregistré ✓");
  } catch (err) { toast(err.message); }
});
sform.addEventListener("submit", async (e) => {
  e.preventDefault();
  try { await saveSettings(); $("#settings-msg").textContent = "Enregistré ✓"; } catch (err) { $("#settings-msg").textContent = err.message; }
});
$("#test-notif").addEventListener("click", async () => {
  try {
    await saveSettings();
    await api("/api/settings/test", { method: "POST" });
    $("#settings-msg").textContent = "Alerte envoyée, regarde ton téléphone 📱";
  } catch (err) { $("#settings-msg").textContent = err.message; }
});

function renderReminders(times) {
  $("#reminders").innerHTML = times.map((t) => `<div class="reminder"><input type="time" value="${esc(t)}"><button type="button" aria-label="Retirer">✕</button></div>`).join("");
}
$("#reminders").addEventListener("click", (e) => { if (e.target.closest("button")) e.target.closest(".reminder").remove(); });
$("#reminder-add").addEventListener("click", () => {
  const times = $$("#reminders input").map((i) => i.value);
  if (times.length >= 8) return toast("8 alertes maximum");
  const last = times.sort().pop();
  renderReminders([...times, last ? `${pad(Math.min(23, +last.slice(0, 2) + 1))}:${last.slice(3)}` : "21:00"]);
});
$("#del-account").addEventListener("click", async () => {
  if (!confirm("Supprimer définitivement ton compte et TOUTES tes secondes ? Ce n'est pas réversible.")) return;
  try {
    await api("/api/account", json("DELETE", { password: $("#del-password").value }));
    state.me = null;
    toast("Compte supprimé. Au revoir 👋", 5000);
    showLogin();
  } catch (err) { toast(err.message); }
});

// ---------------------------------------------------------------- mon compte
$("#pw-save").addEventListener("click", async () => {
  const cur = $("#pw-current").value, n1 = $("#pw-new").value, n2 = $("#pw-new2").value;
  const msg = $("#pw-msg");
  if (n1 !== n2) { msg.textContent = "Les deux nouveaux mots de passe ne sont pas identiques"; return; }
  try {
    await api("/api/account/password", json("POST", { current: cur, new: n1 }));
    ["#pw-current", "#pw-new", "#pw-new2"].forEach((x) => { $(x).value = ""; });
    msg.textContent = "Mot de passe changé ✓ (tes autres appareils ont été déconnectés)";
  } catch (err) { msg.textContent = err.message; }
});

// ---------------------------------------------------------------- téléphones (appli mobile)
let pairTimer = null;
async function renderDevices() {
  const list = await api("/api/devices");
  $("#devices").innerHTML = list.map((d) => `<div class="admin-item"><div class="top"><strong>${esc(d.name)}</strong>
      <button class="icon-btn" data-dev="${esc(d.id)}" aria-label="Déconnecter" title="Déconnecter">✕</button></div>
      <small>Connecté le ${new Date(d.created).toLocaleDateString("fr-FR")} · dernière synchro : ${d.last_seen ? new Date(d.last_seen).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "jamais"}</small></div>`).join("");
  $$("[data-dev]").forEach((b) => b.addEventListener("click", async () => {
    if (!confirm("Déconnecter ce téléphone ? Il devra être reconnecté avec un nouveau QR code.")) return;
    await api(`/api/devices/${b.dataset.dev}`, { method: "DELETE" });
    renderDevices();
  }));
}
$("#pair-btn").addEventListener("click", async () => {
  try {
    const r = await api("/api/devices/pair", { method: "POST" });
    $("#pair-qr").innerHTML = r.qr_svg;
    $("#pair-server").textContent = r.server;
    $("#pair-code").textContent = r.code;
    $("#pair-box").hidden = false;
    let left = r.expires_in;
    clearInterval(pairTimer);
    const tick = () => {
      left -= 1;
      $("#pair-left").textContent = `${Math.floor(left / 60)}:${pad(left % 60)}`;
      if (left <= 0) { clearInterval(pairTimer); $("#pair-box").hidden = true; renderDevices(); }
    };
    $("#pair-left").textContent = "10:00";
    pairTimer = setInterval(tick, 1000);
  } catch (err) { toast(err.message); }
});

// ---------------------------------------------------------------- administration
function showLink(token, kind, who) {
  const path = kind === "invite" ? "invitation" : "reinitialiser";
  $("#link-value").value = `${location.origin}/#/${path}/${token}`;
  $("#link-label").textContent = kind === "invite" ? `Lien d'invitation${who ? ` pour ${who}` : ""} :` : `Lien de réinitialisation pour « ${who} » (valable 2 jours) :`;
  $("#link-box").hidden = false;
  $("#link-box").scrollIntoView({ behavior: "smooth", block: "center" });
}
$("#link-copy").addEventListener("click", async () => {
  const v = $("#link-value").value;
  try { await navigator.clipboard.writeText(v); toast("Lien copié ✓"); }
  catch (_) { $("#link-value").select(); document.execCommand("copy"); toast("Lien copié ✓"); }
});
$("#inv-create").addEventListener("click", async () => {
  try {
    const r = await api("/api/admin/invites", json("POST", { role: $("#inv-role").value, days: +$("#inv-days").value, note: $("#inv-note").value }));
    showLink(r.token, "invite", $("#inv-note").value);
    $("#inv-note").value = "";
    renderAdmin(false);
  } catch (err) { toast(err.message); }
});
async function renderBackup() {
  let b;
  try { b = await api("/api/admin/backup"); } catch (_) { return; }
  const when = (v) => (v ? new Date(v).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "jamais");
  $("#bk-run").disabled = !b.configured || b.running;
  if (!b.configured) {
    $("#bk-title").textContent = "Désactivée";
    $("#bk-badge").innerHTML = '<span class="badge off">à configurer</span>';
    $("#bk-text").textContent = "Ajoute un volume de sauvegarde et BACKUP_DIR dans le compose (voir le README).";
    $("#bk-conf").textContent = "";
    return;
  }
  $("#bk-title").textContent = b.running ? "Sauvegarde en cours…" : `Dernière réussite : ${when(b.last_success)}`;
  $("#bk-badge").innerHTML = b.running ? '<span class="badge">en cours</span>' : b.ok === false ? '<span class="badge err">échec</span>' : b.ok ? '<span class="badge ok">OK</span>' : "";
  $("#bk-text").textContent = b.ok === false ? `Erreur : ${b.error}` : b.finished ? `${b.files_copied || 0} fichier(s) copié(s) sur ${b.files_total || 0} · ${b.copies} copie(s) de la base · ${b.seconds} s` : "";
  $("#bk-conf").textContent = `Chaque nuit à ${b.time} · ${b.keep} copies de la base gardées · vidéos ${b.media ? "incluses" : "non incluses"}${b.films ? ", exports inclus" : ""}`;
  if (b.running) setTimeout(renderBackup, 3000);
}
$("#rescan-run").addEventListener("click", async () => {
  try { const r = await api("/api/admin/rescan", { method: "POST" }); toast(`Dossiers relus : ${r.days} jour(s) trouvés`); }
  catch (err) { toast(err.message); }
});
$("#bk-run").addEventListener("click", async () => {
  try { await api("/api/admin/backup", { method: "POST" }); toast("Sauvegarde lancée"); setTimeout(renderBackup, 800); }
  catch (err) { toast(err.message); }
});
async function renderAdmin(hideLink = true) {
  if (hideLink) $("#link-box").hidden = true;
  renderBackup();
  let data;
  try { data = await api("/api/admin/users"); } catch (err) { toast(err.message); return; }
  const fmtD = (v) => (v ? new Date(v).toLocaleDateString("fr-FR") : "jamais");
  $("#admin-users").innerHTML = data.users.map((u) => {
    const me = u.username === state.me.user;
    const badges = `${u.role === "admin" ? '<span class="badge admin">admin</span>' : ""}${u.disabled ? ' <span class="badge off">désactivé</span>' : ""}`;
    return `<div class="admin-item" data-user="${esc(u.username)}">
      <div class="top"><strong>${esc(u.username)}${me ? " (toi)" : ""}</strong><span>${badges}</span></div>
      <small>${u.clips} seconde${u.clips > 1 ? "s" : ""} · ${fmtSize(u.storage)} · dernière seconde : ${u.last_clip ? parseIso(u.last_clip).toLocaleDateString("fr-FR") : "aucune"}</small>
      <small>Créé le ${fmtD(u.created)} · dernière connexion : ${fmtD(u.last_login)}</small>
      ${me ? "" : `<div class="actions">
        <button data-act="role">${u.role === "admin" ? "Retirer admin" : "Passer admin"}</button>
        <button data-act="toggle">${u.disabled ? "Réactiver" : "Désactiver"}</button>
        <button data-act="reset">Lien mot de passe</button>
        <button data-act="delete" class="danger">Supprimer</button></div>`}
    </div>`;
  }).join("");
  const kinds = { invite: "Invitation", reset: "Réinitialisation" };
  $("#admin-tokens-title").hidden = !data.tokens.length;
  $("#admin-tokens").innerHTML = data.tokens.map((t) => `<div class="admin-item">
      <div class="top"><strong>${kinds[t.kind]}${t.kind === "reset" ? ` · ${esc(t.username)}` : ` · ${t.role === "admin" ? "administrateur" : "utilisateur"}`}</strong>
      <button class="icon-btn" data-revoke="${esc(t.id)}" aria-label="Révoquer" title="Révoquer">✕</button></div>
      <small>${t.note ? `${esc(t.note)} · ` : ""}expire le ${new Date(t.expires * 1000).toLocaleDateString("fr-FR")}</small></div>`).join("");
  $$("[data-revoke]").forEach((b) => b.addEventListener("click", async () => {
    await api(`/api/admin/tokens/${b.dataset.revoke}`, { method: "DELETE" });
    renderAdmin(false);
  }));
  $$(".admin-item[data-user] [data-act]").forEach((b) => b.addEventListener("click", async () => {
    const name = b.closest("[data-user]").dataset.user;
    const u = data.users.find((x) => x.username === name);
    try {
      if (b.dataset.act === "role") await api(`/api/admin/users/${encodeURIComponent(name)}`, json("PUT", { role: u.role === "admin" ? "user" : "admin" }));
      if (b.dataset.act === "toggle") await api(`/api/admin/users/${encodeURIComponent(name)}`, json("PUT", { disabled: !u.disabled }));
      if (b.dataset.act === "reset") { const r = await api(`/api/admin/users/${encodeURIComponent(name)}/reset`, { method: "POST" }); showLink(r.token, "reset", name); }
      if (b.dataset.act === "delete") {
        const typed = prompt(`Supprimer « ${name} » ET toutes ses vidéos, musiques et exports (sauvegardes comprises) ? C'est définitif.\nTape son identifiant pour confirmer :`);
        if (typed !== name) { if (typed !== null) toast("Identifiant incorrect, rien n'a été supprimé"); return; }
        await api(`/api/admin/users/${encodeURIComponent(name)}`, json("DELETE", { confirm: name }));
        toast(`Compte « ${name} » supprimé`);
      }
      renderAdmin(b.dataset.act !== "reset");
    } catch (err) { toast(err.message); }
  }));
}

// ---------------------------------------------------------------- démarrage

// ---------- guide de premier lancement ----------
const ob = { step: 0, dur: 1, aspect: "16:9", fit: "flou" };
const FIT_HELP = {
  flou: "La vidéo garde tout son cadre, et le vide autour est rempli par une version floutée d'elle-même. Joli et rien n'est coupé.",
  recadrer: "La vidéo est zoomée pour remplir tout l'écran. Plein cadre, mais les bords sont coupés.",
  bandes: "La vidéo garde tout son cadre, avec des bandes noires autour. Sobre, façon cinéma.",
};
function obPick(id, v) { document.querySelectorAll(`#${id} [data-v]`).forEach((b) => b.classList.toggle("on", b.dataset.v === String(v))); }
function obRender() {
  document.querySelectorAll("#onboard .ob-step").forEach((s) => (s.hidden = Number(s.dataset.step) !== ob.step));
  document.querySelectorAll("#ob-dots i").forEach((d, i) => d.classList.toggle("on", i === ob.step));
  $("#ob-back").style.visibility = ob.step === 0 ? "hidden" : "visible";
  $("#ob-next").textContent = ["Commencer", "Suivant", "Suivant", "C'est parti !"][ob.step];
  $("#ob-skip").hidden = ob.step === 3;
  obPick("ob-dur", ob.dur); obPick("ob-aspect", ob.aspect); obPick("ob-fit", ob.fit);
  const year = Math.round(365 * ob.dur), min = Math.floor(year / 60), sec = year % 60;
  $("#ob-dur-info").textContent = `Un mois ≈ ${Math.round(30 * ob.dur)} s de film · une année complète ≈ ${min} min ${String(sec).padStart(2, "0")} s`;
  $("#ob-fit-info").textContent = FIT_HELP[ob.fit];
  $("#ob-recap").innerHTML = `<div>Durée par jour <b>${String(ob.dur).replace(".", ",")} s</b></div>
    <div>Format <b>${esc(ASPECT_NAMES[ob.aspect] || ob.aspect)}</b></div>
    <div>Si le format diffère <b>${esc(FIT_NAMES[ob.fit] || ob.fit)}</b></div>`;
}
function openOnboarding() {
  const me = state.me, f = (me.film_formats || [])[0] || {};
  Object.assign(ob, { step: 0, dur: me.clip_duration || 1, aspect: f.aspect || "16:9", fit: f.fit || "flou" });
  if (![1, 1.5, 2, 3].includes(ob.dur)) ob.dur = 1;
  obRender();
  const d = $("#onboard"); if (!d.open) d.showModal();
}
async function obFinish(skip) {
  try {
    await api("/api/onboarding", json("POST", skip ? { skip: true } : { clip_duration: ob.dur, aspect: ob.aspect, fit: ob.fit }));
  } catch (e) { alert(e.message || "Erreur"); return; }
  $("#onboard").close();
  await refreshMe();
  route();
}
$("#ob-dur").addEventListener("click", (e) => { const b = e.target.closest("[data-v]"); if (b) { ob.dur = Number(b.dataset.v); obRender(); } });
$("#ob-aspect").addEventListener("click", (e) => { const b = e.target.closest("[data-v]"); if (b) { ob.aspect = b.dataset.v; obRender(); } });
$("#ob-fit").addEventListener("click", (e) => { const b = e.target.closest("[data-v]"); if (b) { ob.fit = b.dataset.v; obRender(); } });
$("#ob-next").addEventListener("click", () => { if (ob.step < 3) { ob.step++; obRender(); } else obFinish(false); });
$("#ob-back").addEventListener("click", () => { if (ob.step > 0) { ob.step--; obRender(); } });
$("#ob-skip").addEventListener("click", () => obFinish(true));
$("#onboard").addEventListener("cancel", (e) => e.preventDefault());
$("#ob-replay").addEventListener("click", () => openOnboarding());


// ---------- polices importées ----------
async function loadFonts() {
  const fonts = await api("/api/fonts");
  state.exp.fonts = fonts.fonts; state.exp.defaultFont = fonts.default;
  const sel = $("#font-select"), cur = sel.value;
  sel.innerHTML = fonts.fonts.map((f) => `<option value="${esc(f.id)}">${f.custom ? "★ " : ""}${esc(f.name)}</option>`).join("");
  if (cur) sel.value = cur;
  const mine = fonts.fonts.filter((f) => f.custom), admin = state.me.role === "admin";
  $("#font-list").innerHTML = mine.length ? mine.map((f, i) => `<div class="admin-item"><div class="top"><span class="font-prev" id="fp-${i}">${esc(f.name)}</span>
    ${admin ? `<button type="button" class="linkish danger-link" data-font-del="${esc(f.id)}">Supprimer</button>` : ""}</div></div>`).join("")
    : `<p class="hint">Aucune police importée pour l'instant.</p>`;
  mine.forEach((f, i) => {
    const fam = "prev-" + i + "-" + f.name.replace(/[^a-z0-9]/gi, "");
    new FontFace(fam, `url("/api/fonts/file?id=${encodeURIComponent(f.id)}")`).load()
      .then((ff) => { document.fonts.add(ff); const el = $("#fp-" + i); if (el) el.style.fontFamily = `"${fam}"`; }).catch(() => {});
  });
}
$("#font-input").addEventListener("change", async (e) => {
  const files = [...e.target.files]; e.target.value = "";
  const msg = $("#font-msg"); let ok = 0; const bad = [];
  for (const f of files) {
    msg.textContent = `Import de ${f.name}…`;
    const fd = new FormData(); fd.append("file", f);
    try { await api("/api/fonts", { method: "POST", body: fd }); ok++; } catch (err) { bad.push(`${f.name} : ${err.message}`); }
  }
  msg.textContent = (ok ? `✓ ${ok} police${ok > 1 ? "s" : ""} importée${ok > 1 ? "s" : ""}. ` : "") + bad.join(" · ");
  await loadFonts();
});
$("#font-list").addEventListener("click", async (e) => {
  const b = e.target.closest("[data-font-del]"); if (!b) return;
  if (!confirm("Supprimer cette police ? Les films déjà exportés ne changent pas.")) return;
  try { await api("/api/fonts?id=" + encodeURIComponent(b.dataset.fontDel), { method: "DELETE" }); } catch (err) { alert(err.message); }
  await loadFonts();
});

async function boot() {
  if (await handleTokenLink()) return;
  try { await refreshMe(); } catch (_) { return; }
  state.month = state.me.today.slice(0, 7);
  $("#view-login").hidden = true;
  $("#app").hidden = false;
  route();
}
window.addEventListener("hashchange", () => { if (/^#\/(invitation|reinitialiser)\//.test(location.hash)) handleTokenLink(); });
if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
document.addEventListener("visibilitychange", () => { if (!document.hidden && state.me) refreshMe().catch(() => {}); });
boot();


// ---------------------------------------------------------------- mode sauvegarde : projets envoyés par le téléphone
async function loadLiteProjects() {
  if (state.liteLoaded) return;
  state.liteLoaded = true;
  let st = {};
  try { st = await api("/api/mobile/state"); } catch (e) { st = {}; }
  const projects = (st.projets || []).slice().sort((a, b) => (a.debut < b.debut ? 1 : -1));
  state.liteProjects = projects;
  const box = $("#lite-projects");
  const info = $("#lite-phone-state");
  if (info) info.textContent = projects.length
    ? `Reçu du téléphone : ${projects.length} projet${projects.length > 1 ? "s" : ""} et ses réglages.`
    : "Le téléphone n'a pas encore envoyé ses projets et réglages (ils arrivent à la prochaine sauvegarde).";
  if (!projects.length) { box.innerHTML = ""; return; }
  const color = (c) => "#" + (Number(c) >>> 0).toString(16).padStart(8, "0").slice(2);
  box.innerHTML = [`<button type="button" data-p="">Tout</button>`].concat(projects.map((p, i) =>
    `<button type="button" data-p="${i}"><i style="display:inline-block;width:10px;height:10px;border-radius:50%;background:${color(p.couleur)};margin-right:6px"></i>${esc(p.nom)}</button>`)).join("");
  const pick = (i) => {
    state.liteProject = i === "" ? null : projects[Number(i)];
    $$("#lite-projects button").forEach((b) => b.classList.toggle("on", b.dataset.p === String(i)));
    const p = state.liteProject;
    $("#lite-project-info").textContent = p ? `Du ${dayLabel(p.debut)} au ${dayLabel(p.fin)}` : "";
    if (p) { const end = p.fin < state.me.today ? p.fin : state.me.today; state.month = end.slice(0, 7); }
    renderCalendar();
  };
  $$("#lite-projects button").forEach((b) => b.addEventListener("click", () => pick(b.dataset.p)));
  $$("#lite-projects button")[0].classList.add("on");
}
