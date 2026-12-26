// The bar at the bottom of the window. It holds what goes on whatever the view: the take you play, once it's off the page, or, instead, the one being
// recorded, on red. Each stays until it's stopped, and opens where it's from. The phone has the same ones (android/…/ui/Red.kt and MiniPlayer.kt).
"use strict";

/** Has one of the bars come up, or go down: it's as it was meanwhile. The page leaves it room. */
function raise(bar, up) {
  bar.classList.toggle("up", up);
  bar.inert = !up;
  document.body.classList.toggle("barred", Boolean(document.querySelector(".foot.up")));
}

// What's played

// What's played goes on while you go anywhere else in the window: once it's off the page, it's in a bar at the bottom, until that's closed. One is played at a
// time. Each tells its title, what's `under` it, and if it's `shown` on the page and `playing`; where it is (`at`) of its `length`; and can `toggle`, `pause`,
// go `to` a moment, `open` its page, and be let go of (`drop`).
let aloud = null;  // the last one played, for as long as it's on the page or in the bar
let aside = false;  // whether it's in the bar: it stays there, playing or not, until it's closed, or something else is played

function sounds(one) {
  const before = aloud;
  aloud = one;
  if (before && before !== one) { before.pause(); before.drop(); }
  settle();
}

/** Puts what's played in the bar or takes it out, now that the page, or whether it's playing, isn't what it was. */
function settle() {
  aside = Boolean(aloud && !aloud.shown());
  raise($("mini"), aside);
  for (const row of library.querySelectorAll(".take")) row.classList.toggle("playing", Boolean(aloud?.playing()) && aloud.song === opened?.title && aloud.file === row.dataset.file);
  if (aside) showMini();
}

function letGo() {
  const one = aloud;
  aloud = null;
  aside = false;
  one?.drop();
}

/** Stops what's played, wherever it is. */
function silence() {
  aloud?.pause();
  letGo();
  settle();
}

function showMini() {
  if (!aside) return;
  const mini = $("mini"), open = $("mini-open");
  mini.classList.toggle("playing", aloud.playing());
  mini.querySelector(".play").setAttribute("aria-label", aloud.playing() ? "Pause" : "Play");
  open.firstElementChild.textContent = aloud.title;
  open.lastElementChild.textContent = aloud.under;
  miniAt.show(aloud.at(), aloud.length());
}
const miniAt = position("Position", (seconds) => { aloud.to(seconds); showMini(); });
setInterval(showMini, 250);
{
  const [press, open] = $("mini").children, close = closeButton(silence);
  press.onclick = () => aloud.toggle();
  open.onclick = openAloud;
  close.setAttribute("aria-label", "Stop playing");
  $("mini").append(miniAt.bar, close);
}

const LOADING = 400;  // milliseconds its page may take to come

/** Opens the page of what's played, as the bar goes: its play button and its position go to their places there. */
function openAloud() {
  if (!document.startViewTransition || still.matches) return aloud.open();
  const mini = $("mini"), root = document.documentElement;
  const named = (box, on) => { for (const part of ["play", "bar"]) { const one = box?.querySelector(`.${part}`); if (one) one.style.viewTransitionName = on ? `played-${part}` : ""; } };
  let there = null;
  named(mini, true);
  const moving = document.startViewTransition(async () => {
    root.classList.add("arriving");  // the page is drawn as it will be: nothing in it slides meanwhile
    aloud.open();
    for (const since = performance.now(); aloud && !aloud.shown() && performance.now() - since < LOADING;) await new Promise((then) => { setTimeout(then, 15); });
    there = aloud?.shown() ? aloud.player?.bar.closest(".listen") : null;
    named(mini, false);
    named(there, true);
  });
  moving.ready.catch(() => {});  // it's there at once, then
  moving.finished.finally(() => { root.classList.remove("arriving"); named(mini, false); named(there, false); });
}

const GONE = "Couldn't play that take. It may have been moved or deleted.";

/** What plays a recording, and shows where it is in it. `box` holds its play button, and shows whether it's playing. `from`: its title, what's `under` it, and
 * what opens it, for the bar at the bottom. If it's being played already, that goes on. */
