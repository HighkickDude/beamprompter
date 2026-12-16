"use strict";

const $ = id => document.getElementById(id);
const storageKey = "beamprompter.web.v1";
const defaults = {
  scripts: [{
    title: "First take",
    body: "[Look into the lens]\nHere’s a little trick for sounding natural on camera.\n\nPicture one person you know well. Imagine they’ve just asked you a question.\n\n[Pause]\nNow give them the answer, just like you would over coffee."
  }],
  speed: 140, size: innerWidth < 600 ? 36 : 52, mirror: false, delay: 3
};

function load() {
  try {
    const data = JSON.parse(localStorage.getItem(storageKey));
    if (data?.scripts?.length && data.scripts.every(s =>
      typeof s.title === "string" && typeof s.body === "string")) return data;
  } catch { /* Storage can be unavailable in private browsing. */ }
  return defaults;
}

const state = load();
function save() {
  try {
    localStorage.setItem(storageKey, JSON.stringify(state));
    $("saved").textContent = "Saved in this browser";
    $("saved").className = "";
  } catch {
    $("saved").textContent = "Not saved • Copy your script before leaving";
    $("saved").className = "error";
  }
}

function time(seconds) {
  return Math.floor(seconds / 60) + ":" + String(Math.floor(seconds % 60)).padStart(2, "0");
}

// Only invoke a word segmenter where whitespace isn't enough to locate a word.
const segmenter = Intl.Segmenter && new Intl.Segmenter(undefined, { granularity: "word" });
function* splitWords(text) {
  for (const word of text.match(/\s+|\S+/g) || []) {
    if (/[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Thai}]/u.test(word)) {
      if (segmenter) for (const part of segmenter.segment(word)) yield part.segment;
      else yield* word;
    } else yield word;
  }
}

// Keep the original whitespace and every cue. Neither consumes reading time.
function tokenize(text) {
  const tokens = [];
  let count = 0;
  for (const part of text.split(/(\[[^\]]*\])/g)) {
    if (part.startsWith("[") && part.endsWith("]")) tokens.push({ text: part, cue: true });
    else for (const word of splitWords(part)) {
      tokens.push({ text: word, index: /[\p{L}\p{N}]/u.test(word) ? count++ : undefined });
    }
  }
  return { tokens, count };
}

function render(container, tokens) {
  const content = document.createDocumentFragment();
  const spans = [];
  for (const token of tokens) {
    if (token.cue || token.index !== undefined) {
      const element = document.createElement(token.cue ? "em" : "span");
      element.textContent = token.text;
      if (!token.cue) {
        element.dataset.word = token.index;
        spans.push(element);
      }
      content.append(element);
    } else content.append(token.text);
  }
  container.replaceChildren(content);
  return spans;
}

let script;
function refresh() {
  const { count } = script;
  $("duration").textContent = count + (count === 1 ? " word · " : " words · ") + time(Math.ceil(count * 60 / state.speed));
  $("prompt").disabled = !count;
  $("camera").disabled = !count || !SelfCamera.available;
  $("adjust").querySelector("span").textContent =
    state.speed + " wpm  ·  " + state.size + " px" + (state.mirror ? "  ·  Mirrored" : "");
  document.documentElement.style.setProperty("--size", state.size + "px");
  document.body.classList.toggle("mirror", state.mirror);
  for (const id of ["speed", "size"]) {
    document.querySelector('output[for="' + id + '"]').textContent = state[id] + (id === "speed" ? " wpm" : " px");
  }
}

function editScript() {
  const current = state.scripts[0];
  current.title = $("title").value;
  current.body = $("script").value;
  $("library").options[0].text = current.title || "Untitled";
  script = tokenize(current.body);
  render($("sample"), script.tokens.slice(0, 100));
  refresh();
  save();
}

function showLibrary() {
  if (!state.scripts.length) state.scripts.push({ title: "", body: "" });
  $("library").replaceChildren(...state.scripts.map(s => new Option(s.title || "Untitled")));
  $("title").value = state.scripts[0].title;
  $("script").value = state.scripts[0].body;
  editScript();
}

$("library").onchange = () => {
  state.scripts.unshift(...state.scripts.splice($("library").selectedIndex, 1));
  showLibrary();
};
$("title").oninput = $("script").oninput = editScript;
$("new").onclick = () => {
  state.scripts.unshift({ title: "", body: "" });
  showLibrary();
  $("title").focus();
};
$("delete").onclick = () => {
  if (!confirm("Delete this script from this browser?")) return;
  state.scripts.shift();
  showLibrary();
};
$("import").onclick = () => $("file").click();
$("file").onchange = async () => {
  const file = $("file").files[0];
  if (!file) return;
  $("file").value = "";
  if (file.size > 500000) return alert("Choose a text file under 500 KB.");
  try {
    const body = await file.text();
    state.scripts.unshift({ title: file.name.replace(/\.txt$/i, ""), body });
    showLibrary();
  } catch { alert("Could not read this file. Choose a plain text file."); }
};

