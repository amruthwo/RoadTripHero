// SPDX-License-Identifier: GPL-3.0-or-later
// Road Trip Hero games for the browser player. HQ runs the games (core/GameEngine.kt); this just shows and taps.
// Shares app.js's globals: send, deviceId, config, connected, started, clock, nowNs, esc, $.
'use strict';

const GAMES = {
  BINGO: { title: 'Car Bingo', emoji: '🚗', color: 'var(--teal)', blurb: 'Spot things out the window. Get a line to win!', min: 1, max: 8 },
  MEMORY: { title: 'Memory Match', emoji: '🃏', color: 'var(--purple)', blurb: 'Take turns flipping cards to find pairs.', min: 1, max: 6 },
  DOTS: { title: 'Dots & Boxes', emoji: '✏️', color: 'var(--yellow)', blurb: 'Draw lines. Close a box to score and go again!', min: 2, max: 4 },
  TRIVIA: { title: 'Buzzer Trivia', emoji: '❓', color: 'var(--red)', blurb: 'Answer fast! First right answer gets a bonus.', min: 1, max: 8 },
  PLATES: { title: 'License Plate Hunt', emoji: '🗺️', color: '#2ECC71', blurb: 'Spot plates from other places. Tap one first to claim it!', min: 1, max: 8 },
  TAP_RACE: { title: 'Tap Race', emoji: '⚡', color: '#FF9F1C', blurb: 'Tap as fast as you can for 10 seconds!', min: 1, max: 8 },
  COLORING: { title: 'Co-op Coloring', emoji: '🎨', color: '#FF5DA2', blurb: 'Color a picture together, all at once.', min: 1, max: 8 },
};
const FINISHABLE = ['PLATES', 'COLORING'];
// Must match core/GameContent.kt.
const PLATES = ['Alabama', 'Alaska', 'Arizona', 'Arkansas', 'California', 'Colorado', 'Connecticut', 'Delaware', 'Florida', 'Georgia',
  'Hawaii', 'Idaho', 'Illinois', 'Indiana', 'Iowa', 'Kansas', 'Kentucky', 'Louisiana', 'Maine', 'Maryland',
  'Massachusetts', 'Michigan', 'Minnesota', 'Mississippi', 'Missouri', 'Montana', 'Nebraska', 'Nevada', 'New Hampshire', 'New Jersey',
  'New Mexico', 'New York', 'North Carolina', 'North Dakota', 'Ohio', 'Oklahoma', 'Oregon', 'Pennsylvania', 'Rhode Island', 'South Carolina',
  'South Dakota', 'Tennessee', 'Texas', 'Utah', 'Vermont', 'Virginia', 'Washington', 'West Virginia', 'Wisconsin', 'Wyoming',
  'Washington, D.C.',
  'Alberta', 'British Columbia', 'Manitoba', 'New Brunswick', 'Newfoundland & Labrador', 'Nova Scotia', 'Ontario',
  'Prince Edward Island', 'Quebec', 'Saskatchewan', 'Northwest Territories', 'Nunavut', 'Yukon'];
