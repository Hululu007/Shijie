let mediaLoading = false;
const landscapeLayout = true;
// Country ISO code to Chinese display name mapping
const COUNTRY_MAP = {
  GB: '英国', US: '美国', CN: '中国大陆', HK: '中国香港', TW: '中国台湾',
  JP: '日本', KR: '韩国', FR: '法国', DE: '德国', CA: '加拿大',
  AU: '澳大利亚', ES: '西班牙', IT: '意大利', SE: '瑞典', DK: '丹麦',
  NO: '挪威', NZ: '新西兰', IN: '印度', TH: '泰国', RU: '俄罗斯',
  IE: '爱尔兰', BE: '比利时', NL: '荷兰', MX: '墨西哥', BR: '巴西'
};

// Role translation for crew jobs
const JOB_MAP = {
  Director: '导演',
  Writer: '编剧',
  Screenplay: '编剧',
  Creator: '主创',
  'Executive Producer': '执行制片',
  Producer: '制片人',
  'Original Music Composer': '配乐',
  'Director of Photography': '摄影'
};

/**
 * Global Reactive Application State
 */
const state = {
  currentType: null,
  currentId: 0,
  mediaData: null,
  mdbRatings: null,
  parentalGuide: null,
  seasons: [],
  activeSeasonNumber: 1,
  episodes: [],
  selectedEpisodeIndex: 0,
  playback: {},
  browsedEpisodes: false,
  galleryTab: 'backdrops', // 'backdrops' | 'posters' | 'logos'
  galleryItems: { backdrops: [], posters: [], logos: [] },
  lockedLogo: '',
  lightboxPaths: [],
  lightboxTab: 'backdrops',
  lightboxIndex: 0,
  trailers: [],
  heroSlides: [],
  heroSlideIndex: 0,
  favoriteEnabled: false,
  favoriteSaved: false,
  favoritePending: false,
};

/* ==================== CORE UTILITIES & TMDB FETCH ==================== */

function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatEpisodeCode(seasonNum, epNum) {
  const s = String(seasonNum ?? 1).padStart(2, '0');
  const e = String(epNum ?? 1).padStart(2, '0');
  return `S${s}E${e}`;
}

let toastTimer = null;
function showToast(msg) {
  const el = document.getElementById('toast');
  el.textContent = msg;
  el.classList.remove('opacity-0', 'translate-y-3', 'pointer-events-none');
  el.classList.add('opacity-100', 'translate-y-0');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    el.classList.add('opacity-0', 'translate-y-3', 'pointer-events-none');
    el.classList.remove('opacity-100', 'translate-y-0');
  }, 2200);
}

const IMG_BASE = '/images';
async function tmdbFetch(path, params = {}) {
  const url = new URL('/api' + path, location.origin);
  url.search = new URLSearchParams(params);
  const response = await fetch(url, {headers: {'X-Detail-Page': '1'}});
  if (!response.ok) throw new Error('TMDB HTTP ' + response.status);
  return JSON.parse(await response.text(), (key, value) => {
    if (key.endsWith('_path')) return typeof value === 'string' && /^\/[\w.-]+$/.test(value) ? value : null;
    if (['id','season_number','episode_number','episode_count','runtime','size'].includes(key) && typeof value !== 'number') return null;
    if (key === 'media_type') return ['tv','movie','person'].includes(value) ? value : null;
    return value;
  });
}

function applyAmbientPalette(palette) {
  const root = document.documentElement.style;
  root.setProperty('--ambient-bg', palette.bg);
  root.setProperty('--ambient-bg-rgb', palette.bgRgb);
  root.setProperty('--ambient-bg-82', palette.bg82);
  root.setProperty('--ambient-bg-95', palette.bg95);
  root.setProperty('--ambient-outer', palette.outer);
}

function syncAmbientForHeroSlide(index) {
  const slide = state.heroSlides[index];
  if (!slide) return;
  const image = document.querySelectorAll('#hero-carousel img')[index];
  const aspect = image?.naturalWidth ? image.naturalHeight / image.naturalWidth : (slide.kind === 'poster' ? 1.5 : 9 / 16);
  const visible = Math.min(1, (image?.clientHeight || 540) / ((image?.clientWidth || 430) * aspect));
  const fraction = landscapeLayout || slide.kind === 'poster' ? (1 + visible) / 2 : visible;
  sendNative({action: 'palette', path: slide.path, poster: slide.kind === 'poster', fraction});
}

/* ==================== DATA LOADING & ORCHESTRATION ==================== */

async function loadMedia(type, id, pushHistory = true) {
  if (mediaLoading) return;
  closeAllModals();
  closeDropdowns();

  if (pushHistory && (state.currentType !== type || state.currentId !== id)) {
    sendNative({action: 'open', type, id});
    return;
  }
  mediaLoading = true;
  state.currentType = type;
  state.currentId = id;
  renderParentalGuide();
  const main = document.getElementById('main-content');
  const initial = !state.mediaData;

  if (initial) {
    main.classList.remove('hidden');
    main.inert = true;
    main.setAttribute('aria-busy', 'true');
    document.getElementById('error-view').classList.add('hidden');
    document.getElementById('section-seasons').classList.toggle('hidden', type !== 'tv');
    if (type === 'tv') renderEpisodePlaceholders();
  }

  try {
    const appendFields = type === 'tv'
      ? 'aggregate_credits,credits,images,content_ratings,recommendations,similar'
      : 'credits,images,release_dates,recommendations,similar';

    const data = await tmdbFetch(`/${type}/${id}`, {
      language: 'zh-CN',
      include_image_language: 'zh,zh-CN,zh-HK,zh-TW,en,ja,ko,null',
      append_to_response: appendFields,
    });
    state.mediaData = data;
    document.title = `${data.name || data.title || '影视详情'} · TMDB 实时数据`;

    // Sort logos prioritizing Chinese clearlogos first, then English
    const rawLogos = (data.images?.logos || []).filter(logo => logo.file_path);
    const sortedLogos = [...rawLogos].sort((a, b) => {
      const score = (l) => (l.iso_639_1 === 'zh' ? 3 : l.iso_639_1 === 'en' ? 2 : l.iso_639_1 === 'ja' ? 1 : 0);
      return score(b) - score(a) || (b.vote_average || 0) - (a.vote_average || 0);
    });

    // Organize Gallery Items
    const backdrops = data.images?.backdrops || [];
    const posters = data.images?.posters || [];
    state.galleryItems = {
      backdrops: backdrops.slice(0, 24),
      posters: posters.slice(0, 24),
      logos: sortedLogos.slice(0, 18),
    };

    state.heroSlides = buildHeroSlides(data);

    // Render all core sections
    renderHeroSection(data);
    renderCastSection(data, type);
    renderParentalGuide();
    renderGenres(data);
    renderTrailers();
    renderGallery();
    renderNetworkLogo(data);
    renderSimilarWorks(data, type);

    // Seasons & Episodes (TV shows only)
    const seasonsSection = document.getElementById('section-seasons');
    if (type === 'tv') {
      const validSeasons = (data.seasons || []).filter((s) => s.season_number > 0);
      state.seasons = validSeasons.length ? validSeasons : (data.seasons || []);
      if (state.seasons.length > 0) {
        seasonsSection.classList.remove('hidden');
        if (initial || !state.seasons.some(s => s.season_number === state.activeSeasonNumber)) {
          const preferred = state.seasons.find(s => s.season_number === state.initialSeasonNumber);
          const latest = [...state.seasons].sort((a, b) => b.season_number - a.season_number);
          state.activeSeasonNumber = (preferred || (landscapeLayout ? latest.find(s => s.episode_count > 0) || latest[0] : state.seasons[0])).season_number;
        }
        sendNative({action: 'season', number: state.activeSeasonNumber});
        renderSeasonDropdown();
        loadSeasonEpisodes(id, state.activeSeasonNumber, initial || !state.episodes.length);
      } else {
        seasonsSection.classList.add('hidden');
      }
    } else {
      seasonsSection.classList.add('hidden');
    }

    main.inert = false;
    main.setAttribute('aria-busy', 'false');
    syncAmbientForHeroSlide(state.heroSlideIndex);
    updateScrollHeader();
    loadSupplementalDetails(type, id, data);
  } catch (err) {
    if (!initial) {
      showToast('刷新失败，请稍后重试。');
      return;
    }
    main.classList.add('hidden');
    document.getElementById('error-message').textContent = `无法获取 TMDB 数据（${err?.message || '网络异常'}），请检查网络后重试。`;
    document.getElementById('error-view').classList.remove('hidden');
  } finally {
    mediaLoading = false;
  }
}

