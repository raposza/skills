/*
 * Raposza Skills - usage statistics page: renders GET report?from=&to= (the days in UTC, yyyy-MM-dd).
 * Every value is inserted as text.
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
(() => {
  'use strict';

  const WEEKDAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
  const TXT_DASH = '–';

  const elReport = document.getElementById('report');
  const elMeta = document.getElementById('meta');
  const elFrom = document.getElementById('from');
  const elTo = document.getElementById('to');
  const names = typeof Intl !== 'undefined' && Intl.DisplayNames ? new Intl.DisplayNames(['en'], { type: 'region' }) : null;


  function el(tag, attrs, ...children) {
    const e = document.createElement(tag);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (k === 'class') e.className = v;
        else if (k === 'style') e.style.cssText = v;
        else e.setAttribute(k, v);
      }
    }
    for (const c of children) {
      if (c == null) continue;
      e.append(typeof c === 'string' || typeof c === 'number' ? document.createTextNode(String(c)) : c);
    }
    return e;
  }


  function num(v) {
    return v == null ? TXT_DASH : String(v);
  }


  function pct(part, whole) {
    return whole ? Math.round(100 * part / whole) + ' %' : TXT_DASH;
  }


  function country(code) {
    if (code === '--') return 'Unknown';
    try {
      return (names && names.of(code)) || code;
    }
    catch (e) {
      return code;
    }
  }


  function tile(value, label) {
    return el('div', { class: 'tile' }, el('div', { class: 'num' }, num(value)), el('div', { class: 'lbl' }, label));
  }


  /** @param head [label, isNumeric] pairs; rows arrays of cells */
  function table(head, rows) {
    return el('table', null,
      el('thead', null, el('tr', null, ...head.map(([h, n]) => el('th', n ? { class: 'n' } : null, h)))),
      el('tbody', null, ...rows.map(r => el('tr', null,
        ...r.map((c, i) => el('td', head[i][1] ? { class: 'n' } : null, c))))));
  }


  function barOf(value, max) {
    const w = max ? Math.round(160 * value / max) : 0;
    return el('span', null, el('span', { class: 'bar', style: 'width:' + w + 'px' }), ' ', num(value));
  }


  function minutes(s) {
    if (!s || !s.count) return TXT_DASH;
    return s.median + ' min (' + s.p25 + ' – ' + s.p75 + '), ' + s.count;
  }


  function render(doc) {
    elFrom.value = doc.from;
    elTo.value = doc.to;
    elMeta.textContent = doc.from + ' to ' + doc.to + ' UTC · generated ' + doc.generated + ' · events are kept '
      + doc.daysKept + ' days';
    const u = doc.usage;
    const parts = [];

    parts.push(el('div', { class: 'tiles' },
      tile(doc.learners, 'learners'),
      tile(u.learnersReturning, 'returning (active on more than one day)'),
      tile(doc.events, 'pages opened'),
      tile(u.learnersMobile + ' / ' + u.learnersDesktop, 'mobile / desktop')));

    parts.push(el('h2', null, 'Learning paths'));
    for (const p of doc.paths) {
      parts.push(el('h3', null, p.title + ' (' + p.lessons + ' lessons)'));
      parts.push(table(
        [['Opened the path', true], ['Tried (opened a lesson)', true], ['Finished (every lesson)', true],
          ['Not finished', true], ['Time to finish: median (p25 – p75), learners', false]],
        [[num(p.pageLearners), num(p.tried), p.finished + ' · ' + pct(p.finished, p.tried), num(p.unfinished),
          minutes(p.finishMinutes)]]));
      parts.push(table(
        [['#', true], ['Lesson', false], ['Learners who opened it', false], ['Not finished, stopped after it', true]],
        p.perLesson.map((l, i) => [String(i + 1), l.title, barOf(l.learners, p.tried), num(l.stoppedAfter)])));
    }

    parts.push(el('h2', null, 'Flashcards'));
    parts.push(table(
      [['Course', false], ['Learners', true], ['Learners who finished a run', true], ['Runs started', true],
        ['Runs finished', true], ['Run time: median (p25 – p75), runs', false]],
      doc.courses.filter(c => c.runsStarted > 0).map(c => [
        c.title, num(c.learners), num(c.learnersFinished), num(c.runsStarted), num(c.runsFinished),
        minutes(c.runMinutes)])));
    const cntIdle = doc.courses.filter(c => c.runsStarted === 0).length;
    if (cntIdle) parts.push(el('p', { class: 'muted' }, cntIdle + ' courses had no run.'));

    parts.push(el('h2', null, 'Where from'));
    parts.push(table([['Country', false], ['Learners', false]],
      doc.countries.map(c => [country(c.country), barOf(c.learners, doc.learners)])));

    parts.push(el('h2', null, 'When'));
    const maxHour = Math.max(...u.eventsByHourUtc);
    parts.push(table([['Hour (UTC)', true], ['Pages opened', false]],
      u.eventsByHourUtc.map((v, h) => [String(h).padStart(2, '0'), barOf(v, maxHour)])));
    const maxDay = Math.max(...u.eventsByWeekday);
    parts.push(table([['Weekday', false], ['Pages opened', false]],
      u.eventsByWeekday.map((v, d) => [WEEKDAYS[d], barOf(v, maxDay)])));

    parts.push(el('h2', null, 'How often'));
    parts.push(table([['Days active', false], ['Learners', false]],
      Object.entries(u.learnersByActiveDays).map(([k, v]) => [k, barOf(v, doc.learners)])));
    const lstMonths = Object.entries(u.newLearnersByMonth);
    const maxMonth = Math.max(0, ...lstMonths.map(([, v]) => v));
    parts.push(table([['Month', false], ['New learners', false]],
      lstMonths.map(([k, v]) => [k, barOf(v, maxMonth)])));

    elReport.replaceChildren(...parts);
  }


  async function load() {
    const q = new URLSearchParams();
    if (elFrom.value) q.set('from', elFrom.value);
    if (elTo.value) q.set('to', elTo.value);
    elReport.replaceChildren(el('p', { class: 'muted' }, 'Loading…'));
    try {
      const res = await fetch('report' + (q.toString() ? '?' + q : ''), { cache: 'no-store' });
      if (res.status === 404) throw new Error('Usage statistics are not recorded on this host.');
      if (!res.ok) throw new Error('The report answered ' + res.status + '.');
      render(await res.json());
    }
    catch (err) {
      elReport.replaceChildren(el('p', { class: 'error' }, err.message));
    }
  }


  document.getElementById('range').addEventListener('submit', e => {
    e.preventDefault();
    load();
  });
  load();
})();