const FIRST_CANADIAN_PLATE = 51;
const PAINT = ['#FF4733', '#FF9F1C', '#FDBE00', '#2ECC71', '#23BCC2', '#3A86FF', '#7923E7', '#FF5DA2', '#8B5A2B', '#1B1B1F'];
const TEMPLATES = [['⬜', 'Blank page'], ['🚗', 'Car'], ['🏠', 'House'], ['🚀', 'Rocket'], ['🐟', 'Fish']];
// Outlines, 24 × 16 (same art as core/GameContent.kt).
const TEMPLATE_ART = [
  null,
  ['........................', '........................', '........................', '.......##########.......',
    '......#....#.....#......', '.....#.....#......#.....', '....#......#.......#....', '.###################....',
    '#...................##..', '#.....................#.', '#.....................#.', '#...####........####..#.',
    '.####..##########..###..', '....#..#........#..#....', '.....##..........##.....', '........................'],
  ['...........##...........', '..........#..#..........', '.........#....#.........', '........#......#........',
    '.......#........#.......', '......#..........#......', '.....#............#.....', '....################....',
    '.....#............#.....', '.....#.###....###.#.....', '.....#.#.#....#.#.#.....', '.....#.###....###.#.....',
    '.....#.....##.....#.....', '.....#.....##.....#.....', '.....##############.....', '........................'],
  ['...........##...........', '..........#..#..........', '.........#....#.........', '.........#....#.........',
    '.........#.##.#.........', '.........#.##.#.........', '.........#....#.........', '.........#....#.........',
    '........##....##........', '.......#.#....#.#.......', '......#..#....#..#......', '......####....####......',
    '.........######.........', '..........#..#..........', '.........#....#.........', '........................'],
  ['........................', '........................', '........................', '..........#####.........',
    '........##.....##.......', '......##.........#....#.', '.....#.............#.##.', '....#...##..........#.#.',
    '....#...##..........#.#.', '.....#.............#.##.', '......##.........#....#.', '........##.....##.......',
    '..........#####.........', '........................', '........................', '........................'],
];
const PLAYER_COLORS = ['#23BCC2', '#FDBE00', '#7923E7', '#FF4733', '#2ECC71', '#FF9F1C', '#FF5DA2', '#3A86FF'];
const CHOICE_COLORS = ['#23BCC2', '#FDBE00', '#B57BFF', '#FF9F1C'];
// Must match core/GameContent.kt (same order).
const BINGO_SPOTS = [
  ['🐄', 'Cow'], ['🐴', 'Horse'], ['🐑', 'Sheep'], ['🐕', 'Dog'], ['🐦', 'Bird'],
  ['🚒', 'Fire truck'], ['🚓', 'Police car'], ['🚑', 'Ambulance'], ['🚌', 'Bus'], ['🚚', 'Truck'],
  ['🚜', 'Tractor'], ['🏍', 'Motorcycle'], ['🚲', 'Bike'], ['🚂', 'Train'], ['✈', 'Airplane'],
  ['🚁', 'Helicopter'], ['⛽', 'Gas station'], ['🌉', 'Bridge'], ['⛪', 'Church'], ['🏠', 'House'],
  ['🌲', 'Pine tree'], ['🌻', 'Flowers'], ['⛰', 'Mountain'], ['🌊', 'River or lake'], ['🚦', 'Traffic light'],
  ['🛑', 'Stop sign'], ['🚧', 'Road work'], ['🍔', 'Burger place'], ['🏫', 'School'], ['🏥', 'Hospital'],
  ['🚗', 'Red car'], ['🚙', 'Blue car'], ['🚕', 'Yellow car'], ['🚐', 'Van'], ['⛵', 'Boat'],
  ['☁', 'Funny cloud'], ['🌈', 'Rainbow'], ['🏪', 'Store'], ['🌳', 'Big tree'], ['🚛', 'Big rig'],
];
const MEMORY_FACES = ['🐶', '🐱', '🐭', '🐰', '🦊', '🐻', '🐼', '🐨', '🐯', '🦁', '🐮', '🐷', '🐸', '🐵', '🐔', '🐧',
  '🐢', '🐙', '🐳', '🐝', '🦋', '🐞', '🍎', '🍌', '🍉', '🍓', '🍕', '🍩', '⚽', '🚀', '🌟', '🌈'];

let game = { kind: null, phase: 'LOBBY', players: [] };
let picking = false, declinedLobby = '', closedFinish = '', myPick = null, triviaTimer = null;
let raceTimer = null, myTaps = 0, sentTaps = 0, raceKey = 0, paintColor = 0, pending = new Map(), paintBatch = [], paintTimer = null;

