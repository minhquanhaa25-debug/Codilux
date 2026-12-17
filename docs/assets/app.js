(() => {
  const root = document.documentElement;
  const savedTheme = localStorage.getItem('codilux-theme');
  if (savedTheme === 'light' || savedTheme === 'dark') {
    root.setAttribute('data-theme', savedTheme);
  }

  // Theme Toggle
  const themeBtn = document.getElementById('theme-toggle');
  const updateThemeIcon = () => {
    if (!themeBtn) return;
    const isLight = root.getAttribute('data-theme') === 'light';
    themeBtn.setAttribute('aria-label', isLight ? 'Chuyển sang giao diện tối' : 'Chuyển sang giao diện sáng');
    themeBtn.innerHTML = isLight
      ? '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>'
      : '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="5"/><path d="M12 1v2M12 21v2M4.22 4.22l1.42 1.42M18.36 18.36l1.42 1.42M1 12h2M21 12h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42"/></svg>';
  };
  updateThemeIcon();
  themeBtn?.addEventListener('click', () => {
    const next = root.getAttribute('data-theme') === 'light' ? 'dark' : 'light';
    root.setAttribute('data-theme', next);
    localStorage.setItem('codilux-theme', next);
    updateThemeIcon();
  });

  // Mobile Menu Drawer
  const menuBtn = document.getElementById('menu-toggle');
  const drawer = document.getElementById('mobile-drawer');
  menuBtn?.addEventListener('click', () => {
    drawer?.classList.toggle('open');
  });

  // Interactive Phone Screen Switcher (Hero)
  const phoneStage = document.getElementById('phone-screen');
  const screenButtons = document.querySelectorAll('[data-screen-src]');
  screenButtons.forEach((btn) => {
    btn.addEventListener('click', () => {
      if (!phoneStage) return;
      screenButtons.forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      const src = btn.getAttribute('data-screen-src');
      const type = btn.getAttribute('data-screen-type');
      const alt = btn.getAttribute('data-screen-alt') || 'Codilux preview';
      if (type === 'video') {
        phoneStage.innerHTML = `<video src="${src}" autoplay muted loop playsinline controls></video>`;
      } else {
        phoneStage.innerHTML = `<img src="${src}" alt="${alt}">`;
      }
    });
  });

  // Feature Category Filter (index.html)
  const filterBtns = document.querySelectorAll('[data-filter]');
  const checkItems = document.querySelectorAll('.check-item[data-cat]');
  filterBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      const cat = btn.getAttribute('data-filter');
      filterBtns.forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      checkItems.forEach((item) => {
        if (cat === 'all' || item.getAttribute('data-cat') === cat) {
          item.classList.remove('hidden');
        } else {
          item.classList.add('hidden');
        }
      });
    });
  });

  // Copy to clipboard buttons
  document.querySelectorAll('.copy-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const pre = btn.parentElement?.querySelector('pre');
      if (!pre) return;
      try {
        await navigator.clipboard.writeText(pre.innerText.trim());
        const old = btn.textContent;
        btn.textContent = 'Đã chép';
        setTimeout(() => { btn.textContent = old; }, 1600);
      } catch {
        btn.textContent = 'Lỗi copy';
      }
    });
  });

  // Live GitHub Repo & Releases Hydration (cached 10 minutes)
  const cacheKey = 'codilux-gh-v1';
  const loadGitHubData = async () => {
    try {
      const cached = sessionStorage.getItem(cacheKey);
      if (cached) {
        const parsed = JSON.parse(cached);
        if (Date.now() - parsed.ts < 600000) return parsed;
      }
      const [repoRes, relRes] = await Promise.all([
        fetch('https://api.github.com/repos/minhquanhaa25-debug/Codilux'),
        fetch('https://api.github.com/repos/minhquanhaa25-debug/Codilux/releases?per_page=15')
      ]);
      if (!repoRes.ok || !relRes.ok) return null;
      const repo = await repoRes.json();
      const releases = await relRes.json();
      const data = { ts: Date.now(), repo, releases };
      sessionStorage.setItem(cacheKey, JSON.stringify(data));
      return data;
    } catch {
      return null;
    }
  };

  loadGitHubData().then((data) => {
    if (!data) return;
    const starEl = document.getElementById('gh-stars');
    if (starEl && typeof data.repo?.stargazers_count === 'number') {
      starEl.textContent = `${data.repo.stargazers_count} sao GitHub`;
    }

    const timeline = document.getElementById('live-releases-list');
    if (timeline && Array.isArray(data.releases) && data.releases.length > 0) {
      timeline.innerHTML = data.releases.map((r) => {
        const date = r.published_at ? r.published_at.slice(0, 10) : '';
        const badge = r.prerelease ? 'Pre-release / Beta' : 'Chính thức';
        const assetsHtml = (r.assets || []).map((a) => {
          const mb = (a.size / (1024 * 1024)).toFixed(1);
          return `<a class="btn btn-glass btn-sm" href="${a.browser_download_url}" rel="noopener">${a.name} (${mb} MB)</a>`;
        }).join('');
        const bodyLine = (r.body || '').split('\n').filter(Boolean).slice(0, 2).join(' · ').replace(/[*`#]/g, '');
        return `
          <article class="glass-card">
            <div class="release-row">
              <div>
                <span class="dl-ver">${r.tag_name} · ${badge}</span>
                <h3>${r.name || r.tag_name}</h3>
                <p>${bodyLine || 'Bản phát hành trên GitHub Releases.'}</p>
              </div>
              <span class="tag">${date}</span>
            </div>
            ${assetsHtml ? `<div class="release-assets">${assetsHtml}</div>` : ''}
          </article>
        `;
      }).join('');
    }
  });
})();
