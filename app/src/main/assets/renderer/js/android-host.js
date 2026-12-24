(() => {
  const bridge = window.AndroidBridge;

  if (!bridge) {
    console.error('[Capri Android] AndroidBridge no disponible');
    return;
  }

  const parse = (value, fallback) => {
    if (value !== null && typeof value === 'object') return value;
    try {
      return JSON.parse(value);
    } catch {
      return fallback;
    }
  };

  const pending = new Map();
  let chatDeltaHandler = () => {};
  let modelImportProgressHandler = () => {};
  let modelImportCompleteHandler = () => {};
  let windowsHandler = () => {};

  window.__capriModelImportProgress = (copied, total) => {
    modelImportProgressHandler({
      copied: Number(copied),
      total: Number(total)
    });
  };

  window.__capriModelImportComplete = (ok, message) => {
    modelImportCompleteHandler({
      ok: Boolean(ok),
      message: String(message || '')
    });
  };

  window.__capriChatDelta = (id, text) => {
    chatDeltaHandler({ id: Number(id), text });
  };

  window.__capriChatComplete = (id, json) => {
    const key = Number(id);
    const resolve = pending.get(key);
    if (!resolve) return;

    pending.delete(key);
    resolve(parse(json, {
      ok: false,
      error: 'Respuesta inválida del servicio.',
      code: 'invalid'
    }));
  };

  let notificationPermissionResolver = null;
  window.__capriNotificationPermissionResult = (granted) => {
    const resolve = notificationPermissionResolver;
    notificationPermissionResolver = null;
    if (resolve) resolve(Boolean(granted));
  };

  window.host = {
    requestCapriNotificationPermission: () => new Promise((resolve) => {
      if (typeof bridge.requestCapriNotificationPermission !== 'function'
          || (typeof bridge.isFloatingMode === 'function' && bridge.isFloatingMode())) {
        resolve(false);
        return;
      }
      notificationPermissionResolver = resolve;
      try {
        bridge.requestCapriNotificationPermission();
      } catch (error) {
        notificationPermissionResolver = null;
        resolve(false);
      }
    }),
    sendCapriBirthdayGreeting: (title, message) => {
      if (typeof bridge.sendCapriBirthdayGreeting !== 'function'
          || (typeof bridge.isFloatingMode === 'function' && bridge.isFloatingMode())) {
        return false;
      }
      return Boolean(bridge.sendCapriBirthdayGreeting(
        String(title || ''),
        String(message || '')
      ));
    },
    getConfig: async () => parse(bridge.getConfig(), {}),

    setConfig: async (patch) => {
      bridge.setConfig(JSON.stringify(patch || {}));
      return parse(bridge.getConfig(), {});
    },

    phoneState: async (since = 0) => {
      if (typeof bridge.phoneState !== 'function') {
        return { allowed: false, lastId: 0, events: [], media: {} };
      }
      return parse(bridge.phoneState(Number(since) || 0), {
        allowed: false, lastId: 0, events: [], media: {}
      });
    },
    notificationAccessAllowed: () =>
      typeof bridge.notificationAccessAllowed === 'function'
        && bridge.notificationAccessAllowed(),
    openNotificationSettings: () => {
      if (typeof bridge.openNotificationSettings === 'function') {
        bridge.openNotificationSettings();
        return true;
      }
      return false;
    },
    openPhoneNotification: (key) =>
      typeof bridge.openPhoneNotification === 'function'
        && bridge.openPhoneNotification(String(key || '')),
    mediaControl: (action) =>
      typeof bridge.mediaControl === 'function'
        && bridge.mediaControl(String(action || '')),
    openMediaPlayer: () =>
      typeof bridge.openMediaPlayer === 'function'
        && bridge.openMediaPlayer(),

    listSounds: async () => parse(bridge.listSounds(), []),

    useProvider: async (options) => {
      if (typeof bridge.useProvider !== 'function') {
        return { ok: false, error: 'Proveedor no disponible en Android.' };
      }
      return parse(
        bridge.useProvider(JSON.stringify(options || {})),
        { ok: false, error: 'Respuesta inválida del proveedor.' }
      );
    },

    keyPage: (provider) => {
      if (typeof bridge.keyPage === 'function') {
        bridge.keyPage(String(provider || ''));
      }
    },

    hooksStatus: async () =>
      parse(bridge.hooksStatus(), { installed: false }),

    chatStatus: async () => parse(bridge.chatStatus(), {
      ok: false,
      error: 'No se pudo consultar el estado del chat.',
      code: 'nomodel'
    }),

    chatMemory: async () => parse(bridge.chatMemory(), []),

    chatRemember: (history) =>
      bridge.chatRemember(JSON.stringify(history || [])),

    chatSend: ({ id, messages }) => new Promise((resolve) => {
      const key = Number(id);

      pending.set(key, resolve);

      try {
        const accepted = bridge.chatSend(
          key,
          JSON.stringify(messages || [])
        );

        if (!accepted) {
          pending.delete(key);
          resolve({
            ok: false,
            error: 'No hay proveedor, modelo o credencial configurados.',
            code: 'nomodel'
          });
        }
      } catch (error) {
        pending.delete(key);
        resolve({
          ok: false,
          error: String(error),
          code: 'bridge'
        });
      }
    }),

    chatStop: (id) => {
      const key = Number(id);

      try {
        bridge.chatStop(key);
      } finally {
        const resolve = pending.get(key);
        if (resolve) {
          pending.delete(key);
          resolve({
            ok: false,
            error: 'La petición fue cancelada.',
            code: 'stopped'
          });
        }
      }
    },

    windowsNow: async () => null,
  demoWindow: async () => false,
  screens: async () => {
    const width = window.innerWidth || document.documentElement.clientWidth || 1;
    const height = window.innerHeight || document.documentElement.clientHeight || 1;
    return {
      current: 'android',
      origin: { x: 0, y: 0 },
      list: [{ id: 'android', x: 0, y: 0, w: width, h: height }]
    };
  },
  moveScreen: async () => null,
  claudeFound: async () => false,
    cursor: async () => null,
    openApps: async () => [],
    setInteractive: () => {},
    rearm: () => {},
    openModelPicker: () => {
      if (typeof bridge.openModelPicker === 'function') {
        bridge.openModelPicker();
      }
    },
    openBackgroundPicker: () => {
      if (typeof bridge.openBackgroundPicker === 'function') {
        bridge.openBackgroundPicker();
        return true;
      }
      return false;
    },
    resetBackground: () => {
      if (typeof bridge.resetBackground === 'function') {
        bridge.resetBackground();
        return true;
      }
      return false;
    },
    isFloatingMode: () => {
      return typeof bridge.isFloatingMode === 'function'
        && bridge.isFloatingMode();
    },
    startCapriOverlay: () => {
      if (typeof bridge.startCapriOverlay === 'function') {
        bridge.startCapriOverlay();
      }
    },
    stopCapriOverlay: () => {
      if (typeof bridge.stopCapriOverlay === 'function') {
        bridge.stopCapriOverlay();
      }
    },
    openMenu: () => {},
    focusOverlay: (focused) => {
      if (typeof bridge.focusOverlay === 'function') {
        bridge.focusOverlay(Boolean(focused));
      }
    },
    setKeyboardVisible: (visible) => {
      if (typeof bridge.setKeyboardVisible === 'function') {
        bridge.setKeyboardVisible(Boolean(visible));
      }
    },
    setCapriTouchZones: (json) => {
      if (typeof bridge.setCapriTouchZones === 'function') {
        bridge.setCapriTouchZones(String(json));
      }
    },
    onConfig: () => {},
    onResize: () => {},
    onWindows: (fn) => {
      windowsHandler = typeof fn === 'function' ? fn : () => {};
    },
    publishWindows: (data) => {
      windowsHandler(data);
    },
    onClaudeEvent: () => {},
    onCommand: () => {},
    onChatDelta: (fn) => {
      chatDeltaHandler = typeof fn === 'function' ? fn : () => {};
    },
    onModelImportProgress: (fn) => {
      modelImportProgressHandler = typeof fn === 'function' ? fn : () => {};
    },
    onModelImportComplete: (fn) => {
      modelImportCompleteHandler = typeof fn === 'function' ? fn : () => {};
    },
    onSetupProgress: () => {}
  };
})();
