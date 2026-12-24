const NOTE_FOR = 7000;
const MUSIC_FOR = 15000;
const PAUSED_FOR = 12000;

const TEXT = {
  es: {
    note: 'NOTIFICACIÓN', music: 'SONANDO AHORA', paused: 'EN PAUSA',
    previous: 'Anterior', play: 'Reproducir', pause: 'Pausar',
    next: 'Siguiente', open: 'Abrir reproductor', close: 'Cerrar',
    permission: 'Permiso de notificaciones', enabled: 'Activado',
    disabled: 'Desactivado', activate: 'Abrir ajustes de Android',
    hop: 'Capri se sienta en las tarjetas', musicCard: 'Tarjeta de música',
    back: 'Volver', settings: 'Ajustes de notificaciones y música',
    noMusic: 'No hay música activa',
    appsTitle: 'Aplicaciones de música',
    appsDescription: 'Elige qué aplicaciones pueden controlar mi música.',
    auto: 'Detección automática',
    manual: 'Selección manual',
    noApps: 'No detecto reproductores activos. Abre primero una aplicación de música.',
    save: 'Guardar selección'
  },
  en: {
    note: 'NOTIFICATION', music: 'NOW PLAYING', paused: 'PAUSED',
    previous: 'Previous', play: 'Play', pause: 'Pause',
    next: 'Next', open: 'Open player', close: 'Close',
    permission: 'Notification access', enabled: 'Enabled',
    disabled: 'Disabled', activate: 'Open Android settings',
    hop: 'Capri sits on cards', musicCard: 'Music card',
    back: 'Back', settings: 'Notifications and music settings',
    noMusic: 'No active music',
    appsTitle: 'Music apps',
    appsDescription: 'Choose which apps can control my music.',
    auto: 'Automatic detection',
    manual: 'Manual selection',
    noApps: 'No active players detected. Open a music app first.',
    save: 'Save selection'
  },
  fr: {
    note: 'NOTIFICATION', music: 'EN COURS', paused: 'EN PAUSE',
    previous: 'Précédent', play: 'Lire', pause: 'Pause',
    next: 'Suivant', open: 'Ouvrir le lecteur', close: 'Fermer',
    permission: 'Accès aux notifications', enabled: 'Activé',
    disabled: 'Désactivé', activate: 'Ouvrir les paramètres Android',
    hop: 'Capri s’assoit sur les cartes', musicCard: 'Carte musicale',
    back: 'Retour', settings: 'Notifications et musique',
    noMusic: 'Aucune musique active',
    appsTitle: 'Applications musicales',
    appsDescription: 'Choisissez les applications qui peuvent contrôler ma musique.',
    auto: 'Détection automatique',
    manual: 'Sélection manuelle',
    noApps: 'Aucun lecteur actif détecté. Ouvrez d’abord une application musicale.',
    save: 'Enregistrer la sélection'
  },
  pt: {
    note: 'NOTIFICAÇÃO', music: 'TOCANDO AGORA', paused: 'PAUSADO',
    previous: 'Anterior', play: 'Reproduzir', pause: 'Pausar',
    next: 'Próxima', open: 'Abrir reprodutor', close: 'Fechar',
    permission: 'Acesso às notificações', enabled: 'Ativado',
    disabled: 'Desativado', activate: 'Abrir configurações do Android',
    hop: 'Capri senta nos cartões', musicCard: 'Cartão de música',
    back: 'Voltar', settings: 'Notificações e música',
    noMusic: 'Nenhuma música ativa',
    appsTitle: 'Aplicativos de música',
    appsDescription: 'Escolha quais aplicativos podem controlar minha música.',
    auto: 'Detecção automática',
    manual: 'Seleção manual',
    noApps: 'Nenhum reprodutor ativo detectado. Abra primeiro um aplicativo de música.',
    save: 'Salvar seleção'
  },
  ru: {
    note: 'УВЕДОМЛЕНИЕ', music: 'СЕЙЧАС ИГРАЕТ', paused: 'ПАУЗА',
    previous: 'Назад', play: 'Играть', pause: 'Пауза',
    next: 'Далее', open: 'Открыть плеер', close: 'Закрыть',
    permission: 'Доступ к уведомлениям', enabled: 'Включено',
    disabled: 'Выключено', activate: 'Открыть настройки Android',
    hop: 'Капри сидит на карточках', musicCard: 'Музыкальная карточка',
    back: 'Назад', settings: 'Уведомления и музыка',
    noMusic: 'Музыка не воспроизводится',
    appsTitle: 'Музыкальные приложения',
    appsDescription: 'Выберите приложения, которые могут управлять моей музыкой.',
    auto: 'Автоматическое обнаружение',
    manual: 'Ручной выбор',
    noApps: 'Активные плееры не найдены. Сначала откройте музыкальное приложение.',
    save: 'Сохранить выбор'
  }
};

