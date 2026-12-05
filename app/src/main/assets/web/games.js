// SPDX-License-Identifier: GPL-3.0-or-later
// Road Trip Hero games for the browser player. HQ runs the games (core/GameEngine.kt); this just shows and taps.
// Shares app.js's globals: send, deviceId, config, connected, started, clock, nowNs, esc, $.
'use strict';

const GAMES = {
  BINGO: { title: 'Car Bingo', emoji: '🚗', color: 'var(--teal)', blurb: 'Spot things out the window. Get a line to win!', min: 1, max: 8 },
  MEMORY: { title: 'Memory Match', emoji: '🃏', color: 'var(--purple)', blurb: 'Take turns flipping cards to find pairs.', min: 1, max: 6 },
  DOTS: { title: 'Dots & Boxes', emoji: '✏️', color: 'var(--yellow)', blurb: 'Draw lines. Close a box to score and go again!', min: 2, max: 4 },
  TRIVIA: { title: 'Buzzer Trivia', emoji: '❓', color: 'var(--red)', blurb: 'Answer fast! First right answer gets a bonus.', min: 1, max: 8 },
};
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

function renderGame() {
  const mode = gameMode();
  gameEl.classList.toggle('hidden', !mode);
  document.body.classList.toggle('in-game', mode === 'game' || mode === 'picker');
  $('#games-btn-wait').classList.toggle('hidden', !(connected && canStart()));
  clearInterval(triviaTimer);
  if (!mode) { gameEl.innerHTML = ''; return; }
  if (mode === 'picker') return renderPicker();
  if (mode === 'join') return renderJoin();
  const g = GAMES[game.kind];
  const runner = canStart() || game.hostId === deviceId;
  let head = `<div class="g-head"><div class="g-title">${g.emoji} ${esc(g.title)}</div><div class="g-scores">`;
  if (game.phase !== 'LOBBY') for (const p of game.players) {
    head += `<span class="g-score${game.turn === p.id ? ' turn' : ''}${p.away ? ' away' : ''}" style="background:${pColor(p)}">${esc(p.name)} ${p.score}</span>`;
  }
  head += '</div>';
  if (runner && game.phase !== 'LOBBY') head += pill('End', '#fff', 'END');
  head += '</div>';
  let body = '';
  if (game.phase === 'LOBBY') body = lobbyHtml(runner);
  else if (game.phase === 'FINISHED') body = finishedHtml(runner);
  else body = { BINGO: bingoHtml, MEMORY: memoryHtml, DOTS: dotsHtml, TRIVIA: triviaHtml }[game.kind]();
  gameEl.innerHTML = `<div class="g-screen">${head}<div class="g-body">${body}</div></div>`;
  if (game.phase === 'PLAYING' && game.kind === 'TRIVIA') { updateTriviaBar(); triviaTimer = setInterval(updateTriviaBar, 200); }
}

function renderPicker() {
  let html = `<div class="g-screen"><div class="g-head"><div class="g-title">Let's play!</div><div class="g-scores"></div>${pill('Close', '#fff', 'CLOSE_PICKER')}</div><div class="g-picker">`;
  for (const [k, g] of Object.entries(GAMES)) {
    html += `<button class="g-card" style="background:${g.color}" data-game="OPEN:${k}"><div class="g-emoji">${g.emoji}</div><div class="g-name">${esc(g.title)}</div><div class="g-blurb">${esc(g.blurb)}</div>${g.min > 1 ? `<div class="g-blurb dim">${g.min}–${g.max} players</div>` : ''}</button>`;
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
  let html = `<div class="g-center"><div class="g-text">${esc(g.blurb)}</div><div class="g-text dim">Who's playing?</div><div class="g-row">`;
  if (!game.players.length) html += '<div class="g-text">Nobody yet</div>';
  for (const p of game.players) html += `<span class="g-chip" style="background:${pColor(p)}">${esc(p.name)}</span>`;
  html += '</div><div class="g-row">';
  if (!joined) html += pill('Join', 'var(--yellow)', 'JOIN', true);
  else if (!runner) html += pill('Leave', '#fff', 'LEAVE');
  if (runner) {
    const enough = game.players.length >= g.min;
    html += pill(enough ? 'Start!' : `Need ${g.min} players`, 'var(--teal)', 'START', true, !enough) + pill('Cancel', '#fff', 'END');
  } else html += '<div class="g-text">Waiting for the game to start…</div>';
  return html + '</div></div>';
}

function finishedHtml(runner) {
  const winners = game.players.filter((p) => game.winners.includes(p.id));
  const text = winners.length === 1 ? `${winners[0].name} wins!` : winners.length > 1 ? `It's a tie! ${winners.map((p) => p.name).join(' & ')}` : 'Game over!';
  const color = winners.length === 1 ? pColor(winners[0]) : '#fff';
  return `<div class="g-center"><div class="g-emoji huge">🎉</div><div class="g-win" style="color:${color}">${esc(text)}</div><div class="g-row">` +
    (runner ? pill('Play again', 'var(--yellow)', 'PLAY_AGAIN', true) + pill('Done', '#fff', 'END', true) : pill('Close', '#fff', 'CLOSE_FINISH', true)) + '</div></div>';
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
    case 'MOVE': if (game.kind === 'TRIVIA') myPick = Number(x); act('MOVE', Number(x)); break;
    case 'LINE': act('MOVE', Number(y), x === 'h'); break;
    default: act(a);
  }
  renderGame();
});

function openGamePicker() { picking = true; renderGame(); }