function playback(path, box, name, seconds, from) {
  const same = aloud?.player && (aloud.path === path || from.id && from.id === aloud.id && aloud.playing()) ? aloud : null;
  for (const old of [...$("players").children]) if (!old.bar.isConnected && old !== aloud?.player) old.remove();
  const player = same?.player || make("audio"), press = box.querySelector(".play");
  const length = () => (Number.isFinite(player.duration) ? player.duration : seconds || 0);  // some files don't say
  const go = (to) => { player.currentTime = to; moved(); }, { bar, show } = position(`Position in ${name}`, go);
  const moved = () => show(player.currentTime, length());
  const playing = () => {
    box.classList.toggle("playing", !player.paused);
    press.setAttribute("aria-label", `${player.paused ? "Play" : "Pause"} ${name}`);
  };
  player.onloadedmetadata = player.ontimeupdate = moved;
  const one = { ...from, path: same?.path || path, player,
    shown: () => Boolean(bar.offsetParent && !bar.closest("[inert]")), playing: () => !player.paused, at: () => player.currentTime, length,
    toggle: () => { if (player.paused) hear(player); else player.pause(); }, pause: () => player.pause(), to: go,
    drop() {} };
  player.onplay = () => { playing(); sounds(one); };
  player.onpause = () => { playing(); settle(); };
  player.bar = bar;
  moved();
  if (same) {
    aloud = one;
  } else {
    player.preload = "metadata";
    player.src = window.__TAURI__.core.convertFileSrc(path);
    $("players").append(player);  // not in what's drawn, which it would stop with
  }
  playing();
  return { player, bar, path: one.path };
}

// Space plays and pauses the recording last played, on the page or in the bar, or that of the take open, and ← and → go back and on in it. What's typed in,
// the graph's arrows and a button reached with the keyboard keep them for themselves.
document.addEventListener("keydown", (event) => {
  const step = { ArrowLeft: -SKIP, ArrowRight: SKIP }[event.key], on = event.target;
  if (!step && event.key !== " " || event.defaultPrevented || event.metaKey || event.ctrlKey || event.altKey) return;
  if (view === "replay" && !aside) return;  // it has its own (shared/replay.js)
  const shown = aloud && (aside || aloud.shown()) ? aloud : null;
  if (on.closest("input, textarea, select, .menu, dialog") && !(shown && on.closest(".bar")?.contains(on))) return;
  if (step) {
    if (!shown) return;
    shown.to(Math.min(shown.length(), Math.max(0, shown.at() + step)));
    showMini();
  } else {
    if (on.closest("button, a") && !on.closest(".take.open > button:last-child")) return;
    const press = view === "library" && !panel.inert && panel.querySelector(".play");
    if (!shown && !press) return;
    if (!event.repeat) { if (shown) shown.toggle(); else press.click(); }
  }
  event.preventDefault();
});

/** A play button, not yet of anything. */
function playButton(pressed) {
  const play = button("", pressed);
  play.className = "play";
  return play;
}

/** Plays a take, unless it would be heard on the one being recorded. */
const hear = (player) => (taking ? refuse(BUSY) : player.play().catch(() => { if (player.error) refuse(GONE); }));

// What's recorded

let taking = null;  // the take being recorded, if there's one: "alone", from the Record view, or "along" to the song sung (views.js)

function began(kind) {
  taking = kind;
  silence();  // it would be heard on the take
  showLevel(0);
  $("note").hidden = true;
  if (kind === "alone") show("record"); else showTaking();
  $("red-stop").focus({ preventScroll: true });
}

let ending = 0;
/** It's stopped. It stays there until there's something to say about it, to turn into that at once: what it leaves, if that takes long. */
function stopped() {
  $("red-stop").disabled = true;
  ending = setTimeout(ended, 1500);
}

function ended() {
  clearTimeout(ending);
  $("red-stop").disabled = false;
  $("red").classList.remove("starting");
  taking = null;
  showTaking();
}

/** The red bar, on any page. In the Record view it's grown to all of it: it's one thing, that gets larger and smaller. There, the view turns red as it starts,
 * and back as it stops; anywhere else, the bar comes up and goes down. */
function showTaking() {
  const red = $("red"), open = taking === "alone" && view === "record";
  $("record").disabled = !ready || Boolean(taking);
  if (taking && !red.classList.contains("up")) {  // it starts as large as it will be
    red.style.transition = "none";
    red.classList.toggle("open", open);
    red.classList.toggle("starting", open);  // the view turns red, and its Record button becomes Stop
    if (open) raise(red, true);
    red.getBoundingClientRect();
    red.style.transition = "";
  }
  raise(red, Boolean(taking));
  if (!taking) return;  // it goes as large as it was
  red.classList.toggle("open", open);
  $("red-open").inert = open;
  $("red-shrink").inert = !open;
  $("red-mic").textContent = taking === "alone" ? microphone().used : "";
}