const clamp = (v, min, max) => Math.max(min, Math.min(max, v));

export class Notes {
  constructor({ capri, guide, host, lang }) {
    this.capri = capri;
    this.guide = guide;
    this.host = host;
    this.lang = lang;
    this.config = {};
    this.media = null;
    this.note = null;
    this.cursor = 0;
    this.initialized = false;
    this.allowed = false;
    this.running = false;
    this.polling = false;
    this.timer = null;
    this.noteTimer = null;
    this.musicTimer = null;
    this.hideTimers = new Map();
    this.dragging = false;
    this.musicPosition = null;
    this.musicFolded = false;

    this.notice = this.createNotice();
    this.music = this.createMusic();

    this.loadPosition();
    this.music.classList.toggle('is-folded', this.musicFolded);
    this.place();
    this.feed();

    this.visibility = () => {
      if (document.visibilityState === 'visible') {
        this.poll();
      } else {
        clearTimeout(this.timer);
        this.timer = null;
      }
    };

    document.addEventListener('visibilitychange', this.visibility);
    this.resize = () => this.place();
    window.addEventListener('resize', this.resize);

    this.running = true;
    this.poll();
  }

  get t() {
    return TEXT[this.lang()] || TEXT.es;
  }

  async getConfig() {
    try {
      this.config = await this.host.getConfig();
    } catch (_) {
      this.config = {};
    }
    return this.config;
  }

  createNotice() {
    const el = document.createElement('section');
    el.className = 'anote anote--note';
    el.hidden = true;
    el.innerHTML = `
      <div class="anote__body">
        <div class="anote__tag"></div>
        <div class="anote__title"></div>
        <div class="anote__sub"></div>
      </div>
      <button class="anote__x" type="button" aria-label="Close">×</button>
    `;
    el.querySelector('.anote__x').addEventListener('click', (event) => {
      event.stopPropagation();
      this.hideNote();
    });
    el.addEventListener('click', (event) => {
      if (event.target.closest('button')) return;
      if (this.note?.key) this.host.openPhoneNotification(this.note.key);
      this.hideNote();
    });
    document.body.appendChild(el);
    return el;
  }

  createMusic() {
    const el = document.createElement('section');
    el.className = 'anote anote--music';
    el.hidden = true;
    el.innerHTML = `
      <button class="anote__grip" type="button" aria-label="Move">⠿</button>
      <div class="anote__body">
        <div class="anote__tag"></div>
        <div class="anote__title"></div>
        <div class="anote__sub"></div>
      </div>
      <div class="anote__ctl">
        <button type="button" data-a="previous" aria-label="Previous">|◀</button>
        <button type="button" data-a="toggle" class="anote__play" aria-label="Play or pause">▶</button>
        <button type="button" data-a="next" aria-label="Next">▶|</button>
        <button type="button" data-a="fold" class="anote__fold" aria-label="Fold">−</button>
        <button type="button" data-a="open" class="anote__open" aria-label="Expand card">♪</button>
      </div>
    `;

    el.querySelector('[data-a="previous"]').addEventListener('click', () => this.control('previous'));
    el.querySelector('[data-a="toggle"]').addEventListener('click', () => this.control('toggle'));
    el.querySelector('[data-a="next"]').addEventListener('click', () => this.control('next'));
    el.querySelector('[data-a="fold"]').addEventListener('click', () => this.fold(!this.musicFolded));
    el.querySelector('[data-a="open"]').addEventListener('click', () => this.fold(false));
    el.querySelector('.anote__body').addEventListener('click', () => this.host.openMediaPlayer());

    this.makeMovable(el);
    document.body.appendChild(el);
    return el;
  }