function loadSupplementalDetails(type, id, data) {
  if (!data.overview) {
    tmdbFetch(`/${type}/${id}`, {language: 'en-US'}).then(extra => {
      if (state.mediaData !== data || !extra.overview) return;
      data.overview = extra.overview;
      document.getElementById('hero-overview').textContent = data.overview;
      document.getElementById('modal-synopsis-body').textContent = data.overview;
    }).catch(() => {});
  }
}

const rangeSize = 10;
const episodeRail = document.getElementById('episodes-container');
const rangeRail = document.getElementById('episode-ranges');
function renderEpisodePlaceholders() {
  episodeRail.inert = true;
  episodeRail.classList.remove('pair');
  episodeRail.setAttribute('aria-busy', 'true');
  const season = state.seasons.find(s => s.season_number === state.activeSeasonNumber);
  rangeRail.hidden = season?.episode_count != null && season.episode_count <= rangeSize;
  rangeRail.innerHTML = '<span class="range-placeholder"></span>'.repeat(3);
  episodeRail.innerHTML = [true, false].map(current => `
    <div class="episode-card placeholder" aria-hidden="true" aria-current="${current}">
      <div class="episode-art"></div><h4></h4><p></p>
    </div>`).join('');
  episodeRail.scrollLeft = 0;
}

let seasonRequest = 0;
async function loadSeasonEpisodes(tvId, seasonNumber, showPlaceholder = true) {
  const request = ++seasonRequest;
  const container = document.getElementById('episodes-container');
  const previousNumber = showPlaceholder ? null : state.episodes[state.selectedEpisodeIndex]?.episode_number;
  if (showPlaceholder) {
    state.browsedEpisodes = false;
    state.episodes = [];
    renderEpisodePlaceholders();
  }
  try {
    const seasonData = await tmdbFetch(`/tv/${tvId}/season/${seasonNumber}`, { language: 'zh-CN' });
    if (request !== seasonRequest) return;
    state.episodes = seasonData.episodes || [];
    const initialNumber = previousNumber ?? (state.playback.season === seasonNumber ? state.playback.playing : null);
    state.selectedEpisodeIndex = Math.max(0, state.episodes.findIndex(ep => ep.episode_number === initialNumber));

    if (state.episodes[0]?.runtime) {
      const runtimeEl = document.getElementById('hero-runtime');
      runtimeEl.textContent = `${state.episodes[0].runtime}分钟`;

    }
    renderEpisodes();
  } catch (_) {
    if (request !== seasonRequest) return;
    if (showPlaceholder) {
      rangeRail.hidden = true;
      container.innerHTML = '<p class="episode-empty">剧集信息加载失败</p>';
    }
  } finally {
    if (request === seasonRequest) {
      container.inert = false;
      container.setAttribute('aria-busy', 'false');
    }
  }
}

/* ==================== RENDERERS ==================== */

function renderTitleLogo() {
  // Render Title Logo (prefer zh clearlogo)
  const logoWrap = document.getElementById('hero-logo-wrap');
  const navMiniLogo = document.getElementById('nav-mini-logo');
  const navMiniText = document.getElementById('nav-mini-text');
  const path = state.lockedLogo || state.galleryItems.logos[0]?.file_path;
  const title = state.mediaData.name || state.mediaData.title || '';

  if (path) {
    const logoUrl = `${IMG_BASE}/w500${path}`;
    logoWrap.innerHTML = `
      <button data-action="openTitleLogo" aria-label="查看标题 Logo"><img src="${logoUrl}" alt="${esc(title)}"
        data-title-fallback="true" /></button>
    `;
    navMiniLogo.src = `${IMG_BASE}/w300${path}`;
    navMiniLogo.alt = title;
    navMiniLogo.classList.remove('hidden');
    navMiniText.classList.add('hidden');
  } else {
    logoWrap.innerHTML = `<h1>${esc(title)}</h1>`;
    navMiniLogo.classList.add('hidden');
    navMiniText.textContent = title;
    navMiniText.classList.remove('hidden');
  }
}

function buildHeroSlides(data) {
  const slides = [];
  const used = new Set();
  const add = (path, kind) => {
    if (path && !used.has(path)) { used.add(path); slides.push({path, kind}); }
  };
  const posters = data.images?.posters || [];
  const backdrops = data.images?.backdrops || [];
  if (landscapeLayout) {
    const clean = backdrops.filter(b => !b.iso_639_1 && b.file_path).sort((a, b) =>
      ((b.vote_average || 0) * 100 + (b.width || 0) / 1000) - ((a.vote_average || 0) * 100 + (a.width || 0) / 1000));
    clean.forEach(b => add(b.file_path, "backdrop"));
    add(data.backdrop_path, "backdrop");
    backdrops.forEach(b => add(b.file_path, "backdrop"));
    if (!slides.length) add(data.poster_path, "poster");
  } else {
    add(posters.find(p => p.iso_639_1 === null)?.file_path || data.poster_path, "poster");
    add(data.backdrop_path, "backdrop");
    backdrops.slice(0, 4).forEach(b => add(b.file_path, "backdrop"));
    add(data.poster_path, "poster");
    posters.slice(0, 2).forEach(p => add(p.file_path, "poster"));
  }
  return slides.slice(0, 7);
}

function renderHeroSection(data) {
  const title = data.name || data.title || '';
  const carousel = document.getElementById('hero-carousel');
  const indicator = document.getElementById('hero-indicator');

  // Render Hero Slides (handles both horizontal backdrops & vertical posters cleanly)
  state.heroSlideIndex = 0;
  carousel.innerHTML = state.heroSlides.map((slide, idx) => {
    const size = slide.kind === 'poster' ? 'w780' : 'w1280';
    const imgUrl = `${IMG_BASE}/${size}${slide.path}`;
    const fallback = `https://placehold.co/800x1000/182026/ffffff?text=${encodeURIComponent(title)}`;
    const objectPos = landscapeLayout || slide.kind === 'poster' ? 'object-center' : 'object-top';
    return `
      <div class="w-full h-full shrink-0 snap-center relative overflow-hidden">
        <img ${idx <= 1 ? `src="${imgUrl}"` : ''} data-src="${imgUrl}" decoding="async" alt="${esc(title)} 海报 ${idx + 1}"
          data-fallback="${fallback}"
          class="w-full h-full object-cover ${objectPos} select-none pointer-events-none" />
      </div>
    `;
  }).join('');
  carousel.scrollLeft = 0;

  // Render Right Vertical Dots Indicator
  if (state.heroSlides.length > 1) {
    indicator.classList.remove('hidden');
    indicator.innerHTML = '<span></span>'.repeat(Math.min(state.heroSlides.length, 3));
    updateHeroDots();
  } else {
    indicator.classList.add('hidden');
  }

  renderTitleLogo();

  // Metadata Line: Country • Genres   Content Rating
  const countries = (data.origin_country || data.production_countries?.map((c) => c.iso_3166_1) || [])
    .slice(0, 1)
    .map((code) => COUNTRY_MAP[code] || code);
  const genreNames = (data.genres || []).slice(0, 2).map((g) => g.name);
  const leftMeta = [...countries, ...genreNames].join('　•　');
  const cert = extractContentRating(data, state.currentType);

  document.getElementById('hero-meta-line').innerHTML = `
    <span>${esc(leftMeta)}</span>
    ${cert ? `<span class="certification">${esc(cert)}</span>` : ''}
  `;

  // Runtime (strictly from real TMDB fields, no fabricated defaults)
  let runtimeMin = null;
  if (state.currentType === 'tv') {
    runtimeMin = (data.episode_run_time && data.episode_run_time[0]) || data.last_episode_to_air?.runtime || state.episodes[0]?.runtime || null;
  } else {
    runtimeMin = data.runtime || null;
  }
  const yearStr = (data.first_air_date || data.release_date || '').slice(0, 4);
  const runtimeEl = document.getElementById('hero-runtime');
  const runtimeText = state.currentType === 'movie'
    ? [yearStr, runtimeMin ? `${runtimeMin}分钟` : ''].filter(Boolean).join(' · ')
    : (runtimeMin ? `${runtimeMin}分钟` : yearStr);
  runtimeEl.textContent = runtimeText;


  // Overview
  document.getElementById('hero-overview').textContent = data.overview || '暂无简介。';

  renderRatings();
}

