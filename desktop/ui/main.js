// The window: shows what Zong's Python side says (src/zong/desktop.py lists it all), and tells it what to do.
"use strict";

const { invoke } = window.__TAURI__.core;
const { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id);

let ready = false;
let settingUp = false;  // you said to install everything: the models are downloaded without asking again
let kinds = [];  // of files that hold recordings
let filed = 0;  // how many of the takes shown are
let session = [], front = null, fronted = "";  // the takes since it was opened; the id of the one shown, and what of it is
let doing = "";  // what's going on
let recorded = false;  // whether a take was, that Python hasn't listed yet

const send = (what, more = {}) => invoke("send", { asked: { do: what, ...more } }).catch(say);

function say(text) { $("status").textContent = String(text); }

const FROM = "translateX(60px)";  // where messages come in from, and leave to (style.css)

/** A message comes in, even in the place of another, or leaves. */
function message(box, on) {
  if (on) {
    for (const set of ["--out", "--going", "--pace"]) box.style.removeProperty(set);
    if (!still.matches) box.animate([{ transform: FROM, opacity: 0 }, { transform: "none", opacity: 1 }], { duration: 280, easing: "cubic-bezier(.2, .9, .3, 1)" });
  }
  box.classList.toggle("shown", on);
}

const AWAY = 80;  // how far a message is swiped, in pixels, before it goes

/** Lets a message be swiped away to the right, with two fingers on the trackpad or by dragging it: it follows, then goes on from there as fast as it was
 * going, and `away` says it's gone. Let go of before that, it comes back. */
function swiped(box, away) {
  let off = 0, speed = 0, at = 0, from = null, dragged = false, over = false, later = 0;  // `over`: it's gone, and the trackpad hasn't stopped yet
  const move = (to, now) => {
    const next = Math.max(0, to), since = now - at;
    speed = off && since < 100 ? speed * .5 + (next - off) / Math.max(since, 4) * .5 : 0;  // pixels a millisecond, evened out
    [off, at] = [next, now];
    Object.assign(box.style, { transition: "none", transform: `translateX(${off}px)`, opacity: 1 - Math.min(.7, off / 300) });
  };
  const leave = () => {
    const goes = off > AWAY;
    if (goes) {
      const left = Math.max(120, box.offsetWidth + 24 - off);
      box.style.setProperty("--out", `${off + left}px`);
      box.style.setProperty("--going", `${Math.min(420, Math.max(140, 2 * left / Math.max(speed, .01)))}ms`);  // `--pace` starts twice as fast as it is on average
      box.style.setProperty("--pace", "cubic-bezier(.33, .66, .66, 1)");
    }
    box.offsetWidth;  // it sets off from where it is
    Object.assign(box.style, { transition: "", transform: "", opacity: "" });
    off = speed = 0;
    if (goes) away();
    return goes;
  };
  box.addEventListener("wheel", (event) => {
    if (!over && !off && Math.abs(event.deltaX) <= Math.abs(event.deltaY)) return;
    event.preventDefault();
    clearTimeout(later);
    if (!over) {
      move(off + (event.webkitDirectionInvertedFromDevice === false ? event.deltaX : -event.deltaX), event.timeStamp);  // the way the fingers go
      over = off > AWAY && leave();
    }
    later = setTimeout(() => { if (off) leave(); over = false; }, 150);
  }, { passive: false });
  box.addEventListener("pointerdown", ({ button, clientX }) => { if (!button) from = clientX; dragged = false; });
  box.addEventListener("pointermove", ({ pointerId, clientX, timeStamp }) => {
    if (from === null || !dragged && Math.abs(clientX - from) < 5) return;
    if (!dragged) box.setPointerCapture(pointerId);
    dragged = true;
    move(clientX - from, timeStamp);
  });
  for (const end of ["pointerup", "pointercancel"]) box.addEventListener(end, () => { from = null; if (dragged) leave(); setTimeout(() => { dragged = false; }); });
  box.addEventListener("click", (event) => { if (dragged) event.stopImmediatePropagation(); }, true);  // it was dragged, not clicked
}

/** Says, at the bottom right, that something was done, or what went on. It leaves when it's clicked or swiped away, or once there was time to read it. */
let toasting = 0;
function toast(text, wrong = false) {
  clearTimeout(toasting);
  message($("toast"), Boolean(text));
  if (!text) return;  // it leaves with its words
  $("toast").textContent = text;
  $("toast").classList.toggle("wrong", wrong);
  toasting = setTimeout(toast, Math.min(8000, 2500 + 50 * text.length));
}
/** The same for what couldn't be done. */
const refuse = (why) => toast(why, true);
swiped($("toast"), () => toast());
$("toast").onclick = () => toast();

