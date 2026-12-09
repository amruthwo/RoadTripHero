// SPDX-License-Identifier: GPL-3.0-or-later
// Road Trip Hero browser player (iPads and anything else with a browser).
// Speaks the same protocol as the Android tablet app, over a WebSocket, and uses the
// same sync method: NTP-style clock sync, scheduled starts, small speed nudges, learned seeks.
'use strict';

const $ = (s) => document.querySelector(s);
const WEB_VERSION = new URL(document.currentScript.src).searchParams.get('v');
const video = $('#video');
const nowNs = () => Math.round(performance.now() * 1e6);

// ------------------------------------------------------------------ icons (Material, Apache-2.0)
const ICON = {
  play: 'M8 5v14l11-7z',
  pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
  prev: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  back10: 'M11.99 5V1l-5 5 5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6h-2c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8zm-1.1 11h-.85v-3.26l-1.01.31v-.69l1.77-.63h.09V16zm4.28-1.76c0 .32-.03.6-.1.82s-.17.42-.29.57-.28.26-.45.33-.37.1-.59.1-.41-.03-.59-.1-.33-.18-.46-.33-.23-.34-.3-.57-.11-.5-.11-.82v-.74c0-.32.03-.6.1-.82s.17-.42.29-.57.28-.26.45-.33.37-.1.59-.1.41.03.59.1.33.18.46.33.23.34.3.57.11.5.11.82v.74zm-.85-.86c0-.19-.01-.35-.04-.48s-.07-.23-.12-.31-.11-.14-.19-.17-.16-.05-.25-.05-.18.02-.25.05-.14.09-.19.17-.09.18-.12.31-.04.29-.04.48v.97c0 .19.01.35.04.48s.07.24.12.32.11.14.19.17.16.05.25.05.18-.02.25-.05.14-.09.19-.17.09-.19.11-.32.04-.29.04-.48v-.97z',
  fwd10: 'M18 13c0 3.31-2.69 6-6 6s-6-2.69-6-6 2.69-6 6-6v4l5-5-5-5v4c-4.42 0-8 3.58-8 8s3.58 8 8 8 8-3.58 8-8h-2zm-7.46 2.22c-.06.05-.12.09-.2.12s-.17.04-.27.04c-.09 0-.17-.01-.25-.04s-.14-.06-.2-.11-.1-.1-.13-.17-.05-.14-.05-.22h-.85c0 .21.04.39.12.55s.19.28.33.38.29.18.46.23.35.07.53.07c.21 0 .41-.03.6-.08s.34-.14.48-.24.24-.24.32-.39.12-.33.12-.53c0-.23-.06-.44-.18-.61s-.3-.3-.54-.39c.1-.05.2-.1.28-.16s.15-.13.22-.2.1-.16.14-.25.05-.18.05-.27c0-.2-.04-.37-.11-.53s-.17-.28-.3-.38-.28-.18-.46-.23-.37-.08-.59-.08c-.19 0-.38.03-.54.08s-.32.13-.44.23-.23.22-.3.37-.11.3-.11.48h.85c0-.07.02-.14.05-.2s.07-.11.12-.15.11-.07.18-.1.14-.03.22-.03c.1 0 .18.01.25.04s.13.06.18.11.08.11.11.17.04.14.04.22c0 .18-.05.32-.16.43s-.26.16-.48.16h-.43v.66h.45c.11 0 .2.01.29.04s.16.06.22.11.11.12.14.2.05.18.05.29c0 .09-.01.17-.04.24s-.08.11-.13.17zm3.9-3.44c-.18-.07-.37-.1-.59-.1s-.41.03-.59.1-.33.18-.45.33-.23.34-.29.57-.1.5-.1.82v.74c0 .32.04.6.11.82s.17.42.3.57.28.26.46.33.37.1.59.1.41-.03.59-.1.33-.18.45-.33.22-.34.29-.57.1-.5.1-.82v-.74c0-.32-.04-.6-.11-.82s-.17-.42-.3-.57-.28-.26-.46-.33zm.01 2.57c0 .19-.01.35-.04.48s-.06.24-.11.32-.11.14-.19.17-.16.05-.25.05-.18-.02-.25-.05-.14-.09-.19-.17-.09-.19-.12-.32-.04-.29-.04-.48v-.97c0-.19.01-.35.04-.48s.06-.23.12-.31.11-.14.19-.17.16-.05.25-.05.18.02.25.05.14.09.19.17.09.18.12.31.04.29.04.48v.97z',
  list: 'M3 13h2v-2H3v2zm0 4h2v-2H3v2zm0-8h2V7H3v2zm4 4h14v-2H7v2zm0 4h14v-2H7v2zM7 7v2h14V7H7z',
  bookmark: 'M19 18l2 1V3c0-1.1-.9-2-2-2H8.99C7.89 1 7 1.9 7 3h10c1.1 0 2 .9 2 2v13zM15 5H5c-1.1 0-2 .9-2 2v16l7-3 7 3V7c0-1.1-.9-2-2-2z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  up: 'M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z',
  down: 'M7.41 8.59L12 13.17l4.59-4.58L18 10l-6 6-6-6 1.41-1.41z',
  del: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  add: 'M14 10H2v2h12v-2zm0-4H2v2h12V6zm4 8v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM2 16h8v-2H2v2z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  folder: 'M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z',
  flag: 'M14.4 6L14 4H5v17h2v-7h5.6l.4 2h7V6z',
  games: 'M21.58 16.09l-1.09-7.66C20.21 6.46 18.52 5 16.53 5H7.47C5.48 5 3.79 6.46 3.51 8.43l-1.09 7.66C2.2 17.63 3.39 19 4.94 19c.68 0 1.32-.27 1.8-.75L9 16h6l2.25 2.25c.48.48 1.13.75 1.8.75 1.56 0 2.75-1.37 2.53-2.91zM11 11H9v2H8v-2H6v-1h2V8h1v2h2v1zm4-1c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1zm2 3c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1z',
  car: 'M18.92 6.01C18.72 5.42 18.16 5 17.5 5h-11c-.66 0-1.21.42-1.42 1.01L3 12v8c0 .55.45 1 1 1h1c.55 0 1-.45 1-1v-1h12v1c0 .55.45 1 1 1h1c.55 0 1-.45 1-1v-8l-2.08-5.99zM6.5 16c-.83 0-1.5-.67-1.5-1.5S5.67 13 6.5 13s1.5.67 1.5 1.5S7.33 16 6.5 16zm11 0c-.83 0-1.5-.67-1.5-1.5s.67-1.5 1.5-1.5 1.5.67 1.5 1.5-.67 1.5-1.5 1.5zM5 11l1.5-4.5h11L19 11H5z',
  lock: 'M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z',
};
const svg = (name) => `<svg viewBox="0 0 24 24"><path d="${ICON[name]}"/></svg>`;
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function fmt(ms) {
  const t = Math.max(0, Math.floor(ms / 1000)); const h = Math.floor(t / 3600); const m = Math.floor((t % 3600) / 60); const s = t % 60;
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}