const ratingSources = {
  imdb: ['IMDb', '/10', 0], trakt: ['Trakt', '%', 1], tmdb: ['TMDB', '/100', 2],
  letterboxd: ['Letterboxd', '/5', 3], tomatoes: ['烂番茄影评人', '%', 4], popcorn: ['烂番茄观众', '%', 5],
};
const voteCount = new Intl.NumberFormat('en-US', {notation: 'compact', maximumFractionDigits: 1});

function renderRatings() {
  const data = state.mediaData;
  if (!data) return;
  const row = document.getElementById('hero-ratings');
  const ratings = state.mdbRatings;
  const items = ratings?.type === state.currentType && ratings.id === state.currentId ? ratings.items : [];
  row.classList.toggle('multi-ratings', items.length > 0);
  if (!items.length) {
    const hasVotes = data.vote_count > 0 && data.vote_average > 0;
    row.innerHTML = `<span class="rating-mark">TMDB</span><span>${hasVotes ? Math.round(data.vote_average * 10) + '%' : '暂无评分'}</span>`;
    return;
  }
  row.innerHTML = items.map(({source, value, votes}) => {
    const [name, unit, index] = ratingSources[source];
    const count = votes == null ? '' : `${voteCount.format(votes)} ${votes === 1 ? 'vote' : 'votes'}`;
    return `<div class="mdb-rating" role="img" aria-label="${name} ${value}${unit}${votes == null ? '' : `，${votes} 票`}">
      <div class="mdb-score"><i aria-hidden="true" style="--mark:${index}"></i><strong>${value}</strong><small>${unit}</small></div>
      <span class="mdb-votes">${count}</span></div>`;
  }).join('');
}

function extractContentRating(data, type) {
  if (type === 'tv') {
    const list = data.content_ratings?.results || [];
    const us = list.find((r) => r.iso_3166_1 === 'US' && r.rating);
    const gb = list.find((r) => r.iso_3166_1 === 'GB' && r.rating);
    const any = list.find((r) => r.rating);
    return (us || gb || any)?.rating || '';
  } else {
    const list = data.release_dates?.results || [];
    const us = list.find((r) => r.iso_3166_1 === 'US');
    const cert = us?.release_dates?.find((d) => d.certification)?.certification;
    return cert || '';
  }
}

function renderSeasonDropdown() {
  const activeSeason = state.seasons.find((s) => s.season_number === state.activeSeasonNumber) || state.seasons[0];
  document.getElementById('current-season-label').textContent = activeSeason.season_number === 0 ? '特别篇' : `第${activeSeason.season_number}季`;
  document.getElementById('btn-season-dropdown').disabled = state.seasons.length < 2;
  document.getElementById('season-chevron').classList.toggle('hidden', state.seasons.length < 2);

  const menu = document.getElementById('season-menu');
  menu.innerHTML = state.seasons.map((s) => {
    const isSelected = s.season_number === state.activeSeasonNumber;
    return `
      <button data-action="selectSeason" data-value="${s.season_number}" aria-pressed="${isSelected}"
        class="w-full px-4 py-3 flex items-center justify-between text-left hover:bg-white/10 transition-colors ${isSelected ? 'text-white font-semibold bg-white/[0.08]' : 'text-white/75'}">
        <span class="text-[14px]">第 ${s.season_number} 季</span>
        <span class="text-[11.5px] text-white/45">${s.episode_count || ''} 集</span>
      </button>
    `;
  }).join('');
}

function renderEpisodes() {
  episodeRail.classList.toggle('pair', state.episodes.length === 2);
  if (!state.episodes.length) {
    rangeRail.hidden = true;
    episodeRail.innerHTML = '<p class="episode-empty">暂无本季分集信息</p>';
    return;
  }
  rangeRail.hidden = state.episodes.length <= rangeSize;
  const ranges = [];
  for (let start = 0; start < state.episodes.length; start += rangeSize) {
    const last = state.episodes[Math.min(start + rangeSize, state.episodes.length) - 1];
    const first = state.episodes[start].episode_number;
    ranges.push(`<button data-action="jumpRange" data-value="${start}" aria-pressed="false">${first === last.episode_number ? first : `${first}-${last.episode_number}`}</button>`);
  }
  rangeRail.innerHTML = ranges.join('');
  const fallback = state.mediaData?.backdrop_path;
  episodeRail.innerHTML = state.episodes.map((ep, index) => {
    const art = ep.still_path || fallback;
    return `<button class="episode-card" data-action="selectEpisode" data-value="${index}" data-ep-index="${index}">
      <div class="episode-art">
        ${art ? `<img src="${IMG_BASE}/w500${art}" alt="" loading="lazy" ${fallback && fallback !== art ? `data-fallback="${IMG_BASE}/w500${fallback}"` : ''}>` : ''}
        <div class="episode-meta"><strong>${formatEpisodeCode(ep.season_number ?? state.activeSeasonNumber, ep.episode_number)}</strong>
          <span>${ep.runtime ? `${ep.runtime}分钟` : ''}<time>${esc(ep.air_date)}</time></span>
        </div>
      </div>
      <h4>${esc(ep.name || `第${ep.episode_number}集`)}</h4><p>${esc(ep.overview)}</p>
    </button>`;
  }).join('');
  centerEpisode(state.selectedEpisodeIndex);
}

function centerEpisode(index) {
  const card = episodeRail.children[index];
  if (!card || !state.episodes[index]) return;
  if (index === 0) episodeRail.scrollLeft = 0;
  else if (index === state.episodes.length - 1) episodeRail.scrollLeft = episodeRail.scrollWidth;
  else episodeRail.scrollLeft = card.offsetLeft - (episodeRail.clientWidth - card.offsetWidth) / 2;
  markEpisode(index);
}

function markEpisode(index) {
  const previous = episodeRail.children[state.selectedEpisodeIndex];
  previous?.removeAttribute('aria-current');
  state.selectedEpisodeIndex = index;
  episodeRail.children[index]?.setAttribute('aria-current', 'true');
  const range = rangeRail.children[Math.floor(index / rangeSize)];
  if (range && range.getAttribute('aria-pressed') !== 'true') {
    rangeRail.querySelector('[aria-pressed=true]')?.setAttribute('aria-pressed', 'false');
    range.setAttribute('aria-pressed', 'true');
    if (!rangeRail.hidden) {
      const left = range.offsetLeft - rangeRail.offsetLeft;
      if (left < rangeRail.scrollLeft || left + range.offsetWidth > rangeRail.scrollLeft + rangeRail.clientWidth) {
        rangeRail.scrollLeft = left - (rangeRail.clientWidth - range.offsetWidth) / 2;
      }
    }
  }
}

episodeRail.addEventListener('scroll', () => {
  if (episodeRail.inert || state.episodes.length < 2) return;
  const maxScroll = episodeRail.scrollWidth - episodeRail.clientWidth;
  if (maxScroll <= 0) return;
  const lastIndex = state.episodes.length - 1;
  const first = episodeRail.firstElementChild;
  const stride = (episodeRail.lastElementChild.offsetLeft - first.offsetLeft) / lastIndex;
  const start = first.offsetLeft + (first.offsetWidth - episodeRail.clientWidth) / 2;
  const x = episodeRail.scrollLeft;
  // The two end stops are closer to their neighbours because they align to the page margins.
  let index = Math.round((x - start) / stride);
  if (x <= (start + stride) / 2) index = 0;
  else if (x >= (maxScroll + start + stride * (lastIndex - 1)) / 2) index = lastIndex;
  if (state.episodes[index] && index !== state.selectedEpisodeIndex) markEpisode(index);
}, {passive: true});
for (const event of ['pointerdown', 'wheel', 'keydown']) {
  episodeRail.addEventListener(event, () => { state.browsedEpisodes = true; }, {passive: true});
}

function renderSourcePicker() {
  const {sources = [], sourceIndex} = state.playback;
  const label = sources[sourceIndex];
  const button = document.getElementById('btn-source-dropdown');
  const menu = document.getElementById('source-menu');
  document.getElementById('source-picker').hidden = !label;
  document.getElementById('source-label').textContent = label || '';
  button.disabled = sources.length < 2;
  if (!label || button.disabled) {
    menu.classList.add('hidden');
    button.setAttribute('aria-expanded', 'false');
  }
  menu.innerHTML = sources.map((name, index) => `<button data-action="selectSource" data-value="${index}" aria-pressed="${index === sourceIndex}"
    class="w-full px-4 py-3 flex items-center justify-between text-left hover:bg-white/10 transition-colors ${index === sourceIndex ? 'text-white font-semibold bg-white/[0.08]' : 'text-white/75'}"><span class="text-[14px]">${esc(name)}</span></button>`).join('');
  if (!menu.classList.contains('hidden')) positionDropdown('source');
}