/** Asks for files of these kinds (extensions), or for a folder: their paths, none if it's cancelled. */
const pick = (title, extensions = [], several = false) =>
  invoke("pick", { title, extensions, several }).catch((why) => { refuse(String(why)); return []; });

/** Whether a song's title has what's typed in it, whatever the case and accents. */
const plain = (text) => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();
const named = (title, typed) => plain(title).includes(plain(typed.trim()));

function finder(typed, found) {
  const find = make("input");
  Object.assign(find, { type: "search", placeholder: "Find a song", value: typed });
  find.setAttribute("aria-label", "Find a song");
  find.oninput = () => found(find.value);
  return find;
}

let suggest = null;  // what's told of the songs found, for the field typed in last
const PAUSE = 250;  // how long after the last letter they're looked for, in ms

/** A field for a song's name, with the songs it may be under it as it's typed: those there are of that name, by LRCLIB. With `yours`, your own
 * come first. `pick` is given the one picked, {title, artist}. */
function suggesting(input, pick, yours = false) {
  const box = make("div", undefined, "suggesting"), list = make("div", undefined, "list");
  let at = -1, waiting = 0, found = [];
  const id = `names-${Math.random().toString(36).slice(2)}`;
  Object.assign(list, { id, hidden: true });
  list.setAttribute("role", "listbox");
  list.setAttribute("aria-label", "Songs");
  Object.assign(input, { autocomplete: "off", spellcheck: false });
  for (const [name, value] of Object.entries({ role: "combobox", "aria-autocomplete": "list", "aria-controls": id, "aria-expanded": false })) input.setAttribute(name, value);
  const close = () => { clearTimeout(waiting); found = []; show(); };
  const choose = (song) => { close(); pick(song); };
  const mark = (to) => {
    at = to;
    [...list.children].forEach((one, i) => one.setAttribute("aria-selected", i === at));
    if (at < 0) input.removeAttribute("aria-activedescendant"); else input.setAttribute("aria-activedescendant", list.children[at].id);
  };
  const show = () => {
    list.replaceChildren(...found.map((song, i) => {
      const one = make("div", song.title);
      one.id = `${id}-${i}`;
      one.setAttribute("role", "option");
      one.append(" ", make("span", song.artist || "yours", "dim"));
      one.onpointerdown = (event) => { event.preventDefault(); choose(song); };  // before the field is left
      return one;
    }));
    list.hidden = !found.length;
    input.setAttribute("aria-expanded", !list.hidden);
    mark(-1);
  };
  const mine = (typed) => (yours ? (songs || []).filter((song) => named(song.title, typed)).slice(0, 3).map(({ title }) => ({ title })) : []);
  input.addEventListener("input", () => {
    clearTimeout(waiting);
    const typed = input.value.trim();
    if (typed.length < 2) return close();
    const kept = found.filter((song) => song.artist && named(`${song.title} ${song.artist}`, typed));  // until there's better
    found = [...mine(typed), ...kept];
    show();
    waiting = setTimeout(() => {
      suggest = (told) => {
        if (told.typed !== input.value.trim() || document.activeElement !== input) return;
        found = [...mine(typed), ...told.songs];
        show();
      };
      send("names", { typed });
    }, PAUSE);
  });
  input.addEventListener("keydown", (event) => {
    if (list.hidden) return;
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
    if (step) mark((at + 1 + step + found.length + 1) % (found.length + 1) - 1);  // past the last, back to what's typed
    else if (event.key === "Enter" && at >= 0) choose(found[at]);
    else if (event.key === "Escape") close();
    else return;
    event.preventDefault();
  });
  input.addEventListener("blur", close);
  box.append(input, list);
  return box;
}

function button(text, pressed) {
  const made = make("button", text);
  made.type = "button";
  made.onclick = pressed;
  return made;
}

// What's picked among a few words is underlined. The line slides there from the one before, its echoes behind it, as the phone's
// does over its icons. It's in the button itself, so it's under it wherever that goes.
const still = matchMedia("(prefers-reduced-motion: reduce)");
const SLIDE = "cubic-bezier(.3, .7, .2, 1)", BEHIND = [460, 340, 240];  // how long each takes, the red one last: it's in front

