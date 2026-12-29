// Runs in the editor's page inside the Android app (MainActivity puts it in after every opening of the page).
// It gives the page, under their usual web names, the things a WebView lacks: saving a file, sharing it, keeping the
// screen on. And it shows the app's own update bar. The page itself needs no change for any of this.
(() => {
  const A = window.VEApp; if (!A || window.__ve) return;
  const W = {
    ku: { saving: 'لە مۆبایلەکەت هەڵدەگیرێت…', sharing: 'ئامادە دەکرێت بۆ ناردن…', saved: 'هەڵگیرا لە {a}', gallery: 'گەلەری', downloads: 'Downloads', open: 'کردنەوە', stop: 'وەستاندن', close: 'داخستن', space: 'شوێنی بەتاڵ لەسەر مۆبایلەکە بەس نییە', perm: 'ڕێگە بە هەڵگرتنی فایل نەدرا', io: 'فایلەکە هەڵنەگیرا، دووبارە هەوڵ بدەرەوە', share: 'ناردن',
      new: 'وەشانێکی نوێی ئەپەکە هەیە', get: 'نوێکردنەوە', down: 'وەشانی نوێ دادەبەزێت…', ready: 'وەشانی نوێ ئامادەیە', put: 'دامەزراندن', allow: 'ڕێگە بە «Video Editor» بدە، پاشان بگەڕێوە ئێرە', again: 'دووبارە', e_net: 'ئینتەرنێت پچڕا و داونلۆد تەواو نەبوو', e_space: 'شوێنی بەتاڵ لەسەر مۆبایلەکە بەس نییە', e_file: 'فایلەکە بە تەواوی نەگەیشت', e_open: 'پەنجەرەی دامەزراندن نەکرایەوە' },
    ar: { saving: 'يُحفظ في هاتفك…', sharing: 'يُحضَّر للمشاركة…', saved: 'حُفظ في {a}', gallery: 'المعرض', downloads: 'Downloads', open: 'فتح', stop: 'إيقاف', close: 'إغلاق', space: 'لا توجد مساحة كافية في الهاتف', perm: 'لم يُسمح بحفظ الملفات', io: 'لم يُحفظ الملف، حاول مجدداً', share: 'مشاركة',
      new: 'يوجد إصدار جديد من التطبيق', get: 'تحديث', down: 'يجري تنزيل الإصدار الجديد…', ready: 'الإصدار الجديد جاهز', put: 'تثبيت', allow: 'اسمح لتطبيق «Video Editor» ثم عد إلى هنا', again: 'إعادة', e_net: 'انقطع الإنترنت ولم يكتمل التنزيل', e_space: 'لا توجد مساحة كافية في الهاتف', e_file: 'لم يصل الملف كاملاً', e_open: 'لم تُفتح نافذة التثبيت' },
    en: { saving: 'Saving to your phone…', sharing: 'Getting it ready to share…', saved: 'Saved in {a}', gallery: 'the gallery', downloads: 'Downloads', open: 'Open', stop: 'Stop', close: 'Close', space: 'Not enough free space on the phone', perm: 'Saving files was not allowed', io: 'The file was not saved, try again', share: 'Share',
      new: 'A new version of the app is here', get: 'Update', down: 'Downloading the new version…', ready: 'The new version is ready', put: 'Install', allow: 'Allow “Video Editor”, then come back here', again: 'Try again', e_net: 'The internet dropped and the download did not finish', e_space: 'Not enough free space on the phone', e_file: 'The file did not arrive whole', e_open: 'The install window did not open' },
  };
  const D = document, R = D.documentElement;
  const lang = () => { const l = (R.lang || '').toLowerCase(); return l.startsWith('ar') ? 'ar' : l.startsWith('en') ? 'en' : 'ku'; };
  const t = (k, a) => (W[lang()][k] || k).replace('{a}', a);
  const json = s => { try { return JSON.parse(s) || {}; } catch { return {}; } };

  // ---------- the bar: its own small world, so the page's styles and it don't touch each other ----------
  const host = D.createElement('div'); host.id = 've-bar'; const sh = host.attachShadow({ mode: 'closed' });
  sh.innerHTML = `<style>
:host{all:initial;position:fixed;inset:auto 0 0 0;z-index:2147483000;display:none;padding:10px 10px calc(10px + env(safe-area-inset-bottom));pointer-events:none}
:host([on]){display:block}
.b{pointer-events:auto;position:relative;overflow:hidden;display:flex;align-items:center;gap:8px;max-width:520px;margin:0 auto;padding:9px 10px 9px 6px;padding-inline:16px 6px;border-radius:18px;background:#fff;color:#1b1c20;font:500 15px/1.5 Vazirmatn,system-ui,sans-serif;box-shadow:0 12px 40px rgba(0,0,0,.5);-webkit-user-select:none;user-select:none}
.t{flex:1;min-width:0}.t b{display:block;font-weight:500;font-size:13px;color:#60646e;direction:ltr;text-align:start;font-variant-numeric:tabular-nums}
[dir=rtl] .t b{text-align:right}
button{all:unset;box-sizing:border-box;cursor:pointer;min-height:44px;display:flex;align-items:center;justify-content:center;border-radius:13px;-webkit-tap-highlight-color:transparent}
button:focus-visible{outline:2.5px solid #17181b;outline-offset:2px}
.g{padding:0 17px;background:#d93a30;color:#fff;font-weight:700;white-space:nowrap}.x{width:44px;color:#60646e}
.p{position:absolute;inset:auto 0 0 0;height:4px;background:#eceaea}.p i{display:block;height:100%;background:#d93a30;transition:width .2s}
</style><div class="b" role="group"><div class="t" role="status"></div></div>`;
  const box = sh.querySelector('.b'), line = sh.querySelector('.t');
  // what stands in the bar: { text, small, part (0..1), go: [label, f], x: [label, f] }; the file being saved goes before the update
  let job = null, up = null, timer = 0;
  const calm = () => { const r = D.getElementById('app'); return r && !r.classList.contains('editing') && !D.querySelector('.modal'); };
  function draw() {
    const s = job || (up && calm() ? up() : null);
    if (!s) { host.removeAttribute('on'); return; }
    if (!host.isConnected) R.append(host);
    box.dir = lang() === 'en' ? 'ltr' : 'rtl';
    if (line.dataset.k !== s.text) { line.dataset.k = s.text; line.textContent = s.text; }
    let sm = line.querySelector('b'); if (s.small) { if (!sm) { sm = D.createElement('b'); line.append(sm); } sm.textContent = s.small; } else if (sm) sm.remove();
    box.querySelectorAll('button,.p').forEach(e => e.remove());
    if (s.go) { const b = D.createElement('button'); b.className = 'g'; b.textContent = s.go[0]; b.onclick = s.go[1]; box.append(b); }
    if (s.x) { const b = D.createElement('button'); b.className = 'x'; b.setAttribute('aria-label', s.x[0]); b.innerHTML = '<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M6 6l12 12M18 6 6 18"/></svg>'; b.onclick = s.x[1]; box.append(b); }
    if (s.part != null) { const p = D.createElement('div'); p.className = 'p'; const i = D.createElement('i'); i.style.width = Math.round(s.part * 100) + '%'; p.append(i); box.append(p); }
    host.setAttribute('on', '');
  }
  const say = (s, ms) => { clearTimeout(timer); job = s; draw(); if (ms) timer = setTimeout(() => { job = null; draw(); }, ms); };

  // ---------- files out of the page ----------
  const blobs = new Map(), make = URL.createObjectURL, drop = URL.revokeObjectURL;
  URL.createObjectURL = function (b) { const u = make.call(URL, b); if (b instanceof Blob) blobs.set(u, b); return u; };
  URL.revokeObjectURL = function (u) { blobs.delete(u); return drop.call(URL, u); };
  const STEP = 3 << 20; // a number that 3 divides: the base64 pieces have no filling in between
  const read = b => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => { const s = String(r.result); ok(s.slice(s.indexOf(',') + 1)); }; r.onerror = () => no(new Error('io')); r.readAsDataURL(b); });
  let store = null, line2 = Promise.resolve();
  const mb = n => (n / 1048576 < 10 ? (n / 1048576).toFixed(1) : Math.round(n / 1048576));
  async function out(blob, name, share) {
    let halt = false; const show = n => say({ text: t(share ? 'sharing' : 'saving'), small: `${mb(n)} / ${mb(blob.size)} MB`, part: blob.size ? n / blob.size : 1, x: [t('stop'), () => { halt = true; }] });
    show(0); let id = 0;
    try {
      let r = json(A.open(name, blob.type || '', blob.size, !!share));
      if (r.error === 'perm') { const ok = await new Promise(f => { store = f; }); if (!ok) throw new Error('perm'); r = json(A.open(name, blob.type || '', blob.size, !!share)); }
      if (!r.id) throw new Error(r.error || 'io'); id = r.id;
      for (let o = 0; o < blob.size; o += STEP) {
        if (halt) throw new DOMException('stop', 'AbortError');
        const e = A.write(id, await read(blob.slice(o, o + STEP))); if (e) throw new Error(e);
        show(Math.min(blob.size, o + STEP)); await new Promise(f => setTimeout(f));
      }
      const d = json(A.done(id)); if (d.error || d.where == null) throw new Error(d.error || 'io');
      return { id, where: d.where };
    } catch (e) { if (id) A.cancel(id); throw e; }
  }
  const fault = e => { if (e.name === 'AbortError') say(null); else say({ text: t(['space', 'perm'].includes(e.message) ? e.message : 'io'), x: [t('close'), () => say(null)] }, 7000); };
  // one after another: two quick presses don't mix
  // while a file is on its way the page must not open its next version (it waits as long as a file field stands in it)
  const hold = D.createElement('input'); hold.type = 'file'; hold.hidden = true; let going = 0;
  const queue = f => { going++; (D.body || R).append(hold); const p = line2.then(f, f); line2 = p.catch(() => {}).then(() => { if (!--going) hold.remove(); }); return p; };
  const save = (blob, name) => queue(async () => {
    try {
      const r = await out(blob, name, false), place = /^Download/.test(r.where) ? t('downloads') : t('gallery');
      say({ text: t('saved', place), small: r.where, go: /^(video|audio|image)\//.test(blob.type) ? [t('open'), () => { A.show(r.id, ''); }] : null, x: [t('close'), () => say(null)] }, 9000);
    } catch (e) { console.warn(e); fault(e); }
  });
  const nameOf = (a, type) => a.getAttribute('download') || 'video.' + ((/\/([a-z0-9]+)/.exec(type || '') || [])[1] || 'mp4');
  async function take(a) {
    const u = a.href, b = blobs.get(u) || await fetch(u).then(r => r.blob()).catch(() => null);
    if (b) save(b, nameOf(a, b.type)); else fault(new Error('io'));
  }
  const mine = a => a && a.hasAttribute('download') && /^(blob|data):/.test(a.href);
  D.addEventListener('click', e => { const a = e.target && e.target.closest && e.target.closest('a[download]'); if (mine(a)) { e.preventDefault(); take(a); } }, true);
  const click = HTMLAnchorElement.prototype.click; // a link that was never put in the page
  HTMLAnchorElement.prototype.click = function () { if (!this.isConnected && mine(this)) take(this); else click.call(this); };

  const give = (o, k, v) => { try { Object.defineProperty(o, k, { value: v, configurable: true, writable: true }); } catch {} };
  give(navigator, 'canShare', d => !!d && (d.files ? d.files.length === 1 && d.files[0] instanceof Blob : !!(d.text || d.url || d.title)));
  give(navigator, 'share', d => {
    if (!navigator.canShare(d)) return Promise.reject(new TypeError('share'));
    if (!d.files) return A.text(t('share'), [d.text || d.title, d.url].filter(Boolean).join('\n')) ? Promise.resolve() : Promise.reject(new DOMException('share', 'AbortError'));
    return queue(async () => {
      try { const f = d.files[0], r = await out(f, f.name || 'video.mp4', true); say(null); if (!A.show(r.id, t('share'))) throw new Error('io'); }
      catch (e) { fault(e); throw new DOMException('share', 'AbortError'); }
    });
  });

  // ---------- the screen stays on; asked again while it is on: the same lock ----------
  let lock = null;
  give(navigator, 'wakeLock', { request: async () => {
    if (lock && !lock.released) return lock;
    A.keepOn(true); const l = new EventTarget(); l.type = 'screen'; l.released = false;
    l.release = async () => { if (l.released) return; l.released = true; if (lock === l) { lock = null; A.keepOn(false); } l.dispatchEvent(new Event('release')); };
    return lock = l;
  } });

  // ---------- the app's own update ----------
  let st = json(A.upState()), want = false, hid = 0, bad = '';
  const go = () => { bad = ''; if (st.state === 'ready') put(); else { want = true; A.upStart(); } };
  const put = () => { want = false; if (A.upInstall() === 'error') { bad = 'e_open'; draw(); } };
  up = () => {
    const x = [t('close'), () => { hid = st.build; draw(); }];
    if (st.state === 'downloading') return { text: t('down'), small: st.total ? `${Math.min(100, Math.floor(st.done / st.total * 100))}% · ${mb(st.done)} / ${mb(st.total)} MB` : '…', part: st.total ? Math.min(1, st.done / st.total) : 0, x: [t('stop'), () => { want = false; A.upStop(); }] };
    if (hid && hid === st.build) return null;
    if (st.state === 'ready') return { text: t(bad || (st.allow ? 'allow' : 'ready')), go: [t('put'), go], x };
    if (st.state === 'new') return { text: t('new'), small: '', go: [t('get'), go], x };
    if (st.state === 'error') return { text: t('e_' + (st.error || 'net')), go: [t('again'), go], x };
    return null;
  };
  function moved(s) {
    st = s || {}; draw();
    // the install window opens by itself only right after the user asked, and never over a project
    if (st.state === 'ready' && want) { if (calm() && !D.hidden) put(); else want = false; }
    if (st.state === 'error' || st.state === 'none') want = false;
  }

  // ---------- the colours of the phone's own bars, and the language ----------
  const look = () => { const m = D.querySelector('meta[name=theme-color]'); if (m && /^#[0-9a-f]{6}$/i.test(m.content)) A.bars(m.content, R.dataset.theme === 'light'); A.lang(lang()); };
  new MutationObserver(() => { look(); draw(); }).observe(R, { attributes: true, attributeFilter: ['data-theme', 'lang'] });
  const root = D.getElementById('app'); if (root) new MutationObserver(() => draw()).observe(root, { attributes: true, attributeFilter: ['class'] });
  if (D.body) new MutationObserver(() => draw()).observe(D.body, { childList: true });

  window.__ve = {
    on(kind, d) { if (kind === 'store') { const f = store; store = null; f && f(!!(d && d.ok)); } else if (kind === 'update') moved(d); },
    // "page": one step back in the page, "done": something was closed, "exit": leave the app
    back() {
      const r = D.getElementById('app'); if (r && r.classList.contains('editing')) return 'page';
      const m = D.querySelector('.modal'); if (!m) return 'exit';
      (D.activeElement || D.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true })); return 'done';
    },
  };
  look(); draw();
})();