function renderCastSection(data, type) {
  const castList = document.getElementById('cast-list');
  const people = [];
  const seenIds = new Set();

  if (type === 'tv' && data.aggregate_credits?.cast?.length) {
    data.aggregate_credits.cast.slice(0, 18).forEach((p) => {
      if (seenIds.has(p.id)) return;
      seenIds.add(p.id);
      const charName = p.roles?.[0]?.character || '';
      people.push({ id: p.id, name: p.name, sub: charName, role: '演员', profile: p.profile_path });
    });
  } else if (data.credits?.cast?.length) {
    data.credits.cast.slice(0, 18).forEach((p) => {
      if (seenIds.has(p.id)) return;
      seenIds.add(p.id);
      people.push({ id: p.id, name: p.name, sub: p.character || '', role: '演员', profile: p.profile_path });
    });
  }

  const crewSource = (type === 'tv' ? data.created_by : null) || [];
  crewSource.slice(0, 3).forEach((c) => {
    if (seenIds.has(c.id)) return;
    seenIds.add(c.id);
    people.push({ id: c.id, name: c.name, sub: 'Creator', role: '主创', profile: c.profile_path });
  });

  const keyCrew = (data.credits?.crew || []).filter((c) => ['Director', 'Writer', 'Screenplay'].includes(c.job)).slice(0, 4);
  keyCrew.forEach((c) => {
    if (seenIds.has(c.id)) return;
    seenIds.add(c.id);
    people.push({ id: c.id, name: c.name, sub: c.job, role: JOB_MAP[c.job] || '幕后', profile: c.profile_path });
  });

  if (people.length === 0) {
    document.getElementById('section-cast').classList.add('hidden');
    return;
  }
  document.getElementById('section-cast').classList.remove('hidden');

  castList.innerHTML = people.map((p) => {
    const avatarFallback = `https://placehold.co/185x278/1d252c/8a99a8?text=${encodeURIComponent(p.name.slice(0, 2))}`;
    const imgUrl = p.profile ? `${IMG_BASE}/w185${p.profile}` : avatarFallback;
    return `
      <article data-action="openPersonModal" data-value="${p.id}" class="w-[86px] shrink-0 cursor-pointer group">
        <div class="w-[86px] h-[116px] rounded-[12px] overflow-hidden bg-white/[0.08] ring-1 ring-white/[0.06]">
          <img src="${imgUrl}" alt="${esc(p.name)}" loading="lazy"
            data-fallback="${avatarFallback}"
            class="w-full h-full object-cover object-top group-hover:scale-105 transition-transform duration-300" />
        </div>
        <div class="mt-1.5 text-[12.5px] font-semibold text-white/95 truncate">${esc(p.name)}</div>
        <div class="text-[11px] text-white/55 truncate mt-0.5">${esc(p.sub || '\u00A0')}</div>
        <div class="text-[10.5px] text-white/40 truncate">${esc(p.role)}</div>
      </article>
    `;
  }).join('');
}

const parentalCategories = {
  nudity: '性与裸露', violence: '暴力与血腥', profanity: '粗俗语言',
  alcohol: '烟酒与药物', frightening: '惊悚与紧张',
};
const parentalSeverities = {none: '无', mild: '轻度', moderate: '中度', severe: '严重'};

function renderParentalGuide() {
  const section = document.getElementById('section-parental-guide');
  const list = document.getElementById('parental-guide-list');
  const guide = state.parentalGuide;
  const items = guide?.id === state.currentId && guide.type === state.currentType && Array.isArray(guide.items) ? guide.items : [];
  const known = new Map();
  for (const item of items) {
    if (!item || !Object.prototype.hasOwnProperty.call(parentalCategories, item.category) ||
        !Object.prototype.hasOwnProperty.call(parentalSeverities, item.severity)) continue;
    known.set(item.category, item);
  }
  list.replaceChildren();
  for (const [category, title] of Object.entries(parentalCategories)) {
    const item = known.get(category);
    if (!item) continue;
    const card = document.createElement('div');
    card.className = 'parental-guide-card';
    card.dataset.severity = item.severity;
    card.setAttribute('role', 'listitem');
    const name = document.createElement('h4');
    name.className = 'parental-guide-title';
    name.textContent = title;
    const summary = document.createElement('p');
    summary.className = 'parental-guide-summary';
    summary.textContent = parentalSeverities[item.severity];
    if (Number.isInteger(item.votes) && Number.isInteger(item.totalVotes) && item.votes >= 0 && item.totalVotes > 0 && item.votes <= item.totalVotes) {
      summary.textContent += ` · ${item.votes}/${item.totalVotes}`;
    }
    card.append(name, summary);
    list.append(card);
  }
  section.hidden = !list.childElementCount;
}

function renderGenres(data) {
  const genres = data.genres || [];
  const sec = document.getElementById('section-genres');
  if (!genres.length) {
    sec.classList.add('hidden');
    return;
  }
  sec.classList.remove('hidden');
  document.getElementById('genres-list').innerHTML = genres.map((g) => `
    <span class="px-4 py-1.5 rounded-full bg-white/[0.08] border border-white/[0.06] text-[13px] font-medium text-white/85">
      ${esc(g.name)}
    </span>
  `).join('');
}

function renderTrailers() {
  const sec = document.getElementById('section-trailers');
  const countEl = document.getElementById('trailers-count');
  const listEl = document.getElementById('trailers-list');
  const shortcut = document.getElementById('btn-trailer');
  const firstVideoId = state.trailers[0]?.videoId || '';
  shortcut.dataset.id = firstVideoId;
  shortcut.hidden = shortcut.disabled = !firstVideoId;

  if (!state.trailers.length) {
    listEl.replaceChildren();
    sec.classList.add('hidden');
    return;
  }
  sec.classList.remove('hidden');
  countEl.textContent = state.trailers.length;

  const artwork = state.mediaData?.backdrop_path || state.galleryItems.backdrops[0]?.file_path || state.mediaData?.poster_path;
  listEl.innerHTML = state.trailers.map((v) => {
    const badgeText = v.duration > 0 ? `${Math.floor(v.duration / 60)}:${String(v.duration % 60).padStart(2, '0')}` : 'IMDb';
    return `
      <button type="button" data-action="trailer" data-id="${esc(v.videoId)}"
        class="w-[254px] shrink-0 aspect-video rounded-[16px] overflow-hidden relative bg-white/[0.08] ring-1 ring-white/[0.08] cursor-pointer group">
        ${artwork ? `<img src="${IMG_BASE}/w500${esc(artwork)}" alt="" loading="lazy" class="trailer-art">` : ''}
        ${v.hasCover ? `<img src="/imdb-cover/${esc(encodeURIComponent(v.videoId))}" alt="" loading="lazy" class="trailer-cover">` : ''}
        <span class="trailer-missing">暂无封面</span>
        <div class="absolute inset-0 bg-black/20 group-hover:bg-black/10 transition-colors"></div>
        <div class="absolute inset-0 flex items-center justify-center">
          <div class="w-12 h-12 rounded-full bg-black/35 backdrop-blur-md border border-white/25 flex items-center justify-center group-hover:scale-110 transition-transform">
            <svg class="w-5 h-5 text-white ml-0.5" viewBox="0 0 24 24" fill="currentColor">
              <polygon points="7 5 19 12 7 19 7 5" />
            </svg>
          </div>
        </div>
        <div class="absolute inset-x-0 bottom-0 h-14 bg-gradient-to-t from-black/85 via-black/40 to-transparent px-3 pb-2.5 flex items-end justify-between gap-2">
          <span class="text-[12.5px] font-medium text-white truncate">${esc(v.title || 'IMDb 预告片')}</span>
          <span class="text-[10.5px] font-medium text-white/80 shrink-0 px-1.5 py-0.5 rounded bg-black/45 backdrop-blur-sm">${esc(badgeText)}</span>
        </div>
      </button>
    `;
  }).join('');
}