// ------------------------------------------------------------------ roles (mirror core/Role.kt)
const ROLES = {
  HQ: { playPause: true, seek: true, browse: true, locked: false, eta: true, startGames: true, playGames: true },
  NAVIGATOR: { playPause: true, seek: true, browse: true, locked: false, eta: true, startGames: true, playGames: true },
  PASSENGER: { playPause: true, seek: false, browse: false, locked: false, eta: true, startGames: false, playGames: true },
  CAR_SEAT: { playPause: false, seek: false, browse: false, locked: true, eta: false, startGames: false, playGames: false },
};

// ------------------------------------------------------------------ clock sync (mirror core/ClockSync.kt)
class ClockSync {
  // Phones on Wi-Fi power saving (iPhones especially) give very uneven round trips, so: trust only the
  // fastest exchanges from the last ~2 minutes, and once settled, move the estimate slowly (a few ms per
  // sample) so one odd reading can't yank playback around. A big, lasting change still gets through.
  constructor() { this.reset(); }
  reset() { this.samples = []; this.offset = 0; this.bestRtt = Infinity; this.count = 0; this.farCount = 0; this.lowestEver = Infinity; this.skipped = 0; }
  get ready() { return this.count >= 5; }
  add(t0, t1, t2, t3) {
    const rtt = (t3 - t0) - (t2 - t1);
    if (rtt < 0) return;
    this.lowestEver = Math.min(this.lowestEver, rtt);
    // A congested exchange (the Wi-Fi busy with video) says nothing reliable about the clock: once settled, skip it.
    if (this.count > 20 && rtt > Math.max(60e6, 3 * this.lowestEver)) { this.skipped++; return; }
    this.samples.push({ o: ((t1 - t0) + (t2 - t3)) / 2, r: rtt });
    if (this.samples.length > 120) this.samples.shift();
    this.count++;
    const minRtt = Math.min(...this.samples.map((x) => x.r));
    const good = this.samples.filter((x) => x.r <= minRtt * 1.5 + 2e6).map((x) => x.o).sort((a, b) => a - b);
    const target = good[Math.floor(good.length / 2)];
    this.bestRtt = minRtt;
    if (this.count <= 20) { this.offset = target; return; }
    const diff = target - this.offset;
    if (Math.abs(diff) > 100e6) {
      if (++this.farCount >= 5) { this.offset = target; this.farCount = 0; } // really moved
      return;
    }
    this.farCount = 0;
    this.offset += Math.max(-3e6, Math.min(3e6, diff));
  }
  toServer(localNs) { return localNs + this.offset; }
}

// ------------------------------------------------------------------ drift correction (mirror core/DriftController.kt)
// Browsers (iOS especially) seek slowly and glitch briefly on every rate change, so this is calmer than
// the app's: a wider deadband, rate changes at most every 2 s, and seeks only when far out (> 1 s).
const IS_IOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
const IOS_SEEK_MS = 70, IOS_SEEK_GAP_MS = 4000;
// iOS playback slips ~150 ms between 1 s and 2 s after play(), so judge a start only once it has settled.
const LEARN_AFTER_MS = IS_IOS ? 3000 : 1000;
const ENGAGE_MS = 40, RELEASE_MS = 10, FAST_MS = 150, SEEK_MS = 1000, MIN_RATE_GAP_MS = 2000;
class DriftController {
  constructor() { this.seekLatencyMs = Number(localStorage.rthSeekLatency || 300); this.reset(-1e12, false); }
  reset(nowMs, settle) { this.direction = 0; this.fast = false; this.speed = 1; this.pendingLearn = false; this.lastSeekAt = settle ? nowMs : -1e12; this.lastRateAt = -1e12; }
  update(err, expected, nowMs) {
    if (nowMs - this.lastSeekAt < LEARN_AFTER_MS + 500) return null;
    if (this.pendingLearn) {
      this.pendingLearn = false;
      if (Math.abs(err) < SEEK_MS) { this.seekLatencyMs = Math.min(3000, Math.max(0, this.seekLatencyMs - 0.6 * err)); localStorage.rthSeekLatency = String(this.seekLatencyMs); }
    }
    const mag = Math.abs(err);
    if (mag > SEEK_MS) {
      this.lastSeekAt = nowMs; this.pendingLearn = true; this.direction = 0; this.fast = false; this.speed = 1;
      return { seek: expected + this.seekLatencyMs };
    }
    if (IS_IOS) {
      // Every rate change on iOS stalls playback ~250 ms, so iOS corrects with jumps only.
      // Seeks there are quick and land precisely once the seek latency is learned.
      if (mag > IOS_SEEK_MS && nowMs - this.lastSeekAt > IOS_SEEK_GAP_MS) {
        this.lastSeekAt = nowMs; this.pendingLearn = true;
        return { seek: expected + this.seekLatencyMs };
      }
      return null;
    }
    if (nowMs - this.lastRateAt < MIN_RATE_GAP_MS) return null;
    const wanted = err > 0 ? -1 : 1;
    if (this.direction === 0) { if (mag > ENGAGE_MS) { this.direction = wanted; this.fast = mag > FAST_MS; } }
    else if (mag < RELEASE_MS || wanted !== this.direction) { this.direction = 0; this.fast = false; }
    else if (this.fast && mag < 80) this.fast = false;
    else if (!this.fast && mag > FAST_MS) this.fast = true;
    const target = this.direction === 0 ? 1 : 1 + this.direction * (this.fast ? 0.05 : 0.02);
    if (target !== this.speed) { this.speed = target; this.lastRateAt = nowMs; return { speed: target }; }
    return null;
  }
}