for (const id of ["speed", "size", "delay", "mirror"]) {
  const input = $(id);
  if (id === "mirror") input.checked = state.mirror;
  else input.value = state[id];
  input.oninput = () => {
    state[id] = id === "mirror" ? input.checked : Number(input.value);
    refresh();
    if (id === "size" && !$("reader").hidden) layout();
    save();
  };
}
$("adjust").onclick = () => {
  $("adjust").setAttribute("aria-expanded", $("prefsDock").classList.toggle("expanded"));
};
showLibrary();
if (!SelfCamera.available) {
  $("privacy").textContent = "Rehearsal is available. To record, open this page over HTTPS in Safari or Chrome.";
}

// Each word gets a time slot. Interpolate between line centers so short lines don't
// slow the prompter down. A drag seeks the line under the eye-line, a tap seeks a word.
const scrollBox = $("scroll");
let spans = [], lines = [], position = 0, active, playing = false, dragging = false;
let frame, previous, settle, wakeLock;

function layout() {
  if ($("reader").hidden) return;
  const eye = $("reader").querySelector(".guide").getBoundingClientRect().top + 9;
  const height = state.size * 1.36;
  const words = $("words");
  words.style.paddingTop = Math.max(0, eye - height / 2) + "px";
  words.style.paddingBottom = scrollBox.clientHeight - eye + height + "px";
  const origin = words.getBoundingClientRect().top;
  lines = [];
  spans.forEach((element, index) => {
    const box = element.getClientRects()[0];
    const y = Math.max(0, box.top + box.height / 2 - origin - eye);
    if (!lines.length || y - lines[lines.length - 1].y > height * .5) lines.push({ index, y });
  });
  const last = lines[lines.length - 1];
  lines.push({ index: spans.length, y: last.y });
  draw();
}

function draw() {
  const word = spans[Math.min(spans.length - 1, Math.floor(position))];
  if (word !== active) {
    active?.classList.remove("active");
    word.classList.add("active");
    active = word;
  }
  const i = lines.findIndex(line => line.index > position);
  if (i < 1) return;
  const a = lines[i - 1], b = lines[i];
  const fraction = (position - a.index) / (b.index - a.index);
  scrollBox.scrollTop = a.y + fraction * (b.y - a.y);
}

function tick(now) {
  if (!playing) return;
  if (!dragging) {
    // The timestamp for this frame may precede the tap that started playback.
    position += Math.max(0, now - previous) * state.speed / 60000;
    draw();
    if (position >= spans.length) {
      play(false);
      $("message").textContent = camera.recorder ? "End of script. Tap Stop to finish recording." : "End of script";
      return;
    }
  }
  previous = now;
  frame = requestAnimationFrame(tick);
}

async function play(value) {
  playing = value;
  cancelAnimationFrame(frame);
  $("toggle").textContent = playing ? "Pause" : "Play";
  if (playing) {
    if (position >= spans.length) seek(0);
    $("message").textContent = "";
    previous = performance.now();
    frame = requestAnimationFrame(tick);
  }
  if (!camera.recorder) $("status").textContent = playing ? "Reading" : "Ready";
  if (!playing && !camera.recorder) {
    wakeLock?.release();
    wakeLock = null;
  } else if (!wakeLock && navigator.wakeLock) {
    try {
      const lock = await navigator.wakeLock.request("screen");
      if ((playing || camera.recorder) && !wakeLock) wakeLock = lock;
      else lock.release();
    } catch { /* Low power mode can prevent wake locks. */ }
  }
}

function seek(index) {
  clearTimeout(settle);
  dragging = false;
  position = index;
  $("message").textContent = "";
  draw();
}

function settleScroll() {
  if (!dragging) return;
  clearTimeout(settle);
  settle = setTimeout(() => {
    const y = scrollBox.scrollTop;
    const nearest = lines.reduce((a, b) => Math.abs(a.y - y) <= Math.abs(b.y - y) ? a : b);
    seek(nearest.index);
  }, 160);
}
scrollBox.onpointerdown = () => { dragging = true; clearTimeout(settle); };
scrollBox.onpointerup = scrollBox.onpointercancel = settleScroll;
scrollBox.onwheel = () => { dragging = true; settleScroll(); };
scrollBox.onscroll = settleScroll;
scrollBox.onclick = event => {
  if (event.target.dataset.word !== undefined) seek(Number(event.target.dataset.word));
  else settleScroll();
  showSettings(false);
};
$("reset").onclick = () => seek(0);
$("toggle").onclick = () => play(!playing);
window.addEventListener("resize", layout);
function showSettings(show) {
  $("sheet").hidden = !show;
  $("settings").setAttribute("aria-expanded", show);
}
$("settings").onclick = () => showSettings($("sheet").hidden);

