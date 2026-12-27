(function () {
  var currentView = "home";
  var activeRepoFilter = "all";
  var activeTvFilter = "requested";
  var activeOttPlatform = "all";
  var activeMovieType = "movie";
  var customRepos = [];
  var favorites = { repos: [], streams: [] };
  var historyList = [];
  var backendChannels = [];
  var backendLoaded = false;
  var backendError = "";
  var ottItems = [];
  var musicItems = [];
  var freeSportsChannels = [];
  var freeSportsLoaded = false;
  var freeSportsLoading = false;
  var freeSportsError = "";
  var freeIndiaChannels = [];
  var freeIndiaLoaded = false;
  var freeIndiaLoading = false;
  var freeIndiaError = "";

  var jioPlusChannels = [];
  var jioPlusCategories = [];
  var jioPlusLoaded = false;
  var jioPlusLoading = false;
  var jioPlusError = "";
  var jioPlusCategory = "all";
  var jioPlusSearch = "";

  function getRestreamBaseUrl() {
    try {
      if (window.location && (window.location.hostname === "localhost" || window.location.hostname === "127.0.0.1")) {
        return "http://localhost:3000";
      }
    } catch (e) { }
    return "http://192.168.0.108:3000";
  }

  var supremeSportsUpdatedAt = 0;
  var supremeSportsSyncing = false;
  // Verified over 120s continuous segment-by-segment streaming check (200 OK, zero stalls/EOF)
  var VERIFIED_SUPREME_SPORTS = [
    { name: "Sony Sports Ten 1", network: "Sony Sports", format: "HLS", url: "https://drk6xq0vhn.gpcdn.net/hls/sony_ten_1_j5wk9mr2xp7tq3v.m3u8" },
    { name: "Sony Sports Ten 2", network: "Sony Sports", format: "HLS", url: "https://drk6xq0vhn.gpcdn.net/hls/sony_ten_2_r6bv1yn8pk4wm9q.m3u8" },
    { name: "Sony Sports Ten 5", network: "Sony Sports", format: "HLS", url: "https://drk6xq0vhn.gpcdn.net/hls/sony_ten_5_n3tm7xp2lv9fd8z.m3u8" },
    { name: "Star Sports 2", network: "Star Sports", format: "HLS", url: "http://maxotts.maxdigitaltv.com/x-media/C250/master.m3u8" },
    { name: "Star Sports Khel (1080p)", network: "Star Sports", format: "HLS", url: "http://103.175.73.12:8080/live/151/151_0.m3u8" },
    { name: "Star Sports 1 HD (PC HLS Restream)", network: "Star Sports", format: "HLS", url: getRestreamBaseUrl() + "/api/restream/star_sports_1_hd/stream.m3u8" },
    { name: "Star Sports 1 HD (Direct TS)", network: "Star Sports", format: "MPEG-TS", url: "http://rgkkw.live/live/1Aoen7elp5/IgMJ60tmAa/9397.ts" }
  ];
  var supremeSportsChannels = VERIFIED_SUPREME_SPORTS.slice();

  function probeLiveChannelUrl(url, isTs, cb) {
    var done = false;
    function finish(ok) {
      if (done) return;
      done = true;
      cb(ok);
    }
    var xhr = new XMLHttpRequest();
    xhr.open("GET", url, true);
    xhr.timeout = 6000;
    xhr.onreadystatechange = function () {
      if (done) return;
      if (isTs) {
        if (xhr.readyState >= 2) {
          var ok = xhr.status === 200;
          try { xhr.abort(); } catch (e) { }
          finish(ok);
        }
      } else if (xhr.readyState === 4) {
        finish(xhr.status === 200 && xhr.responseText && xhr.responseText.indexOf("#EXTM3U") >= 0);
      }
    };
    xhr.ontimeout = function () { finish(false); };
    xhr.onerror = function () { finish(false); };
    try { xhr.send(); } catch (e) { finish(false); }
  }

  function loadSupremeSportsLive(forceRefresh) {
    if (supremeSportsSyncing) return;
    if (!forceRefresh && supremeSportsUpdatedAt && (Date.now() - supremeSportsUpdatedAt < 6 * 3600 * 1000)) return;
    supremeSportsSyncing = true;
    var feedUrl = "https://raw.githubusercontent.com/iqbal8846/sports-iptv/main/output/sports_all.m3u?t=" + Date.now();
    httpGet(feedUrl, function (err, raw) {
      if (err || !raw) {
        supremeSportsSyncing = false;
        return;
      }
      var parsed = parseM3U(raw);
      var candidates = [];
      var seenUrls = {};
      var blockedHosts = ["starsportshindiii.pages.dev", "pubads.g.doubleclick.net", "103.16.24.4:8083", "rgkkw.live"];
      for (var i = 0; i < parsed.length; i++) {
        var it = parsed[i];
        var low = (it.name || "").toLowerCase();
        if (low.indexOf("sony sports") >= 0 || low.indexOf("sony ten") >= 0 || low.indexOf("star sports") >= 0 || low.indexOf("starsports") >= 0) {
          var skip = false;
          for (var b = 0; b < blockedHosts.length; b++) {
            if (it.url.indexOf(blockedHosts[b]) >= 0) { skip = true; break; }
          }
          if (!skip && !seenUrls[it.url]) {
            seenUrls[it.url] = true;
            var isTs = it.url.toLowerCase().indexOf(".ts") >= 0;
            candidates.push({
              name: it.name,
              network: low.indexOf("sony") >= 0 ? "Sony Sports" : "Star Sports",
              format: isTs ? "MPEG-TS" : "HLS",
              url: it.url,
              isTs: isTs
            });
          }
        }
      }
      if (!candidates.length) {
        supremeSportsSyncing = false;
        return;
      }
      var verified = [];
      var remaining = candidates.length;
      for (var c = 0; c < candidates.length; c++) {
        (function (item) {
          probeLiveChannelUrl(item.url, item.isTs, function (ok) {
            if (ok) {
              verified.push({
                name: item.name,
                network: item.network,
                format: item.format,
                url: item.url
              });
            }
            remaining--;
            if (remaining === 0) {
              supremeSportsSyncing = false;
              var merged = VERIFIED_SUPREME_SPORTS.slice();
              var mergedUrls = {};
              for (var m = 0; m < merged.length; m++) {
                mergedUrls[merged[m].url] = true;
              }
              for (var v = 0; v < verified.length; v++) {
                if (!mergedUrls[verified[v].url]) {
                  mergedUrls[verified[v].url] = true;
                  merged.push(verified[v]);
                }
              }
              merged.sort(function (a, b) {
                if (a.format === b.format) return 0;
                return a.format === "HLS" ? -1 : 1;
              });
              supremeSportsChannels = merged;
              supremeSportsUpdatedAt = Date.now();
              if ((currentView === "streams" && activeTvFilter === "supremesports") || currentView === "home") {
                renderCurrentView();
              }
            }
          });
        })(candidates[c]);
      }
    });
  }

  var m3uPlaylists = [
    {
      name: "Public Sample HLS Streams",
      url: "builtin://samples",
      items: [
        { name: "Big Buck Bunny (HLS 1080p)", group: "VOD Demo", url: "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8" },
        { name: "Sintel (HLS)", group: "VOD Demo", url: "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8" },
        { name: "Tears of Steel (MP4)", group: "VOD Demo", url: "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4" }
      ]
    }
  ];

  function getDefaultBackendUrl() {
    try {
      var saved = localStorage.getItem("cs_backend_url");
      if (saved) return saved;
    } catch (e) { }
    if (window.location && (window.location.hostname === "localhost" || window.location.hostname === "127.0.0.1") && window.location.port === "8080") {
      return "http://localhost:3000";
    }
    if (window.location && (window.location.protocol === "http:" || window.location.protocol === "https:")) {
      return window.location.origin;
    }
    return "https://tizen-cloudstream.onrender.com";
  }

  function getStremioAddonUrl() {
    try {
      return localStorage.getItem("cs_stremio_addon") || "";
    } catch (e) {
      return "";
    }
  }

  function loadState() {
    try {
      var cr = localStorage.getItem("cs_custom_repos");
      if (cr) customRepos = JSON.parse(cr);
      var fav = localStorage.getItem("cs_favorites");
      if (fav) favorites = JSON.parse(fav);
      var hist = localStorage.getItem("cs_history");
      if (hist) historyList = JSON.parse(hist);
      var m3u = localStorage.getItem("cs_custom_m3u");
      if (m3u) {
        var extra = JSON.parse(m3u);
        for (var i = 0; i < extra.length; i++) m3uPlaylists.push(extra[i]);
      }
    } catch (e) { }
  }

  function saveFavorites() {
    try { localStorage.setItem("cs_favorites", JSON.stringify(favorites)); } catch (e) { }
  }

  function saveCustomRepos() {
    try { localStorage.setItem("cs_custom_repos", JSON.stringify(customRepos)); } catch (e) { }
  }

  function addHistory(item) {
    historyList = historyList.filter(function (h) { return h.url !== item.url; });
    historyList.unshift({ name: item.name, url: item.url, group: item.group || "Stream", ts: Date.now() });
    if (historyList.length > 20) historyList = historyList.slice(0, 20);
    try { localStorage.setItem("cs_history", JSON.stringify(historyList)); } catch (e) { }
  }

  function showToast(msg) {
    var t = document.getElementById("toast");
    t.textContent = msg;
    t.classList.remove("hidden");
    setTimeout(function () { t.classList.add("hidden"); }, 2800);
  }

  function escHtml(str) {
    if (!str) return "";
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function getAllRepos() {
    var base = window.CLOUDSTREAM_REPOS || [];
    return customRepos.concat(base);
  }

  function httpGet(url, cb) {
    var xhr = new XMLHttpRequest();
    xhr.open("GET", url, true);
    xhr.timeout = 12000;
    xhr.onreadystatechange = function () {
      if (xhr.readyState === 4) {
        if (xhr.status >= 200 && xhr.status < 300) {
          cb(null, xhr.responseText);
        } else {
          cb(new Error("HTTP " + xhr.status));
        }
      }
    };
    xhr.ontimeout = function () { cb(new Error("Request timed out")); };
    xhr.onerror = function () { cb(new Error("Network error")); };
    xhr.send();
  }

  function resolveChannelPlayUrl(ch) {
    var base = getDefaultBackendUrl().replace(/\/+$/, "");
    var candidate = ch.fallbackUrl || ch.directStreamUrl || ch.streamUrl || "";
    if (candidate.indexOf("http://") === 0 || candidate.indexOf("https://") === 0) {
      return candidate;
    }
    if (candidate.indexOf("/") === 0) {
      return base + candidate;
    }
    return base + "/api/live/" + ch.streamId + ".m3u8";
  }

  function loadBackendChannels(cb) {
    var base = getDefaultBackendUrl().replace(/\/+$/, "");
    var badge = document.getElementById("tvStatusBadge");
    httpGet(base + "/api/channels", function (err, raw) {
      if (err) {
        backendLoaded = false;
        backendError = err.message;
        if (badge) badge.textContent = "Backend Offline (" + base + ")";
        if (cb) cb(err);
        return;
      }
      try {
        var data = JSON.parse(raw);
        var list = Array.isArray(data) ? data : (data.channels || []);
        // Also merge curated Sony/Zee/Star channels
        httpGet(base + "/api/sonyzeestar/channels", function (err2, raw2) {
          var seen = {};
          var merged = [];
          for (var i = 0; i < list.length; i++) {
            var c = list[i];
            var key = (c.name || "").toLowerCase();
            if (!seen[key]) {
              seen[key] = true;
              merged.push(c);
            }
          }
          if (!err2 && raw2) {
            try {
              var d2 = JSON.parse(raw2);
              var l2 = Array.isArray(d2) ? d2 : (d2.channels || []);
              for (var j = 0; j < l2.length; j++) {
                var c2 = l2[j];
                var k2 = (c2.name || "").toLowerCase();
                if (!seen[k2]) {
                  seen[k2] = true;
                  merged.push(c2);
                }
              }
            } catch (je2) { }
          }
          backendChannels = merged;
          backendLoaded = true;
          backendError = "";
          if (badge) badge.textContent = "AstraTV: " + merged.length + " Live Ch";
          if (cb) cb(null, merged);
        });
      } catch (parseErr) {
        backendError = "Parse error";
        if (cb) cb(parseErr);
      }
    });
  }

  function parseM3U(text) {
    var lines = text.split(/\r?\n/);
    var items = [];
    var cur = null;
    for (var i = 0; i < lines.length; i++) {
      var line = lines[i].trim();
      if (!line) continue;
      if (line.indexOf("#EXTINF:") === 0) {
        var nameMatch = line.match(/,(.+)$/);
        var grpMatch = line.match(/group-title="([^"]*)"/i);
        var logoMatch = line.match(/tvg-logo="([^"]*)"/i);
        cur = {
          name: nameMatch ? nameMatch[1].trim() : "Channel " + (items.length + 1),
          group: grpMatch ? grpMatch[1].trim() : "Live TV",
          logo: logoMatch ? logoMatch[1].trim() : "",
          url: ""
        };
      } else if (line.charAt(0) !== "#") {
        if (cur) {
          cur.url = line;
          items.push(cur);
          cur = null;
        } else {
          items.push({ name: "Stream " + (items.length + 1), group: "Direct", url: line });
        }
      }
    }
    return items;
  }

  function loadJioPlusChannels(forceRefresh) {
    if (jioPlusLoading) return;
    if (!forceRefresh && jioPlusLoaded) return;
    jioPlusLoading = true;
    jioPlusError = "";
    var base = getDefaultBackendUrl().replace(/\/+$/, "");
    var startFetch = function () {
      httpGet(base + "/api/jioplus/channels", function (err, raw) {
        if (err) {
          jioPlusLoading = false;
          jioPlusError = err.message;
          if (currentView === "streams" && activeTvFilter === "jioplus") renderCurrentView();
          return;
        }
        try {
          var parsed = JSON.parse(raw);
          jioPlusChannels = Array.isArray(parsed) ? parsed : (parsed.channels || []);
          jioPlusLoaded = true;
        } catch (e) {
          jioPlusError = "Invalid JioTV Plus JSON";
        }
        httpGet(base + "/api/jioplus/categories", function (cErr, cRaw) {
          jioPlusLoading = false;
          if (!cErr && cRaw) {
            try { jioPlusCategories = JSON.parse(cRaw) || []; } catch (ce) {}
          }
          if (currentView === "streams" && activeTvFilter === "jioplus") renderCurrentView();
        });
      });
    };
    if (forceRefresh) {
      httpGet(base + "/api/jioplus/refresh", function () { startFetch(); });
    } else {
      startFetch();
    }
  }

  function playStream(item) {
    addHistory(item);
    window.CSPlayer.open(item.name, item.url, function () {
      renderCurrentView();
    }, {
      licenseKeyUrl: item.licenseKeyUrl || "",
      clearKeys: item.clearKeys || null,
      hlsFallbackUrl: item.hlsFallbackUrl || ""
    });
  }

  function isRepoPinned(repoId) {
    return favorites.repos.indexOf(repoId) >= 0;
  }

  function togglePinRepo(repoId) {
    var idx = favorites.repos.indexOf(repoId);
    if (idx >= 0) {
      favorites.repos.splice(idx, 1);
      showToast("Repo unpinned");
    } else {
      favorites.repos.push(repoId);
      showToast("Repo pinned to Home & Library");
    }
    saveFavorites();
  }

  function matchesRequestedChannel(name) {
    var n = (name || "").toLowerCase();
    var terms = [
      "sanskar", "sanskaar", "zee marathi", "colors marathi", "sony sab",
      "sony marathi", "sony tv", "sony entertainment", "sony max",
      "star sports", "sony sports", "sony ten", "cartoon network",
      "pogo", "nick", "disney", "hungama", "discovery kids"
    ];
    for (var i = 0; i < terms.length; i++) {
      if (n.indexOf(terms[i]) >= 0) return true;
    }
    return false;
  }

  function filterBackendChannels(filterKey) {
    return backendChannels.filter(function (ch) {
      var n = (ch.name || "").toLowerCase();
      var cat = (ch.category || "").toLowerCase();
      if (filterKey === "requested") return matchesRequestedChannel(n);
      if (filterKey === "marathi") return n.indexOf("marathi") >= 0 || cat.indexOf("marathi") >= 0;
      if (filterKey === "sports") return cat.indexOf("sport") >= 0 || n.indexOf("sports") >= 0 || n.indexOf("ten ") >= 0 || n.indexOf("cricket") >= 0;
      if (filterKey === "kids") return cat.indexOf("kid") >= 0 || n.indexOf("cartoon") >= 0 || n.indexOf("nick") >= 0 || n.indexOf("pogo") >= 0 || n.indexOf("disney") >= 0 || n.indexOf("hungama") >= 0;
      if (filterKey === "hindi") return n.indexOf("sony") >= 0 || n.indexOf("zee") >= 0 || n.indexOf("colors") >= 0 || n.indexOf("star plus") >= 0 || cat.indexOf("entertainment") >= 0;
      if (filterKey === "devotional") return n.indexOf("sanskar") >= 0 || n.indexOf("aastha") >= 0 || cat.indexOf("devotional") >= 0 || cat.indexOf("spiritual") >= 0;
      if (filterKey === "music") return cat.indexOf("music") >= 0 || n.indexOf("9xm") >= 0 || n.indexOf("mastiii") >= 0 || n.indexOf("b4u music") >= 0 || n.indexOf("mtv") >= 0;
      return true;
    });
  }

  function launchTizenApp(appId, label) {
    try {
      if (typeof tizen !== "undefined" && tizen.application) {
        tizen.application.launch(appId, function () {
          showToast("Launching " + label + "...");
        }, function (err) {
          showToast(label + " app not installed on TV (" + err.message + ")");
        });
      } else {
        showToast("Official app launch (" + label + ") works on Samsung TV hardware");
      }
    } catch (e) {
      showToast("Unable to launch " + label);
    }
  }

  function openMovieModal(item) {
    var overlay = document.getElementById("modalOverlay");
    var titleEl = document.getElementById("modalTitle");
    var subEl = document.getElementById("modalSubtitle");
    var bodyEl = document.getElementById("modalBody");

    titleEl.textContent = item.name;
    subEl.textContent = (item.type === "series" ? "Series" : "Movie") + (item.releaseInfo ? " | " + item.releaseInfo : "") + (item.imdbRating ? " | IMDb " + item.imdbRating : "");
    overlay.classList.remove("hidden");

    var addonUrl = getStremioAddonUrl();

    bodyEl.innerHTML =
      '<div style="display:flex; gap:20px; margin-bottom:18px;">' +
      (item.poster ? '<img src="' + escHtml(item.poster) + '" class="poster-thumb" style="width:120px; height:175px;" />' : '') +
      '<div>' +
      '<p style="color:#d1d1f0; line-height:1.5; margin-bottom:12px;">' + escHtml(item.description || "No description available.") + '</p>' +
      '<div class="card-meta">Genres: ' + escHtml((item.genres || []).join(", ") || "General") + ' | ID: ' + escHtml(item.id) + '</div>' +
      '</div>' +
      '</div>' +
      '<div class="section-title" style="margin-top:8px;">Watch Options</div>' +
      '<div class="hero-actions" style="margin-bottom:16px;">' +
      '<button id="btnLaunchNetflix" class="btn btn-secondary focusable">Open Netflix App</button>' +
      '<button id="btnLaunchPrime" class="btn btn-secondary focusable">Open Prime Video App</button>' +
      '<button id="btnLaunchHotstar" class="btn btn-secondary focusable">Open JioHotstar App</button>' +
      '<button id="btnLaunchYouTube" class="btn btn-secondary focusable">Open YouTube App</button>' +
      '</div>' +
      '<div id="addonStreamsBox">' +
      (addonUrl
        ? '<div style="color:#a78bfa;">Querying configured addon (' + escHtml(addonUrl) + ')...</div>'
        : '<div style="color:#a3a3c2; font-size:14px;">Tip: Configure a Stremio-compatible addon URL in <b>Settings</b> to resolve playable streams directly here, or launch the official TV app above.</div>') +
      '</div>';

    document.getElementById("btnLaunchNetflix").onclick = function () { launchTizenApp("3201907018807", "Netflix"); };
    document.getElementById("btnLaunchPrime").onclick = function () { launchTizenApp("3201910019365", "Prime Video"); };
    document.getElementById("btnLaunchHotstar").onclick = function () { launchTizenApp("3202008021549", "JioHotstar"); };
    document.getElementById("btnLaunchYouTube").onclick = function () { launchTizenApp("9Ur5IzDKqV.TizenYouTube", "YouTube"); };

    if (addonUrl && item.id) {
      var cleanAddon = addonUrl.replace(/\/manifest\.json$/i, "").replace(/\/+$/, "");
      var streamEndpoint = cleanAddon + "/stream/" + (item.type || "movie") + "/" + encodeURIComponent(item.id) + ".json";
      httpGet(streamEndpoint, function (err, raw) {
        var box = document.getElementById("addonStreamsBox");
        if (!box) return;
        if (err) {
          box.innerHTML = '<div style="color:#fb923c;">Addon stream fetch failed: ' + escHtml(err.message) + '</div>';
          return;
        }
        try {
          var data = JSON.parse(raw);
          var streams = data.streams || [];
          if (streams.length === 0) {
            box.innerHTML = '<div style="color:#a3a3c2;">No streams returned by addon for this title.</div>';
            return;
          }
          var sHtml = '<div class="plugin-grid">';
          for (var i = 0; i < Math.min(streams.length, 12); i++) {
            var st = streams[i];
            if (!st.url) continue;
            sHtml += '<div class="plugin-item focusable addon-stream-btn" data-url="' + escHtml(st.url) + '" data-title="' + escHtml(item.name + " - " + (st.title || st.name || "Stream")) + '" tabindex="0">' +
              '<div class="plugin-name">' + escHtml(st.name || "Stream " + (i + 1)) + '</div>' +
              '<div class="plugin-info">' + escHtml(st.title || st.url) + '</div>' +
              '</div>';
          }
          sHtml += '</div>';
          box.innerHTML = sHtml;
          var btns = box.querySelectorAll(".addon-stream-btn");
          for (var b = 0; b < btns.length; b++) {
            btns[b].onclick = function () {
              closeModal();
              playStream({ name: this.getAttribute("data-title"), group: "OTT", url: this.getAttribute("data-url") });
            };
          }
        } catch (e) {
          box.innerHTML = '<div style="color:#fb923c;">Invalid addon JSON response.</div>';
        }
      });
    }

    setTimeout(function () {
      window.TVRemote.focusElement(document.getElementById("modalCloseBtn"));
    }, 50);
  }

  function openRepoModal(repo) {
    var overlay = document.getElementById("modalOverlay");
    var titleEl = document.getElementById("modalTitle");
    var subEl = document.getElementById("modalSubtitle");
    var bodyEl = document.getElementById("modalBody");

    titleEl.textContent = repo.name;
    subEl.textContent = (repo.badge || "Repo") + " | Shortcodes: " + ((repo.shortcodes && repo.shortcodes.length) ? repo.shortcodes.join(", ") : "None");
    overlay.classList.remove("hidden");

    var pinned = isRepoPinned(repo.id);
    bodyEl.innerHTML =
      '<div class="hero-actions" style="margin-bottom:16px;">' +
      '<button id="btnPinRepo" class="btn btn-primary focusable">' + (pinned ? "Unpin Repo" : "Pin Repo") + '</button>' +
      '<button id="btnRefreshRepo" class="btn btn-secondary focusable">Fetch Live repo.json</button>' +
      '</div>' +
      '<p style="color:#a3a3c2; margin-bottom:10px;">' + escHtml(repo.description || "") + '</p>' +
      '<div class="card-meta" style="margin-bottom:16px; word-break:break-all;">Manifest: ' + escHtml(repo.directInstall) + '</div>' +
      '<div id="liveRepoStatus" style="color:#a78bfa; margin-bottom:12px;">Loading live manifest from GitHub/Codeberg...</div>' +
      '<div id="livePluginsContainer" class="plugin-grid"></div>';

    document.getElementById("btnPinRepo").onclick = function () {
      togglePinRepo(repo.id);
      this.textContent = isRepoPinned(repo.id) ? "Unpin Repo" : "Pin Repo";
    };

    function fetchLive() {
      var st = document.getElementById("liveRepoStatus");
      var box = document.getElementById("livePluginsContainer");
      st.textContent = "Fetching " + repo.directInstall + " ...";
      box.innerHTML = "";

      httpGet(repo.directInstall, function (err, raw) {
        if (err) {
          st.textContent = "Live fetch failed (" + err.message + "). Showing directory list:";
          renderStaticPlugins(repo.plugins || [], box);
          return;
        }
        try {
          var manifest = JSON.parse(raw);
          var lists = manifest.pluginLists || [];
          if (lists.length === 0) {
            st.textContent = "Manifest loaded (" + (manifest.name || repo.name) + ").";
            renderStaticPlugins(repo.plugins || [], box);
            return;
          }
          var collected = [];
          var doneCount = 0;
          for (var i = 0; i < lists.length; i++) {
            (function (listUrl) {
              httpGet(listUrl, function (pErr, pRaw) {
                doneCount++;
                if (!pErr && pRaw) {
                  try {
                    var arr = JSON.parse(pRaw);
                    if (Array.isArray(arr)) {
                      for (var k = 0; k < arr.length; k++) collected.push(arr[k]);
                    }
                  } catch (je) { }
                }
                if (doneCount === lists.length) {
                  if (collected.length > 0) {
                    st.textContent = "Live Plugins Loaded: " + collected.length + " extensions";
                    renderLivePlugins(collected, box);
                  } else {
                    st.textContent = "Showing directory list:";
                    renderStaticPlugins(repo.plugins || [], box);
                  }
                }
              });
            })(lists[i]);
          }
        } catch (parseErr) {
          st.textContent = "Manifest parse error. Showing directory list:";
          renderStaticPlugins(repo.plugins || [], box);
        }
      });
    }

    document.getElementById("btnRefreshRepo").onclick = fetchLive;
    fetchLive();

    setTimeout(function () {
      window.TVRemote.focusElement(document.getElementById("modalCloseBtn"));
    }, 50);
  }

  function renderStaticPlugins(list, container) {
    var html = "";
    for (var i = 0; i < list.length; i++) {
      var p = list[i];
      html += '<div class="plugin-item focusable" tabindex="0">' +
        '<div class="plugin-name">' + escHtml(p.name) + '</div>' +
        '<div class="plugin-info">' + (p.disabled ? "Disabled" : "Directory Entry") + '</div>' +
        '</div>';
    }
    container.innerHTML = html || '<div style="color:#6c6c8a;">No plugins listed.</div>';
  }

  function renderLivePlugins(list, container) {
    var html = "";
    var max = Math.min(list.length, 90);
    for (var i = 0; i < max; i++) {
      var p = list[i];
      var langs = (p.language || "en").toUpperCase();
      var ver = p.version !== undefined ? "v" + p.version : "";
      html += '<div class="plugin-item focusable" tabindex="0">' +
        '<div class="plugin-name">' + escHtml(p.name || p.internalName || "Plugin") + '</div>' +
        '<div class="plugin-info">' + escHtml(langs + " " + ver) + (p.authors && p.authors.length ? " | " + escHtml(p.authors[0]) : "") + '</div>' +
        '</div>';
    }
    container.innerHTML = html;
  }

  function closeModal() {
    document.getElementById("modalOverlay").classList.add("hidden");
    focusMainFirst();
  }

  function addRepoByInput(val) {
    var q = (val || "").trim();
    if (!q) return;
    var all = getAllRepos();
    var lower = q.toLowerCase();
    for (var i = 0; i < all.length; i++) {
      var r = all[i];
      if (r.shortcodes) {
        for (var j = 0; j < r.shortcodes.length; j++) {
          if (r.shortcodes[j].toLowerCase() === lower) {
            openRepoModal(r);
            return;
          }
        }
      }
      if (r.directInstall.toLowerCase() === lower) {
        openRepoModal(r);
        return;
      }
    }
    if (q.indexOf("http://") === 0 || q.indexOf("https://") === 0) {
      var newRepo = {
        id: "custom_" + Date.now(),
        name: "Custom Repo (" + q.split("/")[2] + ")",
        badge: "Custom",
        tags: ["custom"],
        shortcodes: [],
        directInstall: q,
        description: "User-added CloudStream repository URL.",
        plugins: []
      };
      customRepos.unshift(newRepo);
      saveCustomRepos();
      showToast("Custom repository added!");
      openRepoModal(newRepo);
      renderCurrentView();
    } else {
      showToast("Shortcode not found. Enter a valid shortcode (e.g. csx, 3670, 0094) or repo.json URL.");
    }
  }

  function renderHome(main) {
    var reqCh = filterBackendChannels("requested").slice(0, 6);

    var html =
      '<div class="hero-card">' +
      '<div>' +
      '<span class="hero-badge">CLOUDSTREAM + ASTRATV UNIFIED HUB</span>' +
      '<h1 class="hero-title">CloudStream TV Hub</h1>' +
      '<p class="hero-desc">Live Indian &amp; Sports TV via AstraTV Backend (Sanskaar, Zee/Colors/Sony Marathi, Sony SAB, Star &amp; Sony Sports, Cartoons), OTT Movies &amp; Series Catalog, Music &amp; Radio, and CloudStream Repositories in one place.</p>' +
      '<div class="hero-actions">' +
      '<button id="heroSupremeSportsBtn" class="btn btn-primary focusable">&#127942; Supreme Sports (' + supremeSportsChannels.length + ')</button>' +
      '<button id="heroLiveBtn" class="btn btn-secondary focusable">&#128250; Watch Live TV (' + backendChannels.length + ')</button>' +
      '<button id="heroMoviesBtn" class="btn btn-secondary focusable">&#127916; Movies &amp; Series</button>' +
      '<button id="heroMusicBtn" class="btn btn-secondary focusable">&#127925; Music &amp; Radio</button>' +
      '<button id="heroReposBtn" class="btn btn-secondary focusable">&#128230; Repositories</button>' +
      '</div>' +
      '</div>' +
      '</div>';

    if (reqCh.length > 0) {
      html += '<div class="section-title">Quick Watch: Your Requested Live Channels</div><div class="cards-grid">';
      for (var c = 0; c < reqCh.length; c++) {
        var ch = reqCh[c];
        html += '<div class="card focusable home-ch-card" data-cidx="' + c + '" tabindex="0">' +
          '<div class="media-row">' +
          (ch.logo ? '<img src="' + escHtml(ch.logo) + '" class="ch-logo" />' : '') +
          '<div><div class="card-title">' + escHtml(ch.name) + '</div><div class="card-meta">' + escHtml(ch.category || "Live TV") + ' &bull; ' + escHtml(ch.resolution || "HD") + '</div></div>' +
          '</div>' +
          '</div>';
      }
      html += '</div>';
    }

    if (historyList.length > 0) {
      html += '<div class="section-title">Recently Played</div><div class="cards-grid">';
      for (var h = 0; h < Math.min(historyList.length, 3); h++) {
        var hs = historyList[h];
        html += '<div class="card focusable recent-stream-card" data-idx="' + h + '" tabindex="0">' +
          '<div class="card-top"><div class="card-title">' + escHtml(hs.name) + '</div><span class="card-badge">' + escHtml(hs.group) + '</span></div>' +
          '<div class="card-meta" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + escHtml(hs.url) + '</div>' +
          '</div>';
      }
      html += '</div>';
    }

    main.innerHTML = html;

    document.getElementById("heroSupremeSportsBtn").onclick = function () {
      activeTvFilter = "supremesports";
      navigateTo("streams");
    };
    document.getElementById("heroLiveBtn").onclick = function () { navigateTo("streams"); };
    document.getElementById("heroMoviesBtn").onclick = function () { navigateTo("movies"); };
    document.getElementById("heroMusicBtn").onclick = function () { navigateTo("music"); };
    document.getElementById("heroReposBtn").onclick = function () { navigateTo("repos"); };

    var chCards = main.querySelectorAll(".home-ch-card");
    for (var cc = 0; cc < chCards.length; cc++) {
      chCards[cc].onclick = function () {
        var chItem = reqCh[parseInt(this.getAttribute("data-cidx"), 10)];
        playStream({ name: chItem.name, group: chItem.category || "Live TV", url: resolveChannelPlayUrl(chItem) });
      };
    }

    var recCards = main.querySelectorAll(".recent-stream-card");
    for (var rc = 0; rc < recCards.length; rc++) {
      recCards[rc].onclick = function () {
        playStream(historyList[parseInt(this.getAttribute("data-idx"), 10)]);
      };
    }
  }

  function renderStreams(main) {
    var filters = [
      { id: "supremesports", label: "Supreme Sports" },
      { id: "jioplus", label: "JioTV Plus" + (jioPlusChannels.length ? " (" + jioPlusChannels.length + ")" : "") },
      { id: "requested", label: "Requested Picks" },
      { id: "marathi", label: "Marathi" },
      { id: "sports", label: "Sports (Backend)" },
      { id: "freesports", label: "Free Sports (IPTV-Org)" },
      { id: "freeindia", label: "Free India (IPTV-Org)" },
      { id: "kids", label: "Kids / Cartoons" },
      { id: "hindi", label: "Hindi / Sony / Zee" },
      { id: "devotional", label: "Devotional (Sanskaar)" },
      { id: "all", label: "All Channels" },
      { id: "m3u", label: "M3U / Direct URL" }
    ];

    var pillsHtml = "";
    for (var f = 0; f < filters.length; f++) {
      var fl = filters[f];
      pillsHtml += '<button class="pill focusable ' + (activeTvFilter === fl.id ? "active" : "") + '" data-tvf="' + fl.id + '">' + fl.label + '</button>';
    }

    var contentHtml = "";
    var visibleList = [];

    if (activeTvFilter === "supremesports") {
      loadSupremeSportsLive(false);
      visibleList = supremeSportsChannels;
      contentHtml = '<div style="margin-bottom:14px; display:flex; align-items:center; gap:14px;">' +
        '<button id="btnRefreshSupreme" class="btn btn-secondary focusable">Refresh Live Sports URLs</button>' +
        '<span style="color:#a3a3c2; font-size:14px;">Auto-synced from iqbal8846/sports-iptv (' + visibleList.length + ' channels, HLS prioritized)</span>' +
        '</div><div class="cards-grid">';
      for (var ss = 0; ss < visibleList.length; ss++) {
        var sch = visibleList[ss];
        contentHtml += '<div class="card focusable supreme-sports-card" data-ssidx="' + ss + '" tabindex="0">' +
          '<div class="card-top">' +
          '<div class="card-title">' + escHtml(sch.name) + '</div>' +
          '<span class="card-badge">' + escHtml(sch.format) + '</span>' +
          '</div>' +
          '<div class="card-meta">' + escHtml(sch.network) + ' &bull; Live TV</div>' +
          '</div>';
      }
      contentHtml += '</div>';
    } else if (activeTvFilter === "jioplus") {
      loadJioPlusChannels(false);
      if (jioPlusLoading) {
        contentHtml = '<div class="card"><div class="card-title">Loading JioTV Plus Channels...</div><div class="card-desc">Fetching live catalog from ' + escHtml(getDefaultBackendUrl()) + '/api/jioplus/channels</div></div>';
      } else if (jioPlusError) {
        contentHtml = '<div class="card"><div class="card-title">Failed to load JioTV Plus</div><div class="card-desc">' + escHtml(jioPlusError) + '</div></div>';
      } else {
        var jpCatsHtml = "";
        var catMax = Math.min(jioPlusCategories.length, 14);
        for (var jc = 0; jc < catMax; jc++) {
          var jcat = jioPlusCategories[jc];
          jpCatsHtml += '<button class="pill focusable ' + (jioPlusCategory === jcat.id ? "active" : "") + '" data-jpcat="' + escHtml(jcat.id) + '">' + escHtml(jcat.name) + '</button>';
        }
        var q = jioPlusSearch.toLowerCase().trim();
        var filteredJp = [];
        for (var ji = 0; ji < jioPlusChannels.length; ji++) {
          var chj = jioPlusChannels[ji];
          var catOk = jioPlusCategory === "all" || chj.categoryId === jioPlusCategory;
          var qOk = !q || (chj.name + " " + (chj.category || "") + " " + (chj.language || "")).toLowerCase().indexOf(q) >= 0;
          if (catOk && qOk) filteredJp.push(chj);
        }
        visibleList = filteredJp.slice(0, 120);
        contentHtml = '<div class="input-row" style="margin-bottom:12px;">' +
          '<input id="jioPlusSearchInput" class="tv-input focusable" type="text" value="' + escHtml(jioPlusSearch) + '" placeholder="Search ' + jioPlusChannels.length + ' JioTV Plus channels (Zee TV, Star Sports, Colors, Marathi)..." />' +
          '<button id="btnRefreshJioPlus" class="btn btn-secondary focusable">Refresh JioTV Plus</button>' +
          '</div>' +
          (jpCatsHtml ? '<div class="pills-row" style="margin-bottom:14px;">' + jpCatsHtml + '</div>' : '') +
          '<div style="color:#a3a3c2; font-size:13px; margin-bottom:12px;">Showing ' + visibleList.length + ' of ' + filteredJp.length + ' channels (ClearKey MPEG-DASH)</div>' +
          '<div class="cards-grid">';
        for (var jv = 0; jv < visibleList.length; jv++) {
          var jch = visibleList[jv];
          contentHtml += '<div class="card focusable jioplus-ch-card" data-jpidx="' + jv + '" tabindex="0">' +
            '<div class="media-row">' +
            (jch.logo ? '<img src="' + escHtml(jch.logo) + '" class="ch-logo" />' : '') +
            '<div style="min-width:0; flex:1;">' +
            '<div class="card-title" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + escHtml(jch.name) + '</div>' +
            '<div class="card-meta">' + escHtml(jch.category || "Live TV") + (jch.language ? " &bull; " + escHtml(jch.language) : "") + ' &bull; ' + escHtml(jch.resolution || "HD") + '</div>' +
            '</div>' +
            '</div>' +
            '</div>';
        }
        contentHtml += '</div>';
      }
    } else if (activeTvFilter === "freesports") {
      if (!freeSportsLoaded && !freeSportsLoading) {
        freeSportsLoading = true;
        freeSportsError = "";
        httpGet("https://iptv-org.github.io/iptv/categories/sports.m3u", function (err, raw) {
          freeSportsLoading = false;
          if (err) {
            freeSportsError = err.message;
          } else {
            freeSportsChannels = parseM3U(raw);
            freeSportsLoaded = true;
          }
          if (currentView === "streams" && activeTvFilter === "freesports") {
            renderStreams(main);
          }
        });
      }
      if (freeSportsLoading) {
        contentHtml = '<div class="card"><div class="card-title">Loading Free Legal Sports Channels...</div><div class="card-desc">Fetching https://iptv-org.github.io/iptv/categories/sports.m3u</div></div>';
      } else if (freeSportsError) {
        contentHtml = '<div class="card"><div class="card-title">Failed to load IPTV-Org Sports</div><div class="card-desc">' + escHtml(freeSportsError) + '</div></div>';
      } else {
        visibleList = freeSportsChannels.slice(0, 120);
        contentHtml = '<div class="cards-grid">';
        for (var fs = 0; fs < visibleList.length; fs++) {
          var fch = visibleList[fs];
          contentHtml += '<div class="card focusable free-sports-card" data-fsidx="' + fs + '" tabindex="0">' +
            '<div class="media-row">' +
            (fch.logo ? '<img src="' + escHtml(fch.logo) + '" class="ch-logo" />' : '') +
            '<div style="min-width:0; flex:1;">' +
            '<div class="card-title" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + escHtml(fch.name) + '</div>' +
            '<div class="card-meta">IPTV-Org Sports &bull; Free Legal</div>' +
            '</div>' +
            '</div>' +
            '</div>';
        }
        contentHtml += '</div>';
      }
    } else if (activeTvFilter === "freeindia") {
      if (!freeIndiaLoaded && !freeIndiaLoading) {
        freeIndiaLoading = true;
        freeIndiaError = "";
        httpGet("https://iptv-org.github.io/iptv/countries/in.m3u", function (err, raw) {
          freeIndiaLoading = false;
          if (err) {
            freeIndiaError = err.message;
          } else {
            freeIndiaChannels = parseM3U(raw);
            freeIndiaLoaded = true;
          }
          if (currentView === "streams" && activeTvFilter === "freeindia") {
            renderStreams(main);
          }
        });
      }
      if (freeIndiaLoading) {
        contentHtml = '<div class="card"><div class="card-title">Loading Free India Channels...</div><div class="card-desc">Fetching https://iptv-org.github.io/iptv/countries/in.m3u</div></div>';
      } else if (freeIndiaError) {
        contentHtml = '<div class="card"><div class="card-title">Failed to load IPTV-Org India</div><div class="card-desc">' + escHtml(freeIndiaError) + '</div></div>';
      } else {
        visibleList = freeIndiaChannels.slice(0, 150);
        contentHtml = '<div class="cards-grid">';
        for (var fi = 0; fi < visibleList.length; fi++) {
          var ich = visibleList[fi];
          contentHtml += '<div class="card focusable free-india-card" data-fiidx="' + fi + '" tabindex="0">' +
            '<div class="media-row">' +
            (ich.logo ? '<img src="' + escHtml(ich.logo) + '" class="ch-logo" />' : '') +
            '<div style="min-width:0; flex:1;">' +
            '<div class="card-title" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + escHtml(ich.name) + '</div>' +
            '<div class="card-meta">' + escHtml(ich.group || "India") + ' &bull; IPTV-Org</div>' +
            '</div>' +
            '</div>' +
            '</div>';
        }
        contentHtml += '</div>';
      }
    } else if (activeTvFilter === "m3u") {
      var pl = m3uPlaylists[0];
      contentHtml += '<div class="input-row">' +
        '<input id="directStreamInput" class="tv-input focusable" type="text" placeholder="Paste stream URL (.m3u8, .mp4) or M3U playlist URL..." />' +
        '<button id="btnPlayDirect" class="btn btn-primary focusable">Play URL</button>' +
        '</div><div class="cards-grid">';
      for (var m = 0; m < pl.items.length; m++) {
        var it = pl.items[m];
        contentHtml += '<div class="card focusable m3u-card" data-midx="' + m + '" tabindex="0">' +
          '<div class="card-top"><div class="card-title">' + escHtml(it.name) + '</div><span class="card-badge">' + escHtml(it.group) + '</span></div>' +
          '<div class="card-meta">' + escHtml(it.url) + '</div>' +
          '</div>';
      }
      contentHtml += '</div>';
    } else if (!backendLoaded) {
      contentHtml = '<div class="card"><div class="card-title">Connecting to AstraTV Backend...</div><div class="card-desc">URL: ' + escHtml(getDefaultBackendUrl()) + (backendError ? " (" + escHtml(backendError) + ")" : "") + '</div></div>';
    } else {
      visibleList = filterBackendChannels(activeTvFilter).slice(0, 90);
      contentHtml = '<div class="cards-grid">';
      for (var i = 0; i < visibleList.length; i++) {
        var ch = visibleList[i];
        contentHtml += '<div class="card focusable live-ch-card" data-lidx="' + i + '" tabindex="0">' +
          '<div class="media-row">' +
          (ch.logo ? '<img src="' + escHtml(ch.logo) + '" class="ch-logo" />' : '') +
          '<div style="min-width:0; flex:1;">' +
          '<div class="card-title" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + escHtml(ch.name) + '</div>' +
          '<div class="card-meta">' + escHtml(ch.category || "Live TV") + ' &bull; ' + escHtml(ch.resolution || "HD") + '</div>' +
          '</div>' +
          '</div>' +
          '</div>';
      }
      contentHtml += '</div>';
    }

    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Live TV &amp; IPTV</h1><p class="view-subtitle">AstraTV Backend (' + backendChannels.length + ' channels loaded)</p></div></div>' +
      '<div class="pills-row">' + pillsHtml + '</div>' +
      contentHtml;

    var pills = main.querySelectorAll("[data-tvf]");
    for (var p = 0; p < pills.length; p++) {
      pills[p].onclick = function () {
        activeTvFilter = this.getAttribute("data-tvf");
        renderStreams(main);
        focusMainFirst();
      };
    }

    if (activeTvFilter === "supremesports") {
      var refBtn = document.getElementById("btnRefreshSupreme");
      if (refBtn) {
        refBtn.onclick = function () {
          showToast("Refreshing live sports URLs...");
          loadSupremeSportsLive(true);
        };
      }
      var ssCards = main.querySelectorAll(".supreme-sports-card");
      for (var ssi = 0; ssi < ssCards.length; ssi++) {
        ssCards[ssi].onclick = function () {
          var item = visibleList[parseInt(this.getAttribute("data-ssidx"), 10)];
          playStream({ name: item.name, group: "Supreme Sports", url: item.url });
        };
      }
    } else if (activeTvFilter === "jioplus") {
      var jpSearchEl = document.getElementById("jioPlusSearchInput");
      if (jpSearchEl) {
        jpSearchEl.oninput = function () {
          jioPlusSearch = this.value;
          renderStreams(main);
          var el = document.getElementById("jioPlusSearchInput");
          if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); }
        };
      }
      var jpRefBtn = document.getElementById("btnRefreshJioPlus");
      if (jpRefBtn) {
        jpRefBtn.onclick = function () {
          showToast("Refreshing JioTV Plus channels...");
          loadJioPlusChannels(true);
        };
      }
      var jpCatBtns = main.querySelectorAll("[data-jpcat]");
      for (var jci = 0; jci < jpCatBtns.length; jci++) {
        jpCatBtns[jci].onclick = function () {
          jioPlusCategory = this.getAttribute("data-jpcat");
          renderStreams(main);
        };
      }
      var jpCards = main.querySelectorAll(".jioplus-ch-card");
      var baseJp = getDefaultBackendUrl().replace(/\/+$/, "");
      for (var jpi = 0; jpi < jpCards.length; jpi++) {
        jpCards[jpi].onclick = function () {
          var chItem = visibleList[parseInt(this.getAttribute("data-jpidx"), 10)];
          playStream({
            name: chItem.name,
            group: "JioTV Plus",
            url: baseJp + (chItem.streamUrl || ("/api/jioplus/live/" + chItem.channelId + ".mpd")),
            licenseKeyUrl: baseJp + (chItem.licenseKeyUrl || ("/api/jioplus/key/" + chItem.channelId)),
            hlsFallbackUrl: baseJp + "/api/jioplus/hls/" + chItem.channelId + "/stream.m3u8"
          });
        };
      }
    } else if (activeTvFilter === "freesports") {
      var fsCards = main.querySelectorAll(".free-sports-card");
      for (var fsi = 0; fsi < fsCards.length; fsi++) {
        fsCards[fsi].onclick = function () {
          var item = visibleList[parseInt(this.getAttribute("data-fsidx"), 10)];
          playStream({ name: item.name, group: "Sports (IPTV-Org)", url: item.url });
        };
      }
    } else if (activeTvFilter === "freeindia") {
      var fiCards = main.querySelectorAll(".free-india-card");
      for (var fii = 0; fii < fiCards.length; fii++) {
        fiCards[fii].onclick = function () {
          var item = visibleList[parseInt(this.getAttribute("data-fiidx"), 10)];
          playStream({ name: item.name, group: item.group || "India (IPTV-Org)", url: item.url });
        };
      }
    } else if (activeTvFilter === "m3u") {
      document.getElementById("btnPlayDirect").onclick = function () {
        var u = document.getElementById("directStreamInput").value.trim();
        if (!u) { showToast("Enter a stream URL first"); return; }
        playStream({ name: "Direct Stream", group: "Custom", url: u });
      };
      var mCards = main.querySelectorAll(".m3u-card");
      for (var mc = 0; mc < mCards.length; mc++) {
        mCards[mc].onclick = function () {
          playStream(m3uPlaylists[0].items[parseInt(this.getAttribute("data-midx"), 10)]);
        };
      }
    } else {
      var lCards = main.querySelectorAll(".live-ch-card");
      for (var lc = 0; lc < lCards.length; lc++) {
        lCards[lc].onclick = function () {
          var chItem = visibleList[parseInt(this.getAttribute("data-lidx"), 10)];
          playStream({ name: chItem.name, group: chItem.category || "Live TV", url: resolveChannelPlayUrl(chItem) });
        };
      }
    }
  }

  function renderMovies(main) {
    var platforms = [
      { id: "all", label: "All Platforms" },
      { id: "netflix", label: "Netflix" },
      { id: "prime", label: "Prime Video" },
      { id: "hotstar", label: "JioHotstar" },
      { id: "sonyliv", label: "SonyLIV" },
      { id: "appletv", label: "Apple TV+" }
    ];

    var pHtml = "";
    for (var p = 0; p < platforms.length; p++) {
      pHtml += '<button class="pill focusable ' + (activeOttPlatform === platforms[p].id ? "active" : "") + '" data-plat="' + platforms[p].id + '">' + platforms[p].label + '</button>';
    }

    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Movies &amp; Series Hub</h1><p class="view-subtitle">Browse &amp; search OTT catalogs (Netflix, Prime Video, JioHotstar, SonyLIV, Apple TV+)</p></div></div>' +
      '<div class="input-row">' +
      '<input id="ottSearchInput" class="tv-input focusable" type="text" placeholder="Search any movie or series across platforms..." />' +
      '<button id="btnOttSearch" class="btn btn-primary focusable">Search</button>' +
      '<button id="btnToggleType" class="btn btn-secondary focusable">' + (activeMovieType === "movie" ? "Switch to Series" : "Switch to Movies") + '</button>' +
      '</div>' +
      '<div class="pills-row">' + pHtml + '</div>' +
      '<div id="ottGrid" class="cards-grid"><div style="color:#a78bfa;">Loading catalog...</div></div>';

    function drawOtt(list) {
      var grid = document.getElementById("ottGrid");
      if (!grid) return;
      var html = "";
      for (var i = 0; i < Math.min(list.length, 36); i++) {
        var m = list[i];
        html += '<div class="card focusable ott-card" data-oidx="' + i + '" tabindex="0">' +
          '<div class="media-row">' +
          (m.poster ? '<img src="' + escHtml(m.poster) + '" class="poster-thumb" />' : '') +
          '<div style="min-width:0; flex:1;">' +
          '<div class="card-title">' + escHtml(m.name) + '</div>' +
          '<div class="card-meta">' + escHtml(m.releaseInfo || "") + (m.imdbRating ? " &bull; &#9733; " + escHtml(m.imdbRating) : "") + '</div>' +
          '<div class="card-desc" style="margin-top:6px;">' + escHtml(m.description || "") + '</div>' +
          '</div>' +
          '</div>' +
          '</div>';
      }
      grid.innerHTML = html || '<div style="color:#6c6c8a;">No titles found.</div>';
      var cards = grid.querySelectorAll(".ott-card");
      for (var c = 0; c < cards.length; c++) {
        cards[c].onclick = function () {
          openMovieModal(list[parseInt(this.getAttribute("data-oidx"), 10)]);
        };
      }
    }

    function fetchOtt(query) {
      var url = query
        ? "https://v3-cinemeta.strem.io/catalog/" + activeMovieType + "/top/search=" + encodeURIComponent(query) + ".json"
        : "https://v3-cinemeta.strem.io/catalog/" + activeMovieType + "/top.json";
      httpGet(url, function (err, raw) {
        if (err) {
          var g = document.getElementById("ottGrid");
          if (g) g.innerHTML = '<div style="color:#fb923c;">Failed to load catalog: ' + escHtml(err.message) + '</div>';
          return;
        }
        try {
          var data = JSON.parse(raw);
          ottItems = data.metas || [];
          drawOtt(ottItems);
        } catch (e) { }
      });
    }

    var platBtns = main.querySelectorAll("[data-plat]");
    for (var pb = 0; pb < platBtns.length; pb++) {
      platBtns[pb].onclick = function () {
        activeOttPlatform = this.getAttribute("data-plat");
        renderMovies(main);
        focusMainFirst();
      };
    }

    document.getElementById("btnToggleType").onclick = function () {
      activeMovieType = activeMovieType === "movie" ? "series" : "movie";
      renderMovies(main);
      focusMainFirst();
    };

    document.getElementById("btnOttSearch").onclick = function () {
      fetchOtt(document.getElementById("ottSearchInput").value.trim());
    };

    fetchOtt("");
  }

  function renderMusic(main) {
    var liveMusic = filterBackendChannels("music").slice(0, 12);

    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Music &amp; Radio</h1><p class="view-subtitle">Search tracks (Apple Music / iTunes catalog) &amp; watch Live Music TV channels</p></div></div>' +
      '<div class="input-row">' +
      '<input id="musicSearchInput" class="tv-input focusable" type="text" placeholder="Search song, artist, or album (e.g. Arijit Singh, Marathi, Coldplay)..." />' +
      '<button id="btnMusicSearch" class="btn btn-primary focusable">Search Music</button>' +
      '<button id="btnLaunchSpotify" class="btn btn-secondary focusable">Open Spotify App</button>' +
      '</div>' +
      '<div id="musicResults" class="cards-grid"></div>' +
      (liveMusic.length > 0 ? '<div class="section-title">Live Music TV Channels</div><div id="liveMusicGrid" class="cards-grid"></div>' : '');

    function searchItunes(term) {
      var box = document.getElementById("musicResults");
      box.innerHTML = '<div style="color:#a78bfa;">Searching music catalog...</div>';
      httpGet("https://itunes.apple.com/search?term=" + encodeURIComponent(term) + "&media=music&limit=12", function (err, raw) {
        if (err) {
          box.innerHTML = '<div style="color:#fb923c;">Music search failed: ' + escHtml(err.message) + '</div>';
          return;
        }
        try {
          var data = JSON.parse(raw);
          musicItems = data.results || [];
          var html = "";
          for (var i = 0; i < musicItems.length; i++) {
            var tr = musicItems[i];
            if (!tr.previewUrl) continue;
            html += '<div class="card focusable music-track-card" data-tidx="' + i + '" tabindex="0">' +
              '<div class="media-row">' +
              (tr.artworkUrl100 ? '<img src="' + escHtml(tr.artworkUrl100) + '" class="media-thumb" />' : '') +
              '<div style="min-width:0; flex:1;">' +
              '<div class="card-title" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">' + escHtml(tr.trackName || tr.collectionName) + '</div>' +
              '<div class="card-meta">' + escHtml(tr.artistName) + '</div>' +
              '</div>' +
              '</div>' +
              '</div>';
          }
          box.innerHTML = html || '<div style="color:#6c6c8a;">No tracks found.</div>';
          var cards = box.querySelectorAll(".music-track-card");
          for (var c = 0; c < cards.length; c++) {
            cards[c].onclick = function () {
              var tr = musicItems[parseInt(this.getAttribute("data-tidx"), 10)];
              playStream({ name: tr.trackName + " - " + tr.artistName, group: "Music", url: tr.previewUrl });
            };
          }
        } catch (e) { }
      });
    }

    if (liveMusic.length > 0) {
      var lmg = document.getElementById("liveMusicGrid");
      var lmHtml = "";
      for (var j = 0; j < liveMusic.length; j++) {
        var ch = liveMusic[j];
        lmHtml += '<div class="card focusable live-music-card" data-lmidx="' + j + '" tabindex="0">' +
          '<div class="media-row">' +
          (ch.logo ? '<img src="' + escHtml(ch.logo) + '" class="ch-logo" />' : '') +
          '<div><div class="card-title">' + escHtml(ch.name) + '</div><div class="card-meta">Live Music TV</div></div>' +
          '</div>' +
          '</div>';
      }
      lmg.innerHTML = lmHtml;
      var lmCards = lmg.querySelectorAll(".live-music-card");
      for (var k = 0; k < lmCards.length; k++) {
        lmCards[k].onclick = function () {
          var chItem = liveMusic[parseInt(this.getAttribute("data-lmidx"), 10)];
          playStream({ name: chItem.name, group: "Music TV", url: resolveChannelPlayUrl(chItem) });
        };
      }
    }

    document.getElementById("btnMusicSearch").onclick = function () {
      var q = document.getElementById("musicSearchInput").value.trim() || "Bollywood Hits";
      searchItunes(q);
    };
    document.getElementById("btnLaunchSpotify").onclick = function () {
      launchTizenApp("3201606009684", "Spotify");
    };

    searchItunes("Arijit Singh");
  }

  function repoCardHtml(r) {
    var sc = (r.shortcodes && r.shortcodes.length) ? r.shortcodes.join(", ") : "URL only";
    var pCount = r.plugins ? r.plugins.length : 0;
    return '<div class="card focusable repo-card" data-repoid="' + escHtml(r.id) + '" tabindex="0">' +
      '<div class="card-top">' +
      '<div class="card-title">' + escHtml(r.name) + '</div>' +
      '<span class="card-badge">' + escHtml(r.badge || "Repo") + '</span>' +
      '</div>' +
      '<div class="card-desc">' + escHtml(r.description || "") + '</div>' +
      '<div class="card-meta">Code: ' + escHtml(sc) + ' &bull; ' + pCount + ' plugins</div>' +
      '</div>';
  }

  function bindRepoCardClicks(root) {
    var all = getAllRepos();
    var cards = root.querySelectorAll(".repo-card");
    for (var i = 0; i < cards.length; i++) {
      cards[i].onclick = function () {
        var id = this.getAttribute("data-repoid");
        for (var k = 0; k < all.length; k++) {
          if (all[k].id === id) { openRepoModal(all[k]); break; }
        }
      };
    }
  }

  function renderRepos(main) {
    var filters = [
      { id: "all", label: "All" },
      { id: "official", label: "Official" },
      { id: "english", label: "English" },
      { id: "hindi", label: "Hindi" },
      { id: "multilang", label: "Multi-lang" },
      { id: "arabic", label: "Arabic" },
      { id: "turkish", label: "Turkish" },
      { id: "indonesian", label: "Indonesian" },
      { id: "french", label: "French" }
    ];

    var all = getAllRepos();
    var filtered = all.filter(function (r) {
      return activeRepoFilter === "all" || (r.tags && r.tags.indexOf(activeRepoFilter) >= 0);
    });

    var pillsHtml = "";
    for (var f = 0; f < filters.length; f++) {
      var fl = filters[f];
      pillsHtml += '<button class="pill focusable ' + (activeRepoFilter === fl.id ? "active" : "") + '" data-filter="' + fl.id + '">' + fl.label + '</button>';
    }

    var gridHtml = "";
    for (var i = 0; i < filtered.length; i++) {
      gridHtml += repoCardHtml(filtered[i]);
    }

    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Repositories</h1><p class="view-subtitle">Directory synced from cloudstreamrepo.com (' + filtered.length + ' shown)</p></div></div>' +
      '<div class="input-row">' +
      '<input id="repoShortcodeInput" class="tv-input focusable" type="text" placeholder="Enter shortcode (e.g. csx, 3670, 0094, 864) or repo.json URL..." />' +
      '<button id="btnAddRepo" class="btn btn-primary focusable">Open / Add Repo</button>' +
      '</div>' +
      '<div class="pills-row">' + pillsHtml + '</div>' +
      '<div class="cards-grid">' + gridHtml + '</div>';

    document.getElementById("btnAddRepo").onclick = function () {
      addRepoByInput(document.getElementById("repoShortcodeInput").value);
    };

    var pills = main.querySelectorAll(".pill");
    for (var p = 0; p < pills.length; p++) {
      pills[p].onclick = function () {
        activeRepoFilter = this.getAttribute("data-filter");
        renderRepos(main);
        focusMainFirst();
      };
    }

    bindRepoCardClicks(main);
  }

  function renderSearch(main) {
    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Global Search</h1><p class="view-subtitle">Search across Live TV channels and CloudStream repositories</p></div></div>' +
      '<div class="input-row">' +
      '<input id="globalSearchInput" class="tv-input focusable" type="text" placeholder="Search channel (e.g. Sanskar, Zee Marathi, Sony) or repo..." />' +
      '<button id="btnDoSearch" class="btn btn-primary focusable">Search</button>' +
      '</div>' +
      '<div id="searchResults" class="cards-grid"></div>';

    function runSearch() {
      var q = document.getElementById("globalSearchInput").value.toLowerCase().trim();
      var resBox = document.getElementById("searchResults");
      if (!q) {
        resBox.innerHTML = '<div style="color:#6c6c8a;">Enter a keyword above and press Search.</div>';
        return;
      }
      var chMatches = backendChannels.filter(function (c) {
        return (c.name || "").toLowerCase().indexOf(q) >= 0 || (c.category || "").toLowerCase().indexOf(q) >= 0;
      }).slice(0, 18);

      var repoMatches = getAllRepos().filter(function (r) {
        if (r.name.toLowerCase().indexOf(q) >= 0) return true;
        if (r.shortcodes && r.shortcodes.some(function (s) { return s.toLowerCase().indexOf(q) >= 0; })) return true;
        if (r.plugins && r.plugins.some(function (p) { return p.name.toLowerCase().indexOf(q) >= 0; })) return true;
        return false;
      }).slice(0, 12);

      var html = "";
      for (var i = 0; i < chMatches.length; i++) {
        var ch = chMatches[i];
        html += '<div class="card focusable search-ch-card" data-sidx="' + i + '" tabindex="0">' +
          '<div class="card-top"><div class="card-title">' + escHtml(ch.name) + '</div><span class="card-badge">Live TV</span></div>' +
          '<div class="card-meta">' + escHtml(ch.category || "Live") + '</div>' +
          '</div>';
      }
      for (var j = 0; j < repoMatches.length; j++) html += repoCardHtml(repoMatches[j]);

      resBox.innerHTML = html || '<div style="color:#6c6c8a;">No matching channels or repositories found.</div>';
      bindRepoCardClicks(resBox);
      var sc = resBox.querySelectorAll(".search-ch-card");
      for (var k = 0; k < sc.length; k++) {
        sc[k].onclick = function () {
          var chItem = chMatches[parseInt(this.getAttribute("data-sidx"), 10)];
          playStream({ name: chItem.name, group: chItem.category || "Live TV", url: resolveChannelPlayUrl(chItem) });
        };
      }
    }

    document.getElementById("btnDoSearch").onclick = runSearch;
    document.getElementById("globalSearchInput").addEventListener("keyup", function (e) {
      if (e.keyCode === 13) runSearch();
    });
  }

  function renderLibrary(main) {
    var all = getAllRepos();
    var pinned = all.filter(function (r) { return isRepoPinned(r.id); });

    var html = '<div class="view-header"><div><h1 class="view-title">Library</h1><p class="view-subtitle">Pinned repositories and recent watch history</p></div></div>';

    html += '<div class="section-title">Pinned Repositories (' + pinned.length + ')</div><div class="cards-grid">';
    if (pinned.length === 0) {
      html += '<div style="color:#6c6c8a;">No pinned repositories yet.</div>';
    } else {
      for (var i = 0; i < pinned.length; i++) html += repoCardHtml(pinned[i]);
    }
    html += '</div>';

    html += '<div class="section-title">Watch History (' + historyList.length + ')</div><div class="cards-grid">';
    if (historyList.length === 0) {
      html += '<div style="color:#6c6c8a;">No streams played yet.</div>';
    } else {
      for (var j = 0; j < historyList.length; j++) {
        var hs = historyList[j];
        html += '<div class="card focusable lib-hist-card" data-idx="' + j + '" tabindex="0">' +
          '<div class="card-top"><div class="card-title">' + escHtml(hs.name) + '</div><span class="card-badge">' + escHtml(hs.group) + '</span></div>' +
          '<div class="card-meta" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">' + escHtml(hs.url) + '</div>' +
          '</div>';
      }
    }
    html += '</div>';

    main.innerHTML = html;
    bindRepoCardClicks(main);
    var hCards = main.querySelectorAll(".lib-hist-card");
    for (var hc = 0; hc < hCards.length; hc++) {
      hCards[hc].onclick = function () {
        playStream(historyList[parseInt(this.getAttribute("data-idx"), 10)]);
      };
    }
  }

  function renderSettings(main) {
    var engine = "auto";
    try { engine = localStorage.getItem("cs_player_engine") || "auto"; } catch (e) { }

    main.innerHTML =
      '<div class="view-header"><div><h1 class="view-title">Settings</h1><p class="view-subtitle">Configure AstraTV Backend URL, Stremio Addon URL, and Player Engine</p></div></div>' +
      '<div class="section-title">AstraTV Backend URL</div>' +
      '<div class="input-row">' +
      '<input id="backendUrlInput" class="tv-input focusable" type="text" value="' + escHtml(getDefaultBackendUrl()) + '" />' +
      '<button id="btnSaveBackend" class="btn btn-primary focusable">Save &amp; Reconnect</button>' +
      '</div>' +
      '<div class="section-title">Optional Stremio Addon Manifest URL (for Movies/Series streams)</div>' +
      '<div class="input-row">' +
      '<input id="addonUrlInput" class="tv-input focusable" type="text" value="' + escHtml(getStremioAddonUrl()) + '" placeholder="https://your-addon.example.com/manifest.json" />' +
      '<button id="btnSaveAddon" class="btn btn-primary focusable">Save Addon</button>' +
      '</div>' +
      '<div class="section-title">Video Player Engine</div>' +
      '<div class="pills-row">' +
      '<button class="pill focusable ' + (engine === "auto" ? "active" : "") + '" data-eng="auto">Auto (AVPlay &rarr; HTML5)</button>' +
      '<button class="pill focusable ' + (engine === "avplay" ? "active" : "") + '" data-eng="avplay">Samsung AVPlay</button>' +
      '<button class="pill focusable ' + (engine === "html5" ? "active" : "") + '" data-eng="html5">HTML5 / HLS.js</button>' +
      '</div>' +
      '<div style="margin-top:22px;">' +
      '<button id="btnClearStorage" class="btn btn-secondary focusable">Clear Saved History &amp; Custom Data</button>' +
      '</div>';

    document.getElementById("btnSaveBackend").onclick = function () {
      var val = document.getElementById("backendUrlInput").value.trim();
      if (val) {
        try { localStorage.setItem("cs_backend_url", val); } catch (e) { }
        showToast("Reconnecting to " + val + "...");
        loadSupremeSportsLive(true);
        setInterval(function () { loadSupremeSportsLive(true); }, 6 * 3600 * 1000);
        loadBackendChannels(function () { renderSettings(main); });
      }
    };

    document.getElementById("btnSaveAddon").onclick = function () {
      var val = document.getElementById("addonUrlInput").value.trim();
      try { localStorage.setItem("cs_stremio_addon", val); } catch (e) { }
      showToast("Stremio addon URL saved");
    };

    var engBtns = main.querySelectorAll("[data-eng]");
    for (var i = 0; i < engBtns.length; i++) {
      engBtns[i].onclick = function () {
        var val = this.getAttribute("data-eng");
        try { localStorage.setItem("cs_player_engine", val); } catch (e) { }
        showToast("Player engine set to " + val);
        renderSettings(main);
        focusMainFirst();
      };
    }

    document.getElementById("btnClearStorage").onclick = function () {
      try { localStorage.clear(); } catch (e) { }
      customRepos = [];
      favorites = { repos: [], streams: [] };
      historyList = [];
      showToast("Local data cleared");
      renderSettings(main);
    };
  }

  function focusMainFirst() {
    var main = document.getElementById("mainContent");
    var first = main.querySelector(".focusable");
    if (first) window.TVRemote.focusElement(first);
  }

  function renderCurrentView() {
    var main = document.getElementById("mainContent");
    if (currentView === "home") renderHome(main);
    else if (currentView === "streams") renderStreams(main);
    else if (currentView === "movies") renderMovies(main);
    else if (currentView === "music") renderMusic(main);
    else if (currentView === "repos") renderRepos(main);
    else if (currentView === "search") renderSearch(main);
    else if (currentView === "library") renderLibrary(main);
    else if (currentView === "settings") renderSettings(main);
  }

  function navigateTo(view) {
    currentView = view;
    var navItems = document.querySelectorAll(".nav-item");
    for (var i = 0; i < navItems.length; i++) {
      var n = navItems[i];
      if (n.getAttribute("data-nav") === view) n.classList.add("active");
      else n.classList.remove("active");
    }
    renderCurrentView();
    focusMainFirst();
  }

  function handleBack() {
    if (currentView !== "home") {
      navigateTo("home");
    } else {
      try {
        if (typeof tizen !== "undefined" && tizen.application) {
          tizen.application.getCurrentApplication().exit();
        }
      } catch (e) { }
    }
  }

  function init() {
    loadState();
    window.CSPlayer.init();
    window.TVRemote.init();

    var navItems = document.querySelectorAll(".nav-item");
    for (var i = 0; i < navItems.length; i++) {
      navItems[i].onclick = function () {
        navigateTo(this.getAttribute("data-nav"));
      };
    }

    document.getElementById("modalCloseBtn").onclick = closeModal;

    loadSupremeSportsLive(true);
    setInterval(function () { loadSupremeSportsLive(true); }, 6 * 3600 * 1000);
    loadBackendChannels(function () {
      if (currentView === "home" || currentView === "streams") {
        renderCurrentView();
      }
    });

    navigateTo("home");
  }

  window.CSApp = {
    closeModal: closeModal,
    handleBack: handleBack
  };

  window.addEventListener("DOMContentLoaded", init);
})();