/** Where the line of these words is, even on its way: for `underline`, once they've changed. */
const underlined = (words) => [...words?.querySelectorAll(".picked-line > i") || []].map((line) => line.getBoundingClientRect());

/** Underlines the one that's picked, from where the line `was`. The words may be others than then, that say the same. */
function underline(words, was = []) {
  const on = words.querySelector("[aria-pressed=true], [aria-current]"), under = make("span", undefined, "picked-line");
  words.querySelector(".picked-line")?.remove();
  if (!on) return;
  under.append(...BEHIND.map(() => make("i")));
  on.append(under);
  if (still.matches || !was.length || !was[0].width) return;
  const { left, width } = under.getBoundingClientRect();
  if (Math.abs(was[2].left - left) < 1 && Math.abs(was[2].width - width) < 1) return;
  [...under.children].forEach((line, i) => line.animate(
    [{ left: `${was[i].left - left}px`, width: `${was[i].width}px` }, { left: "0px", width: `${width}px` }], { duration: BEHIND[i], easing: SLIDE }));
}

/** Words to pick one from: what they're for, what each says, which is picked, and what picking one does. */
function segments(label, options, now, pick, name = "segments") {
  const row = make("div", undefined, name);
  row.setAttribute("role", "group");
  row.setAttribute("aria-label", label);
  for (const [key, text] of Object.entries(options)) {
    const choice = button(text, () => pick(key));
    choice.setAttribute("aria-pressed", key === now);
    row.append(choice);
  }
  underline(row);
  return row;
}

/** The one thing to do. */
function main(text, pressed) {
  const made = button(text, pressed);
  made.className = "main";
  return made;
}

/** Goes back to `text`, from the top left of a page. */
function backTo(text, pressed) {
  const made = button(text, pressed);
  made.classList.add("back");
  return made;
}

/** What deletes or removes something: every one of them is made here. It's red, and it does it at once, as it can be undone (`gone`). What can't be asks in a
 * dialog first (`confirming`). */
function destroys(text, act) {
  const made = button(text, act);
  made.classList.add("destroys");
  return made;
}

/** Asks before something that can't be undone: `why` says what it does. */
function confirming(question, why, text, act) {
  const row = make("div", undefined, "row wrap"), sure = main(text, () => { box.close(); act(); });
  sure.classList.add("grave");
  row.append(sure, button("Cancel", () => box.close()));
  const box = openDialog(question, make("p", why), row);
}

/** Says what was just deleted, for as long as Undo, or ⌘Z, brings it back. Swiped away, it's deleted for good; clicked beside Undo, nothing happens. */
function gone(text) {
  if (text) $("gone").firstElementChild.textContent = text;  // else it leaves with its words
  if (text || !$("gone").inert) message($("gone"), Boolean(text));
  $("gone").inert = !text;
}
const undo = () => { gone(null); send("undo"); };
$("gone").lastElementChild.onclick = undo;
swiped($("gone"), () => { gone(null); send("settle"); });
document.addEventListener("keydown", (event) => {
  if (event.key !== "z" || !event.metaKey || event.shiftKey || $("gone").inert || event.target.closest("input, textarea")) return;
  event.preventDefault();
  undo();
});

/** The line at the top that says there's a new version makes room for itself, and gives it back once it's swiped away. */
function fold(line, direction = "normal") {
  return line.animate([{ height: `${line.offsetHeight}px` }, { height: "0", paddingBlock: "0", opacity: 0 }], { duration: still.matches ? 0 : 260, easing: "ease-in-out", direction }).finished;
}
swiped($("update"), () => { $("update").classList.add("away"); fold($("update")).then(() => { $("update").hidden = true; }); });

/** The position in what's played, to see and to change: `show` where it is and how long that is, and it says where it's `moved` to. */
function position(name, moved) {
  const bar = make("div", undefined, "bar"), at = make("input"), now = make("span", "0:00"), all = make("span", "", "dim");
  Object.assign(at, { type: "range", min: 0, max: 1, step: "any", value: 0 });
  at.setAttribute("aria-label", name);
  at.oninput = () => moved(Number(at.value));
  bar.append(now, at, all);
  const show = (seconds, length) => {
    now.textContent = clock(seconds);
    all.textContent = length ? clock(length) : "";
    at.max = length || 1;
    at.value = seconds;
    at.style.setProperty("--at", at.value / at.max);
  };
  return { bar, show };
}

const SKIP = 5;  // seconds the arrows go back or on

/** A button that opens a list to pick from. `options` gives them: what each says, what picking it does, whether it's the
 * one now (undefined where there's no such thing), and what's added to it. */