function positionAt(s, serverNs) {
  if (!s.playing) return s.anchorPositionMs;
  const pos = s.anchorPositionMs + Math.max(0, (serverNs - s.anchorServerNs) / 1e6);
  const dur = s.media ? s.media.durationMs : 0;
  return dur > 0 ? Math.min(pos, dur) : pos;
}

// ------------------------------------------------------------------ state
const deviceId = localStorage.rthDeviceId || (localStorage.rthDeviceId = (crypto.randomUUID ? crypto.randomUUID() : String(Math.random()).slice(2) + Date.now()));
const clock = new ClockSync();
const drift = new DriftController();
let ws = null, connected = false, started = false;
let rawState = null, blocked = false, notice = { kind: 'NONE' }, noticeTimer = null;
let state = null, lastEpoch = -1, config = { name: '', role: 'PASSENGER', audioMode: 'HEADPHONES_ONLY', audioOffsetMs: 0, showSyncStats: false };
let catalog = { library: [], playlist: [], currentIndex: -1, bookmarks: [] };
let unsupported = null;
let trip = { active: false }, tripAt = 0, tripTimer = null;
let errSamples = [], loadStuckSince = 0, priming = false, lastPrime = 0, lastErrorRetry = 0;
let loadedPath = null, scheduledAnchor = null, startTimer = null, errEma = null, syncErr = 0, learnAt = null;
let startLatencyMs = Number(localStorage.rthStartLatency || 120);
const role = () => ROLES[config.role] || ROLES.PASSENGER;

function send(obj) { if (ws && ws.readyState === 1) ws.send(JSON.stringify(obj)); }
const t0 = performance.now();
// Diagnostics for HQ's log, only while sync stats are switched on for this screen.
function dlog(text) { if (config.showSyncStats) send({ t: 'log', text: `${((performance.now() - t0) / 1000).toFixed(2)}s ${text}` }); }
['waiting', 'stalled', 'playing', 'pause', 'seeking', 'seeked', 'ratechange', 'loadstart', 'canplay', 'emptied', 'error'].forEach((ev) =>
  video.addEventListener(ev, () => dlog(`video ${ev} t=${video.currentTime.toFixed(3)} rs=${video.readyState} rate=${video.playbackRate} err=${syncErr.toFixed(0)}`)));

function connect() {
  ws = new WebSocket(`ws://${location.host}/ws`);
  let pinger = null, reporter = null, seq = 0;
  ws.onopen = () => {
    loadedPath = null; // HQ may have restarted mid-download; start the video request afresh
    // HQ was updated since this page loaded: reload to get the matching player.
    fetch('/version', { cache: 'no-store' }).then((r) => r.text()).then((v) => {
      if (WEB_VERSION && v && v !== WEB_VERSION) location.reload();
    }).catch(() => {});
    clock.reset();
    lastEpoch = -1;
    send({ t: 'hello', protocol: 1, deviceId, name: localStorage.rthName || '', appVersionCode: 0, appVersionName: 'web',
      sdkInt: 0, model: deviceModel(), screenWidthDp: innerWidth, screenHeightDp: innerHeight, platform: 'web' });
    const ping = () => { send({ t: 'ping', seq: seq++, clientSendNs: nowNs() }); pinger = setTimeout(ping, seq < 20 ? 100 : 500); };
    ping();
    reporter = setInterval(() => send({
      t: 'status', batteryPercent: -1, charging: false, positionMs: Math.round(video.currentTime * 1000),
      syncErrorMs: Math.round(syncErr), playbackSpeed: video.playbackRate, buffering: isStalled(),
      clockRttMs: isFinite(clock.bestRtt) ? clock.bestRtt / 1e6 : -1, audible: !video.muted,
    }), 1000);
  };
  ws.onmessage = (ev) => {
    const t3 = nowNs();
    let m; try { m = JSON.parse(ev.data); } catch (e) { return; }
    switch (m.t) {
      case 'pong': clock.add(m.clientSendNs, m.serverRecvNs, m.serverSendNs, t3); break;
      case 'welcome': connected = true; applyConfig(m.config); showNotice({ kind: 'NONE' }); render(); break;
      case 'config': applyConfig(m.config); render(); break;
      case 'notice': showNotice(m); break;
      case 'catalog': dlog(`catalog ${ev.data.length} bytes`); catalog = m; renderBrowse(); render(); break;
      case 'game': onGame(m); break;
      case 'trip': trip = m; tripAt = performance.now(); if (!m.active) hideTrip(); render(); break;
      case 'state': dlog(`state epoch=${m.epoch} playing=${m.playing} media=${m.media ? m.media.title.slice(0, 30) : '-'}`); if (m.epoch > lastEpoch) { lastEpoch = m.epoch; rawState = m; applyRaw(); render(); } break;
    }
  };
  ws.onclose = () => {
    clearTimeout(pinger); clearInterval(reporter);
    connected = false; render();
    setTimeout(connect, 1000);
  };
  ws.onerror = () => ws.close();
}

function deviceModel() {
  const ua = navigator.userAgent;
  if (/iPad|Macintosh/.test(ua) && navigator.maxTouchPoints > 1) return 'iPad (browser)';
  if (/iPhone/.test(ua)) return 'iPhone (browser)';
  if (/Android/.test(ua)) return 'Android (browser)';
  return 'Web browser';
}

function applyConfig(c) {
  const wasLocked = role().locked;
  config = c;
  if (c.name) localStorage.rthName = c.name;
  video.muted = c.audioMode === 'MUTED'; // iOS ignores video.volume; the iPad's buttons set the level.
  if (role().locked !== wasLocked) { unlocked = false; }
  applyRaw();
}