  makeMovable(el) {
    let start = null;

    el.addEventListener('pointerdown', (event) => {
      if (event.target.closest('button') && !event.target.closest('.anote__grip')) return;
      start = {
        x: event.clientX,
        y: event.clientY,
        left: el.offsetLeft,
        top: el.offsetTop,
        moved: false
      };
      this.dragging = false;
      el.setPointerCapture?.(event.pointerId);
    });

    el.addEventListener('pointermove', (event) => {
      if (!start) return;
      const dx = event.clientX - start.x;
      const dy = event.clientY - start.y;
      if (!start.moved && Math.hypot(dx, dy) < 8) return;
      start.moved = true;
      this.dragging = true;
      this.moveMusic(start.left + dx, start.top + dy);
      this.feed();
    });

    const finish = () => {
      if (!start) return;
      if (start.moved) this.savePosition();
      start = null;
      setTimeout(() => { this.dragging = false; }, 80);
      this.feed();
    };

    el.addEventListener('pointerup', finish);
    el.addEventListener('pointercancel', finish);
  }

  moveMusic(x, y) {
    const w = this.music.offsetWidth || 340;
    const h = this.music.offsetHeight || 70;
    const maxX = Math.max(8, innerWidth - w - 8);
    const maxY = Math.max(8, innerHeight - h - 8);
    this.music.style.left = `${clamp(x, 8, maxX)}px`;
    this.music.style.top = `${clamp(y, 8, maxY)}px`;
    this.music.style.right = 'auto';
    this.music.style.bottom = 'auto';
  }

  loadPosition() {
    try {
      if (localStorage.getItem('capri.musicCardPositionVersion') !== '2') {
        localStorage.removeItem('capri.musicCard');
        localStorage.setItem('capri.musicCardPositionVersion', '2');
      }
      const saved = JSON.parse(localStorage.getItem('capri.musicCard') || 'null');
      if (saved && Number.isFinite(saved.x) && Number.isFinite(saved.y)) {
        this.musicPosition = saved;
      }
      this.musicFolded = localStorage.getItem('capri.musicFolded') === 'true';
    } catch (_) {}
  }

  savePosition() {
    const w = Math.max(1, innerWidth - this.music.offsetWidth);
    const h = Math.max(1, innerHeight - this.music.offsetHeight);
    this.musicPosition = {
      x: clamp(this.music.offsetLeft / w, 0, 1),
      y: clamp(this.music.offsetTop / h, 0, 1)
    };
    try {
      localStorage.setItem('capri.musicCard', JSON.stringify(this.musicPosition));
    } catch (_) {}
  }

  place() {
    this.notice.style.top = `${Math.max(40, Math.round(innerHeight * 0.30))}px`;
    if (this.musicPosition) {
      this.moveMusic(
        this.musicPosition.x * Math.max(1, innerWidth - this.music.offsetWidth),
        this.musicPosition.y * Math.max(1, innerHeight - this.music.offsetHeight)
      );
    } else {
      this.moveMusic(12, innerHeight * 0.58);
    }
    this.feed();
  }

  fold(value) {
    this.musicFolded = Boolean(value);
    this.music.classList.toggle('is-folded', this.musicFolded);
    try {
      localStorage.setItem('capri.musicFolded', String(this.musicFolded));
    } catch (_) {}
    this.place();
    this.feed();
  }

  show(el) {
    const old = this.hideTimers.get(el);
    if (old) clearTimeout(old);
    el.hidden = false;
    el.classList.remove('is-out');
    el.classList.remove('is-in');
    void el.offsetWidth;
    el.classList.add('is-in');
    this.feed();
  }

  hide(el) {
    if (el.hidden) return;
    el.classList.remove('is-in');
    el.classList.add('is-out');
    const timer = setTimeout(() => {
      el.hidden = true;
      el.classList.remove('is-out');
      this.feed();
    }, 320);
    this.hideTimers.set(el, timer);
    this.feed();
  }

  fill(el, tag, title, sub = '') {
    el.querySelector('.anote__tag').textContent = tag || '';
    el.querySelector('.anote__title').textContent = title || '';
    el.querySelector('.anote__sub').textContent = sub || '';
  }

