(function () {
  var html5Video = null;
  var avplayObj = null;
  var hlsInstance = null;
  var mpegtsPlayer = null;
  var shakaPlayer = null;
  var overlay = null;
  var hud = null;
  var titleEl = null;
  var metaEl = null;
  var statusEl = null;
  var progressEl = null;
  var timeEl = null;
  var btnPlayPause = null;
  var hudTimer = null;
  var html5Timer = null;
  var activeEngine = "html5"; // "avplay" or "html5"
  var isPaused = false;
  var durationMs = 0;
  var currentMs = 0;
  var onCloseCallback = null;
  var currentStreamUrl = "";
  var isLiveTsStream = false;
  var userStopped = false;
  var reconnectTimer = null;

  function isTsUrl(url) {
    if (!url) return false;
    var low = url.toLowerCase();
    return low.indexOf(".m3u8") < 0 && low.indexOf("/api/live/") < 0 && /\.ts(\?|$)/i.test(url);
  }

  function scheduleLiveTsReconnect(delayMs, useAvPlay) {
    if (!isLiveTsStream || userStopped || !currentStreamUrl) return;
    if (reconnectTimer) clearTimeout(reconnectTimer);
    statusEl.textContent = "Reconnecting live stream...";
    reconnectTimer = setTimeout(function () {
      reconnectTimer = null;
      if (userStopped || !currentStreamUrl) return;
      if (useAvPlay && hasAvPlay()) playWithAvPlay(currentStreamUrl);
      else playWithHtml5(currentStreamUrl);
    }, delayMs || 300);
  }

  function formatTime(ms) {
    if (!ms || ms < 0 || !isFinite(ms)) return "00:00";
    var totalSec = Math.floor(ms / 1000);
    var hrs = Math.floor(totalSec / 3600);
    var mins = Math.floor((totalSec % 3600) / 60);
    var secs = totalSec % 60;
    function pad(n) { return n < 10 ? "0" + n : "" + n; }
    if (hrs > 0) return hrs + ":" + pad(mins) + ":" + pad(secs);
    return pad(mins) + ":" + pad(secs);
  }

  function updateProgressUI() {
    if (durationMs > 0) {
      var pct = Math.min(100, Math.max(0, (currentMs / durationMs) * 100));
      progressEl.style.width = pct + "%";
      timeEl.textContent = formatTime(currentMs) + " / " + formatTime(durationMs);
    } else {
      progressEl.style.width = "100%";
      timeEl.textContent = formatTime(currentMs) + " / LIVE";
    }
  }

  function showHud() {
    if (!hud) return;
    hud.classList.remove("hud-hidden");
    if (hudTimer) clearTimeout(hudTimer);
    hudTimer = setTimeout(function () {
      if (!isPaused) hud.classList.add("hud-hidden");
    }, 5000);
  }

  function hasAvPlay() {
    try {
      return typeof webapis !== "undefined" && webapis.avplay;
    } catch (e) {
      return false;
    }
  }

  function getEnginePref() {
    try {
      return localStorage.getItem("cs_player_engine") || "auto";
    } catch (e) {
      return "auto";
    }
  }

  function destroyHls() {
    if (hlsInstance) {
      try { hlsInstance.destroy(); } catch (e) {}
      hlsInstance = null;
    }
    if (mpegtsPlayer) {
      try { mpegtsPlayer.pause(); } catch (e) {}
      try { mpegtsPlayer.unload(); } catch (e) {}
      try { mpegtsPlayer.detachMediaElement(); } catch (e) {}
      try { mpegtsPlayer.destroy(); } catch (e) {}
      mpegtsPlayer = null;
    }
    if (shakaPlayer) {
      try { shakaPlayer.destroy(); } catch (e) {}
      shakaPlayer = null;
    }
  }

  function b64UrlToHex(b64) {
    if (!b64) return "";
    var s = b64.replace(/-/g, "+").replace(/_/g, "/");
    while (s.length % 4) s += "=";
    var bin = atob(s);
    var hex = "";
    for (var i = 0; i < bin.length; i++) {
      var h = bin.charCodeAt(i).toString(16);
      hex += h.length < 2 ? "0" + h : h;
    }
    return hex;
  }

  function fetchClearKeys(licenseKeyUrl, cb) {
    if (!licenseKeyUrl) { cb(null, {}, ""); return; }
    var xhr = new XMLHttpRequest();
    xhr.open("GET", licenseKeyUrl, true);
    xhr.timeout = 10000;
    xhr.onreadystatechange = function () {
      if (xhr.readyState === 4) {
        if (xhr.status >= 200 && xhr.status < 300) {
          try {
            var data = JSON.parse(xhr.responseText);
            var map = {};
            if (data && Array.isArray(data.keys)) {
              for (var i = 0; i < data.keys.length; i++) {
                var item = data.keys[i];
                if (item.kid && item.k) {
                  map[b64UrlToHex(item.kid)] = b64UrlToHex(item.k);
                }
              }
            }
            cb(null, map, (data && data.hdnea) ? String(data.hdnea) : "");
          } catch (e) { cb(e, {}, ""); }
        } else {
          cb(new Error("Key HTTP " + xhr.status), {}, "");
        }
      }
    };
    xhr.ontimeout = function () { cb(new Error("Key timeout"), {}, ""); };
    xhr.onerror = function () { cb(new Error("Key network error"), {}, ""); };
    xhr.send();
  }

  function playWithAvPlay(url) {
    activeEngine = "avplay";
    destroyHls();
    html5Video.classList.add("hidden");
    avplayObj.classList.remove("hidden");
    overlay.classList.add("avplay-mode");
    document.documentElement.style.background = "transparent";
    document.body.style.background = "transparent";
    var appShell = document.getElementById("app");
    if (appShell) appShell.classList.add("hidden");
    metaEl.textContent = "Engine: Samsung AVPlay | " + url;
    statusEl.textContent = "Buffering...";

    try {
      try { webapis.avplay.stop(); } catch (e0) {}
      try { webapis.avplay.close(); } catch (e1) {}

      webapis.avplay.open(url);
      try {
        webapis.avplay.setStreamingProperty("USER_AGENT", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
      } catch (uaErr) {}
      webapis.avplay.setDisplayRect(0, 0, window.innerWidth || 1920, window.innerHeight || 1080);
      webapis.avplay.setDisplayMethod("PLAYER_DISPLAY_MODE_LETTER_BOX");

      webapis.avplay.setListener({
        onbufferingstart: function () {
          statusEl.textContent = "Buffering...";
          showHud();
        },
        onbufferingprogress: function (percent) {
          statusEl.textContent = "Buffering " + percent + "%";
        },
        onbufferingcomplete: function () {
          statusEl.textContent = "";
        },
        onstreamcompleted: function () {
          if (isLiveTsStream && !userStopped) {
            scheduleLiveTsReconnect(300, true);
            return;
          }
          statusEl.textContent = "Playback Completed";
          stop();
        },
        oncurrentplaytime: function (ms) {
          currentMs = ms;
          updateProgressUI();
        },
        onerror: function (errType) {
          statusEl.textContent = "AVPlay Error: " + errType + " (trying HTML5)";
          playWithHtml5(url);
        }
      });

      webapis.avplay.prepareAsync(function () {
        durationMs = webapis.avplay.getDuration() || 0;
        isPaused = false;
        btnPlayPause.textContent = "Pause";
        statusEl.textContent = "";
        webapis.avplay.play();
        showHud();
      }, function () {
        statusEl.textContent = "AVPlay prepare failed, trying HTML5...";
        playWithHtml5(url);
      });
    } catch (ex) {
      playWithHtml5(url);
    }
  }

  function playWithHtml5(url, options) {
    options = options || {};
    activeEngine = "html5";
    destroyHls();
    overlay.classList.remove("avplay-mode");
    document.documentElement.style.background = "#0b0b12";
    document.body.style.background = "#0b0b12";
    var appShell = document.getElementById("app");
    if (appShell) appShell.classList.remove("hidden");
    avplayObj.classList.add("hidden");
    html5Video.classList.remove("hidden");
    metaEl.textContent = "Engine: HTML5/HLS | " + url;
    statusEl.textContent = "Loading stream...";

    var isM3u8 = url.toLowerCase().indexOf(".m3u8") >= 0 || url.indexOf("/api/live/") >= 0;
    var isMpd = !isM3u8 && (/\.mpd(\?|$)/i.test(url) || url.indexOf("/api/jioplus/live/") >= 0 || url.indexOf("/api/plustv/live/") >= 0);
    var isTs = !isM3u8 && !isMpd && /\.ts(\?|$)/i.test(url);

    if (isMpd && typeof shaka !== "undefined" && shaka.Player && shaka.Player.isBrowserSupported()) {
      metaEl.textContent = "Engine: Shaka/DASH (ClearKey) | " + url;
      fetchClearKeys(options.licenseKeyUrl, function (kErr, keyMap, hdneaToken) {
        if (userStopped) return;
        var mergedKeys = Object.assign({}, options.clearKeys || {}, keyMap || {});
        var activeHdnea = hdneaToken || "";
        try {
          if (shaka.polyfill && shaka.polyfill.installAll) shaka.polyfill.installAll();
          shakaPlayer = new shaka.Player(html5Video);
          var netEngine = shakaPlayer.getNetworkingEngine();
          if (netEngine) {
            netEngine.registerRequestFilter(function (type, request) {
              if (!activeHdnea || !request || !request.uris) return;
              if (type === shaka.net.NetworkingEngine.RequestType.SEGMENT || type === shaka.net.NetworkingEngine.RequestType.MANIFEST) {
                for (var ui = 0; ui < request.uris.length; ui++) {
                  var u = request.uris[ui];
                  if (u.indexOf("/api/") < 0 && u.indexOf("__hdnea__=") < 0) {
                    request.uris[ui] = u + (u.indexOf("?") >= 0 ? "&" : "?") + activeHdnea;
                  }
                }
              }
            });
            netEngine.registerResponseFilter(function (type, response) {
              if (type !== shaka.net.NetworkingEngine.RequestType.MANIFEST || !response) return;
              try {
                if (response.uri) {
                  var m = response.uri.match(/__hdnea__=([^;&\r\n\s]+)/);
                  if (m && m[1]) activeHdnea = "__hdnea__=" + m[1];
                }
                var text = shaka.util.StringUtils.fromUTF8(response.data);
                var modified = false;

                // Rewrite Widevine UUID to W3C Common PSSH / ClearKey UUID so Shaka uses ClearKey (fixes 6001)
                if (text.indexOf("EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED") >= 0 || text.indexOf("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed") >= 0) {
                  text = text.replace(/<ContentProtection schemeIdUri="urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED"[\s\S]*?<\/ContentProtection>/gi, '<ContentProtection schemeIdUri="urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b"/>');
                  text = text.replace(/urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED/gi, "urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b");
                  modified = true;
                }

                // Rewrite relative BaseURL to the authenticated Jio CDN path
                var baseCdn = "";
                var aclSource = activeHdnea + " " + (response.uri || "");
                var aclMatch = aclSource.match(/acl=([^~*]+)/);
                if (aclMatch && aclMatch[1]) {
                  baseCdn = "https://jiotvpllive.cdn.jio.com" + aclMatch[1].replace(/\/+$/, "") + "/dash/";
                } else if (response.uri && response.uri.indexOf(".cdn.jio.com") >= 0) {
                  var cleanCdn = response.uri.split("?")[0];
                  baseCdn = cleanCdn.substring(0, cleanCdn.lastIndexOf("/") + 1) + "dash/";
                }
                if (baseCdn) {
                  if (text.indexOf("<BaseURL>") >= 0) {
                    text = text.replace(/<BaseURL>[^<]*<\/BaseURL>/g, "<BaseURL>" + baseCdn + "</BaseURL>");
                    modified = true;
                  } else {
                    text = text.replace(/(<MPD[^>]*>)/i, "$1\n  <BaseURL>" + baseCdn + "</BaseURL>");
                    modified = true;
                  }
                }

                // Inject __hdnea__ into segment templates
                if (activeHdnea && text.indexOf('initialization="') >= 0 && text.indexOf("__hdnea__=") < 0) {
                  var tokEsc = activeHdnea.replace(/&/g, "&amp;");
                  text = text.replace(/initialization="([^"?]+)(?:\?[^"]*)?"/g, function (_, p1) { return 'initialization="' + p1 + "?" + tokEsc + '"'; });
                  text = text.replace(/media="([^"?]+)(?:\?[^"]*)?"/g, function (_, p1) { return 'media="' + p1 + "?" + tokEsc + '"'; });
                  modified = true;
                }

                if (modified) {
                  response.data = shaka.util.StringUtils.toUTF8(text);
                }
              } catch (rfErr) {}
            });
          }
          shakaPlayer.addEventListener("error", function (ev) {
            var det = ev && ev.detail ? (ev.detail.code || ev.detail.message || "DRM/Network") : "DASH error";
            statusEl.textContent = "DASH playback error (" + det + ")";
          });
          if (Object.keys(mergedKeys).length > 0) {
            shakaPlayer.configure({ drm: { clearKeys: mergedKeys } });
          }
          shakaPlayer.load(url).then(function () {
            var pd = html5Video.play();
            if (pd && typeof pd.catch === "function") pd.catch(function () {});
          }).catch(function (err) {
            statusEl.textContent = "DASH load failed (" + (err && err.code ? err.code : (err && err.message ? err.message : "error")) + ")";
          });
        } catch (se) {
          statusEl.textContent = "Shaka init error: " + se.message;
        }
      });
    } else if (isM3u8 && typeof Hls !== "undefined" && Hls.isSupported()) {
      hlsInstance = new Hls({ enableWorker: true, lowLatencyMode: true });
      hlsInstance.loadSource(url);
      hlsInstance.attachMedia(html5Video);
      hlsInstance.on(Hls.Events.MANIFEST_PARSED, function () {
        var p = html5Video.play();
        if (p && typeof p.catch === "function") p.catch(function () {});
      });
      hlsInstance.on(Hls.Events.ERROR, function (event, data) {
        if (data && data.fatal) {
          statusEl.textContent = "Stream error (" + (data.details || "network/CORS") + ")";
        }
      });
    } else if (isTs && typeof mpegts !== "undefined" && mpegts.isSupported()) {
      metaEl.textContent = "Engine: HTML5/MPEG-TS (Auto-Reconnect) | " + url;
      mpegtsPlayer = mpegts.createPlayer(
        { type: "mpegts", isLive: true, url: url },
        { enableWorker: true, enableStashBuffer: false, stashInitialSize: 128, liveBufferLatencyChasing: true }
      );
      mpegtsPlayer.attachMediaElement(html5Video);
      mpegtsPlayer.load();
      var pts = mpegtsPlayer.play();
      if (pts && typeof pts.catch === "function") pts.catch(function () {});
      mpegtsPlayer.on(mpegts.Events.ERROR, function (errType, errDetail) {
        if (isLiveTsStream && !userStopped) {
          scheduleLiveTsReconnect(1000, false);
        } else {
          statusEl.textContent = "MPEG-TS stream error (" + (errDetail || errType || "network/CORS") + ")";
        }
      });
    } else {
      html5Video.src = url;
      html5Video.load();
      var p2 = html5Video.play();
      if (p2 && typeof p2.catch === "function") {
        p2.catch(function (err) {
          statusEl.textContent = "Playback error: " + (err && err.message ? err.message : "Unsupported format or CORS");
        });
      }
    }

    if (html5Timer) clearInterval(html5Timer);
    html5Timer = setInterval(function () {
      if (!html5Video) return;
      currentMs = (html5Video.currentTime || 0) * 1000;
      durationMs = isFinite(html5Video.duration) ? html5Video.duration * 1000 : 0;
      updateProgressUI();
    }, 500);
  }

  function init() {
    overlay = document.getElementById("playerOverlay");
    hud = document.getElementById("playerHud");
    html5Video = document.getElementById("html5Video");
    avplayObj = document.getElementById("avplayContainer");
    titleEl = document.getElementById("playerTitle");
    metaEl = document.getElementById("playerMeta");
    statusEl = document.getElementById("playerCenterStatus");
    progressEl = document.getElementById("playerProgressFill");
    timeEl = document.getElementById("playerTime");
    btnPlayPause = document.getElementById("btnPlayPause");

    html5Video.addEventListener("playing", function () {
      statusEl.textContent = "";
      isPaused = false;
      btnPlayPause.textContent = "Pause";
    });
    html5Video.addEventListener("waiting", function () {
      statusEl.textContent = "Buffering...";
    });
    html5Video.addEventListener("ended", function () {
      if (isLiveTsStream && !userStopped) {
        scheduleLiveTsReconnect(300, false);
      }
    });
    html5Video.addEventListener("error", function () {
      if (!hlsInstance && !mpegtsPlayer && !shakaPlayer) {
        statusEl.textContent = "Stream failed to load (check URL or codec)";
      }
    });

    document.getElementById("btnPlayPause").addEventListener("click", togglePlayPause);
    document.getElementById("btnRew").addEventListener("click", function () { seek(-10000); });
    document.getElementById("btnFwd").addEventListener("click", function () { seek(10000); });
    document.getElementById("btnStop").addEventListener("click", stop);
    document.getElementById("playerBackBtn").addEventListener("click", stop);
  }

  function open(title, url, onClose, options) {
    if (!overlay) init();
    onCloseCallback = onClose || null;
    options = options || {};
    currentStreamUrl = url || "";
    isLiveTsStream = isTsUrl(currentStreamUrl);
    userStopped = false;
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    titleEl.textContent = title || "Stream";
    currentMs = 0;
    durationMs = 0;
    isPaused = false;
    updateProgressUI();
    overlay.classList.remove("hidden");
    showHud();

    var pref = getEnginePref();
    if (options.hlsFallbackUrl && (pref === "avplay" || pref === "auto") && hasAvPlay()) {
      playWithAvPlay(options.hlsFallbackUrl);
      return;
    }
    var needsShaka = !!(options.licenseKeyUrl || options.clearKeys || /\.mpd(\?|$)/i.test(url || "") || (url || "").indexOf("/api/jioplus/live/") >= 0);
    if (!needsShaka && (pref === "avplay" || pref === "auto") && hasAvPlay()) {
      playWithAvPlay(url);
    } else {
      playWithHtml5(url, options);
    }

    if (window.TVRemote) {
      window.TVRemote.focusElement(btnPlayPause);
    }
  }

  function togglePlayPause() {
    showHud();
    if (activeEngine === "avplay" && hasAvPlay()) {
      try {
        if (isPaused) {
          webapis.avplay.play();
          isPaused = false;
          btnPlayPause.textContent = "Pause";
          statusEl.textContent = "";
        } else {
          webapis.avplay.pause();
          isPaused = true;
          btnPlayPause.textContent = "Play";
          statusEl.textContent = "Paused";
        }
      } catch (e) {}
    } else if (html5Video) {
      if (html5Video.paused) {
        html5Video.play();
        isPaused = false;
        btnPlayPause.textContent = "Pause";
        statusEl.textContent = "";
      } else {
        html5Video.pause();
        isPaused = true;
        btnPlayPause.textContent = "Play";
        statusEl.textContent = "Paused";
      }
    }
  }

  function seek(deltaMs) {
    showHud();
    if (activeEngine === "avplay" && hasAvPlay()) {
      try {
        if (deltaMs < 0) webapis.avplay.jumpBackward(Math.abs(deltaMs));
        else webapis.avplay.jumpForward(deltaMs);
      } catch (e) {}
    } else if (html5Video) {
      html5Video.currentTime = Math.max(0, html5Video.currentTime + deltaMs / 1000);
    }
  }

  function stop() {
    userStopped = true;
    currentStreamUrl = "";
    isLiveTsStream = false;
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (html5Timer) {
      clearInterval(html5Timer);
      html5Timer = null;
    }
    if (hudTimer) {
      clearTimeout(hudTimer);
      hudTimer = null;
    }
    destroyHls();
    if (hasAvPlay()) {
      try { webapis.avplay.stop(); } catch (e0) {}
      try { webapis.avplay.close(); } catch (e1) {}
    }
    if (html5Video) {
      html5Video.pause();
      html5Video.removeAttribute("src");
      html5Video.load();
    }
    if (overlay) {
      overlay.classList.remove("avplay-mode");
      overlay.classList.add("hidden");
    }
    document.documentElement.style.background = "#0b0b12";
    document.body.style.background = "#0b0b12";
    var appShell = document.getElementById("app");
    if (appShell) appShell.classList.remove("hidden");
    if (typeof onCloseCallback === "function") {
      var cb = onCloseCallback;
      onCloseCallback = null;
      cb();
    }
  }

  function isOpen() {
    return overlay && !overlay.classList.contains("hidden");
  }

  window.CSPlayer = {
    init: init,
    open: open,
    stop: stop,
    togglePlayPause: togglePlayPause,
    seek: seek,
    showHud: showHud,
    isOpen: isOpen
  };
})();