function menu(text, options, { label, right, opened } = {}) {
  const box = make("div", undefined, "menu"), list = make("div", undefined, "list");
  const press = button(text, () => (list.hidden ? open() : close()));
  const away = (event) => { if (!box.contains(event.target)) close(); };
  const close = () => { list.hidden = true; press.setAttribute("aria-expanded", false); document.removeEventListener("pointerdown", away); };
  const fill = () => list.replaceChildren(...options().map(([name, act, now, more]) => {
    const one = button(name, () => { close(); press.focus(); act(); });
    one.setAttribute("role", now === undefined ? "menuitem" : "menuitemradio");
    if (now !== undefined) one.setAttribute("aria-checked", now);
    if (more) one.append(" ", make("span", more, "dim"));
    return one;
  }));
  const open = () => {
    fill();
    list.hidden = false;
    box.classList.toggle("up", press.getBoundingClientRect().bottom + list.offsetHeight + 12 > innerHeight);
    press.setAttribute("aria-expanded", true);
    document.addEventListener("pointerdown", away);
    (list.querySelector("[aria-checked=true]") || list.firstChild)?.focus();
    opened?.();
  };
  press.setAttribute("aria-haspopup", "menu");
  press.setAttribute("aria-expanded", false);
  if (label) press.setAttribute("aria-label", `${label}: ${text}`);
  list.setAttribute("role", "menu");
  list.hidden = true;
  box.classList.toggle("right", Boolean(right));
  box.classList.toggle("pick", Boolean(label));
  box.refill = () => { if (!list.hidden) fill(); };
  box.addEventListener("keydown", (event) => {
    if (list.hidden) return;
    const all = [...list.children], step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
    if (step) all[(all.indexOf(document.activeElement) + step + all.length) % all.length].focus();
    else if (event.key === "Escape") { close(); press.focus(); } else return;
    event.preventDefault();
  });
  box.append(press, list);
  return box;
}

/** Something to fill in, over the rest, until it's closed: with Esc, its cross, or a click beside it. */
function openDialog(name, ...parts) {
  const box = make("dialog"), top = make("header", undefined, "row"), close = closeButton(() => box.close());
  top.append(make("h2", name), close);
  box.setAttribute("aria-label", name);
  box.append(top, ...parts);
  box.onclose = () => box.remove();
  box.onpointerdown = ({ target, clientX: x, clientY: y }) => {
    const { left, right, top: over, bottom } = box.getBoundingClientRect();
    if (target === box && (x < left || x > right || y < over || y > bottom)) box.close();
  };
  document.body.append(box);
  box.showModal();
  return box;
}

function closeButton(pressed) {
  const close = button("", pressed);
  close.className = "dismiss";
  close.setAttribute("aria-label", "Close");
  return close;
}

// The microphone takes are recorded with. Singing along and the tuner have their own (views.js).
let mics = { microphones: [], chosen: null, usual: null }, picking = null;
const USUAL = "Default microphone";

/** What's `shown` of the one chosen, and the one that's `used`: another, while that isn't connected. */
function microphone() {
  const { microphones, chosen, usual } = mics;
  const here = !chosen || !microphones.length || microphones.some(({ name }) => name.toLowerCase().includes(chosen.toLowerCase()));
  return { shown: !chosen ? usual || USUAL : here ? chosen : `${chosen} (not connected)`, used: chosen && here ? chosen : usual || USUAL };
}

function showMicrophone() {
  const pickOne = (name) => () => { mics.chosen = name; send("microphone", { name }); showMicrophone(); showListenings(); };
  picking = menu(microphone().shown, () => [[USUAL, pickOne(null), !mics.chosen, mics.usual],
    ...mics.microphones.map(({ name, note }) => [name, pickOne(name), name === mics.chosen, note])],
    { label: "Microphone", opened: () => send("microphones") });
  $("mic").replaceChildren(picking);
}

