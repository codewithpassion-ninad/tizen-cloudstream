(function () {
    "use strict";

    var STORAGE_KEY = "cs_tizen_server_url";
    var DEFAULT_PORT = "8095";

    var state = {
        serverUrl: detectInitialServerUrl(),
        view: "home",
        prevView: "home",
        providers: [],
        selectedProvider: null,
        currentDetails: null,
        playerOpen: false,
        modalOpen: false,
        usingAvPlay: false,
        isPlaying: false,
        durationMs: 0,
        currentMs: 0,
        hudTimer: null
    };

    function detectInitialServerUrl() {
        var saved = localStorage.getItem(STORAGE_KEY);
        if (saved) return saved.replace(/\/+$/, "");
        if (window.location.protocol.indexOf("http") === 0 && window.location.hostname) {
            return window.location.origin;
        }
        return "http://192.168.1.100:" + DEFAULT_PORT;
    }

    function $(id) {
        return document.getElementById(id);
    }

    function showToast(msg) {
        var el = $("toast");
        el.textContent = msg;
        el.classList.remove("hidden");
        clearTimeout(showToast._t);
        showToast._t = setTimeout(function () {
            el.classList.add("hidden");
        }, 3000);
    }

    function apiFetch(path, options) {
        var url = state.serverUrl + path;
        return fetch(url, options || {}).then(function (res) {
            if (!res.ok) {
                return res.text().then(function (t) {
                    throw new Error("HTTP " + res.status + ": " + t);
                });
            }
            return res.json();
        });
    }

    function proxyImageUrl(rawUrl) {
        if (!rawUrl) return "";
        return state.serverUrl + "/api/image?url=" + encodeURIComponent(rawUrl);
    }

    // ---------------- Navigation & Views ----------------
    function switchView(name) {
        if (state.view !== "details") {
            state.prevView = state.view;
        }
        state.view = name;
        var views = document.querySelectorAll(".view");
        for (var i = 0; i < views.length; i++) {
            views[i].classList.remove("active");
        }
        $("view-" + name).classList.add("active");

        var navBtns = document.querySelectorAll(".nav-btn");
        for (var j = 0; j < navBtns.length; j++) {
            var btn = navBtns[j];
            if (btn.getAttribute("data-nav") === name) {
                btn.classList.add("active-nav");
            } else {
                btn.classList.remove("active-nav");
            }
        }

        if (name === "home") loadHome();
        if (name === "extensions") loadExtensionsView();
        if (name === "settings") $("server-url-input").value = state.serverUrl;
    }

    function checkServer() {
        var statusEl = $("server-status");
        statusEl.textContent = "Connecting...";
        statusEl.className = "status-pill";
        return apiFetch("/api/health").then(function (data) {
            statusEl.textContent = "Connected (" + data.providersCount + " providers)";
            statusEl.className = "status-pill ok";
            return loadProviders();
        }).catch(function (err) {
            statusEl.textContent = "Offline: " + state.serverUrl;
            statusEl.className = "status-pill err";
            showToast("Cannot reach server at " + state.serverUrl);
            throw err;
        });
    }

    function loadProviders() {
        return apiFetch("/api/providers").then(function (list) {
            state.providers = list || [];
            if (!state.selectedProvider && state.providers.length > 0) {
                state.selectedProvider = state.providers[0].name;
            }
            renderProviderBar();
        });
    }

    function renderProviderBar() {
        var bar = $("provider-bar");
        bar.innerHTML = "";
        state.providers.forEach(function (p) {
            var btn = document.createElement("button");
            btn.className = "chip-btn focusable" + (p.name === state.selectedProvider ? " selected" : "");
            btn.textContent = p.name;
            btn.onclick = function () {
                state.selectedProvider = p.name;
                renderProviderBar();
                loadHome();
            };
            bar.appendChild(btn);
        });
    }

    function loadHome() {
        var container = $("home-sections");
        if (!state.selectedProvider) {
            container.innerHTML = "<p class='muted'>No providers loaded. Check Server settings or Extensions.</p>";
            return;
        }
        container.innerHTML = "<p class='muted'>Loading catalog...</p>";
        apiFetch("/api/home?provider=" + encodeURIComponent(state.selectedProvider) + "&page=1")
            .then(function (data) {
                container.innerHTML = "";
                if (!data.sections || data.sections.length === 0) {
                    container.innerHTML = "<p class='muted'>No sections returned by this provider.</p>";
                    return;
                }
                data.sections.forEach(function (sec) {
                    var block = document.createElement("div");
                    block.className = "section-block";

                    var title = document.createElement("div");
                    title.className = "section-title";
                    title.textContent = sec.name;
                    block.appendChild(title);

                    var row = document.createElement("div");
                    row.className = "card-row";
                    sec.items.forEach(function (item) {
                        row.appendChild(createMediaCard(item));
                    });
                    block.appendChild(row);
                    container.appendChild(block);
                });
            })
            .catch(function (err) {
                container.innerHTML = "<p class='muted'>Failed to load home: " + err.message + "</p>";
            });
    }

    function createMediaCard(item) {
        var btn = document.createElement("button");
        btn.className = "media-card focusable";
        var img = document.createElement("img");
        img.alt = item.name;
        if (item.posterUrl) img.src = proxyImageUrl(item.posterUrl);
        btn.appendChild(img);

        var title = document.createElement("div");
        title.className = "card-title";
        title.textContent = item.name;
        btn.appendChild(title);

        var sub = document.createElement("div");
        sub.className = "card-sub";
        sub.textContent = item.apiName + (item.type ? " • " + item.type : "");
        btn.appendChild(sub);

        btn.onclick = function () {
            openDetails(item.apiName, item.url);
        };
        return btn;
    }

    function runSearch() {
        var q = $("search-input").value.trim();
        if (!q) return;
        var out = $("search-results");
        out.innerHTML = "<p class='muted'>Searching...</p>";
        apiFetch("/api/search?q=" + encodeURIComponent(q))
            .then(function (items) {
                out.innerHTML = "";
                if (!items || items.length === 0) {
                    out.innerHTML = "<p class='muted'>No results found.</p>";
                    return;
                }
                items.forEach(function (item) {
                    out.appendChild(createMediaCard(item));
                });
            })
            .catch(function (err) {
                out.innerHTML = "<p class='muted'>Search error: " + err.message + "</p>";
            });
    }

    function openDetails(provider, url) {
        switchView("details");
        var container = $("details-content");
        container.innerHTML = "<p class='muted'>Loading details...</p>";
        apiFetch("/api/load?provider=" + encodeURIComponent(provider) + "&url=" + encodeURIComponent(url))
            .then(function (details) {
                state.currentDetails = details;
                renderDetails(details);
            })
            .catch(function (err) {
                container.innerHTML = "<p class='muted'>Error loading details: " + err.message + "</p>";
            });
    }

    function renderDetails(d) {
        var container = $("details-content");
        container.innerHTML = "";

        var hero = document.createElement("div");
        hero.className = "details-hero";

        var poster = document.createElement("img");
        poster.className = "details-poster";
        if (d.posterUrl) poster.src = proxyImageUrl(d.posterUrl);
        hero.appendChild(poster);

        var meta = document.createElement("div");
        meta.className = "details-meta";

        var h1 = document.createElement("h1");
        h1.textContent = d.name;
        meta.appendChild(h1);

        var tags = document.createElement("div");
        tags.className = "details-tags";
        var parts = [d.apiName, d.type];
        if (d.year) parts.push(String(d.year));
        if (d.tags && d.tags.length) parts = parts.concat(d.tags.slice(0, 4));
        tags.textContent = parts.join(" • ");
        meta.appendChild(tags);

        var plot = document.createElement("p");
        plot.className = "details-plot";
        plot.textContent = d.plot || "No description available.";
        meta.appendChild(plot);

        var actions = document.createElement("div");
        actions.className = "details-actions";

        if (d.dataUrl) {
            var playBtn = document.createElement("button");
            playBtn.className = "focusable primary-btn";
            playBtn.textContent = "Play";
            playBtn.onclick = function () {
                fetchAndPickLinks(d.apiName, d.dataUrl, d.name);
            };
            actions.appendChild(playBtn);
        }

        var backBtn = document.createElement("button");
        backBtn.className = "focusable secondary-btn";
        backBtn.textContent = "Back";
        backBtn.onclick = function () {
            switchView(state.prevView || "home");
        };
        actions.appendChild(backBtn);

        meta.appendChild(actions);
        hero.appendChild(meta);
        container.appendChild(hero);

        if (d.episodes && d.episodes.length > 0) {
            var epHeader = document.createElement("div");
            epHeader.className = "section-title";
            epHeader.textContent = "Episodes (" + d.episodes.length + ")";
            container.appendChild(epHeader);

            var list = document.createElement("div");
            list.className = "episode-list";
            d.episodes.forEach(function (ep) {
                var epBtn = document.createElement("button");
                epBtn.className = "episode-btn focusable";
                var label = "";
                if (ep.season != null) label += "S" + ep.season + " ";
                if (ep.episode != null) label += "E" + ep.episode + " - ";
                label += ep.name || "Episode";
                epBtn.textContent = label;
                epBtn.onclick = function () {
                    fetchAndPickLinks(d.apiName, ep.data, d.name + " - " + label);
                };
                list.appendChild(epBtn);
            });
            container.appendChild(list);
        }

        var firstBtn = container.querySelector(".focusable");
        if (firstBtn) firstBtn.focus();
    }

    function fetchAndPickLinks(provider, dataUrl, title) {
        showToast("Extracting streams...");
        apiFetch("/api/links?provider=" + encodeURIComponent(provider) + "&data=" + encodeURIComponent(dataUrl))
            .then(function (res) {
                if (!res.links || res.links.length === 0) {
                    showToast("No playable links found.");
                    return;
                }
                if (res.links.length === 1) {
                    startPlayback(res.links[0], res.subtitles || [], title);
                } else {
                    openLinkModal(res.links, res.subtitles || [], title);
                }
            })
            .catch(function (err) {
                showToast("Link error: " + err.message);
            });
    }

    function openLinkModal(links, subtitles, title) {
        state.modalOpen = true;
        var modal = $("link-modal");
        var list = $("link-list");
        list.innerHTML = "";
        links.forEach(function (link) {
            var btn = document.createElement("button");
            btn.className = "episode-btn focusable";
            btn.textContent = link.name + " (" + link.type + ", " + link.quality + "p)";
            btn.onclick = function () {
                closeLinkModal();
                startPlayback(link, subtitles, title);
            };
            list.appendChild(btn);
        });
        modal.classList.remove("hidden");
        var first = list.querySelector(".focusable");
        if (first) first.focus();
    }

    function closeLinkModal() {
        state.modalOpen = false;
        $("link-modal").classList.add("hidden");
    }

    // ---------------- Extensions & Repos ----------------
    function loadExtensionsView() {
        var container = $("extensions-content");
        container.innerHTML = "<p class='muted'>Loading repositories...</p>";
        apiFetch("/api/repos").then(function (repos) {
            container.innerHTML = "";
            if (!repos || repos.length === 0) {
                container.innerHTML = "<p class='muted'>No repositories added yet. Paste a CloudStream repo.json URL above.</p>";
                return;
            }
            repos.forEach(function (repo) {
                var card = document.createElement("div");
                card.className = "repo-card";

                var h = document.createElement("div");
                h.className = "section-title";
                h.textContent = repo.name + " (" + repo.url + ")";
                card.appendChild(h);

                var btnRow = document.createElement("div");
                btnRow.className = "details-actions";

                var browseBtn = document.createElement("button");
                browseBtn.className = "focusable primary-btn";
                browseBtn.textContent = "Browse Plugins";
                var pluginHolder = document.createElement("div");
                pluginHolder.style.marginTop = "14px";

                browseBtn.onclick = function () {
                    pluginHolder.innerHTML = "<p class='muted'>Loading plugins...</p>";
                    apiFetch("/api/repos/plugins?url=" + encodeURIComponent(repo.url))
                        .then(function (plugins) {
                            pluginHolder.innerHTML = "";
                            plugins.forEach(function (p) {
                                var row = document.createElement("button");
                                row.className = "episode-btn focusable";
                                row.style.width = "100%";
                                row.style.marginBottom = "8px";
                                row.textContent = p.name + (p.language ? " [" + p.language + "]" : "") + (p.installed ? " — Installed" : " — Click to Install");
                                row.onclick = function () {
                                    showToast("Installing " + p.name + "...");
                                    apiFetch("/api/plugins/install", {
                                        method: "POST",
                                        headers: { "Content-Type": "application/json" },
                                        body: JSON.stringify({
                                            url: p.url,
                                            jarUrl: p.jarUrl || null,
                                            internalName: p.internalName,
                                            repositoryUrl: p.repositoryUrl
                                        })
                                    }).then(function () {
                                        showToast(p.name + " installed!");
                                        row.textContent = p.name + " — Installed";
                                        loadProviders();
                                    }).catch(function (err) {
                                        showToast("Install failed: " + err.message);
                                    });
                                };
                                pluginHolder.appendChild(row);
                            });
                        });
                };

                var delBtn = document.createElement("button");
                delBtn.className = "focusable secondary-btn";
                delBtn.textContent = "Remove";
                delBtn.onclick = function () {
                    apiFetch("/api/repos?url=" + encodeURIComponent(repo.url), { method: "DELETE" })
                        .then(function () { loadExtensionsView(); });
                };

                btnRow.appendChild(browseBtn);
                btnRow.appendChild(delBtn);
                card.appendChild(btnRow);
                card.appendChild(pluginHolder);
                container.appendChild(card);
            });
        });
    }

    // ---------------- Video Player (AVPlay on Tizen / HTML5 in Browser) ----------------
    function hasAvPlay() {
        return !!(window.webapis && window.webapis.avplay);
    }

    function startPlayback(link, subtitles, title) {
        state.playerOpen = true;
        state.isPlaying = false;
        state.durationMs = 0;
        state.currentMs = 0;

        var overlay = $("player-overlay");
        overlay.classList.remove("hidden");
        $("player-title").textContent = title || "Playing";
        $("player-source").textContent = link.source + " • " + link.name;
        showHud();

        var streamUrl = state.serverUrl + link.proxyUrl;

        if (hasAvPlay()) {
            state.usingAvPlay = true;
            $("av-player").classList.remove("hidden");
            $("html-player").classList.add("hidden");
            playWithAvPlay(streamUrl, subtitles);
        } else {
            state.usingAvPlay = false;
            $("html-player").classList.remove("hidden");
            $("av-player").classList.add("hidden");
            playWithHtml5(streamUrl);
        }

        $("btn-playpause").focus();
    }

    function playWithAvPlay(streamUrl, subtitles) {
        var avplay = window.webapis.avplay;
        try {
            avplay.stop();
            avplay.close();
        } catch (e) {}

        try {
            avplay.open(streamUrl);
            avplay.setDisplayRect(0, 0, window.innerWidth, window.innerHeight);
            avplay.setDisplayMethod("PLAYER_DISPLAY_MODE_LETTER_BOX");
            avplay.setListener({
                onbufferingstart: function () { showToast("Buffering..."); },
                onbufferingcomplete: function () {},
                oncurrentplaytime: function (ms) {
                    state.currentMs = ms;
                    state.durationMs = avplay.getDuration() || state.durationMs;
                    updatePlayerTime();
                },
                onstreamcompleted: function () {
                    stopPlayback();
                },
                onerror: function (err) {
                    showToast("AVPlay error: " + err);
                }
            });

            if (subtitles && subtitles.length > 0) {
                try {
                    avplay.setExternalSubtitlePath(state.serverUrl + subtitles[0].proxyUrl);
                } catch (subErr) {}
            }

            avplay.prepareAsync(function () {
                state.durationMs = avplay.getDuration() || 0;
                state.isPlaying = true;
                $("btn-playpause").textContent = "Pause";
                avplay.play();
            }, function (err) {
                showToast("Prepare failed: " + err);
            });
        } catch (e2) {
            showToast("AVPlay exception: " + e2.message);
        }
    }

    function playWithHtml5(streamUrl) {
        var video = $("html-player");
        video.src = streamUrl;
        video.ontimeupdate = function () {
            state.currentMs = (video.currentTime || 0) * 1000;
            state.durationMs = (video.duration || 0) * 1000;
            updatePlayerTime();
        };
        video.onended = function () {
            stopPlayback();
        };
        video.play().then(function () {
            state.isPlaying = true;
            $("btn-playpause").textContent = "Pause";
        }).catch(function (err) {
            showToast("Playback error: " + err.message);
        });
    }

    function togglePlayPause() {
        showHud();
        if (state.usingAvPlay) {
            var avplay = window.webapis.avplay;
            if (state.isPlaying) {
                avplay.pause();
                state.isPlaying = false;
                $("btn-playpause").textContent = "Play";
            } else {
                avplay.play();
                state.isPlaying = true;
                $("btn-playpause").textContent = "Pause";
            }
        } else {
            var video = $("html-player");
            if (video.paused) {
                video.play();
                state.isPlaying = true;
                $("btn-playpause").textContent = "Pause";
            } else {
                video.pause();
                state.isPlaying = false;
                $("btn-playpause").textContent = "Play";
            }
        }
    }

    function seekRelative(deltaMs) {
        showHud();
        if (state.usingAvPlay) {
            var avplay = window.webapis.avplay;
            if (deltaMs >= 0) avplay.jumpForward(deltaMs);
            else avplay.jumpBackward(Math.abs(deltaMs));
        } else {
            var video = $("html-player");
            video.currentTime = Math.max(0, (video.currentTime || 0) + deltaMs / 1000);
        }
    }

    function stopPlayback() {
        if (!state.playerOpen) return;
        state.playerOpen = false;
        state.isPlaying = false;
        if (state.usingAvPlay) {
            try {
                window.webapis.avplay.stop();
                window.webapis.avplay.close();
            } catch (e) {}
        } else {
            var video = $("html-player");
            video.pause();
            video.removeAttribute("src");
            video.load();
        }
        $("player-overlay").classList.add("hidden");
    }

    function showHud() {
        var hud = $("player-hud");
        hud.classList.remove("hidden");
        clearTimeout(state.hudTimer);
        state.hudTimer = setTimeout(function () {
            if (state.playerOpen && state.isPlaying) {
                hud.classList.add("hidden");
            }
        }, 5000);
    }

    function formatMs(ms) {
        if (!ms || isNaN(ms)) return "00:00";
        var totalSec = Math.floor(ms / 1000);
        var min = Math.floor(totalSec / 60);
        var sec = totalSec % 60;
        return (min < 10 ? "0" : "") + min + ":" + (sec < 10 ? "0" : "") + sec;
    }

    function updatePlayerTime() {
        $("player-time").textContent = formatMs(state.currentMs) + " / " + formatMs(state.durationMs);
        var pct = state.durationMs > 0 ? Math.min(100, (state.currentMs / state.durationMs) * 100) : 0;
        $("progress-fill").style.width = pct + "%";
    }

    // ---------------- Tizen TV Remote / Spatial D-pad Navigation ----------------
    function registerTizenKeys() {
        try {
            if (window.tizen && window.tizen.tvinputdevice) {
                window.tizen.tvinputdevice.registerKeyBatch([
                    "MediaPlayPause", "MediaPlay", "MediaPause", "MediaStop",
                    "MediaFastForward", "MediaRewind"
                ]);
            }
        } catch (e) {}
    }

    function getVisibleFocusables() {
        var scope = document;
        if (state.playerOpen) scope = $("player-overlay");
        else if (state.modalOpen) scope = $("link-modal");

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

    function moveFocus(direction) {
        var list = getVisibleFocusables();
        if (list.length === 0) return;

        var current = document.activeElement;
        if (!current || list.indexOf(current) === -1) {
            list[0].focus();
            return;
        }

        var rect = current.getBoundingClientRect();
        var cx = rect.left + rect.width / 2;
        var cy = rect.top + rect.height / 2;

        var best = null;
        var bestScore = Infinity;

        for (var i = 0; i < list.length; i++) {
            var cand = list[i];
            if (cand === current) continue;
            var r = cand.getBoundingClientRect();
            var x = r.left + r.width / 2;
            var y = r.top + r.height / 2;
            var dx = x - cx;
            var dy = y - cy;

            var valid = false;
            var primary = 0;
            var secondary = 0;

            if (direction === "right" && dx > 5) { valid = true; primary = dx; secondary = Math.abs(dy); }
            else if (direction === "left" && dx < -5) { valid = true; primary = -dx; secondary = Math.abs(dy); }
            else if (direction === "down" && dy > 5) { valid = true; primary = dy; secondary = Math.abs(dx); }
            else if (direction === "up" && dy < -5) { valid = true; primary = -dy; secondary = Math.abs(dx); }

            if (valid) {
                var score = primary + secondary * 2.5;
                if (score < bestScore) {
                    bestScore = score;
                    best = cand;
                }
            }
        }

        if (best) {
            best.focus();
            if (best.scrollIntoView) {
                best.scrollIntoView({ block: "nearest", inline: "nearest" });
            }
        }
    }

    function handleBack() {
        if (state.playerOpen) {
            stopPlayback();
            return;
        }
        if (state.modalOpen) {
            closeLinkModal();
            return;
        }
        if (state.view === "details") {
            switchView(state.prevView || "home");
            return;
        }
        if (state.view !== "home") {
            switchView("home");
            return;
        }
        try {
            if (window.tizen && window.tizen.application) {
                window.tizen.application.getCurrentApplication().exit();
            }
        } catch (e) {}
    }

    document.addEventListener("keydown", function (e) {
        var code = e.keyCode;
        var key = e.key;

        if (state.playerOpen) showHud();

        // Don't hijack typing inside text inputs unless Up/Down/Escape
        var inInput = document.activeElement && document.activeElement.tagName === "INPUT";
        if (inInput && (key === "ArrowLeft" || key === "ArrowRight")) {
            return;
        }

        if (code === 10009 || key === "Escape") {
            e.preventDefault();
            handleBack();
        } else if (key === "ArrowLeft" || code === 37) {
            e.preventDefault();
            moveFocus("left");
        } else if (key === "ArrowRight" || code === 39) {
            e.preventDefault();
            moveFocus("right");
        } else if (key === "ArrowUp" || code === 38) {
            e.preventDefault();
            moveFocus("up");
        } else if (key === "ArrowDown" || code === 40) {
            e.preventDefault();
            moveFocus("down");
        } else if (code === 10252 || code === 415 || code === 19) { // MediaPlayPause / Play / Pause
            if (state.playerOpen) togglePlayPause();
        } else if (code === 413) { // MediaStop
            if (state.playerOpen) stopPlayback();
        } else if (code === 417) { // MediaFastForward
            if (state.playerOpen) seekRelative(15000);
        } else if (code === 412) { // MediaRewind
            if (state.playerOpen) seekRelative(-15000);
        }
    });

    // ---------------- Wire UI Events ----------------
    function init() {
        registerTizenKeys();

        var navBtns = document.querySelectorAll(".nav-btn");
        for (var i = 0; i < navBtns.length; i++) {
            (function (btn) {
                btn.onclick = function () {
                    switchView(btn.getAttribute("data-nav"));
                };
            })(navBtns[i]);
        }

        $("search-submit").onclick = runSearch;
        $("search-input").addEventListener("keydown", function (e) {
            if (e.key === "Enter") runSearch();
        });

        $("repo-add-btn").onclick = function () {
            var url = $("repo-input").value.trim();
            if (!url) return;
            showToast("Adding repository...");
            apiFetch("/api/repos", {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({ url: url })
            }).then(function () {
                $("repo-input").value = "";
                showToast("Repository added!");
                loadExtensionsView();
            }).catch(function (err) {
                showToast("Failed to add repo: " + err.message);
            });
        };

        $("server-save-btn").onclick = function () {
            var val = $("server-url-input").value.trim().replace(/\/+$/, "");
            if (!val) return;
            state.serverUrl = val;
            localStorage.setItem(STORAGE_KEY, val);
            checkServer().then(function () {
                $("server-test-result").textContent = "Connected to " + val;
                showToast("Connected!");
            }).catch(function (err) {
                $("server-test-result").textContent = "Connection failed: " + err.message;
            });
        };

        $("link-cancel").onclick = closeLinkModal;
        $("btn-playpause").onclick = togglePlayPause;
        $("btn-rw").onclick = function () { seekRelative(-15000); };
        $("btn-ff").onclick = function () { seekRelative(15000); };
        $("btn-back-player").onclick = stopPlayback;

        checkServer().then(function () {
            switchView("home");
            var firstNav = document.querySelector(".nav-btn");
            if (firstNav) firstNav.focus();
        }).catch(function () {
            switchView("settings");
        });
    }

    window.addEventListener("DOMContentLoaded", init);
})();
