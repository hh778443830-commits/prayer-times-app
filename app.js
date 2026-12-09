/**
 * Prayer Times + Private Workspace (web)
 * - Prayer times via Aladhan API (https://aladhan.com/prayer-times-api)
 * - Hidden private workspace unlocked by PIN (default 1234) or 5 taps on Hijri date
 * - Shortcuts open in an in-app iframe viewer when possible, or in a new tab
 *
 * IMPORTANT (web limitation): Many sites (e.g., WhatsApp Web, TikTok) block being embedded
 * in iframes via X-Frame-Options/CSP. This cannot be bypassed by a normal web app.
 * Also a web app cannot launch or hide installed device apps.
 */

(() => {
  'use strict';

  // ---------- Storage & defaults ----------
  const STORAGE_KEY = 'pt_app_settings_v1';
  const DEFAULTS = {
    city: '',
    country: '',
    method: '4', // Umm Al-Qura
    pin: '1234',
    showPrivateButton: false,
    shortcuts: [
      { id: uid(), name: 'WhatsApp Web', url: 'https://web.whatsapp.com/', icon: 'wa' },
      { id: uid(), name: 'TikTok', url: 'https://www.tiktok.com/', icon: 'tt' },
      { id: uid(), name: 'YouTube', url: 'https://www.youtube.com/', icon: 'yt' },
      { id: uid(), name: 'X', url: 'https://x.com/', icon: 'x' }
    ]
  };

  function uid() {
    return 's_' + Math.random().toString(36).slice(2, 10);
  }

  function loadSettings() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return { ...DEFAULTS };
      const parsed = JSON.parse(raw);
      return {
        ...DEFAULTS,
        ...parsed,
        shortcuts: Array.isArray(parsed.shortcuts) && parsed.shortcuts.length ? parsed.shortcuts : DEFAULTS.shortcuts
      };
    } catch {
      return { ...DEFAULTS };
    }
  }

  function saveSettings(next) {
    settings = { ...settings, ...next };
    localStorage.setItem(STORAGE_KEY, JSON.stringify(settings));
  }

  let settings = loadSettings();

  // ---------- Elements ----------
  const locationText = document.getElementById('locationText');
  const nextPrayerNameEl = document.getElementById('nextPrayerName');
  const countdownEl = document.getElementById('countdown');
  const nextPrayerTimeEl = document.getElementById('nextPrayerTime');
  const gregDateEl = document.getElementById('gregDate');
  const hijriDateBtn = document.getElementById('hijriDateBtn');
  const timesListEl = document.getElementById('timesList');
  const methodBadgeEl = document.getElementById('methodBadge');
  const refreshBtn = document.getElementById('refreshBtn');

  // settings modal
  const settingsModal = document.getElementById('settingsModal');
  const settingsBtn = document.getElementById('settingsBtn');
  const closeSettings = document.getElementById('closeSettings');
  const cityInput = document.getElementById('cityInput');
  const countryInput = document.getElementById('countryInput');
  const methodSelect = document.getElementById('methodSelect');
  const saveSettingsBtn = document.getElementById('saveSettings');
  const pinInput = document.getElementById('pinInput');
  const showPrivateBtnSelect = document.getElementById('showPrivateBtnSelect');
  const savePrivacyBtn = document.getElementById('savePrivacy');

  // pin modal
  const pinModal = document.getElementById('pinModal');
  const closePin = document.getElementById('closePin');
  const pinEntry = document.getElementById('pinEntry');
  const pinSubmit = document.getElementById('pinSubmit');
  const pinError = document.getElementById('pinError');

  // private modal
  const privateModal = document.getElementById('privateModal');
  const closePrivate = document.getElementById('closePrivate');
  const shortcutsGrid = document.getElementById('shortcutsGrid');
  const addShortcutBtn = document.getElementById('addShortcutBtn');

  // add shortcut modal
  const addShortcutModal = document.getElementById('addShortcutModal');
  const closeAddShortcut = document.getElementById('closeAddShortcut');
  const shortcutName = document.getElementById('shortcutName');
  const shortcutUrl = document.getElementById('shortcutUrl');
  const saveShortcut = document.getElementById('saveShortcut');

  // viewer
  const viewerOverlay = document.getElementById('viewerOverlay');
  const viewerFrame = document.getElementById('viewerFrame');
  const viewerTitle = document.getElementById('viewerTitle');
  const viewerExternal = document.getElementById('viewerExternal');
  const closeViewer = document.getElementById('closeViewer');

  // ---------- State ----------
  let timings = null; // {Fajr: "04:50", ...}
  let hijriLabel = '';
  let countdownTimer = null;
  let currentViewerUrl = '';

  const PRAYERS = [
    { key: 'Fajr', name: 'الفجر', en: 'Fajr', icon: '🌅' },
    { key: 'Sunrise', name: 'الشروق', en: 'Sunrise', icon: '☀️' },
    { key: 'Dhuhr', name: 'الظهر', en: 'Dhuhr', icon: '🌤️' },
    { key: 'Asr', name: 'العصر', en: 'Asr', icon: '⛅' },
    { key: 'Maghrib', name: 'المغرب', en: 'Maghrib', icon: '🌇' },
    { key: 'Isha', name: 'العشاء', en: 'Isha', icon: '🌙' }
  ];

  const METHOD_NAMES = {
    '4': 'أم القرى',
    '5': 'الهيئة المصرية',
    '3': 'رابطة العالم الإسلامي',
    '2': 'ISNA',
    '12': 'فرنسا (UOIF)',
    '13': 'تركيا (Diyanet)'
  };

  // ---------- Utilities ----------
  function pad(n) { return String(n).padStart(2, '0'); }

  function formatTime24To12(timeStr) {
    // timeStr "HH:MM" (24h)
    const [h, m] = timeStr.split(':').map(Number);
    const period = h >= 12 ? 'م' : 'ص';
    const h12 = h % 12 === 0 ? 12 : h % 12;
    return `${h12}:${pad(m)} ${period}`;
  }

  function parseTimeToDate(timeStr, baseDate = new Date()) {
    const clean = timeStr.split(' ')[0]; // remove (EET) etc
    const [h, m] = clean.split(':').map(Number);
    const d = new Date(baseDate);
    d.setHours(h, m, 0, 0);
    return d;
  }

  function formatGregDate(date) {
    return new Intl.DateTimeFormat('ar-SA', {
      weekday: 'long',
      year: 'numeric',
      month: 'long',
      day: 'numeric'
    }).format(date);
  }

  function showModal(el) {
    el.classList.add('show');
    el.setAttribute('aria-hidden', 'false');
  }
  function hideModal(el) {
    el.classList.remove('show');
    el.setAttribute('aria-hidden', 'true');
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function normalizeUrl(url) {
    const u = url.trim();
    if (!u) return '';
    if (/^https?:\/\//i.test(u)) return u;
    return 'https://' + u;
  }

  // ---------- API ----------
  async function fetchTimings() {
    const method = settings.method || '4';
    methodBadgeEl.textContent = METHOD_NAMES[method] || 'طريقة مخصصة';

    // Manual city/country takes priority
    const city = (settings.city || '').trim();
    const country = (settings.country || '').trim();

    let url;
    if (city && country) {
      locationText.textContent = `${city}، ${country}`;
      const params = new URLSearchParams({ city, country, method });
      url = `https://api.aladhan.com/v1/timingsByCity?${params.toString()}`;
      return requestTimings(url);
    }

    // Try geolocation
    locationText.textContent = 'جارٍ تحديد الموقع...';
    try {
      const coords = await getCoords();
      const { latitude, longitude } = coords;
      locationText.textContent = `موقعك الحالي (${latitude.toFixed(2)}, ${longitude.toFixed(2)})`;
      const params = new URLSearchParams({
        latitude: String(latitude),
        longitude: String(longitude),
        method
      });
      url = `https://api.aladhan.com/v1/timings?${params.toString()}`;
      // Also reverse label via timezone/city is not provided; keep coords label simple
      const data = await requestTimings(url);
      // Try to show a nicer location label from API meta if available
      if (data && data.meta && data.meta.timezone) {
        const tz = data.meta.timezone.replace(/_/g, ' ');
        locationText.textContent = `موقعك الحالي • ${tz}`;
      }
      return data;
    } catch (err) {
      console.warn('Geolocation failed, fallback to default city', err);
      // Fallback default
      const fallbackCity = 'Riyadh';
      const fallbackCountry = 'Saudi Arabia';
      locationText.textContent = `${fallbackCity}، ${fallbackCountry} (افتراضي)`;
      const params = new URLSearchParams({ city: fallbackCity, country: fallbackCountry, method });
      url = `https://api.aladhan.com/v1/timingsByCity?${params.toString()}`;
      return requestTimings(url);
    }
  }

  function getCoords() {
    return new Promise((resolve, reject) => {
      if (!navigator.geolocation) {
        reject(new Error('Geolocation not supported'));
        return;
      }
      navigator.geolocation.getCurrentPosition(
        (pos) => resolve(pos.coords),
        (err) => reject(err),
        { enableHighAccuracy: false, timeout: 8000, maximumAge: 300000 }
      );
    });
  }

  async function requestTimings(url) {
    const res = await fetch(url);
    if (!res.ok) throw new Error('Network error');
    const json = await res.json();
    if (json.code !== 200 || !json.data) throw new Error('Bad API response');
    return json.data;
  }

  // ---------- Render ----------
  function render(data) {
    timings = data.timings;
    const hijri = data.date && data.date.hijri;
    const greg = data.date && data.date.gregorian;

    // Hijri date
    if (hijri) {
      const day = hijri.day;
      const month = hijri.month && (hijri.month.ar || hijri.month.en);
      const year = hijri.year;
      hijriLabel = `${day} ${month} ${year} هـ`;
      hijriDateBtn.textContent = hijriLabel;
    } else {
      hijriDateBtn.textContent = '—';
    }

    // Gregorian date
    const now = new Date();
    if (greg && greg.date) {
      // Use local formatted date for nicer Arabic text
      gregDateEl.textContent = formatGregDate(now);
    } else {
      gregDateEl.textContent = formatGregDate(now);
    }

    renderTimesList();
    updateNextPrayer();
    startCountdown();
  }

  function renderTimesList(activeKey) {
    timesListEl.innerHTML = '';
    PRAYERS.forEach(p => {
      const raw = (timings && timings[p.key]) ? timings[p.key].split(' ')[0] : '--:--';
      const row = document.createElement('div');
      row.className = 'time-row' + (activeKey === p.key ? ' active' : '');
      row.dataset.key = p.key;
      row.innerHTML = `
        <div class="time-row-left">
          <div class="prayer-icon" aria-hidden="true">${p.icon}</div>
          <div>
            <span class="prayer-name">${p.name}${activeKey === p.key ? '<span class="active-tag">القادمة</span>' : ''}</span>
            <span class="prayer-name-en">${p.en}</span>
          </div>
        </div>
        <div class="prayer-time">${raw !== '--:--' ? formatTime24To12(raw) : '--:--'}</div>
      `;
      timesListEl.appendChild(row);
    });
  }

  function getNextPrayerInfo() {
    if (!timings) return null;
    const now = new Date();
    const today = new Date(now);

    const list = PRAYERS.map(p => {
      const t = timings[p.key] ? parseTimeToDate(timings[p.key], today) : null;
      return { ...p, date: t };
    }).filter(x => x.date);

    // Find next prayer today (including sunrise in schedule, but "next prayer" usually means prayer)
    // We'll treat Sunrise as part of schedule but prefer prayers for the main highlight except when it's next.
    for (const item of list) {
      if (item.date > now) {
        return { ...item, isTomorrow: false };
      }
    }

    // All passed: next is Fajr tomorrow
    const fajr = list.find(x => x.key === 'Fajr');
    if (fajr) {
      const tomorrow = new Date(today);
      tomorrow.setDate(tomorrow.getDate() + 1);
      const fajrTomorrow = parseTimeToDate(timings['Fajr'], tomorrow);
      return { ...fajr, date: fajrTomorrow, isTomorrow: true };
    }
    return null;
  }

  function updateNextPrayer() {
    const next = getNextPrayerInfo();
    if (!next) return;
    nextPrayerNameEl.textContent = next.name;
    const timeLabel = formatTime24To12(pad(next.date.getHours()) + ':' + pad(next.date.getMinutes()));
    nextPrayerTimeEl.textContent = (next.isTomorrow ? 'غدًا ' : 'اليوم ') + 'الساعة ' + timeLabel;
    renderTimesList(next.key);
    return next;
  }

  function startCountdown() {
    if (countdownTimer) clearInterval(countdownTimer);
    const tick = () => {
      const next = getNextPrayerInfo();
      if (!next) {
        countdownEl.textContent = '--:--:--';
        return;
      }
      const now = new Date();
      let diff = next.date - now;
      if (diff < 0) diff = 0;
      const totalSec = Math.floor(diff / 1000);
      const h = Math.floor(totalSec / 3600);
      const m = Math.floor((totalSec % 3600) / 60);
      const s = totalSec % 60;
      countdownEl.textContent = `${pad(h)}:${pad(m)}:${pad(s)}`;

      // When it hits zero, refresh highlight shortly after
      if (totalSec === 0) {
        setTimeout(() => { updateNextPrayer(); }, 1500);
      }
    };
    tick();
    countdownTimer = setInterval(tick, 1000);
  }

  // ---------- Settings ----------
  function openSettings() {
    cityInput.value = settings.city || '';
    countryInput.value = settings.country || '';
    methodSelect.value = settings.method || '4';
    pinInput.value = settings.pin || '';
    showPrivateBtnSelect.value = settings.showPrivateButton ? 'yes' : 'no';
    showModal(settingsModal);
  }

  function applySettings() {
    saveSettings({
      city: cityInput.value.trim(),
      country: countryInput.value.trim(),
      method: methodSelect.value
    });
    hideModal(settingsModal);
    loadAndRender();
  }

  function applyPrivacySettings() {
    const newPin = (pinInput.value || '').trim();
    if (newPin && newPin.length < 4) {
      alert('الرمز يجب أن يكون 4 أحرف/أرقام على الأقل.');
      return;
    }
    saveSettings({
      pin: newPin || settings.pin || '1234',
      showPrivateButton: showPrivateBtnSelect.value === 'yes'
    });
    alert('تم حفظ إعدادات الخصوصية.');
  }

  // ---------- Private workspace (hidden) ----------
  let hijriTapCount = 0;
  let hijriTapTimer = null;

  function handleHijriTap(e) {
    // Prevent accidental zoom/focus side effects on rapid taps (mobile)
    if (e) {
      e.preventDefault();
      e.stopPropagation();
    }

    hijriTapCount++;
    clearTimeout(hijriTapTimer);
    hijriTapTimer = setTimeout(() => { hijriTapCount = 0; }, 1800);

    if (hijriTapCount >= 5) {
      hijriTapCount = 0;
      // Small delay so the 5th tap doesn't also interact with underlying layout after modal opens
      setTimeout(() => openPinPrompt(), 50);
    }
  }

  function openPinPrompt() {
    pinError.textContent = '';
    pinEntry.value = '';
    showModal(pinModal);
    setTimeout(() => pinEntry.focus(), 100);
  }

  function submitPin() {
    const entered = (pinEntry.value || '').trim();
    if (!entered) {
      pinError.textContent = 'أدخل الرمز.';
      return;
    }
    if (entered === (settings.pin || '1234')) {
      hideModal(pinModal);
      openPrivateWorkspace();
    } else {
      pinError.textContent = 'رمز غير صحيح.';
      pinEntry.value = '';
      pinEntry.focus();
    }
  }

  function openPrivateWorkspace() {
    renderShortcuts();
    showModal(privateModal);
  }

  function iconForShortcut(s) {
    if (s.icon === 'wa') return { cls: 'wa', text: 'W' };
    if (s.icon === 'tt') return { cls: 'tt', text: 'T' };
    if (s.icon === 'yt') return { cls: 'yt', text: '▶' };
    if (s.icon === 'tg') return { cls: 'tg', text: 'TG' };
    if (s.icon === 'x') return { cls: 'x', text: 'X' };
    const letter = (s.name || '?').trim().charAt(0).toUpperCase() || '?';
    return { cls: '', text: letter };
  }

  function renderShortcuts() {
    shortcutsGrid.innerHTML = '';
    (settings.shortcuts || []).forEach(s => {
      const icon = iconForShortcut(s);
      const card = document.createElement('div');
      card.className = 'shortcut-card';
      card.innerHTML = `
        <div class="shortcut-top">
          <div class="shortcut-icon ${icon.cls}">${escapeHtml(icon.text)}</div>
          <button class="shortcut-delete" data-action="delete" data-id="${escapeHtml(s.id)}" title="حذف" aria-label="حذف">✕</button>
        </div>
        <div>
          <p class="shortcut-name">${escapeHtml(s.name)}</p>
          <p class="shortcut-url">${escapeHtml(s.url)}</p>
        </div>
        <div class="shortcut-actions">
          <button class="btn-open" data-action="open" data-id="${escapeHtml(s.id)}">فتح هنا</button>
          <button class="btn-tab" data-action="tab" data-id="${escapeHtml(s.id)}">تبويب</button>
        </div>
      `;
      shortcutsGrid.appendChild(card);
    });
  }

  function getShortcutById(id) {
    return (settings.shortcuts || []).find(s => s.id === id);
  }

  function handleShortcutsClick(e) {
    const btn = e.target.closest('button[data-action]');
    if (!btn) return;
    const id = btn.getAttribute('data-id');
    const action = btn.getAttribute('data-action');
    const shortcut = getShortcutById(id);
    if (!shortcut && action !== 'delete') return;

    if (action === 'open') {
      openInViewer(shortcut);
    } else if (action === 'tab') {
      window.open(shortcut.url, '_blank', 'noopener');
    } else if (action === 'delete') {
      if (confirm('حذف هذا الاختصار؟')) {
        const next = settings.shortcuts.filter(s => s.id !== id);
        saveSettings({ shortcuts: next });
        renderShortcuts();
      }
    }
  }

  function openInViewer(shortcut) {
    currentViewerUrl = shortcut.url;
    viewerTitle.textContent = shortcut.name;
    viewerFrame.src = shortcut.url;
    showModal(viewerOverlay);
  }

  function closeViewerFn() {
    viewerFrame.src = 'about:blank';
    currentViewerUrl = '';
    hideModal(viewerOverlay);
  }

  // ---------- Add shortcut ----------
  function openAddShortcut() {
    shortcutName.value = '';
    shortcutUrl.value = '';
    showModal(addShortcutModal);
    setTimeout(() => shortcutName.focus(), 100);
  }

  function saveShortcutFn() {
    const name = shortcutName.value.trim();
    const url = normalizeUrl(shortcutUrl.value);
    if (!name || !url) {
      alert('أدخل الاسم والرابط.');
      return;
    }
    let parsed;
    try { parsed = new URL(url); } catch { alert('الرابط غير صالح.'); return; }
    if (!/^https?:$/.test(parsed.protocol)) {
      alert('الرابط يجب أن يبدأ بـ http أو https.');
      return;
    }
    const next = [...(settings.shortcuts || []), { id: uid(), name, url: parsed.toString(), icon: '' }];
    saveSettings({ shortcuts: next });
    hideModal(addShortcutModal);
    renderShortcuts();
  }

  // ---------- Load ----------
  async function loadAndRender() {
    try {
      refreshBtn.disabled = true;
      refreshBtn.textContent = '...';
      const data = await fetchTimings();
      render(data);
    } catch (err) {
      console.error(err);
      locationText.textContent = 'تعذر تحميل المواقيت. تحقق من الاتصال.';
      timesListEl.innerHTML = '<div style="padding:18px;color:#7a6a6a;">حدث خطأ أثناء جلب المواقيت. جرّب التحديث أو اضبط المدينة يدويًا من الإعدادات.</div>';
      nextPrayerNameEl.textContent = '—';
      countdownEl.textContent = '--:--:--';
      nextPrayerTimeEl.textContent = '—';
    } finally {
      refreshBtn.disabled = false;
      refreshBtn.textContent = 'تحديث';
    }
  }

  // ---------- Events ----------
  function bindEvents() {
    refreshBtn.addEventListener('click', loadAndRender);
    settingsBtn.addEventListener('click', openSettings);
    closeSettings.addEventListener('click', () => hideModal(settingsModal));
    saveSettingsBtn.addEventListener('click', applySettings);
    savePrivacyBtn.addEventListener('click', applyPrivacySettings);

    // hidden trigger
    hijriDateBtn.addEventListener('click', handleHijriTap);

    // pin modal
    closePin.addEventListener('click', () => hideModal(pinModal));
    pinSubmit.addEventListener('click', submitPin);
    pinEntry.addEventListener('keydown', (e) => { if (e.key === 'Enter') submitPin(); });

    // private modal
    closePrivate.addEventListener('click', () => hideModal(privateModal));
    shortcutsGrid.addEventListener('click', handleShortcutsClick);
    addShortcutBtn.addEventListener('click', openAddShortcut);

    // add shortcut
    closeAddShortcut.addEventListener('click', () => hideModal(addShortcutModal));
    saveShortcut.addEventListener('click', saveShortcutFn);

    // viewer
    closeViewer.addEventListener('click', closeViewerFn);
    viewerExternal.addEventListener('click', () => {
      if (currentViewerUrl) window.open(currentViewerUrl, '_blank', 'noopener');
    });

    // close modals on overlay click
    [settingsModal, pinModal, privateModal, addShortcutModal].forEach(overlay => {
      overlay.addEventListener('click', (e) => {
        if (e.target === overlay) hideModal(overlay);
      });
    });
    viewerOverlay.addEventListener('click', (e) => {
      // only close when clicking outside the viewer panel (the overlay padding area)
      if (e.target === viewerOverlay) closeViewerFn();
    });

    // Escape closes topmost
    document.addEventListener('keydown', (e) => {
      if (e.key !== 'Escape') return;
      if (viewerOverlay.classList.contains('show')) return closeViewerFn();
      if (addShortcutModal.classList.contains('show')) return hideModal(addShortcutModal);
      if (privateModal.classList.contains('show')) return hideModal(privateModal);
      if (pinModal.classList.contains('show')) return hideModal(pinModal);
      if (settingsModal.classList.contains('show')) return hideModal(settingsModal);
    });
  }

  // ---------- Init ----------
  function init() {
    bindEvents();
    // show Hijri placeholder as trigger hint only visually normal
    hijriDateBtn.textContent = '—';
    gregDateEl.textContent = formatGregDate(new Date());
    loadAndRender();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
