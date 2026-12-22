/* GameBridge for Android (Capacitor + runtime AdManager for AdMob/Unity Ads + FCM Push + Custom Tabs).
   Injected by the builder before the game loads.
   In a normal browser it does nothing, so the web app's own mock bridge is used there.
   No hard-coded ad unit IDs or test fallbacks exist here — ads obey GameBridge.setAdConfig(json) only. */
(function () {
  var C = window.Capacitor;
  if (!C || !C.isNativePlatform || !C.isNativePlatform()) return;
  var App = C.Plugins && C.Plugins.App;
  var native = window.__GB_NATIVE__ || null;

  var config = {
    adsEnabled: false,
    interstitialEvery: 3,
    interstitialMinGapSec: 90,
    firstInterstitialLevel: 0
  };

  function fire(name, detail) {
    window.dispatchEvent(new CustomEvent(name, { detail: detail || {} }));
  }
  function setAdH(h) {
    var safe = Number(h) > 0 ? Math.round(Number(h)) : 0;
    document.documentElement.style.setProperty('--ad-h', safe + 'px');
  }
  function applyConfigObject(obj) {
    if (!obj || typeof obj !== 'object') return;
    if (typeof obj.adsEnabled === 'boolean') config.adsEnabled = obj.adsEnabled;
    if (typeof obj.interstitialEvery === 'number' && isFinite(obj.interstitialEvery)) {
      config.interstitialEvery = Math.max(1, Math.round(obj.interstitialEvery));
    }
    if (typeof obj.interstitialMinGapSec === 'number' && isFinite(obj.interstitialMinGapSec)) {
      config.interstitialMinGapSec = Math.max(0, Math.round(obj.interstitialMinGapSec));
    }
    if (typeof obj.firstInterstitialLevel === 'number' && isFinite(obj.firstInterstitialLevel)) {
      config.firstInterstitialLevel = Math.max(0, Math.round(obj.firstInterstitialLevel));
    }
  }
  function hydrateConfigFromNative() {
    try {
      if (native && typeof native.getGameBridgeConfig === 'function') {
        var raw = native.getGameBridgeConfig();
        if (typeof raw === 'string' && raw.length > 0) {
          applyConfigObject(JSON.parse(raw));
        }
      }
    } catch (e) {}
  }

  // Hydrate cached runtime ad config immediately (defaults to adsEnabled: false if none exists)
  hydrateConfigFromNative();

  // Native promise resolver & event emitter
  var reqSeq = 0;
  var pending = {};
  window.__GB_RESOLVE__ = function (id, value) {
    var entry = pending[id];
    if (!entry) return;
    delete pending[id];
    clearTimeout(entry.timer);
    entry.resolve(value);
  };
  window.__GB_EMIT__ = function (name, detail) {
    if (name === 'gamebridge:banner') {
      setAdH(detail && detail.height ? detail.height : 0);
    } else if (name === 'gamebridge:adconfig') {
      applyConfigObject(detail);
    }
    fire(name, detail);
  };

  function callNativeAsync(method, fallback, timeoutMs) {
    if (!native || typeof native[method] !== 'function') return Promise.resolve(fallback);
    var id = 'gb_' + (++reqSeq);
    return new Promise(function (resolve) {
      var timer = setTimeout(function () {
        if (pending[id]) {
          delete pending[id];
          resolve(fallback);
        }
      }, timeoutMs || 15000);
      pending[id] = { resolve: resolve, timer: timer };
      try {
        native[method](id);
      } catch (e) {
        delete pending[id];
        clearTimeout(timer);
        resolve(fallback);
      }
    });
  }

  function isSafeHttpUrl(rawUrl) {
    try {
      var u = new URL(String(rawUrl || '').trim());
      return u.protocol === 'https:' || u.protocol === 'http:';
    } catch (e) {
      return false;
    }
  }

  window.GameBridge = {
    isNative: true,
    config: config,
    setAdConfig: function (json) {
      try {
        if (typeof json !== 'string' || !json.trim()) return;
        var parsed = JSON.parse(json);
        if (!parsed || typeof parsed !== 'object') return;
        // Optimistically sync JS config right away, then persist/validate in native AdManager
        if (typeof parsed.enabled === 'boolean') config.adsEnabled = parsed.enabled;
        if (parsed.interstitial && typeof parsed.interstitial === 'object') {
          if (typeof parsed.interstitial.everyNActions === 'number' && isFinite(parsed.interstitial.everyNActions)) {
            config.interstitialEvery = Math.max(1, Math.round(parsed.interstitial.everyNActions));
          }
          if (typeof parsed.interstitial.minGapSeconds === 'number' && isFinite(parsed.interstitial.minGapSeconds)) {
            config.interstitialMinGapSec = Math.max(0, Math.round(parsed.interstitial.minGapSeconds));
          }
        }
        if (native && typeof native.setAdConfig === 'function') {
          native.setAdConfig(json);
        }
      } catch (e) {
        // Ignore invalid input, never crash
      }
    },
    getAdDebug: function () {
      try {
        if (native && typeof native.getAdDebug === 'function') {
          return native.getAdDebug();
        }
      } catch (e) {}
      return JSON.stringify({
        configSource: 'none',
        mode: '',
        activeNetwork: '',
        env: '',
        bannerUnit: '',
        lastError: 'native_bridge_unavailable'
      });
    },
    showBanner: function () {
      try {
        if (native && typeof native.showBanner === 'function') {
          native.showBanner();
        }
      } catch (e) {
        setAdH(0);
      }
    },
    hideBanner: function () {
      try {
        if (native && typeof native.hideBanner === 'function') {
          native.hideBanner();
        } else {
          setAdH(0);
          fire('gamebridge:banner', { height: 0 });
        }
      } catch (e) {
        setAdH(0);
      }
    },
    showInterstitial: function () {
      return callNativeAsync('showInterstitial', undefined, 30000).then(function () {
        return undefined;
      });
    },
    showRewarded: function () {
      return callNativeAsync('showRewarded', false, 60000).then(function (rewarded) {
        return rewarded === true;
      });
    },
    requestNotificationPermission: function () {
      return callNativeAsync('requestNotificationPermission', false, 60000).then(function (res) {
        return !!res;
      });
    },
    getNotificationPermission: function () {
      try {
        if (native && typeof native.getNotificationPermissionSync === 'function') {
          var status = native.getNotificationPermissionSync();
          if (status === 'granted' || status === 'denied' || status === 'default') {
            return Promise.resolve(status);
          }
        }
      } catch (e) {}
      return Promise.resolve('default');
    },
    getFcmToken: function () {
      return callNativeAsync('getFcmToken', null, 15000).then(function (token) {
        return typeof token === 'string' && token.length > 0 ? token : null;
      });
    },
    openNotificationSettings: function () {
      try {
        if (native && typeof native.openNotificationSettings === 'function') {
          native.openNotificationSettings();
        }
      } catch (e) {}
    },
    openLink: function (url) {
      if (!isSafeHttpUrl(url)) return;
      try {
        if (native && typeof native.openLink === 'function') {
          native.openLink(String(url).trim());
        }
      } catch (e) {}
    },
    exitApp: function () {
      try {
        if (App) App.exitApp();
      } catch (e) {}
    }
  };

  if (native && typeof native.onBridgeReady === 'function') {
    var notifyReady = function () {
      setTimeout(function () {
        try { native.onBridgeReady(); } catch (e) {}
      }, 0);
    };
    if (document.readyState === 'complete') {
      notifyReady();
    } else {
      window.addEventListener('load', notifyReady, { once: true });
    }
  }

  if (App) {
    App.addListener('backButton', function () { fire('gamebridge:back'); });
    App.addListener('pause', function () { fire('gamebridge:pause'); });
    App.addListener('resume', function () { fire('gamebridge:resume'); });
  }
})();
