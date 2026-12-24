(function () {
  var currentFocus = null;

  function registerTizenKeys() {
    try {
      if (typeof tizen !== "undefined" && tizen.tvinputdevice) {
        var keys = [
          "MediaPlayPause", "MediaPlay", "MediaPause", "MediaStop",
          "MediaRewind", "MediaFastForward", "ColorF0Red", "ColorF1Green",
          "ColorF2Yellow", "ColorF3Blue"
        ];
        for (var i = 0; i < keys.length; i++) {
          try {
            tizen.tvinputdevice.registerKey(keys[i]);
          } catch (e) {}
        }
      }
    } catch (e) {}
  }

  function getVisibleFocusables() {
    var scope = document;
    var playerOverlay = document.getElementById("playerOverlay");
    var modalOverlay = document.getElementById("modalOverlay");

    if (playerOverlay && !playerOverlay.classList.contains("hidden")) {
      scope = playerOverlay;
    } else if (modalOverlay && !modalOverlay.classList.contains("hidden")) {
      scope = modalOverlay;
    }

    var all = scope.querySelectorAll(".focusable");
    var visible = [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.offsetParent !== null && !el.disabled) {
        visible.push(el);
      }
    }
    return visible;
  }

  function focusElement(el) {
    if (!el) return;
    if (currentFocus && currentFocus !== el) {
      currentFocus.classList.remove("focused");
    }
    currentFocus = el;
    el.classList.add("focused");
    try {
      el.focus({ preventScroll: true });
    } catch (e) {
      try { el.focus(); } catch (e2) {}
    }
    try {
      el.scrollIntoView({ block: "nearest", inline: "nearest" });
    } catch (e3) {}
  }

  function moveFocus(direction) {
    var list = getVisibleFocusables();
    if (list.length === 0) return;

    if (!currentFocus || list.indexOf(currentFocus) === -1) {
      focusElement(list[0]);
      return;
    }

    var curRect = currentFocus.getBoundingClientRect();
    var curCx = curRect.left + curRect.width / 2;
    var curCy = curRect.top + curRect.height / 2;

    var bestEl = null;
    var bestScore = Infinity;

    for (var i = 0; i < list.length; i++) {
      var cand = list[i];
      if (cand === currentFocus) continue;
      var r = cand.getBoundingClientRect();
      var cx = r.left + r.width / 2;
      var cy = r.top + r.height / 2;
      var dx = cx - curCx;
      var dy = cy - curCy;

      var valid = false;
      var primary = 0;
      var secondary = 0;

      if (direction === "left" && dx < -10) {
        valid = true;
        primary = Math.abs(dx);
        secondary = Math.abs(dy) * 2.2;
      } else if (direction === "right" && dx > 10) {
        valid = true;
        primary = Math.abs(dx);
        secondary = Math.abs(dy) * 2.2;
      } else if (direction === "up" && dy < -10) {
        valid = true;
        primary = Math.abs(dy);
        secondary = Math.abs(dx) * 2.2;
      } else if (direction === "down" && dy > 10) {
        valid = true;
        primary = Math.abs(dy);
        secondary = Math.abs(dx) * 2.2;
      }

      if (valid) {
        var score = primary + secondary;
        if (score < bestScore) {
          bestScore = score;
          bestEl = cand;
        }
      }
    }

    if (bestEl) {
      focusElement(bestEl);
    }
  }

  function handleKeyDown(e) {
    var code = e.keyCode || e.which;

    // Player shortcuts
    if (window.CSPlayer && window.CSPlayer.isOpen()) {
      window.CSPlayer.showHud();
      if (code === 10252 || code === 415 || code === 19) { // MediaPlayPause / Play / Pause
        e.preventDefault();
        window.CSPlayer.togglePlayPause();
        return;
      }
      if (code === 413) { // MediaStop
        e.preventDefault();
        window.CSPlayer.stop();
        return;
      }
      if (code === 412) { // MediaRewind
        e.preventDefault();
        window.CSPlayer.seek(-10000);
        return;
      }
      if (code === 417) { // MediaFastForward
        e.preventDefault();
        window.CSPlayer.seek(10000);
        return;
      }
    }

    // Back / Return (Tizen 10009, Escape 27, Backspace 8 when not typing in input)
    var isInput = document.activeElement && document.activeElement.tagName === "INPUT";
    if (code === 10009 || code === 27 || (code === 8 && !isInput)) {
      e.preventDefault();
      if (window.CSPlayer && window.CSPlayer.isOpen()) {
        window.CSPlayer.stop();
        return;
      }
      var modal = document.getElementById("modalOverlay");
      if (modal && !modal.classList.contains("hidden")) {
        if (window.CSApp && window.CSApp.closeModal) window.CSApp.closeModal();
        return;
      }
      // Return to Home or exit if already on Home
      if (window.CSApp && window.CSApp.handleBack) {
        window.CSApp.handleBack();
      }
      return;
    }

    // Exit key on Samsung remote
    if (code === 10182) {
      try {
        if (typeof tizen !== "undefined" && tizen.application) {
          tizen.application.getCurrentApplication().exit();
        }
      } catch (err) {}
      return;
    }

    // D-pad arrows
    if (code === 37) { e.preventDefault(); moveFocus("left"); return; }
    if (code === 38) { e.preventDefault(); moveFocus("up"); return; }
    if (code === 39) { e.preventDefault(); moveFocus("right"); return; }
    if (code === 40) { e.preventDefault(); moveFocus("down"); return; }

    // Enter / OK
    if (code === 13 && currentFocus) {
      if (currentFocus.tagName !== "INPUT") {
        e.preventDefault();
        currentFocus.click();
      }
      return;
    }
  }

  function init() {
    registerTizenKeys();
    document.addEventListener("keydown", handleKeyDown);
  }

  window.TVRemote = {
    init: init,
    focusElement: focusElement,
    getVisibleFocusables: getVisibleFocusables
  };
})();