const gameEl = $('#game');
const pColor = (p) => (p ? PLAYER_COLORS[p.color % PLAYER_COLORS.length] : '#888');
const playerById = (id) => game.players.find((p) => p.id === id);
const act = (action, index = -1, horizontal = false) => send({ t: 'gameAction', action, kind: game.kind, index, horizontal });
const pill = (text, color, data, big = false, disabled = false) =>
  `<button class="pill${big ? ' big' : ''}" style="background:${color}" data-game="${data}"${disabled ? ' disabled' : ''}>${esc(text)}</button>`;

function onGame(m) {
  const prevQ = game.trivia ? game.trivia.number : 0;
  game = m;
  if (!m.kind) declinedLobby = '';
  if (!m.trivia || m.trivia.number !== prevQ) myPick = null;
  if (m.race && m.race.startNs !== raceKey) { raceKey = m.race.startNs; myTaps = 0; sentTaps = 0; }
  if (m.canvas) for (const [k, v] of pending) if (m.canvas.cells[k] === v) pending.delete(k);
  // Live boards (taps, paint) redraw in place so touches aren't interrupted.
  if (m.phase === 'PLAYING' && (m.kind === 'TAP_RACE' || m.kind === 'COLORING') && gameEl.querySelector(`[data-live="${m.kind}"]`)) {
    if (m.kind === 'TAP_RACE') drawLanes(); else drawCanvas();
    renderScores();
    lastRenderKey = `${gameMode()}:${game.epoch}:${picking}:${declinedLobby}:${closedFinish}:${connected}:${config.role}`;
    return;
  }
  renderGame();
}

function canStart() { return !!role().startGames; }
function canPlay() { return !!role().playGames; }
function inGame() { return !!game.kind && game.players.some((p) => p.id === deviceId); }

/** What the game layer shows right now: 'picker', 'game', 'join' or null. */
function gameMode() {
  if (!started || !connected) return null;
  if (picking && canStart()) return 'picker';
  if (inGame() && closedFinish !== `fin:${game.epoch}`) return 'game';
  const lobbyKey = `${game.hostId}:${game.kind}`;
  if (game.kind && game.phase === 'LOBBY' && !inGame() && canPlay() && declinedLobby !== lobbyKey) return 'join';
  return null;
}

let lastRenderKey = '';
function renderGame() {
  const mode = gameMode();
  // app.js calls this on every render; only rebuild when something in the game layer changed.
  const key = `${mode}:${game.epoch}:${picking}:${declinedLobby}:${closedFinish}:${connected}:${config.role}`;
  if (key === lastRenderKey && mode !== 'join') return;
  lastRenderKey = key;
  gameEl.classList.toggle('hidden', !mode);
  document.body.classList.toggle('in-game', mode === 'game' || mode === 'picker');
  $('#games-btn-wait').classList.toggle('hidden', !(connected && canStart()));
  clearInterval(triviaTimer); clearInterval(raceTimer);
  if (!mode) { gameEl.innerHTML = ''; return; }
  if (mode === 'picker') return renderPicker();
  if (mode === 'join') return renderJoin();
  const g = GAMES[game.kind];
  const runner = canStart() || game.hostId === deviceId;
  let head = `<div class="g-head"><div class="g-title">${g.emoji} ${esc(g.title)}</div><div class="g-scores">${scoresHtml()}</div>`;
  if (runner && game.phase === 'PLAYING' && FINISHABLE.includes(game.kind)) head += pill('Finish', 'var(--yellow)', 'FINISH');
  if (runner && game.phase !== 'LOBBY') head += pill('End', '#fff', 'END');
  head += '</div>';
  let body = '';
  if (game.phase === 'LOBBY') body = lobbyHtml(runner);
  else if (game.phase === 'FINISHED') body = finishedHtml(runner);
  else body = { BINGO: bingoHtml, MEMORY: memoryHtml, DOTS: dotsHtml, TRIVIA: triviaHtml, PLATES: platesHtml, TAP_RACE: raceHtml, COLORING: coloringHtml }[game.kind]();
  gameEl.innerHTML = `<div class="g-screen">${head}<div class="g-body">${body}</div></div>`;
  if (game.phase === 'PLAYING' && game.kind === 'TRIVIA') { updateTriviaBar(); triviaTimer = setInterval(updateTriviaBar, 200); }
  if (game.phase === 'PLAYING' && game.kind === 'TAP_RACE') { raceTick(); raceTimer = setInterval(raceTick, 100); drawLanes(); }
  if (game.kind === 'COLORING' && (game.phase === 'PLAYING' || game.phase === 'FINISHED')) setupCanvas();
}