function renderGallery() {
  const tab = state.galleryTab;
  const items = state.galleryItems[tab] || [];

  document.getElementById('gallery-count').textContent = items.length;

  ['backdrops', 'posters', 'logos'].forEach((t) => {
    const btn = document.getElementById(`tab-${t}`);
    if (t === tab) {
      btn.className = 'px-3.5 py-1 rounded-full text-[12.5px] font-medium transition-all bg-white/[0.18] text-white';
    } else {
      btn.className = 'px-3.5 py-1 rounded-full text-[12.5px] font-medium transition-all text-white/55 hover:text-white/85';
    }
  });

  const listEl = document.getElementById('gallery-list');
  if (!items.length) {
    listEl.innerHTML = `<div class="py-8 text-[13px] text-white/45">暂无此类相册资源</div>`;
    return;
  }

  if (tab === 'backdrops') {
    listEl.innerHTML = items.map((img, idx) => `
      <button data-action="openLightbox" data-value="backdrops" data-index="${idx}"
        class="w-[264px] shrink-0 aspect-video rounded-[14px] overflow-hidden bg-white/[0.07] ring-1 ring-white/[0.07] group">
        <img src="${IMG_BASE}/w780${img.file_path}" alt="背景图 ${idx + 1}" loading="lazy"
          class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300" />
      </button>
    `).join('');
  } else if (tab === 'posters') {
    listEl.innerHTML = items.map((img, idx) => `
      <button data-action="openLightbox" data-value="posters" data-index="${idx}"
        class="w-[126px] shrink-0 aspect-[2/3] rounded-[14px] overflow-hidden bg-white/[0.07] ring-1 ring-white/[0.07] group">
        <img src="${IMG_BASE}/w342${img.file_path}" alt="海报 ${idx + 1}" loading="lazy"
          class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300" />
      </button>
    `).join('');
  } else {
    listEl.innerHTML = items.map((img, idx) => `
      <button data-action="openLightbox" data-value="logos" data-index="${idx}"
        class="w-[156px] h-[88px] shrink-0 rounded-[14px] bg-white/[0.07] hover:bg-white/[0.11] border border-white/[0.07] p-4 flex items-center justify-center transition-colors">
        <img src="${IMG_BASE}/w500${img.file_path}" alt="Logo ${idx + 1}" loading="lazy"
          class="max-h-full max-w-full object-contain" />
      </button>
    `).join('');
  }
}

function renderNetworkLogo(data) {
  const container = document.getElementById('section-network');
  const net = (data.networks && data.networks[0]) || (data.production_companies && data.production_companies[0]);

  if (!net) {
    container.classList.add('hidden');
    return;
  }
  container.classList.remove('hidden');

  const nameLower = (net.name || '').toLowerCase();
  if (net.id === 1024 || nameLower.includes('prime video') || nameLower.includes('amazon')) {
    container.innerHTML = `
      <div class="flex flex-col items-center select-none" title="${esc(net.name)}">
        <span class="text-[19px] font-bold tracking-tight text-[#00a8e1] leading-none">prime video</span>
        <svg class="w-[74px] h-[14px] -mt-0.5 text-[#00a8e1]" viewBox="0 0 100 20" fill="none">
          <path d="M12 4 C 34 17, 66 17, 86 5" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" />
          <path d="M80 3 L 89 4.5 L 84 12" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
        </svg>
      </div>
    `;
  } else if (net.logo_path) {
    container.innerHTML = `
      <div class="px-5 py-2.5 rounded-2xl bg-white/[0.06] border border-white/[0.06]">
        <img src="${IMG_BASE}/w300${net.logo_path}" alt="${esc(net.name)}"
          class="h-7 max-w-[140px] object-contain brightness-0 invert opacity-85" />
      </div>
    `;
  } else {
    container.innerHTML = `<span class="text-[14px] font-semibold tracking-wider text-white/50 uppercase">${esc(net.name)}</span>`;
  }
}

function renderSimilarWorks(data, type) {
  const sec = document.getElementById('section-similar');
  const listEl = document.getElementById('similar-list');

  const combined = [...(data.recommendations?.results || []), ...(data.similar?.results || [])];
  const seen = new Set([Number(state.currentId)]);
  const items = combined.filter((item) => {
    if (!item || seen.has(item.id) || !(landscapeLayout ? item.backdrop_path || item.poster_path : item.poster_path)) return false;
    seen.add(item.id);
    return true;
  }).slice(0, 14);

  if (!items.length) {
    sec.classList.add('hidden');
    return;
  }
  sec.classList.remove('hidden');

  listEl.innerHTML = items.map((item) => {
    const itemType = item.media_type || type;
    const name = item.name || item.title || '';
    const year = (item.first_air_date || item.release_date || '').slice(0, 4);
    const score = item.vote_average ? Number(item.vote_average.toFixed(1)) : 0;
    const starsOutOf5 = Math.round(score / 2);
    const artwork = landscapeLayout ? item.backdrop_path || item.poster_path : item.poster_path;
    const posterUrl = `${IMG_BASE}/${landscapeLayout ? 'w780' : 'w342'}${artwork}`;

    const starsHtml = Array.from({ length: 5 }).map((_, i) => `
      <svg class="w-3 h-3 ${i < starsOutOf5 ? 'text-[#facc15]' : 'text-white/25'}" viewBox="0 0 24 24" fill="currentColor">
        <path d="M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z" />
      </svg>
    `).join('');

    return `
      <article data-action="open" data-type="${itemType}" data-id="${item.id}"
        class="similar-card w-[292px] shrink-0 flex gap-3.5 cursor-pointer group">
        <div class="similar-art w-[104px] h-[156px] rounded-[12px] overflow-hidden bg-white/[0.08] ring-1 ring-white/[0.08] shrink-0">
          <img src="${posterUrl}" alt="${esc(name)}" loading="lazy"
            class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300" />
        </div>
        <div class="similar-info flex-1 min-w-0 py-0.5 flex flex-col">
          <h4 class="text-[15px] font-bold text-white truncate group-hover:text-sky-300 transition-colors">${esc(name)}</h4>
          <div class="text-[12.5px] text-white/50 mt-0.5">${esc(year)}</div>
          <div class="flex items-center gap-0.5 mt-1">
            ${starsHtml}
            <span class="text-[12px] font-semibold text-[#facc15] ml-1">${score > 0 ? score.toFixed(1) : 'N/A'}</span>
          </div>
          <p class="text-[12px] text-white/55 line-clamp-3 mt-1.5 leading-[1.52]">
            ${esc(item.overview || '点击查看该作品的完整 TMDB 详情、剧集与预告片。')}
          </p>
        </div>
      </article>
    `;
  }).join('');
}

/* ==================== INTERACTION HANDLERS ==================== */

// Only the settled, visible hero may reveal the native video behind the WebView.
const heroCarousel = document.getElementById('hero-carousel');
let previewPath = '';
let heroTouch = false;
let previewRect = '';
let previewVisible = false;
let pageScrolling = false;
let scrollSettledTimer;
function syncHeroPreview() {
  const slide = heroCarousel.children[state.heroSlideIndex];
  const rect = slide?.getBoundingClientRect();
  const width = window.innerWidth;
  const settled = Math.abs(heroCarousel.scrollLeft - state.heroSlideIndex * heroCarousel.clientWidth) <= 1;
  const visibleHeight = rect ? Math.min(window.innerHeight, rect.bottom) - Math.max(0, rect.top) : 0;
  const visible = !document.hidden && !heroTouch && !pageScrolling && settled && width > 0 && rect?.height > 0 &&
    visibleHeight >= Math.min(rect.height, window.innerHeight) * 0.75 &&
    !document.getElementById('main-content').inert && !overlays.some(el => !el.classList.contains('hidden'));
  // Keep the poster identity and document bounds while scrolling: native playback
  // pauses in place instead of discarding the decoder and starting over.
  const path = state.heroSlides[state.heroSlideIndex]?.path || '';
  // WebView's fractional scrollY and client rect can cancel to a tiny negative
  // number. Quantize document coordinates to CSS layout precision before sending.
  const documentY = y => Math.round((y + window.scrollY) * 64) / 64 / width;
  const bounds = path && width > 0 && rect?.height > 0 ?
    [heroCarousel.getBoundingClientRect().left / width, documentY(rect.top),
      heroCarousel.getBoundingClientRect().right / width, documentY(rect.bottom)] : [];
  const geometry = bounds.join(',');
  if (path === previewPath && geometry === previewRect && visible === previewVisible) return;
  if (path !== previewPath) setPreviewPlaying(false, true);
  previewPath = path;
  previewRect = geometry;
  previewVisible = visible;
  sendNative({action: 'previewSlide', path, rect: bounds, visible});
}
function setPreviewPlaying(playing, muted) {
  document.body.classList.toggle('preview-playing', playing);
  const button = document.getElementById('hero-preview-sound');
  button.hidden = !playing;
  button.setAttribute('aria-pressed', String(!muted));
  button.setAttribute('aria-label', muted ? '开启预告声音' : '静音预告');
}