function question(take) {
  const box = make("div", undefined, "choices"), list = make("div", undefined, "songs");
  const answer = (given) => { send("answer", { take: take.id, answer: given }); goOn(take); };
  take.options.forEach((name, i) => {
    const row = button("", () => answer({ option: i }));
    row.append(make("strong", name));
    list.append(row);
  });
  const form = make("form"), name = make("input"), row = make("div", undefined, "row wrap");
  name.placeholder = take.options.length ? "Another song" : "Song name";
  name.setAttribute("aria-label", name.placeholder);
  name.maxLength = 200;
  const typed = suggesting(name, (song) => answer(song.artist ? { name: song.title, artist: song.artist } : { name: song.title }), true);
  form.append(typed, make("button", "Save", "main"));
  form.onsubmit = (e) => { e.preventDefault(); if (name.value.trim()) answer({ name: name.value.trim() }); };
  row.append(button("Leave unsorted", () => answer({ unsorted: true })));
  if (take.optional) row.append(button("Skip and don't ask again", () => answer({ skip: true })));
  else row.append(take.name ? button("Don't add it", () => answer({ delete: true })) : destroys("Delete", () => { unheard(take); send("discard", { take: take.id }); goOn(take); }));
  box.append(list, form, row);
  return box;
}

function lines(heading, found, name) {
  if (!found.length) return [];
  const list = make("ul", undefined, "heard-lines");
  for (const line of found) {
    const item = make("li", `${line.time}  “${line.text}” `);
    item.append(make("span", line.off, name));
    list.append(item);
  }
  return [make("h2", heading), list];
}

const WORK_ON = "Furthest from the melody", SPOT_ON = "Closest to the melody";
const titled = (text) => make("h1", text, text.length > 22 ? "long" : "");
/** "Rated 7.5/10 · pitch …", without the rating, which is shown on its own. */
const detailed = (rating) => { const rest = rating.replace(/^Rated [\d.]+\/10( · )?/, ""); return rest && rest[0].toUpperCase() + rest.slice(1); };
const asks = (take) => take.status === "question" || take.status === "short";
const KEEP = "Keep this take?";
const STATES = { filing: "Filing…", skipped: "Skipped", waiting: "Waiting to be filed", kept: "Waiting to be filed", failed: "Not filed",
                 short: KEEP, question: "Which song?", unsure: "Not sure which song" };

/** How far along a take being filed is. */
function progressOf(take) {
  const bar = make("progress");
  bar.dataset.take = take.id;
  if (take.progress !== undefined) bar.value = take.progress;
  return bar;
}

/** To the next take there's something to say about, if there's one: what's said of this one is done. */
function goOn(take) {
  const next = session.find((one) => one.id !== take.id && asks(one));
  if (next) turnTo(next.id);
}

let sungTo = null;  // the song sung along to that the take on the page was opened from: going back is to there

/** Shows a take just sung along, from there. */
function openSung(take) {
  front = take.id;
  show("record");
  $("record-view").scrollTop = 0;
  sungTo = take.song;
}

/** Shows one of the new takes on the whole page, or their list again. */
function turnTo(id) {
  sungTo = null;
  front = id;
  showFront();
  $("record-view").scrollTop = 0;
}

/** It's being deleted. */
const unheard = (take) => { if (aloud && (aloud.path === take.path || take.id && aloud.id === take.id)) silence(); };

/** Hearing a take, whatever became of it. What plays it stays the same as long as its recording does: it isn't cut off. */
let listened = null;  // {id, path, player, box}
function listenTo(take) {
  if (listened?.id === take.id && listened.path === take.path) return listened.box;
  const box = make("div", undefined, "listen");
  box.append(playButton(() => { if (player.paused) hear(player); else player.pause(); }));
  const { player, bar, path } = playback(take.path, box, "the take", take.seconds, { id: take.id, title: take.result?.song || take.song || take.name || "New take",
    under: take.result?.take ? `Take ${take.result.take}` : dated(take.started), open: () => { show("record"); turnTo(take.id); } });
  box.append(bar);
  player.addEventListener("pause", () => setTimeout(showFront, 0));  // what there's to say of it may have waited
  listened = { id: take.id, path, player, box };
  return box;
}

/** A short take is kept, or not. */
function keeping(take, then = () => {}) {
  return [main("Keep", () => { send("keep", { take: take.id }); then(); }), destroys("Delete", () => { unheard(take); send("discard", { take: take.id }); then(); })];
}