function scoresHtml() {
  if (game.phase === 'LOBBY' || game.kind === 'COLORING') return '';
  return game.players.map((p) => `<span class="g-score${game.turn === p.id ? ' turn' : ''}${p.away ? ' away' : ''}" style="background:${pColor(p)}">${esc(p.name)} ${p.score}</span>`).join('');
}
function renderScores() { const el = gameEl.querySelector('.g-scores'); if (el) el.innerHTML = scoresHtml(); }
const tallyHtml = () => game.tally && game.tally.length
  ? `<div class="g-tally">🏆 Trip champs: ${game.tally.slice(0, 6).map((t) => `${esc(t.name)} ${t.wins}`).join(' · ')}</div>` : '';

function renderPicker() {
  let html = `<div class="g-screen"><div class="g-head"><div class="g-title">Let's play!</div><div class="g-scores"></div>${pill('Close', '#fff', 'CLOSE_PICKER')}</div>${tallyHtml()}<div class="g-picker">`;
  for (const [k, g] of Object.entries(GAMES)) {
    html += `<button class="g-card" style="background:${g.color}" data-game="OPEN:${k}"><div class="g-emoji">${g.emoji}</div><div class="g-name">${esc(g.title)}</div><div class="g-blurb">${esc(g.blurb)}</div><div class="g-blurb dim g-players">${g.min}–${g.max} players</div></button>`;
  }
  gameEl.innerHTML = html + '</div></div>';
}

function renderJoin() {
  const g = GAMES[game.kind];
  gameEl.innerHTML = `<div class="g-dim"><div class="g-join" style="background:linear-gradient(135deg, ${g.color}, var(--purple))">
    <div class="g-emoji big">${g.emoji}</div>
    <div class="g-join-title">${esc(game.hostName || 'Someone')} started ${esc(g.title)}!</div>
    <div class="g-join-sub">Want to play?</div>
    <div class="g-row">${pill('Join!', 'var(--yellow)', 'JOIN', true)}${pill('No thanks', '#fff', 'DECLINE', true)}</div></div></div>`;
}

function lobbyHtml(runner) {
  const g = GAMES[game.kind];
  const joined = inGame();
  let html = `<div class="g-center"><div class="g-text">${esc(g.blurb)}</div>`;
  const choices = game.kind === 'TRIVIA' ? ['🐣 Easy', '🦉 Hard'] : game.kind === 'COLORING' ? TEMPLATES.map(([e, n]) => `${e} ${n}`) : [];
  if (choices.length) html += `<div class="g-row">${choices.map((c, i) => `<button class="g-opt${game.option === i ? ' on' : ''}" data-game="OPTION:${i}"${runner ? '' : ' disabled'}>${esc(c)}</button>`).join('')}</div>`;
  html += `<div class="g-text dim">Who's playing?</div><div class="g-row">`;
  if (!game.players.length) html += '<div class="g-text">Nobody yet</div>';
  for (const p of game.players) html += `<span class="g-chip" style="background:${pColor(p)}">${esc(p.name)}</span>`;
  html += '</div><div class="g-row">';
  if (!joined) html += pill('Join', 'var(--yellow)', 'JOIN', true);
  else if (!runner) html += pill('Leave', '#fff', 'LEAVE', true);
  if (runner) {
    const enough = game.players.length >= g.min;
    html += pill(enough ? 'Start!' : `Need ${g.min} players`, 'var(--teal)', 'START', true, !enough) + pill('Cancel', '#fff', 'END', true);
  } else html += '<div class="g-text">Waiting for the game to start…</div>';
  return html + '</div></div>';
}