// Folder limits: a video this screen isn't allowed to show is treated as nothing playing.
const allows = (folder) => !(config.folders && config.folders.length) || config.folders.some((f) => !f || folder === f || folder.startsWith(f + '/'));
function applyRaw() {
  if (!rawState) return;
  blocked = !!rawState.media && !allows(rawState.media.folder || '');
  setState(blocked ? { ...rawState, media: null, playing: false } : rawState);
}

// HQ's full-screen moments: a quick message, a rest stop, or quiet time.
function showNotice(n) {
  notice = n;
  clearTimeout(noticeTimer);
  const el = $('#notice');
  el.className = n.kind === 'NONE' ? 'hidden' : `notice-${n.kind.toLowerCase()}`;
  if (n.kind === 'MESSAGE') {
    el.innerHTML = `<div class="n-card"><div class="n-emoji">${esc(n.emoji || '')}</div><div class="n-text">${esc(n.text)}</div><div class="n-hint">Message from HQ · tap to close</div></div>`;
    noticeTimer = setTimeout(() => { if (notice === n) showNotice({ kind: 'NONE' }); }, 10000);
  } else if (n.kind === 'REST_STOP') {
    el.innerHTML = `<div class="n-emoji big">${esc(n.emoji || '🚻')}</div><div class="n-title">${esc(n.text || 'Rest stop!')}</div><div class="n-sub">Stretch your legs! The show will wait right here.</div>`;
  } else if (n.kind === 'QUIET') {
    el.innerHTML = `<div class="n-moon">${esc(n.emoji || '🌙')}</div><div class="n-quiet">${esc(n.text || 'Quiet time')}</div>`;
  } else el.innerHTML = '';
}
$('#notice').addEventListener('click', (e) => { e.stopPropagation(); if (notice.kind === 'MESSAGE') showNotice({ kind: 'NONE' }); });

function setState(s) {
  const old = state;
  state = s;
  if (!old || old.playing !== s.playing || old.anchorServerNs !== s.anchorServerNs || old.anchorPositionMs !== s.anchorPositionMs ||
      (old.media && old.media.id) !== (s.media && s.media.id)) {
    clearTimeout(startTimer); clearTimeout(resyncTimer); resync = null; scheduledAnchor = null; learnAt = null; errEma = null;
    drift.reset(performance.now(), false);
  }
}

// ------------------------------------------------------------------ playback loop
// iOS resync: pause, seek to where playback will be a moment from now, then press play at that moment
// (minus the learned start latency). iOS resumes unpredictably after a plain seek, but play() is steady.
let resync = null, resyncTimer = null;
function beginResync(nowServer) {
  clearTimeout(resyncTimer);
  const at = nowServer + 1600e6;
  resync = { at, armed: false, since: performance.now() };
  video.pause();
  setRate(1);
  video.currentTime = Math.max(0, positionAt(state, at) - (config.audioOffsetMs || 0)) / 1000;
}
function stepResync(nowServer) {
  if (!resync || resync.armed) return;
  if (video.seeking || video.readyState < 2) {
    // iOS may not load while paused (e.g. a far jump): give up after 4 s and just play from there.
    if (performance.now() - resync.since > 4000) {
      dlog('resync stuck loading, playing instead');
      resync = null; playVideo(); drift.reset(performance.now(), true); errEma = null;
    }
    return;
  }
  const until = (resync.at - nowServer) / 1e6;
  if (until - startLatencyMs < 20) { dlog('resync missed its moment, retrying'); beginResync(nowServer); return; }
  resync.armed = true;
  resyncTimer = setTimeout(() => {
    playVideo();
    resync = null;
    drift.reset(performance.now(), true);
    errEma = null;
    learnAt = performance.now() + LEARN_AFTER_MS;
  }, until - startLatencyMs);
}
// Local readiness, used to decide when a scheduled start can be armed.
// iOS Safari often sits at readyState 2 while playing fine, so 2 (have a frame) counts as ready.
const isBuffering = () => !!(state && state.media) && (video.readyState < 2 || video.seeking);
// What HQ hears: only a real stall (should be playing, but the picture hasn't moved for 700 ms).
// iOS reports readyState 2 during normal playback and seeks briefly after each correction;
// neither should make HQ pause the whole car.
let lastTime = -1, lastMoveAt = performance.now();
function isStalled() {
  const t = video.currentTime, n = performance.now();
  if (t !== lastTime) { lastTime = t; lastMoveAt = n; }
  if (!started || !connected || !state || !state.playing || !state.media || video.paused) { lastMoveAt = n; return false; }
  if (clock.ready && clock.toServer(nowNs()) < state.anchorServerNs) { lastMoveAt = n; return false; }
  return n - lastMoveAt > 700;
}
function playVideo() {
  video.play().catch((e) => {
    dlog(`play() rejected: ${e.name}`);
    if (e.name === 'NotAllowedError') { started = false; render(); } // needs a fresh tap
  });
}
function setRate(r) { if (video.playbackRate !== r) { video.playbackRate = r; video.defaultPlaybackRate = 1; } }
function seekTo(ms) { if (!video.seeking) video.currentTime = Math.max(0, ms) / 1000; }