/** A take on a page of its own: hearing it, and what became of it, or what there is to say about it. */
function shownTake(take) {
  const started = new Date(take.started), result = take.result, row = make("div", undefined, "row wrap");
  const parts = [backTo("Back", () => (sungTo && !taking ? show("sing", { song: sungTo }) : turnTo(null)))];
  parts.push(make("p", `${take.name ? `${take.name} · ${started.toLocaleDateString()}`
    : dated(take.started)} · ${clock(take.seconds)}`, "dim"));
  if (take.status === "filed") {
    const top = make("div", undefined, "titled");
    top.append(titled(result.song));
    if (typeof result.overall === "number") top.append(make("span", result.overall.toFixed(1), "figure"));
    parts.push(top, listenTo(take));
    if (result.take) parts.push(make("p", `Take ${result.take} of ${result.of}`, "said"));
    if (result.rating && detailed(result.rating)) parts.push(make("p", detailed(result.rating)));
    for (const note of result.notes) parts.push(make("p", note, "dim"));
    parts.push(...lines(WORK_ON, result.furthest, "far"), ...lines(SPOT_ON, result.closest, "close"));
  } else if (take.status === "question") parts.push(titled("Which song is this?"), listenTo(take), question(take));
  else if (take.status === "short") {
    parts.push(titled(KEEP), listenTo(take));
    row.append(...keeping(take, () => goOn(take)));
  } else {
    parts.push(titled(take.song || STATES[take.status] || STATES.waiting), listenTo(take));
    if (take.song) parts.push(make("p", STATES[take.status] || STATES.waiting));
    if (take.status === "failed") parts.push(make("p", take.error, "failed"));
    if (take.status === "filing") parts.push(make("p", doing, "dim doing"), progressOf(take));
  }
  if (!asks(take)) {
    const unfiled = take.status === "kept" || take.status === "failed" && !take.name;
    if (unfiled) {
      row.append(main(take.status === "failed" ? "Try again" : "File it", () => send("keep", { take: take.id })));
    }
    row.append((unfiled ? button : main)("Record again", () => { record(); }));
  }
  const unsorted = take.status === "filed" && !result.take;
  if (take.status === "filed" && result.take) row.append(button("Open the song", () => { show("library"); openSong(result.song); }));
  if (take.status === "filed") {
    row.append(destroys("Delete", () => { unheard(take); send("delete-take", { title: unsorted ? null : result.song, file: take.path.split("/").pop() }); }));
  } else if (!asks(take)) {
    const discard = () => { unheard(take); send("discard", { take: take.id }); };
    row.append(take.name ? button("Don't add it", discard) : destroys("Delete", discard));
  }
  return row.children.length ? [...parts, row] : parts;
}

function showTakes(takes) {
  const known = new Set(session.map((take) => take.id)), fresh = takes.filter((take) => !known.has(take.id));
  if (recorded && fresh.length && taking) ended();
  const asked = new Set(session.filter(asks).map((take) => take.id)), asking = takes.filter(asks);
  if ((view !== "record" || taking) && view !== "sing" && asking.some((take) => !asked.has(take.id))) toast("A take has a question for you, in Record.");
  document.querySelector("#tabs [data-tab=record]").classList.toggle("asking", asking.length > 0);
  session = takes;
  if (recorded && fresh.length) { front = fresh.at(-1).id; recorded = false; }  // the one just recorded: any other is only listed
  else if (!takes.some((take) => take.id === front)) front = null;
  showFront();
}

/** Says what's going on, unless the take shown does. */
function sayDoing() {
  if (ready) say($("front").querySelector(".doing") ? "" : doing);
}

function showFront() {
  const take = ready ? session.find((one) => one.id === front) : undefined, shown = take ? JSON.stringify({ ...take, progress: undefined }) : "";
  $("stage").hidden = Boolean(take);
  $("front").hidden = !take;
  const playing = take && listened?.id === take.id && listened.path !== take.path && !listened.player.paused;  // its file moved, as it was filed
  if (shown !== fronted && !playing) {  // so a name being typed isn't lost
    $("front").replaceChildren(...(take ? shownTake(take) : []));
    fronted = shown;
  }
  if (!take) listened = null;
  if (doing) sayDoing();
  const listed = take ? [] : [...session].reverse().sort((a, b) => asks(b) - asks(a));  // those asking, then the latest
  const list = make("div", undefined, "songs small");
  for (const one of listed) {
    const row = button("", () => turnTo(one.id)), result = one.result;
    row.classList.toggle("asking", asks(one));
    row.classList.toggle("unfiled", one.status === "failed");
    row.append(make("strong", one.status === "filed" ? result.song : one.song || one.name || STATES[one.status] || STATES.waiting),
      make("span", one.status !== "filed" && (one.song || one.name) ? STATES[one.status] || STATES.waiting
        : dated(one.started), "dim"));
    if (typeof result?.overall === "number") row.append(make("span", result.overall.toFixed(1), "score"));
    if (one.status === "filing") row.append(progressOf(one));
    list.append(row);
  }
  $("takes").replaceChildren(...(listed.length ? [make("h2", "New takes"), list] : take ? [] : recentSongs()));
  settle();
}