function finishedHtml(runner) {
  const winners = game.players.filter((p) => game.winners.includes(p.id));
  if (game.kind === 'COLORING') {
    return `<div class="g-center g-fill"><div class="g-canvas-wrap"><canvas id="g-canvas" data-live="FIN"></canvas></div><div class="g-win">What a masterpiece!</div><div class="g-row">` +
      (runner ? pill('Play again', 'var(--yellow)', 'PLAY_AGAIN', true) + pill('Done', '#fff', 'END', true) : pill('Close', '#fff', 'CLOSE_FINISH', true)) + `</div>${tallyHtml()}</div>`;
  }
  const text = winners.length === 1 ? `${winners[0].name} wins!` : winners.length > 1 ? `It's a tie! ${winners.map((p) => p.name).join(' & ')}` : 'Game over!';
  const color = winners.length === 1 ? pColor(winners[0]) : '#fff';
  return `<div class="g-center"><div class="g-emoji huge">🎉</div><div class="g-win" style="color:${color}">${esc(text)}</div><div class="g-row">` +
    (runner ? pill('Play again', 'var(--yellow)', 'PLAY_AGAIN', true) + pill('Done', '#fff', 'END', true) : pill('Close', '#fff', 'CLOSE_FINISH', true)) + `</div>${tallyHtml()}</div>`;
}

function turnHtml() {
  const p = playerById(game.turn);
  return `<div class="g-turn" style="color:${pColor(p)}">${game.turn === deviceId ? 'Your turn!' : `${esc(p ? p.name : '…')}'s turn`}</div>`;
}

function bingoHtml() {
  const card = game.bingo.find((c) => c.playerId === deviceId);
  if (!card) return '';
  const color = pColor(playerById(deviceId));
  let html = '<div class="g-bingo">';
  card.items.forEach((item, i) => {
    const [emoji, label] = BINGO_SPOTS[item] || ['?', '?'];
    const marked = card.marked[i];
    html += `<button class="g-spot${marked ? ' marked' : ''}" style="${marked ? `background:${color}` : ''}" data-game="MOVE:${i}"><span class="e">${emoji}</span><span class="l">${esc(label)}</span></button>`;
  });
  return html + '</div>';
}

function memoryHtml() {
  const b = game.memory;
  const myTurn = game.turn === deviceId;
  let html = turnHtml() + `<div class="g-memory" style="grid-template-columns:repeat(${b.cols}, 1fr);--rows:${b.shown.length / b.cols};--cols:${b.cols}">`;
  b.shown.forEach((face, i) => {
    const owner = b.matchedBy[i] ? playerById(b.matchedBy[i]) : null;
    const bg = owner ? pColor(owner) + '88' : face != null ? '#fff' : 'var(--purple)';
    html += `<button class="g-mcard${face != null ? ' up' : ''}" style="background:${bg}" data-game="MOVE:${i}"${!myTurn || face != null ? ' disabled' : ''}>${face != null ? MEMORY_FACES[face] : '?'}</button>`;
  });
  return html + '</div>';
}

function dotsHtml() {
  const b = game.dots;
  const myTurn = game.turn === deviceId;
  const S = 100, P = 30, W = b.cols * S + 2 * P, H = b.rows * S + 2 * P;
  let svgs = `<svg class="g-dots" viewBox="0 0 ${W} ${H}">`;
  b.boxes.forEach((o, k) => {
    if (!o) return;
    const r = Math.floor(k / b.cols), c = k % b.cols;
    svgs += `<rect x="${P + c * S}" y="${P + r * S}" width="${S}" height="${S}" fill="${pColor(playerById(o))}" opacity=".55"/>`;
  });
  const line = (x1, y1, x2, y2, owner, data) => {
    let s = owner
      ? `<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="${pColor(playerById(owner))}" stroke-width="12" stroke-linecap="round"/>`
      : `<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="rgba(255,255,255,.14)" stroke-width="6" stroke-linecap="round"/>`;
    if (!owner && myTurn) s += `<line class="hit" x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}" stroke="transparent" stroke-width="44" data-game="${data}"/>`;
    return s;
  };
  for (let r = 0; r <= b.rows; r++) for (let c = 0; c < b.cols; c++) {
    const k = r * b.cols + c;
    svgs += line(P + c * S, P + r * S, P + (c + 1) * S, P + r * S, b.hLines[k], `LINE:h:${k}`);
  }
  for (let r = 0; r < b.rows; r++) for (let c = 0; c <= b.cols; c++) {
    const k = r * (b.cols + 1) + c;
    svgs += line(P + c * S, P + r * S, P + c * S, P + (r + 1) * S, b.vLines[k], `LINE:v:${k}`);
  }
  for (let r = 0; r <= b.rows; r++) for (let c = 0; c <= b.cols; c++) svgs += `<circle cx="${P + c * S}" cy="${P + r * S}" r="10" fill="#fff"/>`;
  return turnHtml() + svgs + '</svg>';
}

