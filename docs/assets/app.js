(() => {
  const THEME_KEY = 'codilux-theme-v2';
  const root = document.documentElement;
  const themeBtn = document.getElementById('theme-toggle');
  const metaTheme = document.querySelector('meta[name="theme-color"]');

  const MOON_SVG = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>';
  const SUN_SVG = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M4.93 4.93l1.41 1.41m11.32 11.32 1.41 1.41M2 12h2m16 0h2M4.93 19.07l1.41-1.41m11.32-11.32 1.41-1.41"/></svg>';

  function applyTheme(theme) {
    root.dataset.theme = theme;
    if (themeBtn) {
      themeBtn.innerHTML = theme === 'dark' ? SUN_SVG : MOON_SVG;
      themeBtn.setAttribute('aria-label', theme === 'dark' ? 'Chuyển sang nền sáng' : 'Chuyển sang nền tối');
    }
    if (metaTheme) {
      metaTheme.setAttribute('content', theme === 'dark' ? '#09090b' : '#ffffff');
    }
  }

  let initialTheme = 'dark';
  try {
    const saved = localStorage.getItem(THEME_KEY);
    if (saved === 'dark' || saved === 'light') initialTheme = saved;
  } catch (_) {}
  applyTheme(initialTheme);

  if (themeBtn) {
    themeBtn.addEventListener('click', () => {
      const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
      applyTheme(next);
      try { localStorage.setItem(THEME_KEY, next); } catch (_) {}
    });
  }

  // Mobile navigation drawer
  const menuBtn = document.getElementById('menu-toggle');
  const drawer = document.getElementById('mobile-drawer');
  if (menuBtn && drawer) {
    menuBtn.addEventListener('click', () => {
      const open = drawer.classList.toggle('open');
      menuBtn.setAttribute('aria-expanded', String(open));
    });
    drawer.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', () => drawer.classList.remove('open'));
    });
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') drawer.classList.remove('open');
    });
  }

  // Segmented pill tabs
  document.querySelectorAll('[data-tabs]').forEach((group) => {
    const tabs = group.querySelectorAll('[role="tab"]');
    const rootScope = group.closest('section') || document;
    const panels = rootScope.querySelectorAll('[data-tab-panel]');
    tabs.forEach((tab) => {
      tab.addEventListener('click', () => {
        const target = tab.dataset.tab;
        tabs.forEach((t) => t.setAttribute('aria-selected', String(t === tab)));
        panels.forEach((p) => {
          p.hidden = p.dataset.tabPanel !== target;
        });
      });
    });
  });

  // Copyable CLI blocks
  document.querySelectorAll('.copy-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const pre = btn.parentElement?.querySelector('pre');
      if (!pre) return;
      try {
        await navigator.clipboard.writeText(pre.innerText.trim());
        const old = btn.textContent;
        btn.textContent = 'Đã chép';
        setTimeout(() => { btn.textContent = old; }, 1800);
      } catch (_) {}
    });
  });

  // Non-blocking GitHub repo stars & releases hydration
  const starEl = document.getElementById('gh-stars');
  if (starEl) {
    fetch('https://api.github.com/repos/minhquanhaa25-debug/Codilux')
      .then((r) => (r.ok ? r.json() : null))
      .then((repo) => {
        if (repo && typeof repo.stargazers_count === 'number') {
          starEl.textContent = String(repo.stargazers_count);
        }
      })
      .catch(() => {});
  }

  const relList = document.getElementById('live-releases-list');
  if (relList) {
    const esc = (s) => String(s || '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    fetch('https://api.github.com/repos/minhquanhaa25-debug/Codilux/releases?per_page=8')
      .then((r) => (r.ok ? r.json() : null))
      .then((releases) => {
        if (!Array.isArray(releases) || releases.length === 0) return;
        relList.innerHTML = releases.map((rel) => {
          const date = (rel.published_at || '').slice(0, 10);
          const rawBody = (rel.body || '').replace(/[#*`>]/g, '').split('\n').map((l) => l.trim()).filter(Boolean).slice(0, 2).join(' · ');
          const summary = rawBody.length > 150 ? `${rawBody.slice(0, 147)}...` : (rawBody || 'Phát hành trên GitHub Releases.');
          const badge = rel.prerelease ? 'Pre-release' : 'Chính thức';
          const asset = Array.isArray(rel.assets) && rel.assets[0];
          const href = asset ? asset.browser_download_url : rel.html_url;
          const cta = asset ? 'Tải file' : 'Xem chi tiết';
          return `<article class="sm-rel-item">
            <div>
              <span class="sm-rel-tag">${esc(rel.tag_name)} · ${badge}</span>
              <h3 class="sm-rel-title">${esc(rel.name || rel.tag_name)}</h3>
              <p class="sm-rel-notes">${esc(summary)}</p>
            </div>
            <div class="sm-rel-side">
              <span class="sm-rel-date">${esc(date)}</span>
              <a class="sm-btn sm-btn-outline sm-btn-sm" href="${esc(href)}" target="_blank" rel="noopener">${cta}</a>
            </div>
          </article>`;
        }).join('');
      })
      .catch(() => {});
  }
})();