function tick() {
  const s = state;
  if (!s || !s.media) {
    if (loadedPath) { video.pause(); video.removeAttribute('src'); video.load(); loadedPath = null; }
    return;
  }
  if (s.media.path !== loadedPath) {
    loadedPath = s.media.path;
    // Some files (MKV, AVI) play on the Android app but not in Safari: check before loading.
    unsupported = null;
    const path = s.media.path;
    fetch(path, { method: 'HEAD' }).then((r) => {
      const type = (r.headers.get('content-type') || '').split(';')[0];
      if (loadedPath === path && type && type !== 'application/octet-stream' && video.canPlayType(type) === '') {
        unsupported = type; dlog(`can't play ${type}`); video.removeAttribute('src'); video.load(); render();
      }
    }).catch(() => {});
    video.src = s.media.path;
    video.load();
    errEma = null;
    drift.reset(performance.now(), false);
  }
  if (unsupported) return;
  // iOS doesn't fetch anything until play() is called, so prime it (play, then pause once data arrives).
  if (started && video.readyState === 0 && video.paused && !priming && performance.now() - lastPrime > 1500) {
    priming = true; lastPrime = performance.now();
    video.play().then(() => { if (!(state && state.playing && clock.toServer(nowNs()) >= state.anchorServerNs)) video.pause(); })
      .catch(() => {}).finally(() => { priming = false; });
  }
  // Retry a load that never got going (no data for 15 s), or one that failed (HQ restarting), with a 3 s pause.
  if (started && video.readyState === 0 && !video.error) {
    if (!loadStuckSince) loadStuckSince = performance.now();
    else if (performance.now() - loadStuckSince > 15000) { dlog('video load stuck, retrying'); loadStuckSince = 0; video.load(); }
  } else loadStuckSince = 0;
  if (video.error) {
    if (performance.now() - lastErrorRetry > 3000) { lastErrorRetry = performance.now(); dlog(`video error ${video.error.code}, retrying`); loadedPath = null; }
    return;
  }
  if (unsupported) return;
  if (!started || !clock.ready || !connected) { if (!video.paused) video.pause(); return; }
  const now = clock.toServer(nowNs());
  const nowMs = performance.now();
  const expected = positionAt(s, now) - (config.audioOffsetMs || 0);
  const cur = video.currentTime * 1000;

  if (!s.playing) {
    clearTimeout(startTimer);
    if (!video.paused) video.pause();
    setRate(1);
    if (Math.abs(cur - expected) > 40) seekTo(expected);
    syncErr = 0;
    return;
  }
  const until = (s.anchorServerNs - now) / 1e6;
  if (until > 0) {
    if (scheduledAnchor !== s.anchorServerNs) {
      if (!video.paused) video.pause();
      setRate(1);
      const target = s.anchorPositionMs - (config.audioOffsetMs || 0);
      if (Math.abs(cur - target) > 40) seekTo(target);
      if (video.readyState >= 2 && !video.seeking && until < 300 + startLatencyMs) {
        scheduledAnchor = s.anchorServerNs;
        startTimer = setTimeout(() => {
          playVideo();
          drift.reset(performance.now(), true);
          errEma = null;
          learnAt = performance.now() + LEARN_AFTER_MS;
        }, Math.max(0, until - startLatencyMs));
      }
    }
    return;
  }
  if (resync) { stepResync(now); return; }
  if (video.paused) {
    scheduledAnchor = s.anchorServerNs;
    playVideo();
    drift.reset(nowMs, false);
    errEma = null;
  }
  isStalled(); // keep the stall timer fresh
  if (isBuffering()) return;

  const err = cur - expected;
  if (errEma == null) errSamples = [];
  errSamples.push(err);
  if (errSamples.length > 15) errSamples.shift();
  const sorted = [...errSamples].sort((a, b) => a - b);
  errEma = sorted[Math.floor(sorted.length / 2)];
  syncErr = errEma;
  if (errSamples.length < 5) return; // let the median fill before acting
  if (learnAt != null && nowMs >= learnAt) {
    learnAt = null;
    if (Math.abs(errEma) < 400) {
      startLatencyMs = Math.min(1500, Math.max(0, startLatencyMs - 0.6 * errEma));
      dlog(`after start err=${errEma.toFixed(0)} -> startLat=${startLatencyMs.toFixed(0)}`);
      localStorage.rthStartLatency = String(startLatencyMs);
    }
  }
  const a = drift.update(errEma, expected, nowMs);
  if (a && a.speed) { dlog(`rate ${a.speed} err=${errEma.toFixed(0)}`); setRate(a.speed); }
  if (a && a.seek != null) {
    if (IS_IOS && Math.abs(errEma) < 3000) { dlog(`resync err=${errEma.toFixed(0)} startLat=${startLatencyMs.toFixed(0)}`); beginResync(now); }
    else { dlog(`seek err=${errEma.toFixed(0)} lat=${drift.seekLatencyMs.toFixed(0)}`); setRate(1); seekTo(a.seek); }
    errEma = null;
  }
}
setInterval(tick, 50);
setInterval(() => { if (state && state.playing && started) dlog(`sync err=${syncErr.toFixed(0)} off=${(clock.offset / 1e6).toFixed(1)} rtt=${(clock.bestRtt / 1e6).toFixed(1)} skipped=${clock.skipped} rate=${video.playbackRate} rs=${video.readyState} buffered=${video.buffered.length ? (video.buffered.end(video.buffered.length - 1) - video.currentTime).toFixed(1) : 0}s`); }, 2000);

// Keep the screen on while connected (Safari 16.4+).
let wakeLock = null;
async function keepAwake() {
  try { if ('wakeLock' in navigator && !wakeLock && document.visibilityState === 'visible') { wakeLock = await navigator.wakeLock.request('screen'); wakeLock.onrelease = () => { wakeLock = null; }; } } catch (e) {}
}
document.addEventListener('visibilitychange', keepAwake);

// ------------------------------------------------------------------ UI
let controlsTimer = null, controlsVisible = false, unlocked = false, relockTimer = null;