function triviaHtml() {
  const t = game.trivia;
  const answered = t.answered.includes(deviceId);
  let html = `<div class="g-q-num">Question ${t.number} of ${t.total}</div><div class="g-q">${esc(t.question)}</div>`;
  if (!t.revealing) html += '<div class="g-bar"><div id="g-bar-fill"></div></div>';
  else {
    const f = playerById(t.fastest);
    html += `<div class="g-fast" style="color:${f ? pColor(f) : '#fff'}">${f ? `⚡ ${esc(f.name)} was fastest!` : 'Nobody got that one!'}</div>`;
  }
  html += '<div class="g-choices">';
  t.choices.forEach((choice, i) => {
    const mine = t.revealing ? t.picks[deviceId] === i : myPick === i;
    let bg = CHOICE_COLORS[i], op = 1;
    if (t.revealing) { bg = i === t.correct ? '#2ECC71' : mine ? '#FF4733' : 'rgba(255,255,255,.1)'; }
    else if (answered && !mine) op = 0.3;
    let dots = '';
    if (t.revealing) for (const [id, pick] of Object.entries(t.picks)) if (pick === i) dots += `<span class="g-dot" style="background:${pColor(playerById(id))}"></span>`;
    html += `<button class="g-choice" style="background:${bg};opacity:${op}" data-game="MOVE:${i}"${t.revealing || answered ? ' disabled' : ''}>${esc(choice)}${dots ? `<div>${dots}</div>` : ''}</button>`;
  });
  html += '</div>';
  if (answered && !t.revealing) html += '<div class="g-text">Locked in! Waiting for the others…</div>';
  return html;
}

function updateTriviaBar() {
  const fill = $('#g-bar-fill');
  if (!fill || !game.trivia || !clock.ready) return;
  const left = Math.min(1, Math.max(0, (game.trivia.deadlineNs - clock.toServer(nowNs())) / 20e9));
  fill.style.width = `${left * 100}%`;
  fill.style.background = left < 0.25 ? 'var(--red)' : 'var(--yellow)';
}

gameEl.addEventListener('click', (e) => {
  e.stopPropagation();
  const el = e.target.closest('[data-game]');
  if (!el || el.disabled) return;
  const [a, x, y] = el.dataset.game.split(':');
  switch (a) {
    case 'OPEN': picking = false; send({ t: 'gameAction', action: 'OPEN', kind: x }); break;
    case 'CLOSE_PICKER': picking = false; break;
    case 'DECLINE': declinedLobby = `${game.hostId}:${game.kind}`; break;
    case 'CLOSE_FINISH': closedFinish = `fin:${game.epoch}`; break;
    case 'MOVE': if (game.kind === 'TRIVIA') { myPick = Number(x); lastRenderKey = ''; } act('MOVE', Number(x)); break;
    case 'LINE': act('MOVE', Number(y), x === 'h'); break;
    case 'OPTION': act('OPTION', Number(x)); break;
    case 'PLATE': act('MOVE', Number(x)); break;
    case 'PAINT': paintColor = Number(x); gameEl.querySelectorAll('.g-paint').forEach((b) => b.classList.toggle('on', Number(b.dataset.game.split(':')[1]) === paintColor)); return;
    default: act(a);
  }
  renderGame();
});