/** The songs sung last, when there are no new takes. */
function recentSongs() {
  const recent = (songs || []).filter((song) => song.latest).sort((a, b) => b.latest.localeCompare(a.latest)).slice(0, 3);
  const list = make("div", undefined, "songs small");
  list.append(...recent.map((song) => songRow(song, () => { show("library"); openSong(song.title); })));
  return recent.length ? [make("h2", "Recent songs"), list] : [];
}

function record() {
  hush();
  if (taking) refuse(BUSY); else send("record");
}

/** Whether it can record. */
function readied(on) {
  ready = on;
  showTaking();
  showFront();
}

/** Whether there's something to do before it can record. */
const setup = (on) => $("record-view").classList.toggle("setup", on);

/** The one thing to do before it can record: `text` on its button. */
function offer(text, act) {
  setup(true);
  $("again").textContent = text;
  $("again").hidden = false;
  $("again").onclick = () => { $("again").hidden = true; $("note").hidden = true; act(); };
}

/** How far something is, from 0 to 1; undefined when there's no telling, null when it's over. */
function progress(done) {
  $("progress").hidden = done === null;
  if (done === undefined) $("progress").removeAttribute("value"); else $("progress").value = done ?? 0;
}

function install() {
  setup(true);
  say("Installing…");
  progress();
  invoke("install").catch(failed);
}

function failed(why) {
  progress(null);
  say(`The setup didn't finish.\n${why}`);
  offer("Try again", install);
}

function download() {
  setup(true);
  say("Downloading the models…");
  progress();
  send("download");
}

const heard = {
  install({ first }) {
    if (!first) return install();  // an update needs it
    say("One-time setup: about 3 GB to download.");
    offer("Install", () => { settingUp = true; install(); });
  },
  installing({ doing }) { say(doing); },
  installed() { progress(null); start(); },
  "install-failed"({ why }) { failed(why); },
  models({ names, bytes }) {
    if (taking) stopTaking();  // it's kept, to be filed once they're there
    readied(false);
    if (settingUp) { settingUp = false; return download(); }
    say(`One-time download: ${names.join(", ")} (${(bytes / 1e9).toFixed(1)} GB).`);
    offer("Download", download);
  },
  downloading({ done }) {
    if (done === null) { progress(null); say(""); return offer("Try again", download); }
    say(`Downloading the models… ${Math.floor(done * 100)}%`);
    progress(done);
  },
  ready({ microphone, recordings }) {
    kinds = recordings;
    progress(null);
    setup(false);
    say("");
    mics.chosen = microphone;
    showMicrophone();
    readied(true);
    send("microphones");
    showListenings();
  },
  setup({ why }) { readied(false); setup(true); say(why); },
  microphones(said) {
    mics = said;
    const list = picking?.querySelector(".list");
    if (list && !list.hidden) picking.refill(); else showMicrophone();
    if (pickingTake && !pickingTake.querySelector(".list").hidden) pickingTake.refill(); else showTakeMic();
  },
  "sung-lost"() { singing.finish(); },
  recording() { front = null; began("alone"); showFront(); },
  level({ seconds, db }) {
    if (taking) showLevel(seconds, db);
  },
  recorded() { recorded = true; stopped(); },
  slipped() { unkept(); },
  takes({ takes }) {
    const moved = aloud?.player && !aloud.playing() && takes.find((take) => take.id === aloud.id && take.path !== aloud.path);
    if (moved) {  // its file was, as it was filed
      const at = aloud.at();
      aloud.player.src = window.__TAURI__.core.convertFileSrc(aloud.path = moved.path);
      aloud.player.currentTime = at;
    }
    showTakes(takes);
    showComing();
    showSung();
    const now = takes.filter((take) => take.status === "filed").length;
    if (now !== filed && view === "library") openLibrary();
    filed = now;
  },
  update({ version }) {
    $("update").firstElementChild.textContent = `Zong ${version} is out.`;
    $("update").lastElementChild.onclick = () => invoke("open_release").catch((why) => refuse(String(why)));
    if (!$("update").hidden) return;
    $("update").hidden = false;
    fold($("update"), "reverse");
  },
  waiting({ count }) {
    $("waiting").hidden = !count;
    $("waiting").textContent = `File ${count} take${count === 1 ? "" : "s"} recorded earlier`;
  },
  progress({ take, share }) {
    const one = session.find((other) => other.id === take);
    if (one) one.progress = share;
    for (const bar of document.querySelectorAll("progress[data-take]")) if (bar.dataset.take === take) bar.value = share;
  },
  step(said) {
    doing = said.doing || "";
    for (const place of document.querySelectorAll(".doing")) place.textContent = doing;
    sayDoing();
  },
  done({ text }) { toast(text); },
  gone({ text }) { gone(text); },
  note({ text }) { tell(text, toast); },
  error({ text }) {
    unkept();
    tell(text, refuse);
  },
  server(where) { serverIs(where); tuning.prepare().catch(() => {}); },  // it's tried again when Tune is opened
  restart() { say("Opening your library…"); show("record"); invoke("restart"); },
  stopped({ why, asked }) {
    ready = false;
    gone(null);
    singing.stop();
    silence();
    views[view].leave?.();
    awaitServer();
    about.clear();
    looked.clear();
    ended();
    if (asked) { session = []; front = null; showFront(); start(); return; }
    showFront();
    say(`Zong stopped unexpectedly.\n${why}`);
    offer("Restart", start);
  },
};
heard.names = (found) => suggest?.(found);  // to the field that asked (suggesting())

