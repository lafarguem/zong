// The Sing, Replay and Tune views. What's done in them is shared with the phone's page (src/zong/shared): here are the
// menus, and what becomes of a take sung along.
"use strict";

const mac = Mac({ at: () => server, gone: "Zong isn't responding. Close it and open it again.",
                  goneMeanwhile: "Zong isn't responding. Close it and open it again.",
                  allow: "Zong can't use the microphone. Allow it in System Settings → Privacy & Security → Microphone" });
const listening = { sing: Microphone("sing", { usual: () => mics.chosen }), tune: Microphone("tune", { usual: () => mics.chosen }) };
const singing = Singing($("sing"), mac, listening.sing, leaveSing, "Back to the song", {
  began() { sung = null; showSung(); began("along"); },
  heard: showLevel,
  failed: (why) => refuse(why),
  microphone: () => (takeMic() !== listening.sing.name() ? takeMic() : null),
  ended() { sung = new Set(session.map((take) => take.id)); ended(); },
});
const replaying = Replaying($("replay"), mac, leaveReplay, "Back to the take", (playing) => (playing ? sounds(replayed) : settle()));
const replayed = {  // in the bar at the bottom (main.js), once it's left playing
  get title() { return replaying.asked()[0]; }, get under() { return `Take ${replaying.asked()[1]} over the melody`; },
  shown: () => view === "replay", playing: replaying.playing, at: replaying.position, length: replaying.length, toggle: replaying.toggle, pause: replaying.pause, to: replaying.goTo,
  open() { const [song, take] = replaying.asked(); show("replay", { song, take }); },
  drop() { if (view !== "replay") replaying.stop(); },
};
const tuning = Tuning($("tuner"), mac, listening.tune, showTunings);

for (const [place, back] of [["sing", "s-stop"], ["replay", "r-stop"]]) {  // at the top left, as everywhere in the window
  $(back).classList.add("back");  // as backTo()'s
  $(place).prepend($(back));
}

/** The menu of a view's microphones, in each of these places. */
async function showListening(use, relisten, ...places) {
  const mic = listening[use], { any, named, now } = await mic.choices(), again = () => showListening(use, relisten, ...places);
  const options = () => (named.length
    ? named.map(({ id, name }) => [name, async () => { mic.pick(id, name); await again(); relisten(); }, id === now])
    : [[USUAL, () => {}, true], ["Others…", async () => { await mic.allow(); again(); }, false]]);
  for (const place of places) {
    place.hidden = !any;
    const chosen = menu(named.find(({ id }) => id === now)?.name || USUAL, options, { label: "Microphone", right: place.id !== "s-mic" });
    place.replaceChildren(...(place.id === "s-mic" ? [make("span", "Pitch", "dim")] : []), chosen);
  }
  showTakeMic();
}

// What's sung along is recorded with the microphone your pitch is read from, unless another is picked here.
const SAME = "Same microphone";
const takeMic = () => kept("zong-mic-take") || null;
let pickingTake = null;
function showTakeMic() {
  const chosen = takeMic(), here = !chosen || !mics.microphones.length || mics.microphones.some(({ name }) => name === chosen);
  const pickOne = (name) => () => { keep("zong-mic-take", name || ""); showTakeMic(); };
  pickingTake = menu(!chosen ? SAME : here ? chosen : `${chosen} (not connected)`, () => [[SAME, pickOne(null), !chosen],
    ...mics.microphones.map(({ name, note }) => [name, pickOne(name), name === chosen, note])],
    { label: "Microphone to record with", opened: () => send("microphones") });
  $("s-take-mic").replaceChildren(make("span", "Record", "dim"), pickingTake);
}
const showListenings = () => {
  showListening("sing", singing.relisten, $("s-mic"));
  showListening("tune", tuning.relisten, $("tune-mic"));
};
for (const mic of Object.values(listening)) mic.changed = showListenings;
navigator.mediaDevices?.addEventListener("devicechange", showListenings);

let sung = null;  // the takes there were before the one just sung, until another song is
/** What becomes of the take just sung, under the song: it opens the take, to hear it and see how its rating goes. */
function showSung() {
  const take = sung && session.find((one) => one.song === called(singing.title()) && !sung.has(one.id)), place = $("s-take");
  if (!take) return place.replaceChildren();
  if (take.status === "short") {
    return place.replaceChildren(make("span", `${KEEP} ${clock(take.seconds)}`), ...keeping(take));
  }
  const { take: number, overall } = take.result || {}, rated = typeof overall === "number" ? ` · ${overall.toFixed(1)}` : "";
  const open = button(take.status === "filed" ? `Take ${number}${rated}` : take.status === "failed" ? "The take wasn't filed" : "Rating your take…", () => openSung(take));
  open.classList.add("opens");
  if (take.status === "filing") open.append(progressOf(take));
  place.replaceChildren(open);
}

/** Sings along to a song: the one being recorded stays. */
function showSing(title) {
  if (taking === "along") return;
  sung = null;
  showSung();
  $("sing-view").scrollTop = 0;
  singing.start(title);
}

function leaveSing() {
  const title = called(singing.title());
  show("library");
  if (wanted !== title) openSong(title);
}

/** Back to the take's song, unless it's the one there. */
function leaveReplay() {
  const title = called(replaying.asked()[0]);
  show("library");
  if (title && wanted !== title) openSong(title);
}

function showTunings() {
  const names = tuning.names(), now = tuning.chosen();
  $("tunings").replaceChildren(menu(names[now], () => names.map((name, i) => [name, () => tuning.pick(i), i === now]), { label: "Tuning" }));
}