function openGamePicker() { picking = true; renderGame(); }

// ------------------------------------------------------------------ License Plate Hunt
function platesHtml() {
  const b = game.plates;
  const can = inGame();
  const spotted = b.claimedBy.filter((x) => x).length;
  let html = `<div class="g-text dim">${spotted} of ${b.claimedBy.length} spotted · tap one when you see it!</div><div class="g-plates">`;
  PLATES.forEach((name, i) => {
    const owner = b.claimedBy[i] ? playerById(b.claimedBy[i]) : null;
    const canada = i >= FIRST_CANADIAN_PLATE;
    const ok = can && (!owner || owner.id === deviceId);
    html += `<button class="g-plate${owner ? ' claimed' : ''}${canada ? ' ca' : ''}" style="${owner ? `background:${pColor(owner)}` : ''}" data-game="PLATE:${i}"${ok ? '' : ' disabled'}>
      <span class="p1">${esc(name)}</span><span class="p2">${owner ? esc(owner.name) : canada ? '🍁 Canada' : ''}</span></button>`;
  });
  return html + '</div>';
}

// ------------------------------------------------------------------ Tap Race
const serverNow = () => (clock.ready ? clock.toServer(nowNs()) : null);
function raceHtml() {
  const playing = inGame();
  const me = playerById(deviceId);
  return `<div class="g-race" data-live="TAP_RACE"><div class="g-race-msg" id="race-msg"></div><div class="g-lanes" id="lanes"></div>` +
    (playing ? `<button class="g-tap" id="tap-btn" style="background:${pColor(me)}"><span id="tap-count">${myTaps}</span><span class="g-tap-l" id="tap-label">Get ready…</span></button>` : '') + '</div>';
}
function raceTick() {
  const r = game.race;
  const msg = $('#race-msg');
  if (!r || !msg) return;
  const now = serverNow();
  if (now == null) return;
  const going = now >= r.startNs && now <= r.endNs;
  const secs = (r.startNs - now) / 1e9;
  msg.textContent = now < r.startNs ? (secs > 0.6 ? `${Math.max(1, Math.ceil(secs - 0.5))}…` : 'GO!') : going ? `TAP! ${Math.floor((r.endNs - now) / 1e9) + 1}` : "Time's up!";
  const btn = $('#tap-btn');
  if (btn) { btn.classList.toggle('going', going); $('#tap-label').textContent = going ? 'TAP!' : now < r.startNs ? 'Get ready…' : 'Done!'; }
  if (myTaps > sentTaps) { sentTaps = myTaps; act('MOVE', myTaps); }
}
function drawLanes() {
  const el = $('#lanes');
  const r = game.race;
  if (!el || !r) return;
  const tapsOf = (p) => (p.id === deviceId ? Math.max(myTaps, r.taps[p.id] || 0) : r.taps[p.id] || 0);
  const best = Math.max(40, ...game.players.map(tapsOf));
  el.innerHTML = game.players.map((p) => {
    const t = tapsOf(p);
    return `<div class="g-lane"><span class="g-lane-name">${esc(p.name)} · ${t}</span><span class="g-car" style="left:calc((100% - 40px) * ${t / best});background:${pColor(p)}">🚗</span></div>`;
  }).join('');
}
gameEl.addEventListener('pointerdown', (e) => {
  if (!e.target.closest('#tap-btn') || !game.race) return;
  e.preventDefault();
  const now = serverNow();
  if (now != null && now >= game.race.startNs && now <= game.race.endNs) {
    myTaps++;
    $('#tap-count').textContent = myTaps;
    drawLanes();
  }
});

