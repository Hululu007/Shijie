// 「千星全量开源」compact first-screen live GitHub Star banner shared by every theme.
// Races GitHub API + Shields.io JSON in parallel so shared-IP 403 rate limits never break the count.
import { LINKS, h, s } from "./kit.js";

export const STAR_GOAL = 1000;
export const STAR_REPO = "ingriddaleusag-dotcom/Koreplay-site";
export const STAR_REPO_URL = LINKS.repo;
export const PLUGIN_SDK_REPO = "ingriddaleusag-dotcom/koreplay-plugin-sdk";
export const PLUGIN_SDK_URL = LINKS.pluginSdk;
const API_URL = `https://api.github.com/repos/${STAR_REPO}`;
const SHIELDS_URL = `https://img.shields.io/github/stars/${STAR_REPO}.json`;
const CACHE_KEY = "koreplay.stars.v2";
const CACHE_TTL = 2 * 60 * 1000;

const reduced = () => matchMedia("(prefers-reduced-motion: reduce)").matches;

/* ================================================================ live data store */

function parsePreviewOverride() {
  try {
    const raw = new URLSearchParams(location.search).get("stars");
    if (raw == null || raw.trim() === "") return null;
    const n = Number(raw);
    if (Number.isFinite(n) && n >= 0) return Math.floor(n);
  } catch (_) { /* ignore */ }
  return null;
}

function parseShieldsCount(raw) {
  if (typeof raw === "number" && Number.isFinite(raw)) return Math.floor(raw);
  if (typeof raw !== "string") return null;
  const cleaned = raw.trim().toLowerCase().replace(/,/g, "");
  const match = cleaned.match(/^([\d.]+)\s*([km])?$/);
  if (!match) return null;
  const base = Number(match[1]);
  if (!Number.isFinite(base)) return null;
  const mul = match[2] === "m" ? 1_000_000 : match[2] === "k" ? 1_000 : 1;
  return Math.round(base * mul);
}

