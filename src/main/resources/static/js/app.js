/*
 * Flashcards - hidden multiple choice trainer.
 * No persistence. Courses come from the service: GET api/courses, GET api/courses/<id> (schemaVersion 1).
 *
 * Routes (hash):
 *   #/                 main page: one entry per course.group; a file without a group is its own entry
 *   #/g/<group>        the course files of one group
 *   #/t/<id>           run course
 *   #/t/<id>/end       summary of the current run
 *
 * Home: from a course, the courses of its group; from a group, the main page.
 * The echelon bar names the echelon from the first label of the host name: dev, stg or rc; Local on a loopback host;
 * none for anything else.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
(() => {
  'use strict';

  const API_COURSES = 'api/courses';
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
    link: '<path d="M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1"/><path d="M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1"/>'
  };

  const TXT_LOADING = 'Loading\u2026';
  const TXT_DASH = '\u2013';
  const TXT_DOT = ' \u00b7 ';
  const HASH_MAIN = '#/';

  /** first label of the host name -> echelon shown in the bar */
  const MAP_ECHELON = { dev: 'DEV', stg: 'STG', rc: 'RC' };
  const TXT_LOCAL = 'Local';

  const elApp = document.getElementById('app');
  const elTitle = document.getElementById('hdrTitle');
  const elBar = document.getElementById('bar');
  const btnHome = document.getElementById('btnHome');
  const elEchelon = document.getElementById('echelon');

  /** where the home button goes, null when it is hidden */
  let hashHome = null;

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
      part.split('`').forEach((seg, j) => {
        if (!seg) return;
        box.append(j % 2 === 1 ? el('code', null, seg) : document.createTextNode(seg));
      });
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


  /** @param hashHomeNew where the home button goes; null hides it */
  function header(title, hashHomeNew) {
    elTitle.textContent = title;
    hashHome = hashHomeNew;
    btnHome.hidden = hashHome == null;
  }


  function nav(hash) {
    if (location.hash === hash) route();
    else location.hash = hash;
  }


  function topicHash(topic) {
    return '#/t/' + encodeURIComponent(topic.id);
  }


  /** @return the courses of the topic's group, or the main page when it has none */
  function topicHomeHash(topic) {
    return topic.group ? groupHash(topic.group) : HASH_MAIN;
  }

  // ---------------------------------------------------------------- data

  async function fetchJson(url) {
    const resp = await fetch(url, { cache: 'no-cache' });
    if (resp.status === 404) return null;
    if (!resp.ok) throw new Error(resp.status + ' ' + url);
    return resp.json();
  }


  /** @return { id, title, group, cards } or null if unknown; group is null when the course has none */
  async function loadTopic(id) {
    const course = await fetchJson(API_COURSES + '/' + encodeURIComponent(id));
    if (!course) return null;
    return { id, title: course.course.title, group: course.course.group || null, cards: course.cards };
  }

  // ---------------------------------------------------------------- screens

  function renderError(err) {
    header('Flashcards', HASH_MAIN);
    bar();
    show(el('div', { class: 'card error' }, String(err.message || err)));
  }


  /** @return the course list from the service, or null after the error has been rendered */
  async function loadList() {
    show(el('p', { class: 'muted' }, TXT_LOADING));
    try {
      return await fetchJson(API_COURSES);
    }
    catch (err) {
      renderError(err);
      return null;
    }
  }


  function groupHash(group) {
    return '#/g/' + encodeURIComponent(group);
  }


  function plural(cnt, word) {
    return cnt + ' ' + word + (cnt === 1 ? '' : 's');
  }


  function courseButton(c) {
    return el('button', { class: 'topic', onclick: () => nav('#/t/' + encodeURIComponent(c.id)) },
      el('span', { class: 'title' }, c.title),
      el('span', { class: 'desc' }, plural(c.cntCards, 'question')));
  }


  /**
   * main page: one entry per group, in order of first appearance in the course list, which the service orders;
   * a course without a group is its own entry
   */
  async function renderHome() {
    header('Flashcards', null);
    bar();
    const lst = await loadList();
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
    header(group, HASH_MAIN);
    bar();
    const lst = await loadList();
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

  // ---------------------------------------------------------------- routing

  async function route() {
    const hash = location.hash || '#/';
    const mGroup = /^#\/g\/([^/]+)$/.exec(hash);
    if (mGroup) {
      renderGroup(decodeURIComponent(mGroup[1]));
      return;
    }
    const m = /^#\/t\/([^/]+)(\/end)?$/.exec(hash);
    if (!m) {
      renderHome();
      return;
    }
    const id = decodeURIComponent(m[1]);
    if (m[2]) {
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


  /** @return true for localhost, a name under .localhost, 127.x.x.x and ::1 */
  function isLoopback(host) {
    return host === 'localhost' || host.endsWith('.localhost') || /^127\./.test(host) || host === '[::1]' || host === '::1';
  }


  function showEchelon() {
    const host = location.hostname;
    const echelon = MAP_ECHELON[host.split('.')[0]] || (isLoopback(host) ? TXT_LOCAL : null);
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