async function stopTaking() {
  if (taking === "alone") return send("stop");
  await singing.finish();
  if (view !== "sing") singing.stop();  // it isn't there to go back to
}

const shrink = () => show("library");
$("red-stop").onclick = stopTaking;
$("red-open").onclick = () => show(taking === "along" ? "sing" : "record");
$("red-shrink").onclick = shrink;
$("red").addEventListener("keydown", (event) => { if (event.key === "Escape" && $("red").classList.contains("open")) shrink(); });

// How long it is, and how loud it has been, for bars that stay where they are, the latest on the right: their heights flow from one to the next. The phone does the
// same (Loudness, in Recorder.kt).
const EACH_SECOND = 20, EACH_BAR = 2, LAG = 1.5, LOUDEST = 1000;  // levels: in a second, in a bar, behind the latest one, and kept
const LOUD = { levels: [], until: 0, count: 0, shown: 0 };  // its latest levels, the second they go to, how many there have been, and how many of these are shown
let loudAt = -9;  // when it last clipped, in seconds
function showLevel(seconds, db) {
  $("red-clock").textContent = clock(seconds);
  if (db === undefined) {  // it's another take
    Object.assign(LOUD, { levels: [], until: 0, count: 0, shown: 0 });
    loudAt = -9;
    flowing ||= requestAnimationFrame(flow);
  } else {
    const due = Math.floor(seconds * EACH_SECOND);
    if (seconds > LOUD.until + 1) LOUD.count = due - 1;  // it went on unseen
    for (LOUD.until = seconds; LOUD.count < due; LOUD.count++) LOUD.levels.push(Math.max(0, Math.min(1, (db + 55) / 50)));  // they don't come quite as often as that
    LOUD.levels.splice(0, LOUD.levels.length - LOUDEST);
    if (db > -1 && taking === "alone") loudAt = seconds;
  }
  $("red").classList.toggle("loud", seconds - loudAt < 2);
}

let flowing = 0, flowed = 0;
/** At every frame, for as long as there's a take: on evenly, a little behind what's heard, a bit faster or slower as that gets ahead or late. */
function flow(now) {
  const { count, shown } = LOUD, behind = count - shown, moment = (now - flowed) / 1000;
  flowed = now;
  LOUD.shown = behind > 6 || behind < 0 ? Math.max(0, count - LAG) : Math.max(shown, Math.min(count, shown + moment * (EACH_SECOND + 3 * (behind - LAG))));
  drawWave($("red-wave"));
  flowing = taking ? requestAnimationFrame(flow) : 0;
}

/** How high the bar that's `back` from the last is, from 0 to 1: what's around its moment, the closest counting the most, so that a sound goes from bar to bar
 * without a jump. */
function barHeight(back) {
  const { levels, count, shown } = LOUD, at = shown - 1 - back * EACH_BAR, first = count - levels.length;
  let sum = 0;
  for (let one = Math.ceil(at - EACH_BAR); one <= at + EACH_BAR; one++) if (one >= 0) sum += (levels[Math.min(one, count - 1) - first] || 0) * (1 - Math.abs(one - at) / EACH_BAR);
  return Math.min(1, sum / EACH_BAR) ** 1.5;  // so that what's loud stands out
}

function drawWave(canvas) {
  const wide = canvas.clientWidth, high = canvas.clientHeight, pen = canvas.getContext("2d"), bars = Math.floor((wide + 3) / 6);
  const [width, height] = [wide, high].map((size) => Math.round(size * devicePixelRatio));
  if (canvas.width !== width || canvas.height !== height) Object.assign(canvas, { width, height });
  pen.setTransform(devicePixelRatio, 0, 0, devicePixelRatio, 0, 0);
  pen.clearRect(0, 0, wide, high);
  pen.fillStyle = getComputedStyle(canvas).color;
  for (let back = 0; back < bars; back++) {
    const tall = 3 + (high - 3) * barHeight(back);
    pen.globalAlpha = .2 + .8 * Math.max(0, Math.min(1, LOUD.shown / EACH_BAR - back));  // what was before the take is faint
    pen.beginPath();
    pen.roundRect((bars - 1 - back) * 6, (high - tall) / 2, 3, tall, 1.5);
    pen.fill();
  }
}