function updateScrollHeader() {
  syncHeroPreview();
  const y = window.scrollY;
  const navBg = document.getElementById('top-nav-bg');
  const scrolledTitle = document.getElementById('nav-scrolled-title');
  const btnBack = document.getElementById('btn-back');

  const titleThreshold = landscapeLayout ? document.getElementById('hero-section').offsetHeight - 72 : 260;
  if (y > titleThreshold) {
    navBg.classList.remove('opacity-0');
    navBg.classList.add('opacity-100');
    scrolledTitle.classList.remove('hidden');
    scrolledTitle.classList.add('flex');
    btnBack.classList.add('px-3');
  } else {
    navBg.classList.add('opacity-0');
    navBg.classList.remove('opacity-100');
    scrolledTitle.classList.add('hidden');
    scrolledTitle.classList.remove('flex');
    btnBack.classList.remove('px-3');
  }
}
window.addEventListener('scroll', () => {
  pageScrolling = true;
  clearTimeout(scrollSettledTimer);
  updateScrollHeader();
  scrollSettledTimer = setTimeout(() => { pageScrolling = false; syncHeroPreview(); }, 160);
}, { passive: true });

// Hero Carousel scroll listener syncing vertical dots & real-time ambient color
heroCarousel.addEventListener('scroll', (e) => {
  const el = e.target;
  const slideWidth = el.clientWidth || 1;
  const idx = Math.round(el.scrollLeft / slideWidth);
  if (idx !== state.heroSlideIndex && idx >= 0 && idx < state.heroSlides.length) {
    state.heroSlideIndex = idx;
    loadNearbySlides(idx);
    updateHeroDots();
    syncAmbientForHeroSlide(idx);
  }
  syncHeroPreview();
}, { passive: true });
heroCarousel.addEventListener('pointerdown', () => { heroTouch = true; syncHeroPreview(); });
for (const event of ['pointerup', 'pointercancel']) {
  window.addEventListener(event, () => { if (heroTouch) { heroTouch = false; syncHeroPreview(); } });
}
document.addEventListener('visibilitychange', syncHeroPreview);
function syncViewport() {
  document.documentElement.style.setProperty('--viewport-height', `${window.innerHeight}px`);
  heroCarousel.scrollLeft = state.heroSlideIndex * heroCarousel.clientWidth;
  for (const name of ['season', 'source']) {
    if (!document.getElementById(`${name}-menu`).classList.contains('hidden')) positionDropdown(name);
  }
  updateScrollHeader();
}
window.addEventListener('resize', syncViewport);
new ResizeObserver(syncHeroPreview).observe(heroCarousel);

// Mouse drag support for Hero Carousel on desktop
(function enableDesktopHeroDrag() {
  const slider = document.getElementById('hero-carousel');
  let isDown = false;
  let startX = 0;
  let startScroll = 0;

  slider.addEventListener('mousedown', (e) => {
    isDown = true;
    startX = e.pageX - slider.offsetLeft;
    startScroll = slider.scrollLeft;
  });
  window.addEventListener('mouseup', () => { isDown = false; });
  slider.addEventListener('mousemove', (e) => {
    if (!isDown) return;
    e.preventDefault();
    const x = e.pageX - slider.offsetLeft;
    slider.scrollLeft = startScroll - (x - startX) * 1.4;
  });
})();

function updateHeroDots() {
  const dots = document.querySelectorAll('#hero-indicator span');
  dots.forEach((dot, i) => {
    dot.classList.toggle('active', i === state.heroSlideIndex % dots.length);
  });
}

function loadNearbySlides(index) {
  const slides = document.getElementById('hero-carousel').children;
  for (let i = Math.max(0, index - 1); i <= Math.min(index + 1, slides.length - 1); i++) {
    const image = slides[i].firstElementChild;
    if (!image.hasAttribute('src')) image.src = image.dataset.src;
  }
}

function cycleHeroSlide() {
  if (state.heroSlides.length <= 1) return;
  const next = (state.heroSlideIndex + 1) % state.heroSlides.length;
  const slider = document.getElementById('hero-carousel');
  loadNearbySlides(next);
  slider.scrollTo({ left: next * slider.clientWidth, behavior: 'smooth' });

}

function renderFavorite() {
  const button = document.getElementById('btn-bookmark');
  button.hidden = !state.favoriteEnabled;
  button.disabled = !state.favoriteEnabled || state.favoritePending;
  button.setAttribute('aria-pressed', String(state.favoriteSaved));
  button.setAttribute('aria-label', state.favoriteSaved ? '取消收藏' : '收藏');
  document.getElementById('icon-bookmark').setAttribute('fill', state.favoriteSaved ? 'currentColor' : 'none');
}

function toggleBookmark() {
  if (!state.favoriteEnabled || state.favoritePending) return;
  state.favoritePending = true;
  renderFavorite();
  const media = state.mediaData;
  sendNative({action: 'setFavorite', saved: !state.favoriteSaved, title: media?.title || media?.name || '', poster: media?.poster_path || ''});
}

function closeDropdowns() {
  for (const name of ['season', 'source']) {
    document.getElementById(`${name}-menu`).classList.add('hidden');
    document.getElementById(`btn-${name}-dropdown`).setAttribute('aria-expanded', 'false');
  }
}

function toggleDropdown(name) {
  const menu = document.getElementById(`${name}-menu`);
  const open = menu.classList.contains('hidden');
  closeDropdowns();
  if (open) {
    menu.classList.remove('hidden');
    document.getElementById(`btn-${name}-dropdown`).setAttribute('aria-expanded', 'true');
    positionDropdown(name);
  }
}

function positionDropdown(name) {
  const menu = document.getElementById(`${name}-menu`);
  const button = document.getElementById(`btn-${name}-dropdown`);
  const rect = button.getBoundingClientRect();
  const rootStyle = getComputedStyle(document.documentElement);
  const topInset = parseFloat(rootStyle.getPropertyValue('--system-top')) || 0;
  const bottomInset = parseFloat(rootStyle.getPropertyValue('--system-bottom')) || 0;
  const leftEdge = 12 + (parseFloat(rootStyle.getPropertyValue('--system-left')) || 0);
  const rightEdge = window.innerWidth - 12 - (parseFloat(rootStyle.getPropertyValue('--system-right')) || 0);
  const above = Math.max(0, rect.top - topInset - 12);
  const below = Math.max(0, window.innerHeight - bottomInset - rect.bottom - 12);
  const openAbove = below < Math.min(menu.scrollHeight, 280) && above > below;
  menu.style.maxHeight = `${Math.max(1, Math.min(280, openAbove ? above : below))}px`;
  menu.style.top = openAbove ? 'auto' : 'calc(100% + 8px)';
  menu.style.bottom = openAbove ? 'calc(100% + 8px)' : 'auto';
  menu.style.setProperty('--dropdown-x', '0px');
  const bounds = menu.getBoundingClientRect();
  const shift = bounds.left < leftEdge ? leftEdge - bounds.left : Math.min(0, rightEdge - bounds.right);
  menu.style.setProperty('--dropdown-x', `${shift}px`);
  const selected = menu.querySelector('[aria-pressed=true]');
  if (selected) menu.scrollTop = selected.offsetTop - (menu.clientHeight - selected.offsetHeight) / 2;
}

function selectSeason(seasonNum) {
  closeDropdowns();
  if (seasonNum === state.activeSeasonNumber) return;
  state.activeSeasonNumber = seasonNum;
  sendNative({action: 'season', number: seasonNum});
  renderSeasonDropdown();
  loadSeasonEpisodes(state.currentId, seasonNum);
}

function selectEpisode(idx) {
  const ep = state.episodes[idx];
  if (!ep) return;
  state.browsedEpisodes = true;
  centerEpisode(idx);
  sendNative({action: 'episode', season: state.activeSeasonNumber, number: ep.episode_number});
}

function setGalleryTab(tab) {
  state.galleryTab = tab;
  renderGallery();
}

/* ==================== MODALS & LIGHTBOX ==================== */

function closeModal(id) {
  document.getElementById(id).classList.add('hidden');
  document.body.classList.remove('overflow-hidden');
}