function render() {
  if (typeof renderGame === 'function') renderGame();
  const hasMedia = !!(state && state.media) && connected && !unsupported;
  $('#waiting').classList.toggle('hidden', !started || hasMedia);
  $('#tap-to-start').classList.toggle('hidden', started);
  if (!connected) { $('#waiting-title').textContent = 'Looking for HQ…'; $('#waiting-sub').textContent = 'Join the car Wi-Fi. This page finds HQ by itself.'; }
  else if (unsupported && state && state.media) {
    const kind = { 'video/x-matroska': 'an MKV', 'video/x-msvideo': 'an AVI', 'video/webm': 'a WebM' }[unsupported] || 'a';
    $('#waiting-title').textContent = "This one won't play here";
    $('#waiting-sub').textContent = `"${state.media.title}" is ${kind} file, which this browser can't play. The Android tablets can. It'll come back for the next MP4 video.`;
  }
  else if (blocked) { $('#waiting-title').textContent = 'Something else is on'; $('#waiting-sub').textContent = `This one isn't for ${config.name}. Back soon!`; }
  else if (state && state.channel) { $('#waiting-title').textContent = 'Ready!'; $('#waiting-sub').textContent = `Pick a show of your own! This screen is ${config.name}.`; }
  else { $('#waiting-title').textContent = 'Ready!'; $('#waiting-sub').textContent = `Waiting for HQ to pick a show. This screen is ${config.name}.`; }

  const r = role();
  const locked = r.locked && !unlocked;
  $('#lock').classList.toggle('hidden', !started || !locked);
  const showControls = started && !locked && hasMedia && controlsVisible;
  $('#controls').classList.toggle('hidden', !showControls);
  $('#stats').classList.toggle('hidden', !config.showSyncStats);
  if (!r.browse) $('#browse').classList.add('hidden');
  if (!showControls) return;

  const eff = r.locked ? ROLES.PASSENGER : r;
  $('#title').textContent = (state.channel ? '⭐ ' : '') + state.media.title;
  $('#trip-btn').classList.toggle('hidden', !(trip.active && r.eta));
  $('#games-btn').classList.toggle('hidden', !r.startGames);
  $('#bookmark-btn').classList.toggle('hidden', !eff.browse);
  $('#browse-btn').classList.toggle('hidden', !eff.browse);
  // Five buttons in a row (play/pause + four at 70%): fit the height and the width (phones held upright).
  const gap = innerWidth < 600 ? 10 : 20;
  const fitWidth = (innerWidth - 32 - gap * 4) / (1 + 4 * 0.7);
  const big = Math.max(48, Math.min(140, innerHeight * 0.3, fitWidth)), small = Math.round(big * 0.7);
  $('#buttons').style.gap = gap + 'px';
  const btn = (icon, cls, size, label, action) => `<button class="kid ${cls}" style="width:${size}px;height:${size}px" aria-label="${label}" data-act="${action}">${svg(icon)}</button>`;
  let html = '';
  if (eff.seek) html += btn('prev', 'teal', small, 'Previous', 'PREVIOUS') + btn('back10', 'purple', small, 'Back 10 seconds', 'BACK10');
  if (eff.playPause) html += btn(state.playing ? 'pause' : 'play', 'yellow', big, state.playing ? 'Pause' : 'Play', state.playing ? 'PAUSE' : 'PLAY');
  if (eff.seek) html += btn('fwd10', 'purple', small, 'Forward 10 seconds', 'FWD10') + btn('next', 'teal', small, 'Next', 'NEXT');
  $('#buttons').innerHTML = html;
  $('#seek-row').classList.toggle('hidden', !eff.seek || !(state.media.durationMs > 0));
}

function showControls() {
  controlsVisible = true;
  clearTimeout(controlsTimer);
  controlsTimer = setTimeout(() => { controlsVisible = false; if (role().locked) unlocked = false; render(); }, 5000);
  render();
}

document.addEventListener('click', (e) => {
  if (!started) return;
  const act = e.target.closest('[data-act]');
  if (act) {
    const a = act.dataset.act;
    const pos = Math.round(video.currentTime * 1000);
    if (a === 'BACK10') send({ t: 'command', action: 'SEEK', positionMs: Math.max(0, pos - 10000) });
    else if (a === 'FWD10') send({ t: 'command', action: 'SEEK', positionMs: pos + 10000 });
    else send({ t: 'command', action: a });
    showControls();
    return;
  }
  if (e.target.closest('#browse, #lock, .top-right, #seek-row, #trip, #game')) return;
  if (controlsVisible) { controlsVisible = false; render(); } else showControls();
});

$('#start-btn').addEventListener('click', (e) => {
  e.stopPropagation();
  // A user tap lets this page play sound from now on.
  video.muted = config.audioMode === 'MUTED';
  if (!video.src && state && state.media) { loadedPath = state.media.path; video.src = state.media.path; }
  video.play().then(() => { if (!(state && state.playing)) video.pause(); }).catch((err) => dlog(`unlock play() failed: ${err.name}`));
  scheduledAnchor = null;
  started = true;
  keepAwake();
  if (document.documentElement.webkitRequestFullscreen && !navigator.standalone) {
    try { document.documentElement.webkitRequestFullscreen(); } catch (err) {}
  }
  render();
});

// Seek bar (Navigator).
const seek = $('#seek');
let dragging = false;
seek.addEventListener('input', () => { dragging = true; showControls(); $('#pos').textContent = fmt(seek.value / 1000 * state.media.durationMs); });
seek.addEventListener('change', () => { dragging = false; send({ t: 'command', action: 'SEEK', positionMs: Math.round(seek.value / 1000 * state.media.durationMs) }); });
setInterval(() => {
  if (!state || !state.media || dragging) return;
  const d = state.media.durationMs || 1;
  seek.value = Math.round(video.currentTime * 1000 / d * 1000);
  $('#pos').textContent = fmt(video.currentTime * 1000);
  $('#dur').textContent = fmt(d);
}, 250);

$('#trip-btn').innerHTML = svg('flag');
$('#games-btn').innerHTML = svg('games');
$('#games-btn-wait').innerHTML = svg('games') + '<span>Games</span>';
$('#games-btn').addEventListener('click', (e) => { e.stopPropagation(); controlsVisible = false; openGamePicker(); render(); });
$('#games-btn-wait').addEventListener('click', (e) => { e.stopPropagation(); openGamePicker(); });
$('#flag').innerHTML = svg('flag');
$('#car').innerHTML = svg('car');
$('#trip-btn').addEventListener('click', (e) => { e.stopPropagation(); controlsVisible = false; render(); showTrip(); });
$('#trip').addEventListener('click', (e) => { e.stopPropagation(); hideTrip(); });