  async poll() {
    if (!this.running || this.polling || document.visibilityState === 'hidden') return;
    this.polling = true;

    try {
      const state = await this.host.phoneState(this.cursor);
      this.allowed = Boolean(state.allowed);

      if (!this.initialized) {
        this.initialized = true;
        this.cursor = Number(state.lastId) || 0;
        await this.getConfig();
        this.onMedia(state.media || {});
      } else {
        const events = Array.isArray(state.events) ? state.events : [];
        const lastId = Number(state.lastId) || this.cursor;
        const firstId = Number(events[0]?.id) || 0;

        if (firstId && firstId > this.cursor + 1) {
          this.cursor = lastId;
        } else {
          for (const event of events) {
            this.cursor = Math.max(this.cursor, Number(event.id) || 0);
            const data = event.data || {};
            if (event.type === 'note:posted') this.onNote(data);
            else if (event.type === 'note:removed') this.onNoteRemoved(data.key);
            else if (event.type === 'media:update') this.onMedia(data);
          }
          this.cursor = Math.max(this.cursor, lastId);
        }
      }

      const currentMedia = state.media || {};
      const currentTitle = currentMedia.title || '';
      const currentArtist = currentMedia.artist || '';
      const currentApp = currentMedia.app || currentMedia.pkg || 'Media';
      const currentPlaying = Boolean(currentMedia.playing);

      if (
        currentTitle !== (this.media?.title || '') ||
        currentArtist !== (this.media?.artist || '') ||
        currentApp !== (this.media?.app || 'Media') ||
        currentPlaying !== Boolean(this.media?.playing)
      ) {
        this.onMedia(currentMedia);
      }
    } catch (error) {
      console.warn('[capri] phone state unavailable', error);
    } finally {
      this.polling = false;
      if (this.running && document.visibilityState !== 'hidden') {
        this.timer = setTimeout(() => this.poll(), 1800);
      }
    }
  }

  onNote(data) {
    if (!data?.key) return;

    this.note = {
      key: data.key,
      app: data.app || data.pkg || 'Android',
      title: data.title || data.app || 'Notificación'
    };

    this.fill(this.notice, this.note.app.toUpperCase(), this.note.title);
    this.notice.hidden = true;
    this.show(this.notice);

    clearTimeout(this.noteTimer);
    this.noteTimer = setTimeout(() => this.hideNote(), NOTE_FOR);
    this.hop('capri-note');
  }

  onNoteRemoved(key) {
    if (this.note?.key === key) this.hideNote();
  }

  hideNote() {
    clearTimeout(this.noteTimer);
    this.note = null;
    this.hide(this.notice);
  }

  onMedia(media) {
    this.media = media && media.title ? {
      title: media.title,
      artist: media.artist || '',
      app: media.app || media.pkg || 'Media',
      playing: Boolean(media.playing)
    } : null;

    if (!this.media || this.config.musicCard === false) {
      clearTimeout(this.musicTimer);
      this.hide(this.music);
      return;
    }

    const m = this.media;
    const tag = m.playing ? this.t.music : this.t.paused;
    this.fill(this.music, `${tag} · ${m.app}`, m.title, m.artist);
    this.music.classList.toggle('is-paused', !m.playing);
    this.music.querySelector('[data-a="toggle"]').textContent = m.playing ? 'Ⅱ' : '▶';

    const changed = this.lastMediaTitle !== m.title || this.lastMediaPlaying !== m.playing;
    this.lastMediaTitle = m.title;
    this.lastMediaPlaying = m.playing;

    if (this.music.hidden) {
      this.show(this.music);
      this.place();
    }

    if (m.playing || this.config.musicStay === 'always') {
      clearTimeout(this.musicTimer);
      this.musicTimer = null;
    } else if (changed) {
      clearTimeout(this.musicTimer);
      this.musicTimer = setTimeout(() => this.hide(this.music), PAUSED_FOR);
    }

    this.feed();
    if (changed) this.hop('capri-music');
  }

  async control(action) {
    const ok = await this.host.mediaControl(action);
    if (!ok) console.warn('[capri] media control unavailable:', action);
  }

  hop(id) {
    if (this.config.noteHop === false) return;
    setTimeout(() => {
      const capri = this.capri;
      if (!capri || capri.busy || capri.dragging || capri.hidden || capri.lounge) return;
      if (capri.perch?.id === id && capri.stance === 'sit') return;
      if (this.guide.panel?.current && !this.guide.panel.current.hold) return;
      if (this.guide.chat?.open) return;
      if (id === 'capri-music' && this.musicFolded) return;

      const win = capri.windows?.wins?.find((item) => item.id === id);
      if (!win || !capri.canSit(win)) return;

      const right = id === 'capri-music' ? 190 : 120;
      const dx = Math.max(60, Math.min(win.w - right, win.w * 0.30));
      Promise.resolve(capri.sitOn({ win, dx })).catch((error) => {
        console.warn('[capri] card perch failed', error);
      });
    }, 250);
  }