function closeAllModals() {
  ['modal-synopsis', 'modal-lightbox', 'modal-person'].forEach((id) => {
    document.getElementById(id).classList.add('hidden');
  });
  document.body.classList.remove('overflow-hidden');
}

function openSynopsisModal() {
  closeDropdowns();
  const d = state.mediaData;
  if (!d) return;
  document.getElementById('modal-synopsis-title').textContent = d.name || d.title || '';
  document.getElementById('modal-synopsis-original').textContent = d.original_name || d.original_title || '';
  document.getElementById('modal-synopsis-body').textContent = d.overview || '暂无简介。';

  const dateStr = d.first_air_date || d.release_date || '未知';
  const statusMap = {
    'Returning Series': '连载中',
    Ended: '已完结',
    Canceled: '已取消',
    Released: '已上映',
  };
  const statusText = statusMap[d.status] || d.status || '未知';
  const seasonsText = state.currentType === 'tv' ? `${d.number_of_seasons || 1} 季 / ${d.number_of_episodes || '-'} 集` : `${d.runtime || '-'} 分钟`;
  const netName = d.networks?.[0]?.name || d.production_companies?.[0]?.name || '未知';

  document.getElementById('modal-synopsis-extra').innerHTML = `
    <div class="p-3 rounded-xl bg-white/[0.05]"><div class="text-white/45 text-[11px]">首播 / 上映</div><div class="text-white font-medium mt-0.5">${esc(dateStr)}</div></div>
    <div class="p-3 rounded-xl bg-white/[0.05]"><div class="text-white/45 text-[11px]">状态</div><div class="text-white font-medium mt-0.5">${esc(statusText)}</div></div>
    <div class="p-3 rounded-xl bg-white/[0.05]"><div class="text-white/45 text-[11px]">规格</div><div class="text-white font-medium mt-0.5">${esc(seasonsText)}</div></div>
    <div class="p-3 rounded-xl bg-white/[0.05]"><div class="text-white/45 text-[11px]">出品 / 平台</div><div class="text-white font-medium mt-0.5 truncate">${esc(netName)}</div></div>
  `;

  document.getElementById('modal-synopsis').classList.remove('hidden');
  document.body.classList.add('overflow-hidden');
}

function openTitleLogo() {
  const path = state.lockedLogo || state.galleryItems.logos[0]?.file_path;
  if (path) openLightbox('logos', 0, path);
}

function openLightbox(tab, index, path) {
  const paths = (state.galleryItems[tab] || []).map(img => img.file_path);
  if (path && !paths.includes(path)) paths.unshift(path);
  const selected = path ? paths.indexOf(path) : index;
  if (!paths[selected]) return;
  state.lightboxTab = tab;
  state.lightboxPaths = paths;
  state.lightboxIndex = selected;
  document.getElementById('modal-lightbox').classList.remove('hidden');
  document.body.classList.add('overflow-hidden');
  updateLightboxView();
}

function stepLightbox(delta) {
  const count = state.lightboxPaths.length;
  if (!count) return;
  state.lightboxIndex = (state.lightboxIndex + delta + count) % count;
  updateLightboxView();
}

function updateLightboxButton() {
  const isLogo = state.lightboxTab === 'logos';
  const locked = isLogo && state.lightboxPaths[state.lightboxIndex] === state.lockedLogo;
  const button = document.getElementById('btn-apply-hero-poster');
  button.textContent = isLogo ? (locked ? '解除 Logo 锁定' : '锁定此 Logo') : '设为头图';
  if (isLogo) button.setAttribute('aria-pressed', String(locked));
  else button.removeAttribute('aria-pressed');
}

let lightboxRequest = 0;
function updateLightboxView() {
  const request = ++lightboxRequest;
  const tab = state.lightboxTab;
  const path = state.lightboxPaths[state.lightboxIndex];
  const thumbSize = {backdrops: 'w780', posters: 'w342', logos: 'w500'}[tab];
  const previewSize = {backdrops: 'w1280', posters: 'w780', logos: 'w500'}[tab];
  const img = document.getElementById('lightbox-img');
  const status = document.getElementById('lightbox-status');
  const frame = document.getElementById('lightbox-frame');
  frame.classList.toggle('logo-preview', tab === 'logos');
  status.textContent = '图片加载中…';
  img.onload = () => { status.textContent = ''; };
  img.onerror = () => { status.textContent = '图片加载失败'; };
  img.src = `${IMG_BASE}/${thumbSize}${path}`;
  if (previewSize !== thumbSize) {
    const large = new Image();
    large.onload = () => { if (request === lightboxRequest) img.src = large.src; };
    large.src = `${IMG_BASE}/${previewSize}${path}`;
  }
  document.getElementById('lightbox-counter').textContent = `${state.lightboxIndex + 1} / ${state.lightboxPaths.length}`;
  updateLightboxButton();
}

function applyLightboxSelection() {
  const filePath = state.lightboxPaths[state.lightboxIndex];
  if (!filePath) return;
  if (state.lightboxTab === 'logos') {
    sendNative({action: 'lockLogo', path: filePath, locked: state.lockedLogo !== filePath});
    return;
  }
  const kind = state.lightboxTab === 'posters' ? 'poster' : 'backdrop';

  setHero(filePath, kind);
  closeModal('modal-lightbox');
  window.scrollTo({ top: 0, behavior: 'smooth' });
  showToast('已设为头图');
}

function refreshCurrentMedia() {
  closeDropdowns();
  if (!state.currentId || mediaLoading) return;
  showToast('正在刷新 TMDB 实时数据...');
  loadMedia(state.currentType, state.currentId, false);
}

async function openPersonModal(personId) {
  const modal = document.getElementById('modal-person');
  const content = document.getElementById('person-modal-content');
  modal.classList.remove('hidden');
  document.body.classList.add('overflow-hidden');

  content.innerHTML = `<div class="py-12 text-center text-sm text-white/50">正在加载演员 TMDB 资料...</div>`;

  try {
    const person = await tmdbFetch(`/person/${personId}`, {
      language: 'zh-CN',
      append_to_response: 'combined_credits',
    });

    const avatar = person.profile_path
      ? `${IMG_BASE}/w300${person.profile_path}`
      : `https://placehold.co/180x240/1d252c/8a99a8?text=${encodeURIComponent(person.name)}`;

    const knownFor = (person.combined_credits?.cast || [])
      .filter((c) => c.poster_path)
      .sort((a, b) => (b.popularity || 0) - (a.popularity || 0))
      .slice(0, 6);

    content.innerHTML = `
      <div class="flex items-start justify-between gap-3">
        <div class="flex gap-3.5">
          <img src="${avatar}" alt="${esc(person.name)}" class="w-20 h-28 rounded-xl object-cover bg-white/10 shrink-0" />
          <div class="min-w-0">
            <h4 class="text-[18px] font-bold text-white">${esc(person.name)}</h4>
            <p class="text-[12px] text-white/55 mt-1">${esc(person.known_for_department || '演艺人员')}</p>
            ${person.birthday ? `<p class="text-[12px] text-white/50 mt-1">生日：${esc(person.birthday)}</p>` : ''}
            ${person.place_of_birth ? `<p class="text-[11.5px] text-white/45 mt-0.5 line-clamp-2">${esc(person.place_of_birth)}</p>` : ''}
          </div>
        </div>
        <button data-action="closeModal" data-value="modal-person" class="w-8 h-8 rounded-full bg-white/10 flex items-center justify-center shrink-0">
          <svg class="w-4 h-4 text-white/80" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><path d="M18 6L6 18M6 6l12 12" /></svg>
        </button>
      </div>
      ${person.biography ? `<p class="text-[13px] leading-relaxed text-white/75 max-h-36 overflow-y-auto">${esc(person.biography)}</p>` : ''}
      ${knownFor.length ? `
        <div>
          <h5 class="text-[13.5px] font-semibold text-white mb-2.5">代表作品</h5>
          <div class="flex gap-2.5 overflow-x-auto pb-1 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
            ${knownFor.map((w) => `
              <button data-action="open" data-type="${w.media_type === 'movie' ? 'movie' : 'tv'}" data-id="${w.id}" class="w-[82px] shrink-0 text-left group">
                <img src="${IMG_BASE}/w185${w.poster_path}" alt="${esc(w.title || w.name)}" class="w-[82px] h-[120px] rounded-xl object-cover bg-white/10 group-hover:scale-105 transition-transform" />
                <div class="text-[11.5px] text-white/85 truncate mt-1">${esc(w.title || w.name)}</div>
              </button>
            `).join('')}
          </div>
        </div>
      ` : ''}
    `;
  } catch (_) {
    content.innerHTML = `<div class="py-8 text-center text-sm text-white/55">加载资料失败</div>`;
  }
}