function tripDistance(m, miles) {
  const v = miles ? m / 1609.344 : m / 1000;
  if (v < 0.2) return 'almost there';
  return (v < 10 ? v.toFixed(1) : Math.round(v)) + (miles ? ' miles' : ' km');
}
function tripDuration(sec) {
  const m = Math.ceil(sec / 60);
  if (m <= 1) return 'about a minute';
  if (m < 60) return `about ${m} minutes`;
  const h = Math.floor(m / 60), r = Math.floor((m % 60) / 5) * 5;
  const hs = h === 1 ? '1 hour' : `${h} hours`;
  return r === 0 ? `about ${hs}` : `about ${hs} ${r} min`;
}
const cap = (t) => t.charAt(0).toUpperCase() + t.slice(1);
function showTrip() {
  const t = trip;
  const secs = Math.max(0, t.remainingSeconds - Math.floor((performance.now() - tripAt) / 1000));
  const almost = t.remainingMeters < 400 || secs < 120;
  const arrive = new Date(Date.now() + secs * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  $('#trip-big').textContent = t.waitingForGps ? 'HQ is finding where we are…' : almost ? 'Almost there!' : `Not yet! ${cap(tripDuration(secs))}`;
  $('#trip-sub').textContent = t.waitingForGps ? '' : `${cap(tripDistance(t.remainingMeters, t.useMiles))} to ${t.destination}` + (almost ? '' : ` · arriving around ${arrive}`);
  $('#road').classList.toggle('hidden', !!t.waitingForGps);
  const car = $('#car');
  car.style.left = '0px';
  $('#trip').classList.remove('hidden');
  requestAnimationFrame(() => requestAnimationFrame(() => {
    const w = $('#road').clientWidth - 56 - 22;
    car.style.left = `${Math.max(0, w * Math.min(1, Math.max(0, t.progress)))}px`;
  }));
  clearTimeout(tripTimer);
  tripTimer = setTimeout(hideTrip, 10000);
}
function hideTrip() { clearTimeout(tripTimer); $('#trip').classList.add('hidden'); }

$('#bookmark-btn').innerHTML = svg('bookmark');
$('#browse-btn').innerHTML = svg('list');
$('#browse-close').innerHTML = svg('close');
$('#lock-btn').innerHTML = svg('lock');
$('#bookmark-btn').addEventListener('click', (e) => { e.stopPropagation(); send({ t: 'command', action: 'BOOKMARK_ADD' }); showControls(); });
$('#browse-btn').addEventListener('click', (e) => { e.stopPropagation(); $('#browse').classList.remove('hidden'); renderBrowse(); });
$('#browse-close').addEventListener('click', (e) => { e.stopPropagation(); $('#browse').classList.add('hidden'); });

// Car Seat lock: hold the faint lock 2 s, then slide to unlock.
let holdTimer = null, sliderTimer = null;
const lockBtn = $('#lock-btn');
const startHold = (e) => { e.preventDefault(); holdTimer = setTimeout(() => {
  $('#slider-wrap').classList.remove('hidden'); $('#unlock-slider').value = 0;
  clearTimeout(sliderTimer); sliderTimer = setTimeout(() => $('#slider-wrap').classList.add('hidden'), 8000);
}, 2000); };
const endHold = () => clearTimeout(holdTimer);
lockBtn.addEventListener('touchstart', startHold, { passive: false });
lockBtn.addEventListener('mousedown', startHold);
['touchend', 'touchcancel', 'mouseup', 'mouseleave'].forEach((ev) => lockBtn.addEventListener(ev, endHold));
$('#unlock-slider').addEventListener('change', (e) => {
  if (e.target.value >= 90) { unlocked = true; $('#slider-wrap').classList.add('hidden'); showControls(); }
  else e.target.value = 0;
});
// Swallow touches on the lock screen (no zooming, no scrolling).
$('#lock').addEventListener('touchmove', (e) => { if (!e.target.closest('#slider-wrap')) e.preventDefault(); }, { passive: false });

// ------------------------------------------------------------------ browse panel (Navigator)
let browseTab = 0, folderPath = '';
document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', (e) => { e.stopPropagation(); browseTab = Number(t.dataset.tab); renderBrowse(); }));

function listFolder(items, path) {
  const prefix = path ? path + '/' : '';
  const groups = new Map();
  const here = [];
  for (const m of items) {
    const f = m.folder || '';
    if (f === path) here.push(m);
    else if (f.startsWith(prefix) && f.length > prefix.length) {
      const name = f.slice(prefix.length).split('/')[0];
      const g = groups.get(name) || { name, path: prefix + name, count: 0 };
      g.count++; groups.set(name, g);
    }
  }
  const coll = new Intl.Collator(undefined, { numeric: true, sensitivity: 'base' });
  return { folders: [...groups.values()].sort((a, b) => coll.compare(a.name, b.name)), videos: here.sort((a, b) => coll.compare(a.title, b.title)) };
}

// Same rules as Folders.search on Android: every word, any case, accents ignored.
const fold = (s) => s.toLowerCase().normalize('NFD').replace(/\p{Mn}+/gu, '').replace(/[^\p{L}\p{N}]/gu, ' ');
function searchLibrary(items, q) {
  const words = fold(q).split(' ').filter(Boolean);
  if (!words.length) return [];
  const coll = new Intl.Collator(undefined, { numeric: true, sensitivity: 'base' });
  return items.filter((m) => { const hay = fold(m.title + ' ' + (m.folder || '')); return words.every((w) => hay.includes(w)); })
    .sort((a, b) => coll.compare(a.title, b.title));
}
$('#search').addEventListener('input', () => renderBrowse());
$('#search').addEventListener('click', (e) => e.stopPropagation());

function renderBrowse() {
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', Number(t.dataset.tab) === browseTab));
  $('#search-wrap').classList.toggle('hidden', browseTab !== 1 || !catalog.library.length);
  const body = $('#browse-body');
  const byId = new Map(catalog.library.map((m) => [m.id, m]));
  const thumb = (id, extra = '') => `<div class="thumb ${extra}" style="background-image:url('/thumb/${encodeURIComponent(id)}')">`;
  if (browseTab === 0) {
    if (!catalog.playlist.length) { body.innerHTML = '<div class="empty">Nothing in Up next yet. Add some from All videos!</div>'; return; }
    const own = !!(state && state.channel);
    body.innerHTML = catalog.playlist.map((id, i) => {
      const m = byId.get(id);
      if (!m) return ''; // not allowed on this screen
      const cur = i === catalog.currentIndex;
      if (own) return `<div class="row ${cur ? 'current' : ''}" data-play-index="${i}">${thumb(id)}</div>
        <div class="tile-text"><div class="t1">${esc(m.title)}</div><div class="t2">${cur ? 'Playing now' : fmt(m.durationMs)}</div></div></div>`;
      return `<div class="row ${cur ? 'current' : ''}" data-play-index="${i}">${thumb(id)}</div>
        <div class="tile-text"><div class="t1">${esc(m.title)}</div><div class="t2">${cur ? 'Playing now' : fmt(m.durationMs)}</div></div>
        <div class="actions">
          <button class="round teal" data-move="${i}:${i - 1}" ${i === 0 ? 'disabled' : ''} aria-label="Move up">${svg('up')}</button>
          <button class="round teal" data-move="${i}:${i + 1}" ${i === catalog.playlist.length - 1 ? 'disabled' : ''} aria-label="Move down">${svg('down')}</button>
          <button class="round red" data-remove="${i}" ${cur ? 'disabled' : ''} aria-label="Remove">${svg('del')}</button>
        </div></div>`;
    }).join('');
  } else if (browseTab === 1) {
    if (!catalog.library.length) { body.innerHTML = '<div class="empty">No videos on HQ yet.</div>'; return; }
    const q = $('#search').value.trim();
    const { folders, videos } = q ? { folders: [], videos: searchLibrary(catalog.library, q) } : listFolder(catalog.library, folderPath);
    let html = '';
    if (q && !videos.length) html += `<div class="empty">Nothing matches "${esc(q)}".</div>`;
    if (folderPath && !q) {
      html += `<div class="crumb"><button class="round white" data-up aria-label="Back">${svg('back')}</button>
        <div class="name">${esc(folderPath.split('/').pop())}</div>
        <button class="pill" data-queue-folder="${esc(folderPath)}">${svg('add')} Add all to Up next</button></div>`;
    }
    html += '<div class="grid">';
    html += folders.map((f) => `<div class="tile" data-open="${esc(f.path)}"><div class="thumb folder-thumb">${svg('folder')}</div>
      <div class="tile-text" style="margin-top:8px"><div class="t1">${esc(f.name)}</div><div class="t2">${f.count} video${f.count === 1 ? '' : 's'}</div></div></div>`).join('');
    html += videos.map((m) => `<div class="tile" data-select="${esc(m.id)}">${thumb(m.id)}<div class="play">${svg('play')}</div></div>
      <div class="tile-row"><div class="tile-text"><div class="t1">${esc(m.title)}</div><div class="t2">${q && m.folder ? esc(m.folder.replace(/\//g, ' › ')) + ' · ' : ''}${fmt(m.durationMs)}</div></div>
      <button class="round teal" data-queue="${esc(m.id)}" aria-label="Add to Up next">${svg('add')}</button></div></div>`).join('');
    body.innerHTML = html + '</div>';
  } else {
    if (!catalog.bookmarks.length) { body.innerHTML = '<div class="empty">No bookmarks yet. Tap the bookmark button while watching to save a spot.</div>'; return; }
    body.innerHTML = catalog.bookmarks.map((b) => `<div class="row" data-goto="${esc(b.id)}">
      <div class="tile-text"><div class="t1">${esc(b.label)}</div><div class="t2">${esc(b.mediaTitle)} · ${fmt(b.positionMs)}</div></div>
      <button class="round red" data-del-bookmark="${esc(b.id)}" aria-label="Delete">${svg('del')}</button></div>`).join('');
  }
}

$('#browse-body').addEventListener('click', (e) => {
  e.stopPropagation();
  const el = (sel) => e.target.closest(sel);
  let x;
  if ((x = el('[data-move]'))) { const [a, b] = x.dataset.move.split(':').map(Number); send({ t: 'command', action: 'QUEUE_MOVE', index: a, toIndex: b }); }
  else if ((x = el('[data-remove]'))) send({ t: 'command', action: 'QUEUE_REMOVE', index: Number(x.dataset.remove) });
  else if ((x = el('[data-play-index]'))) send({ t: 'command', action: 'PLAY_INDEX', index: Number(x.dataset.playIndex) });
  else if ((x = el('[data-queue-folder]'))) send({ t: 'command', action: 'QUEUE_ADD_FOLDER', folder: x.dataset.queueFolder });
  else if ((x = el('[data-up]'))) { folderPath = folderPath.includes('/') ? folderPath.slice(0, folderPath.lastIndexOf('/')) : ''; renderBrowse(); }
  else if ((x = el('[data-open]'))) { folderPath = x.dataset.open; renderBrowse(); }
  else if ((x = el('[data-queue]'))) send({ t: 'command', action: 'QUEUE_ADD', mediaId: x.dataset.queue });
  else if ((x = el('[data-select]'))) { send({ t: 'command', action: 'SELECT', mediaId: x.dataset.select }); $('#browse').classList.add('hidden'); }
  else if ((x = el('[data-del-bookmark]'))) send({ t: 'command', action: 'BOOKMARK_DELETE', bookmarkId: x.dataset.delBookmark });
  else if ((x = el('[data-goto]'))) { send({ t: 'command', action: 'BOOKMARK_GOTO', bookmarkId: x.dataset.goto }); $('#browse').classList.add('hidden'); }
});

// Sync stats overlay.
setInterval(() => {
  if (!config.showSyncStats) return;
  const rtt = isFinite(clock.bestRtt) ? (clock.bestRtt / 1e6).toFixed(1) : '–';
  $('#stats').textContent = `err ${syncErr >= 0 ? '+' : ''}${syncErr.toFixed(0)} ms  speed ${video.playbackRate.toFixed(4)}  rtt ${rtt} ms\n` +
    `seek-lat ${drift.seekLatencyMs.toFixed(0)}  start-lat ${startLatencyMs.toFixed(0)}  ${isBuffering() ? 'BUFFERING' : ''}`;
}, 200);

video.addEventListener('ended', () => {});
render();
connect();