// ------------------------------------------------------------------ Co-op Coloring
function coloringHtml() {
  const playing = inGame();
  let html = '<div class="g-coloring" data-live="COLORING"><div class="g-canvas-wrap"><canvas id="g-canvas"></canvas></div>';
  if (playing) {
    html += '<div class="g-row g-palette">' + PAINT.map((c, i) => `<button class="g-paint${paintColor === i ? ' on' : ''}" style="background:${c}" data-game="PAINT:${i}"></button>`).join('') +
      `<button class="g-paint eraser${paintColor === -1 ? ' on' : ''}" data-game="PAINT:-1">🧽</button></div>`;
  }
  return html + '</div>';
}
function setupCanvas() {
  const cv = $('#g-canvas');
  if (!cv || !game.canvas) return;
  const wrap = cv.parentElement;
  const c = game.canvas;
  const fit = () => {
    const w = Math.min(wrap.clientWidth, document.documentElement.clientWidth - 32), h = wrap.clientHeight;
    const cell = Math.max(4, Math.floor(Math.min(w / c.cols, h / c.rows)));
    cv.style.width = `${cell * c.cols}px`; cv.style.height = `${cell * c.rows}px`;
    const dpr = window.devicePixelRatio || 1;
    cv.width = cell * c.cols * dpr; cv.height = cell * c.rows * dpr;
    drawCanvas();
  };
  requestAnimationFrame(fit);
  if (game.phase !== 'PLAYING' || !inGame()) return;
  let down = false;
  const paintAt = (e) => {
    const r = cv.getBoundingClientRect();
    const col = Math.floor((e.clientX - r.left) / r.width * c.cols), row = Math.floor((e.clientY - r.top) / r.height * c.rows);
    if (col < 0 || row < 0 || col >= c.cols || row >= c.rows) return;
    const k = row * c.cols + col;
    const cur = pending.has(k) ? pending.get(k) : game.canvas.cells[k];
    if (cur === paintColor) return;
    pending.set(k, paintColor);
    if (paintBatch.length && paintBatch[0] !== paintColor) flushPaint();
    if (!paintBatch.length) paintBatch.push(paintColor);
    paintBatch.push(k);
    drawCanvas();
  };
  cv.addEventListener('pointerdown', (e) => { e.preventDefault(); down = true; cv.setPointerCapture(e.pointerId); paintAt(e); });
  cv.addEventListener('pointermove', (e) => { if (down) paintAt(e); });
  const up = () => { down = false; flushPaint(); };
  cv.addEventListener('pointerup', up); cv.addEventListener('pointercancel', up);
  clearInterval(paintTimer); paintTimer = setInterval(flushPaint, 80);
}
function flushPaint() {
  if (paintBatch.length > 1) send({ t: 'gameAction', action: 'MOVE', kind: 'COLORING', index: -1, horizontal: false, values: paintBatch });
  paintBatch = [];
}
function drawCanvas() {
  const cv = $('#g-canvas');
  const c = game.canvas;
  if (!cv || !c) return;
  const g = cv.getContext('2d');
  const cw = cv.width / c.cols, ch = cv.height / c.rows;
  const art = TEMPLATE_ART[c.template];
  g.fillStyle = '#fff'; g.fillRect(0, 0, cv.width, cv.height);
  for (let k = 0; k < c.cells.length; k++) {
    const v = pending.has(k) ? pending.get(k) : c.cells[k];
    const row = Math.floor(k / c.cols), col = k % c.cols;
    if (v >= 0) g.fillStyle = PAINT[v % PAINT.length];
    else if (art && art[row][col] === '#') g.fillStyle = '#CFCFD6';
    else continue;
    g.fillRect(col * cw, row * ch, Math.ceil(cw), Math.ceil(ch));
  }
  g.strokeStyle = 'rgba(0,0,0,.08)'; g.lineWidth = 1;
  g.beginPath();
  for (let col = 1; col < c.cols; col++) { g.moveTo(col * cw, 0); g.lineTo(col * cw, cv.height); }
  for (let row = 1; row < c.rows; row++) { g.moveTo(0, row * ch); g.lineTo(cv.width, row * ch); }
  g.stroke();
}
