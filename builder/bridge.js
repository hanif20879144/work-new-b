/* GameBridge for Android (Capacitor + AdMob). Injected by the builder before the game loads.
   In a normal browser it does nothing, so the game's own test (mock) bridge is used there. */
(function () {
  var C = window.Capacitor;
  if (!C || !C.isNativePlatform || !C.isNativePlatform()) return;
  var CFG = window.__GB_CFG || {};
  var AdMob = C.Plugins.AdMob, App = C.Plugins.App;
  var TEST = !!CFG.testAds;
  var config = { adsEnabled: true, interstitialEvery: 3, interstitialMinGapSec: 90, firstInterstitialLevel: 3 };
  var ready = false, bannerOn = false, interReady = false, rewardReady = false;

  function log(m) { try { console.log('[GameBridge] ' + m); } catch (e) {} }
  function fire(name, detail) { window.dispatchEvent(new CustomEvent(name, { detail: detail || {} })); }
  function setAdH(h) { document.documentElement.style.setProperty('--ad-h', (h || 0) + 'px'); fire('gamebridge:banner', { height: h || 0 }); }
  function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

  // remote admin panel (config.json on GitHub Pages)
  if (CFG.configUrl) {
    fetch(CFG.configUrl + (CFG.configUrl.indexOf('?') < 0 ? '?' : '&') + 't=' + Date.now(), { cache: 'no-store' })
      .then(function (r) { return r.json(); })
      .then(function (j) { for (var k in j) config[k] = j[k]; if (!config.adsEnabled) { try { AdMob.removeBanner(); } catch (e) {} setAdH(0); } })
      .catch(function () {});
  }

  function prepInter() {
    if (!CFG.interstitialId || !config.adsEnabled) return;
    AdMob.prepareInterstitial({ adId: CFG.interstitialId, isTesting: TEST }).then(function () { interReady = true; }).catch(function () { interReady = false; setTimeout(prepInter, 30000); });
  }
  function prepReward() {
    if (!CFG.rewardedId || !config.adsEnabled) return;
    AdMob.prepareRewardVideoAd({ adId: CFG.rewardedId, isTesting: TEST }).then(function () { rewardReady = true; }).catch(function () { rewardReady = false; setTimeout(prepReward, 30000); });
  }

  var init = (async function () {
    try {
      await AdMob.initialize({ initializeForTesting: TEST });
      try {
        var info = await AdMob.requestConsentInfo();
        if (info.isConsentFormAvailable && info.status === 'REQUIRED') await AdMob.showConsentForm();
      } catch (e) {}
      AdMob.addListener('bannerAdSizeChanged', function (s) { if (bannerOn) setAdH(s && s.height ? s.height : 0); });
      ready = true; log('ads ready test=' + TEST); prepInter(); prepReward();
    } catch (e) { ready = false; }
  })();

  // Native promise resolver & event emitter for Firebase Messaging and Custom Tabs
  var native = window.__GB_NATIVE__ || null;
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
    showBanner: function () {
      init.then(function () {
        if (!ready || !config.adsEnabled || !CFG.bannerId) return;
        bannerOn = true;
        AdMob.showBanner({ adId: CFG.bannerId, adSize: 'ADAPTIVE_BANNER', position: 'BOTTOM_CENTER', margin: 0, isTesting: TEST }).catch(function () { bannerOn = false; setAdH(0); });
      });
    },
    hideBanner: function () { bannerOn = false; try { AdMob.hideBanner(); } catch (e) {} setAdH(0); },
    showInterstitial: function () {
      return init.then(function () {
        if (!ready || !config.adsEnabled || !interReady) return;
        interReady = false;
        return new Promise(function (resolve) {
          var subs = [], fin = false, done = function (why) {
            if (fin) return; fin = true; log('interstitial finish ' + why);
            subs.forEach(function (p) { Promise.resolve(p).then(function (h) { try { h.remove(); } catch (e) {} }); });
            setTimeout(function () { resolve(); prepInter(); }, 50);
          };
          subs.push(AdMob.addListener('interstitialAdDismissed', function () { done('dismissed'); }));
          subs.push(AdMob.addListener('interstitialAdFailedToShow', function () { done('failed'); }));
          if (App) subs.push(App.addListener('resume', function () { setTimeout(function () { done('resume'); }, 700); }));
          AdMob.showInterstitial().catch(function () { done('reject'); });
        });
      }).catch(function () {});
    },
    showRewarded: function () {
      return init.then(async function () {
        if (!ready || !config.adsEnabled) return false;
        if (!rewardReady) { prepReward(); for (var i = 0; i < 10 && !rewardReady; i++) await wait(500); if (!rewardReady) return false; }
        rewardReady = false;
        return new Promise(function (resolve) {
          var earned = false, done = false, subs = [];
          var finish = function (why) {
            if (done) return; done = true; log('rewarded finish ' + why + ' earned=' + earned);
            subs.forEach(function (p) { Promise.resolve(p).then(function (h) { try { h.remove(); } catch (e) {} }); });
            setTimeout(function () { resolve(earned); prepReward(); }, 50);
          };
          subs.push(AdMob.addListener('onRewardedVideoAdReward', function () { earned = true; log('reward event'); }));
          subs.push(AdMob.addListener('onRewardedVideoAdDismissed', function () { finish('dismissed'); }));
          subs.push(AdMob.addListener('onRewardedVideoAdFailedToShow', function () { finish('failed'); }));
          // backup: when the app comes back to the front, the ad is closed
          if (App) subs.push(App.addListener('resume', function () { setTimeout(function () { finish('resume'); }, 700); }));
          AdMob.showRewardVideoAd().then(function () { earned = true; log('reward resolved'); }).catch(function (e) { log('reward reject ' + (e && e.message)); finish('reject'); });
        });
      }).catch(function () { return false; });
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
    exitApp: function () { try { App.exitApp(); } catch (e) {} }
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