/** Nothing comes of the take just recorded. */
function unkept() {
  if (recorded && taking) ended();
  recorded = false;
}

/** Record has a place of its own for what's to be read at leisure: elsewhere, `aside` says it. */
function tell(text, aside) {
  $("note").textContent = text;
  $("note").hidden = false;
  if (view !== "record" || taking) aside(text);
}

// Where Sing, Replay and Tune ask for what they show (views.js): known once Python says so.
let server, serverIs;
function awaitServer() { server = new Promise((resolve) => { serverIs = resolve; }); }
awaitServer();

// The views. Each draws itself as it's opened, with what's known: what isn't yet has its place drawn, and comes into it.
const views = {
  record: { open: () => showFront() },
  library: { open: () => openLibrary() },
  sing: { open: ({ song }) => showSing(song), leave: () => { if (taking !== "along") singing.stop(); } },
  replay: { open: ({ song, take }) => { if (!replaying.has(song, take)) replaying.start(song, take); }, leave: () => { if (aloud !== replayed) replaying.stop(); } },
  tune: { open: () => tuning.start(), leave: () => tuning.stop() },
  phone: { open: () => send("phone") },
  settings: { open: () => send("settings") },
};
let view = "record";
const BUSY = "Stop recording first.";

function show(name, asked = {}) {
  if (taking && (name === "replay" || asked.song)) return refuse(BUSY);  // it would be heard on the take
  views[view].leave?.();
  sungTo = null;
  view = name;
  toast();
  const tabs = $("tabs"), was = underlined(tabs), under = name === "replay" || name === "sing" ? "library" : name;  // both are opened from a song
  for (const tab of document.querySelectorAll("#tabs button")) {
    if (tab.dataset.tab === under) tab.setAttribute("aria-current", "page"); else tab.removeAttribute("aria-current");
  }
  underline(tabs, was);
  for (const known of Object.keys(views)) $(`${known}-view`).hidden = known !== name;
  if (name === "sing" || name === "replay" && !replaying.has(asked.song, asked.take)) silence();
  if (name === "tune") aloud?.pause();  // it would hear it
  views[name].open(asked);
  showTaking();
  settle();
}

/** Files recordings you already have: the Record view shows how it goes, and asks which songs they are. */
function add(paths) {
  if (!paths.length || !ready) return;
  show("record");
  send("add", { paths });
}

listen("tauri://drag-drop", ({ payload }) => add(payload.paths || []));

for (const tab of document.querySelectorAll("#tabs button")) {
  tab.onclick = () => {
    const name = tab.dataset.tab, take = session.find((one) => one.id === front);
    if (name === "record" && (view === "record" || take && ["filed", "skipped", "failed"].includes(take.status))) front = null;  // it's been seen
    if (name === "library" && view === "library" && !batch) backToSongs(); else show(name);
  };
}

async function start() {
  $("again").hidden = true;
  setup(false);
  say("Starting…");
  try { await invoke("start"); } catch (e) { say(e); offer("Restart", start); }
}

underline($("tabs"));
$("record").onclick = record;
$("waiting").onclick = () => { $("waiting").hidden = true; send("file-waiting"); };
window.addEventListener("load", () => {  // the other views' scripts too
  listen("zong", ({ payload }) => heard[payload.event]?.(payload)).then(start);
});