  feed() {
    const current = this.capri.windows || { fg: 0, wins: [] };
    const original = (current.wins || []).filter(
      (win) => win.id !== 'capri-note' && win.id !== 'capri-music'
    );
    const cards = [];

    for (const [id, el] of [
      ['capri-note', this.notice],
      ['capri-music', this.music]
    ]) {
      if (el.hidden || el.classList.contains('is-out') || (id === 'capri-music' && this.musicFolded)) continue;
      const r = el.getBoundingClientRect();
      if (r.width < 1 || r.height < 1) continue;
      cards.push({ id, x: r.left, y: r.top, w: r.width, h: r.height, max: false });
    }

    this.capri.setWindows({
      ...current,
      fg: cards[0]?.id || cards[1]?.id || current.fg || 0,
      wins: [...cards, ...original]
    });
  }

  async settings() {
    while (true) {
      const config = await this.getConfig();
      this.allowed = this.host.notificationAccessAllowed();
      const id = await this.guide.ask({
        face: 'smug',
        line: this.t.settings,
        quote: `${this.t.permission}: ${this.allowed ? this.t.enabled : this.t.disabled}\n${this.t.hop}: ${config.noteHop !== false ? this.t.enabled : this.t.disabled}\n${this.t.musicCard}: ${config.musicCard !== false ? this.t.enabled : this.t.disabled}`,
        actions: [
          { id: 'permission', label: this.t.activate, primary: !this.allowed },
          { id: 'hop', label: `${this.t.hop}: ${config.noteHop !== false ? '✓' : '○'}` },
          { id: 'music', label: `${this.t.musicCard}: ${config.musicCard !== false ? '✓' : '○'}` },
          { id: 'back', label: this.t.back }
        ]
      });

      if (id === 'permission') {
        this.host.openNotificationSettings();
        return;
      }
      if (id === 'hop') {
        await this.host.setConfig({ noteHop: config.noteHop === false });
        continue;
      }
      if (id === 'music') {
        const next = config.musicCard === false;
        await this.host.setConfig({ musicCard: next });
        this.config.musicCard = next;
        if (!next) this.hide(this.music);
        else if (this.media) this.onMedia(this.media);
        continue;
      }
      return;
    }
  }

  async musicAppsSettings() {
    const config = await this.getConfig();
    let apps = [];

    try {
      const raw = await this.host.mediaApps();
      apps = Array.isArray(raw) ? raw : JSON.parse(raw || '[]');
      if (!Array.isArray(apps)) apps = [];
    } catch (error) {
      console.warn('[capri] media apps unavailable', error);
    }

    let mode = config.musicSourceMode === 'manual' ? 'manual' : 'auto';
    const selected = new Set(
      Array.isArray(config.musicSourceApps) ? config.musicSourceApps : []
    );

    while (true) {
      const actions = [
        {
          id: 'auto',
          label: `${this.t.auto}: ${mode === 'auto' ? '✓' : '○'}`
        }
      ];

      for (const [index, app] of apps.entries()) {
        const checked = mode === 'manual' && selected.has(app.pkg);
        actions.push({
          id: `app:${index}`,
          label: `${checked ? '✓' : '○'} ${app.app || app.pkg}`
        });
      }

      actions.push({ id: 'save', label: this.t.save, primary: true });
      actions.push({ id: 'back', label: this.t.back });

      const status = mode === 'auto'
        ? this.t.auto
        : `${this.t.manual} (${selected.size})`;
      const quote = `${this.t.appsDescription}\n${status}` +
        (apps.length ? '' : `\n${this.t.noApps}`);

      const id = await this.guide.ask({
        face: 'smug',
        line: this.t.appsTitle,
        quote,
        actions
      });

      if (id === 'auto') {
        mode = 'auto';
        selected.clear();
        continue;
      }

      if (id?.startsWith('app:')) {
        const index = Number(id.slice(4));
        const app = apps[index];
        if (app?.pkg) {
          mode = 'manual';
          if (selected.has(app.pkg)) selected.delete(app.pkg);
          else selected.add(app.pkg);
        }
        continue;
      }

      if (id === 'save') {
        await this.host.setConfig({
          musicSourceMode: mode,
          musicSourceApps: [...selected]
        });
        this.host.refreshMedia?.();
        return;
      }

      return;
    }
  }

  destroy() {
    this.running = false;
    clearTimeout(this.timer);
    clearTimeout(this.noteTimer);
    clearTimeout(this.musicTimer);
    document.removeEventListener('visibilitychange', this.visibility);
    window.removeEventListener('resize', this.resize);
    for (const timer of this.hideTimers.values()) clearTimeout(timer);
    this.hideTimers.clear();
    this.notice.remove();
    this.music.remove();
  }
}
