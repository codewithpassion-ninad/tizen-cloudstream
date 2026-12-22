(function () {
  var html5Video = null;
  var avplayObj = null;
  var hlsInstance = null;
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
  }

  function playWithAvPlay(url) {
    activeEngine = "avplay";
    destroyHls();
    html5Video.classList.add("hidden");
    avplayObj.classList.remove("hidden");
    metaEl.textContent = "Engine: Samsung AVPlay | " + url;
    statusEl.textContent = "Buffering...";

    try {
      try { webapis.avplay.stop(); } catch (e0) {}
      try { webapis.avplay.close(); } catch (e1) {}

      webapis.avplay.open(url);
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

  function playWithHtml5(url) {
    activeEngine = "html5";
    destroyHls();
    avplayObj.classList.add("hidden");
    html5Video.classList.remove("hidden");
    metaEl.textContent = "Engine: HTML5/HLS | " + url;
    statusEl.textContent = "Loading stream...";

    var isM3u8 = url.toLowerCase().indexOf(".m3u8") >= 0 || url.indexOf("/api/live/") >= 0;

    if (isM3u8 && typeof Hls !== "undefined" && Hls.isSupported()) {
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
    html5Video.addEventListener("error", function () {
      if (!hlsInstance) {
        statusEl.textContent = "Stream failed to load (check URL or codec)";
      }
    });

    document.getElementById("btnPlayPause").addEventListener("click", togglePlayPause);
    document.getElementById("btnRew").addEventListener("click", function () { seek(-10000); });
    document.getElementById("btnFwd").addEventListener("click", function () { seek(10000); });
    document.getElementById("btnStop").addEventListener("click", stop);
    document.getElementById("playerBackBtn").addEventListener("click", stop);
  }

  function open(title, url, onClose) {
    if (!overlay) init();
    onCloseCallback = onClose || null;
    titleEl.textContent = title || "Stream";
    currentMs = 0;
    durationMs = 0;
    isPaused = false;
    updateProgressUI();
    overlay.classList.remove("hidden");
    showHud();

    var pref = getEnginePref();
    if ((pref === "avplay" || pref === "auto") && hasAvPlay()) {
      playWithAvPlay(url);
    } else {
      playWithHtml5(url);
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
    if (overlay) overlay.classList.add("hidden");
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