// The port is handed only to this local top-level document by TmdbStyle2Page.
let nativePort;
function sendNative(message) { nativePort?.postMessage(JSON.stringify(message)); }

const buttonPaths = {
  play: 'M8 5v14l11-7z',
  match: 'M21 21l-5-5 M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0',
  episodes: 'M4 7h2m4 0h10M4 12h2m4 0h10M4 17h2m4 0h10',
  'zhuiju.follow': 'M4 6h16v15H4zM8 3v6m8-6v6M4 11h16m-12 5 2 2 5-5',
  'zhuiju.review': 'M3 4h18v13H8l-5 4zM7 8h10M7 12h7',
  refresh: 'M20 5v5h-5 M19.4 9a8 8 0 1 0 .2 6',
};
function renderNativeActions(actions) {
  const row = document.getElementById('native-actions');
  row.replaceChildren();
  const secondary = document.createElement('div');
  secondary.className = 'secondary-actions';
  for (const {id, label} of actions) {
    const primary = id === 'play';
    const button = document.createElement('button');
    button.setAttribute('aria-label', label);
    button.title = label;
    button.innerHTML = `<svg width="18" height="18" viewBox="0 0 24 24" fill="${primary ? 'currentColor' : 'none'}" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="${buttonPaths[id] || 'M5 12h14M12 5v14'}"/></svg>`;
    button.addEventListener('click', () => sendNative({action: 'button', id}));
    if (primary) {
      button.className = 'play-action';
      button.append(document.createTextNode(label));
      row.append(button);
    } else secondary.append(button);
  }
  if (secondary.childElementCount) row.append(secondary);
}

function setHero(path, kind) {
  if (!path || !state.mediaData) return;
  state.heroSlides = [{path, kind}, ...state.heroSlides.filter(s => s.path !== path)].slice(0, 8);
  state.heroSlideIndex = 0;
  renderHeroSection(state.mediaData);
  syncHeroPreview();
  syncAmbientForHeroSlide(0);
}
function dismissOverlay() {
  const modal = [...document.querySelectorAll('[id^="modal-"].fixed')].reverse().find(el => !el.classList.contains('hidden'));
  if (modal) closeModal(modal.id);
  else closeDropdowns();
}
window.addEventListener('message', event => {
  if (event.source && event.source !== window) return;
  if (event.data !== 'tmdb-portrait' || !event.ports[0] || nativePort) return;
  nativePort = event.ports[0];
  nativePort.onmessage = ({data}) => {
    const msg = JSON.parse(data);
    switch (msg.action) {
      case 'config':
        state.initialSeasonNumber = msg.initialSeason;
        renderNativeActions(msg.buttons);
        document.getElementById('skip-tmdb').hidden = !msg.canSkip;
        if (!state.currentId) loadMedia(msg.type, msg.id, false);
        break;
      case 'trailers':
        state.trailers = msg.items;
        renderTrailers();
        break;
      case 'previewPlaying':
        if (previewPath === msg.path) setPreviewPlaying(!!msg.playing && !!previewPath, msg.muted !== false);
        break;
      case 'ratings':
        state.mdbRatings = msg;
        renderRatings();
        break;
      case 'parentalGuide':
        state.parentalGuide = msg;
        renderParentalGuide();
        break;
      case 'favorite':
        state.favoriteEnabled = msg.enabled;
        state.favoriteSaved = !!msg.saved;
        if (!msg.enabled) state.favoritePending = false;
        renderFavorite();
        break;
      case 'favoriteResult':
        state.favoritePending = false;
        if (msg.ok) state.favoriteSaved = msg.saved;
        renderFavorite();
        showToast(msg.ok ? (msg.saved ? '已收藏' : '已取消收藏') : '收藏更新失败，请重试');
        break;
      case 'playback': {
        const changed = state.playback.playing !== msg.playing || state.playback.season !== msg.season;
        state.playback = msg;
        renderSourcePicker();
        if (changed && !state.browsedEpisodes && msg.playing != null && msg.season === state.activeSeasonNumber) {
          const index = state.episodes.findIndex(ep => ep.episode_number === msg.playing);
          if (index >= 0) centerEpisode(index);
        }
        break;
      }
      case 'insets':
        document.documentElement.style.setProperty('--system-top', `${msg.top}px`);
        document.documentElement.style.setProperty('--system-bottom', `${msg.bottom}px`);
        document.documentElement.style.setProperty('--system-left', `${msg.left || 0}px`);
        document.documentElement.style.setProperty('--system-right', `${msg.right || 0}px`);
        break;
      case 'logoLock':
        state.lockedLogo = msg.path;
        if (state.mediaData) renderTitleLogo();
        updateLightboxButton();
        break;
      case 'palette':
        if (state.heroSlides[state.heroSlideIndex]?.path === msg.path) applyAmbientPalette(msg.palette);
        break;
      case 'artwork': setHero(msg.path, msg.poster ? 'poster' : 'backdrop'); break;
      case 'dismiss': dismissOverlay(); break;
    }
  };
  sendNative({action: 'ready'});
});

const clickActions = {
  togglePreviewMute: () => { if (previewPath) sendNative({action: 'togglePreviewMute', path: previewPath}); },
  handleBackClick: () => sendNative({action: 'back'}),
  skip: () => sendNative({action: 'skip'}),
  open: el => loadMedia(el.dataset.type, Number(el.dataset.id)),
  trailer: el => sendNative({action: 'trailer', videoId: el.dataset.id}),
  openLightbox: el => openLightbox(el.dataset.value, Number(el.dataset.index)),
  openPersonModal: el => openPersonModal(Number(el.dataset.value)),
  selectSeason: el => selectSeason(Number(el.dataset.value)),
  jumpRange: el => { state.browsedEpisodes = true; centerEpisode(Number(el.dataset.value)); },
  selectSource: el => sendNative({action: 'source', index: Number(el.dataset.value)}),
  selectEpisode: el => selectEpisode(Number(el.dataset.value)),
  stepLightbox: el => stepLightbox(Number(el.dataset.value)),
  setGalleryTab: el => setGalleryTab(el.dataset.value),
  closeModal: el => closeModal(el.dataset.value),
  backdrop: (el, event) => { if (el === event.target) closeModal(el.id); },
  toggleSeasonMenu: () => toggleDropdown('season'),
  toggleSourceMenu: () => toggleDropdown('source'),
  applyLightboxSelection, cycleHeroSlide, openTitleLogo,
  openSynopsisModal, refreshCurrentMedia, toggleBookmark,
};
document.addEventListener('click', event => {
  const el = event.target.closest('[data-action]');
  if (el && Object.prototype.hasOwnProperty.call(clickActions, el.dataset.action)) clickActions[el.dataset.action](el, event);
  if (!['toggleSeasonMenu', 'toggleSourceMenu'].includes(el?.dataset.action)) closeDropdowns();
});
document.addEventListener('load', ({target}) => {
  if (target.classList?.contains('trailer-cover') || target.classList?.contains('trailer-art')) target.classList.add('loaded');
  if (target.matches?.('#hero-carousel img') && target.parentElement === target.parentElement.parentElement.children[state.heroSlideIndex]) syncAmbientForHeroSlide(state.heroSlideIndex);
}, true);
document.addEventListener('error', ({target}) => {
  if (target.matches?.('.trailer-cover,.trailer-art')) {
    target.classList.remove('loaded');
    target.classList.add('failed');
  } else if (target.dataset?.titleFallback) {
    const title = document.createElement('h1');
    title.className = 'text-3xl font-bold tracking-wider text-white';
    title.textContent = target.alt;
    target.replaceWith(title);
  } else if (target.dataset?.fallback) {
    const url = target.dataset.fallback;
    delete target.dataset.fallback;
    if (target.getAttribute('src') !== url) target.src = url;
  }
}, true);
const overlays = [...document.querySelectorAll('[id^="modal-"].fixed, #season-menu, #source-menu')];
const overlayObserver = new MutationObserver(() => {
  sendNative({action: 'overlay', open: overlays.some(el => !el.classList.contains('hidden'))});
  syncHeroPreview();
});
overlays.forEach(el => overlayObserver.observe(el, {attributes: true, attributeFilter: ['class']}));
syncViewport();
