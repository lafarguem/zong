// A take of the song shown, in a panel beside it: how it rated, and what plays it.
"use strict";

const panel = $("take-panel"), inside = panel.firstElementChild;
let held = null;  // the file of the take in the panel: its number changes when one before it is deleted
let drawnTake = "";  // what the panel shows, to leave it as it is, playing or not, while that's still so

let player = null;  // what plays the take in the panel

function openTake(file) {
  held = file;
  showTake();
  library.querySelector(".take.open")?.scrollIntoView({ block: "nearest", behavior: "smooth" });
}

function closeTake() {
  held = null;
  showTake();
}

/** The take held, if the song still has it. */
function showTake() {
  const take = opened && !onOriginal && opened.takes.find((one) => one.file === held);
  for (const row of library.querySelectorAll(".take")) row.classList.toggle("open", row.dataset.file === take?.file);
  library.querySelector(".takes")?.classList.toggle("held", Boolean(take));
  panel.parentElement.classList.toggle("open", Boolean(take));
  panel.inert = !take;
  if (!take) {  // it stays as it was while it closes
    drawnTake = "";
    return settle();  // if it's playing, it goes on in the bar at the bottom
  }
  const replayed = Boolean(opened.original?.replayed), all = JSON.stringify([opened.title, take, replayed]);
  if (all === drawnTake) return;
  drawnTake = all;
  inside.replaceChildren(...takeShown(opened.title, take, replayed));
  inside.scrollTop = 0;
  settle();
}

function takeShown(title, take, replayed) {
  const top = make("header", undefined, "row"), name = make("div", undefined, "grow");
  name.append(make("h2", `Take ${take.number}`), make("p", take.sung_along ? `${dated(take.recorded)} · sung along` : dated(take.recorded), "dim"));
  top.append(name, closeButton(closeTake));

  const listen = make("div", undefined, "listen");
  listen.append(playButton(() => playTake(take.file)));
  const { player: sound, bar } = playback(take.path, listen, `take ${take.number}`, 0,
    { title, under: `Take ${take.number}`, song: title, file: take.file, open: () => openTakeOf(title, take.file) });
  player = sound;
  listen.append(bar);

  const parts = [top, ...scored(take), listen];
  for (const note of take.notes) parts.push(make("p", note, "dim"));
  for (const part of [...lines(WORK_ON, take.furthest, "far"), ...lines(SPOT_ON, take.closest, "close")]) {
    if (part.tagName === "UL") playedFrom(part, sound);
    parts.push(part);
  }
  const more = make("div", undefined, "row wrap");
  if (replayed) more.append(button("Replay over the melody", () => show("replay", { song: title, take: take.number })));
  const share = button("Share…", () => send("share-take", { title, file: take.file }));
  share.classList.add("share");
  more.append(share, button("Show in Finder", () => invoke("reveal", { path: take.path }).catch((why) => refuse(String(why)))));
  more.append(destroys("Delete", () => {
    unheard(take);
    closeTake();
    send("delete-take", { title, file: take.file });
  }));
  return [...parts, more];
}

/** The copy to share is made: macOS's menu opens under the button, if that take is still shown. */
heard.share = ({ file, path }) => {
  if (panel.inert || held !== file) return;
  const { x, y, width, height } = inside.querySelector(".share").getBoundingClientRect();
  invoke("share", { path, at: [x, y, width, height] }).catch((why) => refuse(String(why)));
};

function scored(take) {
  const rated = Object.entries(MEASURES).filter(([key]) => typeof take[key] === "number");
  if (!rated.length) return [make("p", take.rated ? "Couldn't be rated." : "Not rated yet.", "dim")];
  const row = make("div", undefined, "scores");
  for (const [key, name] of rated) {
    const one = make("div", undefined, key === "overall" ? "overall" : "");
    one.append(make("strong", take[key].toFixed(1)), ...(key === "overall" ? [] : [make("span", name, "dim")]));
    row.append(one);
  }
  return [row];
}

/** Each of these lines plays the take from where it's sung. */
function playedFrom(list, sound) {
  for (const item of list.children) {
    const [minutes, seconds] = item.firstChild.textContent.split(" ")[0].split(":").map(Number);
    item.title = "Play from here";
    item.classList.add("heard");
    item.onclick = () => { sound.currentTime = Math.max(0, minutes * 60 + seconds - 1); hear(sound); };
  }
}

/** Plays a take, or pauses it. */
function playTake(file) {
  if (held !== file) openTake(file);
  if (player.paused) hear(player); else player.pause();
}

/** A take of any song, from anywhere. */
function openTakeOf(title, file) {
  show("library");
  if (wanted !== title) openSong(title);
  else if (onOriginal) { onOriginal = false; showSong(); }
  openTake(file);
}

document.addEventListener("keydown", (event) => {
  if (panel.inert || view !== "library" || event.defaultPrevented || event.target.closest("input, .menu, dialog")) return;
  const step = { ArrowUp: 1, ArrowDown: -1 }[event.key], { takes } = opened;  // the latest is at the top
  if (step) {
    openTake((takes[takes.findIndex((take) => take.file === held) + step] || { file: held }).file);
    library.querySelector(".take.open > button:last-child").focus({ preventScroll: true });
  } else if (event.key === "Escape") closeTake(); else return;
  event.preventDefault();
});