const camera = new SelfCamera($("live"), review, message => {
  finish();
  $("message").textContent = message + " You can still rehearse.";
});

async function openReader(withCamera) {
  $("editor").hidden = true;
  $("reader").hidden = false;
  $("sheet").append($("prefs"));
  spans = render($("words"), script.tokens);
  position = 0;
  layout();
  $("status").textContent = "Ready";
  $("message").textContent = withCamera ? "Opening camera…" : "Tap a word or scroll to pick a starting point.";
  if (withCamera && await camera.open()) {
    $("record").hidden = false;
    $("message").textContent = "Preview only. Tap Record when ready.";
  }
}
$("camera").onclick = () => openReader(true);
$("prompt").onclick = () => openReader(false);
$("edit").onclick = () => {
  finish();
  $("reader").hidden = true;
  $("editor").hidden = false;
  $("prefsDock").append($("prefs"));
};

let timer, counting = false;
function finish() {
  clearInterval(timer);
  counting = false;
  $("count").hidden = true;
  camera.release();
  play(false);
  clearTimeout(settle);
  dragging = false;
  showSettings(false);
  $("status").classList.remove("on");
  $("edit").disabled = $("reset").disabled = $("toggle").disabled = $("record").disabled = false;
  $("record").hidden = true;
  $("record").textContent = "Record";
  $("record").classList.remove("on");
  $("message").textContent = "";
}

function stop(reason) {
  clearInterval(timer);
  $("record").disabled = true;
  $("status").textContent = "Finishing…";
  camera.stop(reason);
  play(false);
}

$("record").onclick = () => {
  if (camera.recorder) return stop();
  if (counting) {
    clearInterval(timer);
    counting = false;
    $("toggle").disabled = $("reset").disabled = false;
    $("count").hidden = true;
    $("record").textContent = "Record";
    return;
  }
  showSettings(false);
  play(false);
  if (position >= spans.length) seek(0);
  $("message").textContent = "";
  let remaining = state.delay;
  function start() {
    clearInterval(timer);
    counting = false;
    $("toggle").disabled = $("reset").disabled = false;
    $("count").hidden = true;
    if (!camera.start()) return;
    const started = Date.now();
    const update = () => { $("status").textContent = "REC " + time((Date.now() - started) / 1000); };
    $("edit").disabled = true;
    $("record").classList.add("on");
    $("status").classList.add("on");
    $("record").textContent = "Stop";
    update();
    timer = setInterval(update, 500);
    play(true);
  }
  if (!remaining) return start();
  counting = true;
  $("toggle").disabled = $("reset").disabled = true;
  $("count").hidden = false;
  $("count").textContent = remaining;
  $("record").textContent = "Cancel";
  timer = setInterval(() => {
    if (--remaining <= 0) start();
    else $("count").textContent = remaining;
  }, 1000);
};

function interrupt() {
  if ($("reader").hidden) return;
  if (camera.recorder) stop("Recording ended when you left the page.");
  else {
    finish();
    $("message").textContent = "Paused. Return to Edit to reopen the camera.";
  }
}
document.addEventListener("visibilitychange", () => { if (document.hidden) interrupt(); });
window.addEventListener("pagehide", interrupt);

function review(file, problem) {
  $("edit").onclick();
  $("editor").hidden = true;
  $("review").hidden = false;
  const url = URL.createObjectURL(file);
  $("take").src = $("download").href = url;
  $("download").download = file.name;
  const share = { files: [file] };
  $("share").hidden = !navigator.share || !navigator.canShare?.(share);
  $("reviewInfo").textContent = (problem || "") + " Save your take before leaving this page. " +
    ($("share").hidden ? "Use Download to keep a copy." : "On iPhone or iPad, tap Share / Save and choose Save Video.");
  $("share").onclick = async () => {
    try { await navigator.share(share); }
    catch (error) {
      if (error.name !== "AbortError") $("reviewInfo").textContent = "Sharing failed. Use Download to keep a copy.";
    }
  };
  $("done").onclick = () => {
    if (!confirm("Close this take? Any copy you haven’t saved will be lost.")) return;
    $("take").pause();
    $("take").removeAttribute("src");
    $("take").load();
    $("download").removeAttribute("href");
    URL.revokeObjectURL(url);
    $("share").onclick = $("done").onclick = null;
    $("review").hidden = true;
    $("editor").hidden = false;
  };
}