function readCache() {
  try {
    const raw = localStorage.getItem(CACHE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (typeof parsed?.count === "number" && typeof parsed?.ts === "number") return parsed;
  } catch (_) { /* ignore */ }
  return null;
}

function writeCache(data) {
  try { localStorage.setItem(CACHE_KEY, JSON.stringify(data)); } catch (_) { /* ignore */ }
}

const previewOverride = parsePreviewOverride();
const initialCache = previewOverride == null ? readCache() : null;

const starStore = {
  count: previewOverride ?? initialCache?.count ?? null,
  ts: previewOverride != null ? Date.now() : (initialCache?.ts ?? null),
  status: previewOverride != null ? "preview" : (initialCache ? "cached" : "loading"),
  fetching: false,
  goal: STAR_GOAL,
};

const listeners = new Set();
function emit() {
  const snapshot = getStarState();
  for (const fn of [...listeners]) {
    try { fn(snapshot); } catch (_) { /* keep notifying */ }
  }
}

export function getStarState() {
  const count = starStore.count;
  const remaining = count == null ? null : Math.max(0, starStore.goal - count);
  const ratio = count == null ? 0 : Math.min(1, Math.max(0, count / starStore.goal));
  const percent = ratio * 100;
  const unlocked = count != null && count >= starStore.goal;
  return { ...starStore, remaining, ratio, percent, unlocked };
}

export function subscribeStars(listener) {
  listeners.add(listener);
  listener(getStarState());
  ensureStarsLoaded();
  return () => listeners.delete(listener);
}

function fetchGitHub() {
  return fetch(API_URL, {
    headers: { Accept: "application/vnd.github+json" },
    cache: "no-store",
  })
    .then((res) => (res.ok ? res.json() : Promise.reject(new Error(`HTTP ${res.status}`))))
    .then((data) => {
      if (typeof data?.stargazers_count !== "number") throw new Error("Invalid GitHub payload");
      return data.stargazers_count;
    });
}

function fetchShields() {
  return fetch(SHIELDS_URL, { cache: "no-store" })
    .then((res) => (res.ok ? res.json() : Promise.reject(new Error(`HTTP ${res.status}`))))
    .then((data) => {
      const parsed = parseShieldsCount(data?.value ?? data?.message);
      if (parsed == null) throw new Error("Invalid Shields payload");
      return parsed;
    });
}

let inflight = null;

export function refreshStars(force = false) {
  if (previewOverride != null) return Promise.resolve(getStarState());
  if (!force && starStore.ts && Date.now() - starStore.ts < CACHE_TTL && starStore.status === "live") {
    return Promise.resolve(getStarState());
  }
  if (inflight) return inflight;

  starStore.fetching = true;
  emit();

  // Race GitHub API and Shields.io in parallel so whichever succeeds first updates immediately.
  inflight = Promise.any([fetchGitHub(), fetchShields()])
    .then((count) => {
      starStore.count = count;
      starStore.ts = Date.now();
      starStore.status = "live";
      writeCache({ count, ts: starStore.ts });
      return getStarState();
    })
    .catch(() => {
      if (starStore.count == null) starStore.status = "fallback";
      else if (starStore.status === "loading") starStore.status = "cached";
      return getStarState();
    })
    .finally(() => {
      starStore.fetching = false;
      inflight = null;
      emit();
    });

  return inflight;
}

function ensureStarsLoaded() {
  if (previewOverride != null) return;
  const fresh = starStore.ts && Date.now() - starStore.ts < CACHE_TTL;
  if (!fresh || starStore.status === "loading") refreshStars(false);
}

/* ================================================================ svg icons */

const ICON_PATHS = {
  star: '<path d="M12 2.4l2.92 5.92 6.53.95-4.72 4.6 1.11 6.5L12 17.3l-5.84 3.07 1.11-6.5-4.72-4.6 6.53-.95L12 2.4z" fill="currentColor" stroke="none"/>',
  github: '<path d="M12 2.5a9.5 9.5 0 0 0-3 18.5c.48.09.65-.2.65-.46v-1.7c-2.66.58-3.22-1.28-3.22-1.28-.44-1.1-1.06-1.4-1.06-1.4-.87-.6.07-.59.07-.59.96.07 1.46.98 1.46.98.85 1.46 2.24 1.04 2.78.8.09-.62.34-1.04.61-1.28-2.12-.24-4.35-1.06-4.35-4.72 0-1.04.37-1.9.98-2.56-.1-.24-.43-1.22.09-2.54 0 0 .8-.26 2.62.98a9.1 9.1 0 0 1 4.78 0c1.82-1.24 2.62-.98 2.62-.98.52 1.32.2 2.3.1 2.54.61.66.98 1.52.98 2.56 0 3.67-2.24 4.48-4.37 4.71.35.3.65.89.65 1.8v2.66c0 .26.17.56.66.46A9.5 9.5 0 0 0 12 2.5Z" fill="currentColor" stroke="none"/>',
  share: '<circle cx="17.5" cy="5.5" r="2.5"/><circle cx="6.5" cy="12" r="2.5"/><circle cx="17.5" cy="18.5" r="2.5"/><path d="M8.7 10.7l6.6-3.9M8.7 13.3l6.6 3.9"/>',
  refresh: '<path d="M20 12a8 8 0 1 1-2.34-5.66M20 4v4.8h-4.8"/>',
  arrowUpRight: '<path d="M7 17L17 7M9 7h8v8"/>',
  code: '<path d="M8 9l-3 3 3 3M16 9l3 3-3 3M13.5 6.5l-3 11"/>',
};

function ic(name, cls = "") {
  const svg = s("svg", {
    class: `os-ic ${cls}`,
    viewBox: "0 0 24 24",
    fill: "none",
    stroke: "currentColor",
    "stroke-width": "2",
    "stroke-linecap": "round",
    "stroke-linejoin": "round",
    "aria-hidden": "true",
  });
  svg.innerHTML = ICON_PATHS[name] || "";
  return svg;
}

const fmtNum = (n) => (n == null ? "—" : n.toLocaleString("zh-CN"));

function formatPct(pct) {
  if (pct >= 100) return "100%";
  if (pct >= 10) return `${pct.toFixed(1)}%`;
  if (pct > 0) return `${pct.toFixed(2)}%`;
  return "0%";
}

/* ================================================================ lightweight starfield canvas */

function createStarfield(canvas, banner, getProgress) {
  const ctx2d = canvas.getContext("2d");
  if (!ctx2d) return { burst() {}, setWarp() {}, stop() {} };

  let width = 0;
  let height = 0;
  let dpr = 1;
  let raf = 0;
  let visible = false;
  let warp = false;
  let warpLevel = 0;
  let lastTime = 0;

  const stars = Array.from({ length: 64 }, (_, i) => ({
    idx: i,
    x: Math.random(),
    y: Math.random(),
    vx: (Math.random() - 0.5) * 0.018,
    vy: (Math.random() - 0.5) * 0.014,
    r: 0.9 + Math.random() * 1.5,
    phase: Math.random() * Math.PI * 2,
    speed: 1.0 + Math.random() * 1.8,
  }));

  const bursts = [];

  function palette() {
    const style = getComputedStyle(banner);
    return {
      gold: style.getPropertyValue("--os-gold").trim() || "#f59e0b",
      accent: style.getPropertyValue("--os-a").trim() || "#3b82f6",
    };
  }

  function resize() {
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    width = rect.width;
    height = rect.height;
    canvas.width = Math.round(width * dpr);
    canvas.height = Math.round(height * dpr);
    ctx2d.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function burst(clientX, clientY, amount = 34) {
    const rect = canvas.getBoundingClientRect();
    const ox = clientX != null ? clientX - rect.left : width * 0.85;
    const oy = clientY != null ? clientY - rect.top : height * 0.5;
    for (let i = 0; i < amount; i++) {
      const angle = (Math.PI * 2 * i) / amount + (Math.random() - 0.5) * 0.5;
      const speed = 60 + Math.random() * 190;
      bursts.push({
        x: ox,
        y: oy,
        vx: Math.cos(angle) * speed,
        vy: Math.sin(angle) * speed - 20,
        life: 1,
        decay: 0.85 + Math.random() * 0.8,
        size: 1.5 + Math.random() * 2.8,
        gold: Math.random() > 0.2,
      });
    }
    if (reduced()) renderFrame(0.016);
  }

  function renderFrame(dt) {
    if (!width || !height) return;
    const { gold, accent } = palette();
    const litCount = Math.max(8, Math.round(getProgress() * stars.length));
    warpLevel += ((warp ? 1 : 0) - warpLevel) * Math.min(1, dt * 6);
    const speedMul = 1 + warpLevel * 4.2;

    ctx2d.clearRect(0, 0, width, height);

    const pts = [];
    for (let i = 0; i < stars.length; i++) {
      const st = stars[i];
      if (!reduced()) {
        st.x += st.vx * dt * speedMul;
        st.y += st.vy * dt * speedMul;
        if (st.x < 0.01 || st.x > 0.99) st.vx *= -1;
        if (st.y < 0.04 || st.y > 0.96) st.vy *= -1;
        st.phase += dt * st.speed;
      }
      pts.push({ x: st.x * width, y: st.y * height, lit: i < litCount, st });
    }

    // Subtle constellation links among lit stars
    ctx2d.lineWidth = 0.75;
    for (let i = 0; i < pts.length; i++) {
      const a = pts[i];
      if (!a.lit) continue;
      for (let j = i + 1; j < Math.min(i + 10, pts.length); j++) {
        const b = pts[j];
        if (!b.lit) continue;
        const dist = Math.hypot(a.x - b.x, a.y - b.y);
        if (dist < 110) {
          ctx2d.strokeStyle = gold;
          ctx2d.globalAlpha = (1 - dist / 110) * 0.25;
          ctx2d.beginPath();
          ctx2d.moveTo(a.x, a.y);
          ctx2d.lineTo(b.x, b.y);
          ctx2d.stroke();
        }
      }
    }

    for (const p of pts) {
      const pulse = 0.6 + 0.4 * Math.sin(p.st.phase);
      if (p.lit) {
        ctx2d.fillStyle = gold;
        ctx2d.globalAlpha = 0.2 * pulse;
        ctx2d.beginPath();
        ctx2d.arc(p.x, p.y, p.st.r * 2.8, 0, Math.PI * 2);
        ctx2d.fill();
        ctx2d.globalAlpha = 0.85 * pulse;
        ctx2d.beginPath();
        ctx2d.arc(p.x, p.y, p.st.r, 0, Math.PI * 2);
        ctx2d.fill();
      } else {
        ctx2d.fillStyle = "#94a3b8";
        ctx2d.globalAlpha = 0.22 * pulse;
        ctx2d.beginPath();
        ctx2d.arc(p.x, p.y, p.st.r * 0.7, 0, Math.PI * 2);
        ctx2d.fill();
      }
    }
    ctx2d.globalAlpha = 1;

    for (let i = bursts.length - 1; i >= 0; i--) {
      const b = bursts[i];
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      b.vy += 150 * dt;
      b.vx *= 0.98;
      b.life -= b.decay * dt;
      if (b.life <= 0) { bursts.splice(i, 1); continue; }
      ctx2d.fillStyle = b.gold ? gold : accent;
      ctx2d.globalAlpha = Math.max(0, b.life);
      ctx2d.beginPath();
      ctx2d.arc(b.x, b.y, b.size * b.life, 0, Math.PI * 2);
      ctx2d.fill();
    }
    ctx2d.globalAlpha = 1;
  }

  function tick(now) {
    if (!visible || document.hidden || !canvas.isConnected) { raf = 0; return; }
    if (!lastTime) lastTime = now;
    const dt = Math.min(0.06, (now - lastTime) / 1000);
    lastTime = now;
    renderFrame(dt);
    raf = requestAnimationFrame(tick);
  }

  function start() {
    if (raf || !visible || document.hidden) return;
    if (reduced()) { resize(); renderFrame(0.016); return; }
    lastTime = 0;
    raf = requestAnimationFrame(tick);
  }

  function stop() {
    if (raf) { cancelAnimationFrame(raf); raf = 0; }
  }

  const ro = new ResizeObserver(() => {
    resize();
    if (reduced() && visible) renderFrame(0.016);
  });
  ro.observe(canvas);

  const io = new IntersectionObserver((entries) => {
    visible = entries.some((e) => e.isIntersecting);
    if (visible) { resize(); start(); }
    else stop();
  }, { rootMargin: "80px" });
  io.observe(banner);

  const onVis = () => (document.hidden ? stop() : start());
  document.addEventListener("visibilitychange", onVis);

  return {
    burst,
    setWarp(on) { warp = on; },
    stop() {
      stop();
      ro.disconnect();
      io.disconnect();
      document.removeEventListener("visibilitychange", onVis);
    },
  };
}

function tweenNumber(el, from, to, formatter, duration = 700) {
  if (reduced() || from === to || !Number.isFinite(from)) {
    el.textContent = formatter(to);
    return;
  }
  const start = performance.now();
  const step = (now) => {
    if (!el.isConnected) return;
    const t = Math.min(1, (now - start) / duration);
    const eased = 1 - Math.pow(1 - t, 3);
    el.textContent = formatter(from + (to - from) * eased);
    if (t < 1) requestAnimationFrame(step);
    else el.textContent = formatter(to);
  };
  requestAnimationFrame(step);
}

/* ================================================================ compact first-screen banner */

/**
 * Compact, high-impact first-screen 1,000-Star Open-Source Banner.
 * Designed to sit at the very top of <main> above the fold across all 8 themes.
 */
export function starCampaign({ id = "os-stars", variant = "studio", ctx = null } = {}) {
  let shownCount = null;
  let shownRemain = null;
  let shownPct = null;
  let currentRatio = 0;

  const canvas = h("canvas", { class: "os-canvas", "aria-hidden": "true" });

  const liveDot = h("span", { class: "os-dot", "aria-hidden": "true" });
  const titleEl = h("h2", { class: "os-title", id: `${id}-title` },
    "Star 满 ",
    h("span", { class: "os-gold" }, "1,000"),
    "，代码",
    h("span", { class: "os-glow" }, "全部开源"));

  const repoLink = h("a", {
    class: "os-repo",
    href: STAR_REPO_URL,
    target: "_blank",
    rel: "noreferrer",
  }, ic("github", "os-ic-xs"), h("span", null, "Koreplay-site"));

  const currentVal = h("strong", { class: "os-num" }, "—");
  const remainBadge = h("span", { class: "os-remain" }, "计算中…");
  const pctBadge = h("span", { class: "os-pct" }, "0%");

  const refreshBtn = h("button", {
    class: "os-icon-btn",
    type: "button",
    title: "刷新实时 Star 数",
    "aria-label": "刷新实时 Star 数",
    onclick: () => refreshStars(true),
  }, ic("refresh", "os-ic-xs"));

  const shareBtn = h("button", {
    class: "os-icon-btn",
    type: "button",
    title: "复制仓库链接拉人助力",
    "aria-label": "复制仓库链接拉人助力",
    onclick: async () => {
      const st = getStarState();
      const progressText = st.count != null ? `目前 ${st.count} ★，还差 ${st.remaining} ★` : "一起助力冲刺 1,000 ★";
      const text = `Koreplay Star 满 1,000 即全部开源！${progressText}，快来点亮 Star：${STAR_REPO_URL}`;
      if (ctx?.copy) await ctx.copy(text, "已复制助力链接，快去分享吧！");
      else try { await navigator.clipboard.writeText(text); } catch (_) { /* ignore */ }
    },
  }, ic("share", "os-ic-xs"));

  const primaryCta = h("a", {
    class: "os-cta",
    href: STAR_REPO_URL,
    target: "_blank",
    rel: "noreferrer",
    onclick: (e) => {
      field.burst(e.clientX, e.clientY, 44);
      ctx?.toast?.("前往 GitHub 点击右上角 ★ Star，助力全量开源！");
    },
    onpointerenter: () => field.setWarp(true),
    onpointerleave: () => field.setWarp(false),
  },
    h("span", { class: "os-cta-shine", "aria-hidden": "true" }),
    ic("star", "os-cta-star"),
    h("span", null, "去点亮 Star"),
    ic("arrowUpRight", "os-ic-xs"));

  const sdkStrip = h("a", {
    class: "os-sdk-bar",
    href: PLUGIN_SDK_URL,
    target: "_blank",
    rel: "noreferrer",
    "aria-label": "前往 Koreplay 插件开发 SDK 开源仓库",
  },
    h("span", { class: "os-sdk-badge" }, ic("code", "os-ic-xs"), h("span", null, "过半解锁")),
    h("span", { class: "os-sdk-copy" },
      h("b", null, "Star 过半感谢支持！插件编写仓库已正式开源"),
      h("span", { class: "os-sdk-desc" }, "Android 插件 SDK、可运行调试宿主与未签名审核包构建工具")),
    h("span", { class: "os-sdk-link" },
      ic("github", "os-ic-xs"),
      h("span", null, "koreplay-plugin-sdk"),
      ic("arrowUpRight", "os-ic-xs")));

  const barFill = h("div", { class: "os-bar-fill" }, h("span", { class: "os-bar-spark", "aria-hidden": "true" }));
  const barTrack = h("div", {
    class: "os-bar",
    role: "progressbar",
    "aria-label": "距离 1,000 Star 全量开源进度",
    "aria-valuemin": "0",
    "aria-valuemax": String(STAR_GOAL),
    "aria-valuenow": "0",
  }, barFill);

  const banner = h("div", { class: "os-banner" },
    canvas,
    h("div", { class: "os-spotlight", "aria-hidden": "true" }),
    h("div", { class: "os-row" },
      h("div", { class: "os-left" },
        h("div", { class: "os-tags" },
          h("span", { class: "os-tag" }, liveDot, h("span", null, "千星开源计划")),
          repoLink),
        titleEl),
      h("div", { class: "os-stats" },
        h("div", { class: "os-count-wrap" },
          ic("star", "os-star-ic"),
          currentVal,
          h("span", { class: "os-goal" }, "/ 1,000")),
        h("div", { class: "os-sub-stats" }, remainBadge, pctBadge)),
      h("div", { class: "os-actions" },
        primaryCta,
        shareBtn,
        refreshBtn)),
    sdkStrip,
    barTrack);

  const section = h("section", {
    class: `os os--${variant}`,
    id,
    "data-star-campaign": "true",
    "aria-labelledby": `${id}-title`,
  }, banner);

  const onMove = (e) => {
    if (reduced() || e.pointerType === "touch") return;
    const rect = banner.getBoundingClientRect();
    banner.style.setProperty("--mx", `${(((e.clientX - rect.left) / rect.width) * 100).toFixed(1)}%`);
    banner.style.setProperty("--my", `${(((e.clientY - rect.top) / rect.height) * 100).toFixed(1)}%`);
  };
  banner.addEventListener("pointermove", onMove, { passive: true });

  const field = createStarfield(canvas, banner, () => currentRatio);

  function renderState(st) {
    currentRatio = st.ratio;
    section.classList.toggle("is-unlocked", st.unlocked);
    refreshBtn.classList.toggle("is-spinning", st.fetching);
    liveDot.dataset.state = st.status;

    if (st.unlocked) {
      titleEl.replaceChildren(
        h("span", { class: "os-gold" }, "1,000 Star"),
        " 已达成 · ",
        h("span", { class: "os-glow" }, "全量开源解锁"),
        " 🎉");
    } else {
      titleEl.replaceChildren(
        "Star 满 ",
        h("span", { class: "os-gold" }, "1,000"),
        "，代码",
        h("span", { class: "os-glow" }, "全部开源"));
    }

    if (st.count != null) {
      tweenNumber(currentVal, shownCount ?? Math.max(0, st.count - 40), st.count, (v) => fmtNum(Math.round(v)));
      if (st.unlocked) {
        remainBadge.textContent = "目标已达成！";
      } else {
        tweenNumber(remainBadge, shownRemain ?? st.remaining, st.remaining, (v) => `还差 ${fmtNum(Math.round(v))} ★`);
      }
      tweenNumber(pctBadge, shownPct ?? st.percent, st.percent, (v) => formatPct(v));
      shownCount = st.count;
      shownRemain = st.remaining;
      shownPct = st.percent;
    } else if (st.status === "fallback") {
      currentVal.textContent = "LIVE";
      remainBadge.textContent = "前往 GitHub 查看";
      pctBadge.textContent = "冲刺 1,000";
    }

    const visualPct = st.count == null ? 0 : Math.max(st.count > 0 ? 1.5 : 0, st.percent);
    barFill.style.width = `${visualPct}%`;
    barTrack.setAttribute("aria-valuenow", String(st.count ?? 0));
  }

  const unsub = subscribeStars(renderState);

  const mo = new MutationObserver(() => {
    if (!section.isConnected) {
      unsub();
      field.stop();
      mo.disconnect();
      banner.removeEventListener("pointermove", onMove);
    }
  });
  queueMicrotask(() => {
    if (section.parentNode) mo.observe(section.parentNode, { childList: true });
    else mo.observe(document.body, { childList: true, subtree: true });
  });

  return section;
}

/* ================================================================ floating bottom-left Star Pill */

export function createStarDock() {
  const countNode = h("b", { class: "core-star-count" }, "…");
  const subNode = h("span", { class: "core-star-sub" }, "满千星开源");
  const barNode = h("i", { class: "core-star-bar-fill" });

  const pill = h("button", {
    class: "core-star-pill",
    type: "button",
    title: "查看千星开源进度 / 前往 GitHub 点亮 Star",
    "aria-label": "查看千星开源进度",
    onclick: () => {
      if (window.scrollY > 220) {
        window.scrollTo({ top: 0, behavior: reduced() ? "auto" : "smooth" });
      } else {
        window.open(STAR_REPO_URL, "_blank", "noopener,noreferrer");
      }
    },
  },
    h("span", { class: "core-star-icon", "aria-hidden": "true" }, ic("star")),
    h("span", { class: "core-star-copy" },
      h("span", { class: "core-star-row" }, countNode, h("small", null, "/ 1,000")),
      subNode),
    h("span", { class: "core-star-bar", "aria-hidden": "true" }, barNode));

  subscribeStars((st) => {
    if (st.count != null) {
      countNode.textContent = fmtNum(st.count);
      subNode.textContent = st.unlocked ? "已达标 · 全量开源" : `还差 ${fmtNum(st.remaining)} ★ 开源`;
      barNode.style.width = `${Math.max(st.count > 0 ? 4 : 0, st.percent)}%`;
      pill.classList.toggle("is-unlocked", st.unlocked);
    } else if (st.status === "fallback") {
      countNode.textContent = "Star";
      subNode.textContent = "满 1,000 开源";
      barNode.style.width = "15%";
    }
  });

  const syncScroll = () => {
    pill.classList.toggle("is-visible", window.scrollY > 180);
  };
  window.addEventListener("scroll", syncScroll, { passive: true });
  syncScroll();

  return pill;
}
