/*
 * Raposza Skills - learning paths of short lessons, and the flashcard trainer (hidden multiple choice).
 * Usage statistics: POST api/stats/event { route } for every page but the debug pages; where the host records them
 * (204), a notice tells that a cookie with a random id, set by the service, tells visits apart, until it is
 * acknowledged; the acknowledgement is the cookie rs_notice. No other state in the browser. Learning paths come from
 * the service: GET api/paths, GET api/paths/<id> (schemaVersion 1).
 * Flashcard courses: GET api/courses, GET api/courses/<id> (schemaVersion 1).
 * Lesson audio: GET api/audio/manifest.json, GET api/audio/<sha256>.mp3; a lesson the manifest names can be read aloud.
 * Audio check: GET api/review/<path>/<lesson>, PUT api/review/<path>/<lesson>/<block>; 404 where the host stores none.
 *
 * Routes (hash):
 *   #/                 main page: the learning paths
 *   #/p/<path>         a learning path: its lessons, then its flashcards when it has a course of them
 *   #/p/<path>/<id>    one lesson
 *   #/flashcards       the flashcard courses: one entry per course.group; a file without a group is its own entry.
 *                      Linked from nowhere; reached by its address
 *   #/g/<group>        the course files of one group
 *   #/t/<id>           run course
 *   #/t/<id>/end       summary of the current run
 *   #/debug/p/<path>   the shadow page of a learning path: per lesson the editor's check so far, the missing
 *                      OKs, and Get edits, the edits of every lesson as one JSON file; on LAB and on a
 *                      loopback host only, elsewhere the main page
 *   #/debug/p/<path>/<id>  the shadow page of a lesson: each block with play, pause and stop for its recording, the
 *                      text spoken, and the owner's check of it - OK and a comment, stored by the host - with Get
 *                      edits, the checks as JSON for a session; on LAB and on a loopback host only, elsewhere the
 *                      main page
 *
 * Home: from a lesson, its path; from a path, the main page; from a path's flashcards, the path; from a course, the
 * courses of its group; from a group, the flashcard courses; from the flashcard courses, the main page.
 * The echelon bar names the echelon from the first label of the host name: lab, dev, stg or rc; Local on a loopback host;
 * none for anything else.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
(() => {
  'use strict';

  const API_COURSES = 'api/courses';
  const API_PATHS = 'api/paths';
  const API_AUDIO = 'api/audio/';
  const API_REVIEW = 'api/review/';
  const API_STATS = 'api/stats/event';
  const COOKIE_NOTICE = 'rs_notice';
  /** seconds the acknowledgement of the notice is kept: a year, as long as the statistics */
  const SEC_NOTICE = 365 * 24 * 3600;
  const TXT_NOTICE = 'Raposza Skills counts how its lessons and flashcards are used. A cookie holds a random number '
    + 'that tells your visits apart. No name, no account and no IP address is stored.';
  const DEFAULT_SHOW = 4;

  /** inline SVG icon bodies, 24x24 viewBox, stroked with currentColor */
  const ICONS = {
    home: '<path d="M3 11 12 3l9 8"/><path d="M5 10v10h5v-6h4v6h5V10"/>',
    prev: '<path d="M15 5l-7 7 7 7"/>',
    next: '<path d="M9 5l7 7-7 7"/>',
    eye: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
    check: '<path d="M5 12l5 5 9-10"/>',
    cross: '<path d="M6 6l12 12M18 6 6 18"/>',
    list: '<path d="M9 6h12M9 12h12M9 18h12"/><path d="M4 6h.01M4 12h.01M4 18h.01"/>',
    retry: '<path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/>',
    restart: '<path d="M19 20 9 12l10-8z"/><path d="M5 19V5"/>',
    link: '<path d="M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1"/><path d="M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1"/>',
    cards: '<rect x="3" y="7" width="13" height="14" rx="2"/><path d="M8 3h10a3 3 0 0 1 3 3v11"/>',
    play: '<path d="M7 4l13 8-13 8z"/>',
    pause: '<path d="M8 5v14M16 5v14"/>',
    stop: '<rect x="6" y="6" width="12" height="12" rx="1"/>'
  };

  const TXT_LOADING = 'Loading…';
  const TXT_DASH = '–';
  const TXT_DOT = ' · ';
  const TXT_SITE = 'Raposza Skills';
  const TXT_FLASHCARDS = 'Flashcards';
  const HASH_MAIN = '#/';
  const HASH_FLASHCARDS = '#/flashcards';
  const HASH_CHECK = '#/debug/p/';
  const FILE_MANIFEST = 'manifest.json';
  const TXT_CHECK = 'Editor access';
  const TXT_COMMENT = 'Edits to the text, notes on pronunciation';
  const TXT_EARLIER = 'Made on an earlier recording of this block.';
  const TXT_EDITS = 'Get edits';
  /** milliseconds after the last keystroke before a comment is saved */
  const MS_SAVE = 800;

  /** first label of the host name -> echelon shown in the bar */
  const MAP_ECHELON = { lab: 'LAB', dev: 'DEV', stg: 'STG', rc: 'RC' };
  const TXT_LOCAL = 'Local';

  const elApp = document.getElementById('app');
  const elTitle = document.getElementById('hdrTitle');
  const elSub = document.getElementById('sub');
  const elSubTitle = document.getElementById('subTitle');
  const elSubMeta = document.getElementById('subMeta');
  const elSubTools = document.getElementById('subTools');
  const elBar = document.getElementById('bar');
  const btnHome = document.getElementById('btnHome');
  const elEchelon = document.getElementById('echelon');

  /** where the home button goes, null when it is hidden */
  let hashHome = null;

  /** the lesson being read aloud: { audio, btn, lstEl, lstName, pos }, or null */
  let reading = null;

  /** the shadow page: { audio, idx, lstRow, lstNote, lstText, urlReview }, or null */
  let checking = null;

  /** counts the routes taken, so that a page whose data came in after the next route leaves no player behind */
  let cntRoute = 0;

  /** current run */
  const run = {
    topic: null,    // { id, title, cards }
    lstAll: [],     // all card indexes in file order (play and summary order)
    order: [],      // card indexes in play order
    pos: 0,         // position in order
    results: {},    // card index -> { correct: boolean }
    state: {},      // card index -> { choices: number[] (indexes into card.choices), picked: number|null }
    single: false,  // revisiting one card from summary
    done: false     // summary reached
  };

  // ---------------------------------------------------------------- utils

  function shuffle(lst) {
    for (let i = lst.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [lst[i], lst[j]] = [lst[j], lst[i]];
    }
    return lst;
  }


  function el(tag, attrs, ...children) {
    const e = document.createElement(tag);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (k === 'class') e.className = v;
        else if (k === 'onclick') e.addEventListener('click', v);
        else if (k === 'hidden') e.hidden = !!v;
        else e.setAttribute(k, v);
      }
    }
    for (const c of children) {
      if (c == null) continue;
      e.append(typeof c === 'string' ? document.createTextNode(c) : c);
    }
    return e;
  }


  /** @return the nodes of text with inline code: a segment between single backticks becomes code */
  function inline(text) {
    const lst = [];
    text.split('`').forEach((seg, j) => {
      if (seg) lst.push(j % 2 === 1 ? el('code', null, seg) : document.createTextNode(seg));
    });
    return lst;
  }


  /**
   * text with code: a segment between ``` fences becomes a code block, a segment between single backticks
   * becomes inline code (fences and backticks come in pairs); one newline next to a fence is dropped
   */
  function rich(text) {
    const box = el('div', { class: 'rt' });
    const lstPart = text.split('```');
    lstPart.forEach((part, i) => {
      if (i % 2 === 1) {
        box.append(el('pre', { class: 'code' }, el('code', null, part.replace(/^\n/, '').replace(/\n$/, ''))));
        return;
      }
      if (i > 0) part = part.replace(/^\n/, '');
      if (i < lstPart.length - 1) part = part.replace(/\n$/, '');
      box.append(...inline(part));
    });
    return box;
  }


  function icon(name) {
    const span = document.createElement('span');
    span.className = 'ico';
    span.setAttribute('aria-hidden', 'true');
    span.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" '
      + 'stroke-linecap="round" stroke-linejoin="round">' + ICONS[name] + '</svg>';
    return span;
  }


  function iconBtn(name, label, onclick, cls, badge) {
    return el('button', { class: 'ibtn' + (cls ? ' ' + cls : ''), 'aria-label': label, title: label, onclick },
      icon(name),
      badge != null ? el('span', { class: 'badge' }, String(badge)) : null);
  }


  function spacer() {
    return el('span', { class: 'spacer' });
  }


  function show(...children) {
    elApp.replaceChildren(...children.filter(c => c != null));
    window.scrollTo(0, 0);
  }


  /** bottom bar: left, centre, right; no arguments hides it */
  function bar(...children) {
    elBar.replaceChildren(...children.map(c => c == null ? spacer() : c));
    elBar.hidden = children.length === 0;
  }


  /**
   * @param hashHomeNew where the home button goes; null hides it
   * @param sub the line under the header, { title, meta }, kept in view; left out it is hidden
   */
  function header(title, hashHomeNew, sub) {
    elTitle.textContent = title;
    hashHome = hashHomeNew;
    btnHome.hidden = hashHome == null;
    elSub.hidden = sub == null;
    document.body.classList.toggle('has-sub', sub != null);
    elSubTitle.replaceChildren(...(sub ? inline(sub.title) : []));
    elSubMeta.textContent = sub ? sub.meta : '';
    elSubTools.replaceChildren();
  }


  function nav(hash) {
    if (location.hash === hash) route();
    else location.hash = hash;
  }


  function plural(cnt, word) {
    return cnt + ' ' + word + (cnt === 1 ? '' : 's');
  }


  function minutes(cnt) {
    return cnt + ' min';
  }

  // ---------------------------------------------------------------- data

  async function fetchJson(url) {
    const resp = await fetch(url, { cache: 'no-cache' });
    if (resp.status === 404) return null;
    if (!resp.ok) throw new Error(resp.status + ' ' + url);
    return resp.json();
  }


  function renderError(err) {
    header(TXT_SITE, HASH_MAIN);
    bar();
    show(el('div', { class: 'card error' }, String(err.message || err)));
  }


  /** @return the document, null when it is unknown (404) or after an error has been rendered */
  async function load(url, txtUnknown) {
    show(el('p', { class: 'muted' }, TXT_LOADING));
    try {
      const doc = await fetchJson(url);
      if (doc == null) renderError(new Error(txtUnknown));
      return doc;
    }
    catch (err) {
      renderError(err);
      return null;
    }
  }

  // ---------------------------------------------------------------- learning paths

  function pathHash(idPath) {
    return '#/p/' + encodeURIComponent(idPath);
  }


  function lessonHash(idPath, idLesson) {
    return pathHash(idPath) + '/' + encodeURIComponent(idLesson);
  }


  /** main page: one entry per learning path */
  async function renderHome() {
    header(TXT_SITE, null);
    bar();
    const lst = await load(API_PATHS, 'No learning paths');
    if (!lst) return;
    show(...lst.map(p => el('button', { class: 'topic', onclick: () => nav(pathHash(p.id)) },
      el('span', { class: 'title' }, p.title),
      el('span', { class: 'desc' }, p.summary),
      el('span', { class: 'meta' }, plural(p.cntLessons, 'lesson') + TXT_DOT + minutes(p.minutes)))));
  }


  /** a learning path: its summary and its lessons, each a link to its page */
  async function renderPath(idPath) {
    header(TXT_SITE, HASH_MAIN);
    bar();
    const doc = await load(API_PATHS + '/' + encodeURIComponent(idPath), 'Unknown learning path: ' + idPath);
    if (!doc) return;
    header(doc.path.title, HASH_MAIN);

    const cntMinutes = doc.lessons.reduce((sum, l) => sum + l.minutes, 0);
    const rows = doc.lessons.map((l, i) => el('a', { class: 'row lesson-link', href: lessonHash(idPath, l.id) },
      el('span', { class: 'num' }, String(i + 1)),
      el('span', { class: 'q' }, el('span', { class: 'title' }, ...inline(l.title)),
        el('span', { class: 'a' }, minutes(l.minutes))),
      el('span', { class: 'go muted' }, icon('next'))));
    show(
      isDebug() ? el('a', { class: 'check-link small', href: checkPathHash(idPath) }, TXT_CHECK) : null,
      el('div', { class: 'card intro' },
        el('p', null, ...inline(doc.path.summary)),
        el('p', { class: 'muted small' }, plural(doc.lessons.length, 'lesson') + TXT_DOT + minutes(cntMinutes))),
      el('nav', { class: 'lessons', 'aria-label': 'Lessons' }, ...rows,
        doc.path.flashcards ? el('a', { class: 'row lesson-link', href: '#/t/' + encodeURIComponent(doc.path.flashcards) },
          el('span', { class: 'num' }, icon('cards')),
          el('span', { class: 'q' }, el('span', { class: 'title' }, TXT_FLASHCARDS),
            el('span', { class: 'a' }, 'Questions on the lessons')),
          el('span', { class: 'go muted' }, icon('next'))) : null));
  }


  /** one block of a lesson body: a heading, a paragraph or a list */
  function block(b) {
    if (b.h != null) return el('h3', null, ...inline(b.h));
    if (b.p != null) {
      const p = rich(b.p);
      p.classList.add('para');
      return p;
    }
    return el('ul', null, ...b.ul.map(item => el('li', null, ...inline(item))));
  }


  // ---------------------------------------------------------------- reading aloud

  /** stops the lesson being read aloud, if any */
  function stopReading() {
    if (!reading) return;
    reading.audio.pause();
    reading.audio.removeAttribute('src');
    reading.lstEl.forEach(e => e.classList.remove('speaking'));
    reading = null;
  }


  function setPlaying(state, playing) {
    const label = playing ? 'Pause' : 'Listen';
    state.btn.replaceChildren(icon(playing ? 'pause' : 'play'));
    state.btn.setAttribute('aria-label', label);
    state.btn.title = label;
  }


  /** plays the first block from index i on that has a recording; past the last block, stops */
  function playFrom(state, i) {
    state.lstEl.forEach(e => e.classList.remove('speaking'));
    while (i < state.lstName.length && !state.lstName[i]) i++;
    if (i >= state.lstName.length) {
      setPlaying(state, false);
      if (reading === state) reading = null;
      return;
    }
    state.pos = i;
    const elBlock = state.lstEl[i];
    elBlock.classList.add('speaking');
    elBlock.scrollIntoView({ block: 'center', behavior: 'smooth' });
    state.audio.src = API_AUDIO + state.lstName[i];
    state.audio.play().then(() => setPlaying(state, true), () => setPlaying(state, false));
  }


  /**
   * adds Listen to a lesson, beside its title under the header, when the audio manifest names a recording for its
   * blocks; without a manifest, or for a lesson it does not name block for block, nothing is added
   */
  async function addListen(idPath, lesson, elArticle) {
    let manifest = null;
    try {
      manifest = await fetchJson(API_AUDIO + 'manifest.json');
    }
    catch (err) {
      return;
    }
    const lessons = manifest && manifest.paths ? manifest.paths[idPath] : null;
    const lstName = lessons ? lessons[lesson.id] : null;
    if (!Array.isArray(lstName) || lstName.length !== lesson.body.length || !lstName.some(n => n)) return;
    if (!elArticle.isConnected) return;

    const state = { audio: new Audio(), btn: null, lstEl: Array.from(elArticle.children), lstName, pos: -1 };
    state.btn = iconBtn('play', 'Listen', () => {
      if (reading !== state) {
        stopReading();
        reading = state;
        playFrom(state, 0);
      }
      else if (state.audio.paused) {
        state.audio.play().then(() => setPlaying(state, true), () => setPlaying(state, false));
      }
      else {
        state.audio.pause();
        setPlaying(state, false);
      }
    }, 'listen');
    state.audio.addEventListener('ended', () => {
      if (reading === state) playFrom(state, state.pos + 1);
    });
    elSubTools.replaceChildren(state.btn);
  }


  /** one lesson: title and position under the header, the text; the bar goes to the previous and the next lesson */
  async function renderLesson(idPath, idLesson) {
    header(TXT_SITE, pathHash(idPath));
    bar();
    const doc = await load(API_PATHS + '/' + encodeURIComponent(idPath), 'Unknown learning path: ' + idPath);
    if (!doc) return;
    const idx = doc.lessons.findIndex(l => l.id === idLesson);
    if (idx < 0) {
      renderError(new Error('Unknown lesson: ' + idLesson));
      return;
    }
    const lesson = doc.lessons[idx];
    const cnt = doc.lessons.length;
    header(doc.path.title, pathHash(idPath), { title: lesson.title, meta: 'Lesson ' + (idx + 1) + ' of ' + cnt });

    const elArticle = el('article', { class: 'lesson' }, ...lesson.body.map(block));
    show(isDebug() ? el('a', { class: 'check-link small', href: checkHash(idPath, lesson.id) }, TXT_CHECK) : null,
      elArticle);
    addListen(idPath, lesson, elArticle);

    const btnPrev = iconBtn('prev', 'Previous lesson', () => nav(lessonHash(idPath, doc.lessons[idx - 1].id)));
    if (idx === 0) btnPrev.disabled = true;
    const btnNext = idx + 1 < cnt
      ? iconBtn('next', 'Next lesson', () => nav(lessonHash(idPath, doc.lessons[idx + 1].id)), 'primary')
      : iconBtn('list', 'All lessons', () => nav(pathHash(idPath)), 'primary');
    bar(btnPrev, el('span', { class: 'counter' }, (idx + 1) + ' of ' + cnt), btnNext);
  }

  // ---------------------------------------------------------------- the shadow page of a lesson

  function checkHash(idPath, idLesson) {
    return HASH_CHECK + encodeURIComponent(idPath) + '/' + encodeURIComponent(idLesson);
  }


  function checkPathHash(idPath) {
    return HASH_CHECK + encodeURIComponent(idPath);
  }


  function reviewUrl(idPath, idLesson) {
    return API_REVIEW + encodeURIComponent(idPath) + '/' + encodeURIComponent(idLesson);
  }


  /** stops the shadow page's player, if any, and saves what was typed and is not saved yet */
  function stopChecking() {
    if (!checking) return;
    checking.audio.pause();
    checking.audio.removeAttribute('src');
    checking.lstNote.forEach(note => note && note.flush());
    checking = null;
  }


  /** marks the block whose recording is playing */
  function markChecking(state) {
    state.lstRow.forEach((r, i) => r.classList.toggle('playing', i === state.idx && !state.audio.paused));
  }


  /** plays block i's recording: on from where it was paused, else from the start */
  function checkPlay(state, i, name) {
    if (state.idx !== i) {
      state.audio.pause();
      state.idx = i;
      state.audio.src = API_AUDIO + name;
    }
    state.audio.play().catch(() => markChecking(state));
  }


  function checkPause(state, i) {
    if (state.idx === i) state.audio.pause();
  }


  /** stops block i's recording and goes back to its start */
  function checkStop(state, i) {
    if (state.idx !== i) return;
    state.audio.pause();
    state.audio.currentTime = 0;
  }


  /** @return the local time of an ISO instant, for the save status */
  function timeOf(iso) {
    const d = new Date(iso);
    return isNaN(d) ? iso : d.toLocaleString();
  }


  /**
   * the owner's check of one block: OK and a comment, stored on the server with the recording it was made on; saved
   * when OK changes, and when typing has paused or the field is left
   * @return { elNote, entry(), earlier(), flush() }
   */
  function checkNote(state, elRow, i, name, stored) {
    const elOk = el('input', { type: 'checkbox' });
    const elComment = el('textarea', { class: 'comment', rows: '3', placeholder: TXT_COMMENT,
      'aria-label': 'Edits and comments on block ' + (i + 1) });
    const elStatus = el('span', { class: 'muted small' });
    const elEarlier = el('p', { class: 'earlier small', hidden: true }, TXT_EARLIER);
    if (stored) {
      elOk.checked = !!stored.ok;
      elComment.value = stored.comment || '';
      elEarlier.hidden = (stored.recording || null) === name;
      elStatus.textContent = 'Saved ' + timeOf(stored.updated);
    }
    elRow.classList.toggle('done', elOk.checked);
    let timer = null;
    let dirty = false;

    function entry() {
      return { recording: name, ok: elOk.checked, comment: elComment.value };
    }

    async function save() {
      clearTimeout(timer);
      timer = null;
      if (!dirty) return;
      dirty = false;
      elStatus.textContent = 'Saving…';
      try {
        const resp = await fetch(state.urlReview + '/' + i, { method: 'PUT', keepalive: true,
          headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(entry()) });
        if (!resp.ok) throw new Error(String(resp.status));
        const saved = await resp.json();
        elStatus.textContent = saved.updated ? 'Saved ' + timeOf(saved.updated) : 'Cleared';
        elEarlier.hidden = true;
      }
      catch (err) {
        dirty = true;
        elStatus.textContent = 'Not saved (' + (err.message || err) + ')';
      }
    }

    elOk.addEventListener('change', () => {
      elRow.classList.toggle('done', elOk.checked);
      if (state.markAllOk) state.markAllOk();
      dirty = true;
      save();
    });
    elComment.addEventListener('input', () => {
      dirty = true;
      elStatus.textContent = 'Not saved yet';
      clearTimeout(timer);
      timer = setTimeout(save, MS_SAVE);
    });
    elComment.addEventListener('blur', save);

    const elNote = el('div', { class: 'note' }, elEarlier, elComment,
      el('div', { class: 'note-foot' }, el('label', { class: 'ok' }, elOk, 'OK'), spacer(), elStatus));
    return { elNote, entry, earlier: () => !elEarlier.hidden, flush: () => { if (dirty) save(); } };
  }


  /**
   * one block of the shadow page: its number, play, pause and stop, the block as the lesson shows it, the text spoken
   * where the manifest carries it, and the owner's check where the host stores it
   * @return { elRow, note }; note null where the host stores no check
   */
  function checkBlock(state, b, i, name, text, hasTexts, stored) {
    const lstCtl = name
      ? [iconBtn('play', 'Play block ' + (i + 1), () => checkPlay(state, i, name), 'play'),
        iconBtn('pause', 'Pause block ' + (i + 1), () => checkPause(state, i)),
        iconBtn('stop', 'Stop block ' + (i + 1), () => checkStop(state, i))]
      : [el('span', { class: 'muted small' }, hasTexts && text == null ? 'Nothing to speak' : 'No recording')];
    const elRow = el('section', { class: 'card check' },
      el('div', { class: 'check-head' }, el('span', { class: 'num' }, String(i + 1)), spacer(), ...lstCtl),
      el('div', { class: 'lesson' }, block(b)),
      hasTexts && text != null
        ? el('p', { class: 'spoken small' }, el('span', { class: 'label' }, 'Spoken: '), text)
        : null);
    const note = state.urlReview ? checkNote(state, elRow, i, name, stored) : null;
    if (note) elRow.append(note.elNote);
    return { elRow, note };
  }


  /** @return the lesson's recordings and spoken texts in the manifest: { lstName, lstText }, lstText null without */
  function audioOf(manifest, idPath, idLesson) {
    const lessons = manifest && manifest.paths ? manifest.paths[idPath] : null;
    const texts = manifest && manifest.texts ? manifest.texts[idPath] : null;
    return { lstName: lessons && Array.isArray(lessons[idLesson]) ? lessons[idLesson] : [],
      lstText: texts && Array.isArray(texts[idLesson]) ? texts[idLesson] : null };
  }


  /** @return the stored check of each block of the lesson: { ok, comment, earlier } */
  function checksStored(idPath, lesson, manifest, review) {
    const lstName = audioOf(manifest, idPath, lesson.id).lstName;
    return lesson.body.map((_, i) => {
      const s = review && review.blocks ? review.blocks[String(i)] : null;
      return s ? { ok: !!s.ok, comment: s.comment || '', earlier: (s.recording || null) !== (lstName[i] || null) }
        : { ok: false, comment: '', earlier: false };
    });
  }


  /**
   * @param lstCheck the check of each block: { ok, comment, earlier }
   * @return the edits of the lesson, for a session: every block marked OK or commented, with its text, what was
   *         spoken and its recording, and the blocks not checked yet
   */
  function editsOf(idPath, lesson, manifest, lstCheck) {
    const audio = audioOf(manifest, idPath, lesson.id);
    const lstBlocks = [];
    const lstOpen = [];
    lesson.body.forEach((b, i) => {
      const c = lstCheck[i];
      if (!c.ok && !c.comment.trim()) {
        lstOpen.push(i);
        return;
      }
      const kind = b.h != null ? 'h' : b.p != null ? 'p' : 'ul';
      lstBlocks.push({ block: i, kind, text: b[kind],
        spoken: audio.lstText && audio.lstText[i] != null ? audio.lstText[i] : null,
        recording: audio.lstName[i] || null, ok: c.ok, comment: c.comment, earlierRecording: c.earlier });
    });
    return { schemaVersion: 1, path: idPath, lesson: lesson.id, title: lesson.title,
      engine: manifest && manifest.engine ? manifest.engine : null,
      voice: manifest && manifest.voice ? manifest.voice : null,
      blocks: lstBlocks, notChecked: lstOpen };
  }


  /** offers text as a file to download */
  function download(nameFile, text) {
    const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
    const elLink = el('a', { href: url, download: nameFile, hidden: true });
    document.body.append(elLink);
    elLink.click();
    elLink.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }


  /** a dialogue with the edits as JSON, to copy into a session */
  function showEdits(edits) {
    const elText = el('textarea', { class: 'edits-json', readonly: '', rows: '18', 'aria-label': TXT_EDITS });
    elText.value = JSON.stringify(edits, null, 2);
    const elStatus = el('span', { class: 'muted small' });
    const dlg = el('dialog', { class: 'edits' },
      el('p', { class: 'small' }, plural(edits.blocks.length, 'block') + ' checked, '
        + edits.notChecked.length + ' not. Copy this into a session.'),
      elText,
      el('div', { class: 'note-foot' },
        el('button', { class: 'primary', onclick: copy }, 'Copy'), elStatus, spacer(),
        el('button', { onclick: () => dlg.close() }, 'Close')));

    async function copy() {
      try {
        await navigator.clipboard.writeText(elText.value);
        elStatus.textContent = 'Copied';
      }
      catch (err) {
        elText.focus();
        elText.select();
        elStatus.textContent = 'Selected: copy it by hand';
      }
    }

    dlg.addEventListener('close', () => dlg.remove());
    document.body.append(dlg);
    dlg.showModal();
  }


  /** the shadow page of a lesson: every block with its own recording and the owner's check, block by block */
  async function renderCheck(idPath, idLesson) {
    const cntMine = cntRoute;
    header(TXT_CHECK, checkPathHash(idPath));
    bar();
    const doc = await load(API_PATHS + '/' + encodeURIComponent(idPath), 'Unknown learning path: ' + idPath);
    if (!doc) return;
    const idx = doc.lessons.findIndex(l => l.id === idLesson);
    if (idx < 0) {
      renderError(new Error('Unknown lesson: ' + idLesson));
      return;
    }
    const lesson = doc.lessons[idx];
    const cnt = doc.lessons.length;
    let manifest = null;
    let review = null;
    try {
      manifest = await fetchJson(API_AUDIO + FILE_MANIFEST);
      review = await fetchJson(reviewUrl(idPath, idLesson));
    }
    catch (err) {
      renderError(err);
      return;
    }
    if (cntMine !== cntRoute) return;
    header(TXT_CHECK, checkPathHash(idPath),
      { title: lesson.title, meta: doc.path.title + TXT_DOT + 'Lesson ' + (idx + 1) + ' of ' + cnt });

    const audio = audioOf(manifest, idPath, idLesson);
    const lstName = audio.lstName;
    const hasTexts = audio.lstText != null;
    const blocksStored = review && review.blocks ? review.blocks : {};
    const state = { audio: new Audio(), idx: -1, lstRow: [], lstNote: [], lstText: hasTexts ? audio.lstText : [],
      urlReview: review ? reviewUrl(idPath, idLesson) : null };
    for (const type of ['play', 'pause', 'ended']) {
      state.audio.addEventListener(type, () => markChecking(state));
    }
    lesson.body.forEach((b, i) => {
      const blk = checkBlock(state, b, i, lstName[i] || null, state.lstText[i], hasTexts, blocksStored[String(i)]);
      state.lstRow.push(blk.elRow);
      state.lstNote.push(blk.note);
    });
    checking = state;

    const cntRecorded = lesson.body.filter((_, i) => lstName[i]).length;
    let txtState;
    if (!manifest) txtState = 'This build has no audio.';
    else if (lstName.length !== lesson.body.length)
      txtState = 'The audio names ' + plural(lstName.length, 'block') + '; the lesson has ' + lesson.body.length + '.';
    else txtState = cntRecorded + ' of ' + plural(lesson.body.length, 'block') + ' recorded.';
    if (manifest && manifest.voice) txtState += TXT_DOT + 'Voice ' + manifest.voice;
    if (!state.urlReview) txtState += TXT_DOT + 'Checks are not stored on this host.';
    const btnEdits = state.urlReview ? el('button', { class: 'primary get-edits', onclick: () => {
      state.lstNote.forEach(note => note.flush());
      showEdits(editsOf(idPath, lesson, manifest,
        state.lstNote.map(note => Object.assign(note.entry(), { earlier: note.earlier() }))));
    } }, TXT_EDITS) : null;
    if (btnEdits) {
      // green once every block is marked OK
      state.markAllOk = () => btnEdits.classList.toggle('all-ok', state.lstNote.every(note => note.entry().ok));
      state.markAllOk();
    }
    show(el('p', { class: 'muted small' }, txtState), ...state.lstRow, btnEdits);

    const btnPrev = iconBtn('prev', 'Previous lesson', () => nav(checkHash(idPath, doc.lessons[idx - 1].id)));
    if (idx === 0) btnPrev.disabled = true;
    const btnNext = idx + 1 < cnt
      ? iconBtn('next', 'Next lesson', () => nav(checkHash(idPath, doc.lessons[idx + 1].id)), 'primary')
      : iconBtn('list', 'All lessons', () => nav(checkPathHash(idPath)), 'primary');
    bar(btnPrev, el('span', { class: 'counter' }, (idx + 1) + ' of ' + cnt), btnNext);
  }


  /** @return the name of the file of a path's edits: edits-<path>-<UTC time>.json */
  function editsFileName(idPath) {
    return 'edits-' + idPath + '-' + new Date().toISOString().replace(/[-:]/g, '').replace(/\.\d+Z$/, 'Z') + '.json';
  }


  /**
   * the shadow page of a learning path: for each lesson how far the editor's check has come - blocks OK, commented,
   * not checked, checked on an earlier recording - each a link to the lesson's shadow page; then Get edits, the edits
   * of every lesson as one JSON file, green when every block of the path is OK
   */
  async function renderCheckPath(idPath) {
    const cntMine = cntRoute;
    header(TXT_CHECK, pathHash(idPath));
    bar();
    const doc = await load(API_PATHS + '/' + encodeURIComponent(idPath), 'Unknown learning path: ' + idPath);
    if (!doc) return;
    let manifest = null;
    let lstReview = [];
    try {
      manifest = await fetchJson(API_AUDIO + FILE_MANIFEST);
      lstReview = await Promise.all(doc.lessons.map(l => fetchJson(reviewUrl(idPath, l.id))));
    }
    catch (err) {
      renderError(err);
      return;
    }
    if (cntMine !== cntRoute) return;
    header(TXT_CHECK, pathHash(idPath), { title: doc.path.title, meta: plural(doc.lessons.length, 'lesson') });
    if (lstReview.some(r => !r)) {
      show(el('p', { class: 'muted' }, 'Checks are not stored on this host.'));
      return;
    }

    const lstEdits = doc.lessons.map((l, i) => editsOf(idPath, l, manifest,
      checksStored(idPath, l, manifest, lstReview[i])));
    const total = { blocks: 0, ok: 0, comment: 0, open: 0, earlier: 0 };
    const rows = doc.lessons.map((l, i) => {
      const e = lstEdits[i];
      const cnt = { blocks: l.body.length, ok: e.blocks.filter(b => b.ok).length,
        comment: e.blocks.filter(b => b.comment.trim()).length, open: e.notChecked.length,
        earlier: e.blocks.filter(b => b.earlierRecording).length };
      Object.keys(total).forEach(k => { total[k] += cnt[k]; });
      const isDone = cnt.ok === cnt.blocks;
      return el('a', { class: 'row lesson-link check-lesson', href: checkHash(idPath, l.id) },
        el('span', { class: 'mark ' + (isDone ? 'ok' : 'bad') }, icon(isDone ? 'check' : 'cross')),
        el('span', { class: 'q' }, el('span', { class: 'title' }, ...inline((i + 1) + '. ' + l.title)),
          el('span', { class: 'a' }, progress(cnt))),
        el('span', { class: 'go muted' }, icon('next')));
    });
    const edits = { schemaVersion: 1, path: idPath, title: doc.path.title,
      engine: manifest && manifest.engine ? manifest.engine : null,
      voice: manifest && manifest.voice ? manifest.voice : null, lessons: lstEdits };
    show(
      el('p', { class: 'muted small' }, progress(total)),
      el('nav', { class: 'lessons', 'aria-label': 'Lessons' }, ...rows),
      el('button', { class: 'primary get-edits' + (total.blocks && total.ok === total.blocks ? ' all-ok' : ''),
        onclick: () => download(editsFileName(idPath), JSON.stringify(edits, null, 2)) }, TXT_EDITS));
  }


  /** @return how far a check has come: OK of all blocks, comments, not checked, checked on an earlier recording */
  function progress(cnt) {
    const lstPart = [cnt.ok + ' of ' + plural(cnt.blocks, 'block') + ' OK', plural(cnt.comment, 'comment')];
    if (cnt.open) lstPart.push(cnt.open + ' not checked');
    if (cnt.earlier) lstPart.push(cnt.earlier + ' on an earlier recording');
    return lstPart.join(TXT_DOT);
  }

  // ---------------------------------------------------------------- flashcards

  function topicHash(topic) {
    return '#/t/' + encodeURIComponent(topic.id);
  }


  function groupHash(group) {
    return '#/g/' + encodeURIComponent(group);
  }


  /**
   * @return the learning path whose flashcards the topic is; else the courses of its group; else the flashcard
   *         courses
   */
  function topicHomeHash(topic) {
    if (topic.hashPath) return topic.hashPath;
    return topic.group ? groupHash(topic.group) : HASH_FLASHCARDS;
  }


  /**
   * @return { id, title, group, hashPath, cards } or null if unknown; group is null when the course has none; hashPath
   *         is the learning path whose flashcards the course is, else null
   */
  async function loadTopic(id) {
    const course = await fetchJson(API_COURSES + '/' + encodeURIComponent(id));
    if (!course) return null;
    const lstPaths = await fetchJson(API_PATHS) || [];
    const path = lstPaths.find(p => p.flashcards === id);
    return { id, title: course.course.title, group: course.course.group || null,
      hashPath: path ? pathHash(path.id) : null, cards: course.cards };
  }


  function courseButton(c) {
    return el('button', { class: 'topic', onclick: () => nav('#/t/' + encodeURIComponent(c.id)) },
      el('span', { class: 'title' }, c.title),
      el('span', { class: 'desc' }, plural(c.cntCards, 'question')));
  }


  /**
   * the flashcard courses: one entry per group, in order of first appearance in the course list, which the service
   * orders; a course without a group is its own entry
   */
  async function renderFlashcards() {
    header(TXT_FLASHCARDS, HASH_MAIN);
    bar();
    const lst = await load(API_COURSES, 'No courses');
    if (!lst) return;

    const mapGroup = new Map();
    const lstEntries = [];
    for (const c of lst) {
      if (!c.group) {
        lstEntries.push(courseButton(c));
        continue;
      }
      let g = mapGroup.get(c.group);
      if (!g) {
        g = { cntCourses: 0, cntCards: 0, elDesc: el('span', { class: 'desc' }) };
        mapGroup.set(c.group, g);
        lstEntries.push(el('button', { class: 'topic', onclick: () => nav(groupHash(c.group)) },
          el('span', { class: 'title' }, c.group), g.elDesc));
      }
      g.cntCourses++;
      g.cntCards += c.cntCards;
    }
    for (const g of mapGroup.values()) {
      g.elDesc.textContent = plural(g.cntCourses, 'course') + TXT_DOT + plural(g.cntCards, 'question');
    }

    show(
      el('p', { class: 'muted small' }, 'Pick a course. Think of the answer first, then reveal the choices.'),
      ...lstEntries);
  }


  async function renderGroup(group) {
    header(group, HASH_FLASHCARDS);
    bar();
    const lst = await load(API_COURSES, 'No courses');
    if (!lst) return;

    const lstCourses = lst.filter(c => c.group === group);
    if (!lstCourses.length) {
      renderError(new Error('Unknown course: ' + group));
      return;
    }
    show(...lstCourses.map(courseButton));
  }


  function startRun(topic) {
    run.topic = topic;
    run.lstAll = topic.cards.map((_, i) => i);
    run.order = run.lstAll.slice();
    run.pos = 0;
    run.results = {};
    run.state = {};
    run.single = false;
    run.done = false;
  }


  /** @return indexes into card.choices: the correct one plus show-1 random incorrect ones, shuffled */
  function buildChoices(card) {
    const idxCorrect = card.choices.findIndex(c => c.correct);
    const lstWrong = card.choices.map((_, i) => i).filter(i => i !== idxCorrect);
    const cnt = Math.max(2, Math.min(card.show || DEFAULT_SHOW, card.choices.length));
    return shuffle([idxCorrect, ...shuffle(lstWrong).slice(0, cnt - 1)]);
  }


  function renderQuestion() {
    const topic = run.topic;
    const qi = run.order[run.pos];
    const card = topic.cards[qi];
    let state = run.state[qi];
    const isLast = run.single || run.pos + 1 >= run.order.length;

    header(topic.title, topicHomeHash(topic));

    const elChoices = el('div', { class: 'choices' });
    const elFeedback = el('div', { class: 'card feedback', hidden: true });
    const btnReveal = iconBtn('eye', 'Show choices', reveal, 'primary wide');
    const btnPrev = run.single ? null : iconBtn('prev', 'Previous', prev);
    const btnNext = isLast ? iconBtn('list', 'Summary', next) : iconBtn('next', 'Next', next);
    const elCounter = run.single ? null : el('span', { class: 'counter' }, (run.pos + 1) + ' of ' + run.order.length);
    if (btnPrev && run.pos === 0) btnPrev.disabled = true;

    function reveal() {
      if (!state) state = run.state[qi] = { choices: buildChoices(card), picked: null };
      btnReveal.remove();
      state.choices.forEach(ci => elChoices.append(el('button', { class: 'choice', onclick: () => pick(ci) }, rich(card.choices[ci].text))));
      if (state.picked != null) mark();
    }

    function pick(ci) {
      if (state.picked != null) return;
      state.picked = ci;
      run.results[qi] = { correct: card.choices[ci].correct };
      mark();
    }

    function mark() {
      const correct = card.choices[state.picked].correct;
      Array.from(elChoices.children).forEach((b, i) => {
        const ci = state.choices[i];
        b.disabled = true;
        b.classList.add(card.choices[ci].correct ? 'ok' : ci === state.picked ? 'bad' : 'dim');
        if (card.choices[ci].explanation && !b.querySelector('.why'))
          b.append(el('div', { class: 'why' }, rich(card.choices[ci].explanation)));
      });
      elFeedback.replaceChildren(...[
        el('div', { class: 'verdict ' + (correct ? 'ok' : 'bad'), 'aria-label': correct ? 'Correct' : 'Wrong' },
          icon(correct ? 'check' : 'cross')),
        card.explanation ? el('p', { class: 'explanation small' }, rich(card.explanation)) : null,
        card.reference ? el('a', { class: 'ref small', href: card.reference.url, target: '_blank', rel: 'noopener noreferrer' },
          icon('link'), el('span', null, card.reference.title)) : null
      ].filter(c => c != null));
      elFeedback.hidden = false;
      btnNext.classList.add('primary');
    }

    function prev() {
      if (run.pos === 0) return;
      run.pos--;
      renderQuestion();
    }

    function next() {
      if (isLast) {
        nav(topicHash(topic) + '/end');
        return;
      }
      run.pos++;
      renderQuestion();
    }

    show(
      el('div', { class: 'card' }, el('div', { class: 'prompt' }, rich(card.prompt))),
      btnReveal,
      elChoices,
      elFeedback
    );
    bar(btnPrev, elCounter, btnNext);
    if (state) reveal();
  }


  function renderSummary() {
    const topic = run.topic;
    run.done = true;
    header(topic.title, topicHomeHash(topic));

    const lstMissed = run.lstAll.filter(i => run.results[i] && !run.results[i].correct);

    const rows = run.lstAll.map(qi => {
      const card = topic.cards[qi];
      const r = run.results[qi];
      const cls = !r ? 'none' : r.correct ? 'ok' : 'bad';
      return el('button', { class: 'row', onclick: () => revisit(qi) },
        el('span', { class: 'mark ' + cls }, r ? icon(r.correct ? 'check' : 'cross') : TXT_DASH),
        el('span', { class: 'q' }, rich(card.prompt), el('span', { class: 'a' }, rich(card.choices.find(c => c.correct).text))),
        el('span', { class: 'go muted' }, icon('next')));
    });

    function revisit(qi) {
      run.single = true;
      run.order = [qi];
      run.pos = 0;
      delete run.state[qi];
      renderQuestion();
    }

    function redoMissed() {
      run.single = false;
      run.done = false;
      run.order = lstMissed.slice();
      run.pos = 0;
      for (const i of lstMissed) {
        delete run.results[i];
        delete run.state[i];
      }
      nav(topicHash(topic));
    }

    function restart() {
      startRun(topic);
      nav(topicHash(topic));
    }

    const cntAnswered = run.lstAll.filter(i => run.results[i]).length;
    const cntCorrect = run.lstAll.filter(i => run.results[i] && run.results[i].correct).length;
    const cntOpen = run.lstAll.length - cntAnswered;
    const pct = cntAnswered ? Math.round(100 * cntCorrect / cntAnswered) : 0;
    const elScore = el('div', { class: 'card score' },
      el('div', { class: 'pct' }, pct + ' %'),
      el('div', { class: 'muted small' }, cntCorrect + ' of ' + plural(cntAnswered, 'answer') + ' correct'
        + (cntOpen ? TXT_DOT + cntOpen + ' unanswered' : '')));

    show(elScore, ...rows);
    bar(
      iconBtn('restart', 'Restart topic', restart),
      null,
      lstMissed.length ? iconBtn('retry', 'Redo missed', redoMissed, 'primary', lstMissed.length) : null);
  }


  async function routeTopic(id, isEnd) {
    if (isEnd) {
      if (!run.topic || run.topic.id !== id) {
        nav('#/t/' + encodeURIComponent(id));
        return;
      }
      renderSummary();
      return;
    }
    if (!run.topic || run.topic.id !== id || run.done || run.single) {
      let topic;
      try {
        topic = await loadTopic(id);
      }
      catch (err) {
        renderError(err);
        return;
      }
      if (!topic) {
        renderError(new Error('Unknown topic: ' + id));
        return;
      }
      startRun(topic);
    }
    renderQuestion();
  }

  // ---------------------------------------------------------------- usage statistics

  /** tells the service which page was opened; the debug pages are not counted */
  function record(hash) {
    if (hash.startsWith('#/debug/')) return;
    fetch(API_STATS, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ route: hash.slice(1) || '/' }),
      credentials: 'same-origin',
      keepalive: true
    }).then(resp => {
      if (resp.status === 204) showNotice();
    }).catch(() => {});
  }


  /** the notice about the statistics cookie, above the bottom bar, until it is acknowledged */
  function showNotice() {
    if (document.getElementById('notice')) return;
    if (document.cookie.split(';').some(c => c.trim() === COOKIE_NOTICE + '=1')) return;
    const box = el('div', { id: 'notice', role: 'status' },
      el('p', null, TXT_NOTICE),
      el('button', {
        class: 'primary',
        onclick: () => {
          document.cookie = COOKIE_NOTICE + '=1; Max-Age=' + SEC_NOTICE + '; Path=/; SameSite=Lax'
            + (location.protocol === 'https:' ? '; Secure' : '');
          box.remove();
        }
      }, 'OK'));
    document.getElementById('foot').prepend(box);
  }

  // ---------------------------------------------------------------- routing

  function route() {
    stopReading();
    stopChecking();
    cntRoute++;
    const hash = location.hash || HASH_MAIN;
    record(hash);
    let m;
    if ((m = /^#\/p\/([^/]+)$/.exec(hash))) return renderPath(decodeURIComponent(m[1]));
    if ((m = /^#\/p\/([^/]+)\/([^/]+)$/.exec(hash))) return renderLesson(decodeURIComponent(m[1]), decodeURIComponent(m[2]));
    if (hash === HASH_FLASHCARDS) return renderFlashcards();
    if ((m = /^#\/g\/([^/]+)$/.exec(hash))) return renderGroup(decodeURIComponent(m[1]));
    if ((m = /^#\/t\/([^/]+)(\/end)?$/.exec(hash))) return routeTopic(decodeURIComponent(m[1]), !!m[2]);
    if ((m = /^#\/debug\/p\/([^/]+)$/.exec(hash)) && isDebug()) return renderCheckPath(decodeURIComponent(m[1]));
    if ((m = /^#\/debug\/p\/([^/]+)\/([^/]+)$/.exec(hash)) && isDebug())
      return renderCheck(decodeURIComponent(m[1]), decodeURIComponent(m[2]));
    return renderHome();
  }


  /** @return true for localhost, a name under .localhost, 127.x.x.x and ::1 */
  function isLoopback(host) {
    return host === 'localhost' || host.endsWith('.localhost') || /^127\./.test(host) || host === '[::1]' || host === '::1';
  }


  /** @return the echelon the host name says: LAB, DEV, STG, RC or Local; null for anything else */
  function echelonOf() {
    const host = location.hostname;
    return MAP_ECHELON[host.split('.')[0]] || (isLoopback(host) ? TXT_LOCAL : null);
  }


  /** @return true where the debug pages are shown: on LAB and on a loopback host */
  function isDebug() {
    const echelon = echelonOf();
    return echelon === MAP_ECHELON.lab || echelon === TXT_LOCAL;
  }


  function showEchelon() {
    const echelon = echelonOf();
    if (!echelon) return;
    elEchelon.textContent = echelon;
    elEchelon.hidden = false;
    document.body.classList.add('has-echelon');
  }


  btnHome.append(icon('home'));
  btnHome.addEventListener('click', () => nav(hashHome || HASH_MAIN));
  showEchelon();
  window.addEventListener('hashchange', route);
  route();
})();
